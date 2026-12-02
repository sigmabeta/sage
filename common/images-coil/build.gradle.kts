plugins {
    // Multiplatform because the generator is shared by Android and desktop consumers: commonMain
    // compiles once against Compose Multiplatform and each consumer resolves its own target.
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    // Only for `compose.desktop.currentOs`: the generator's tests draw real pixels on the JVM and
    // need the per-OS Skia native library.
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.images.coil"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The fetcher and logger are Coil components, re-exported so a consumer can build
                // its loader without declaring coil-core itself.
                api(libs.coil.kt.core)
                // The logger's constructor takes both seams.
                api(projects.common.logging)
                api(projects.common.analytics)
            }
        }
        // Not commonTest: this module brings Compose, whose Skiko the Node test runner cannot load.
        named("jvmSharedTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(projects.testing.testSupport)
            }
        }
        named("jvmTest") {
            dependencies {
                implementation(libs.kotlinx.coroutines.test)
                implementation(compose.desktop.currentOs)
            }
        }
    }
}
