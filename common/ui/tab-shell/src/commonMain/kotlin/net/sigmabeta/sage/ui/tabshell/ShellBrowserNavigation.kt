package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.staticCompositionLocalOf
import net.sigmabeta.sage.webshell.BrowserNavigation

/**
 * The host's side of browser history, provided around [SageTabShell] by a host with a URL bar (the
 * web build, as a `BrowserHistoryBridge` over `WindowHistory`); null on hosts without one
 * (Android, desktop).
 *
 * The shell's route type for the bridge is [ShellTarget]: the active tab's key plus its top deep
 * screen when it is not the tab's root. The app supplies only the URL codec that maps a
 * [ShellTarget] to and from a URL. With a bridge provided:
 *
 * - the URL follows the shell's route: a forward navigation pushes a history entry, an in-app Back
 *   or return to the home tab rewrites the current entry;
 * - in a wide window a list and its items share one entry (see [ShellItemScreen]);
 * - browser Back/Forward move the shell through the bridge's `popstate` handling;
 * - the URL loaded at startup opens its tab and screen once the shell exists, and is rewritten in
 *   canonical form.
 *
 * Without a bridge the shell behaves exactly as it does without [LocalShellBrowserNavigation].
 */
val LocalShellBrowserNavigation = staticCompositionLocalOf<BrowserNavigation<ShellTarget>?> { null }
