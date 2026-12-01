import org.gradle.api.Project

/** How a convention plugin refers to a SAGE module: see [Project.sageModule]. */
sealed interface SageModuleNotation {
    /** The module, as a project of SAGE's own build. */
    data class ProjectPath(val path: String) : SageModuleNotation

    /** The module, as the coordinate a build that includes SAGE substitutes. */
    data class Coordinate(val notation: String) : SageModuleNotation
}

/** Which of the two forms a SAGE module at [path] takes, depending on whether the build is SAGE's own. */
fun sageModuleNotation(insideSage: Boolean, path: String): SageModuleNotation =
    if (insideSage) {
        SageModuleNotation.ProjectPath(path)
    } else {
        SageModuleNotation.Coordinate("net.sigmabeta.sage:${path.substringAfterLast(":")}")
    }

/**
 * A SAGE module at [path] as a dependency notation. In SAGE's own build it is the project; a build
 * that includes SAGE substitutes the external coordinate, so a module of that build keeps the
 * coordinate, which resolves in both. Reads only the root project's name, through `isolated`, so
 * it is safe under isolated projects and the configuration cache.
 */
fun Project.sageModule(path: String): Any =
    when (val notation = sageModuleNotation(isolated.rootProject.name == "SAGE", path)) {
        is SageModuleNotation.ProjectPath -> dependencies.project(mapOf("path" to notation.path))
        is SageModuleNotation.Coordinate -> notation.notation
    }
