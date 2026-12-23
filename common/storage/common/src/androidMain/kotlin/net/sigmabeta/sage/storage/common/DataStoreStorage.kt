package net.sigmabeta.sage.storage.common

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.sigmabeta.sage.coroutines.SageDispatchers

/**
 * A [Storage] over a Preferences [DataStore], for Android.
 *
 * Saves are launched on [SageDispatchers.disk] in [scope] and are not visible in a flow until the
 * DataStore has written them. Reads are the DataStore's own flow, mapped per key. The caller
 * creates the DataStore (its file name is the caller's data contract); do not make it a separate
 * graph binding, construct it where this class is constructed. [log] gets one line per save and
 * per read, with the value.
 *
 * A save that fails (a full disk) is logged and dropped: nobody waits for it, so thrown it would reach
 * the uncaught-exception handler and end the app. The flows keep the old value.
 */
class DataStoreStorage(
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val dispatchers: SageDispatchers,
    private val log: (String) -> Unit = {},
) : Storage {
    override fun saveString(key: String, value: String) {
        scope.launch(dispatchers.disk) {
            log("Saving string to storage: $key -> $value")
            save(key) { it[stringPreferencesKey(key)] = value }
        }
    }

    override fun savedStringFlow(key: String): Flow<String?> = dataStore.data.map {
        it[stringPreferencesKey(key)].also { value -> log("Loading from storage: $key -> $value") }
    }

    override fun saveInt(key: String, value: Int) {
        scope.launch(dispatchers.disk) {
            log("Saving integer to storage: $key -> $value")
            save(key) { it[intPreferencesKey(key)] = value }
        }
    }

    override fun savedIntFlow(key: String): Flow<Int?> = dataStore.data.map {
        it[intPreferencesKey(key)].also { value -> log("Loading from storage: $key -> $value") }
    }

    @Suppress("TooGenericExceptionCaught") // DataStore passes on whatever its serializer or file system throws
    private suspend fun save(key: String, change: (MutablePreferences) -> Unit) {
        try {
            dataStore.edit(change)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            log("Could not save $key to storage: $failure")
        }
    }
}
