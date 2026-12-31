plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    // The region decoder's API uses Compose UI types (ImageBitmap, IntRect, IntSize). There are no composables.
    alias(libs.plugins.sage.compose.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.pdf"

        // The instrumented test of the decoder over PdfRenderer, which no host has. The gate does not run it.
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.images)
                api(libs.okio)
                api(projects.common.logging)
            }
        }
        named("jvmSharedMain") {
            dependencies {
                // The Coil fetcher, keyer and metadata are Android and desktop only: Coil's JS build
                // can't load in the JS target's Node tests, so it stays out of commonMain.
                api(libs.coil.kt.core)
            }
        }
        named("androidMain") {
            dependencies {
                implementation(libs.androidx.core.ktx)
            }
        }
        named("jvmMain") {
            dependencies {
                // Desktop has no android PdfRenderer, so PDFBox (pure JVM) renders the page.
                implementation(libs.pdfbox)
            }
        }
        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.pdfbox)
            }
        }
        named("androidDeviceTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.androidx.test.runner)
                implementation(libs.androidx.test.ext.junit)
            }
        }
    }
}
