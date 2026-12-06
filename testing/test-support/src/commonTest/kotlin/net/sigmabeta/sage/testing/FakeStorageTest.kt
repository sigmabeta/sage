package net.sigmabeta.sage.testing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What the fake does beyond the relation cases: seeding, failure switches, deferral. */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeStorageTest {
    @Test
    fun initialValuesAreReadableAsTheirTextAndAsAnIntWhenTheyParse() = runTest {
        val storage = FakeStorage(initial = mapOf("k" to "v", "n" to "5"))

        assertEquals("v", storage.savedStringFlow("k").first())
        assertNull(storage.savedIntFlow("k").first())
        assertEquals(5, storage.savedIntFlow("n").first())
        assertEquals("v", storage.raw("k"))
        assertNull(storage.raw("missing"))
    }

    @Test
    fun flowsAreLiveAndNeverComplete() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage()
        val seen = mutableListOf<String?>()
        val job = launch { storage.savedStringFlow("k").toList(seen) }

        storage.saveString("k", "one")
        storage.saveString("k", "two")

        assertTrue(job.isActive)
        assertEquals(listOf(null, "one", "two"), seen)
        job.cancel()
    }

    @Test
    fun theDefaultRelationLetsAnIntSaveMoveTheStringFlowButNotTheReverse() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage()
        val strings = mutableListOf<String?>()
        val ints = mutableListOf<Int?>()
        val stringJob = launch { storage.savedStringFlow("k").toList(strings) }
        val intJob = launch { storage.savedIntFlow("k").toList(ints) }

        storage.saveInt("k", 3)
        storage.saveString("k", "9")
        stringJob.cancel()
        intJob.cancel()

        assertEquals(listOf(null, "3", "9"), strings)
        assertEquals(listOf(null, 3), ints)
    }

    @Test
    fun separateSlotsKeepTheRawStringApart() = runTest {
        val storage = FakeStorage(keySharing = KeySharing.SEPARATE)

        storage.saveInt("k", 4)
        assertNull(storage.raw("k"))
        storage.saveString("k", "text")

        assertEquals("text", storage.raw("k"))
        assertEquals(4, storage.savedIntFlow("k").first())
    }

    @Test
    fun aTypedSlotThrowsOnCollectionForTheReplacedTypeAndRecoversWhenItReturns() = runTest {
        val storage = FakeStorage(keySharing = KeySharing.ONE_TYPED_SLOT)
        storage.saveInt("k", 4)

        assertFailsWith<ClassCastException> { storage.savedStringFlow("k").first() }
        assertEquals("4", storage.raw("k"))

        storage.saveString("k", "text")

        assertEquals("text", storage.savedStringFlow("k").first())
        assertFailsWith<ClassCastException> { storage.savedIntFlow("k").first() }
    }

    @Test
    fun aTypedSlotSeededFromInitialReadsAsAString() = runTest {
        val storage = FakeStorage(initial = mapOf("k" to "v"), keySharing = KeySharing.ONE_TYPED_SLOT)

        assertEquals("v", storage.savedStringFlow("k").first())
        assertFailsWith<ClassCastException> { storage.savedIntFlow("k").first() }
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
    fun failReadsAffectsStringFlowsOnly() = runTest {
        val storage = FakeStorage(initial = mapOf("n" to "5"))
        storage.failReads = true

        assertFailsWith<IllegalStateException> { storage.savedStringFlow("n") }
        assertEquals(5, storage.savedIntFlow("n").first())
    }

    @Test
    fun failIntReadsAffectsIntFlowsOnly() = runTest {
        val storage = FakeStorage(initial = mapOf("n" to "5"))
        storage.failIntReads = true

        assertFailsWith<IllegalStateException> { storage.savedIntFlow("n") }
        assertEquals("5", storage.savedStringFlow("n").first())
    }

    @Test
    fun readFailureAffectsStringFlowsOnlyAndFailsOnCollection() = runTest {
        val storage = FakeStorage(initial = mapOf("n" to "5"))
        val failure = IllegalArgumentException("cancelled mid-flight")
        storage.readFailure = failure

        val flow = storage.savedStringFlow("n")
        val thrown = assertFailsWith<IllegalArgumentException> { flow.first() }

        assertSame(failure, thrown)
        assertEquals(5, storage.savedIntFlow("n").first())
    }

    @Test
    fun intReadFailureAffectsIntFlowsOnlyAndFailsOnCollection() = runTest {
        val storage = FakeStorage(initial = mapOf("n" to "5"))
        val failure = IllegalArgumentException("int read cancelled")
        storage.intReadFailure = failure

        val flow = storage.savedIntFlow("n")

        assertSame(failure, assertFailsWith<IllegalArgumentException> { flow.first() })
        assertEquals("5", storage.savedStringFlow("n").first())
    }

    @Test
    fun interleavedReadsSeeTheValueFromBeforeAnotherWriterRanButTheFlowStaysLive() = runTest {
        val storage = FakeStorage(initial = mapOf("k" to "start"), interleaveReads = true)
        var firstSeen: String? = null
        val later = mutableListOf<String?>()
        // Queue order on the test scheduler: both readers snapshot and yield, the writer runs, the readers resume.
        launch { firstSeen = storage.savedStringFlow("k").first() }
        val collector = launch { storage.savedStringFlow("k").toList(later) }
        launch { storage.saveString("k", "later") }

        advanceUntilIdle()

        assertEquals("start", firstSeen)
        assertEquals("later", storage.raw("k"))
        assertEquals(listOf<String?>("start", "later"), later)
        assertTrue(collector.isActive)
        collector.cancel()
    }

    @Test
    fun writeExternallyWakesBothFlowsOfASharedSlot() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage()
        val strings = mutableListOf<String?>()
        val ints = mutableListOf<Int?>()
        val stringJob = launch { storage.savedStringFlow("k").toList(strings) }
        val intJob = launch { storage.savedIntFlow("k").toList(ints) }

        storage.writeExternally("k", "12")
        stringJob.cancel()
        intJob.cancel()

        assertEquals(listOf(null, "12"), strings)
        assertEquals(listOf(null, 12), ints)
        assertEquals("12", storage.raw("k"))
    }

    @Test
    fun writeExternallySucceedsWhileWritesFail() {
        val storage = FakeStorage()
        storage.failWrites = true

        storage.writeExternally("k", "v")

        assertEquals("v", storage.raw("k"))
    }

    @Test
    fun writeExternallyIsNotDeferred() {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)

        storage.writeExternally("k", "v")

        assertEquals("v", storage.raw("k"))
        assertEquals(emptyList<PendingSave>(), storage.pendingSaves)
    }

    // --- deferred saves ---

    @Test
    fun deferredSavesAreInvisibleUntilFlushed() = runTest(UnconfinedTestDispatcher()) {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        val seen = mutableListOf<String?>()
        val job = launch { storage.savedStringFlow("k").toList(seen) }

        storage.saveString("k", "one")

        assertEquals(listOf<String?>(null), seen)
        assertNull(storage.raw("k"))
        assertEquals(listOf(PendingSave("k", "one")), storage.pendingSaves)

        storage.flushSaves()

        assertEquals(listOf(null, "one"), seen)
        assertEquals("one", storage.raw("k"))
        assertEquals(emptyList<PendingSave>(), storage.pendingSaves)
        job.cancel()
    }

    @Test
    fun flushSavesAppliesInCallOrderSoTheLastSaveWins() = runTest {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        storage.saveString("k", "first")
        storage.saveString("k", "second")
        storage.saveInt("n", 3)

        storage.flushSaves()

        assertEquals("second", storage.savedStringFlow("k").first())
        assertEquals("3", storage.raw("n"))
    }

    @Test
    fun flushSaveLandsOnlyTheChosenOne() {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        storage.saveString("a", "1")
        storage.saveString("b", "2")

        storage.flushSave(1)

        assertNull(storage.raw("a"))
        assertEquals("2", storage.raw("b"))
        assertEquals(listOf(PendingSave("a", "1")), storage.pendingSaves)
    }

    @Test
    fun flushSavesInAChosenOrderLetsAnEarlierSaveOfOneKeyWin() {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        storage.saveString("k", "first")
        storage.saveString("k", "second")

        storage.flushSaves(order = listOf(1, 0))

        assertEquals("first", storage.raw("k"))
        assertEquals(emptyList<PendingSave>(), storage.pendingSaves)
    }

    @Test
    fun flushSavesWithAPartialOrderLeavesTheRestPendingInOrder() {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        storage.saveString("a", "1")
        storage.saveString("b", "2")
        storage.saveString("c", "3")

        storage.flushSaves(order = listOf(2))

        assertEquals(listOf(PendingSave("a", "1"), PendingSave("b", "2")), storage.pendingSaves)
        assertEquals("3", storage.raw("c"))
    }

    @Test
    fun flushSavesRejectsABadIndexOrARepeatWithoutApplyingAnything() {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        storage.saveString("a", "1")

        assertFailsWith<IllegalArgumentException> { storage.flushSaves(order = listOf(0, 5)) }
        assertFailsWith<IllegalArgumentException> { storage.flushSaves(order = listOf(0, 0)) }
        assertFailsWith<IllegalArgumentException> { storage.flushSave(-1) }

        assertNull(storage.raw("a"))
        assertEquals(1, storage.pendingSaves.size)
    }

    @Test
    fun failWritesRejectsADeferredSaveAtTheCallAndQueuesNothing() {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        storage.failWrites = true

        assertFailsWith<IllegalStateException> { storage.saveString("k", "v") }
        assertFailsWith<IllegalStateException> { storage.saveInt("n", 1) }

        assertEquals(emptyList<PendingSave>(), storage.pendingSaves)
        storage.failWrites = false
        storage.flushSaves()
        assertNull(storage.raw("k"))
    }

    @Test
    fun aDeferredSaveAcceptedBeforeFailWritesStillLandsOnFlush() {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        storage.saveString("k", "v")
        storage.failWrites = true

        storage.flushSaves()

        assertEquals("v", storage.raw("k"))
    }

    @Test
    fun immediateStoragesHaveNothingPendingAndFlushingIsANoOp() {
        val storage = FakeStorage()
        storage.saveString("k", "v")

        storage.flushSaves()

        assertEquals(emptyList<PendingSave>(), storage.pendingSaves)
        assertEquals("v", storage.raw("k"))
    }

    @Test
    fun deferredTypedSlotLandsTheLaterTypeWhenFlushedLast() = runTest {
        val storage = FakeStorage(keySharing = KeySharing.ONE_TYPED_SLOT, saveVisibility = SaveVisibility.DEFERRED)
        storage.saveString("k", "text")
        storage.saveInt("k", 8)

        storage.flushSaves(order = listOf(1, 0))

        assertEquals("text", storage.savedStringFlow("k").first())
    }
}
