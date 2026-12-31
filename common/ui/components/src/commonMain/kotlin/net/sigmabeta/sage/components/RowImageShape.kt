package net.sigmabeta.sage.components

/** The frame a row draws its image in. */
enum class RowImageShape {
    /** A 40 dp circle, which crops the image to its middle. */
    CIRCLE,

    /**
     * An upright 3:4 page with slightly rounded corners, for documents: the title at the top of the page stays in the
     * picture. The row is taller to fit it. An image of another ratio is cropped to 3:4 around its middle, so supply a
     * 3:4 one.
     */
    PAGE,
}
