package net.sigmabeta.sage.ui.settings

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.settings.DebugSettingsManager
import net.sigmabeta.sage.settings.GeneralSettingsManager
import net.sigmabeta.sage.settings.ThemeMode
import net.sigmabeta.sage.telemetry.TelemetryConsent
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import net.sigmabeta.sage.testing.single
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.SageSettingsStrings
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SageSettingsViewModelTest {
    private object TelemetryCaptionId : SageStringId

    private val dispatcher = StandardTestDispatcher()
    private val strings = MapStringProvider(
        SageComponentStrings.english + SageSettingsStrings.english +
            mapOf<SageStringId, String>(TelemetryCaptionId to "Screens and crashes; never names you look up"),
    )
    private val appInfo = AppInfo(
        isDebug = false,
        versionName = "1.2.3",
        versionCode = 12,
        buildTimeMs = 1_700_000_000_000L,
        buildBranch = "main",
    )
    private val created = mutableListOf<SageSettingsViewModel<AppState>>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        val store = ViewModelStore()
        created.forEachIndexed { index, viewModel -> store.put("settings-$index", viewModel) }
        store.clear()
        created.clear()
        Dispatchers.resetMain()
    }

    private data class AppState(
        val count: Int = 0,
    )

    private object AppAction {
        data object Increment : SageAction()
        data object Collapse : SageAction()
    }

    private class TestSettingsViewModel(
        stringProvider: StringProvider,
        dispatchers: SageDispatchers,
        storage: FakeStorage,
        contributionOf: (SageSettingsContext, AppState) -> SageSettingsContribution,
        initialAppState: AppState,
        appInfo: AppInfo,
        telemetrySetting: SageTelemetrySetting? = null,
    ) : SageSettingsViewModel<AppState>(
        stringProvider = stringProvider,
        dispatchers = dispatchers,
        generalSettingsManager = GeneralSettingsManager(storage),
        debugSettingsManager = DebugSettingsManager(storage),
        appInfo = appInfo,
        contributionOf = contributionOf,
        initialAppState = initialAppState,
        telemetrySetting = telemetrySetting,
    ) {
        val appActions = mutableListOf<SageAction>()

        override fun handleAppAction(action: SageAction) {
            appActions += action
            when (action) {
                AppAction.Increment -> updateAppState { it.copy(count = it.count + 1) }
                AppAction.Collapse -> collapseExpandedDropdown()
                else -> Unit
            }
        }

        fun collapseDropdown() {
            collapseExpandedDropdown()
        }

        fun handleNow(action: SageAction) {
            handleAction(action)
        }
    }

    private fun createViewModel(
        storage: FakeStorage = FakeStorage(),
        contributionOf: (SageSettingsContext, AppState) -> SageSettingsContribution =
            { _, _ -> SageSettingsContribution() },
        initialAppState: AppState = AppState(),
        telemetrySetting: SageTelemetrySetting? = null,
    ): TestSettingsViewModel {
        val viewModel = TestSettingsViewModel(
            stringProvider = strings,
            dispatchers = SageDispatchers.single(dispatcher),
            storage = storage,
            contributionOf = contributionOf,
            initialAppState = initialAppState,
            appInfo = appInfo,
            telemetrySetting = telemetrySetting,
        )
        created += viewModel
        return viewModel
    }

    private fun TestScope.collectEvents(viewModel: SageSettingsViewModel<AppState>): MutableList<SageEvent> {
        val events = mutableListOf<SageEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiEvents.collect { events += it }
        }
        runCurrent()
        return events
    }

    @Test
    fun `theme flow seeds and updates the state`() = runTest(dispatcher) {
        val storage = FakeStorage(mapOf("setting.general.theme" to "DARK"))
        val viewModel = createViewModel(storage)
        advanceUntilIdle()

        assertEquals(ThemeMode.DARK, viewModel.state.value.themeMode)

        storage.writeExternally("setting.general.theme", "LIGHT")
        advanceUntilIdle()

        assertEquals(ThemeMode.LIGHT, viewModel.state.value.themeMode)
    }

    @Test
    fun `selecting a theme writes storage and collapses the dropdown`() = runTest(dispatcher) {
        val storage = FakeStorage()
        val viewModel = createViewModel(storage)
        advanceUntilIdle()

        viewModel.sendAction(SageSettingsAction.DropdownExpandClicked("sage.settings.theme"))
        advanceUntilIdle()
        assertEquals("sage.settings.theme", viewModel.state.value.expandedDropdownId)

        viewModel.sendAction(SageSettingsAction.ThemeSelected(ThemeMode.DARK))
        advanceUntilIdle()

        assertEquals("DARK", storage.raw("setting.general.theme"))
        assertEquals(ThemeMode.DARK, viewModel.state.value.themeMode)
        assertNull(viewModel.state.value.expandedDropdownId)
    }

    @Test
    fun `dropdown expand toggles and closes one at a time`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendAction(SageSettingsAction.DropdownExpandClicked("first"))
        advanceUntilIdle()
        assertEquals("first", viewModel.state.value.expandedDropdownId)

        viewModel.sendAction(SageSettingsAction.DropdownExpandClicked("second"))
        advanceUntilIdle()
        assertEquals("second", viewModel.state.value.expandedDropdownId)

        viewModel.sendAction(SageSettingsAction.DropdownExpandClicked("second"))
        advanceUntilIdle()
        assertNull(viewModel.state.value.expandedDropdownId)
    }

    @Test
    fun `overlay flow seeds state and toggling writes storage back and forth`() = runTest(dispatcher) {
        val storage = FakeStorage(mapOf("setting.debug.listitem.overlay" to "true"))
        val viewModel = createViewModel(storage)
        advanceUntilIdle()

        assertEquals(true, viewModel.state.value.listItemOverlay)

        viewModel.sendAction(SageSettingsAction.ListItemOverlayToggled)
        advanceUntilIdle()

        assertEquals("false", storage.raw("setting.debug.listitem.overlay"))
        assertEquals(false, viewModel.state.value.listItemOverlay)

        viewModel.sendAction(SageSettingsAction.ListItemOverlayToggled)
        advanceUntilIdle()

        assertEquals("true", storage.raw("setting.debug.listitem.overlay"))
        assertEquals(true, viewModel.state.value.listItemOverlay)
    }

    @Test
    fun `toggling the overlay while still loading does nothing`() = runTest(dispatcher) {
        val storage = FakeStorage()
        val viewModel = createViewModel(storage)

        assertNull(viewModel.state.value.listItemOverlay)
        viewModel.handleNow(SageSettingsAction.ListItemOverlayToggled)

        assertNull(viewModel.state.value.listItemOverlay)
        assertNull(storage.raw("setting.debug.listitem.overlay"))
    }

    @Test
    fun `fifth build date tap toggles developer options and emits snackbars`() = runTest(dispatcher) {
        val storage = FakeStorage()
        val viewModel = createViewModel(storage)
        val events = collectEvents(viewModel)
        advanceUntilIdle()

        repeat(4) {
            viewModel.sendAction(SageSettingsAction.BuildDateClicked)
        }
        advanceUntilIdle()

        assertEquals(4, viewModel.state.value.buildDateTaps)
        assertEquals(false, viewModel.state.value.developerVisible)
        assertNull(storage.raw("setting.debug.visible"))
        assertTrue(events.isEmpty())

        viewModel.sendAction(SageSettingsAction.BuildDateClicked)
        advanceUntilIdle()

        assertEquals(0, viewModel.state.value.buildDateTaps)
        assertEquals(true, viewModel.state.value.developerVisible)
        assertEquals("true", storage.raw("setting.debug.visible"))
        assertEquals(
            listOf<SageEvent>(
                SageEvent.ShowSnackbar(
                    message = "Developer options shown",
                    withDismissAction = false,
                    source = "SageSettingsViewModel",
                ),
            ),
            events.toList(),
        )

        repeat(5) {
            viewModel.sendAction(SageSettingsAction.BuildDateClicked)
        }
        advanceUntilIdle()

        assertEquals(0, viewModel.state.value.buildDateTaps)
        assertEquals(false, viewModel.state.value.developerVisible)
        assertEquals("false", storage.raw("setting.debug.visible"))
        assertEquals(
            listOf(
                "Developer options shown",
                "Developer options hidden",
            ),
            events.map { (it as SageEvent.ShowSnackbar).message },
        )
    }

    @Test
    fun `ComponentLibraryClicked emits OpenComponentLibrary`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        val events = collectEvents(viewModel)
        advanceUntilIdle()

        viewModel.sendAction(SageSettingsAction.ComponentLibraryClicked)
        advanceUntilIdle()

        assertEquals(listOf<SageEvent>(SageSettingsEvent.OpenComponentLibrary), events)
    }

    @Test
    fun `app actions reach the app handler and update app state`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendAction(AppAction.Increment)
        advanceUntilIdle()

        assertEquals(listOf<SageAction>(AppAction.Increment), viewModel.appActions)
        assertEquals(1, viewModel.state.value.appState.count)

        viewModel.sendAction(AppAction.Collapse)
        advanceUntilIdle()
        assertNull(viewModel.state.value.expandedDropdownId)
    }

    @Test
    fun `collapseExpandedDropdown clears the open id`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendAction(SageSettingsAction.DropdownExpandClicked("app.menu"))
        advanceUntilIdle()
        assertEquals("app.menu", viewModel.state.value.expandedDropdownId)

        viewModel.collapseDropdown()
        advanceUntilIdle()

        assertNull(viewModel.state.value.expandedDropdownId)
    }

    @Test
    fun `app contribution receives the current expanded id and developer visibility`() = runTest(dispatcher) {
        val contexts = mutableListOf<SageSettingsContext>()
        val contributionOf: (SageSettingsContext, AppState) -> SageSettingsContribution = { context, app ->
            contexts += context
            SageSettingsContribution(
                appearanceRows = listOf(
                    SingleTextListModel(
                        name = "Count ${app.count}",
                        clickAction = SageAction.Noop,
                        dataId = 9_100L,
                    ),
                ),
                developerRows = listOf(
                    SingleTextListModel(
                        name = "App debug",
                        clickAction = SageAction.Noop,
                        dataId = 9_101L,
                    ),
                ),
            )
        }
        val storage = FakeStorage(mapOf("setting.debug.visible" to "true"))
        val viewModel = createViewModel(storage, contributionOf)
        advanceUntilIdle()

        val rows: List<ListModel> = viewModel.state.value.toListItems(strings)
        val initialContext = contexts.last()
        assertTrue(initialContext.stringProvider === strings)
        assertNull(initialContext.expandedDropdownId)
        assertTrue(initialContext.isDeveloperVisible)
        assertTrue(rows.any { it is SingleTextListModel && it.name == "App debug" })

        viewModel.sendAction(SageSettingsAction.DropdownExpandClicked("app.menu"))
        advanceUntilIdle()
        viewModel.state.value.toListItems(strings)
        assertEquals("app.menu", contexts.last().expandedDropdownId)

        storage.writeExternally("setting.debug.visible", "false")
        advanceUntilIdle()
        viewModel.state.value.toListItems(strings)
        assertTrue(!contexts.last().isDeveloperVisible)
    }

    @Test
    fun `telemetry consent seeds the state and changes elsewhere show up`() = runTest(dispatcher) {
        val consent = FakeTelemetryConsent(initial = true)
        val viewModel = createViewModel(
            telemetrySetting = SageTelemetrySetting(consent, TelemetryCaptionId),
        )
        advanceUntilIdle()

        assertEquals(TelemetryCaptionId, viewModel.state.value.telemetryCaptionId)
        assertEquals(true, viewModel.state.value.telemetryEnabled)

        consent.setEnabled(false)
        advanceUntilIdle()

        assertEquals(false, viewModel.state.value.telemetryEnabled)

        consent.setEnabled(true)
        advanceUntilIdle()

        assertEquals(true, viewModel.state.value.telemetryEnabled)
    }

    @Test
    fun `telemetry tap turns it off and on reaching consent and state at once`() = runTest(dispatcher) {
        val consent = FakeTelemetryConsent(initial = true)
        val viewModel = createViewModel(
            telemetrySetting = SageTelemetrySetting(consent, TelemetryCaptionId),
        )
        advanceUntilIdle()

        viewModel.handleNow(SageSettingsAction.TelemetryToggled)

        assertEquals(false, viewModel.state.value.telemetryEnabled)
        assertEquals(false, consent.stored)
        assertEquals(listOf(false), consent.setEnabledCalls)

        viewModel.handleNow(SageSettingsAction.TelemetryToggled)

        assertEquals(true, viewModel.state.value.telemetryEnabled)
        assertEquals(true, consent.stored)
        assertEquals(listOf(false, true), consent.setEnabledCalls)
        advanceUntilIdle()
        assertEquals(true, viewModel.state.value.telemetryEnabled)
    }

    @Test
    fun `telemetry tap while loading is ignored`() = runTest(dispatcher) {
        val consent = LoadingTelemetryConsent()
        val viewModel = createViewModel(
            telemetrySetting = SageTelemetrySetting(consent, TelemetryCaptionId),
        )
        advanceUntilIdle()

        assertNull(viewModel.state.value.telemetryEnabled)
        viewModel.handleNow(SageSettingsAction.TelemetryToggled)

        assertNull(viewModel.state.value.telemetryEnabled)
        assertTrue(consent.setEnabledCalls.isEmpty())
    }

    @Test
    fun `without a telemetry setting there is no caption enabled value or Privacy section`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertNull(viewModel.state.value.telemetryCaptionId)
        assertNull(viewModel.state.value.telemetryEnabled)
        val items = viewModel.state.value.toListItems(strings)
        assertFalse(items.any { it is SectionHeaderListModel && it.title == "Privacy" })
        assertFalse(
            items.any {
                it is NameCaptionCheckboxListModel && it.settingId == "sage.settings.telemetry"
            },
        )
    }

    private class LoadingTelemetryConsent : TelemetryConsent {
        val setEnabledCalls = mutableListOf<Boolean>()
        override val enabled: Flow<Boolean> = MutableSharedFlow()
        override fun isEnabled(): Boolean = true
        override fun setEnabled(enabled: Boolean) {
            setEnabledCalls += enabled
        }
    }
}
