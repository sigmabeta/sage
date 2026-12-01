plugins {
    alias(libs.plugins.sage.jvm)
}

// Plain JVM on purpose: desktop, CLI and server code use it directly, and a KMP module's JVM source
// set depends on it, so there is no Android or Compose dependency to drag along.
dependencies {
    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
}
