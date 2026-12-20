package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import net.sigmabeta.sage.ui.composables.subs.ElevatedPill
import net.sigmabeta.sage.ui.composables.subs.Flasher
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.nextPercentageFloat
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding
import kotlin.random.Random

/**
 * The CTA row's loading placeholder: an icon-sized circle and one label pill, laid out like
 * [ActionItem] so the CTA keeps its height when the real row arrives.
 */
@Composable
@Suppress("MagicNumber")
fun LoadingCtaItem(
    seed: Long,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val randomizer = Random(seed)
    val randomDelay = randomizer.nextInt(200)
    val labelLineHeight = rememberMeasuredLineHeight(MaterialTheme.typography.titleMedium)
    Row(
        modifier = modifier
            .listItemDebugOverlay("LoadingCtaItem")
            .outerFocusPadding(padding)
            .fillMaxWidth()
            .wrapContentHeight()
            .padding(padding.innerFocusPadding())
    ) {
        ElevatedPill(
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .padding(vertical = ACTION_ICON_VERTICAL_PADDING)
                .size(ACTION_ICON_SIZE)
        ) {
            Flasher(startDelay = randomDelay)
        }

        Spacer(
            modifier = Modifier.width(ACTION_ICON_LABEL_SPACING)
        )

        Box(
            modifier = Modifier
                .padding(vertical = ROW_TEXT_VERTICAL_PADDING)
                .height(labelLineHeight)
        ) {
            ElevatedPill(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .height(LOADING_PILL_HEIGHT)
                    .fillMaxWidth(
                        randomizer.nextPercentageFloat(
                            minOutOfHundred = 30,
                        )
                    )
            ) {
                Flasher(startDelay = randomDelay)
            }
        }
    }
}
