// Makes Kotlin/JS use the Node and Yarn already on the machine (Node 22 and Yarn 1.x; CI installs
// them) instead of downloading its own. The download adds project-level repositories for nodejs.org
// and yarnpkg, which `FAIL_ON_PROJECT_REPOS` in settings rejects before any JS task can run.
//
// Apply it to the ROOT project of a build that has a browser app:
//
//     apply(from = "sage/gradle/js-toolchain.gradle.kts")
//
// It is a script, not a plugin, on purpose: a plugin applied in the root `plugins {}` block puts the
// build-logic classpath into the root's class loader, and every other project's versioned plugin alias
// then fails with "already on the classpath with an unknown version".
//
// The switch has to be set on the root: the root extension drives each project's environment, and a
// project's own plugin could not reach the root under isolated projects. Nothing here configures
// unless a JS target exists, so builds without `-Psage.js=true` are unaffected. Yarn resolutions and
// any other root-level npm settings stay with the build.
//
// A script applied with `apply(from)` is compiled without the Kotlin plugin on its classpath, so the
// Kotlin/JS types are reached by name, through the root's own class loader, where they already are.
// Each lookup fails with a message that names the type that moved when Kotlin renames one.

val kotlinJsClasses = project.buildscript.classLoader

fun kotlinJsClass(name: String): Class<*> = try {
    Class.forName("org.jetbrains.kotlin.gradle.targets.js.$name", true, kotlinJsClasses)
} catch (error: ClassNotFoundException) {
    throw GradleException(
        "js-toolchain.gradle.kts: Kotlin/JS type $name is not on the root project's classpath. " +
            "Apply the Kotlin Multiplatform plugin in the root's plugins block (apply false), and update this " +
            "script if the type was renamed.",
        error,
    )
}

/** Runs [action] on the extension of [extensionType] once the plugin of [pluginType] is applied. */
fun whenApplied(pluginType: String, extensionType: String, action: (Any) -> Unit) {
    @Suppress("UNCHECKED_CAST")
    plugins.withType(kotlinJsClass(pluginType) as Class<Plugin<*>>) {
        action(extensions.getByType(kotlinJsClass(extensionType)))
    }
}

fun Any.call(method: String, vararg arguments: Any): Any? =
    javaClass.methods.first { it.name == method && it.parameterCount == arguments.size }.invoke(this, *arguments)

whenApplied("nodejs.NodeJsPlugin", "nodejs.NodeJsEnvSpec") { spec ->
    @Suppress("UNCHECKED_CAST")
    (spec.call("getDownload") as Property<Boolean>).set(false)
}
// Each project's NodeJsEnvSpec takes its `download` convention from the ROOT NodeJsRootExtension's
// deprecated field, not from the root project's NodeJsEnvSpec above. Without this every JS project
// still resolves node to ~/.gradle/nodejs/... even though the setup task is skipped. It is the only
// global switch.
whenApplied("nodejs.NodeJsRootPlugin", "nodejs.NodeJsRootExtension") { extension ->
    extension.call("setDownload", false)
}
whenApplied("yarn.YarnPlugin", "yarn.YarnRootEnvSpec") { spec ->
    @Suppress("UNCHECKED_CAST")
    (spec.call("getDownload") as Property<Boolean>).set(false)
}
