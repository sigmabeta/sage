package net.sigmabeta.sage.webshell

import kotlinx.browser.document

/** Removes the launch splash element from the page, if it is still there. Idempotent. */
fun removeSplashElement(id: String = "splash"): Boolean = removeSplash(id) { elementId ->
    document.getElementById(elementId)?.let { element -> Removable { element.remove() } }
}
