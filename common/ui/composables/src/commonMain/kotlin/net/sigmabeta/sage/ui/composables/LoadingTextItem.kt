package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.ui.composables.subs.ElevatedCircle
import net.sigmabeta.sage.ui.composables.subs.ElevatedPill
import net.sigmabeta.sage.ui.composables.subs.Flasher
import net.sigmabeta.sage.ui.composables.utils.nextPercentageFloat
import kotlin.random.Random

@Composable
fun LoadingTextItem(
    loadingType: LoadingType,
    seed: Long,
    modifier: Modifier,
    padding: PaddingValues,
) {
    when (loadingType) {
        LoadingType.TEXT_CAPTION_PAGE ->
            LoadingPageRow(seed, modifier.listItemDebugOverlay("LoadingTextItem"), padding)

        LoadingType.TEXT_CAPTION_IMAGE ->
            LoadingImageTextRow(seed, modifier.listItemDebugOverlay("LoadingTextItem"), padding)

        else -> LoadingTextRow(loadingType, seed, modifier, padding)
    }
}

@Composable
@Suppress("MagicNumber", "LongMethod")
private fun LoadingTextRow(
    loadingType: LoadingType,
    seed: Long,
    modifier: Modifier,
    padding: PaddingValues,
) {
    val (withImage, withCaption) = when (loadingType) {
        LoadingType.SINGLE_TEXT -> false to false
        LoadingType.TEXT_CAPTION -> false to true
        LoadingType.TEXT_IMAGE -> true to false
        else -> return
    }

    Row(
        modifier = modifier
            .listItemDebugOverlay("LoadingTextItem")
            .fillMaxWidth()
            .wrapContentHeight()
            .padding(padding)
    ) {
        val randomizer = Random(seed)
        val randomDelay = randomizer.nextInt(200)

        if (withImage) {
            ElevatedCircle(
                Modifier
                    .size(48.dp)
                    .align(Alignment.CenterVertically)
            ) {
                Flasher(startDelay = randomDelay)
            }

            Spacer(
                modifier = Modifier.width(8.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
        ) {
            val paddingModifier = if (withCaption) {
                Modifier.padding(top = 12.dp)
            } else {
                Modifier.padding(vertical = 16.dp)
            }
            ElevatedPill(
                modifier = paddingModifier
                    .height(14.dp)
                    .fillMaxWidth(
                        randomizer.nextPercentageFloat(
                            minOutOfHundred = 30,
                        )
                    )
            ) {
                Flasher(startDelay = randomDelay)
            }

            if (withCaption) {
                Spacer(
                    modifier = Modifier.height(4.dp)
                )

                ElevatedPill(
                    modifier = Modifier
                        .padding(top = 4.dp, bottom = 12.dp)
                        .height(10.dp)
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
}

/** The loading placeholder of the round image row: a circle beside a name pill over a caption pill. */
@Composable
@Suppress("MagicNumber")
private fun LoadingImageTextRow(seed: Long, modifier: Modifier, padding: PaddingValues) {
    val randomizer = Random(seed)
    val randomDelay = randomizer.nextInt(200)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .padding(padding),
    ) {
        ElevatedCircle(
            Modifier
                .size(48.dp)
                .align(Alignment.CenterVertically)
        ) {
            Flasher(startDelay = randomDelay)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(),
        ) {
            LoadingPillInLine(
                style = MaterialTheme.typography.titleMedium,
                pillHeight = 14.dp,
                widthFraction = randomizer.nextPercentageFloat(minOutOfHundred = 30),
                startDelay = randomDelay,
                baselineModifier = Modifier.nameBaseline(),
            )
            Spacer(modifier = Modifier.height(NAME_CAPTION_SPACING))
            LoadingPillInLine(
                style = MaterialTheme.typography.bodySmall,
                pillHeight = 10.dp,
                widthFraction = randomizer.nextPercentageFloat(minOutOfHundred = 30),
                startDelay = randomDelay,
                baselineModifier = Modifier.captionBaseline(),
            )
        }
    }
}

/**
 * A pill centred on the text line of [style], with [baselineModifier] around both, so the pill sits
 * on the text and the row keeps its height.
 */
@Composable
private fun LoadingPillInLine(
    style: TextStyle,
    pillHeight: Dp,
    widthFraction: Float,
    startDelay: Int,
    baselineModifier: Modifier,
) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .then(baselineModifier),
    ) {
        Text(
            text = " ",
            style = style,
            color = Color.Transparent,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics { },
        )
        ElevatedPill(modifier = Modifier.height(pillHeight).fillMaxWidth(widthFraction)) {
            Flasher(startDelay = startDelay)
        }
    }
}
