# `:testing:perfbench-device`

> The on-device half of perfbench: what an app's `com.android.test` benchmark module needs besides its
> own Scenarios. Wakes and locks the phone, launches and settles a screen, drives no-fling scroll and
> paging gestures with position checks, measures with the macrobenchmark library and writes
> `results-<axis>.json` in the [`:testing:perfbench-core`](../perfbench-core/README.md) schema.

Package `net.sigmabeta.sage.perfbench.device`. Nothing here names an app: the target package, deep-link
scheme, launch extras, Scenario ids, what to scroll and which trace sections to sum are all supplied by
the consumer.

## Consuming it

Only a `com.android.test` benchmark module depends on it, as `implementation`. It is not a dependency of
any app module, so nothing in it (UiAutomator, macrobenchmark, JUnit) reaches an app's runtime classpath.

```kotlin
dependencies {
    implementation(libs.sage.testing.perfbenchDevice)   // composite build: net.sigmabeta.sage:perfbench-device
}
```

The macrobenchmark, UiAutomator, AndroidX test runner and JUnit libraries are exported (`api`), because a
Scenario is written against their types. The module is Kotlin Multiplatform only so its pure logic can
be unit-tested on the JVM without a device; the driver lives in `androidMain`.

## Contents

| Area | Types | Host-tested |
|---|---|---|
| Run options | `BenchArgs`, `selectScenarios`, `ScenarioSelection` | yes |
| App description | `BenchApp` (package, scheme, launch extras, Fixture hash, provenance), `StartPoint`, `launchCommand` | yes |
| Scenarios | `UiSpec`, `StartupSpec`, `Ready`, `Seed` | (data) |
| Driver | `DeviceBench` (`ui(specs)`, `startup(specs)`) | device |
| Gestures | `Gestures`, `ScrollerFinder`, `Stroke`, `outAndBack`, `StrokeDirection`, `ScrollerKind` | strokes and their touch events: yes |
| Reveals | `Gestures.reveal`, `Reveal`, `UndoOutcome`, `placementOf`, `Placement`, `RevealView` | yes |
| Position checks | `Position`, `Label`, `Bounds`, `positionOf`, `positionDiff`, `returnShift`, `RETURN_SHIFT_TOLERANCE_PX`, `checkReturned`, `SettleTracker` | yes |
| Metrics | `RawMetrics`, `uiMeasurement`, `startupMeasurement` (percentiles come from perfbench-core) | yes |
| Startup trace | `startupTraceConfig`, `STARTUP_TRACE_DATA_SOURCES` (the Perfetto config a startup Scenario records with) | yes |
| UI trace | `uiTraceConfig` (the Perfetto config a `ui` Scenario records with) | yes |
| Results | `AxisAccumulator`, `AxisOutcome`, `runScenarios`, `writeResult` | yes |
| Device plumbing | `launchChecked` (a seed's launch: wakes the screen, fails on an `am start` error), `wakeScreen`, `lockPortrait`, `probeEnvironment` (also reads the Android release and `ro.lineage.version` once per run), `artifactFile`, `keepFailureArtifacts`, progress lines | device |

## Instrumentation arguments

| Argument | Meaning |
|---|---|
| `net.sigmabeta.sage.perfbench.iterations` | measured iterations per Scenario, default `5` |
| `net.sigmabeta.sage.perfbench.scenario` | run only this Scenario id |
| `scenario` | legacy alias of the above, so documented commands keep working; the long name wins |

Both are what `testing/perfbench/scripts/device-common.sh` passes. An excluded Scenario is never run, and a
test class that owns none of the named id is skipped by JUnit assumption **before any device work** (no
wake, no rotation lock, no reinstall). An id that no class knows **fails loudly** rather than measuring
nothing: pass every Scenario id of the suite as `allKnownIds` so a class can tell "another class's id"
from a typo.

A launch whose `am start` output contains `Error:` fails the Scenario at once with that output, instead of timing
out at the landing wait.

## All or nothing

`results-<axis>.json` is written only when **every selected Scenario completed**. If any fails (including
one that did not return to its starting position) the Scenarios after it still run, for diagnostics, but
the test then fails and **no result file exists** (a stale one is deleted at the start). A device script
therefore sees that phone as missing and exits 1, instead of keeping a partial document as if it
were a complete measurement. The failed Scenario keeps `failure-<testName>.png` (a
screenshot) and `failure-<testName>.xml` (the window dump) in the additional test output.

## What a consumer supplies

```kotlin
val app = BenchApp(
    targetPackage = "com.example.app.benchmark",     // may carry a build-type suffix
    deepLinkScheme = "example",
    launcherActivity = "com.example.app.MainActivity",
    launchExtras = mapOf("example.benchmark.signIn" to "demo"),   // benchmark-only launch hooks
    fixtureHash = { "3f9c…" },                        // optional; runs with different hashes are refused
    provenance = { buildJsonObject { put("commit", "abc1234") } },
)
```

- **Start points.** `StartPoint.Launcher` opens Home through the launcher intent, started by explicit component
  (`-n <package>/<launcherActivity>`: an implicit launcher start never resolves, because launcher activities do not
  declare the default category), so `BenchApp.launcherActivity` is required for it; `StartPoint.DeepLink(route)`
  opens any other screen with an explicit-package `am start -d <scheme>://<route> -p <package>`, so it resolves
  to the benchmarked build even when other builds register the same scheme.
- **`Ready`**: the signal that the content landed (a selector, an optional "must be gone" selector, a
  scrollable, and an optional `until` condition), waited for before anything is measured.
- **`Seed`**: an unmeasured step that runs **once per Scenario, after the compilation reset**, then waits
  for its own ready signal (a first-run sign-in, a data load).
- **`beforeEach`**: an unmeasured reset hook run before every iteration's launch.
- **Gestures** take a direction, so vertical scrolling and horizontal paging both fit.
- **Fixture hash and provenance** go into the document. Several Scenarios of one class land in one
  `results-<axis>.json`.

### A worked example

```kotlin
object Suite {
    val app = BenchApp(
        targetPackage = "com.example.app.benchmark",
        deepLinkScheme = "example",
        launcherActivity = "com.example.app.MainActivity",
        launchExtras = mapOf("example.benchmark.signIn" to "demo"),
    )

    val seed = Seed(ready = Ready(By.textStartsWith("Recent"), needsScrollable = false)) { scope ->
        // Runs once, after the compilation reset: signs in so PBKDF2 never lands in a measured launch.
        scope.launchChecked(app, StartPoint.Launcher)
    }

    val uiScenarios = listOf(
        UiSpec(
            id = "ui.songs_scroll",
            testName = "songsScroll",
            start = StartPoint.DeepLink("songs"),
            ready = Ready(landing = By.text("Songs"), landingGone = By.text("Browse")),
            traceSections = listOf("SongRow"),
            seed = seed,
            gesture = { cycles -> cycle(ScrollerKind.VERTICAL, cycles, what = "the song list") },
        ),
        UiSpec(
            id = "ui.sheet_paging",
            testName = "sheetPaging",
            start = StartPoint.DeepLink("sheet/42"),
            ready = Ready(landing = By.desc("Back"), needsScrollable = false),
            settleOn = null,                                 // a pager has no vertical scroller to settle on
            scrollerFinder = { device, _ -> device.findObject(By.res("sheet_pager")) },
            gesture = { cycles ->
                cycle(ScrollerKind.HORIZONTAL, cycles, what = "the sheet pager", pages = 3)
            },
        ),
    )

    val startupScenarios = listOf(
        StartupSpec("startup.cold", "coldStartup", StartupKind.COLD, awaitContent = By.textStartsWith("Recent")),
        StartupSpec("startup.warm", "warmStartup", StartupKind.WARM, awaitContent = By.textStartsWith("Recent")),
    )

    val allIds = (uiScenarios.map { it.id } + startupScenarios.map { it.id })
}

@RunWith(AndroidJUnit4::class)
class UiScrollBenchmark {
    private val bench = DeviceBench(Suite.app, this::class.java, Suite.allIds)

    @Test
    fun scrollScenarios() = bench.ui(Suite.uiScenarios)       // writes results-ui.json
}

@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    private val bench = DeviceBench(Suite.app, this::class.java, Suite.allIds)

    @Test
    fun coldAndWarmStartup() = bench.startup(Suite.startupScenarios)   // writes results-startup.json
}
```

`Gestures` also exposes `reveal`, `stroke`, `position`, `settledPosition` and `checkReturned` for a workload `cycle` does not cover (for
example, reveal a nested row, scroll it, then return the outer list). Setup order for a `UiSpec`, every
iteration: wake and lock portrait, home, (first iteration: seed), `beforeEach`, launch, `Ready` wait,
settle wait, `warmUpCycles` unmeasured gesture cycles. The measured block runs the gesture `scrollCycles` times.

## The fixes this library keeps

Each cost a device run to find.

- **Settled start.** A landing signal appears before a screen stops moving (an enter transition, images
  loading, a late hero node). The gesture's position check compares against where the scroller was when the
  warm-up began, so reading it too early failed the warm-up cycle with a node "only now" or an offset a few
  pixels off. `SettleTracker` polls the scroller's position fingerprint every 200 ms, returns once it has not
  changed for 1 s, and gives up at 20 s, writing the last two differing positions into the failure. Each
  change is logged (`[bench] settle …`). Tolerances are unchanged. `Gestures.settledPosition` runs it; `cycle`
  also takes its start through it, since a read straight after a stroke can mix frames (a row's bounds
  already moved, its cards not yet).
- **Whole labels only.** A position counts only labels whose visible bounds lie inside the scroller and are
  whole along the scroll axis: either clear of both its ends, or spanning that full extent (a page in a
  portrait page strip, an item exactly as tall as its list). A label cut off at an end reports the clip, not
  where it is; a node outside the scroller (composed below a list, above a tab bar) reports its unclipped
  bounds, because UiAutomator leaves them as they are when they miss the scroller. An exact-fit label is
  indistinguishable from a larger one clipped at both ends, so the fingerprint is coarser than a
  strict-clearance rule, but never weaker: a real shift leaves the label clipped at one end and drops it.
  A label the system UI covers does not count either: the status and navigation bars are windows of their own, a label under one is not on
  screen to a user, and whether the accessibility tree reports it flips with a sub-pixel shift of the
  content. A Fire tablet read a row's subtitle at 975–991 — one pixel under a navigation bar starting at
  976 — only after a scroll cycle, and failed the return check on a list that had returned. `Gestures`
  therefore reads the system windows' bounds for every position (logged once per cycle or reveal:
  `[bench] position … covered by system UI: [0,976]-[600,1024]`), leaves out a region that holds
  the whole scroller so a shade or a full-screen overlay cannot drop every label, and uses no covered
  regions — logged once — when the window list cannot be read. A check that disagrees is retaken once
  after a settle before it fails. A start with no whole label has nothing to compare: the check logs
  `[bench] position … nothing to compare` and passes.
- **A returned position may sit 1 px off.** The check exists to keep the workload fixed: every pass
  must scroll the same content from the same place. A cycle that ends with **every** label moved by the
  same pixel scrolls the same labels in the same arrangement, so it is the same workload — a fractional
  scroll offset rounded to whole pixels in a layout pass costs exactly that, and failing on it costs a
  whole device run. `returnShift` therefore accepts a uniform shift of at most
  `RETURN_SHIFT_TOLERANCE_PX` (1) px per axis, and `checkReturned` asks it on both sides of the retake,
  so the retake and the failure artifacts follow the same rule; `Gestures.checkReturned` logs a pass
  that took the tolerance (`[bench] position … returned shifted by 0,-1 px after cycle 1 of 3`). A
  different set of labels, a non-uniform offset (one label moved and the others not) or a shift above
  1 px still fails. Duplicates of one text are paired by their offsets, not by their place in the
  sorted position, since a shift can reorder them.
- **Wake.** A sleeping phone shows its lock screen and a deep link launched behind it never lands. Every
  setup and every launch wakes the screen and runs `wm dismiss-keyguard`; a secured lock screen still fails
  the landing wait, with the window dump showing it.
- **Post-reset seed.** The macrobenchmark compilation reset **reinstalls the app** before the first
  iteration, discarding anything stored earlier (a sign-in made before it is lost, and the first measured
  cold launch paid for key derivation: about 5 s against 0.6 s). `Seed` therefore runs in the first
  iteration's setup, after the reset; for a cold startup the process is then killed and the page cache
  dropped so the measured launch still starts cold.
- **Portrait lock.** Auto-rotate off and the natural rotation, held for the test. UiAutomation restores the
  rotation state it saw at connect when it disconnects, so the device script locks the phone from the host
  before the instrumentation starts as well, once a UI test that has just ended has restored its rotation.
- **No-fling strokes.** A stroke drags at a constant speed and holds still before lifting, so nothing flings.
  `device.drag` flings and the next drag catches the list at a random offset (frame counts varied by up to
  45% between nightlies); a fling at the end of a screen times out without moving.
- **No wait for a scroll event.** The drag has the points, timing and hold of `UiObject2.scroll`, but the
  library sends the touch events itself: `scroll` then waits up to 1 s for an accessibility scroll event,
  and on a measured phone none ever arrived, so every stroke cost the full second. That second also let a
  pager snap and an overscroll release finish, so a stroke now waits a fixed 750 ms after the lift instead,
  then for UiAutomator's idle. The slowest device measured sets that time: on a Fire tablet a list drew
  unbroken frames (no 100 ms gap) for up to 631 ms after the lift, and a touch that cut them short would
  change the frame count without failing the return check. Its pager was done within 353 ms, and two phones
  within 363 ms. The library does not poll the screen, which would run on the app's main thread inside the
  measured window. It also reads the service info before every touch event, as UiAutomator
  does: without that call a drag ran 6 to 10% faster, depending on the Scenario, and drew about 3% fewer
  frames. A refused touch event cancels the pointer and fails the Scenario.
- **Return strokes overshoot** (0.6 out, 0.8 back by default) so they stop against the start edge: equal
  strokes are not quite symmetric. Every cycle must end where it started (to within the 1 px shift the
  position check allows) or the Scenario fails.
- **`StrokeDirection` names the content, not the finger.** `DOWN` moves toward the end of a list, so the finger goes up.
- **Shell launch.** `am start -W` instead of `startActivityAndWait` for deep links: the latter polls
  `dumpsys gfxinfo` for a new frame and fails on devices that never report one. Quotes around the URI are
  not stripped by `executeShellCommand`, so the URI is unquoted.
- **Probe-only startup trace.** The library's default Perfetto config also asks for `track_event`, with no
  producer filter, so every process on the phone that embeds the Perfetto SDK takes part in the session.
  One that never acknowledges the start (logcat: `Periodic flush timed out` every 5 s, then
  `PerfettoCapture: EXITCODE=2` 30 s later) leaves a recording that dies around the measured launch:
  `Tracing session … ended` lands before `Stopping perfetto`. The trace is then cut off mid-startup and the
  Scenario fails with `No RT frame slice … ends after reportFullyDrawn`, or with `Unable to read any
  metrics` when the cut comes before the launch. Startup Scenarios therefore record with
  `startupTraceConfig`: ftrace and process stats only, both served by `traced_probes`. Its process scan
  records thread names (`record_thread_names`): a warm launch reuses the running process, whose RenderThread
  predates the trace, and without that name (the default config gets it from `sched_switch`) the metric
  finds no RenderThread frames and every warm iteration comes back empty.
- **UI trace without `track_event`.** A `ui` Scenario records with `uiTraceConfig`: the library's default
  config minus that one data source. An app that serves it and that Android has frozen can't answer, and
  Perfetto before v49 waits for it: every trace start took 30 s where the library passes
  `perfetto --background-wait` (not on API 30–32), and every stop about 7 s, on a phone where
  Maps, Contacts or Play services happened to be frozen.
  The frame and trace-section metrics read the SurfaceFlinger frame timeline and ftrace, so they lose nothing.
  Two options of the library stop working on this axis, both off by default: stack sampling
  (`androidx.benchmark.profiling.mode=StackSampling`) and composition tracing
  (`androidx.benchmark.perfettoSdkTracing.enable`). The config is a copy, since the library has no API that
  gives its default out: **recheck it when androidx.benchmark is updated** (its KDoc says what to compare).
  An app that calls the macrobenchmark library itself for a `ui`-like measurement passes the same config:
  `ExperimentalConfig(perfettoConfig = PerfettoConfig.Text(uiTraceConfig(...)))`, and needs
  `@OptIn(ExperimentalBenchmarkConfigApi::class, ExperimentalPerfettoCaptureApi::class)`.
- **Progress logging.** `begin test=…` / `end test=… ms=…` (from a `finally`) and `section=<id>` pairs under
  tag `SageBench`: `adb logcat -s SageBench`.
- **Measurement output.** Each result is written after its own measurement, because the macrobenchmark
  library wipes the additional-test-output directory the first time it initialises.

## Compose and UiAutomator limits

Three things UiAutomator does to Compose-built screens, with the workaround an app's Scenario code
needs:

- **`UiObject2.scroll`'s return value means nothing on a Compose list.** It reports `false` ("can't
  scroll further") after every stroke, because Compose sends no scroll accessibility events. The
  library's `Gestures.stroke` no longer calls it: it sends the same constant-speed drag itself and
  waits a fixed 750 ms after the lift (see [No wait for a scroll event](#the-fixes-this-library-keeps)).
  To scroll until something shows from your own code, stop when a stroke leaves the visible text
  unchanged and cap the number of strokes.
- **Searching the accessibility tree by text finds nothing in Compose.**
  `findAccessibilityNodeInfosByText` returns nothing for Compose's virtual nodes, and a
  `UiObject2.click()` on a label can land beside the clickable row. Walk the tree from
  `rootInActiveWindow`, climb a bounded number of parents to the first clickable node, and
  `performAction(ACTION_CLICK)`, with a tap as the fallback.
- **An overlay over the bottom of a list still covers it in the tree.** A persistent bar — a mini
  player, say — intercepts any swipe that starts under it, so the gesture drags the bar, not the list.
  Raise the list's bottom gesture margin clear of it (`setGestureMargins`) and tap rows only while they
  are above it.

## A scroll gesture from the primitives

A gesture that is more than one list scrolling is app code, built on `reveal`, `position`, `stroke`,
`cycle` and `checkReturned`:

```kotlin
gesture = { cycles ->
    val row = reveal(ScrollerKind.HORIZONTAL, "Home's image row", percent = 0.6f, returnPercent = 0.8f)
    cycle(ScrollerKind.HORIZONTAL, cycles, "Home's image row", outPercent = 0.7f, returnPercent = 0.9f)
    row.undo()
}
```

`reveal` strokes the outer list toward its end only while the target (a `BySelector`, or a nested
scroller found by the screen's `ScrollerFinder`) is not shown whole, so a screen tall enough to show it
is not scrolled at all. `undo` strokes back once per stroke out and checks the list returned to where
the reveal found it; it does nothing when the reveal did not move, and logs `[bench] reveal … no
scroller to return with` instead of failing when the list stopped being scrollable (a collapsing top
bar can grow the viewport until the content fits, and Compose then drops the list's scroll action).
A fixed `stroke` out and back would fail there with `No vertical scrollable container`.

## Module facts

- **Plugin:** `sage.kmp`; **Targets:** Android + JVM (the JVM target exists to host-test the pure logic).
- **Source sets:** `commonMain` (options, specs, stroke/settle/position/reveal logic, metric extraction),
  `androidMain` (the UiAutomator/macrobenchmark driver), `jvmTest`.
- **Dependencies:** `:testing:perfbench-core` (`api`: the result schema is part of a Scenario's
  types); AndroidX test ext-junit, runner, UiAutomator and macrobenchmark-junit4 (all `api`: Scenarios
  are written against their types).
- **Catalog alias:** `libs.sage.testing.perfbenchDevice`.

## Checks

```sh
./gradlew :testing:perfbench-device:check :testing:perfbench-core:check
```

Runs the JVM unit tests (`jvmTest`), ktlint and detekt over every source set, including `androidMain`,
and compiles the Android driver. Nothing runs on a device here: that needs an app's benchmark module and a
phone. The module's own instrumented test APK (`assembleAndroidTest`) carries `DeviceFingerprintDeviceTest`,
which prints the probed `android_release` and `rom` on a phone; it is a manual check and the gate does not
run it.
