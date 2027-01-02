# Convention plugins

Defined in `sage-build-logic/`. The base module plugins (`sage.android`, `sage.jvm`, `sage.kmp`) auto-apply detekt and ktlint and configure Java 25, the level
`SageJava.kt` sets for every module.

| Plugin ID | Use for | Auto-deps |
|-----------|---------|-----------|
| `sage.android` | Android library modules | `kotlin-stdlib`, `logging` |
| `sage.jvm` | Pure Kotlin/JVM modules | `kotlin-stdlib`, the [Android API check](#what-sagejvm-configures), distinct [installed jar names](#jars-with-the-same-name) |
| `sage.kmp` | Kotlin Multiplatform modules (`commonMain`-hoisted) | `kotlin-stdlib`, JVM + Android library targets |
| `sage.kmp.js` | `sage.kmp` modules the browser app consumes (opt-in JS/Node target) | none; when `-Psage.js=true`, adds a `js { nodejs() }` target, uses the system Node and gives its Mocha tests a 30 s timeout, otherwise a no-op |
| `sage.compose.android` | Android library modules with Compose (alongside `sage.android`) | Compose compiler plugin, Compose BOM + `material3`/`foundation`/`runtime-tracing`/`ui-tooling-preview`, debug `ui-tooling`, `kotlinx-collections-immutable` |
| `sage.android.app` | Android application modules | a [`build-info.properties` asset](#android-build-info) per variant; on request a [Telemetry endpoint](#telemetry-endpoint), and [per-ABI APKs](#per-abi-apks); [stripes](#debug-launcher-icon) around the debug launcher icon |
| `sage.compose.android.app` | Android application modules with Compose | `sage.android.app` + Compose compiler plugin + `buildFeatures.compose` |
| `sage.android.benchmark` | Macrobenchmark (`com.android.test`) modules | none |
| `sage.android.native` | Android library modules with C/C++ code built by CMake | same as `sage.android`; the [NDK, CMake and prefab](#what-sageandroidnative-configures) |
| `sage.compose.kmp` | Multiplatform Compose modules (alongside `sage.kmp`) | Compose compiler plugin; Compose Multiplatform `runtime`, `foundation`, `material3` and `ui` in `commonMain` |
| `sage.di` | Modules wiring Metro / DI graphs | Metro compiler plugin (`dev.zacsweers.metro`), `di` |
| `sage.compose.uitest` | Modules whose `src/jvmTest` specs drive Compose UI on the desktop JVM and on a device | Compose test libraries in both test trees, the device-test component, Android resources on, artifact directory, action delay and scene viewport |
| `sage.compose.resources` | Modules holding Compose Multiplatform resources (strings, fonts) | Compose Multiplatform plugin, public `Res` class, Android resources on, `composeResourcesElements` jar |
| `sage.settings` | An app's `settings.gradle.kts` (a settings plugin; see [its README](../sage-build-logic/sage-settings/README.md)) | the Android and Kotlin plugins on the classpath, library repositories, the `libs` catalog, project accessors, the SDK path for SAGE; the remote cache when `GRADLE_CACHE_URL` or `sage.buildCache.url` names one; opt-in CI Build Scans |
| `sage.app.versioning` | App modules that read the standard version or call the versioning helpers | `sageAppVersion` extension (each platform's version, and whether the build is a nightly); `printAppVersion`; the helpers on the build script's classpath |
| `sage.desktop.app` | The desktop (JVM) app module | `sage.app.versioning`, `generateDesktopBuildInfo` into the main source set, the jpackage tasks' `packageVersion`, the [runtime image's modules](#desktop-runtime), [shrunk release packages](#shrunk-release-packages), the [splash](#desktop-splash), the [commit in Linux packages](#the-commit-in-linux-packages) |
| `sage.jvm.app` | The modules of a JVM service or command-line tool (alongside `sage.jvm`) | `sage.app.versioning`, `Implementation-Version` in every jar's manifest, `printAppVersion` defaulting to desktop |
| `sage.screenshot` | Leaf Paparazzi screenshot modules | `sage.android` + `sage.compose.android`, Paparazzi, `appcomm`, `list` |
| `sage.js.app` | The browser app module (Kotlin/JS executable) | Multiplatform plugin, browser target, ktlint + detekt over `jsMain`, `generateWebBuildInfo` (`WebBuildInfo` + `build-info.js`), `checkWebIndexHtml`, bundle variants |
| `sage.js.emscripten` | A browser app that ships native C/C++ modules as WebAssembly | `checkEmsdk`, `configure<Dir>Wasm`/`build<Dir>Wasm` per module (Emscripten, cacheable build), `copyEmulatorWasm` into the app's resources, wired to webpack |
| `sage.server.web` | A server that hosts the browser app's bundle | Copies the bundle into static resources; `installDist`/`distZip`/`distTar` ship the production one |

## Test failure output

The library conventions (`sage.jvm`, `sage.android`, `sage.kmp` with its JVM and Android host tests,
and so the screenshot, UI-test and Compose modules built on them) configure every test task through
one shared helper. `Test` tasks share the CPUs (`maxParallelForks`), and every test task (`Test` and
Kotlin/JS `jsNodeTest`, which are both Gradle test tasks) logs only failures, each with its full
message, causes and stack trace. Gradle's default `TRUNCATE` filter drops the Gradle and JUnit
runner frames below the test method; the test's own frame and the calls above it remain. Passing
and skipped tests print nothing new. Before this, a failed test printed only the short
`AssertionError at File.kt:line` line, for both JVM and Kotlin/JS tests. A module's own
`testLogging` block still overrides the defaults. The app and benchmark plugins leave test tasks to
the module, as they do the fork count.

## Compose compiler reports and metrics

The Compose plugins (`sage.compose.android`, `sage.compose.kmp`) write the Compose compiler's reports and metrics
only when asked, to `build/compose_compiler/{reports,metrics}` in each module:

```sh
./gradlew :some:module:compileKotlinJvm -Psage.compose.metrics=true
```

They are off by default because the compiler names its files after the Kotlin module, and a multiplatform module's
name contains a `:`. Windows refuses that as a file name, so a JVM compile on Windows fails with "Invalid file path".

## What `sage.android` configures

- `com.android.library` + `org.jetbrains.kotlin.android` + `dev.detekt` (detekt 2)
- compileSdk 37.1, build tools 36.0.0, NDK 29.0.14206865, minSdk 26 (see [Android SDK packages](consuming-sage.md#android-sdk-packages))
- Java 25 source/target compatibility
- `detekt-config.yml` from repo root

With `-Psage.android.skipNative=true`, `sage.android`, `sage.android.app` and `sage.android.benchmark` leave the NDK
unset, removing that pin from every module.

## Connected device tests fail when a device ran no test

Every connected device test task (`connected<Variant>AndroidTest` from `sage.android`,
`sage.android.app` and `sage.android.benchmark`, and `connectedAndroidDeviceTest` from `sage.kmp`)
checks the JUnit result file (`TEST-<device>.xml`) of every device that has one, and fails unless
each one reported at least one test. A phone AGP skips as incompatible may leave no result file
and is not checked. AGP 9.5.3 otherwise returns success when the test APK cannot be installed (the
engine logs `AndroidTestRunner failed` but writes an exit code of `0` and a zero-test result file
for that device) or when an instrumentation filter matches nothing. AGP clears the task's results
directory before each run, so an earlier run's files cannot satisfy the check.

A skipped test counts as a test run, because the engine found and started it. If every test on a
device was skipped, the task passes and logs a warning naming that device. Zero tests on a device
is still a failure even when it is legitimate: giving a run more shards (`numShards`) than tests,
or `@SdkSuppress`/`@RequiresDevice` removing every test on that phone, leaves no test to run and
fails the run.

A module with no device test classes is unaffected: AGP skips the task as before. In a module that
does have device tests, the failure message names every device whose result file reported zero
tests and says the test APK may have failed to install, the instrumentation filter matched no
tests, there were more shards than tests, or `@SdkSuppress`/`@RequiresDevice` removed every test.
A filter that matches nothing in one module (for example
`-Pandroid.testInstrumentationRunnerArguments.package=...` or a class filter that rejects every
test) therefore fails that module's task; a multi-module filtered run fails every module whose
device test classes exist but whose filter selected none, so run the module the filter targets or
use a filter each module's tests satisfy.

## What `sage.android.native` configures

Everything `sage.android` does, plus the native build of a library module's C/C++ code:

- NDK 29.0.14206865 and CMake 3.22.1, pinned (both in the [SDK spec](consuming-sage.md#android-sdk-packages)'s
  `native-packages`)
- `externalNativeBuild.cmake` pointed at the module's `src/main/cpp/CMakeLists.txt`
- `buildFeatures.prefab`, so the module can link native libraries published to Maven (Oboe, for one) with
  `find_package` in its `CMakeLists.txt`
- the CMake argument `-DANDROID_STL=c++_shared`, the STL prefab packages expect

The module keeps its sources, ABIs and compiler flags in its own `CMakeLists.txt` and `android {}` block:

```
my-module/
  build.gradle.kts
  src/main/cpp/CMakeLists.txt   # add_library(... SHARED ...), find_package(...) for prefab packages
  src/main/cpp/*.cpp
```

The Kotlin side lives in the `:real` that wraps the library, not here: `:real` declares the leaf
`runtimeOnly` for Android and loads it through one thin JNI object of `external` functions. Nothing
compiles against the native module, so it holds no Kotlin sources.

A module whose `CMakeLists.txt` lives elsewhere names it in the `sageAndroidNative` block:

```kotlin
sageAndroidNative {
    cmakePath = layout.projectDirectory.file("native/CMakeLists.txt")
}
```

The path is read once the module's script has run, so the block can come anywhere in it. A path the module sets
itself in `android.externalNativeBuild.cmake` wins over the block's. The versions and the STL argument are set when
the plugin is applied, so the module's `android {}` block overrides them by assigning, and adds CMake arguments with
`defaultConfig.externalNativeBuild.cmake.arguments += ...`.

A build on a machine with no Android SDK — a web or server build, for one — can pass
`-Psage.android.skipNative=true` (the value must be `true`: a bare `-Psage.android.skipNative` is empty and does
nothing). The plugin then sets up no native build: it leaves `externalNativeBuild.cmake.path` null, even when the
module sets one in its `android {}` block, and pins no NDK, CMake version, prefab or STL argument. AGP consequently
creates no CMake tasks and does not resolve an SDK at configuration. The `sageAndroidNative` block is still there,
and a module's `ndk.abiFilters` and CMake arguments still work. An APK built with the property lacks the module's
native libraries, so it must never be used for an app that ships.

The plugin does not resolve the NDK or CMake itself: AGP resolves the NDK, and so the SDK, when it creates the
module's CMake tasks, which can happen during configuration. A machine or CI runner that builds the module needs
both installed. SAGE's setup action installs the spec's `native-packages` by default only when the repository tracks
a `CMakeLists.txt` outside `sage/`, so an app that builds a SAGE `sage.android.native` module but has no CMake
sources of its own gets neither. Such an app sets `android-native: 'true'` on the setup action and the
static-analysis workflow in every job that builds the module (see [`.github/README.md`](../.github/README.md)).

Each native library packages its own `libc++_shared.so`, so an app with two such modules, or one and an AAR that
bundles the shared STL, fails packaging on the duplicate file. The app keeps one copy with
`android { packaging.jniLibs.pickFirsts += "**/libc++_shared.so" }`, which is safe as long as every copy comes from
an NDK at least as new as the others need.

## What `sage.jvm` configures

- `org.jetbrains.kotlin.jvm` + `dev.detekt` (detekt 2) and ktlint
- Java 25 source/target compatibility
- `androidApiCheck`, which `check` runs: the module's main classes against the Android API at minSdk 26
- With Gradle's `application` plugin, [distinct names](#jars-with-the-same-name) for installed jars with the same name

A plain JVM module can end up on an Android app's classpath, and nothing else catches a `java.*` call Android
lacks: Android lint's NewApi check reads Android modules' sources, never the bytecode of a JVM library they
depend on, and the module's unit tests run on a desktop JVM, where the method exists. The app then throws
`NoSuchMethodError` at run time (`Files.writeString` is one such call).

The check runs animal-sniffer against the [gummy-bears](https://github.com/open-toast/gummy-bears)
`gummy-bears-api-26` signature, classifier `coreLib2`: the platform API plus what D8 backports and the default
`desugar_jdk_libs` 2.x flavour adds. SAGE's convention plugins, including `sage.android.app`, do not enable
core library desugaring themselves; an app relying on those backported APIs must enable core library desugaring
with that flavour in its app module. Test sources are not checked. A call into another library is allowed; only
the platform API is checked. Violations are printed and written to `build/reports/androidApiCheck/main.txt`.

A module that no Android code can depend on turns it off, with a comment saying why:

```kotlin
sageJvm {
    // Desktop only: AWT and Compose Desktop, which Android does not have.
    androidApiCheck = false
}
```

The task still appears in the build, as `SKIPPED`.

`sage.kmp` registers the same `androidApiCheck`, over the Android target's main classes: `commonMain`,
`jvmSharedMain` (`src/main/java`) and `androidMain`, which is what an app packages. Android lint does not read the
shared JVM sources, so this is what catches a `java.*` call there. `jvmMain` is desktop-only and is not checked.
There is no opt-out, since every `sage.kmp` module has an Android target. Calls into `android.*` (anything on
android.jar outside `java.*` and `javax.*`) are allowed: only `androidMain` can make them, and there lint's
NewApi check answers for them and reads the `SDK_INT` guards the check cannot.

`check` runs it, but neither gate runs `check`, so the gates name it. SAGE's `scripts/verify.sh` static-analysis
row runs `ktlintCheck detekt androidApiCheck`, and so does the reusable static-analysis workflow by default. An app
that has `sage.jvm` or `sage.kmp` modules must:

- add `androidApiCheck` to the `tasks:` it passes to the static-analysis workflow (`ktlintCheck detekt
  androidApiCheck`), and to the static-analysis row of its `scripts/ci/verify.sh`;
- opt out each of its `sage.jvm` modules that only runs on a desktop or server JVM (a CLI, a server, a test or
  benchmark tool), as above.

Named at the root, `androidApiCheck` runs in every project that has it and is ignored by the rest. A build with no
`sage.jvm` or `sage.kmp` module has no such task, and Gradle fails on the name: such an app leaves it out of both lists.

### Jars with the same name

`installDist`, `distZip` and `distTar` put every jar of the runtime class path in one `lib/` folder, and Gradle fails
on two with the same file name. Compose Multiplatform has such pairs: its `runtime-desktop` jar holds no classes and
depends on AndroidX's `runtime-desktop`, which does. A `sage.jvm` module that applies `application` handles them, and
needs no `duplicatesStrategy`: `EXCLUDE` keeps whichever jar comes first, which can be the empty one.

- A library's jar with a clashing name is installed as `<group>-<file name>`, and a project's as
  `<project path>-<file name>`, with dashes in the path. A project of an included build has that build's name first.
  The start script uses the same names. The program's own jar and every jar without a clash keep their names.
- Only files in a folder named `lib` are renamed, so a copy the app puts in another folder keeps its name.
- The build fails, naming the jars, when names still clash: jars added as plain files (`files("tool.jar")`) can't be
  told apart. It does so whatever the `duplicatesStrategy`.
- When there is a clash, the build also fails if the start script lacks one of the new names. That happens with
  `application.mainModule` set, which isn't supported together with clashing jars, and when the module replaces
  `startScripts.classpath`; add to it instead.

Not covered: files the app itself adds to `lib/`, a class path edited in the script after `startScripts` has written it,
and distributions other than `main`. A module without a clash installs as it does with Gradle alone.

## Modules that run KSP

A module applies KSP itself (`alias(libs.plugins.ksp)`) and adds its processors; the root build script declares the
plugin `apply false`, as it does ktlint and detekt. When the module also applies `sage.android`, `sage.jvm`, `sage.kmp`
or an Android app plugin, SAGE adds its compile classpath to the inputs of its KSP tasks. KSP tracks only a summary of
that classpath, which leaves out Kotlin's metadata. Without the input, making a suspend function's result nullable in
another module leaves the generated code as it was, or takes the old version from the build cache. Either the generated
code then fails to compile, or it compiles and throws on the null.

The input follows Gradle's compile classpath rules: a changed function body in a dependency still reuses the generated
code, and a changed declaration, a private one included, runs KSP again over the whole module. A module on none of
these plugins does not get the input.

The input matters for the JVM and Android targets only. For the others (JS, common metadata), KSP itself tracks the full
content of the libraries, so any change to one of them runs KSP again.

## What the app and benchmark plugins configure

`sage.android.app`, `sage.compose.android.app` and `sage.android.benchmark` set what an application and its
macrobenchmark module repeat. They set these defaults when applied, so the module's own `android {}` block overrides them.
Two parts of `sage.android.app`'s [minified releases](#minified-releases) come after that block instead: resource
shrinking is switched off for unminified build types, and SAGE's shared R8 rules are added to every minified variant.

| Plugin | Sets |
|--------|------|
| `sage.android.app` | `com.android.application`; compileSdk 37.1, NDK 29.0.14206865, minSdk 26, targetSdk 36; [standard versioning](app-versioning.md) (`io.github.reactivecircus.app-versioning`); Java and Kotlin JVM 25; a `release` that is [minified and resource-shrunk](#minified-releases); detekt and ktlint, with the root `detekt-config.yml` and the module's `detekt-baseline.xml`; a `<variant>PrintTestApk` task per variant with `androidTest` sources |
| `sage.compose.android.app` | `sage.android.app`, the Compose compiler plugin and `buildFeatures.compose` |
| `sage.android.benchmark` | `com.android.test`; the same SDK levels and NDK, JVM 25, detekt and ktlint; `AndroidJUnitRunner` with `androidx.benchmark.suppressErrors=EMULATOR`; a self-instrumenting test APK; a `benchmark` build type that is not debuggable, debug-signed and falls back to `release`; an [`export<Variant>DeviceBundle`](#the-device-bundle) task per variant |

The app and benchmark plugins pin the NDK because AGP strips the app's native libraries with the app module's NDK.
Without that NDK installed AGP only warns and packages the libraries unstripped. Unlike the library plugins they
leave the test fork count to the module, and
`sage.compose.android.app` adds no dependencies and no stability configuration. Like them, they apply the
[`warningsAsErrors`](warnings-as-errors.md) switch and SAGE's lint configuration. The module keeps its `namespace`,
application id, signing, build config fields, its own R8 rules, `targetProjectPath` (benchmark), and the
app's own `benchmark` build type (which inherits the release type's settings, so it is declared after them).

### The device bundle

`sage.android.benchmark` adds `export<Variant>DeviceBundle` to each variant, beside AGP's `connected<Variant>AndroidTest`. It
writes what is needed to run the tests with adb alone: the app's APKs (one per ABI split), the test APK, and `bundle.json`
with the packages, the runner, the final runner arguments and the module's install options.
[SAGE's device script](../testing/perfbench/README.md#one-phone-at-a-time) uses it to measure each phone without Gradle.

```sh
./gradlew :benchmark:exportBenchmarkDeviceBundle --into /path/to/bundle
```

Without `--into` it goes to the module's `build/outputs/device-bundle/<variant>/`. The directory is replaced as a whole.
The task fails, naming the setting, when the module uses something a launch from the bundle would leave out: a test
orchestrator, `animationsDisabled`, forced AOT compilation or `androidTestUtil` dependencies.

### Minified releases

`sage.android.app` minifies `release` with R8 and shrinks its resources; `debug` gets neither. A `benchmark` type made
with `initWith(getByName("release"))` inherits both. The app declares nothing in `build.gradle.kts`. R8 reads:

- AGP's `proguard-android-optimize.txt`;
- the module's `proguard-rules.pro`, when it exists;
- SAGE's shared rules, in every minified variant. They keep line numbers in stack traces (with file names replaced by
  `SourceFile`), the class names of exceptions and Voyager screens, and the attributes a nested class's simple name is
  read from. The attributes keep no name: a class that no keep rule matches is still renamed;
- the rules libraries ship.

An app's `proguard-rules.pro` holds only what is specific to the app. One that sends Telemetry
[keeps the class names in its own package](../common/telemetry/README.md#class-names-in-a-minified-app).

To opt out, turn minification off. Resource shrinking needs R8, so it goes off too:

```kotlin
android {
    buildTypes {
        release { isMinifyEnabled = false }
    }
}
```

Do it in the `android {}` block: a module that turns minification off later, in its own `finalizeDsl` or `beforeVariants`,
is not covered.

`isShrinkResources = false` alone keeps R8. Because of the opt-out, `isShrinkResources = true` on an unminified build
type is ignored, where AGP by itself would fail the build.

### Debug launcher icon

In variants of the `debug` build type, `sage.android.app` draws a ring of black and white warning stripes around the
launcher icon, so a debug build is told from a release on the home screen. The app declares nothing. Release, nightly and
benchmark variants get no task and no resource.

`generate<Variant>LauncherIconStripes` reads every adaptive icon named `ic_launcher*` in a `mipmap-anydpi*` folder of the
app module or of a library it depends on. It generates the same file with the background replaced: the app's own
background with the stripes over it. The foreground stays on top, so the stripes never cover the mark. An icon with
another name, or one that is no adaptive icon, is left unmarked.

The themed icon is the app's own monochrome layer, unmarked: a launcher draws it in one colour. Whatever else shows
`@mipmap/ic_launcher`, such as the launch window, shows the stripes too.

### Per-ABI APKs

`sage.android.app` can split every variant into one APK per ABI, arm64-v8a and x86_64, with no universal APK:

```kotlin
sageAndroidApp {
    abiApks = true
}
```

The default is off, which leaves a module's own `splits` block alone (an app may split for other ABIs or keep a
universal APK). With `abiApks = true`, AGP's ABI split is reset to exactly those two ABIs and no universal APK, and
`collect<Variant>Apks` writes one APK for each (`<prefix>-<versionName>-arm64-v8a.apk` and
`<prefix>-<versionName>-x86_64.apk`; see [Release APKs](app-versioning.md#release-apks)). The nightly and one-off
scripts require the two files and upload them as the `apk-arm64-v8a` and `apk-x86_64` parts.

### Android build info

Every Android app packages the branch, full commit and commit time it was built from, with nothing to declare. What can
be set:

```kotlin
sageAndroidApp {
    // Optional. Overrides for builds without `.git`, or whose checkout is not on the branch it builds: the environment
    // variables MYAPP_BUILD_BRANCH, MYAPP_BUILD_COMMIT (the full hash) and MYAPP_BUILD_TIME_MS, else the Gradle
    // properties myapp.build.branch, .commit and .timeMs. Default prefixes: SAGE_ANDROID_BUILD, sage.android.build.
    overrideEnvironmentPrefix = "MYAPP_BUILD"
    overridePropertyPrefix = "myapp.build"
    // Optional. The branch without an override or git (default "unknown").
    fallbackBranch = "unknown"
}
```

`generate<Variant>BuildInfoAsset` writes `build-info.properties` into every variant's assets, debug included. With
`buildInfoAsset = false` the app gets neither the tasks nor the asset, and the other settings do nothing.

```properties
branch=main
commit=0123456789abcdef0123456789abcdef01234567
commitTimeMs=1700000000000
```

Each value comes from its override, else from git, else from the fallback. The commit is the full hash of the app's
own checkout, never SAGE's, and `unknown` when nobody can supply it; an unknown commit time is left out. On a detached
HEAD the branch is the short commit. CI often builds one (a tag, a pull request, a checkout by SHA), so a workflow
that wants the branch's name there sets `<prefix>_BRANCH`. The version is not in the asset: the installed package
already states it.

It is an asset, never generated Kotlin or a `BuildConfig` field, because the values change with every commit. The
Kotlin compile, R8 and lint don't read it, so after a commit they stay up to date and only packaging runs again. Git
and the overrides are read when the task runs, so a new commit also keeps the configuration cache.
`SageAndroidAppBuildInfoAssetBuildTest` checks both with real builds.

**Reading it.** `readAppInfo` in `net.sigmabeta.sage:appinfo` returns the shared `AppInfo`: the version from
`PackageManager`, the branch and time from the asset, and the debug flag the app passes. A missing or malformed asset
or value reads as branch `unknown` or no build time.

Another app on the device can read the commit of any app that is visible to it (by `<queries>` in its manifest),
without starting it:

```kotlin
val assets = context.packageManager.getResourcesForApplication("com.example.myapp").assets
val commit = Properties().apply { assets.open("build-info.properties").use(::load) }.getProperty("commit")
```

From an APK file: `unzip -p myapp.apk assets/build-info.properties`. An app built before the asset was the default, or
with an older SAGE, has no file or no `commit` line; treat both as unknown.

To show the build in the app itself, in the app module:

1. Delete any task of the app's own that writes a `build-info.properties`
   asset, which would collide with this one.
2. Depend on `libs.sage.common.appinfo` and provide the result once:

   ```kotlin
   @Provides
   @SingleIn(AppScope::class)
   fun provideAppInfo(context: Context): AppInfo = readAppInfo(context, isDebug = BuildConfig.DEBUG)
   ```

3. Remove `BuildConfig` fields that held the version, build time or branch. AGP's own `BuildConfig` holds the version
   name and code, which change with every release and nightly; an app that needs only per-build-type constants can
   turn `buildFeatures.buildConfig` off and keep them in `src/<buildType>`.

## Telemetry endpoint

An app sends Telemetry only from a **Reporting build**: a release or nightly build (see
[App versioning](app-versioning.md)) that was told where to send it (see
[the decision](adr/0001-telemetry-is-shared-and-silent-by-default.md)). A dev build sends nothing even with an
endpoint. `sage.android.app`, `sage.desktop.app` and `sage.js.app` can put that endpoint into the app, off by default:

```kotlin
sageAndroidApp { telemetryEndpoint = true }
sageDesktopApp { telemetryEndpoint = true }
sageJsApp { telemetryEndpoint = true }
```

The values come from two environment variables, and from nowhere else:

| Variable | Holds |
|---|---|
| `SAGE_TELEMETRY_BUILD_URL` | The collector's OTLP/HTTP logs URL |
| `SAGE_TELEMETRY_BUILD_TOKEN` | The app's write token |

There is no Gradle property on purpose: one line in a user-level `gradle.properties` would make every local build
report. Unset and blank mean the same, and surrounding whitespace is dropped. With neither variable the build works and
the endpoint is blank, which the app must treat as "send nothing". With only one, the task fails and names the missing
variable.

| Plugin | Generates | Format |
|---|---|---|
| `sage.android.app` | the asset `telemetry.properties`, in every variant (`generate<Variant>TelemetryConfig`) | `url=…` and `token=…` lines, for `java.util.Properties` |
| `sage.desktop.app` | `TelemetryBuildConfig.kt` in the main source set (`generateTelemetryConfig`) | `internal object TelemetryBuildConfig` in `buildInfoPackage`, with `val URL: String` and `val TOKEN: String` |
| `sage.js.app` | `telemetry-config.js`, next to `index.html` in both distributions and the dev server (`generateTelemetryConfig`) | `globalThis.sageTelemetry = Object.freeze({"url": "…", "token": "…"});` |

**Reading it.** `:common:telemetry` turns each into a `TelemetryEndpoint`: `androidTelemetryEndpoint(context)`,
`browserTelemetryEndpoint()`, and on desktop `TelemetryEndpoint(TelemetryBuildConfig.URL, TelemetryBuildConfig.TOKEN)`. An
app needs no parser of its own; see [Integrating it](../common/telemetry/README.md#integrating-it). The URL is used as
written, with its path (`https://collector.example.com/v1/logs`).

**Android: the `release` build type only.** Every other build type gets a blank asset even when both variables are set.
The build type's exact name decides, so a `benchmark` type made with `initWith(release)` is blank too, and so are the
types a baseline profile plugin adds. Product flavours of `release` do get the values. Desktop and browser apps have no
build types: whatever is built with the variables set carries them, so set them only for a build that people install.
Even where the endpoint is packaged, a dev build sends nothing: only release and nightly versions report.

**The browser page** must load the script the way it loads `build-info.js`, and `checkWebIndexHtml` checks it the same
way:

```html
<script src="build-info.js"></script>
<script src="telemetry-config.js"></script>
<script src="app.js"></script>
```

**The token is a secret of the build, not of the app.** Anyone can read it out of an installed app or a served page, so
it must only allow writing, and each app has its own. During the build it stays out of the log, the build cache and
Gradle's record of the task's inputs, which holds a hash of it. To keep it out of the cache, `compressReleaseAssets`
and a desktop module's Kotlin compile are not cached in a build that has a token; other builds cache them as usual. The
app's own build must follow suit: a cacheable task of its own that copies the generated file would store the token. The
values are read when the task runs, so a new one reruns the task and keeps the configuration cache.

[Releasing a SAGE app](releasing.md#passing-the-telemetry-endpoint) shows how a GitHub workflow passes the variables.

## What `sage.compose.resources` configures

Apply it next to `sage.kmp` in a module whose `src/commonMain/composeResources` holds strings or fonts, and name the
package of the generated `Res` class:

```kotlin
plugins {
    alias(libs.plugins.sage.kmp)
    alias(libs.plugins.sage.compose.kmp)
    alias(libs.plugins.sage.compose.resources)
}

sageComposeResources {
    resourcePackage("com.example.strings.generated.resources")
}
```

It applies the Compose Multiplatform plugin, makes `Res` public and always generated in that package, and turns on
Android resources for the module. Without that, AGP 9 never wires an output directory on the
`copyAndroid<Component>ComposeResourcesToAndroidAssets` tasks: resources are missing at runtime (CMP-9547) and the
device-test copy task fails with "Value not set". It also exposes the `composeResourcesElements` configuration, a jar
of the prepared resources under `composeResources/<package>/`, which `sage.screenshot` modules consume with
`resources(...)`. The module keeps its Android `namespace` and the `components-resources` dependency (`api` or
`implementation`, as suits what it exposes).

## What `sage.js.app` and `sage.server.web` configure

`sage.js.app` is the module of a browser app. It applies the raw multiplatform plugin (not `sage.kmp`, whose JVM and
Android targets a single-target executable does not want), ktlint and detekt, one browser executable, and the
generated `WebBuildInfo` object. Compose, DI and serialization plugins, dependencies, webpack configuration and npm
packages stay in the module; native WebAssembly modules come from `sage.js.emscripten` (below). Include the module from settings only under `-Psage.js=true`.

```kotlin
plugins {
    alias(libs.plugins.sage.js.app)
    alias(libs.plugins.compose.compiler)
    // ...the rest of the module's own plugins
}

sageJsApp {
    outputFileName.set("app.js")
    buildInfoPackage.set("com.example.js")
    // Optional. Overrides for builds without `.git` (a container build context): the environment variables
    // MYAPP_BUILD_VERSION, _VERSION_CODE, _BRANCH, _COMMIT and _TIME_MS, else the Gradle properties
    // myapp.build.version, .versionCode, .branch, .commit and .timeMs. Default prefixes: SAGE_WEB_BUILD, sage.web.build.
    overrideEnvironmentPrefix.set("MYAPP_BUILD")
    overridePropertyPrefix.set("myapp.build")
    // Optional. What the build info says without an override: the version in a dev build (default 0.0.0-dev, 1),
    // and the branch and commit without git (default "unknown", "unknown").
    fallbackVersionName.set("dev")
    fallbackBranch.set("web")
}
```

Each value of `WebBuildInfo` comes from its override, else from the build, else from the fallback. The version name
and code are the [app version](app-versioning.md) of the build's mode with the web platform digit: a release's tag
(read from git, failing the build on a tag a release can't use), a nightly's date, or in a dev build, which reads no
git for it, the fallback version. The branch, short hash and commit time are read from git directly; on a detached
HEAD the branch is the short commit, as in an Android build. A version name and code override together stand in for
the build's version, so a release built without `.git` needs no tag.

**`WebBuildInfo` and `build-info.js`.** The build identity is not compiled into the app. `generateWebBuildInfo` writes
two files:

- `WebBuildInfo.kt`, in `jsMain`'s Kotlin sources. It is the same for every commit: its values are getters that read
  `globalThis.sageBuildInfo` at runtime, and the first read fails with a message naming `build-info.js` if the page
  never set it.

  ```kotlin
  internal object WebBuildInfo {
      val VERSION_NAME: String get() = ...  // globalThis.sageBuildInfo.versionName
      val VERSION_CODE: Int get() = ...
      val BUILD_TIME_MS: Long? get() = ... // the commit's time; null without git
      val BUILD_BRANCH: String get() = ...
      val BUILD_COMMIT: String get() = ...
  }
  ```

- `build-info.js`, which sets that global:
  `globalThis.sageBuildInfo = Object.freeze({"versionName": "3.1.0", "versionCode": 310990037, ...});`. It is
  added to `jsBrowserDistribution` and `jsBrowserDevelopmentExecutableDistribution` next to `index.html` (so it ships
  in the server's bundle), and served by the webpack dev server (`jsBrowser*Run`).

The values are `val`s, not `const`, so read them like any property: string templates and constructor arguments work
as before, a constant expression (an annotation argument, another `const val`) does not.

**`index.html` must load it.** Add a plain, synchronous script tag before the bundle's:

```html
<script src="build-info.js"></script>
<script src="app.js"></script>
```

`checkWebIndexHtml` runs before both webpack tasks (so a missing tag fails before the slow bundle), both
distributions, the dev server and `check`. It fails when the page does not load it, loads it after the bundle, or
loads it with `async`, `defer`, `nomodule` or a `type` other than none, `text/javascript` or `application/javascript`,
and the message names the line to add. The `src` must be `build-info.js` at the page's root (`./build-info.js`,
`/build-info.js` and a query or fragment are fine; `js/build-info.js` is not). It also fails when the app's own
`jsMain` resources hold a `build-info.js`, which would collide with the generated one. SAGE does not rewrite the page
itself: the dev server serves the app's `index.html` as it is, so the tag has to be in the source.

With `telemetryEndpoint = true` the page must load `telemetry-config.js` as well; see
[Telemetry endpoint](#telemetry-endpoint).

**Why.** A Kotlin/JS app's compile and webpack tasks are slow and, with the identity in their inputs, every commit,
branch or build time would make them miss the build cache. `build-info.js` is not a `jsMain` resource on purpose:
Kotlin/JS copies resources into the directory webpack bundles from (`jsProductionExecutableCompileSync`), so a resource
would be an input of `jsBrowserProductionWebpack`. It joins only the distribution `Sync`, which runs after webpack.
With the same sources, `compileKotlinJs`, `compileProductionExecutableKotlinJs` and `jsBrowserProductionWebpack` take
identical inputs whatever the commit. `sage.server.web` serves the file like the rest of the bundle; `:common:server-support`'s
`spaBundle` serves `build-info.js`, `telemetry-config.js` and the shell with `Cache-Control: no-cache`, so browsers check
them again rather than keep a stale identity. It sends no `ETag` or `Last-Modified`, so that means a full download of
those small files each time.

**The production bundle's terser step.** Webpack's default terser `compress` options spend nearly all of a production
bundle's time in `collapse_vars`: sage-sample takes 526s with the defaults and 26s with it off, for a bundle that grows
from 6.05 MB to 6.46 MB (1669 KB to 1706 KB gzipped). `sage.js.app` therefore gives `jsBrowserProductionWebpack`
webpack's default terser options with `collapse_vars: false`, and nothing else: the other compress options, mangling,
source maps and the CSS/HTML minimizers keep webpack's defaults, and the development bundle is untouched. Webpack takes
one config directory, so `stageWebpackConfig` writes SAGE's `00-sage-production-minifier.js` into
`build/generated/webpackConfig.d` and copies the app's own `webpack.config.d` files after it, and the production
webpack task reads that merged directory. The app keeps its own files where they are and does nothing. The snippet
sets `optimization.minimizeOptions.javascript` on webpack 5.110.3 and later, and a `TerserPlugin` in
`optimization.minimizer` before that.

**Native modules as WebAssembly (`sage.js.emscripten`).** Apply it next to `sage.js.app` when the browser app
ships C/C++ code built with Emscripten. The sources and CMake projects stay in the app; each module's
`CMakeLists.txt` needs an `if(EMSCRIPTEN)` branch that builds an executable target named after the module's output
(Emscripten emits `<output>.js` and `<output>.wasm`).

```kotlin
plugins {
    alias(libs.plugins.sage.js.app)
    alias(libs.plugins.sage.js.emscripten)
}

sageJsEmscripten {
    nativeRoot.set(isolated.rootProject.projectDirectory.dir("native")) // module directories are relative to it
    sharedSources.from(isolated.rootProject.projectDirectory.dir("native/common")) // read by every module's build
    sdkVersionFile.set(isolated.rootProject.projectDirectory.file("emsdk-version")) // optional version pin
    bundleTaskNameParts.add("verifyWebBundle") // optional: more tasks that build the bundle, besides the defaults
    // One `directory|output|display name` line per module (`#` comments allowed), so a script can read the same list,
    // or `module("gme", "app_gme", "libgme")` per module.
    modulesFrom(layout.projectDirectory.file("wasm-modules.txt"))
}
```

Per module it registers `configure<Dir>Wasm` (`emcmake cmake` into `build/wasm/<dir>`) and `build<Dir>Wasm`
(`emmake make`); for the app, `checkEmsdk` and `copyEmulatorWasm`, which copies every pair into
`src/jsMain/resources/wasm` (`resourcesDirectory`) and fails if one is missing. The webpack tasks depend on the copy,
`jsProcessResources` does when a bundle or the dev server is requested, and the executable sync tasks only order after
it. A requested task name counts when it contains an entry of `bundleTaskNameParts`, which starts as `Webpack`,
`Distribution`, `jsBrowserDevelopmentRun` and `jsBrowserProductionRun`. `add()` and `addAll()` extend those defaults;
`set()` replaces them. The SDK comes from
`-Psage.js.emsdk=/path`, else `$EMSDK`. A missing or unactivated SDK fails `checkEmsdk` and the configure tasks when
they run, never configuration, so `compileKotlinJs` works without it. `sageJsEmscripten.modules` lists the modules
for the app's own checks.

`build<Dir>Wasm` is Gradle's own `Exec`, cacheable, and neither SAGE nor the app may add an action to it (no
`doFirst`/`doLast`). Gradle keys a task's actions and type by the classloader that holds them, so one added from a
build script or a SAGE plugin would change the cache key with every script edit or SAGE bump and rebuild every module;
its key holds only a relative command line, the CMake configure arguments, the module's and shared sources (relative
paths and contents) and the version pin, so every machine shares entries. (The Android and Kotlin plugins load
[from the settings](../sage-build-logic/sage-settings/README.md#android-and-kotlin-plugins) for the same reason.) The configure tasks are not cached; they
read the whole module and shared directories, so adding a source file to a project that globs configures again.

The bundle leaves the module as two consumable variants, `productionWebBundleElements` and
`developmentWebBundleElements`, each the distribution directory of the matching Kotlin/JS distribution task.

`sage.server.web` goes in the server module, after `sage.jvm` (any plugin that brings `java` and `application`). It
resolves those variants through a project dependency, so the server refers to no task or build directory of the
browser app, which keeps the pair safe under isolated projects and the configuration cache.

```kotlin
plugins {
    alias(libs.plugins.sage.jvm)
    alias(libs.plugins.sage.server.web)
    application
}

sageServerWeb {
    jsProject.set(":apps:js") // the default
    // Without these, `run` bundles the development bundle whenever it is requested. With them, `run` stays API-only
    // until -Pmyapp.server.bundleJs=true, and -Pmyapp.server.productionBundle=true picks the production bundle.
    runBundleProperty.set("myapp.server.bundleJs")
    runProductionBundleProperty.set("myapp.server.productionBundle")
}
```

`installProductionJsBundle` copies the production bundle into `generated/static/static` and `installDist`, `distZip`
and `distTar` depend on it. Without `-Psage.js=true` there is no bundle and the task is skipped as NO-SOURCE, so a
server distribution built that way has no UI. The task carries an error as its first action to prevent that, but Gradle
never runs the actions of a `Copy` with no source, so the guard has never fired; it is kept as it was.
`copyJsBundle` is part of `processResources` and is empty unless the development bundle is wanted.

Kotlin/JS must use the Node and Yarn on the machine (Node 22 and Yarn 1.x), because the download adds project-level
repositories that `FAIL_ON_PROJECT_REPOS` rejects. `gradle/js-toolchain.gradle.kts` sets that on the **root** project;
apply it there with `apply(from = "sage/gradle/js-toolchain.gradle.kts")`. It is a script rather than a plugin because
a plugin applied in the root's `plugins {}` block puts the build-logic classpath into the root's class loader, which
breaks every other project's versioned plugin alias. The Kotlin/JS types the script needs come from the settings with
the Kotlin plugin, so the root need not declare it. Yarn resolutions stay in the app.

**Isolated projects and Kotlin/JS.** With `org.gradle.isolated-projects=true`, a build that enables the JS target
(`-Psage.js=true`) fails at configuration with `Project ':x' cannot access 'Project.plugins' functionality on another
project ':'`. The Kotlin Gradle plugin's `NpmResolverPlugin` applies the Node.js root plugin to the root project from
each module that has a JS target, so the access is in Kotlin's plugin, not in SAGE's, and no SAGE plugin can avoid it.
Run JS builds with isolated projects off for that invocation (`-Dorg.gradle.isolated-projects=false`); builds without
`-Psage.js=true` are unaffected and keep it on.

**Concurrent test links (`sage.kmp.js`).** Each module's `compileTestDevelopmentExecutableKotlinJs` (the link
`jsNodeTest` runs) is whole-program IR work in the Kotlin daemon's heap, and a large build can start many at once:
one at a time a link holds a few hundred MB live, but four at once can hold more than 3 GB, enough to exhaust a 4 GB
daemon. `sage.kmp.js` therefore runs at most **2** of these links at a time, however many workers Gradle has. Each
module's test links use one shared build service, `sageJsTestLinkLimit`, whose `maxParallelUsages` is the limit. It
covers only the test compilation's executables, not a module's own `binaries.executable()` or `apps/js`.

- Override it with `-Psage.js.testLinkParallelism=N`. Unset or blank means 2. Anything other than a positive whole
  number fails configuration with a message naming the property. To link one at a time, pass 1. To lift the cap,
  pass a number at least as large as the number of JS modules.
- Gradle scopes build services to a build, so the limit applies to each build of a composite separately. In an app
  that includes SAGE (`includeBuild("sage")`), SAGE's modules and the app's own modules each link up to N at once,
  which can be 2N in total. Pass the property with `-P` on the command line so that it reaches every build in the
  composite. A `gradle.properties` entry reaches only that build's projects.

**Test timeouts (`sage.kmp.js`).** Each module's `jsNodeTest` runs on Node under Mocha with a shared **30 s** timeout
instead of Mocha's 2 s default. A module that needs another limit sets it in its own
`kotlin { js { nodejs { testTask { useMocha { timeout = "5 minutes" } } } } }` block; the module's setting wins.

Web builds are verified by CI's web job; the plugin tests cover the build-info logic and the task wiring.

## What `sage.desktop.app` configures

`sage.desktop.app` is the module of a desktop app. It gives the app its [version](app-versioning.md) with nothing to
declare: it applies `sage.app.versioning`, generates a `DesktopBuildInfo` object, and versions the jpackage tasks. It
applies no Kotlin, Compose or packaging plugin, so the module keeps `sage.jvm`, the Compose plugins and its
`compose.desktop.application {}` block (if it packages at all).

```kotlin
plugins {
    alias(libs.plugins.sage.jvm)
    alias(libs.plugins.sage.desktop.app)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

sageDesktopApp {
    buildInfoPackage.set("com.example.desktop")
    // Optional, as in sageJsApp. Default prefixes: SAGE_DESKTOP_BUILD, sage.desktop.build.
    overrideEnvironmentPrefix.set("MYAPP_DESKTOP_BUILD")
    overridePropertyPrefix.set("myapp.desktop.build")
    fallbackBranch.set("desktop")
}

compose.desktop.application {
    mainClass = "com.example.desktop.MainKt"
    nativeDistributions {
        targetFormats(TargetFormat.Deb, TargetFormat.Dmg, TargetFormat.Msi)
        packageName = "myapp"
        // No packageVersion and no includeAllModules: sage.desktop.app sets both.
    }
}
```

**`DesktopBuildInfo`.** `generateDesktopBuildInfo` writes it into the module's main Kotlin source set (`main` under
`org.jetbrains.kotlin.jvm`, `jvmMain` under `org.jetbrains.kotlin.multiplatform`):

```kotlin
package com.example.desktop

internal object DesktopBuildInfo {
    val VERSION_NAME: String = "3.1.0"
    val VERSION_CODE: Int = 310990027
    val BUILD_TIME_MS: Long? = 1700000000000L  // the commit's time; null without git
    val BUILD_BRANCH: String = "main"
    val BUILD_COMMIT: String = "abc1234"
}
```

Read it like any object, e.g. `AppInfo(versionName = DesktopBuildInfo.VERSION_NAME, ...)`; its `isDebug` is
[`isDevelopmentBuild(…)`](../common/appinfo/README.md#using-it) of the same name. The fields and their
resolution are `WebBuildInfo`'s: each value comes from its override (`<prefix>_VERSION`, `_VERSION_CODE`, `_BRANCH`,
`_COMMIT`, `_TIME_MS` in the environment, else the `<prefix>.version`, `.versionCode`, `.branch`, `.commit`, `.timeMs`
Gradle properties), else from the build, else from the fallback. The version is the build mode's with the desktop
platform digit 2: a release's tag, a nightly's date, or the fallback version in a dev build. The values are plain
`val`s, not `const`: a `const` is
inlined into every file that reads it, so each new commit would recompile all of them; a `val` leaves only the
generated file to recompile. Unlike `WebBuildInfo`, the identity is still in the compiled source, so the JVM compile
and the jar change with each commit; that recompile is one small file, not a bundle.

**The package version.** When `org.jetbrains.compose` is applied, every jpackage task (the one behind `createDistributable`,
`package<Format>`, and the release ones) gets `packageVersion`, and on macOS `packageBuildVersion`, from
`sageAppVersion.desktop`'s `packageVersion`: a release's `X.Y.Z`, a nightly's `YY.M.D` (`26.1.5`), or `1.0.0` in a
dev build. The DSL's `nativeDistributions.packageVersion` is a plain String, which would run git while a release
configures, so the plugin sets the tasks' own properties instead, after Compose has configured them, and git runs
only when a packaging task needs the value.

**A nightly's package name.** A nightly is a separate app, so it needs its own `packageName`, which
`sage.desktop.app` doesn't own. Read `sageAppVersion.nightly` (`Provider<Boolean>`, true when the build has a nightly
date) in the app's block:

```kotlin
nativeDistributions {
    packageName = if (sageAppVersion.nightly.get()) "myapp-nightly" else "myapp"
}
```

Reading it while configuring is safe: it reads only the switch, never git, and the configuration cache tracks the
switch.

A version the app sets itself wins, format by format, in Compose's own order: the format's
(`linux.debPackageVersion`, `macOS.dmgPackageVersion`, …), else its OS's (`linux.packageVersion`, …), else
`nativeDistributions.packageVersion`. A macOS build version (`macOS.packageBuildVersion`,
`macOS.dmgPackageBuildVersion`, …) likewise wins for the build version only. `project.version` does not count.

<a id="desktop-runtime"></a>
**The bundled runtime's modules.** The runtime image (`createRuntimeImage`, which `createDistributable` and the macOS
and Windows installers bundle) holds every module the building JDK lists with `java --list-modules`, except `jdk.jlink`,
`jdk.jpackage` and the incubator modules (`jdk.incubator.*`). An app declares nothing: a module that only reflection or
a service loader needs can't be missing from the packaged app. The two tools are left out because a JDK built without a `jmods`
folder, such as Temurin 25, links from its own runtime image and refuses to put `jdk.jlink` in another; the rule is the
same on a JDK that has `jmods`, so the image doesn't depend on which one built it.

- `includeAllModules = true` means the same as the default. Compose alone would pass jlink the whole listing, which
  fails on a JDK without `jmods`, so drop the line.
- To choose the modules, list them in Compose's own block. As in Compose, `modules("java.sql")` adds to its four
  (`java.base`, `java.desktop`, `java.logging`, `jdk.crypto.ec`) and `modules = arrayListOf(...)` replaces them. The image
  then gets exactly that list and what it requires. A list equal to Compose's four counts as no choice.

**Native access.** Skiko loads its library with `System.load`, which Java 24 and newer warn about, so the plugin adds
`--enable-native-access=ALL-UNNAMED` to the application's `jvmArgs` unless the app already has it. `run`, the packaged
launchers and the Linux script below all take it from there.

**The runtime's fonts.** Compose leaves the fonts of a JDK that brings its own, such as the JetBrains Runtime, out of the
runtime image. Compose draws text with Skia and PDFBox with the system's fonts or its own, so neither misses them. An app
that draws text with AWT or Swing on such a JDK can keep them with `nativeDistributions { stripJreFonts = false }`.

<a id="desktop-splash"></a>
**The splash.** Java can show an image from process start, before it has loaded the app. Put a PNG at
`src/main/splash/splash.png` and `run`, `runRelease` and every package show it; without that file there is no splash and
the build is unchanged. To use another file, or one that a task draws:

```kotlin
sageDesktopApp { splashImage = layout.projectDirectory.file("art/start.png") }
```

Then call [`CloseSplash()`](../common/ui/desktop-window/README.md#closing-the-splash) inside the app's `Window { }`.

- The packages get the image as `resources/splash.png`, beside what the app puts there with `appResourcesRootDir`, and
  the launchers get `-splash:$APPDIR/resources/splash.png`. An app can't have a `splash.png` of its own among those
  resources: the build fails on the duplicate. It also fails if `splashImage` names a file that doesn't exist.
- The `jvmArgs` of `compose.desktop.application` stay as they are. If they hold a `-splash:` argument, that one is used
  and SAGE adds neither an argument nor the image. A `-splash:` set on the `run` task itself is not seen, and SAGE's
  then wins.
- Java shows the image at its own size in the middle of the screen.

`SageDesktopAppSplashBuildTest` checks this with real runs and app images.

**Debug stripes.** A development build (neither a release nor a nightly) marks the app's splash and window icon with a
band of diagonal black and white stripes along the bottom 14%, drawn over the opaque pixels without AWT's graphics
environment, so the build needs no display. The splash's stamped copy feeds the usual `-splash:` path, and
`processResources` takes stamped copies of the square PNGs under `src/main/resources/icons/` instead of the originals;
an `icons/` image that isn't square stays as it is, and nothing else in the resources changes. The installers' own
`.icns` and `.ico` icons are not marked. A release or nightly has no stamping task and keeps the app's files byte for
byte; an app with its own `-splash:` stays untouched in every mode. `SageDesktopAppSplashBuildTest` checks the stamped
files against the originals.

**Linux system Java packages.** SAGE compiles JVM modules to Java 25 bytecode, so desktop apps need Java 25 or newer
on Linux. On a Linux host, `packageDeb` and `packageRpm` don't bundle a JVM. They package a prepared copy of
`createDistributable`'s app image (`prepareSystemJvmAppImage`): the same files without `lib/runtime`,
`lib/libapplauncher.so` and the jpackage launcher, which is replaced by a POSIX `sh` script. The script runs the app's cfg
Java options, classpath, main class (or main jar) and default arguments, then its own arguments, on the first Java that
is 25 or newer of:

1. `$JAVA_HOME/bin/java`
2. `/usr/bin/java`
3. the first `java` on `PATH`
4. the distribution's installations, `/usr/lib/jvm/*/bin/java`, for a machine whose default Java is older

It reads a Java's version from the `release` file in its home, and runs `java -version` only when that file doesn't say.
If none fits it prints a clear error naming the app and suggesting installing Java 25 or newer or setting `JAVA_HOME`.

The packages depend on the distribution's Java runtime through jpackage's `--linux-package-deps`:

| Package | Default | Why |
|---------|---------|-----|
| deb | `openjdk-25-jre \| java-runtime (>= 25)` | apt installs `openjdk-25-jre` (in Debian 13, and in Ubuntu's updates from 22.04 on) unless something already provides `java-runtime` 25 or newer, as their later `openjdk-<N>-jre` packages do. Their Java 25 no longer provides an unversioned `java25-runtime`. |
| rpm | `(java >= 1:25 or java-25-openjdk)` | Fedora's `java-<N>-openjdk` packages provide `java` with epoch 1. The name covers a distribution that numbers `java` otherwise. |

The packages pass `--linux-shortcut` so jpackage creates the `.desktop` entry,
`xdg-desktop-menu` install/uninstall scriptlets and an `xdg-utils` dependency. jpackage ignores `--icon` when given an app
image, so `prepareLinuxPackageResources` puts the app's icon (from `linux.iconFile`, or Compose's default icon) into a
folder as `<packageName>.png`, and the packages pass that folder as jpackage's `--resource-dir`. An app can't pass a
`--resource-dir` of its own: the package task fails if it does.

Override the package dependencies in `sageDesktopApp` when the app needs different ones, in the package format's own
syntax; a blank value omits the flag:

```kotlin
sageDesktopApp {
    buildInfoPackage.set("com.example.desktop")
    linuxDebDepends.set("openjdk-26-jre | java-runtime (>= 26)")
    linuxRpmRequires.set("java >= 1:26")
}
```

macOS and Windows packages and `createDistributable` itself bundle their runtime; no JVM is
bundled in deb or rpm.

### The commit in Linux packages

On a Linux host, every app image (`createDistributable`, `createReleaseDistributable`), and so every deb and rpm, debug
or release, installs a plain-text `build-info.properties` with the same keys as [Android's asset](#android-build-info):
`branch`, `commit` (the full hash) and, when it is known, `commitTimeMs`. There is nothing to declare. The file is at
`lib/build-info.properties` under the package's folder, which is `/opt/<packageName>` unless the app sets
`linux.installationPath`, and every user can read it:

```sh
cat /opt/myapp/lib/build-info.properties                          # installed
rpm2cpio myapp.rpm | cpio -i --quiet --to-stdout '*/lib/build-info.properties'   # from the rpm file
```

The values come from the same overrides as `DesktopBuildInfo`'s (`<prefix>_BRANCH`, `_COMMIT`, `_TIME_MS`), else from the
app's git checkout. Without either the commit is `unknown`; the app's `fallbackCommit` is for `DesktopBuildInfo` only.
`DesktopBuildInfo.BUILD_COMMIT` stays the short commit: the full one never reaches the Kotlin compile.
`generateDesktopBuildInfoFile` reads git when it runs, so a new commit keeps the configuration cache.
`SageDesktopAppBuildInfoFileBuildTest` checks all this with real images and rpms. macOS and Windows packages don't have
the file.

### Shrunk release packages

Compose has two sets of packaging tasks. The plain ones (`packageRpm`, `createDistributable`, `run`) package the app as
it is. The release ones (`packageReleaseRpm`, `createReleaseDistributable`, `runRelease`) first remove unused code with
ProGuard. `sage.desktop.app` makes the release ones work; the app declares nothing in `build.gradle.kts`. The sample's
rpm goes from 53 MB to 36 MB. ProGuard reads:

- Compose's own rules;
- SAGE's shared rules, about optional classes that libraries mention and the app doesn't have, and the classes that
  Commons Logging, which PDFBox uses, creates by name: its default factory, its adapter for `java.util.logging`, and its
  factory for SLF4J or Log4j's API when the app has that library;
- the rules libraries ship in `META-INF/proguard`, such as Room's and the bundled SQLite's. Compose ignores them;
  `collectLibraryProguardRules` gathers them from the runtime classpath. As in an Android build, a library can't set an
  option for the whole app, such as `-dontshrink`, `-ignorewarnings` or a `-dontwarn` that holds for every class, and it
  can't include another file. Such an option is left out with a warning that names the jar, and so is one that only R8
  knows, which would stop ProGuard. The warning comes when the rules are collected, not in a build where that is up to
  date or comes from the cache; `library-rules.pro` in the module's build folder always says what was left out. A
  library's broad `-keep` does apply, and makes the app larger;
- a rule for every class that a `META-INF/services` file in the app or its libraries names, so that `ServiceLoader` can
  create it. ProGuard doesn't read those files itself. `collectServiceProviderRules` writes the rules to
  `service-provider-rules.pro` in the module's build folder;
- the module's `proguard-rules.pro`, when it exists.

An app's `proguard-rules.pro` holds only what is specific to the app: a class that only reflection or a native library
looks for, a method that is called only by its name or from native code, and `-dontwarn` for an optional class that a
library of its own mentions. A class that `ServiceLoader` creates needs no rule there. An app that turns on Compose's
`obfuscate` must keep the names of its service interfaces, its libraries' included, because ProGuard doesn't rename the
service files with them.

Nothing is renamed, and ProGuard's optimizer is off, so stack traces stay as readable as the plain app's. The optimizer
would save the sample another 2.6 MB, but it inlines code, which puts wrong line numbers in stack traces, and it has
broken libraries' bytecode. To turn it on:

```kotlin
sageDesktopApp { optimizeRelease = true }
```

Compose's `optimize` can't do that: it is true to begin with, so SAGE can't tell an app that sets it from one that
doesn't. Everything else in Compose's block wins over SAGE's defaults. To opt out, turn ProGuard off there; the release
tasks then package the same code as the plain ones:

```kotlin
compose.desktop.application {
    buildTypes.release.proguard { isEnabled = false }
}
```

**A JDK without `jmods`.** ProGuard needs the JDK's classes, and Compose takes them from the JDK's `jmods` folder. Some
JDKs, such as Temurin 25, have none. `exportJdkClassesForProguard` then copies them out of the same JDK's runtime image.
With `jmods` it doesn't run.

**A green build proves little.** ProGuard can't see what is looked up by name, so a missing rule shows only when that
code runs. Check the built app with
[`check-desktop-image.sh`](releasing.md#checking-a-shrunk-desktop-app) before an app switches to the release tasks, and
again when its libraries change.

Nothing here runs git while the build configures, and it all works with the configuration cache;
`SageDesktopAppBuildTest` checks both with real builds.

## What `sage.jvm.app` configures

`sage.jvm.app` versions a JVM service or command-line tool, a program that ships as jars (an `application`
distribution, say) rather than as a packaged desktop app. It applies `sage.app.versioning` and stamps
`Implementation-Version` into the manifest of every jar task of the module, with nothing to declare. It applies no
Kotlin, Compose or `application` plugin, so it goes beside `sage.jvm` (or a Multiplatform module's own plugins):

```kotlin
plugins {
    alias(libs.plugins.sage.jvm)
    alias(libs.plugins.sage.jvm.app)
    application
}
```

Apply it to every module whose jar a running program reads its version from:

```kotlin
val version: String = MyService::class.java.`package`?.implementationVersion ?: "0.0.0-dev"
```

From classes outside a jar (a test, an IDE run) there is no manifest, so keep a fallback; `0.0.0-dev`, the dev
version, keeps the two cases alike.

- **The version.** `sageAppVersion.desktop`'s name: a release's tag, a nightly's date, or `0.0.0-dev` in a dev build
  (see [App versioning](app-versioning.md#jvm-services-and-tools)). The platform digit is the desktop's, 2.
- **Lazily.** The manifest holds the version as a provider, which Gradle reads when it writes the jar, and the jar task
  declares it as an input, so a new version rebuilds the jar. Only a release reads git, only then.
- **`project.version` and file names.** The plugin sets neither. Assigning `project.version` needs the value while
  the build configures, and the configuration cache stores an archive's file name with the task graph, so in a
  release either would read git while configuring, and every new tag would discard the cached configuration. With
  `project.version` unset, jars and distributions are named without a version (`service.jar`). A module that sets
  `project.version` itself still names its archives with it; its manifests still state the app version.
- **`printAppVersion`** prints the desktop version when `--platform` is left out.
- **Group.** It doesn't set `group`. Set it per project from `settings.gradle.kts` with
  `gradle.lifecycle.beforeProject { group = "…" }`, as SAGE's own settings do, rather than from a root
  `subprojects {}` or `allprojects {}` block, which configures every project from the root and so stands in the way
  of configuration on demand and isolated projects. The plugin configures only the module that applies it.

`SageJvmAppBuildTest` builds and installs a plain `java` + `application` module with the configuration cache on: a
release reads the tag only when the jar is written, and a new tag reuses the cached configuration and reaches the
installed jar.

## What `sage.compose.uitest` configures

Apply it next to `sage.kmp`. Specs live in `src/jvmTest/kotlin`, and `androidDeviceTest` compiles the same files,
because the two test trees cannot depend on each other: declare a spec's dependencies in both. They do not inherit
each other's dependencies because apps declare desktop-only libraries in `jvmTest`, such as
`kotlinx-coroutines-swing`, which must not reach the device. A spec that needs the desktop JVM
(`runSkikoComposeUiTest`, Skiko or AWT APIs) lives in `src/jvmTest/desktopOnly`, which the module adds only to
`jvmTest` with `kotlin.srcDir("src/jvmTest/desktopOnly")`; `androidDeviceTest` mirrors only `src/jvmTest/kotlin`.
Besides the Compose test libraries and the device-test component it turns on Android resources (without which the
device tree fails at `copyAndroidDeviceTestComposeResourcesToAndroidAssets` with "Value not set"), and passes two
values to the run-time half, `:testing:uitest-harness`:

- `sage.uitest.artifactDir`, set to `build/uitest-failures` for `jvmTest`;
- `sage.uitest.actionDelayMs`, only when given as `-Psage.uitest.actionDelayMs=1500`, for `jvmTest` as a system
  property and for the device tests as an instrumentation argument;
- `sage.uitest.viewport`, only when given as `-Psage.uitest.viewport=1080x2400@2.625` (`WIDTHxHEIGHT@DENSITY`,
  in pixels and density), for `jvmTest` as a system property (sizing the desktop scene) and for the device tests
  as an instrumentation argument (where the real window is used).

An app that already has its own name for the delay or viewport keeps it working next to SAGE's, which wins:

```kotlin
sageComposeUiTest {
    propertyPrefix("example.uitest") // also reads -Pexample.uitest.actionDelayMs and -Pexample.uitest.viewport
}
```

Spec names cannot hold spaces while `minSdk` is below 30: they compile, but the device-test APK does not build.

## What `sage.screenshot` configures

The namespace (from the module path), Paparazzi, SAGE's `appcomm` and `list` (the project in SAGE's own build, the
`net.sigmabeta.sage:<module>` coordinate in a build that includes SAGE). The module says the rest through
an extension:

```kotlin
plugins { alias(libs.plugins.sage.screenshot) }

sageScreenshot {
    previews(":core:ui:previews")          // implementation: the app's previews module
    resources(":core:strings:real")        // testImplementation of each module's composeResourcesElements
    implementation(projects.features.home) // anything else the tests render
}
```

A resource module exposes `composeResourcesElements`, a jar of its `composeResources`, because Compose
Multiplatform keeps an Android module's resources off the unit-test classpath and Paparazzi would render keys.
