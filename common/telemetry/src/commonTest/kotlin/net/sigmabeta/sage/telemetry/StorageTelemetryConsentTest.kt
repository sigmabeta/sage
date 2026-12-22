@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.RecordingHatchet
import net.sigmabeta.sage.testing.SaveVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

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
        listOf(listOf(true, false), listOf(false, true), listOf(false, true, false), listOf(true, false, true))
            .forEach { choices ->
                val storage = FakeStorage(
                    // The opposite of the first choice, so every choice is a change.
                    initial = mapOf(KEY to (!choices.first()).toString()),
                    saveVisibility = SaveVisibility.DEFERRED,
                )
                val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
                consent.enabled.first()

                choices.forEach(consent::setEnabled)
                landNewestFirst(storage)

                assertEquals(choices.last().toString(), storage.raw(KEY), "on disk after $choices")
                assertEquals(choices.last(), consent.isEnabled(), "in memory after $choices")
            }
    }

    @Test
    fun `an opt-out never flickers back on while earlier choices land`() = runTest {
        val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
        val consent = StorageTelemetryConsent(storage, backgroundScope, hatchet)
        consent.enabled.first()
        consent.setEnabled(false)
        consent.setEnabled(true)
        consent.setEnabled(false)
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { consent.enabled.collect { seen += it } }

        landNewestFirst(storage)

        assertEquals(listOf(false), seen)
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

    /** Lands every save, newest first, until none is left: the order that breaks a naive last-write-wins. */
    private fun TestScope.landNewestFirst(storage: FakeStorage) {
        runCurrent()
        while (storage.pendingSaves.isNotEmpty()) {
            storage.flushSaves(order = storage.pendingSaves.indices.reversed().toList())
            runCurrent()
        }
    }

    private companion object {
        const val KEY = "setting.telemetry.enabled"
    }
}
