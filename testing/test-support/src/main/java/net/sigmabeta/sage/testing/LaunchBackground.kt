package net.sigmabeta.sage.testing

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Asserts that the launch window's background matches the app's theme: that `sage_launch_background` in
 * [resourceDirectory]'s `values` is [lightBackground], and in its `values-night` is [darkBackground]. Both are ARGB,
 * so pass `ColorScheme.background.toArgb()`. [resourceDirectory] is the module's `src/main/res`; a host test runs in
 * its module's directory, so a relative path works.
 *
 * Every problem is in one failure message: a colour that differs, one that is missing (the app would then launch in
 * SAGE's default), and one that isn't a literal, such as a reference, which this can't compare.
 */
fun assertLaunchBackgroundMatches(resourceDirectory: File, lightBackground: Int, darkBackground: Int) {
    val problems = listOfNotNull(
        launchBackgroundProblem(File(resourceDirectory, "values"), "light", lightBackground),
        launchBackgroundProblem(File(resourceDirectory, "values-night"), "dark", darkBackground),
    )
    if (problems.isNotEmpty()) {
        throw AssertionError("The launch background doesn't match the theme:\n" + problems.joinToString("\n"))
    }
}

private fun launchBackgroundProblem(directory: File, scheme: String, expected: Int): String? {
    val text = directory.launchBackground()
    val actual = text?.let(::parseArgb)
    val wanted = "the $scheme ColorScheme.background is ${expected.toHexColor()}"
    return when {
        text == null -> "$directory: no <color name=\"$LAUNCH_BACKGROUND\">, and $wanted"
        actual == null -> "$directory: $LAUNCH_BACKGROUND is '$text', not a literal #RRGGBB colour, and $wanted"
        actual != expected -> "$directory: $LAUNCH_BACKGROUND is ${actual.toHexColor()}, but $wanted"
        else -> null
    }
}

/** The text of the colour in any of this directory's XML files, whatever the file is called. */
private fun File.launchBackground(): String? = listFiles { file -> file.extension == "xml" }
    .orEmpty()
    .sorted()
    .firstNotNullOfOrNull { file ->
        val colors = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("color")
        (0 until colors.length)
            .map { colors.item(it) as Element }
            .firstOrNull { it.getAttribute("name") == LAUNCH_BACKGROUND }
            ?.textContent
            ?.trim()
    }

/** Android's four literal forms: #RGB, #ARGB, #RRGGBB and #AARRGGBB. Null for anything else. */
private fun parseArgb(text: String): Int? {
    val digits = text.removePrefix("#")
    val full = when (digits.length) {
        RGB_SHORT, ARGB_SHORT -> digits.map { "$it$it" }.joinToString("")
        else -> digits
    }
    val argb = if (full.length == RGB_LONG) "ff$full" else full
    val isLiteral = text.startsWith("#") && argb.length == ARGB_LONG
    return if (isLiteral) argb.toUIntOrNull(HEX)?.toInt() else null
}

private fun Int.toHexColor() = "#" + toUInt().toString(HEX).padStart(ARGB_LONG, '0').uppercase()

private const val LAUNCH_BACKGROUND = "sage_launch_background"
private const val HEX = 16
private const val RGB_SHORT = 3
private const val ARGB_SHORT = 4
private const val RGB_LONG = 6
private const val ARGB_LONG = 8
