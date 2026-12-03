package net.sigmabeta.sage.pdf

import okio.Path

/**
 * Tells an app that a PDF file could not be rendered, so it can decide what to do about the file
 * (delete it so the next request downloads it again, report it, or nothing). SAGE never touches the
 * file itself, and rethrows the failure after calling this.
 */
fun interface PdfRenderFailureHandler {
    fun onRenderFailed(file: Path, cause: Throwable)

    companion object {
        /** Does nothing: the failure is only rethrown. */
        val None = PdfRenderFailureHandler { _, _ -> }
    }
}
