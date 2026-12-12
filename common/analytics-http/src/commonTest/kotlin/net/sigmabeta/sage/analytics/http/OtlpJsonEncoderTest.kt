package net.sigmabeta.sage.analytics.http

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.sigmabeta.sage.appinfo.AppInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

class OtlpJsonEncoderTest {
    private val now = Instant.fromEpochSeconds(1_700_000_000, 123_456_789)
    private val clock = object : Clock {
        override fun now(): Instant = now
    }

    private fun encoder(isDebug: Boolean = false) = OtlpJsonEncoder(
        serviceName = "demo",
        installId = "install-1",
        appInfo = AppInfo(
            isDebug = isDebug,
            versionName = "1.2.3",
            versionCode = 42,
            buildTimeMs = null,
            buildBranch = "main",
        ),
        clock = clock,
    )

    private fun JsonObject.attributes(): Map<String, JsonObject> =
        getValue("attributes").jsonArray.associate {
            it.jsonObject.getValue("key").jsonPrimitive.content to it.jsonObject.getValue("value").jsonObject
        }

    @Test
    fun `wraps records in one resource and one scope, in order`() {
        val encoder = encoder()
        val first = encoder.encodeRecord(TelemetryEvent("first"))
        val second = encoder.encodeRecord(TelemetryEvent("second"))

        val body = encoder.envelope(listOf(first, second))

        val resourceLogs = body.getValue("resourceLogs").jsonArray
        assertEquals(1, resourceLogs.size)
        val scopeLogs = resourceLogs[0].jsonObject.getValue("scopeLogs").jsonArray
        assertEquals(1, scopeLogs.size)
        val scope = scopeLogs[0].jsonObject
        val scopeName = scope.getValue("scope").jsonObject.getValue("name").jsonPrimitive.content
        assertEquals("net.sigmabeta.sage.analytics.http", scopeName)
        assertEquals(JsonArray(listOf(first, second)), scope.getValue("logRecords"))
    }

    @Test
    fun `carries the service identity as resource attributes`() {
        val resource = encoder().envelope(emptyList())
            .getValue("resourceLogs").jsonArray[0].jsonObject.getValue("resource").jsonObject

        assertEquals(
            mapOf(
                "service.name" to string("demo"),
                "service.version" to string("1.2.3"),
                "service.instance.id" to string("install-1"),
                "deployment.environment" to string("release"),
                "sage.version_code" to value("intValue", JsonPrimitive("42")),
                "sage.build_branch" to string("main"),
            ),
            resource.attributes(),
        )
    }

    @Test
    fun `names a debug build's environment debug`() {
        val resource = encoder(isDebug = true).envelope(emptyList())
            .getValue("resourceLogs").jsonArray[0].jsonObject.getValue("resource").jsonObject

        assertEquals(string("debug"), resource.attributes().getValue("deployment.environment"))
    }

    @Test
    fun `encodes a record with its name, time as a decimal string and every attribute kind`() {
        val record = encoder().encodeRecord(
            TelemetryEvent(
                name = "sage.thing",
                severity = TelemetrySeverity.WARN,
                attributes = linkedMapOf(
                    "s" to TelemetryValue.Text("text"),
                    "i" to TelemetryValue.Integer(9_007_199_254_740_993L),
                    "d" to TelemetryValue.Decimal(1.5),
                    "b" to TelemetryValue.Flag(true),
                ),
                timestamp = Instant.fromEpochSeconds(1, 5),
            ),
        )

        assertEquals(JsonPrimitive("1000000005"), record.getValue("timeUnixNano"))
        assertEquals(JsonPrimitive(13), record.getValue("severityNumber"))
        assertEquals(JsonPrimitive("WARN"), record.getValue("severityText"))
        assertEquals(string("sage.thing"), record.getValue("body"))
        assertEquals(
            mapOf(
                "event.name" to string("sage.thing"),
                "s" to string("text"),
                "i" to value("intValue", JsonPrimitive("9007199254740993")),
                "d" to value("doubleValue", JsonPrimitive(1.5)),
                "b" to value("boolValue", JsonPrimitive(true)),
            ),
            record.attributes(),
        )
    }

    @Test
    fun `stamps an event without a timestamp with the clock`() {
        val record = encoder().encodeRecord(TelemetryEvent("x"))

        assertEquals(JsonPrimitive("1700000000123456789"), record.getValue("timeUnixNano"))
    }

    @Test
    fun `sends a non-finite double as a string so the record stays valid JSON`() {
        val record = encoder().encodeRecord(
            TelemetryEvent("x", attributes = mapOf("nan" to TelemetryValue.Decimal(Double.NaN))),
        )

        assertEquals(string("NaN"), record.attributes().getValue("nan"))
        assertEquals(record, Json.parseToJsonElement(record.toString()))
    }

    @Test
    fun `maps every severity to its OTLP number and text`() {
        val expected = mapOf(
            TelemetrySeverity.TRACE to 1,
            TelemetrySeverity.DEBUG to 5,
            TelemetrySeverity.INFO to 9,
            TelemetrySeverity.WARN to 13,
            TelemetrySeverity.ERROR to 17,
            TelemetrySeverity.FATAL to 21,
        )
        assertEquals(TelemetrySeverity.entries.toSet(), expected.keys)

        expected.forEach { (severity, number) ->
            val record = encoder().encodeRecord(TelemetryEvent("x", severity = severity))
            assertEquals(JsonPrimitive(number), record.getValue("severityNumber"), "$severity")
            assertEquals(JsonPrimitive(severity.name), record.getValue("severityText"), "$severity")
        }
    }

    private fun string(text: String) = value("stringValue", JsonPrimitive(text))

    private fun value(kind: String, primitive: JsonPrimitive) = JsonObject(mapOf(kind to primitive))
}
