import com.android.build.api.dsl.TestExtension
import net.sigmabeta.sage.plugins.components.configureAndroidBenchmark
import net.sigmabeta.sage.plugins.components.configureDeviceBundleTask
import net.sigmabeta.sage.plugins.components.failOnEmptyConnectedDeviceTests
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType

/**
 * `sage.android.benchmark`: the defaults of a macrobenchmark module, a `com.android.test` module
 * that instruments the app's `benchmark` build type. The module still names its `namespace` and
 * `targetProjectPath`, and everything set here can be overridden after the plugin is applied. Each variant also gets
 * an `export<Variant>DeviceBundle` task, which SAGE's device script uses to measure one phone without Gradle.
 */
class SageAndroidBenchmarkPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.test")

            extensions.configure<TestExtension> {
                configureAndroidBenchmark(this)
            }
            configureDeviceBundleTask(extensions.getByType(), extensions.getByType())
            failOnEmptyConnectedDeviceTests()
        }
    }
}
