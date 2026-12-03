plugins {
    // No Kotlin here: the module holds the shared on-device benchmark script and its test. `base`
    // supplies the `check` lifecycle task the script test hangs off.
    base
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
