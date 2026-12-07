package net.sigmabeta.sage.plugins.components

import com.android.build.api.dsl.Lint
import org.gradle.api.Project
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
 */
internal fun Project.configureLint(lint: Lint) {
    lint.abortOnError = true
    lint.warningsAsErrors = warningsAsErrors()
    lint.lintConfig = sageLintConfig()
}

/**
 * The bundled lint configuration as a file, since lint reads its configuration only from a file.
 * It is written under the build's project cache directory (`.gradle`) rather than a build directory,
 * so `clean` does not remove it from under a configuration-cached lint task; deleting `.gradle`
 * also drops the configuration cache, so the next build configures again and rewrites it.
 */
private fun Project.sageLintConfig(): File {
    val text = requireNotNull(SageLint::class.java.getResourceAsStream(SAGE_LINT_RESOURCE)) {
        "SAGE's lint configuration $SAGE_LINT_RESOURCE is missing from the build logic"
    }.bufferedReader().use { it.readText() }

    val cacheDir = gradle.startParameter.projectCacheDir ?: File(rootDir, ".gradle")
    val target = File(cacheDir, "sage/sage-lint.xml")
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
    return target
}

private object SageLint

private const val SAGE_LINT_RESOURCE = "/net/sigmabeta/sage/lint/sage-lint.xml"
