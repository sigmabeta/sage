plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.compose.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.ui.pagepaper"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The region decoder and its source, which this module wraps.
                api(projects.common.pdf)
            }
        }
        named("jvmSharedMain") {
            dependencies {
                // The Coil transformation for thumbnails and page images.
                api(libs.coil.kt.core)
            }
        }
        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.pdfbox)
                implementation(projects.testing.testSupport)
            }
        }
    }
}
