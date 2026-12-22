plugins {
    alias(libs.plugins.sage.android)
    alias(libs.plugins.sage.compose.android)
}

// Android-only test support for screenshot modules. Paparazzi lives here and in the leaf screenshot
// modules that depend on this one; no app or library module may depend on it (see README).
android {
    namespace = "net.sigmabeta.sage.testing.screenshot"
}

dependencies {
    // Part of the public signatures: the parameterized base class exposes Paparazzi and DeviceConfig,
    // the matrix is JUnit parameters, and the preview takes SAGE's list state and string provider.
    api(libs.paparazzi.runtime)
    api(libs.junit4)
    api(projects.common.list)
    api(projects.common.appcomm)
    api(projects.common.ui.strings)
    api(libs.jetbrains.compose.resources)
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui.tooling.preview)

    implementation(projects.common.ui.components)
    implementation(projects.common.ui.composables)
    implementation(projects.common.ui.listScreens)
    implementation(projects.common.ui.navScaffold)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.core)
}
