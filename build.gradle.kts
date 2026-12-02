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
// downloading its own. The hooks are shared with the apps that include SAGE, as a script.
apply(from = "gradle/js-toolchain.gradle.kts")

// The convention plugins live in an included build, whose checks no module-level task reaches.
// Verification runs them through this root task.
tasks.register("buildLogicCheck") {
    group = "verification"
    description = "Runs the checks of the included sage-build-logic and sage-settings builds."
    dependsOn(gradle.includedBuild("sage-build-logic").task(":convention:check"))
    // Included only when SAGE is the root build; see settings.gradle.kts.
    if (gradle.parent == null) dependsOn(gradle.includedBuild("sage-settings").task(":check"))
}
