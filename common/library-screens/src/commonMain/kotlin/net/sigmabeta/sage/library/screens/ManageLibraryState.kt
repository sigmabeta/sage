package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.components.EmptyStateListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.library.LibraryLocationInfo
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.StringProvider

/** What the user can do on the Manage Library screen. */
sealed class ManageLibraryAction : SageAction() {
    data object AddFolderClicked : ManageLibraryAction()

    /** Removes the folder from the library; its files stay where they are. */
    data class FolderClicked(val identifier: String) : ManageLibraryAction()
}

/**
 * The Manage Library screen: "Add folder to library", then the library's [folders]. Tapping a folder removes it.
 *
 * @property emptyIcon Shown over the text of a library without folders.
 */
data class ManageLibraryState(
    val folders: List<LibraryLocationInfo> = emptyList(),
    val emptyIcon: Icon = Icon.Description,
) : ListState() {
    override val columnType: ColumnType = ColumnType.One

    override fun title(stringProvider: StringProvider) = TitleBarModel(
        title = stringProvider.getString(SageLibraryStringId.MANAGE_LIBRARY_TITLE),
        shouldShowBack = true,
    )

    override fun toListItems(stringProvider: StringProvider): List<ListModel> =
        listOf(addFolderCta(stringProvider)) + folderRows(stringProvider)

    private fun addFolderCta(stringProvider: StringProvider) = CtaListModel(
        icon = Icon.Plus,
        name = stringProvider.getString(SageLibraryStringId.MANAGE_LIBRARY_CTA_ADD_FOLDER),
        clickAction = ManageLibraryAction.AddFolderClicked,
    )

    private fun folderRows(stringProvider: StringProvider): List<ListModel> {
        if (folders.isEmpty()) {
            return listOf(
                EmptyStateListModel(
                    icon = emptyIcon,
                    explanation = stringProvider.getString(SageLibraryStringId.MANAGE_LIBRARY_EMPTY),
                    showCrossOut = false,
                ),
            )
        }
        // The file that keeps the list can be edited by hand, and then hold a folder twice. Removing it removes both.
        return folders.distinctBy { it.identifier }.map { folder ->
            NameCaptionListModel(
                dataId = folderRowId(folder.identifier),
                name = folder.displayName ?: folder.identifier,
                caption = folder.identifier,
                clickAction = ManageLibraryAction.FolderClicked(folder.identifier),
            )
        }
    }
}
