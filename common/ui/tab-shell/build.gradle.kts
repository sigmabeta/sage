plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.tabshell"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The configured shell is the scaffold; its public API names WidthClass, ShellNavItem,
                // ShellChrome, TopBarCollapse and TopBarScroll from these modules.
                api(projects.common.ui.navScaffold)
                api(projects.common.ui.composables)
                // The title model reported by screens is part of the shell's public API.
                api(projects.common.ui.components)
                // The public tab, screen and route types are Voyager's.
                api(libs.voyager.navigator)
                api(libs.voyager.tab.navigator)
                implementation(projects.common.ui.voyager)
                // shellTabViewModelStoreOwner() returns a ViewModelStoreOwner.
                api(libs.androidx.lifecycle.viewmodel)
                // LocalShellBrowserNavigation exposes the Compose-free browser bridge contract.
                api(projects.common.webShell)
                // ShellDeepLinkSource.pending is a StateFlow.
                api(projects.common.coroutines)
            }
        }

        named("jvmMain") {
            dependencies {
                // DesktopShellPlatformBack takes a Flow and wraps the shell with the mouse back button.
                api(libs.kotlinx.coroutines.core)
                implementation(projects.common.ui.desktopWindow)
            }
        }

        named("jvmTest") {
            // Specs for the desktop only: src/jvmTest/kotlin is compiled for the device as well.
            kotlin.srcDir("src/jvmTest/desktopOnly")
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.androidx.lifecycle.viewModelCompose)
                // The shared list pane UI test drives a real ListScreen inside the shell.
                implementation(projects.common.ui.listScreens)
            }
        }

        // The device tree mirrors jvmTest's specs, so it compiles them against the same libraries.
        named("androidDeviceTest") {
            dependencies {
                implementation(libs.androidx.lifecycle.viewModelCompose)
                // SageTabShellActivityTest hosts the shell in a real Activity.
                implementation(libs.androidx.activity.compose)
                implementation(projects.common.ui.listScreens)
            }
        }
    }
}

dependencies {
    // The Android actual of ShellPlatformBack routes system Back through activity-compose's BackHandler.
    add("androidMainImplementation", libs.androidx.activity.compose)
}
