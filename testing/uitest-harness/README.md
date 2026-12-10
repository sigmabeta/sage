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
| Verbs that act | `click`, `clickTag`, `clickItem<T>`, `clickCta`/`GridImage`/`IconNameCaptionItem`/`NameCaptionValueItem`/`WideItem`, `scrollToTag`, `scrollToItem<T>` |
| Verbs that wait | `waitForContent`, `waitForContentGone` (10 s) |
| Verbs that assert | `assertTitle`, `assertDisplayed`, `assertSectionHeader`, `assertContentDescription`, `assertTextInRow`, `assertTextNotInRow`, `assertItemDisplayed<T>` and its named forms for SAGE's row types |
| `UiTestConfig` | Artifact directory and action delay; `fromPlatform(propertyPrefix)` reads what the Gradle plugin passed. |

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

It uses Compose's first-generation `runComposeUiTest` (unconfined dispatcher). Moving to the second changes
when results become visible, so it needs every consumer's specs run against it.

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

## Module facts

- **Plugin:** `sage.kmp` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android + JVM; no JS
- **Source sets:** `commonMain` (host and verbs), `jvmSharedMain` in `src/main/java` (entry point, artifacts,
  PNG encoder), `jvmMain` and `androidMain` (platform seam), `jvmTest` (mirrored to `androidDeviceTest`),
  `src/jvmTest/desktop` (added to `jvmTest` only, not mirrored: ImageIO and system properties)
- **Dependencies:** `api` Compose `ui-test`, lifecycle, `metrox-viewmodel`, `:common:logging`,
  `:common:ui:components`, because an app's subclass names their types; `implementation` `:common:ui:perf-compose`
  (`LocalLogger`), `metrox-viewmodel-compose`, and AndroidX test runner on Android
- **Tests:** what the content is given and when it is torn down, the artifacts for each kind of failure, the
  delay, every verb passing and failing, and the desktop configuration. The Android seam is compiled, and runs
  only on a device.
