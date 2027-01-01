package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.vector

/** The bar's leading affordance. Descriptions are parameters: they are the app's text, not SAGE's. */
sealed interface TopBarLeading {
    /** A menu button. [icon] defaults to SAGE's menu glyph. */
    class Menu(
        val description: String,
        val onClick: () -> Unit,
        val icon: ImageVector? = null,
    ) : TopBarLeading

    /** A back button. [icon] defaults to SAGE's back arrow. */
    class Back(
        val description: String,
        val onClick: () -> Unit,
        val icon: ImageVector? = null,
    ) : TopBarLeading

    /** Nothing at the start of the bar. */
    data object None : TopBarLeading
}

/** Bar colours; [Color.Unspecified] keeps the Material default for that slot. */
@Immutable
data class TopBarColors(
    val container: Color = Color.Unspecified,
    val scrolledContainer: Color = Color.Unspecified,
    val title: Color = Color.Unspecified,
)

/**
 * A top bar with a crossfading single-line title, a [leading] affordance and an [actions] slot,
 * collapsing as [scroll] is driven and shown or hidden by [visible].
 *
 * The title marquees when wider than the bar. With [centered] the title sits in the middle of the
 * bar. A title change crossfades in place: both titles keep the start edge, or the centre line when
 * [centered], while the two strings differ in width.
 *
 * It pads the status bar whether that is shown or hidden (see [steadyBarInsets]), so its height holds still.
 */
@Composable
fun SageTopBar(
    title: String,
    scroll: TopBarScroll,
    leading: TopBarLeading,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    centered: Boolean = false,
    colors: TopBarColors = TopBarColors(),
    actions: @Composable RowScope.() -> Unit = {},
) {
    SageTopBar(
        titleContent = { TopBarTitle(title, centered) },
        scroll = scroll,
        leading = leading,
        modifier = modifier,
        visible = visible,
        centered = centered,
        colors = colors,
        actions = actions,
    )
}

/** As the [String] overload, with the caller drawing the title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SageTopBar(
    titleContent: @Composable () -> Unit,
    scroll: TopBarScroll,
    leading: TopBarLeading,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    centered: Boolean = false,
    colors: TopBarColors = TopBarColors(),
    actions: @Composable RowScope.() -> Unit = {},
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        val barColors = TopAppBarDefaults.topAppBarColors(
            containerColor = colors.container,
            scrolledContainerColor = colors.scrolledContainer,
            titleContentColor = colors.title,
        )
        val navigationIcon: @Composable () -> Unit = { LeadingButton(leading) }
        val windowInsets = steadyBarInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
        if (centered) {
            CenterAlignedTopAppBar(
                title = titleContent,
                navigationIcon = navigationIcon,
                actions = actions,
                windowInsets = windowInsets,
                colors = barColors,
                scrollBehavior = scroll.behavior,
            )
        } else {
            TopAppBar(
                title = titleContent,
                navigationIcon = navigationIcon,
                actions = actions,
                windowInsets = windowInsets,
                colors = barColors,
                scrollBehavior = scroll.behavior,
            )
        }
    }
}

/**
 * The [title], crossfading in place. The bar places its title slot from the slot's measured width,
 * holding still its start edge, or its centre line when [centered]; the titles are aligned to that
 * same edge. The slot does not animate its width: it is as wide as the widest title still showing,
 * so neither title is cut off, and neither slides as an animated width would carry it.
 */
@Composable
private fun TopBarTitle(title: String, centered: Boolean) {
    AnimatedContent(
        targetState = title,
        transitionSpec = { fadeIn() togetherWith fadeOut() using null },
        contentAlignment = if (centered) Alignment.Center else Alignment.CenterStart,
        label = "SageTopBarTitle",
    ) { current ->
        Text(
            text = current,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.basicMarquee(),
        )
    }
}

@Composable
private fun LeadingButton(leading: TopBarLeading) {
    when (leading) {
        is TopBarLeading.Menu -> IconButton(onClick = leading.onClick) {
            Icon(imageVector = leading.icon ?: SageIcon.Menu.vector(), contentDescription = leading.description)
        }

        is TopBarLeading.Back -> IconButton(onClick = leading.onClick) {
            Icon(imageVector = leading.icon ?: SageIcon.Back.vector(), contentDescription = leading.description)
        }

        TopBarLeading.None -> Unit
    }
}
