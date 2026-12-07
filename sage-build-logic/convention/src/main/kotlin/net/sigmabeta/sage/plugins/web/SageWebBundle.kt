package net.sigmabeta.sage.plugins.web

import org.gradle.api.Project
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.Usage

/**
 * How a browser app hands its bundle to a server, without the server reaching into the app project:
 * the app exposes each bundle as a consumable variant and the server resolves it through a project
 * dependency. Gradle then orders the tasks itself, which is what keeps the pair safe under isolated
 * projects and the configuration cache.
 */
object SageWebBundle {
    /** The `Usage` of a bundle variant, so that it never matches a library variant. */
    const val USAGE = "sage-web-bundle"

    /** Which bundle a variant carries: [PRODUCTION] or [DEVELOPMENT]. */
    val FLAVOUR: Attribute<String> = Attribute.of("net.sigmabeta.sage.web.bundle.flavour", String::class.java)

    const val PRODUCTION = "production"
    const val DEVELOPMENT = "development"

    /** Every flavour. */
    val FLAVOURS: List<String> = listOf(PRODUCTION, DEVELOPMENT)

    /** The consumable configuration of the browser app that carries the bundle of [flavour]. */
    fun elementsName(flavour: String): String = "${flavour}WebBundleElements"

    /** The resolvable configuration of the server that resolves the bundle of [flavour]. */
    fun classpathName(flavour: String): String = "${flavour}WebBundle"

    /** The distribution task of the browser app that builds the bundle of [flavour]. */
    fun distributionTask(flavour: String): String = when (flavour) {
        PRODUCTION -> "jsBrowserDistribution"
        DEVELOPMENT -> "jsBrowserDevelopmentExecutableDistribution"
        else -> error("Unknown web bundle flavour: $flavour")
    }

    /** Where the browser app's distribution task puts the bundle of [flavour], under its build directory. */
    fun distributionDirectory(flavour: String): String = when (flavour) {
        PRODUCTION -> "dist/js/productionExecutable"
        DEVELOPMENT -> "dist/js/developmentExecutable"
        else -> error("Unknown web bundle flavour: $flavour")
    }

    internal fun usage(project: Project): Usage = project.objects.named(Usage::class.java, USAGE)
}
