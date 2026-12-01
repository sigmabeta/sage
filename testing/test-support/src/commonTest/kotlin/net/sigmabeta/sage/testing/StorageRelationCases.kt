package net.sigmabeta.sage.testing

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
import net.sigmabeta.sage.storage.common.Storage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The storage contract's cases for one key relation, mirrored from the storage module's own
 * contract test (a test source set cannot be depended on). The same assertions run against
 * [FakeStorage] and against each real backend that has the same relation, so the fake cannot drift
 * from the backends without a failing test.
 */
abstract class StorageRelationCases {
    protected abstract val keySharing: KeySharing

    /** True when a save is visible in a flow collected right after the call returns. */
    protected abstract val saveVisibleImmediately: Boolean

    protected abstract fun open(): Storage

    protected open suspend fun close(storage: Storage) = Unit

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
        storage.savedStringFlow("theme").awaitValue("dark")
        close(storage)
    }

    @Test
    fun savedIntIsReadBack() = runStorageTest {
        val storage = open()
        storage.saveInt("count", -42)
        storage.savedIntFlow("count").awaitValue(-42)
        close(storage)
    }

    @Test
    fun activeCollectorSeesLaterSaves() = runStorageTest {
        val storage = open()
        val seen = MutableStateFlow<List<String?>>(emptyList())
        val job = launch(Dispatchers.Unconfined) {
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
        storage.savedStringFlow("a").awaitValue("1")
        storage.savedStringFlow("b").awaitValue("2")
        close(storage)
    }

    @Test
    fun keysWithSeparatorsAndUnicodeRoundTrip() = runStorageTest {
        val key = "a:b=c dé"
        val value = "line one\nline two: x = y ü \\ #!"
        val storage = open()
        storage.saveString(key, value)
        storage.savedStringFlow(key).awaitValue(value)
        close(storage)
    }

    @Test
    fun stringAndIntWithTheSameNameFollowTheDeclaredRelation() = runStorageTest {
        val storage = open()
        when (keySharing) {
            KeySharing.SEPARATE -> {
                storage.saveString("shared", "text")
                storage.saveInt("shared", 5)
                storage.savedStringFlow("shared").awaitValue("text")
                storage.savedIntFlow("shared").awaitValue(5)
            }

            KeySharing.SAVE_INT_MOVES_STRING_FLOW -> {
                storage.saveString("shared", "text")
                storage.savedStringFlow("shared").awaitValue("text")
                storage.saveInt("shared", 5)
                storage.savedIntFlow("shared").awaitValue(5)
                storage.savedStringFlow("shared").awaitValue("5")
            }

            KeySharing.ONE_TYPED_SLOT -> {
                storage.saveString("shared", "text")
                storage.savedStringFlow("shared").awaitValue("text")
                storage.saveInt("shared", 5)
                awaitTrue { runCatching { storage.savedIntFlow("shared").first() == 5 }.getOrDefault(false) }
                assertFailsWith<ClassCastException> { storage.savedStringFlow("shared").first() }
            }
        }
        close(storage)
    }

    @Test
    fun savingAStringDoesNotMoveTheIntFlowWhereOnlyIntSavesMoveTheString() = runStorageTest {
        if (keySharing != KeySharing.SAVE_INT_MOVES_STRING_FLOW) return@runStorageTest
        val storage = open()
        storage.saveInt("shared", 5)
        storage.savedIntFlow("shared").awaitValue(5)

        storage.saveString("shared", "9")

        storage.savedStringFlow("shared").awaitValue("9")
        assertEquals(5, storage.savedIntFlow("shared").first())
        close(storage)
    }

    @Test
    fun theLaterTypeReplacesTheEarlierWhereTheSlotIsTyped() = runStorageTest {
        if (keySharing != KeySharing.ONE_TYPED_SLOT) return@runStorageTest
        val storage = open()
        storage.saveInt("shared", 5)
        storage.savedIntFlow("shared").awaitValue(5)

        storage.saveString("shared", "text")

        awaitTrue { runCatching { storage.savedStringFlow("shared").first() == "text" }.getOrDefault(false) }
        assertFailsWith<ClassCastException> { storage.savedIntFlow("shared").first() }
        close(storage)
    }

    private suspend fun <T> Flow<T?>.awaitValue(expected: T) {
        if (saveVisibleImmediately) {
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
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 10L
    }
}
