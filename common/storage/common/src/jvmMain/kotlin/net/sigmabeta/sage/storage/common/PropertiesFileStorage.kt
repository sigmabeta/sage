package net.sigmabeta.sage.storage.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.sigmabeta.sage.atomicfiles.AtomicFiles
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.attribute.PosixFilePermission
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/**
 * A [Storage] kept in a `java.util.Properties` file, for desktop apps.
 *
 * Keys are namespaced by type (`string.` / `int.`), so a string key and an int key with the same
 * name stay separate. A save updates the in-memory flow first, so it is visible at once, then
 * rewrites the whole file through [AtomicFiles] (owner-only, as a temporary file would be), so a
 * crash cannot leave a half-written file. Writes are serialized, and each one rewrites every
 * key, so quick saves of different keys all end up in the file.
 *
 * The format is `Properties.store` with [header] as the first comment line, which
 * `Properties.load` reads back, so existing files and older readers keep working.
 */
class PropertiesFileStorage(
    private val file: File,
    private val header: String,
) : Storage {
    private val stringFlows = ConcurrentHashMap<String, MutableStateFlow<String?>>()
    private val intFlows = ConcurrentHashMap<String, MutableStateFlow<Int?>>()
    private val persistLock = Any()

    init {
        load()
    }

    override fun saveString(key: String, value: String) {
        stringFlow(key).value = value
        persist()
    }

    override fun savedStringFlow(key: String): Flow<String?> = stringFlow(key).asStateFlow()

    override fun saveInt(key: String, value: Int) {
        intFlow(key).value = value
        persist()
    }

    override fun savedIntFlow(key: String): Flow<Int?> = intFlow(key).asStateFlow()

    private fun stringFlow(key: String): MutableStateFlow<String?> =
        stringFlows.getOrPut(key) { MutableStateFlow(null) }

    private fun intFlow(key: String): MutableStateFlow<Int?> =
        intFlows.getOrPut(key) { MutableStateFlow(null) }

    private fun load() {
        if (!file.exists()) return
        val props = Properties()
        file.inputStream().buffered().use(props::load)
        for (name in props.stringPropertyNames()) {
            val raw = props.getProperty(name) ?: continue
            when {
                name.startsWith(STRING_PREFIX) ->
                    stringFlow(name.removePrefix(STRING_PREFIX)).value = raw

                name.startsWith(INT_PREFIX) ->
                    raw.toIntOrNull()?.let { intFlow(name.removePrefix(INT_PREFIX)).value = it }
            }
        }
    }

    private fun persist() = synchronized(persistLock) {
        val props = Properties()
        stringFlows.forEach { (key, flow) -> flow.value?.let { props.setProperty(STRING_PREFIX + key, it) } }
        intFlows.forEach { (key, flow) -> flow.value?.let { props.setProperty(INT_PREFIX + key, it.toString()) } }

        val bytes = ByteArrayOutputStream().also { props.store(it, header) }.toByteArray()
        file.parentFile?.mkdirs()
        AtomicFiles.write(file.toPath(), bytes, OWNER_ONLY)
    }

    private companion object {
        const val STRING_PREFIX = "string."
        const val INT_PREFIX = "int."
        val OWNER_ONLY = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
    }
}
