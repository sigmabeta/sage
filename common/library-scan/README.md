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
            Step.READING -> LibraryScanStatus.Scanning(state.scanId, state.seconds, counts)
            Step.DONE -> LibraryScanStatus.Complete(state.scanId, state.seconds, counts)
            Step.BROKEN ->
                LibraryScanStatus.Failed(state.scanId, LibraryScanFailure.AtPath(state.path), state.seconds, counts)
        }
    }
    // A state has all changes of its scan, so a late collector hears the earlier ones first.
    override val events = importer.state.scanEvents()
    override fun startScan() = importer.start()
    override fun clearScan() = importer.reset()
}
```

## Behaviour

- **The app numbers its scans.** Every status but `Idle`, and every event, carries a `scanId`: the same throughout one
  scan, and larger in each later one, from 1. A larger id drops the previous scan's changes, file and folder; nothing
  else does. A smaller one is ignored.
- **One scan at a time.** The app must not run two at once: the later one's end can go unseen, and a screen then stays on
  "Scanning". The shared screens call `startScan()` without checking for a running scan, so a request during one runs
  another afterwards, or restarts it. It can't be dropped, as the running scan may not know of a folder just added.
- **A second scan may go unseen.** A flow of statuses can skip `Scanning` when a scan is short. The ids still keep its
  changes apart from the first scan's.
- **A late collector hears the changes so far.** A new collector of `events` first gets every change of the scan that
  `status` is about, running or ended. Without them the Home card of a screen opened late says that the scan found
  nothing. Earlier folders and files aren't needed.
- **A failure may be passing.** After `Failed`, a `Scanning` with the same id goes on with what the scan had found.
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
