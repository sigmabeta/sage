package net.sigmabeta.sage.appinfo

import java.util.Properties

/** The asset `sage.android.app` writes. Its name and keys are a contract with that plugin's `renderBuildInfoAsset`. */
internal const val BUILD_INFO_ASSET = "build-info.properties"

private const val BRANCH = "branch"
private const val COMMIT_TIME_MS = "commitTimeMs"
private const val UNKNOWN_BRANCH = "unknown"

/**
 * [AppInfo] from the version and the text of [BUILD_INFO_ASSET], null when there is none. A missing or malformed
 * value reads as an unknown branch or no build time.
 */
internal fun appInfo(isDebug: Boolean, versionName: String, versionCode: Int, buildInfo: String?): AppInfo {
    val values = parseProperties(buildInfo.orEmpty())
    return AppInfo(
        isDebug = isDebug,
        versionName = versionName,
        versionCode = versionCode,
        buildTimeMs = values.getProperty(COMMIT_TIME_MS)?.trim()?.toLongOrNull(),
        buildBranch = values.getProperty(BRANCH)?.trim()?.takeIf(String::isNotEmpty) ?: UNKNOWN_BRANCH,
    )
}

private fun parseProperties(text: String): Properties = try {
    Properties().apply { load(text.reader()) }
} catch (_: IllegalArgumentException) {
    // A malformed \u escape: treat the whole asset as unreadable, not as whatever came before it.
    Properties()
}
