plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

// Fakes of SAGE interfaces for unit tests. Every dependency below has a JS target, so the module
// is JS-capable. It is consumed from test source sets only (see README); nothing here is for
// production code. No JUnit: the main-dispatcher setup is a plain function pair.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.testing.support"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The fakes implement these interfaces and signatures, so consumers see them.
                api(projects.common.analytics)
                api(projects.common.appcomm)
                api(projects.common.coroutines)
                api(projects.common.logging)
                api(projects.common.storage.common)
                api(projects.common.telemetry)
                api(projects.common.ui.strings)
                api(libs.kotlinx.coroutines.test)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        named("jvmSharedTest") {
            dependencies {
                // The engine apps send Telemetry with, against TestCollector.
                implementation(libs.ktor.client.okhttp)
            }
        }
    }
}
