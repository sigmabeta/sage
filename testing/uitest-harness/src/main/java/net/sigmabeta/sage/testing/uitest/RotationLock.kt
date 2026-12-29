package net.sigmabeta.sage.testing.uitest

/** A phone's two rotation settings as the system stores them; null when one was never set. */
internal data class RotationSettings(val autoRotate: String?, val userRotation: String?)

/** The rotation settings of the phone under test, and a note kept on it that outlives this process. */
internal interface PhoneRotation {
    fun read(): RotationSettings

    fun write(settings: RotationSettings)

    fun readNote(): String?

    /** Replaces the note, or removes it when [note] is null. */
    fun writeNote(note: String?)
}

/**
 * Locks [phone] to portrait from a process's first spec until its test run ends, so that only the first
 * spec and the end of the run pay for it.
 *
 * The phone's own settings are noted on the phone before anything changes. A process that dies never
 * restores them, so the next run that finds the note restores what it says, not what it finds set.
 */
internal class RotationLock(private val phone: PhoneRotation) {
    private var own: RotationSettings? = null

    /** Before each spec: locks the phone, unless it still is locked. A spec may have rotated it. */
    fun lock() {
        val current = phone.read()
        if (own == null) own = noteOwn(current)
        if (current != LOCKED) phone.write(LOCKED)
    }

    /** After the last spec: gives the phone its own settings back, if [lock] ran. Keeps the note if that fails. */
    fun restore() {
        phone.write(own ?: return)
        phone.writeNote(null)
        own = null
    }

    private fun noteOwn(current: RotationSettings): RotationSettings {
        val noted = phone.readNote()?.let(::parseNote)
        if (noted != null && current.isLeftoverOf(noted)) return noted
        phone.writeNote("${current.autoRotate ?: ABSENT}$SEPARATOR${current.userRotation ?: ABSENT}")
        return current
    }

    /**
     * Whether a run that noted [own] and died can have left these settings. When it dies, the system turns
     * auto-rotate back on if it was on, and may keep the locked rotation. Anything else was set since.
     */
    private fun RotationSettings.isLeftoverOf(own: RotationSettings): Boolean =
        (autoRotate == own.autoRotate || autoRotate == LOCKED.autoRotate) &&
            (userRotation == own.userRotation || userRotation == LOCKED.userRotation)

    private fun parseNote(note: String): RotationSettings? {
        val values = note.split(SEPARATOR)
        if (values.size != 2) return null
        val (autoRotate, userRotation) = values.map { value -> value.takeIf { it != ABSENT } }
        return RotationSettings(autoRotate, userRotation)
    }

    companion object {
        /** Auto-rotate off, and the phone's natural rotation: portrait. */
        val LOCKED = RotationSettings(autoRotate = "0", userRotation = "0")

        // The note is one word, because it is an argument of a shell command.
        private const val SEPARATOR = ","
        private const val ABSENT = "absent"
    }
}
