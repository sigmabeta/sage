plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.keyboardfocus"
    }

    sourceSets {
        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
