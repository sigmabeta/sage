@file:Suppress("MagicNumber", "TooManyFunctions")

package net.sigmabeta.sage.ui.componentlibrary

import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ButtonEmphasis
import net.sigmabeta.sage.components.ButtonListModel
import net.sigmabeta.sage.components.CheckableListModel
import net.sigmabeta.sage.components.CodeBlockListModel
import net.sigmabeta.sage.components.CollapsibleDetailsListModel
import net.sigmabeta.sage.components.ConfirmationListModel
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.components.DropdownSettingListModel
import net.sigmabeta.sage.components.EditTextListModel
import net.sigmabeta.sage.components.EmptyStateListModel
import net.sigmabeta.sage.components.ErrorStateListModel
import net.sigmabeta.sage.components.FormMessageListModel
import net.sigmabeta.sage.components.FormMessageTone
import net.sigmabeta.sage.components.GridImageListModel
import net.sigmabeta.sage.components.HeroImageListModel
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.IconNameCaptionListModel
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.components.ImageCrop
import net.sigmabeta.sage.components.LabelTone
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.components.StatusTone
import net.sigmabeta.sage.components.ValueIcon
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.ImageNameListModel
import net.sigmabeta.sage.components.LabelRatingStarListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.NameCaptionValueListModel
import net.sigmabeta.sage.components.NotifListModel
import net.sigmabeta.sage.components.SearchResultListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.SectionListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.components.SliderListModel
import net.sigmabeta.sage.components.SmallTextListModel
import net.sigmabeta.sage.components.StatusCardListModel
import net.sigmabeta.sage.components.StepControl
import net.sigmabeta.sage.components.StepperListModel
import net.sigmabeta.sage.components.SubsectionHeaderListModel
import net.sigmabeta.sage.components.SubsectionListModel
import net.sigmabeta.sage.components.SummaryLineListModel
import net.sigmabeta.sage.components.TextFieldListModel
import net.sigmabeta.sage.components.WideItemListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.DismissibleListModel
import net.sigmabeta.sage.ui.composables.DraggableListModel

// Labels are plain English: this is a debug-only developer tool, so it has no string ids.

private val toggleLevelAction: (String) -> SageAction = { ComponentLibraryAction.ToggleLevel(it) }

/**
 * The whole gallery for [config]: a Controls section, the showcase for [ComponentLibraryConfig.layout],
 * a States section, and, when [extraSamples] is non-empty, an "App rows" section with those models
 * unchanged (the app renders them through its own `contentFor`).
 *
 * The last item is always a [ComponentLibraryStyleListModel], an invisible carrier of the style.
 *
 * Every returned `dataId` is unique, including nested children: this `check`s it and throws
 * [IllegalStateException] naming each duplicate id and its models if [extraSamples] collide with the
 * catalog. Build explicit extra ids with [componentLibraryExtraId]. (`ListState.toActual` catches a
 * throw from `toListItems` and shows an error row, so in an app a collision is a visible error;
 * calling this directly in a unit test, it throws.)
 */
fun componentLibraryItems(
    config: ComponentLibraryConfig,
    extraSamples: List<ListModel> = emptyList(),
): List<ListModel> = buildList {
    addAll(controls(config))
    addAll(
        when (config.layout) {
            ComponentLibraryLayout.LIST -> listItems(config)
            ComponentLibraryLayout.GRID -> gridItems(config.content)
            ComponentLibraryLayout.COLUMNS -> columnItems(config.content)
        },
    )
    addAll(stateItems())
    if (extraSamples.isNotEmpty()) {
        add(SectionHeaderListModel("App rows"))
        addAll(extraSamples)
    }
    add(ComponentLibraryStyleListModel(config.style))
}.also(::checkUniqueIds)

// Walks the whole tree, so nested children count too. Wrappers that delegate their dataId to their
// content (Dismissible, Draggable) and a Subsection's header (which shares the Subsection's id) are
// not counted twice.
private fun checkUniqueIds(items: List<ListModel>) {
    val owners = items.flatMap { it.idOwners() }
    val duplicates = owners.groupBy { it.first }.filterValues { it.size > 1 }
    check(duplicates.isEmpty()) {
        "Duplicate dataIds in the component library: " +
            duplicates.entries.joinToString("; ") { (id, models) ->
                "$id (${models.joinToString { it.second }})"
            }
    }
}

private fun ListModel.idOwners(): List<Pair<Long, String>> {
    val self = dataId to this::class.simpleName.orEmpty()
    return when (this) {
        is HorizontalScrollerListModel -> listOf(self) + scrollingItems.flatMap { it.idOwners() }
        is SubsectionListModel -> listOf(self) + children.flatMap { it.idOwners() }
        is SectionListModel -> listOf(self) + sectionItems.flatMap { it.idOwners() }
        is DismissibleListModel -> content.idOwners()
        is DraggableListModel -> content.idOwners()
        else -> listOf(self)
    }
}

private val CORNER_OPTIONS = listOf(0, 4, 8, 12, 16, 24, 32)
private val SPACING_OPTIONS = listOf(0, 2, 4, 8, 12, 16)
private val ELEVATION_OPTIONS = listOf(0, 1, 2, 4, 8, 12)

private data class StyleControl(val token: StyleToken, val label: String, val options: List<Int>)

private val STYLE_CONTROLS = listOf(
    StyleControl(StyleToken.GRID_CELL_CORNER, "Grid cell corner", CORNER_OPTIONS),
    StyleControl(StyleToken.WIDE_ITEM_CORNER, "Wide item corner", CORNER_OPTIONS),
    StyleControl(StyleToken.HERO_CORNER, "Hero corner", CORNER_OPTIONS),
    StyleControl(StyleToken.ITEM_SPACING, "Item spacing", SPACING_OPTIONS),
    StyleControl(StyleToken.CARD_ELEVATION, "Card elevation", ELEVATION_OPTIONS),
)

private fun controls(config: ComponentLibraryConfig): List<ListModel> = buildList {
    add(SectionHeaderListModel("Controls"))

    val layouts = ComponentLibraryLayout.entries
    add(
        DropdownSettingListModel.ofLabels(
            settingId = LAYOUT_DROPDOWN_ID,
            name = "Layout: ${config.layout.label()}",
            selectedPosition = config.layout.ordinal,
            labels = layouts.map { it.label() }.toImmutableList(),
            expanded = config.expandedDropdownId == LAYOUT_DROPDOWN_ID,
            onExpandClicked = ComponentLibraryAction.ToggleDropdown(LAYOUT_DROPDOWN_ID),
            onNewOptionSelected = { ComponentLibraryAction.SetLayout(layouts[it]) },
        ),
    )

    STYLE_CONTROLS.forEach { control ->
        val id = "$STYLE_DROPDOWN_PREFIX${control.token.name}"
        val current = config.style.valueOf(control.token)
        add(
            DropdownSettingListModel.ofLabels(
                settingId = id,
                name = "${control.label}: $current dp",
                selectedPosition = control.options.indexOf(current).coerceAtLeast(0),
                labels = control.options.map { "$it dp" }.toImmutableList(),
                expanded = config.expandedDropdownId == id,
                onExpandClicked = ComponentLibraryAction.ToggleDropdown(id),
                onNewOptionSelected = { ComponentLibraryAction.SetStyle(control.token, control.options[it]) },
            ),
        )
    }

    add(CtaListModel(icon = Icon.Warning, name = "Reset style", clickAction = ComponentLibraryAction.ResetStyle))
}

private fun ComponentLibraryLayout.label() = when (this) {
    ComponentLibraryLayout.LIST -> "List"
    ComponentLibraryLayout.GRID -> "Grid"
    ComponentLibraryLayout.COLUMNS -> "Columns"
}

private fun stateItems(): List<ListModel> = buildList {
    add(SectionHeaderListModel("States"))
    LoadingType.entries.forEach { type ->
        add(LoadingItemListModel(loadingType = type, loadOperationName = "gallery-${type.name}", loadPositionOffset = 0))
    }
    add(EmptyStateListModel(icon = Icon.Warning, explanation = "Nothing to show here", showCrossOut = true))
    add(
        ErrorStateListModel(
            failedOperationName = "gallery",
            errorString = "Sample error from the component gallery",
            error = IllegalStateException("Sample error from the component gallery"),
        ),
    )
}

// Full-width, single-column showcase: one of (most) every component, plus a horizontal
// scroller of grid items at the end.
private fun listItems(config: ComponentLibraryConfig): List<ListModel> = buildList {
    val content = config.content
    add(SectionHeaderListModel("HeroImage / ImageName*"))
    add(
        HeroImageListModel(
            sourceInfo = SourceInfo("$IMAGE_SEED/hero"),
            contentDescription = content.title(0),
            imagePlaceholder = Icon.Album,
            clickAction = SageAction.Noop,
        ),
    )
    add(
        ImageNameCaptionListModel(
            dataId = id(0),
            name = content.name(0),
            caption = content.caption(0),
            sourceInfo = SourceInfo("$IMAGE_SEED/inc/0"),
            imagePlaceholder = Icon.Person,
            clickAction = SageAction.Noop,
        ),
    )
    add(pageRow(offset = 60, name = content.title(0), caption = content.caption(1), active = false))
    add(pageRow(offset = 61, name = content.title(1), caption = content.caption(2), active = true))
    add(
        ImageNameListModel(
            dataId = id(1),
            name = content.name(1),
            sourceInfo = SourceInfo("$IMAGE_SEED/in/1"),
            imagePlaceholder = Icon.Person,
            clickAction = SageAction.Noop,
        ),
    )
    add(
        SearchResultListModel(
            dataId = id(17),
            name = content.name(5),
            caption = content.caption(7),
            sourceInfo = SourceInfo("$IMAGE_SEED/sr/17"),
            imagePlaceholder = Icon.Person,
            clickAction = SageAction.Noop,
        ),
    )

    add(SectionHeaderListModel("ImageCard"))
    add(
        ImageCardListModel(
            dataId = id(62),
            name = content.title(0),
            sourceInfo = SourceInfo("$IMAGE_SEED/card/0"),
            imagePlaceholder = Icon.Album,
            aspectRatio = 0.5625f,
            clickAction = SageAction.Noop,
            caption = content.caption(0),
            labels = persistentListOf(
                ImageCardLabel("Changed", LabelTone.HIGHLIGHT),
                ImageCardLabel("Phone size", LabelTone.NOTICE),
                ImageCardLabel("93% of Real size", LabelTone.NEUTRAL),
            ),
        ),
    )
    add(
        ImageCardListModel(
            dataId = id(63),
            name = content.title(1),
            sourceInfo = SourceInfo("$IMAGE_SEED/card/1"),
            imagePlaceholder = Icon.Album,
            aspectRatio = 1f,
            clickAction = SageAction.Noop,
            caption = content.caption(1),
            pictureWidthDp = 64f,
            onPanel = true,
        ),
    )
    add(
        ImageCardListModel(
            dataId = id(64),
            name = content.title(2),
            sourceInfo = SourceInfo("$IMAGE_SEED/card/2"),
            imagePlaceholder = Icon.Album,
            aspectRatio = 1f,
            clickAction = SageAction.Noop,
        ),
    )
    add(
        ImageCardListModel(
            dataId = id(66),
            name = content.title(3),
            sourceInfo = SourceInfo("$IMAGE_SEED/card/3"),
            imagePlaceholder = Icon.Album,
            aspectRatio = 1.6f,
            clickAction = SageAction.Noop,
            caption = content.caption(3),
            pictureCrop = ImageCrop(left = 0.1f, top = 0.1f, width = 0.6f, height = 0.6f),
        ),
    )

    add(SectionHeaderListModel("Icon / text rows"))
    add(IconNameCaptionListModel(id(2), content.title(1), content.caption(1), Icon.MusicNote, SageAction.Noop))
    add(IconNameValueListModel(id(3), content.title(2), RowGlyph.Registry(Icon.Tag), SageAction.Noop))
    add(
        IconNameValueListModel(
            dataId = id(25),
            name = content.title(2),
            leading = RowGlyph.Registry(Icon.Tag),
            value = content.caption(3),
            valueIcon = ValueIcon(icon = Icon.Warning, tone = StatusTone.CAUTION, contentDescription = "Attention"),
        ),
    )
    add(
        IconNameValueListModel(
            dataId = id(26),
            name = content.title(3),
            leading = RowGlyph.Initial(content.title(3)),
            value = content.caption(2),
            valueIcon = ValueIcon(icon = Icon.Person, tone = StatusTone.POSITIVE, contentDescription = "Available"),
            active = true,
        ),
    )
    add(
        IconNameValueListModel(
            dataId = id(27),
            name = content.title(4),
            leading = RowGlyph.App(content.title(4)),
            value = content.caption(1),
            valueIcon = ValueIcon(icon = Icon.Tag, tone = StatusTone.MUTED, contentDescription = "Inactive"),
        ),
    )
    add(NameCaptionListModel(id(4), content.title(3), content.caption(2), SageAction.Noop))
    add(NameCaptionValueListModel(id(5), content.title(4), content.caption(3), "42", SageAction.Noop))
    add(LabelValueListModel(label = content.title(5), value = content.name(2), clickAction = SageAction.Noop, dataId = id(10)))
    add(SingleTextListModel(name = content.title(6), clickAction = SageAction.Noop, dataId = id(11)))
    add(SmallTextListModel(name = content.title(7), clickAction = SageAction.Noop, dataId = id(18)))
    add(
        CollapsibleDetailsListModel(
            dataId = id(16),
            title = content.title(8),
            detailItems = List(COLLAPSIBLE_DETAIL_COUNT) { content.caption(it) }.toImmutableList(),
            initiallyCollapsed = true,
        ),
    )

    add(SectionHeaderListModel("StatusCard / SummaryLine"))
    add(
        SummaryLineListModel(
            dataId = id(50),
            text = "3 ready, 1 paused",
            clickAction = ComponentLibraryAction.ToggleChecked,
            clickLabel = "Open printers",
        ),
    )
    add(SummaryLineListModel(dataId = id(51), text = "2 open"))
    add(
        StatusCardListModel(
            dataId = id(52),
            name = content.title(0),
            leading = RowGlyph.Registry(Icon.Computer),
            caption = content.caption(0),
            statusIcon = ValueIcon(
                icon = Icon.CheckCircleOutline,
                tone = StatusTone.POSITIVE,
                contentDescription = "Ready",
            ),
            clickAction = ComponentLibraryAction.ToggleChecked,
        ),
    )
    add(
        StatusCardListModel(
            dataId = id(53),
            name = content.title(1),
            leading = RowGlyph.Initial(content.title(1)),
            caption = content.caption(1),
            statusIcon = ValueIcon(
                icon = Icon.Warning,
                tone = StatusTone.CAUTION,
                contentDescription = "Needs attention",
            ),
        ),
    )
    add(
        StatusCardListModel(
            dataId = id(54),
            name = content.title(2),
            leading = RowGlyph.App(content.title(2)),
            caption = content.caption(2),
            statusIcon = ValueIcon(icon = Icon.Pause, tone = StatusTone.MUTED, contentDescription = "Paused"),
        ),
    )
    add(
        StatusCardListModel(
            dataId = id(55),
            name = content.title(3),
            leading = RowGlyph.Registry(Icon.Calendar),
        ),
    )

    add(SectionHeaderListModel("Setting controls"))
    add(
        CheckableListModel(
            settingId = "cl-check",
            name = content.title(7),
            checked = config.checked,
            clickAction = ComponentLibraryAction.ToggleChecked,
        ),
    )
    add(
        NameCaptionCheckboxListModel(
            settingId = "cl-check-caption",
            name = content.title(9),
            caption = content.caption(8),
            checked = false,
            clickAction = SageAction.Noop,
        ),
    )
    add(LabelRatingStarListModel(label = content.title(8), value = STAR_RATING, clickAction = SageAction.Noop, dataId = id(12)))
    add(
        DropdownSettingListModel.ofLabels(
            settingId = DROPDOWN_SETTING_ID,
            name = content.title(9),
            selectedPosition = 0,
            labels = content.titles.take(DROPDOWN_OPTION_COUNT).toImmutableList(),
            expanded = config.expandedDropdownId == DROPDOWN_SETTING_ID,
            onExpandClicked = ComponentLibraryAction.ToggleDropdown(DROPDOWN_SETTING_ID),
        ),
    )
    add(CtaListModel(icon = Icon.Search, name = content.title(10), clickAction = SageAction.Noop, dataId = id(13)))
    add(
        CtaListModel(
            icon = Icon.Search,
            name = content.title(10),
            clickAction = SageAction.Noop,
            dataId = id(65),
            value = "24.6 MB",
        ),
    )
    add(EditTextListModel(id = id(14), header = content.title(11), hint = content.title(12), allowEmpty = false))
    add(ConfirmationListModel(id = id(15), header = content.title(0), bodyText = content.caption(0), confirmLabel = content.title(1)))
    add(
        SliderListModel(
            settingId = SLIDER_SETTING_ID,
            name = content.title(13),
            value = config.sliderValue,
            valueRange = SLIDER_VALUE_MIN..SLIDER_VALUE_MAX,
            onValueChange = { ComponentLibraryAction.SetSlider(it) },
            sliderContentDescription = "Adjust ${content.title(13)}",
            valueText = "${config.sliderValue.roundToInt()}",
            steps = SLIDER_STEPS,
            decrease = StepControl(
                action = ComponentLibraryAction.AdjustSlider(-SLIDER_VALUE_STEP),
                enabled = config.sliderValue > SLIDER_VALUE_MIN,
                contentDescription = "Decrease ${content.title(13)}",
            ),
            increase = StepControl(
                action = ComponentLibraryAction.AdjustSlider(SLIDER_VALUE_STEP),
                enabled = config.sliderValue < SLIDER_VALUE_MAX,
                contentDescription = "Increase ${content.title(13)}",
            ),
        ),
    )
    add(
        StepperListModel(
            settingId = STEPPER_SETTING_ID,
            name = content.title(14),
            valueText = "${config.stepperValue}",
            decrease = StepControl(
                action = ComponentLibraryAction.AdjustStepper(-1),
                enabled = config.stepperValue > STEPPER_VALUE_MIN,
                contentDescription = "Decrease ${content.title(14)}",
            ),
            increase = StepControl(
                action = ComponentLibraryAction.AdjustStepper(1),
                enabled = config.stepperValue < STEPPER_VALUE_MAX,
                contentDescription = "Increase ${content.title(14)}",
            ),
        ),
    )

    add(SectionHeaderListModel("Form rows"))
    add(
        TextFieldListModel(
            id = id(30),
            label = "Display name",
            text = "",
            placeholder = "Enter a display name",
        ),
    )
    add(TextFieldListModel(id = id(31), label = "Display name", text = "demo"))
    add(
        TextFieldListModel(
            id = id(32),
            label = "Server address",
            text = "https://example.org",
            supportingText = "The address of your library server.",
        ),
    )
    add(
        TextFieldListModel(
            id = id(33),
            label = "Email",
            text = "not-an-email",
            supportingText = "Enter a valid email address.",
            isError = true,
        ),
    )
    add(TextFieldListModel(id = id(34), label = "Password", text = "secret", masked = true))
    add(TextFieldListModel(id = id(35), label = "Username", text = "demo", enabled = false))
    add(ButtonListModel(label = "Continue", clickAction = SageAction.Noop, dataId = id(36)))
    add(ButtonListModel(label = "Continue", clickAction = SageAction.Noop, dataId = id(37), enabled = false))
    add(
        ButtonListModel(
            label = "Use another account",
            clickAction = SageAction.Noop,
            dataId = id(38),
            emphasis = ButtonEmphasis.SECONDARY,
        ),
    )
    add(
        ButtonListModel(
            label = "Use another account",
            clickAction = SageAction.Noop,
            dataId = id(39),
            enabled = false,
            emphasis = ButtonEmphasis.SECONDARY,
        ),
    )
    add(FormMessageListModel(text = "Account details", tone = FormMessageTone.HEADING, dataId = id(40)))
    add(FormMessageListModel(text = "Demo account: demo / demo", tone = FormMessageTone.INFO, dataId = id(41)))
    add(
        FormMessageListModel(
            text = "Incorrect username or password.",
            tone = FormMessageTone.ERROR,
            dataId = id(42),
        ),
    )
    add(CodeBlockListModel(text = "sudo dnf install git", dataId = id(43)))
    add(
        CodeBlockListModel(
            text = "git fetch origin main\ngit checkout origin/main",
            dataId = id(44),
            label = "Sync the checkout",
        ),
    )

    add(SectionHeaderListModel("Level Bar"))
    add(
        LevelBarListModel(
            levelBarId = "cl-level-bar",
            title = "Memory",
            levels = persistentListOf(
                Level(id = "used", label = "Used", value = 12.0, valueText = "12 GB"),
                Level(id = "reserved", label = "Reserved", value = 18.0, valueText = "18 GB"),
                Level(id = "budget", label = "Budget", value = 24.0, valueText = "24 GB"),
            ),
            start = 0.0,
            end = 32.0,
            startLabel = "0 GB",
            endLabel = "32 GB",
        ),
    )
    add(
        LevelBarListModel(
            levelBarId = "cl-level-bar-excess",
            title = "Memory",
            levels = persistentListOf(
                Level(id = "used", label = "Used", value = 40.0, valueText = "40 GB"),
                Level(id = "reserved", label = "Reserved", value = 10.0, valueText = "10 GB"),
                Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
            ),
            start = 0.0,
            end = 32.0,
            startLabel = "0 GB",
            endLabel = "32 GB",
            hiddenLevelIds = config.hiddenLevelIds,
            onToggleLevel = toggleLevelAction,
        ),
    )

    add(SectionHeaderListModel("WideItem / Notif"))
    add(
        WideItemListModel(
            dataId = id(6),
            name = content.name(3),
            sourceInfo = SourceInfo("$IMAGE_SEED/wide/0"),
            imagePlaceholder = Icon.Person,
            clickAction = SageAction.Noop,
        ),
    )
    add(notif(id(7), content.title(11), content.caption(4), "OK", isError = false))
    add(notif(id(8), content.name(4), content.caption(5), "Retry", isError = true))

    add(SectionHeaderListModel("Wrappers / sections"))
    add(DismissibleListModel(content = SingleTextListModel(content.title(10), SageAction.Noop, dataId = id(21)), dismissAction = SageAction.Noop))
    add(DraggableListModel(content = SingleTextListModel(content.title(11), SageAction.Noop, dataId = id(22))))
    add(
        SectionListModel(
            dataId = id(20),
            dontUnroll = true,
            sectionItems = persistentListOf(
                SingleTextListModel(content.title(2), SageAction.Noop, dataId = id(23)),
                SingleTextListModel(content.title(3), SageAction.Noop, dataId = id(24)),
            ),
        ),
    )

    add(SectionHeaderListModel("HorizontalScroller (grid items)"))
    add(
        HorizontalScrollerListModel(
            dataId = id(9),
            scrollingItems = gridCells(content, "$IMAGE_SEED/scroll", SCROLLER_CELL_COUNT, Icon.Album),
        ),
    )

    add(EmptyStateListModel(icon = Icon.Warning, explanation = content.caption(6), showCrossOut = false))
}

// Multi-column grid of square cells, with a full-width header and a full-width notif mixed in to
// show that COLUMNS_ALL items still span the whole row inside the grid.
private fun gridItems(content: ComponentLibraryContent): List<ListModel> = buildList {
    add(SectionHeaderListModel("Grid cells"))
    addAll(gridCells(content, "$IMAGE_SEED/grid", GRID_CELL_COUNT, Icon.Album))
    add(notif(id(0), content.title(0), content.caption(0), "OK", isError = false))
    addAll(gridCells(content, "$IMAGE_SEED/grid2", GRID_CELL_COUNT, Icon.Person))
}

// Staggered layout matching the detail screens (one lane on a phone, two when wider): a full-width
// header, a Subsection (itself a 2-up flow of grid items), a horizontal scroller, then wide items
// and grid cells that tile into the available lanes.
private fun columnItems(content: ComponentLibraryContent): List<ListModel> = buildList {
    add(SectionHeaderListModel("Detail-style columns"))
    add(CtaListModel(icon = Icon.MusicNote, name = content.title(0), clickAction = SageAction.Noop, dataId = id(2)))
    add(
        SubsectionListModel(
            id = id(0),
            titleModel = SubsectionHeaderListModel(content.title(1)),
            children = gridCells(content, "$IMAGE_SEED/sub", SUBSECTION_CELL_COUNT, Icon.Person),
        ),
    )
    add(
        HorizontalScrollerListModel(
            dataId = id(1),
            scrollingItems = gridCells(content, "$IMAGE_SEED/colscroll", SCROLLER_CELL_COUNT, Icon.Album),
        ),
    )
    repeat(COLUMN_WIDE_COUNT) { i ->
        add(
            WideItemListModel(
                dataId = id(WIDE_ID_BASE + i),
                name = content.name(i),
                sourceInfo = SourceInfo("$IMAGE_SEED/colwide/$i"),
                imagePlaceholder = Icon.Person,
                clickAction = SageAction.Noop,
            ),
        )
    }
    addAll(gridCells(content, "$IMAGE_SEED/colgrid", GRID_CELL_COUNT, Icon.Album))
}

private fun notif(dataId: Long, title: String, description: String, actionLabel: String, isError: Boolean) =
    NotifListModel(
        dataId = dataId,
        title = title,
        description = description,
        actionLabel = actionLabel,
        action = SageAction.Noop,
        isError = isError,
        dismissDescription = "Dismiss",
    )

private fun gridCells(
    content: ComponentLibraryContent,
    seed: String,
    count: Int,
    placeholder: Icon,
): ImmutableList<ListModel> = List(count) { i ->
    GridImageListModel(
        dataId = "$seed/$i".hashCode().toLong(),
        name = content.title(i),
        sourceInfo = SourceInfo("$seed/$i"),
        imagePlaceholder = placeholder,
        clickAction = SageAction.Noop,
    )
}.toImmutableList()

private fun pageRow(offset: Int, name: String, caption: String, active: Boolean) = ImageNameCaptionListModel(
    dataId = id(offset),
    name = name,
    caption = caption,
    sourceInfo = SourceInfo("$IMAGE_SEED/page/$offset"),
    imagePlaceholder = Icon.Library,
    clickAction = SageAction.Noop,
    active = active,
    imageShape = RowImageShape.PAGE,
)

// Stable, locally-unique dataIds for the explicitly-keyed rows. Offset well clear of the
// hash-derived ids the image cells use.
private fun id(offset: Int): Long = ID_BASE + offset

private const val LAYOUT_DROPDOWN_ID = "cl-layout"
private const val STYLE_DROPDOWN_PREFIX = "cl-style-"
private const val DROPDOWN_OPTION_COUNT = 6
private const val DROPDOWN_SETTING_ID = "cl-dropdown"
private const val SLIDER_SETTING_ID = "cl-slider"
private const val STEPPER_SETTING_ID = "cl-stepper"
private const val SCROLLER_CELL_COUNT = 8
private const val GRID_CELL_COUNT = 6
private const val SUBSECTION_CELL_COUNT = 4
private const val COLUMN_WIDE_COUNT = 4
private const val COLLAPSIBLE_DETAIL_COUNT = 3
private const val STAR_RATING = 3
private const val ID_BASE = CATALOG_ID_BASE
private const val WIDE_ID_BASE = 100
private const val IMAGE_SEED = "component-library"
