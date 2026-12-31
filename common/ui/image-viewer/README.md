# `:common:ui:image-viewer`

> Images over the whole display, one at a time, each at an exact scale: moving between them, scrolling and
> panning, bars that a tap shows and hides, and fullscreen in a browser.

For images whose size in dp matters, such as screenshots and drawings of a screen: at Real size, one dp of the
image is one dp of the display, drawn pixel for pixel. For documents, use `:common:ui:viewer-controls`.

## Contents

| File | What it is |
| --- | --- |
| `ImageViewer.kt` | The `ImageViewer` composable. |
| `ImageViewerItem.kt` | What it takes and sends: `ImageViewerItem`, `ImageViewerText`, `ImageViewerPanel`, `ImageViewerAction`. |
| `ImageViewerState.kt` | `ImageViewerState` and `rememberImageViewerState`: the current image, its scale and position, the bars, and every motion. |
| `Fullscreen.kt` | `Fullscreen` and `rememberFullscreen()`, over `FullscreenSession` in `:common:web-shell`. |
| `ImagePlace.kt` | Internal, pure: where an image opens, how far it moves, and where it lands when the scale or the display changes. |
| `DragMeaning.kt` | Internal, pure: whether a drag pans or moves to another image, and when a release goes on. |
| `ImageBand.kt` | Internal, pure: the bands a long image is cut into. |
| `KeyMeaning.kt` | Internal, pure: what each key does. |
| `ViewerImage.kt` | Internal: loading an original, cutting it into bands and drawing them. |
| `ImageStage.kt`, `ViewerInput.kt`, `ViewerBars.kt` | Internal: the images with their placeholder and error message, the gestures and keys, and the bars. |

## Using it

```kotlin
// On the screen with the card that opens the viewer, composed before the touch:
val fullscreen = rememberFullscreen()
Card(onClick = { fullscreen.request(); open(image) })

// On the viewer's screen:
val state = rememberImageViewerState(initialKey = image.id, initialBarsVisible = openedFromLink)
ImageViewer(
    state = state,
    items = images.map {
        ImageViewerItem(
            key = it.id, source = SourceInfo(it.url), widthDp = it.width, heightDp = it.height,
            startScale = minOf(1f, windowWidthDp / it.width), description = it.name, colorScheme = it.colors,
        )
    },
    title = current.name,
    text = viewerText,
    panel = ImageViewerPanel(
        heading = "2 of 7",
        text = current.caption,
        scaleButton = when {
            state.startsAtRealSize -> null
            state.isRealSize -> "Fit"
            else -> "Real size"
        },
    ),
    actionSink = actionSink,
)
```

What the app has to do:

- **Hide the shell's bars** for this screen, through `ShellChromeScreen` with
  `ShellChrome(showTopBar = false, showNavBar = false, showBottomOverlay = false)`. The viewer draws SAGE's top
  bar itself, over the image.
- **Ask for fullscreen inside the touch.** An `ImageCard` sends its `clickAction` at once, so an `ActionSink`
  around the screen's own can call `fullscreen.request()` and pass the action on. A view model or an effect is
  too late.
- **When the image is part of the address**, call the tab shell's `ReportShellRoute` with the screen of
  `state.currentKey`.
- **Handle `SageAction.DeviceBack`** by leaving the screen. The top bar's Back, the Back and Escape keys, and
  leaving fullscreen by the browser's own means all send it.
- **In a browser, install `installEscapeListener`** (`:common:web-shell`). The viewer leaves Escape to it, or one
  press would go back twice.
- **In a browser, set `overscroll-behavior: none`** on the page, or a sideways drag can also be the browser's
  own Back. The page's viewport should not allow zooming.
- **Choose `startScale`**, and choose it again when the window's size changes.

## Behaviour

- **Moving.** A drag moves the images 1:1. On release it goes on past half the width, or when faster than
  400 dp/s, never by more than one image; otherwise it springs back, as it does at the ends of the list. A move
  takes 250 ms, and none with animations off or `prefers-reduced-motion`. An image that was left opens anew.
- **Scrolling.** Along an axis where the image is smaller than the display it is centred; where it is
  larger it opens at its top or left edge. A drag that starts along a direction the image can still go pans it. Sideways, only a new
  drag that starts at the edge moves on. The wheel and the trackpad scroll and never change the image.
- **Scale.** `toggleRealSize()` switches every image between its `startScale` and Real size, around the middle of
  the display. There is no pinch or double-tap zoom.
- **Keys.** Left and Right move; Up, Down, Page Up, Page Down, Space, Home and End scroll; Shift with an arrow
  pans; Enter shows and hides the bars. A combination with Alt, Ctrl or Cmd is left to the browser. Escape and
  Back close when they are released, so that one press, however long, goes back once.
- **Focus.** The images have the keyboard focus whenever no control in the viewer has it. When a control with the
  focus goes, they take it back.
- **Bars.** A tap shows or hides them. They lie over the image, which doesn't move, and don't hide by themselves.
- **Loading.** The current image and its two neighbours are loaded at their original size and held by the viewer
  alone, not in the image loader's memory cache, where they would push out the thumbnails. A thumbnail in that
  cache under the same address is shown meanwhile, or else a placeholder of the image's exact size.
- **Long images** are cut into bands of 2048 px, since a GPU refuses a texture past its limit.
- **Fullscreen.** The touch that hides the bars asks for it. A mouse or a key never does. On Android it hides
  the system's bars; on the desktop it does nothing.
- **Accessibility.** The current image is one node with its description, its state, a click action, actions for
  the previous and the next image, and a scroll range when it scrolls. Moving is announced.

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, `sage.compose.kmp`, `sage.compose.uitest`
- **Targets:** Android, JVM, JS (when `-Psage.js=true`)
- **Dependencies:** `:common:appcomm` and `:common:images` (api), `:common:ui:components`,
  `:common:ui:composables`, `:common:ui:icons-real`, `:common:web-shell`, Coil

## Tests

- `jvmSharedTest`: the pure rules. They aren't in `commonTest` because Node can't load Compose's Skiko.
- `jvmTest`: the viewer in a desktop Compose UI test over an image loader of its own (`ViewerScene`): moving,
  panning, scale, keys, bars, focus, fullscreen over a fake browser, semantics, loading, failing and retrying.
  They are compiled as device tests too.
- `jvmTest/desktopOnly`: a long image's pixels across its bands.
- Not covered by a test: the browser's own fullscreen, Android's system bars, and a GPU's texture limit.
