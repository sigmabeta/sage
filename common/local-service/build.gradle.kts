plugins {
    alias(libs.plugins.sage.jvm)
}

sageJvm {
    // On: an Android app may package a client that reaches its service over the network. Unix sockets are Java 16
    // API, which Android lacks, so the raw event stream reaches them reflectively (see HttpWire.kt).
    androidApiCheck = true
}

dependencies {
    // The request and response helpers extend Ktor's client types. The engine is the app's choice: CIO is the
    // one with a Unix-socket connector.
    api(libs.ktor.client.core)
    // ErrorBody exposes the error document's other fields as a JsonObject.
    api(libs.kotlinx.serialization.json)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlinx.coroutines.core)
}
