package net.sigmabeta.sage.plugins.versioning

import org.gradle.api.GradleException
import org.gradle.api.Project
import java.io.Serializable
import java.time.DateTimeException
import java.time.LocalDate

/** The environment variable that, set to a `YYMMDD` date, makes this build a nightly of that date. */
const val NIGHTLY_VERSIONING_ENV = "SAGE_NIGHTLY_DATE"

/** The Gradle property that, set to a `YYMMDD` date, makes this build a nightly of that date. */
const val NIGHTLY_VERSIONING_PROPERTY = "sage.versioning.nightly"

/**
 * How a build is versioned, on every platform. Exactly one applies:
 *
 * - [Release]: [RELEASE_VERSIONING_ENV] or [RELEASE_VERSIONING_PROPERTY] is exactly `true`. The version comes from
 *   the strict `X.Y.Z` tag HEAD is on, and anything else fails the build ([releaseAppVersion]).
 * - [Nightly]: [NIGHTLY_VERSIONING_ENV] or [NIGHTLY_VERSIONING_PROPERTY] is a `YYMMDD` date ([NightlyDate]).
 * - [Dev]: neither. The version is the constant [AppVersion.DEV], and nothing reads git for it.
 */
sealed interface VersioningMode : Serializable {
    data object Release : VersioningMode {
        private fun readResolve(): Any = Release
    }

    data class Nightly(val date: NightlyDate) : VersioningMode

    data object Dev : VersioningMode {
        private fun readResolve(): Any = Dev
    }
}

/**
 * A nightly's date, `YYMMDD` as the switch gave it: six digits that form a real calendar date in 20YY. Read only from
 * the switch, never from the clock, so the same switch always builds the same version.
 */
class NightlyDate private constructor(val value: String, val year: Int, val month: Int, val day: Int) : Serializable {
    /** `YYMMDD * 10 + `[AppPlatform.digit]: `2612101` for Android on 261210. */
    fun code(platform: AppPlatform): Int = value.toInt() * 10 + platform.digit

    /** `YY.MM.DD` without leading zeros, for jpackage: `26.12.10`, `26.1.5`. */
    val packageVersion: String get() = "$year.$month.$day"

    override fun equals(other: Any?): Boolean = other is NightlyDate && other.value == value

    override fun hashCode(): Int = value.hashCode()

    override fun toString(): String = value

    companion object {
        private val SIX_DIGITS = Regex("""\d{6}""")

        /** [text] as a nightly date; fails, naming the switch, when it isn't six digits forming a real date. */
        fun parse(text: String): NightlyDate {
            val value = text.trim()
            fun invalid(why: String): Nothing = throw GradleException(
                "SAGE: the nightly date '$text' ($NIGHTLY_VERSIONING_ENV or -P$NIGHTLY_VERSIONING_PROPERTY) $why. " +
                    "Give the build's date as YYMMDD, e.g. 261210.",
            )
            if (!SIX_DIGITS.matches(value)) invalid("is not six digits")
            val year = value.substring(0, 2).toInt()
            val month = value.substring(2, 4).toInt()
            val day = value.substring(4, 6).toInt()
            try {
                LocalDate.of(2000 + year, month, day)
            } catch (_: DateTimeException) {
                invalid("is not a calendar date")
            }
            return NightlyDate(value, year, month, day)
        }

        private const val serialVersionUID = 1L
    }
}

/**
 * The mode the switches select. [release] is the first non-blank of the release environment variable and property
 * (on only when exactly `true`); [nightly] the first non-blank of the nightly ones. Both on fails, as does a nightly
 * value that is not a date.
 */
fun versioningMode(release: String?, nightly: String?): VersioningMode {
    val releaseOn = release == SWITCH_ON
    val nightlyValue = nightly?.takeIf { it.isNotBlank() }
    if (releaseOn && nightlyValue != null) {
        throw GradleException(
            "SAGE: both $RELEASE_VERSIONING_ENV=true and a nightly date ($NIGHTLY_VERSIONING_ENV=$nightlyValue) are set. " +
                "A build is a release or a nightly, not both: set one.",
        )
    }
    return when {
        releaseOn -> VersioningMode.Release
        nightlyValue != null -> VersioningMode.Nightly(NightlyDate.parse(nightlyValue))
        else -> VersioningMode.Dev
    }
}

/**
 * This build's [VersioningMode], from the switches read through [Project.getProviders] (the environment variable
 * first, then the Gradle property), so the configuration cache tracks them.
 */
fun Project.versioningMode(): VersioningMode {
    fun firstNonBlank(env: String, property: String): String? =
        providers.environmentVariable(env).orNull?.takeIf { it.isNotBlank() }
            ?: providers.gradleProperty(property).orNull?.takeIf { it.isNotBlank() }
    val release = (providers.environmentVariable(RELEASE_VERSIONING_ENV).orNull == SWITCH_ON) ||
        (providers.gradleProperty(RELEASE_VERSIONING_PROPERTY).orNull == SWITCH_ON)
    return versioningMode(
        release = if (release) SWITCH_ON else null,
        nightly = firstNonBlank(NIGHTLY_VERSIONING_ENV, NIGHTLY_VERSIONING_PROPERTY),
    )
}

/** Whether this build is a [VersioningMode.Release]. */
fun Project.releaseVersioning(): Boolean = versioningMode() == VersioningMode.Release

private const val SWITCH_ON = "true"
