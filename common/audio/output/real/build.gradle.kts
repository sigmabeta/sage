plugins {
    // No JS target: the desktop stream is javax.sound, and nothing in the browser needs it.
    alias(libs.plugins.sage.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.audio.output.real"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.audio.output.api)
            }
        }
        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
