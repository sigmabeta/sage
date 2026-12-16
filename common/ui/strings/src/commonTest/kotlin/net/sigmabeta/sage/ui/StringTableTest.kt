package net.sigmabeta.sage.ui

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StringTableTest {
    private enum class Id : SageStringId { TITLE, GREETING, SOME_LONG_NAME }

    private data class CustomId(val name: String) : SageStringId {
        override fun toString() = name
    }

    @Test
    fun loadsEveryIdThroughTheLookup() = runTest {
        val lookedUp = mutableListOf<SageStringId>()

        val table = loadStringTable(Id.entries) { id ->
            lookedUp += id
            "text for $id"
        }

        assertEquals(listOf<SageStringId>(Id.TITLE, Id.GREETING, Id.SOME_LONG_NAME), lookedUp)
        assertEquals(
            mapOf<SageStringId, String>(
                Id.TITLE to "text for TITLE",
                Id.GREETING to "text for GREETING",
                Id.SOME_LONG_NAME to "text for SOME_LONG_NAME",
            ),
            table,
        )
    }

    @Test
    fun aLookupFailureStopsTheLoad() = runTest {
        val failure = assertFailsWith<IllegalStateException> {
            loadStringTable(Id.entries) { id ->
                if (id == Id.SOME_LONG_NAME) error("missing $id") else "text"
            }
        }

        assertTrue("SOME_LONG_NAME" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun theDefaultResourceKeyIsTheLowercasedEnumName() {
        assertEquals("title", Id.TITLE.stringResourceKey())
        assertEquals("some_long_name", Id.SOME_LONG_NAME.stringResourceKey())
    }

    @Test
    fun anIdThatIsNotAnEnumFailsNamingIt() {
        val id = CustomId("CUSTOM")

        val failure = assertFailsWith<IllegalStateException> { id.stringResourceKey() }

        assertTrue("CUSTOM" in failure.message.orEmpty(), failure.message)
    }
}
