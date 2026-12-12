package net.sigmabeta.sage.analytics.http

/** The length [redact] caps free text at unless told otherwise. */
const val DEFAULT_REDACTED_LENGTH = 256

/** What [capLength] puts at the end of truncated text. */
const val TRUNCATION_MARKER = "…"

// Characters that end a path token: whitespace, quotes, angle brackets and the Windows-reserved set.
private const val PATH_CHAR = """[^\s"'<>|?*]"""

// `file://` URIs, with or without an authority, not inside a longer word.
private val FILE_URI = Regex("""(?<![A-Za-z])file://$PATH_CHAR*""", RegexOption.IGNORE_CASE)

// `C:\a\b` or `C:/a/b`, not preceded by a word character (so `abc:/x` is not a drive).
private val WINDOWS_PATH = Regex("""(?<![A-Za-z0-9])[A-Za-z]:[\\/](?:[^\s"'<>|?*:\\/]+[\\/])*[^\s"'<>|?*:\\/]*""")

// `/a/b...`: at least two segments, and the leading slash starts a token (so URLs and `a/b` survive).
private val UNIX_PATH = Regex("""(?<![\w.~/:\\-])/(?:[^\s"'<>|?*/]+/)+[^\s"'<>|?*/]*""")

/**
 * Replaces absolute paths in [text] with their last segment, so a log line keeps the file name but
 * not the directories (which can hold a user name or a library layout). Handles Unix paths
 * (`/home/me/a.txt` → `a.txt`), Windows paths (`C:\Users\me\a.txt` → `a.txt`) and `file://` URIs.
 * Text without a path is returned unchanged.
 */
fun redactPaths(text: String): String = text
    .replace(FILE_URI) { basename(it.value) }
    .replace(WINDOWS_PATH) { basename(it.value) }
    .replace(UNIX_PATH) { basename(it.value) }

/**
 * Returns [text] unchanged when it is at most [max] characters long, otherwise its first `max - 1`
 * characters followed by [TRUNCATION_MARKER], so the result is exactly [max] long. A [max] below 1
 * yields an empty string.
 */
fun capLength(text: String, max: Int): String = when {
    max < 1 -> ""
    text.length <= max -> text
    else -> text.take(max - TRUNCATION_MARKER.length) + TRUNCATION_MARKER
}

/** [redactPaths] then [capLength]: apply it to every free-text attribute before it is recorded. */
fun redact(text: String, max: Int = DEFAULT_REDACTED_LENGTH): String = capLength(redactPaths(text), max)

private fun basename(path: String): String {
    val trimmed = path.trimEnd('/', '\\')
    return trimmed.substring(trimmed.lastIndexOfAny(charArrayOf('/', '\\')) + 1)
}
