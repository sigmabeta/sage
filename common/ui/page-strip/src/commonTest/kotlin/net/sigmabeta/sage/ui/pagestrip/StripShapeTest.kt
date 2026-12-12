package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class StripShapeTest {
    private val shape = StripShape(
        documents = listOf(StripDocumentShape(2, 0.5f), StripDocumentShape(3, 0.5f)),
        keys = listOf(1L, 2L),
        opened = listOf(true, true),
        gap = 40f,
        viewport = Size(400f, 1000f),
    )

    @Test
    fun theLayoutAtTheSameZoomIsBuiltOnce() {
        assertSame(shape.layout(zoom = 2f), shape.layout(zoom = 2f))
    }

    @Test
    fun aNewZoomOrViewportGetsItsOwnLayout() {
        val atTwo = shape.layout(zoom = 2f)

        val atThree = shape.layout(zoom = 3f)
        val elsewhere = shape.layout(zoom = 3f, viewport = Size(800f, 1000f))

        assertNotSame(atTwo, atThree)
        assertEquals(3f, atThree.zoom)
        assertEquals(800f, elsewhere.viewportWidth)
        assertEquals(DocumentStripLayout(shape.documents, 400f, 1000f, zoom = 2f, gap = 40f), shape.layout(zoom = 2f))
    }
}
