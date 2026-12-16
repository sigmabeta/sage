plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.navscaffold"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The scaffold's signature names WidthClass and TopBarScroll; the list side-insets
                // local is its contract with scrollable content.
                api(projects.common.list)
                api(projects.common.ui.composables)
                api(projects.common.ui.listScreens)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
