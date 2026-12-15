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
                // The public tab, screen and route types are Voyager's.
                api(libs.voyager.navigator)
                api(libs.voyager.tab.navigator)
                implementation(libs.voyager.transitions)
                implementation(projects.common.ui.voyager)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
