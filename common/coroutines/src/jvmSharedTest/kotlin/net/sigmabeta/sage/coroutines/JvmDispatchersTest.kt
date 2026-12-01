package net.sigmabeta.sage.coroutines

import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

class JvmDispatchersTest {
    @Test
    fun computationIsDefaultAndBlockingWorkIsIo() {
        val dispatchers = SageDispatchers.jvm()

        assertEquals(Dispatchers.Default, dispatchers.computation)
        assertEquals(Dispatchers.IO, dispatchers.disk)
        assertEquals(Dispatchers.IO, dispatchers.network)
        assertEquals(Dispatchers.Main, dispatchers.main)
    }
}
