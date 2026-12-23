plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.icons"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                implementation(projects.common.ui.iconsApi)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.jetbrains.compose.material.icons.extended)
                implementation(libs.kotlin.reflect)
            }
        }
    }
}
