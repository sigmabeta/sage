// Its own build rather than a project of sage-build-logic, because an app includes it through
// pluginManagement: Gradle then offers its plugins only to builds that include it the same way. The
// convention plugins must stay visible to SAGE's build and to an app's own build logic.
dependencyResolutionManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "sage-settings"
