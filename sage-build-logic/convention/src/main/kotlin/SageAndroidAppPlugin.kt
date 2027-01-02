import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import net.sigmabeta.sage.plugins.android.configureAbiApks
import net.sigmabeta.sage.plugins.android.configureBuildInfoAsset
import net.sigmabeta.sage.plugins.android.configureDebugLauncherIcon
import net.sigmabeta.sage.plugins.android.configureReleaseShrinking
import net.sigmabeta.sage.plugins.android.configureTelemetryAsset
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoOverrideSettings
import net.sigmabeta.sage.plugins.buildinfo.overrideDefaults
import net.sigmabeta.sage.plugins.components.configureCollectReleaseApksTask
import net.sigmabeta.sage.plugins.components.configureKotlinAndroidApp
import net.sigmabeta.sage.plugins.components.configurePrintApksTask
import net.sigmabeta.sage.plugins.components.failOnEmptyConnectedDeviceTests
import net.sigmabeta.sage.plugins.telemetry.TelemetryEndpointSettings
import net.sigmabeta.sage.plugins.versioning.configureStandardAppVersioning
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create

/**
 * What an Android app can configure in `sage.android.app`. Set it in the `sageAndroidApp` block. The build info settings
 * ([BuildInfoOverrideSettings]) default to the override prefixes `SAGE_ANDROID_BUILD` and `sage.android.build`, and
 * matter only with [buildInfoAsset]. With `telemetryEndpoint` every variant packages a `telemetry.properties` asset, which
 * only the `release` build type's variants can fill ([TelemetryEndpointSettings]).
 */
abstract class SageAndroidAppExtension :
    BuildInfoOverrideSettings,
    TelemetryEndpointSettings {
    /**
     * Whether every variant packages a `build-info.properties` asset with the branch, full commit and commit time it
     * was built from, which `readAppInfo` in SAGE's `appinfo` module and other apps on the device can read. On by
     * default. Turned off, the app gets no task and no asset.
     */
    abstract val buildInfoAsset: Property<Boolean>

    /**
     * Whether every variant is split by ABI into exactly two APKs, for arm64-v8a and x86_64, with no universal APK. Off
     * by default, which leaves the module's own `splits` block alone. Read once the module's script has run.
     */
    abstract val abiApks: Property<Boolean>
}

/**
 * `sage.android.app`: the defaults an Android application module repeats. The defaults are set when
 * the plugin is applied, so the module's own `android {}` block overrides them. Two things happen after that block:
 * resource shrinking is switched off for unminified build types, and SAGE's shared R8 rules are added to every minified
 * variant, so the block can't remove them. The application id,
 * signing, build config fields and the app's own R8 rules stay in the module.
 *
 * `release` is minified by R8 and its resources are shrunk, with SAGE's shared rules and the module's
 * `proguard-rules.pro` when it has one. `isMinifyEnabled = false` turns both off ([configureReleaseShrinking]).
 *
 * Versioning is SAGE's standard ([configureStandardAppVersioning]): a release's release variants are versioned
 * from the `X.Y.Z` tag HEAD is on by the app-versioning plugin, which this applies; a nightly's by its date; and
 * everything else with the synthetic dev version.
 *
 * `generate<Variant>BuildInfoAsset` packages the branch, full commit and commit time as an asset
 * ([configureBuildInfoAsset]), unless the module sets `sageAndroidApp { buildInfoAsset = false }`. An asset and not
 * generated code, because the values change with every commit and must not reach the Kotlin compile, R8 or lint.
 *
 * With `sageAndroidApp { telemetryEndpoint = true }`, `generate<Variant>TelemetryConfig` packages the Telemetry endpoint
 * the build was given, in the `release` build type only ([configureTelemetryAsset]).
 *
 * With `sageAndroidApp { abiApks = true }`, every variant is split into one APK per ABI, arm64-v8a and x86_64, with
 * no universal APK ([configureAbiApks]).
 *
 * The `debug` build type's launcher icon is the app's own with black and white stripes around it, from
 * `generate<Variant>LauncherIconStripes` ([configureDebugLauncherIcon]).
 */
class SageAndroidAppPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")
            val app = extensions.create<SageAndroidAppExtension>("sageAndroidApp")
            app.overrideDefaults(environmentPrefix = "SAGE_ANDROID_BUILD", propertyPrefix = "sage.android.build")
            app.buildInfoAsset.convention(true)
            app.telemetryEndpoint.convention(false)
            app.abiApks.convention(false)

            extensions.configure<ApplicationExtension> {
                configureKotlinAndroidApp(this)
                defaultConfig.targetSdk = APP_TARGET_SDK
            }

            configureReleaseShrinking()
            configureAbiApks(app.abiApks)

            extensions.configure<ApplicationAndroidComponentsExtension> {
                configurePrintApksTask(this)
            }

            configureStandardAppVersioning()
            failOnEmptyConnectedDeviceTests()

            extensions.configure<ApplicationAndroidComponentsExtension> {
                configureCollectReleaseApksTask(this)
                configureBuildInfoAsset(this, app, app.buildInfoAsset)
                configureTelemetryAsset(this, app.telemetryEndpoint)
                configureDebugLauncherIcon(this)
            }
        }
    }
}

private const val APP_TARGET_SDK = 36
