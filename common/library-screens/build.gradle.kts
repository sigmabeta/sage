plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
}

// The library screens without their Compose code: the folder picker, Manage Library and a scan's progress, as states
// and ViewModels. The composables they need beyond the shared renderers are in :common:ui:library-composables.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.library.screens"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // The ViewModels take the folder source and the scanner; states, rows and strings are
                // in the public signatures.
                api(projects.common.appcomm)
                api(projects.common.coroutines)
                api(projects.common.homeModules)
                api(projects.common.libraryFolders)
                api(projects.common.libraryScan)
                api(projects.common.list)
                api(projects.common.ui.components)
                api(projects.common.ui.iconsApi)
                api(projects.common.ui.strings)
                // OkioFolderLister takes a FileSystem.
                api(libs.okio)
            }
        }
        named("commonTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.okio.fakefilesystem)
                implementation(projects.testing.testSupport)
            }
        }
    }
}
