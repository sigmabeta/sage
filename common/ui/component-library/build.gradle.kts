plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.ui.componentlibrary"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Re-exported: the catalog returns `ListModel`s, the config uses `ColumnType`,
                // actions are `SageAction`s, and the host reads the renderer suite's locals.
                api(projects.common.ui.components)
                api(projects.common.list)
                api(projects.common.appcomm)
                api(projects.common.ui.composables)

                implementation(libs.kotlinx.collections.immutable)
            }
        }

        named("jvmSharedMain") {
            dependencies {
                // StringGenerator, for the seeded sample text.
                implementation(projects.common.ui.strings)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        // The device tests compile jvmTest's sources too.
        listOf("jvmTest", "androidDeviceTest").forEach { tests ->
            named(tests) {
                dependencies {
                    implementation(projects.testing.testSupport)
                }
            }
        }
    }
}
