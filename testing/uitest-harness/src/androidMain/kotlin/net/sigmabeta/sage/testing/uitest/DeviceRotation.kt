package net.sigmabeta.sage.testing.uitest

import android.provider.Settings
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.Result
import org.junit.runner.notification.RunListener

/** In the global table: it outlives the test process and an uninstall of the test app. */
private const val NOTE_SETTING = "sage_uitest_own_rotation"

/** The one lock of this process, which its specs share. */
internal val deviceRotationLock = RotationLock(DeviceRotation)

/** Reads in this process, which is cheap enough for every spec, and writes through the shell, which may. */
internal object DeviceRotation : PhoneRotation {
    override fun read() = RotationSettings(
        autoRotate = readSystemSetting(Settings.System.ACCELEROMETER_ROTATION),
        userRotation = readSystemSetting(Settings.System.USER_ROTATION),
    )

    /** Tries both, even if the first fails. */
    override fun write(settings: RotationSettings) {
        val user = runCatching<Unit> {
            writeSetting("system", Settings.System.USER_ROTATION, settings.userRotation)
        }
        val auto = runCatching<Unit> {
            writeSetting("system", Settings.System.ACCELEROMETER_ROTATION, settings.autoRotate)
        }
        val failure = user.exceptionOrNull()
        if (failure != null) {
            auto.exceptionOrNull()?.takeIf { it !== failure }?.let(failure::addSuppressed)
            throw failure
        }
        auto.getOrThrow()
    }

    override fun readNote(): String? =
        shellCommand("settings get global $NOTE_SETTING").takeIf { it.isNotEmpty() && it != "null" }

    override fun writeNote(note: String?) = writeSetting("global", NOTE_SETTING, note)
}

/**
 * Gives the phone its own rotation back when the run ends, whether its specs passed or failed.
 *
 * AndroidJUnitRunner finds it through this module's `META-INF/services`, so a consumer declares nothing.
 */
internal class RotationRestorer : RunListener() {
    override fun testRunFinished(result: Result) = deviceRotationLock.restore()
}

/** Reads a system setting, treating blank as absent. */
private fun readSystemSetting(key: String): String? {
    val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
    return Settings.System.getString(resolver, key)?.takeIf { it.isNotEmpty() }
}

/** Writes a setting, or deletes it when [value] is null. */
private fun writeSetting(table: String, key: String, value: String?) {
    shellCommand(if (value == null) "settings delete $table $key" else "settings put $table $key $value")
}
