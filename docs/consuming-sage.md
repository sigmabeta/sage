# Consuming SAGE

**Developer scripts:** every app exposes SAGE's scripts at the same paths (`scripts/dev/<name>.sh`, `scripts/ci/verify.sh`, `scripts/benchmark/device-<axis>.sh`) with its defaults in `.sage/scripts.conf`; see [`scripts/README.md`](../scripts/README.md).

**Java:** Gradle must run on JDK 25 or newer, on the command line, in CI and in the IDE (its Gradle JDK setting), and
whatever runs a JVM module's classes needs Java 25 too: a server image's base, a service's `JAVA_HOME`. On an older JDK
the build stops with "Dependency requires at least JVM runtime version 25". SAGE's shared CI installs Java 25 from tag
`v15` on.

## 1. Add SAGE as a submodule

```bash
git submodule add git@github.com:sigmabeta/sage.git sage
```

This pins the consumer repo to a specific SAGE commit. Commit `.gitmodules` with the SSH URL
(`url = git@github.com:sigmabeta/sage.git`) and no `branch` line: the app pins a commit, and
`git submodule update --remote` follows the remote's default branch. After changing the URL in an
existing clone, run `git submodule sync`.

To update SAGE later:

```bash
git -C sage pull
git add sage
git commit -m "Bump SAGE"
```

Some updates also need a change in the app; make it in the same commit. An app last updated before `sage.settings`
brought the Android and Kotlin plugins must add the `repositories` block shown below to `pluginManagement`, or the
build fails.

An app last updated before SAGE moved to Java 25 must, in the same commit:

- take the shared CI at `v15` or newer (the setup action and every workflow it calls); older tags install Java 21. A
  workflow or image that sets its own `java-version` or base image moves to 25 too;
- drop its own `jvmTarget`, `sourceCompatibility`/`targetCompatibility` (`compileOptions` in Android modules) and
  `jvmToolchain` settings, which the convention plugins set, or raise them to 25. A module left lower
  cannot use the ones compiled to 25;
- check any `linuxDebDepends` and `linuxRpmRequires` of its own: a package they name must be Java 25 or newer, or the
  package installs and the app then finds no Java it can run on;
- in a desktop app, drop `includeAllModules = true`, which is [the default now](convention-plugins.md#desktop-runtime).

An app with the shared settings screen, last updated before SAGE had the Privacy section, must in the same commit:

- add `section_privacy` and `label_share_telemetry` to its string resources if it loads
  [SAGE's string ids from them](../common/ui/string-resources/README.md#key-convention), which fails on a missing key. That holds even for an
  app that doesn't show the section. An app that merges `SageSettingsStrings.english` gets both
  (`SageSettingsStringId.SECTION_PRIVACY` and `LABEL_SHARE_TELEMETRY`);
- add those two ids, and `SageSettingsAction.TelemetryToggled`, to any `when` of its own that lists every id or action.

An app that uses `ThemedSystemBars`, last updated before SAGE had the launch theme, must in the same commit declare
`sage_launch_background` in `values` and `values-night`: `ThemedSystemBars` now sets the window's background to it, and
the default is Material 3's baseline. It should also replace its own launch and window themes with SAGE's; see
[Launch theme](#launch-theme).

Anyone cloning the consumer repo needs to initialize the submodule:

```bash
git clone --recurse-submodules <repo-url>
# or, after a plain clone:
git submodule update --init --recursive
```

## 2. Wire into Gradle

In `settings.gradle.kts` (paths are relative to the submodule directory `sage/`), apply the `sage.settings`
plugin. It copies `local.properties` (`sdk.dir`) into `sage/`, declares the library repositories, creates the
`libs` catalog from SAGE's `gradle/libs.versions.toml` and turns on typesafe project accessors:

```kotlin
// The settings plugin is its own build, included here so that it resolves before any catalog exists.
pluginManagement {
    // Listed here because sage.settings itself brings the Android and Kotlin plugins, whose classpath
    // Gradle resolves before the plugin is applied.
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    includeBuild("sage/sage-build-logic/sage-settings")
}

plugins {
    id("sage.settings")
}

// Optional: publish a public Build Scan of CI builds. The remote build cache needs no code: it is on
// whenever GRADLE_CACHE_URL or the sage.buildCache.url property names one (see the sage-settings README).
sageSettings {
    publishBuildScansOnCi()
}

// The convention plugins (sage.android, sage.kmp, ...), then the library modules: auto-substitution
// handles the wiring.
includeBuild("sage/sage-build-logic")
includeBuild("sage")

rootProject.name = "my-app"
```

[`sage-build-logic/sage-settings/README.md`](../sage-build-logic/sage-settings/README.md) says what each part
does and what an app can still add itself.

**The `repositories` block is required.** `sage.settings` brings the Android and Kotlin Gradle plugins with it, and
Gradle resolves that classpath through the app's plugin repositories before the plugin is applied. Keep the order:
the plugin portal comes last. Without `google()` the build stops with:

```
Could not resolve all artifacts for configuration 'classpath'.
> Could not find com.android.tools.build:gradle:<version>.
```

The Android and Kotlin plugins come from the settings so that adding a module or editing the catalog does not make
Gradle process every library again, and so that apps on one machine share the results; see
[Android and Kotlin plugins](../sage-build-logic/sage-settings/README.md#android-and-kotlin-plugins). Their catalog
aliases (`android-application`, `android-library`, `android-test`, `kotlin-jvm`, `kotlin-multiplatform`) therefore have
no version, and a script that names one, even the same one, fails with "already on the classpath with an unknown
version".

In your root `build.gradle.kts`, declare (but don't apply) the other plugins the base convention plugins need, so their
JARs land on the build-script classpath. The Android and Kotlin plugins need no line here; an existing
`alias(libs.plugins.android.library) apply false` does no harm.

```kotlin
plugins {
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ktlint) apply false
}
```

In a module's `build.gradle.kts`:

```kotlin
plugins {
    alias(libs.plugins.sage.android)
}

android {
    namespace = "com.example.mymodule"
}

dependencies {
    implementation(libs.sage.common.logging)
    implementation(libs.sage.android.ui.themes)
}
```

> **Note:** SAGE imports the shared version catalog, so you get all library version aliases
> (`libs.kotlinx.coroutines.core`, `libs.androidx.compose.bom`, etc.) without maintaining a separate TOML file.

### Launch theme

An Android app takes its launch window from `:android:ui:themes`: `android:theme="@style/Theme.Sage.Starting"` in the
manifest, with `sage_launch_background` (light and dark) and `sage_launch_icon` declared by the app, and
`installSplashScreen()` before `super.onCreate`. The app's windows then have the brightness of its Theme setting,
apart from a few launches that
[the README lists](../android/ui/themes/README.md#the-launch-window-and-the-apps-theme-setting). It also has the
[setup steps](../android/ui/themes/README.md#setting-up-an-app).

### Daemon JVM args

Gradle and the Kotlin compiler reuse a running daemon only when its JVM arguments match. Daemon reuse also
needs the same Gradle version and the same daemon JDK, so matching args are necessary, not sufficient.
Put these two lines in your root `gradle.properties`, copied verbatim from SAGE's root `gradle.properties`:

```properties
org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=2g -XX:+UseParallelGC
kotlin.daemon.jvmargs=-Xmx4g -XX:+UseParallelGC
```

Metaspace is not reclaimed between builds in a reused daemon, so the 2 GiB cap allows several cold builds
before Gradle retires it.

Matching values let builds of different SAGE repos on one machine share daemons; differing values start
separate ones. `sage/scripts/check-daemon-args.sh` fails when the app drifts from SAGE's values or a
tracked build/CI file overrides them on the command line. Add it to your `scripts/ci/verify.sh` task table
as `"daemon-args|shell|sage/scripts/check-daemon-args.sh"`, or call it directly from a gate that does not
use `verify-lib`. If one job needs a larger heap, lower its concurrency instead of passing a
command-line override. Change the values only in SAGE's root `gradle.properties`; apps copy them on their
next SAGE bump, and the check fails until they do.

### Release class names after R8

An app that sends Telemetry should keep its first-party class names in the release mapping: SAGE's
`StackTagHatchet` turns a class name into a log tag for error events and crash reports, and R8 renames
any class its keep rule does not cover. Add the keep rules to the app's `proguard-rules.pro` as
[`common/telemetry/README.md`](../common/telemetry/README.md#class-names-in-a-minified-app) explains,
then have the release build check the mapping with:

```sh
sage/scripts/check-r8-keepnames.sh --package <app-package-prefix>. <mapping.txt[.gz]>...
```

Run it from the `verify.sh` task that builds the release APKs, after the build succeeds, and from the
CI job that builds the release APKs after it uploads the mapping. The command and examples are in
[`scripts/check-r8-keepnames.md`](../scripts/check-r8-keepnames.md).

### Parallel IDE sync

An app that sets `org.gradle.parallel=true` also sets this in its root `gradle.properties`:

```properties
org.gradle.tooling.parallel=true
```

Gradle deprecates deriving the second property from the first. It warns only when an IDE builds its models, so under
`org.gradle.warning.mode=fail` command-line builds pass and the Android Studio sync fails.

### Lint configuration

Copy `sage-sample`'s root `.editorconfig` into the app rather than writing your own. It begins with
`root = true` so ktlint stops searching above the repo, and its ruleset, `ktlint_standard_*` rules —
including the enabled `ktlint_standard_no-unused-imports` — and `Composable` function-naming exemption
must mirror [`sage/.editorconfig`](../.editorconfig) exactly. Apps mirror this setting; do not add extra
`ktlint_standard_*` rules: the app lints with the same ruleset as SAGE so code moved between them
formats identically. Keep `detekt-config.yml` beside it (see [`detekt.md`](detekt.md)).

## 3. CI setup

After `checkout`, initialize the submodule before running Gradle:

```bash
git submodule sync && git submodule update --init --recursive
```

Or call the shared setup action and static-analysis workflow at a pinned tag (`v15` or newer, for Java 25), which check out with
submodules and set up Java, the Android SDK and Gradle for you: see [.github/README.md](../.github/README.md).
An app with a browser app calls the web workflow there too: it builds the bundle and the server distribution
once and, with a Dockerfile following [the two-target template](../.github/templates/Dockerfile.web), smokes the
image from that same distribution instead of rebuilding inside Docker.

An app with `sage.jvm` or `sage.kmp` modules passes the workflow `tasks: ktlintCheck detekt androidApiCheck` (the workflow's
default) and names `androidApiCheck` in its `scripts/ci/verify.sh` static-analysis row too, and opts its JVM-only
`sage.jvm` modules out of the check: see [what `sage.jvm` configures](convention-plugins.md#what-sagejvm-configures).

### Android SDK packages

[`gradle/android-sdk.properties`](../gradle/android-sdk.properties) lists the `sdkmanager` packages a SAGE app's CI
installs, space-separated: `packages` for every build, `native-packages` (NDK, CMake) for builds with native code. In
an app it is `sage/gradle/android-sdk.properties`.

The conventions read compileSdk, the build tools and the NDK from one object, `SageAndroidSdk` in
`sage-build-logic`; `AndroidSdkSpecTest` fails `buildLogicCheck` when the file and the object disagree, so bump both
together. The build tools are pinned to AGP's own default (36.0.0 for AGP 9.5.3), so pinning changes nothing but makes
the installed version explicit; raise it with AGP.


## Gradle composite build notes

- `sage-build-logic/` is intentionally **not** named `build-logic/` to avoid a Gradle composite build path collision when both the consumer and SAGE use `build-logic/` as their own build-logic directory.
- Each top-level namespace uses a distinct Maven group so modules sharing the same `project.name` across namespaces (e.g. `:common:ui:strings` and `:android:ui:strings`) don't cause module-identity collisions during dependency resolution.
- Module coordinates follow Gradle's auto-substitution formula: `group:project.name` (last path segment). The root `build.gradle.kts` assigns groups only to projects with a build file, preventing virtual parent directories (`:common`, `:android:ui`, etc.) from registering conflicting coordinates.
