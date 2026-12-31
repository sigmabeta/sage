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

## The scan card

- **A tap** outside the rows sends the model's `openAction`, and the rows keep their own. With a `dismissAction` a tap
  anywhere on the card sends that, a row's too. Enter on the focused card does the same.
- **A screen reader** gets the status, folder and file (or the failure) as one button, with the model's `clickLabel` for
  what a tap does. Each row is a stop of its own.
- **The columns** are equally wide until a running scan has changed an entry. Then the entries take up to two thirds
  of the card, for their names, and the heading may wrap to a third line. Their share falls towards half on a narrow
  card and at large font sizes, where the heading's longest word needs the room.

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
- **SAGE/module dependencies:** `:common:library-screens`, `:common:ui:composables` (both `api`)
- **Tests:** `./gradlew :common:ui:library-composables:jvmTest` drives the screens, the card and the prompt.
- **Device tests:** `common/ui/library-composables/scripts/storage-access-device-test.sh` answers the system's own
  request on the attached device or emulator, and lists shared storage after the grant. Run it on API 28, 29 and 30 or
  later, which all ask differently. `connectedAndroidDeviceTest` is no substitute: Gradle installs the app with every
  runtime permission granted, so below API 30 the specs skip. The script installs it without them, afresh for each
  spec, and counts a skipped spec as a failure.
- **Screenshots:** `:common:ui:library-composables:screenshot`
