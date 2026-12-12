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
 *
 * Each encoded entry is self-contained: `{"resource":{...},"logRecord":{...}}`, where the resource
 * is the identity of the build that recorded it (service, version, install id, environment, version
 * code, branch, plus the app's [resourceAttributes]). A record queued by an earlier build is
 * therefore sent under that build's identity.
 */
internal class OtlpJsonEncoder(
    serviceName: String,
    installId: String,
    appInfo: AppInfo,
    private val clock: Clock,
    resourceAttributes: Map<String, TelemetryValue> = emptyMap(),
) {
    private val environment: TelemetryValue = TelemetryValue.Text(if (appInfo.isDebug) "debug" else "release")

    private val builtInAttributes: Map<String, TelemetryValue> = linkedMapOf(
        "service.name" to TelemetryValue.Text(serviceName),
        "service.version" to TelemetryValue.Text(appInfo.versionName),
        "service.instance.id" to TelemetryValue.Text(installId),
        "deployment.environment.name" to environment,
        // The pre-1.27 semantic-conventions name, for collectors and backends that still read it.
        "deployment.environment" to environment,
        "sage.version_code" to TelemetryValue.Integer(appInfo.versionCode.toLong()),
        "sage.build_branch" to TelemetryValue.Text(appInfo.buildBranch),
    )

    /**
     * App-supplied resource keys dropped because a built-in key already uses them. The built-in
     * value is kept; this names the ignored keys so the caller can warn about the collision.
     */
    val ignoredResourceAttributes: List<String> =
        resourceAttributes.keys.filter { it in builtInAttributes }

    private val resource: JsonObject = buildJsonObject {
        // Built-ins first, then the app's keys in map order; a built-in key always wins.
        val attributes = LinkedHashMap(builtInAttributes)
        resourceAttributes.forEach { (key, value) -> if (key !in attributes) attributes[key] = value }
        putAttributes(attributes)
    }

    /** One queue entry: this build's resource and the `LogRecord`, stamped with [clock] if untimed. */
    fun encodeRecord(event: TelemetryEvent): JsonObject = buildJsonObject {
        put(RESOURCE, resource)
        putJsonObject(LOG_RECORD) {
            put("timeUnixNano", (event.timestamp ?: clock.now()).toUnixNanos().toString())
            put("severityNumber", event.severity.otlpNumber)
            put("severityText", event.severity.name)
            put("eventName", event.name)
            putJsonObject("body") { put("stringValue", event.name) }
            putAttributes(mapOf(EVENT_NAME to TelemetryValue.Text(event.name)) + event.attributes)
        }
    }

    /**
     * The request body for [entries]: one `resourceLogs` entry per distinct resource, in order of first
     * appearance, each with one scope holding its records in order. An entry that isn't a
     * [isEntry]-shaped object is left out.
     */
    fun envelope(entries: List<JsonObject>): JsonObject = buildJsonObject {
        val byResource = entries.filter(::isEntry).groupBy(
            keySelector = { it.getValue(RESOURCE) },
            valueTransform = { it.getValue(LOG_RECORD) },
        )
        putJsonArray("resourceLogs") {
            byResource.forEach { (resource, records) ->
                addJsonObject {
                    put("resource", resource)
                    putJsonArray("scopeLogs") {
                        addJsonObject {
                            putJsonObject("scope") { put("name", SCOPE_NAME) }
                            putJsonArray("logRecords") { records.forEach { add(it) } }
                        }
                    }
                }
            }
        }
    }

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

        /** The attribute that repeats the event name, for backends that predate the `eventName` field. */
        const val EVENT_NAME = "event.name"

        private const val RESOURCE = "resource"
        private const val LOG_RECORD = "logRecord"

        /** True for a queue entry as [encodeRecord] writes it; the queue skips any other line. */
        fun isEntry(entry: JsonObject): Boolean = entry[RESOURCE] is JsonObject && entry[LOG_RECORD] is JsonObject

        private const val NANOS_PER_SECOND = 1_000_000_000L

        private fun Instant.toUnixNanos(): Long = epochSeconds * NANOS_PER_SECOND + nanosecondsOfSecond
    }
}
