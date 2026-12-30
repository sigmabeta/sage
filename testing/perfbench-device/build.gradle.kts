plugins {
    // Multiplatform so the pure logic (argument parsing, position checks, metric extraction, stroke
    // planning, settle rule, result accumulation) is unit-tested on the JVM without a device; the
    // UiAutomator/macrobenchmark driver lives in androidMain.
    alias(libs.plugins.sage.kmp)
}

kotlin {
    android {
        namespace = "net.sigmabeta.sage.testing.perfbench.device"

        // The instrumented test that prints the probed fingerprint on a phone. The gate does not run it.
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.testing.perfbenchCore)
            }
        }

        // Consumed only by an app's `com.android.test` benchmark module (as `implementation`), never
        // by an app module, so none of this reaches an app's runtime classpath. The test libraries are
        // `api` because an app's Scenarios are written against the macrobenchmark and UiAutomator types.
        named("androidMain") {
            dependencies {
                api(libs.androidx.test.ext.junit)
                api(libs.androidx.test.runner)
                api(libs.androidx.test.uiautomator)
                api(libs.androidx.benchmark.macro.junit4)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(libs.junit4)
                implementation(libs.kotlin.test.junit)
            }
        }

        named("androidDeviceTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.androidx.test.runner)
                implementation(libs.androidx.test.ext.junit)
            }
        }
    }
}

// The KMP convention registers detekt per source set, and the plain `detekt` task has no source here,
// so `check` would pass without analysing anything. Hang the real ones off it.
tasks.named("check") {
    dependsOn("detektCommonMainSourceSet", "detektMainJvm", "detektTestJvm", "detektMainAndroid")
}
