package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.subs.TintedIcon
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameListModel
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.vector

@Composable
fun IconNameListItem(
    model: IconNameListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    IconNameListItem(
        model.name,
        model.icon,
        model.clickAction,
        model.active,
        actionSink,
        modifier,
        padding,
    )
}

@Composable
@Suppress("LongParameterList")
fun IconNameListItem(
    name: String,
    icon: Icon,
    clickAction: SageAction,
    active: Boolean,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val textColor = rowTextColor(active)

    NameRow(
        listItemName = "IconNameListItem",
        clickAction = clickAction,
        actionSink = actionSink,
        selected = active,
        modifier = modifier,
        padding = padding,
    ) {
        TintedIcon(
            imageVector = icon.vector(),
            contentDescription = null,
            tint = textColor,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .padding(start = 4.dp)
                .padding(vertical = ACTION_ICON_VERTICAL_PADDING),
        )

        Spacer(modifier = Modifier.width(ACTION_ICON_LABEL_SPACING))

        TintedText(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
            fontWeight = rowFontWeight(active),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.CenterVertically)
                .padding(vertical = ROW_TEXT_VERTICAL_PADDING),
        )
    }
}
