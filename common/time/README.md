# `:common:time`

> Injectable clock, clock-style duration formatting and locale-independent timestamp formatting.

A leaf module over [kotlinx-datetime](https://github.com/Kotlin/kotlinx-datetime) (`api`-exported).
The zone, clock, locale and layout are always parameters, so tests pin output with fixed instants.

## Contents

| File | What it is |
| --- | --- |
| `TimeProvider.kt` | Interface: `now()`, `localDateFromString()`, `longDateTextFromMillis()`, `longDateTimeText()`. The injectable clock/formatter seam. |
| `TimeUtils.kt` | `TimeUtils.calculateAgeOf(instant)` — a `Duration` from `instant` to now. |
| `ClockFormat.kt` | `formatClock(duration, hours)` (`0:59`, `59:59`, `1:00:00`; negatives clamp to `0:00`) and `formatClockOrPlaceholder` (`null`/negative → your placeholder). |
| `TimestampFormat.kt` | `formatTimestamp(instant \| epochMs, zone, format)`, the `TimestampFormats` layouts (`DateTimeSeconds`, `TimeSeconds`, `IsoDate`) and `formatBuildDate(epochMs, zone)`. |
| `JavaTimeProvider.kt` (`src/main/java`) | `TimeProvider` over `java.time` with an injectable `Clock` and optional pinned `ZoneId` and `Locale`; `formatLongDate(epochMs, zone, locale)`. |

## Behaviour to know

- `ClockHours.WhenNeeded` (default) prints `1:00:00` for one hour; `ClockHours.Never` keeps `m:ss` and prints `60:00`.
- Sub-second parts are truncated, never rounded.
- `JavaTimeProvider.longDateTextFromMillis(0)` means "now on the injected clock"; `formatLongDate(0, …)` is 1970.
- `JavaTimeProvider()` follows the current default zone and locale on every call, so a system locale or
  time-zone change is reflected without rebuilding it; pass explicit values to pin tests and benchmarks.
- `formatTimestamp` and `formatBuildDate` are common code, so they behave identically on the web target; there
  is no locale-aware long date in common code.
- `java.time` use is limited to APIs present at Android API 26 (`Instant`, `ZoneId`, `DateTimeFormatter`, `FormatStyle`).

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS (when `-Psage.js=true`)
- **Source sets:** `commonMain` (everything except `JavaTimeProvider`), `src/main/java` (`jvmSharedMain`)
- **SAGE dependencies:** none (leaf)
