package net.sigmabeta.sage.ui.tabshell

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.SageTopBar
import net.sigmabeta.sage.ui.composables.TopBarLeading
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import net.sigmabeta.sage.ui.navscaffold.SageNavScaffold
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.navscaffold.TopBarCollapse

internal const val SHELL_TOP_BAR_TAG = "sage-tab-shell-top-bar"

/**
 * What [SageTabShell] draws around its screens, without the navigation: [SageNavScaffold] with the
 * shell's top bar. [SageTabShell] draws itself with this, so a preview or screenshot that calls it
 * with fixed values shows the real chrome. It keeps no state but [topBarScroll]'s default and needs
 * no navigator or view model.
 *
 * - [title] is the title the screen reports, or null when it reports none; the bar then shows
 *   [fallbackTitle] (in the shell, the selected tab's label).
 * - The leading control is Back when [title] asks for it or, without a title, when [canPop] is true;
 *   otherwise Menu when [topBar] has a menu action, else nothing.
 * - [onBack] and [onMenu] run when those controls are tapped. [ShellTopBarOptions.onMenu] only
 *   decides whether Menu shows, because running it takes a navigator.
 * - [contentKeepsClear] is [SageNavScaffold]'s: the shell lays out each of its screens itself.
 *
 * [LocalShellNavigator] is not provided here: when [topBar]'s `actions` or `titleContent` read it,
 * the caller provides one.
 */
@Composable
@Suppress("LongParameterList")
fun SageTabShellChrome(
    navItems: List<ShellNavItem>,
    selectedKey: String?,
    widthClass: WidthClass,
    topBar: ShellTopBarOptions,
    title: TitleBarModel?,
    modifier: Modifier = Modifier,
    fallbackTitle: String = "",
    canPop: Boolean = false,
    chrome: ShellChrome = ShellChrome.Default,
    topBarScroll: TopBarScroll = rememberTopBarScroll(),
    topBarCollapse: TopBarCollapse = TopBarCollapse.Always,
    snackbarHostState: SnackbarHostState? = null,
    bottomOverlay: (@Composable () -> Unit)? = null,
    onSelect: (String) -> Unit = {},
    onBack: () -> Unit = {},
    onMenu: () -> Unit = {},
    contentKeepsClear: Boolean = true,
    content: @Composable () -> Unit,
) {
    SageNavScaffold(
        navItems = navItems,
        selectedKey = selectedKey,
        onSelect = onSelect,
        widthClass = widthClass,
        chrome = chrome,
        topBarScroll = topBarScroll,
        topBar = {
            ShellTopBarContent(
                options = topBar,
                title = title,
                fallbackTitle = fallbackTitle,
                leading = topBar.leadingFor(title, canPop, onBack, onMenu),
                scroll = topBarScroll,
            )
        },
        modifier = modifier,
        topBarCollapse = topBarCollapse,
        snackbarHostState = snackbarHostState,
        bottomOverlay = bottomOverlay,
        contentKeepsClear = contentKeepsClear,
        content = content,
    )
}

private fun ShellTopBarOptions.leadingFor(
    title: TitleBarModel?,
    canPop: Boolean,
    onBack: () -> Unit,
    onMenu: () -> Unit,
): TopBarLeading = when (topBarLeadingFor(reported = title, canPop = canPop, hasMenu = this.onMenu != null)) {
    ShellTopBarLeadingChoice.Back -> TopBarLeading.Back(description = backDescription, onClick = onBack)
    ShellTopBarLeadingChoice.Menu -> TopBarLeading.Menu(description = menuDescription, onClick = onMenu)
    ShellTopBarLeadingChoice.None -> TopBarLeading.None
}

/** Draws the shell's [SageTopBar] from the app's [ShellTopBarOptions] and the screen's [title]. */
@Composable
private fun ShellTopBarContent(
    options: ShellTopBarOptions,
    title: TitleBarModel?,
    fallbackTitle: String,
    leading: TopBarLeading,
    scroll: TopBarScroll,
) {
    val titleContent = options.titleContent
    if (titleContent != null) {
        SageTopBar(
            titleContent = { titleContent(title) },
            scroll = scroll,
            leading = leading,
            centered = options.centered,
            colors = options.colors,
            actions = options.actions,
            modifier = Modifier.testTag(SHELL_TOP_BAR_TAG),
        )
    } else {
        SageTopBar(
            title = shellTopBarTitle(title, fallbackTitle),
            scroll = scroll,
            leading = leading,
            centered = options.centered,
            colors = options.colors,
            actions = options.actions,
            modifier = Modifier.testTag(SHELL_TOP_BAR_TAG),
        )
    }
}
