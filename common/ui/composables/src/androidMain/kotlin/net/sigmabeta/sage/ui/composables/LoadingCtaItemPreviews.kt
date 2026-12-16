package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.previews.FullScreenOf
import kotlin.random.Random

@Preview
@Composable
private fun Light() {
    FullScreenOf { paddingValues ->
        Sample(
            seed = Random.nextLong(),
            paddingValues = paddingValues,
        )
    }
}

@Preview
@Composable
private fun Dark() {
    FullScreenOf(darkTheme = true) { paddingValues ->
        Sample(
            seed = Random.nextLong(),
            paddingValues = paddingValues,
        )
    }
}

@Composable
private fun Sample(seed: Long, paddingValues: PaddingValues) {
    LoadingCtaItem(
        seed = seed,
        modifier = Modifier,
        padding = paddingValues,
    )
}
