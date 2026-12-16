plugins {
    alias(libs.plugins.sage.jvm)
}

sageJvm {
    // Server only: it exists to carry Ktor's server, which no Android code depends on.
    androidApiCheck = false
}

// The service half of :common:local-service, kept apart so a client (possibly on Android) never inherits a web
// server. It brings no engine: the app picks one (CIO for a Unix-socket connector).
dependencies {
    api(projects.common.localService)
    api(libs.ktor.server.core)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.ktor.server.test.host)
}
