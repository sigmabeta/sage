import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

group = "net.sigmabeta.sage.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_25
        // Always, not behind the `warningsAsErrors` property the conventions read: the build logic is
        // SAGE's own code, and a warning here reaches every app's configuration.
        allWarningsAsErrors = true
    }
}

// A settings plugin's dependencies sit in a class loader above every project's build script, and above the
// `libs` and `projects` accessors Gradle generates. The Android and Kotlin plugins belong there: Gradle keys
// their artifact transforms by their class loader and its parents, so below the accessors every new module
// and every catalog edit would process every library again.
//
// Whatever is added here is part of every transform key too, so keep the list short. Paparazzi, Compose, Metro
// and anything else that compiles against the Android or Kotlin plugins stays in :convention, below them.
dependencies {
    implementation(libs.develocity.gradlePlugin)
    runtimeOnly(libs.android.gradlePlugin)
    runtimeOnly(libs.kotlin.gradlePlugin)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(gradleTestKit())
}

// SagePluginLoadingTest reads SAGE's own catalog (relative to this project, its working directory).
tasks.test {
    inputs.file(layout.projectDirectory.file("../../gradle/libs.versions.toml"))
        .withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("versionCatalog")
}

gradlePlugin {
    plugins {
        register("sageBuildSettings") {
            id = "sage.build.settings"
            implementationClass = "SageBuildSettingsPlugin"
            version = "1.0"
        }
        register("sageSettings") {
            id = "sage.settings"
            implementationClass = "SageSettingsPlugin"
            version = "1.0"
        }
    }
}
