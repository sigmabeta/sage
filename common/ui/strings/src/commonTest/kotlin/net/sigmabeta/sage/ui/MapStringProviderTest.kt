package net.sigmabeta.sage.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MapStringProviderTest {
    private enum class Id : SageStringId { GREETING, COUNT, PAIR, PLAIN, ABSENT }

    private val table: Map<SageStringId, String> = mapOf(
        Id.GREETING to "Hello %1\$s",
        Id.COUNT to "%1\$d items",
        Id.PAIR to "%2\$s then %1\$s",
        Id.PLAIN to "Plain",
    )

    private val provider = MapStringProvider(table)

    @Test
    fun returnsTheMappedTextUnformatted() {
        assertEquals("Hello %1\$s", provider.getString(Id.GREETING))
    }

    @Test
    fun formatsOneStringArgument() {
        assertEquals("Hello Ann", provider.getStringOneArg(Id.GREETING, "Ann"))
    }

    @Test
    fun formatsOneIntArgument() {
        assertEquals("3 items", provider.getStringOneInt(Id.COUNT, 3))
    }

    @Test
    fun formatsTwoArguments() {
        assertEquals("b then a", provider.getStringTwoArgs(Id.PAIR, "a", "b"))
    }

    @Test
    fun aMissingIdFailsNamingTheIdByDefault() {
        val failure = assertFailsWith<IllegalStateException> { provider.getString(Id.ABSENT) }
        assertTrue(failure.message.orEmpty().contains("ABSENT"), failure.message)
        assertFailsWith<IllegalStateException> { provider.getStringOneArg(Id.ABSENT, "x") }
    }

    @Test
    fun aMissingIdCanFallBackToTextOfTheCallersChoosing() {
        val lenient = MapStringProvider(table) { id -> "<$id>" }

        assertEquals("<ABSENT>", lenient.getString(Id.ABSENT))
        assertEquals("<ABSENT>", lenient.getStringOneArg(Id.ABSENT, "x"))
    }

    @Test
    fun theFallbackTextIsFormattedLikeAnyOtherTemplate() {
        val lenient = MapStringProvider(table) { "%1\$s?" }

        assertEquals("x?", lenient.getStringOneArg(Id.ABSENT, "x"))
    }
}
