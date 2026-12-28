package net.sigmabeta.sage.plugins.components

/**
 * The Android SDK packages the conventions build against: the one place they are set. CI installs the
 * same packages from `gradle/android-sdk.properties`, and a build-logic test fails when the two disagree,
 * so a bump here must also change that file.
 */
object SageAndroidSdk {
    const val COMPILE_SDK = 37

    /** Compose 1.13's Android libraries need API 37.1. */
    const val COMPILE_SDK_MINOR = 1

    /**
     * AGP 9.5.3's own default and minimum (`ToolsRevisionUtils.DEFAULT_BUILD_TOOLS_REVISION`, equal to
     * `MIN_BUILD_TOOLS_REV`). Pinning it to AGP's choice changes nothing in the build; it only makes the
     * version CI installs explicit. Raise it with AGP.
     */
    const val BUILD_TOOLS = "36.0.0"

    /** The NDK the library, application and benchmark modules pin. */
    const val NDK = "29.0.14206865"

    /** The CMake `sage.android.native` builds a library's C/C++ code with. */
    const val CMAKE = "3.22.1"

    const val MIN_SDK = 26
}
