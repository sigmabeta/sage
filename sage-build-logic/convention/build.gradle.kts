import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    `kotlin-dsl`
}

group = "net.sigmabeta.sage.buildlogic"

// The build logic's own level: it runs inside the Gradle daemon, so Gradle needs this Java or newer. On an
// older one the build stops at once and names the version, instead of failing later in a module's compile.
// What the convention plugins compile modules to is SageJava's.
java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_25
        // Always, not behind the `warningsAsErrors` property the conventions read: the build logic is
        // SAGE's own code, and a warning here reaches every app's configuration.
        allWarningsAsErrors = true
    }
}

// The builds the TestKit tests run see the plugin's runtime dependencies plus the plugins the convention only
// compiles against (a consuming build's settings and root bring them). They resolve as one graph, as they do in an
// app's build: resolved apart, the Android tools libraries Paparazzi brings would shadow the newer ones AGP needs.
val testKitPlugins: Configuration = configurations.create("testKitPlugins") {
    isCanBeConsumed = false
    extendsFrom(configurations.implementation.get(), configurations.runtimeOnly.get())
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM))
        attribute(GradlePluginApiVersion.GRADLE_PLUGIN_API_VERSION_ATTRIBUTE, objects.named(gradle.gradleVersion))
    }
}
tasks.pluginUnderTestMetadata {
    pluginClasspath.setFrom(sourceSets.main.map { it.output }, testKitPlugins)
}

dependencies {
    compileOnly(libs.android.gradlePlugin)
    // ClassRemapper, for the device-test name rewrite (DexSafeTestNames.kt). AGP brings asm-commons at run
    // time, so this compiles against the version AGP depends on (9.9 for AGP 9.5.3) rather than adding one.
    compileOnly("org.ow2.asm:asm-commons:9.9")
    compileOnly(libs.detekt.gradlePlugin)
    // ktlint mirrors detekt: compileOnly for the KtlintExtension/BaseKtLintCheckTask types that
    // configureKtlint() references; the runtime plugin is provided by the consuming build's root
    // (`alias(libs.plugins.ktlint) apply false`), same as detekt. No library alias exists in the
    // catalog (only a plugin marker), so pull the marker artifact at the `ktlintGradle` version.
    compileOnly("org.jlleitschuh.gradle.ktlint:org.jlleitschuh.gradle.ktlint.gradle.plugin:${libs.versions.ktlintGradle.get()}")
    // Like ktlint, by its marker: the consuming build's root brings KSP, and configureKspClasspathKey() names its task type.
    compileOnly("com.google.devtools.ksp:com.google.devtools.ksp.gradle.plugin:${libs.versions.ksp.get()}")
    compileOnly(libs.kotlin.gradlePlugin)
    compileOnly(libs.kotlin.compose.compiler.gradlePlugin)
    // implementation, not compileOnly: SageFeatureApiPlugin calls
    // pluginManager.apply("org.jetbrains.kotlin.plugin.serialization"), so the plugin's classes
    // have to be on the convention plugin's runtime classpath, not just its compile classpath.
    implementation(libs.kotlin.serialization.gradlePlugin)
    // implementation, not compileOnly: SageDiModulePlugin / SageFeatureRealPlugin call
    // pluginManager.apply("dev.zacsweers.metro"), so the plugin's classes have to be on
    // the convention plugin's runtime classpath, not just its compile classpath.
    implementation(libs.metro.gradlePlugin)
    // Not compileOnly: SageScreenshotModulePlugin applies "app.cash.paparazzi" by id, so the
    // plugin must be on the build-logic runtime classpath (unlike AGP/Kotlin, which the consuming
    // build's settings already bring).
    implementation(libs.paparazzi)
    // implementation, not compileOnly: SageComposeUiTestModulePlugin applies "org.jetbrains.compose"
    // by id and SageDesktopAppPlugin reads its desktop DSL, so the plugin classes must be on the
    // convention plugin's runtime classpath.
    implementation(libs.compose.multiplatform.gradlePlugin)
    // Overrides the Hot Reload plugin version the Compose plugin bundles (it only prefers its own);
    // see `composeHotReload` in the catalog.
    implementation(libs.compose.hotReload.gradlePlugin)
    // implementation, not compileOnly: SageAndroidAppPlugin applies "io.github.reactivecircus.app-versioning"
    // by id and configures its extension, so every app gets versioning without declaring the plugin.
    implementation(libs.appVersioning.gradlePlugin)
    // The checker sage.jvm's androidApiCheck task runs in the build. Not the ru.vyarus.animalsniffer plugin:
    // its 2.0.1 calls Configuration.setVisible and ReportingExtension.file(String), which Gradle deprecates,
    // and SAGE's builds fail on deprecation warnings.
    implementation(libs.animalSniffer)

    testImplementation(libs.kotlin.test.junit)
    // The app and browser-app plugin tests apply the plugins to a ProjectBuilder project, which needs the same
    // Gradle plugins the consuming build's settings and root put on the classpath.
    testImplementation(libs.android.gradlePlugin)
    testImplementation(libs.detekt.gradlePlugin)
    testImplementation("org.jlleitschuh.gradle.ktlint:org.jlleitschuh.gradle.ktlint.gradle.plugin:${libs.versions.ktlintGradle.get()}")
    testImplementation(libs.kotlin.gradlePlugin)
    testImplementation(libs.kotlin.compose.compiler.gradlePlugin)
    // SageDesktopAppBuildTest runs real builds, which the configuration cache checks for git run while configuring.
    testImplementation(gradleTestKit())
    testKitPlugins(libs.kotlin.gradlePlugin)
    testKitPlugins(libs.kotlin.compose.compiler.gradlePlugin)
    // SageLintBuildTest builds an app module, which brings AGP, detekt and ktlint the way an app's root does.
    testKitPlugins(libs.android.gradlePlugin)
    testKitPlugins(libs.detekt.gradlePlugin)
    testKitPlugins("org.jlleitschuh.gradle.ktlint:org.jlleitschuh.gradle.ktlint.gradle.plugin:${libs.versions.ktlintGradle.get()}")
    // KspClasspathKeyBuildTest runs KSP, which an app's root brings.
    testKitPlugins("com.google.devtools.ksp:com.google.devtools.ksp.gradle.plugin:${libs.versions.ksp.get()}")
}

// SageLintBuildTest runs real lint and SageAndroidNativePluginTest evaluates an Android library, and both need the
// Android SDK: CI sets ANDROID_HOME, a developer's checkout names it in SAGE's local.properties.
val androidSdk: Provider<String> = providers.environmentVariable("ANDROID_HOME")
    .orElse(providers.environmentVariable("ANDROID_SDK_ROOT"))
    .orElse(
        providers.fileContents(layout.projectDirectory.file("../../local.properties")).asText.map { text ->
            Properties().apply { load(text.reader()) }.getProperty("sdk.dir").orEmpty()
        },
    )
    .orElse("")

// AndroidSdkSpecTest reads SAGE's SDK spec (relative to this project, its working directory); declaring
// it as an input reruns the test when only the spec changes.
tasks.test {
    inputs.file(layout.projectDirectory.file("../../gradle/android-sdk.properties"))
        .withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("androidSdkSpec")
    // SageJvmAndroidApiCheckTest's fixture build takes its catalog versions from SAGE's catalog.
    inputs.file(layout.projectDirectory.file("../../gradle/libs.versions.toml"))
        .withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("versionCatalog")
    systemProperty("sage.test.androidSdk", androidSdk.get())
    // A TestKit build uses its own Gradle user home, so it never loads the Maven Central mirror init script CI
    // installs in this build's `init.d`; without it, the fixture builds hit Maven Central from a shared runner IP
    // and get 429s. The tests pass the script on with `--init-script` (TestKit.kt); empty when it isn't installed.
    val mavenMirrorInit = gradle.gradleUserHomeDir.resolve("init.d/maven-central-mirror.init.gradle")
    systemProperty("sage.test.mavenMirrorInit", if (mavenMirrorInit.isFile) mavenMirrorInit.absolutePath else "")
}

// Compose reads the host from `os.name` and configures macOS-only jpackage settings only on macOS. The desktop
// plugin tests run once more with the host read as Linux, so a check on any machine covers the Linux behaviour.
// Only `os.name` changes, so this simulates Compose's and SAGE's reading of the host, not a Linux machine.
val testAsLinuxHost = tasks.register<Test>("testAsLinuxHost") {
    description = "Runs the desktop app plugin tests with the host read as Linux."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("SageDesktopAppPluginTest") }
    systemProperty("os.name", "Linux")
}
tasks.check { dependsOn(testAsLinuxHost) }

gradlePlugin {
    plugins {
        register("sageAndroid") {
            id = "sage.android"
            implementationClass = "SageAndroidModulePlugin"
            version = "1.0"
        }

        register("sageAndroidNative") {
            id = "sage.android.native"
            implementationClass = "SageAndroidNativePlugin"
            version = "1.0"
        }

        register("sageJvm") {
            id = "sage.jvm"
            implementationClass = "SageJvmModulePlugin"
            version = "1.0"
        }

        register("sageKmp") {
            id = "sage.kmp"
            implementationClass = "SageKmpModulePlugin"
            version = "1.0"
        }

        register("sageKmpJs") {
            id = "sage.kmp.js"
            implementationClass = "SageKmpJsPlugin"
            version = "1.0"
        }

        register("sageAndroidApp") {
            id = "sage.android.app"
            implementationClass = "SageAndroidAppPlugin"
            version = "1.0"
        }

        register("sageComposeAndroidApp") {
            id = "sage.compose.android.app"
            implementationClass = "SageComposeAndroidAppPlugin"
            version = "1.0"
        }

        register("sageAndroidBenchmark") {
            id = "sage.android.benchmark"
            implementationClass = "SageAndroidBenchmarkPlugin"
            version = "1.0"
        }

        register("sageJsApp") {
            id = "sage.js.app"
            implementationClass = "SageJsAppPlugin"
            version = "1.0"
        }

        register("sageJsEmscripten") {
            id = "sage.js.emscripten"
            implementationClass = "SageJsEmscriptenPlugin"
            version = "1.0"
        }

        register("sageServerWeb") {
            id = "sage.server.web"
            implementationClass = "SageServerWebPlugin"
            version = "1.0"
        }

        register("sageComposeAndroid") {
            id = "sage.compose.android"
            implementationClass = "SageComposeAndroidModulePlugin"
            version = "1.0"
        }

        register("sageComposeKmp") {
            id = "sage.compose.kmp"
            implementationClass = "SageComposeKmpModulePlugin"
            version = "1.0"
        }

        register("sageComposeUiTest") {
            id = "sage.compose.uitest"
            implementationClass = "SageComposeUiTestModulePlugin"
            version = "1.0"
        }

        register("sageDi") {
            id = "sage.di"
            implementationClass = "SageDiModulePlugin"
            version = "1.0"
        }

        register("sageComposeResources") {
            id = "sage.compose.resources"
            implementationClass = "SageComposeResourcesModulePlugin"
            version = "1.0"
        }

        register("sageDesktopApp") {
            id = "sage.desktop.app"
            implementationClass = "SageDesktopAppPlugin"
            version = "1.0"
        }

        register("sageJvmApp") {
            id = "sage.jvm.app"
            implementationClass = "SageJvmAppPlugin"
            version = "1.0"
        }

        register("sageAppVersioning") {
            id = "sage.app.versioning"
            implementationClass = "SageAppVersioningPlugin"
            version = "1.0"
        }

        register("sageScreenshot") {
            id = "sage.screenshot"
            implementationClass = "SageScreenshotModulePlugin"
            version = "1.0"
        }

    }
}
