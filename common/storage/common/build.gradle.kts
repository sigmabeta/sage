plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.storage.common"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.coroutines)
            }
        }

        // The atomic writer is plain JVM and only the desktop file backend uses it. It goes in
        // jvmMain, never commonMain, jsMain or jvmSharedMain (jvmSharedMain feeds Android too).
        named("jvmMain") {
            dependencies {
                implementation(projects.common.atomicFiles)
            }
        }

        // The DataStore backend takes the store as a constructor argument, so its type is public.
        named("androidMain") {
            dependencies {
                api(libs.androidx.dataStore.preferences)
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
