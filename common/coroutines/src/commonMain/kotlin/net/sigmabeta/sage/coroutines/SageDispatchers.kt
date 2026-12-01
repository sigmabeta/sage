package net.sigmabeta.sage.coroutines

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

data class SageDispatchers(
    val computation: CoroutineDispatcher,
    val disk: CoroutineDispatcher,
    val network: CoroutineDispatcher,
    val main: CoroutineDispatcher
) {
    companion object {
        /**
         * For platforms with no blocking IO pool (the browser): computation, disk and network all
         * run on [Dispatchers.Default], and `main` is [Dispatchers.Main].
         */
        fun allDefault(): SageDispatchers = SageDispatchers(
            computation = Dispatchers.Default,
            disk = Dispatchers.Default,
            network = Dispatchers.Default,
            main = Dispatchers.Main
        )
    }
}
