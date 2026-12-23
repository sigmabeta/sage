package net.sigmabeta.sage.components

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import net.sigmabeta.sage.appcomm.SageAction

/**
 * One named value on a [LevelBarListModel], measured from the bar's start.
 *
 * Levels overlap rather than add up and are declared in priority order: a higher-priority Level
 * covers a lower-priority one.
 *
 * @property id Stable id, unique within the row and never built from display text.
 * @property label Display text for the Level.
 * @property value The Level's value. Must be finite.
 * @property valueText Display text for the Level's value.
 */
data class Level(
    val id: String,
    val label: String,
    val value: Double,
    val valueText: String,
)

/**
 * A Level Bar row: an optional [title], a bar with one to three overlapping Levels against a
 * shared start and end value, start and end labels, and a legend with each Level's colour, label
 * and value.
 *
 * The row itself is not clickable and has no click action.
 *
 * @property levelBarId Stable id from the caller, unique in the screen and never built from display
 *   text. The row's `dataId` is derived from it.
 * @property levels One to three Levels in priority order, with unique ids and finite values.
 * @property end The bar's end value. Must be finite and above [start].
 * @property start The bar's start value. Must be finite. Defaults to 0.
 * @property startLabel Display text for the bar's start value.
 * @property endLabel Display text for the bar's end value.
 * @property title Optional display text for the row's title.
 * @property barDescription Optional spoken description of the bar, never shown. Read before the
 *   start and end labels.
 * @property hiddenLevelIds The hidden Level ids when the screen's ViewModel owns the hidden
 *   Levels. `null` lets the row own them, starting with every Level shown. Supplied together with
 *   [onToggleLevel]; ids that match no Level are ignored.
 * @property onToggleLevel Builds the action sent when a legend item is tapped while the
 *   ViewModel owns the hidden Levels. Supplied together with [hiddenLevelIds]. Like
 *   [SliderListModel.onValueChange], keep one stable instance so model equality holds.
 */
data class LevelBarListModel(
    val levelBarId: String,
    val levels: ImmutableList<Level>,
    val end: Double,
    val startLabel: String,
    val endLabel: String,
    val start: Double = 0.0,
    val title: String? = null,
    val barDescription: String? = null,
    val hiddenLevelIds: ImmutableSet<String>? = null,
    val onToggleLevel: ((levelId: String) -> SageAction)? = null,
) : ListModel() {
    init {
        require(levels.isNotEmpty() && levels.size <= MAX_LEVELS) {
            "levels must contain one to $MAX_LEVELS Levels: ${levels.size}"
        }
        require(levels.map { it.id }.distinct().size == levels.size) {
            "levels must have unique ids"
        }
        require(start.isFinite()) { "start must be finite: $start" }
        require(end.isFinite()) { "end must be finite: $end" }
        require(end > start) { "end $end must be above start $start" }
        levels.forEach { level ->
            require(level.value.isFinite()) {
                "level ${level.id} value must be finite: ${level.value}"
            }
        }
        require((hiddenLevelIds == null) == (onToggleLevel == null)) {
            "hiddenLevelIds and onToggleLevel must be supplied together"
        }
    }

    override val dataId: Long = levelBarId.hashCode().toLong()
    override val columns = ListModel.COLUMNS_ALL

    private companion object {
        const val MAX_LEVELS = 3
    }
}
