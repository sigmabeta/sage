package net.sigmabeta.sage.storage.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private enum class Mode { FIRST, SECOND_ONE, THIRD }

/** A [Storage] over a map of text, so a test sees exactly what a helper wrote. */
private class TextStorage(initial: Map<String, String> = emptyMap()) : Storage {
    val values = MutableStateFlow(initial)

    override fun saveString(key: String, value: String) {
        values.value = values.value + (key to value)
    }

    override fun savedStringFlow(key: String): Flow<String?> = values.map { it[key] }

    override fun saveInt(key: String, value: Int) = saveString(key, value.toString())

    override fun savedIntFlow(key: String): Flow<Int?> = values.map { it[key]?.toIntOrNull() }
}

class TypedStorageTest {
    @Test
    fun `a boolean is stored as lowercase text under the given key`() {
        val storage = TextStorage()
        storage.saveBoolean("a.key", true)
        storage.saveBoolean("b.key", false)
        assertEquals(mapOf("a.key" to "true", "b.key" to "false"), storage.values.value)
    }

    @Test
    fun `a stored boolean reads back`() = runTest {
        val storage = TextStorage(mapOf("k" to "true", "j" to "false"))
        assertEquals(true, storage.booleanFlow("k", default = false).first())
        assertEquals(false, storage.booleanFlow("j", default = true).first())
    }

    @Test
    fun `a missing or unrecognised boolean reads as the default`() = runTest {
        assertEquals(true, TextStorage().booleanFlow("k", default = true).first())
        assertEquals(false, TextStorage().booleanFlow("k", default = false).first())
        listOf("TRUE", "False", "yes", "1", "", " true", "true ").forEach { text ->
            val storage = TextStorage(mapOf("k" to text))
            assertEquals(true, storage.booleanFlow("k", default = true).first(), "'$text'")
            assertEquals(false, storage.booleanFlow("k", default = false).first(), "'$text'")
        }
    }

    @Test
    fun `a boolean flow follows later saves`() = runTest {
        val storage = TextStorage()
        val flow = storage.booleanFlow("k", default = false)
        assertEquals(false, flow.first())
        storage.saveBoolean("k", true)
        assertEquals(true, flow.first())
    }

    @Test
    fun `an enum is stored as its exact name`() {
        val storage = TextStorage()
        Mode.entries.forEachIndexed { index, mode ->
            storage.saveEnum("key$index", mode)
        }
        assertEquals(
            mapOf("key0" to "FIRST", "key1" to "SECOND_ONE", "key2" to "THIRD"),
            storage.values.value,
        )
    }

    @Test
    fun `every stored enum name reads back`() = runTest {
        Mode.entries.forEach { mode ->
            val storage = TextStorage(mapOf("k" to mode.name))
            assertEquals(mode, storage.enumFlow("k", default = Mode.THIRD).first())
        }
    }

    @Test
    fun `a missing or unrecognised enum reads as the default`() = runTest {
        // Names are matched exactly: case, ordinals and padding are all unrecognised.
        listOf(null, "", "first", "First", "SECOND", "second_one", "1", "0", " FIRST", "FIRST ").forEach { text ->
            val storage = TextStorage(if (text == null) emptyMap() else mapOf("k" to text))
            assertEquals(Mode.THIRD, storage.enumFlow("k", default = Mode.THIRD).first(), "'$text'")
            assertEquals(Mode.FIRST, storage.enumFlow("k", default = Mode.FIRST).first(), "'$text'")
        }
    }

    @Test
    fun `an enum flow follows later saves`() = runTest {
        val storage = TextStorage()
        val flow = storage.enumFlow("k", default = Mode.FIRST)
        assertEquals(Mode.FIRST, flow.first())
        storage.saveEnum("k", Mode.SECOND_ONE)
        assertEquals(Mode.SECOND_ONE, flow.first())
    }

    @Test
    fun `a key is used as given`() = runTest {
        val storage = TextStorage(mapOf("one" to "true"))
        assertEquals(true, storage.booleanFlow("one", default = false).first())
        assertEquals(false, storage.booleanFlow("two", default = false).first())
    }
}
