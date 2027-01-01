# `:common:appinfo`

> The `AppInfo` value type describing the running build, and its Android reader.

A single data class holding build identity — debug flag, version, build time,
branch — and `readAppInfo`, which builds it for an Android app. A leaf module
with no dependencies at all.

## Contents

| File | What it is |
| --- | --- |
| `AppInfo.kt` | `data class AppInfo(isDebug, versionName, versionCode, buildTimeMs, buildBranch)`. |
| `AppVersionKind.kt` | `enum class AppVersionKind` (`Release`, `Nightly`, `Dev`, `Other`) and `appVersionKind(versionName)`: classifies a build's version as [App versioning](../../docs/app-versioning.md) defines the modes. A release is strict `X.Y.Z`, a nightly is a real `YYMMDD` date in 20YY, a dev build is `0.0.0-dev`, and anything else is `Other`. |
| `DevelopmentBuild.kt` | `isDevelopmentBuild(versionName)`: whether that is the version of a build that is neither a release nor a nightly. |
| `AndroidAppInfo.kt` | Android only: `readAppInfo(context, isDebug)`, the running app's `AppInfo`. The version comes from `PackageManager`; the branch and commit time from the `build-info.properties` asset (its `commit` is for other programs; `AppInfo` leaves it out). |
| `BuildInfoAsset.kt` | *internal*. Parses that asset's text. |

## Why depend on this module

Depend on `:common:appinfo` when a module needs to know *which* build it is
running in — to gate debug-only behaviour (`isDebug`), show a version string, or
report `buildBranch` to analytics — without reaching for Android's
`BuildConfig` (which doesn't exist on JVM/JS and would tie the module to one
platform). The app provides the instance through DI and common code just
consumes the type. An Android app gets it from `readAppInfo`; a desktop or
browser app constructs it from the build info object its convention plugin
generates.

## Using it

```kotlin
class AboutViewModel(appInfo: AppInfo) {
    val versionLabel = "v${appInfo.versionName} (${appInfo.versionCode})"
    val showDebugMenu = appInfo.isDebug
}
```

On Android, `sage.android.app` packages the asset, so provide the reader's result
(see [Android build info](../../docs/convention-plugins.md#android-build-info)):

```kotlin
@Provides
@SingleIn(AppScope::class)
fun provideAppInfo(context: Context): AppInfo = readAppInfo(context, isDebug = BuildConfig.DEBUG)
```

A missing or malformed asset or value reads as branch `unknown` or a null
`buildTimeMs`, so an app that turns the asset off still gets its version.

A desktop or browser app has no build type to ask, so its version says whether it is a development build:

```kotlin
@Provides
@SingleIn(AppScope::class)
fun provideAppInfo(): AppInfo = AppInfo(
    isDebug = isDevelopmentBuild(DesktopBuildInfo.VERSION_NAME), // WebBuildInfo in the browser
    versionName = DesktopBuildInfo.VERSION_NAME,
    versionCode = DesktopBuildInfo.VERSION_CODE,
    buildTimeMs = DesktopBuildInfo.BUILD_TIME_MS,
    buildBranch = DesktopBuildInfo.BUILD_BRANCH,
)
```

A nightly is not a development build. An app that sets its own `fallbackVersionName` must compare with that name
instead. Telemetry sends `isDebug` as the environment, `debug` or `release`.

Telemetry gates reporting on the version kind, not `isDebug`: `TelemetryReporter` reports only when
`appVersionKind(versionName)` is `Release` or `Nightly` and an endpoint was configured. A dev build, a
malformed version or an app's own fallback name (`Other`) sends nothing.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source sets:** `commonMain` (`AppInfo`, `AppVersionKind`, `appVersionKind`, `isDevelopmentBuild`), `src/main/java` (the asset parser), `androidMain` (`readAppInfo`)
- **Tests:** `BuildInfoAssetTest` pins the asset's parsing, malformed input included, on the JVM and Android host.
  `DevelopmentBuildTest` and `VersionKindTest`, on every target, pin the version names and the malformed ones as the
  build logic's tests do. `readAppInfo` itself needs a device and has no test here.
- **SAGE dependencies:** none (leaf)
