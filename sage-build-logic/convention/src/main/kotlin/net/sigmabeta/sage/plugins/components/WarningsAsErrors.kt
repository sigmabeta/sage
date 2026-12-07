package net.sigmabeta.sage.plugins.components

import com.android.build.api.dsl.Lint
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.jetbrains.kotlin.gradle.dsl.HasConfigurableKotlinCompilerOptions
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The Gradle property that turns every Kotlin compiler warning and every lint warning into an error. */
internal const val WARNINGS_AS_ERRORS_PROPERTY = "warningsAsErrors"

/**
 * Whether the build fails on warnings (`warningsAsErrors=true`). Read as a Gradle property, which
 * belongs to the build the project is in and is safe under isolated projects, unlike `findProperty`,
 * which also walks the parent projects.
 */
internal fun Project.warningsAsErrors(): Boolean =
    providers.gradleProperty(WARNINGS_AS_ERRORS_PROPERTY).orNull.toBoolean()

/**
 * Applies [warningsAsErrors] to every compilation of a Kotlin extension: the project-level compiler
 * options are the convention each target and compilation inherits. Set when the plugin is applied,
 * so a module's own script can still override it.
 */
internal fun Project.configureKotlinWarningsAsErrors(kotlin: HasConfigurableKotlinCompilerOptions<*>) {
    kotlin.compilerOptions.allWarningsAsErrors.set(warningsAsErrors())
}

/**
 * Android lint for a convention module: errors always fail the build, warnings do too under
 * [warningsAsErrors], and SAGE's lint configuration (`sage-lint.xml`) ignores the findings in
 * third-party binaries that no module can fix, each scoped to the artifact that causes it.
 *
 * SAGE's file is lint's fallback configuration, not a replacement for the module's own: lint still
 * reads a `lint.xml` in the module directory (and in the directories above it, up to the root) first,
 * and both files' ignores apply. A module adds its own ignores there.
 */
internal fun Project.configureLint(lint: Lint) {
    lint.abortOnError = true
    lint.warningsAsErrors = warningsAsErrors()
    lint.lintConfig = sageLintConfig()
}

/**
 * The bundled lint configuration as a file, since lint reads its configuration only from a file.
 * It is written under the build's project cache directory (`.gradle`) rather than a build directory,
 * so `clean` does not remove it from under a configuration-cached lint task.
 *
 * The write happens in a value source ([SageLintConfigFile]) rather than in the plugin's own code.
 * Gradle records the files a plugin reads while configuring as inputs of the configuration cache
 * entry, so checking for the file and then creating it would invalidate the entry the same build
 * stored, and the next build would configure again. A value source's own file access is not
 * recorded; its result is, and Gradle obtains it again before reusing an entry, which writes the file
 * again if it has gone and leaves the entry valid, since the result is the same.
 */
private fun Project.sageLintConfig(): File {
    val cacheDir = gradle.startParameter.projectCacheDir ?: File(rootDir, ".gradle")
    val target = File(cacheDir, "sage/sage-lint.xml")
    providers.of(SageLintConfigFile::class.java) { parameters.target.set(target) }.get()
    return target
}

/** Writes SAGE's bundled lint configuration to [Parameters.target] and returns its text. */
internal abstract class SageLintConfigFile : ValueSource<String, SageLintConfigFile.Parameters> {
    interface Parameters : ValueSourceParameters {
        val target: RegularFileProperty
    }

    override fun obtain(): String {
        val text = requireNotNull(SageLintConfigFile::class.java.getResourceAsStream(SAGE_LINT_RESOURCE)) {
            "SAGE's lint configuration $SAGE_LINT_RESOURCE is missing from the build logic"
        }.bufferedReader().use { it.readText() }

        val target = parameters.target.get().asFile
        if (!target.isFile || target.readText() != text) {
            // Projects configure in parallel; write a private copy and move it into place in one step.
            target.parentFile.mkdirs()
            val temporary = File.createTempFile("sage-lint", ".xml", target.parentFile)
            try {
                temporary.writeText(text)
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } finally {
                // Gone after a successful move; left behind only if the write or move threw.
                Files.deleteIfExists(temporary.toPath())
            }
        }
        return text
    }
}

private const val SAGE_LINT_RESOURCE = "/net/sigmabeta/sage/lint/sage-lint.xml"
