# `:common:ui:theme`

> One multiplatform Material 3 theme wrapper: light/dark schemes, a caller-supplied `Typography`,
> and fixed-scheme and menu overloads.

`SageTheme` applies `MaterialTheme` for Android, desktop JVM and JS from common UI code. Callers
keep ownership of their colour schemes and typography; this module owns only scheme selection and
the `MaterialTheme` call, so every app applies the theme the same way.

## Contents

| File | What it is |
| --- | --- |
| `SageTheme.kt` | `SageTheme(lightColors, darkColors, typography, darkTheme, content)` (with nullable `darkTheme`; `null` follows the system), the fixed-scheme `SageTheme(colorScheme, typography, content)`, and `SageThemeMenu(menuColors, typography, content)`. |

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
- The wrapper sets only `MaterialTheme`'s colour scheme and typography. Extra composition locals
  the content needs — a ripple configuration, swapped colour roles, or an app-specific local — stay
  inside the `content` lambda.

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
  fixed-scheme and menu overloads, and that the caller's `Typography` instance reaches Material
  components.
