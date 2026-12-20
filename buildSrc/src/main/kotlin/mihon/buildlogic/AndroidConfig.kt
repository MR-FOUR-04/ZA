package mihon.buildlogic

import org.gradle.api.JavaVersion as GradleJavaVersion
import org.jetbrains.kotlin.gradle.dsl.JvmTarget as KotlinJvmTarget

object AndroidConfig {
    // compileSdk 37.1 is required by Compose 1.13.1 (AAR minCompileMinorSdk=1)
    // and Coil 3.7.0 (AAR minCompileSdk=37.1); AGP 9.5.3 officially supports
    // API 37.1, so no suppression property is needed. Target stays 36.
    const val COMPILE_SDK = 37
    const val COMPILE_SDK_MINOR = 1
    const val TARGET_SDK = 36
    const val MIN_SDK = 26
    const val NDK = "30.0.16248370"
    const val BUILD_TOOLS = "36.0.0"

    // https://youtrack.jetbrains.com/issue/KT-66995/JvmTarget-and-JavaVersion-compatibility-for-easier-JVM-version-setup
    val JavaVersion = GradleJavaVersion.VERSION_17
    val JvmTarget = KotlinJvmTarget.JVM_17
}
