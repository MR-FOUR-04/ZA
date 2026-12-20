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
                addVariant("androidApiElements") {
                    attributes {
                        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
                        attribute(
                            TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                            objects.named(TargetJvmEnvironment.ANDROID),
                        )
                        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
                        attribute(
                            Attribute.of("org.jetbrains.kotlin.platform.type", String::class.java),
                            "androidJvm",
                        )
                    }
                    withDependenciesFrom("androidRuntimeElements")
                }
            }
        }
    }
}
