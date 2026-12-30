plugins {
    // Android-only native packaging for :common:audio:output-real. It has no Kotlin sources and no
    // API: :output-real loads the library it builds, and nothing compiles against it.
    alias(libs.plugins.sage.android.native)
}

android {
    // AGP rejects `native` as a namespace segment (a Java keyword), so the namespace says `android`.
    namespace = "net.sigmabeta.sage.common.audio.output.android"

    defaultConfig {
        ndk {
            // 32-bit ARM is here for phones whose system is 32-bit only; the emulator images are
            // x86_64.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }
}

dependencies {
    // The Oboe prefab package; CMakeLists.txt finds it with find_package(oboe).
    implementation(libs.oboe)
}
