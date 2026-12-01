package net.sigmabeta.sage.webshell

/**
 * Removes the launch splash element [id] if the page still has it. Safe to call more than once and
 * when the page has no splash. Returns whether anything was removed.
 */
fun removeSplash(id: String, lookup: (String) -> Removable?): Boolean {
    val splash = lookup(id) ?: return false
    splash.remove()
    return true
}
