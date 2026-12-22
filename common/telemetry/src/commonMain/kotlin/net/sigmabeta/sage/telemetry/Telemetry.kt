package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.analytics.http.TelemetryEvent

/**
 * Records an app's **Events** into **Telemetry**. Every call is non-blocking, never throws, and
 * records nothing while [TelemetryConsent] is off.
 *
 * An app adds its own Events as extension functions over [record], and its own **Actions** as an enum
 * that implements [TelemetryAction].
 */
interface Telemetry {
    /** `app_open`: once per launch, when the app has started. [TelemetryReporter.start] records it. */
    fun recordAppOpen()

    /**
     * `screen_view` for the screen [destination] leads to: a route key such as `Settings` or
     * `Detail(id = 42)`. Only the route key's simple class name is sent, never its arguments, and a
     * screen equal to the previous one is not sent again.
     */
    fun recordScreenView(destination: Any)

    /**
     * `error`: a handled error the app logged. [operation] names the part of the app that logged it: a
     * short tag set by code. Never pass the error's text, which can name the user's content.
     */
    fun recordError(operation: String)

    /**
     * `search_performed`: a finished search and how many results it had, on the screen [destination]
     * leads to (its simple class name, as in [recordScreenView]). The search text is never sent.
     */
    fun recordSearch(resultCount: Int, destination: Any)

    /**
     * `action`: one of the app's own **Actions**, with an optional structured [detail]. Only an enum
     * entry fits [action] and only enums and booleans build a [detail], so neither can carry free text.
     */
    fun <A> recordAction(action: A, detail: TelemetryDetail? = null) where A : Enum<A>, A : TelemetryAction

    /**
     * Records the app's own [event], under the same consent check as every other call. The caller
     * vouches for its attributes: counts, enum names and values that are already public, never text the
     * user wrote or a message from an exception.
     */
    fun record(event: TelemetryEvent)
}
