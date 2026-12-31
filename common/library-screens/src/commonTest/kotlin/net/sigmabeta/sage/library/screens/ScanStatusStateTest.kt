package net.sigmabeta.sage.library.screens

import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.EmptyStateListModel
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.LabelValueListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.library.scan.LibraryScanChange
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.scan.LibraryScanFailure
import net.sigmabeta.sage.library.scan.LibraryScanPhase
import net.sigmabeta.sage.library.scan.LibraryScanProgress
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageLibraryStringId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScanStatusStateTest {
    @Test
    fun `without a scan the screen shows the app's icon over the idle text`() {
        val rows = rows(LibraryScanProgress(), LibraryScanPresentation(idleIcon = Icon.MusicNote))

        val empty = rows.single() as EmptyStateListModel
        assertEquals(Icon.MusicNote, empty.icon)
        assertEquals(SageLibraryStringId.SCAN_STATUS_IDLE.toString(), empty.explanation)
    }

    @Test
    fun `progress lists the time and then the app's counts in their order`() {
        val rows = rows(progress(LibraryScanPhase.SCANNING))

        assertEquals(SageLibraryStringId.SCAN_STATUS_SECTION_PROGRESS.toString(), rows.headers().single())
        assertEquals(
            listOf(
                SageLibraryStringId.SCAN_STATUS_LABEL_ELAPSED.toString() to "7",
                BookStringId.BOOKS_FOUND.toString() to "3",
                BookStringId.PAGES_FOUND.toString() to "42",
            ),
            rows.labels(),
        )
    }

    @Test
    fun `the current file is a row of the progress section while scanning`() {
        val rows = rows(progress(LibraryScanPhase.SCANNING).copy(currentFile = "cooking.pdf"))

        assertEquals(SageLibraryStringId.SCAN_STATUS_LABEL_SCANNING.toString() to "cooking.pdf", rows.labels().last())
        assertTrue(rows.none { it is ImageNameCaptionListModel }, "a file is not a change")
    }

    @Test
    fun `the current file is hidden once the scan completes`() {
        val rows = rows(progress(LibraryScanPhase.COMPLETE).copy(currentFile = "stale.pdf"))

        assertTrue(rows.labels().none { it.second == "stale.pdf" })
    }

    @Test
    fun `a failure at a path names the path`() {
        val failed = progress(LibraryScanPhase.FAILED).copy(failure = LibraryScanFailure.AtPath("a/b.pdf"))

        assertEquals(
            SageLibraryStringId.SCAN_STATUS_LABEL_FAILED_AT.toString() to "a/b.pdf",
            rows(failed).labels().last(),
        )
    }

    @Test
    fun `an explained failure uses the app's words`() {
        val failure = LibraryScanFailure.Explained(BookStringId.PROBLEM_LABEL, BookStringId.PROBLEM_MESSAGE)

        assertEquals(
            BookStringId.PROBLEM_LABEL.toString() to BookStringId.PROBLEM_MESSAGE.toString(),
            rows(progress(LibraryScanPhase.FAILED).copy(failure = failure)).labels().last(),
        )
    }

    @Test
    fun `a failure without a reason adds no row`() {
        assertEquals(3, rows(progress(LibraryScanPhase.FAILED)).labels().size)
    }

    @Test
    fun `changes come newest first and open their entry`() {
        val rows = rows(progress(LibraryScanPhase.COMPLETE).copy(changes = threeChanges))
        val changes = rows.filterIsInstance<ImageNameCaptionListModel>()

        assertEquals(SageLibraryStringId.SCAN_STATUS_SECTION_CHANGES.toString(), rows.headers().last())
        assertEquals(listOf("Gone", "Newer", "New"), changes.map { it.name })
        assertEquals(
            listOf(
                SageLibraryStringId.SCAN_CHANGE_REMOVED,
                SageLibraryStringId.SCAN_CHANGE_UPDATED,
                SageLibraryStringId.SCAN_CHANGE_ADDED,
            ).map { it.toString() },
            changes.map { it.caption },
        )
        assertEquals(
            listOf(SageAction.Noop, ScanStatusAction.EntryClicked(2L), ScanStatusAction.EntryClicked(1L)),
            changes.map { it.clickAction },
        )
        assertEquals("cover", changes.last().sourceInfo.info)
    }

    @Test
    fun `a change keeps its row id when a later one arrives`() {
        val before = rows(progress(LibraryScanPhase.SCANNING).copy(changes = persistentListOf(threeChanges[0])))
        val after = rows(progress(LibraryScanPhase.SCANNING).copy(changes = threeChanges))

        assertEquals(before.changeIds().single(), after.changeIds().last())
        assertEquals(3, after.changeIds().distinct().size)
    }

    @Test
    fun `an app can caption and picture its changes`() {
        val presentation = LibraryScanPresentation(
            entryIcon = Icon.Album,
            captionOf = { change, strings ->
                "${strings.getString(change.kind.stringId())}, ${change.itemCount} pages"
            },
        )
        val row = rows(progress(LibraryScanPhase.SCANNING).copy(changes = threeChanges), presentation)
            .filterIsInstance<ImageNameCaptionListModel>()
            .last()

        assertEquals("${SageLibraryStringId.SCAN_CHANGE_ADDED}, 5 pages", row.caption)
        assertEquals(Icon.Album, row.imagePlaceholder)
    }

    @Test
    fun `changes are round unless the app shows its entries as pages`() {
        val scanning = progress(LibraryScanPhase.SCANNING).copy(changes = threeChanges)

        assertEquals(List(3) { RowImageShape.CIRCLE }, rows(scanning).changeShapes())
        assertEquals(
            List(3) { RowImageShape.PAGE },
            rows(scanning, LibraryScanPresentation(entryImageShape = RowImageShape.PAGE)).changeShapes(),
        )
    }

    private val threeChanges = persistentListOf(
        LibraryScanChange(LibraryScanChangeKind.ADDED, "New", entryId = 1L, itemCount = 5, imageUrl = "cover"),
        LibraryScanChange(LibraryScanChangeKind.UPDATED, "Newer", entryId = 2L),
        LibraryScanChange(LibraryScanChangeKind.REMOVED, "Gone"),
    )

    private fun progress(phase: LibraryScanPhase) =
        LibraryScanProgress(phase = phase, elapsedSeconds = 7, counts = bookCounts(books = 3, pages = 42))

    private fun rows(
        progress: LibraryScanProgress,
        presentation: LibraryScanPresentation = LibraryScanPresentation(),
    ): List<ListModel> = ScanStatusState(progress, presentation).toListItems(FakeStringProvider.ids())

    private fun List<ListModel>.headers() = filterIsInstance<SectionHeaderListModel>().map { it.title }

    private fun List<ListModel>.labels() = filterIsInstance<LabelValueListModel>().map { it.label to it.value }

    private fun List<ListModel>.changeShapes() = filterIsInstance<ImageNameCaptionListModel>().map { it.imageShape }

    private fun List<ListModel>.changeIds() = filterIsInstance<ImageNameCaptionListModel>().map { it.dataId }
}
