package net.sigmabeta.sage.ui.settings

import kotlinx.datetime.TimeZone
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.components.DropdownSettingListModel
import net.sigmabeta.sage.components.ErrorStateListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.settings.ThemeMode
import net.sigmabeta.sage.time.formatBuildDate
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.SageSettingsStrings
import net.sigmabeta.sage.ui.SageStringId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SageSettingsStateTest {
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
        dataId = 9_001L,
    )
    private val simulationRow = SingleTextListModel(
        name = "Simulation speed",
        clickAction = SageAction.Noop,
        dataId = 9_002L,
    )
    private val audioRow = SingleTextListModel(
        name = "Audio output",
        clickAction = SageAction.Noop,
        dataId = 9_003L,
    )
    private val aboutRow = SingleTextListModel(
        name = "Licenses",
        clickAction = SageAction.Noop,
        dataId = 9_004L,
    )
    private val developerRow = SingleTextListModel(
        name = "Fake API",
        clickAction = SageAction.Noop,
        dataId = 9_005L,
    )

    private val fullContribution = SageSettingsContribution(
        appearanceRows = listOf(appearanceRow),
        sections = listOf(
            SageSettingsSection("Simulation", listOf(simulationRow)),
            SageSettingsSection("Audio", listOf(audioRow)),
        ),
        aboutRows = listOf(aboutRow),
        developerRows = listOf(developerRow),
        componentLibrary = true,
    )

    private fun state(
        contribution: SageSettingsContribution = fullContribution,
        appInfo: AppInfo? = info,
        themeMode: ThemeMode = ThemeMode.DEFAULT,
        listItemOverlay: Boolean? = null,
        developerVisible: Boolean? = false,
        buildDateTaps: Int = 0,
        expandedDropdownId: String? = null,
        telemetryCaptionId: SageStringId? = null,
        telemetryEnabled: Boolean? = null,
    ) = SageSettingsState(
        appState = Unit,
        contributionOf = { _, _ -> contribution },
        themeMode = themeMode,
        listItemOverlay = listItemOverlay,
        developerVisible = developerVisible,
        buildDateTaps = buildDateTaps,
        expandedDropdownId = expandedDropdownId,
        appInfo = appInfo,
        telemetryCaptionId = telemetryCaptionId,
        telemetryEnabled = telemetryEnabled,
    )

    @Test
    fun `title is Settings with back and the column type is One`() {
        val state = state()

        assertEquals(ColumnType.One, state.columnType)
        val title = state.title(strings)
        assertEquals("Settings", title.title)
        assertTrue(title.shouldShowBack)
    }

    @Test
    fun `sections appear in the fixed order with SAGE rows before app rows`() {
        val items = state(developerVisible = false).toListItems(strings)

        assertEquals("Appearance", assertIs<SectionHeaderListModel>(items[0]).title)
        assertIs<DropdownSettingListModel>(items[1])
        assertEquals(appearanceRow, items[2])
        assertEquals("Simulation", assertIs<SectionHeaderListModel>(items[3]).title)
        assertEquals(simulationRow, items[4])
        assertEquals("Audio", assertIs<SectionHeaderListModel>(items[5]).title)
        assertEquals(audioRow, items[6])
        assertEquals("About", assertIs<SectionHeaderListModel>(items[7]).title)
        val aboutRows = items.drop(8).filterIsInstance<LabelValueListModel>()
        assertEquals(listOf("Version", "Build date"), aboutRows.map { it.label })
        assertEquals(aboutRow, items.last())
        assertEquals(11, items.size)
        assertFalse(items.any { it is SectionHeaderListModel && it.title == "Developer" })
        assertFalse(developerRow in items)
    }

    @Test
    fun `Developer is hidden when false or null even with developer rows and component library`() {
        listOf(false, null).forEach { visible ->
            val items = state(developerVisible = visible).toListItems(strings)

            assertFalse(items.any { it is SectionHeaderListModel && it.title == "Developer" }, "visible=$visible")
            assertFalse(developerRow in items, "visible=$visible")
            assertFalse(items.any { it is NameCaptionListModel }, "visible=$visible")
        }
    }

    @Test
    fun `Developer visible lists SAGE overlay then component library then app rows`() {
        val withoutGallery = state(
            contribution = fullContribution.copy(componentLibrary = false),
            developerVisible = true,
            listItemOverlay = false,
        ).toListItems(strings)
        val devIndex = withoutGallery.indexOfFirst { it is SectionHeaderListModel && it.title == "Developer" }
        assertTrue(devIndex > 0)
        assertEquals("Developer", assertIs<SectionHeaderListModel>(withoutGallery[devIndex]).title)
        val overlay = assertIs<NameCaptionCheckboxListModel>(withoutGallery[devIndex + 1])
        assertEquals("sage.settings.debug.list_item_overlay", overlay.settingId)
        assertEquals("List item debug overlay", overlay.name)
        assertEquals("Tint and label each list row type", overlay.caption)
        assertEquals(false, overlay.checked)
        assertEquals(SageSettingsAction.ListItemOverlayToggled, overlay.clickAction)
        assertEquals(developerRow, withoutGallery[devIndex + 2])
        assertFalse(withoutGallery.any { it is NameCaptionListModel })

        val withGallery = state(developerVisible = true, listItemOverlay = true).toListItems(strings)
        val gallery = assertIs<NameCaptionListModel>(withGallery[devIndex + 2])
        assertEquals("sage.settings.component_library".hashCode().toLong(), gallery.dataId)
        assertEquals("Component library", gallery.name)
        assertEquals("Every shared row, grid cell and state", gallery.caption)
        assertEquals(SageSettingsAction.ComponentLibraryClicked, gallery.clickAction)
        assertEquals(developerRow, withGallery[devIndex + 3])
    }

    @Test
    fun `overlay checkbox checked follows the state including loading null`() {
        listOf(null, false, true).forEach { checked ->
            val items = state(developerVisible = true, listItemOverlay = checked).toListItems(strings)
            val overlay = items.filterIsInstance<NameCaptionCheckboxListModel>().single()

            assertEquals(checked, overlay.checked, "checked=$checked")
        }
    }

    @Test
    fun `Theme dropdown has explicit System Light Dark options and selected position`() {
        val expectedModes = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
        val expectedLabels = listOf("System", "Light", "Dark")
        val expectedPositions = mapOf(
            ThemeMode.SYSTEM to 0,
            ThemeMode.LIGHT to 1,
            ThemeMode.DARK to 2,
        )

        ThemeMode.entries.forEach { mode ->
            val dropdown = state(themeMode = mode).toListItems(strings)
                .filterIsInstance<DropdownSettingListModel>()
                .single()

            assertEquals("sage.settings.theme", dropdown.settingId)
            assertEquals("Theme", dropdown.name)
            assertEquals(expectedLabels, dropdown.options.map { it.first })
            assertEquals(expectedPositions.getValue(mode), dropdown.selectedPosition)
            val optionRows = dropdown.options.map { it.second as SingleTextListModel }
            assertEquals(expectedModes.map { SageSettingsAction.ThemeSelected(it) }, optionRows.map { it.clickAction })
            assertEquals(
                expectedModes.indices.map { it == expectedPositions.getValue(mode) },
                optionRows.map { it.active },
            )
            assertEquals(
                SageSettingsAction.DropdownExpandClicked("sage.settings.theme"),
                dropdown.onExpandClicked,
            )
        }
    }

    @Test
    fun `Theme dropdown expands only when its shared id is open`() {
        assertFalse(
            state().toListItems(strings).filterIsInstance<DropdownSettingListModel>().single().expanded,
        )
        assertFalse(
            state(expandedDropdownId = "app.other").toListItems(strings)
                .filterIsInstance<DropdownSettingListModel>().single().expanded,
        )
        assertTrue(
            state(expandedDropdownId = "sage.settings.theme").toListItems(strings)
                .filterIsInstance<DropdownSettingListModel>().single().expanded,
        )
    }

    @Test
    fun `About shows formatted Build date and makes Version a noop`() {
        val aboutRows = state().toListItems(strings)
            .filterIsInstance<LabelValueListModel>()

        val version = aboutRows.single { it.label == "Version" }
        val buildDate = aboutRows.single { it.label == "Build date" }
        assertEquals(info.versionName, version.value)
        assertEquals(SageAction.Noop, version.clickAction)
        assertEquals(formatBuildDate(info.buildTimeMs, TimeZone.currentSystemDefault()), buildDate.value)
        assertEquals(SageSettingsAction.BuildDateClicked, buildDate.clickAction)
    }

    @Test
    fun `About omits Build date without a build time and moves the unlock to Version`() {
        val aboutRows = state(appInfo = info.copy(buildTimeMs = null)).toListItems(strings)
            .filterIsInstance<LabelValueListModel>()

        assertEquals(listOf("Version"), aboutRows.map { it.label })
        assertEquals(info.versionName, aboutRows.single().value)
        assertEquals(SageSettingsAction.BuildDateClicked, aboutRows.single().clickAction)
    }

    @Test
    fun `About adds no standard rows without app info but keeps app about rows`() {
        val items = state(appInfo = null).toListItems(strings)
        val aboutIndex = items.indexOfFirst { it is SectionHeaderListModel && it.title == "About" }

        assertTrue(aboutIndex > 0)
        assertEquals(aboutRow, items[aboutIndex + 1])
        assertFalse(items.any { it is LabelValueListModel })
    }

    @Test
    fun `toActual succeeds without duplicate ids for a typical and an empty-app state`() {
        val typical = state(developerVisible = true, listItemOverlay = false)
        val actual = typical.toActual(strings)

        assertFalse(actual.listItems.any { it is ErrorStateListModel })
        assertEquals(typical.toListItems(strings), actual.listItems)

        val noAppRows = SageSettingsState(
            appState = Unit,
            contributionOf = { _, _ -> SageSettingsContribution() },
            developerVisible = true,
            appInfo = info,
        )
        val minimalActual = noAppRows.toActual(strings)
        assertFalse(minimalActual.listItems.any { it is ErrorStateListModel })
        assertEquals(
            listOf("Appearance", "About", "Developer"),
            minimalActual.listItems.filterIsInstance<SectionHeaderListModel>().map { it.title },
        )
    }

    @Test
    fun `context expandAction produces the shared dropdown action`() {
        val context = SageSettingsContext(
            stringProvider = strings,
            expandedDropdownId = "app.dropdown",
            isDeveloperVisible = true,
        )

        assertEquals(
            SageSettingsAction.DropdownExpandClicked("app.dropdown"),
            context.expandAction("app.dropdown"),
        )
    }

    @Test
    fun `Privacy lists the telemetry row checked unchecked and loading`() {
        listOf(true, false, null).forEach { enabled ->
            val items = state(
                telemetryCaptionId = TelemetryCaptionId,
                telemetryEnabled = enabled,
            ).toListItems(strings)

            val privacyIndex = items.indexOfFirst { it is SectionHeaderListModel && it.title == "Privacy" }
            assertTrue(privacyIndex > 0, "enabled=$enabled")
            val row = assertIs<NameCaptionCheckboxListModel>(items[privacyIndex + 1])
            assertEquals("sage.settings.telemetry", row.settingId)
            assertEquals("Share usage and crash data", row.name)
            assertEquals("Screens and crashes; never names you look up", row.caption)
            assertEquals(enabled, row.checked)
            assertEquals(SageSettingsAction.TelemetryToggled, row.clickAction)
            assertEquals(
                1,
                items.count { it is NameCaptionCheckboxListModel && it.settingId == "sage.settings.telemetry" },
            )
        }
    }

    @Test
    fun `Privacy sits after app sections and before About`() {
        val withoutAppSections = state(
            contribution = SageSettingsContribution(),
            telemetryCaptionId = TelemetryCaptionId,
            telemetryEnabled = true,
        ).toListItems(strings)
        assertEquals(
            listOf("Appearance", "Privacy", "About"),
            withoutAppSections.filterIsInstance<SectionHeaderListModel>().map { it.title },
        )

        val withAppSections = state(
            telemetryCaptionId = TelemetryCaptionId,
            telemetryEnabled = false,
        ).toListItems(strings)
        assertEquals(
            listOf("Appearance", "Simulation", "Audio", "Privacy", "About"),
            withAppSections.filterIsInstance<SectionHeaderListModel>().map { it.title },
        )
        val privacyIndex = withAppSections.indexOfFirst { it is SectionHeaderListModel && it.title == "Privacy" }
        assertEquals(audioRow, withAppSections[privacyIndex - 1])
        assertIs<NameCaptionCheckboxListModel>(withAppSections[privacyIndex + 1])
        assertIs<SectionHeaderListModel>(withAppSections[privacyIndex + 2])
    }

    @Test
    fun `Privacy section and row are absent without the opt-in caption`() {
        listOf(null, true).forEach { enabled ->
            val items = state(telemetryCaptionId = null, telemetryEnabled = enabled).toListItems(strings)

            assertFalse(
                items.any { it is SectionHeaderListModel && it.title == "Privacy" },
                "enabled=$enabled",
            )
            assertFalse(
                items.any { it is NameCaptionCheckboxListModel && it.settingId == "sage.settings.telemetry" },
                "enabled=$enabled",
            )
        }
    }

    @Test
    fun `two screen instances render telemetry rows without data id collisions`() {
        val first = state(
            telemetryCaptionId = TelemetryCaptionId,
            telemetryEnabled = true,
            developerVisible = true,
        )
        val second = state(
            contribution = SageSettingsContribution(),
            telemetryCaptionId = TelemetryCaptionId,
            telemetryEnabled = false,
        )

        val firstActual = first.toActual(strings)
        val secondActual = second.toActual(strings)

        assertFalse(firstActual.listItems.any { it is ErrorStateListModel })
        assertFalse(secondActual.listItems.any { it is ErrorStateListModel })
        val firstRow = firstActual.listItems.filterIsInstance<NameCaptionCheckboxListModel>()
            .single { it.settingId == "sage.settings.telemetry" }
        val secondRow = secondActual.listItems.filterIsInstance<NameCaptionCheckboxListModel>()
            .single { it.settingId == "sage.settings.telemetry" }
        assertEquals(firstRow.dataId, secondRow.dataId)
        assertEquals(firstRow.dataId, "sage.settings.telemetry".hashCode().toLong())
    }
}
