package net.sigmabeta.sage.appinfo

/**
 * The kind of build [versionName] names, as SAGE's app versioning defines the modes in
 * [docs/app-versioning.md](../../../../../docs/app-versioning.md).
 */
enum class AppVersionKind {
    /** A release built from a strict `X.Y.Z` tag. */
    Release,

    /** A nightly built for its `YYMMDD` date. */
    Nightly,

    /** A dev build: `0.0.0-dev`. */
    Dev,

    /** Anything else: a malformed version or an app's own fallback name. */
    Other,
}

/**
 * The [AppVersionKind] of [versionName]: a release (`X.Y.Z`, strict digits and no leading zero), a nightly
 * (`YYMMDD`, six digits forming a real date in 20YY), the dev version (`0.0.0-dev`), or [AppVersionKind.Other].
 */
fun appVersionKind(versionName: String): AppVersionKind = when {
    versionName == DEV_VERSION_NAME -> AppVersionKind.Dev
    STRICT_RELEASE_TAG.matches(versionName) -> AppVersionKind.Release
    isNightlyDate(versionName) -> AppVersionKind.Nightly
    else -> AppVersionKind.Other
}

/** The version SAGE's app versioning gives a build that is neither a release nor a nightly. */
private const val DEV_VERSION_NAME = "0.0.0-dev"

// The same strict tag the build logic accepts for a release.
private val STRICT_RELEASE_TAG = Regex("""(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)""")

private val SIX_DIGITS = Regex("""\d{6}""")

private const val NIGHTLY_YEAR_BASE = 2000
private const val YEAR_END = 2
private const val MONTH_START = 2
private const val MONTH_END = 4
private const val DAY_START = 4
private const val DAY_END = 6
private const val MIN_MONTH = 1
private const val MAX_MONTH = 12
private const val MIN_DAY = 1
private const val FEBRUARY = 2
private const val FEBRUARY_DAYS = 28
private const val LEAP_FEBRUARY_DAYS = 29
private const val SHORT_MONTH_DAYS = 30
private const val LONG_MONTH_DAYS = 31
private const val LEAP_DIVISOR = 4
private const val CENTURY = 100
private const val QUADRICENTENNIAL = 400

// Indexed by month, with a placeholder at 0.
private val DAYS_IN_MONTH = intArrayOf(
    0,
    LONG_MONTH_DAYS,
    FEBRUARY_DAYS,
    LONG_MONTH_DAYS,
    SHORT_MONTH_DAYS,
    LONG_MONTH_DAYS,
    SHORT_MONTH_DAYS,
    LONG_MONTH_DAYS,
    LONG_MONTH_DAYS,
    SHORT_MONTH_DAYS,
    LONG_MONTH_DAYS,
    SHORT_MONTH_DAYS,
    LONG_MONTH_DAYS,
)

/** Six digits forming a real calendar date in 20YY, as the build logic's nightly switch requires. */
private fun isNightlyDate(text: String): Boolean {
    if (!SIX_DIGITS.matches(text)) return false
    val year = NIGHTLY_YEAR_BASE + text.substring(0, YEAR_END).toInt()
    val month = text.substring(MONTH_START, MONTH_END).toInt()
    val day = text.substring(DAY_START, DAY_END).toInt()
    return month in MIN_MONTH..MAX_MONTH && day in MIN_DAY..daysInMonth(year, month)
}

private fun daysInMonth(year: Int, month: Int): Int = when {
    month !in MIN_MONTH..MAX_MONTH -> 0
    month == FEBRUARY && isLeapYear(year) -> LEAP_FEBRUARY_DAYS
    else -> DAYS_IN_MONTH[month]
}

private fun isLeapYear(year: Int): Boolean =
    year % LEAP_DIVISOR == 0 && (year % CENTURY != 0 || year % QUADRICENTENNIAL == 0)
