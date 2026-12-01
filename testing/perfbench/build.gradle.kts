plugins {
    alias(libs.plugins.sage.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// A measurement tool, not a shipped app: an explicit `run` task rather than the `application`
// plugin (no distribution or start scripts). Devices measure; this CLI only reads, compares and
// merges their result documents.
tasks.register<JavaExec>("run") {
    group = "application"
    description = "Run the perfbench CLI (diff, baseline, label)."
    mainClass.set("net.sigmabeta.sage.perfbench.MainKt")
    classpath = sourceSets["main"].runtimeClasspath
    standardInput = System.`in`
}

dependencies {
    implementation(projects.testing.perfbenchCore)

    testImplementation(libs.junit4)
}
