package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import net.sigmabeta.sage.ui.perf.DURATION_THRESHOLD_ERROR_COMPONENT_DEVICE
import net.sigmabeta.sage.ui.perf.DURATION_THRESHOLD_WARNING_COMPONENT_DEVICE
import net.sigmabeta.sage.ui.perf.WithMeasurementComponent
import net.sigmabeta.sage.appcomm.ActionSink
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
import net.sigmabeta.sage.components.HeroImageListModel
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.IconNameCaptionListModel
import net.sigmabeta.sage.components.IconNameListModel
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.ImageNameListModel
import net.sigmabeta.sage.components.LabelRatingStarListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.NameCaptionValueActionListModel
import net.sigmabeta.sage.components.NameCaptionValueListModel
import net.sigmabeta.sage.components.NotifListModel
import net.sigmabeta.sage.components.SearchHistoryListModel
import net.sigmabeta.sage.components.SearchResultListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.SectionListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.components.SliderListModel
import net.sigmabeta.sage.components.SmallTextListModel
import net.sigmabeta.sage.components.StepperListModel
import net.sigmabeta.sage.components.GridImageListModel
import net.sigmabeta.sage.components.StatusCardListModel
import net.sigmabeta.sage.components.SubsectionHeaderListModel
import net.sigmabeta.sage.components.SubsectionListModel
import net.sigmabeta.sage.components.SummaryLineListModel
import net.sigmabeta.sage.components.TextFieldListModel
import net.sigmabeta.sage.components.WideItemListModel

@Suppress("MaxLineLength")
@Composable
fun ListModel.Content(
    sink: ActionSink,
    debug: Boolean,
    mod: Modifier,
    pad: PaddingValues,
) {
    val modelName = this::class.simpleName ?: "Unknown"

    // Tag every rendered item with its model type so UI tests can select a specific kind of row
    // (e.g. a WideItem vs a NameCaptionValueItem) by `hasTestTag(type) and hasText(name)`. The tag
    // rides on `mod` — the same modifier each item applies to its clickable root — so it merges
    // with the row's text into one selectable node. Inert in production (semantics only).
    @Suppress("NAME_SHADOWING")
    val mod = mod.testTag(modelName)
    WithMeasurementComponent(
        modelName,
        DURATION_THRESHOLD_WARNING_COMPONENT_DEVICE,
        DURATION_THRESHOLD_ERROR_COMPONENT_DEVICE,
    ) {
        // An app contributes app-owned ListModel subclasses (and can replace a built-in renderer)
        // through SageRenderers.contentFor. It is consulted inside the tag and the measurement, so
        // app rows get both exactly like the built-ins; null falls through to the built-ins. The
        // built-ins apply the debug overlay themselves, so only an app row needs it added here.
        val appContent = LocalSageRenderers.current.contentFor(this)
        if (appContent != null) {
            appContent(this, sink, debug, mod.listItemDebugOverlay(modelName), pad)
        } else {
            BuiltInContent(sink, debug, mod, pad)
        }
    }
}

/** The renderers SAGE ships, one per built-in [ListModel] type; a blank [Spacer] for anything else. */
@Suppress("MaxLineLength", "LongMethod")
@Composable
private fun ListModel.BuiltInContent(sink: ActionSink, debug: Boolean, mod: Modifier, pad: PaddingValues) {
    when (this) {
        is ButtonListModel -> ButtonListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is CheckableListModel -> LabelCheckboxItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is CodeBlockListModel -> CodeBlockListItem(model = this, modifier = mod, padding = pad)

        is CollapsibleDetailsListModel -> CollapsibleDetailsListItem(model = this, modifier = mod, padding = pad)

        is ConfirmationListModel -> ConfirmationListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is CtaListModel -> ActionItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is DropdownSettingListModel -> ExpandingDropdownListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is EditTextListModel -> EditTextListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is EmptyStateListModel -> EmptyListIndicator(model = this, modifier = mod)

        is ErrorStateListModel -> EmptyListIndicator(model = this, showDebug = debug, modifier = mod)

        is FormMessageListModel -> FormMessageListItem(model = this, modifier = mod, padding = pad)

        is HeroImageListModel -> HeroImage(model = this, actionSink = sink, modifier = mod, padding = pad)

        is HorizontalScrollerListModel -> HorizontalScroller(model = this, actionSink = sink, showDebug = debug, modifier = mod, padding = pad)

        is IconNameCaptionListModel -> IconNameCaptionListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is IconNameListModel -> IconNameListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is IconNameValueListModel -> IconNameValueListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is ImageCardListModel -> ImageCard(model = this, actionSink = sink, modifier = mod, padding = pad)

        is ImageNameCaptionListModel -> ImageNameCaptionListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is ImageNameListModel -> ImageNameListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is LabelRatingStarListModel -> LabelRatingListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is LabelValueListModel -> LabelValueListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is LevelBarListModel -> LevelBarListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is NameCaptionListModel -> NameCaptionListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is NameCaptionCheckboxListModel -> NameCaptionCheckboxListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is NameCaptionValueActionListModel -> NameCaptionValueActionListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is NameCaptionValueListModel -> NameCaptionValueListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is NotifListModel -> NotifListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is SearchResultListModel -> ImageNameCaptionListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is SectionListModel -> SectionListItem(model = this, actionSink = sink, showDebug = debug, modifier = mod, padding = pad)

        is SectionHeaderListModel -> SectionHeader(name = title, modifier = mod, padding = pad)

        is SearchHistoryListModel -> SearchHistoryListItem(model = this, modifier = mod, actionSink = sink, padding = pad)

        is SingleTextListModel -> LabelNoThingyItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is SliderListModel -> SliderListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is SmallTextListModel -> SmallText(model = this, actionSink = sink, modifier = mod, padding = pad)

        is StepperListModel -> StepperListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is StatusCardListModel -> StatusCard(model = this, actionSink = sink, modifier = mod, padding = pad)

        is SummaryLineListModel -> SummaryLine(model = this, actionSink = sink, modifier = mod, padding = pad)

        is GridImageListModel -> GridImage(model = this, actionSink = sink, modifier = mod, padding = pad)

        is SubsectionHeaderListModel -> SubsectionHeader(model = this, modifier = mod)

        is SubsectionListModel -> Subsection(model = this, actionSink = sink, modifier = mod, padding = pad)

        is TextFieldListModel -> TextFieldListItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        is WideItemListModel -> WideItem(model = this, actionSink = sink, modifier = mod, padding = pad)

        // A DraggableListModel is meant for the reorderable path (SAGE's ReorderableScreen
        // supplies the handle; wrap it in a DraggableListItem). If one reaches a normal list,
        // render its inner content without a handle rather than falling through to the blank
        // Spacer below.
        is DraggableListModel -> content.Content(sink, debug, mod, pad)

        // Swipe-to-remove works in any list path: wrap the inner content in SwipeToRemoveBox.
        is DismissibleListModel -> SwipeToRemoveBox(onRemove = { sink.sendAction(dismissAction) }) {
            content.Content(sink, debug, mod, pad)
        }

        is LoadingItemListModel -> {
            when (loadingType) {
                LoadingType.PAGE,
                LoadingType.SQUARE,
                LoadingType.COVER,
                LoadingType.NOTIF,
                LoadingType.WIDE_ITEM,
                LoadingType.BIG_IMAGE -> LoadingItem(
                    seed = dataId,
                    loadingType = loadingType,
                    modifier = mod,
                    padding = pad
                )

                LoadingType.SECTION_HEADER -> LoadingSectionHeader(seed = dataId, modifier = mod, padding = pad)

                LoadingType.CTA -> LoadingCtaItem(seed = dataId, modifier = mod, padding = pad)

                LoadingType.LABEL_VALUE -> LoadingLabelValueItem(seed = dataId, modifier = mod, padding = pad)

                else -> LoadingTextItem(seed = dataId, loadingType = loadingType, modifier = mod, padding = pad)
            }
        }

        else -> Spacer(modifier = mod)
    }
}
