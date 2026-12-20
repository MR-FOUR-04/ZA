// mpv (in-house 16 KB-aligned rebuild against FFmpeg n8.1.3) as a library module.
//
// AGP forbids direct local .aar dependencies inside library modules, so the
// rebuilt AAR (fetched checksum-verified by .github/scripts/fetch-binaries.sh
// from the AV repository, then unpacked by that script) is consumed here as
// classes.jar + jniLibs. Source bundle: libs/aniyomi-mpv-lib-8.1-src.tar.gz in AV.
plugins {
    id("mihon.library")
}

android {
    namespace = "is.xyz.mpv"
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(files("classes.jar"))
}
