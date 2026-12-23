import net.sigmabeta.sage.plugins.desktop.PackageOs
import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmAppImage
import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmJpackage
import net.sigmabeta.sage.plugins.desktop.hostPackageOs
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.io.File

private const val PREPARE_TASK_PREFIX = "prepareSystemJvmAppImage"
private const val JPACKAGE_TASK_PREFIX = "prepareSystemJvmJpackage"
private val linuxPackageTaskName = Regex("^package(.*)(Deb|Rpm)$")

/**
 * On a Linux host, packages `packageDeb` and `packageRpm` (and any classifier variants) from a shared
 * [PrepareSystemJvmAppImage] copy of their app image instead of bundling a JVM when jpackage runs. They depend on
 * the distribution's Java runtime through `--linux-package-deps`.
 *
 * jpackage only builds its Linux desktop entry, `xdg-desktop-menu` scriptlets and `xdg-utils` dependency when
 * `--linux-shortcut` is passed, so SAGE adds it. Compose appends its own empty `--resource-dir` after free arguments
 * and jpackage ignores `--icon` in app-image mode, so each package task runs with a [PrepareSystemJvmJpackage]
 * wrapper as its `javaHome`: the wrapper seeds Compose's resource directory with the launcher icon before execing
 * jpackage. Other formats and hosts are untouched.
 */
internal fun Project.configureLinuxSystemJvmPackages(
    app: SageDesktopAppExtension,
    host: PackageOs = hostPackageOs(),
) {
    if (host != PackageOs.Linux) return
    afterEvaluate {
        val prepareTasks = mutableMapOf<String, TaskProvider<PrepareSystemJvmAppImage>>()
        val jpackageTasks = mutableMapOf<String, TaskProvider<PrepareSystemJvmJpackage>>()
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
                val outputPath = if (classifier.isEmpty()) {
                    "compose/system-jvm-app-image/main"
                } else {
                    "compose/system-jvm-app-image/${classifier.lowercase()}"
                }
                val outputDirectory = layout.buildDirectory.dir(outputPath)
                tasks.register(prepareName, PrepareSystemJvmAppImage::class.java) {
                    group = "compose desktop"
                    description = "Prepares the app image to run on the system Java runtime."
                    dependsOn(source)
                    appImageDir.set(source.flatMap { it.destinationDir.dir(it.packageName) })
                    launcherName.set(source.flatMap { it.packageName })
                    this.outputDirectory.set(outputDirectory)
                }
            }
            val wrapper = jpackageTasks.getOrPut(sourceName) {
                val wrapperName = if (classifier.isEmpty()) JPACKAGE_TASK_PREFIX else "$JPACKAGE_TASK_PREFIX$classifier"
                val wrapperPath = if (classifier.isEmpty()) {
                    "compose/system-jvm-jpackage/main"
                } else {
                    "compose/system-jvm-jpackage/${classifier.lowercase()}"
                }
                val wrapperDirectory = layout.buildDirectory.dir(wrapperPath)
                tasks.register(wrapperName, PrepareSystemJvmJpackage::class.java) {
                    group = "compose desktop"
                    description = "Prepares a jpackage wrapper that seeds the launcher icon for desktop integration."
                    dependsOn(source)
                    jpackageExecutable.set(
                        source.flatMap { sourceTask ->
                            sourceTask.javaHome.map { home -> File(home, "bin/jpackage").absolutePath }
                        },
                    )
                    iconFile.set(source.flatMap { it.iconFile })
                    launcherName.set(source.flatMap { it.packageName })
                    this.wrapperDirectory.set(wrapperDirectory)
                }
            }

            tasks.named(taskName, AbstractJPackageTask::class.java).configure {
                appImage.set(prepare.flatMap { it.outputDirectory })
                val dependency = if (format == TargetFormat.Deb) app.linuxDebDepends else app.linuxRpmRequires
                freeArgs.addAll(
                    dependency.map { value: String ->
                        val trimmed = value.trim()
                        // Quoted, because Compose writes free arguments as they are into jpackage's argument file,
                        // which splits them at spaces.
                        if (trimmed.isEmpty()) emptyList<String>() else listOf("--linux-package-deps", "\"$trimmed\"")
                    },
                )
                freeArgs.add("--linux-shortcut")
                dependsOn(wrapper)
                javaHome.set(
                    wrapper.flatMap { it.wrapperDirectory.locationOnly }.map { directory ->
                        directory.asFile.absolutePath
                    },
                )
            }
        }
    }
}
