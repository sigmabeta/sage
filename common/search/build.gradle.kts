plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.search"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Coroutines and the LCE settled/content predicates the pipeline's helpers name.
                api(projects.common.appcomm)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}
