package net.sigmabeta.sage.plugins.desktop

import net.sigmabeta.sage.plugins.components.SageJava
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import javax.inject.Inject

/**
 * Turns a jpackage app image into one that runs on the system Java runtime: copies the image without its bundled
 * runtime, launcher helper and launcher binary, and writes a POSIX `sh` launcher in their place. The launcher reads
 * `lib/app/<launcherName>.cfg` the way jpackage's launcher does and runs `java` with its Java options, classpath, main
 * class and default arguments, then the caller's arguments. The image goes into a folder named [launcherName] in
 * [outputDirectory], which is where Compose's package tasks look for it. Apps need [SageJava]'s Java or newer, so it runs the first
 * one new enough of `JAVA_HOME`, `/usr/bin/java`, `PATH` and the distribution's own folders in `/usr/lib/jvm`.
 */
abstract class PrepareSystemJvmAppImage : DefaultTask() {
    @get:Inject
    abstract val fileSystemOperations: FileSystemOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val appImageDir: DirectoryProperty

    @get:Input
    abstract val launcherName: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun prepare() {
        val name = launcherName.get()
        if (name.isBlank() || name.contains('/') || name.contains('\\')) {
            throw GradleException("Invalid launcher name '$name' for the system-JVM app image.")
        }
        val image = appImageDir.get().asFile
        val launcher = File(image, "bin/$name")
        val cfg = File(image, "lib/app/$name.cfg")
        if (!launcher.isFile) {
            throw GradleException(
                "The app image at $image has no launcher '$name' at bin/$name: check the packaging task's packageName.",
            )
        }
        if (!cfg.isFile) {
            throw GradleException(
                "The app image at $image has no launcher config '$name' at lib/app/$name.cfg: check the packaging task's packageName.",
            )
        }

        val output = outputDirectory.get().dir(name).asFile
        fileSystemOperations.delete { delete(outputDirectory) }
        output.mkdirs()
        fileSystemOperations.copy {
            from(image)
            into(output)
            exclude(
                "lib/runtime",
                "lib/runtime/**",
                "lib/libapplauncher.so",
                "bin",
                "bin/**",
            )
        }

        val copiedCfg = File(output, "lib/app/$name.cfg")
        val script = File(output, "bin/$name")
        script.parentFile.mkdirs()
        script.writeText(systemJvmLauncherScript(name, copiedCfg.readText()))
        try {
            Files.setPosixFilePermissions(script.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        } catch (_: UnsupportedOperationException) {
            script.setExecutable(true, false)
        }
    }
}

/**
 * The POSIX `sh` launcher for [launcherName], generated from the contents of its jpackage `.cfg` file. [systemJavaPath]
 * is the system Java binary checked between `JAVA_HOME` and `PATH`, and [jvmDirectory] holds the distribution's Java
 * installations, checked last (`java-25-openjdk-amd64` on Debian and Ubuntu, `java-25-openjdk` on Fedora); they are
 * parameters so tests don't depend on the Java the host has.
 */
internal fun systemJvmLauncherScript(
    launcherName: String,
    cfgText: String,
    systemJavaPath: String = "/usr/bin/java",
    jvmDirectory: String = "/usr/lib/jvm",
): String {
    val cfg = parseLauncherConfig(launcherName, cfgText)
    val command = mutableListOf<String>()
    cfg.javaOptions.forEach { command += shellWord(it) }
    if (cfg.mainClass != null) {
        val classpath = cfg.classpath.joinToString(":") { classpathEntryWord(it) }
        command += "-cp"
        command += classpath
        command += shellWord(cfg.mainClass)
    } else {
        command += "-jar"
        command += shellWord(cfg.mainJar!!)
    }
    cfg.arguments.forEach { command += shellWord(it) }
    command += "\"\$@\""

    val errorMessage = "$launcherName: no Java runtime found; install Java ${SageJava.VERSION} or newer or set JAVA_HOME."
    val script = buildString {
        appendLine("#!/bin/sh")
        appendLine("# Runs $launcherName on the system Java runtime.")
        appendLine("script=\$0")
        appendLine("case \"\$script\" in")
        appendLine("  */*) ;;")
        appendLine("  *)")
        appendLine("    resolved=\$(command -v \"\$script\") || resolved=")
        appendLine("    if [ -z \"\$resolved\" ]; then")
        appendLine("      printf '%s\\n' ${singleQuote("$launcherName: cannot resolve the launcher path '$launcherName'.")} >&2")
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
        appendLine("APP_HOME=\$(CDPATH= cd -P \"\$BINDIR/..\" && pwd) || exit 1")
        appendLine("APPDIR=\$APP_HOME/lib/app")
        appendLine("ROOTDIR=\"\$APP_HOME\"")
        appendLine("export BINDIR APPDIR ROOTDIR")
        append(findJavaScript(systemJavaPath, jvmDirectory))
        appendLine("find_java || {")
        appendLine("  printf '%s\\n' ${singleQuote(errorMessage)} >&2")
        appendLine("  exit 1")
        appendLine("}")
        appendLine("exec \"\$JAVA\" ${command.joinToString(" ")}")
    }
    return script
}

/**
 * The shell functions behind the launcher's `find_java`, which sets `JAVA` to the first new enough Java, or fails.
 * `is_new_enough` reads the version from the `release` file every OpenJDK build has at its root, following
 * `/usr/bin/java`'s links to get there, and starts the Java to ask it only when that file doesn't say.
 */
private fun findJavaScript(systemJavaPath: String, jvmDirectory: String): String = $$"""
    |# Whether $1 is a Java this app runs on.
    |is_new_enough() {
    |  [ -f "$1" ] && [ -x "$1" ] || return 1
    |  java_file=$1
    |  if [ -L "$java_file" ]; then
    |    java_file=$(readlink -f "$java_file") || java_file=$1
    |  fi
    |  java_release=${java_file%/bin/java}/release
    |  java_version=
    |  if [ -f "$java_release" ] && [ -r "$java_release" ]; then
    |    while IFS= read -r line || [ -n "$line" ]; do
    |      case "$line" in
    |        JAVA_VERSION=*)
    |          java_version=${line#JAVA_VERSION=}
    |          java_version=${java_version#\"}
    |          break
    |          ;;
    |      esac
    |    done < "$java_release"
    |  fi
    |  if [ -z "$java_version" ]; then
    |    java_output=$("$1" -version 2>&1) || return 1
    |    case "$java_output" in
    |      *' version "'*) java_version=${java_output#*' version "'} ;;
    |    esac
    |  fi
    |  java_major=${java_version%%[!0-9]*}
    |  [ -n "$java_major" ] && [ "$java_major" -ge $${SageJava.VERSION.majorVersion} ]
    |}
    |find_java() {
    |  if [ -n "${JAVA_HOME:-}" ]; then
    |    JAVA=$JAVA_HOME/bin/java
    |    is_new_enough "$JAVA" && return
    |  fi
    |  JAVA=$${singleQuote(systemJavaPath)}
    |  is_new_enough "$JAVA" && return
    |  JAVA=$(command -v java 2>/dev/null) && is_new_enough "$JAVA" && return
    |  for JAVA in $${singleQuote(jvmDirectory)}/*/bin/java; do
    |    is_new_enough "$JAVA" && return
    |  done
    |  return 1
    |}
    |
""".trimMargin()

private class LauncherConfig(
    val classpath: List<String>,
    val mainClass: String?,
    val mainJar: String?,
    val javaOptions: List<String>,
    val arguments: List<String>,
)

private fun parseLauncherConfig(launcherName: String, cfgText: String): LauncherConfig {
    fun fail(message: String): Nothing =
        throw GradleException("Unsupported launcher config for '$launcherName' in lib/app/$launcherName.cfg: $message")

    var section = ""
    val classpath = mutableListOf<String>()
    var mainClass: String? = null
    var mainJar: String? = null
    val javaOptions = mutableListOf<String>()
    val arguments = mutableListOf<String>()

    cfgText.lineSequence().forEachIndexed { index, rawLine ->
        val line = rawLine.trimEnd('\r')
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) return@forEachIndexed
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            section = trimmed.substring(1, trimmed.length - 1).trim()
            return@forEachIndexed
        }
        val separator = line.indexOf('=')
        if (separator < 0) fail("line ${index + 1} is not a key=value entry: '$line'")
        val key = line.substring(0, separator).trim()
        val value = line.substring(separator + 1).trim()
        when (section) {
            "Application" -> when (key) {
                "app.classpath" -> {
                    if (value.isEmpty()) fail("line ${index + 1} has an empty app.classpath")
                    classpath += value
                }
                "app.mainclass" -> {
                    if (value.isEmpty()) fail("line ${index + 1} has an empty app.mainclass")
                    mainClass = value
                }
                "app.mainjar" -> {
                    if (value.isEmpty()) fail("line ${index + 1} has an empty app.mainjar")
                    mainJar = value
                }
                else -> fail("line ${index + 1} has unsupported [Application] key '$key'")
            }
            "JavaOptions" -> when (key) {
                "java-options" -> javaOptions += value
                else -> fail("line ${index + 1} has unsupported [JavaOptions] key '$key'")
            }
            "ArgOptions" -> when (key) {
                "arguments" -> arguments += value
                else -> fail("line ${index + 1} has unsupported [ArgOptions] key '$key'")
            }
            "" -> fail("line ${index + 1} appears before any [section]")
            else -> fail("line ${index + 1} has unsupported section [$section]")
        }
    }

    if (mainClass == null && mainJar == null) fail("no app.mainclass or app.mainjar")
    if (mainClass != null && classpath.isEmpty()) fail("app.mainclass is set but app.classpath has no entries")
    return LauncherConfig(classpath, mainClass, mainJar, javaOptions, arguments)
}

private val launcherVariable = Regex("\\$(?:\\{(APPDIR|BINDIR|ROOTDIR)\\}|(APPDIR|BINDIR|ROOTDIR)(?![A-Za-z0-9_]))")

private fun classpathEntryWord(entry: String): String {
    val resolved = when {
        entry.startsWith("/") -> entry
        entry.startsWith("\$APPDIR") || entry.startsWith("\${APPDIR}") ||
            entry.startsWith("\$BINDIR") || entry.startsWith("\${BINDIR}") ||
            entry.startsWith("\$ROOTDIR") || entry.startsWith("\${ROOTDIR}") -> entry
        else -> "\$APPDIR/$entry"
    }
    return shellWord(resolved)
}

/** One POSIX `sh` word for [value], single-quoted except for runtime expansions of `$APPDIR`, `$BINDIR` and `$ROOTDIR`. */
private fun shellWord(value: String): String {
    val word = StringBuilder()
    var last = 0
    for (match in launcherVariable.findAll(value)) {
        if (match.range.first > last) word.append(singleQuote(value.substring(last, match.range.first)))
        val variable = match.groupValues[1].ifEmpty { match.groupValues[2] }
        word.append("\"\$$variable\"")
        last = match.range.last + 1
    }
    if (last < value.length) word.append(singleQuote(value.substring(last)))
    return if (word.isEmpty()) "''" else word.toString()
}

private fun singleQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
