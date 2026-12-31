# `:common:library-scan`

> An app's own scan of its library, as shared screens see it: something to start, and something to watch.

An app with a library of files reads them in its own way. This module knows nothing of that. It has the interface an
app puts over its scanner, and turns what the scanner reports into one state that a screen or a Home card can show.

Package: `net.sigmabeta.sage.library.scan`.

## Contents

| API | What it is |
| --- | --- |
| `LibraryScanner` | What the app implements: `status`, `events`, `startScan()` and `clearScan()`. |
| `LibraryScanStatus` | `Idle`, `Scanning`, `Complete` or `Failed`, the last three with the time taken and the app's counts. |
| `LibraryScanCount` | A number under the app's own label: "Books found", 12. |
| `LibraryScanFailure` | Why a scan failed: `AtPath`, or `Explained` in the app's own words. |
| `LibraryScanEvent`, `LibraryScanChange` | A folder or file the scan has reached, or a library entry it added, updated or removed. |
| `LibraryScanProgress` | Status and events in one state. `after(status)` and `after(event)` are the steps. |
| `LibraryScanner.progress(refreshMillis)` | The progress as a flow, at most one emission per interval. |

## Using it

```kotlin
class BookScanner(private val importer: BookImporter) : LibraryScanner {
    override val status = importer.state.map { state ->
        val counts = listOf(LibraryScanCount(AppStringId.BOOKS_FOUND, state.books))
        when (state.step) {
            Step.IDLE -> LibraryScanStatus.Idle
            Step.READING -> LibraryScanStatus.Scanning(state.seconds, counts)
            Step.DONE -> LibraryScanStatus.Complete(state.seconds, counts)
            Step.BROKEN -> LibraryScanStatus.Failed(LibraryScanFailure.AtPath(state.path), state.seconds, counts)
        }
    }
    override val events = importer.log.map { it.toScanEvent() }
    override fun startScan() = importer.start()
    override fun clearScan() = importer.reset()
}
```

## Behaviour

- **A new scan starts clean.** The first `Scanning` after any other status drops the previous scan's changes, file and
  folder. Report it before the scan's first event, or that event is dropped too.
- **A finished scan keeps its changes** until the next one starts.
- **A failure shows the time and counts it is given.** Pass the last ones reached; the defaults are zero and none.
- **Changes are never lost to the interval.** Each emission has all of them, oldest first.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`, `commonTest`
- **SAGE/module dependencies:** `:common:ui:strings` (`api`: a count's label is a `SageStringId`)
- **Test double:** `FakeLibraryScanner` in `:testing:test-support`
- **Tests:** `./gradlew :common:library-scan:check`
