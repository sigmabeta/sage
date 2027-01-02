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
 * @param codePoint the character it types, if any. A browser names a key after its place on an English keyboard, so
 *   only the character tells plus and minus on others.
 */
internal fun compareKeyMeaning(
    key: Key,
    isShiftPressed: Boolean,
    isOnControl: Boolean,
    codePoint: Int = 0,
): CompareKeyMeaning? = scaleKeyMeaning(key, codePoint) ?: when (key) {
    Key.Spacebar -> CompareKeyMeaning.Flip.takeUnless { isOnControl }
    Key.F -> CompareKeyMeaning.Flip
    Key.B -> CompareKeyMeaning.ToggleBoth
    Key.H -> CompareKeyMeaning.ToggleHighlight
    Key.Z -> CompareKeyMeaning.ZoomToChange
    else -> viewerKeyMeaning(key, isShiftPressed)
}

private fun scaleKeyMeaning(key: Key, codePoint: Int): CompareKeyMeaning? = when {
    isPlus(key, codePoint) -> CompareKeyMeaning.ZoomBy(ZOOM_STEP)
    isMinus(key, codePoint) -> CompareKeyMeaning.ZoomBy(1f / ZOOM_STEP)
    key == Key.Zero || key == Key.NumPad0 -> CompareKeyMeaning.Fit
    else -> null
}

private fun isPlus(key: Key, codePoint: Int): Boolean = when {
    key == Key.NumPadAdd -> true

    // Without Shift, the key with the plus on it types the equals sign on many keyboards.
    isCharacter(codePoint) -> codePoint == '+'.code || (key == Key.Equals && codePoint == '='.code)

    else -> key == Key.Plus || key == Key.Equals
}

private fun isMinus(key: Key, codePoint: Int): Boolean = when {
    key == Key.NumPadSubtract -> true
    isCharacter(codePoint) -> codePoint == '-'.code
    else -> key == Key.Minus
}

/** Not for a control character, nor for what the desktop sends for a key that types nothing. */
private fun isCharacter(codePoint: Int): Boolean = codePoint > ' '.code && codePoint != Char.MAX_VALUE.code

private fun viewerKeyMeaning(key: Key, isShiftPressed: Boolean): CompareKeyMeaning? =
    keyMeaning(key, isShiftPressed)
        ?.takeUnless { it == KeyMeaning.ToggleControls }
        ?.let(CompareKeyMeaning::AsInViewer)

/** How much larger the plus key and one notch of the wheel make the image. */
internal const val ZOOM_STEP = 1.25f
