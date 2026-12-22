plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    // The binding containers an app graph lists.
    alias(libs.plugins.metro)
}

// An app's Telemetry over :common:analytics-http: the Install id, the Session, consent, the Event
// facade, the reporter start-up and the error-forwarding loggers. Everything but the stack-tagged
// loggers and the device facts is commonMain; the app supplies the Ktor engine and the file system.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.telemetry"

        // Keeps the class names Telemetry sends in a minified app.
        optimization {
            consumerKeepRules.apply {
                publish = true
                file("consumer-rules.pro")
            }
        }

        // :android:logging has build types and this target has none, so say which one to compile against.
        // An app still packages the variant that matches its own.
        localDependencySelection {
            selectBuildTypeFrom.set(listOf("release"))
        }
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // TelemetryEvent, Analytics, AppInfo, SageDispatchers, the Ktor HttpClient and the okio
                // FileSystem are all in public signatures.
                api(projects.common.analyticsHttp)
                api(projects.common.logging)
                api(projects.common.storage.common)
                implementation(projects.common.di)
            }
        }
        named("androidMain") {
            dependencies {
                // TelemetryAndroidHatchet extends AndroidHatchet.
                api(projects.android.logging)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock)
                implementation(libs.okio.fakefilesystem)
                implementation(projects.testing.testSupport)
            }
        }
    }
}
