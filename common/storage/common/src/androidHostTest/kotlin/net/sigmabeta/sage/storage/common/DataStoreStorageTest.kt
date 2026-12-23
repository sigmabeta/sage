package net.sigmabeta.sage.storage.common

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import net.sigmabeta.sage.coroutines.SageDispatchers
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val testDispatchers = SageDispatchers(
    computation = Dispatchers.Default,
    disk = Dispatchers.IO,
    network = Dispatchers.IO,
    main = Dispatchers.Default,
)

/** A DataStore over a temp file, closed by cancelling its scope so the file can be reopened. */
private class StoreHandle(file: File) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) { file }
}

class DataStoreStorageContractTest : StorageContractTest() {
    private val dir: File = Files.createTempDirectory("datastore-contract").toFile()
    private val file = File(dir, "settings.preferences_pb")
    private val handles = mutableMapOf<Storage, StoreHandle>()

    override val saveVisibleImmediately = false
    override val keySharing = KeySharing.ONE_TYPED_SLOT_READ_OF_OTHER_TYPE_THROWS

    // Each save is launched on the (multi-threaded) disk dispatcher on its own.
    override val sameKeyOrderPreserved = false

    override fun open(): Storage {
        val handle = StoreHandle(file)
        return DataStoreStorage(handle.dataStore, handle.scope, testDispatchers).also { handles[it] = handle }
    }

    override suspend fun close(storage: Storage) {
        handles.remove(storage)?.scope?.coroutineContext?.get(Job)?.cancelAndJoin()
    }

    @AfterTest
    fun cleanUp() {
        handles.values.forEach { it.scope.cancel() }
        dir.deleteRecursively()
    }
}

class DataStoreStorageTest {
    private val dir: File = Files.createTempDirectory("datastore").toFile()
    private val file = File(dir, "settings.preferences_pb")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun aSaveThatFailsIsLoggedAndNeverReachesTheUncaughtExceptionHandler() = runBlocking {
        val uncaught = mutableListOf<Throwable>()
        val scope = CoroutineScope(Job() + CoroutineExceptionHandler { _, failure -> uncaught += failure })
        val lines = ConcurrentLinkedQueue<String>()
        val dataStore = FailingDataStore(IOException("disk full"))
        val storage = DataStoreStorage(dataStore, scope, testDispatchers) { lines += it }

        storage.saveString("theme", "dark")
        storage.saveInt("count", 1)
        scope.coroutineContext[Job]!!.children.toList().joinAll()

        assertEquals(emptyList(), uncaught)
        assertTrue(scope.isActive, "a failed save must not cancel the app's scope")
        assertEquals(
            setOf(
                "Could not save theme to storage: java.io.IOException: disk full",
                "Could not save count to storage: java.io.IOException: disk full",
            ),
            lines.filter { it.startsWith("Could not") }.toSet(),
        )
    }

    @Test
    fun aCancelledSaveIsNotLoggedAsAFailure() = runBlocking {
        val scope = CoroutineScope(Job())
        val lines = ConcurrentLinkedQueue<String>()
        val dataStore = FailingDataStore(CancellationException("closed"))
        val storage = DataStoreStorage(dataStore, scope, testDispatchers) { lines += it }

        storage.saveString("theme", "dark")
        scope.coroutineContext[Job]!!.children.toList().joinAll()

        assertTrue(lines.none { it.startsWith("Could not") }, lines.toString())
    }

    /** A DataStore whose every write fails with [failure]. */
    private class FailingDataStore(private val failure: Exception) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flowOf(emptyPreferences())

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = throw failure
    }

    @Test
    fun readsPreferencesWrittenWithTheAppCopiesKeys() = runBlocking {
        val first = StoreHandle(file)
        first.dataStore.edit {
            it[stringPreferencesKey("theme")] = "dark"
            it[stringPreferencesKey("café:key=x")] = "v\nw"
            it[intPreferencesKey("count")] = 42
        }
        first.scope.coroutineContext[Job]!!.cancelAndJoin()

        val second = StoreHandle(file)
        val storage = DataStoreStorage(second.dataStore, second.scope, testDispatchers)
        assertEquals("dark", storage.savedStringFlow("theme").first())
        assertEquals("v\nw", storage.savedStringFlow("café:key=x").first())
        assertEquals(42, storage.savedIntFlow("count").first())
        second.scope.cancel()
    }

    @Test
    fun savesAreReadableThroughPlainPreferenceKeys() = runBlocking {
        val handle = StoreHandle(file)
        val storage = DataStoreStorage(handle.dataStore, handle.scope, testDispatchers)
        storage.saveString("theme", "dark")
        storage.saveInt("count", 3)
        val prefs = kotlinx.coroutines.withTimeout(10_000) {
            handle.dataStore.data.first {
                it[intPreferencesKey("count")] == 3 && it[stringPreferencesKey("theme")] == "dark"
            }
        }
        assertEquals("dark", prefs[stringPreferencesKey("theme")])
        handle.scope.cancel()
    }

    @Test
    fun theLogReceivesSavesAndLoads() = runBlocking {
        val handle = StoreHandle(file)
        val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
        val storage = DataStoreStorage(handle.dataStore, handle.scope, testDispatchers, log = { lines += it })
        storage.saveString("theme", "dark")
        storage.savedStringFlow("theme").first { it == "dark" }
        handle.scope.cancel()
        assertEquals(true, lines.any { "theme" in it && "dark" in it }, lines.toString())
    }
}
