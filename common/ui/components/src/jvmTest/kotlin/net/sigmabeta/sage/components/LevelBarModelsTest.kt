package net.sigmabeta.sage.components

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LevelBarModelsTest {
    private fun level(id: String, value: Double = 12.0) = Level(
        id = id,
        label = id,
        value = value,
        valueText = "$value GB",
    )

    private fun model() = LevelBarListModel(
        levelBarId = "memory",
        title = "Memory",
        levels = persistentListOf(
            level("used", 12.0),
            level("reserved", 18.0),
            level("budget", 24.0),
        ),
        end = 32.0,
        startLabel = "0 GB",
        endLabel = "32 GB",
    )

    @Test
    fun `level bar defaults and derived values`() {
        val model = model()
        assertEquals("memory".hashCode().toLong(), model.dataId)
        assertEquals(ListModel.COLUMNS_ALL, model.columns)
        assertEquals(0.0, model.start)
        assertEquals(32.0, model.end)
        assertEquals("Memory", model.title)
        assertNull(model.barDescription)
        assertEquals("used", model.levels[0].id)
        assertEquals("used", model.levels[0].label)
        assertEquals(12.0, model.levels[0].value)
        assertEquals("12.0 GB", model.levels[0].valueText)
        assertNull(model.hiddenLevelIds)
        assertNull(model.onToggleLevel)
    }

    @Test
    fun `level bar rejects hidden Levels without a toggle`() {
        val error = assertFailsWith<IllegalArgumentException> {
            model().copy(hiddenLevelIds = persistentSetOf("used"))
        }
        assertTrue(error.message.orEmpty().contains("hiddenLevelIds"), error.message)
    }

    @Test
    fun `level bar rejects a toggle without hidden Levels`() {
        val error = assertFailsWith<IllegalArgumentException> {
            model().copy(onToggleLevel = { SageAction.Noop })
        }
        assertTrue(error.message.orEmpty().contains("onToggleLevel"), error.message)
    }

    @Test
    fun `level bar accepts an empty hidden set and unknown ids`() {
        val empty = model().copy(
            hiddenLevelIds = persistentSetOf(),
            onToggleLevel = { SageAction.Noop },
        )
        assertEquals(emptySet(), empty.hiddenLevelIds?.toSet())
        val unknown = empty.copy(hiddenLevelIds = persistentSetOf("missing"))
        assertEquals(setOf("missing"), unknown.hiddenLevelIds?.toSet())
    }

    @Test
    fun `level bar accepts a description and a non-zero start`() {
        val model = model().copy(
            start = 4.0,
            barDescription = "Used is 5 GB over Budget",
        )
        assertEquals(4.0, model.start)
        assertEquals("Used is 5 GB over Budget", model.barDescription)
    }

    @Test
    fun `level bar rejects zero Levels`() {
        val error = assertFailsWith<IllegalArgumentException> {
            model().copy(levels = persistentListOf())
        }
        assertTrue(error.message.orEmpty().contains("levels"), error.message)
    }

    @Test
    fun `level bar rejects four Levels`() {
        val error = assertFailsWith<IllegalArgumentException> {
            model().copy(
                levels = persistentListOf(
                    level("one"),
                    level("two"),
                    level("three"),
                    level("four"),
                ),
            )
        }
        assertTrue(error.message.orEmpty().contains("levels"), error.message)
    }

    @Test
    fun `level bar rejects duplicate Level ids`() {
        val error = assertFailsWith<IllegalArgumentException> {
            model().copy(levels = persistentListOf(level("used"), level("used")))
        }
        assertTrue(error.message.orEmpty().contains("unique"), error.message)
    }

    @Test
    fun `level bar rejects end equal to start`() {
        val error = assertFailsWith<IllegalArgumentException> {
            model().copy(start = 32.0, end = 32.0)
        }
        assertTrue(error.message.orEmpty().contains("end"), error.message)
    }

    @Test
    fun `level bar rejects end below start`() {
        val error = assertFailsWith<IllegalArgumentException> {
            model().copy(start = 10.0, end = 4.0)
        }
        assertTrue(error.message.orEmpty().contains("end"), error.message)
    }

    @Test
    fun `level bar rejects non-finite numbers`() {
        val invalidModels = listOf<() -> LevelBarListModel>(
            { model().copy(end = Double.NaN) },
            { model().copy(end = Double.POSITIVE_INFINITY) },
            { model().copy(start = Double.NaN) },
            { model().copy(start = Double.NEGATIVE_INFINITY) },
            { model().copy(levels = persistentListOf(level("used", Double.NaN))) },
            { model().copy(levels = persistentListOf(level("used", Double.POSITIVE_INFINITY))) },
        )
        invalidModels.forEach { invalid ->
            val error = assertFailsWith<IllegalArgumentException> { invalid() }
            assertTrue(error.message.orEmpty().contains("finite"), error.message)
        }
    }
}
