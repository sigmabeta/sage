# `:common:ui:library-composables`

> What the shared library screens draw beyond SAGE's list renderers: the scan card, and Android's request for file access.

The screens themselves are in [`:common:library-screens`](../../library-screens/README.md), which shows how to host them.

Package: `net.sigmabeta.sage.ui.library`.

## Contents

| API | What it is |
| --- | --- |
| `StorageAccessGate(rationale, modifier, content)` | Shows `content` once the app may read the user's files, and asks until then. |
| `StorageAccessPrompt(rationale, onGrantClicked, modifier)` | The screen the gate asks with, for an app's screenshots. |
| `libraryContentFor(model)` | The scan card's renderer, for the app's `SageRenderers.contentFor`. Without it the card is blank. |
| `ScanStatusCard` | The card itself. |
| `ScanEntryTile` | An entry of the card's shelf: a picture with a mark for what happened to it, over its name. |

## The scan card

- **From top to bottom:** a status icon and the title; what is being read, the counts or the failure; and a shelf of the
  changed entries, newest first, which scrolls sideways. It fills the width it is given. From 600 dp its pictures are
  larger.
- **A tap** outside the entries sends the model's `dismissAction`, or its `openAction` while it has none. An entry keeps
  its own tap in either case. A removed one has none, so a tap on it is a tap on the card. Dragging the shelf is no tap.
  Tab goes from the card to its entries, and Enter does what a tap does.
- **A screen reader** gets the header as one button, with the model's `clickLabel` for what a tap does, and then each
  entry, with "Added", "Updated" or "Removed" as its state. Only the title is a live region, as files change twice a
  second.
- **The shelf keeps its start in view** while entries arrive there. Once the user has scrolled it, nothing moves: it
  keeps the entries it had, also those the model has dropped for newer ones, and takes the current ones back at the
  start. A model with another `scanId` starts a new row.
- **The card's edge always cuts an entry through its picture** when the row goes on, and leaves a third of it or more.
  Entries are widened a little where it wouldn't, or narrowed if that would make them too wide.
- **The one entry of a finished scan** lies across the card, with its app's caption and up to three lines of name.
- **From a font scale of 1.5** the folder is left out, each count has a line of its own, and entries are wider.
- **With reduced motion** (`isMotionReduced()`) a still icon takes the place of the turning ring, and nothing slides
  or grows. Nothing fades either, except a picture that arrives late: `CrossfadeImage` still fades it in.

## File access on Android

The folder picker reads plain paths, so the app needs All Files Access from API 30 and the older read permission below
that. Its manifest declares both; Google Play asks an app to justify the first. API 29 needs the flag on `application`
too: without it, an app that targets a later API gets the permission and still can't list shared storage. Other API
levels ignore the flag.

```xml
<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" />
<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="29" />

<application android:requestLegacyExternalStorage="true">
```

| The user | What happens |
| --- | --- |
| grants access | `content` replaces the prompt. |
| refuses, or comes back without granting | The prompt stays, and its button asks again. |
| grants it later in Settings | `content` shows when they come back to the app. |
| refused for good (API 29 and below, where the system no longer asks) | The button opens the app's page in Settings. |

A desktop shows `content` at once. A browser shows nothing.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **SAGE/module dependencies:** `:common:library-screens`, `:common:ui:composables` (both `api`), `:common:ui:icons-real`
- **Tests:** `./gradlew :common:ui:library-composables:jvmTest` drives the screens, the card and the prompt. Specs of the
  card's sizes, motion, highlight and keyboard are in `src/jvmTest/desktopOnly`.
- **Device tests:** `common/ui/library-composables/scripts/storage-access-device-test.sh` answers the system's own
  request on the attached device or emulator, and lists shared storage after the grant. Run it on API 28, 29 and 30 or
  later, which all ask differently. `connectedAndroidDeviceTest` is no substitute: Gradle installs the app with every
  runtime permission granted, so below API 30 the specs skip. The script installs it without them, afresh for each
  spec, and counts a skipped spec as a failure.
- **Screenshots:** `:common:ui:library-composables:screenshot`
