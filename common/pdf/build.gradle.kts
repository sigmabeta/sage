plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    // The region decoder's API uses Compose UI types (ImageBitmap, IntRect, IntSize), and the decoder
    // tests need the per-OS Skia native library (`compose.desktop.currentOs`). There are no composables.
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.pdf"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.images)
                // The fetcher, keyer and metadata are Coil types; Coil and okio are multiplatform.
                api(libs.coil.kt.core)
                api(libs.okio)
                api(projects.common.logging)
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
                implementation(compose.desktop.currentOs)
            }
        }
    }
}
