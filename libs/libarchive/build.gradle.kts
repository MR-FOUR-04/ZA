// libarchive (in-house rebuild: libarchive C 3.8.11) as a library module.
//
// AGP forbids direct local .aar dependencies inside library modules, so the
// rebuilt AAR (fetched checksum-verified by .github/scripts/fetch-binaries.sh
// from the AV repository, then unpacked by that script) is consumed here as
// classes.jar + jniLibs. Source bundle: libs/libarchive-3.8.11-src.tar.gz in AV.
plugins {
    id("mihon.library")
}

android {
    namespace = "me.zhanghai.android.libarchive"
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(files("classes.jar"))
}
