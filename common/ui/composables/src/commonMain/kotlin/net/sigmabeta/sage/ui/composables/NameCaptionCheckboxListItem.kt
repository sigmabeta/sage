package net.sigmabeta.sage.ui.composables
import net.sigmabeta.sage.ui.SageComponentStringId

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding
import net.sigmabeta.sage.ui.composables.text
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.NameCaptionCheckboxListModel

/** A setting's caption may need a full sentence; the row grows by the second line. */
private const val CAPTION_MAX_LINES = 2

@Composable
fun NameCaptionCheckboxListItem(
    model: NameCaptionCheckboxListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val accyStateDescription = when (model.checked) {
        true -> SageComponentStringId.ACCY_ST_DESC_CHECKED.text()
        false -> SageComponentStringId.ACCY_ST_DESC_UNCHECKED.text()
        null -> SageComponentStringId.ACCY_ST_DESC_LOADING.text()
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .listItemDebugOverlay("NameCaptionCheckboxListItem")
            .outerFocusPadding(padding)
            .fillMaxWidth()
            .clip(FocusAreaShape)
            .clickable(
                onClick = { actionSink.sendAction(model.clickAction) },
                onClickLabel = SageComponentStringId.ACCY_OCL_CHECKBOX.text(),
            )
            .padding(padding.innerFocusPadding())
            // The whole row carries the checked/unchecked/loading state; the inner Checkbox clears
            // its own semantics so a screen reader announces this once, not twice.
            .semantics { stateDescription = accyStateDescription },
    ) {
        Column(
            modifier = Modifier.weight(1.0f)
        ) {
            Text(
                text = model.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .paddingFromBaseline(top = 24.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = model.caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = CAPTION_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .paddingFromBaseline(bottom = 12.dp)
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Crossfade(
            targetState = model.checked,
            label = "CheckboxState"
        ) { checked ->
            when {
                checked != null -> Checkbox(
                    checked = checked,
                    onCheckedChange = { actionSink.sendAction(model.clickAction) },
                    Modifier.clearAndSetSemantics { }
                )

                else -> CircularProgressIndicator(
                    modifier = Modifier
                        .padding(12.dp)
                        .size(24.dp)
                )
            }
        }
    }
}
