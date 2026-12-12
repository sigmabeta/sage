plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

// An Analytics reporter that ships OTLP/HTTP JSON logs. Everything is commonMain: the HTTP engine and
// the file system are injected, so the module needs no platform source set.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.analytics.http"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The reporter implements Analytics and takes AppInfo, a NetworkStatusProvider,
                // SageDispatchers, a Ktor HttpClient and an okio FileSystem in its public signatures.
                api(projects.common.analytics)
                api(projects.common.appinfo)
                api(projects.common.connectivity)
                api(projects.common.coroutines)
                api(libs.ktor.client.core)
                api(libs.okio)
                // JSON is built with buildJsonObject; no serialization compiler plugin is needed.
                implementation(libs.kotlinx.serialization.json)
                implementation(projects.common.logging)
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
