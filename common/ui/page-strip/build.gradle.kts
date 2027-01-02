plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.ui.pagestrip"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The strip's image source: the whole-document region decoder and its factory.
                api(projects.common.pdf)
                // Which keys Turn: the strip takes those a page-turning pedal sends. A public signature names PedalKey.
                api(projects.common.ui.keyboardFocus)
                // One zoomable surface for pan and zoom. Only this module depends on telephoto.
                implementation(libs.telephoto.zoomable)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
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
