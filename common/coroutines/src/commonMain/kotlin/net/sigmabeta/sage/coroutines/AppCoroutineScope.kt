package net.sigmabeta.sage.coroutines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/**
 * Builds the app-lifetime scope. It runs on [SageDispatchers.computation] and has a
 * [SupervisorJob], so one failing child does not cancel the scope or its siblings.
 */
fun appCoroutineScope(dispatchers: SageDispatchers): CoroutineScope =
    CoroutineScope(SupervisorJob() + dispatchers.computation)
