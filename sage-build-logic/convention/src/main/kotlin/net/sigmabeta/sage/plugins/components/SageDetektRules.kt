package net.sigmabeta.sage.plugins.components

/** One file in the ordered detekt config. detekt gives the last file the highest priority, property by property. */
internal enum class DetektConfigLayer {
    /** The rule set SAGE ships ([SageDetektRules]). */
    Shared,

    /** The consuming app's own `detekt-config.yml` in its root directory. */
    App,
}

/** How a module's detekt is set up: which files are layered, and whether detekt's own defaults sit below them. */
internal data class DetektSetup(
    val layers: List<DetektConfigLayer>,
    val buildUponDefaultConfig: Boolean,
)

/**
 * Chooses the detekt setup from the `sage.detekt.sharedRules` Gradle property.
 *
 * Without it (anything but `true`) detekt keeps the setup it always had: the app's file alone, with no
 * defaults beneath it, so bumping SAGE changes no app's findings. With it, the app's file is an override
 * of SAGE's shared rules, which sit on detekt's defaults. The app's file comes last because detekt gives the
 * last config file the highest priority.
 */
internal fun detektSetup(sharedRules: String?): DetektSetup =
    if (sharedRules.toBoolean()) {
        DetektSetup(listOf(DetektConfigLayer.Shared, DetektConfigLayer.App), buildUponDefaultConfig = true)
    } else {
        DetektSetup(listOf(DetektConfigLayer.App), buildUponDefaultConfig = false)
    }

/** The rule set SAGE ships for detekt, bundled with the build logic as a resource. */
internal object SageDetektRules {
    const val RESOURCE = "/net/sigmabeta/sage/detekt/sage-detekt-config.yml"
    const val MISSING = "SAGE's detekt rule set is missing from the build logic"

    fun text(): String = bundledResourceText(RESOURCE, MISSING)
}
