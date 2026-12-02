package net.sigmabeta.sage.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.PendingSave
import net.sigmabeta.sage.testing.SaveVisibility
import kotlin.test.Test
import kotlin.test.assertEquals

/** A manager opened over a storage, narrowed to one boolean setting. */
private class Setting(val read: () -> Flow<Boolean>, val write: (Boolean) -> Unit)

/** One boolean setting: its stored key, its default, and how to reach it through a manager. */
private class BooleanCase(
    val name: String,
    val key: String,
    val default: Boolean,
    val open: (Storage) -> Setting,
)

private fun debug(
    name: String,
    key: String,
    read: (DebugSettingsManager) -> Flow<Boolean>,
    write: (DebugSettingsManager, Boolean) -> Unit,
) = BooleanCase(name, key, false) { storage ->
    val manager = DebugSettingsManager(storage)
    Setting({ read(manager) }, { write(manager, it) })
}

private fun general(
    name: String,
    key: String,
    read: (GeneralSettingsManager) -> Flow<Boolean>,
    write: (GeneralSettingsManager, Boolean) -> Unit,
) = BooleanCase(name, key, true) { storage ->
    val manager = GeneralSettingsManager(storage)
    Setting({ read(manager) }, { write(manager, it) })
}

private val cases = listOf(
    debug("show debug", "setting.debug.visible", { it.getShouldShowDebug() }, { m, v -> m.setShouldShowDebug(v) }),
    debug("fake api", "setting.debug.fake", { it.getShouldUseFakeApi() }, { m, v -> m.setShouldUseFakeApi(v) }),
    debug("delay", "setting.debug.delay", { it.getShouldDelay() }, { m, v -> m.setShouldDelay(v) }),
    debug(
        "snackbars",
        "setting.debug.nav.snackbars",
        { it.getShouldShowSnackbars() },
        { m, v -> m.setShouldShowSnackbars(v) },
    ),
    debug(
        "render overlay",
        "setting.debug.render.overlay",
        { it.getShouldShowRenderOverlay() },
        { m, v -> m.setShouldShowRenderOverlay(v) },
    ),
    general("keep screen on", "setting.general.screen", { it.getKeepScreenOn() }, { m, v -> m.setKeepScreenOn(v) }),
    general(
        "needs auto migrate",
        "setting.general.automigrate",
        { it.getNeedsAutoMigrate() },
        { m, v -> m.setNeedsAutoMigrate(v) },
    ),
)

class SettingsManagersTest {
    @Test
    fun `a missing value reads as the default`() = runTest {
        cases.forEach { case -> assertEquals(case.default, read(case, emptyMap()), case.name) }
    }

    @Test
    fun `a stored true or false reads back`() = runTest {
        cases.forEach { case ->
            assertEquals(true, read(case, mapOf(case.key to "true")), case.name)
            assertEquals(false, read(case, mapOf(case.key to "false")), case.name)
        }
    }

    @Test
    fun `an unrecognised stored value reads as the default`() = runTest {
        cases.forEach { case ->
            listOf("TRUE", "False", "yes", "1", "", " true").forEach { text ->
                assertEquals(case.default, read(case, mapOf(case.key to text)), "${case.name}: '$text'")
            }
        }
    }

    @Test
    fun `a write stores lowercase text under the key and nothing else`() {
        cases.forEach { case ->
            listOf(true, false).forEach { value ->
                val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
                case.open(storage).write(value)
                assertEquals(listOf(PendingSave(case.key, value.toString())), storage.pendingSaves, case.name)
            }
        }
    }

    @Test
    fun `a write is seen by the flow`() = runTest {
        cases.forEach { case ->
            val storage = FakeStorage()
            val setting = case.open(storage)
            setting.write(!case.default)
            assertEquals(!case.default, setting.read().first(), case.name)
        }
    }

    private suspend fun read(case: BooleanCase, stored: Map<String, String>): Boolean =
        case.open(FakeStorage(stored)).read().first()
}
