plugins {
    alias(libs.plugins.sage.jvm)
}

sageJvm {
    // Host only: the write transport is the JDK's java.net.http client, which Android lacks, and metrics are
    // written by host CLIs and services.
    androidApiCheck = false
}

// JDK only, no dependencies: the encoder is string work and the transport is java.net.http.
dependencies {
    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
}
