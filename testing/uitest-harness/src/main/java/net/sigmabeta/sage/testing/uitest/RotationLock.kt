package net.sigmabeta.sage.testing.uitest

/** A phone's two rotation settings as the system stores them; null when one was never set. */
internal data class RotationSettings(val autoRotate: String?, val userRotation: String?)

/** The rotation settings of the phone under test. */
internal interface PhoneRotation {
    fun read(): RotationSettings

    fun write(settings: RotationSettings)

    /** The settings that an earlier process noted and that are not restored yet, or null. */
    fun readNote(): RotationSettings?

    /** Notes [own] on the phone, and has the phone restore them and drop the note once this process is gone. */
    fun restoreWhenProcessEnds(own: RotationSettings)
}

/**
 * Locks [phone] to portrait from a process's first spec until the process ends, so that only the first spec
 * pays for it.
 *
 * Restoring is arranged before anything changes, and does not depend on how the process ends.
 */
internal class RotationLock(private val phone: PhoneRotation) {
    private var restoreArranged = false

    /** Before each spec: locks the phone, unless it still is locked. A spec may have rotated it. */
    fun lock() {
        if (!restoreArranged) {
            phone.restoreWhenProcessEnds(ownSettings())
            restoreArranged = true
        }
        if (phone.read() != LOCKED) phone.write(LOCKED)
    }

    private fun ownSettings(): RotationSettings {
        // The note first: an earlier run's restore may be under way, and drops the note after the settings are back.
        val noted = phone.readNote()
        val current = phone.read()
        return if (noted != null && current.isLeftoverOf(noted)) noted else current
    }

    /**
     * Whether a run that noted [own] can have left these settings: its lock, or what the system made of the
     * lock when the run ended. Anything else was set since.
     */
    private fun RotationSettings.isLeftoverOf(own: RotationSettings): Boolean =
        (autoRotate == own.autoRotate || autoRotate == LOCKED.autoRotate) &&
            (userRotation == own.userRotation || userRotation == LOCKED.userRotation)

    companion object {
        /** Auto-rotate off, and the phone's natural rotation: portrait. */
        val LOCKED = RotationSettings(autoRotate = "0", userRotation = "0")
    }
}
