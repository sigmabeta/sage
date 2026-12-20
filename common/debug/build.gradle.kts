plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.debug"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.coroutines)
                implementation(projects.common.settings.general)
            }
        }

        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(projects.testing.testSupport)
            }
        }
    }
}
