package net.sigmabeta.sage.plugins.desktop

import net.sigmabeta.sage.plugins.buildinfo.BuildInfo
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoValues
import net.sigmabeta.sage.plugins.buildinfo.GenerateBuildInfo
import net.sigmabeta.sage.plugins.buildinfo.buildInfoPath
import net.sigmabeta.sage.plugins.buildinfo.renderBuildInfo
import net.sigmabeta.sage.plugins.versioning.AppPlatform

private const val DESKTOP_BUILD_INFO = "DesktopBuildInfo"

/** Where the generated file goes under its source root. */
fun desktopBuildInfoPath(packageName: String): String = buildInfoPath(packageName, DESKTOP_BUILD_INFO)

/**
 * The Kotlin source of the `DesktopBuildInfo` object, byte for byte the same for the same inputs.
 *
 * Its values are plain `val`s, not `const`: the branch, commit and time change with every commit, and a `const`
 * is inlined into each file that reads it, so Kotlin's incremental compiler would recompile all of those files
 * on every new commit. A `val` compiles to a getter whose signature never changes, so only this file recompiles.
 * Nothing in a desktop app needs the values in a constant expression (an annotation argument or a `const val`).
 */
fun renderDesktopBuildInfo(packageName: String, generatedBy: String, info: BuildInfo): String =
    renderBuildInfo(packageName, DESKTOP_BUILD_INFO, generatedBy, info, BuildInfoValues.Val)

/** Writes `DesktopBuildInfo.kt`, the desktop app's build identity, for `sage.desktop.app`. */
abstract class GenerateDesktopBuildInfo : GenerateBuildInfo() {
    override val objectName: String = DESKTOP_BUILD_INFO
    override val platform: AppPlatform = AppPlatform.Desktop
    override val values: BuildInfoValues = BuildInfoValues.Val
}
