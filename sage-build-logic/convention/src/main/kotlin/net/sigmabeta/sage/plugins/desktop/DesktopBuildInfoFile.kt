package net.sigmabeta.sage.plugins.desktop

import net.sigmabeta.sage.plugins.buildinfo.BUILD_INFO_FILE
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoOverrideSettings
import net.sigmabeta.sage.plugins.buildinfo.registerGenerateBuildInfoFile
import org.gradle.api.Project
import org.gradle.api.tasks.PathSensitivity
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/** Where [BUILD_INFO_FILE] is under a Linux package's folder, `/opt/<package>`. Other programs read it there. */
const val INSTALLED_BUILD_INFO_PATH = "lib/$BUILD_INFO_FILE"

/**
 * On a Linux host, puts a generated [BUILD_INFO_FILE] at [INSTALLED_BUILD_INFO_PATH] in every app image Compose
 * creates, the release one included. Every Linux package is made from one of those images, with its bundled runtime or
 * without ([PrepareSystemJvmAppImage] copies the file along), so they all install it at the same path.
 *
 * It is added once jpackage has run. macOS signs its
 * image while jpackage creates it, and a file added later would break the signature, so other hosts are left alone.
 */
internal fun Project.installBuildInfoFile(settings: BuildInfoOverrideSettings, host: PackageOs = hostPackageOs()) {
    if (host != PackageOs.Linux) return
    val generate = registerGenerateBuildInfoFile("generateDesktopBuildInfoFile", settings) {
        description = "Generates the $BUILD_INFO_FILE that Linux packages install from overrides, or git's branch and commit."
        outputDirectory.set(layout.buildDirectory.dir("generated/desktopBuildInfoFile"))
    }
    val buildInfo = generate.flatMap { it.outputDirectory.file(BUILD_INFO_FILE) }
    tasks.withType(AbstractJPackageTask::class.java).configureEach {
        if (targetFormat != TargetFormat.AppImage) return@configureEach
        val image = destinationDir.dir(packageName)
        inputs.file(buildInfo).withPropertyName("sageBuildInfo").withPathSensitivity(PathSensitivity.NONE)
        doLast { installReadable(buildInfo.get().asFile, File(image.get().asFile, INSTALLED_BUILD_INFO_PATH)) }
    }
}

/** Copies [source] to [target], readable by every user whatever the building user's umask is. */
private fun installReadable(source: File, target: File) {
    source.copyTo(target, overwrite = true)
    Files.setPosixFilePermissions(target.toPath(), PosixFilePermissions.fromString("rw-r--r--"))
}
