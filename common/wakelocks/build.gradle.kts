plugins {
    alias(libs.plugins.sage.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.wakelocks"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The timed manager's constructor names the event bus, dispatchers and string types.
                api(projects.common.appcomm)
                api(projects.common.coroutines)
                api(projects.common.ui.strings)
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
