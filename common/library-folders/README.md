# `:common:library-folders`

> The folders a user added to an app's library, and a walk over the files in them.

For an app whose content is files the user already has. It keeps the list of folders ("library
locations"), refuses overlapping ones, and streams the files found in them. What a file means, reading
its bytes and storing what was imported all stay with the app.

Package: `net.sigmabeta.sage.library`.

## Contents

| API | What it is |
| --- | --- |
| `LibraryFolderSource` | The contract: a `locations` `StateFlow`, `addLibraryLocation` / `removeLibraryLocation`, the overlap queries `findOverlappingLocation(identifier)` and `findOverlappingLocations()`, and the walk as `scanFolders()` or `walkFolders()`. |
| `LocalLibraryFolderSource(fileSystem, locationsFile, skipRule)` | The implementation over an okio `FileSystem`, by absolute path. Also `addLocation(Path)`. |
| `LibrarySkipRule(skipsFolder, skipsFile)` | Which names a walk leaves out. The default skips folders that start with a dot and no files. |
| `LibraryWalkEvent` | What `walkFolders()` emits: `Found(folder)` or `Unavailable(identifier)`. |
| `LibraryLocationInfo`, `LibraryFolderInfo`, `LibraryFileInfo` | A location, a folder with all of its direct files, and a file (path, name, lower-case extension, size, modification time). |
| `LibraryLocations`, `LibraryLocationOverlap` | The overlap rule, for a caller with its own list of paths. |

## Using it

```kotlin
val source = LocalLibraryFolderSource(
    fileSystem = FileSystem.SYSTEM,
    locationsFile = dataDir / "library-locations.txt",
    skipRule = LibrarySkipRule(skipsFolder = { it.startsWith(".") || it == "Backups" }),
)

val overlap = source.findOverlappingLocation(path)
if (overlap == null) source.addLibraryLocation(path) else tellTheUserAbout(overlap)

source.walkFolders().flowOn(dispatchers.disk).collect { event ->
    when (event) {
        is LibraryWalkEvent.Found -> importFolder(event.folder)
        is LibraryWalkEvent.Unavailable -> keepWhatWasImportedFrom(event.identifier)
    }
}
```

An app that also opens files through its own interface can extend `LibraryFolderSource` with it and
delegate: `class AppSource(folders: LibraryFolderSource) : AppLibrary, LibraryFolderSource by folders`.

## Behaviour

- **Locations are disjoint.** A folder inside a configured location, or containing one, would be walked
  twice, so `addLibraryLocation` throws `IllegalArgumentException`. It throws for a path that isn't a
  folder too. Adding a configured location again does nothing. A list edited by hand can still hold an
  overlap; check `findOverlappingLocations()` before a walk.
- **Comparison is by path segment** (`/files/A` contains `/files/A/Sub`, not `/files/A2`), on paths
  canonicalized through the file system, so symlinks, `..` and trailing separators don't hide an
  overlap. The stored identifier keeps the form the user picked. A bind mount, or a case alias the
  file system doesn't resolve, is not detected.
- **The file format is fixed**: UTF-8, one absolute path per line, no line feed after the last.
  Installed apps have such files. A failed write is ignored and the next change writes the whole list.
- **Walk order**: locations in the order they were added, depth first, each folder before its
  subfolders and entries in the file system's order (okio sorts by name). A folder with no direct files
  gives no event, but its subfolders are walked. Each folder is emitted before the next is listed.
- **Skipping** goes by name. A skipped folder is not entered. A location itself is never skipped. An entry
  whose kind can't be read may be a file or a folder, so it is reported as `Unavailable` unless both
  rules skip its name.
- **Symlinks** inside a location are not followed. Android and desktop behave alike.
- **Unavailable or empty.** An empty location gives no event. A location or folder that is missing or
  unreadable gives `Unavailable` from `walkFolders()`, in its place in the walk, and is left out by
  `scanFolders()`. A mount point that stays behind as an empty folder when its disk is unmounted looks
  empty: nothing in the file system tells the two apart.
- **Removing what is gone.** Remove entries only after the walk has completed, and honour every
  `Unavailable` in it. A `Found` can leave out a file that couldn't be read, whose `Unavailable` follows
  later in the walk.
- **Threading.** Everything does blocking I/O on the caller's thread; collect a walk on a disk dispatcher.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS when built with `-Psage.js`. A browser has no local file system, so an
  app there implements `LibraryFolderSource` itself; the contract compiles for it.
- **Source sets:** `commonMain`; `commonTest`, over okio's `FakeFileSystem`; `jvmTest`, on a real disk
- **SAGE/module dependencies:** none
- **Libraries:** `kotlinx-coroutines-core` and `okio` (both `api`, in public signatures)
- **Test double:** `FakeLibraryFolderSource` in `:testing:test-support`
- **Tests:** the overlap rule; adding, re-adding and refusing locations, symlink and `..` spellings; the
  locations file, byte for byte; walk order, streaming, file facts, skipping, symlinks, unreadable
  folders and availability. Run them with `./gradlew :common:library-folders:check`.
