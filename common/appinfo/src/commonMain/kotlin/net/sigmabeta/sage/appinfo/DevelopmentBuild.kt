package net.sigmabeta.sage.appinfo

/**
 * Whether [versionName] is a development build's, for a desktop or browser app's [AppInfo.isDebug]: those have no
 * build type to ask. An Android app passes its `BuildConfig.DEBUG` instead, and
 * an app that sets its own `fallbackVersionName` compares with that.
 */
fun isDevelopmentBuild(versionName: String): Boolean = appVersionKind(versionName) == AppVersionKind.Dev
