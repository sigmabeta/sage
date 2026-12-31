package net.sigmabeta.sage.ui.library

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import net.sigmabeta.sage.ui.SageStringId

@Composable
actual fun StorageAccessGate(
    rationale: SageStringId,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var hasAccess by remember { mutableStateOf(hasStorageAccess(context)) }

    // Every way back to the app ends here: from the prompt's own request, or from Settings opened by hand.
    LifecycleResumeEffect(context) {
        hasAccess = hasStorageAccess(context)
        onPauseOrDispose { }
    }

    if (hasAccess) {
        content()
    } else {
        StorageAccessPrompt(
            rationale = rationale,
            onGrantClicked = rememberStorageAccessRequest { hasAccess = hasStorageAccess(context) },
            modifier = modifier,
        )
    }
}

/** Asks the user for file access, and calls [onAnswered] once they have answered. */
@Composable
private fun rememberStorageAccessRequest(onAnswered: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onAnswered() }

    // API 30 and up grants All Files Access on a screen in Settings; there is no dialog for it.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        return { settings.launch(settingsIntent(context, Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)) }
    }

    fun canAskAgain() = activity?.shouldShowRequestPermissionRationale(STORAGE_PERMISSION) == true

    var couldAskAgain by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Refused for good, the system answers without a dialog. Only the app's page in Settings is left then. It says
        // "can ask again" after a first refusal, so neither before nor after means the user saw nothing.
        if (!granted && !couldAskAgain && !canAskAgain()) {
            settings.launch(settingsIntent(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS))
        }
        onAnswered()
    }
    return {
        couldAskAgain = canAskAgain()
        permission.launch(STORAGE_PERMISSION)
    }
}

private fun settingsIntent(context: Context, screen: String) =
    Intent(screen, Uri.fromParts("package", context.packageName, null))

private fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        context.checkSelfPermission(STORAGE_PERMISSION) == PackageManager.PERMISSION_GRANTED
    }

private const val STORAGE_PERMISSION = Manifest.permission.READ_EXTERNAL_STORAGE
