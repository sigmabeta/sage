package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.NameCaptionListModel

@Composable
fun NameCaptionListItem(
    model: NameCaptionListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    NameRow(
        listItemName = "NameCaptionListItem",
        clickAction = model.clickAction,
        actionSink = actionSink,
        selected = model.active,
        modifier = modifier,
        padding = padding,
    ) {
        NameOverCaption(model.name, model.caption, rowTextColor(model.active), model.active)
    }
}
