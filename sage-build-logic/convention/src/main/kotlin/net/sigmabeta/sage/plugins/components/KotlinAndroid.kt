package net.sigmabeta.sage.plugins.components

import com.android.build.api.dsl.CommonExtension
import dev.detekt.gradle.Detekt
import dev.detekt.gradle.DetektCreateBaselineTask
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.provideDelegate
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType
import org.jlleitschuh.gradle.ktlint.KtlintExtension
import org.jlleitschuh.gradle.ktlint.tasks.BaseKtLintCheckTask
import org.jetbrains.kotlin.gradle.dsl.HasConfigurableKotlinCompilerOptions
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmCompilerOptions
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

internal fun Project.configureKotlinAndroid(
    commonExtension: CommonExtension,
    ndkVersion: String? = SageAndroidSdk.NDK,
) {
    configureAndroidLibraryDefaults(commonExtension, ndkVersion = ndkVersion)
    configureKotlin<KotlinAndroidProjectExtension>(libraryOptions = true)
}

/**
 * The Kotlin and Android defaults of an application or benchmark module: SDK levels, the Java
 * level ([SageJava]), the NDK ([SageAndroidSdk.NDK], left unset under `sage.android.skipNative`),
 * detekt, ktlint, lint and the warnings-as-errors switch. This pins the NDK because AGP strips the
 * app's native libraries with it; without that NDK installed it only warns and packages them
 * unstripped. Unlike [configureKotlinAndroid] it leaves the test fork count to the module.
 * Everything is set when the plugin is applied, so the module's own script overrides it by
 * assigning afterwards.
 */
internal fun Project.configureKotlinAndroidApp(
    commonExtension: CommonExtension,
) {
    configureAndroidLibraryDefaults(commonExtension, ndkVersion = if (skipNative) null else SageAndroidSdk.NDK)
    configureKotlin<KotlinAndroidProjectExtension>(libraryOptions = false)
}

/**
 * Android DSL defaults shared by the library, application and benchmark conventions: SDK levels,
 * NDK, the Java level ([SageJava]) and lint (see [configureLint]).
 */
internal fun Project.configureAndroidLibraryDefaults(
    commonExtension: CommonExtension,
    ndkVersion: String? = SageAndroidSdk.NDK,
) {
    commonExtension.apply {
        compileSdk {
            version = release(SageAndroidSdk.COMPILE_SDK) { minorApiLevel = SageAndroidSdk.COMPILE_SDK_MINOR }
        }
        buildToolsVersion = SageAndroidSdk.BUILD_TOOLS
        if (ndkVersion != null) {
            this.ndkVersion = ndkVersion
        }

        defaultConfig.minSdk = SageAndroidSdk.MIN_SDK

        compileOptions.apply {
            sourceCompatibility = SageJava.VERSION
            targetCompatibility = SageJava.VERSION
        }

        configureLint(lint)
    }
}

internal fun Project.configureKotlinJvm() {
    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = SageJava.VERSION
        targetCompatibility = SageJava.VERSION
    }

    configureKotlin<KotlinJvmProjectExtension>(libraryOptions = true)
}

private inline fun <reified T : KotlinBaseExtension> Project.configureKotlin(
    libraryOptions: Boolean,
) = configure<T> {
    configureDetekt()
    configureKtlint()
    configureKspClasspathKey()

    val kotlin: HasConfigurableKotlinCompilerOptions<KotlinJvmCompilerOptions> = when (this) {
        is KotlinAndroidProjectExtension -> this
        is KotlinJvmProjectExtension -> this
        else -> TODO("Unsupported project extension $this ${T::class}")
    }
    kotlin.compilerOptions.jvmTarget.set(SageJava.JVM_TARGET)
    configureKotlinWarningsAsErrors(kotlin)

    if (libraryOptions) {
        tasks.withType<Test> {
            maxParallelForks = (Runtime.getRuntime().availableProcessors() / 3).coerceAtLeast(1)
        }
    }
}

/**
 * Whether lint covers every Kotlin source set. Read as a Gradle property, which belongs to the build
 * the project is in and is safe under isolated projects, unlike state hung on `Gradle`.
 */
private fun Project.analyseAllSources(): Boolean =
    providers.gradleProperty("sage.analyseAllSources").orNull.toBoolean()

internal fun Project.configureDetekt() {
    with(pluginManager) {
        apply("dev.detekt")
    }

    // Opt-in: `sage.detekt.sharedRules=true` layers SAGE's shared rules under the app's file. Without it
    // the setup is the one apps have always had, so bumping SAGE alone changes no findings.
    val setup = detektSetup(providers.gradleProperty("sage.detekt.sharedRules").orNull)
    val sharedConfig = if (DetektConfigLayer.Shared in setup.layers) {
        tasks.register<WriteBundledResourceTask>("sageDetektConfig") {
            description = "Writes SAGE's shared detekt rule set, which opted-in modules use."
            resource.set(SageDetektRules.RESOURCE)
            missingMessage.set(SageDetektRules.MISSING)
            outputFile.set(layout.buildDirectory.file("sage/detekt-config.yml"))
        }
    } else {
        null
    }

    extensions.configure<DetektExtension> {
        config.setFrom()
        setup.layers.forEach { layer ->
            when (layer) {
                DetektConfigLayer.App -> config.from("${rootDir.absolutePath}/detekt-config.yml")
                DetektConfigLayer.Shared -> config.from(requireNotNull(sharedConfig).flatMap { it.outputFile })
            }
        }
        buildUponDefaultConfig.set(setup.buildUponDefaultConfig)
        baseline.set(layout.projectDirectory.file("detekt-baseline.xml"))
    }

    // Compose-resource / KSP codegen registers generated sources (Res.kt, *Strings*.kt,
    // *_Impl.kt) into the Kotlin source sets with absolute paths; exclude anything under a build
    // dir so detekt only sees hand-written code. A source-root-relative glob wouldn't match the
    // absolute-path entries, hence the path predicate.
    tasks.withType<Detekt>().configureEach {
        exclude { it.file.path.contains("/build/") }
    }

    configureDetektReports()

    // Detekt's default source is src/main, which leaves every multiplatform source set (commonMain,
    // jvmMain, androidMain, jsMain, jvmSharedMain) and every test source set unchecked: the task
    // reports NO-SOURCE. When the build asks for it (SAGE's own does, in gradle.properties),
    // analyse every Kotlin file under src as text, so a new source set needs no wiring and a JS one
    // needs no JS toolchain. Baselines are generated from the same files.
    if (analyseAllSources()) {
        val allKotlin = layout.projectDirectory.dir("src").asFileTree.matching { include("**/*.kt") }
        tasks.withType<Detekt>().configureEach { setSource(allKotlin) }
        tasks.withType<DetektCreateBaselineTask>().configureEach { setSource(allKotlin) }
    }
}

/**
 * Leaves SARIF off unless a module turns it back on: it writes about 125 KiB per module per run, mostly rule
 * descriptions, and nothing reads it. A module's own `configureEach` runs after this and wins.
 */
internal fun Project.configureDetektReports() {
    tasks.withType<Detekt>().configureEach {
        reports.sarif.required.set(false)
    }
}

/**
 * ktlint, mirroring [configureDetekt]: applies the plugin (runtime provided by the consuming
 * build's root via `alias(libs.plugins.ktlint) apply false`), pins the engine to the catalog's
 * `ktlintTool` version so the ruleset doesn't drift, and excludes generated sources under build
 * dirs. Applied per-module by the base plugins, so ktlint stays co-resident with each module's
 * Kotlin plugin — which ktlint-gradle's multiplatform integration requires.
 */
internal fun Project.configureKtlint() {
    with(pluginManager) {
        apply("org.jlleitschuh.gradle.ktlint")
    }

    // A build without the catalog (a plugin test's project) keeps the ktlint plugin's own default.
    val ktlintToolVersion = extensions.findByType(VersionCatalogsExtension::class.java)
        ?.named("libs")
        ?.findVersion("ktlintTool")
        ?.get()
        ?.requiredVersion

    extensions.configure<KtlintExtension> {
        if (ktlintToolVersion != null) version.set(ktlintToolVersion)
    }

    tasks.withType<BaseKtLintCheckTask>().configureEach {
        exclude { it.file.path.contains("/build/") }
    }

    // The JS source sets exist only under -Psage.js=true, so without it ktlint never sees them. When
    // the build asks for every source set to be analysed (SAGE's own, see gradle.properties),
    // check the JS directories as text with the matching common check: no JS toolchain needed.
    if (analyseAllSources()) {
        mapOf("jsMain" to "commonMain", "jsTest" to "commonTest").forEach { (dir, common) ->
            val jsSources = layout.projectDirectory.dir("src/$dir")
            val checkName = "runKtlintCheckOver${common.replaceFirstChar(Char::uppercase)}SourceSet"
            tasks.matching { it.name == checkName }.configureEach {
                val commonSources = this@configureKtlint.extensions.getByType<KotlinMultiplatformExtension>()
                    .sourceSets.getByName(common).kotlin.sourceDirectories
                // Both together: since ktlint-gradle 15, the task's `source(...)` replaces its sources instead of
                // adding to them, so passing only the JS directory would leave the common one unchecked.
                (this as BaseKtLintCheckTask).setSource(files(commonSources, jsSources))
            }
        }
    }
}
