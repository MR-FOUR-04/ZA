// TorrServer (16 KB-aligned rebuild) as a library module.
//
// AGP forbids direct local .aar dependencies inside library modules, so the
// rebuilt AAR (fetched checksum-verified by .github/scripts/fetch-binaries.sh
// from the AV repository, then unpacked by that script) is consumed here as
// classes.jar + jniLibs. GPL-3.0 source: libs/torrserver-16kb-src.tar.gz in AV.
plugins {
    id("mihon.library")
}

android {
    namespace = "xyz.secozzi.torrserver"
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(files("classes.jar"))
}
