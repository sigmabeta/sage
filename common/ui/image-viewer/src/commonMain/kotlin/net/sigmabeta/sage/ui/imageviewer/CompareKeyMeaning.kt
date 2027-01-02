package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.input.key.Key

/** What a key does in the comparison. */
internal sealed interface CompareKeyMeaning {
    /** Shows the other image, or from both the one that was last shown alone. */
    data object Flip : CompareKeyMeaning

    /** Shows both images, or goes back to the one that was last shown alone. */
    data object ToggleBoth : CompareKeyMeaning

    data object ToggleHighlight : CompareKeyMeaning

    /** Goes to the next changed area. */
    data object ZoomToChange : CompareKeyMeaning

    data class ZoomBy(val factor: Float) : CompareKeyMeaning

    data object Fit : CompareKeyMeaning

    /** What the key does in an [ImageViewer] too. */
    data class AsInViewer(val meaning: KeyMeaning) : CompareKeyMeaning
}

/**
 * What [key] does, or null for a key the comparison leaves alone.
 *
 * @param isOnControl whether a control has the focus, rather than the image. Space is the control's then.
 */
internal fun compareKeyMeaning(key: Key, isShiftPressed: Boolean, isOnControl: Boolean): CompareKeyMeaning? =
    when (key) {
        Key.Spacebar -> CompareKeyMeaning.Flip.takeUnless { isOnControl }
        Key.F -> CompareKeyMeaning.Flip
        Key.B -> CompareKeyMeaning.ToggleBoth
        Key.H -> CompareKeyMeaning.ToggleHighlight
        Key.Z -> CompareKeyMeaning.ZoomToChange
        else -> scaleKeyMeaning(key) ?: viewerKeyMeaning(key, isShiftPressed)
    }

/** Without Shift, the key with the plus on it is the equals sign on many keyboards. */
private fun scaleKeyMeaning(key: Key): CompareKeyMeaning? = when (key) {
    Key.Plus, Key.Equals, Key.NumPadAdd -> CompareKeyMeaning.ZoomBy(ZOOM_STEP)
    Key.Minus, Key.NumPadSubtract -> CompareKeyMeaning.ZoomBy(1f / ZOOM_STEP)
    Key.Zero, Key.NumPad0 -> CompareKeyMeaning.Fit
    else -> null
}

private fun viewerKeyMeaning(key: Key, isShiftPressed: Boolean): CompareKeyMeaning? =
    keyMeaning(key, isShiftPressed)
        ?.takeUnless { it == KeyMeaning.ToggleControls }
        ?.let(CompareKeyMeaning::AsInViewer)

/** How much larger the plus key and one notch of the wheel make the image. */
internal const val ZOOM_STEP = 1.25f
