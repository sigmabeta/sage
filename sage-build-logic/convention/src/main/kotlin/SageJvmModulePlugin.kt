import net.sigmabeta.sage.plugins.components.configureInstalledJarNames
import net.sigmabeta.sage.plugins.components.configureJvmAndroidApiCheck
import net.sigmabeta.sage.plugins.components.configureKotlinJvm
import net.sigmabeta.sage.plugins.components.configureUniqueArchiveBaseName
import net.sigmabeta.sage.plugins.components.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.dependencies

/** The `sageJvm { }` block of a `sage.jvm` module. */
abstract class SageJvmExtension {
    /**
     * Whether `check` verifies the module's main classes against the Android API (see
     * `docs/convention-plugins.md`). On by default, because a plain JVM module can end up on an Android
     * app's classpath. Set it to `false` only in a module no Android code can depend on, with a comment
     * saying why.
     */
    abstract val androidApiCheck: Property<Boolean>
}

class SageJvmModulePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("org.jetbrains.kotlin.jvm")
                apply("dev.detekt")
            }

            val sageJvm = extensions.create<SageJvmExtension>("sageJvm")
            sageJvm.androidApiCheck.convention(true)

            configureKotlinJvm()
            configureUniqueArchiveBaseName()
            configureInstalledJarNames()
            configureJvmAndroidApiCheck(sageJvm.androidApiCheck)

            dependencies {
                add("implementation", libs.findLibrary("kotlin.stdlib").get())
            }
        }
    }
}
