package net.sigmabeta.sage.testing

import net.sigmabeta.sage.ui.SageStringId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FakeStringProviderTest {
    private data class Id(val name: String) : SageStringId {
        override fun toString() = name
    }

    private val title = Id("TITLE")

    @Test
    fun idsReturnsTheIdWhateverTheArguments() {
        val strings = FakeStringProvider.ids()

        assertEquals("TITLE", strings.getString(title))
        assertEquals("TITLE", strings.getStringOneArg(title, "a"))
        assertEquals("TITLE", strings.getStringOneInt(title, 7))
        assertEquals("TITLE", strings.getStringTwoArgs(title, "a", "b"))
    }

    @Test
    fun prefixedAppendsEveryArgument() {
        val strings = FakeStringProvider.prefixed("str-")

        assertEquals("str-TITLE", strings.getString(title))
        assertEquals("str-TITLE:a", strings.getStringOneArg(title, "a"))
        assertEquals("str-TITLE:7", strings.getStringOneInt(title, 7))
        assertEquals("str-TITLE:a:b", strings.getStringTwoArgs(title, "a", "b"))
    }

    @Test
    fun prefixedWithoutPrefixStillShowsArguments() {
        val strings = FakeStringProvider.prefixed()

        assertEquals("TITLE", strings.getString(title))
        assertEquals("TITLE:a", strings.getStringOneArg(title, "a"))
    }

    @Test
    fun prefixedWithACommaJoinerGivesTheIdColonArgsCommaArgsForm() {
        val strings = FakeStringProvider.prefixed(joiner = ",")

        assertEquals("TITLE:a,b", strings.getStringTwoArgs(title, "a", "b"))
        assertEquals("TITLE:a", strings.getStringOneArg(title, "a"))
        assertEquals("TITLE", strings.getString(title))
    }

    @Test
    fun prefixedSeparatorAndJoinerAreConfigurable() {
        val strings = FakeStringProvider.prefixed(separator = "|", joiner = ",")

        assertEquals("TITLE|a,b", strings.getStringTwoArgs(title, "a", "b"))
        assertEquals("TITLE|a", strings.getStringOneArg(title, "a"))
    }

    @Test
    fun throwingFailsEveryCallNamingTheId() {
        val strings = FakeStringProvider.throwing()

        val calls = listOf<() -> Unit>(
            { strings.getString(title) },
            { strings.getStringOneArg(title, "a") },
            { strings.getStringOneInt(title, 1) },
            { strings.getStringTwoArgs(title, "a", "b") },
        )
        calls.forEach { call ->
            val failure = assertFailsWith<IllegalStateException> { call() }
            assertTrue("TITLE" in failure.message.orEmpty(), failure.message)
        }
    }
}
