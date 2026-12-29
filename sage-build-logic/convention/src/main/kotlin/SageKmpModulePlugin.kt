import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import net.sigmabeta.sage.plugins.components.SageAndroidSdk
import net.sigmabeta.sage.plugins.components.SageJava
import net.sigmabeta.sage.plugins.components.configureDetekt
import net.sigmabeta.sage.plugins.components.configureKmpAndroidApiCheck
import net.sigmabeta.sage.plugins.components.configureKotlinWarningsAsErrors
import net.sigmabeta.sage.plugins.components.configureKtlint
import net.sigmabeta.sage.plugins.components.configureKspClasspathKey
import net.sigmabeta.sage.plugins.components.configureLint
import net.sigmabeta.sage.plugins.components.configureUniqueArchiveBaseName
import net.sigmabeta.sage.plugins.components.failOnEmptyConnectedDeviceTests
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.provideDelegate
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinHierarchyTemplate
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

/**
 * Kotlin Multiplatform convention for shared core modules that must run in both the Android app
 * and the JVM target. Mirrors [SageJvmModulePlugin]/[SageAndroidModulePlugin] ([SageJava], detekt,
 * warnings-as-errors) but produces a single multiplatform artifact with a
 * `jvm()` target and an Android library target (AGP 9's `com.android.kotlin.multiplatform.library`
 * — `com.android.library` is no longer compatible with the KMP plugin).
 *
 * Both targets are JVM-family, so `commonMain` (Kotlin common stdlib only — no `java.*`) is not
 * where most existing code can live. A `jvmSharedMain`/`jvmSharedTest` intermediate source set
 * sits between `commonMain` and the two platform source sets and is mapped to the legacy
 * `src/main/java` / `src/test/java` directories, so a module can adopt this plugin with no file
 * moves and no code changes; `java.*` stays available there. Pure code can be hoisted up into
 * `commonMain` incrementally later. Per-module `namespace` is set in the module build file via
 * `kotlin { android { namespace = "..." } }`.
 */
class SageKmpModulePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("org.jetbrains.kotlin.multiplatform")
                apply("com.android.kotlin.multiplatform.library")
                apply("dev.detekt")
            }

            extensions.configure<KotlinMultiplatformExtension> {
                jvm()

                (this as ExtensionAware).extensions.configure(
                    KotlinMultiplatformAndroidLibraryExtension::class.java,
                ) {
                    compileSdk {
                        version = release(SageAndroidSdk.COMPILE_SDK) { minorApiLevel = SageAndroidSdk.COMPILE_SDK_MINOR }
                    }
                    buildToolsVersion = SageAndroidSdk.BUILD_TOOLS
                    minSdk = SageAndroidSdk.MIN_SDK
                    // Enable the JVM-host (not on-device) test component for the Android target.
                    // Every shared module has a commonTest source set; without this AGP can't run
                    // those tests against the Android target and warns once per module at configure
                    // time. It also activates the `androidHostTest` source set that the jvmShared
                    // hierarchy below puts under `jvmSharedTest`. CI is unaffected — it invokes
                    // `jvmTest` explicitly, not `check`.
                    withHostTest { }
                    configureLint(lint)
                }

                configureKotlinWarningsAsErrors(this)

                applyJvmSharedHierarchy()
            }

            configureDetekt()
            configureKtlint()
            configureUniqueArchiveBaseName()
            configureKmpAndroidApiCheck()
            configureKspClasspathKey()
            failOnEmptyConnectedDeviceTests()

            // The Android target's compilations too: they are KotlinJvmCompile tasks, and it compiles no Java.
            tasks.withType<KotlinJvmCompile>().configureEach {
                compilerOptions.jvmTarget.set(SageJava.JVM_TARGET)
            }

            tasks.withType<Test>().configureEach {
                maxParallelForks = (Runtime.getRuntime().availableProcessors() / 3).coerceAtLeast(1)
            }
        }
    }
}

/**
 * Puts the `jvmShared` group between `common` and the two JVM-family targets through the hierarchy
 * template, so its `jvmSharedMain`/`jvmSharedTest` source sets come from the same DSL as every other
 * shared source set. Hand-written `dependsOn` edges would stop KGP from applying its default template
 * (and make it warn in every module of an app that doesn't switch the template off).
 *
 * The Android target here is AGP's `com.android.kotlin.multiplatform.library` target, which
 * `withAndroidTarget()` does not match (that only selects the legacy `androidTarget()`), so it is
 * picked by platform type. Its host-test compilation is in the `test` tree and so lands in
 * `jvmSharedTest`; the device-test compilation is in its own tree, which the default template leaves
 * alone, as before. The legacy `src/main/java` and `src/test/java` directories stay on the shared
 * source sets.
 */
@OptIn(ExperimentalKotlinGradlePluginApi::class)
private fun KotlinMultiplatformExtension.applyJvmSharedHierarchy() {
    applyHierarchyTemplate(KotlinHierarchyTemplate.default) {
        group("common") {
            group(JVM_SHARED) {
                withJvm()
                withCompilations { it.target.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }

    sourceSets.maybeCreate("${JVM_SHARED}Main").apply {
        kotlin.srcDir("src/main/java")
        resources.srcDir("src/main/resources")
    }
    sourceSets.maybeCreate("${JVM_SHARED}Test").apply {
        kotlin.srcDir("src/test/java")
        resources.srcDir("src/test/resources")
    }
}

private const val JVM_SHARED = "jvmShared"
