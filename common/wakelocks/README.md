# `:common:wakelocks`

> Keeps the screen on while a screen shows something that should not sleep, such as a document being
> read.

## Contents

| File | What it is |
| --- | --- |
| `WakeLockManager.kt` | The contract: `keepScreenOn(owner)` and `allowScreenOff(owner)`. Also `NoopWakeLockManager`, for the desktop and for previews. |
| `TimedWakeLockManager.kt` | The real one: holds the screen on for 10 minutes after the latest request, then lets it sleep and shows a snackbar whose action starts the time again. Also `ScreenOnSwitch` (the platform's part) and `ScreenOffSnackbar` (the app's two string ids). |
| `ActivityScreenOnSwitch.kt` (Android) | A `ScreenOnSwitch` that sets `FLAG_KEEP_SCREEN_ON` on the window of the Activity bound to it. |

## Owners

Each caller passes a small token of its own (`private val owner = Any()`), never itself. The latest
`keepScreenOn` owns the lock and `allowScreenOff` does nothing for any other token, so a screen that is
closing can't switch off the lock of the one that opened after it. The token is dropped on release.

## Using it

Bind one per app. On Android:

```kotlin
val screenOnSwitch = ActivityScreenOnSwitch() // bindActivity(this) in onCreate, unbindActivity(this) in onDestroy
val wakeLocks: WakeLockManager = TimedWakeLockManager(
    screen = screenOnSwitch,
    eventDispatcher = eventDispatcher,
    coroutineScope = appScope,
    dispatchers = dispatchers,
    stringProvider = stringProvider,
    snackbar = ScreenOffSnackbar(MyStringId.SCREEN_MAY_SLEEP, MyStringId.KEEP_SCREEN_ON),
)
```

On the desktop, bind `NoopWakeLockManager`: the system decides when its screen sleeps. The snackbar goes
out as `SageEvent.ShowSnackbar`; its action comes back to the manager by itself. The manager also sends
`ScreenOnTimerStarted` and `ScreenOnTimerEnded(reason)`, where the reason is for logs.

The snackbar has an action, so `showSageSnackbar` shows it until it is tapped or dismissed. The app's snackbar
host takes it down on `ScreenOnTimerStarted`, which says the lock was taken again, as when the reader went on
reading, by cancelling the coroutine that shows it. Its `clickAction` is
`SageAction.KeepScreenOnSnackCtaClicked`, which tells it from other snackbars.

A screen that shows documents doesn't call this itself: `ViewerControls` in `:common:ui:viewer-controls`
does, and follows the setting in `:common:settings:general`.

## Module facts

- **Plugin:** `sage.kmp`
- **Targets:** Android + JVM
- **Source sets:** `commonMain`; `androidMain` for the window flag alone
- **SAGE/module dependencies:** `:common:appcomm`, `:common:coroutines`, `:common:ui:strings` (`api`)
- **Tests:** `TimedWakeLockManagerTest` (`commonTest`, virtual time) pins the ten minutes, owners,
  release and expiry, the snackbar's action, and that everything happens on the main dispatcher.
