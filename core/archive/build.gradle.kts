plugins {
    id("mihon.library")
    kotlin("plugin.serialization")
}

android {
    namespace = "mihon.core.archive"
}

dependencies {
    implementation(libs.jsoup)
    implementation(projects.libs.libarchive)
    implementation(libs.unifile)
}
