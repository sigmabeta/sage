package net.sigmabeta.sage.notif

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage

const val KEY = "test.notifs"

@Serializable
enum class TestTitle { SCAN_FAILED, INSECURE_ORIGIN, APP_UPDATE_DEFAULT }

@Serializable
enum class TestCategory { ERROR, INFO, APP_UPDATE, OTHER }

typealias TestNotif = Notif<TestTitle, TestCategory>
typealias TestManager = NotifManager<TestTitle, TestCategory>

fun notif(id: Long, isOneTime: Boolean = false) = TestNotif(
    id = id,
    title = TestTitle.SCAN_FAILED,
    description = "n$id",
    category = TestCategory.ERROR,
    isOneTime = isOneTime,
)

/** Builds the manager the tests drive. Every test goes through this, so it is the one seam. */
fun createManager(storage: Storage, scope: CoroutineScope, hatchet: Hatchet): TestManager =
    StorageNotifManager(
        storage = storage,
        scope = scope,
        hatchet = hatchet,
        storageKey = KEY,
        titleSerializer = TestTitle.serializer(),
        categorySerializer = TestCategory.serializer(),
    )

/**
 * A [Storage] whose awkward behaviours are switches: the first read can be held back, saves can
 * become visible only when [flushSaves] is called (and in either order), and reads or saves can
 * fail. It records every save.
 */
class FakeStorage(initial: String? = null) : Storage {
    private val strings = mutableMapOf<String, MutableStateFlow<String?>>()
    private val pending = mutableListOf<Pair<String, String>>()
    private val readGate = CompletableDeferred<Unit>()

    var holdFirstRead = false
    var holdSaves = false
    var failReads = false
    var failSaves = false

    /** Every value passed to [saveString] for [KEY], in call order, whether visible yet or not. */
    val saves = mutableListOf<String>()

    /** Values emitted before the real value, to model a backend that starts with something else. */
    var leadingEmissions: List<String?> = emptyList()

    init {
        if (initial != null) flowFor(KEY).value = initial
    }

    val stored: String? get() = flowFor(KEY).value

    fun releaseFirstRead() = readGate.complete(Unit)

    /** Makes held saves visible. [reversed] lands them against call order, as DataStore may. */
    fun flushSaves(reversed: Boolean = false) {
        val batch = if (reversed) pending.reversed() else pending.toList()
        pending.clear()
        batch.forEach { (key, value) -> flowFor(key).value = value }
    }

    override fun saveString(key: String, value: String) {
        if (failSaves) error("save failed")
        if (key == KEY) saves += value
        if (holdSaves) pending += key to value else flowFor(key).value = value
    }

    override fun savedStringFlow(key: String): Flow<String?> = flow {
        if (failReads) error("read failed")
        if (holdFirstRead) readGate.await()
        leadingEmissions.forEach { emit(it) }
        emitAll(flowFor(key).asStateFlow())
    }

    override fun saveInt(key: String, value: Int) = error("not used")

    override fun savedIntFlow(key: String): Flow<Int?> = error("not used")

    private fun flowFor(key: String) = strings.getOrPut(key) { MutableStateFlow(null) }
}
