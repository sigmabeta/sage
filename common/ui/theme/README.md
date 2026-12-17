# `:common:ui:theme`

> One multiplatform Material 3 theme wrapper: light/dark schemes, a caller-supplied `Typography`,
> status-icon colours, and fixed-scheme and menu overloads.

`SageTheme` applies `MaterialTheme` for Android, desktop JVM and JS from common UI code. Callers
keep ownership of their colour schemes and typography; this module owns scheme selection, the
`MaterialTheme` call and the status palette, so every app applies the theme the same way.

## Contents

| File | What it is |
| --- | --- |
| `SageTheme.kt` | `SageTheme(lightColors, darkColors, typography, darkTheme, statusColors, content)` (with nullable `darkTheme`; `null` follows the system), the fixed-scheme `SageTheme(colorScheme, typography, statusColors, content)`, and `SageThemeMenu(menuColors, typography, statusColors, content)`. |
| `SageStatusColors.kt` | `SageStatusColors(positive, caution, negative, muted)`, the `LocalSageStatusColors` provider, `ProvideSageStatusColors`, the `sageStatusColors()` accessor and `defaultSageStatusColors(colorScheme)`. |

## Using it

```kotlin
SageTheme(
    lightColors = AppLightColors,
    darkColors = AppDarkColors,
    typography = sageTypography(brand = brandFonts, plain = FontFamily.SansSerif),
    darkTheme = darkTheme, // true = dark, false = light, null = follow the system
) { content() }
```

- The light/dark overload picks a scheme with `darkTheme ?: isSystemInDarkTheme()` and passes the
  chosen scheme and typography straight to `MaterialTheme`.
- Pass `colorScheme` to the fixed-scheme overload when the caller has already resolved the scheme,
  or use `SageThemeMenu(menuColors, typography, content)` for a menu surface that never switches
  schemes.
- The wrapper sets `MaterialTheme`'s colour scheme and typography and provides `SageStatusColors`
  through `LocalSageStatusColors`. Extra composition locals the content needs — a ripple
  configuration, swapped colour roles, or an app-specific local — stay inside the `content` lambda.

## Status colours

`SageStatusColors` holds the four non-text colours SAGE components use to tint status icons.
`SageTheme` computes defaults when `statusColors` is `null`: `negative` is the scheme's `error`,
`muted` is its `outline`, and `positive` and `caution` are accessible green and amber values
chosen for a light or dark surface. An app with its own status palette supplies all four through
`SageTheme(statusColors = ...)` or wraps content in `ProvideSageStatusColors(...)`. Read the active
set with `sageStatusColors()`; outside a `SageTheme` it falls back to the defaults for the active
`MaterialTheme` scheme. Nullable `statusColors` keeps existing callers, which use named arguments
or a trailing lambda, source-compatible.

## Relation to `:common:ui:typography` and `:android:ui:themes`

`:common:ui:typography` builds the `Typography` that `SageTheme` applies; this module re-exports it
(`api`) along with Material 3 and Compose UI, because their types appear in the public API.

`:android:ui:themes` is the Android-only module that also provides `ThemedSystemBars`.
`SageMaterial` and `SageMaterialMenu` delegate to `SageTheme`/`SageThemeMenu` for compatibility with
Android-only callers; new multiplatform code uses this module directly.

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, `sage.compose.kmp`, `sage.compose.uitest` (tests)
- **Targets:** Android, JVM, JS
- **Coordinate:** `net.sigmabeta.sage:theme`
- **Dependencies:** Material 3 and Compose UI (`api`), `:common:ui:typography` (`api`)
- **Tests:** `jvmTest` drives `runComposeUiTest` to pin light/dark/system scheme selection, the
  fixed-scheme and menu overloads, that the caller's `Typography` instance reaches Material
  components, default and custom `SageStatusColors` through every overload, the outside-theme
  accessor fallback, and the defaults' non-text contrast on their scheme surfaces.
