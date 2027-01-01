plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

// ListScreen + GridScreen are pure Compose Multiplatform — LazyColumn /
// LazyVerticalGrid / LazyVerticalStaggeredGrid and WindowInsets.navigationBars all
// resolve from CMP foundation. (The old NavArgType androidMain helper that pinned to
// AndroidX navigation was dropped after the Voyager migration — the module is now
// fully multiplatform with no androidMain code.)
//
// ReorderableScreen adds one external dep — sh.calvin.reorderable — for drag-and-drop
// reorder; it ships every target this module builds for (android/jvm/js/wasm).
kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.list"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.appcomm)
                api(projects.common.list)
                api(projects.common.nav)
                api(projects.common.ui.components)

                // The rows' placement animation, `animatedRowModifier`.
                implementation(projects.common.ui.composables)

                // Drag-and-drop reorder for ReorderableScreen (see catalog comment).
                implementation(libs.reorderable)
            }
        }

        named("jvmTest") {
            // Specs for the desktop only: src/jvmTest/kotlin is compiled for the device as well.
            kotlin.srcDir("src/jvmTest/desktopOnly")
            dependencies {
                implementation(kotlin("test"))
                // Only the desktop-only PinnedRowScrollTest calls withMainDispatcher.
                implementation(projects.testing.testSupport)

                // The main dispatcher that timeouts use in a test that doesn't set its own (see below).
                runtimeOnly(libs.kotlinx.coroutines.swing)
            }
        }
        // The device tests compile jvmTest's sources too.
        listOf("jvmTest", "androidDeviceTest").forEach { tests ->
            named(tests) {
                dependencies {
                    implementation(libs.androidx.lifecycle.viewModelCompose)
                    // Its unconfined dispatcher resumes effects inside a measure.
                    implementation(projects.testing.uitestHarness)
                }
            }
        }
    }
}

// Makes coroutine timeouts follow the main dispatcher by default, so that a test that sets it also
// controls the timeouts inside Compose's mouse wheel scrolling. Otherwise those run in real time.
tasks.named<Test>("jvmTest") {
    systemProperty("kotlinx.coroutines.main.delay", "true")
}
