package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A surface with rounded corners and a shadow. [shadowColor] tints the shadow, faintly; Android before API 28 ignores
 * it and draws the shadow black.
 */
@Composable
fun ElevatedRoundRect(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    elevation: Dp = 4.dp,
    shadowColor: Color = DefaultShadowColor,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.shadow(
            elevation = elevation,
            shape = RoundedCornerShape(cornerRadius),
            ambientColor = shadowColor,
            spotColor = shadowColor,
        ),
        content = content
    )
}
