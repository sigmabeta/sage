package net.sigmabeta.sage.webshell

import kotlinx.browser.window

/** Whether the reader has asked the browser or the system for less motion. */
fun prefersReducedMotion(): Boolean = window.matchMedia("(prefers-reduced-motion: reduce)").matches
