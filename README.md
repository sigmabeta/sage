# SAGE — Sigmabeta App Generalization Engine

Reusable Android infrastructure for sigmabeta apps. Consumed via Gradle composite build — no Maven publication required.

## Requirements

| Tool | Version |
|------|---------|
| JDK | 17 |
| Gradle | 9.9.3 |
| Android Gradle Plugin | 9.5.1 |
| Kotlin | 2.4.21 |
| compileSdk | 37 |
| minSdk | 26 |

## Module Inventory

### `common/` — pure JVM/Kotlin

| Module | Coordinates | Description |
|--------|-------------|-------------|
| `analytics` | `net.sigmabeta.sage:analytics` | Analytics event abstraction |
| `app-dirs` | `net.sigmabeta.sage:app-dirs` | Per-OS data and config directories for plain JVM code |
| `appcomm` | `net.sigmabeta.sage:appcomm` | App-wide communication bus (Moshi + KSP) |
| `appinfo` | `net.sigmabeta.sage:appinfo` | App version / build info |
| `atomic-files` | `net.sigmabeta.sage:atomic-files` | Atomic file writes for plain JVM code |
| `connectivity` | `net.sigmabeta.sage:connectivity` | Network connectivity state |
| `coroutines` | `net.sigmabeta.sage:coroutines` | Dispatcher sets, app-scope factory with a `SupervisorJob` |
| `coroutines-bindings` | `net.sigmabeta.sage:coroutines-bindings` | Opt-in Metro binding containers for dispatchers and the app scope |
| `debug` | `net.sigmabeta.sage:debug` | Debug-only utilities |
| `di` | `net.sigmabeta.sage:di` | DI marker / scope types |
| `events` | `net.sigmabeta.sage:events` | Event dispatcher |
| `freeform` | `net.sigmabeta.sage:freeform` | Freeform / loosely-typed utilities |
| `images` | `net.sigmabeta.sage:images` | Image loading abstractions |
| `images-coil` | `net.sigmabeta.sage:images-coil` | The Coil-aware image module: seeded placeholder-bitmap generator, `generated://` fetcher, Hatchet-backed Coil logger |
| `list` | `net.sigmabeta.sage:list` | List model types and the `ListViewModel` base |
| `logging` | `net.sigmabeta.sage:logging` | `Hatchet` logging abstraction |
| `nav` | `net.sigmabeta.sage:nav` | Navigation destination types |
| `notif` | `net.sigmabeta.sage:notif` | In-app notification manager persisted in `Storage`; title and category types are the app's |
| `pdf` | `net.sigmabeta.sage:pdf` | PDF config model types |
| `perf` | `net.sigmabeta.sage:perf` | Performance monitoring abstraction |
| `search` | `net.sigmabeta.sage:search` | Search query pipeline: debounce, minimum length, superseded-search cancellation, settled-results history gate |
| `server-support` | `net.sigmabeta.sage:server-support` | Ktor server helpers for web apps: environment reader, loopback check, single-page static serving with caller-supplied asset rules, JSON 404 for unknown API paths (plain JVM) |
| `settings/general` | `net.sigmabeta.sage:general` | General settings model |
| `settings/environment` | `net.sigmabeta.sage:environment` | Environment/server settings |
| `storage/common` | `net.sigmabeta.sage:common` | Storage interface; desktop file, browser and DataStore backends |
| `time` | `net.sigmabeta.sage:time` | Injectable clock, duration and timestamp formatting (kotlinx-datetime) |
| `viewmodel-factory` | `net.sigmabeta.sage:viewmodel-factory` | Opt-in Metro binding container for the `MetroViewModelFactory` with plain, assisted and manually-assisted provider maps |
| `web-shell` | `net.sigmabeta.sage:web-shell` | Browser shell helpers, Compose-free: history bridge generic over the app's route (tagged state, ready and external-navigation guards, write-back suppression), Escape-key policy and listener, splash removal; `window.history` adapter in `jsMain` |
| `ui/components` | `net.sigmabeta.sage:components` | Shared UI component model types |
| `ui/component-library` | `net.sigmabeta.sage:component-library` | Drop-in debug component gallery: a pure `ListModel` catalog, a reducer for its live controls, and a style host |
| `ui/composables` | `net.sigmabeta.sage:composables` | Shared Compose UI building blocks: `CollageLayout` and the `ListModel` renderer suite |
| `ui/desktop-window` | `net.sigmabeta.sage:desktop-window` | Compose Desktop window helpers: persisted window size, Back key and mouse-button routing, window focus as a StateFlow and a lifecycle owner, open-URL |
| `ui/icons-api` | `net.sigmabeta.sage:icons-api` | Icon-set API (Compose-free) |
| `ui/icons-real` | `net.sigmabeta.sage:icons-real` | Compose implementation of `icons-api` |
| `ui/keyboard-focus` | `net.sigmabeta.sage:keyboard-focus` | Arrow keys move focus directionally on every Compose target that lacks it (desktop, web) |
| `ui/list-screens` | `net.sigmabeta.sage:list-screens` | Shared Compose list/screen scaffolds |
| `ui/perf-compose` | `net.sigmabeta.sage:perf-compose` | Compose performance instrumentation |
| `ui/search-screen` | `net.sigmabeta.sage:search-screen` | Shared Compose search screen and field: adaptive grid, pill field, theme-aware status-bar scrim |
| `ui/strings` | `net.sigmabeta.sage:strings` | String resource abstractions |
| `ui/typography` | `net.sigmabeta.sage:typography` | Shared Material 3 type scale and builder: caller-supplied brand and plain fonts, a font scale, and an optional base `Typography` |
| `ui/voyager` | `net.sigmabeta.sage:voyager` | The only Voyager-aware module: a per-screen `ViewModelStore` (passthrough on Android) and the screen lifecycle effect |

### `android/` — Android library modules

| Module | Coordinates | Description |
|--------|-------------|-------------|
| `analytics` | `net.sigmabeta.sage.android:analytics` | Firebase/analytics implementation |
| `connectivity` | `net.sigmabeta.sage.android:connectivity` | Android connectivity implementation |
| `coroutines` | `net.sigmabeta.sage.android:coroutines` | Android coroutine dispatcher impl |
| `firebase` | `net.sigmabeta.sage.android:firebase` | Firebase setup |
| `first-content` | `net.sigmabeta.sage.android:first-content` | Once-only `reportFullyDrawn` reporter for a `ComponentActivity`, behind an enabled flag |
| `logging` | `net.sigmabeta.sage.android:logging` | `AndroidHatchet` implementation |
| `resources` | `net.sigmabeta.sage.android:resources` | Android resource utilities |
| `ui/strings` | `net.sigmabeta.sage.android:strings` | Android string-resource implementation |
| `ui/themes` | `net.sigmabeta.sage.android:themes` | `SageMaterial` / `SageMaterialMenu` composables — accepts `lightColors`, `darkColors`, and `typography` from the caller |

### `testing/` — measurement tooling (JVM + Android, device script)

| Module | Coordinates | Description |
|--------|-------------|-------------|
| `perfbench-core` | `net.sigmabeta.sage:perfbench-core` | Performance result schema and report math (KMP). Checks: `./gradlew :testing:perfbench-core:check` |
| `perfbench` | — (no artifact) | `scripts/device-common.sh`, the shared engine behind an app's per-axis `device-<axis>.sh` wrappers: runs one axis on every attached device and keeps each device's result document. Checks: `./gradlew :testing:perfbench:check` |
| `perfbench-device` | `net.sigmabeta.sage:perfbench-device` | On-device library for an app's `com.android.test` benchmark module: wake/lock, settled launches, no-fling gestures with position checks, macrobenchmark measurement, result writing (KMP; pure logic host-tested). Checks: `./gradlew :testing:perfbench-device:check` |
| `screenshot-harness` | `net.sigmabeta.sage:screenshot-harness` | Android test support for Paparazzi screenshot modules: device matrix and width mapping, parameterized `ScreenshotTest` base class, `ListScreenPreview`/`ScreenPreview`, `@DevicePreviews`, classpath Compose resource reader. Leaf screenshot modules only; never a runtime dependency. Checks: `./gradlew :testing:screenshot-harness:check` |
| `test-support` | `net.sigmabeta.sage:test-support` | Fakes of SAGE interfaces for unit tests: string provider, analytics, in-memory `Storage` with failure switches, recording `Hatchet`, single-dispatcher `SageDispatchers`, main-dispatcher setup, `LCE` await helpers (KMP). Add it to test source sets only. Checks: `./gradlew :testing:test-support:check` |
| `uitest-harness` | `net.sigmabeta.sage:uitest-harness` | Run-time half of `sage.compose.uitest`: hosts an app's content on the desktop JVM or a device, writes a screenshot and semantics dump on failure, and has the app-independent verbs (KMP: Android + JVM). Add it to test source sets only. Checks: `./gradlew :testing:uitest-harness:check` |

### `fake/` — test doubles

| Module | Coordinates | Description |
|--------|-------------|-------------|
| `analytics` | `net.sigmabeta.sage.fake:analytics` | No-op analytics (Metro contribution) |
| `perf` | `net.sigmabeta.sage.fake:perf` | No-op performance monitoring |

## Convention Plugins

Defined in `sage-build-logic/`. All plugins auto-apply detekt and configure JVM 17.

| Plugin ID | Use for | Auto-deps |
|-----------|---------|-----------|
| `sage.android` | Android library modules | `kotlin-stdlib`, `logging`, core library desugaring |
| `sage.jvm` | Pure Kotlin/JVM modules | `kotlin-stdlib` |
| `sage.kmp` | Kotlin Multiplatform modules (`commonMain`-hoisted) | `kotlin-stdlib`, JVM + Android targets |
| `sage.compose.android` | Android library modules with Compose | same as `sage.android` + Compose compiler |
| `sage.android.app` | Android application modules | none |
| `sage.compose.android.app` | Android application modules with Compose | `sage.android.app` + Compose compiler plugin |
| `sage.android.benchmark` | Macrobenchmark (`com.android.test`) modules | none |
| `sage.compose.kmp` | Multiplatform Compose modules | same as `sage.kmp` + Compose Multiplatform |
| `sage.di` | Modules wiring Metro / DI graphs | Metro + KSP setup |
| `sage.compose.uitest` | Modules whose `src/jvmTest` specs drive Compose UI on the desktop JVM and on a device | Compose test libraries in both test trees, the device-test component, Android resources on, artifact directory and action delay |
| `sage.compose.resources` | Modules holding Compose Multiplatform resources (strings, fonts) | Compose Multiplatform plugin, public `Res` class, Android resources on, `composeResourcesElements` jar |
| `sage.settings` | An app's `settings.gradle.kts` (a settings plugin; see [its README](sage-build-logic/sage-settings/README.md)) | repositories, the `libs` catalog, project accessors, the SDK path for SAGE; the remote cache when `GRADLE_CACHE_URL` or `sage.buildCache.url` names one; opt-in CI Build Scans |
| `sage.app.versioning` | App modules that read the standard version or call the versioning helpers | `sageAppVersion` extension; `printAppVersion`; the helpers on the build script's classpath |
| `sage.desktop.app` | The desktop (JVM) app module | `sage.app.versioning`, `generateDesktopBuildInfo` into the main source set, the jpackage tasks' `packageVersion` |
| `sage.screenshot` | Leaf Paparazzi screenshot modules | `sage.android` + `sage.compose.android`, Paparazzi, `appcomm`, `list` |
| `sage.js.app` | The browser app module (Kotlin/JS executable) | Multiplatform plugin, browser target, ktlint + detekt over `jsMain`, `generateWebBuildInfo` (`WebBuildInfo` + `build-info.js`), `checkWebIndexHtml`, bundle variants |
| `sage.js.emscripten` | A browser app that ships native C/C++ modules as WebAssembly | `checkEmsdk`, `configure<Dir>Wasm`/`build<Dir>Wasm` per module (Emscripten, cacheable build), `copyEmulatorWasm` into the app's resources, wired to webpack |
| `sage.server.web` | A server that hosts the browser app's bundle | Copies the bundle into static resources; `installDist`/`distZip`/`distTar` ship the production one |

### What `sage.android` configures

- `com.android.library` + `org.jetbrains.kotlin.android` + `dev.detekt` (detekt 2)
- compileSdk 37, build tools 36.0.0, NDK 29.0.14206865, minSdk 26 (see [Android SDK packages](#android-sdk-packages))
- JVM 17 source/target compatibility
- Core library desugaring enabled
- `detekt-config.yml` from repo root

### Detekt rules

Every base plugin (`sage.android`, `sage.jvm`, `sage.kmp`) reads the app's `detekt-config.yml` from the root
directory. A build that sets nothing keeps exactly that: the file alone, with detekt's built-in defaults off, so
bumping SAGE changes no findings. A file that lists only a few rules therefore runs only those.

SAGE also ships a rule set (`sage-build-logic/convention/src/main/resources/net/sigmabeta/sage/detekt/sage-detekt-config.yml`,
the one that includes the `ForbiddenImport` list of platform APIs newer than minSdk 26, such as `java.util.HexFormat`).
A build opts in with one line in its root `gradle.properties`:

```properties
sage.detekt.sharedRules=true
```

Then each module's detekt runs on detekt's defaults, with SAGE's rule set over them and the app's own
`detekt-config.yml` last, so the app's file overrides both property by property and only needs the rules it
changes. Opt in together with `sage.analyseAllSources=true`, which makes detekt and ktlint read every Kotlin source
set under `src` (a multiplatform module's `commonMain` is otherwise skipped, and detekt reports `NO-SOURCE`).

- The first run reports findings. Record them rather than fixing them in the same change: `./gradlew detektBaseline
  -Psage.detekt.sharedRules=true` writes each module's `detekt-baseline.xml`, and later runs fail only on new findings.
- To switch the platform-API guard off, set it inactive in the app's file:

  ```yaml
  style:
    ForbiddenImport:
      active: false
  ```

- The app's file only needs the rules it changes, but an app that already has a full copy can keep it: its values
  still win.
- Opting in makes the plugin register a `sageDetektConfig` task in each module, which writes the shared rules to
  `build/sage/detekt-config.yml` for detekt to read.

SAGE's own build opts in; its `detekt-config.yml` holds only what it sets differently from the shared rules.

#### Moving an app to detekt 2

SAGE runs detekt 2 (`dev.detekt`, version from the catalog). The conventions keep the same tasks, sources,
layered config, baseline file and properties, so an app changes only its own files. Detekt's
[2.0 migration guide](https://detekt.dev/docs/introduction/migration) has the full lists.

- **`detekt-config.yml`**: detekt 2 rejects the renamed and removed rules and keys below as invalid config, which
  stops the run; detekt 1 accepted many of them with only a deprecation warning.
  - Remove the `build` block (`maxIssues` is gone: any finding at the default `Error` severity fails the
    build), plus `output-reports` and `processors` (`DetektProgressListener` is no longer a processor).
    `config: excludes` becomes a YAML list.
  - Move standard-library rules from `style`, `performance`, `potential-bugs` and `complexity` into a new
    `standard-library:` block, for example `UnnecessaryApply`, `UseCheckOrError`, `UselessCallOnNotNull`,
    `ArrayPrimitive`, `ForEachOnRange` and `IteratorNotThrowingNoSuchElementException`.
  - Rename rules: `UnusedImports` → `UnusedImport`, `UnusedPrivateMember` → `UnusedPrivateFunction`,
    `UnnecessaryAbstractClass` → `AbstractClassCanBeConcreteClass` + `AbstractClassCanBeInterface`,
    `MayBeConst` → `MayBeConstant`, `EmptyKtFile` → `EmptyKotlinFile`, `CommentOverPrivate*` →
    `DocumentationOverPrivate*`, `FunctionMin/MaxLength` → `FunctionNameMin/MaxLength`,
    `RedundantVisibilityModifierRule` → `RedundantVisibilityModifier`, `SpacingBetweenPackageAndImports` →
    `SpacingAfterPackageAndImports`, `UntilInsteadOfRangeTo` → `RangeUntilInsteadOfRangeTo`. Delete
    `PreferToOverPairSyntax` and `UnnecessaryAnnotationUseSiteTarget`.
  - Rename keys: `threshold`-style keys become `allowed…` (`LongMethod: allowedLines`, `ComplexCondition:
    allowedConditions`, `NestedBlockDepth: allowedDepth`, …) and report only *above* the value, so use the old
    threshold minus one to keep the same findings. `ForbiddenImport: imports` becomes `forbiddenImports`
    (globs over the whole name; `forbiddenPatterns` is gone). Drop `ignoreOverridden` from the naming rules
    other than `MemberNameEqualsClassName` (detekt 1 ignored it).
  - `ForbiddenPublicDataClass`, `LibraryCodeMustSpecifyReturnType` and `LibraryEntitiesShouldNotBePublic` live
    in the separate `libraries` rule set plugin; remove them from `style` (detekt 1 ignored them there too).
  - Detekt 2 turns on some rules by default (`StringShouldBeRawString`, `UnnecessaryBracesAroundTrailingLambda`,
    `RedundantConstructorKeyword`, `ExplicitCollectionElementAccessMethod`, `UseEmptyCounterpart`, …). With
    `sage.detekt.sharedRules=true` they apply unless the shared rules or the app's file switch them off.
- **Baselines**: regenerate every `detekt-baseline.xml` with `./gradlew detektBaseline`. Detekt 2 separates an
  ID's rule, file and signature with `:` instead of `$`, so a 1.x baseline silently matches nothing and every
  old finding fails the build again.
- **Rules that now need type resolution**: the plain `detekt` task runs without a classpath, and in detekt 2
  that skips more rules than before, among them `UnusedParameter`, `UnusedPrivateProperty`,
  `UnusedPrivateFunction`, `UnusedVariable`, `SpreadOperator`, `ImplicitDefaultLocale` and
  `MemberNameEqualsClassName`. They run in the per-compilation tasks (`detektMainJvm`, `detektMain`, …).
- **A module that applies detekt itself** (rather than through a SAGE plugin): plugin id
  `io.gitlab.arturbosch.detekt` → `dev.detekt`; imports `io.gitlab.arturbosch.detekt.*` →
  `dev.detekt.gradle.*`; extension values are lazy properties (`baseline.set(file(...))`); reports `xml` →
  `checkstyle` and `md` → `markdown`; the task's `classpath` → `libraries`; `detekt-formatting` →
  `dev.detekt:detekt-rules-ktlint-wrapper` with the `formatting:` block renamed `ktlint:`. Multiplatform task
  names changed too: `detektJvmMain` → `detektMainJvm`, `detektMetadataCommonMain` → `detektCommonMainSourceSet`.

### What the app and benchmark plugins configure

`sage.android.app`, `sage.compose.android.app` and `sage.android.benchmark` set what an application and its
macrobenchmark module repeat. They set it when applied, so the module's own `android {}` block overrides any of it.

| Plugin | Sets |
|--------|------|
| `sage.android.app` | `com.android.application`; compileSdk 37, minSdk 26, targetSdk 36; [standard versioning](#app-versioning) (`io.github.reactivecircus.app-versioning`); Java and Kotlin JVM 17; detekt and ktlint, with the root `detekt-config.yml` and the module's `detekt-baseline.xml`; a `<variant>PrintTestApk` task per variant with `androidTest` sources |
| `sage.compose.android.app` | `sage.android.app`, the Compose compiler plugin and `buildFeatures.compose` |
| `sage.android.benchmark` | `com.android.test`; the same SDK levels, JVM 17, detekt and ktlint; `AndroidJUnitRunner` with `androidx.benchmark.suppressErrors=EMULATOR`; a self-instrumenting test APK; a `benchmark` build type that is not debuggable, debug-signed and falls back to `release` |

Unlike the library plugins they leave the NDK version and the test fork count to the module, and
`sage.compose.android.app` adds no dependencies and no stability configuration. Like them, they apply the
[`warningsAsErrors`](#warnings-as-errors) switch and SAGE's lint configuration. The module keeps its `namespace`,
application id, signing, build config fields, proguard files, `targetProjectPath` (benchmark), and the
app's own `benchmark` build type (which inherits the release type's settings, so it is declared after them).

### Warnings as errors

One Gradle property makes warnings fail the build, in every module a SAGE convention configures:

```properties
warningsAsErrors=true
```

- Kotlin: `allWarningsAsErrors` on every compilation of `sage.android`, `sage.jvm`, `sage.kmp` (and so
  `sage.compose.*`, `sage.screenshot`, `sage.compose.uitest`, `sage.kmp.js`), `sage.android.app`,
  `sage.compose.android.app`, `sage.android.benchmark` and `sage.js.app`.
- Android lint, in the same Android modules: `warningsAsErrors`, with `abortOnError` always on. Lint reads SAGE's
  configuration (`sage-build-logic/convention/src/main/resources/net/sigmabeta/sage/lint/sage-lint.xml`, written to
  `.gradle/sage/sage-lint.xml` because lint takes a file), which ignores findings in third-party binaries no module
  can fix, each scoped to the artifact: `TrustAllX509TrustManager` in Bouncy Castle's `bcpkix-jdk18on` jar (on the
  lint classpath through Paparazzi) and `ObsoleteLintCustomCheck` for androidx.lifecycle's bundled lint checks.
  SAGE writes the file without making it an input of the configuration cache, so the build after a cold one reuses
  the cache, and a reused build writes the file again if it has been deleted.

A module adds its own lint ignores in a `lint.xml` in its directory, as in any Android module. Lint reads that file
first and SAGE's as the fallback, so both sets of ignores apply, even for the same issue id:

```xml
<!-- app/lint.xml -->
<lint>
    <issue id="IconMissingDensityFolder" severity="ignore" />
    <issue id="DefaultLocale">
        <ignore path="src/main/kotlin/com/example/Format.kt" />
    </issue>
</lint>
```

Don't point `lint { lintConfig = ... }` at the module's file: that replaces SAGE's configuration, and its ignores
stop applying.

SAGE's own build sets it in `gradle.properties`. An app that includes SAGE reads its own `gradle.properties`, so it
sets the property there; without it, warnings stay warnings. Everything is set when the plugin is applied, so a
module can still turn either half off in its own script. `sage-build-logic` itself always compiles with warnings
as errors.

The conventions add no compiler opt-ins. Code that uses an experimental API such as
`kotlinx.coroutines.ExperimentalCoroutinesApi` opts in where it uses it, with `@OptIn` on the narrowest declaration.

#### Updating an app

An app moving to this build (with `warningsAsErrors=true` and `org.gradle.warning.mode=fail`) checks these:

- Don't declare the Compose Multiplatform plugin at the app's root, neither as
  `alias(libs.plugins.compose.multiplatform) apply false` nor without a version. Doing so puts the plugin's
  preferred Compose Hot Reload (1.2.0) on the root classpath, which shadows SAGE's 1.3.0 pin and brings back
  Gradle deprecations that fail the build under `org.gradle.warning.mode=fail`. Apply the plugin only in the
  modules that use it.
- Remove `kotlin.mpp.applyDefaultHierarchyTemplate=false`. The SAGE KMP conventions apply a hierarchy template
  explicitly, and KGP reads the property only in a module where no template was applied, so it has no effect
  there. Keep it only if the app has KMP modules of its own that don't use a SAGE convention and wire their
  source sets with `dependsOn` by hand.
- SAGE no longer sets `android.disallowKotlinSourceSets=false`. An app that uses KSP tests whether it still
  needs the property, and removes it if not.
- `SwipeToRemoveBox` now calls `onRemove` after the row's settle animation, not when the swipe is released. An
  app's UI tests advance the clock or wait for idle before asserting on the removal.
- Keep the app's own lint ignores in the module's `lint.xml` (see [Warnings as errors](#warnings-as-errors)). If the
  app set `lint { lintConfig = file("lint.xml") }` and copied SAGE's ignores into that file, remove the
  `lintConfig` line and the copied ignores. Remove an ignore for `res/layout/fragment_.xml` too: SAGE no longer
  ships that layout.
- The build after a cold one reuses the configuration cache. A check that ran an extra build to warm the cache
  before asserting reuse can drop it.

### What `sage.compose.resources` configures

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

### What `sage.js.app` and `sage.server.web` configure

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
    // Optional. What the build info says without a tag or an override: 0.0.0, 0, "unknown", "unknown".
    fallbackVersionCode.set(1)
    fallbackBranch.set("web")
}
```

Each value of `WebBuildInfo` comes from its override, else from git, else from the fallback. From git, the version
name and code are the [standard app version](#app-versioning) with the web platform digit; the branch, short hash and
commit time are read directly. Without a tag or a version override the build warns that it falls back.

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
  `globalThis.sageBuildInfo = Object.freeze({"versionName": "3.1.0.4", "versionCode": 310330427, ...});`. It is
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

**Why.** A Kotlin/JS app's compile and webpack tasks are slow and, with the identity in their inputs, every commit,
branch or build time would make them miss the build cache. `build-info.js` is not a `jsMain` resource on purpose:
Kotlin/JS copies resources into the directory webpack bundles from (`jsProductionExecutableCompileSync`), so a resource
would be an input of `jsBrowserProductionWebpack`. It joins only the distribution `Sync`, which runs after webpack.
With the same sources, `compileKotlinJs`, `compileProductionExecutableKotlinJs` and `jsBrowserProductionWebpack` take
identical inputs whatever the commit. `sage.server.web` serves the file like the rest of the bundle; the `server-support`
static routes send no caching headers, so browsers fetch it again rather than keep a stale identity.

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
    bundleTaskNameParts.add("verifyWebBundle") // optional: more requested tasks that build the bundle
    // One `directory|output|display name` line per module (`#` comments allowed), so a script can read the same list,
    // or `module("gme", "app_gme", "libgme")` per module.
    modulesFrom(layout.projectDirectory.file("wasm-modules.txt"))
}
```

Per module it registers `configure<Dir>Wasm` (`emcmake cmake` into `build/wasm/<dir>`) and `build<Dir>Wasm`
(`emmake make`); for the app, `checkEmsdk` and `copyEmulatorWasm`, which copies every pair into
`src/jsMain/resources/wasm` (`resourcesDirectory`) and fails if one is missing. The webpack tasks depend on the copy,
`jsProcessResources` does when a bundle is requested (a requested task name containing `Webpack`, `Distribution` or
a `bundleTaskNameParts` entry), and the executable sync tasks only order after it. The SDK comes from
`-Psage.js.emsdk=/path`, else `$EMSDK`. A missing or unactivated SDK fails `checkEmsdk` and the configure tasks when
they run, never configuration, so `compileKotlinJs` works without it. `sageJsEmscripten.modules` lists the modules
for the app's own checks.

`build<Dir>Wasm` is Gradle's own `Exec`, cacheable, and neither SAGE nor the app may add an action to it (no
`doFirst`/`doLast`). Gradle keys a task's actions and type by the classloader that holds them, so one added from a
build script or a SAGE plugin would change the cache key with every script edit or SAGE bump and rebuild every module;
its key holds only a relative command line, the CMake configure arguments, the module's and shared sources (relative
paths and contents) and the version pin, so every machine shares entries. The configure tasks are not cached; they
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
breaks every other project's versioned plugin alias. Yarn resolutions stay in the app.

**Isolated projects and Kotlin/JS.** With `org.gradle.isolated-projects=true`, a build that enables the JS target
(`-Psage.js=true`) fails at configuration with `Project ':x' cannot access 'Project.plugins' functionality on another
project ':'`. The Kotlin Gradle plugin's `NpmResolverPlugin` applies the Node.js root plugin to the root project from
each module that has a JS target, so the access is in Kotlin's plugin, not in SAGE's, and no SAGE plugin can avoid it.
Run JS builds with isolated projects off for that invocation (`-Dorg.gradle.isolated-projects=false`); builds without
`-Psage.js=true` are unaffected and keep it on.

Web builds are verified by CI's web job; the plugin tests cover the build-info logic and the task wiring.

### What `sage.desktop.app` configures

`sage.desktop.app` is the module of a desktop app. It gives the app its [version](#app-versioning) with nothing to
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
        // No packageVersion: sage.desktop.app sets it.
    }
}
```

**`DesktopBuildInfo`.** `generateDesktopBuildInfo` writes it into the module's main Kotlin source set (`main` under
`org.jetbrains.kotlin.jvm`, `jvmMain` under `org.jetbrains.kotlin.multiplatform`):

```kotlin
package com.example.desktop

internal object DesktopBuildInfo {
    val VERSION_NAME: String = "3.1.0-beta02.4"
    val VERSION_CODE: Int = 310320427
    val BUILD_TIME_MS: Long? = 1700000000000L  // the commit's time; null without git
    val BUILD_BRANCH: String = "main"
    val BUILD_COMMIT: String = "abc1234"
}
```

Read it like any object, e.g. `AppInfo(versionName = DesktopBuildInfo.VERSION_NAME, ...)`. The fields and their
resolution are `WebBuildInfo`'s: each value comes from its override (`<prefix>_VERSION`, `_VERSION_CODE`, `_BRANCH`,
`_COMMIT`, `_TIME_MS` in the environment, else the `<prefix>.version`, `.versionCode`, `.branch`, `.commit`, `.timeMs`
Gradle properties), else from git, else from the fallback. The version from git is the standard one with the desktop
platform digit 2, and the build warns when it falls back. The values are plain `val`s, not `const`: a `const` is
inlined into every file that reads it, so each new commit would recompile all of them; a `val` leaves only the
generated file to recompile. Unlike `WebBuildInfo`, the identity is still in the compiled source, so the JVM compile
and the jar change with each commit; that recompile is one small file, not a bundle.

**The package version.** When `org.jetbrains.compose` is applied, every jpackage task (`createDistributable`,
`package<Format>`, and the release ones) gets `packageVersion`, and on macOS `packageBuildVersion`, from
`sageAppVersion.desktop`'s `packageVersion`: the tag's numeric `MAJOR.MINOR.PATCH`. The DSL's
`nativeDistributions.packageVersion` is a plain String, which would run git while the build configures, so the
plugin sets the tasks' own properties instead, after Compose has configured them, and git runs only when a packaging
task needs the value.

A version the app sets itself wins, format by format, in Compose's own order: the format's
(`linux.debPackageVersion`, `macOS.dmgPackageVersion`, …), else its OS's (`linux.packageVersion`, …), else
`nativeDistributions.packageVersion`. A macOS build version (`macOS.packageBuildVersion`,
`macOS.dmgPackageBuildVersion`, …) likewise wins for the build version only. `project.version` does not count.

Nothing here runs git while the build configures, and it all works with the configuration cache;
`SageDesktopAppBuildTest` checks both with real builds.

### What `sage.compose.uitest` configures

Apply it next to `sage.kmp`. Specs live in `src/jvmTest/kotlin`, and `androidDeviceTest` compiles the same files,
because the two test trees cannot depend on each other: declare a spec's dependencies in both. Besides the Compose
test libraries and the device-test component it turns on Android resources (without which the device tree fails at
`copyAndroidDeviceTestComposeResourcesToAndroidAssets` with "Value not set"), and passes two values to the run-time
half, `:testing:uitest-harness`:

- `sage.uitest.artifactDir`, set to `build/uitest-failures` for `jvmTest`;
- `sage.uitest.actionDelayMs`, only when given as `-Psage.uitest.actionDelayMs=1500`, for `jvmTest` as a system
  property and for the device tests as an instrumentation argument.

An app that already has its own name for the delay keeps it working next to SAGE's, which wins:

```kotlin
sageComposeUiTest {
    propertyPrefix("example.uitest") // also reads -Pexample.uitest.actionDelayMs
}
```

Spec names cannot hold spaces while `minSdk` is below 30: they compile, but the device-test APK does not build.

### What `sage.screenshot` configures

The namespace (from the module path), Paparazzi, SAGE's `appcomm` and `list` (the project in SAGE's own build, the
`net.sigmabeta.sage:<module>` coordinate in a build that includes SAGE), and the Paparazzi report workaround. The
module says the rest through an extension:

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
The plugin turns off the Gradle test HTML and JUnit XML reports, which crash under Gradle 9 (cashapp/paparazzi#2111);
`SageScreenshotModulePlugin.disablePaparazziTestReports` says when to remove that and how to check.

### App versioning

Every SAGE app is versioned the same way on every platform, from its latest git tag, with no per-app setup.

**Tags.** `<major>[.<minor>[.<patch>]][-<label>]`, e.g. `3.1.0`, `3.1`, `3.1.0-beta02`. The label is `alphaNN`,
`betaNN` or `rcNN`; any other label fails an Android release build (desktop and web: see
[Without a tag, or a tag the code can't hold](#without-a-tag-or-a-tag-the-code-cant-hold)). A missing number reads as 0.
On Android so does a tag that is no version at all (`prerelease` reads as the final release 0.0.0).

**Name.** `<tag>.<commits since the tag>`: `3.1.0-beta02.4`.

**Code.** `AppVersioning.standardLayout(platform)` packs the version into decimal digits, least significant first:

| Digits | Component | Values |
|---|---|---|
| 1 | branch | `release` 9, `beta` 8, anything else (tags, pull requests, local builds) 7 |
| 1 | platform | Android 1, desktop 2, web 3 |
| 2 | commits since the latest tag | 0–99 |
| 2 | pre-release | `alpha` 0–29, `beta` 30–69, `rc` 70–98, the final release 99 |
| 1 | patch | 0–9 |
| 1 | minor | 0–9 |
| rest | major | 0–20 (the Play maximum, 2,100,000,000) |

So `3.1.0-beta02` with 4 commits on `beta` is `310320418` on Android. Every alpha ranks below every beta, every beta
below every rc and every rc below the final release of the same version, so the code only goes up.

- **The 100-commit limit.** At most 99 commits may follow a tag: the hundredth would run into the pre-release digits.
  It fails an Android release build; desktop and web builds go on with code 0 and a warning. Tag again before then.
- **Branch.** The first non-blank of `SAGE_BRANCH` and `GITHUB_REF_NAME`. A push needs neither set by hand. Set
  `SAGE_BRANCH` to the branch being released in a workflow triggered by another workflow (`workflow_run`), where
  `GITHUB_REF_NAME` names the default branch.
- **Frozen.** Changing a capacity or band would move published codes. `StandardLayoutTest` pins the codes already
  published with this layout; check with `./gradlew buildLogicCheck`.

#### Android

`sage.android.app` (and so `sage.compose.android.app`) applies `io.github.reactivecircus.app-versioning` and sets:

- release variants: the standard code with platform digit 1 and the standard name (`releaseBuildOnly`);
- other variants: `defaultConfig` `versionCode = 1`, `versionName = "0.1.0"`;
- a release variant with no git tag reachable from HEAD (no tags, or a shallow clone) fails with a message saying so,
  instead of shipping the plugin's silent fallback of code 0. CI checks out with full history and tags.

There is nothing to declare. An app may still apply the plugin itself (by id or `alias(libs.plugins.git.version)`):
Gradle applies a plugin once, so the convention's settings stay. An app's own `appVersioning { }` block runs after the
convention and overrides it property by property: a block that sets only `overrideVersionCode` keeps the standard name.
`./gradlew :apps:android:printAppVersionInfoForRelease` shows the result.

##### Release APKs

A release variant also gets `collect<variant>Apks` (`collectReleaseApks` for the plain `release` variant). It copies
each APK from AGP's APK artifact — one per ABI split, or the universal one — to `build/outputs/release-apks/` as:

- `<prefix>-<versionName>-<abi>.apk`, e.g. `my-app-3.1.0-beta02.4-arm64-v8a.apk`;
- `<prefix>-<versionName>-universal.apk` when the APK has no ABI split;
- `<prefix>-<versionName>-mapping.txt.gz`, the R8 mapping, when the release was minified.

`<prefix>` is the Gradle property `sage.releaseApk.prefix`, defaulting to the root project's name exactly as
written. Most apps set the property because the root name is capitalised or differs from the published name:
`sage.releaseApk.prefix=my-app` in `gradle.properties`. The version name is the one the app-versioning plugin
generated, so the task reads no git and works with the configuration cache. A flavoured release variant writes to
`build/outputs/release-apks/<variant>/`.

Upload the directory as the release assets, with no renaming step:

```yaml
- run: ./gradlew :apps:android:collectReleaseApks
- uses: actions/upload-artifact@v4
  with:
    name: release-apks
    path: apps/android/build/outputs/release-apks/
```

**Linked worktrees.** The plugin runs `git describe` in the root project directory, which works in any checkout,
but it also watches `<root>/.git/refs` and `<root>/.git/HEAD` and fails ("is not a git root directory") when they
don't exist, as in a `git worktree add` checkout, whose `.git` is a file. There the convention points the plugin's
task at the shared `refs` (branches and tags) and the worktree's own `HEAD`, so the plugin runs unchanged: same tag,
code and name as the main checkout, and the task reruns on a new commit (on a branch or detached) or a new tag. Every
plugin feature keeps working there, `printAppVersionInfoFor<Variant>`, customizers, `tagFilter` and
`fetchTagsWhenNoneExistsLocally` included. An app that sets `gitRootDirectory` or `bareGitRepoDirectory` itself keeps
its setting. Without any `.git` (a source archive), a release fails saying the build "has no .git" and must be built
from a git clone or a worktree of one (`SageAndroidAppVersioningWiringTest`).

#### Desktop

`sage.desktop.app` versions the desktop app: `DesktopBuildInfo` holds the name and the code with platform digit 2, and
the jpackage tasks get the package version, with nothing to declare (see
[What `sage.desktop.app` configures](#what-sagedesktopapp-configures)). `packageVersion` drops the pre-release
label, and is at least `1.0.0` because macOS refuses a major of 0.

A module that needs the version elsewhere reads `sageAppVersion.desktop` (`Provider<AppVersion>`: `name`, `code`,
`packageVersion`), which `sage.app.versioning` adds; map it into a task input rather than calling `get()` while the
build configures.

#### Web

`sage.js.app`'s `WebBuildInfo.VERSION_NAME` and `VERSION_CODE` (read at runtime from the generated `build-info.js`)
come from the same provider, with platform digit 3. The
overrides still win: `<prefix>_VERSION` / `<prefix>_VERSION_CODE` environment variables, then the `<prefix>.version` /
`<prefix>.versionCode` properties (see [What `sage.js.app` configures](#what-sagejsapp-and-sageserverweb-configure)),
for builds without `.git`.

#### Printing a version for CI

`sage.app.versioning` (and so `sage.desktop.app`) registers `printAppVersion`, which prints one platform's standard
version as `key=value` lines:

```sh
$ ./gradlew -q :apps:jvm:printAppVersion --platform=web
name=3.1.0-beta02.4
code=310320437
packageVersion=3.1.0
```

`--platform` is `android`, `desktop` or `web`. Name the task by its path, or every module that has it prints. Any
module that applies either plugin works; the desktop app module is the usual one. Running it configures the build
as any task does, but compiles and runs nothing else, and needs no `-Psage.js=true`, so the web version comes without
Kotlin/JS. It reads git when it runs, never while configuring, and works with the configuration cache. Without a tag
it prints the fallback, as the builds do (the warning is hidden by `-q`). Android's line is the standard layout's
reading; an app that customizes `appVersioning {}` has `printAppVersionInfoForRelease` for its own.

A container build without `.git` takes the web version this way, as build arguments that become the overrides
above. In a GitHub Actions step:

```yaml
- id: version
  run: ./gradlew -q :apps:jvm:printAppVersion --platform=web >> "$GITHUB_OUTPUT"
# then, for the image: MYAPP_BUILD_VERSION=${{ steps.version.outputs.name }}
#                      MYAPP_BUILD_VERSION_CODE=${{ steps.version.outputs.code }}
```

#### Without a tag, or a tag the code can't hold

Android release builds fail in each case below, as above. Desktop and web resolve their version on every build, dev
builds included, so they never fail on it; the build logs one warning saying why instead:

| Case | Name | Code | Package version |
|---|---|---|---|
| No tag reachable (no tags, a shallow clone, no `.git`) | `0.0.0` | 0 | `1.0.0` |
| The layout can't pack the tag (100+ commits past it, an unknown label, a minor or patch of 10+) | `<tag>.<commits>` | 0 | the tag's numbers |
| The tag doesn't read as `<major>[.<minor>[.<patch>]][-<label>]` (`v1.2`, `prerelease`) | `<tag>.<commits>` | 0 | `1.0.0` |

On the desktop and the web, a version or version code override replaces the build info's value and silences its
warning.

#### The helpers

The pieces are public in `net.sigmabeta.sage.plugins.versioning` for an app that needs to go its own way (apply
`sage.app.versioning` to see them from a build script): `VersionLayout` with `PrereleaseTier`, `BranchRules`,
`TagParsing` (`Lenient`, or `Strict`, which fails on a tag that isn't `<major>.<minor>.<patch>[-suffix]`) and
`CommitCounting` (`FromLatestTag`, or `FromLineStart`, which counts from the first tag of the release line so a
pre-release tag can't lower the code), and `AppVersioning.versionCode` / `versionName` for an `appVersioning { }`
block. Build a custom layout inside the `overrideVersionCode` lambda: one built at script level makes the lambda capture
the whole script, which the configuration cache can't serialize.

## Coding Standards

App-architecture rules for code built on SAGE — KMP-first app modules, repository-backed list and
grid screens, the `api`/`fake`/`real`/`di` module split, and the sample as the reference — are in
[`CODING_STANDARDS.md`](CODING_STANDARDS.md).

**Presenting screenshots to the user for review:** agents use `scripts/paparazzi-diff.sh`, following
[Presenting screenshots for review](CODING_STANDARDS.md#presenting-screenshots-for-review).

**The gate for SAGE itself:** `scripts/verify.sh` runs everything CI's `verify` job runs — the
configuration check, ktlint and detekt, every module's JVM, Android host and plain JVM unit tests (it
fails if a module with test sources ran none), the compile of every Android library, the build-logic
checks and the shell tests — and ends with `OVERALL: PASS` or `OVERALL: FAIL`. Run it before a change
is called done. In SAGE's own build detekt and ktlint analyse every Kotlin source set under `src`
(commonMain, jvmSharedMain, jsMain, every test set), not only `src/main`; an app that includes SAGE keeps
the narrower default. Existing detekt findings are listed in each module's `detekt-baseline.xml`. Modules are picked up by Gradle task name, so a new module needs no edit to the script.
JavaScript compiles and tests only in CI (the `js` job, `-Psage.js=true`).

**Verifying an app the way CI does:** an app's `verify.sh` sources `scripts/verify-lib.sh` (runner,
output-folder guard, submodule warnings, artifact collection) and keeps only its task table. See
[`scripts/verify-lib.md`](scripts/verify-lib.md); its tests run with
`/bin/bash scripts/tests/verify-lib-test.sh`.

**Parallel worktrees of an app:** `scripts/worktree-add.sh`, `worktree-rm.sh` and
`check-worktree-hygiene.sh` create, safely remove and check linked worktrees that contain the SAGE
submodule, without ever touching the main checkout's submodule configuration. Apps call them through
the shared `scripts/dev/<name>.sh` entry point, with their defaults in `.sage/scripts.conf`; see
[`scripts/README.md`](scripts/README.md) and [`scripts/worktree-scripts.md`](scripts/worktree-scripts.md). Tests:
`/bin/bash scripts/tests/worktree-scripts-test.sh`.

## How to Consume SAGE

**Developer scripts:** every app exposes SAGE's scripts at the same paths (`scripts/dev/<name>.sh`, `scripts/ci/verify.sh`, `scripts/benchmark/device-<axis>.sh`) with its defaults in `.sage/scripts.conf`; see [`scripts/README.md`](scripts/README.md).

### 1. Add SAGE as a submodule

```bash
git submodule add git@github.com:sigmabeta/sage.git sage
```

This pins the consumer repo to a specific SAGE commit. To update SAGE later:

```bash
git -C sage pull
git add sage
git commit -m "Bump SAGE"
```

Anyone cloning the consumer repo needs to initialize the submodule:

```bash
git clone --recurse-submodules <repo-url>
# or, after a plain clone:
git submodule update --init --recursive
```

### 2. Wire into Gradle

In `settings.gradle.kts` (paths are relative to the submodule directory `sage/`), apply the `sage.settings`
plugin. It copies `local.properties` (`sdk.dir`) into `sage/`, declares the repositories, creates the `libs`
catalog from SAGE's `gradle/libs.versions.toml` and turns on typesafe project accessors:

```kotlin
// The settings plugin is its own build, included here so that it resolves before any catalog exists.
pluginManagement {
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

[`sage-build-logic/sage-settings/README.md`](sage-build-logic/sage-settings/README.md) says what each part
does and what an app can still add itself.

In your root `build.gradle.kts`, declare (but don't apply) the plugins needed by `sage.android` so their JARs land on the build-script classpath:

```kotlin
plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kotlin.jvm) apply false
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

### 3. CI setup

After `checkout`, initialize the submodule before running Gradle:

```bash
git submodule sync && git submodule update --init --recursive
```

Or call the shared setup action and static-analysis workflow at a pinned tag, which check out with
submodules and set up Java, the Android SDK and Gradle for you: see [.github/README.md](.github/README.md).
An app with a browser app calls the web workflow there too: it builds the bundle and the server distribution
once and, with a Dockerfile following [the two-target template](.github/templates/Dockerfile.web), smokes the
image from that same distribution instead of rebuilding inside Docker.

#### Android SDK packages

[`gradle/android-sdk.properties`](gradle/android-sdk.properties) lists the `sdkmanager` packages a SAGE app's CI
installs, space-separated: `packages` for every build, `native-packages` (NDK, CMake) for builds with native code. In
an app it is `sage/gradle/android-sdk.properties`.

The conventions read compileSdk, the build tools and the library NDK from one object, `SageAndroidSdk` in
`sage-build-logic`; `AndroidSdkSpecTest` fails `buildLogicCheck` when the file and the object disagree, so bump both
together. The build tools are pinned to AGP's own default (36.0.0 for AGP 9.5.1), so pinning changes nothing but makes
the installed version explicit; raise it with AGP.

## Standalone Build

```bash
./gradlew help
```

## Gradle composite build notes

- `sage-build-logic/` is intentionally **not** named `build-logic/` to avoid a Gradle composite build path collision when both the consumer and SAGE use `build-logic/` as their own build-logic directory.
- Each top-level namespace uses a distinct Maven group so modules sharing the same `project.name` across namespaces (e.g. `:common:perf` and `:fake:perf`) don't cause module-identity collisions during dependency resolution.
- Module coordinates follow Gradle's auto-substitution formula: `group:project.name` (last path segment). The root `build.gradle.kts` assigns groups only to projects with a build file, preventing virtual parent directories (`:common`, `:android:ui`, etc.) from registering conflicting coordinates.
