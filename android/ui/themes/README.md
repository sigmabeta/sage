# `:android:ui:themes`

> The Android launch theme, system-bar and window-background integration, and theme compatibility wrappers.

Android-only platform glue: the launch theme `Theme.Sage.Starting`, `ThemedSystemBars`, and the legacy
`SageMaterial`/`SageMaterialMenu` composables. Together the first two keep every window the brightness of the
app's theme: at launch, after the user changes the app's Theme setting, and when the system switches night mode.
Both theme composables delegate to `:common:ui:theme`'s multiplatform `SageTheme`/`SageThemeMenu`; new
multiplatform UI code should depend on `:common:ui:theme` directly.
This module also re-exports the Compose BOM, Material 3, `material` and the splash-screen artifact
for Android callers.

## Contents

| File | What it is |
| --- | --- |
| `SageMaterial.kt` | `SageMaterial(lightColors, darkColors, typography, forceDark, content)` — delegates to `SageTheme` (picking light/dark from the system setting, or forcing dark when `forceDark` is true). Plus `SageMaterialMenu(menuColors, typography, content)`, delegating to `SageThemeMenu` for fixed-scheme menu surfaces. |
| `ThemedSystemBars.kt` | `ThemedSystemBars(activity)` — edge-to-edge whose system bar icons and window background follow the app's theme choice (`setDarkTheme`) instead of the system's. On API 31+ it also hands the choice to the system for the next launch window. |
| `ThemeChoice.kt` | Internal: what a new theme choice means for the system's night mode, and which choices change nothing. |
| `res/values/themes.xml` | `Theme.Sage.Starting`, the launch window's theme, for the manifest; `Theme.Sage`, the running app's, which `installSplashScreen()` switches to. |
| `res/values{,-night}/colors.xml` | `sage_launch_background`, the background of both. Defaults to Material 3's baseline light and dark `background`; an app overrides it. |
| `res/drawable/sage_launch_icon.xml` | The launch window's icon. Defaults to a neutral ring; an app overrides it. |
| `res/drawable/sage_launch_icon_fitted.xml` | Internal: `sage_launch_icon` inset for API 30 and below, where `core-splashscreen` shows only a circle two thirds as wide as the icon. At 47% of the width the whole launcher icon fits in it. From API 31 the theme takes `sage_launch_icon` itself (`values-v31`). |
| `res/values{,-night,-v27}/system_bars.xml` | Internal: the bars of both themes until `ThemedSystemBars` runs. Dark icons on the light background, light icons on the dark one, on transparent bars. API 26 has no theme attribute for dark navigation bar icons, so there a light window has light icons on a black navigation bar. |
| `consumer-rules.pro` | Keeps `androidx.activity.EdgeToEdge.enable` by name in consumers' R8 builds, for Play Console's static check. |

## Why depend on this module

Depend on `:android:ui:themes` from an Android-only module that needs the launch theme, `ThemedSystemBars` or the
legacy `SageMaterial`/`SageMaterialMenu` API. For a Compose theme in shared code, depend on
`:common:ui:theme` instead.

## Setting up an app

The app supplies its two background colours and its icon; the themes come from here.

1. Name the launch theme in the manifest, and define no launch or window theme of the app's own:

   ```xml
   <application android:theme="@style/Theme.Sage.Starting" ...>
       <activity android:name=".MainActivity" android:configChanges="allKnown" ...>
   ```

2. Declare the light and dark `ColorScheme.background` under SAGE's name, as literal colours:

   ```xml
   <!-- res/values/colors.xml -->
   <color name="sage_launch_background">#FAFBFC</color>
   <!-- res/values-night/colors.xml -->
   <color name="sage_launch_background">#101112</color>
   ```

   Pin them to the theme in a host test, with
   [`assertLaunchBackgroundMatches`](../../../testing/test-support/README.md#launch-background).

3. Point the icon at the app's launcher icon, for example in `res/values/drawables.xml`:

   ```xml
   <item name="sage_launch_icon" type="drawable">@mipmap/ic_launcher</item>
   ```

4. Call `installSplashScreen()` before `super.onCreate`, then use `ThemedSystemBars`:

   ```kotlin
   class MainActivity : ComponentActivity() {
       private val systemBars = ThemedSystemBars(this)

       override fun onCreate(savedInstanceState: Bundle?) {
           installSplashScreen()
           super.onCreate(savedInstanceState)
           systemBars.enable()

           lifecycleScope.launch {
               settings.getThemeMode().collect { systemBars.setDarkTheme(it.darkOverride) }
           }
           setContent { App() }
       }
   }
   ```

Call `enable()` once from `onCreate`, and `setDarkTheme(...)` whenever the app's theme choice changes. Sending null
before the stored setting has loaded is fine: until the app has pinned a theme, null changes nothing.

### The launch window and the app's Theme setting

The system draws the launch window before any of the app's code runs, so it can only use what it already knows:

- **API 31 and up:** `setDarkTheme` hands a changed choice to `UiModeManager.setApplicationNightMode`. The system keeps
  it until the app's data is cleared, so the next launch window matches the app's setting. The app's configuration
  follows the choice too, so `isSystemInDarkTheme()` in the app then reports the pinned theme. The system learns a
  choice only from `setDarkTheme`, so the first launch after an app adopts this still follows the system's dark mode.
  For the same reason, a stored setting that goes back to "follow the system" by another route, such as a restored
  backup, leaves the old choice in place until the user changes the setting again.
- **API 30 and below:** there is no such call. The launch window follows the system's dark mode, so an app pinned to the
  other brightness still launches in the wrong one, until `setDarkTheme` corrects the window.

## Configuration changes

`ThemedSystemBars` keeps working when an Activity handles configuration changes in place. It registers one
configuration-changed listener on the Activity, which applies the bars and the window background again for the current
choice: the app theme pinned by `setDarkTheme`, or the live night mode. After a return from a pinned theme to the
system's, that is also when the right brightness is first known.

`enableEdgeToEdge` has its own handling: it adds a hidden view to the window's decor, whose `onConfigurationChanged`
applies the styles of the *first* `enableEdgeToEdge` call again. That is why the `SystemBarStyle.auto` lambdas
read the current choice instead of capturing it.

## Using the legacy theme wrapper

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

## Module facts

- **Plugin:** `sage.android` + `compose.compiler`
- **Targets:** Android only
- **Source sets:** `src/main/java`, `src/main/res`, `src/test/kotlin`
- **SAGE dependencies:** `:common:ui:theme` (`implementation`); exposes Material 3, the Compose BOM and `core-splashscreen` via `api`; tests use `:testing:test-support`
- **Tests:** which night mode each theme choice hands to the system, and that a first null or a repeat hands over nothing; the default launch background against Material 3's baseline schemes
