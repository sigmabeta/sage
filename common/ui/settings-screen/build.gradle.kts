plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.settings"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Public model, action, event and string signatures, plus the settings managers and
                // app info the state and view model consume.
                api(projects.common.appcomm)
                api(projects.common.list)
                api(projects.common.ui.components)
                api(projects.common.settings.general)
                api(projects.common.appinfo)
                api(projects.common.ui.strings)
                api(projects.common.telemetry)

                // Build-date formatting and the content host's list/composable plumbing.
                implementation(projects.common.time)
                implementation(projects.common.ui.listScreens)
                implementation(projects.common.ui.composables)
                // The shared screen side margin the content host defaults to.
                implementation(projects.common.ui.navScaffold)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        // The device tests compile jvmTest's sources too.
        listOf("jvmTest", "androidDeviceTest").forEach { tests ->
            named(tests) {
                dependencies {
                    implementation(projects.testing.testSupport)
                }
            }
        }
    }
}
