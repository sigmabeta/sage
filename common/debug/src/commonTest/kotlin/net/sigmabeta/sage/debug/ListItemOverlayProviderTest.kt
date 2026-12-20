package net.sigmabeta.sage.debug

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.settings.DebugSettingsManager
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.single
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ListItemOverlayProviderTest {
    private val overlayKey = "setting.debug.listitem.overlay"
    private val developerKey = "setting.debug.visible"

    @Test
    fun `default is false`() = runTest {
        withProvider(FakeStorage()) { provider, _ ->
            assertFalse(provider.showListItemOverlayFlow.value)
        }
    }

    @Test
    fun `stored overlay true with developer options off stays false`() = runTest {
        withProvider(FakeStorage(mapOf(overlayKey to "true", developerKey to "false"))) { provider, _ ->
            assertFalse(provider.showListItemOverlayFlow.value)
        }
    }

    @Test
    fun `both overlay and developer options on becomes true`() = runTest {
        withProvider(FakeStorage(mapOf(overlayKey to "true", developerKey to "true"))) { provider, _ ->
            assertTrue(provider.showListItemOverlayFlow.value)
        }
    }

    @Test
    fun `turning developer options off clears it while the stored preference stays true`() = runTest {
        val storage = FakeStorage(mapOf(overlayKey to "true", developerKey to "true"))
        withProvider(storage) { provider, manager ->
            assertTrue(provider.showListItemOverlayFlow.value)

            manager.setShouldShowDebug(false)
            testScheduler.advanceUntilIdle()

            assertFalse(provider.showListItemOverlayFlow.value)
            assertTrue(manager.getShouldShowListItemOverlay().first())
        }
    }

    @Test
    fun `turning overlay on and off with developer options on follows the stored value`() = runTest {
        withProvider(FakeStorage(mapOf(developerKey to "true"))) { provider, manager ->
            assertFalse(provider.showListItemOverlayFlow.value)

            manager.setShouldShowListItemOverlay(true)
            testScheduler.advanceUntilIdle()
            assertTrue(provider.showListItemOverlayFlow.value)

            manager.setShouldShowListItemOverlay(false)
            testScheduler.advanceUntilIdle()
            assertFalse(provider.showListItemOverlayFlow.value)
        }
    }

    private suspend fun TestScope.withProvider(
        storage: FakeStorage,
        block: suspend (ListItemOverlayProvider, DebugSettingsManager) -> Unit,
    ) {
        val dispatchers = SageDispatchers.single(UnconfinedTestDispatcher(testScheduler))
        val scope = CoroutineScope(dispatchers.disk)
        try {
            val manager = DebugSettingsManager(storage)
            block(ListItemOverlayProvider(manager, scope, dispatchers), manager)
        } finally {
            scope.cancel()
        }
    }
}
