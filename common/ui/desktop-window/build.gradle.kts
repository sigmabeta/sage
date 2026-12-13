plugins {
    // Plain JVM on purpose: every API here is Compose Desktop or AWT, and nothing else needs it.
    alias(libs.plugins.sage.jvm)
    alias(libs.plugins.compose.compiler)
    // Supplies `compose.desktop.currentOs` for the tests.
    alias(libs.plugins.compose.multiplatform)
}

sageJvm {
    // Desktop only: AWT and Compose Desktop, which Android does not have.
    androidApiCheck = false
}

dependencies {
    // WindowState, LifecycleOwner and StateFlow appear in public signatures.
    api(libs.jetbrains.compose.ui)
    api(libs.androidx.lifecycle.runtimeCompose)
    api(libs.kotlinx.coroutines.core)
    api(projects.common.storage.common)

    implementation(libs.jetbrains.compose.runtime)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.jetbrains.compose.ui.test)
    testImplementation(compose.desktop.currentOs)
}

// The unit tests must pass on a machine with no display: no test opens a window.
tasks.withType<Test>().configureEach {
    systemProperty("java.awt.headless", "true")
}
