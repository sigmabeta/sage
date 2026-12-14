plugins {
    alias(libs.plugins.sage.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.audio.output.fake"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.audio.output.api)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
