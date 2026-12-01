plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.notif"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Notif exposes GenericAction, and the manager's constructor takes a Storage,
                // a Hatchet and a coroutine scope, so these are part of its public surface.
                api(projects.common.appcomm)
                api(projects.common.logging)
                api(projects.common.storage.common)
                api(libs.kotlinx.serialization.core)
                implementation(libs.kotlinx.serialization.json)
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
