package net.sigmabeta.sage.components

/** The colour pair a label uses, supplied by the renderer from the current theme. */
enum class LabelTone {
    /** A changed or active fact: the primary container colours. */
    HIGHLIGHT,

    /** A nearby alternative, such as the closest version: the tertiary container colours. */
    NOTICE,

    /** A neutral fact, such as a scale percentage: the surface container colours. */
    NEUTRAL,
}

/** One short label on an [ImageCardListModel], drawn as a tag in [tone]. */
data class ImageCardLabel(
    val text: String,
    val tone: LabelTone,
)
