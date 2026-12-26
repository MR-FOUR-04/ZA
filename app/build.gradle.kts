import mihon.buildlogic.Config
import mihon.buildlogic.getBuildTime
import mihon.buildlogic.getCommitCount
import mihon.buildlogic.getGitSha
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.util.Base64

plugins {
    id("mihon.android.application")
    id("mihon.android.application.compose")
    kotlin("plugin.serialization")
    alias(libs.plugins.aboutLibraries)
}

android {
    namespace = "eu.kanade.tachiyomi"

    defaultConfig {
        applicationId = "com.asgardverse"

        // CI passes -PverseVersionCode so every published build can update the last one.
        versionCode = (findProperty("verseVersionCode") as String?)?.toIntOrNull() ?: 132
        versionName = "0.18.2.1"

        buildConfigField("String", "COMMIT_COUNT", "\"${getCommitCount()}\"")
        buildConfigField("String", "COMMIT_SHA", "\"${getGitSha()}\"")
        buildConfigField("String", "BUILD_TIME", "\"${getBuildTime(useLastCommitTime = false)}\"")
        buildConfigField("boolean", "UPDATER_ENABLED", "${Config.enableUpdater}")

        // Verse Launch-2 backend (empty = offline mode; social UI stays hidden).
        val verseBackendUrl = (findProperty("verseBackendUrl") as String?) ?: ""
        val verseGoogleWebClientId = (findProperty("verseGoogleWebClientId") as String?) ?: ""
        buildConfigField("String", "VERSE_BACKEND_URL", "\"$verseBackendUrl\"")
        buildConfigField("String", "VERSE_GOOGLE_WEB_CLIENT_ID", "\"$verseGoogleWebClientId\"")

        // Put these fields in acra.properties
        // val acraProperties = Properties()
        // rootProject.file("acra.properties")
        //     .takeIf { it.exists() }
        //     ?.let { acraProperties.load(FileInputStream(it)) }
        // val acraUri = acraProperties.getProperty("ACRA_URI", "")
        // val acraLogin = acraProperties.getProperty("ACRA_LOGIN", "")
        // val acraPassword = acraProperties.getProperty("ACRA_PASSWORD", "")
        // buildConfigField("String", "ACRA_URI", "\"$acraUri\"")
        // buildConfigField("String", "ACRA_LOGIN", "\"$acraLogin\"")
        // buildConfigField("String", "ACRA_PASSWORD", "\"$acraPassword\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        val debug by getting {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-${getCommitCount()}"
            isPseudoLocalesEnabled = true
        }
        val release by getting {
            isMinifyEnabled = Config.enableCodeShrink
            isShrinkResources = Config.enableCodeShrink

            proguardFiles("proguard-android-optimize.txt", "proguard-rules.pro")

            buildConfigField("String", "BUILD_TIME", "\"${getBuildTime(useLastCommitTime = true)}\"")
        }

        val commonMatchingFallbacks = listOf(release.name)

        create("preview") {
            initWith(release)

            applicationIdSuffix = ".debug"

            versionNameSuffix = debug.versionNameSuffix
            signingConfig = debug.signingConfig

            matchingFallbacks.addAll(commonMatchingFallbacks)

            buildConfigField("String", "BUILD_TIME", "\"${getBuildTime(useLastCommitTime = false)}\"")
        }
        create("benchmark") {
            initWith(release)

            isDebuggable = false
            isProfileable = true
            versionNameSuffix = "-benchmark"
            applicationIdSuffix = ".benchmark"

            signingConfig = debug.signingConfig

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }
    }

    sourceSets {
        getByName("preview").res.srcDirs("src/debug/res")
        getByName("benchmark").res.srcDirs("src/debug/res")
    }

    splits {
        abi {
            isEnable = true
            isUniversalApk = true
            reset()
            include("arm64-v8a")
        }
    }

    packaging {
        jniLibs {
            keepDebugSymbols += listOf(
                "libandroidx.graphics.path",
                "libarchive-jni",
                "libavcodec",
                "libavdevice",
                "libavfilter",
                "libavformat",
                "libavutil",
                "libconscrypt_jni",
                "libc++_shared",
                "libffmpegkit_abidetect",
                "libffmpegkit",
                "libimagedecoder",
                "liblibrary",
                "libmpv",
                "libplayer",
                "libquickjs",
                "libsqlite3x",
                "libswresample",
                "libswscale",
                "libtorrserver",
            )
                .map { "**/$it.so" }
        }
        resources {
            excludes += setOf(
                "kotlin-tooling-metadata.json",
                "LICENSE.txt",
                "META-INF/**/*.properties",
                "META-INF/**/LICENSE.txt",
                "META-INF/*.properties",
                "META-INF/*.version",
                "META-INF/**/*.MF",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/NOTICE",
                "META-INF/README.md",
            )
        }
    }

    dependenciesInfo {
        includeInApk = Config.includeDependencyInfo
        includeInBundle = Config.includeDependencyInfo
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=coil3.annotation.ExperimentalCoilApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
            "-opt-in=kotlinx.coroutines.InternalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

dependencies {
    implementation(projects.i18n)
    implementation(projects.i18nAniyomi)
    implementation(projects.core.archive)
    implementation(projects.core.common)
    implementation(projects.coreMetadata)
    implementation(projects.sourceApi)
    implementation(projects.sourceLocal)
    implementation(projects.data)
    implementation(projects.domain)
    implementation(projects.presentationCore)
    implementation(projects.presentationWidget)

    // Compose
    implementation(compose.activity)
    implementation(compose.foundation)
    implementation(compose.material3.core)
    implementation(compose.material.icons)
    implementation(compose.animation)
    implementation(compose.animation.graphics)
    debugImplementation(compose.ui.tooling)
    implementation(compose.ui.tooling.preview)
    implementation(compose.ui.util)

    implementation(androidx.interpolator)

    implementation(androidx.paging.runtime)
    implementation(androidx.paging.compose)

    implementation(libs.bundles.sqlite)

    implementation(kotlinx.reflect)
    implementation(kotlinx.immutables)

    implementation(platform(kotlinx.coroutines.bom))
    implementation(kotlinx.bundles.coroutines)

    // AndroidX libraries
    implementation(androidx.annotation)
    implementation(androidx.appcompat)
    implementation(androidx.biometric)
    implementation(androidx.constraintlayout)
    implementation(aniyomilibs.compose.constraintlayout)
    implementation(androidx.corektx)
    implementation(androidx.splashscreen)
    implementation(androidx.recyclerview)
    implementation(androidx.viewpager)
    implementation(androidx.profileinstaller)
    implementation(aniyomilibs.mediasession)

    implementation(androidx.bundles.lifecycle)

    // Verse Google sign-in (Credential Manager)
    implementation(libs.credentials.core)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)
    // On-device OCR for chapter translation (bundled models, offline)
    implementation(libs.mlkit.text.latin)
    implementation(libs.mlkit.text.korean)
    implementation(libs.mlkit.text.japanese)
    implementation(libs.mlkit.text.chinese)
    implementation(libs.mlkit.text.devanagari)
    // On-device colorize/upscale inference (model pack downloaded separately;
    // the arm64-only split above keeps other ABIs' native libs out of the APK)
    implementation(libs.onnxruntime.android)

    // Job scheduling
    implementation(androidx.workmanager)

    // RxJava
    implementation(libs.rxjava)

    // Networking
    implementation(libs.bundles.okhttp)
    implementation(libs.okio)
    implementation(libs.conscrypt.android) // TLS 1.3 support for Android < 10

    // Data serialization (JSON, protobuf, xml)
    implementation(kotlinx.bundles.serialization)

    // HTML parser
    implementation(libs.jsoup)

    // Disk
    implementation(libs.unifile)

    // Preferences
    implementation(libs.preferencektx)

    // Dependency injection
    implementation(libs.injekt)

    // Image loading
    implementation(platform(libs.coil.bom))
    implementation(libs.bundles.coil)
    implementation(libs.subsamplingscaleimageview) {
        // SSIV still declares the retired tachiyomiorg image-decoder (4KB-aligned .so);
        // its tachiyomi.decoder API is provided by the core/common shim over
        // ca.mpreg:imagedecoder instead.
        exclude(module = "image-decoder")
    }
    implementation(libs.image.decoder)

    // UI libraries
    implementation(libs.material)
    implementation(libs.flexible.adapter.core)
    implementation(libs.photoview)
    implementation(libs.directionalviewpager) {
        exclude(group = "androidx.viewpager", module = "viewpager")
    }
    implementation(libs.bundles.richtext)
    implementation(libs.aboutLibraries.compose)
    implementation(libs.bundles.voyager)
    implementation(libs.compose.materialmotion)
    implementation(libs.swipe)
    implementation(libs.compose.webview)
    implementation(libs.compose.grid)
    implementation(libs.reorderable)

    // Logging
    implementation(libs.logcat)
    implementation(libs.startapp)

    // Shizuku
    implementation(libs.bundles.shizuku)

    // Tests
    testImplementation(libs.bundles.test)

    // For detecting memory leaks; see https://square.github.io/leakcanary/
    implementation(libs.leakcanary.plumber)

    testImplementation(kotlinx.coroutines.test)

    // mpv-android (in-house rebuild against FFmpeg n8.1.3, fetched from AV; see fetch-binaries.sh)
    implementation(projects.libs.mpv)
    // FFmpeg-kit
    implementation(aniyomilibs.ffmpeg.kit)
    implementation(aniyomilibs.arthenica.smartexceptions)
    // TorrServer (16 KB-aligned rebuild, fetched from AV; see fetch-binaries.sh)
    implementation(project(":libs:torrserver"))
    // seeker seek bar
    implementation(aniyomilibs.seeker)
    // true type parser
    implementation(aniyomilibs.truetypeparser)
}

androidComponents {
    beforeVariants { variantBuilder ->
        // The benchmark buildType is disabled for the app (the macrobenchmark
        // module benchmarks the release build via matchingFallbacks).
        variantBuilder.enable = variantBuilder.buildType != "benchmark"
    }

    onVariants { variant ->
        val generateShortcuts = tasks.register<GenerateShortcutsTask>(
            "generate${variant.name.replaceFirstChar { it.uppercase() }}Shortcuts",
        ) {
            templateFile.set(layout.projectDirectory.file("shortcuts.xml"))
            applicationId.set(variant.applicationId)
            outputDir.set(layout.buildDirectory.dir("generated/shortcuts/${variant.name}/res"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(generateShortcuts) { it.outputDir }

        val generateLauncherIcon = tasks.register<GenerateLauncherIconTask>(
            "generate${variant.name.replaceFirstChar { it.uppercase() }}LauncherIcon",
        ) {
            encodedFile.set(
                layout.projectDirectory.file("icon/ic_verse_launcher_foreground.png.b64"),
            )
            outputDir.set(layout.buildDirectory.dir("generated/launcherIcon/${variant.name}/res"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(generateLauncherIcon) { it.outputDir }
    }
}

// The golden winged-V launcher artwork (owner-chosen design 3, 2026-12-25)
// is stored base64-encoded because the push channel used for this repo
// rejects binary files; decode it into a generated drawable at build time.
abstract class GenerateLauncherIconTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val encodedFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val encoded = encodedFile.get().asFile.readText().filterNot { it.isWhitespace() }
        val bytes = Base64.getDecoder().decode(encoded)
        outputDir.file("drawable-nodpi/ic_verse_launcher_foreground.png").get().asFile.apply {
            parentFile.mkdirs()
            writeBytes(bytes)
        }
    }
}

// Generates res/xml/shortcuts.xml per variant from the shortcuts.xml
// template, injecting android:targetPackage=<variant applicationId> into
// every <intent> element (replaces the android-shortcut-gradle plugin).
abstract class GenerateShortcutsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val templateFile: RegularFileProperty

    @get:Input
    abstract val applicationId: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val appId = applicationId.get()
        val content = templateFile.get().asFile.readText()
            .replace(Regex("<intent(?=[\\s>])"), "<intent android:targetPackage=\"$appId\"")
        outputDir.file("xml/shortcuts.xml").get().asFile.apply {
            parentFile.mkdirs()
            writeText(content)
        }
    }
}

// Init-order crash gate (Verse prevention program, 2026-12-19): fails the
// build if any class touches a property before its declaration point in
// construction-reachable code — the defect class that crashed v1142.
// Runs as part of assembleRelease so CI enforces it without workflow edits.
val checkInitOrder = tasks.register<Exec>("checkInitOrder") {
    group = "verification"
    description = "Fails on init-order crash patterns (property used before declaration)."
    val root = rootProject.projectDir
    workingDir = root
    commandLine(
        "python3",
        "tools/check-init-order.py",
        "app/src/main/java",
        "domain/src/main/java",
        "data/src/main/java",
        "core/common/src/main/java",
        "presentation-core/src/main/java",
        "presentation-widget/src/main/java",
        "core-metadata/src/main/java",
        "source-api/src/commonMain/kotlin",
        "source-api/src/androidMain/kotlin",
        "source-local/src/commonMain/kotlin",
        "source-local/src/androidMain/kotlin",
        "i18n/src/commonMain",
        "i18n-aniyomi/src/commonMain",
        "core/archive/src/main/kotlin",
        "macrobenchmark/src/main/java",
    )
    inputs.dir(file("$root/tools"))
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
    dependsOn(checkInitOrder)
}
