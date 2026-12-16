package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * A numeric setting row with a label line above a Material 3 slider.
 *
 * The label line shows the setting [name] on the left and, on the right, an optional [valueText]
 * between optional [decrease] and [increase] step buttons. The row itself is not clickable: only
 * the slider and the enabled step buttons take input.
 *
 * [onValueChange] builds the action dispatched for each value the slider reports while it moves.
 * Because it is a function field, this data class compares it by reference; a screen that rebuilds
 * its items should keep one stable function instance — a member reference or a `val` held by the
 * screen's state owner (e.g. a ViewModel) — so equality stays stable.
 *
 * @property settingId Stable id the row's `dataId` is derived from.
 * @property name The label on the left of the label line.
 * @property value Current slider value.
 * @property valueRange Slider range, inclusive on both ends. Its start must not exceed its
 *   `endInclusive`.
 * @property onValueChange Builds the action dispatched when the slider's value changes.
 * @property sliderContentDescription Accessibility description of the slider's action (for
 *   example, "Adjust volume"), not a repeat of [name].
 * @property valueText Optional display text for the current value, shown on the right of the label
 *   line.
 * @property steps Number of discrete values between the range's endpoints, as Material's `steps`.
 *   Must not be negative.
 * @property decrease Optional step button before the value text.
 * @property increase Optional step button after the value text.
 * @property onValueChangeFinished Dispatched when the user finishes moving the slider.
 */
data class SliderListModel(
    val settingId: String,
    val name: String,
    val value: Float,
    val valueRange: ClosedFloatingPointRange<Float>,
    val onValueChange: (Float) -> SageAction,
    val sliderContentDescription: String,
    val valueText: String? = null,
    val steps: Int = 0,
    val decrease: StepControl? = null,
    val increase: StepControl? = null,
    val onValueChangeFinished: SageAction = SageAction.Noop,
) : ListModel() {
    init {
        require(steps >= 0) { "steps must not be negative: $steps" }
        require(valueRange.start <= valueRange.endInclusive) {
            "valueRange start ${valueRange.start} must not exceed endInclusive ${valueRange.endInclusive}"
        }
    }

    override val dataId: Long = settingId.hashCode().toLong()
    override val columns = ListModel.COLUMNS_ALL
}
