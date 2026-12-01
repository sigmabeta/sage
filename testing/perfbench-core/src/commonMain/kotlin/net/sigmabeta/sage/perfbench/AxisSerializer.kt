package net.sigmabeta.sage.perfbench

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val CLASS_KEY = "class"

/** The `class` (and `PerfResult.axes` key) of the typed UI axis. */
const val UI_CLASS = "ui"

/** The `class` (and `PerfResult.axes` key) of the typed startup axis. */
const val STARTUP_CLASS = "startup"

/**
 * Reads and writes an [Axis] by its `class` key.
 *
 * A closed polymorphic hierarchy would reject an axis class SAGE has never heard of, which is the
 * normal case for an app-defined axis. So `ui` and `startup` decode into their typed classes and
 * every other class decodes into a [GenericAxis] holding the raw object. `class` is always written
 * first, as the typed classes always wrote it, so files written before this serializer existed
 * are read and written back byte for byte.
 */
object AxisSerializer : KSerializer<Axis> {
    override val descriptor: SerialDescriptor = JsonObject.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Axis) {
        val json = (encoder as? JsonEncoder ?: throw SerializationException("Axis is JSON-only")).json
        val (type, body) = when (value) {
            is UiAxis -> UI_CLASS to json.encodeToJsonElement(UiAxis.serializer(), value).jsonObject
            is StartupAxis -> STARTUP_CLASS to json.encodeToJsonElement(StartupAxis.serializer(), value).jsonObject
            is GenericAxis -> value.type to value.body
        }
        encoder.encodeJsonElement(
            buildJsonObject {
                put(CLASS_KEY, JsonPrimitive(type))
                body.forEach { (key, element) -> if (key != CLASS_KEY) put(key, element) }
            },
        )
    }

    override fun deserialize(decoder: Decoder): Axis {
        val jsonDecoder = decoder as? JsonDecoder ?: throw SerializationException("Axis is JSON-only")
        val obj = jsonDecoder.decodeJsonElement().jsonObject
        val type = obj[CLASS_KEY]?.jsonPrimitive?.content
            ?: throw SerializationException("axis has no '$CLASS_KEY' key")
        val body = JsonObject(obj - CLASS_KEY)
        return when (type) {
            UI_CLASS -> jsonDecoder.json.decodeFromJsonElement(UiAxis.serializer(), body)
            STARTUP_CLASS -> jsonDecoder.json.decodeFromJsonElement(StartupAxis.serializer(), body)
            else -> GenericAxis(type, body)
        }
    }
}
