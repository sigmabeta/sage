package net.sigmabeta.sage.plugins.components

import org.codehaus.mojo.animal_sniffer.ClassListBuilder
import org.codehaus.mojo.animal_sniffer.SignatureChecker
import org.codehaus.mojo.animal_sniffer.logging.Logger
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.CompileClasspath
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import java.io.File

/**
 * Registers `androidApiCheck`, which checks a plain JVM module's main classes against the Android API at
 * [SageAndroidSdk.MIN_SDK], and makes `check` run it. A `java.*` call Android lacks then fails the build
 * instead of throwing `NoSuchMethodError` in an app. Android lint cannot catch it: its NewApi check reads
 * Android modules' sources, never the bytecode of a JVM library on their classpath, and the module's unit
 * tests run on a desktop JVM where the method exists.
 *
 * The signature is gummy-bears' `coreLib2` flavour: the platform API plus what D8 backports and the default
 * `desugar_jdk_libs` 2.x adds, which SAGE's apps ship with. Test sources are not checked. [enabled] gates the
 * task, so a JVM-only module turns it off from its own build script after the plugin applied.
 */
internal fun Project.configureAndroidApiCheck(enabled: Provider<Boolean>) {
    val gummyBears = libs.findVersion("gummyBears").get().requiredVersion
    val signature = configurations.create("androidApiSignature") {
        isCanBeConsumed = false
        description = "The animal-sniffer signature of the Android API that androidApiCheck checks against."
    }
    dependencies.add(
        signature.name,
        "com.toasttab.android:gummy-bears-api-${SageAndroidSdk.MIN_SDK}:$gummyBears:coreLib2@signature",
    )

    val main = extensions.getByType<SourceSetContainer>().named("main")
    val androidApiCheck = tasks.register<AndroidApiCheckTask>("androidApiCheck") {
        description = "Checks the main classes against the Android API at min SDK ${SageAndroidSdk.MIN_SDK}."
        group = "verification"
        classes.from(main.map { it.output.classesDirs })
        classpath.from(main.map { it.compileClasspath })
        signatures.from(signature)
        report.set(layout.buildDirectory.file("reports/androidApiCheck/main.txt"))
        onlyIf("the module checks the Android API (sageJvm.androidApiCheck)") { enabled.get() }
    }
    tasks.named("check") { dependsOn(androidApiCheck) }
}

/**
 * Runs animal-sniffer's [SignatureChecker] over [classes]. A class on [classpath] or in [classes] is allowed
 * whatever the signature says, so only calls into the platform (`java.*`, `android.*`) are checked. Writes
 * every violation to [report] and fails when there is one.
 */
@CacheableTask
abstract class AndroidApiCheckTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classes: ConfigurableFileCollection

    @get:CompileClasspath
    abstract val classpath: ConfigurableFileCollection

    @get:Classpath
    abstract val signatures: ConfigurableFileCollection

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val log = CollectingLogger(logger)
        val ownClasses = ClassListBuilder(log).apply {
            (classpath.files + classes.files).filter { it.exists() }.forEach { process(it) }
        }.packages

        val violations = mutableListOf<String>()
        signatures.files.forEach { signature ->
            val checker = signature.inputStream().use { SignatureChecker(it, ownClasses, log) }.apply {
                // Both default to null, which the checker dereferences. No sources: violations name the
                // class file and line instead of a source path.
                setSourcePath(emptyList())
                setAnnotationTypes(emptyList())
            }
            val classDirs = classes.files.filter { it.exists() }
            classDirs.forEach { checker.process(it) }
            // The checker names each class by its absolute path; the package path reads better.
            violations += log.errors.map { error ->
                classDirs.fold(error) { message, dir -> message.removePrefix(dir.path + File.separator) }
            }
            log.errors.clear()
        }

        val reportFile = report.get().asFile
        reportFile.writeText(violations.joinToString(separator = "\n", postfix = if (violations.isEmpty()) "" else "\n"))
        if (violations.isNotEmpty()) {
            throw GradleException(
                "${violations.size} call(s) to an API Android lacks at min SDK ${SageAndroidSdk.MIN_SDK} " +
                    "(see $reportFile):\n" + violations.joinToString("\n") { "  $it" },
            )
        }
    }

    private class CollectingLogger(private val gradle: org.gradle.api.logging.Logger) : Logger {
        val errors = mutableListOf<String>()

        override fun info(message: String) = gradle.info(message)
        override fun info(message: String, t: Throwable) = gradle.info(message, t)
        override fun debug(message: String) = gradle.debug(message)
        override fun debug(message: String, t: Throwable) = gradle.debug(message, t)
        override fun warn(message: String) = gradle.warn(message)
        override fun warn(message: String, t: Throwable) = gradle.warn(message, t)
        override fun error(message: String) {
            errors += message
        }
        override fun error(message: String, t: Throwable) {
            errors += "$message: $t"
        }
    }
}
