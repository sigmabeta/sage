package net.sigmabeta.sage.config

import net.sigmabeta.sage.appdirs.AppDirHost
import net.sigmabeta.sage.appdirs.AppDirLayout
import net.sigmabeta.sage.appdirs.appConfigDir
import org.tomlj.Toml
import org.tomlj.TomlParseResult
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * Reading one TOML config file. A missing file is the normal first run and reads as null; a file that exists
 * but cannot be read or parsed is a [ConfigException] naming it, because silently ignoring it would hide a typo.
 *
 * The app's loader keeps its own schema: it starts from its defaults, applies [keys] (when the file exists),
 * then the environment, then any command-line override, and validates the result.
 */
object TomlConfig {
    /** The file name [defaultConfigPath] uses when none is given. */
    const val DEFAULT_FILE_NAME: String = "config.toml"

    /**
     * `<config dir>/<fileName>` for the app named [xdgName], using the XDG layout on every OS: `$XDG_CONFIG_HOME`
     * when it is an absolute path, else `<home>/.config`. Pass an [AppDirHost] built from the caller's home and
     * environment seams in tests.
     */
    fun defaultConfigPath(
        xdgName: String,
        fileName: String = DEFAULT_FILE_NAME,
        host: AppDirHost = AppDirHost.system(),
    ): String = File(appConfigDir(xdgName = xdgName, layout = AppDirLayout.Xdg, host = host), fileName).path

    /** The text of the file at [path], or null when there is no such file. */
    fun readFile(path: String): String? {
        val file = Path.of(path)
        if (Files.notExists(file)) return null
        return try {
            Files.readString(file)
        } catch (e: IOException) {
            throw ConfigException("read config $path: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    /** Parses [data] read from [filePath]; a syntax error is a [ConfigException] naming the file. */
    fun parse(filePath: String, data: String): TomlParseResult {
        val result = Toml.parse(data)
        if (result.hasErrors()) {
            throw ConfigException("parse config $filePath: ${result.errors().joinToString("; ")}")
        }
        return result
    }

    /** The settings in the file at [path], or null when there is no such file. */
    fun keys(path: String): ConfigKeys? = readFile(path)?.let { ConfigKeys(parse(path, it), path) }
}
