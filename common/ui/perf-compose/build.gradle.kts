plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.perf"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.logging)
            }
        }
        // The device tests compile jvmTest's sources too.
        listOf("jvmTest", "androidDeviceTest").forEach { tests ->
            named(tests) {
                dependencies {
                    implementation(kotlin("test"))
                    implementation(projects.common.telemetry)
                    implementation(projects.testing.testSupport)
                }
            }
        }
    }
}
