package net.sigmabeta.sage.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.sigmabeta.sage.ui.SageStringId

/**
 * Shows [content] once the app may read the user's files, and until then asks for that access.
 *
 * On Android it shows a [StorageAccessPrompt]. Its button opens the system's All Files Access screen on API 30 and up,
 * and asks for `READ_EXTERNAL_STORAGE` below that. The user who refuses stays on the prompt and can try again; the one
 * who grants access, there or later in Settings, comes back to [content]. The app's manifest must declare both
 * permissions (see the README).
 *
 * A desktop needs no permission, so [content] shows at once. A browser has no folders to pick, so nothing shows.
 *
 * Create the folder picker's ViewModel inside [content]: it lists its first folder at once.
 *
 * @param rationale The app's own sentence on why it needs the access.
 */
@Composable
expect fun StorageAccessGate(
    rationale: SageStringId,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
)
