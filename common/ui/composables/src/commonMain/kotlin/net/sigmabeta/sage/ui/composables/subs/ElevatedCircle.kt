package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A round surface with a shadow. [shadowColor] tints the shadow, faintly; Android before API 28 ignores it and draws
 * the shadow black.
 */
@Composable
fun ElevatedCircle(
    modifier: Modifier = Modifier,
    elevation: Dp = 4.dp,
    shadowColor: Color = DefaultShadowColor,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier
            .padding(horizontal = 4.dp)
            .aspectRatio(1.0f)
            .shadow(
                elevation = elevation,
                shape = CircleShape,
                ambientColor = shadowColor,
                spotColor = shadowColor,
            ),
        content = content
    )
}
