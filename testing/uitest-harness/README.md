# `:testing:uitest-harness`

> Run-time half of `sage.compose.uitest`: one entry point that hosts an app's UI on the desktop JVM or an
> Android device, the verbs that do not depend on the app, and artifacts when a test fails.

The specs of a `sage.compose.uitest` module compile into `jvmTest` and into `androidDeviceTest`, which
cannot depend on each other. This module's main variant exists for both targets, so each tree resolves its
own. **Add it to test source sets only**, in both trees:

```kotlin
kotlin {
    sourceSets {
        named("jvmTest") { dependencies { implementation(libs.sage.testing.uitestHarness) } }
        named("androidDeviceTest") { dependencies { implementation(libs.sage.testing.uitestHarness) } }
    }
}
```

## Using it

Subclass `SageUiTest` once, with the app's content, its test graph's factory and logger, and the app's own
seeding and domain verbs. Everything else is inherited.

```kotlin
@OptIn(ExperimentalTestApi::class)
fun runExampleUiTest(block: ExampleUiTest.() -> Unit) = runSageUiTest(create = ::ExampleUiTest, block = block)

@OptIn(ExperimentalTestApi::class)
class ExampleUiTest internal constructor(compose: ComposeUiTest) : SageUiTest(compose) {
    private val graph = createTestGraph()

    override val hatchet get() = graph.hatchet
    override val viewModelFactory get() = graph.metroViewModelFactory

    @Composable
    override fun Content() = ExampleShell()

    fun seedItem(name: String) = graph.fakeRepository.add(name)
}

class ItemListTest {
    @Test
    fun listsItems() = runExampleUiTest {
        seedItem("First")
        assertSectionHeader("Items")
        clickWideItem("First")
    }
}
```

## Contents

| API | What it is |
| --- | --- |
| `runSageUiTest(config, create, block)` | Hosts the content, runs the block, writes artifacts on failure, then clears the ViewModels. |
| `SageUiTest` | Base of an app's DSL. `Content()`, `hatchet`, optional `viewModelFactory` and `onHosted()` (after the content is idle, before the block). `compose` and `pauseForObservation()` are for the app's own verbs. |
| Verbs that act | `click`, `clickTag`, `clickItem<T>`, `clickCta`/`GridImage`/`ImageCard`/`IconNameCaptionItem`/`NameCaptionValueItem`/`WideItem`, `scrollToTag`, `scrollToItem<T>` |
| Verbs that wait | `waitForContent`, `waitForContentGone` (10 s) |
| Verbs that assert | `assertTitle`, `assertDisplayed`, `assertSectionHeader`, `assertContentDescription`, `assertTextInRow`, `assertTextNotInRow`, `assertItemDisplayed<T>` and its named forms for SAGE's row types |
| `UiTestConfig` | Artifact directory, action delay, and desktop scene size/density (`sceneWidthPx`, `sceneHeightPx`, `density`; all default to unset). `layoutWidthDp`/`layoutWidthClass` report the configured desktop width. `fromPlatform(propertyPrefix)` reads what the Gradle plugin passed. |
| Layout width | `SageUiTest.layoutWidthDp` and `layoutWidthClass` (`WidthClass` from `:common:list`) report the width the spec is laid out at. |

`T` is a `ListModel` type: SAGE's renderer tags each row with its model's class name.

## The host

The content sees a resumed `LocalLifecycleOwner`, a `LocalViewModelStoreOwner`, the app's
`LocalMetroViewModelFactory` (when there is one) and `LocalLogger`. The bare test scene provides none of
them. After the test the content leaves composition, then the ViewModels are cleared and the lifecycle is
destroyed, as when a window closes. A ViewModel that throws while clearing fails a passing test, and is a
suppressed exception of a failing one.

The owner is also `lifecycleOwner`, for a local of the app's own. Content that uses `:common:ui:voyager`'s
`ScreenLifecycleEffect` needs `LocalScreenLifecycleOwner provides lifecycleOwner` around it; this module
does not depend on Voyager.

It uses Compose's first-generation UI test, which does not queue the content's coroutines for the next clock
step, with a dispatcher of this module's that keeps them on the UI thread (below). Moving to the second, which
does, changes when results become visible, so it needs every consumer's specs run against it.

### The order effects run in

The main thread here is the UI thread on the desktop, AWT's event dispatch thread.

On both targets, a coroutine of the content that is resumed on the main thread while no other runs there runs at
once, before the resuming call returns. One resumed by a running coroutine waits until that one suspends or ends,
then runs in the order of resumption. So an effect that sets a flow and does more work finishes that work before
the flow's collector runs, and a launched child starts once its parent suspends. `EffectOrderTest` holds both
targets to this.

A composition and its effects also run on the main thread whatever thread emits their state, as they do in an
app. Compose's own unconfined dispatcher resumes them on the emitting thread. On a device, a composition that needs
the main thread then throws; on the desktop, Compose fails with "Detected multithreaded access to
SnapshotStateObserver" when that happens while the UI thread measures or draws. `UiThreadTestDispatcher` replaces it
on the desktop and `MainThreadTestDispatcher` on a device, where Compose's also runs nested resumes in place. They
post work from another thread to the main thread. For a spec that means:

- The test's own thread is another thread. A spec that emits from it sees the effect's result after a verb or
  `waitForIdle`, not on the next line. To see it on the next line, emit in `runOnUiThread`.
- On the desktop, `waitForIdle` waits for posted work with `mainClock.autoAdvance = false` too, so a spec needs
  nothing more there. As ever with the clock held, it does not recompose; moving the clock does.
- On the desktop, work posted before the test ends runs before it ends, and an exception in it fails the test, at
  the next wait or at the end. A thread that outlives its test, such as one still in uncancellable work that an
  effect gave `Dispatchers.IO`, can post later: that work may run during the next test, and an exception in it
  does not fail the test it came from.
- An effect that loops on `yield()` until a coroutine of the content reacts to another thread's emission never
  sees it: that coroutine's resume waits for the main thread, which the loop never lets go of. Suspend until it
  happens instead, as `first { }` on a flow does.
- An effect that blocks the main thread, with a latch, `join` or `runBlocking`, until a coroutine of the content
  reacts to another thread's emission waits for ever, for the same reason. On the desktop the test then hangs: the
  60 s timeout is only noticed once the main thread is free. A `runBlocking` that itself collects what the other
  thread emits is fine, because it resumes in its own event loop.
- On the desktop, an effect that another thread resumed cannot call `waitForIdle`, or a verb, which waits too: the
  scene is not idle until that effect suspends, so the wait fails after 60 s.

On the desktop, one order is not certain: what a worker resumes while the UI thread is starting a frame can run
nested in that frame, and then what it resumes in turn runs at once, not after it suspends.

Two differences are left on a device, and `MainThreadTestDispatcherTest` pins them:

- `yield()` always suspends, so whatever started the coroutine in place goes on first. On the desktop it goes
  straight on when nothing is waiting.
- Coroutines that waited for the same frame all resume before anything that they resume.

Both dispatchers rely on these parts of kotlinx.coroutines, which an update can change without a deprecation:

- `TestDispatcher`'s constructor, which is internal; the classes suppress the error for calling it.
- `handleCoroutineException`, which is `@InternalCoroutinesApi`.
- `Dispatchers.Unconfined` has one event loop per thread, which every unconfined coroutine there shares.
- `runBlocking {}` empties that loop before it returns. The classes would spin on the main thread otherwise.
- Desktop only: `invokeOnTimeout` and `resumeUndispatched`, which `TestDispatcher` ends a delay with and which
  are `@InternalCoroutinesApi` and `@ExperimentalCoroutinesApi`.

After updating coroutines, run `UiThreadTestDispatcherTest`, `OffThreadResumeTest` and `EffectOrderTest` on the
desktop, and `MainThreadTestDispatcherTest` and `EffectOrderTest` on a device. After updating Compose, run the
desktop ones too: the scene is Compose's `DesktopComposeUiTest`, whose idling resources `waitForIdle` waits for.

## Failure artifacts

On any failure, from the content or the test, `<TestClass>.<method>.png` and
`<TestClass>.<method>-semantics.txt` are written and their paths logged as an error. The method is the one
with the test annotation, so entry points and helpers in between do not matter. On a device, the plugin has
rewritten a backticked name for DEX before API 30, so each space, comma or apostrophe in it is `_`, as it is in
the test report and in `-e class Foo#method`. Each file is best effort and
never hides the real failure. Content that crashed never becomes idle, so the dump waits for idle 2 s at most.

| Target | Where |
| --- | --- |
| Desktop | `sage.uitest.artifactDir`, which the plugin sets to `build/uitest-failures`; else `<java.io.tmpdir>/sage-uitest` |
| Device | AGP's `additionalTestOutputDir`, pulled back to `build/outputs/connected_android_test_additional_output/`; else `uitest-failures` in the app's external files |

## The action delay

`-Psage.uitest.actionDelayMs=1500` pauses for real before each verb that clicks and before a passing test
ends, so a person can watch. `propertyPrefix` in the plugin's `sageComposeUiTest { }` and in
`UiTestConfig.fromPlatform` keeps an app's own property names working; SAGE's win.

## Scene size and density

`-Psage.uitest.viewport=1080x2400@2.625` runs the desktop specs in a scene of that pixel size at
that density (a Pixel 7; subtract system bars from the height to match the activity a device test
gets). The value is `WIDTHxHEIGHT@DENSITY`, with both sizes and the density positive. Blank counts
as unset, and a malformed or non-positive value is ignored. Unset, the desktop keeps Compose's
1024x768 px scene at density 1. A device runs in its real window and ignores the viewport, though the
plugin still passes it through.

With a viewport or without, the desktop's scene is Compose's `DesktopComposeUiTest`, set up as its
first-generation `runComposeUiTest` does (the same 60 s timeout), except for the dispatcher that keeps
its coroutines on the UI thread.

`propertyPrefix` and `UiTestConfig.fromPlatform` also accept `<prefix>.viewport`; SAGE's name wins.
The same property is passed to device tests as an instrumentation argument.

### Layout width class

`SageUiTest.layoutWidthDp` reports the width in dp the spec is laid out at, and
`SageUiTest.layoutWidthClass` maps it with `WidthClass.fromDp`: below 600 dp is `COMPACT`, below
840 dp is `MEDIUM`, and 840 dp or wider is `EXPANDED` (see `:common:list`'s `WidthClass`). On the
desktop it comes from the configured scene (`sceneWidthPx`/`density`, default 1024/1); on a device
it comes from the real window's width divided by its display density. `UiTestConfig.layoutWidthDp`
and `.layoutWidthClass` give the desktop config's value from the config alone.

## Testing configuration changes

On Android, `runComposeUiTest` can wrap content in `DeviceConfigurationOverride` to change
configuration locals in place and assert that the UI recomposes. On the desktop JVM host, Compose
Multiplatform 1.13.0's skiko implementation of `DeviceConfigurationOverride` throws
`UnsupportedOperationException`, so JVM specs override the relevant locals (`LocalWindowInfo`,
`LocalDensity`, etc.) with state-backed values, or vary the scene through the viewport. A spec that
runs on both targets tests recomposition on Android and a state-driven equivalent on the desktop, not
the same override on both.

## Device preparation

Android device runs prepare the phone and the test activity for the whole spec; the desktop path is
unaffected:

- If the device is locked or its screen is off when a spec starts, the run fails at once with a
  clear "device is locked/screen is off" error before the scene is hosted, instead of Compose's
  later "No compose hierarchies found".
- The test activity's window gets `FLAG_KEEP_SCREEN_ON` and is locked to portrait
  (`ActivityInfo.SCREEN_ORIENTATION_PORTRAIT`).
- `system accelerometer_rotation` and `system user_rotation` are set to `0`, once per test process: at its first
  spec, not at each. They stay so between specs, and for any other test that runs after it in that process. A later
  spec only reads them, and sets them again if an earlier one rotated the phone.

The activity's prior orientation and keep-screen-on flag are restored after each spec, passed or failed.

The phone's own rotation settings (or their absence) are restored a second or two after the test process is gone,
however it ended: a normal end, a crash or `am force-stop`. A small shell process on the phone, started through
`UiAutomation` before the first lock, waits for that. The test process cannot do it itself: when instrumentation
ends, Android writes back the rotation it found when `UiAutomation` first connected, over what a test restored, and
when the process dies, Android restores nothing. A consumer declares nothing.

Until they are restored, the phone's settings are also noted in `global sage_uitest_own_rotation`, as
`<auto>,<user>,<process>`. If the shell process dies too (a reboot, or `adbd` restarting), the phone stays locked
and the note stays. The next run with a spec then restores what the note says when it ends, unless the settings were
changed since. To put such a phone right without another run, set both and delete the note. A noted `null` means the
setting was not there: use `settings delete system <setting>` for it, as `put` would store the word `null`.

```sh
adb shell settings get global sage_uitest_own_rotation
adb shell settings put system user_rotation <user>
adb shell settings put system accelerometer_rotation <auto>
adb shell settings delete global sage_uitest_own_rotation
```

This preparation assumes a portrait-natural phone. On a landscape-natural device such as a tablet,
forcing portrait rotation may recreate the test activity, so those devices may need orientation
handling or skipping.

Device runs are a manual gate: there is no connected-device run here. Compile the device test APK
with `./gradlew :testing:uitest-harness:assembleAndroidTest`, and run the `androidDeviceTest` suite
on an unlocked, awake device.

## Module facts

- **Plugin:** `sage.kmp` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android + JVM; no JS
- **Source sets:** `commonMain` (host and verbs), `jvmSharedMain` in `src/main/java` (entry point, artifacts,
  PNG encoder, rotation lock, platform seams), `jvmMain` and `androidMain` (platform seam), `jvmTest` (mirrored to
  `androidDeviceTest`), `src/jvmTest/desktop` (added to `jvmTest` only, not mirrored: ImageIO, system
  properties and the host's shell), `androidDeviceTest` (device-only preparation, width and main-thread tests)
- **Dependencies:** `api` Compose `ui-test`, lifecycle, `metrox-viewmodel`, `:common:list` (for `WidthClass`),
  `:common:logging`, `:common:ui:components`, because an app's subclass names their types; `implementation`
  `:common:ui:perf-compose` (`LocalLogger`), `metrox-viewmodel-compose`, and AndroidX test runner on Android
- **Tests:** that content resumed by another thread runs on the UI thread and is waited for, what the content is
  given and when it is torn down, the artifacts for each kind of failure, the delay, every verb passing and
  failing, the order effects run in, the desktop configuration/scene/layout width, when rotation is
  locked, that the shell restores it in each case, and device preparation and main-thread specs in `src/androidDeviceTest`. The Android seam
  is compiled, and the device tests run only on a device.
