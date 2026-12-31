package net.sigmabeta.sage.ui.composables.preview

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.testing.screenshot.DevicePreviews
import net.sigmabeta.sage.ui.Icon

private const val LARGE_FONT_SCALE = 2f
private const val LOADING_ROW_COUNT = 4
private const val FOCUS_HIGHLIGHT_ALPHA = 0.1f

/** Every state of a page row, with a round row last for comparison. */
@DevicePreviews
@Composable
internal fun PageRows(darkTheme: Boolean = isSystemInDarkTheme()) = RowPreview(
    rows = listOf(
        documentRow(1L, "Atlas of Europe", "42 pages"),
        documentRow(2L, "Atlas of Asia", "Open now").copy(active = true),
        documentRow(3L, "A Complete and Fully Annotated Atlas of the Northern Seas", "128 pages"),
        documentRow(4L, "Picture not made yet", "7 pages", SourceInfo(null)),
        documentRow(5L, "Picture failed to load", "12 pages", failedImage),
        documentRow(6L, "Document is gone", "Not on this device", SourceInfo(null)).copy(
            imagePlaceholder = Icon.Warning,
        ),
        documentRow(7L, "Round image", "The default").copy(imageShape = RowImageShape.CIRCLE),
    ),
    darkTheme = darkTheme,
)

/** Keyboard focus, whose highlight covers the row and its page but not the shadow. */
@DevicePreviews
@Composable
internal fun PageRowsFocused(darkTheme: Boolean = isSystemInDarkTheme()) = RowPreview(
    rows = listOf(
        documentRow(1L, "Atlas of Europe", "42 pages"),
        documentRow(2L, "Atlas of Asia", "Open now").copy(active = true),
    ),
    darkTheme = darkTheme,
    // Inside the theme, which sets an indication of its own.
    wrapper = { content ->
        val highlight = FocusedIndication(MaterialTheme.colorScheme.onBackground)
        CompositionLocalProvider(LocalIndication provides highlight, content)
    },
)

@DevicePreviews
@Composable
internal fun PageRowsLoading(darkTheme: Boolean = isSystemInDarkTheme()) = RowPreview(
    rows = List(LOADING_ROW_COUNT) { index ->
        LoadingItemListModel(
            loadingType = LoadingType.TEXT_CAPTION_PAGE,
            loadOperationName = "documents",
            loadPositionOffset = index,
        )
    },
    darkTheme = darkTheme,
)

@DevicePreviews
@Composable
internal fun PageRowsLargeText(darkTheme: Boolean = isSystemInDarkTheme()) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, LARGE_FONT_SCALE)) {
        RowPreview(
            rows = listOf(
                documentRow(1L, "Atlas of Europe", "42 pages"),
                documentRow(2L, "Atlas of Asia", "Open now").copy(active = true),
                LoadingItemListModel(LoadingType.TEXT_CAPTION_PAGE, "documents", loadPositionOffset = 0),
            ),
            darkTheme = darkTheme,
        )
    }
}

/** One line, two lines, and more than fits in two. */
@DevicePreviews
@Composable
internal fun CheckboxCaptions(darkTheme: Boolean = isSystemInDarkTheme()) = RowPreview(
    rows = listOf(
        checkboxRow("Keep the screen on", "While a document is open.", checked = true),
        checkboxRow(
            "Share usage and crash data",
            "Screens, setting names, device, errors and crashes; never titles, file names or paths.",
            checked = true,
        ),
        checkboxRow(
            "Trim margins",
            "Cuts the blank edges off every page, so that the text is larger. " +
                "Pages that have notes in their margins are left as they are, and so are pages without any text. " +
                "Turn this off to see every page exactly as it was made, with all of its margins in place.",
            checked = false,
        ),
    ),
    darkTheme = darkTheme,
)

private fun documentRow(id: Long, name: String, caption: String, image: SourceInfo = pageImage) =
    ImageNameCaptionListModel(
        dataId = id,
        name = name,
        caption = caption,
        sourceInfo = image,
        imagePlaceholder = Icon.Library,
        clickAction = SageAction.Noop,
        imageShape = RowImageShape.PAGE,
    )

private fun checkboxRow(name: String, caption: String, checked: Boolean) = NameCaptionCheckboxListModel(
    settingId = name,
    name = name,
    caption = caption,
    checked = checked,
    clickAction = SageAction.Noop,
)

/** Material's focus highlight at full strength. Its own fades in, and a still picture shows only the first frame. */
private data class FocusedIndication(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = HighlightNode(color)

    private class HighlightNode(private val color: Color) : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() {
            drawContent()
            drawRect(color, alpha = FOCUS_HIGHLIGHT_ALPHA)
        }
    }
}
