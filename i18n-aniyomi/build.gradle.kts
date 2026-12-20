import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import mihon.buildlogic.tasks.registerLocalesConfigTask
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id("mihon.library.kmp")
    kotlin("multiplatform")
    alias(libs.plugins.moko)
}

kotlin {
    androidLibrary {
        namespace = "tachiyomi.i18n.aniyomi"

        // AGP 9 KMP: Android resources are opt-in (critic C2 P1-2).
        androidResources {
            enable = true
        }

        withHostTest {
            isIncludeAndroidResources = true
        }
    }

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain {
            dependencies {
                api(libs.moko.core)
            }
        }
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
}

multiplatformResources {
    resourcesClassName.set("AYMR")
    resourcesPackage.set("tachiyomi.i18n.aniyomi")
}

val localesConfigTask = registerLocalesConfigTask()

extensions.configure<KotlinMultiplatformAndroidComponentsExtension> {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(localesConfigTask) { it.outputDir }
    }
}
