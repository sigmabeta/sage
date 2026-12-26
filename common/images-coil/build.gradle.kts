plugins {
    // Multiplatform because the generator is shared by Android and desktop consumers: commonMain
    // compiles once against Compose Multiplatform and each consumer resolves its own target.
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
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
        // The browser loader. The JS source set exists only in a build with `-Psage.js=true`.
        if (providers.gradleProperty("sage.js").orNull.toBoolean()) {
            named("jsMain") {
                dependencies {
                    // buildWebImageLoader takes the app's HttpClient.
                    api(libs.ktor.client.core)
                    implementation(libs.coil.kt.ktor3)
                }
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
            }
        }
    }
}
