"""Prepare a tested fork candidate from the latest stable Android release.

Runs in a clean checkout. No publishing or signing credentials required.
"""
import json
import os
from pathlib import Path
import re
import subprocess
import sys

UPSTREAM = "moonlight-stream/moonlight-android"
PIN = Path("azerty/release.properties")


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def version(tag):
    if not re.fullmatch(r"v[0-9]+(?:\.[0-9]+){1,3}", tag):
        raise ValueError(f"Unexpected Android release tag: {tag!r}")
    return tuple(map(int, tag[1:].split(".")))


def read_pin():
    pin = dict(line.split("=", 1) for line in PIN.read_text().splitlines() if line)
    version(pin["upstreamTag"])
    if not re.fullmatch(r"[a-f0-9]{40}", pin["upstreamCommit"]):
        raise ValueError("Invalid upstream commit")
    for field in ("versionCode", "revision"):
        if not re.fullmatch(r"[1-9][0-9]*", pin[field]):
            raise ValueError(f"Invalid {field}")
    return pin


def prepare(pin, tag, upstream):
    """Replay only the Android changes. Keep the fork's own workflows and docs."""
    if git("status", "--porcelain"):
        raise RuntimeError("A clean checkout is required")
    base = pin["upstreamCommit"]
    git("merge-base", "--is-ancestor", base, "HEAD")
    if version(tag) <= version(pin["upstreamTag"]):
        raise ValueError("Refusing to downgrade the fork")
    gradle = git("show", f"{upstream}:app/build.gradle")
    code = re.search(r"(?m)^\s*versionCode\s*=?\s*(\d+)\s*$", gradle)
    if not code:
        raise ValueError("Cannot determine the upstream Android versionCode")

    patch = subprocess.check_output(["git", "diff", "--binary", "--full-index", base, "HEAD", "--", "app"])
    # The upstream project can change its submodules and build files. Take the tagged
    # source tree, except for paths owned by this fork, then reapply the app diff.
    git("restore", f"--source={upstream}", "--staged", "--worktree", "--", ".",
        ":(exclude).github", ":(exclude)README.md", ":(exclude)azerty", ":(exclude).gitignore")
    subprocess.run(["git", "apply", "--3way", "--index", "-"], input=patch, check=True)
    git("diff", "--cached", "--quiet", "HEAD", "--", ".github", "azerty", "README.md")
    pin.update(upstreamTag=tag, upstreamCommit=upstream, revision="1",
               versionCode=str(max(int(pin["versionCode"]) + 1, int(code[1]))))
    PIN.write_text("".join(f"{key}={value}\n" for key, value in pin.items()))
    git("add", str(PIN))

    git("diff", "--cached", "--check", upstream, "--", "app")
    # Keep both histories. No need to rebase or force-push the public branch.
    return git("commit-tree", git("write-tree"), "-p", "HEAD", "-p", upstream,
               "-m", f"Apply the AZERTY keyboard patch to Moonlight Android {tag}")


def main():
    pin = read_pin()
    tag = subprocess.check_output(
        ["gh", "api", f"repos/{UPSTREAM}/releases/latest", "--jq", ".tag_name"],
        text=True).strip()
    version(tag)
    candidate = git("rev-parse", "HEAD")
    updated = tag != pin["upstreamTag"]
    if updated:
        git("fetch", "--no-tags", "--no-recurse-submodules",
            f"https://github.com/{UPSTREAM}.git", f"refs/tags/{tag}")
        upstream = git("rev-parse", "FETCH_HEAD^{commit}")
        candidate = prepare(pin, tag, upstream)
        git("update-ref", "refs/heads/azerty-candidate", candidate)
        git("bundle", "create", str(Path(os.environ["RUNNER_TEMP"]) / "candidate.bundle"),
            "refs/heads/azerty-candidate", "^HEAD")

    release = f"{tag}-azerty.{pin['revision']}"
    existing = json.loads(subprocess.check_output(
        ["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/releases?per_page=100"]))
    published = any(item["tag_name"] == release and not item["draft"] for item in existing)
    needs_build = updated or not published or os.getenv("REBUILD") == "true"
    fields = dict(candidate=candidate, updated=updated, build=needs_build, published=published,
                  tag=tag, base=pin["upstreamCommit"], release=release, code=pin["versionCode"])
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        for key, value in fields.items():
            print(f"{key}={str(value).lower()}", file=out)
    print(f"Android {tag}, fork {release}, candidate {candidate}, published={published}")
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
        print(f"### Moonlight Android [{tag}](https://github.com/{UPSTREAM}/releases/tag/{tag})", file=summary)
        print(f"Révision du fork \x60{release}\x60. " +
              ("Compilation demandée." if needs_build else "Déjà publiée, aucun changement."), file=summary)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        sys.exit(f"::error::Update stopped. Check the upstream tag and patch compatibility. {error}")
