package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.ui.composables.TopBarColors

/**
 * App configuration for the top bar [SageTabShell] draws.
 *
 * The shell supplies the title, leading Back/Menu choice, visibility and scroll behaviour. Apps
 * supply the localized accessibility descriptions (including the menu button's, which is why
 * [menuDescription] is required even when a navigation has no menu at all), the menu action
 * ([onMenu], null for no menu) and optional presentational overrides.
 *
 * [onMenu] receives the shell's own navigator, so it can push onto the active tab:
 * `onMenu = { it.push(SettingsScreen) }`.
 *
 * It holds lambdas, so build it inside `remember` rather than inline on every recomposition.
 */
@Immutable
class ShellTopBarOptions(
    val menuDescription: String,
    val backDescription: String,
    val onMenu: ((ShellNavigator) -> Unit)?,
    val centered: Boolean = false,
    val colors: TopBarColors = TopBarColors(),
    val actions: @Composable RowScope.() -> Unit = {},
    val titleContent: (@Composable (TitleBarModel?) -> Unit)? = null,
) {
    companion object {
        /**
         * [ShellTopBarOptions] for a caller that holds its menu action as a `() -> Unit` value.
         *
         * An `invoke` rather than a second constructor: the constructor wins wherever it applies, so
         * a lambda literal stays unambiguous.
         */
        @Suppress("LongParameterList")
        operator fun invoke(
            menuDescription: String,
            backDescription: String,
            onMenu: () -> Unit,
            centered: Boolean = false,
            colors: TopBarColors = TopBarColors(),
            actions: @Composable RowScope.() -> Unit = {},
            titleContent: (@Composable (TitleBarModel?) -> Unit)? = null,
        ): ShellTopBarOptions = ShellTopBarOptions(
            menuDescription = menuDescription,
            backDescription = backDescription,
            onMenu = { _ -> onMenu() },
            centered = centered,
            colors = colors,
            actions = actions,
            titleContent = titleContent,
        )
    }
}

/** The leading affordance the shell's top bar shows. */
internal enum class ShellTopBarLeadingChoice { Back, Menu, None }

/**
 * The top bar's leading affordance: Back when the active screen reports it or the active tab can
 * pop, otherwise Menu when the app supplied one, otherwise nothing.
 *
 * A reported [TitleBarModel.shouldShowBack] wins at every screen, including a tab root: it defaults
 * to `true`, so a screen reporting a title at a root must pass `shouldShowBack = false` to get Menu
 * instead of Back.
 */
internal fun topBarLeadingFor(
    reported: TitleBarModel?,
    canPop: Boolean,
    hasMenu: Boolean,
): ShellTopBarLeadingChoice = when {
    reported?.shouldShowBack ?: canPop -> ShellTopBarLeadingChoice.Back
    hasMenu -> ShellTopBarLeadingChoice.Menu
    else -> ShellTopBarLeadingChoice.None
}

/** The top bar's text title: the active screen's reported title, else the current tab's label. */
internal fun shellTopBarTitle(reported: TitleBarModel?, tabLabel: String): String =
    reported?.title ?: tabLabel
