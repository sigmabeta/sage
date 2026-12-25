package net.sigmabeta.sage.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.components.toggleExpandedDropdown
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.settings.ThemeMode
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.SageSettingsStrings
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.composables.ListModelContent
import net.sigmabeta.sage.ui.composables.ProvideSageRenderers
import net.sigmabeta.sage.ui.composables.SageRenderers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SageSettingsContentTest {
    private object TelemetryCaptionId : SageStringId

    private val strings = MapStringProvider(
        SageComponentStrings.english + SageSettingsStrings.english +
            mapOf<SageStringId, String>(TelemetryCaptionId to "Screens and crashes; never names you look up"),
    )
    private val info = AppInfo(
        isDebug = false,
        versionName = "1.2.3",
        versionCode = 12,
        buildTimeMs = 1_700_000_000_000L,
        buildBranch = "main",
    )

    private val appearanceRow = SingleTextListModel(
        name = "App appearance",
        clickAction = SageAction.Noop,
        dataId = 9_101L,
    )
    private val simulationRow = SingleTextListModel(
        name = "Simulation speed",
        clickAction = SageAction.Noop,
        dataId = 9_102L,
    )
    private val aboutRow = SingleTextListModel(
        name = "Licenses",
        clickAction = SageAction.Noop,
        dataId = 9_103L,
    )
    private val developerRow = SingleTextListModel(
        name = "App debug",
        clickAction = SageAction.Noop,
        dataId = 9_104L,
    )

    private val contribution = SageSettingsContribution(
        appearanceRows = listOf(appearanceRow),
        sections = listOf(SageSettingsSection("Simulation", listOf(simulationRow))),
        aboutRows = listOf(aboutRow),
        developerRows = listOf(developerRow),
        componentLibrary = true,
    )

    private fun state(
        contribution: SageSettingsContribution = this.contribution,
        themeMode: ThemeMode = ThemeMode.DEFAULT,
        expandedDropdownId: String? = null,
        developerVisible: Boolean? = false,
        listItemOverlay: Boolean? = false,
        telemetryCaptionId: SageStringId? = null,
        telemetryEnabled: Boolean? = null,
    ) = SageSettingsState(
        appState = Unit,
        contributionOf = { _, _ -> contribution },
        themeMode = themeMode,
        listItemOverlay = listItemOverlay,
        developerVisible = developerVisible,
        expandedDropdownId = expandedDropdownId,
        appInfo = info,
        telemetryCaptionId = telemetryCaptionId,
        telemetryEnabled = telemetryEnabled,
    )

    @Composable
    private fun TestHost(
        renderers: SageRenderers = SageRenderers(),
        content: @Composable () -> Unit,
    ) {
        MaterialTheme {
            ProvideSageRenderers(
                stringProvider = strings,
                renderers = renderers,
                content = content,
            )
        }
    }

    private fun ComposeUiTest.render(
        state: SageSettingsState<Unit>,
        width: Dp = 360.dp,
        height: Dp = 1000.dp,
        widthClass: WidthClass = WidthClass.COMPACT,
        sent: MutableList<SageAction> = mutableListOf(),
        renderers: SageRenderers = SageRenderers(),
        onAction: (SageAction) -> Unit = {},
    ): Density {
        val sink = ActionSink { action ->
            if (action != SageAction.Resume) {
                sent += action
                onAction(action)
            }
        }
        var fitted = Density(1f)
        setContent {
            TestHost(renderers) {
                BoxWithConstraints {
                    val host = LocalDensity.current
                    val density = Density(
                        density = minOf(host.density, constraints.maxWidth / width.value),
                        fontScale = host.fontScale,
                    )
                    fitted = density
                    CompositionLocalProvider(LocalDensity provides density) {
                        Box(Modifier.width(width).height(height)) {
                            SageSettingsContent(
                                state = remember(state) { state.toActual(strings) },
                                actionSink = sink,
                                widthClass = widthClass,
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        return fitted
    }

    @Test
    fun `renders standard sections and app rows with Developer hidden`() = runComposeUiTest {
        render(state(developerVisible = false))

        onNodeWithText("Appearance").assertExists()
        onNodeWithText("Theme").assertExists()
        onNodeWithText("App appearance").assertExists()
        onNodeWithText("Simulation").assertExists()
        onNodeWithText("Simulation speed").assertExists()
        onNodeWithText("About").assertExists()
        onNodeWithText("Version").assertExists()
        onNodeWithText("Build date").assertExists()
        onNodeWithText("Licenses").assertExists()
        onNodeWithText("Developer").assertDoesNotExist()
        onNodeWithText("List item debug overlay").assertDoesNotExist()
        onNodeWithText("Component library").assertDoesNotExist()
        onNodeWithText("App debug").assertDoesNotExist()
    }

    @Test
    fun `Developer visible shows SAGE rows and app developer rows`() = runComposeUiTest {
        render(
            state(
                contribution = SageSettingsContribution(developerRows = listOf(developerRow)),
                developerVisible = true,
            ),
        )

        onNodeWithText("Developer").assertExists()
        onNodeWithText("List item debug overlay").assertExists()
        onNodeWithText("App debug").assertExists()
    }

    @Test
    fun `Developer visible shows the component library when contributed`() = runComposeUiTest {
        render(
            state(
                contribution = SageSettingsContribution(componentLibrary = true),
                developerVisible = true,
            ),
        )

        onNodeWithText("Developer").assertExists()
        onNodeWithText("Component library").assertExists()
    }

    @Test
    fun `clicking the overlay row dispatches ListItemOverlayToggled`() = runComposeUiTest {
        val sent = mutableListOf<SageAction>()
        render(
            state(contribution = SageSettingsContribution(), developerVisible = true),
            sent = sent,
        )

        onNodeWithTag("NameCaptionCheckboxListModel").performClick()

        assertEquals(listOf<SageAction>(SageSettingsAction.ListItemOverlayToggled), sent)
    }

    @Test
    fun `Privacy row renders loading checked and unchecked`() = runComposeUiTest {
        var current by mutableStateOf(
            state(
                contribution = SageSettingsContribution(),
                telemetryCaptionId = TelemetryCaptionId,
                telemetryEnabled = null,
            ),
        )
        setContent {
            TestHost {
                Box(Modifier.width(360.dp).height(1000.dp)) {
                    SageSettingsContent(
                        state = remember(current) { current.toActual(strings) },
                        actionSink = ActionSink {},
                        widthClass = WidthClass.COMPACT,
                    )
                }
            }
        }
        waitForIdle()

        onNodeWithText("Privacy").assertExists()
        onNodeWithText("Share usage and crash data").assertExists()
        onNodeWithText("Screens and crashes; never names you look up").assertExists()
        assertEquals(
            "Loading",
            onNodeWithText("Share usage and crash data").fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription],
        )

        runOnIdle { current = current.copy(telemetryEnabled = true) }
        waitForIdle()
        assertEquals(
            "Checked",
            onNodeWithText("Share usage and crash data").fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription],
        )

        runOnIdle { current = current.copy(telemetryEnabled = false) }
        waitForIdle()
        assertEquals(
            "Unchecked",
            onNodeWithText("Share usage and crash data").fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription],
        )
    }

    @Test
    fun `clicking the Privacy row dispatches TelemetryToggled`() = runComposeUiTest {
        val sent = mutableListOf<SageAction>()
        render(
            state(
                contribution = SageSettingsContribution(),
                telemetryCaptionId = TelemetryCaptionId,
                telemetryEnabled = true,
            ),
            sent = sent,
        )

        onNodeWithText("Share usage and crash data").performClick()

        assertEquals(listOf<SageAction>(SageSettingsAction.TelemetryToggled), sent)
    }

    @Test
    fun `clicking the Component library row dispatches ComponentLibraryClicked`() = runComposeUiTest {
        val sent = mutableListOf<SageAction>()
        render(
            state(
                contribution = SageSettingsContribution(componentLibrary = true),
                developerVisible = true,
            ),
            sent = sent,
        )

        onNodeWithTag("NameCaptionListModel").performClick()

        assertEquals(listOf<SageAction>(SageSettingsAction.ComponentLibraryClicked), sent)
    }

    @Test
    fun `expanding Theme shows options and picking one dispatches ThemeSelected`() = runComposeUiTest {
        val sent = mutableListOf<SageAction>()
        var current by mutableStateOf(
            state(
                contribution = SageSettingsContribution(),
                themeMode = ThemeMode.DARK,
            ),
        )
        val sink = ActionSink { action ->
            if (action != SageAction.Resume) {
                sent += action
                when (action) {
                    is SageSettingsAction.DropdownExpandClicked -> current = current.copy(
                        expandedDropdownId = toggleExpandedDropdown(current.expandedDropdownId, action.settingId),
                    )

                    is SageSettingsAction.ThemeSelected -> current = current.copy(
                        themeMode = action.mode,
                        expandedDropdownId = null,
                    )

                    else -> Unit
                }
            }
        }
        setContent {
            TestHost {
                Box(Modifier.width(360.dp).height(1000.dp)) {
                    SageSettingsContent(
                        state = remember(current) { current.toActual(strings) },
                        actionSink = sink,
                        widthClass = WidthClass.COMPACT,
                    )
                }
            }
        }

        onNodeWithText("Dark").assertExists()
        onNodeWithText("Light").assertDoesNotExist()
        onNodeWithText("Theme").performClick()
        waitForIdle()

        assertEquals(
            listOf<SageAction>(SageSettingsAction.DropdownExpandClicked("sage.settings.theme")),
            sent,
        )
        onNodeWithText("System").assertExists()
        onNodeWithText("Light").assertExists()
        onAllNodesWithText("Dark").assertCountEquals(2)

        onNodeWithText("Light").performClick()
        waitForIdle()

        assertEquals(
            listOf<SageAction>(
                SageSettingsAction.DropdownExpandClicked("sage.settings.theme"),
                SageSettingsAction.ThemeSelected(ThemeMode.LIGHT),
            ),
            sent,
        )
        onNodeWithText("Light").assertExists()
        onNodeWithText("System").assertDoesNotExist()
    }

    @Test
    fun `wide window caps each row at 640 dp and centres it`() = runComposeUiTest {
        val probe = ProbeRow(9_200L)
        val renderers = probeRenderers()
        val width = 900.dp
        val density = render(
            state(contribution = SageSettingsContribution(appearanceRows = listOf(probe))),
            width = width,
            widthClass = WidthClass.EXPANDED,
            renderers = renderers,
        ).density

        val bounds = onNodeWithTag(PROBE_TAG).fetchSemanticsNode().boundsInRoot
        val content = onNodeWithTag(PROBE_CONTENT_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(640f * density, bounds.width, 1f)
        assertEquals(130f * density, bounds.left, 1f)
        assertEquals((900f - 130f) * density, bounds.right, 1f)
        assertEquals(450f * density, bounds.center.x, 1f)
        assertEquals(608f * density, content.width, 1f)
        assertEquals(146f * density, content.left, 1f)
    }

    @Test
    fun `phone width rows fill the width between the side margins`() = runComposeUiTest {
        val probe = ProbeRow(9_201L)
        val renderers = probeRenderers()
        val width = 360.dp
        val density = render(
            state(contribution = SageSettingsContribution(appearanceRows = listOf(probe))),
            width = width,
            widthClass = WidthClass.COMPACT,
            renderers = renderers,
        ).density

        val bounds = onNodeWithTag(PROBE_TAG).fetchSemanticsNode().boundsInRoot
        val content = onNodeWithTag(PROBE_CONTENT_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(360f * density, bounds.width, 1f)
        assertEquals(0f * density, bounds.left, 1f)
        assertEquals(360f * density, bounds.right, 1f)
        assertEquals(328f * density, content.width, 1f)
        assertEquals(16f * density, content.left, 1f)
        assertEquals(344f * density, content.right, 1f)
        assertTrue(bounds.width < 640f * density)
    }

    private fun probeRenderers(): SageRenderers {
        val probeContent: ListModelContent = { _, _, _, _, padding ->
            Box(Modifier.fillMaxWidth().height(40.dp).testTag(PROBE_TAG)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .padding(padding)
                        .testTag(PROBE_CONTENT_TAG),
                )
            }
        }
        return SageRenderers(
            contentFor = { model -> if (model is ProbeRow) probeContent else null },
        )
    }

    private data class ProbeRow(override val dataId: Long) : ListModel() {
        override val columns = ListModel.COLUMNS_ALL
    }

    private companion object {
        const val PROBE_TAG = "settings-probe-row"
        const val PROBE_CONTENT_TAG = "settings-probe-content"
    }
}
