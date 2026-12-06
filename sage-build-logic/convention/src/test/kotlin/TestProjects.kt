import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.artifacts.VersionConstraint
import org.gradle.testfixtures.ProjectBuilder
import java.lang.reflect.Proxy
import java.util.Optional

/**
 * A project with [plugins] applied. A project built in a test has no version catalog, and the plugins read
 * versions from it, so it gets one that answers every version lookup with `1.8.0` (a ktlint version).
 */
fun sageTestProject(vararg plugins: String): Project =
    ProjectBuilder.builder().build().also { project ->
        project.extensions.add(VersionCatalogsExtension::class.java, "versionCatalogs", catalogWithKtlint("1.8.0"))
        plugins.forEach { project.pluginManager.apply(it) }
    }

private inline fun <reified T> stub(crossinline answer: (String, Array<Any?>?) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        answer(method.name, args)
    } as T

private fun catalogWithKtlint(version: String): VersionCatalogsExtension {
    val constraint = stub<VersionConstraint> { name, _ -> if (name == "getRequiredVersion") version else "" }
    val catalog = stub<VersionCatalog> { name, _ -> if (name == "findVersion") Optional.of(constraint) else null }
    return stub { name, _ -> if (name == "named") catalog else null }
}
