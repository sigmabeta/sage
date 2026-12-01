import com.android.build.api.dsl.TestExtension
import net.sigmabeta.sage.plugins.components.configureAndroidBenchmark
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * `sage.android.benchmark`: the defaults of a macrobenchmark module, a `com.android.test` module
 * that instruments the app's `benchmark` build type. The module still names its `namespace` and
 * `targetProjectPath`, and everything set here can be overridden after the plugin is applied.
 */
class SageAndroidBenchmarkPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.test")

            extensions.configure<TestExtension> {
                configureAndroidBenchmark(this)
            }
        }
    }
}
