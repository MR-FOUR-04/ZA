<div align="center">

<img src="./app/src/main/res/drawable-nodpi/ic_launcher_foreground.png" alt="Verse icon" title="Verse icon" width="96"/>

# Verse

### One free Android app for anime, manga, and manhwa.

Read and watch from sources you add yourself — with a library, downloads
for offline use, and an interface built to be understood in seconds.

[![CI](https://img.shields.io/github/actions/workflow/status/MR-FOUR-04/ZA/build_push.yml?labelColor=27303D)](https://github.com/MR-FOUR-04/ZA/actions/workflows/build_push.yml)
[![License: Apache-2.0](https://img.shields.io/github/license/MR-FOUR-04/ZA?labelColor=27303D&color=818cf8)](/LICENSE)
[![GitHub downloads](https://img.shields.io/github/downloads/MR-FOUR-04/ZA/total?label=downloads&labelColor=27303D&color=0D1117&logo=github&logoColor=FFFFFF&style=flat)](https://github.com/MR-FOUR-04/ZA/releases)

</div>

## Download

Get Verse from the official download page: **https://asgardverse.com**

The same signed APK is published on GitHub Releases. The direct link to
the latest build is:

https://github.com/MR-FOUR-04/ZA/releases/download/latest/asgardverse.apk

*Requires Android 8.0 or higher on a 64-bit ARM (arm64-v8a) device.*

Verse is distributed only through the official site and this repository's
releases — it is not on Google Play or any other app store. If you got a
Verse APK from somewhere else, replace it with the official one above.
Updates arrive inside the app: when a new version is available, Verse
offers it and Android asks you to confirm the install once.

## What Verse is

Verse is a free, open-source reader and player for anime, manga, and
manhwa. It ships with **no content of its own**: everything you read or
watch comes from sources and extensions that you add, or from files on
your device. Verse is not affiliated with any content provider.

## Features

* Anime, manga, and manhwa in one app, with one library.
* A simple four-tab home — Home, Discover, Library, Profile — with a
  guided first run that starts by asking your language.
* 67 interface languages.
* A configurable reader with multiple viewers, reading directions, and
  per-series settings.
* A configurable video player built on mpv, with subtitles, gestures,
  picture-in-picture, and external-player support.
* Downloads for offline reading and watching, with scheduled library
  updates for new chapters and episodes.
* Categories to organize your library, plus local backups you can keep
  wherever you like.
* Tracker support for services such as MyAnimeList, AniList, Kitsu,
  MangaUpdates, Shikimori, Simkl, and Bangumi.
* Local reading and watching of content stored on your device.
* Light and dark themes.

## Building from source

You need:

* JDK 17
* The Android SDK with platform **37.0** installed
  (`platforms;android-37.0` — note the `.0`; the package is not named
  `android-37`), Build Tools 35.0.1, and NDK 27.1.12297006
* An arm64 Android 8.0+ device or emulator to run it

Verse compiles against SDK 37.0 and targets SDK 36; the minimum is
SDK 26 (Android 8.0).

```bash
git clone https://github.com/MR-FOUR-04/ZA.git
cd ZA
./gradlew assembleDebug
```

`assembleDebug` produces a runnable debug APK you can install and
run right away. `./gradlew assembleRelease` builds the release
variant, but its output is **unsigned** unless you configure your
own release signing — an unsigned APK cannot be installed as-is,
and it is never the official signed build. Official builds come
only from the download links above.

## Contributing

Bug reports and feature requests go to
[GitHub Issues](https://github.com/MR-FOUR-04/ZA/issues). Before opening
a new one, check the [changelog](./CHANGELOG.md) and the already-open
issues.

Pull requests are welcome. For major changes, please open an issue first
to discuss what you would like to change. See the
[contributing guide](./CONTRIBUTING.md) and the
[code of conduct](./CODE_OF_CONDUCT.md).

## Credits

Verse is built on the open-source Aniyomi/Mihon lineage — thank you to those projects and their contributors.

## Disclaimer

The developer(s) of this application do not have any affiliation with
the content providers available through user-added sources, and this
application hosts zero content.

## License

Verse is licensed under the Apache License, Version 2.0. See
[LICENSE](./LICENSE) for the full text.

<pre>
Copyright © 2015 Javier Tomás
Copyright © 2024 Mihon Open Source Project
Copyright © 2024 Aniyomi Open Source Project

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
</pre>
