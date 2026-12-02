plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.list"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(libs.kotlinx.collections.immutable)
                api(libs.androidx.lifecycle.viewmodel)
                api(projects.common.appcomm)
                api(projects.common.analytics)
                api(projects.common.coroutines)
                api(projects.common.logging)
                api(projects.common.nav)
                api(projects.common.ui.strings)
                implementation(projects.common.ui.components)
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
