plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.voyager"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The effect's public signature names ActionSink.
                api(projects.common.appcomm)
                // `Screen` appears in the store's public signature.
                api(libs.voyager.screenmodel)
                // rememberScreenScopeViewModelStoreOwner returns a ViewModelStoreOwner.
                api(libs.androidx.lifecycle.viewmodel)

                // The host-scoped store reads the screen's navigator to tell whether it was popped.
                implementation(libs.voyager.navigator)
                implementation(libs.androidx.lifecycle.runtimeCompose)
                implementation(libs.androidx.lifecycle.viewModelCompose)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.voyager.navigator)
                // TabShellHostStoreTest runs the real shell on the Android store.
                implementation(projects.common.ui.tabShell)
            }
        }

        // The device tree mirrors jvmTest's specs, so it compiles them against the same libraries.
        named("androidDeviceTest") {
            dependencies {
                implementation(libs.voyager.navigator)
                implementation(projects.common.ui.tabShell)
                implementation(libs.androidx.lifecycle.runtimeCompose)
                // ActivityRelaunchTest hosts the screens in real Activities.
                implementation(libs.androidx.activity.compose)
            }
        }
    }
}
