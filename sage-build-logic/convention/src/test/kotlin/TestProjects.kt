import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.artifacts.VersionConstraint
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.lang.reflect.Proxy
import java.util.Optional

/**
 * A project with [plugins] applied, in a fresh `git init` repository: what an app's checkout looks like, so the
 * plugins take their normal-clone paths. A project built in a test has no version catalog, and the plugins read
 * versions and libraries from it, so it gets one that answers every version lookup with `1.8.0` (a ktlint version)
 * and every library lookup with a placeholder coordinate.
 */
fun sageTestProject(vararg plugins: String): Project = sageTestProjectIn(directory = null, gitInit = true, *plugins)

/**
 * A project in [directory] (a new temporary one when null), `git init`-ed first when [gitInit] is set, with
 * [plugins] applied.
 */
fun sageTestProjectIn(directory: File?, gitInit: Boolean, vararg plugins: String): Project {
    val builder = ProjectBuilder.builder()
    if (directory != null) builder.withProjectDir(directory)
    return builder.build().also { project ->
        if (gitInit) gitInit(project.projectDir)
        // Not under Gradle's own name, "versionCatalogs": evaluating the project registers that one (empty here).
        // Lookups are by type, and the first registered match wins.
        project.extensions.add(VersionCatalogsExtension::class.java, "sageTestVersionCatalogs", catalog(project, "1.8.0"))
        plugins.forEach { project.pluginManager.apply(it) }
    }
}

/**
 * A child project named [name] under [parent] in [directory], with [plugins] applied and the same placeholder
 * catalog as [sageTestProjectIn].
 */
fun sageTestChildProject(parent: Project, name: String, directory: File, vararg plugins: String): Project =
    ProjectBuilder.builder().withParent(parent).withName(name).withProjectDir(directory).build().also { project ->
        project.extensions.add(VersionCatalogsExtension::class.java, "sageTestVersionCatalogs", catalog(project, "1.8.0"))
        plugins.forEach { project.pluginManager.apply(it) }
    }

private fun gitInit(directory: File) {
    val process = ProcessBuilder("git", "init", "-q").directory(directory).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    check(process.waitFor() == 0) { "git init failed: $output" }
}

private inline fun <reified T> stub(crossinline answer: (String, Array<Any?>?) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        answer(method.name, args)
    } as T

/**
 * A catalog that answers every version lookup with [version] (a ktlint version), and every library lookup with a
 * coordinate named after the alias, at that version. The coordinates are never resolved: a test project only
 * declares them, as `sage.android` does with `kotlin-stdlib`.
 */
private fun catalog(project: Project, version: String): VersionCatalogsExtension {
    val constraint = stub<VersionConstraint> { name, _ -> if (name == "getRequiredVersion") version else "" }
    val catalog = stub<VersionCatalog> { name, args ->
        when (name) {
            "findVersion" -> Optional.of(constraint)
            "findLibrary" -> Optional.of(project.provider { "sage.test:${args?.single()}:$version" })
            else -> null
        }
    }
    return stub { name, _ -> if (name == "named") catalog else null }
}
