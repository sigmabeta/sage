package net.sigmabeta.sage.analytics.http

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.sigmabeta.sage.appinfo.AppInfo
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Encodes [TelemetryEvent]s as OTLP `LogRecord` JSON objects and wraps them in the logs request
 * envelope (`{"resourceLogs":[...]}`), following the OTLP/HTTP JSON mapping: 64-bit integers
 * (`timeUnixNano`, `intValue`) are decimal strings, and attribute keys keep their dots.
 */
internal class OtlpJsonEncoder(
    private val serviceName: String,
    private val installId: String,
    private val appInfo: AppInfo,
    private val clock: Clock,
) {
    /** One `LogRecord`. An event without a timestamp is stamped with [clock]'s now. */
    fun encodeRecord(event: TelemetryEvent): JsonObject = buildJsonObject {
        put("timeUnixNano", (event.timestamp ?: clock.now()).toUnixNanos().toString())
        put("severityNumber", event.severity.otlpNumber)
        put("severityText", event.severity.name)
        putJsonObject("body") { put("stringValue", event.name) }
        putAttributes(mapOf(EVENT_NAME to TelemetryValue.Text(event.name)) + event.attributes)
    }

    /** The request body for [records]: one resource, one scope, the records in order. */
    fun envelope(records: List<JsonObject>): JsonObject = buildJsonObject {
        putJsonArray("resourceLogs") {
            addJsonObject {
                putJsonObject("resource") { putAttributes(resourceAttributes()) }
                putJsonArray("scopeLogs") {
                    addJsonObject {
                        putJsonObject("scope") { put("name", SCOPE_NAME) }
                        putJsonArray("logRecords") { records.forEach { add(it) } }
                    }
                }
            }
        }
    }

    private fun resourceAttributes(): Map<String, TelemetryValue> = linkedMapOf(
        "service.name" to TelemetryValue.Text(serviceName),
        "service.version" to TelemetryValue.Text(appInfo.versionName),
        "service.instance.id" to TelemetryValue.Text(installId),
        "deployment.environment" to TelemetryValue.Text(if (appInfo.isDebug) "debug" else "release"),
        "sage.version_code" to TelemetryValue.Integer(appInfo.versionCode.toLong()),
        "sage.build_branch" to TelemetryValue.Text(appInfo.buildBranch),
    )

    private fun JsonObjectBuilder.putAttributes(attributes: Map<String, TelemetryValue>) {
        putJsonArray("attributes") {
            attributes.forEach { (key, value) ->
                addJsonObject {
                    put("key", key)
                    putJsonObject("value") { putValue(value) }
                }
            }
        }
    }

    private fun JsonObjectBuilder.putValue(value: TelemetryValue) {
        when (value) {
            is TelemetryValue.Text -> put("stringValue", value.value)
            is TelemetryValue.Integer -> put("intValue", value.value.toString())
            is TelemetryValue.Decimal -> putDecimal(value.value)
            is TelemetryValue.Flag -> put("boolValue", value.value)
        }
    }

    // JSON has no NaN or infinity, and a record that can't be parsed back is lost, so those go as text.
    private fun JsonObjectBuilder.putDecimal(value: Double) {
        if (value.isFinite()) put("doubleValue", value) else put("stringValue", value.toString())
    }

    companion object {
        /** The instrumentation scope name every batch carries. */
        const val SCOPE_NAME = "net.sigmabeta.sage.analytics.http"

        /** The attribute that repeats the event name, as OTLP's event convention expects. */
        const val EVENT_NAME = "event.name"

        private const val NANOS_PER_SECOND = 1_000_000_000L

        private fun Instant.toUnixNanos(): Long = epochSeconds * NANOS_PER_SECOND + nanosecondsOfSecond
    }
}
