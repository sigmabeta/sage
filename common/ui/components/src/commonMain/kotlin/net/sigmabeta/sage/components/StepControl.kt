package net.sigmabeta.sage.components

import net.sigmabeta.sage.appcomm.SageAction

/**
 * One step button on a numeric setting row: the action it dispatches when tapped, whether it is
 * enabled, and its accessibility label.
 */
data class StepControl(
    val action: SageAction,
    val enabled: Boolean = true,
    val contentDescription: String,
)
