package net.sigmabeta.sage.pdf

/** Lets an app wrap each page render in its own trace section. SAGE itself traces nothing. */
interface PdfRenderTrace {
    /** Runs [block], which does not suspend, and returns its result. */
    fun <T> around(block: () -> T): T

    companion object {
        val None = object : PdfRenderTrace {
            override fun <T> around(block: () -> T): T = block()
        }
    }
}
