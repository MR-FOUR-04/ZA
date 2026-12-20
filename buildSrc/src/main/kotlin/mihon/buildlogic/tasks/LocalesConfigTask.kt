package mihon.buildlogic.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register

private val emptyResourcesElement = "<resources>\\s*</resources>|<resources\\s*/>".toRegex()

/**
 * Generates `xml/locales_config.xml` (the per-app language picker config)
 * from the moko-resources `strings.xml` files that carry translations.
 *
 * Wired into the Android variant sources via
 * `variant.sources.res.addGeneratedSourceDirectory(task) { it.outputDir }`,
 * so the generated res directory is merged by AGP like any other res source.
 */
@CacheableTask
abstract class LocalesConfigTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val stringsFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val locales = stringsFiles.files
            .filterNot { it.readText().contains(emptyResourcesElement) }
            .map {
                it.parentFile.name
                    .replace("base", "en")
                    .replace("-r", "-")
                    .replace("+", "-")
            }
            .sorted()
            .joinToString("\n") { "|   <locale android:name=\"$it\"/>" }

        val content = """
        |<?xml version="1.0" encoding="utf-8"?>
        |<locale-config xmlns:android="http://schemas.android.com/apk/res/android">
        $locales
        |</locale-config>
        """.trimMargin()

        outputDir.file("xml/locales_config.xml").get().asFile.apply {
            parentFile.mkdirs()
            writeText(content)
        }
    }
}

fun Project.registerLocalesConfigTask(): TaskProvider<LocalesConfigTask> {
    return tasks.register<LocalesConfigTask>("generateLocalesConfig") {
        stringsFiles.from(
            fileTree("$projectDir/src/commonMain/moko-resources/").matching {
                include("**/strings.xml")
            },
        )
        outputDir.set(layout.buildDirectory.dir("generated/mihon/android/res"))
    }
}
