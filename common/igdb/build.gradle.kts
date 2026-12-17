plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.kotlin.serialization)
}

// An IGDB game-lookup client and the IGDB credentials file. Everything but the accent-folding seam is
// commonMain: the app supplies the Ktor HttpClient (and so the engine) and the okio FileSystem.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.igdb"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // IgdbClient takes a Ktor HttpClient and throws the connectivity module's
                // HttpException; IgdbCredentialsFile takes an okio FileSystem and Path.
                api(projects.common.connectivity)
                api(libs.ktor.client.core)
                api(libs.okio)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.datetime)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock)
                implementation(libs.okio.fakefilesystem)
            }
        }
    }
}
