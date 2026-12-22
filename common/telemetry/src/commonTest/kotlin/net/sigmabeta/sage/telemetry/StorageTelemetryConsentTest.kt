@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.RecordingHatchet
import net.sigmabeta.sage.testing.SaveVisibility
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class StorageTelemetryConsentTest {
    private val hatchet = RecordingHatchet()

    @Test
    fun `consent is on when nothing is stored`() = runTest {
        val consent = StorageTelemetryConsent(FakeStorage(), backgroundScope, hatchet)

        assertTrue(consent.enabled.first())
        assertTrue(consent.isEnabled())
    }

    @Test
    fun `nothing is consented before the stored choice has been read`() = runTest {
        val consent = StorageTelemetryConsent(FakeStorage(), backgroundScope, hatchet)

        assertFalse(consent.isEnabled())
        runCurrent()
        assertTrue(consent.isEnabled())
    }

    @Test
    fun `turning it off is stored under its key and holds on the next launch`() = runTest {
        val storage = FakeStorage()
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        consent.enabled.first()

        consent.setEnabled(false)

        assertFalse(consent.isEnabled())
        assertEquals("false", storage.raw("setting.telemetry.enabled"))
        val nextLaunch = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        assertFalse(nextLaunch.enabled.first())
        assertFalse(nextLaunch.isEnabled())
    }

    @Test
    fun `turning it back on resumes`() = runTest {
        val storage = FakeStorage(mapOf("setting.telemetry.enabled" to "false"))
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        assertFalse(consent.enabled.first())

        consent.setEnabled(true)

        assertTrue(consent.isEnabled())
        assertEquals("true", storage.raw("setting.telemetry.enabled"))
    }

    @Test
    fun `an unreadable stored value reads as on`() = runTest {
        val storage = FakeStorage(mapOf("setting.telemetry.enabled" to "nope"))
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)

        assertTrue(consent.enabled.first())
    }

    @Test
    fun `a late emission of the old value does not undo a write`() = runTest {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        consent.enabled.first()

        consent.setEnabled(false)
        storage.writeExternally("setting.telemetry.enabled", "true")
        runCurrent()
        assertFalse(consent.isEnabled())

        storage.flushSaves()
        runCurrent()
        assertFalse(consent.isEnabled())
    }

    @Test
    fun `the last of several quick choices wins on disk whatever order the saves land in`() = runTest {
        val rows = listOf(
            listOf(true, false),
            listOf(false, true),
            listOf(false, true, false),
            listOf(true, false, true),
        )
        // Which pending save lands next. The last order leaves the middle one of three until the end.
        val orders = mapOf<String, (Int) -> Int>(
            "oldest first" to { 0 },
            "newest first" to { pending -> pending - 1 },
            "middle last" to { pending -> if (pending > 2) 0 else pending - 1 },
        )

        val wrong = rows.flatMap { choices ->
            orders.filterValues { pick ->
                // The opposite of the first choice, so every choice is a change.
                val storage = deferredStorage(holding = !choices.first())
                val consent = loadedConsent(storage)

                choices.forEach(consent::setEnabled)
                landOneByOne(storage, pick)

                storage.raw(KEY).toBoolean() != choices.last() || consent.isEnabled() != choices.last()
            }.keys.map { order -> "$choices $order" }
        }

        assertEquals(emptyList(), wrong)
    }

    @Test
    fun `an opt-out never flickers back on while earlier choices land`() = runTest {
        val storage = deferredStorage(holding = true)
        val consent = loadedConsent(storage)
        listOf(false, true, false).forEach(consent::setEnabled)
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { consent.enabled.collect { seen += it } }

        landOneByOne(storage) { 0 }

        assertEquals(listOf(false), seen)
    }

    @Test
    fun `an opt-out after a timed-out opt-in survives the late save in either order`() = runTest {
        listOf<(Int) -> Int>({ 0 }, { pending -> pending - 1 }).forEach { pick ->
            val storage = deferredStorage(holding = false)
            val consent = loadedConsent(storage)

            consent.setEnabled(true)
            advanceTimeBy(1.minutes)
            consent.setEnabled(false)
            assertEquals(listOf<Any>("true", "false"), storage.pendingSaves.map { it.value })
            landOneByOne(storage, pick)

            assertEquals("false", storage.raw(KEY))
            assertFalse(consent.isEnabled())
        }
    }

    @Test
    fun `an opt-in that lands after a timed-out opt-out lands stays on`() = runTest {
        val storage = deferredStorage(holding = true)
        val consent = loadedConsent(storage)

        consent.setEnabled(false)
        advanceTimeBy(1.minutes)
        storage.flushSaves()
        runCurrent()
        consent.setEnabled(true)
        landOneByOne(storage) { 0 }

        assertEquals("true", storage.raw(KEY))
        assertTrue(consent.isEnabled())
    }

    @Test
    fun `an opt-out that times out and lands after a new opt-in wins`() = runTest {
        val storage = deferredStorage(holding = true)
        val consent = loadedConsent(storage)

        consent.setEnabled(false)
        advanceTimeBy(1.minutes)
        consent.setEnabled(true)
        landOneByOne(storage) { 0 }

        // It can't be told from another writer's opt-out, so disk and memory both follow it.
        assertEquals("false", storage.raw(KEY))
        assertFalse(consent.isEnabled())
    }

    @Test
    fun `an opt-out repeated after a late opt-in landed over its save is saved again`() = runTest {
        val storage = deferredStorage(holding = false)
        val consent = loadedConsent(storage)
        consent.setEnabled(true)
        advanceTimeBy(1.minutes)
        consent.setEnabled(false)

        // Off lands over off, which can't be seen, so it still counts as in flight. The late on follows.
        storage.flushSave(1)
        runCurrent()
        consent.setEnabled(true)
        storage.flushSave(0)
        runCurrent()
        consent.setEnabled(false)
        advanceTimeBy(1.minutes)
        landOneByOne(storage) { 0 }

        assertEquals("false", storage.raw(KEY))
        assertFalse(consent.isEnabled())
    }

    @Test
    fun `a write to another key does not pass for an opt-out landing`() = runTest {
        val storage = ReemittingStorage(holding = "false")
        val consent = loadedConsent(storage)
        consent.setEnabled(true)
        advanceTimeBy(1.minutes)
        consent.setEnabled(false)

        // Another key was written: the same off again, with both saves still to land.
        storage.reemit()
        runCurrent()
        storage.land(1)
        runCurrent()
        storage.land(0)
        runCurrent()
        assertFalse(consent.isEnabled())
        storage.landAll { runCurrent() }

        assertEquals("false", storage.value)
        assertFalse(consent.isEnabled())
    }

    @Test
    fun `an opt-out that failed to save is saved at the next emission`() = runTest {
        val storage = ReemittingStorage(holding = "true")
        val consent = loadedConsent(storage)
        storage.saveFailure = IllegalStateException("disk full")
        consent.setEnabled(false)
        storage.saveFailure = null

        storage.reemit()
        runCurrent()
        storage.landAll { runCurrent() }

        assertEquals("false", storage.value)
    }

    @Test
    fun `a CancellationException from the save itself is contained`() = runTest {
        val storage = ReemittingStorage(holding = "true")
        val consent = loadedConsent(storage)
        storage.saveFailure = CancellationException("store closed")

        consent.setEnabled(false)
        assertFalse(consent.isEnabled())
        storage.saveFailure = null
        consent.setEnabled(false)
        storage.landAll { runCurrent() }

        assertEquals("false", storage.value)
    }

    @Test
    fun `an opt-out made elsewhere is not undone by a late opt-in from here`() = runTest {
        val storage = deferredStorage(holding = true)
        val consent = loadedConsent(storage)
        consent.setEnabled(false)
        landOneByOne(storage) { 0 }
        consent.setEnabled(true)
        advanceTimeBy(1.minutes)

        // On in one tab, then off in another, then this tab's own late save.
        storage.writeExternally(KEY, "true")
        runCurrent()
        storage.writeExternally(KEY, "false")
        runCurrent()
        assertFalse(consent.isEnabled())
        landOneByOne(storage) { 0 }

        assertEquals("false", storage.raw(KEY))
        assertFalse(consent.isEnabled())
    }

    @Test
    fun `two writers with opposite choices settle on one value and stop saving`() = runTest {
        listOf(listOf(true, false), listOf(false, true)).forEach { (here, there) ->
            val storage = deferredStorage(holding = false)
            val tabs = listOf(loadedConsent(storage), loadedConsent(storage))

            tabs[0].setEnabled(here)
            tabs[1].setEnabled(there)
            advanceTimeBy(1.minutes)
            landOneByOne(storage) { pending -> pending - 1 }

            assertEquals(listOf(storage.raw(KEY).toBoolean()), tabs.map { it.isEnabled() }.distinct())
        }
    }

    @Test
    fun `no interleaving of one writer loses the last opt-out`() = runTest {
        repeat(INTERLEAVINGS) { seed ->
            val random = Random(seed)
            val storage = ReemittingStorage(holding = random.nextBoolean().toString())
            val consent = loadedConsent(storage)
            repeat(STEPS) { step(random, storage, listOf(consent)) }

            consent.setEnabled(false)
            repeat(STEPS) {
                step(random, storage, writers = emptyList())
                assertFalse(consent.isEnabled(), "seed $seed")
            }
            quiesce(random, storage, "seed $seed")

            assertEquals("false", storage.value, "seed $seed")
            assertFalse(consent.isEnabled(), "seed $seed")
        }
    }

    @Test
    fun `no interleaving of two writers saves forever or leaves them disagreeing with storage`() = runTest {
        repeat(INTERLEAVINGS) { seed ->
            val random = Random(seed)
            val storage = ReemittingStorage(holding = random.nextBoolean().toString())
            val tabs = listOf(loadedConsent(storage), loadedConsent(storage))
            repeat(STEPS) { step(random, storage, tabs) }

            quiesce(random, storage, "seed $seed")

            assertEquals(List(2) { storage.value.toBoolean() }, tabs.map { it.isEnabled() }, "seed $seed")
        }
    }

    @Test
    fun `an opt-out made before the stored value loads is kept and saved`() = runTest {
        val storage = FakeStorage(mapOf(KEY to "true"))
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)

        consent.setEnabled(false)
        assertFalse(consent.isEnabled())
        runCurrent()

        assertFalse(consent.isEnabled())
        assertEquals("false", storage.raw(KEY))
    }

    @Test
    fun `an opt-out is saved even when the save before it is very late`() = runTest {
        val storage = FakeStorage(mapOf(KEY to "false"), saveVisibility = SaveVisibility.DEFERRED)
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        consent.enabled.first()

        consent.setEnabled(true)
        consent.setEnabled(false)
        advanceTimeBy(1.minutes)
        assertEquals(listOf<Any>("true", "false"), storage.pendingSaves.map { it.value })
        storage.flushSaves()
        runCurrent()

        assertEquals("false", storage.raw(KEY))
        assertFalse(consent.isEnabled())
    }

    @Test
    fun `a change made elsewhere is followed once this one has settled`() = runTest {
        val storage = FakeStorage()
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        consent.enabled.first()
        consent.setEnabled(false)
        runCurrent()

        storage.writeExternally(KEY, "true")
        runCurrent()

        assertTrue(consent.isEnabled())
        assertEquals("true", storage.raw(KEY))
    }

    @Test
    fun `a failed read leaves consent off and is logged`() = runTest {
        listOf(
            FakeStorage().apply { failReads = true },
            FakeStorage().apply { readFailure = IllegalStateException("disk gone") },
        ).forEach { storage ->
            val hatchet = RecordingHatchet()
            val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
            runCurrent()

            assertFalse(consent.enabled.first())
            assertFalse(consent.isEnabled())
            assertTrue("Telemetry consent read failed" in hatchet.entries.single().message)
        }
    }

    @Test
    fun `an opt-out is still saved when the stored value could not be read`() = runTest {
        val storage = FakeStorage(mapOf(KEY to "true")).apply { failReads = true }
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        runCurrent()

        consent.setEnabled(false)

        assertEquals("false", storage.raw(KEY))
    }

    @Test
    fun `a failed save is logged and the choice holds for this launch`() = runTest {
        val storage = FakeStorage()
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        consent.enabled.first()
        storage.failWrites = true

        consent.setEnabled(false)
        advanceTimeBy(1.minutes)

        assertFalse(consent.isEnabled())
        assertTrue("Telemetry consent save failed" in hatchet.entries.single().message)
    }

    private fun deferredStorage(holding: Boolean) =
        FakeStorage(mapOf(KEY to holding.toString()), saveVisibility = SaveVisibility.DEFERRED)

    private suspend fun TestScope.loadedConsent(storage: Storage): StorageTelemetryConsent =
        StorageTelemetryConsent(storage, backgroundScope, hatchet).also { it.enabled.first() }

    /** Lands saves one at a time, each seen before the next, until none is left. [pick] takes the count. */
    private fun TestScope.landOneByOne(storage: FakeStorage, pick: (Int) -> Int) {
        runCurrent()
        var landed = 0
        while (storage.pendingSaves.isNotEmpty()) {
            check(landed++ < MAX_SAVES) { "saving never stops" }
            storage.flushSave(pick(storage.pendingSaves.size))
            runCurrent()
        }
    }

    /** One random event: a choice by one of [writers], a save landing, another key written, or time passing. */
    private fun TestScope.step(random: Random, storage: ReemittingStorage, writers: List<TelemetryConsent>) {
        when (random.nextInt(until = 5)) {
            0, 1 -> writers.randomOrNull(random)?.setEnabled(random.nextBoolean())
            2 -> if (storage.pending.isNotEmpty()) storage.land(random.nextInt(storage.pending.size))
            3 -> storage.reemit()
            4 -> advanceTimeBy(random.nextInt(until = 8).seconds)
        }
        if (random.nextBoolean()) runCurrent()
    }

    /** Lands what is left in a random order, with time for every timeout, until nothing more is saved. */
    private fun TestScope.quiesce(random: Random, storage: ReemittingStorage, message: String) {
        var landed = 0
        do {
            while (storage.pending.isNotEmpty()) {
                assertTrue(landed++ < MAX_SAVES, "saving never stops: $message")
                storage.land(random.nextInt(storage.pending.size))
                runCurrent()
            }
            advanceTimeBy(1.minutes)
        } while (storage.pending.isNotEmpty())
    }

    /** Like a DataStore: saves land when told to, in any order, and every write emits, changed or not. */
    private class ReemittingStorage(holding: String) : Storage by FakeStorage() {
        private val emissions = MutableSharedFlow<String?>(replay = 1, extraBufferCapacity = 1_000)
        val pending = mutableListOf<String>()
        var saveFailure: Throwable? = null
        var value: String = holding
            private set

        init {
            reemit()
        }

        override fun saveString(key: String, value: String) {
            saveFailure?.let { throw it }
            pending += value
        }

        override fun savedStringFlow(key: String): Flow<String?> = emissions

        fun land(index: Int) {
            value = pending.removeAt(index)
            reemit()
        }

        fun landAll(afterEach: () -> Unit) {
            while (pending.isNotEmpty()) {
                land(0)
                afterEach()
            }
        }

        fun reemit() {
            check(emissions.tryEmit(value))
        }
    }

    private companion object {
        const val KEY = "setting.telemetry.enabled"
        const val INTERLEAVINGS = 2_000
        const val STEPS = 12
        const val MAX_SAVES = 200
    }
}
