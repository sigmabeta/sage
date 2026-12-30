package net.sigmabeta.sage.testing.uitest

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Runs the command in a real shell, split into arguments as Android splits it, against a stand-in for Android's
 * `settings` that keeps each setting in a file. A directory stands for the test process.
 */
class RotationRestoreCommandTest {
    private val root = Files.createTempDirectory("rotation").toFile()
    private val store = File(root, "store").apply { mkdir() }
    private val process = File(root, "process").apply { mkdir() }
    private val own = RotationSettings(autoRotate = "1", userRotation = "3")

    init {
        File(root, "settings").apply {
            writeText(
                """
                #!/bin/sh
                file="${store.path}/$2.$3"
                case "$1" in
                  get) cat "${'$'}file" 2>/dev/null || echo null ;;
                  put)
                    [ -e "${store.path}/refuse" ] || echo "$4" > "${'$'}file"
                    [ ! -e "${store.path}/after.$3" ] || mv "${store.path}/after.$3" "${store.path}/$NOTE" ;;
                  delete) rm -f "${'$'}file" ;;
                esac
                """.trimIndent(),
            )
            setExecutable(true)
        }
    }

    @AfterTest
    fun cleanUp() {
        process.delete()
        root.deleteRecursively()
    }

    @Test
    fun restoresOnceTheProcessIsGoneWhateverTheSystemWroteLast() {
        lockFor(own)
        assertEquals("1,3,${process.path}", get(NOTE))
        Thread.sleep(WHILE_RUNNING_MS)
        assertEquals("0", get(USER))

        put(AUTO, "0")
        process.delete()

        await("the note to go") { get(NOTE) == "null" }
        assertEquals("1" to "3", get(AUTO) to get(USER))
    }

    @Test
    fun aSettingThatWasNeverSetIsRemovedAgain() {
        lockFor(RotationSettings(autoRotate = null, userRotation = null))
        assertEquals(RotationSettings(null, null), parseRotationNote(get(NOTE)))
        process.delete()

        await("the note to go") { get(NOTE) == "null" }
        assertEquals("null" to "null", get(AUTO) to get(USER))
    }

    @Test
    fun keepsTheNoteWhenTheSettingsDoNotTake() {
        lockFor(own)
        File(store, "refuse").createNewFile()
        process.delete()
        Thread.sleep(AFTER_END_MS)

        assertEquals("1,3,${process.path}", get(NOTE))
    }

    @Test
    fun leavesTheRestoreToALaterRunThatReplacedTheNote() {
        lockFor(own)
        put(NOTE, "1,3,/another")
        process.delete()
        Thread.sleep(AFTER_END_MS)

        assertEquals("0" to "0", get(AUTO) to get(USER))
        assertEquals("1,3,/another", get(NOTE))
    }

    @Test
    fun keepsTheNoteOfALaterRunThatReplacedItAfterTheSettingsWereWritten() {
        lockFor(own)
        replaceNoteAfterWriting(AUTO_ROTATE_SETTING)
        process.delete()
        await("the restore") { get(AUTO) == "1" }
        Thread.sleep(AFTER_END_MS)

        assertEquals("1,3,/another", get(NOTE))
    }

    @Test
    fun stopsWritingOnceALaterRunHasReplacedTheNote() {
        lockFor(own)
        replaceNoteAfterWriting(USER_ROTATION_SETTING)
        process.delete()
        await("the first write") { get(USER) == "3" }
        Thread.sleep(AFTER_END_MS)

        assertEquals("0", get(AUTO), "the later run's lock")
        assertEquals("1,3,/another", get(NOTE))
    }

    @Test
    fun restoresWhenAnEarlierRunDroppedTheNote() {
        lockFor(own)
        File(store, NOTE).delete()
        process.delete()

        await("the settings") { get(AUTO) == "1" && get(USER) == "3" }
    }

    @Test
    fun arrangesNothingForAProcessTheShellCannotSee() {
        process.delete()

        assertEquals("", run(own))
        assertEquals("null", get(NOTE))
    }

    private fun lockFor(own: RotationSettings) {
        assertEquals(RESTORE_ARRANGED, run(own))
        put(AUTO, "0")
        put(USER, "0")
    }

    /** Has a later run replace the note right after the restore writes [key]. */
    private fun replaceNoteAfterWriting(key: String) = File(store, "after.$key").writeText("1,3,/another")

    private fun run(own: RotationSettings): String {
        val command = rotationRestoreCommand(own, process.path, NOTE.removePrefix("global."))
        val shell = ProcessBuilder(command.split(Regex("\\s+")))
            .apply { environment().merge("PATH", root.path) { path, stub -> "$stub:$path" } }
            .start()
        val output = shell.inputStream.bufferedReader().readText().trim()
        assertTrue(shell.waitFor(TIMEOUT_MS, TimeUnit.MILLISECONDS), "the command did not return")
        return output
    }

    private fun get(setting: String): String =
        File(store, setting).takeIf(File::exists)?.readText()?.trim() ?: "null"

    private fun put(setting: String, value: String) = File(store, setting).writeText(value)

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for $what" }
            Thread.sleep(POLL_MS)
        }
    }

    private companion object {
        const val AUTO = "system.$AUTO_ROTATE_SETTING"
        const val USER = "system.$USER_ROTATION_SETTING"
        const val NOTE = "global.own"
        const val WHILE_RUNNING_MS = 1_500L
        const val AFTER_END_MS = 3_000L
        const val TIMEOUT_MS = 20_000L
        const val POLL_MS = 50L
    }
}
