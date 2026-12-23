package net.sigmabeta.sage.plugins.android

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register

/** The module's own R8 rules, read when the file exists. */
const val APP_R8_RULES_FILE = "proguard-rules.pro"

/** Writes SAGE's shared R8 rules for the module's minified variants. */
const val SHARED_R8_RULES_TASK = "generateSageR8Rules"

/** The R8 rules SAGE ships for every app, bundled with the build logic as a resource. */
internal object SageR8Rules {
    private const val RESOURCE = "/net/sigmabeta/sage/r8/sage-android-app-rules.pro"

    fun text(): String = requireNotNull(SageR8Rules::class.java.getResourceAsStream(RESOURCE)) {
        "SAGE's shared R8 rules are missing from the build logic: $RESOURCE"
    }.use { it.readBytes().toString(Charsets.UTF_8) }
}

/** Writes the shared rules to a file, because R8 reads rules from files and the bundled copy lives in the build-logic jar. */
@CacheableTask
internal abstract class SageR8RulesTask : DefaultTask() {
    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun write() {
        outputFile.get().asFile.writeText(SageR8Rules.text())
    }
}

/**
 * Minifies `release` with R8 and shrinks its resources, with AGP's optimize defaults and the module's
 * [APP_R8_RULES_FILE]. A build type made with `initWith(release)` in the module's script inherits all of it.
 *
 * AGP rejects resource shrinking without minification, so a build type that ends up unminified loses resource shrinking
 * too: `isMinifyEnabled = false` is the whole opt-out. `isShrinkResources = false` alone keeps R8.
 *
 * SAGE's shared rules reach every minified variant, whatever its build type or its proguard files. They come from the
 * plugin and not from a SAGE library, because AGP refuses global options such as `-renamesourcefileattribute` in a
 * library's consumer rules.
 */
internal fun Project.configureReleaseShrinking() {
    extensions.configure<ApplicationExtension> {
        buildTypes.getByName("release").apply {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFile(getDefaultProguardFile("proguard-android-optimize.txt"))
            // AGP fails a build that names a missing rules file.
            if (file(APP_R8_RULES_FILE).exists()) proguardFile(APP_R8_RULES_FILE)
        }
    }

    val sharedRules = tasks.register<SageR8RulesTask>(SHARED_R8_RULES_TASK) {
        description = "Writes SAGE's shared R8 rules, which every minified variant uses."
        outputFile.set(layout.buildDirectory.file("generated/sage/r8/sage-android-app-rules.pro"))
    }
    extensions.configure<ApplicationAndroidComponentsExtension> {
        finalizeDsl { android ->
            android.buildTypes.filterNot { it.isMinifyEnabled }.forEach { it.isShrinkResources = false }
        }
        onVariants { variant ->
            if (variant.isMinifyEnabled) variant.proguardFiles.add(sharedRules.flatMap { it.outputFile })
        }
    }
}
