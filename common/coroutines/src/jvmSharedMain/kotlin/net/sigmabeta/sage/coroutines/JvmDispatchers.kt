package net.sigmabeta.sage.coroutines

import kotlinx.coroutines.Dispatchers

/**
 * The dispatcher set for JVM-family platforms (Android and desktop): computation on
 * [Dispatchers.Default], blocking disk and network work on [Dispatchers.IO], and `main` on
 * [Dispatchers.Main].
 */
fun SageDispatchers.Companion.jvm(): SageDispatchers = SageDispatchers(
    computation = Dispatchers.Default,
    disk = Dispatchers.IO,
    network = Dispatchers.IO,
    main = Dispatchers.Main
)
