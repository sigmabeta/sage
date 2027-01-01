package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.subs.TintedIcon
import net.sigmabeta.sage.ui.composables.utils.ImageSize
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameCaptionListModel
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.vector

@Composable
fun IconNameCaptionListItem(
    model: IconNameCaptionListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    IconNameCaptionListItem(
        model.name,
        model.caption,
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
fun IconNameCaptionListItem(
    name: String,
    caption: String,
    icon: Icon,
    clickAction: SageAction,
    active: Boolean,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val textColor = rowTextColor(active)

    NameRow(
        listItemName = "IconNameCaptionListItem",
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
                .size(ImageSize.THUMBNAIL.size)
                .padding(vertical = 8.dp)
                .padding(end = 8.dp)
                .align(Alignment.CenterVertically),
        )

        NameOverCaption(name, caption, textColor, active)
    }
}
