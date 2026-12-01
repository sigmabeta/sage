package net.sigmabeta.sage.perfbench.device

/**
 * Where a scroller is: the texts and content descriptions it shows with their offsets from its own
 * top-left corner, sorted. It is a position fingerprint, not a content check: two reads at the same
 * scroll offset are equal, and any offset change moves at least one entry.
 */
typealias Position = List<String>

private const val DIFF_ENTRIES = 6

/** One visible label and its bounds, in screen coordinates. */
data class Label(val text: String, val left: Int, val top: Int)

/**
 * Builds the [Position] of a scroller whose top-left is at ([originLeft], [originTop]).
 * Fails when [labels] is empty, since then no position could be checked.
 */
fun positionOf(originLeft: Int, originTop: Int, labels: List<Label>): Position {
    val entries = labels.map { "${it.text}@${it.left - originLeft},${it.top - originTop}" }.sorted()
    check(entries.isNotEmpty()) { "The scroller shows no text to locate it by" }
    return entries
}

/** The entries only [start] or only [now] has, for a failed position check's message. */
fun positionDiff(start: Position, now: Position, entries: Int = DIFF_ENTRIES): String =
    "only at start ${(start - now.toSet()).take(entries)}, only now ${(now - start.toSet()).take(entries)}"

/**
 * Fails unless [now] equals [start]: a pass that starts anywhere else measures a different
 * workload. [what] names the surface and [whenChecked] the moment, for the message.
 */
fun checkReturned(what: String, start: Position, now: Position, whenChecked: String) {
    check(now == start) { "$what did not return to where it started $whenChecked: ${positionDiff(start, now)}" }
}
