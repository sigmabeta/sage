package net.sigmabeta.sage.webshell

/**
 * The shell's side of the browser bridge, generic over the app's route type [R]. The bridge holds this
 * after [BrowserNavigation.onShellReady] and calls it when the browser changes the URL.
 */
interface ShellNavigation<R : Any> {
    /** Navigates the shell to [route]: switching tabs, rebuilding stacks, whatever the app needs. */
    fun navigateTo(route: R)

    /**
     * True while an externally driven route waits for the shell's inner navigator to register. The
     * bridge ignores route reports during that window so a stale pre-application route cannot push a
     * duplicate history entry. Shells without such a window keep the default.
     */
    val isExternalNavigationPending: Boolean get() = false
}

/**
 * The host's side of browser history, handed to a shell that wants its routes mirrored into the URL.
 * Hosts without a URL bar pass null.
 *
 * Contract:
 * - [onShellReady] fires once the shell's navigators exist. The host applies the current URL (deep
 *   link or reload) and canonicalises it; this is not user navigation.
 * - [onRouteChanged] reports the shell's resulting route. `push = true` is a forward navigation (a
 *   new history entry); `push = false` means an in-app pop already happened and the current entry is
 *   rewritten instead. Reports are ignored before ready, while applying a `popstate`, while the shell
 *   has an external navigation pending, and after disposal.
 * - [onBackRequested] asks whether the browser owns Back. True means an app entry exists behind the
 *   current one: the host has called `history.back()` and will apply the resulting `popstate`. False
 *   means the shell pops normally, also when the route last reported has no URL and so no entry to leave.
 * - [onShellDisposed] stops the host from driving a torn-down shell.
 */
interface BrowserNavigation<R : Any> {
    /**
     * How many of the app's entries are behind the current history entry: 0 for the first one, for an entry
     * another script wrote and on a host without history entries. It survives a reload.
     *
     * Read it in [ShellNavigation.navigateTo] for the entry the browser moved to: a lower depth than the last
     * one is Back and a higher one is Forward, also over several entries and between entries of one address.
     * In [onShellReady] it is the loaded entry's. Around [onRouteChanged] it is the current entry's before the
     * call and the written one's after it, so it grows only when that call added an entry.
     *
     * A wrapper passes on the value of the navigation it wraps.
     */
    val depth: Int get() = 0

    /**
     * The route of the entry behind the current one, or null when there is none or it is unknown: behind an
     * entry that an older version or another script wrote, and on a host that doesn't say. It is never a guess,
     * and it survives a reload. [depth] tells the first entry from an unknown one.
     *
     * A wrapper passes on the value of the navigation it wraps.
     */
    val behind: R? get() = null

    fun onShellReady(shell: ShellNavigation<R>)

    fun onRouteChanged(route: R, push: Boolean)

    fun onBackRequested(): Boolean

    fun onShellDisposed() {}
}
