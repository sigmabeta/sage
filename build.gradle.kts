plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.detekt) apply false
    // Provides the ktlint runtime for the base plugins' configureKtlint() (applied by id), same as
    // detekt above — needed when SAGE is built standalone.
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
}

// Per-module Maven `group` is assigned via gradle.lifecycle.beforeProject in settings.gradle.kts
// (configure-on-demand / isolated-projects friendly), not a cross-project subprojects {} block.

// Kotlin/JS (only configured under -Psage.js=true) uses the system Node and Yarn instead of
// downloading its own: the download adds project-level repositories, which settings.gradle.kts's
// FAIL_ON_PROJECT_REPOS rejects. Node 22 and Yarn 1.x are required on the machine (CI installs them).
plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin> {
    the<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec>().download.set(false)
}
plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin> {
    @Suppress("DEPRECATION_ERROR")
    the<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootExtension>().download = false
}
plugins.withType<org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin> {
    the<org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootEnvSpec>().download.set(false)
}

// The convention plugins live in an included build, whose checks no module-level task reaches.
// Verification runs them through this root task.
tasks.register("buildLogicCheck") {
    group = "verification"
    description = "Runs the checks of the included sage-build-logic and sage-settings builds."
    dependsOn(gradle.includedBuild("sage-build-logic").task(":convention:check"))
    // Included only when SAGE is the root build; see settings.gradle.kts.
    if (gradle.parent == null) dependsOn(gradle.includedBuild("sage-settings").task(":check"))
}
