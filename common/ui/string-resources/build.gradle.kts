plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.kmp.js)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.uitest)
}

// Compose Multiplatform resources loading for SAGE string tables. Kept out of :common:ui:strings so
// non-UI consumers of the string vocabulary stay Compose-free.
kotlin {
    android {
        namespace = "net.sigmabeta.sage.common.ui.stringresources"
    }

    sourceSets {
        named("commonMain") {
            dependencies {
                // SageStringId and the pure loader appear in this module's public API.
                api(projects.common.ui.strings)
                // StringResource appears in the public signatures; getString/stringResource load it.
                api(libs.jetbrains.compose.resources)
            }
        }

        named("jvmTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}
