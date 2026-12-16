plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.ui.theme"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // `ColorScheme` and `Typography` appear in the public signature.
                api(libs.jetbrains.compose.material3)
                api(libs.jetbrains.compose.ui)
                // The shared type-scale builder travels with the theme that applies it.
                api(projects.common.ui.typography)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
