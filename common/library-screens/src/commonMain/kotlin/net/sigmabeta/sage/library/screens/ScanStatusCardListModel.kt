package net.sigmabeta.sage.library.screens

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel

/** Where the scan on the card is. It picks the card's icon and colors. */
enum class ScanCardStatus { SCANNING, COMPLETE, FAILED }

/** What the scan card says under its title. */
sealed interface ScanCardLine {
    /** What a running scan is reading. Before it has reached anything both are null, and the line is empty. */
    data class Reading(val folder: String?, val file: String?) : ScanCardLine

    /** What a finished scan counted, in the app's order. */
    data class Counts(val counts: ImmutableList<ScanCardCount>) : ScanCardLine

    /** Why a scan failed. */
    data class Message(val text: String) : ScanCardLine
}

/** One number of a finished scan, such as 12 "Books". */
data class ScanCardCount(val value: String, val label: String)

/**
 * A library scan as a card on Home: a [title] that is a whole phrase, a [line] under it, and a shelf of the [entries]
 * the scan changed, newest first.
 *
 * The [entries] stay when the scan ends, and keep their own taps. A finished scan with exactly one entry shows it with
 * its caption and a longer name.
 *
 * @property dismissAction Puts the card away. A tap on the card outside its entries sends it, and the card shows a
 *   cross. Null while the scan runs.
 * @property openAction Opens the scan from the same tap while there is no [dismissAction]. With neither, the card takes
 *   no tap of its own.
 * @property clickLabel What that tap does ("Open Scan status", "Dismiss"), for a screen reader.
 * @property scanId The scan the [entries] are of. Their ids start again with each scan, so this tells the shelf that it
 *   has other entries now.
 * @property dataId Fixed by default, as Home has one such card. A gallery that shows several gives each its own.
 */
data class ScanStatusCardListModel(
    val status: ScanCardStatus,
    val title: String,
    val line: ScanCardLine,
    val entries: ImmutableList<ScanEntryListModel> = persistentListOf(),
    val dismissAction: SageAction? = null,
    val openAction: SageAction? = null,
    val clickLabel: String? = null,
    val scanId: Long = 0L,
    override val dataId: Long = DATA_ID,
) : ListModel() {
    override val columns: Int = COLUMNS_ALL

    private companion object {
        const val DATA_ID = -90_001L
    }
}
