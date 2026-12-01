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

// Not part of :convention: whatever a settings plugin depends on sits in a class loader above every
// project's build script, so :convention's Paparazzi, Compose and Metro would be loaded there, apart
// from the Android and Kotlin plugins they need. Keep this list short for the same reason.
dependencies {
    implementation(libs.develocity.gradlePlugin)

    testImplementation(libs.kotlin.test.junit)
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
