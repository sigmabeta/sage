# `:common:ui:typography`

> One shared Material 3 type scale, set in whatever fonts the app brings.

A single builder, `sageTypography(brand, plain, scale = 1f, base = null)`, that returns a
`Typography` with all 15 Material slots. Display, headline and large-title slots use the
`brand` family; the rest use `plain`. Fonts and colours stay in the app: this module holds only
sizes, line heights, tracking and weights, so a change to the scale moves every app that uses it.

## Contents

| File | What it is |
| --- | --- |
| `SageTypography.kt` | `sageTypography(...)` and the scale table behind it. |
| `DefaultTextStyle.kt` | The per-platform starting style (`expect`/`actual`). Android drops the legacy extra font padding; JVM and JS use `TextStyle.Default`. |

## Using it

```kotlin
MaterialTheme(
    colorScheme = colors,
    typography = sageTypography(brand = brandFonts, plain = FontFamily.SansSerif, scale = userFontScale),
) { content() }
```

- `scale` multiplies each slot's font size and line height. Tracking, weight and family do not scale.
- `base` replaces the shared scale with your own `Typography`; `brand`, `plain` and `scale` are applied
  to it the same way. `sageTypography(f, f, base = Typography())` is Material's own defaults in one family.
- To keep one slot as your app has it, copy that slot of the result:
  `it.copy(titleLarge = it.titleLarge.copy(lineHeight = 20.sp))`.

## Relation to `:common:ui:theme` and `:android:ui:themes`

`:common:ui:theme` wraps `MaterialTheme` on every platform with the light/dark colour schemes and
the `Typography` built here (`sageTypography`), and re-exports this module. `:android:ui:themes` is
the Android-only compatibility module for `SageMaterial`/`SageMaterialMenu` and `ThemedSystemBars`;
both delegate or take the `Typography` from their caller.

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, `sage.compose.kmp`
- **Targets:** Android, JVM, JS
- **Coordinate:** `net.sigmabeta.sage:typography`
- **Tests:** a table test pins every slot field by field (size, line height, tracking, weight, family,
  line-height style, platform style) at scale 1, plus scales 0.85, 1.15 and 2, and a caller-supplied base.
