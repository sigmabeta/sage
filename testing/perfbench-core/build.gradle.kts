plugins {
    // Multiplatform so a device-side library and the host CLI share one result schema.
    // It has no JS target: nothing in the browser measures performance.
    alias(libs.plugins.sage.kmp)
    // The result document is the contract, so its DTOs are serializable.
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.testing.perfbench"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // Re-exported: every consumer needs the generated serializers to read the file.
                api(libs.kotlinx.serialization.json)
                // Was here only to resolve the coroutines opt-in the KMP convention used to add to
                // every module; nothing in this module needs it now. Kept so the published
                // artifact's dependencies do not change in the same release.
                api(libs.kotlinx.coroutines.core)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(libs.junit4)
            }
        }
    }
}

// The KMP convention registers detekt per source set, and the plain `detekt` task has no source here,
// so `check` would pass without analysing anything. Hang the real ones off it.
tasks.named("check") {
    dependsOn("detektCommonMainSourceSet", "detektMainJvm", "detektTestJvm")
}
