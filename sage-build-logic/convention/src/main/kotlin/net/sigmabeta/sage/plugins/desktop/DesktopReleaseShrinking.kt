package net.sigmabeta.sage.plugins.desktop

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.compose.desktop.application.tasks.AbstractProguardTask
import java.io.File
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** The module's own ProGuard rules, read when the file exists. */
const val APP_PROGUARD_RULES_FILE = "proguard-rules.pro"

/** Writes SAGE's shared ProGuard rules for the release packages. */
const val SHARED_PROGUARD_RULES_TASK = "generateSageProguardRules"

/** Collects the ProGuard rules the runtime classpath's libraries ship. */
const val LIBRARY_PROGUARD_RULES_TASK = "collectLibraryProguardRules"

/** Keeps the classes that the runtime classpath's service files name. */
const val SERVICE_PROVIDER_RULES_TASK = "collectServiceProviderRules"

/** Exports the JDK's classes for ProGuard from a JDK that has no `jmods` folder. */
const val JDK_CLASSES_TASK = "exportJdkClassesForProguard"

/** Where a jar keeps the rules its library ships. */
private const val LIBRARY_RULES_DIRECTORY = "META-INF/proguard/"

/** Where a jar keeps its service files, each named after a service and listing the classes that provide it. */
private const val SERVICES_DIRECTORY = "META-INF/services"

/** The ProGuard rules SAGE ships for every desktop app, bundled with the build logic as a resource. */
internal object SageProguardRules {
    private const val RESOURCE = "/net/sigmabeta/sage/desktop/sage-desktop-app-rules.pro"

    fun text(): String = requireNotNull(SageProguardRules::class.java.getResourceAsStream(RESOURCE)) {
        "SAGE's shared ProGuard rules are missing from the build logic: $RESOURCE"
    }.use { it.readBytes().toString(Charsets.UTF_8) }
}

/** Writes the shared rules to a file, because ProGuard reads files and the bundled copy lives in the build-logic jar. */
@CacheableTask
internal abstract class SageProguardRulesTask : DefaultTask() {
    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun write() {
        outputFile.get().asFile.writeText(SageProguardRules.text())
    }
}

/**
 * Collects the rules in [jars] into one file. Libraries ship them in `META-INF/proguard`, where R8 finds them by itself;
 * ProGuard and Compose Desktop read none of them. An option that would hold for the whole app is left out with a warning
 * ([withoutGlobalOptions]). An app that must leave a library's rules out sets [jars] itself.
 */
@CacheableTask
abstract class CollectLibraryProguardRules : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val jars: ConfigurableFileCollection

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun collect() {
        outputFile.get().asFile.writeText(
            libraryProguardRules(jars.files) { source, option ->
                logger.warn(
                    "$source: left out '$option', which a library can't set for the whole app or ProGuard doesn't know. " +
                        "If the app needs it, put it in $APP_PROGUARD_RULES_FILE.",
                )
            },
        )
    }
}

/**
 * The rules files in [jars], each under a comment that names where it comes from. [leftOut] is told the source and the
 * text of every option that is left out.
 */
internal fun libraryProguardRules(jars: Iterable<File>, leftOut: (String, String) -> Unit): String = buildString {
    appendLine("# The ProGuard rules the app's libraries ship.")
    jars.filter { it.isFile }.forEach { jar ->
        ZipFile(jar).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.startsWith(LIBRARY_RULES_DIRECTORY) }
                .sortedBy { it.name }
                .forEach { entry ->
                    val source = "${jar.name}: ${entry.name}"
                    val rules = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }.trimEnd()
                    appendLine()
                    appendLine("# $source")
                    appendLine(withoutGlobalOptions(rules) { leftOut(source, it) })
                }
        }
    }
}

/**
 * Keeps the classes that service files in [jars] name. ProGuard copies those files but doesn't read them, so it removes
 * the classes and `ServiceLoader` then fails. The app's own jar is one of [jars].
 */
@CacheableTask
internal abstract class ServiceProviderRulesTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jars: ConfigurableFileCollection

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun write() {
        outputFile.get().asFile.writeText(serviceProviderRules(jars.files))
    }
}

/**
 * A rule for every provider that a service file in [jars] names and one of [jars] has. A provider keeps its public
 * constructor without parameters, which is all that `ServiceLoader` calls: it uses a `provider()` method only in a named
 * module, and the app runs from the classpath. ProGuard would print a note about a provider without that constructor.
 */
internal fun serviceProviderRules(jars: Iterable<File>): String {
    val providers = sortedSetOf<String>()
    val classes = mutableSetOf<String>()
    jars.filter { it.isFile }.forEach { jar ->
        ZipFile(jar).use { zip ->
            zip.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
                if (entry.name.endsWith(".class")) {
                    classes += entry.name.removeSuffix(".class").replace('/', '.')
                } else if (entry.name.substringBeforeLast('/', "") == SERVICES_DIRECTORY) {
                    zip.getInputStream(entry).bufferedReader().useLines { providers += it.mapNotNull(::providerName) }
                }
            }
        }
    }
    return buildString {
        appendLine("# The classes that service files name, which ServiceLoader creates.")
        providers.filter { it in classes }.forEach { provider ->
            // ProGuard reads a name one `Char` at a time, so it refuses a character that takes two.
            val name = provider.map { if (it.isSurrogate()) '?' else it }.joinToString("")
            appendLine("-dontnote $name")
            appendLine("-keep class $name { public <init>(); }")
        }
    }
}

/** The class that a [line] of a service file names, or null when it names none that `ServiceLoader` accepts. */
private fun providerName(line: String): String? = line.substringBefore('#').trim().takeIf { name ->
    name.isNotEmpty() && Character.isJavaIdentifierStart(name.codePointAt(0)) &&
        name.codePoints().allMatch { Character.isJavaIdentifierPart(it) || it == '.'.code }
}

/** Whether the JDK at [javaHome] has the `jmods` folder Compose hands ProGuard the JDK's classes from. */
internal fun hasJmods(javaHome: String): Boolean = File(javaHome, "jmods").isDirectory

/**
 * Copies the classes of the JDK at [javaHome] out of its runtime image into a jar, with a rules file that makes the jar
 * a ProGuard library.
 */
@DisableCachingByDefault(because = "Copies the local JDK's classes, which is as quick as fetching them from a cache")
internal abstract class ExportJdkClassesTask : DefaultTask() {
    @get:Input
    abstract val javaHome: Property<String>

    /** The JDK's `release` file, which states its version: an update in the same folder exports the classes again. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val releaseFile: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun export() {
        val jar = outputDirectory.file("jdk-classes.jar").get().asFile
        exportJdkClasses(File(javaHome.get()), jar)
        outputDirectory.file(JDK_RULES_FILE).get().asFile
            .writeText("-libraryjars '${jar.invariantSeparatorsPath}'\n")
    }

    companion object {
        const val JDK_RULES_FILE = "jdk-classes.pro"
    }
}

/** Writes every class of the JDK at [javaHome] to [jar]. Reads that JDK's own image, whichever Java runs this. */
internal fun exportJdkClasses(javaHome: File, jar: File) {
    FileSystems.newFileSystem(URI.create("jrt:/"), mapOf("java.home" to javaHome.path)).use { image ->
        ZipOutputStream(jar.outputStream().buffered()).use { zip ->
            zip.setLevel(Deflater.BEST_SPEED)
            Files.walk(image.getPath("/modules")).use { paths ->
                // /modules/<module>/<package>/<class>.class; every module has a module-info of its own.
                paths.filter { it.nameCount > 3 && it.toString().endsWith(".class") }.forEach { path ->
                    zip.putNextEntry(ZipEntry(path.subpath(2, path.nameCount).toString()))
                    Files.copy(path, zip)
                    zip.closeEntry()
                }
            }
        }
    }
}

/**
 * Gives Compose's release build type, which ProGuard shrinks, what a SAGE app needs from it: SAGE's shared rules, the
 * rules libraries ship, rules for the classes that service files name, the module's [APP_PROGUARD_RULES_FILE] and, from a
 * JDK without `jmods`, the JDK's classes. The plain build type has no ProGuard task and stays as it was.
 *
 * The rules go to the ProGuard task and not into `buildTypes.release.proguard`, so whatever the app sets there wins or
 * adds to them. With `isEnabled = false` there is no such task and nothing is registered here.
 *
 * ProGuard's optimizer is off unless [optimize] is true. It saves little, breaks some libraries' bytecode and puts wrong
 * line numbers in stack traces. Compose's own `optimize` can't turn it on: it is true to begin with, so an app that sets
 * it to true looks like one that says nothing. Setting it to false still turns the optimizer off.
 *
 * Call it once the Compose plugin is applied: its `afterEvaluate` then runs after Compose has registered its tasks.
 */
internal fun Project.configureDesktopReleaseShrinking(optimize: Provider<Boolean>) {
    afterEvaluate {
        val name = tasks.withType(AbstractProguardTask::class.java).names.singleOrNull() ?: return@afterEvaluate
        val proguard = tasks.named(name, AbstractProguardTask::class.java)
        val generated = layout.buildDirectory.dir("generated/sage/proguard")

        val sharedRules = tasks.register<SageProguardRulesTask>(SHARED_PROGUARD_RULES_TASK) {
            description = "Writes SAGE's shared ProGuard rules, which the release packages use."
            outputFile.set(generated.map { it.file("sage-desktop-app-rules.pro") })
        }
        val libraryRules = tasks.register<CollectLibraryProguardRules>(LIBRARY_PROGUARD_RULES_TASK) {
            description = "Collects the ProGuard rules the app's libraries ship."
            // An app that lists its files itself may name a main jar that isn't one of them, and the tasks that build them.
            jars.convention(proguard.get().inputFiles, proguard.get().mainJar)
            dependsOn(proguard.get().dependsOn)
            outputFile.set(generated.map { it.file("library-rules.pro") })
        }
        val serviceProviderRules = tasks.register<ServiceProviderRulesTask>(SERVICE_PROVIDER_RULES_TASK) {
            description = "Writes ProGuard rules that keep the classes named in the runtime classpath's service files."
            // The same jars and tasks as for the libraries' rules, whatever the app sets there.
            jars.from(proguard.get().inputFiles, proguard.get().mainJar)
            dependsOn(proguard.get().dependsOn)
            outputFile.set(generated.map { it.file("service-provider-rules.pro") })
        }
        val jdkClasses = tasks.register<ExportJdkClassesTask>(JDK_CLASSES_TASK) {
            description = "Exports the JDK's classes for ProGuard, from a JDK without jmods."
            javaHome.set(proguard.get().javaHome)
            releaseFile.from(javaHome.map { File(it, "release") })
            outputDirectory.set(layout.buildDirectory.dir("compose/jdk-classes"))
        }
        val appRules = file(APP_PROGUARD_RULES_FILE)

        proguard.configure {
            val jdk = javaHome
            if (!optimize.get()) dontoptimize.set(true)
            // Compose tracks the JDK by its path alone, so an update in the same folder would leave the old result.
            inputs.files(jdk.map { File(it, "release") }).withPropertyName("jdkRelease").withPathSensitivity(PathSensitivity.NONE)
            configurationFiles.from(
                sharedRules.flatMap { it.outputFile },
                libraryRules.flatMap { it.outputFile },
                serviceProviderRules.flatMap { it.outputFile },
            )
            if (appRules.exists()) configurationFiles.from(appRules)
            configurationFiles.from(
                Callable {
                    if (hasJmods(jdk.get())) {
                        emptyList()
                    } else {
                        listOf(jdkClasses.flatMap { it.outputDirectory.file(ExportJdkClassesTask.JDK_RULES_FILE) })
                    }
                },
            )
        }
    }
}
