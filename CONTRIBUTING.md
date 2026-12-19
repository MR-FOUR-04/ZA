# Contributing to Verse

Thanks for your interest in contributing to Verse!

## Reporting issues and requesting features

Use [GitHub Issues](https://github.com/MR-FOUR-04/ZA/issues) — that is
the one support and discussion channel for this project. Before opening
a new issue:

- Check the [changelog](./CHANGELOG.md) to see if it is already fixed.
- Search the open issues to avoid duplicates.
- For bugs, include your Android version, device model, Verse version,
  and the steps that reproduce the problem. If the app showed a crash
  screen, its report reference helps.

Questions about building or changing the code also belong in an issue —
there is no chat server to join.

## Code contributions

Pull requests are welcome!

If you're interested in taking on
[an open issue](https://github.com/MR-FOUR-04/ZA/issues), please comment
on it so others are aware. You do not need to ask for permission nor an
assignment.

For major changes, please open an issue first to discuss what you would
like to change before writing the code.

### Prerequisites

Before you start, please note that the ability to use the following
technologies is **required** and that existing contributors will not
actively teach them to you.

- Basic [Android development](https://developer.android.com/)
- [Kotlin](https://kotlinlang.org/) and Jetpack Compose

### Tools

- JDK 17
- [Android Studio](https://developer.android.com/studio), or the Android
  SDK command-line tools with platform **37.0** installed
  (`platforms;android-37.0` — note the `.0`), Build Tools 35.0.1, and
  NDK 27.1.12297006
- Emulator or phone (arm64, Android 8.0+) with developer options enabled
  to test changes

### Building

```bash
git clone https://github.com/MR-FOUR-04/ZA.git
cd ZA
./gradlew assembleDebug
```

`./gradlew assembleRelease` builds the release variant. Verse compiles
against SDK 37.0, targets SDK 36, and supports Android 8.0 (SDK 26) and
newer on 64-bit ARM devices.

### Code style

Formatting is enforced with Spotless and ktlint (see
`buildSrc/src/main/kotlin/mihon.code.lint.gradle.kts`). Before opening a
pull request, run:

```bash
./gradlew spotlessApply
./gradlew spotlessCheck
```

`spotlessApply` fixes formatting; `spotlessCheck` must pass, as CI runs
it. Follow the surrounding code's style: official Kotlin code style,
trailing commas where the formatter puts them, and comments that explain
*why* rather than restate *what*.

### Pull request expectations

- Keep each pull request to one logical change.
- Make sure the project builds (`./gradlew assembleDebug`) and
  `spotlessCheck` passes.
- Describe what changed and how you tested it. For UI changes, say which
  screens you checked; a new user should understand every screen within
  seconds.
- If you add or change user-visible text, add the string to the i18n
  module (see Translations) — never hard-code UI text.
- Do not commit secrets, signing keys, or generated build output.

## Translations

Verse's interface strings live in this repository, in the `i18n` module
(and `i18n-aniyomi` for anime-specific strings):

- Base English strings: `i18n/src/commonMain/moko-resources/base/`
- Translations: the per-locale folders next to `base/`, covering
  67 interface languages in total

To contribute a translation, edit the `strings.xml` in your locale's
folder and open a pull request. Keep format placeholders (such as
`%1$s`) exactly as they are in the English string, and translate every
locale you can for a new string — a string that exists only in English
falls back to English for everyone else.

## Forks

Forks are allowed so long as they abide by
[the project's LICENSE](./LICENSE) (Apache License 2.0).

When creating a fork, remember to:

- To avoid confusion with Verse:
    - Change the app name
    - Change the app icon
    - Point the in-app update check at your own release channel, or
      disable it — do not ship a fork that updates itself into Verse
- To avoid installation conflicts:
    - Change the `applicationId` in
      [`app/build.gradle.kts`](./app/build.gradle.kts)
- To avoid having your data polluting Verse's services:
    - Verse has no third-party analytics or crash-reporting SDKs; its
      optional problem reports go to Verse's own backend. A fork must
      either disable problem reporting or point it at its own endpoint,
      and must not present itself as the official Verse build.
