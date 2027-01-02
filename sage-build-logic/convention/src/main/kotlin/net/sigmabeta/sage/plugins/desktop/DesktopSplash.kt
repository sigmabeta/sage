package net.sigmabeta.sage.plugins.desktop

import org.gradle.api.Project
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import org.gradle.kotlin.dsl.register
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

/** The splash image an app has without setting one, relative to its module and used when the file exists. */
internal const val DEFAULT_SPLASH_IMAGE = "src/main/splash/splash.png"

/** The launcher option that makes Java show an image before it starts the app. */
private const val SPLASH_OPTION = "-splash:"

/** The image's name among the app's resources, whatever the app's own file is called. */
private const val PACKAGED_SPLASH = "splash.png"

/** Compose's task that gathers the files every app image, plain or release, gets in `$APPDIR/resources`. */
private const val APP_RESOURCES_TASK = "prepareAppResources"

/** Compose's tasks that run the app from the build. */
private val RUN_TASKS = setOf("run", "runRelease")

/** Shows [image] where the build has it: `run` and `runRelease` have no `$APPDIR`. */
internal abstract class SplashArgument : CommandLineArgumentProvider {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val image: RegularFileProperty

    override fun asArguments(): Iterable<String> = listOf(SPLASH_OPTION + image.get().asFile.absolutePath)
}

/**
 * Makes Java show [image] from process start: packaged among the app's resources and named in every launcher's
 * arguments, and by its own path in `run` and `runRelease`. Without an image, or when `compose.desktop.application`'s
 * `jvmArgs` have a `-splash:` already, nothing is changed. One set on the `run` task itself is not seen, and [image]
 * then wins.
 *
 * The argument goes to Compose's tasks and not into the application's `jvmArgs`, which the launchers and the run tasks
 * share although the path differs.
 *
 * In a dev build ([debugStripes] is true) the image is first stamped with debug stripes by
 * [DEBUG_SPLASH_TASK]; release and nightly builds use the app's own file.
 *
 * Call it once the Compose plugin is applied: its `afterEvaluate` then runs after Compose has registered its tasks, so
 * what it adds to a task comes after Compose has set that task's arguments. A module without
 * `compose.desktop.application` has none of the tasks.
 */
internal fun Project.configureDesktopSplash(image: Provider<RegularFile>, debugStripes: Boolean) {
    afterEvaluate {
        if (!showsSplash(image)) return@afterEvaluate
        showSplash(if (debugStripes) stampSplash(image) else image)
    }
}

/** Asks for the application last: reading it creates one in a module without `compose.desktop.application`. */
private fun Project.showsSplash(image: Provider<RegularFile>): Boolean = image.isPresent &&
    APP_RESOURCES_TASK in tasks.names &&
    composeDesktopApplication().jvmArgs.none { it.startsWith(SPLASH_OPTION) }

/**
 * Stamps the splash in a cacheable task and returns its output file under [image]'s own file name. Java's splash
 * loader detects the format from the content, so PNG bytes under a `.gif` or `.jpg` name are fine.
 */
private fun Project.stampSplash(image: Provider<RegularFile>): Provider<RegularFile> {
    val stamp = tasks.register<StampDebugStripes>(DEBUG_SPLASH_TASK) {
        description = "Stamps debug stripes on the app's splash image."
        images.from(image)
        outputDirectory.set(layout.buildDirectory.dir("$DEBUG_STRIPES_DIRECTORY/splash"))
    }
    return stamp.flatMap { task ->
        task.outputDirectory.zip(image) { directory, file ->
            directory.file(file.asFile.name)
        }
    }
}

private fun Project.showSplash(image: Provider<RegularFile>) {
    tasks.named(APP_RESOURCES_TASK, Sync::class.java).configure {
        // A copy skips a file that isn't there; as an input it fails the build instead.
        inputs.file(image).withPropertyName("sageSplashImage").withPathSensitivity(PathSensitivity.NONE)
        from(image) { rename { PACKAGED_SPLASH } }
    }
    tasks.withType(AbstractJPackageTask::class.java).configureEach {
        if (targetFormat == TargetFormat.AppImage) {
            launcherJvmArgs.add("$SPLASH_OPTION\$APPDIR/resources/$PACKAGED_SPLASH")
        }
    }
    tasks.withType(JavaExec::class.java).named { it in RUN_TASKS }.configureEach {
        jvmArgumentProviders.add(objects.newInstance(SplashArgument::class.java).also { it.image.set(image) })
    }
}
