package net.sigmabeta.sage.ui.composables

import net.sigmabeta.sage.webshell.prefersReducedMotion as browserPrefersReducedMotion

actual fun prefersReducedMotion(): Boolean = browserPrefersReducedMotion()
