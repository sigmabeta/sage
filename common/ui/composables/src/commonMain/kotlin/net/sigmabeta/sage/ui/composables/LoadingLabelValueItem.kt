package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.subs.ElevatedPill
import net.sigmabeta.sage.ui.composables.subs.Flasher
import net.sigmabeta.sage.ui.composables.utils.innerFocusPadding
import net.sigmabeta.sage.ui.composables.utils.lineBoxHeight
import net.sigmabeta.sage.ui.composables.utils.nextPercentageFloat
import net.sigmabeta.sage.ui.composables.utils.outerFocusPadding
import kotlin.random.Random

/**
 * The label/value row's loading placeholder: a weighted label pill and a trailing value pill,
 * arranged like [LabelValueListItem] so the row keeps its height when the real values arrive.
 */
@Composable
@Suppress("MagicNumber")
fun LoadingLabelValueItem(
    seed: Long,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val style = LocalSageRenderers.current.style
    val randomizer = Random(seed)
    val randomDelay = randomizer.nextInt(200)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .outerFocusPadding(padding)
            .fillMaxWidth()
            .padding(padding.innerFocusPadding())
    ) {
        Box(
            modifier = Modifier
                .weight(1.0f)
                .padding(vertical = style.rowTextVerticalPadding)
                .height(MaterialTheme.typography.titleMedium.lineBoxHeight())
        ) {
            ElevatedPill(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .height(LOADING_PILL_HEIGHT)
                    .fillMaxWidth(
                        randomizer.nextPercentageFloat(
                            minOutOfHundred = 30,
                            maxOutOfHundred = 80,
                        )
                    )
            ) {
                Flasher(startDelay = randomDelay)
            }
        }

        Spacer(
            modifier = Modifier.width(style.labeledRowSpacing)
        )

        Box(
            modifier = Modifier
                .padding(vertical = style.rowTextVerticalPadding)
                .height(MaterialTheme.typography.labelLarge.lineBoxHeight())
        ) {
            ElevatedPill(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .height(LOADING_PILL_HEIGHT)
                    .fillMaxWidth(
                        randomizer.nextPercentageFloat(
                            minOutOfHundred = 10,
                            maxOutOfHundred = 30,
                        )
                    )
            ) {
                Flasher(startDelay = randomDelay)
            }
        }
    }
}

private val LOADING_PILL_HEIGHT = 14.dp
