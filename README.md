# Moonlight AZERTY Patch

[![Tests Android](https://github.com/valoche-68/moonlight-azerty-patch/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/valoche-68/moonlight-azerty-patch/actions/workflows/ci.yml)
[![Suivi de Moonlight Android](https://github.com/valoche-68/moonlight-azerty-patch/actions/workflows/releases.yml/badge.svg?branch=main)](https://github.com/valoche-68/moonlight-azerty-patch/actions/workflows/releases.yml)
[![Licence GPLv3](https://img.shields.io/badge/licence-GPLv3-blue)](LICENSE.txt)

Vous tapez `azerty` sur l’écran de votre téléphone et le PC affiche `qwerty` ? Cette édition de **Moonlight pour Android** corrige la saisie du clavier tactile lorsque le PC distant utilise la disposition **Français (AZERTY classique)**.

**[Télécharger Moonlight.apk](https://github.com/valoche-68/moonlight-azerty-patch/releases/latest/download/Moonlight.apk)** · [Somme SHA-256](https://github.com/valoche-68/moonlight-azerty-patch/releases/latest/download/Moonlight.apk.sha256) · [Toutes les versions](https://github.com/valoche-68/moonlight-azerty-patch/releases)

Il s’agit d’un fork communautaire non officiel de [moonlight-stream/moonlight-android](https://github.com/moonlight-stream/moonlight-android). Le nom affiché sur Android reste **Moonlight**. Aucun accès root n’est nécessaire.

## Installation et premier essai

1. Ouvrez `Moonlight.apk` sur Android et installez l’application. Si vous avez déjà cette édition, choisissez **Mettre à jour**.
2. Ouvrez **Moonlight** et appairez votre PC si nécessaire. Sur le PC, vérifiez que le français AZERTY est actif dans la fenêtre où vous allez écrire.
3. Dans **Paramètres d’entrée → Clavier tactile AZERTY**, laissez la case cochée. Elle est activée par défaut.
4. Lancez une session de bureau et ouvrez un éditeur de texte sur le PC. Touchez brièvement l’écran avec trois doigts pour faire apparaître le clavier Android.
5. Tapez la ligne suivante à la main. Le texte sur le PC doit être identique.

```text
azerty AZERTY qQ wW mM éèçàù 0123456789 ,;:!?
```

> **Deux icônes Moonlight ?** L’application officielle (`com.limelight`) et cette édition (`com.limelight.azerty`) peuvent cohabiter. Leurs réglages et leurs appairages sont indépendants. La présence de l’option **Clavier tactile AZERTY** permet de reconnaître cette édition.

## Comportement du clavier

Le correctif traduit les caractères tapés à l’écran en positions de touches attendues par un PC français. Il tient compte des majuscules, des chiffres et de la ponctuation. Les claviers physiques conservent le comportement de Moonlight.

- **A et Q restent inversés sous Windows avec Sunshine** — si vous avez modifié [la transmission des codes physiques](https://github.com/LizardByte/Sunshine/blob/master/docs/configuration.md#always_send_scancodes), essayez sa valeur par défaut `always_send_scancodes = enabled`.
- **PC en QWERTY** — décochez l’option et relancez la session. Le réglage s’applique à tous les PC associés.
- **AZERTY belge ou français AFNOR** — certaines touches, en particulier les symboles, peuvent différer.
- **Texte collé et caractères sans touche directe** — Moonlight utilise son canal de texte Unicode. Le résultat dépend du serveur et de l’application distante. Certains jeux acceptent uniquement des événements de touches.

[Signaler un problème de saisie](https://github.com/valoche-68/moonlight-azerty-patch/issues/new/choose) · [Documentation de Moonlight](https://github.com/moonlight-stream/moonlight-docs/wiki)

## Suivi des versions

Le [workflow de mise à jour](.github/workflows/releases.yml) vérifie chaque jour à **6 h, heure de Paris**, la [dernière version stable de Moonlight Android](https://github.com/moonlight-stream/moonlight-android/releases/latest). GitHub peut décaler le démarrage.

Lorsqu’une nouvelle version sort, [le script de mise à jour](azerty/update.py) récupère son code et réapplique les changements Android par fusion à trois voies. Il conserve l’historique du projet d’origine. La [compilation et les tests](.github/workflows/ci.yml) s’exécutent sur la révision obtenue. Un conflit, un échec de compilation ou un test en échec bloque la mise à jour de `main`.

La branche `main` contient les sources validées. La page **Releases** distribue uniquement les APK signés. Après les tests, un exécuteur GitHub Actions distinct vérifie l’identité de l’application, signe automatiquement l’APK et publie le fichier avec sa somme SHA-256. Les mises à jour conservent le même certificat de signature. La [référence de la version](azerty/release.properties) indique la base exacte du correctif. Un [relevé mensuel](https://github.com/valoche-68/moonlight-azerty-patch/blob/status/latest.json) est conservé à part.

L’empreinte SHA-256 du **certificat de signature** est `c5d9d71fb6e65db1ae9cb4dcd296cb4a81132b72fb28ecb33465af7e4af00001`. Elle reste identique entre les versions, alors que la somme de contrôle du fichier APK change.

## Compiler et tester

Utilisez un JDK 25, le SDK Android 37 et le NDK indiqué dans [app/build.gradle](app/build.gradle). Définissez `ANDROID_HOME` ou indiquez `sdk.dir` dans un fichier `local.properties`. Acceptez les licences Android et initialisez les sous-modules.

```bash
git clone --recurse-submodules https://github.com/valoche-68/moonlight-azerty-patch.git
cd moonlight-azerty-patch
./gradlew :app:assembleNonRootDebug
```

L’APK de débogage se trouve dans `app/build/outputs/apk/nonRoot/debug/`. Il s’installe séparément sous `com.limelight.azerty.debug`. Pour exécuter les tests, utilisez Python 3.11 ou supérieur et démarrez un émulateur Android 14.

```bash
python3 -B -m unittest discover -s azerty -v
./gradlew :app:lintNonRootDebug :app:connectedNonRootDebugAndroidTest
```

Les [tests du clavier](app/src/androidTest/java/com/limelight/SoftKeyboardTest.java) vérifient les événements envoyés par Android avec une simulation de la disposition française. Un essai en streaming reste utile pour vérifier le comportement du serveur et du jeu utilisés.

## Crédits et licence

[Moonlight pour Android](https://github.com/moonlight-stream/moonlight-android) permet de diffuser le bureau et les jeux d’un PC avec [Sunshine](https://github.com/LizardByte/Sunshine) ou NVIDIA GameStream. Le projet a été lancé à MHacks par des étudiants de Case Western Reserve University. Merci à [Cameron Gutman](https://github.com/cgutman), [Diego Waxemberg](https://github.com/dwaxemberg), [Aaron Neyer](https://github.com/Aaronneyer), [Andrew Hennessy](https://github.com/yetanothername) et à tous les contributeurs du projet d’origine.

Ce fork et ses modifications sont distribués sous [licence GNU GPL v3](LICENSE.txt).
