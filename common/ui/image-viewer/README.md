# `:common:ui:image-viewer`

> Images over the whole display, in two views. `ImageViewer` shows them one at a time, each at an exact scale.
> `ImageCompare` shows two versions of an image and flips between them in place.

`ImageViewer` is for images whose size in dp matters, such as screenshots and drawings of a screen: at Real size,
one dp of the image is one dp of the display, drawn pixel for pixel. `ImageCompare` is for finding what differs
between an old and a new version, such as two screenshots of a screen; see
[Comparing two versions](#comparing-two-versions). For documents, use `:common:ui:viewer-controls`.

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
| `ViewerMotion.kt`, `ViewerFrame.kt` | Internal: what both views move with, and how both fill the window, keep the focus and hold fullscreen. |

The files of `ImageCompare` are listed in its own section. The next two sections are about `ImageViewer`.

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

## Comparing two versions

`ImageCompare` draws the old and the new version in the same place at the same scale. A tap anywhere on the image
shows the other one in the next frame, and nothing else moves, so the eye catches whatever changed.

```kotlin
val state = rememberImageCompareState(initialKey = opened.id)
val current = changes.first { it.id == state.currentKey }
ImageCompare(
    state = state,
    items = changes.mapIndexed { index, it ->
        ImageComparison(
            key = it.id,
            before = it.old?.let { old -> ComparedImage(SourceInfo(old.url), old.width, old.height, it.oldName) },
            after = it.new?.let { new -> ComparedImage(SourceInfo(new.url), new.width, new.height, it.newName) },
            changedAreas = it.areas,
            description = "${it.name}, Before and After",
            announcement = "${it.name}, ${index + 1} of ${changes.size}",
            colorScheme = it.colors,
        )
    },
    title = current.name,
    text = compareText,
    labels = persistentListOf(ImageCardLabel("Picture 5 of 11", LabelTone.NEUTRAL)),
    pickers = persistentListOf(
        ComparePicker("size", text = "Standard", description = "Size", options = sizes, selectedId = "standard", key = Key.D),
    ),
    actionSink = actionSink,
    keyActions = persistentMapOf(Key.T to MyAction.ThemeToggled),
)
```

What the app has to do:

- **Everything `ImageViewer` asks for**, above, but for `startScale`: hide the shell's bars, ask for fullscreen inside
  the touch that opens it, handle `SageAction.DeviceBack`, and set up the page in a browser.
- **Find the changed areas**, in dp of the image from its top left corner, and join those that lie close together. Each
  one gets a frame and a stop of the zoom button. Without any, the highlight and the zoom button are disabled.
- **Act on `PickerSelected`** by giving it new items and pickers. It has already acted on every other
  `ImageCompareAction`.
- **Keep `key` the same** for the same comparison in another theme or size, so that it changes in place.
- **Pass no items** while they load: the page is there, with its controls disabled.

### Behaviour

- **What is shown.** The new version, until the reader flips or chooses both. Going on to another comparison shows its
  new version again, while both and the highlight stay. A comparison with one image, which was added or removed,
  shows that one, and its flip is disabled. `state.show` is the reader's choice, `state.shown` what is on screen.
- **Both** are side by side or stacked, whichever draws them larger, at one scale and place. A tap on one shows it
  alone.
- **Fit** is the whole image with 8 dp around it, at most at twice its size. It is the smallest scale; the largest is 16
  of the display's pixels for one of the image's. Two images of different sizes share their top left corner, and Fit holds
  the larger width and height.
- **Zoom.** A pinch, Ctrl or Cmd with the wheel, and a trackpad's pinch in a browser zoom around the pointer. In
  Chromium and Firefox they never zoom the page, because the view consumes them. Safari's trackpad pinch isn't handled:
  Safari sends it as events of its own, which Compose doesn't pass on. The
  button goes to the first change, then from top to bottom through the others, and back to Fit. It starts over once
  the reader has panned or zoomed.
- **Scale and place are kept** as long as the key and the images' sizes in dp are the same: through a flip, both, the
  highlight, another theme, a resize and a restore. Otherwise it starts at Fit.
- **Enlarged pixels** are blended, and squares from 6 of the display's pixels for one of the image's. The image with
  fewer pixels for each dp decides for both, so that a difference in drawing never looks like a change.
- **Dragging** pans a zoomed image and never leaves it. At Fit, a swipe goes to the next comparison, as in `ImageViewer`.
  A second finger cancels a tap and a swipe, and so does the system or the browser when it takes the gesture for its own.
- **Highlight** frames each changed area, 4 dp outside it at any scale, and dims the rest of the image.
- **Loading.** Both images of the current comparison and of its neighbours, held as `ImageViewer` holds them. One that
  is still loading is a placeholder, never a smaller copy, whose blur could pass for a change. One that failed has its
  own message and button, and the other can still be seen. `state.isImageShown` says when the real image is there.
- **Layout.** The top bar and the controls always show and never cover the image. The controls are below it, at least
  144 dp high, or 92 dp in a window from 840 dp wide. In one less than 480 dp high and at least 600 dp wide they are at
  the end side, 360 dp wide. They grow with the text and scroll upright when they are taller than the room; in the
  narrow and wide layouts the image keeps at least 80 dp.
- **Controls.** The labels line is on top. In the narrow and side layouts the pickers and Highlight and Zoom share the
  next line, with Previous, the flip and Next below; in the wide layout pickers, a 420 dp move group and the actions
  are on one line. The move group gives way to 320 dp when the pickers need the room and stays centred. The pickers sit
  side by side when they fit; otherwise they stack one below the other, each with a 48 dp target, and their line
  grows. A picker measures its text and chrome with each part rounded as the layout rounds it, and shortens its text
  only when its button alone does not fit. Before, After and Both are three equal parts in one rounded outline, each a
  48 dp target (a 40 dp band, 48 dp at large text); the chosen part is filled and ticked, and all three lose the tick
  when any ticked label would not fit its part. Highlight and Zoom are 48 dp toggles with a 40 dp `secondaryContainer`
  circle when on, and are disabled when there are no changes. Each picker button shows its text and a turning arrow;
  its Material `DropdownMenu` opens upward with its bottom edge at the controls' top edge (above the picker at the
  side), takes at most 60% of the window's height, scrolls to the chosen option, marks it with a tick and `primary`,
  sends `PickerSelected` once, and restores focus to the picker after a keyboard open or to the image after a pointer
  open. The menu closes when its options become empty or its picker is disabled. In the menu, Up and Down move the
  focus between options, Home and End go to the first and last, the focused option scrolls into view, and the keys
  stop at the ends; Enter or Space chooses it.
- **Tooltips.** Hovering or focusing a control from the keyboard shows Material's plain tooltip with its name and key:
  "Before (F)", "After (F)", "Both (B)", "Highlight (H)", "Zoom to the change (Z)", or a picker's description and key.
  Previous and Next have no key. A tooltip takes no focus or tap and is hidden from screen readers so nothing is read
  twice.
- **Focus.** Focus goes image, Back, top bar actions, pickers, Highlight, Zoom, Previous, the flip parts, Next in every
  arrangement. Keyboard focus draws a 3 dp ring inside each of the view's own controls, in `secondary` except on a
  chosen flip part filled with `primary`, where it is `onPrimary`. A picker whose menu is open shows neither ring nor
  tooltip, since the focus is in the menu. The top bar's buttons show the top bar's own mark, and the image shows none.
  Controls other than the flip parts also show Material's hover and press feedback, clipped to their shape. The image
  has focus unless Tab moved it: clicking a control gives it back, so that the next Space flips. With a menu open,
  Escape, Android's Back and leaving the browser's fullscreen close only the menu. A browser holds a capture-phase
  Escape listener meanwhile, so that the app's own listener does not also go back. Outside fullscreen, a browser's own
  Back goes back in the page's history, which the app handles, menu or not. Each press of a key that opens, chooses in
  or closes a menu acts once: holding it does nothing more, and its next press always works. An open menu also closes
  when the window is resized or its picker is disabled or emptied.
  On a page opened from a link, a browser sends no keys until its own focus is on the app's canvas. A mouse click puts
  it there. A tap does not, because Compose cancels the end of a touch for anything that takes the tap, so after a tap
  keys work only once the app has focused the canvas.
- **Accessibility.** The image is one node with the description of what is shown, a click that flips, and actions for the
  next and the previous comparison. The flip is a radio group of three; Highlight and Zoom are checkboxes; a picker is
  a dropdown list whose merged node gives its description and current text once, such as "Size, Standard", and its
  value is not drawn twice for screen readers; menu options have radio roles and selected states. A live region of its
  own says "Before" or "After" after a flip, and the `announcement` after a move.

| Key | Does |
| --- | --- |
| Space, F | flips; from both, back to the version shown last. Space is a focused control's own |
| B | both, and back |
| Left, Right | the previous and the next comparison |
| H, Z | the highlight; the next change |
| +, −, 0 | zoom in, zoom out, Fit. Plus and minus are the characters typed, wherever the keyboard has them |
| Up, Down, Page Up, Page Down, Home, End, Shift with an arrow | pan |
| Escape, Back | close an open menu without leaving; otherwise leave, when released. The press that closed a menu does not leave |
| Enter, Space on a focused picker or menu option | opens the menu; chooses the focused option. Holding it does nothing more |
| Up, Down, Home, End in an open menu | moves the focused option, which scrolls into view; stops at the ends |
| a picker's key, with Shift | its next option, its previous one |
| `keyActions` | the app's own |

### Files

| File | What it is |
| --- | --- |
| `ImageCompare.kt` | The `ImageCompare` composable. |
| `ImageComparison.kt` | What it takes and sends: `ImageComparison`, `ComparedImage`, `ImageCompareText`, `ComparePicker`, `ImageCompareAction`. |
| `ImageCompareState.kt` | `ImageCompareState` and `rememberImageCompareState`: what is shown, the zoom, and every motion. |
| `ComparePlace.kt` | Internal, pure: Fit, zooming around a point, panning, and the way through the changes. |
| `CompareLayout.kt` | Internal, pure: where the controls go, and both images side by side or stacked. |
| `CompareKeyMeaning.kt` | Internal, pure: what each key does. |
| `CompareInput.kt` | Internal: the gestures, the wheel and the keys. |
| `CompareImages.kt` | Internal: both images of each comparison, as far as they have loaded. |
| `CompareStage.kt`, `CompareMarks.kt` | Internal: the images with their placeholder and error message, the edge and the highlight. |
| `CompareControls.kt` | Internal: the controls' panels and layouts, the Highlight and Zoom toggles, Previous and Next, picker open/close state, and closing a menu that can no longer be used. |
| `CompareFlipControl.kt` | Internal: the Before, After and Both parts, their tick measurement, disabled states and focus ring colours. |
| `ComparePickers.kt` | Internal: picker buttons and their measured widths and stacking, the upward menu, its keys and positioning, and focus rings. |
| `FocusRing.kt` | Internal: the shared 3 dp focus ring a keyboard-focused control draws inside itself. |
| `CompareMenuScroll.kt` | Internal: the one scroll of a picker's menu, which keeps the focused option whole. |
| `KeyRepeats.kt`, `KeyRepeats.jvm.kt`, `KeyRepeats.android.kt`, `KeyRepeats.js.kt` | Internal: whether a key that goes down is a new press or the repeat of one that is held, as each platform tells. |
| `CompareTooltip.kt`, `CompareTooltipText.kt` | Internal: the plain tooltip wrapper, and control names with their key names. |
| `CheckMark.kt` | Internal: the tick used by the flip control and menu options. |
| `CompareMenuState.kt`, `CompareMenuEscape.kt`, `CompareMenuEscape.jvm.kt`, `CompareMenuEscape.android.kt`, `CompareMenuEscape.js.kt` | Internal: menu-open state, dismissal without leaving, and the browser capture-phase listener. |

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, `sage.compose.kmp`, `sage.compose.uitest`
- **Targets:** Android, JVM, JS (when `-Psage.js=true`)
- **Dependencies:** `:common:appcomm`, `:common:images` and `:common:ui:components` (api), `:common:ui:composables`,
  `:common:ui:icons-real`, `:common:web-shell`, Coil

## Tests

- `jvmSharedTest`: the pure rules. They aren't in `commonTest` because Node can't load Compose's Skiko.
- `jvmTest`: the viewer in a desktop Compose UI test over an image loader of its own (`ViewerScene`): moving,
  panning, scale, keys, bars, focus, fullscreen over a fake browser, semantics, loading, failing and retrying.
  The comparison has its own (`CompareScene`): flipping, moving, zooming, what is kept, controls, pickers, menus and
  their keys, held keys, fullscreen with a menu open, layout and text at the widths and densities it supports,
  tooltips, focus order and semantics. They are compiled as device tests too.
- `jvmTest/desktopOnly`: a long image's pixels across its bands, and a comparison's: a flip that changes nothing else,
  the highlight, focus rings on each of the view's controls and menu options, and enlarged pixels.
- Not covered by a test: the browser's own fullscreen, Android's system bars, a GPU's texture limit, and a
  pinch or Ctrl with the wheel in a real browser.
