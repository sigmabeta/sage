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
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class OtlpJsonEncoderTest {
    private val now = Instant.fromEpochSeconds(1_700_000_000, 123_456_789)
    private val clock = object : Clock {
        override fun now(): Instant = now
    }

    private fun encoder(
        isDebug: Boolean = false,
        versionName: String = "1.2.3",
        versionCode: Int = 42,
        resourceAttributes: Map<String, TelemetryValue> = emptyMap(),
    ) = OtlpJsonEncoder(
        serviceName = "demo",
        installId = "install-1",
        appInfo = AppInfo(
            isDebug = isDebug,
            versionName = versionName,
            versionCode = versionCode,
            buildTimeMs = null,
            buildBranch = "main",
        ),
        clock = clock,
        resourceAttributes = resourceAttributes,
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
        assertEquals(
            JsonArray(listOf(first.getValue("logRecord"), second.getValue("logRecord"))),
            scope.getValue("logRecords"),
        )
    }

    @Test
    fun `sends records queued by an earlier build under that build's identity`() {
        val old = encoder(versionName = "1.0", versionCode = 10)
        val new = encoder(versionName = "2.0", versionCode = 20)
        val entries = listOf(
            old.encodeRecord(TelemetryEvent("old-1")),
            old.encodeRecord(TelemetryEvent("old-2")),
            new.encodeRecord(TelemetryEvent("new-1")),
            old.encodeRecord(TelemetryEvent("old-3")),
        )

        val resourceLogs = new.envelope(entries).getValue("resourceLogs").jsonArray.map { it.jsonObject }

        val byVersion = resourceLogs.map { resourceLog ->
            val version = resourceLog.getValue("resource").jsonObject.attributes().getValue("service.version")
            val names = resourceLog.getValue("scopeLogs").jsonArray[0].jsonObject.getValue("logRecords").jsonArray
                .map { it.jsonObject.getValue("body").jsonObject.getValue("stringValue").jsonPrimitive.content }
            version to names
        }
        assertEquals(
            listOf(
                string("1.0") to listOf("old-1", "old-2", "old-3"),
                string("2.0") to listOf("new-1"),
            ),
            byVersion,
        )
    }

    @Test
    fun `carries the service identity as resource attributes`() {
        val resource = encoder().let { it.envelope(listOf(it.encodeRecord(TelemetryEvent("x")))) }
            .getValue("resourceLogs").jsonArray[0].jsonObject.getValue("resource").jsonObject

        assertEquals(
            mapOf(
                "service.name" to string("demo"),
                "service.version" to string("1.2.3"),
                "service.instance.id" to string("install-1"),
                "deployment.environment.name" to string("release"),
                "deployment.environment" to string("release"),
                "sage.version_code" to value("intValue", JsonPrimitive("42")),
                "sage.build_branch" to string("main"),
            ),
            resource.attributes(),
        )
    }

    @Test
    fun `names a debug build's environment debug`() {
        val resource = encoder(isDebug = true).let { it.envelope(listOf(it.encodeRecord(TelemetryEvent("x")))) }
            .getValue("resourceLogs").jsonArray[0].jsonObject.getValue("resource").jsonObject

        assertEquals(string("debug"), resource.attributes().getValue("deployment.environment.name"))
        assertEquals(string("debug"), resource.attributes().getValue("deployment.environment"))
    }

    @Test
    fun `merges app resource attributes after the built-ins in map order, with their kinds`() {
        val encoder = encoder(
            resourceAttributes = linkedMapOf(
                "session.id" to TelemetryValue.Text("session-1"),
                "device.sdk" to TelemetryValue.Integer(36),
                "device.scale" to TelemetryValue.Decimal(2.75),
                "device.emulator" to TelemetryValue.Flag(false),
            ),
        )

        val attributes = encoder.resource().attributes()

        assertEquals(
            listOf(
                "service.name",
                "service.version",
                "service.instance.id",
                "deployment.environment.name",
                "deployment.environment",
                "sage.version_code",
                "sage.build_branch",
                "session.id",
                "device.sdk",
                "device.scale",
                "device.emulator",
            ),
            attributes.keys.toList(),
        )
        assertEquals(string("session-1"), attributes.getValue("session.id"))
        assertEquals(value("intValue", JsonPrimitive("36")), attributes.getValue("device.sdk"))
        assertEquals(value("doubleValue", JsonPrimitive(2.75)), attributes.getValue("device.scale"))
        assertEquals(value("boolValue", JsonPrimitive(false)), attributes.getValue("device.emulator"))
        assertEquals(emptyList(), encoder.ignoredResourceAttributes)
    }

    @Test
    fun `a built-in resource key wins over an app attribute and is reported as ignored`() {
        val encoder = encoder(
            resourceAttributes = linkedMapOf(
                "deployment.environment.name" to TelemetryValue.Text("staging"),
                "session.id" to TelemetryValue.Text("session-1"),
                "service.version" to TelemetryValue.Text("9.9.9"),
            ),
        )

        val attributes = encoder.resource().attributes()

        assertEquals(string("release"), attributes.getValue("deployment.environment.name"))
        assertEquals(string("1.2.3"), attributes.getValue("service.version"))
        assertEquals(string("session-1"), attributes.getValue("session.id"))
        assertEquals(listOf("deployment.environment.name", "service.version"), encoder.ignoredResourceAttributes)
    }

    @Test
    fun `keeps each launch's resource attributes with the events it queued`() {
        val early = encoder(resourceAttributes = mapOf("session.id" to TelemetryValue.Text("early")))
        val late = encoder(resourceAttributes = mapOf("session.id" to TelemetryValue.Text("late")))
        val entries = listOf(
            early.encodeRecord(TelemetryEvent("a")),
            late.encodeRecord(TelemetryEvent("b")),
            early.encodeRecord(TelemetryEvent("c")),
        )

        val resourceLogs = late.envelope(entries).getValue("resourceLogs").jsonArray.map { it.jsonObject }

        assertEquals(
            listOf(
                string("early") to listOf("a", "c"),
                string("late") to listOf("b"),
            ),
            resourceLogs.map { resourceLog ->
                val session = resourceLog.getValue("resource").jsonObject.attributes().getValue("session.id")
                val names = resourceLog.getValue("scopeLogs").jsonArray[0].jsonObject
                    .getValue("logRecords").jsonArray
                    .map { it.jsonObject.getValue("body").jsonObject.getValue("stringValue").jsonPrimitive.content }
                session to names
            },
        )
    }

    @Test
    fun `encodes a record with its name, time as a decimal string and every attribute kind`() {
        val record = encoder().logRecord(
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
        assertEquals(JsonPrimitive("sage.thing"), record.getValue("eventName"))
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
        val record = encoder().logRecord(TelemetryEvent("x"))

        assertEquals(JsonPrimitive("1700000000123456789"), record.getValue("timeUnixNano"))
    }

    @Test
    fun `sends a non-finite double as a string so the record stays valid JSON`() {
        val entry = encoder().encodeRecord(
            TelemetryEvent("x", attributes = mapOf("nan" to TelemetryValue.Decimal(Double.NaN))),
        )

        assertEquals(string("NaN"), entry.getValue("logRecord").jsonObject.attributes().getValue("nan"))
        assertEquals(entry, Json.parseToJsonElement(entry.toString()))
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
            val record = encoder().logRecord(TelemetryEvent("x", severity = severity))
            assertEquals(JsonPrimitive(number), record.getValue("severityNumber"), "$severity")
            assertEquals(JsonPrimitive(severity.name), record.getValue("severityText"), "$severity")
        }
    }

    private fun OtlpJsonEncoder.logRecord(event: TelemetryEvent): JsonObject =
        encodeRecord(event).getValue("logRecord").jsonObject

    private fun OtlpJsonEncoder.resource(): JsonObject =
        envelope(listOf(encodeRecord(TelemetryEvent("x"))))
            .getValue("resourceLogs").jsonArray[0].jsonObject.getValue("resource").jsonObject

    @Test
    fun `an entry is self-contained and recognised, and anything else is not`() {
        val entry = encoder().encodeRecord(TelemetryEvent("x"))

        assertTrue(OtlpJsonEncoder.isEntry(entry))
        assertFalse(OtlpJsonEncoder.isEntry(entry.getValue("logRecord").jsonObject))
        assertEquals(emptyList(), encoder().envelope(listOf(JsonObject(emptyMap()))).getValue("resourceLogs").jsonArray)
    }

    private fun string(text: String) = value("stringValue", JsonPrimitive(text))

    private fun value(kind: String, primitive: JsonPrimitive) = JsonObject(mapOf(kind to primitive))
}
