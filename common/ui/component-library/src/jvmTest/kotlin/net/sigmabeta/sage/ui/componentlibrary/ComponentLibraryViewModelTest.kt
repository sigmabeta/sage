package net.sigmabeta.sage.ui.componentlibrary

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.DelayManager
import net.sigmabeta.sage.list.SageScheduler
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ComponentLibraryViewModelTest {
    private val strings = FakeStringProvider.ids()

    private val extraRows: (StringProvider) -> List<ListModel> = { provider ->
        listOf(
            SingleTextListModel(
                name = provider.getString(TestId),
                clickAction = SageAction.Noop,
                dataId = componentLibraryExtraId(0),
            ),
        )
    }

    private fun state(config: ComponentLibraryConfig = ComponentLibraryConfig(), withExtras: Boolean = true) =
        ComponentLibraryState(
            config = config,
            titleOf = { TitleBarModel(title = "Gallery", shouldShowBack = true) },
            extraRowsOf = if (withExtras) extraRows else { _ -> emptyList() },
        )

    @Test
    fun `column type follows the layout`() {
        ComponentLibraryLayout.entries.forEach { layout ->
            assertEquals(layout.columnType, state(ComponentLibraryConfig(layout = layout)).columnType)
        }
        assertEquals(ColumnType.One, state().columnType)
    }

    @Test
    fun `the title is the one the app gave`() {
        val title = state().title(strings)

        assertEquals("Gallery", title.title)
        assertTrue(title.shouldShowBack)
    }

    @Test
    fun `the items are the catalog's, extras included, in every layout`() {
        ComponentLibraryLayout.entries.forEach { layout ->
            val config = ComponentLibraryConfig(layout = layout)

            assertEquals(
                componentLibraryItems(config, extraRows(strings)).shape(),
                state(config).toListItems(strings).shape(),
                "$layout with extras",
            )
            assertEquals(
                componentLibraryItems(config).shape(),
                state(config, withExtras = false).toListItems(strings).shape(),
                "$layout without extras",
            )
        }
    }

    @Test
    fun `the extra rows are built from the state's string provider`() {
        val items = state().toListItems(strings)

        assertTrue(items.filterIsInstance<SingleTextListModel>().any { it.name == TestId.toString() })
    }

    @Test
    fun `a gallery action changes the config`() = runTest {
        val viewModel = ComponentLibraryViewModel(strings, state())

        viewModel.sendAction(ComponentLibraryAction.SetLayout(ComponentLibraryLayout.GRID))

        assertEquals(ComponentLibraryLayout.GRID, viewModel.state.value.config.layout)
    }

    @Test
    fun `an unrelated action leaves the state alone`() = runTest {
        val viewModel = ComponentLibraryViewModel(strings, state())
        val before = viewModel.state.value

        viewModel.sendAction(SageAction.Noop)

        assertEquals(before, viewModel.state.value)
    }

    @Test
    fun `the rendered rows follow the config`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = object : ComponentLibraryViewModel(strings, state()) {
            override val derivationDispatcher = dispatcher
        }

        viewModel.sendAction(ComponentLibraryAction.SetStyle(StyleToken.HERO_CORNER, 24))
        advanceUntilIdle()

        val rendered = viewModel.uiStateActual.value
        assertEquals(24, componentLibraryStyleOf(rendered.listItems).heroCornerRadiusDp)
        assertEquals(
            componentLibraryItems(viewModel.state.value.config, extraRows(strings)).shape(),
            rendered.listItems.shape(),
        )
    }

    @Test
    fun `a subclass adds a scheduler, analytics and an opening action`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logged = mutableListOf<Pair<SageAction, AnalyticsScreenId>>()
        val viewModel = object : ComponentLibraryViewModel(strings, state()) {
            override val derivationDispatcher = dispatcher
            override val screenIdentifier = object : AnalyticsScreenId {}
            override val analytics = object : Analytics {
                override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) {
                    logged += action to screen
                }

                override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) {
                    logged += action to fromScreen
                }

                override fun logEvent(event: SageEvent) = Unit
                override fun logAutoRefresh() = Unit
                override fun logError(failedOperationName: String, errorString: String, error: Throwable) = Unit
            }
            override val scheduler = object : SageScheduler {
                override val dispatchers = SageDispatchers(dispatcher, dispatcher, dispatcher, dispatcher)
                override val coroutineScope: CoroutineScope = viewModelScope
                override val delayManager = object : DelayManager {
                    override fun shouldDelay() = false
                }
            }

            init {
                sendAction(SageAction.InitNoArgs)
            }
        }

        viewModel.sendAction(ComponentLibraryAction.ToggleChecked)
        advanceUntilIdle()

        assertEquals(false, viewModel.state.value.config.checked)
        assertEquals(listOf(SageAction.InitNoArgs, ComponentLibraryAction.ToggleChecked), logged.map { it.first })
    }

    // Some models compare by identity, so rows are compared by their order, ids and rendering.
    private fun List<ListModel>.shape() =
        map { Triple(it::class, it.dataId, it.toString().withoutLambdaIdentityHash()) }

    /** A lambda's default toString ends in its identity hash, which differs between instances. */
    private fun String.withoutLambdaIdentityHash(): String =
        replace(lambdaIdentityHash) { it.groupValues[1] }

    private companion object {
        val lambdaIdentityHash = Regex("(Lambda[0-9\$]*(?:/0x[0-9a-f]+)?)@[0-9a-f]+")
    }

    private object TestId : SageStringId
}
