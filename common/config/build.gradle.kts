plugins {
    alias(libs.plugins.sage.jvm)
}

sageJvm {
    // Host only: it reads config files for CLIs and long-running services, which no Android code runs.
    androidApiCheck = false
}

dependencies {
    // ConfigKeys wraps tomlj's TomlTable and TomlParseResult, so tomlj is part of the API.
    api(libs.tomlj)
    // tomlj's signatures carry checker-qual annotations; the compiler needs them, the runtime does not.
    compileOnly(libs.checker.qual)
    // The default config path comes from the shared directory lookup, so XDG rules live in one place.
    api(projects.common.appDirs)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
}
