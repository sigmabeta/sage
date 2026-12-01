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

// The device script (scripts/device-common.sh) is plain bash, tested against stub adb and gradlew
// commands: no phone, no build of an app. Needs bash and jq on PATH.
val deviceScriptTest = tasks.register<Exec>("deviceScriptTest") {
    group = "verification"
    description = "Run the on-device benchmark script's tests against stub adb and gradlew."
    val scripts = layout.projectDirectory.dir("scripts")
    inputs.dir(scripts).withPropertyName("scripts").withPathSensitivity(PathSensitivity.RELATIVE)
    val stamp = layout.buildDirectory.file("device-script-test/passed")
    outputs.file(stamp)
    workingDir = scripts.asFile
    commandLine("/bin/bash", "test/device-script-test.sh")
    doLast { stamp.get().asFile.apply { parentFile.mkdirs() }.writeText("ok\n") }
}

tasks.named("check") { dependsOn(deviceScriptTest) }

dependencies {
    implementation(projects.testing.perfbenchCore)

    testImplementation(libs.junit4)
}
