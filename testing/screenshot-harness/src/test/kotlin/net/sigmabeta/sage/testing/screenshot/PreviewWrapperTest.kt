package net.sigmabeta.sage.testing.screenshot

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalInspectionMode
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals

class PreviewWrapperTest {
    private val testLocal = staticCompositionLocalOf { "none" }

    private val stringProvider: StringProvider =
        MapStringProvider(emptyMap<SageStringId, String>()) { "unused" }

    private val emptyListState = object : ListState() {
        override fun title(stringProvider: StringProvider): TitleBarModel = TitleBarModel("Preview")

        override fun toListItems(stringProvider: StringProvider): List<ListModel> = emptyList()
    }

    /** Composes [content] once, with no UI, and returns what it produced. */
    private fun <T> compose(content: @Composable () -> T): T {
        val recomposer = Recomposer(EmptyCoroutineContext)
        val composition = Composition(NoopApplier, recomposer)
        var result: T? = null
        composition.setContent { result = content() }
        composition.dispose()
        recomposer.cancel()
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private object NoopApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    private fun recordingTheme(events: MutableList<String>): PreviewTheme = { content ->
        events += "theme:before"
        CompositionLocalProvider(testLocal provides "fromTheme", content = content)
        events += "theme:after"
    }

    private fun recordingWrapper(events: MutableList<String>): PreviewWrapper = { content ->
        events += "wrapper:before"
        content()
        events += "wrapper:after"
    }

    @Test
    fun listScreenPreviewAppliesTheWrapperInsideThemeAndInspectionModeAroundChrome() {
        val events = mutableListOf<String>()
        var inspectionMode: Boolean? = null
        var themeValue: String? = null
        val wrapper: PreviewWrapper = { content ->
            events += "wrapper:before"
            inspectionMode = LocalInspectionMode.current
            themeValue = testLocal.current
            content()
            events += "wrapper:after"
        }
        val chrome: PreviewChrome = { _, _, _ -> events += "chrome" }

        compose {
            ListScreenPreview(
                screenState = emptyListState,
                stringProvider = stringProvider,
                syntheticWidthClass = WidthClass.COMPACT,
                theme = recordingTheme(events),
                chrome = chrome,
                wrapper = wrapper,
            )
        }

        assertEquals(
            listOf("theme:before", "wrapper:before", "chrome", "wrapper:after", "theme:after"),
            events,
        )
        assertEquals(true, inspectionMode)
        assertEquals("fromTheme", themeValue)
    }

    @Test
    fun screenPreviewAppliesTheWrapperInsideThemeAndInspectionModeAroundChrome() {
        val events = mutableListOf<String>()
        var inspectionMode: Boolean? = null
        var themeValue: String? = null
        val wrapper: PreviewWrapper = { content ->
            events += "wrapper:before"
            inspectionMode = LocalInspectionMode.current
            themeValue = testLocal.current
            content()
            events += "wrapper:after"
        }
        val chrome: PreviewChrome = { _, _, _ -> events += "chrome" }

        compose {
            ScreenPreview(
                stringProvider = stringProvider,
                theme = recordingTheme(events),
                chrome = chrome,
                wrapper = wrapper,
                content = { events += "screen" },
            )
        }

        assertEquals(
            listOf("theme:before", "wrapper:before", "chrome", "wrapper:after", "theme:after"),
            events,
        )
        assertEquals(true, inspectionMode)
        assertEquals("fromTheme", themeValue)
    }

    @Test
    fun previewsWithoutAWrapperAreUnchanged() {
        val events = mutableListOf<String>()
        val chrome: PreviewChrome = { _, _, _ -> events += "chrome" }

        compose {
            ScreenPreview(
                stringProvider = stringProvider,
                theme = recordingTheme(events),
                chrome = chrome,
                content = { events += "screen" },
            )
        }

        assertEquals(listOf("theme:before", "chrome", "theme:after"), events)
    }

    @Test
    fun snapshotContentWrapsTheContentInTheTestWrapper() {
        val events = mutableListOf<String>()

        compose(snapshotContent(recordingWrapper(events)) { events += "content" })

        assertEquals(listOf("wrapper:before", "content", "wrapper:after"), events)
    }

    @Test
    fun snapshotContentWithoutAWrapperLeavesTheContentUnchanged() {
        val events = mutableListOf<String>()

        compose(snapshotContent(NoPreviewWrapper) { events += "content" })

        assertEquals(listOf("content"), events)
    }
}
