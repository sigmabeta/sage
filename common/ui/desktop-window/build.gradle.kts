import org.jetbrains.compose.ExperimentalComposeLibrary

plugins {
    // Plain JVM on purpose: every API here is Compose Desktop or AWT, and nothing else needs it.
    alias(libs.plugins.sage.jvm)
    alias(libs.plugins.compose.compiler)
    // Supplies `compose.desktop.currentOs` and `compose.uiTest` for the tests.
    alias(libs.plugins.compose.multiplatform)
}

dependencies {
    // WindowState and LifecycleOwner appear in public signatures.
    api(libs.jetbrains.compose.ui)
    api(libs.androidx.lifecycle.runtimeCompose)
    api(projects.common.storage.common)

    implementation(libs.jetbrains.compose.runtime)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    @OptIn(ExperimentalComposeLibrary::class)
    testImplementation(compose.uiTest)
    testImplementation(compose.desktop.currentOs)
}

// The unit tests must pass on a machine with no display: no test opens a window.
tasks.withType<Test>().configureEach {
    systemProperty("java.awt.headless", "true")
}
