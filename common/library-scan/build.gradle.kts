plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

// What a scan of an app's library reports, and its reduction to one progress state. Compose-free, so
// that an app's scanner can implement the contract without depending on the screens that show it.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.library.scan"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // LibraryScanner exposes Flows, LibraryScanProgress an ImmutableList, and an app names
                // its counts and failures by string id.
                api(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.collections.immutable)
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
