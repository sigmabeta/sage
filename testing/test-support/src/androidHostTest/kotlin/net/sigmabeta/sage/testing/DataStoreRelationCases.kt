package net.sigmabeta.sage.testing

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.storage.common.DataStoreStorage
import net.sigmabeta.sage.storage.common.Storage
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest

/** The real DataStore backend, so the typed-slot relation and deferred saves are checked against it. */
class DataStoreRelationCases : StorageRelationCases() {
    private val dir: File = Files.createTempDirectory("fake-storage-datastore").toFile()
    private val scopes = mutableMapOf<Storage, CoroutineScope>()

    override val keySharing = KeySharing.ONE_TYPED_SLOT
    override val saveVisibleImmediately = false

    override fun open(): Storage {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "settings.preferences_pb") }
        val dispatchers = SageDispatchers(Dispatchers.Default, Dispatchers.IO, Dispatchers.IO, Dispatchers.Default)
        return DataStoreStorage(dataStore, scope, dispatchers).also { scopes[it] = scope }
    }

    override suspend fun close(storage: Storage) {
        scopes.remove(storage)?.coroutineContext?.get(Job)?.cancelAndJoin()
    }

    @AfterTest
    fun cleanUp() {
        scopes.values.forEach { it.cancel() }
        dir.deleteRecursively()
    }
}
