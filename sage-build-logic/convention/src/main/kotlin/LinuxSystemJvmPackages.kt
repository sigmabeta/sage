import net.sigmabeta.sage.plugins.desktop.PackageOs
import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmAppImage
import net.sigmabeta.sage.plugins.desktop.hostPackageOs
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

private const val PREPARE_TASK_PREFIX = "prepareSystemJvmAppImage"
private const val RESOURCES_TASK_PREFIX = "prepareLinuxPackageResources"
private const val RESOURCE_DIR_OPTION = "--resource-dir"
private val linuxPackageTaskName = Regex("^package(.*)(Deb|Rpm)$")

/**
 * On a Linux host, packages `packageDeb` and `packageRpm` (and any classifier variants) from a shared
 * [PrepareSystemJvmAppImage] copy of their app image instead of the one that bundles a JVM. They depend on
 * the distribution's Java runtime through `--linux-package-deps`.
 *
 * jpackage only builds its Linux desktop entry, `xdg-desktop-menu` scriptlets and `xdg-utils` dependency when
 * `--linux-shortcut` is passed, so SAGE adds it. jpackage ignores `--icon` when it packages an app image, so the
 * launcher icon comes from a `--resource-dir`, under the name jpackage looks for: `<launcher name>.png`. Other
 * formats and hosts are untouched.
 *
 * Compose creates the app image in a hidden `create<Classifier>DistributableImpl` task, which has jpackage's settings.
 * `create<Classifier>Distributable` only depends on it and on whatever else completes the image, so that is the one
 * to wait for.
 */
internal fun Project.configureLinuxSystemJvmPackages(
    app: SageDesktopAppExtension,
    host: PackageOs = hostPackageOs(),
) {
    if (host != PackageOs.Linux) return
    afterEvaluate {
        val prepareTasks = mutableMapOf<String, TaskProvider<PrepareSystemJvmAppImage>>()
        val resourceTasks = mutableMapOf<String, TaskProvider<Sync>>()
        val packageTaskNames = tasks.names.mapNotNull { name ->
            val match = linuxPackageTaskName.matchEntire(name) ?: return@mapNotNull null
            name to match
        }.sortedBy { it.first }

        for ((taskName, match) in packageTaskNames) {
            val classifier = match.groupValues[1]
            val format = if (match.groupValues[2] == "Deb") TargetFormat.Deb else TargetFormat.Rpm
            val sourceName = "create${classifier}Distributable"
            val jpackageName = "${sourceName}Impl"
            listOf(sourceName, jpackageName).filter { it !in tasks.names }.forEach { missing ->
                throw GradleException("Linux package task '$taskName' needs app image task '$missing', which does not exist.")
            }
            val source = tasks.named(sourceName)
            val jpackage = tasks.named(jpackageName, AbstractJPackageTask::class.java)
            val packageName = jpackage.flatMap { it.packageName }
            val variant = if (classifier.isEmpty()) "main" else classifier.lowercase()
            val prepare = prepareTasks.getOrPut(sourceName) {
                val outputDirectory = layout.buildDirectory.dir("compose/system-jvm-app-image/$variant")
                tasks.register("$PREPARE_TASK_PREFIX$classifier", PrepareSystemJvmAppImage::class.java) {
                    group = "compose desktop"
                    description = "Prepares the app image to run on the system Java runtime."
                    dependsOn(source)
                    appImageDir.set(jpackage.flatMap { it.destinationDir.dir(it.packageName) })
                    launcherName.set(packageName)
                    this.outputDirectory.set(outputDirectory)
                }
            }
            val resourceDirectory = layout.buildDirectory.dir("compose/linux-package-resources/$variant")
            val resources = resourceTasks.getOrPut(sourceName) {
                tasks.register("$RESOURCES_TASK_PREFIX$classifier", Sync::class.java) {
                    group = "compose desktop"
                    description = "Prepares the launcher icon for jpackage's desktop integration."
                    // Without an icon of the app's own, this is the one Compose unpacks for the app image.
                    dependsOn(source)
                    inputs.property("launcherName", packageName)
                    from(jpackage.flatMap { it.iconFile })
                    into(resourceDirectory)
                    rename { "${packageName.get()}.png" }
                }
            }

            tasks.named(taskName, AbstractJPackageTask::class.java).configure {
                dependsOn(resources)
                appImage.set(prepare.flatMap { it.outputDirectory })
                val dependency = if (format == TargetFormat.Deb) app.linuxDebDepends else app.linuxRpmRequires
                freeArgs.addAll(
                    dependency.map { value: String ->
                        val trimmed = value.trim()
                        if (trimmed.isEmpty()) emptyList<String>() else listOf("--linux-package-deps", quoted(trimmed))
                    },
                )
                freeArgs.add("--linux-shortcut")
                freeArgs.addAll(resourceDirectory.map { listOf(RESOURCE_DIR_OPTION, quoted(it.asFile.absolutePath)) })
                doFirst { requireOneResourceDir(name, (this as AbstractJPackageTask).freeArgs.get()) }
            }
        }
    }
}

/** jpackage would use only one of two resource folders, without a word about the other. */
private fun requireOneResourceDir(taskName: String, args: List<String>) {
    if (args.count { it.trim() == RESOURCE_DIR_OPTION } > 1) {
        throw GradleException(
            "'$taskName' was given a $RESOURCE_DIR_OPTION in its freeArgs, but SAGE passes its own there, with the " +
                "app's icon. Remove the option: jpackage takes only one.",
        )
    }
}

/** Quoted, because Compose writes free arguments as they are into jpackage's argument file, which splits them at spaces. */
private fun quoted(argument: String): String = "\"$argument\""
