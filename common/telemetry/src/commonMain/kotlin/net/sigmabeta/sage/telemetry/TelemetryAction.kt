package net.sigmabeta.sage.telemetry

/**
 * One allowlisted **Action** an `action` Event can report. An app declares its closed set as an enum:
 *
 * ```kotlin
 * enum class MyAction(override val wireName: String) : TelemetryAction {
 *     FAVORITE_TOGGLED("favorite_toggled"),
 *     FOLDER_ADDED("folder_added"),
 * }
 * ```
 *
 * [Telemetry.recordAction] takes only enum entries, so this is a default-deny list: an action that is
 * not an entry cannot be sent.
 */
interface TelemetryAction {
    /** The name sent on the wire, fixed at compile time and independent of the entry's Kotlin name. */
    val wireName: String
}
