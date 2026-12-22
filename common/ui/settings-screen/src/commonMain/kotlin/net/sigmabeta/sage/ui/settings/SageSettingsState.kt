package net.sigmabeta.sage.ui.settings

import kotlinx.datetime.TimeZone
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.components.DropdownSettingListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.settings.ThemeMode
import net.sigmabeta.sage.time.formatBuildDate
import net.sigmabeta.sage.ui.SageSettingsStringId
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * The shared settings screen as a single-column [ListState].
 *
 * SAGE always emits Appearance (Theme first), the app's sections in order, Privacy (only when
 * [telemetryCaptionId] is non-null), and About (Version and Build date first), then Developer only
 * when [developerVisible] is true. The app's rows come from [contributionOf], rebuilt on each
 * render with the current [SageSettingsContext].
 *
 * [telemetryEnabled] is the Telemetry consent row's checked state; null means the stored value has
 * not loaded yet and the row shows a progress indicator.
 *
 * Apps must not reuse the `sage.settings.` setting-id prefix, and app rows and section titles must
 * not repeat any of SAGE's visible titles or labels (`Appearance`, `Privacy`, `Share usage and
 * crash data`, `About`, `Developer`, `Version`, `Build date`): SAGE's section headers and
 * Version/Build date [LabelValueListModel] rows hash their visible (localized) text, so a duplicate
 * `dataId` makes [toActual] render its standard error row instead of the list. Put rows into SAGE's
 * sections through the contribution slots, and provide your own `dataId`s for app rows.
 *
 * [contributionOf] is compared by reference (the state is a data class): keep one instance in a
 * property and pass it every time so `copy` preserves it.
 */
data class SageSettingsState<A>(
    val appState: A,
    val contributionOf: (SageSettingsContext, A) -> SageSettingsContribution,
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val listItemOverlay: Boolean? = null,
    val developerVisible: Boolean? = null,
    val buildDateTaps: Int = 0,
    val expandedDropdownId: String? = null,
    val appInfo: AppInfo? = null,
    val telemetryCaptionId: SageStringId? = null,
    val telemetryEnabled: Boolean? = null,
) : ListState() {
    override val columnType = ColumnType.One

    override fun title(stringProvider: StringProvider): TitleBarModel = TitleBarModel(
        title = stringProvider.getString(SageSettingsStringId.SETTINGS_TITLE),
        shouldShowBack = true,
    )

    override fun toListItems(stringProvider: StringProvider): List<ListModel> {
        val contribution = contributionOf(
            SageSettingsContext(
                stringProvider = stringProvider,
                expandedDropdownId = expandedDropdownId,
                isDeveloperVisible = developerVisible == true,
            ),
            appState,
        )
        return buildList {
            addAll(appearanceItems(stringProvider, contribution.appearanceRows))
            contribution.sections.forEach { section ->
                add(SectionHeaderListModel(section.title))
                addAll(section.rows)
            }
            telemetryCaptionId?.let { addAll(privacyItems(stringProvider, it)) }
            addAll(aboutItems(stringProvider, contribution.aboutRows))
            if (developerVisible == true) {
                addAll(developerItems(stringProvider, contribution))
            }
        }
    }

    private fun appearanceItems(
        stringProvider: StringProvider,
        appRows: List<ListModel>,
    ): List<ListModel> = buildList {
        add(SectionHeaderListModel(stringProvider.getString(SageSettingsStringId.SECTION_APPEARANCE)))
        add(themeDropdown(stringProvider))
        addAll(appRows)
    }

    private fun themeDropdown(stringProvider: StringProvider): DropdownSettingListModel =
        DropdownSettingListModel.ofEntries(
            settingId = THEME_SETTING_ID,
            name = stringProvider.getString(SageSettingsStringId.LABEL_THEME),
            entries = THEME_OPTIONS,
            selected = themeMode,
            label = { mode -> stringProvider.getString(mode.labelId()) },
            onSelected = { mode -> SageSettingsAction.ThemeSelected(mode) },
            expanded = expandedDropdownId == THEME_SETTING_ID,
            onExpandClicked = SageSettingsAction.DropdownExpandClicked(THEME_SETTING_ID),
        )

    private fun privacyItems(
        stringProvider: StringProvider,
        captionId: SageStringId,
    ): List<ListModel> = listOf(
        SectionHeaderListModel(stringProvider.getString(SageSettingsStringId.SECTION_PRIVACY)),
        NameCaptionCheckboxListModel(
            settingId = TELEMETRY_SETTING_ID,
            name = stringProvider.getString(SageSettingsStringId.LABEL_SHARE_TELEMETRY),
            caption = stringProvider.getString(captionId),
            checked = telemetryEnabled,
            clickAction = SageSettingsAction.TelemetryToggled,
        ),
    )

    private fun aboutItems(
        stringProvider: StringProvider,
        appRows: List<ListModel>,
    ): List<ListModel> = buildList {
        add(SectionHeaderListModel(stringProvider.getString(SageSettingsStringId.SECTION_ABOUT)))
        appInfo?.let { info -> addAll(standardAboutRows(stringProvider, info)) }
        addAll(appRows)
    }

    private fun standardAboutRows(
        stringProvider: StringProvider,
        info: AppInfo,
    ): List<ListModel> {
        val versionLabel = stringProvider.getString(SageSettingsStringId.LABEL_VERSION)
        val buildDate = formatBuildDate(info.buildTimeMs, TimeZone.currentSystemDefault())
        if (buildDate == null) {
            return listOf(
                LabelValueListModel(
                    label = versionLabel,
                    value = info.versionName,
                    clickAction = SageSettingsAction.BuildDateClicked,
                ),
            )
        }
        val buildDateLabel = stringProvider.getString(SageSettingsStringId.LABEL_BUILD_DATE)
        return listOf(
            LabelValueListModel(
                label = versionLabel,
                value = info.versionName,
                clickAction = SageAction.Noop,
            ),
            LabelValueListModel(
                label = buildDateLabel,
                value = buildDate,
                clickAction = SageSettingsAction.BuildDateClicked,
            ),
        )
    }

    private fun developerItems(
        stringProvider: StringProvider,
        contribution: SageSettingsContribution,
    ): List<ListModel> = buildList {
        add(SectionHeaderListModel(stringProvider.getString(SageSettingsStringId.SECTION_DEVELOPER)))
        add(
            NameCaptionCheckboxListModel(
                settingId = OVERLAY_SETTING_ID,
                name = stringProvider.getString(SageSettingsStringId.LABEL_LIST_ITEM_OVERLAY),
                caption = stringProvider.getString(SageSettingsStringId.CAPTION_LIST_ITEM_OVERLAY),
                checked = listItemOverlay,
                clickAction = SageSettingsAction.ListItemOverlayToggled,
            ),
        )
        if (contribution.componentLibrary) {
            add(
                NameCaptionListModel(
                    dataId = COMPONENT_LIBRARY_ID.hashCode().toLong(),
                    name = stringProvider.getString(SageSettingsStringId.LABEL_COMPONENT_LIBRARY),
                    caption = stringProvider.getString(SageSettingsStringId.CAPTION_COMPONENT_LIBRARY),
                    clickAction = SageSettingsAction.ComponentLibraryClicked,
                ),
            )
        }
        addAll(contribution.developerRows)
    }

    private fun ThemeMode.labelId(): SageSettingsStringId = when (this) {
        ThemeMode.SYSTEM -> SageSettingsStringId.THEME_SYSTEM
        ThemeMode.LIGHT -> SageSettingsStringId.THEME_LIGHT
        ThemeMode.DARK -> SageSettingsStringId.THEME_DARK
    }

    private companion object {
        const val THEME_SETTING_ID = "sage.settings.theme"
        const val TELEMETRY_SETTING_ID = "sage.settings.telemetry"
        const val OVERLAY_SETTING_ID = "sage.settings.debug.list_item_overlay"
        const val COMPONENT_LIBRARY_ID = "sage.settings.component_library"

        // Explicit order: System is the default and must come first, not the enum's declaration order.
        val THEME_OPTIONS = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
    }
}
