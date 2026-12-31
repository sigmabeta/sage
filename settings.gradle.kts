includeBuild("sage-build-logic")

// Also included in pluginManagement below, for its plugins. Here so that the gate runs its tests.
if (gradle.parent == null) {
    includeBuild("sage-build-logic/sage-settings")
}

pluginManagement {
    includeBuild("sage-build-logic/sage-settings")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// Brings the Android and Kotlin plugins, from the same class loader as in an app; see the sage-settings README.
plugins {
    id("sage.build.settings")
}

sageSettings {
    publishBuildScansOnCi()
}

buildCache {
    local {
        directory = File(rootDir, "build-cache")
    }
}

// Per-module Maven `group`. The Android platform-split modules share a project.name with their
// common API counterpart (e.g. :android:coroutines vs :common:coroutines), so the `:android:` tree
// gets a distinct group to avoid colliding during Gradle's module-identity unification. Done via
// beforeProject (runs lazily per project) rather than a root `subprojects {}` block, which would
// force every project to configure and defeat configuration-on-demand.
gradle.lifecycle.beforeProject {
    if (buildFile.exists()) {
        group = if (path.startsWith(":android:")) "net.sigmabeta.sage.android" else "net.sigmabeta.sage"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "SAGE"

include(
    ":common:analytics",
    ":common:analytics-http",
    ":common:app-dirs",
    ":common:appcomm",
    ":common:appinfo",
    ":common:atomic-files",
    ":common:cli",
    ":common:config",
    ":common:audio:gain",
    ":common:audio:output-api",
    ":common:audio:output-fake",
    ":common:audio:output-native",
    ":common:audio:output-real",
    ":common:audio:synth",
    ":common:connectivity",
    ":common:coroutines",
    ":common:coroutines-bindings",
    ":common:crash",
    ":common:debug",
    ":common:di",
    ":common:events",
    ":common:freeform",
    ":common:home-modules",
    ":common:host",
    ":common:igdb",
    ":common:images",
    ":common:images-coil",
    ":common:influx",
    ":common:library-folders",
    ":common:library-scan",
    ":common:library-screens",
    ":common:list",
    ":common:local-service",
    ":common:local-service-server",
    ":common:logging",
    ":common:nav",
    ":common:notif",
    ":common:pdf",
    ":common:perf",
    ":common:route-url",
    ":common:search",
    ":common:server-metrics",
    ":common:server-support",
    ":common:settings:environment",
    ":common:settings:general",
    ":common:storage:common",
    ":common:telemetry",
    ":common:time",
    ":common:tui",
    ":common:viewmodel-factory",
    ":common:wakelocks",
    ":common:web-shell",
    ":common:ui:component-library",
    ":common:ui:components",
    ":common:ui:composables",
    ":common:ui:composables:screenshot",
    ":common:ui:desktop-window",
    ":common:ui:icons-api",
    ":common:ui:icons-real",
    ":common:ui:image-viewer",
    ":common:ui:keyboard-focus",
    ":common:ui:page-paper",
    ":common:ui:page-strip",
    ":common:ui:perf-compose",
    ":common:ui:library-composables",
    ":common:ui:library-composables:screenshot",
    ":common:ui:list-screens",
    ":common:ui:nav-scaffold",
    ":common:ui:search-screen",
    ":common:ui:settings-screen",
    ":common:ui:tab-shell",
    ":common:ui:string-resources",
    ":common:ui:strings",
    ":common:ui:theme",
    ":common:ui:typography",
    ":common:ui:viewer-controls",
    ":common:ui:voyager",
    ":testing:perfbench",
    ":testing:perfbench-device",
    ":testing:perfbench-core",
    ":testing:screenshot-harness",
    ":testing:test-support",
    ":testing:uitest-harness",
    ":android:connectivity",
    ":android:coroutines",
    ":android:first-content",
    ":android:logging",
    ":android:resources",
    ":android:ui:strings",
    ":android:ui:themes",
)
