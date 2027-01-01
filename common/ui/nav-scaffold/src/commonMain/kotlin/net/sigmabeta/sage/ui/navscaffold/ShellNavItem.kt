package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where a [ShellNavItem] appears in the navigation chrome. */
enum class ShellNavPlacement {
    /** Both the bottom bar and the rail. */
    Both,

    /** Only the rail; omitted from the bottom bar on compact windows. */
    RailOnly,
}

/** The longest navigation label drawn under its item's icon, in characters. */
internal const val NAV_LABEL_MAX_LENGTH = 10

/** One top-level destination in the shared navigation chrome. */
@Immutable
class ShellNavItem(
    val key: String,
    /**
     * The item's short navigation label: one word of at most 10 characters when it is drawn. A longer
     * or multi-word label throws when the item is drawn; a screen's own title may be longer.
     */
    val label: String,
    val icon: @Composable () -> Unit,
    val badge: (@Composable () -> Unit)? = null,
    val placement: ShellNavPlacement = ShellNavPlacement.Both,
)

/** Rejects a [ShellNavItem] whose label cannot be drawn as one short word. */
internal fun requireValidNavLabel(item: ShellNavItem) {
    val label = item.label
    require(
        label.isNotBlank() &&
            label.none { it.isWhitespace() } &&
            label.length <= NAV_LABEL_MAX_LENGTH,
    ) {
        "Navigation label '$label' for item '${item.key}' must be one word of at most " +
            "$NAV_LABEL_MAX_LENGTH characters"
    }
}

/** Which parts of the shell chrome are visible. */
@Immutable
data class ShellChrome(
    val showTopBar: Boolean = true,
    val showNavBar: Boolean = true,
    val showBottomOverlay: Boolean = true,
) {
    companion object {
        /** Everything visible. */
        val Default: ShellChrome = ShellChrome()
    }
}

/** Whether the top bar collapses with scrolling, or only on windows below a height. */
sealed interface TopBarCollapse {
    /** Attach the nested-scroll connection on every window. */
    data object Always : TopBarCollapse

    /** Attach the nested-scroll connection only when the window is shorter than [maxHeight]. */
    data class ShortWindowsOnly(val maxHeight: Dp = SHORT_WINDOW_MAX_HEIGHT_DP.dp) : TopBarCollapse
}

private const val SHORT_WINDOW_MAX_HEIGHT_DP = 480
