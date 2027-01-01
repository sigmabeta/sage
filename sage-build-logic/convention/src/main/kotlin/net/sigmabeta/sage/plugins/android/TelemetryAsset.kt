package net.sigmabeta.sage.plugins.android

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import net.sigmabeta.sage.plugins.buildinfo.propertyValue
import net.sigmabeta.sage.plugins.telemetry.GenerateTelemetryConfig
import net.sigmabeta.sage.plugins.telemetry.TelemetryEndpoint
import net.sigmabeta.sage.plugins.telemetry.doNotCacheTelemetryToken
import org.gradle.api.Project
import org.gradle.api.provider.Provider

/** The asset an Android app's Telemetry endpoint is packaged as. */
const val TELEMETRY_ASSET = "telemetry.properties"

/** The only build type that can carry a Telemetry endpoint. */
const val REPORTING_BUILD_TYPE = "release"

/** The text of [TELEMETRY_ASSET], in `java.util.Properties` format and plain ASCII. The keys are a contract with the app. */
fun renderTelemetryAsset(endpoint: TelemetryEndpoint): String =
    "url=${propertyValue(endpoint.url)}\ntoken=${propertyValue(endpoint.token)}\n"

/** Writes [TELEMETRY_ASSET] for one variant. */
abstract class GenerateTelemetryAsset : GenerateTelemetryConfig() {
    override fun getFilePath(): String = TELEMETRY_ASSET

    override fun render(endpoint: TelemetryEndpoint): String = renderTelemetryAsset(endpoint)
}

/**
 * Adds a generated [TELEMETRY_ASSET] to every variant when [enabled] is true, and nothing at all otherwise.
 *
 * Only the [REPORTING_BUILD_TYPE] build type is given the environment's values; every other variant gets a blank asset.
 * The build type's exact name decides, not whether it is debuggable or what it was made from: a `benchmark` type made
 * with `initWith(release)` is a release in everything but its name, and a benchmark must never send Telemetry.
 */
internal fun Project.configureTelemetryAsset(extension: ApplicationAndroidComponentsExtension, enabled: Provider<Boolean>) {
    extension.onVariants(extension.selector().all()) { variant ->
        if (!enabled.get()) return@onVariants
        val reporting = variant.buildType == REPORTING_BUILD_TYPE
        val capitalized = variant.name.replaceFirstChar(Char::uppercaseChar)
        val generate = tasks.register("generate${capitalized}TelemetryConfig", GenerateTelemetryAsset::class.java) {
            group = "build"
            description = "Generates the ${variant.name} $TELEMETRY_ASSET asset" +
                if (reporting) " from the environment." else ", always blank for this build type."
            if (reporting) fromEnvironment(providers) else blank()
        }
        variant.sources.assets?.addGeneratedSourceDirectory(generate, GenerateTelemetryAsset::outputDirectory)
        if (reporting) {
            // AGP's only cacheable task whose output holds the assets' bytes.
            val compressAssets = "compress${capitalized}Assets"
            tasks.named { it == compressAssets }.configureEach { doNotCacheTelemetryToken(providers) }
        }
    }
}
