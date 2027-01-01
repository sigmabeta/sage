plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

// What the library screens draw beyond the shared renderers: the scan card, and Android's request for file access.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.library"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The card's model is public, and an app that draws the screens wants their ViewModels.
                api(projects.common.libraryScreens)
                // SageRenderers' content type is in the public signatures.
                api(projects.common.ui.composables)
                // The card's status icons and the marks on its entries.
                implementation(projects.common.ui.iconsReal)
            }
        }
        named("jvmTest") {
            // Specs for the desktop only: src/jvmTest/kotlin is compiled for the device as well.
            kotlin.srcDir("src/jvmTest/desktopOnly")
        }
        // The device tests compile jvmTest's sources too.
        listOf("jvmTest", "androidDeviceTest").forEach { tests ->
            named(tests) {
                dependencies {
                    implementation(kotlin("test"))
                    implementation(libs.kotlinx.coroutines.test)
                    implementation(libs.okio.fakefilesystem)
                    implementation(projects.common.ui.listScreens)
                    implementation(projects.testing.testSupport)
                }
            }
        }
        named("androidDeviceTest") {
            dependencies {
                // Drives the system's own screens in StorageAccessGateDeviceTest.
                implementation(libs.androidx.test.uiautomator)
            }
        }
    }
}

dependencies {
    // Android's request for file access: the result launchers, and the check on coming back to the app.
    add("androidMainImplementation", libs.androidx.activity.compose)
    add("androidMainImplementation", libs.androidx.lifecycle.runtimeCompose)
}
