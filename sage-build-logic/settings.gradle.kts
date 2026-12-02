dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "sage-build-logic"
include(":convention")

buildCache {
    local {
        directory = File(rootDir, "build-cache")
    }
}
