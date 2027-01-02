package net.sigmabeta.sage.plugins.desktop

import org.gradle.api.Project
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.desktop.DesktopExtension
import org.jetbrains.compose.desktop.application.dsl.JvmApplication
import org.jetbrains.compose.desktop.application.dsl.JvmApplicationDistributions
import org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

private const val NATIVE_ACCESS_OPTION = "--enable-native-access"
private const val ALL_UNNAMED = "ALL-UNNAMED"

/**
 * The modules of a `java --list-modules` [listing] that go into a desktop app's runtime image: all but the tools that
 * build images (`jdk.jlink`, and `jdk.jpackage`, which needs it) and the incubator modules.
 *
 * A JDK without `jmods` links from its own runtime image and refuses to link `jdk.jlink` into another. No app needs
 * either tool, so they are left out on every JDK and an app gets the same modules whichever one builds it.
 */
internal fun runtimeImageModules(listing: String): List<String> = listing.lineSequence()
    .map { it.trim().substringBefore('@') }
    .filter { it.isNotEmpty() && it != "jdk.jlink" && it != "jdk.jpackage" && !it.startsWith("jdk.incubator.") }
    .toList()

/** [runtimeImageModules] of the JDK at `javaHome`, asked when a task needs them, never while the build configures. */
abstract class RuntimeImageModulesSource : ValueSource<List<String>, RuntimeImageModulesSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val javaHome: Property<String>
    }

    @get:Inject
    abstract val execOperations: ExecOperations

    override fun obtain(): List<String> {
        val executable = if (hostPackageOs() == PackageOs.Windows) "bin/java.exe" else "bin/java"
        val listing = ByteArrayOutputStream()
        execOperations.exec {
            commandLine(File(parameters.javaHome.get(), executable).absolutePath, "--list-modules")
            standardOutput = listing
        }
        return runtimeImageModules(listing.toString(Charsets.UTF_8))
    }
}

/**
 * Whether the app chose its runtime image's modules: its list differs from the one Compose starts with and it did not
 * ask for all of them, which wins over a list in Compose too.
 */
internal fun choosesOwnModules(distributions: JvmApplicationDistributions, objects: ObjectFactory): Boolean =
    !distributions.includeAllModules &&
        distributions.modules != objects.newInstance(JvmApplicationDistributions::class.java).modules

/** Adds `--enable-native-access=ALL-UNNAMED` to [jvmArgs], unless the app already allows the classpath's code. */
internal fun allowNativeAccess(jvmArgs: MutableList<String>) {
    val allowed = jvmArgs.any { argument ->
        argument.startsWith("$NATIVE_ACCESS_OPTION=") && ALL_UNNAMED in argument.substringAfter('=').split(',')
    }
    if (!allowed) jvmArgs += "$NATIVE_ACCESS_OPTION=$ALL_UNNAMED"
}

/**
 * What the Compose desktop application runs on:
 *
 * - The runtime image holds every module the building JDK can link ([runtimeImageModules]), unless the app
 *   [chooses its own][choosesOwnModules]. Compose's `includeAllModules` passes jlink the whole `--list-modules`
 *   listing, `jdk.jlink` included, which fails on a JDK without `jmods`; here it means the same as the default.
 * - The app's JVM arguments allow native access to the classpath's code: Skiko loads its library with `System.load`,
 *   and Java 24 and newer warn about that. `run` and every packaged launcher take these arguments.
 *
 * Call it once the Compose plugin is applied: its `afterEvaluate` then runs after Compose has registered its tasks. A
 * module without `compose.desktop.application` has none of them, and reading the DSL there would create the
 * application, so it is read only once there are jpackage tasks.
 */
internal fun Project.configureDesktopRuntime() {
    afterEvaluate {
        if (tasks.withType(AbstractJPackageTask::class.java).names.isEmpty()) return@afterEvaluate
        val application = composeDesktopApplication()
        allowNativeAccess(application.jvmArgs)
        if (choosesOwnModules(application.nativeDistributions, objects)) return@afterEvaluate

        tasks.withType(AbstractJLinkTask::class.java).configureEach {
            val jdk = javaHome
            includeAllModules.set(false)
            modules.set(providers.of(RuntimeImageModulesSource::class.java) { parameters.javaHome.set(jdk) })
        }
    }
}

/** The app's `compose.desktop.application`, which this creates if the module has none. */
internal fun Project.composeDesktopApplication(): JvmApplication =
    extensions.getByType(ComposeExtension::class.java).extensions.getByType(DesktopExtension::class.java).application
