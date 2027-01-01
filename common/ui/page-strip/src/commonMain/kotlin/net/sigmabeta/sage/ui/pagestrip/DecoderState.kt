package net.sigmabeta.sage.ui.pagestrip

import net.sigmabeta.sage.pdf.DocumentRegionDecoder

/** Where [rememberDocumentRegionDecoder] has got to in opening a document. */
sealed interface DecoderState {
    /** Still opening, which [PageStrip] shows as a null decoder: nothing drawn. */
    data object Loading : DecoderState

    /** Open, and closed again when it leaves the composition. */
    data class Ready(val decoder: DocumentRegionDecoder) : DecoderState

    /**
     * Could not be opened, for example with no network or a broken file. [cause] can be an [Error], such as a
     * stack overflow in a malformed file. [retry] opens the document
     * again, going back to [Loading].
     */
    class Failed(val cause: Throwable, val retry: () -> Unit = {}) : DecoderState
}

/** The decoder when [DecoderState.Ready], for [PageStrip]; null while loading or after a failure. */
val DecoderState.decoderOrNull: DocumentRegionDecoder? get() = (this as? DecoderState.Ready)?.decoder
