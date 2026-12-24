plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.search"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The screen's signature names ListModel, ActionSink and ImmutableList; the side-insets
                // local and the default row renderer come from the two UI modules below.
                api(projects.common.appcomm)
                api(projects.common.ui.components)
                api(projects.common.ui.listScreens)
                api(libs.kotlinx.collections.immutable)

                implementation(projects.common.ui.composables)
                implementation(projects.common.ui.iconsReal)
                // The shared screen side margin the grid pads its sides with.
                implementation(projects.common.ui.navScaffold)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        // The device tests compile jvmTest's sources too.
        listOf("jvmTest", "androidDeviceTest").forEach { tests ->
            named(tests) {
                dependencies {
                    implementation(projects.common.ui.keyboardFocus)
                }
            }
        }
    }
}
