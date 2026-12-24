package net.sigmabeta.sage.plugins.components

import org.gradle.api.Project
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.distribution.DistributionContainer
import org.gradle.api.distribution.plugins.DistributionPlugin
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.application.CreateStartScripts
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
 * Each jar of such a group is installed as `<group>-<file name>`, and the start script uses the same names. All of
 * them are kept, in class path order, so this never has to know which one matters, as dropping duplicates would. A jar
 * whose name is its own keeps it.
 *
 * Jars from neither a module nor a project have nothing to be named after, so a clash between those still fails.
 */
internal fun Project.configureInstalledJarNames() {
    pluginManager.withPlugin("application") {
        val newNames: Provider<Map<File, String>> = configurations.named("runtimeClasspath")
            .flatMap { it.incoming.artifacts.resolvedArtifacts }
            .map { artifacts -> namesForClashingJars(artifacts.associate { it.file to it.id.componentIdentifier }) }

        extensions.getByType<DistributionContainer>().named(DistributionPlugin.MAIN_DISTRIBUTION_NAME) {
            contents {
                eachFile { newNames.get()[file]?.let { name = it } }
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
        }
    }
}

private fun File.withName(names: Map<File, String>): File = names[this]?.let(::resolveSibling) ?: this

/** The new name of each of [jars] whose file name another one has too. */
private fun namesForClashingJars(jars: Map<File, ComponentIdentifier>): Map<File, String> =
    jars.entries.groupBy { it.key.name }.values.filter { it.size > 1 }.flatten()
        .mapNotNull { (jar, component) -> component.prefix()?.let { jar to "$it-${jar.name}" } }
        .toMap()

private fun ComponentIdentifier.prefix(): String? = when (this) {
    is ModuleComponentIdentifier -> group
    is ProjectComponentIdentifier -> projectPath.trim(':').replace(':', '-').ifEmpty { projectName }
    else -> null
}
