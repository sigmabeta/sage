# `:common:library-screens`

> The screens of an app whose library is folders of files: a folder picker, Manage Library, and a scan's progress.

States and ViewModels only, without Compose. SAGE's list pipeline draws them. The two things it can't draw, the scan
card and Android's request for file access, are in [`:common:ui:library-composables`](../ui/library-composables/README.md).

Package: `net.sigmabeta.sage.library.screens`.

## Contents

| API | What it is |
| --- | --- |
| `FolderPickerViewModel`, `FolderPickerState`, `FolderPickerAction` | Browses folders and adds the open one to the library, then starts a scan. |
| `ManageLibraryViewModel`, `ManageLibraryState`, `ManageLibraryAction` | Lists the library's folders. Tapping one removes it from the library, not from the disk. |
| `ScanStatusViewModel`, `ScanStatusState`, `ScanStatusAction` | A scan's time, counts, current file or failure, and what it changed. |
| `ScanStatusHomeModule`, `ScanStatusCardListModel` | The same scan as a card on a modular Home screen (`:common:home-modules`). |
| `ScanCardStatus`, `ScanCardLine`, `ScanCardCount`, `ScanEntryListModel` | What is on the card: its status, the line under its title, a count, and an entry of its shelf. |
| `LibraryScanPresentation` | The app's icons and captions for its scan, and the shape of its entries' pictures, for the screen and the card alike. |
| `LibraryScreenEvent` | Where a screen wants to go: `OpenFolderPicker`, `OpenScanStatus` or `OpenEntry(entryId)`. |
| `FolderLister`, `OkioFolderLister` | Lists a folder for the picker. |
| `StorageVolumeProvider` | The mounted volumes: `AndroidStorageVolumeProvider(context)` on Android, `None` elsewhere. |
| `defaultLibraryFolder()` | Where the picker opens: shared storage on Android, the home folder on a desktop. |

## Using it

The app owns its routes, ViewModel keys and graph. It subclasses each ViewModel and hosts it as any list screen:

```kotlin
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class AppFolderPickerViewModel(
    strings: StringProvider,
    folders: LibraryFolderSource,
    scanner: LibraryScanner,
    lister: FolderLister,
    dispatchers: SageDispatchers,
    volumes: StorageVolumeProvider,
) : FolderPickerViewModel(strings, folders, scanner, lister, dispatchers, volumes) {
    override fun onFolderAdded(path: String) = telemetry.folderAdded()
}

@Composable
fun FolderPickerRoute(onEvent: (SageEvent) -> Unit) {
    StorageAccessGate(rationale = AppStringId.STORAGE_RATIONALE) {
        AppListEntry(metroViewModel<AppFolderPickerViewModel>(), onEvent)
    }
}
```

Then:

1. Turn each `LibraryScreenEvent` into the app's own navigation, where it handles its other events.
2. Map every `SageLibraryStringId` in the app's `StringProvider`, or merge `SageLibraryStrings.english`. The card's
   titles are whole phrases, such as "Scan complete".
3. Implement `LibraryScanner` over the app's scanner (`:common:library-scan`).
4. For the Home card, add a `ScanStatusHomeModule` to the Home modules, `libraryContentFor` to the app's renderers, and
   pass the Home screen's actions on to each module's `onAction`. To open the scan status screen from the card of a
   running scan, give the module `openAction = ScanStatusAction.CardOpened`, and emit
   `LibraryScreenEvent.OpenScanStatus` when the Home screen gets that action.

What only the app can say, it passes in: the counts' labels, an explained failure, the reason for file access, and a
change's caption (`LibraryScanPresentation.captionOf`). The card shows that caption only for the one entry of a finished
scan; the scan status screen shows it for all of them. An app whose entries are documents shows them as pages with
`LibraryScanPresentation(entryImageShape = RowImageShape.PAGE)`; the default is a circle.

## Behaviour

- **An overlapping folder is refused** with a snackbar that names the folder already in the library.
- **A folder that has gone** by the time it is added is shown as unreadable. Nothing is added and no scan starts.
- **Up from a volume** goes to the list of volumes when there are several. With one, its root is the top.
- **An unreadable folder** shows an error and a way back to the default folder. Android refuses the parents of shared
  storage to every app.
- **A folder's row says "3 folders, 27 files"**, a deliberate exception to "One datum per field" in the
  [UI guidelines](../../docs/ui-guidelines.md). Both counts answer one question, what is in this folder, and the user
  needs them side by side to find the folder that holds the files. The row has one value slot, and a folder in the
  picker has no detail screen to move the other count to.
- **The scan status screen** updates its progress twice a second and its list of changes once a second.
- **The Home card** is hidden without a scan, and for the first second of one, unless that has changed something or
  failed. So a launch scan that finds nothing shows no card if it is over within a second. For a longer one, an app that
  doesn't want "Scan found nothing new" reports `LibraryScanStatus.Idle` at the end instead of `Complete`.
- **The card shows the newest 50 entries** of a scan, and keeps them when it ends. An entry that was added or updated
  opens while the scan runs and after it.
- **A tap on the card outside its entries** puts away a scan that has ended, through `LibraryScanner.clearScan()`. While
  the scan runs, it sends the module's `openAction`; without one it does nothing. The card's `clickLabel` tells a screen
  reader which: "Open Scan status" or "Dismiss".
- **"Scan found nothing new"** relies on `LibraryScanner.events` sending a late collector the scan's changes so far, as
  its contract asks. With a scanner that doesn't, a Home screen that opens late says it of a scan that did find
  something.
- **Folders are listed off the main thread.** The open folder stays on screen until the next is ready, and the last tap
  wins. "Add this folder" does nothing while another folder is opening. Adding and removing a folder do their own small
  reads and writes on the main thread.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS when built with `-Psage.js`, so that an app with a browser target compiles. A browser
  has no local folders to pick.
- **Source sets:** `commonMain`, `androidMain`, `jvmMain`, `jsMain`, `commonTest`
- **SAGE/module dependencies:** `:common:appcomm`, `:common:coroutines`, `:common:home-modules`,
  `:common:library-folders`,
  `:common:library-scan`, `:common:list`, `:common:ui:components`, `:common:ui:icons-api`, `:common:ui:strings` (all
  `api`: in public signatures)
- **Libraries:** `okio` (`api`: `OkioFolderLister` takes a `FileSystem`)
- **Tests:** `./gradlew :common:library-screens:check`. How the screens look and respond is tested in
  `:common:ui:library-composables`.
