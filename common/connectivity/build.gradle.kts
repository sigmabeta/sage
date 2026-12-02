plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

kotlin {
    compilerOptions {
        // HttpException is expect/actual so the JVM family can keep java.io.IOException as its supertype.
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "net.sigmabeta.sage.common.connectivity"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                api(projects.common.coroutines)
                api(projects.common.logging)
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
