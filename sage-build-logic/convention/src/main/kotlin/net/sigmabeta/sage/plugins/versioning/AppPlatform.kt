package net.sigmabeta.sage.plugins.versioning

/** The platform an app build is for, and the digit it takes in the standard version code. */
enum class AppPlatform(val digit: Int) {
    Android(1),
    Desktop(2),
    Web(3),
}
