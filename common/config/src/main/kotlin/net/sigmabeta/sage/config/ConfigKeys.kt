package net.sigmabeta.sage.config

import org.tomlj.TomlArray
import org.tomlj.TomlInvalidTypeException
import org.tomlj.TomlTable

/**
 * A config file's settings, recording every key the loader reads. [rejectUnknown] then refuses any key nothing
 * read: silently ignoring one reads as applied, and a mistyped key would never be noticed. Recording the reads,
 * rather than listing the keys separately, keeps the two from drifting.
 *
 * Keys are dotted paths: `socket` is a top-level setting, `schedule.at` is `at` in the `[schedule]` table.
 * A value of the wrong type is a [ConfigException] naming the file and the key.
 */
class ConfigKeys(private val table: TomlTable, val filePath: String) {
    private val read = linkedSetOf<String>()
    private val sections = linkedMapOf<String, List<ConfigKeys>>()
    private var context: String = ""

    private constructor(table: TomlTable, filePath: String, context: String) : this(table, filePath) {
        this.context = context
    }

    /** Every key read so far, in the order first read. */
    val readKeys: Set<String> get() = read.toSet()

    /** The string at [key], or null when it is absent. */
    fun string(key: String): String? = typed(key) { table.getString(key) }

    /** The integer at [key], or null when it is absent. */
    fun long(key: String): Long? = typed(key) { table.getLong(key) }

    /** The boolean at [key], or null when it is absent. */
    fun boolean(key: String): Boolean? = typed(key) { table.getBoolean(key) }

    /** The number at [key] (an integer is widened), or null when it is absent. */
    fun double(key: String): Double? = typed(key) {
        if (table.isLong(key)) table.getLong(key)?.toDouble() else table.getDouble(key)
    }

    /** The array of strings at [key], or null when it is absent; anything else under [key] is an error. */
    fun strings(key: String): List<String>? = typed(key) {
        table.getArray(key)?.let { array -> stringsOf(key, array) }
    }

    /**
     * The entries of the `[key]` array of tables (`[[section]]`), in file order, or null when [key] is absent.
     * Each entry is its own reader with entry-local keys; [rejectUnknown] on this reader also refuses keys
     * nobody read inside any entry, naming the section and the 1-based entry. A value under [key] that is not a
     * list of tables, or an array holding anything but tables, is a [ConfigException] naming the file and [key].
     */
    fun tables(key: String): List<ConfigKeys>? {
        sections[key]?.let { return it }
        return typed(key) {
            table.getArray(key)?.let { array ->
                val entries = (0 until array.size()).map { index ->
                    val entry = array.get(index) as? TomlTable
                        ?: throw ConfigException(
                            "config $filePath: setting \"$key\": entry ${index + 1} is not a table",
                        )
                    ConfigKeys(entry, filePath, "$context[$key] entry ${index + 1}: ")
                }
                sections[key] = entries
                entries
            }
        }
    }

    /**
     * Fails on every setting no read asked for, naming the file and each one in key order. A key that is a
     * top-level setting but sits inside a table (it was appended after a `[table]` header) gets a hint saying so.
     * Keys nobody read inside any [tables] entry are named with their section and 1-based entry too.
     */
    fun rejectUnknown() {
        val named = unknownMessages()
        if (named.isEmpty()) return
        throw ConfigException("config $filePath: ${named.joinToString("; ")}")
    }

    private fun unknownMessages(): List<String> {
        val own = unknownSettings().map { context + it }
        val insideEntries = sections.flatMap { (_, entries) -> entries.flatMap { entry -> entry.unknownMessages() } }
        return own + insideEntries
    }

    private fun unknownSettings(): List<String> {
        val present = linkedSetOf<String>()
        collect(emptyList(), table, present)
        val tables = read.flatMap { key -> key.split('.').dropLast(1).runningReduce { acc, part -> "$acc.$part" } }
            .toSet()
        val topLevel = read.filter { '.' !in it }.toSet()
        val unknown = present.filter { it !in read && it !in tables }.sorted()
        return unknown.map { path ->
            val leaf = path.substringAfterLast('.')
            val owner = path.substringBeforeLast('.', "")
            if (owner.isNotEmpty() && leaf in topLevel) {
                "\"$path\" is a top-level setting, not a key of [$owner]"
            } else {
                "unknown setting \"$path\""
            }
        }
    }

    private fun stringsOf(key: String, array: TomlArray): List<String> = (0 until array.size()).map { index ->
        array.get(index) as? String
            ?: throw ConfigException("config $filePath: setting \"$key\" must be a list of strings")
    }

    private fun <T> typed(key: String, get: () -> T?): T? {
        read += key
        return try {
            get()
        } catch (e: TomlInvalidTypeException) {
            throw ConfigException("config $filePath: setting \"$key\": ${e.message}", e)
        }
    }

    private fun collect(prefix: List<String>, from: TomlTable, into: MutableSet<String>) {
        for (key in from.keySet()) {
            val path = prefix + key
            into += path.joinToString(".")
            if (from.isTable(listOf(key))) from.getTable(listOf(key))?.let { collect(path, it, into) }
        }
    }
}
