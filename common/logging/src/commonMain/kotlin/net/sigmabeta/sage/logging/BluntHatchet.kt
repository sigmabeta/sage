package net.sigmabeta.sage.logging

/**
 * A Hatchet that doesn't print anything. Use in production. Still records errors in
 * [recentErrors] so a crash reporter can surface the last 16 — that's cheap and survives
 * having stdout logging disabled.
 */
class BluntHatchet : Hatchet {
    private val errors = RecentErrors()

    override val recentErrors: List<HatchetError>
        get() = errors.snapshot()

    override fun v(message: String) = Unit

    override fun d(message: String) = Unit

    override fun i(message: String) = Unit

    override fun w(message: String) = Unit

    override fun e(message: String) = errors.record(message)

    override fun log(severity: Int, message: String) {
        if (Severity.isRecorded(severity)) errors.record(message)
    }
}
