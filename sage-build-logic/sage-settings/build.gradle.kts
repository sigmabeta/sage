import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

group = "net.sigmabeta.sage.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
    }
}

// A settings plugin's dependencies sit in a class loader above every project's build script, so keep
// this list short: nothing here may bring the Android or Kotlin plugins.
dependencies {
    implementation(libs.develocity.gradlePlugin)

    // Gradle's embedded Kotlin, not the catalog's: build-logic compiles and runs on the Kotlin that
    // ships with Gradle, which can't read the metadata of a newer kotlin-test/stdlib.
    testImplementation(kotlin("test-junit", embeddedKotlinVersion))
    testImplementation(gradleTestKit())
}

gradlePlugin {
    plugins {
        register("sageSettings") {
            id = "sage.settings"
            implementationClass = "SageSettingsPlugin"
            version = "1.0"
        }
    }
}
