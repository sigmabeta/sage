plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.metro)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.viewmodel.factory"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(libs.metrox.viewmodel)
                implementation(projects.common.di)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}
