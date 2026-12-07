package net.sigmabeta.sage.plugins.web

import net.sigmabeta.sage.plugins.buildinfo.BuildInfo
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoOverrides
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoValues
import net.sigmabeta.sage.plugins.buildinfo.GenerateBuildInfo
import net.sigmabeta.sage.plugins.buildinfo.buildInfoPath
import net.sigmabeta.sage.plugins.buildinfo.buildInfoWarning
import net.sigmabeta.sage.plugins.buildinfo.renderBuildInfo
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion

/** What the web build should warn about, or null; see [buildInfoWarning]. */
fun webVersionWarning(overrides: BuildInfoOverrides, tagVersion: AppVersion, info: BuildInfo): String? =
    buildInfoWarning(AppPlatform.Web, overrides, tagVersion, info)

/** Where the generated file goes under its source root. */
fun webBuildInfoPath(packageName: String): String = buildInfoPath(packageName, WEB_BUILD_INFO)

/**
 * The Kotlin source of the `WebBuildInfo` object, byte for byte the same for the same inputs. Its values stay
 * `const`, as the browser apps have always compiled against them.
 */
fun renderWebBuildInfo(packageName: String, generatedBy: String, info: BuildInfo): String =
    renderBuildInfo(packageName, WEB_BUILD_INFO, generatedBy, info, BuildInfoValues.Const)

private const val WEB_BUILD_INFO = "WebBuildInfo"

/** Writes `WebBuildInfo.kt`, the browser app's build identity, for `sage.js.app`. */
abstract class GenerateWebBuildInfo : GenerateBuildInfo() {
    override val objectName: String = WEB_BUILD_INFO
    override val platform: AppPlatform = AppPlatform.Web
    override val values: BuildInfoValues = BuildInfoValues.Const
}
