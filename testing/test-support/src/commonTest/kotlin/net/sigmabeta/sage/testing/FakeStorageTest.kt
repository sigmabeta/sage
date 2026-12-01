package net.sigmabeta.sage.testing

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class FakeStorageTest {
    @Test
    fun unsetKeysReadAsNull() = runTest {
        val storage = FakeStorage()

        assertNull(storage.savedStringFlow("k").first())
        assertNull(storage.savedIntFlow("k").first())
        assertNull(storage.raw("k"))
    }

    @Test
    fun initialValuesAreReadable() = runTest {
        val storage = FakeStorage(initial = mapOf("k" to "v", "n" to "5"))

        assertEquals("v", storage.savedStringFlow("k").first())
        assertEquals(5, storage.savedIntFlow("n").first())
        assertEquals("v", storage.raw("k"))
    }

    @Test
    fun savedValuesReachLiveCollectors() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage()
        val seen = mutableListOf<String?>()
        val job = launch { storage.savedStringFlow("k").toList(seen) }

        storage.saveString("k", "one")
        storage.saveString("k", "two")
        job.cancel()

        assertEquals(listOf(null, "one", "two"), seen)
    }

    @Test
    fun snapshotVisibilityShowsASaveOnlyToLaterCollections() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage(saveVisibility = SaveVisibility.SNAPSHOT)
        val flow = storage.savedStringFlow("k")
        val first = flow.toList()

        storage.saveString("k", "one")

        assertEquals(listOf<String?>(null), first)
        assertEquals(listOf<String?>("one"), flow.toList())
        assertEquals(1, storage.savedIntFlow("n").toList().size)
    }

    @Test
    fun sharedKeysLetAnIntBeReadAsAStringAndBack() = runTest {
        val storage = FakeStorage(sharedKeys = true)

        storage.saveInt("k", 7)
        assertEquals("7", storage.savedStringFlow("k").first())
        assertEquals("7", storage.raw("k"))

        storage.saveString("k", "9")
        assertEquals(9, storage.savedIntFlow("k").first())

        storage.saveString("k", "not a number")
        assertNull(storage.savedIntFlow("k").first())
    }

    @Test
    fun sharedKeysUpdateLiveCollectorsOfTheOtherType() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage(sharedKeys = true)
        val strings = mutableListOf<String?>()
        val job = launch { storage.savedStringFlow("k").toList(strings) }

        storage.saveInt("k", 3)
        job.cancel()

        assertEquals(listOf(null, "3"), strings)
    }

    @Test
    fun separateKeysKeepStringsAndIntsApart() = runTest {
        val storage = FakeStorage(sharedKeys = false)

        storage.saveString("k", "text")
        storage.saveInt("k", 4)

        assertEquals("text", storage.savedStringFlow("k").first())
        assertEquals(4, storage.savedIntFlow("k").first())
        assertEquals("text", storage.raw("k"))
    }

    @Test
    fun separateKeysIgnoreAStringWhenReadingAnInt() = runTest {
        val storage = FakeStorage(initial = mapOf("k" to "5"), sharedKeys = false)

        assertNull(storage.savedIntFlow("k").first())
        assertEquals("5", storage.savedStringFlow("k").first())
    }

    @Test
    fun failWritesRejectsBothSavesAndKeepsTheOldValue() = runTest {
        val storage = FakeStorage(initial = mapOf("k" to "old"))
        storage.failWrites = true

        assertFailsWith<IllegalStateException> { storage.saveString("k", "new") }
        assertFailsWith<IllegalStateException> { storage.saveInt("n", 1) }

        storage.failWrites = false
        assertEquals("old", storage.savedStringFlow("k").first())
        assertNull(storage.savedIntFlow("n").first())
    }

    @Test
    fun failReadsThrowsWhenAFlowIsRequested() {
        val storage = FakeStorage()
        storage.failReads = true

        assertFailsWith<IllegalStateException> { storage.savedStringFlow("k") }
        assertFailsWith<IllegalStateException> { storage.savedIntFlow("k") }
    }

    @Test
    fun readFailureFailsOnCollectionWithTheGivenThrowable() = runTest {
        val storage = FakeStorage()
        val failure = IllegalArgumentException("cancelled mid-flight")
        storage.readFailure = failure

        val flow = storage.savedStringFlow("k")
        val thrown = assertFailsWith<IllegalArgumentException> { flow.first() }

        assertSame(failure, thrown)
    }

    @Test
    fun interleavedReadsSeeTheValueFromBeforeAnotherWriterRan() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage(initial = mapOf("k" to "start"), interleaveReads = true)
        var seen: String? = null
        val job = launch { seen = storage.savedStringFlow("k").first() }

        storage.saveString("k", "later")
        job.join()

        assertEquals("start", seen)
        assertEquals("later", storage.raw("k"))
    }

    @Test
    fun writeExternallyChangesTheRawValueAndWakesCollectors() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage()
        val seen = mutableListOf<String?>()
        val job = launch { storage.savedStringFlow("k").toList(seen) }

        storage.writeExternally("k", "elsewhere")
        job.cancel()

        assertEquals(listOf(null, "elsewhere"), seen)
        assertEquals("elsewhere", storage.raw("k"))
    }

    @Test
    fun writeExternallySucceedsWhileWritesFail() {
        val storage = FakeStorage()
        storage.failWrites = true

        storage.writeExternally("k", "v")

        assertEquals("v", storage.raw("k"))
    }
}
