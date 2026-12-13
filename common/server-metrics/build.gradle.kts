plugins {
    alias(libs.plugins.sage.jvm)
}

sageJvm {
    // Server only: a server's metrics on Ktor, Netty and Micrometer, which no Android code depends on.
    androidApiCheck = false
}

// A server's metrics surface: the app installs Micrometer once and gets a Prometheus exposition on
// its own listener. `ktor-server-core` is `api` because the facade takes the app's `Application`;
// Netty is here because the exposition listener runs its own engine. Apps bring their own engine for
// the application itself.
dependencies {
    api(project(":common:server-support"))
    api(libs.ktor.server.core)

    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.metrics.micrometer)
    implementation(libs.micrometer.core)
    implementation(libs.micrometer.registry.prometheus)
    // Versionless on purpose: ktor-server-core's `api` dependencies pin the SLF4J API.
    implementation(libs.slf4j.api)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.ktor.server.test.host)
}
