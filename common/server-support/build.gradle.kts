plugins {
    alias(libs.plugins.sage.jvm)
}

sageJvm {
    // Server only: it exists to carry Ktor's server, which no Android code depends on.
    androidApiCheck = false
}

// Plain JVM and the only module that depends on Ktor's server: an app that wants some other helper
// does not inherit a web server. The engine (Netty, CIO) is the app's choice, so it is not here.
dependencies {
    api(libs.ktor.server.core)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.ktor.server.test.host)
}
