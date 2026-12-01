@file:Suppress("ktlint:standard:class-naming")

package net.sigmabeta.sage.logging

/**
 * A [Hatchet] for the browser: ERROR and above to `console.error`, WARN to `console.warn`, the rest to
 * `console.log`.
 */
class ConsoleHatchet(tag: String) : RoutedHatchet(tag, thread = "js", route = ::writeToConsole)

private fun writeToConsole(severity: Int, message: String) {
    when {
        severity >= Severity.ERROR -> console.error(message)
        severity >= Severity.WARN -> console.warn(message)
        else -> console.log(message)
    }
}

private external object console {
    fun log(message: String)

    fun warn(message: String)

    fun error(message: String)
}
