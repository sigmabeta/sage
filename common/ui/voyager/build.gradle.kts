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

                implementation(libs.androidx.lifecycle.runtimeCompose)
                implementation(libs.androidx.lifecycle.viewModelCompose)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.voyager.navigator)
            }
        }
    }
}
