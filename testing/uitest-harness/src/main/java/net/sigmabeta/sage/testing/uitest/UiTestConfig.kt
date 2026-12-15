package net.sigmabeta.sage.testing.uitest

import net.sigmabeta.sage.list.WidthClass
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Where a failed test's artifacts go, how long to pause before each action, and the desktop scene's
 * size and density.
 *
 * [sceneWidthPx], [sceneHeightPx] and [density] are null unless given, which keeps the desktop's
 * default 1024x768 px at density 1 and leaves a device's real window alone.
 */
data class UiTestConfig(
    val artifactDir: File,
    val actionDelay: Duration = Duration.ZERO,
    val sceneWidthPx: Int? = null,
    val sceneHeightPx: Int? = null,
    val density: Float? = null,
) {
    /**
     * The desktop scene's layout width in dp from this config: [sceneWidthPx] (default 1024) divided
     * by [density] (default 1). On a device the spec's layout width is the real window's instead; see
     * [SageUiTest.layoutWidthDp].
     */
    val layoutWidthDp: Float
        get() = (sceneWidthPx ?: DEFAULT_SCENE_WIDTH_PX) / (density ?: DEFAULT_DENSITY)

    /** The [WidthClass] of [layoutWidthDp]. */
    val layoutWidthClass: WidthClass
        get() = WidthClass.fromDp(layoutWidthDp)

    companion object {
        /**
         * What the `sage.compose.uitest` Gradle plugin passed to this run: `sage.uitest.artifactDir`,
         * `sage.uitest.actionDelayMs` and `sage.uitest.viewport`, as system properties on the desktop
         * and instrumentation arguments on a device. Blank counts as unset, a delay that is not a
         * positive whole number is no delay, and a viewport that does not look like
         * `WIDTHxHEIGHT@DENSITY` (pixels, e.g. `1080x2400@2.625`) is ignored.
         *
         * [propertyPrefix] also accepts an app's own `<propertyPrefix>.artifactDir`,
         * `<propertyPrefix>.actionDelayMs` and `<propertyPrefix>.viewport`, for runs started without
         * the plugin. SAGE's names win.
         *
         * Without a directory, artifacts go to `sage-uitest` in the temporary directory on the
         * desktop. A device prefers the directory AGP pulls back to the host
         * (`additionalTestOutputDir`), then `uitest-failures` in the app's external files.
         */
        fun fromPlatform(propertyPrefix: String? = null): UiTestConfig {
            fun argument(name: String) = listOfNotNull(PROPERTY_PREFIX, propertyPrefix)
                .firstNotNullOfOrNull { prefix -> platformTestArgument("$prefix.$name")?.takeIf(String::isNotBlank) }

            val viewport = argument("viewport")?.let(::parseViewport)
            return UiTestConfig(
                artifactDir = platformArtifactDir()
                    ?: argument("artifactDir")?.let(::File)
                    ?: File(System.getProperty("java.io.tmpdir"), "sage-uitest"),
                actionDelay = (argument("actionDelayMs")?.toLongOrNull() ?: 0L).coerceAtLeast(0L).milliseconds,
                sceneWidthPx = viewport?.widthPx,
                sceneHeightPx = viewport?.heightPx,
                density = viewport?.density,
            )
        }

        private const val PROPERTY_PREFIX = "sage.uitest"
    }
}

/** The desktop test scene's size and density when the config sets neither. */
internal const val DEFAULT_SCENE_WIDTH_PX = 1024
internal const val DEFAULT_SCENE_HEIGHT_PX = 768
internal const val DEFAULT_DENSITY = 1f

/** A parsed `WIDTHxHEIGHT@DENSITY` viewport, in pixels and density. */
internal data class ViewportSpec(val widthPx: Int, val heightPx: Int, val density: Float)

private val VIEWPORT_FORMAT = Regex("""(\d+)x(\d+)@([\d.]+)""")

/** Parses a viewport such as `1080x2400@2.625`; null for anything malformed or not positive. */
internal fun parseViewport(spec: String): ViewportSpec? =
    VIEWPORT_FORMAT.matchEntire(spec.trim())?.destructured?.let { (width, height, density) ->
        val widthPx = width.toIntOrNull()?.takeIf { it > 0 }
        val heightPx = height.toIntOrNull()?.takeIf { it > 0 }
        val densityValue = density.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
        if (widthPx != null && heightPx != null && densityValue != null) {
            ViewportSpec(widthPx, heightPx, densityValue)
        } else {
            null
        }
    }

/** Where this platform insists artifacts go, or null to use the configured directory. */
internal expect fun platformArtifactDir(): File?

/** A value given to this test run under [key]. */
internal expect fun platformTestArgument(key: String): String?
