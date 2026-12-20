// QuickJS (in-house rebuild: bellard QuickJS 2026-06-04 core) as a library module.
//
// AGP forbids direct local .aar dependencies inside library modules, so the
// rebuilt AAR (fetched checksum-verified by .github/scripts/fetch-binaries.sh
// from the AV repository, then unpacked by that script) is consumed here as
// classes.jar + jniLibs. Source bundle: libs/quickjs-2026.06.04-src.tar.gz in AV.
plugins {
    id("mihon.library")
}

android {
    namespace = "app.cash.quickjs"
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(files("classes.jar"))
}
