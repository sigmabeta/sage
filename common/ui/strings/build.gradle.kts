plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.ui.strings"
    }

    sourceSets {
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        named("jvmSharedMain") {
            dependencies {
                implementation(projects.common.connectivity)
            }
        }
    }
}
