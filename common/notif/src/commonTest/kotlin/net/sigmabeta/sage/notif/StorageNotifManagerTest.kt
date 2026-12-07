package net.sigmabeta.sage.notif

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import net.sigmabeta.sage.appcomm.GenericAction
import net.sigmabeta.sage.logging.BluntHatchet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class StorageNotifManagerTest {
    private val hatchet = BluntHatchet()

    private fun TestScope.standardScope() = CoroutineScope(StandardTestDispatcher(testScheduler))

    private fun TestScope.managerOver(storage: FakeStorage) =
        createManager(storage, standardScope(), hatchet)

    private fun TestManager.ids() = notifState.value.notifs.keys

    private fun storedIds(storage: FakeStorage): Set<Long> {
        val raw = assertNotNull(storage.stored)
        return Json.parseToJsonElement(raw).jsonObject.getValue("notifs").jsonObject.keys
            .map { it.toLong() }.toSet()
    }

    // --- Ported from the original manager's tests (same scenarios, same assertions) -----------

    @Test
    fun `add and remove update the state`() = runTest {
        val manager = createManager(FakeStorage(), CoroutineScope(UnconfinedTestDispatcher()), hatchet)

        manager.addNotif(notif(1L))
        assertEquals(setOf(1L), manager.ids())

        manager.removeNotif(1L)
        assertTrue(manager.notifState.value.notifs.isEmpty())
    }

    @Test
    fun `one-time notifications are dropped on the next launch but persistent ones survive`() = runTest {
        val storage = FakeStorage()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

        val beforeRestart = createManager(storage, scope, hatchet)
        beforeRestart.addNotif(notif(1L, isOneTime = true))
        beforeRestart.addNotif(notif(2L, isOneTime = false))

        val afterRestart = createManager(storage, scope, hatchet)
        assertEquals(setOf(2L), afterRestart.ids())
    }

    // --- Stored format ----------------------------------------------------------------------

    @Test
    fun `state written by a manager with only the basic fields is read back as written`() = runTest {
        val storage = FakeStorage(BASIC_FIXTURE)
        val manager = managerOver(storage)
        advanceUntilIdle()

        assertEquals(
            mapOf(
                1L to TestNotif(
                    id = 1L,
                    title = TestTitle.SCAN_FAILED,
                    description = "d1",
                    category = TestCategory.ERROR,
                ),
            ),
            manager.notifState.value.notifs,
        )
    }

    @Test
    fun `state written by a manager with action fields is read back as written`() = runTest {
        val manager = managerOver(FakeStorage(ACTION_FIXTURE))
        advanceUntilIdle()

        assertEquals(
            mapOf(
                1L to TestNotif(
                    id = 1L,
                    title = TestTitle.APP_UPDATE_DEFAULT,
                    description = "d1",
                    category = TestCategory.APP_UPDATE,
                    isOneTime = false,
                    actionLabel = "Update",
                    action = GenericAction(type = "open", argIdOne = 7L, argString = "text"),
                ),
                3L to TestNotif(
                    id = 3L,
                    title = TestTitle.SCAN_FAILED,
                    description = "d3",
                    category = TestCategory.OTHER,
                    actionLabel = "",
                    action = null,
                ),
            ),
            manager.notifState.value.notifs,
        )
    }

    @Test
    fun `keys this version does not know are ignored`() = runTest {
        val storage = FakeStorage(
            """{"extra":1,"notifs":{"1":{"id":1,"title":"SCAN_FAILED","description":"d",""" +
                """"category":"ERROR","later":[1,2]}}}""",
        )
        val manager = managerOver(storage)
        advanceUntilIdle()

        assertEquals(setOf(1L), manager.ids())
    }

    @Test
    fun `the written value is exactly this golden, readable by readers that need the older keys`() = runTest {
        val storage = FakeStorage()
        val manager = managerOver(storage)
        advanceUntilIdle()

        manager.addNotif(notif(1L))
        manager.addNotif(
            notif(2L, isOneTime = true).copy(
                actionLabel = "Go",
                action = GenericAction(type = "open", argIdOne = 7L, argString = "text"),
            ),
        )
        advanceUntilIdle()

        assertEquals(WRITTEN_GOLDEN, storage.stored)

        // A reader whose notif has no default for these keys (the basic shape needs the first
        // four, the action shape needs all six) can decode every written notif.
        val written = Json.parseToJsonElement(assertNotNull(storage.stored)).jsonObject
        val required = listOf("id", "title", "description", "category", "isOneTime", "actionLabel")
        (written.getValue("notifs") as JsonObject).values.forEach { entry ->
            assertTrue(entry.jsonObject.keys.containsAll(required), "missing keys in $entry")
        }
    }

    // --- Startup ----------------------------------------------------------------------------

    @Test
    fun `startup removes one-time notifications from state and from storage`() = runTest {
        val storage = FakeStorage(ONE_TIME_FIXTURE)
        val manager = managerOver(storage)
        advanceUntilIdle()

        assertEquals(setOf(2L), manager.ids())
        assertEquals(setOf(2L), storedIds(storage))
    }

    @Test
    fun `startup writes nothing when there is nothing to clean up`() = runTest {
        val storage = FakeStorage(BASIC_FIXTURE)
        managerOver(storage)
        advanceUntilIdle()

        assertTrue(storage.saves.isEmpty())
    }

    @Test
    fun `a slow first read does not overwrite stored notifications with an empty set`() = runTest {
        val storage = FakeStorage(ONE_TIME_FIXTURE).apply { holdFirstRead = true }
        val manager = managerOver(storage)
        advanceUntilIdle()

        assertTrue(manager.notifState.value.notifs.isEmpty())
        assertTrue(storage.saves.isEmpty())

        storage.releaseFirstRead()
        advanceUntilIdle()

        assertEquals(setOf(2L), manager.ids())
        assertEquals(setOf(2L), storedIds(storage))
    }

    @Test
    fun `an empty first emission followed by data starts empty and does not touch the stored data`() = runTest {
        val storage = FakeStorage(BASIC_FIXTURE).apply { leadingEmissions = listOf(null) }
        val manager = managerOver(storage)
        advanceUntilIdle()

        // The first emission is the load: later emissions are not merged in.
        assertTrue(manager.notifState.value.notifs.isEmpty())
        assertTrue(storage.saves.isEmpty())
        assertEquals(BASIC_FIXTURE, storage.stored)
    }

    @Test
    fun `an add made while loading is kept, merged with the stored notifications, and saved after`() = runTest {
        val storage = FakeStorage(BASIC_FIXTURE).apply { holdFirstRead = true }
        val manager = managerOver(storage)
        advanceUntilIdle()

        manager.addNotif(notif(9L))
        advanceUntilIdle()
        assertEquals(setOf(9L), manager.ids())
        assertTrue(storage.saves.isEmpty(), "nothing may be written before the stored value is read")

        storage.releaseFirstRead()
        advanceUntilIdle()

        assertEquals(setOf(1L, 9L), manager.ids())
        assertEquals(setOf(1L, 9L), storedIds(storage))
    }

    @Test
    fun `a removal made while loading stays removed`() = runTest {
        val storage = FakeStorage(ONE_TIME_FIXTURE).apply { holdFirstRead = true }
        val manager = managerOver(storage)
        advanceUntilIdle()

        manager.removeNotif(2L)
        storage.releaseFirstRead()
        advanceUntilIdle()

        assertTrue(manager.notifState.value.notifs.isEmpty())
        assertEquals(emptySet(), storedIds(storage))
    }

    @Test
    fun `re-adding an id removed while loading keeps the new notification`() = runTest {
        val storage = FakeStorage(ONE_TIME_FIXTURE).apply { holdFirstRead = true }
        val manager = managerOver(storage)
        advanceUntilIdle()

        manager.removeNotif(2L)
        manager.addNotif(notif(2L).copy(description = "again"))
        storage.releaseFirstRead()
        advanceUntilIdle()

        assertEquals("again", manager.notifState.value.notifs.getValue(2L).description)
        assertEquals(setOf(2L), storedIds(storage))
    }

    // --- Quick changes and slow storage -----------------------------------------------------

    @Test
    fun `two quick adds both survive while the first save is not yet visible`() = runTest {
        val storage = FakeStorage().apply { holdSaves = true }
        val manager = managerOver(storage)
        advanceUntilIdle()

        manager.addNotif(notif(1L))
        manager.addNotif(notif(2L))
        advanceUntilIdle()
        assertEquals(setOf(1L, 2L), manager.ids())

        storage.flushSaves()
        advanceUntilIdle()
        assertEquals(setOf(1L, 2L), manager.ids())
        assertEquals(setOf(1L, 2L), storedIds(storage))
    }

    @Test
    fun `two quick adds are stored whole even when saves land against call order`() = runTest {
        val storage = FakeStorage().apply { holdSaves = true }
        val manager = managerOver(storage)
        advanceUntilIdle()

        manager.addNotif(notif(1L))
        manager.addNotif(notif(2L))
        advanceUntilIdle()
        storage.flushSaves(reversed = true)
        advanceUntilIdle()

        assertEquals(setOf(1L, 2L), storedIds(storage))
    }

    @Test
    fun `adding a notification with an existing id replaces it`() = runTest {
        val manager = managerOver(FakeStorage())
        advanceUntilIdle()

        manager.addNotif(notif(1L))
        manager.addNotif(notif(1L).copy(description = "newer"))

        assertEquals("newer", manager.notifState.value.notifs.getValue(1L).description)
    }

    @Test
    fun `removing an id that does not exist changes nothing`() = runTest {
        val storage = FakeStorage(BASIC_FIXTURE)
        val manager = managerOver(storage)
        advanceUntilIdle()

        manager.removeNotif(404L)
        advanceUntilIdle()

        assertEquals(setOf(1L), manager.ids())
        assertTrue(storage.saves.isEmpty())
    }

    // --- Failures ---------------------------------------------------------------------------

    @Test
    fun `a failing read is logged, the manager works in memory and later saves`() = runTest {
        val storage = FakeStorage(BASIC_FIXTURE).apply { failReads = true }
        val manager = managerOver(storage)
        advanceUntilIdle()

        assertTrue(manager.notifState.value.notifs.isEmpty())
        assertTrue(hatchet.recentErrors.isNotEmpty())
        assertTrue(storage.saves.isEmpty())

        manager.addNotif(notif(5L))
        advanceUntilIdle()

        assertEquals(setOf(5L), manager.ids())
        assertEquals(setOf(5L), storedIds(storage))
    }

    @Test
    fun `a failing save is logged, keeps the state, and the next change saves again`() = runTest {
        val storage = FakeStorage().apply { failSaves = true }
        val manager = managerOver(storage)
        advanceUntilIdle()

        manager.addNotif(notif(1L))
        advanceUntilIdle()

        assertEquals(setOf(1L), manager.ids())
        assertTrue(hatchet.recentErrors.isNotEmpty())
        assertFalse(storage.stored != null)

        storage.failSaves = false
        manager.addNotif(notif(2L))
        advanceUntilIdle()

        assertEquals(setOf(1L, 2L), storedIds(storage))
    }

    @Test
    fun `stored data that cannot be decoded starts empty and is left alone until the next change`() = runTest {
        val storage = FakeStorage("not json at all")
        val manager = managerOver(storage)
        advanceUntilIdle()

        assertTrue(manager.notifState.value.notifs.isEmpty())
        assertTrue(hatchet.recentErrors.isNotEmpty())
        assertTrue(storage.saves.isEmpty())
        assertEquals("not json at all", storage.stored)

        manager.addNotif(notif(1L))
        advanceUntilIdle()

        assertEquals(setOf(1L), storedIds(storage))
    }

    @Test
    fun `a stored value with an unknown category is treated as undecodable`() = runTest {
        val storage = FakeStorage(
            """{"notifs":{"1":{"id":1,"title":"SCAN_FAILED","description":"d","category":"FUTURE"}}}""",
        )
        val manager = managerOver(storage)
        advanceUntilIdle()

        assertTrue(manager.notifState.value.notifs.isEmpty())
        assertTrue(storage.saves.isEmpty())
    }

    private companion object {
        const val BASIC_FIXTURE =
            """{"notifs":{"1":{"id":1,"title":"SCAN_FAILED","description":"d1","category":"ERROR"}}}"""

        const val ONE_TIME_FIXTURE =
            """{"notifs":{"1":{"id":1,"title":"SCAN_FAILED","description":"d1","category":"ERROR",""" +
                """"isOneTime":true},""" +
                """"2":{"id":2,"title":"INSECURE_ORIGIN","description":"d2","category":"INFO"}}}"""

        const val ACTION_FIXTURE =
            """{"notifs":{"1":{"id":1,"title":"APP_UPDATE_DEFAULT","description":"d1","actionLabel":"Update",""" +
                """"category":"APP_UPDATE","isOneTime":false,""" +
                """"action":{"type":"open","argIdOne":7,"argString":"text"}},""" +
                """"3":{"id":3,"title":"SCAN_FAILED","description":"d3","actionLabel":"","category":"OTHER",""" +
                """"isOneTime":false}}}"""

        const val WRITTEN_GOLDEN =
            """{"notifs":{"1":{"id":1,"title":"SCAN_FAILED","description":"n1","category":"ERROR",""" +
                """"isOneTime":false,"actionLabel":"","action":null},""" +
                """"2":{"id":2,"title":"SCAN_FAILED","description":"n2","category":"ERROR","isOneTime":true,""" +
                """"actionLabel":"Go","action":{"type":"open","argIdOne":7,"argIdTwo":null,"argString":"text"}}}}"""
    }
}
