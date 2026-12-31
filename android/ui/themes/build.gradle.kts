plugins {
    alias(libs.plugins.sage.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "net.sigmabeta.sage.themes"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(libs.material)
    api(libs.androidx.activity)
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.material3)
    // Theme.Sage.Starting is built on it, and apps call its installSplashScreen().
    api(libs.androidx.core.splash)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(projects.common.ui.theme)
    testImplementation(libs.junit4)
    testImplementation(projects.testing.testSupport)
}
