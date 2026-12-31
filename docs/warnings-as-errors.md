# Warnings as errors

One Gradle property makes warnings fail the build, in every module a SAGE convention configures:

```properties
warningsAsErrors=true
```

- Kotlin: `allWarningsAsErrors` on every compilation of `sage.android`, `sage.jvm`, `sage.kmp` (and so
  `sage.android.native`, `sage.compose.*`, `sage.screenshot`, `sage.compose.uitest`, `sage.kmp.js`), `sage.android.app`,
  `sage.compose.android.app`, `sage.android.benchmark` and `sage.js.app`. C/C++ in a `sage.android.native` module
  is not covered: the convention passes none, though a module's own `CMakeLists.txt` may add
  `-Werror` (SAGE's audio output native module does). Whatever a module does not turn into an error
  stays a warning.
- Android lint, in the same Android modules: `warningsAsErrors`, with `abortOnError` always on. Lint reads SAGE's
  configuration (`sage-build-logic/convention/src/main/resources/net/sigmabeta/sage/lint/sage-lint.xml`, written to
  `.gradle/sage/sage-lint.xml` because lint takes a file), which ignores only findings no module can fix:
  - in third-party binaries, each scoped to the artifact: `TrustAllX509TrustManager` in Bouncy Castle's
    `bcpkix-jdk18on` jar (on the lint classpath through Paparazzi) and `ObsoleteLintCustomCheck` for
    androidx.lifecycle's bundled lint checks;
  - `UnusedResources` for exactly `sage_launch_background` and `sage_launch_icon`, which an app declares for
    [SAGE's launch theme](../android/ui/themes/README.md#setting-up-an-app) and only SAGE's themes refer to. An app's
    other unused resources are still reported.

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

## Updating an app

An app moving to this build (with `warningsAsErrors=true` and `org.gradle.warning.mode=fail`) checks these:

- Don't declare the Compose Multiplatform plugin at the app's root, neither as
  `alias(libs.plugins.compose.multiplatform) apply false` nor without a version. Doing so puts the plugin's
  preferred Compose Hot Reload on the root classpath, which shadows the version SAGE pins. The two are the same
  (1.3.0) with Compose 1.13.0, but an older one brings back Gradle deprecations that fail the build under
  `org.gradle.warning.mode=fail`. Apply the plugin only in the modules that use it.
- Remove `compose.desktop.currentOs`, which Compose 1.13 deprecates. `libs.jetbrains.compose.ui` now brings Skia's
  native libraries for every desktop OS, and packaging keeps only those the app needs. The old dependency also
  brought in `foundation`, `material` (Material 2), `ui-util` and the `@Preview` annotation, so declare
  what the module uses of these, such as `libs.jetbrains.compose.foundation`. A shared module with `@Preview`
  functions in its desktop code needs `org.jetbrains.compose.ui:ui-tooling-preview` as `implementation`, not
  `compileOnly`: without it at run time, shrinking the release package fails. A module that applied the Compose
  Multiplatform plugin only for `currentOs` no longer needs it.
- Replace the `Slider`, `RangeSlider` and `BasicTextField` that take a value, which Compose 1.13 deprecates, with
  those that take a state. Material's `TextField` and `OutlinedTextField` with a value are not deprecated, so moving
  those is optional; the text field notes below apply if you do.
  - `Slider(value, onValueChange, valueRange = range)` becomes `Slider(state, onValueChange)`, with
    `val state = remember(range) { SliderState(value, trackRange = range) }`. The slider doesn't follow a value the
    app holds by itself, so also set `state.value = value` in the composable, before the `Slider` call.
    `RangeSlider` takes a `RangeSliderState` in the same way.
  - A text field takes a `TextFieldState`, and a password field becomes `BasicSecureTextField`, `SecureTextField` or
    `OutlinedSecureTextField`. The field owns its text: read `state.text` when submitting, or collect
    `snapshotFlow { state.text }`. To hear of an edit before the keyboard's Done, use an `InputTransformation`.
    Three things change without an error: a secure field gives accessibility services the plain text unless the
    modifier's semantics override `editableText`; Left and Right move the focus out at the ends of the text unless
    the field has `keepLeftAndRightKeys()` from `:common:ui:composables`; and a field that was never focused shows
    the start of a text too long for it, not the end. SAGE's own rows and `SearchField` handle the first two.
- A JVM test that draws, or makes an `ImageBitmap`, without a window or `runComposeUiTest` calls `setUpSkiko()`, from
  `:testing:test-support` (`libs.sage.testing.testSupport`), in its set-up. It calls Compose's
  `registerSkikoComposeImplementation()`, which Compose 1.13 otherwise calls only when it shows something. Tests that
  also compile for Android can use it too: it does nothing there.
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
