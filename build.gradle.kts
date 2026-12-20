plugins {
    alias(kotlinx.plugins.serialization) apply false
    alias(libs.plugins.aboutLibraries) apply false
    alias(libs.plugins.moko) apply false
    alias(libs.plugins.sqldelight) apply false
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}

// xmlutil 1.0.2.1 publishes serialization-android with a single
// androidRuntimeElements variant mislabeled usage=java-api, which AGP 9
// runtime resolution rejects. Correct the runtime variant's usage and add
// the matching api variant (same dependency, no files of its own).
allprojects {
    dependencies {
        components {
            withModule("io.github.pdvrieze.xmlutil:serialization-android") {
                withVariant("androidRuntimeElements") {
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
                    }
                }
                addVariant("androidApiElements", "androidRuntimeElements") {
                    attributes {
                        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
                    }
                }
            }
        }
    }
}
