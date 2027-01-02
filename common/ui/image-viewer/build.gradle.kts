plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.imageviewer"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Public signatures name the action sink, the image sources, and the labels with their immutable lists.
                api(projects.common.appcomm)
                api(projects.common.images)
                api(projects.common.ui.components)

                // The top bar, the loading placeholder and the error message.
                implementation(projects.common.ui.composables)
                implementation(projects.common.ui.iconsReal)
                // The decisions behind Fullscreen, and the browser's own.
                implementation(projects.common.webShell)

                // The viewer loads its images itself: it needs the original's pixels, to cut into bands.
                implementation(libs.coil.kt.core)
                implementation(libs.coil.kt.compose)
                implementation(libs.coil.kt.meta)
            }
        }
        // Not commonTest: this module brings Compose, whose Skiko the Node test runner cannot load.
        named("jvmSharedTest") {
            dependencies {
                implementation(kotlin("test"))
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
                    // Runs what Coil resumes from its own threads on the UI thread.
                    implementation(projects.testing.uitestHarness)
                }
            }
        }
    }
}

dependencies {
    // LocalActivity, for the window whose system bars Fullscreen hides.
    add("androidMainImplementation", libs.androidx.activity.compose)
    add("androidMainImplementation", libs.androidx.core.ktx)
}
