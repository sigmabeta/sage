plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.compose.kmp)
    // Its own tests run the way a consumer's do: from src/jvmTest, mirrored onto androidDeviceTest.
    alias(libs.plugins.sage.compose.uitest)
}

// What both test trees of a consumer's UI-test module compile against: they cannot depend on each
// other, so each resolves this module's main variant for its own target. Desktop and Android only.
// Consumed from test source sets, never by an app's runtime (see README).
kotlin {
    android {
        namespace = "net.sigmabeta.sage.testing.uitest"
        compilerOptions {
            // MainThreadTestDispatcher suppresses an error to extend coroutines-test's TestDispatcher.
            freeCompilerArgs.add("-Xdont-warn-on-error-suppression")
        }
    }

    jvm {
        compilerOptions {
            // UiThreadTestDispatcher does so too.
            freeCompilerArgs.add("-Xdont-warn-on-error-suppression")
        }
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Part of the public signatures: an app subclasses SageUiTest and writes its own
                // verbs against ComposeUiTest, and hands over its factory, logger and row types.
                api(libs.jetbrains.compose.ui.test)
                api(libs.androidx.lifecycle.runtimeCompose)
                api(libs.metrox.viewmodel)
                api(projects.common.list)
                api(projects.common.logging)
                api(projects.common.ui.components)

                implementation(libs.androidx.lifecycle.viewModelCompose)
                implementation(libs.metrox.viewmodel.compose)
                // LocalLogger, which the hosted screens log through.
                implementation(projects.common.ui.perfCompose)
            }
        }

        named("androidMain") {
            dependencies {
                // The instrumentation registry: runner arguments and the app's external files dir.
                implementation(libs.androidx.test.runner)
            }
        }

        named("jvmTest") {
            // Tests that need the desktop JVM (ImageIO, system properties); not mirrored onto the device.
            kotlin.srcDir("src/jvmTest/desktop")
            dependencies {
                implementation(kotlin("test"))
                implementation(projects.common.ui.composables)
                implementation(projects.testing.testSupport)
            }
        }

        // The device tree mirrors jvmTest's specs, so it compiles them against the same libraries.
        named("androidDeviceTest") {
            dependencies {
                implementation(projects.common.ui.composables)
                implementation(projects.testing.testSupport)
                implementation(libs.androidx.lifecycle.viewModelCompose)
                implementation(libs.metrox.viewmodel.compose)
                implementation(projects.common.ui.perfCompose)
            }
        }
    }
}
