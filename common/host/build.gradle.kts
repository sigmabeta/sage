plugins {
    alias(libs.plugins.sage.jvm)
}

sageJvm {
    // Host only: POSIX permissions, fcntl locks and process signals serve CLIs and long-running services on a
    // desktop or server OS, which no Android code runs.
    androidApiCheck = false
}

// JDK only, no dependencies.
dependencies {
    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
}
