package net.sigmabeta.sage.notif

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.sigmabeta.sage.logging.BluntHatchet
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StorageNotifManagerReentrancyTest {
    /** An immediate dispatcher runs a collector inside the call that changed the state. */
    @Test
    fun `a collector may change notifications from inside an update`() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val manager = createManager(FakeStorage(), scope, BluntHatchet())
        scope.launch {
            manager.notifState.collect { state -> if (1L in state.notifs) manager.removeNotif(1L) }
        }

        val caller = thread(isDaemon = true) { manager.addNotif(notif(1L)) }
        caller.join(TIMEOUT_MS)

        assertFalse(caller.isAlive, "addNotif never returned")
        assertTrue(manager.notifState.value.notifs.isEmpty())
        scope.cancel()
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
