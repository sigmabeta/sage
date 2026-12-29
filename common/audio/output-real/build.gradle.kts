plugins {
    // No JS target: the desktop stream is javax.sound, the Android one is Oboe, and nothing in the
    // browser needs either.
    alias(libs.plugins.sage.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.audio.output.real"

        // The instrumented test that opens a real Oboe stream on a phone. The gate does not run it.
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }

        // Keeps NativeAudio's name and its external functions, which the JNI symbols embed, in a
        // minified app.
        optimization {
            consumerKeepRules.apply {
                publish = true
                file("consumer-rules.pro")
            }
        }
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.audio.outputApi)
            }
        }
        named("androidMain") {
            dependencies {
                // libsage_audio_output.so and Oboe, loaded at run time; nothing compiles against it.
                runtimeOnly(projects.common.audio.outputNative)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        named("androidHostTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
        named("androidDeviceTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.androidx.test.runner)
                implementation(libs.androidx.test.ext.junit)
            }
        }
    }
}
