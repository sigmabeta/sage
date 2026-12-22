package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.MIN_TOUCH_TARGET
import net.sigmabeta.sage.ui.composables.text
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.vector

@Composable
fun MenuActionIcon(
    icon: Icon,
    contentDescription: SageStringId,
    onClick: () -> Unit,
) {
    Icon(
        imageVector = icon.vector(),
        contentDescription = contentDescription.text(),
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
            .clickable(onClick = onClick)
            .defaultMinSize(
                minHeight = MIN_TOUCH_TARGET,
                minWidth = MIN_TOUCH_TARGET,
            )
            .padding(12.dp),
    )
}
