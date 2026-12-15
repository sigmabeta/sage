# `:common:logging`

> Hatchet — SAGE's tiny multiplatform logging facade.

A logger interface (`Hatchet`), simple implementations, and the shared pieces platform Hatchets build on. This is
the keystone leaf of the SAGE graph: almost every other module logs through it,
so it was the first library converted to `sage.kmp` and it pulls in nothing but
the Kotlin stdlib.

## Contents

| File | What it is |
| --- | --- |
| `Hatchet.kt` | The logging interface: `v/d/i/w/e(message)` plus `log(severity, message)` and a `recentErrors` view. |
| `BasicHatchet.kt` | Prints every level to stdout (`V: …`, `D: …`, …). Use in debug/CLI builds. |
| `BluntHatchet.kt` | Prints nothing. Use in production. Still records the last 16 error-level messages. |
| `HatchetError.kt` | One captured error: `timestamp`, `tag`, `thread`, `message`. |
| `Severity.kt` | The severity ints (`VERBOSE`=2 … `ASSERT`=7, matching `android.util.Log`) `isRecorded` (ERROR and above) and `letter` (the level's letter in a log line). |
| `RecentErrors.kt` | The thread-safe ring (default 16, oldest first, lock-free) every Hatchet records errors into. |
| `RoutedHatchet.kt` | Sends each line to a callback as `<thread16> \|\| <message>` and records errors with the fixed tag and raw thread. |
| `StackTagHatchet.kt` (`src/main/java`) | Abstract JVM-family base: tag from the calling frame, fixed-width thread-name prefix, errors recorded even when disabled. Subclasses implement `write`. Frames of the base, any subclass and their nested/anonymous classes, and any Hatchet implementer (such as a decorating wrapper) and its nested/anonymous classes are skipped. |
| `JvmHatchet.kt` (`src/main/java`) | `JvmHatchet(fallbackTag, enabled = true)`: a desktop subclass printing `L/Tag: thread \|\| message` (WARN+ to stderr). Open for app subclasses. |
| `ConsoleHatchet.kt` (`src/jsMain`) | `ConsoleHatchet(tag)`: browser console output over `RoutedHatchet`. |

All impls keep a `RecentErrors` ring of the last 16 messages logged at severity ≥ `ERROR`
(exposed via `recentErrors`) so a crash reporter or debug screen can surface them
even when stdout logging is off. `tag`/`thread` are empty for `BasicHatchet`/`BluntHatchet` (no stack or thread in
`commonMain`); the JVM-family ones fill them in and `RoutedHatchet` uses its fixed tag and thread.

## Why depend on this module

Depend on `:common:logging` whenever you need to log and want to stay
multiplatform. It has **no SAGE dependencies** and no third-party deps, so it is
safe to put at the bottom of any module's dependency list without dragging weight
in. Provide a `Hatchet` instance via DI rather than constructing one inline.

## Using it

```kotlin
class Thing(private val hatchet: Hatchet) {
    fun doWork() {
        hatchet.d("starting work")
        try {
            // ...
        } catch (e: Exception) {
            hatchet.e("work failed: ${e.message}")   // also lands in recentErrors
        }
    }
}

// Pick an impl at the composition root:
val hatchet: Hatchet = if (appInfo.isDebug) BasicHatchet() else BluntHatchet()
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source sets:** `commonMain` (pure Kotlin), `src/main/java` (`jvmSharedMain`, shared by JVM and Android), `jsMain`
- **SAGE dependencies:** none (leaf)
