package net.sigmabeta.sage.plugins.desktop

import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.desktop.DesktopExtension
import org.jetbrains.compose.desktop.application.dsl.JvmApplicationDistributions
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

/** The operating system a jpackage format is built on, as Compose reads its per-OS settings. */
enum class PackageOs { Linux, MacOs, Windows }

/**
 * The OS this build runs on, read from `os.name` the way Compose reads it (its `currentOS`): `Mac OS X` is macOS,
 * a name starting `Win` is Windows, anything else is Linux (where Compose fails on a name it doesn't know).
 */
fun hostPackageOs(osName: String = System.getProperty("os.name").orEmpty()): PackageOs = when {
    osName.equals("Mac OS X", ignoreCase = true) -> PackageOs.MacOs
    osName.startsWith("Win", ignoreCase = true) -> PackageOs.Windows
    else -> PackageOs.Linux
}

private fun TargetFormat.os(host: PackageOs): PackageOs = when (this) {
    TargetFormat.AppImage -> host
    TargetFormat.Deb, TargetFormat.Rpm -> PackageOs.Linux
    TargetFormat.Dmg, TargetFormat.Pkg -> PackageOs.MacOs
    TargetFormat.Exe, TargetFormat.Msi -> PackageOs.Windows
}

/**
 * The package version the app's `nativeDistributions` block sets for [format], or null when it sets none: the
 * format's own (`linux.debPackageVersion`, …), else its OS's (`linux.packageVersion`, …), else
 * `nativeDistributions.packageVersion`. The order is Compose's own; `project.version`, Compose's next fallback, is
 * not the app setting a package version and does not count.
 */
fun explicitPackageVersion(
    distributions: JvmApplicationDistributions,
    format: TargetFormat,
    host: PackageOs = hostPackageOs(),
): String? {
    val forFormat = when (format) {
        TargetFormat.AppImage -> null
        TargetFormat.Deb -> distributions.linux.debPackageVersion
        TargetFormat.Rpm -> distributions.linux.rpmPackageVersion
        TargetFormat.Dmg -> distributions.macOS.dmgPackageVersion
        TargetFormat.Pkg -> distributions.macOS.pkgPackageVersion
        TargetFormat.Exe -> distributions.windows.exePackageVersion
        TargetFormat.Msi -> distributions.windows.msiPackageVersion
    }
    val forOs = when (format.os(host)) {
        PackageOs.Linux -> distributions.linux.packageVersion
        PackageOs.MacOs -> distributions.macOS.packageVersion
        PackageOs.Windows -> distributions.windows.packageVersion
    }
    return forFormat ?: forOs ?: distributions.packageVersion
}

/**
 * The macOS build version (`CFBundleVersion`) the app's block sets for [format], or null: the format's own
 * (`macOS.dmgPackageBuildVersion`, …), else `macOS.packageBuildVersion`. Compose falls back to the package
 * version when there is none.
 */
fun explicitPackageBuildVersion(
    distributions: JvmApplicationDistributions,
    format: TargetFormat,
    host: PackageOs = hostPackageOs(),
): String? {
    if (format.os(host) != PackageOs.MacOs) return null
    val forFormat = when (format) {
        TargetFormat.Dmg -> distributions.macOS.dmgPackageBuildVersion
        TargetFormat.Pkg -> distributions.macOS.pkgPackageBuildVersion
        else -> null
    }
    return forFormat ?: distributions.macOS.packageBuildVersion
}

/**
 * Versions the Compose desktop application's jpackage tasks from [packageVersion] where the app's
 * `nativeDistributions` block sets no version of its own. Like Compose, it sets the macOS build version
 * (`packageBuildVersion`, which only the macOS `Info.plist` reads) only when [host] is macOS; elsewhere Compose
 * leaves it unset and so does this.
 *
 * The DSL's `packageVersion` is a plain String, so it can't hold a provider without running git while the build
 * configures. Each [AbstractJPackageTask] has a `packageVersion` (and macOS `packageBuildVersion`) property of its
 * own, which Compose sets from the DSL when it registers the tasks in an `afterEvaluate` it adds when it is
 * applied. This adds a later `afterEvaluate`, so its `configureEach` runs after Compose's configuration, reads the
 * finished DSL and, only where that sets nothing, replaces Compose's `1.0.0` default with [packageVersion]. Git runs
 * when a packaging task needs the value, never while configuring.
 *
 * Call it once the Compose plugin is applied. It reads the DSL only inside the jpackage tasks' configuration, so a
 * module that uses Compose without `compose.desktop.application` gets no application from it.
 */
internal fun Project.packageVersionFrom(packageVersion: Provider<String>, host: PackageOs = hostPackageOs()) {
    afterEvaluate {
        tasks.withType(AbstractJPackageTask::class.java).configureEach {
            val distributions = project.extensions.getByType(ComposeExtension::class.java)
                .extensions.getByType(DesktopExtension::class.java)
                .application.nativeDistributions
            if (explicitPackageVersion(distributions, targetFormat, host) == null) {
                this.packageVersion.set(packageVersion)
                if (host == PackageOs.MacOs && explicitPackageBuildVersion(distributions, targetFormat, host) == null) {
                    packageBuildVersion.set(packageVersion)
                }
            }
        }
    }
}
