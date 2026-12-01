dependencyResolutionManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "sage-build-logic"
include(":convention")
include(":settings")

buildCache {
    local {
        directory = File(rootDir, "build-cache")
    }
}
