package net.sigmabeta.sage.plugins.components

import com.android.build.api.dsl.LibraryExtension

/** The STL CMake builds against: the shared one, which prefab packages such as Oboe expect. */
internal const val ANDROID_STL_ARGUMENT = "-DANDROID_STL=c++_shared"

/**
 * The native defaults of a `sage.android.native` library: the NDK and CMake pinned, prefab on and the shared STL.
 * Set when the plugin is applied, so the module's own `android {}` block overrides them by assigning afterwards, or
 * extends the CMake arguments with `+=`. Nothing here installs or resolves the NDK; AGP does that when a native
 * build runs.
 */
internal fun configureAndroidNative(android: LibraryExtension) {
    android.apply {
        ndkVersion = SageAndroidSdk.NDK
        buildFeatures.prefab = true
        externalNativeBuild.cmake.version = SageAndroidSdk.CMAKE
        defaultConfig.externalNativeBuild.cmake.arguments += ANDROID_STL_ARGUMENT
    }
}
