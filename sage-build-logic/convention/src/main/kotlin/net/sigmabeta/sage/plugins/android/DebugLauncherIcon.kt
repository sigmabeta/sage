package net.sigmabeta.sage.plugins.android

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/** The only build type whose launcher icon is striped. */
const val STRIPED_BUILD_TYPE = "debug"

/** The files read as launcher icons, in a resource directory. Those that are no adaptive icon are left alone. */
private const val LAUNCHER_ICON_FILES = "mipmap-anydpi*/ic_launcher*.xml"

/**
 * A version qualifier that says nothing about an adaptive icon, which needs API 26. AGP adds one to a library's
 * folders: an app's `mipmap-anydpi` and a library's `mipmap-anydpi-v4` are the same, and generating both is an error.
 */
private val IMPLIED_VERSION = Regex("-v(\\d|1\\d|2[0-5])$")

/** AGP's artifact type for a library's resource directory. */
private const val ANDROID_RESOURCES = "android-res"

/** `generateDebugLauncherIconStripes` for the `debug` variant. */
fun launcherIconStripesTaskName(variantName: String): String =
    "generate" + variantName.replaceFirstChar(Char::uppercaseChar) + "LauncherIconStripes"

/** Writes a striped copy of each of the app's adaptive launcher icons, which replaces the original in the APK. */
@CacheableTask
abstract class GenerateLauncherIconStripes : DefaultTask() {
    /** The [LAUNCHER_ICON_FILES] of the app, then of its libraries. The first of two for one icon wins, as in AGP. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val launcherIcons: ConfigurableFileCollection

    /** A resource directory that holds nothing but the generated files. */
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val output = outputDirectory.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        val striped = launcherIcons.files
            .distinctBy { it.parentFile.name.replace(IMPLIED_VERSION, "") to it.name }
            .count { stripe(it, output) }
        if (striped > 0) write(output, "drawable", DEBUG_STRIPES_DRAWABLE, debugStripesVector())
    }

    /** Whether [file] is an adaptive icon, whose striped copy is now in [output]. */
    private fun stripe(file: File, output: File): Boolean {
        val backgroundName = "sage_debug_${file.nameWithoutExtension}_background"
        val striped = stripeAdaptiveIcon(file.readText(), backgroundName) ?: return false
        val folder = file.parentFile.name
        write(output, folder, file.nameWithoutExtension, striped.icon)
        // The icon's own qualifiers, so that two versions of one icon keep their own backgrounds.
        write(output, folder.replaceFirst("mipmap", "drawable"), backgroundName, striped.background)
        return true
    }

    private fun write(output: File, folder: String, name: String, text: String) {
        File(output, "$folder/$name.xml").apply { parentFile.mkdirs() }.writeText(text)
    }
}

/**
 * Draws black and white warning stripes around the launcher icon of the [STRIPED_BUILD_TYPE] build type's variants, so
 * that a debug build is told from a release on the home screen. No other variant gets a task or a resource.
 *
 * The stripes go over the icon's background and under its foreground, so they never cover the mark. The themed icon is
 * the app's own monochrome layer, unmarked. The icon may be in the app module or in a library.
 */
internal fun Project.configureDebugLauncherIcon(extension: ApplicationAndroidComponentsExtension) {
    extension.onVariants(extension.selector().withBuildType(STRIPED_BUILD_TYPE)) { variant ->
        val resources = variant.sources.res ?: return@onVariants
        val libraryResources = variant.runtimeConfiguration.incoming.artifactView {
            attributes.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ANDROID_RESOURCES)
        }.files
        // `static` and not `all`, which would hold this task's own output.
        val appResources = files(resources.static.map { layers -> layers.flatten() })
        val taskName = launcherIconStripesTaskName(variant.name)
        val generate = tasks.register(taskName, GenerateLauncherIconStripes::class.java) {
            group = "build"
            description = "Generates the ${variant.name} launcher icon, the app's own with debug stripes around it."
            launcherIcons.from(
                appResources.asFileTree.matching { include(LAUNCHER_ICON_FILES) },
                libraryResources.asFileTree.matching { include(LAUNCHER_ICON_FILES) },
            )
        }
        resources.addGeneratedSourceDirectory(generate, GenerateLauncherIconStripes::outputDirectory)
    }
}
