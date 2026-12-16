plugins {
    alias(libs.plugins.sage.jvm)
}

sageJvm {
    // Interactive terminal programs only: Mordant drives a TTY, which no Android code has.
    androidApiCheck = false
}

dependencies {
    // StringProvider and SageStringId are part of the picker API and the vocabulary implements them.
    api(projects.common.ui.strings)
    // Terminal appears in the painter and picker API, and apps construct it themselves.
    api(libs.mordant)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
}
