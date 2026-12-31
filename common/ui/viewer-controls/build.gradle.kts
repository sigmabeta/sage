plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.viewer"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Public signatures name the actions and events, dispatchers, the screen-on lock and the strips.
                api(projects.common.appcomm)
                api(projects.common.coroutines)
                api(projects.common.wakelocks)
                api(projects.common.ui.pageStrip)

                // The error page, the buttons' icons and the side insets they clear.
                implementation(projects.common.ui.components)
                implementation(projects.common.ui.composables)
                implementation(projects.common.ui.iconsReal)
                implementation(projects.common.ui.listScreens)
                // ViewerChrome asks the shell to hide its bars.
                implementation(projects.common.ui.navScaffold)
                implementation(projects.common.ui.tabShell)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        // The device tests compile jvmTest's sources too.
        named("androidDeviceTest") {
            dependencies {
                implementation(libs.kotlinx.coroutines.test)
                // HideSystemBarsDeviceTest reads the bars of its Activity's window.
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.core.ktx)
            }
        }
    }
}

dependencies {
    // LocalActivity, for the window whose system bars ViewerChrome hides.
    add("androidMainImplementation", libs.androidx.activity.compose)
    add("androidMainImplementation", libs.androidx.core.ktx)
}
