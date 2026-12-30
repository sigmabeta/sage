package net.sigmabeta.sage.testing.uitest

internal const val AUTO_ROTATE_SETTING = "accelerometer_rotation"
internal const val USER_ROTATION_SETTING = "user_rotation"

/** What [rotationRestoreCommand] prints once the note is written and the restore is waiting. */
internal const val RESTORE_ARRANGED = "arranged"

/** What `settings get` prints for a setting that is not there. */
private const val ABSENT = "null"
private const val SEPARATOR = ","

/**
 * A command for Android's shell that notes [own] in the global setting [noteKey], and leaves a process behind that
 * restores them once [processDir], the `/proc` directory of the test process, is gone.
 *
 * It has to outlive the test process. When instrumentation ends in order, Android writes back the rotation it
 * found when `UiAutomation` first connected, over anything the test process restored. When the process dies,
 * nobody restores anything.
 *
 * The note goes only once the settings read back as [own]; [processDir] in it tells one run's note from another's.
 * If a later run has replaced the note, that run restores instead, so the note is read again before each step.
 *
 * `settings` cannot compare and write in one step, so a run that starts in the moment between such a check and its
 * step can still lose its lock, until its next spec locks again, or its note. It restores the right settings anyway,
 * from its own command, unless the shell that waits for it dies too.
 */
internal fun rotationRestoreCommand(own: RotationSettings, processDir: String, noteKey: String): String {
    val note = listOf(own.autoRotate ?: ABSENT, own.userRotation ?: ABSENT, processDir).joinToString(SEPARATOR)
    val restore = """
        while [ -d $processDir ] ; do sleep 1 ; done ;
        replaced() {
          note=$( settings get global $noteKey ) ;
          [ "${'$'}note" != $note ] && [ "${'$'}note" != $ABSENT ] ;
        } ;
        replaced || ${write(USER_ROTATION_SETTING, own.userRotation)} ;
        replaced || ${write(AUTO_ROTATE_SETTING, own.autoRotate)} ;
        ${isSet(USER_ROTATION_SETTING, own.userRotation)} &&
        ${isSet(AUTO_ROTATE_SETTING, own.autoRotate)} &&
        [ "$( settings get global $noteKey )" = $note ] &&
        settings delete global $noteKey ;
    """
    // A shell of its own, not a subshell: Android's keeps this command's output open in a subshell, and a reader
    // of that output would wait for the restore, which waits for the reader's process.
    val script = """
        [ -d $processDir ] && settings put global $noteKey $note && {
          sh -c ' $restore ' < /dev/null > /dev/null 2>&1 &
          echo $RESTORE_ARRANGED ;
        }
    """
    // UiAutomation splits a command at whitespace and knows no quotes, so the script arrives as many arguments.
    val evaluateArguments = """eval${'$'}{IFS}"$*""""
    return "sh -c $evaluateArguments sage-uitest-rotation ${script.trim().replace(Regex("\\s+"), " ")}"
}

/** The settings in a note of [rotationRestoreCommand], or null if [note] is not one. */
internal fun parseRotationNote(note: String): RotationSettings? {
    val values = note.split(SEPARATOR)
    if (values.size != NOTE_VALUES) return null
    return RotationSettings(
        autoRotate = values[0].takeIf { it != ABSENT },
        userRotation = values[1].takeIf { it != ABSENT },
    )
}

private const val NOTE_VALUES = 3

private fun write(key: String, value: String?) =
    if (value == null) "settings delete system $key" else "settings put system $key $value"

private fun isSet(key: String, value: String?) = "[ \"$( settings get system $key )\" = ${value ?: ABSENT} ]"
