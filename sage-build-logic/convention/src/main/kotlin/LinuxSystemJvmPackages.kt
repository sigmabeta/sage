import net.sigmabeta.sage.plugins.desktop.PackageOs
import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmAppImage
import net.sigmabeta.sage.plugins.desktop.hostPackageOs
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

private const val PREPARE_TASK_PREFIX = "prepareSystemJvmAppImage"
private val linuxPackageTaskName = Regex("^package(.*)(Deb|Rpm)$")

/**
 * On a Linux host, packages `packageDeb` and `packageRpm` (and any classifier variants) from a shared
 * [PrepareSystemJvmAppImage] copy of their app image instead of bundling a JVM when jpackage runs. They depend on
 * the distribution's Java runtime through `--linux-package-deps`. jpackage only builds its Linux desktop entry and
 * `xdg-desktop-menu` scriptlets when the launcher has a custom icon or `--linux-shortcut` is passed: SAGE passes
 * `--linux-shortcut` and a `--resource-dir` prepared by the task with the launcher's icon, so packages keep the
 * desktop entry and gain `xdg-utils` as a dependency. Other formats and hosts are untouched.
 */
internal fun Project.configureLinuxSystemJvmPackages(
    app: SageDesktopAppExtension,
    host: PackageOs = hostPackageOs(),
) {
    if (host != PackageOs.Linux) return
    afterEvaluate {
        val prepareTasks = mutableMapOf<String, TaskProvider<PrepareSystemJvmAppImage>>()
        val packageTaskNames = tasks.names.mapNotNull { name ->
            val match = linuxPackageTaskName.matchEntire(name) ?: return@mapNotNull null
            name to match
        }.sortedBy { it.first }

        for ((taskName, match) in packageTaskNames) {
            val classifier = match.groupValues[1]
            val format = if (match.groupValues[2] == "Deb") TargetFormat.Deb else TargetFormat.Rpm
            val sourceName = "create${classifier}Distributable"
            if (sourceName !in tasks.names) {
                throw GradleException("Linux package task '$taskName' needs app image task '$sourceName', which does not exist.")
            }
            val source = tasks.named(sourceName, AbstractJPackageTask::class.java)
            val prepare = prepareTasks.getOrPut(sourceName) {
                val prepareName = if (classifier.isEmpty()) PREPARE_TASK_PREFIX else "$PREPARE_TASK_PREFIX$classifier"
                val suffix = if (classifier.isEmpty()) "main" else classifier.lowercase()
                val outputDirectory = layout.buildDirectory.dir("compose/system-jvm-app-image/$suffix")
                val resourcesDirectory = layout.buildDirectory.dir("compose/system-jvm-desktop-resources/$suffix")
                tasks.register(prepareName, PrepareSystemJvmAppImage::class.java) {
                    group = "compose desktop"
                    description = "Prepares the app image to run on the system Java runtime."
                    dependsOn(source)
                    appImageDir.set(source.flatMap { it.destinationDir.dir(it.packageName) })
                    iconFile.set(source.flatMap { it.iconFile })
                    launcherName.set(source.flatMap { it.packageName })
                    this.outputDirectory.set(outputDirectory)
                    this.resourcesDirectory.set(resourcesDirectory)
                }
            }

            tasks.named(taskName, AbstractJPackageTask::class.java).configure {
                appImage.set(prepare.flatMap { it.outputDirectory })
                val dependency = if (format == TargetFormat.Deb) app.linuxDebDepends else app.linuxRpmRequires
                freeArgs.addAll(
                    dependency.map { value: String ->
                        val trimmed = value.trim()
                        if (trimmed.isEmpty()) emptyList<String>() else listOf("--linux-package-deps", trimmed)
                    },
                )
                freeArgs.add("--linux-shortcut")
                freeArgs.addAll(
                    prepare.flatMap { it.resourcesDirectory.locationOnly }.map { directory ->
                        listOf("--resource-dir", directory.asFile.absolutePath)
                    },
                )
            }
        }
    }
}
