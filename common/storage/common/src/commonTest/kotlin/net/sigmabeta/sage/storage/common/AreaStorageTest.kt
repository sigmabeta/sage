package net.sigmabeta.sage.storage.common

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FakeArea(val items: MutableMap<String, String> = mutableMapOf()) : StorageArea {
    override fun getItem(key: String): String? = items[key]

    override fun setItem(key: String, value: String) {
        items[key] = value
    }
}

/** The browser-style backend over an in-memory area, so it runs on every target. */
class AreaStorageContractTest : StorageContractTest() {
    private val area = FakeArea()

    override val saveVisibleImmediately = true
    override val keySharing = KeySharing.SAVE_INT_UPDATES_STRING_FLOW

    // A browser page has one thread; the backend does not lock.
    override val callerDispatcher: CoroutineDispatcher = Dispatchers.Unconfined

    override fun open(): Storage = AreaStorage(area)
}

class AreaStorageTest {
    @Test
    fun valuesAlreadyInTheAreaAreReadWithoutPrefix() = runTest {
        val storage = AreaStorage(FakeArea(mutableMapOf("theme" to "dark", "count" to "7")))
        assertEquals("dark", storage.savedStringFlow("theme").first())
        assertEquals(7, storage.savedIntFlow("count").first())
    }

    @Test
    fun anIntFlowOverNonNumericTextIsNull() = runTest {
        val storage = AreaStorage(FakeArea(mutableMapOf("theme" to "dark")))
        assertNull(storage.savedIntFlow("theme").first())
    }

    @Test
    fun savesAreWrittenToTheAreaAsPlainText() = runTest {
        val area = FakeArea()
        val storage = AreaStorage(area)
        storage.saveString("theme", "dark")
        storage.saveInt("count", -3)
        assertEquals(mapOf("theme" to "dark", "count" to "-3"), area.items)
    }

    @Test
    fun theKeyPrefixIsPartOfTheStoredKeyOnly() = runTest {
        val area = FakeArea(mutableMapOf("app.theme" to "dark", "theme" to "other"))
        val storage = AreaStorage(area, keyPrefix = "app.")
        assertEquals("dark", storage.savedStringFlow("theme").first())
        storage.saveInt("count", 2)
        assertEquals("2", area.items["app.count"])
        assertNull(area.items["count"])
    }

    @Test
    fun changeFromAnotherTabUpdatesBothTypesOfFlow() = runTest {
        val storage = AreaStorage(FakeArea())
        assertNull(storage.savedStringFlow("count").first())
        assertNull(storage.savedIntFlow("count").first())
        storage.onExternalChange("count", "9")
        assertEquals("9", storage.savedStringFlow("count").first())
        assertEquals(9, storage.savedIntFlow("count").first())
        storage.onExternalChange("count", null)
        assertNull(storage.savedStringFlow("count").first())
        assertNull(storage.savedIntFlow("count").first())
    }

    @Test
    fun changeToAKeyOutsideThePrefixIsIgnored() = runTest {
        val storage = AreaStorage(FakeArea(), keyPrefix = "app.")
        assertNull(storage.savedStringFlow("theme").first())
        storage.onExternalChange("theme", "dark")
        storage.onExternalChange("other.theme", "dark")
        assertNull(storage.savedStringFlow("theme").first())
        storage.onExternalChange("app.theme", "dark")
        assertEquals("dark", storage.savedStringFlow("theme").first())
    }

    @Test
    fun clearingTheWholeAreaResetsEveryFlow() = runTest {
        val area = FakeArea(mutableMapOf("theme" to "dark", "count" to "4"))
        val storage = AreaStorage(area)
        assertEquals("dark", storage.savedStringFlow("theme").first())
        assertEquals(4, storage.savedIntFlow("count").first())
        area.items.clear()
        storage.onExternalChange(null, null)
        assertNull(storage.savedStringFlow("theme").first())
        assertNull(storage.savedIntFlow("count").first())
    }

    @Test
    fun savingStringDoesNotMoveTheIntFlow() = runTest {
        val storage = AreaStorage(FakeArea())
        storage.saveInt("k", 1)
        storage.saveString("k", "x")
        assertEquals(1, storage.savedIntFlow("k").first())
    }
}
