package net.sigmabeta.sage.logging

/**
 * Fixed-width formatting shared by the Hatchet line prefixes. Both the stack-tagged and routed
 * loggers pad or center-ellipsize their fields through this, so their lines cannot drift.
 */
internal object LogFormat {
    const val TAG_WIDTH = 16
    const val THREAD_NAME_WIDTH = 16
    private const val ELLIPSIS = "..."

    /** Pads [text] to [width], or center-ellipsizes it when longer. */
    fun formatFixedWidth(text: String, width: Int): String = when {
        text.length == width -> text

        text.length < width -> text.padEnd(width)

        else -> {
            val keep = width - ELLIPSIS.length
            val head = (keep + 1) / 2
            val tail = keep / 2
            text.substring(0, head) + ELLIPSIS + text.substring(text.length - tail)
        }
    }
}
