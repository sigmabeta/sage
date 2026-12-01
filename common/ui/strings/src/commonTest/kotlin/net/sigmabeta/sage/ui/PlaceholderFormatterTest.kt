package net.sigmabeta.sage.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaceholderFormatterTest {
    @Test
    fun plainSpecifiersFillInOrder() {
        assertEquals("a-b", formatPlaceholders("%s-%d", listOf("a", "b")))
    }

    @Test
    fun positionalSpecifiersFillByNumberRepeatedAndOutOfOrder() {
        assertEquals("b a b", formatPlaceholders("%2\$s %1\$d %2\$d", listOf("a", "b")))
    }

    @Test
    fun plainSpecifiersCountFromTheFirstArgumentEvenAfterPositionalOnes() {
        assertEquals("b a", formatPlaceholders("%2\$s %s", listOf("a", "b")))
    }

    @Test
    fun missingArgumentsLeaveTheSpecifierLiteral() {
        assertEquals("a %s %2\$s", formatPlaceholders("%s %s %2\$s", listOf("a")))
        assertEquals("%s %1\$s", formatPlaceholders("%s %1\$s", emptyList()))
    }

    @Test
    fun extraArgumentsAreIgnored() {
        assertEquals("a", formatPlaceholders("%s", listOf("a", "b")))
    }

    @Test
    fun otherConversionsAndLoneOrTrailingPercentStayLiteral() {
        assertEquals("%f %1\$f 50%", formatPlaceholders("%f %1\$f 50%", listOf("a")))
        assertEquals("100%", formatPlaceholders("100%", listOf("a")))
        assertEquals("Reading… a%", formatPlaceholders("Reading… %1\$d%", listOf("a")))
    }

    @Test
    fun doublePercentIsNotCollapsed() {
        assertEquals("100%%", formatPlaceholders("100%%", listOf("a")))
        assertEquals("%a", formatPlaceholders("%%s", listOf("a")))
    }

    @Test
    fun emptyTemplateStaysEmpty() {
        assertEquals("", formatPlaceholders("", listOf("a")))
    }

    @Test
    fun argumentsContainingPercentOrDollarAreInsertedVerbatim() {
        assertEquals("100% %s | $1", formatPlaceholders("%1\$s | %2\$s", listOf("100% %s", "$1")))
        assertEquals("%2\$s and b", formatPlaceholders("%s and %s", listOf("%2\$s", "b")))
        assertEquals("%s then b", formatPlaceholders("%1\$s then %2\$s", listOf("%s", "b")))
    }

    @Test
    fun templateWithoutPlaceholdersIsReturnedUnchanged() {
        assertEquals("Open", formatPlaceholders("Open", listOf("a")))
    }
}
