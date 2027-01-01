package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.Icon

/**
 * A list row with a leading glyph, a name and an optional trailing value made of text, a toned
 * icon, or both. It is rendered by `IconNameValueListItem`.
 *
 * [leading] is a SAGE icon, an app glyph looked up by key, or an initial. [caption] is an optional
 * one-line caption under the name; with it the name and caption use the name/caption row's styles
 * and baselines, and the row is taller than the one-line row. An empty caption leaves the row as
 * the one-line row. [value] is optional text capped at 45% of the row's width, [valueIcon] is an
 * optional status icon tinted by its tone. With [SageAction.Noop] the row is not clickable;
 * [active] marks the selected row, which the built-in renderer exposes as selected semantics.
 *
 * [dataId] is the caller's stable id, never derived from the name.
 */
data class IconNameValueListModel(
    override val dataId: Long,
    val name: String,
    val leading: RowGlyph,
    val clickAction: SageAction = SageAction.Noop,
    val value: String = "",
    val valueIcon: ValueIcon? = null,
    val active: Boolean = false,
    val caption: String = "",
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}

/**
 * The leading glyph of an [IconNameValueListModel] or a [StatusCardListModel], rendered by
 * `IconNameValueListItem` and `StatusCard`.
 */
sealed interface RowGlyph {
    /** An entry of SAGE's shared icon registry. */
    data class Registry(val icon: Icon) : RowGlyph

    /**
     * A monochrome vector the app bundles, looked up by [key] through `SageRenderers.appGlyphFor`.
     * An unresolved key falls back to an [Initial] made from the key's first letter.
     */
    data class App(val key: String) : RowGlyph

    /** One character, upper-cased and centred in a 24 dp square. */
    data class Initial(val text: String) : RowGlyph
}

/**
 * A trailing status icon of an [IconNameValueListModel] or a [StatusCardListModel], tinted by
 * [tone].
 */
data class ValueIcon(
    val icon: Icon,
    val tone: StatusTone,
    val contentDescription: String,
) {
    init {
        require(contentDescription.isNotBlank()) {
            "A ValueIcon must carry a content description."
        }
    }
}

/**
 * The tone of an [IconNameValueListModel]'s value icon or a [StatusCardListModel]'s status icon.
 */
enum class StatusTone {
    /** The neutral surface-variant ink. */
    NEUTRAL,

    /** A positive outcome, such as success or ready. */
    POSITIVE,

    /** Something needing attention, such as a warning or a pending state. */
    CAUTION,

    /** A failure or negative outcome. */
    NEGATIVE,

    /** A quiet inactive state, such as disabled or unavailable. */
    MUTED,
}
