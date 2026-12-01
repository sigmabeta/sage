package net.sigmabeta.sage.components

/**
 * The next expanded-dropdown id after the header of [tapped] is clicked, given the [current] one
 * (`null` when none is open). At most one dropdown is open: tapping the open one closes it, and
 * tapping any other closes the open one and opens it. Picking an option closes everything: set
 * the tracked id to `null`.
 */
fun toggleExpandedDropdown(current: String?, tapped: String): String? = if (current == tapped) null else tapped
