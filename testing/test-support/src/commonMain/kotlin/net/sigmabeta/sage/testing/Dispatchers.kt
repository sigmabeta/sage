// Every helper here is built on kotlinx-coroutines-test's experimental dispatcher API.
@file:OptIn(ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.testing

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.sigmabeta.sage.coroutines.SageDispatchers

/** A [SageDispatchers] whose four dispatchers are all [dispatcher]. */
fun SageDispatchers.Companion.single(dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher()): SageDispatchers =
    SageDispatchers(
        computation = dispatcher,
        disk = dispatcher,
        network = dispatcher,
        main = dispatcher,
    )

/**
 * Makes [Dispatchers.Main] run on [dispatcher] and returns it. Call from a test's set-up and pair
 * it with [tearDownMainDispatcher]. A plain function, so it works in any test framework.
 */
fun setUpMainDispatcher(dispatcher: TestDispatcher = UnconfinedTestDispatcher()): TestDispatcher {
    Dispatchers.setMain(dispatcher)
    return dispatcher
}

/** Undoes [setUpMainDispatcher]. */
fun tearDownMainDispatcher() {
    Dispatchers.resetMain()
}

/** Runs [block] with [Dispatchers.Main] on [dispatcher], then restores it. */
inline fun <T> withMainDispatcher(
    dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
    block: (TestDispatcher) -> T,
): T {
    setUpMainDispatcher(dispatcher)
    try {
        return block(dispatcher)
    } finally {
        tearDownMainDispatcher()
    }
}
