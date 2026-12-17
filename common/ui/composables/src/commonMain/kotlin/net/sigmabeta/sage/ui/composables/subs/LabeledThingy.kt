package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import net.sigmabeta.sage.ui.composables.LABELED_ROW_SPACING
import net.sigmabeta.sage.ui.composables.ROW_TEXT_VERTICAL_PADDING
import net.sigmabeta.sage.ui.composables.utils.FocusAreaShape
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding

@Composable
@Suppress("LongParameterList")
fun LabeledThingy(
    label: String,
    thingy: @Composable RowScope.() -> Unit,
    onClick: () -> Unit,
    onClickLabel: String?,
    accyStateDescription: String? = null,
    selected: Boolean? = null,
    modifier: Modifier,
    padding: PaddingValues,
    labelColor: State<Color>? = null,
    labelFontWeight: FontWeight? = null,
) {
    LabeledThingyLine(
        label = label,
        thingy = thingy,
        modifier = modifier
            .outerFocusPadding(padding)
            .fillMaxWidth()
            .clip(FocusAreaShape)
            .clickable(
                onClick = onClick,
                onClickLabel = onClickLabel,
            )
            .padding(padding.innerFocusPadding())
            .semantics {
                accyStateDescription?.let { stateDescription = it }
                selected?.let { value -> this.selected = value }
            },
        labelColor = labelColor,
        labelFontWeight = labelFontWeight,
    )
}

/**
 * The non-clickable sibling of [LabeledThingy]: the same label style, spacing and horizontal
 * padding handling ([outerFocusPadding] / [innerFocusPadding]), but without the row-wide click
 * action. Use it for rows whose own controls (a slider, step buttons) take input.
 */
@Composable
internal fun LabeledThingyRow(
    label: String,
    thingy: @Composable RowScope.() -> Unit,
    modifier: Modifier,
    padding: PaddingValues,
) {
    LabeledThingyLine(
        label = label,
        thingy = thingy,
        modifier = modifier.labeledRowPadding(padding),
    )
}

/** The shared outer/inner horizontal padding chain for a non-clickable labelled row. */
@Composable
internal fun Modifier.labeledRowPadding(padding: PaddingValues): Modifier = this
    .outerFocusPadding(padding)
    .fillMaxWidth()
    .padding(padding.innerFocusPadding())

/** A label line without padding chrome: callers apply their own row padding around it. */
@Composable
internal fun LabeledThingyLine(
    label: String,
    thingy: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    labelColor: State<Color>? = null,
    labelFontWeight: FontWeight? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        if (labelColor != null) {
            TintedText(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = labelColor,
                fontWeight = labelFontWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(vertical = ROW_TEXT_VERTICAL_PADDING)
                    .weight(1.0f)
            )
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = labelFontWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(vertical = ROW_TEXT_VERTICAL_PADDING)
                    .weight(1.0f)
            )
        }

        Spacer(modifier = Modifier.width(LABELED_ROW_SPACING))

        thingy()
    }
}
