"""Offline integration tests for the Android release merge, using disposable Git history."""
from contextlib import chdir
import os
from pathlib import Path
from subprocess import CalledProcessError
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from update import PIN, git, prepare, read_pin


OWNED = (".github/workflows/ci.yml", "README.md", "azerty/android.gradle", ".gitignore")


def gradle(version, code, layout):
    # The version bump changes the context of the layout patch, requiring a three-way merge.
    return (f'def layout = "{layout}"\n'
            'android {\n'
            f'    versionName "{version}"\n'
            f'    versionCode = {code}\n'
            '}\n')


def commit(message):
    git("add", ".")
    git("commit", "-qm", message)
    return git("rev-parse", "HEAD")


class UpdateTest(unittest.TestCase):
    def setUp(self):
        root = self.enterContext(TemporaryDirectory())
        self.enterContext(chdir(root))
        # Ignore inherited Git paths, user settings, signing and hooks.
        self.enterContext(patch.dict(os.environ, {
            "PATH": os.environ["PATH"], "HOME": root, "GIT_CONFIG_NOSYSTEM": "1",
            "GIT_ALLOW_PROTOCOL": "",
        }, clear=True))
        git("init", "-q", "-b", "upstream")
        git("config", "user.name", "Test")
        git("config", "user.email", "test@example.invalid")
        self.build = Path("app/build.gradle")
        self.build.parent.mkdir()
        self.build.write_text(gradle("12.2", 315, "us"))
        base = commit("Android 12.2")
        git("switch", "-qc", "fork")
        for path in OWNED:
            Path(path).parent.mkdir(parents=True, exist_ok=True)
            Path(path).write_text("fork\n")
        self.build.write_text(gradle("12.2", 315, "azerty"))
        PIN.write_text(f"upstreamTag=v12.2\nupstreamCommit={base}\nrevision=3\nversionCode=317\n")
        self.fork = commit("Enable AZERTY")

    def release(self, code=316, layout="us"):
        git("switch", "-q", "upstream")
        self.build.write_text(gradle("12.3", code, layout))
        for path in OWNED:
            Path(path).parent.mkdir(parents=True, exist_ok=True)
            Path(path).write_text("upstream\n")
        Path("settings.gradle").write_text("new settings\n")
        upstream = commit("Android 12.3")
        git("switch", "-q", "fork")
        return upstream

    def test_merge_preserves_patch_and_fork_files(self):
        upstream = self.release()
        candidate = prepare(read_pin(), "v12.3", upstream)
        self.assertEqual(git("show", "-s", "--format=%P", candidate), f"{self.fork} {upstream}")
        self.assertEqual(git("rev-parse", "HEAD"), self.fork)
        self.assertEqual(git("show", f"{candidate}:app/build.gradle"), gradle("12.3", 316, "azerty").strip())
        self.assertEqual(git("show", f"{candidate}:settings.gradle"), "new settings")
        for path in OWNED:
            self.assertEqual(git("show", f"{candidate}:{path}"), "fork")
        self.assertEqual(read_pin(), dict(upstreamTag="v12.3", upstreamCommit=upstream,
                                         revision="1", versionCode="318"))
        self.assertEqual(git("show", f"{candidate}:{PIN}"), PIN.read_text().strip())

    def test_higher_upstream_version_code_wins(self):
        prepare(read_pin(), "v12.3", self.release(code=325))
        self.assertEqual(read_pin()["versionCode"], "325")

    def test_conflict_stops_before_updating_pin_or_branch(self):
        pin = read_pin()
        upstream = self.release(layout="custom")
        with self.assertRaises(CalledProcessError):
            prepare(pin.copy(), "v12.3", upstream)
        self.assertIn("app/build.gradle", git("diff", "--name-only", "--diff-filter=U"))
        self.assertEqual(read_pin(), pin)
        self.assertEqual(git("rev-parse", "HEAD"), self.fork)

    def test_rejects_old_or_malformed_tags_before_editing(self):
        upstream = self.release()
        for tag in ("v12.1", "v12.2", "v12.3-rc1", "v12.3\ncode=1"):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                prepare(read_pin(), tag, upstream)
        self.assertEqual(git("status", "--porcelain"), "")
