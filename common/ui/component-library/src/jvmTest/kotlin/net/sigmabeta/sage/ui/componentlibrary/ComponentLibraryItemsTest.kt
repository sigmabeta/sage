package net.sigmabeta.sage.ui.componentlibrary

import kotlinx.collections.immutable.persistentSetOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ButtonEmphasis
import net.sigmabeta.sage.components.ButtonListModel
import net.sigmabeta.sage.components.CheckableListModel
import net.sigmabeta.sage.components.CodeBlockListModel
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.components.DropdownSettingListModel
import net.sigmabeta.sage.components.FormMessageListModel
import net.sigmabeta.sage.components.FormMessageTone
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelTone
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.components.SliderListModel
import net.sigmabeta.sage.components.SectionListModel
import net.sigmabeta.sage.components.StatusCardListModel
import net.sigmabeta.sage.components.StepperListModel
import net.sigmabeta.sage.components.SubsectionListModel
import net.sigmabeta.sage.components.SummaryLineListModel
import net.sigmabeta.sage.components.TextFieldListModel
import net.sigmabeta.sage.ui.composables.DismissibleListModel
import net.sigmabeta.sage.ui.composables.DraggableListModel
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ComponentLibraryItemsTest {
    private val extras = listOf<ListModel>(
        SingleTextListModel(name = "App row one", clickAction = net.sigmabeta.sage.appcomm.SageAction.Noop, dataId = 42L),
    )

    private fun ListModel.walk(): List<ListModel> = listOf(this) + when (this) {
        is HorizontalScrollerListModel -> scrollingItems.flatMap { it.walk() }
        is SubsectionListModel -> titleModel.walk() + children.flatMap { it.walk() }
        is SectionListModel -> sectionItems.flatMap { it.walk() }
        is DismissibleListModel -> content.walk()
        is DraggableListModel -> content.walk()
        else -> emptyList()
    }

    // The ids that must be unique. Dismissible/Draggable wrappers delegate dataId to their content
    // by design, and a Subsection's dataId is its header's, so neither is counted twice.
    private fun ListModel.ids(): List<Long> = when (this) {
        is HorizontalScrollerListModel -> listOf(dataId) + scrollingItems.flatMap { it.ids() }
        is SubsectionListModel -> listOf(dataId) + children.flatMap { it.ids() }
        is SectionListModel -> listOf(dataId) + sectionItems.flatMap { it.ids() }
        is DismissibleListModel -> content.ids()
        is DraggableListModel -> content.ids()
        else -> listOf(dataId)
    }

    private fun items(layout: ComponentLibraryLayout, withExtras: Boolean) =
        componentLibraryItems(ComponentLibraryConfig(layout = layout), if (withExtras) extras else emptyList())

    @Test
    fun `no duplicate dataIds in any layout`() {
        ComponentLibraryLayout.entries.forEach { layout ->
            listOf(false, true).forEach { withExtras ->
                val ids = items(layout, withExtras).flatMap { it.ids() }
                val dupes = ids.groupBy { it }.filterValues { it.size > 1 }.keys
                assertTrue(dupes.isEmpty(), "$layout extras=$withExtras duplicate ids: $dupes")
            }
        }
    }

    @Test
    fun `top level ids stay unique with an open dropdown`() {
        ComponentLibraryLayout.entries.forEach { layout ->
            val config = ComponentLibraryConfig(layout = layout, expandedDropdownId = "cl-dropdown")
            val ids = componentLibraryItems(config).map { it.dataId }
            assertEquals(ids.size, ids.toSet().size)
        }
    }

    @Test
    fun `extras are appended unchanged`() {
        val result = items(ComponentLibraryLayout.LIST, withExtras = true)
        // The invisible style carrier always follows the extras.
        assertEquals(extras, result.dropLast(1).takeLast(extras.size))
        assertTrue(items(ComponentLibraryLayout.LIST, withExtras = false).none { it in extras })
    }

    @Test
    fun `controls reflect config`() {
        val config = ComponentLibraryConfig(layout = ComponentLibraryLayout.GRID, expandedDropdownId = "cl-layout")
        val dropdowns = componentLibraryItems(config).filterIsInstance<DropdownSettingListModel>()
        assertEquals(1 + StyleToken.entries.size, dropdowns.count { it.settingId.startsWith("cl-layout") || it.settingId.startsWith("cl-style-") })
        assertTrue(dropdowns.single { it.settingId == "cl-layout" }.expanded)
        assertTrue(dropdowns.filter { it.settingId != "cl-layout" }.none { it.expanded })
    }

    @Test
    fun `list layout checkbox follows config`() {
        val config = ComponentLibraryConfig(checked = false)
        val check = componentLibraryItems(config).filterIsInstance<CheckableListModel>().single()
        assertEquals(false, check.checked)
        assertEquals(ComponentLibraryAction.ToggleChecked, check.clickAction)
    }

    @Test
    fun `slider and stepper follow config`() {
        val config = ComponentLibraryConfig(sliderValue = SLIDER_VALUE_MIN, stepperValue = STEPPER_VALUE_MAX)
        val items = componentLibraryItems(config)
        val slider = items.filterIsInstance<SliderListModel>().single()
        assertEquals(SLIDER_VALUE_MIN, slider.value)
        assertEquals("0", slider.valueText)
        assertEquals(false, slider.decrease?.enabled)
        assertEquals(true, slider.increase?.enabled)

        val stepper = items.filterIsInstance<StepperListModel>().single()
        assertEquals("$STEPPER_VALUE_MAX", stepper.valueText)
        assertEquals(true, stepper.decrease.enabled)
        assertEquals(false, stepper.increase.enabled)
    }

    @Test
    fun `every built-in model type and loading type appears across layouts`() {
        val seen: Set<KClass<*>> = ComponentLibraryLayout.entries
            .flatMap { items(it, withExtras = false) }
            .flatMap { it.walk() }
            .map { it::class }
            .toSet()
        val missing = BUILT_IN_TYPES - seen
        assertTrue(missing.isEmpty(), "Built-in types missing from the gallery: $missing")

        val loadingSeen = ComponentLibraryLayout.entries
            .flatMap { items(it, withExtras = false) }
            .filterIsInstance<LoadingItemListModel>()
            .map { it.loadingType }
            .toSet()
        assertEquals(LoadingType.entries.toSet(), loadingSeen)
    }

    @Test
    fun `image rows show both shapes, and a page row both normal and active`() {
        val rows = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<ImageNameCaptionListModel>()
        assertEquals(RowImageShape.entries.toSet(), rows.map { it.imageShape }.toSet())
        val pages = rows.filter { it.imageShape == RowImageShape.PAGE }
        assertEquals(setOf(false, true), pages.map { it.active }.toSet())
    }

    @Test
    fun `level bar sample has Excess past a lower Level and past the end value`() {
        val bars = items(ComponentLibraryLayout.LIST, withExtras = false)
            .filterIsInstance<LevelBarListModel>()
        assertTrue(
            bars.any { bar ->
                val exceedsEnd = bar.levels.any { it.value > bar.end }
                val exceedsLower = bar.levels.indices.any { index ->
                    bar.levels.drop(index + 1).any { lower -> bar.levels[index].value > lower.value }
                }
                exceedsEnd && exceedsLower
            },
            "has a Level Bar sample with Excess past a Level and past the end",
        )
    }

    @Test
    fun `level bar samples show row-owned and ViewModel-owned modes`() {
        val bars = items(ComponentLibraryLayout.LIST, withExtras = false)
            .filterIsInstance<LevelBarListModel>()
        assertTrue(bars.any { it.hiddenLevelIds == null && it.onToggleLevel == null }, "row-owned sample")
        assertTrue(bars.any { it.hiddenLevelIds != null && it.onToggleLevel != null }, "ViewModel-owned sample")
    }

    @Test
    fun `ViewModel-owned level bar sample follows the configured hidden Levels`() {
        val config = ComponentLibraryConfig(hiddenLevelIds = persistentSetOf("used"))
        val bars = componentLibraryItems(config).filterIsInstance<LevelBarListModel>()
        val viewModelOwned = bars.single { it.hiddenLevelIds != null }
        assertEquals(setOf("used"), viewModelOwned.hiddenLevelIds?.toSet())
        assertEquals(
            ComponentLibraryAction.ToggleLevel("reserved"),
            checkNotNull(viewModelOwned.onToggleLevel)("reserved"),
        )
    }

    @Test
    fun `text field rows cover placeholder, filled, supporting, error, masked and disabled states`() {
        val fields = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<TextFieldListModel>()
        assertTrue(fields.any { it.text.isEmpty() && it.placeholder.isNotBlank() }, "empty with placeholder")
        val filled = fields.any { field ->
            field.text.isNotBlank() &&
                field.supportingText.isBlank() &&
                !field.isError &&
                !field.masked &&
                field.enabled
        }
        assertTrue(filled, "filled")
        assertTrue(fields.any { it.supportingText.isNotBlank() && !it.isError }, "supporting text")
        assertTrue(fields.any { it.isError && it.supportingText.isNotBlank() }, "error")
        assertTrue(fields.any { it.masked && it.text.isNotBlank() }, "masked password")
        assertTrue(fields.any { !it.enabled }, "disabled")
        assertEquals(fields.size, fields.map { it.id }.toSet().size)
    }

    @Test
    fun `button rows cover both emphases and the enabled state without side effects`() {
        val buttons = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<ButtonListModel>()
        assertEquals(ButtonEmphasis.entries.toSet(), buttons.map { it.emphasis }.toSet())
        assertTrue(buttons.any { it.enabled }, "enabled")
        assertTrue(buttons.any { !it.enabled }, "disabled")
        assertTrue(buttons.all { it.clickAction == SageAction.Noop }, "harmless click actions")
    }

    @Test
    fun `form message rows cover every tone`() {
        val messages = items(ComponentLibraryLayout.LIST, withExtras = false)
            .filterIsInstance<FormMessageListModel>()
        assertEquals(FormMessageTone.entries.toSet(), messages.map { it.tone }.toSet())
    }

    @Test
    fun `code block rows cover unlabelled and labelled states`() {
        val blocks = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<CodeBlockListModel>()
        assertTrue(blocks.any { it.label.isBlank() && it.text.isNotBlank() }, "unlabelled")
        assertTrue(blocks.any { it.label.isNotBlank() && '\n' in it.text }, "labelled multiline")
    }

    @Test
    fun `icon name value rows cover registry, initial, app, active and several tones`() {
        val rows = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<IconNameValueListModel>()
        assertTrue(rows.any { it.leading is RowGlyph.Registry }, "registry glyph variant")
        assertTrue(rows.any { it.leading is RowGlyph.Initial }, "initial glyph variant")
        assertTrue(rows.any { it.leading is RowGlyph.App }, "app glyph variant")
        assertTrue(rows.any { it.active }, "active variant")
        assertTrue(rows.any { it.value.isEmpty() && it.valueIcon == null }, "variant without a value")
        assertTrue(rows.mapNotNull { it.valueIcon?.tone }.toSet().size >= 2, "several tone variants")
    }

    @Test
    fun `cta rows cover with and without a value`() {
        val rows = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<CtaListModel>()
        assertTrue(rows.any { it.value == null }, "row without a value")
        assertTrue(rows.any { !it.value.isNullOrEmpty() }, "row with a value")
    }

    @Test
    fun `status card rows cover glyphs, caption, status icons and click variants`() {
        val cards = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<StatusCardListModel>()
        assertTrue(cards.any { it.leading is RowGlyph.Registry }, "registry glyph variant")
        assertTrue(cards.any { it.leading is RowGlyph.Initial }, "initial glyph variant")
        assertTrue(cards.any { it.leading is RowGlyph.App }, "app glyph variant")
        assertTrue(cards.any { it.caption.isNotBlank() }, "caption variant")
        assertTrue(cards.any { it.caption.isEmpty() }, "no-caption variant")
        assertTrue(cards.any { it.statusIcon != null }, "status icon variant")
        assertTrue(cards.any { it.statusIcon == null }, "no-status-icon variant")
        assertTrue(cards.mapNotNull { it.statusIcon?.tone }.toSet().size >= 2, "several tone variants")
        assertTrue(cards.any { it.clickAction == SageAction.Noop }, "plain variant")
        assertTrue(cards.any { it.clickAction != SageAction.Noop }, "clickable variant")
    }

    @Test
    fun `image card rows cover whole and panel variants with every label tone`() {
        val cards = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<ImageCardListModel>()
        assertTrue(
            cards.any { !it.onPanel && it.labels.isNotEmpty() && it.caption.isNotBlank() },
            "whole card with labels and caption",
        )
        assertTrue(cards.any { it.onPanel && it.pictureWidthDp != null }, "component card on a panel")
        assertEquals(LabelTone.entries.toSet(), cards.flatMap { it.labels }.map { it.tone }.toSet())
        assertTrue(cards.any { it.labels.isEmpty() }, "card with no labels")
        assertTrue(cards.any { it.caption.isEmpty() }, "card with no caption")
        assertTrue(cards.any { it.pictureCrop != null }, "card showing a part of its picture")
    }

    @Test
    fun `summary line rows cover tappable, plain and click label variants`() {
        val lines = items(ComponentLibraryLayout.LIST, withExtras = false).filterIsInstance<SummaryLineListModel>()
        assertTrue(
            lines.any { it.clickAction != SageAction.Noop && it.clickLabel != null },
            "tappable variant with a click label",
        )
        assertTrue(lines.any { it.clickAction == SageAction.Noop }, "plain variant")
    }

    @Test
    fun `the style carrier appears once, last, in every layout`() {
        ComponentLibraryLayout.entries.forEach { layout ->
            listOf(false, true).forEach { withExtras ->
                val result = items(layout, withExtras)
                assertEquals(1, result.count { it is ComponentLibraryStyleListModel }, "$layout")
                assertTrue(result.last() is ComponentLibraryStyleListModel, "$layout carrier is last")
            }
        }
    }

    @Test
    fun `componentLibraryStyleOf round-trips every token`() {
        StyleToken.entries.forEach { token ->
            val config = ComponentLibraryConfig().reduce(ComponentLibraryAction.SetStyle(token, 12))
            assertEquals(config.style, componentLibraryStyleOf(componentLibraryItems(config)), "$token")
        }
    }

    @Test
    fun `componentLibraryStyleOf defaults without a carrier`() {
        assertEquals(ComponentLibraryStyle(), componentLibraryStyleOf(emptyList()))
        assertEquals(ComponentLibraryStyle(), componentLibraryStyleOf(extras))
    }

    @Test
    fun `extras colliding with a catalog id make the catalog throw`() {
        val collidingExplicit = SingleTextListModel("Clash", SageAction.Noop, dataId = STYLE_CARRIER_ID)
        val ex = assertFailsWith<IllegalStateException> {
            componentLibraryItems(ComponentLibraryConfig(), listOf(collidingExplicit))
        }
        assertTrue(STYLE_CARRIER_ID.toString() in ex.message.orEmpty(), ex.message)
        assertFailsWith<IllegalStateException> {
            componentLibraryItems(ComponentLibraryConfig(), listOf(collidingExplicit, collidingExplicit.copy(dataId = 7)))
        }
    }

    @Test
    fun `extras built with componentLibraryExtraId do not collide`() {
        val rows = (0 until 5).map { SingleTextListModel("Row $it", SageAction.Noop, dataId = componentLibraryExtraId(it)) }
        ComponentLibraryLayout.entries.forEach { layout ->
            componentLibraryItems(ComponentLibraryConfig(layout = layout), rows)
        }
    }

    private companion object {
        // Mirrors the `is` branches of ComposableMapping.kt's BuiltInContent, minus EXEMPT below.
        val BUILT_IN_TYPES: Set<KClass<*>> = setOf(
            ButtonListModel::class,
            CheckableListModel::class,
            CodeBlockListModel::class,
            net.sigmabeta.sage.components.CollapsibleDetailsListModel::class,
            net.sigmabeta.sage.components.ConfirmationListModel::class,
            net.sigmabeta.sage.components.CtaListModel::class,
            DropdownSettingListModel::class,
            net.sigmabeta.sage.components.EditTextListModel::class,
            net.sigmabeta.sage.components.EmptyStateListModel::class,
            net.sigmabeta.sage.components.ErrorStateListModel::class,
            FormMessageListModel::class,
            net.sigmabeta.sage.components.HeroImageListModel::class,
            HorizontalScrollerListModel::class,
            net.sigmabeta.sage.components.IconNameCaptionListModel::class,
            net.sigmabeta.sage.components.IconNameValueListModel::class,
            ImageCardListModel::class,
            ImageNameCaptionListModel::class,
            net.sigmabeta.sage.components.ImageNameListModel::class,
            net.sigmabeta.sage.components.LabelRatingStarListModel::class,
            net.sigmabeta.sage.components.LabelValueListModel::class,
            LevelBarListModel::class,
            net.sigmabeta.sage.components.NameCaptionListModel::class,
            net.sigmabeta.sage.components.NameCaptionCheckboxListModel::class,
            net.sigmabeta.sage.components.NameCaptionValueListModel::class,
            net.sigmabeta.sage.components.NotifListModel::class,
            net.sigmabeta.sage.components.SearchResultListModel::class,
            SectionListModel::class,
            net.sigmabeta.sage.components.SectionHeaderListModel::class,
            SingleTextListModel::class,
            SliderListModel::class,
            net.sigmabeta.sage.components.SmallTextListModel::class,
            StatusCardListModel::class,
            StepperListModel::class,
            SummaryLineListModel::class,
            net.sigmabeta.sage.components.GridImageListModel::class,
            net.sigmabeta.sage.components.SubsectionHeaderListModel::class,
            SubsectionListModel::class,
            TextFieldListModel::class,
            WideItemListModelRef::class,
            DraggableListModel::class,
            DismissibleListModel::class,
            LoadingItemListModel::class,
        )

        // Exempt from the gallery, each with a reason:
        // - NoopListModel: a filtered-out placeholder; its dataId/columns throw by design.
        // - SearchHistoryListModel: only meaningful inside the search screen's history state.
        // - SheetPageListModel, SheetPageCardListModel, ZoomableSheetPageListModel, SinglePageListModel:
        //   PDF page models, only meaningful inside a document viewer with real page sources.
        // - NetworkRefreshingListModel: not rendered by BuiltInContent (falls to the blank Spacer).
    }
}

private typealias WideItemListModelRef = net.sigmabeta.sage.components.WideItemListModel
