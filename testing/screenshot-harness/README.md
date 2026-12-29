# `:testing:screenshot-harness`

> Android test support for Paparazzi screenshot modules: the device matrix, a parameterized test base class, list-screen previews, and the classpath resource reader previews need.

Coordinates: `net.sigmabeta.sage:screenshot-harness`. Android only.

## Not a runtime dependency

This module carries Paparazzi, JUnit and layoutlib on its API. Only a leaf screenshot module (a
`:screenshot` companion, see `CODING_STANDARDS.md`) may depend on it, and nothing may depend on that
module. An app, a `:real` module or a feature never does. The module does not apply the Paparazzi Gradle
plugin; each screenshot module applies it itself.

## Contents

| File | What it is |
| --- | --- |
| `ScreenshotDevices.kt` | `ScreenshotDevices.matrix`: six devices in light, then dark, as JUnit parameter rows `[DeviceConfig, category, width, height]`; `SUFFIX_TESTNAME` (`{1} {2}x{3}`); `variant(suffix, transform)` for a test class that adds a dimension such as orientation. `DeviceConfig.toWidthClass()` maps a device's width in dp onto `WidthClass.fromDp`. |
| `ScreenshotTest.kt` | `abstract class ScreenshotTest`: `@RunWith(Parameterized)`, the four parameters injected into fields, a `Paparazzi` rule, `widthClass`, the overridable `wrapper` and `snapshot { }`. |
| `ScreenPreviews.kt` | `ListScreenPreview` and `ScreenPreview`, with the app's `PreviewTheme`, `PreviewChrome` and optional `PreviewWrapper`; `TopBarChrome`, `NoChrome` and `NoPreviewWrapper`. |
| `PreviewStrings.kt` | `rememberPreviewStringProvider(probePath, ids, lookup)`: an app's Compose strings under Paparazzi, or each id's name when the strings are not on the classpath. |
| `ScreenshotError.kt` | `screenshotError(message)`: the throwable for an `LCE.Error` fixture, with one fixed stack frame (`ScreenshotFixture.error(Fixture.kt:1)`) so error rows never show the fixture's file and line. |
| `ClasspathResourceReader.kt` | A Compose `ResourceReader` over the JVM classpath, for `LocalResourceReader`. |
| `DevicePreviews.kt` | `@DevicePreviews`: light and dark `@Preview`s for phone, landscape phone, foldable and tablet. |

## Writing a screenshot test

```kotlin
class HomeScreenshots : ScreenshotTest() {
    @Test
    fun home() = snapshot { Home(syntheticWidthClass = widthClass) }
}
```

A test class that needs app state or composition locals around every snapshot overrides `wrapper`:

```kotlin
class HomeScreenshots : ScreenshotTest() {
    override val wrapper: PreviewWrapper = { content -> AppPreviewProvider(content) }
}
```

The wrapper wraps the `snapshot` content outermost, outside any preview theme, and defaults to
`NoPreviewWrapper`, which adds nothing.

Each `@Test` runs once per row of `ScreenshotDevices.matrix`, which is 12 goldens. A class that needs other
devices declares its own `devices()` in a companion object, with the same annotations as `ScreenshotTest`'s:

```kotlin
companion object {
    @JvmStatic
    @Parameterized.Parameters(name = ScreenshotDevices.SUFFIX_TESTNAME)
    fun devices() = ScreenshotDevices.matrix.variant("(Landscape)") { it.copy(orientation = LANDSCAPE) }
}
```

## Golden names are a contract

Paparazzi names a golden `<package>_<Class>_<method>[<label>].png`, each whitespace character in the
method and label replaced by `_`. The label is the parameter name: `SUFFIX_TESTNAME` filled from the row
(`Mid Phone (Dark) 1080x2400`). So these are part of every golden's file name, and changing any of them
renames and re-records it:

- the package and simple name of the test class, and the name of each `@Test` method;
- each category in the matrix, its order of words, and the pixel size of its `DeviceConfig`;
- `SUFFIX_TESTNAME`.

`ScreenshotTestNamesTest` runs the names JUnit gives a subclass through Paparazzi's own file-name function.

## Previews

```kotlin
@Composable
fun ListScreenPreview(state: ListState, darkTheme: Boolean, syntheticWidthClass: WidthClass) =
    ListScreenPreview(
        screenState = state,
        stringProvider = rememberAppStringProvider(),
        syntheticWidthClass = syntheticWidthClass,
        theme = { content -> AppTheme(darkTheme) { ProvideAppText(content) } },
    )
```

- `theme` is the outermost wrapper; the preview provides `LocalInspectionMode` inside it.
- `wrapper` is an optional app-supplied `PreviewWrapper` (default `NoPreviewWrapper`). It runs inside
  `theme` and `LocalInspectionMode` and outside `chrome` and the screen, so it can read the theme and
  provide app state or composition locals to the preview. The default adds nothing, so goldens do not
  change.
- `chrome` stands in for the app's navigation shell and decides the width class the list lays out for. The default,
  `TopBarChrome`, is a Material3 top bar showing the title. An app on `SageTabShell` passes the shell's own chrome,
  `SageTabShellChrome`, instead; see "Previewing the chrome" in `:common:ui:tab-shell`'s README.
- `chromePadding` says whether the chrome's padding goes around the background box (default) or onto the list
  inside a full-size one. `sideMargin` is the list's side margin (default `SCREEN_SIDE_MARGIN`, 16 dp). Both exist so an existing
  golden does not change.
- Zero or one column renders as a list, as `AdaptiveListScreen` does.
- `ScreenPreview` is the same for a screen that draws its own rows; with no `chrome` its box fills the preview.

## Checks

`./gradlew :testing:screenshot-harness:check`. The tests need no device and do not render: they cover the
matrix, the width mapping, the golden names, the string provider, the screenshot error fixture, the
resource reader and where the preview and screenshot wrapper is applied. Rendering is covered by an
app's own goldens.

## Module facts

- **Plugin:** `sage.android` + `sage.compose.android`
- **Targets:** Android only (Paparazzi)
- **Source sets:** `main`, `test`
- **SAGE dependencies:** `:common:list`, `:common:appcomm`, `:common:ui:strings` (all `api`: in public signatures);
  `:common:ui:components`, `:common:ui:composables`, `:common:ui:list-screens`,
  `:common:ui:nav-scaffold` (`implementation`)
- **Other dependencies:** Paparazzi runtime, JUnit 4, Compose resources, Material 3 and the preview annotations
  (all `api`)
