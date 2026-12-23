package net.sigmabeta.sage.appinfo

/** The version SAGE's app versioning gives a build that is neither a release nor a nightly. */
private const val DEV_VERSION_NAME = "0.0.0-dev"

/**
 * Whether [versionName] is a development build's, for a desktop or browser app's [AppInfo.isDebug]: those have no
 * build type to ask. An Android app passes its `BuildConfig.DEBUG` instead, and
 * an app that sets its own `fallbackVersionName` compares with that.
 */
fun isDevelopmentBuild(versionName: String): Boolean = versionName == DEV_VERSION_NAME
