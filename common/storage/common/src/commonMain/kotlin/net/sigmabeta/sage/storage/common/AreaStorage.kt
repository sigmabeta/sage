package net.sigmabeta.sage.storage.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A synchronous string key/value area, such as a browser's `localStorage`. */
interface StorageArea {
    fun getItem(key: String): String?

    fun setItem(key: String, value: String)
}

/**
 * A [Storage] over a [StorageArea]: values are plain text under `keyPrefix + key`, so an int is
 * its decimal text and a string and an int with the same name share one slot.
 *
 * The area does not push changes, so a per-key flow mirrors it: a save updates the area and the
 * flow together, and a change made elsewhere (another browser tab) is passed to
 * [onExternalChange]. Not thread-safe; use it from one thread, as a browser page does.
 */
class AreaStorage(
    private val area: StorageArea,
    private val keyPrefix: String = "",
) : Storage {
    private val stringFlows = mutableMapOf<String, MutableStateFlow<String?>>()
    private val intFlows = mutableMapOf<String, MutableStateFlow<Int?>>()

    override fun saveString(key: String, value: String) {
        area.setItem(keyPrefix + key, value)
        stringFlow(key).value = value
    }

    override fun savedStringFlow(key: String): Flow<String?> = stringFlow(key).asStateFlow()

    override fun saveInt(key: String, value: Int) {
        area.setItem(keyPrefix + key, value.toString())
        intFlow(key).value = value
        // A string flow of the same key shares the slot, so it follows.
        stringFlows[key]?.value = value.toString()
    }

    override fun savedIntFlow(key: String): Flow<Int?> = intFlow(key).asStateFlow()

    /**
     * Applies a change another party made to the area. [storedKey] is the full key (with prefix)
     * and [newValue] its new text or null if removed. A null [storedKey] means the whole area was
     * cleared: every flow is re-read from the area.
     */
    fun onExternalChange(storedKey: String?, newValue: String?) {
        if (storedKey == null) {
            stringFlows.forEach { (key, flow) -> flow.value = area.getItem(keyPrefix + key) }
            intFlows.forEach { (key, flow) -> flow.value = area.getItem(keyPrefix + key)?.toIntOrNull() }
            return
        }
        if (!storedKey.startsWith(keyPrefix)) return
        val key = storedKey.removePrefix(keyPrefix)
        stringFlows[key]?.value = newValue
        intFlows[key]?.value = newValue?.toIntOrNull()
    }

    private fun stringFlow(key: String): MutableStateFlow<String?> =
        stringFlows.getOrPut(key) { MutableStateFlow(area.getItem(keyPrefix + key)) }

    private fun intFlow(key: String): MutableStateFlow<Int?> =
        intFlows.getOrPut(key) { MutableStateFlow(area.getItem(keyPrefix + key)?.toIntOrNull()) }
}
