package net.sigmabeta.sage.storage.common

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How a backend relates a string key and an int key that share a name. */
enum class KeySharing {
    /** Two separate value spaces: neither save touches the other type's flow. */
    SEPARATE,

    /** One slot: `saveInt` also moves the string flow of that key (to the int's text). */
    SAVE_INT_UPDATES_STRING_FLOW,

    /** One slot with a type: a save replaces the other type's value, and reading that type throws. */
    ONE_TYPED_SLOT_READ_OF_OTHER_TYPE_THROWS,
}

/**
 * The tests every [Storage] backend runs. A backend extends this and declares the places where the
 * contract (see the module README) lets backends differ; nothing else may differ.
 */
abstract class StorageContractTest {
    /** True when a save is visible in a flow collected right after the call returns. */
    protected abstract val saveVisibleImmediately: Boolean
    protected abstract val keySharing: KeySharing

    /**
     * True when successive saves of one key land in call order. A backend that hands each save to
     * a multi-threaded dispatcher declares false: the key then ends up with one of the saved values.
     */
    protected open val sameKeyOrderPreserved: Boolean = true

    /** Where concurrent callers run; a backend that is not thread-safe declares a single thread. */
    protected open val callerDispatcher: CoroutineDispatcher = Dispatchers.Default

    /** Opens a storage over the same backing data as every earlier call in this test. */
    protected abstract fun open(): Storage

    /** Releases [storage] so that [open] can be called again on the same backing data. */
    protected open suspend fun close(storage: Storage) = Unit

    /** True for a backend whose data survives [close] and [open]. */
    protected open val persistent: Boolean = true

    protected fun runStorageTest(block: suspend CoroutineScope.() -> Unit): TestResult = runTest {
        withContext(Dispatchers.Default) { block() }
    }

    @Test
    fun unsetKeysReadAsNull() = runStorageTest {
        val storage = open()
        assertNull(storage.savedStringFlow("missing").first())
        assertNull(storage.savedIntFlow("missing").first())
        close(storage)
    }

    @Test
    fun savedStringIsReadBack() = runStorageTest {
        val storage = open()
        storage.saveString("theme", "dark")
        storage.savedStringFlow("theme").awaitValue("dark", saveVisibleImmediately)
        close(storage)
    }

    @Test
    fun savedIntIsReadBack() = runStorageTest {
        val storage = open()
        storage.saveInt("count", -42)
        storage.savedIntFlow("count").awaitValue(-42, saveVisibleImmediately)
        close(storage)
    }

    @Test
    fun activeCollectorSeesLaterSaves() = runStorageTest {
        val storage = open()
        val seen = MutableStateFlow<List<String?>>(emptyList())
        val job = launch(callerDispatcher) {
            storage.savedStringFlow("theme").collect { value -> seen.update { it + value } }
        }
        storage.saveString("theme", "one")
        awaitTrue { "one" in seen.value }
        storage.saveString("theme", "two")
        awaitTrue { seen.value.lastOrNull() == "two" }
        job.cancel()
        close(storage)
    }

    @Test
    fun keysAreIndependent() = runStorageTest {
        val storage = open()
        storage.saveString("a", "1")
        storage.saveString("b", "2")
        storage.savedStringFlow("a").awaitValue("1", saveVisibleImmediately)
        storage.savedStringFlow("b").awaitValue("2", saveVisibleImmediately)
        close(storage)
    }

    @Test
    fun keysWithSeparatorsAndUnicodeRoundTrip() = runStorageTest {
        val key = "a:b=c dé"
        val value = "line one\nline two: x = y ü \\ #!"
        val storage = open()
        storage.saveString(key, value)
        storage.savedStringFlow(key).awaitValue(value, saveVisibleImmediately)
        if (persistent) {
            close(storage)
            val reopened = open()
            reopened.savedStringFlow(key).awaitValue(value, false)
            close(reopened)
        } else {
            close(storage)
        }
    }

    @Test
    fun valuesSurviveReopening() = runStorageTest {
        if (!persistent) return@runStorageTest
        val storage = open()
        storage.saveString("theme", "dark")
        storage.saveInt("count", 7)
        storage.savedStringFlow("theme").awaitValue("dark", saveVisibleImmediately)
        storage.savedIntFlow("count").awaitValue(7, saveVisibleImmediately)
        close(storage)

        val reopened = open()
        reopened.savedStringFlow("theme").awaitValue("dark", false)
        reopened.savedIntFlow("count").awaitValue(7, false)
        close(reopened)
    }

    @Test
    fun stringAndIntWithTheSameNameFollowTheDeclaredSharing() = runStorageTest {
        val storage = open()
        when (keySharing) {
            KeySharing.SEPARATE -> {
                storage.saveString("shared", "text")
                storage.saveInt("shared", 5)
                storage.savedStringFlow("shared").awaitValue("text", saveVisibleImmediately)
                storage.savedIntFlow("shared").awaitValue(5, saveVisibleImmediately)
            }

            KeySharing.SAVE_INT_UPDATES_STRING_FLOW -> {
                storage.saveString("shared", "text")
                storage.savedStringFlow("shared").awaitValue("text", saveVisibleImmediately)
                storage.saveInt("shared", 5)
                storage.savedIntFlow("shared").awaitValue(5, saveVisibleImmediately)
                storage.savedStringFlow("shared").awaitValue("5", saveVisibleImmediately)
            }

            KeySharing.ONE_TYPED_SLOT_READ_OF_OTHER_TYPE_THROWS -> {
                storage.saveString("shared", "text")
                storage.savedStringFlow("shared").awaitValue("text", saveVisibleImmediately)
                storage.saveInt("shared", 5)
                // Until the int lands, the int flow reads a string and throws; retry until it holds.
                awaitTrue { runCatching { storage.savedIntFlow("shared").first() == 5 }.getOrDefault(false) }
                assertFailsWith<ClassCastException> { storage.savedStringFlow("shared").first() }
            }
        }
        close(storage)
    }

    @Test
    fun quickSavesOfDifferentKeysAllSurvive() = runStorageTest {
        val storage = open()
        val jobs = listOf("a", "b", "c", "d").map { key ->
            launch(callerDispatcher) { repeat(SAVES_PER_CALLER) { storage.saveInt(key, it + 1) } }
        }
        jobs.forEach { it.join() }
        listOf("a", "b", "c", "d").forEach { key -> storage.awaitFinalValue(key) }
        close(storage)

        if (persistent) {
            val reopened = open()
            listOf("a", "b", "c", "d").forEach { key ->
                reopened.awaitFinalValue(key)
            }
            close(reopened)
        }
    }

    private suspend fun Storage.awaitFinalValue(key: String) {
        if (sameKeyOrderPreserved) {
            savedIntFlow(key).awaitValue(SAVES_PER_CALLER, saveVisibleImmediately)
        } else {
            withTimeout(TIMEOUT_MS) { savedIntFlow(key).first { it != null } }
        }
    }

    private suspend fun <T> Flow<T?>.awaitValue(expected: T, immediate: Boolean) {
        if (immediate) {
            assertEquals(expected, first())
        } else {
            assertEquals(expected, withTimeout(TIMEOUT_MS) { first { it == expected } })
        }
    }

    private suspend fun awaitTrue(condition: suspend () -> Boolean) {
        withTimeout(TIMEOUT_MS) {
            while (!condition()) delay(POLL_MS)
        }
        assertTrue(condition())
    }

    private companion object {
        const val SAVES_PER_CALLER = 25
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 10L
    }
}
