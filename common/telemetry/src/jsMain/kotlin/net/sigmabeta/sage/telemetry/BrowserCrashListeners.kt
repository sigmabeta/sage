package net.sigmabeta.sage.telemetry

import kotlinx.browser.window
import net.sigmabeta.sage.logging.Hatchet
import org.w3c.dom.events.EventTarget

/**
 * Turns the page's uncaught errors (`error`) and unhandled promise rejections (`unhandledrejection`)
 * into [crashes]: the error's name, its stack's frames and the tags of [hatchet]'s recent errors
 * ([browserCrash]), never a message. The listeners only observe: the browser still logs the error.
 *
 * Call it once, first thing in `main`, then [PendingCrashes.attach] when the graph exists.
 */
fun installBrowserCrashListeners(crashes: PendingCrashes, hatchet: Hatchet) =
    installCrashListeners(window, crashes, hatchet)

internal fun installCrashListeners(target: EventTarget, crashes: PendingCrashes, hatchet: Hatchet) {
    target.addEventListener("error", { event ->
        val error: dynamic = event.asDynamic().error
        crashes.record(
            browserCrash(
                name = stringProperty(error, "name"),
                stack = stringProperty(error, "stack"),
                rejection = false,
                recentErrors = hatchet.recentErrors,
            ),
        )
    })
    target.addEventListener("unhandledrejection", { event ->
        val reason: dynamic = event.asDynamic().reason
        // Kotlin/JS's Throwable is the JavaScript Error, so this is `reason instanceof Error`.
        val isError = reason is Throwable
        crashes.record(
            browserCrash(
                name = if (isError) stringProperty(reason, "name") else null,
                stack = stringProperty(reason, "stack"),
                rejection = true,
                recentErrors = hatchet.recentErrors,
            ),
        )
    })
}

/** [owner]'s [key] when it is a string; null for a missing owner or any other value. */
private fun stringProperty(owner: dynamic, key: String): String? {
    if (owner == null) return null
    return owner[key] as? String
}
