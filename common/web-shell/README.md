# `:common:web-shell`

> Browser shell helpers for web apps: a history bridge generic over the app's route, the Escape-key
> policy and listener, browser fullscreen, and splash removal.

Compose-free on purpose, so `commonTest` also runs under Node in CI. Every decision is made in
`commonMain` against a small seam; `jsMain` only forwards to `window` and the DOM.

## Contents

| File | What it is |
| --- | --- |
| `BrowserHistory.kt` | The seam: `location`, `initialSearch`, `readState`, `push`, `replace`, `back`, `onPopState`. |
| `BrowserNavigation.kt` | The contract between a shell and its host: `BrowserNavigation<R>` (`depth`, `behind`, `onShellReady`, `onRouteChanged`, `onBackRequested`, `onShellDisposed`) and `ShellNavigation<R>` (`navigateTo`, `isExternalNavigationPending`). |
| `BrowserHistoryBridge.kt` | `BrowserHistoryBridge<R>`: the bridge. The app supplies `encode: (R) -> String?`, `decode: (String) -> R?`, a `fallback` route and a `stateTag`. |
| `HistoryEntries.kt` | Internal: the entries the bridge writes, their state, their depth and the address behind each. |
| `QueryParameter.kt` | `preserveQueryParameter(name, search)`: a URL decoration that keeps a query parameter the page was opened with on every URL the bridge writes. |
| `EscapeKey.kt` | `isBackKey(KeyPress)`: Escape, unless an `input` or `textarea` is its target or it is a repeat. |
| `KeyPress.kt` | What the Escape policy needs from a key event: the key, the tag name of its target and whether it is a repeat. |
| `Removable.kt` | Something on the page that can be taken off it: what `removeSplash` looks up. |
| `Splash.kt` | `removeSplash(id, lookup)`: idempotent removal of the launch splash. |
| `FullscreenSession.kt` | `FullscreenSession(host)`: `request()`, `exit()`, `hold(onLeft)`, `isActive`. Decides when to ask for fullscreen and whether leaving it was the reader's doing. |
| `FullscreenHost.kt` | The seam under it: whether fullscreen is supported and allowed now, whether the page is visible, `request`, `exit`, `onChange`, `onPageHidden`. |
| `InputKind.kt` | What the reader last used, from a pointer event's `pointerType`, and `grantsFullscreen`: a touch only. |
| `jsMain/DocumentFullscreen.kt` | `FullscreenHost` over `document.documentElement`. |
| `jsMain/ReducedMotion.kt` | `prefersReducedMotion()`: the browser's `prefers-reduced-motion`. |
| `jsMain/WindowHistory.kt` | `BrowserHistory` over `window.history` / `window.location`. |
| `jsMain/EscapeListener.kt` | `installEscapeListener { … }` on `window`; returns a remover. |
| `jsMain/Splash.kt` | `removeSplashElement()`: `removeSplash` over `document.getElementById`. |

## The splash

Every web app shows the same splash until its first screen is up: the app's icon at 96 px, its name below, on the
theme's background. It is plain markup in `index.html`, so it shows before any script has loaded:

```html
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <!-- Before anything that loads a URL, so that a deep link such as /browse/items finds the files too. -->
    <base href="/">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>My App</title>
    <link rel="icon" type="image/svg+xml" href="icon.svg">
    <style>
        /* The theme's background and onBackground, light and dark. */
        :root { color-scheme: light dark; --background: #FEF7FF; --text: #1D1B20; }
        @media (prefers-color-scheme: dark) {
            :root { --background: #141218; --text: #E6E0E9; }
        }
        html, body { margin: 0; height: 100%; overflow: hidden; background: var(--background); }
        #splash {
            position: fixed; inset: 0;
            display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 16px;
            font: 600 20px/1.2 system-ui, sans-serif;
            color: var(--text); background: var(--background);
        }
    </style>
</head>
<body>
<div id="splash">
    <img src="icon.svg" width="96" height="96" alt="">
    <div>My App</div>
</div>
<script src="build-info.js"></script>
<script src="myapp.js"></script>
</body>
</html>
```

- Every URL is relative to `<base href="/">`. Without it, a page opened at a nested path looks for the bundle below that
  path, doesn't find it, and the splash never goes away.
- `build-info.js` comes before the bundle, or
  [`checkWebIndexHtml`](../../docs/convention-plugins.md#what-sagejsapp-and-sageserverweb-configure) fails the build. An app that sets
  `telemetryEndpoint` also needs `<script src="telemetry-config.js"></script>` there, between the two.
- The favicon and the splash are the same SVG, so the browser loads one file. The name is next to the icon, so the
  image has an empty `alt`.
- The colours are the app theme's `background` and `onBackground`, so that the first screen doesn't flash.
- Call `removeSplashElement()` once the first screen is up. It finds the element by the id `splash`.

## Using the bridge

```kotlin
val bridge = BrowserHistoryBridge(
    history = WindowHistory(),
    stateTag = "myapp",
    encode = MyRouteUrl::encode,   // null: this route has no URL, write nothing
    decode = MyRouteUrl::decode,   // receives pathname + query; null: unknown URL
    fallback = MyRoute.Home,
)
// pass `bridge` to the shell as its BrowserNavigation<MyRoute>
```

Route codecs stay in the app: build the app's rules on `:common:route-url`'s `RouteUrlCodec` and
`DeepLinkParser`, then pass their `encode`/`decode` to the bridge. The shell implements
`ShellNavigation<R>` and reports its route after every navigation (`push = true` for a forward
navigation, `false` for an in-app pop).

## Behaviour to know

- **Tagged state.** Entries the bridge writes carry `{<stateTag>: true, depth: n, behind: address}`, n being the
  app entries behind it and `behind` the address of the nearest (left out when there is none or it is unknown). Entries that start again after another script's
  also carry `run: id`. An entry without the tag (another script's, or a bare number written by an older
  page) is foreign: depth 0, so `history.back()` is never used to leave the app. Reading such an entry
  on load rewrites it as tagged, so a reload recovers.
- **Depth for a wrapper.** `BrowserNavigation.depth` is the current entry's n, so a class that wraps the bridge need
  not guess from addresses which way `popstate` went. Read `inner.depth` inside the `navigateTo` the bridge calls:
  lower than the last one is Back, higher is Forward, also for a jump and between entries of one address. Before
  `inner.onShellReady(…)` it is the loaded entry's, also after a reload. Compare it before and after
  `inner.onRouteChanged(…)` to see whether that added an entry. What a wrapper remembers about entries can be kept
  by depth; after a reload the ones behind exist but are unknown to it. Another script's entry is 0, like the
  app's first. The default is 0, for a host without history entries; a wrapper overrides it with `inner.depth` if
  something reads it there.
- **The entry behind.** `BrowserNavigation.behind` is the route behind the current entry, or null when there is none
  or it is unknown. It is never guessed from addresses. Entries seen since the shell got ready are known by their
  depth, and the others by the address stored in the current entry's state, so a reload knows it too. A wrapper
  passes on `inner.behind`. What it can't know:
  - Entries that an older version of the bridge wrote have no address stored: null until they are seen.
  - A stored address goes out of date when the entry behind is rewritten. Stepping onto the entry corrects it. A
    jump of several entries after a reload doesn't see the entry behind, so it can find the old one.
  - Depths start from 0 again at another script's entry. Entries written after it carry an id, so those on both
    sides of it are kept apart, also after a reload and in a duplicated tab. One case is left: a page that was
    loaded on another script's entry writes no id, like any first load. Loaded a second time, it can take the
    entries before that one for its own, and then finds the wrong one behind.
- **Back** returns true (and calls `history.back()`) only when depth is above 0 and the route last reported has a
  URL. A route without one has no entry, so the shell closes it itself. The browser's own Back button can't be
  caught there: it leaves the entry of the page below.
- **Ready.** Reports before `onShellReady` finishes, after `onShellDisposed`, while the bridge applies
  a `popstate`, and while `isExternalNavigationPending` is true are ignored.
- **Canonicalising.** On ready the loaded URL is rewritten to the codec's URL for the decoded route
  (an undecodable URL becomes the fallback's). After a `popstate` only an undecodable URL is rewritten.
- **A codec that throws** is treated as "no URL": `decode` as undecodable, `encode` as nothing to write.
  A shell that throws from `navigateTo` still clears the write-back suppression, then the exception
  propagates.
- **Pushes compare `pathname + search`** with the URL about to be written (decorated or not) and skip
  a duplicate.
- **Escape** is ignored when the event's target is an `input` or a `textarea` (any case). The target is
  what a `window` listener sees, so a control inside a shadow tree counts as its host and Escape is Back.
  Holding it is one Back: its repeats are ignored.
- **Fullscreen** is granted only inside a touch (Compose's canvas runs a click handler inside the browser's own
  `pointerup`, so calling `request()` straight from one is in time) and never asked for with a mouse or a key.
  Create the one `DocumentFullscreen` before that touch, since it learns the kind of input from `window`'s events.
  A refusal changes nothing. Leaving by the browser's Back or Escape reaches the last `hold` as `onLeft`; leaving
  because the app asked, or because the page was hidden, doesn't, even if the browser says so only once the page
  is visible again. `:common:ui:image-viewer` wraps this for Compose.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS (when `-Psage.js=true`)
- **Source sets:** `commonMain`, `commonTest` (fake browser history), `jsMain`
- **SAGE dependencies:** none (leaf)
- **Verified by:** JVM unit tests in the gate; the `jsMain` adapters compile and run with `-Psage.js=true` (CI's `js` job).
