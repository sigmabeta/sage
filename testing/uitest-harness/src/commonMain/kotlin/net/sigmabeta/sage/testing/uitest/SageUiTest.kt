package net.sigmabeta.sage.testing.uitest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.components.EmptyStateListModel
import net.sigmabeta.sage.components.GridImageListModel
import net.sigmabeta.sage.components.IconNameCaptionListModel
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.NameCaptionValueListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.components.WideItemListModel
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.ui.perf.LocalLogger
import kotlin.reflect.KClass
import kotlin.time.Duration

/**
 * Base of an app's UI-test DSL: hosts the app's content the way a window would, and has the verbs
 * that do not depend on the app. A subclass supplies the content over its fake graph and adds its
 * own seeding and domain verbs. Run it with `runSageUiTest`.
 */
@OptIn(ExperimentalTestApi::class)
@Suppress("TooManyFunctions") // it is the vocabulary specs are written in
abstract class SageUiTest(protected val compose: ComposeUiTest) {
    /** The logger the content logs through, which also announces where failure artifacts were written. */
    protected abstract val hatchet: Hatchet

    /** What `metroViewModel()` resolves through, normally the test graph's; null if no content uses it. */
    protected open val viewModelFactory: MetroViewModelFactory? = null

    /** The app's UI, normally its whole shell. */
    @Composable
    protected abstract fun Content()

    /** Runs once the content is up and idle, before the test body. */
    protected open fun onHosted() = Unit

    private val lifecycleRegistryOwner = object : LifecycleOwner {
        // createUnsafe: no main-thread check, because the test thread is not the main thread.
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private val viewModelStore = ViewModelStore()

    private val viewModelStoreOwner = object : ViewModelStoreOwner {
        override val viewModelStore: ViewModelStore get() = this@SageUiTest.viewModelStore
    }

    /**
     * The resumed owner the content sees as `LocalLifecycleOwner`, for content that reads its owner
     * from a local of its own. Destroyed after the test.
     */
    val lifecycleOwner: LifecycleOwner get() = lifecycleRegistryOwner

    internal var actionDelay: Duration = Duration.ZERO

    internal var layoutWidthDpProvider: () -> Float = { 0f }

    /**
     * The width the app is laid out at, in dp: from the configured desktop scene on the desktop, or
     * from the real window on a device. Set by [runSageUiTest].
     */
    val layoutWidthDp: Float get() = layoutWidthDpProvider()

    /** The [WidthClass] of [layoutWidthDp], for specs whose layout depends on the width class. */
    val layoutWidthClass: WidthClass get() = WidthClass.fromDp(layoutWidthDp)

    internal fun host() {
        val factory = viewModelFactory
        val logger = hatchet
        compose.setContent {
            // A bare test scene provides neither owner; a window, or the app's navigation, does.
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                LocalViewModelStoreOwner provides viewModelStoreOwner,
                LocalLogger provides logger,
            ) {
                if (factory == null) {
                    Content()
                } else {
                    CompositionLocalProvider(LocalMetroViewModelFactory provides factory) { Content() }
                }
            }
        }
        compose.waitForIdle()
        onHosted()
    }

    /** Ends what the content lived in. Call when the content has left composition, as a window does. */
    internal fun close() = compose.runOnUiThread {
        try {
            viewModelStore.clear()
        } finally {
            lifecycleRegistryOwner.registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    internal fun logError(message: String) = hatchet.e(message)

    /**
     * Blocks for the action delay, in real time, so that a person watching can see the last action's
     * result. Does nothing unless a delay is set. The verbs that act call it first; an app's own
     * should too.
     */
    protected fun pauseForObservation() {
        if (actionDelay > Duration.ZERO) blockFor(actionDelay)
    }

    internal fun finish() = pauseForObservation()

    // Acting

    /**
     * Clicks the only node displaying [text], whatever kind it is. Prefer [clickItem] where the kind
     * of row matters.
     */
    fun click(text: String) {
        pauseForObservation()
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    /**
     * Clicks the node tagged [tag] through its semantics action rather than a gesture, so something
     * drawn over the control, such as a bar the app would have hidden, does not swallow the click.
     */
    fun clickTag(tag: String) {
        pauseForObservation()
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        // A semantics action pumps no frames, so the result needs the clock moved on to settle.
        compose.mainClock.advanceTimeBy(CLICK_SETTLE_MS)
        compose.waitForIdle()
    }

    /**
     * Clicks the row of model type [T] reading [name]. The type keeps it apart from another kind of
     * row with the same text. SAGE's renderer tags every row with its model's class name.
     */
    inline fun <reified T : ListModel> clickItem(name: String) = clickItem(T::class, name)

    fun clickItem(type: KClass<out ListModel>, name: String) {
        pauseForObservation()
        compose.onNode(hasTestTag(type.tag) and hasText(name)).performClick()
        compose.waitForIdle()
    }

    fun clickCta(name: String) = clickItem<CtaListModel>(name)

    fun clickGridImage(name: String) = clickItem<GridImageListModel>(name)

    fun clickImageCard(name: String) = clickItem<ImageCardListModel>(name)

    fun clickIconNameCaptionItem(name: String) = clickItem<IconNameCaptionListModel>(name)

    fun clickNameCaptionValueItem(name: String) = clickItem<NameCaptionValueListModel>(name)

    fun clickWideItem(name: String) = clickItem<WideItemListModel>(name)

    /** Scrolls the outermost vertical list until the item tagged [tag] is on screen. */
    fun scrollToTag(tag: String) {
        verticalScrollers().onFirst().performScrollToNode(hasTestTag(tag))
        compose.waitForIdle()
    }

    /** Scrolls the outermost vertical list until the row of model type [T] reading [name] is on screen. */
    inline fun <reified T : ListModel> scrollToItem(name: String) = scrollToItem(T::class, name)

    fun scrollToItem(type: KClass<out ListModel>, name: String) {
        verticalScrollers().onFirst().performScrollToNode(row(type, listOf(name)))
        compose.waitForIdle()
    }

    // Waiting

    /**
     * Waits until a node displays [text], for content that loads off the Compose clock, which
     * `waitForIdle` does not wait for.
     */
    fun waitForContent(text: String) = compose.waitUntil(timeoutMillis = LOAD_TIMEOUT_MS) {
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    /** Waits until no node displays [text]. */
    fun waitForContentGone(text: String) = compose.waitUntil(timeoutMillis = LOAD_TIMEOUT_MS) {
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
    }

    // Asserting

    /** Asserts that the screen's title is [text]. */
    fun assertTitle(text: String) = assertDisplayed(text)

    /**
     * Asserts that the only node displaying [text] is on screen, whatever kind it is. Prefer
     * [assertItemDisplayed] where the kind of row matters.
     */
    fun assertDisplayed(text: String) {
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    /**
     * Asserts that a section header reading [text] is on screen, scrolling the innermost vertical
     * list to it first if there is one: a header below the fold is not composed yet.
     */
    fun assertSectionHeader(text: String) {
        val header = hasTestTag(SectionHeaderListModel::class.tag) and hasAnyDescendant(hasText(text))
        // Nothing scrolls, or the header is not there: the assertion below decides.
        val _ = runCatching { verticalScrollers().onLast().performScrollToNode(header) }
        compose.onNode(header).assertIsDisplayed()
    }

    /** Asserts that the node tagged [tag] is announced as [description]. */
    fun assertContentDescription(tag: String, description: String) {
        compose.onNode(hasTestTag(tag) and hasContentDescription(description)).assertExists()
    }

    /** Asserts that a node displays [text], including one merged into a row that has no node of its own for it. */
    fun assertTextInRow(text: String) {
        compose.onNode(hasText(text), useUnmergedTree = true).assertExists()
    }

    /** Asserts that no node displays [text], merged into a row or not. */
    fun assertTextNotInRow(text: String) {
        compose.onNode(hasText(text), useUnmergedTree = true).assertDoesNotExist()
    }

    /** Asserts that a row of model type [T] carrying every one of [texts] is on screen. */
    inline fun <reified T : ListModel> assertItemDisplayed(vararg texts: String) =
        assertItemDisplayed(T::class, texts.toList())

    fun assertItemDisplayed(type: KClass<out ListModel>, texts: List<String>) {
        compose.onNode(row(type, texts)).assertIsDisplayed()
    }

    fun assertCtaDisplayed(name: String) = assertItemDisplayed<CtaListModel>(name)

    fun assertEmptyStateDisplayed(text: String) = assertItemDisplayed<EmptyStateListModel>(text)

    fun assertGridImageItemDisplayed(name: String) = assertItemDisplayed<GridImageListModel>(name)

    fun assertImageCardItemDisplayed(name: String) = assertItemDisplayed<ImageCardListModel>(name)

    fun assertIconNameItemDisplayed(name: String) = assertItemDisplayed<IconNameValueListModel>(name)

    fun assertIconNameCaptionItemDisplayed(name: String, caption: String? = null) =
        assertItemDisplayed(IconNameCaptionListModel::class, listOfNotNull(name, caption))

    fun assertNameCaptionItemDisplayed(name: String, caption: String? = null) =
        assertItemDisplayed(NameCaptionListModel::class, listOfNotNull(name, caption))

    fun assertNameCaptionValueItemDisplayed(name: String, caption: String? = null) =
        assertItemDisplayed(NameCaptionValueListModel::class, listOfNotNull(name, caption))

    fun assertSingleTextItemDisplayed(text: String) = assertItemDisplayed<SingleTextListModel>(text)

    fun assertWideItemDisplayed(name: String) = assertItemDisplayed<WideItemListModel>(name)

    private fun verticalScrollers() =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))

    // Most rows merge their text into the tagged node and some keep it on a descendant, so either counts.
    private fun row(type: KClass<out ListModel>, texts: List<String>): SemanticsMatcher =
        texts.fold(hasTestTag(type.tag)) { matcher, text ->
            matcher and (hasText(text) or hasAnyDescendant(hasText(text)))
        }

    private val KClass<out ListModel>.tag: String
        get() = requireNotNull(simpleName) { "A row needs a named model type to be found by" }

    private companion object {
        const val LOAD_TIMEOUT_MS = 10_000L
        const val CLICK_SETTLE_MS = 2_000L
    }
}

/** Blocks the calling thread for [duration] of real time. */
internal expect fun blockFor(duration: Duration)
