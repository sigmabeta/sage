package net.sigmabeta.sage.plugins.components

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.withType

internal fun Project.configureAndroidCompose(
    commonExtension: CommonExtension,
) {
    commonExtension.apply {
        buildFeatures.compose = true

        configureKotlinCompose()

        dependencies {
            val bom = libs.findLibrary("androidx-compose-bom").get()

            add("implementation", platform(bom))
            add("androidTestImplementation", platform(bom))

            add("implementation", libs.findLibrary("androidx-compose-material3").get())
            add("implementation", libs.findLibrary("androidx-compose-foundation").get())
            add("implementation", libs.findLibrary("androidx-compose-runtime-tracing").get())
            add("implementation", libs.findLibrary("androidx-compose-ui-tooling-preview").get())

            add("debugImplementation", libs.findLibrary("androidx-compose-ui-tooling").get())
        }
    }
}

/**
 * The Compose switch of an application module, without the library plugin's dependencies, compiler
 * stability configuration or reports: the apps differ on those, so they stay in the module.
 */
internal fun configureAndroidComposeApp(commonExtension: CommonExtension) {
    commonExtension.buildFeatures.compose = true
}

private fun Project.configureKotlinCompose() {
    // Compose-compiler config (stability conf + reports/metrics) is shared with the Multiplatform
    // path (SageComposeKmpModulePlugin) via this helper.
    configureComposeCompiler()

    tasks.withType<Test> {
        maxParallelForks = (Runtime.getRuntime().availableProcessors() / 3).coerceAtLeast(1)
    }
}
