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
    fun locksOnceForAllSpecsAndRestoresAtTheEnd() {
        repeat(3) {
            lock.lock()
            assertEquals(RotationLock.LOCKED, phone.settings)
        }
        lock.restore()

        assertEquals(own, phone.settings)
        assertNull(phone.note)
        assertEquals(listOf("note", "settings", "settings", "note"), phone.writes)
    }

    @Test
    fun aRunWithoutSpecsChangesNothing() {
        lock.restore()

        assertEquals(own, phone.settings)
        assertEquals(emptyList(), phone.writes)
    }

    @Test
    fun aSettingThatWasNeverSetIsRestoredAsAbsent() {
        val absent = RotationSettings(autoRotate = null, userRotation = null)
        val phone = FakePhone(absent)
        RotationLock(phone).lock()
        val next = RotationLock(phone)
        next.lock()
        next.restore()

        assertEquals(absent, phone.settings)
    }

    @Test
    fun locksAgainAfterASpecThatRotatedThePhone() {
        lock.lock()
        phone.settings = RotationSettings(autoRotate = "0", userRotation = "3")
        lock.lock()
        assertEquals(RotationLock.LOCKED, phone.settings)

        lock.restore()
        assertEquals(own, phone.settings)
    }

    @Test
    fun aSpecThatFailsWhileLockingLeavesTheNextOneAndTheEndToPutItRight() {
        phone.failingWrites = 1
        assertFailsWith<IllegalStateException> { lock.lock() }

        lock.lock()
        assertEquals(RotationLock.LOCKED, phone.settings)
        lock.restore()
        assertEquals(own, phone.settings)
    }

    @Test
    fun nothingIsLockedWithoutANote() {
        phone.failingNotes = 1
        assertFailsWith<IllegalStateException> { lock.lock() }

        assertEquals(own, phone.settings)
    }

    @Test
    fun aFailedRestoreKeepsTheNoteForTheNextRun() {
        lock.lock()
        phone.failingWrites = 1
        assertFailsWith<IllegalStateException> { lock.restore() }

        val next = RotationLock(phone)
        next.lock()
        next.restore()
        assertEquals(own, phone.settings)
    }

    @Test
    fun aRunAfterACrashRestoresThePhonesOwnSettings() {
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

            val next = RotationLock(phone)
            next.lock()
            assertEquals(RotationLock.LOCKED, phone.settings)
            next.restore()
            assertEquals(own, phone.settings, "after a crash that left $leftover")
        }
    }

    @Test
    fun settingsChangedSinceACrashAreThePhonesOwn() {
        lock.lock()
        val changed = RotationSettings(autoRotate = "0", userRotation = "3")
        phone.settings = changed

        val next = RotationLock(phone)
        next.lock()
        next.restore()
        assertEquals(changed, phone.settings)
    }

    @Test
    fun anUnreadableNoteIsReplaced() {
        phone.note = "1"
        lock.lock()
        assertEquals("1,1", phone.note)

        lock.restore()
        assertEquals(own, phone.settings)
    }

    private class FakePhone(var settings: RotationSettings) : PhoneRotation {
        var note: String? = null
        var failingWrites = 0
        var failingNotes = 0
        val writes = mutableListOf<String>()

        override fun read() = settings

        override fun write(settings: RotationSettings) {
            check(failingWrites-- <= 0) { "cannot write the settings" }
            writes += "settings"
            this.settings = settings
        }

        override fun readNote() = note

        override fun writeNote(note: String?) {
            check(failingNotes-- <= 0) { "cannot write the note" }
            writes += "note"
            this.note = note
        }
    }
}
