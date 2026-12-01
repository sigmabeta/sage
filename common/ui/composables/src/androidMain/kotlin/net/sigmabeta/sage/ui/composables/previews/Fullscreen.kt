package net.sigmabeta.sage.ui.composables.previews

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * A black, centred preview surface. [theme] wraps it; the default is SAGE's own preview theme, and an
 * app passes its own theme to preview shared components in it.
 */
@Composable
fun FullscreenBlack(
    theme: @Composable (content: @Composable () -> Unit) -> Unit = { content -> SagePreview { content() } },
    content: @Composable BoxScope.() -> Unit
) {
    theme {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(color = Color.Black),
            content = content
        )
    }
}

/**
 * [count] copies of [content] in a scrolling column on the theme's background. [theme] wraps it and is
 * told [darkTheme]; the default is SAGE's own preview theme, and an app passes its own.
 */
@Composable
fun FullScreenOf(
    darkTheme: Boolean = false,
    count: Int = 20,
    theme: @Composable (darkTheme: Boolean, content: @Composable () -> Unit) -> Unit =
        { dark, content -> SagePreview(forceDark = dark) { content() } },
    content: @Composable (ColumnScope.(PaddingValues) -> Unit),
) {
    theme(darkTheme) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .background(color = MaterialTheme.colorScheme.background)
        ) {
            repeat(count) {
                content(PaddingValues(horizontal = 16.dp))
            }
        }
    }
}
