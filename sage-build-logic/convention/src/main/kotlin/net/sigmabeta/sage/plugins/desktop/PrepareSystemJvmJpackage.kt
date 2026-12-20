package net.sigmabeta.sage.plugins.desktop

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import javax.inject.Inject

/**
 * Prepares a `javaHome` wrapper around jpackage for Linux deb and rpm packages: copies [iconFile] into
 * [wrapperDirectory] as `<launcherName>.png` and writes an executable POSIX `sh` `bin/jpackage` that copies the icon
 * into Compose's `build/compose/tmp/resources` directory before running [jpackageExecutable].
 *
 * Compose appends its own empty `--resource-dir` after the task's free arguments, and jpackage ignores `--icon` when
 * given an app image. Seeding Compose's resource directory under jpackage's public name `<launcherName>.png` gives the
 * launcher its own icon in the `.desktop` entry and packaged icon directory.
 */
abstract class PrepareSystemJvmJpackage : DefaultTask() {
    @get:Inject
    abstract val fileSystemOperations: FileSystemOperations

    @get:Input
    abstract val jpackageExecutable: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val iconFile: RegularFileProperty

    @get:Input
    abstract val launcherName: Property<String>

    @get:OutputDirectory
    abstract val wrapperDirectory: DirectoryProperty

    @TaskAction
    fun prepare() {
        val name = launcherName.get()
        if (name.isBlank() || name.contains('/') || name.contains('\\')) {
            throw GradleException("Invalid launcher name '$name' for the jpackage wrapper.")
        }
        val icon = iconFile.get().asFile
        if (!icon.isFile) {
            throw GradleException("The launcher icon at $icon has no file: check the packaging task's linux.iconFile.")
        }
        val executablePath = jpackageExecutable.get()
        val executable = File(executablePath)
        if (!executable.isAbsolute || !executable.isFile) {
            throw GradleException(
                "The jpackage executable '$executablePath' is not an absolute file: check the packaging task's javaHome.",
            )
        }

        val wrapper = wrapperDirectory.get().asFile
        fileSystemOperations.delete { delete(wrapper) }
        wrapper.mkdirs()
        fileSystemOperations.copy {
            from(icon)
            into(wrapper)
            rename { "$name.png" }
        }

        val bin = File(wrapper, "bin")
        bin.mkdirs()
        val script = File(bin, "jpackage")
        script.writeText(jpackageWrapperScript(name, executable.absolutePath))
        try {
            Files.setPosixFilePermissions(script.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        } catch (_: UnsupportedOperationException) {
            script.setExecutable(true, false)
        }
    }
}

/**
 * The POSIX `sh` wrapper for [launcherName] that copies its icon from the wrapper directory into Compose's resource
 * directory when Compose has created it, then executes [jpackageExecutable] with the original arguments.
 */
private fun jpackageWrapperScript(launcherName: String, jpackageExecutable: String): String {
    val icon = singleQuote("$launcherName.png")
    return buildString {
        appendLine("#!/bin/sh")
        appendLine("# Seeds Compose's jpackage resource directory with the launcher icon, then runs jpackage.")
        appendLine("script=\$0")
        appendLine("case \"\$script\" in")
        appendLine("  */*) ;;")
        appendLine("  *)")
        appendLine("    resolved=\$(command -v \"\$script\") || resolved=")
        appendLine("    if [ -z \"\$resolved\" ]; then")
        appendLine("      printf '%s\\n' ${singleQuote("$launcherName: cannot resolve the jpackage wrapper path '$launcherName'.")} >&2")
        appendLine("      exit 1")
        appendLine("    fi")
        appendLine("    script=\$resolved")
        appendLine("    ;;")
        appendLine("esac")
        appendLine("while [ -L \"\$script\" ]; do")
        appendLine("  link_dir=\$(CDPATH= cd -P \"\$(dirname \"\$script\")\" && pwd) || exit 1")
        appendLine("  link_target=\$(readlink \"\$script\") || exit 1")
        appendLine("  case \"\$link_target\" in")
        appendLine("    /*) script=\$link_target ;;")
        appendLine("    *) script=\$link_dir/\$link_target ;;")
        appendLine("  esac")
        appendLine("done")
        appendLine("BINDIR=\$(CDPATH= cd -P \"\$(dirname \"\$script\")\" && pwd) || exit 1")
        appendLine("WRAPPER_DIR=\$(CDPATH= cd -P \"\$BINDIR/..\" && pwd) || exit 1")
        appendLine("COMPOSE_DIR=\"\$WRAPPER_DIR/../..\"")
        appendLine("RESOURCES=\"\$COMPOSE_DIR/tmp/resources\"")
        appendLine("if [ -d \"\$RESOURCES\" ]; then")
        appendLine("  cp \"\$WRAPPER_DIR\"/$icon \"\$RESOURCES\"/$icon || exit 1")
        appendLine("fi")
        appendLine("exec ${singleQuote(jpackageExecutable)} \"\$@\"")
    }
}

private fun singleQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
