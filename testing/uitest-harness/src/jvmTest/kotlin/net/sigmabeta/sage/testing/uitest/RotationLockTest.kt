package net.sigmabeta.sage.testing.uitest

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Each [RotationLock] stands for one test process, and the [FakePhone] for what outlives it. */
class RotationLockTest {
    private val own = RotationSettings(autoRotate = "1", userRotation = "1")
    private val phone = FakePhone(own)
    private val lock = RotationLock(phone)

    @Test
    fun locksOnceForAllSpecs() {
        repeat(3) {
            lock.lock()
            assertEquals(RotationLock.LOCKED, phone.settings)
        }

        assertEquals(listOf("arrange restore", "write"), phone.calls)
        phone.endProcess()
        assertEquals(own, phone.settings)
    }

    @Test
    fun locksAgainAfterASpecThatRotatedThePhone() {
        lock.lock()
        phone.settings = RotationSettings(autoRotate = "0", userRotation = "3")
        lock.lock()
        assertEquals(RotationLock.LOCKED, phone.settings)

        phone.endProcess()
        assertEquals(own, phone.settings)
    }

    @Test
    fun aSpecThatFailsWhileLockingLeavesTheNextOneToLock() {
        phone.failingWrites = 1
        assertFailsWith<IllegalStateException> { lock.lock() }

        lock.lock()
        assertEquals(RotationLock.LOCKED, phone.settings)
        phone.endProcess()
        assertEquals(own, phone.settings)
    }

    @Test
    fun nothingIsLockedUnlessTheRestoreIsArranged() {
        phone.failingArrangements = 1
        assertFailsWith<IllegalStateException> { lock.lock() }
        assertEquals(own, phone.settings)

        lock.lock()
        assertEquals(RotationLock.LOCKED, phone.settings)
        assertEquals(own, phone.note)
    }

    @Test
    fun aRunAfterOneThatWasNotRestoredTakesTheSettingsFromTheNote() {
        val leftovers = listOf(
            RotationLock.LOCKED,
            // The system turned auto-rotate back on, but kept the locked rotation.
            RotationSettings(autoRotate = "1", userRotation = "0"),
            own,
        )
        for (leftover in leftovers) {
            val phone = FakePhone(own)
            RotationLock(phone).lock()
            phone.settings = leftover

            RotationLock(phone).lock()
            assertEquals(RotationLock.LOCKED, phone.settings)
            phone.endProcess()
            assertEquals(own, phone.settings, "after a run that left $leftover")
            assertNull(phone.note)
        }
    }

    @Test
    fun aRunThatStartsWhileTheLastOneIsRestoredNeverTakesTheLockForThePhonesOwn() {
        lock.lock()
        phone.afterRead = { phone.endProcess() }

        RotationLock(phone).lock()
        assertEquals(own, phone.note)
    }

    @Test
    fun settingsChangedSinceTheNoteAreThePhonesOwn() {
        lock.lock()
        val changed = RotationSettings(autoRotate = "0", userRotation = "3")
        phone.settings = changed

        RotationLock(phone).lock()
        phone.endProcess()
        assertEquals(changed, phone.settings)
    }

    private class FakePhone(var settings: RotationSettings) : PhoneRotation {
        var note: RotationSettings? = null
        var failingWrites = 0
        var failingArrangements = 0

        /** Runs once, right after the next read of the note or the settings. */
        var afterRead: (() -> Unit)? = null
        val calls = mutableListOf<String>()

        override fun read(): RotationSettings = settings.also { interleave() }

        override fun write(settings: RotationSettings) {
            check(failingWrites-- <= 0) { "cannot write the settings" }
            calls += "write"
            this.settings = settings
        }

        override fun readNote(): RotationSettings? = note.also { interleave() }

        override fun restoreWhenProcessEnds(own: RotationSettings) {
            check(failingArrangements-- <= 0) { "cannot arrange the restore" }
            calls += "arrange restore"
            note = own
        }

        fun endProcess() {
            settings = note ?: return
            note = null
        }

        private fun interleave() {
            val action = afterRead
            afterRead = null
            action?.invoke()
        }
    }
}
