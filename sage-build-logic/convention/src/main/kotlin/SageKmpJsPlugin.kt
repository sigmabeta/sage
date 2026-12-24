import net.sigmabeta.sage.plugins.components.jsTestLinkLimit
import net.sigmabeta.sage.plugins.components.useSystemNode
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation

/** The default Mocha timeout for `sage.kmp.js` modules' Node test tasks. */
internal const val DEFAULT_JS_TEST_TIMEOUT = "30s"

/**
 * Opt-in Kotlin/JS (Node) target for `sage.kmp` modules that participate in the web build
 * (`apps/js`). Apply it alongside `sage.kmp` — directly (`alias(libs.plugins.sage.kmp.js)`) or
 * transitively via a consumer's own convention plugin.
 *
 * Why a plugin instead of a per-module `js { nodejs() }`: it lets the JS target be **gated**.
 * The Kotlin/JS root plugins (NodeJs/Yarn, applied to the root project the first time any module
 * configures a JS target) are incompatible with `org.gradle.configureondemand=true` and spam a
 * warning on every build. This plugin only configures the target when the `sage.js` Gradle
 * property is set, so ordinary Android/JVM builds never touch Kotlin/JS and stay quiet. Web
 * builds pass `-Psage.js=true`; `apps/js` requires it, since it consumes the JS variants these
 * modules then expose.
 *
 * `nodejs()` here only selects the *library* test/tooling host — the produced klib is
 * environment-agnostic. `apps/js` declares its own `browser()` executable target; it does not
 * apply `sage.kmp` and is unaffected by the gate.
 *
 * Modules deliberately kept off the web build (JVM/Android-only impls) simply don't apply this.
 *
 * When the gate is open it also pins the module's Kotlin/JS environment to the system Node rather
 * than a downloaded one, gives the Node test runner a 30 s Mocha timeout instead of Mocha's 2 s
 * default (a module's own `jsNodeTest` Mocha timeout still wins), and caps how many of the build's
 * test executables link at once (see [jsTestLinkLimit]): `-Psage.js.testLinkParallelism=N`, default 2.
 */
class SageKmpJsPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            val jsEnabled = providers.gradleProperty("sage.js").orNull.toBoolean()
            if (!jsEnabled) return

            useSystemNode()
            pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
                val linkLimit = jsTestLinkLimit()
                extensions.configure<KotlinMultiplatformExtension> {
                    js {
                        nodejs {
                            testTask {
                                useMocha { timeout = DEFAULT_JS_TEST_TIMEOUT }
                            }
                        }
                        // The test compilation keeps its executables (the links jsNodeTest runs) in its own
                        // binaries, not the target's.
                        compilations.named(KotlinCompilation.TEST_COMPILATION_NAME) {
                            binaries.configureEach { linkTask.configure { usesService(linkLimit) } }
                        }
                    }
                }
            }
        }
    }
}
