plugins {
    alias(libs.plugins.sage.screenshot)
}

sageScreenshot {
    implementation(projects.testing.screenshotHarness, projects.common.ui.composables)
}
