package net.sigmabeta.sage.testing

import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StringTableCoverageTest {
    private enum class Id : SageStringId { TITLE, GREETING, ABSENT, EMPTY }

    @Test
    fun passesWhenEveryIdHasText() {
        assertStringTableCovers(FakeStringProvider.ids(), Id.entries)
    }

    @Test
    fun aThrowingProviderFailsNamingTheUncoveredId() {
        val provider = MapStringProvider(mapOf(Id.TITLE to "Title"))

        val failure = assertFailsWith<AssertionError> {
            assertStringTableCovers(provider, listOf(Id.TITLE, Id.GREETING))
        }

        val message = failure.message.orEmpty()
        assertTrue("GREETING" in message, message)
        assertTrue("1 of 2" in message, message)
    }

    @Test
    fun blankTextFailsNamingTheId() {
        val provider = MapStringProvider(
            mapOf(Id.TITLE to "Title", Id.EMPTY to "   "),
        )

        val failure = assertFailsWith<AssertionError> {
            assertStringTableCovers(provider, listOf(Id.TITLE, Id.EMPTY))
        }

        val message = failure.message.orEmpty()
        assertTrue("EMPTY" in message, message)
        assertTrue("blank" in message, message)
    }

    @Test
    fun reportsEveryUncoveredIdInOneFailure() {
        val provider = MapStringProvider(mapOf(Id.EMPTY to ""))

        val failure = assertFailsWith<AssertionError> {
            assertStringTableCovers(provider, Id.entries)
        }

        val message = failure.message.orEmpty()
        for (id in listOf(Id.TITLE, Id.GREETING, Id.ABSENT, Id.EMPTY)) {
            assertTrue("$id" in message, "missing $id in: $message")
        }
        assertTrue("4 of 4" in message, message)
    }

    @Test
    fun allowEmptyPermitsEmptyTextButStillRequiresAProviderEntry() {
        val provider = MapStringProvider(
            mapOf(Id.TITLE to "Title", Id.EMPTY to ""),
        )

        assertStringTableCovers(provider, listOf(Id.TITLE, Id.EMPTY), allowEmpty = true)

        val failure = assertFailsWith<AssertionError> {
            assertStringTableCovers(provider, listOf(Id.TITLE, Id.ABSENT), allowEmpty = true)
        }
        assertTrue("ABSENT" in (failure.message.orEmpty()), failure.message)
    }

    @Test
    fun theThrowingFakeFailsNamingEachId() {
        val failure = assertFailsWith<AssertionError> {
            assertStringTableCovers(FakeStringProvider.throwing(), listOf(Id.TITLE, Id.GREETING))
        }

        val message = failure.message.orEmpty()
        assertTrue("TITLE" in message, message)
        assertTrue("GREETING" in message, message)
    }

    @Test
    fun anEmptyIdCollectionPasses() {
        assertStringTableCovers(StringProviderStub, emptyList())
    }

    private object StringProviderStub : StringProvider {
        override fun getString(string: SageStringId): String = error("unused")

        override fun getStringOneArg(string: SageStringId, arg: String): String = error("unused")

        override fun getStringOneInt(string: SageStringId, arg: Int): String = error("unused")

        override fun getStringTwoArgs(string: SageStringId, first: String, second: String): String = error("unused")
    }
}
