# `:android:ui:themes`

> Android-only theme compatibility wrappers and system-bar integration.

Android-only platform glue: the legacy `SageMaterial`/`SageMaterialMenu` composables and
`ThemedSystemBars`. Both theme composables delegate to `:common:ui:theme`'s multiplatform
`SageTheme`/`SageThemeMenu`; new multiplatform UI code should depend on `:common:ui:theme` directly.
This module still re-exports the Compose BOM, Material 3, `material` and the splash-screen artifact
for Android callers.

## Contents

| File | What it is |
| --- | --- |
| `SageMaterial.kt` | `SageMaterial(lightColors, darkColors, typography, forceDark, content)` — delegates to `SageTheme` (picking light/dark from the system setting, or forcing dark when `forceDark` is true). Plus `SageMaterialMenu(menuColors, typography, content)`, delegating to `SageThemeMenu` for fixed-scheme menu surfaces. |
| `ThemedSystemBars.kt` | `ThemedSystemBars(activity)` — edge-to-edge whose system bar icons follow the app's theme choice (`setDarkTheme`) instead of the system's. |
| `consumer-rules.pro` | Keeps `androidx.activity.EdgeToEdge.enable` by name in consumers' R8 builds, for Play Console's static check. |

## Why depend on this module

Depend on `:android:ui:themes` from an Android-only module that needs `ThemedSystemBars` or the
legacy `SageMaterial`/`SageMaterialMenu` API. For a Compose theme in shared code, depend on
`:common:ui:theme` instead.

## Using it

```kotlin
setContent {
    SageMaterial(
        lightColors = AppLightColors,
        darkColors = AppDarkColors,
        typography = AppTypography,
    ) {
        App()
    }
}
```

## Configuration changes

`ThemedSystemBars` keeps working when an Activity handles configuration changes in place.
`enableEdgeToEdge` re-applies edge-to-edge on configuration changes through the Activity's
configuration-changed callback, and its `SystemBarStyle.auto` lambdas run again and read the current
choice: the app theme pinned by `setDarkTheme`, or the live system night mode. Call `enable()` once
from `onCreate`, and `setDarkTheme(...)` whenever the app's theme choice changes.

## Module facts

- **Plugin:** `sage.android` + `compose.compiler`
- **Targets:** Android only
- **Source set:** `src/main/java`
- **SAGE dependencies:** `:common:ui:theme` (`implementation`) — exposes Material 3 / Compose BOM / splash via `api`
