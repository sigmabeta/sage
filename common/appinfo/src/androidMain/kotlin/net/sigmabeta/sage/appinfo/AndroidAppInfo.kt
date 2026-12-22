package net.sigmabeta.sage.appinfo

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.IOException

/**
 * The running app's [AppInfo]: the version from the installed package, and the branch and commit time from the
 * `build-info.properties` asset that `sage.android.app` packages with `sageAndroidApp { buildInfoAsset = true }`.
 *
 * Without that asset, or with one it can't read, the branch is `unknown` and there is no build time. [isDebug] is the
 * app's own build-type constant. It reads the disk, so call it once and provide the result through the app's graph.
 */
fun readAppInfo(context: Context, isDebug: Boolean): AppInfo {
    val packageInfo = context.ownPackageInfo()
    return appInfo(
        isDebug = isDebug,
        versionName = packageInfo.versionName.orEmpty(),
        versionCode = packageInfo.intVersionCode(),
        buildInfo = context.readBuildInfoAsset(),
    )
}

private fun Context.readBuildInfoAsset(): String? = try {
    assets.open(BUILD_INFO_ASSET).use { it.reader().readText() }
} catch (_: IOException) {
    null
}

private fun Context.ownPackageInfo(): PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
} else {
    @Suppress("DEPRECATION")
    packageManager.getPackageInfo(packageName, 0)
}

/** The standard version codes fit an Int, and `versionCodeMajor`, the high half of the long, is not used. */
private fun PackageInfo.intVersionCode(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
    longVersionCode.toInt()
} else {
    @Suppress("DEPRECATION")
    versionCode
}
