package net.sigmabeta.sage.analytics.http

import net.sigmabeta.sage.analytics.AnalyticsScreen
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.testing.RecordingHatchet
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals

private fun cancelled(): Nothing = throw CancellationException("app job cancelled")

class HttpAnalyticsTest {
    private val sink = RecordingSink()
    private var consent = true
    private val hatchet = RecordingHatchet()
    private val analytics = HttpAnalytics(sink, hatchet) { consent }

    private class RecordingSink : TelemetrySink {
        val events = mutableListOf<TelemetryEvent>()

        override fun record(event: TelemetryEvent) {
            events += event
        }
    }

    /** An app event whose toString carries user data that must never be sent. */
    private data class SharedNote(val text: String) : SageEvent()

    /** A screen enum whose toString is not its name. */
    private enum class Screen : AnalyticsScreenId {
        LIBRARY;

        override fun toString(): String = "Library screen"
    }

    /** A non-enum screen id, sent through its toString. */
    private data class DetailScreen(val kind: String) : AnalyticsScreenId

    /** A screen id whose toString throws a cancellation, as app code can. */
    private data object CancellingScreen : AnalyticsScreenId {
        override fun toString(): String = cancelled()
    }

    /** A screen id whose toString fails, as app code can. */
    private data object BrokenScreen : AnalyticsScreenId {
        override fun toString(): String = error("no screen name")
    }

    private class FileFailure(message: String) : Exception(message)

    private fun text(value: String) = TelemetryValue.Text(value)

    @Test
    fun `a screen view sends the screen, the action type and its redacted details`() {
        analytics.logScreenView(SageAction.InitWithString("/home/someone/Music/song.vgm"), AnalyticsScreen.SETTINGS)

        assertEquals(
            TelemetryEvent(
                name = "sage.screen_view",
                severity = TelemetrySeverity.INFO,
                attributes = mapOf(
                    "sage.screen" to text("SETTINGS"),
                    "sage.action.type" to text("InitWithString"),
                    "sage.action.details" to text("song.vgm"),
                ),
            ),
            sink.events.single(),
        )
    }

    @Test
    fun `a screen view without details sends no details attribute`() {
        analytics.logScreenView(SageAction.InitNoArgs, AnalyticsScreen.HUD)

        assertEquals(
            mapOf("sage.screen" to text("HUD"), "sage.action.type" to text("InitNoArgs")),
            sink.events.single().attributes,
        )
    }

    @Test
    fun `an enum screen is sent by its name and any other screen by its toString`() {
        analytics.logAction(SageAction.Resume, Screen.LIBRARY)
        analytics.logAction(SageAction.Resume, DetailScreen("album"))

        assertEquals(
            listOf(text("LIBRARY"), text("DetailScreen(kind=album)")),
            sink.events.map { it.attributes.getValue("sage.screen") },
        )
    }

    @Test
    fun `an action sends its type and screen but not its content`() {
        analytics.logAction(SageAction.SearchQueryEntered("private query"), AnalyticsScreen.SEARCH)

        assertEquals(
            TelemetryEvent(
                name = "sage.action",
                attributes = mapOf("sage.screen" to text("SEARCH"), "sage.action.type" to text("SearchQueryEntered")),
            ),
            sink.events.single(),
        )
    }

    @Test
    fun `an event sends only its type name`() {
        analytics.logEvent(SharedNote("private note"))

        assertEquals(
            TelemetryEvent(name = "sage.event", attributes = mapOf("sage.event.type" to text("SharedNote"))),
            sink.events.single(),
        )
    }

    @Test
    fun `an auto refresh sends a bare event`() {
        analytics.logAutoRefresh()

        assertEquals(TelemetryEvent(name = "sage.auto_refresh"), sink.events.single())
    }

    @Test
    fun `an error sends redacted text and the exception type at error severity`() {
        analytics.logError(
            failedOperationName = "load library",
            errorString = "could not open /storage/emulated/0/Music/a.vgm",
            error = FileFailure("""C:\Users\someone\a.vgm is locked"""),
        )

        assertEquals(
            TelemetryEvent(
                name = "sage.error",
                severity = TelemetrySeverity.ERROR,
                attributes = mapOf(
                    "sage.error.operation" to text("load library"),
                    "sage.error.message" to text("could not open a.vgm"),
                    "exception.type" to text("FileFailure"),
                    "exception.message" to text("a.vgm is locked"),
                ),
            ),
            sink.events.single(),
        )
    }

    @Test
    fun `an error without an exception message omits it, and long text is capped`() {
        analytics.logError("op", "x".repeat(1_000), IllegalStateException())

        val attributes = sink.events.single().attributes
        assertEquals(null, attributes["exception.message"])
        assertEquals(256, (attributes.getValue("sage.error.message") as TelemetryValue.Text).value.length)
    }

    @Test
    fun `records nothing while consent is off`() {
        consent = false

        analytics.logScreenView(SageAction.InitNoArgs, AnalyticsScreen.HUD)
        analytics.logAction(SageAction.Resume, AnalyticsScreen.HUD)
        analytics.logEvent(SharedNote("x"))
        analytics.logAutoRefresh()
        analytics.logError("op", "message", IllegalStateException("boom"))

        assertEquals(emptyList(), sink.events)
    }

    @Test
    fun `app code that throws while mapping never reaches the caller`() {
        analytics.logAction(SageAction.Resume, BrokenScreen)
        analytics.logScreenView(SageAction.InitNoArgs, BrokenScreen)

        analytics.logAutoRefresh()

        assertEquals(listOf(TelemetryEvent(name = "sage.auto_refresh")), sink.events)
        assertEquals(
            listOf(
                "w: Telemetry logAction failed: IllegalStateException: no screen name",
                "w: Telemetry logScreenView failed: IllegalStateException: no screen name",
            ),
            hatchet.formatted,
        )
    }

    @Test
    fun `a throwing consent check records nothing and never reaches the caller`() {
        val throwing = HttpAnalytics(sink, hatchet) { error("settings unavailable") }

        throwing.logAutoRefresh()
        throwing.logError("op", "message", IllegalStateException("boom"))

        assertEquals(emptyList(), sink.events)
    }

    @Test
    fun `a cancellation thrown by app code never reaches the caller`() {
        analytics.logAction(SageAction.Resume, CancellingScreen)

        assertEquals(emptyList(), sink.events)
    }
}
