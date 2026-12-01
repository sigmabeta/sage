plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.appcomm"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.coroutines)
                implementation(libs.kotlinx.serialization.core)
                implementation(projects.common.logging)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}
