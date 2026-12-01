package net.sigmabeta.sage.components

import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EnumDropdownTest {
    private enum class None
    private enum class One { ONLY }
    private enum class Three { A, B, C }

    private data class Picked(val value: Any) : SageAction()
    private data class Expand(val id: String) : SageAction()

    private fun <E : Enum<E>> build(
        entries: List<E>,
        selected: E?,
        expanded: Boolean = false,
    ) = DropdownSettingListModel.ofEntries(
        settingId = "setting",
        name = "Name",
        entries = entries,
        selected = selected,
        label = { it.name.lowercase() },
        expanded = expanded,
        onExpandClicked = Expand("setting"),
        onSelected = { Picked(it) },
    )

    private fun DropdownSettingListModel.rows() = options.map { it.second as SingleTextListModel }

    @Test
    fun emptyEnumHasNoOptionsAndNoSelection() {
        val model = DropdownSettingListModel.ofEnum<None>(
            settingId = "setting",
            name = "Name",
            selected = null,
            label = { it.name },
            onSelected = { Picked(it) },
        )
        assertTrue(model.options.isEmpty())
        assertEquals(-1, model.selectedPosition)
    }

    @Test
    fun singleEntryEnum() {
        val model = DropdownSettingListModel.ofEnum<One>(
            settingId = "setting",
            name = "Name",
            selected = One.ONLY,
            label = { it.name.lowercase() },
            onSelected = { Picked(it) },
        )
        assertEquals(listOf("only"), model.options.map { it.first })
        assertEquals(0, model.selectedPosition)
        assertEquals(listOf(true), model.rows().map { it.active })
        assertEquals(Picked(One.ONLY), model.rows().single().clickAction)
    }

    @Test
    fun manyEntriesKeepDeclarationOrderIdsAndActions() {
        val model = DropdownSettingListModel.ofEnum<Three>(
            settingId = "setting",
            name = "Name",
            selected = Three.B,
            label = { it.name.lowercase() },
            expanded = true,
            onExpandClicked = Expand("setting"),
            onSelected = { Picked(it) },
        )
        assertEquals("setting", model.settingId)
        assertEquals("setting".hashCode().toLong(), model.dataId)
        assertEquals("Name", model.name)
        assertEquals(true, model.expanded)
        assertEquals(Expand("setting"), model.onExpandClicked)
        assertEquals(listOf("a", "b", "c"), model.options.map { it.first })
        assertEquals(1, model.selectedPosition)
        assertEquals(listOf(0L, 1L, 2L), model.rows().map { it.dataId })
        assertEquals(listOf("a", "b", "c"), model.rows().map { it.name })
        assertEquals(listOf(false, true, false), model.rows().map { it.active })
        assertEquals(Three.entries.map { Picked(it) }, model.rows().map { it.clickAction })
    }

    @Test
    fun selectedValueMissingFromListSelectsNothing() {
        val model = build(listOf(Three.A, Three.C), Three.B)
        assertEquals(-1, model.selectedPosition)
        assertEquals(listOf(false, false), model.rows().map { it.active })
    }

    @Test
    fun nullSelectionSelectsNothing() {
        val model = build(Three.entries, null)
        assertEquals(-1, model.selectedPosition)
        assertEquals(listOf(false, false, false), model.rows().map { it.active })
    }

    @Test
    fun reorderedSubsetIndexesFollowTheGivenList() {
        val model = build(listOf(Three.C, Three.A), Three.A)
        assertEquals(listOf("c", "a"), model.options.map { it.first })
        assertEquals(1, model.selectedPosition)
        assertEquals(listOf(0L, 1L), model.rows().map { it.dataId })
        assertEquals(listOf(Picked(Three.C), Picked(Three.A)), model.rows().map { it.clickAction })
        assertEquals(listOf(false, true), model.rows().map { it.active })
    }

    @Test
    fun customRowReceivesIndexEntryActivityAndAction() {
        val model = DropdownSettingListModel.ofEntries(
            settingId = "setting",
            name = "Name",
            entries = listOf(Three.B, Three.C),
            selected = Three.C,
            label = { it.name },
            onSelected = { Picked(it) },
            optionRow = { index, entry, active, action ->
                NameCaptionListModel(
                    dataId = index.toLong(),
                    name = entry.name,
                    caption = "caption",
                    clickAction = action,
                    active = active,
                )
            },
        )
        val rows = model.options.map { it.second as NameCaptionListModel }
        assertEquals(listOf("B", "C"), model.options.map { it.first })
        assertEquals(listOf(false, true), rows.map { it.active })
        assertEquals(listOf(Picked(Three.B), Picked(Three.C)), rows.map { it.clickAction })
        assertEquals(1, model.selectedPosition)
    }

    @Test
    fun labelListStillBuildsTheSameAsEntries() {
        val viaLabels = DropdownSettingListModel.ofLabels(
            settingId = "setting",
            name = "Name",
            selectedPosition = 1,
            labels = persistentListOf("a", "b", "c"),
            onExpandClicked = Expand("setting"),
            onNewOptionSelected = { Picked(Three.entries[it]) },
        )
        assertEquals(viaLabels, build(Three.entries, Three.B))
    }

    private data class ToggleCase(val current: String?, val tapped: String, val expected: String?)

    @Test
    fun toggleTransitions() {
        listOf(
            ToggleCase(current = null, tapped = "a", expected = "a"), // nothing open: opens
            ToggleCase(current = "a", tapped = "a", expected = null), // open one tapped: closes
            ToggleCase(current = "a", tapped = "b", expected = "b"), // another open: replaced
            ToggleCase(current = "b", tapped = "a", expected = "a"),
        ).forEach { case ->
            assertEquals(case.expected, toggleExpandedDropdown(case.current, case.tapped), "$case")
        }
    }

    @Test
    fun toggleTwiceReturnsToClosed() {
        assertNull(toggleExpandedDropdown(toggleExpandedDropdown(null, "a"), "a"))
    }
}
