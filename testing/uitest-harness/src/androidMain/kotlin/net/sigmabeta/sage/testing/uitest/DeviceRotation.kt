package net.sigmabeta.sage.testing.uitest

import android.os.Process
import android.provider.Settings
import androidx.test.platform.app.InstrumentationRegistry

/** In the global table: it outlives the test process and an uninstall of the test app. */
private const val NOTE_SETTING = "sage_uitest_own_rotation"

/** The one lock of this process, which its specs share. */
internal val deviceRotationLock = RotationLock(DeviceRotation)

/** Reads in this process, which is cheap enough for every spec, and writes through the shell, which may. */
internal object DeviceRotation : PhoneRotation {
    override fun read() = RotationSettings(
        autoRotate = readSystemSetting(AUTO_ROTATE_SETTING),
        userRotation = readSystemSetting(USER_ROTATION_SETTING),
    )

    override fun write(settings: RotationSettings) {
        writeSystemSetting(USER_ROTATION_SETTING, settings.userRotation)
        writeSystemSetting(AUTO_ROTATE_SETTING, settings.autoRotate)
    }

    override fun readNote(): RotationSettings? = parseRotationNote(shellCommand("settings get global $NOTE_SETTING"))

    override fun restoreWhenProcessEnds(own: RotationSettings) =
        arrangeRestore(own, "/proc/${Process.myPid()}", NOTE_SETTING)

    fun arrangeRestore(own: RotationSettings, processDir: String, noteKey: String) {
        val answer = shellCommand(rotationRestoreCommand(own, processDir, noteKey))
        check(answer == RESTORE_ARRANGED) {
            "Cannot lock the phone's rotation: its shell did not arrange to restore it, but answered '$answer'"
        }
    }
}

/** Reads a system setting, treating blank as absent. */
private fun readSystemSetting(key: String): String? {
    val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
    return Settings.System.getString(resolver, key)?.takeIf { it.isNotEmpty() }
}

/** Writes a system setting, or deletes it when [value] is null. */
private fun writeSystemSetting(key: String, value: String?) {
    shellCommand(if (value == null) "settings delete system $key" else "settings put system $key $value")
}
