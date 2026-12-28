package net.sigmabeta.sage.plugins.components

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Project

/** The STL CMake builds against: the shared one, which prefab packages such as Oboe expect. */
internal const val ANDROID_STL_ARGUMENT = "-DANDROID_STL=c++_shared"

/**
 * The Gradle property that leaves the NDK unset and native builds out when its value is `true`; a bare property is
 * empty and does nothing. See [skipNative] and [configureAndroidNative].
 */
internal const val SKIP_NATIVE_PROPERTY = "sage.android.skipNative"

/** Whether the build has [SKIP_NATIVE_PROPERTY] set to `true`. */
internal val Project.skipNative: Boolean
    get() = providers.gradleProperty(SKIP_NATIVE_PROPERTY).orNull.toBoolean()

/**
 * The native defaults of a `sage.android.native` library: the NDK and CMake pinned, prefab on and the shared STL.
 * Set when the plugin is applied, so the module's own `android {}` block overrides them by assigning afterwards, or
 * extends the CMake arguments with `+=`. Nothing here resolves the NDK: AGP resolves the NDK, and so the SDK, when
 * it creates the module's CMake tasks, which can happen during configuration.
 *
 * With [skipNative] none of the native defaults are set, and `sage.android`, `sage.android.app` and
 * `sage.android.benchmark` leave the NDK unset, so AGP has no NDK to resolve.
 */
internal fun configureAndroidNative(android: LibraryExtension, skipNative: Boolean) {
    if (skipNative) return
    android.apply {
        ndkVersion = SageAndroidSdk.NDK
        buildFeatures.prefab = true
        externalNativeBuild.cmake.version = SageAndroidSdk.CMAKE
        defaultConfig.externalNativeBuild.cmake.arguments += ANDROID_STL_ARGUMENT
    }
}
