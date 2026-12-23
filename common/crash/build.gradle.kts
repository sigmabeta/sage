plugins {
    alias(libs.plugins.sage.kmp)
    // A shared crash-log screen reads CrashReportStore from commonMain, so the contract must compile for
    // the browser too, which itself has no crash files.
    alias(libs.plugins.sage.kmp.js)
    // CrashReport is stored as JSON.
    alias(libs.plugins.kotlin.serialization)
    // The binding container an app graph lists.
    alias(libs.plugins.metro)
}

// Crash reports: the contract and the drain into Telemetry are commonMain; the exception handler and the
// files need java.*, so they are in jvmSharedMain (src/main/java), shared by Android, desktop and server.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.crash"

        // :common:telemetry reaches :android:logging, which has build types; this target has none.
        localDependencySelection {
            selectBuildTypeFrom.set(listOf("release"))
        }
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Telemetry, its consent and TelemetryCrash, plus the AppInfo, Hatchet and Storage it exposes,
                // are in public signatures.
                api(projects.common.telemetry)
                api(libs.kotlinx.serialization.core)
            }
        }
        named("jvmSharedMain") {
            dependencies {
                implementation(projects.common.atomicFiles)
                implementation(projects.common.di)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(projects.testing.testSupport)
            }
        }
        named("jvmSharedTest") {
            dependencies {
                implementation(libs.ktor.client.mock)
                implementation(libs.okio.fakefilesystem)
            }
        }
    }
}
