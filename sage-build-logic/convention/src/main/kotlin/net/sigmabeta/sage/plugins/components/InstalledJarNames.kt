package net.sigmabeta.sage.plugins.components

import org.gradle.api.Project
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.distribution.DistributionContainer
import org.gradle.api.distribution.plugins.DistributionPlugin
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.application.CreateStartScripts
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import java.io.File

/**
 * Lets a program made with the `application` plugin install when jars on its runtime class path share a file name:
 * `installDist`, `distZip` and `distTar` put every jar in one `lib/` folder, and Gradle fails on the second.
 *
 * Compose Multiplatform has such pairs. `org.jetbrains.compose.runtime:runtime-desktop` holds no classes and depends
 * on `androidx.compose.runtime:runtime-desktop`, which has them, and both jars are `runtime-desktop-<version>.jar`.
 *
 * Each dependency's jar in such a group is installed as `<group>-<file name>` (a project's path stands in for the
 * group), and the start script uses the same names. None is dropped, so this never has to know which one matters. A
 * jar whose name is its own keeps it, and so does the program's own jar.
 *
 * What this can't name apart, or a start script that lacks the new names, fails the build: with a
 * `duplicatesStrategy` that excludes, either would otherwise make a program that is missing jars.
 */
internal fun Project.configureInstalledJarNames() {
    pluginManager.withPlugin("application") {
        val programJar = tasks.named<AbstractArchiveTask>("jar").flatMap { it.archiveFileName }
        val newNames: Provider<Map<File, String>> = configurations.named("runtimeClasspath")
            .flatMap { it.incoming.artifacts.resolvedArtifacts }
            .zip(programJar) { artifacts, program ->
                namesForClashingJars(artifacts.associate { it.file to it.id.componentIdentifier }, program)
            }

        extensions.getByType<DistributionContainer>().named(DistributionPlugin.MAIN_DISTRIBUTION_NAME) {
            contents {
                eachFile {
                    // An archive has a folder of its own above lib/.
                    if (relativePath.parent?.lastName == "lib") newNames.get()[file]?.let { name = it }
                }
            }
        }
        // The names come from more than the files, which are all the tasks compare.
        listOf("installDist", "distZip", "distTar").forEach { task ->
            tasks.named(task) {
                inputs.property("sageInstalledJarNames", newNames.map { it.values.sorted() })
            }
        }
        tasks.named<CreateStartScripts>("startScripts") {
            // The script takes only the file names from its class path, so the renamed files need not exist.
            classpath = classpath?.let { original ->
                files(original.elements.zip(newNames) { jars, names -> jars.map { it.asFile.withName(names) } })
            }
            doLast { checkNamesIn((this as CreateStartScripts).unixScript, newNames.get().values) }
        }
    }
}

private fun File.withName(names: Map<File, String>): File = names[this]?.let(::resolveSibling) ?: this

/**
 * Fails when [script] lacks one of [jars]: the module replaced `startScripts.classpath`, or it sets
 * `application.mainModule`, and then Gradle leaves out class path entries that don't exist.
 */
private fun checkNamesIn(script: File, jars: Collection<String>) {
    val text = script.readText()
    val missing = jars.filterNot { "/$it" in text }
    check(missing.isEmpty()) {
        "The start script leaves out ${missing.joinToString()}. Jars that share a file name are installed under these " +
            "names, which sage.jvm sets in startScripts.classpath: add to that class path rather than replace it, " +
            "and don't set application.mainModule, which isn't supported with such jars."
    }
}

/** The new name of each of [jars] whose file name another one, or the [program]'s own jar, has too. */
private fun namesForClashingJars(jars: Map<File, ComponentIdentifier>, program: String): Map<File, String> {
    val counts = (jars.keys.map { it.name } + program).groupingBy { it }.eachCount()
    val newNames = jars.filterKeys { counts.getValue(it.name) > 1 }
        .mapNotNull { (jar, component) -> component.prefix()?.let { jar to "$it-${jar.name}" } }
        .toMap()

    (jars.keys.map { newNames[it] ?: it.name } + program).groupBy { it }.forEach { (name, same) ->
        check(same.size == 1) {
            "Several jars would be installed as lib/$name: " +
                jars.keys.filter { (newNames[it] ?: it.name) == name }.joinToString() +
                (if (name == program) " and the program's own jar" else "") + ". Rename one, or leave it out."
        }
    }
    return newNames
}

private fun ComponentIdentifier.prefix(): String? = when (this) {
    is ModuleComponentIdentifier -> group
    // Unique in the whole build, where projectPath is unique only in the project's own, included or not.
    is ProjectComponentIdentifier -> buildTreePath.trim(':').replace(':', '-').ifEmpty { projectName }
    else -> null
}
