import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import net.sigmabeta.sage.plugins.components.SKIP_NATIVE_PROPERTY
import net.sigmabeta.sage.plugins.components.configureAndroidNative
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.getByType

/** The `sageAndroidNative { }` block of a `sage.android.native` module. */
abstract class SageAndroidNativeExtension {
    /**
     * The `CMakeLists.txt` the module's native build starts from. Defaults to `src/main/cpp/CMakeLists.txt`. A path
     * the module sets itself in `android.externalNativeBuild.cmake` wins over this one. Ignored under
     * `-Psage.android.skipNative=true`, which configures no native build. Read, and made final, once the module's
     * script has run: a later change fails.
     */
    abstract val cmakePath: RegularFileProperty
}

/**
 * `sage.android` for a library module with C/C++ code: the NDK and CMake pinned, the CMake build wired to the
 * module's `CMakeLists.txt` and prefab on, so the module can use native libraries published to Maven. ABIs, sources
 * and compiler flags stay in the module's `CMakeLists.txt` and its own `android {}` block.
 *
 * With `-Psage.android.skipNative=true` the native build is left out: no CMake path is set, even one the module's
 * `android {}` block set, and no NDK is pinned. AGP then creates no CMake tasks, so the module configures on a
 * machine with no Android SDK. An APK built that way lacks the module's native libraries; never ship one.
 */
class SageAndroidNativePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("sage.android")

            val skipNative = providers.gradleProperty(SKIP_NATIVE_PROPERTY).orNull.toBoolean()
            val sageAndroidNative = extensions.create<SageAndroidNativeExtension>("sageAndroidNative")
            sageAndroidNative.cmakePath.convention(layout.projectDirectory.file(DEFAULT_CMAKE_PATH))

            extensions.configure<LibraryExtension> {
                configureAndroidNative(this, skipNative)
            }

            // The path is a plain File in AGP's DSL, so it is set once the module's script has run, from whatever the
            // script left in the extension. finalizeDsl runs before AGP locks the DSL. The value is final from then
            // on, so a later write fails instead of being ignored.
            extensions.getByType<LibraryAndroidComponentsExtension>().finalizeDsl { android ->
                sageAndroidNative.cmakePath.finalizeValue()
                val cmake = android.externalNativeBuild.cmake
                if (skipNative) {
                    cmake.path = null
                } else if (cmake.path == null) {
                    cmake.path = sageAndroidNative.cmakePath.get().asFile
                }
            }
        }
    }

    private companion object {
        const val DEFAULT_CMAKE_PATH = "src/main/cpp/CMakeLists.txt"
    }
}
