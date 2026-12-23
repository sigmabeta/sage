package net.sigmabeta.sage.telemetry

import net.sigmabeta.sage.analytics.http.TelemetryEvent
import net.sigmabeta.sage.analytics.http.TelemetryValue
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** The shared Events' names and attributes, which installed apps and dashboards already rely on. */
class TelemetryEventsTest {
    private val sink = RecordingSink()

    @Test
    fun `app_open has no attributes`() {
        telemetry().recordAppOpen()

        assertEquals(listOf(TelemetryEvent("app_open")), sink.events)
    }

    @Test
    fun `screen_view carries the route key's simple class name and nothing else`() {
        val telemetry = telemetry()

        telemetry.recordScreenView(Settings)
        telemetry.recordScreenView(Detail(id = 4242, title = "Secret Name"))

        assertEquals(
            listOf(
                TelemetryEvent("screen_view", attributes = mapOf("screen" to TelemetryValue.Text("Settings"))),
                TelemetryEvent("screen_view", attributes = mapOf("screen" to TelemetryValue.Text("Detail"))),
            ),
            sink.events,
        )
    }

    @Test
    fun `a screen equal to the previous one is not sent again`() {
        val telemetry = telemetry()

        telemetry.recordScreenView(Settings)
        telemetry.recordScreenView(Settings)
        telemetry.recordScreenView(Detail(id = 1, title = "a"))
        telemetry.recordScreenView(Detail(id = 2, title = "b"))
        telemetry.recordScreenView(Settings)

        assertEquals(
            listOf("Settings", "Detail", "Settings"),
            sink.events.map { (it.attributes.getValue("screen") as TelemetryValue.Text).value },
        )
    }

    @Test
    fun `error carries only the operation`() {
        telemetry().recordError(operation = "Importer")

        assertEquals(
            listOf(TelemetryEvent("error", attributes = mapOf("operation" to TelemetryValue.Text("Importer")))),
            sink.events,
        )
    }

    @Test
    fun `crash carries its four fields, the recent error tags joined by newlines, and its own time`() {
        telemetry().recordCrash(
            TelemetryCrash(
                exceptionClass = "java.lang.IllegalStateException",
                thread = "main",
                stack = "java.lang.IllegalStateException\n\tat com.example.app.Main.run(Main.kt:12)",
                recentErrors = listOf("Scanner", "Importer"),
                timestamp = Instant.fromEpochMilliseconds(123_456_789L),
            ),
        )

        assertEquals(
            listOf(
                TelemetryEvent(
                    "crash",
                    attributes = mapOf(
                        "exception_class" to TelemetryValue.Text("java.lang.IllegalStateException"),
                        "thread" to TelemetryValue.Text("main"),
                        "stack" to TelemetryValue.Text(
                            "java.lang.IllegalStateException\n\tat com.example.app.Main.run(Main.kt:12)",
                        ),
                        "recent_errors" to TelemetryValue.Text("Scanner\nImporter"),
                    ),
                    timestamp = Instant.fromEpochMilliseconds(123_456_789L),
                ),
            ),
            sink.events,
        )
    }

    @Test
    fun `search_performed carries the result count and the screen's type`() {
        telemetry().recordSearch(resultCount = 7, destination = Detail(id = 1, title = "Secret query"))

        assertEquals(
            listOf(
                TelemetryEvent(
                    "search_performed",
                    attributes = mapOf(
                        "result_count" to TelemetryValue.Integer(7),
                        "screen" to TelemetryValue.Text("Detail"),
                    ),
                ),
            ),
            sink.events,
        )
    }

    @Test
    fun `an app's own actions are sent by wire name with an optional enum-built detail`() {
        val telemetry = telemetry()

        telemetry.recordAction(SampleAction.FOLDER_ADDED)
        telemetry.recordAction(SampleAction.FAVORITE_TOGGLED, TelemetryDetail.of(DetailName.KIND, Kind.ALBUM))
        telemetry.recordAction(SampleAction.SETTING_CHANGED, TelemetryDetail.of(Setting.LARGE_FONT, true))

        assertEquals(
            listOf(
                mapOf("action" to "folder_added"),
                mapOf("action" to "favorite_toggled", "detail" to "kind=album"),
                mapOf("action" to "setting_changed", "detail" to "large_font=on"),
            ),
            sink.events.map { event -> event.attributes.mapValues { (it.value as TelemetryValue.Text).value } },
        )
        assertEquals(setOf("action"), sink.events.map { it.name }.toSet())
    }

    @Test
    fun `an app's own Event reaches the sink unchanged`() {
        telemetry().recordImportFinished(files = 40)

        assertEquals(
            listOf(TelemetryEvent("import_finished", attributes = mapOf("files" to TelemetryValue.Integer(40)))),
            sink.events,
        )
    }

    @Test
    fun `nothing is recorded on any path while consent is off`() {
        val telemetry = telemetry(consent = FakeTelemetryConsent(initial = false))

        telemetry.recordAppOpen()
        telemetry.recordScreenView(Settings)
        telemetry.recordError(operation = "Importer")
        telemetry.recordCrash(TelemetryCrash("Type", "main", "stack", emptyList()))
        telemetry.recordSearch(resultCount = 3, destination = Settings)
        telemetry.recordAction(SampleAction.FOLDER_ADDED)
        telemetry.recordImportFinished(files = 1)

        assertTrue(sink.events.isEmpty(), sink.events.toString())
    }

    @Test
    fun `a screen shown while consent was off is sent when shown again with it on`() {
        val consent = FakeTelemetryConsent(initial = false)
        val telemetry = telemetry(consent)

        telemetry.recordScreenView(Settings)
        consent.setEnabled(true)
        telemetry.recordScreenView(Settings)

        assertEquals(listOf("screen_view"), sink.events.map { it.name })
    }

    private fun telemetry(consent: TelemetryConsent = FakeTelemetryConsent()): Telemetry = SinkTelemetry(sink, consent)

    // What an app declares: its Actions, the enums its details are built from, and its own Events.
    private enum class SampleAction(override val wireName: String) : TelemetryAction {
        FAVORITE_TOGGLED("favorite_toggled"),
        FOLDER_ADDED("folder_added"),
        SETTING_CHANGED("setting_changed"),
    }

    private enum class DetailName { KIND }

    private enum class Kind { ALBUM }

    private enum class Setting { LARGE_FONT }

    private fun Telemetry.recordImportFinished(files: Long) =
        record(TelemetryEvent("import_finished", attributes = mapOf("files" to TelemetryValue.Integer(files))))

    private data object Settings

    private data class Detail(val id: Long, val title: String)
}
