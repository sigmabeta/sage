package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.NameCaptionValueListModel
import net.sigmabeta.sage.ui.composables.subs.TintedText
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding

@Composable
fun NameCaptionValueListItem(
    model: NameCaptionValueListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val textColor = rowTextColor(model.active)
    val valueColor = rowValueColor(model.active)

    NameCaptionValueLayout(
        name = { RowNameText(model.name, textColor, model.active, Modifier.nameBaseline()) },
        caption = { RowCaptionText(model.caption, textColor, Modifier.captionBaseline()) },
        contentPadding = padding.innerFocusPadding(),
        modifier = modifier.nameRowFrame(
            listItemName = "NameCaptionValueListItem",
            clickAction = model.clickAction,
            actionSink = actionSink,
            selected = model.active,
            padding = padding,
        ),
    ) { _, maxValueWidth ->
        TintedText(
            text = model.value,
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelLarge,
            color = valueColor,
            fontWeight = rowFontWeight(model.active),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = maxValueWidth),
        )
    }
}
