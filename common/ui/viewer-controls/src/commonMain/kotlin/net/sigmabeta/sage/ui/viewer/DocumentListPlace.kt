package net.sigmabeta.sage.ui.viewer

/**
 * Where a reader is in an ordered list of documents, and which of them it still opens.
 *
 * It knows the list's entries only by their ids, which must be unique: a document can be in the list more
 * than once. A strip keyed by those ids moves by itself. Pass what it reports to [focusOn], and give it
 * the documents of the [openable] entries, as `ViewerDocumentList` does.
 *
 * @param K an entry's id.
 * @param entries the entries the app can open, in order. It leaves out the ones it knows it can't.
 * @property entryId the entry to start at, and then the last one the strip reported. It is kept while that
 *   entry can't be opened, and is the [focused] one again if it comes back.
 * @property skipped the entries left out because the reader skipped them.
 */
data class DocumentListPlace<K : Any>(
    private val entries: List<K>,
    val entryId: K,
    val skipped: Set<K> = emptySet(),
) {
    /** The entries to have in the strip, in order. */
    val openable: List<K> get() = entries.filter { it !in skipped }

    /** The entry the Focused page is in, or null while that one isn't [openable]. */
    val focused: K? get() = entryId.takeIf { it in openable }

    /** The strip's Focused page is in [entryId] now. An entry that isn't [openable] changes nothing. */
    fun focusOn(entryId: K): DocumentListPlace<K> = if (entryId in openable) copy(entryId = entryId) else this

    /**
     * Leaves [entryId] out from now on, also if it goes from the list and comes back. If it was the
     * [focused] one, the strip moves to another entry and says which.
     */
    fun skip(entryId: K): DocumentListPlace<K> = copy(skipped = skipped + entryId)

    /** The same place, now that the app can open [entries]. */
    fun withEntries(entries: List<K>): DocumentListPlace<K> = copy(entries = entries)
}
