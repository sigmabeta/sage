package net.sigmabeta.sage.testing.uitest

import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Where a failed test's artifacts go, and how long to pause before each action. */
data class UiTestConfig(val artifactDir: File, val actionDelay: Duration = Duration.ZERO) {
    companion object {
        /**
         * What the `sage.compose.uitest` Gradle plugin passed to this run: `sage.uitest.artifactDir`
         * and `sage.uitest.actionDelayMs`, as system properties on the desktop and instrumentation
         * arguments on a device. Blank counts as unset, and a delay that is not a positive whole
         * number is no delay.
         *
         * [propertyPrefix] also accepts an app's own `<propertyPrefix>.artifactDir` and
         * `<propertyPrefix>.actionDelayMs`, for runs started without the plugin. SAGE's names win.
         *
         * Without a directory, artifacts go to `sage-uitest` in the temporary directory on the
         * desktop. A device prefers the directory AGP pulls back to the host
         * (`additionalTestOutputDir`), then `uitest-failures` in the app's external files.
         */
        fun fromPlatform(propertyPrefix: String? = null): UiTestConfig {
            fun argument(name: String) = listOfNotNull(PROPERTY_PREFIX, propertyPrefix)
                .firstNotNullOfOrNull { prefix -> platformTestArgument("$prefix.$name")?.takeIf(String::isNotBlank) }

            return UiTestConfig(
                artifactDir = platformArtifactDir()
                    ?: argument("artifactDir")?.let(::File)
                    ?: File(System.getProperty("java.io.tmpdir"), "sage-uitest"),
                actionDelay = (argument("actionDelayMs")?.toLongOrNull() ?: 0L).coerceAtLeast(0L).milliseconds,
            )
        }

        private const val PROPERTY_PREFIX = "sage.uitest"
    }
}

/** Where this platform insists artifacts go, or null to use the configured directory. */
internal expect fun platformArtifactDir(): File?

/** A value given to this test run under [key]. */
internal expect fun platformTestArgument(key: String): String?
