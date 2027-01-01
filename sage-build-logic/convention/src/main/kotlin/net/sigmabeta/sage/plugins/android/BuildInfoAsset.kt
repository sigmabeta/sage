package net.sigmabeta.sage.plugins.android

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import net.sigmabeta.sage.plugins.buildinfo.BUILD_INFO_FILE
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoOverrideSettings
import net.sigmabeta.sage.plugins.buildinfo.GenerateBuildInfoFile
import net.sigmabeta.sage.plugins.buildinfo.registerGenerateBuildInfoFile
import org.gradle.api.Project
import org.gradle.api.provider.Provider

/** `generateReleaseBuildInfoAsset` for the `release` variant. */
fun buildInfoAssetTaskName(variantName: String): String =
    "generate" + variantName.replaceFirstChar(Char::uppercaseChar) + "BuildInfoAsset"

/**
 * Adds a generated [BUILD_INFO_FILE] asset to every variant when [enabled] is true, and nothing at all otherwise.
 * [enabled] is read when AGP creates the variants, after the module's script. AGP chooses the output directory.
 */
internal fun Project.configureBuildInfoAsset(
    extension: ApplicationAndroidComponentsExtension,
    settings: BuildInfoOverrideSettings,
    enabled: Provider<Boolean>,
) {
    extension.onVariants(extension.selector().all()) { variant ->
        if (!enabled.get()) return@onVariants
        val generate = registerGenerateBuildInfoFile(buildInfoAssetTaskName(variant.name), settings) {
            description = "Generates the ${variant.name} $BUILD_INFO_FILE asset from overrides, or git's branch and commit."
        }
        variant.sources.assets?.addGeneratedSourceDirectory(generate, GenerateBuildInfoFile::outputDirectory)
    }
}
