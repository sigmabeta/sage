import net.sigmabeta.sage.plugins.desktop.PackageOs
import net.sigmabeta.sage.plugins.desktop.PrepareSystemJvmAppImage
import net.sigmabeta.sage.plugins.desktop.hostPackageOs
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

private const val PREPARE_TASK_PREFIX = "prepareSystemJvmAppImage"

/**
 * On a Linux host, packages `packageDeb` and `packageRpm` (and any classifier variants) from a shared
 * [PrepareSystemJvmAppImage] copy of their app image instead of bundling a JVM when jpackage runs. They depend on
 * the distribution's Java runtime through `--linux-package-deps`, and pass a custom icon with `--icon` because
 * jpackage skips its own `--icon` when given an app image. Other formats and hosts are untouched.
 */
internal fun Project.configureLinuxSystemJvmPackages(
    app: SageDesktopAppExtension,
    host: PackageOs = hostPackageOs(),
) {
    if (host != PackageOs.Linux) return
    afterEvaluate {
        val prepareTasks = mutableMapOf<String, TaskProvider<PrepareSystemJvmAppImage>>()
        tasks.withType(AbstractJPackageTask::class.java).forEach { packageTask ->
            val format = packageTask.targetFormat
            if (format != TargetFormat.Deb && format != TargetFormat.Rpm) return@forEach

            val formatPart = format.name.replaceFirstChar { it.uppercaseChar() }
            val taskName = packageTask.name
            if (!taskName.startsWith("package") || !taskName.endsWith(formatPart)) {
                throw GradleException("Cannot match Linux package task '$taskName' to its app-image task.")
            }
            val classifier = taskName.removePrefix("package").removeSuffix(formatPart)
            val sourceName = "create${classifier}Distributable"
            if (sourceName !in tasks.names) {
                throw GradleException("Linux package task '$taskName' needs app image task '$sourceName', which does not exist.")
            }
            val source = tasks.named(sourceName, AbstractJPackageTask::class.java)
            val prepare = prepareTasks.getOrPut(sourceName) {
                val prepareName = if (classifier.isEmpty()) PREPARE_TASK_PREFIX else "$PREPARE_TASK_PREFIX$classifier"
                val outputPath = if (classifier.isEmpty()) {
                    "compose/system-jvm-app-image"
                } else {
                    "compose/system-jvm-app-image/${classifier.lowercase()}"
                }
                val outputDirectory = layout.buildDirectory.dir(outputPath)
                tasks.register(prepareName, PrepareSystemJvmAppImage::class.java) {
                    group = "compose desktop"
                    description = "Prepares the app image to run on the system Java runtime."
                    dependsOn(source)
                    appImageDir.set(source.flatMap { it.destinationDir })
                    launcherName.set(source.flatMap { it.packageName })
                    this.outputDirectory.set(outputDirectory)
                }
            }

            packageTask.appImage.set(prepare.flatMap { it.outputDirectory })
            val dependency = if (format == TargetFormat.Deb) app.linuxDebDepends else app.linuxRpmRequires
            packageTask.freeArgs.addAll(
                dependency.map { value: String ->
                    val trimmed = value.trim()
                    if (trimmed.isEmpty()) emptyList<String>() else listOf("--linux-package-deps", trimmed)
                },
            )
            packageTask.freeArgs.addAll(
                packageTask.iconFile.map { icon -> listOf("--icon", icon.asFile.absolutePath) }
                    .orElse(emptyList()),
            )
        }
    }
}
