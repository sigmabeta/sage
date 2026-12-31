plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

// The folders a user added to an app's library, and a walk over the files in them. Everything is
// commonMain: the app supplies the okio FileSystem, so the module needs no platform source set.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.library.folders"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // LibraryFolderSource exposes Flow and StateFlow; LocalLibraryFolderSource takes an
                // okio FileSystem and Path.
                api(libs.kotlinx.coroutines.core)
                api(libs.okio)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.okio.fakefilesystem)
            }
        }
    }
}
