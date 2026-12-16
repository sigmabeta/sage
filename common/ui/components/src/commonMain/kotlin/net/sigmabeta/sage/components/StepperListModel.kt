package net.sigmabeta.sage.components

/**
 * A numeric setting row laid out on one line: the setting [name] on the left and, on the right, the
 * [valueText] between [decrease] and [increase] step buttons.
 *
 * The row itself is not clickable: only the enabled step buttons take input.
 *
 * @property settingId Stable id the row's `dataId` is derived from.
 * @property name The label on the left of the row.
 * @property valueText The current value's display text.
 * @property decrease Step button before the value text.
 * @property increase Step button after the value text.
 */
data class StepperListModel(
    val settingId: String,
    val name: String,
    val valueText: String,
    val decrease: StepControl,
    val increase: StepControl,
) : ListModel() {
    override val dataId: Long = settingId.hashCode().toLong()
    override val columns = ListModel.COLUMNS_ALL
}
