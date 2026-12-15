package net.sigmabeta.sage.testing.screenshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.StringProvider
import net.sigmabeta.sage.ui.composables.Content
import net.sigmabeta.sage.ui.list.AdaptiveListScreen

/**
 * The app's theme around a preview: its `MaterialTheme` and anything its renderers read from a
 * composition local, such as the string provider. It is the outermost wrapper, so it also decides
 * light or dark; the previews below put `LocalInspectionMode` inside it.
 */
typealias PreviewTheme = @Composable (content: @Composable () -> Unit) -> Unit

/**
 * An app-supplied composable applied around preview and screenshot content. It sits inside the
 * preview's [PreviewTheme] and `LocalInspectionMode`, and outside its [PreviewChrome] and screen, so
 * it can read the theme and provide app state or composition locals the screen needs. The default,
 * [NoPreviewWrapper], adds nothing, so goldens do not change.
 */
typealias PreviewWrapper = @Composable (content: @Composable () -> Unit) -> Unit

/** The default [PreviewWrapper]: renders `content` unchanged. */
val NoPreviewWrapper: PreviewWrapper = { content -> content() }

/**
 * The stand-in for an app's navigation shell around a preview. It receives the screen's title, the
 * width class the preview was asked for, and the screen itself; it draws whatever bars it likes and
 * calls `content` with the padding they leave and the width class the screen should lay out for.
 */
typealias PreviewChrome = @Composable (
    title: TitleBarModel,
    widthClass: WidthClass,
    content: @Composable (padding: PaddingValues, widthClass: WidthClass) -> Unit,
) -> Unit

/** No chrome: the screen fills the preview, with no padding and the requested width class. */
val NoChrome: PreviewChrome = { _, widthClass, content -> content(PaddingValues(), widthClass) }

/**
 * A Material3 top bar that shows the screen's title, with no navigation bars: a stand-in for a
 * shell that needs ViewModels, which a preview cannot have.
 */
@OptIn(ExperimentalMaterial3Api::class)
val TopBarChrome: PreviewChrome = { title, widthClass, content ->
    Scaffold(
        topBar = { TopAppBar(title = { Text(text = title.title.orEmpty()) }) },
        content = { innerPadding -> content(innerPadding, widthClass) },
    )
}

/** Where a list preview applies the padding its [PreviewChrome] leaves. */
enum class ChromePadding {
    /** Around the background box, which therefore covers only the area between the bars. */
    AroundBackground,

    /** On the list inside a background box that covers the whole area. */
    OnList,
}

/**
 * Renders a screen's [ListState] through SAGE's list pipeline, as the app's navigation entry would,
 * but with no ViewModels or DI, so it is safe under Paparazzi and in an IDE `@Preview`.
 *
 * Text comes from [stringProvider], so a golden pins real copy. [theme] wraps everything; inside it
 * the preview provides `LocalInspectionMode`, so image surfaces draw their generated stand-in
 * instead of a loading placeholder, and then [wrapper] runs, inside the theme and inspection mode
 * and outside [chrome]. [chrome] draws the shell and decides the width class the list lays out for.
 * A state with no column, or one, is a list; more is a grid.
 */
@Composable
fun ListScreenPreview(
    screenState: ListState,
    stringProvider: StringProvider,
    syntheticWidthClass: WidthClass,
    theme: PreviewTheme,
    chrome: PreviewChrome = TopBarChrome,
    sideMargin: Dp = DEFAULT_SIDE_MARGIN,
    chromePadding: ChromePadding = ChromePadding.AroundBackground,
    wrapper: PreviewWrapper = NoPreviewWrapper,
) {
    val state = screenState.toActual(stringProvider)

    InspectedTheme(theme, wrapper) {
        chrome(state.title, syntheticWidthClass) { padding, widthClass ->
            val backgroundBox = Modifier.background(MaterialTheme.colorScheme.background).fillMaxSize()
            Box(
                modifier = when (chromePadding) {
                    ChromePadding.AroundBackground -> Modifier.padding(padding).then(backgroundBox)
                    ChromePadding.OnList -> backgroundBox
                },
            ) {
                AdaptiveListScreen(
                    state = state,
                    actionSink = NoOpActionSink,
                    showDebug = false,
                    widthClass = widthClass,
                    sideMargin = sideMargin,
                    modifier = if (chromePadding == ChromePadding.OnList) Modifier.padding(padding) else Modifier,
                    itemContent = { model, sink, debug, modifier, itemPadding ->
                        model.Content(sink, debug, modifier, itemPadding)
                    },
                )
            }
        }
    }
}

/**
 * For a screen that owns its presentation and does not render through the list pipeline. Gives it the
 * same theme and inspection mode as [ListScreenPreview], a background, and the [stringProvider] to
 * turn its state into rows with.
 *
 * [syntheticWidthClass] matters only to a [chrome] that adapts to it. Without a chrome the box fills the
 * preview. With one, the box takes the padding the chrome leaves and is [fillScreen]-sized: set it to
 * `false` to wrap the screen's own size instead. [wrapper] is applied in the same place as in
 * [ListScreenPreview]: inside the theme and inspection mode, outside the chrome.
 */
@Composable
fun ScreenPreview(
    stringProvider: StringProvider,
    theme: PreviewTheme,
    syntheticWidthClass: WidthClass = WidthClass.COMPACT,
    chrome: PreviewChrome = NoChrome,
    fillScreen: Boolean = true,
    wrapper: PreviewWrapper = NoPreviewWrapper,
    content: @Composable (StringProvider) -> Unit,
) {
    InspectedTheme(theme, wrapper) {
        chrome(TitleBarModel(), syntheticWidthClass) { padding, _ ->
            val size = if (fillScreen) Modifier.fillMaxSize() else Modifier
            Box(
                modifier = Modifier
                    .padding(padding)
                    .background(MaterialTheme.colorScheme.background)
                    .then(size),
            ) {
                content(stringProvider)
            }
        }
    }
}

@Composable
private fun InspectedTheme(
    theme: PreviewTheme,
    wrapper: PreviewWrapper,
    content: @Composable () -> Unit,
) {
    theme {
        CompositionLocalProvider(
            // Coil can't fetch under Paparazzi; inspection mode routes image surfaces to the shared
            // generated-bitmap stand-in instead of a loading or error placeholder.
            LocalInspectionMode provides true,
        ) {
            wrapper(content)
        }
    }
}

private val NoOpActionSink = ActionSink { }

private val DEFAULT_SIDE_MARGIN = 16.dp
