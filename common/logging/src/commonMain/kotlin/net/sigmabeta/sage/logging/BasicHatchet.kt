package net.sigmabeta.sage.logging

class BasicHatchet : Hatchet {
    private val errors = RecentErrors()

    override val recentErrors: List<HatchetError>
        get() = errors.snapshot()

    override fun v(message: String) = println("V: $message")

    override fun d(message: String) = println("D: $message")

    override fun i(message: String) = println("I: $message")

    override fun w(message: String) = println("W: $message")

    override fun e(message: String) {
        println("E: $message")
        errors.record(message)
    }

    override fun log(severity: Int, message: String) {
        println("${severity.toSeverityCharacter()}: $message")
        if (Severity.isRecorded(severity)) errors.record(message)
    }

    private fun Int.toSeverityCharacter() = when (this) {
        Severity.VERBOSE -> 'V'
        Severity.DEBUG -> 'D'
        Severity.INFO -> 'I'
        Severity.WARN -> 'W'
        Severity.ERROR -> 'E'
        else -> 'A'
    }
}
