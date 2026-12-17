plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

// Compose-free on purpose: commonTest also runs under Node in CI, where Compose's Skiko cannot load.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.routeurl"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.nav)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
