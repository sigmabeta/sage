plugins {
    alias(libs.plugins.sage.jvm)
}

// Plain JVM with no dependencies: command-line parsing is pure string work, so the Android API check stays on
// and any JVM program (or a KMP module's JVM source set) can use it.
dependencies {
    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
}
