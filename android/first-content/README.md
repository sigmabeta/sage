# `:android:first-content`

> Once-only "first content" reporter for an Android activity.

Lets a build that measures startup report the activity fully drawn when the first real content
composes, which a startup macrobenchmark records as time to full display. Android keeps only the
first `reportFullyDrawn()`, so every later call is wasted; this reports exactly once.

## Contents

| File | What it is |
| --- | --- |
| `FirstContentReporter.kt` | `ComponentActivity.firstContentReporter(enabled)` — returns a `() -> Unit` that calls `reportFullyDrawn()` on its first invocation, or `null` when `enabled` is false. Provide the result to `LocalFirstContentReporter`. |
| `OnceReporter.kt` | Internal: the once-only guard, free of any Activity so it is unit-tested on the host. Safe to call from several threads; a report that throws is not retried. |

## Usage

```kotlin
class MainActivity : ComponentActivity() {
    private val firstContentReporter = firstContentReporter(enabled = BuildConfig.BENCHMARK)
}
```

Keep it as a per-instance property. A fresh Activity instance (warm launch/relaunch, process restore)
builds a new reporter and reports again. A configuration change handled in place with
`android:configChanges="allKnown"` keeps the same Activity, so the reporter is not reset for it. The
activity helper itself is a one-line wrapper and is not covered by a host test.

## Module facts

- **Plugin:** `sage.android`
- **Targets:** Android only
- **Source sets:** `main`, `test`
- **Dependencies:** `androidx.activity` (`api`: the extension is on `ComponentActivity`); `:common:logging` comes
  with `sage.android`; tests use JUnit 4
- **Tests:** `OnceReporterTest` on the host
