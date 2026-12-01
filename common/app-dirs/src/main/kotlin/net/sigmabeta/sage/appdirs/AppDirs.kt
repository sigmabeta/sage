package net.sigmabeta.sage.appdirs

import java.io.File
import java.util.Locale

/** Where an app keeps its directory. */
enum class AppDirLayout {
    /**
     * The host OS convention. Data: `%LOCALAPPDATA%` (then `%APPDATA%`, then `<home>/AppData/Local`)
     * on Windows, `<home>/Library/Application Support` on macOS, `$XDG_DATA_HOME` (else
     * `<home>/.local/share`) elsewhere. Config: `%APPDATA%` (then `%LOCALAPPDATA%`, then
     * `<home>/AppData/Roaming`) on Windows, the same directory as data on macOS, `$XDG_CONFIG_HOME`
     * (else `<home>/.config`) elsewhere.
     */
    PerOs,

    /** The XDG paths on every OS, including Windows and macOS. */
    Xdg,

    /** `<home>/<xdgName>` on every OS, for data and config alike. Pass the full name, dot included. */
    HomeDot,
}

/**
 * The machine facts a resolution reads. Every field is a function or value so a test supplies its
 * own and never touches the real environment.
 *
 * @param osName the `os.name` system property.
 * @param userHome the `user.home` system property.
 * @param env an environment variable lookup.
 * @param property a system property lookup, used for the override.
 */
class AppDirHost(
    val osName: String,
    val userHome: String,
    val env: (String) -> String?,
    val property: (String) -> String?,
) {
    companion object {
        /** The running JVM and its OS. */
        fun system(): AppDirHost = AppDirHost(
            osName = System.getProperty("os.name").orEmpty(),
            userHome = System.getProperty("user.home").orEmpty(),
            env = System::getenv,
            property = System::getProperty,
        )
    }
}

/**
 * The directory an app keeps its data in. Nothing is created or moved: the caller decides when
 * (and whether) to `mkdirs`.
 *
 * @param xdgName the leaf used under XDG paths and by [AppDirLayout.HomeDot] (e.g. `my-app`, or
 *        `.my-app` for a dot directory).
 * @param nativeName the leaf used on Windows and macOS under [AppDirLayout.PerOs].
 * @param overrideProperty a system property that, when set to a non-blank value, is the directory
 *        itself and wins over every convention. Null means no override.
 */
fun appDataDir(
    xdgName: String,
    nativeName: String = xdgName,
    layout: AppDirLayout = AppDirLayout.PerOs,
    overrideProperty: String? = null,
    host: AppDirHost = AppDirHost.system(),
): File = resolve(Kind.Data, xdgName, nativeName, layout, overrideProperty, host)

/** The directory an app keeps its configuration in. Same parameters and rules as [appDataDir]. */
fun appConfigDir(
    xdgName: String,
    nativeName: String = xdgName,
    layout: AppDirLayout = AppDirLayout.PerOs,
    overrideProperty: String? = null,
    host: AppDirHost = AppDirHost.system(),
): File = resolve(Kind.Config, xdgName, nativeName, layout, overrideProperty, host)

private enum class Kind(val xdgVariable: String, val xdgFallback: String) {
    Data("XDG_DATA_HOME", ".local/share"),
    Config("XDG_CONFIG_HOME", ".config"),
}

private fun resolve(
    kind: Kind,
    xdgName: String,
    nativeName: String,
    layout: AppDirLayout,
    overrideProperty: String?,
    host: AppDirHost,
): File {
    overrideProperty?.let { host.property(it) }?.takeIf { it.isNotBlank() }?.let { return File(it) }

    val home = File(host.userHome)
    return when (layout) {
        AppDirLayout.HomeDot -> File(home, xdgName)
        AppDirLayout.Xdg -> File(xdgBase(kind, host, home), xdgName)
        AppDirLayout.PerOs -> perOs(kind, xdgName, nativeName, host, home)
    }
}

private fun perOs(kind: Kind, xdgName: String, nativeName: String, host: AppDirHost, home: File): File {
    val os = host.osName.lowercase(Locale.ROOT)
    return when {
        os.startsWith("windows") -> {
            val (first, second, fallback) = when (kind) {
                Kind.Data -> Triple("LOCALAPPDATA", "APPDATA", "AppData/Local")
                Kind.Config -> Triple("APPDATA", "LOCALAPPDATA", "AppData/Roaming")
            }
            val base = host.env(first)?.takeIf { it.isNotBlank() }
                ?: host.env(second)?.takeIf { it.isNotBlank() }
                ?: File(home, fallback).path
            File(base, nativeName)
        }

        os.startsWith("mac") || os.startsWith("darwin") -> File(home, "Library/Application Support/$nativeName")

        else -> File(xdgBase(kind, host, home), xdgName)
    }
}

/** The XDG spec ignores a relative value, so only an absolute one is used. */
private fun xdgBase(kind: Kind, host: AppDirHost, home: File): String = host.env(kind.xdgVariable)
    ?.takeIf { it.isNotBlank() && File(it).isAbsolute }
    ?: File(home, kind.xdgFallback).path
