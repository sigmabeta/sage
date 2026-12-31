package net.sigmabeta.sage.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.sigmabeta.sage.ui.SageStringId

@Composable
actual fun StorageAccessGate(
    rationale: SageStringId,
    modifier: Modifier,
    content: @Composable () -> Unit,
) = content()
