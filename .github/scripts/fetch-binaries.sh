#!/usr/bin/env bash
# Verse binary assets bootstrap.
#
# The Verse repository is text-only: the GitHub connector used to publish it
# cannot upload binary files. The 35 binary assets below (Gradle wrapper jar,
# tracker/source icons, widget previews, torrent test fixtures, native
# library AARs) are fetched
# at build time from the public AV repository (same project, same owner) and
# verified against pinned SHA-256 checksums. The build fails loudly if any
# download or checksum does not match.
set -euo pipefail

BASE="https://raw.githubusercontent.com/MR-FOUR-04/AV/main"

fetch() {
  local path="$1" expected="$2"
  mkdir -p "$(dirname "$path")"
  curl -fsSL --retry 5 --retry-all-errors --retry-delay 5 "$BASE/$path" -o "$path"
  echo "$expected  $path" | sha256sum -c -
}

# TorrServer 16 KB rebuild (MatriX.152, Go 1.27.5, NDK r30); GPL-3.0 source: libs/torrserver-16kb-src.tar.gz in AV
fetch "libs/torrserver-16kb.aar" "148d1ee1a1e1202d1bf13a4b67690c7c1e1371eea751b9357037897223f34163"
# Unpack the TorrServer AAR for the :libs:torrserver wrapper module
# (AGP rejects direct local .aar deps in library modules).
mkdir -p libs/torrserver/src/main/jniLibs/arm64-v8a
unzip -qo libs/torrserver-16kb.aar classes.jar -d libs/torrserver
unzip -qo libs/torrserver-16kb.aar "jni/arm64-v8a/*.so" -d libs/torrserver/src/main/jniLibs
mv libs/torrserver/src/main/jniLibs/jni/arm64-v8a/*.so libs/torrserver/src/main/jniLibs/arm64-v8a/
rmdir libs/torrserver/src/main/jniLibs/jni/arm64-v8a libs/torrserver/src/main/jniLibs/jni
# libarchive 3.8.11 rebuild (NDK r30); BSD/Apache source: libs/libarchive-3.8.11-src.tar.gz in AV
fetch "libs/libarchive-3.8.11.aar" "0925cf2befabee4e741ed1f560ccff7e1f635d0dbd3d2fdf4ecc5e829ce0a167"
mkdir -p libs/libarchive/src/main/jniLibs/arm64-v8a
unzip -qo libs/libarchive-3.8.11.aar classes.jar -d libs/libarchive
unzip -qo libs/libarchive-3.8.11.aar "jni/arm64-v8a/*.so" -d libs/libarchive/src/main/jniLibs
mv libs/libarchive/src/main/jniLibs/jni/arm64-v8a/*.so libs/libarchive/src/main/jniLibs/arm64-v8a/
rmdir libs/libarchive/src/main/jniLibs/jni/arm64-v8a libs/libarchive/src/main/jniLibs/jni
# QuickJS 2026-06-04 rebuild (NDK r30); MIT/Apache source: libs/quickjs-2026.06.04-src.tar.gz in AV
fetch "libs/quickjs-2026.06.04.aar" "27299a4a620801497edde42b1db5cb3bc40fe54520e78690b66e8d1314a7a013"
mkdir -p libs/quickjs/src/main/jniLibs/arm64-v8a
unzip -qo libs/quickjs-2026.06.04.aar classes.jar -d libs/quickjs
unzip -qo libs/quickjs-2026.06.04.aar "jni/arm64-v8a/*.so" -d libs/quickjs/src/main/jniLibs
mv libs/quickjs/src/main/jniLibs/jni/arm64-v8a/*.so libs/quickjs/src/main/jniLibs/arm64-v8a/
rmdir libs/quickjs/src/main/jniLibs/jni/arm64-v8a libs/quickjs/src/main/jniLibs/jni
# mpv 8.1 rebuild (mpv v0.42.0 vs FFmpeg n8.1.3, NDK r30); source: libs/aniyomi-mpv-lib-8.1-src.tar.gz in AV
fetch "libs/aniyomi-mpv-lib-8.1.aar" "747155c29c86f362345a05ed4516092ec0d19d9303fa38d69d2d343d735165cb"
# Unpack the mpv AAR for the :libs:mpv wrapper module
# (AGP rejects direct local .aar deps in library modules).
mkdir -p libs/mpv/src/main/jniLibs/arm64-v8a
unzip -qo libs/aniyomi-mpv-lib-8.1.aar classes.jar -d libs/mpv
unzip -qo libs/aniyomi-mpv-lib-8.1.aar "jni/arm64-v8a/*.so" -d libs/mpv/src/main/jniLibs
mv libs/mpv/src/main/jniLibs/jni/arm64-v8a/*.so libs/mpv/src/main/jniLibs/arm64-v8a/
rmdir libs/mpv/src/main/jniLibs/jni/arm64-v8a libs/mpv/src/main/jniLibs/jni
# Load-bearing: res + assets (PlayerActivity.copyAssets copies
# subfont.ttf + cacert.pem from APK assets; tls-ca-file uses cacert)
unzip -qo libs/aniyomi-mpv-lib-8.1.aar "res/*" "assets/*" -d libs/mpv/src/main
# Spotless XML format requires a final newline; the AAR's values.xml lacks one.
find libs/mpv/src/main/res -name "*.xml" -exec sh -c '[ -n "$(tail -c 1 "$1")" ] && echo >> "$1"' _ {} \;
fetch ".github/assets/logo.png" "ecc6db7217cfde6e791d59f02699114b910dc4c2aa5c07d1d1c3b97916ddadb8"
fetch ".idea/icon.png" "89706dd42584e4803bf80abe1878538604f55cdefc305b1a355bc432c97f0b45"
fetch "app/src/debug/ic_launcher-playstore.png" "9b2006aa364726cdcf8997174e325c0746f96671a6de3f077534d8e2ed29baa2"
fetch "app/src/main/res/drawable-nodpi/ic_manga_updates.webp" "7ec84b964313ad5443d3bb01e384dfc5146d40411a2e1d3e83cebfaffe0f0441"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_anilist.webp" "f7d91f39d1309ca65d8b0c9a087085c171166ff2eb2d4ff0949d7f92597a6bc1"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_bangumi.webp" "ce5f9d9d21b59a345893586f4b411d9ed79209a260f01f4d34d94534843b7bb1"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_jellyfin.webp" "19c91f28e52178b2eae0d654f479eeded87997e783b9da5eeffa12d527c11489"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_kavita.webp" "815abd9f2a051129d185674e8d7f5da379e40f4ca7bf7ca7149c6e272166ae29"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_kitsu.webp" "f2f8ad24fd517cc3aa31bdcf49660e9b5df12d4382b5f5b908048833340a2540"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_komga.webp" "0539732ae1cd7a25dabf22a082a190db44cb758f574de57e768526d9154a4737"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_mal.webp" "9e2eb962df87801e8bea9eba15ff12ebdfbf9013cc49750e107a89c5f925ef76"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_shikimori.webp" "de2f07e4cf2bca0d6bfc0e793fce554b4dae884a60bc6fa3094a83524ff796f7"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_simkl.webp" "c67c5dbdae73e65c4b8e4834ada4a130dcd8821e7ef44683fae9d66cb8c2715a"
fetch "app/src/main/res/drawable-nodpi/ic_tracker_suwayomi.webp" "865d581bf162b709455a188537d95167a3e03bbfd1b2eb6d0c8f2aa1e14843f1"
fetch "app/src/main/res/mipmap-hdpi/ic_default_source.webp" "e96d2783af8cda51733c29f922ae8fd2defc6b3c78ba8024cb57251c671e3864"
fetch "app/src/main/res/mipmap-hdpi/ic_local_source.webp" "e96d2783af8cda51733c29f922ae8fd2defc6b3c78ba8024cb57251c671e3864"
fetch "app/src/main/res/mipmap-mdpi/ic_default_source.webp" "ed41e033991bab42936c51c554147e42310c7cdd84aa7b1aff3535e1b6b266b4"
fetch "app/src/main/res/mipmap-mdpi/ic_local_source.webp" "ed41e033991bab42936c51c554147e42310c7cdd84aa7b1aff3535e1b6b266b4"
fetch "app/src/main/res/mipmap-xhdpi/ic_default_source.webp" "9651105ad52c0efe335da260b38ba12fd96f4b95c42d84ff3224b74645371e73"
fetch "app/src/main/res/mipmap-xhdpi/ic_local_source.webp" "9651105ad52c0efe335da260b38ba12fd96f4b95c42d84ff3224b74645371e73"
fetch "app/src/main/res/mipmap-xxhdpi/ic_default_source.webp" "be7e7da5f7e8220817fb4a1570cf99c943c674e2b44a63b22dc2559f05cf044d"
fetch "app/src/main/res/mipmap-xxhdpi/ic_local_source.webp" "be7e7da5f7e8220817fb4a1570cf99c943c674e2b44a63b22dc2559f05cf044d"
fetch "app/src/main/res/mipmap-xxxhdpi/ic_default_source.webp" "6d0678196d3ea72eeca46204be808d7fcc0ceaa3b25d3a5074163e9e5a487416"
fetch "app/src/main/res/mipmap-xxxhdpi/ic_local_source.webp" "6d0678196d3ea72eeca46204be808d7fcc0ceaa3b25d3a5074163e9e5a487416"
fetch "core/common/src/test/resources/aniyomi/core/common/torrent/test-torrent-directory.torrent" "4d00df7310fd2a9eabe8ea4c8169c8ff6697e09f88a031912587516a3114f09c"
fetch "core/common/src/test/resources/aniyomi/core/common/torrent/test-torrent-file.torrent" "786de5e7aa30cbdd6d0b0d7b21afc4eac7348eeb2a2cf06c1a1965cdd283ef6b"
fetch "fastlane/metadata/android/en-US/images/icon.png" "ffbb645cae3c908f173cef2328738a30bef899b6a4b0d8b4b4ef8f7c4fcc1138"
fetch "gradle/wrapper/gradle-wrapper.jar" "621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8"
fetch "presentation-widget/src/main/res/drawable-nodpi/updates_grid_coverscreen_widget_preview.webp" "53a715b20c2e1e114db24b32ffa4764ca4d2991e7d8da2796270961419a97ef9"
fetch "presentation-widget/src/main/res/drawable-nodpi/updates_grid_widget_preview.webp" "9c1b0594c6aca3d915aa528d9d52d0c2b4c1c36ceaa08b2aef585caf6599b8f0"

fetch "app/src/main/baseline-prof.txt" "608cfcf26e79d43b6616e7fd027864877a977448e1bc72961216fea90fb1836b"

# The text-only publishing route drops the executable bit on gradlew;
# restore it so ./gradlew can run in CI.
chmod +x gradlew

echo "All 35 fetched assets verified."
