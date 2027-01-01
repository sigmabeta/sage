plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.composables"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Re-exported so consumers get SAGE's ListModel vocabulary, the string/action seams
                // the renderers' public signatures name, and the `ArtworkCorner` image type.
                api(projects.common.images)
                api(projects.common.ui.components)
                api(projects.common.ui.strings)
                api(projects.common.appcomm)

                // Status colours for the IconNameValue row's toned value icon; the provider is public
                // from the theme module and the renderer only reads the resolved colours.
                implementation(projects.common.ui.theme)

                // KeepEditTextDrafts keeps typed text in the screen's view model.
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.androidx.lifecycle.viewModelCompose)

                implementation(projects.common.ui.iconsReal)
                implementation(projects.common.ui.perfCompose)

                // `CrossfadeImage`'s Coil request/painter plumbing and the memory-cache handoff.
                implementation(libs.coil.kt.core)
                implementation(libs.coil.kt.compose)
                implementation(libs.coil.kt.meta)
                // `platformImageModel` hands Coil an okio Path for raw filesystem paths.
                implementation(libs.okio)
                // SectionListItem's placeholder phase reads an ImmutableList.
                implementation(libs.kotlinx.collections.immutable)
            }
        }

        // The JS source set exists only in a build with `-Psage.js=true`.
        if (providers.gradleProperty("sage.js").orNull.toBoolean()) {
            named("jsMain") {
                dependencies {
                    // The browser's `prefers-reduced-motion`.
                    implementation(projects.common.webShell)
                }
            }
        }

        named("jvmTest") {
            // Specs that need the desktop JVM; the device tests mirror only src/jvmTest/kotlin.
            kotlin.srcDir("src/jvmTest/desktopOnly")
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        // The device tests compile jvmTest's sources too.
        listOf("jvmTest", "androidDeviceTest").forEach { tests ->
            named(tests) {
                dependencies {
                    implementation(projects.common.ui.keyboardFocus)
                    // Runs the image semantics specs through the UI-test harness's main-thread dispatcher.
                    implementation(projects.testing.uitestHarness)
                }
            }
        }
    }
}

dependencies {
    // The Android actual of `TraceSection`: Perfetto / systrace sections the device scroll
    // macrobenchmark sums. Android-only; the JVM and JS actuals are no-ops.
    add("androidMainImplementation", libs.androidx.tracing.ktx)

    // @Preview harnesses for the component renderers. Declared through the top-level handler so
    // the AndroidX BOM uses Gradle's `platform()`, not the KMP source-set DSL's deprecated one.
    add("androidMainImplementation", platform(libs.androidx.compose.bom))
    add("androidMainImplementation", libs.androidx.compose.ui.tooling.preview)
    add("androidMainImplementation", libs.androidx.compose.ui.tooling)
}
