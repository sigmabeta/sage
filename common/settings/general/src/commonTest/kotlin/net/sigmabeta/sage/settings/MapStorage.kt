package net.sigmabeta.sage.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import net.sigmabeta.sage.storage.common.Storage

/** A [Storage] over a plain map of text, so a test sees exactly what a settings class wrote. */
internal class MapStorage(initial: Map<String, String> = emptyMap()) : Storage {
    private val values = MutableStateFlow(initial)

    /** What is stored now, key to text. */
    val stored: Map<String, String> get() = values.value

    override fun saveString(key: String, value: String) {
        values.value = values.value + (key to value)
    }

    override fun savedStringFlow(key: String): Flow<String?> = values.map { it[key] }

    override fun saveInt(key: String, value: Int) = saveString(key, value.toString())

    override fun savedIntFlow(key: String): Flow<Int?> = values.map { it[key]?.toIntOrNull() }
}
