plugins {
    alias(libs.plugins.sage.android)
}

android {
    namespace = "net.sigmabeta.sage.firstcontent"
}

dependencies {
    api(libs.androidx.activity)
    testImplementation(libs.junit4)
}
