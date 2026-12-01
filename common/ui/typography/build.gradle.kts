plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.ui.typography"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // `Typography` and `FontFamily` appear in the public signature.
                api(libs.jetbrains.compose.material3)
                api(libs.jetbrains.compose.ui)
            }
        }

        // Not commonTest: Compose text types load Skiko, which the Node test runner cannot.
        named("jvmSharedTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
