import com.android.build.api.dsl.LibraryExtension
import net.sigmabeta.sage.plugins.components.SageAndroidSdk
import net.sigmabeta.sage.plugins.components.configureKotlinAndroid
import net.sigmabeta.sage.plugins.components.failOnEmptyConnectedDeviceTests
import net.sigmabeta.sage.plugins.components.libs
import net.sigmabeta.sage.plugins.components.skipNative
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class SageAndroidModulePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("com.android.library")
                apply("dev.detekt")
            }

            // When native builds are skipped, leave the NDK unset so AGP has none to resolve.
            extensions.configure<LibraryExtension> {
                configureKotlinAndroid(this, ndkVersion = if (skipNative) null else SageAndroidSdk.NDK)
            }

            dependencies {
                add("implementation", libs.findLibrary("kotlin.stdlib").get())
                add("implementation", sageModule(":common:logging"))
            }

            failOnEmptyConnectedDeviceTests()
        }
    }
}
