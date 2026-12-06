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
        // Always, not behind the `warningsAsErrors` property the conventions read: the build logic is
        // SAGE's own code, and a warning here reaches every app's configuration.
        allWarningsAsErrors = true
    }
}

// A settings plugin's dependencies sit in a class loader above every project's build script, so keep
// this list short: nothing here may bring the Android or Kotlin plugins.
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
