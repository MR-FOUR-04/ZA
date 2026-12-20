package mihon.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.BuildFeatures
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.TestExtension
import org.gradle.accessors.dm.LibrariesForAndroidx
import org.gradle.accessors.dm.LibrariesForCompose
import org.gradle.accessors.dm.LibrariesForKotlinx
import org.gradle.accessors.dm.LibrariesForLibs
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.provideDelegate
import org.gradle.kotlin.dsl.the
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.io.File

val Project.androidx get() = the<LibrariesForAndroidx>()
val Project.compose get() = the<LibrariesForCompose>()
val Project.kotlinx get() = the<LibrariesForKotlinx>()
val Project.libs get() = the<LibrariesForLibs>()

internal fun Project.configureAndroid(commonExtension: CommonExtension) {
    commonExtension.apply {
        // AGP 9: CommonExtension lost its block methods and defaultConfig/buildFeatures
        // entirely; configure through properties + concrete extensions (critic C2 P0-1R).
        compileSdk = AndroidConfig.COMPILE_SDK
        compileSdkMinor = AndroidConfig.COMPILE_SDK_MINOR
        buildToolsVersion = AndroidConfig.BUILD_TOOLS
        ndkVersion = AndroidConfig.NDK

        compileOptions.apply {
            sourceCompatibility = AndroidConfig.JavaVersion
            targetCompatibility = AndroidConfig.JavaVersion
            isCoreLibraryDesugaringEnabled = true
        }
    }

    // defaultConfig lives only on the concrete extensions in AGP 9.
    when (commonExtension) {
        is ApplicationExtension -> commonExtension.defaultConfig.minSdk = AndroidConfig.MIN_SDK
        is LibraryExtension -> commonExtension.defaultConfig.minSdk = AndroidConfig.MIN_SDK
        is TestExtension -> commonExtension.defaultConfig.minSdk = AndroidConfig.MIN_SDK
        else -> error("configureAndroid on unsupported extension: ${commonExtension.javaClass}")
    }

    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(AndroidConfig.JvmTarget)
            freeCompilerArgs.addAll(
                "-opt-in=kotlin.RequiresOptIn",
            )

            // Treat all Kotlin warnings as errors (disabled by default)
            // Override by setting warningsAsErrors=true in your ~/.gradle/gradle.properties
            val warningsAsErrors: String? by project
            allWarningsAsErrors.set(warningsAsErrors.toBoolean())
        }
    }

    dependencies {
        "coreLibraryDesugaring"(libs.desugar)
    }
}

internal fun Project.configureCompose(commonExtension: CommonExtension) {
    pluginManager.apply(kotlinx.plugins.compose.compiler.get().pluginId)

    // buildFeatures lives only on the concrete extensions in AGP 9 (critic C2 P0-1R).
    val buildFeatures: BuildFeatures = when (commonExtension) {
        is ApplicationExtension -> commonExtension.buildFeatures
        is LibraryExtension -> commonExtension.buildFeatures
        else -> error("configureCompose on unsupported extension: ${commonExtension.javaClass}")
    }
    buildFeatures.compose = true

    commonExtension.apply {
        dependencies {
            "implementation"(platform(compose.bom))
        }
    }

    extensions.configure<ComposeCompilerGradlePluginExtension> {
        // OptimizeNonSkippingGroups is default-on and deprecated in Kotlin 2.5 (critic C2 P2-1).

        val enableMetrics = project.providers.gradleProperty("enableComposeCompilerMetrics").orNull.toBoolean()
        val enableReports = project.providers.gradleProperty("enableComposeCompilerReports").orNull.toBoolean()

        val rootBuildDir = rootProject.layout.buildDirectory.asFile.get()
        val relativePath = projectDir.relativeTo(rootDir)

        if (enableMetrics) {
            rootBuildDir.resolve("compose-metrics").resolve(relativePath).let(metricsDestination::set)
        }

        if (enableReports) {
            rootBuildDir.resolve("compose-reports").resolve(relativePath).let(reportsDestination::set)
        }
    }
}

internal fun Project.configureTest() {
    dependencies {
        // com.android.test (macrobenchmark) may not create testRuntimeOnly (critic C2 P2-5).
        if (configurations.findByName("testRuntimeOnly") != null) {
            "testRuntimeOnly"(libs.junit.platform.launcher)
        }
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        testLogging {
            events(TestLogEvent.PASSED, TestLogEvent.SKIPPED, TestLogEvent.FAILED)
        }
    }
}

val Project.generatedBuildDir: File get() = project.layout.buildDirectory.asFile.get().resolve("generated/mihon")
