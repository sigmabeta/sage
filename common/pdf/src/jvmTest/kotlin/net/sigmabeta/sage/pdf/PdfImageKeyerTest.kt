package net.sigmabeta.sage.pdf

import coil3.PlatformContext
import coil3.request.Options
import net.sigmabeta.sage.images.PdfSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class PdfImageKeyerTest {
    private val options = Options(PlatformContext.INSTANCE)

    private val config = PdfConfigById(
        documentId = 42L,
        pageNumber = 3,
        isAltSelected = true,
        pdfSize = PdfSize.FILL,
        maxWidth = 800,
        maxHeight = 1000,
        cacheVersion = 7L,
    )

    @Test
    fun keyHasEveryComponentAndTheHooksValue() {
        val keyer = PdfImageKeyer { "partC" }

        assertEquals("pdf-42-partC-alt=true-3-800-1000-v=7", keyer.key(config, options))
    }

    @Test
    fun hookValueDistinguishesOtherwiseIdenticalConfigs() {
        val partA = PdfImageKeyer { "A" }.key(config, options)
        val partB = PdfImageKeyer { "B" }.key(config, options)

        assertNotEquals(partA, partB)
    }

    @Test
    fun hookSeesTheConfigBeingKeyed() {
        val keyer = PdfImageKeyer { "doc${it.documentId}" }

        assertEquals("pdf-42-doc42-alt=true-3-800-1000-v=7", keyer.key(config, options))
    }

    @Test
    fun defaultHookAddsNothingUnique() {
        val key = PdfImageKeyer().key(config, options)

        assertEquals("pdf-42--alt=true-3-800-1000-v=7", key)
    }

    @Test
    fun otherFieldsChangeTheKey() {
        val keyer = PdfImageKeyer { "p" }
        val base = keyer.key(config, options)

        assertNotEquals(base, keyer.key(config.copy(pageNumber = 4), options))
        assertNotEquals(base, keyer.key(config.copy(isAltSelected = false), options))
        assertNotEquals(base, keyer.key(config.copy(maxWidth = 801), options))
        assertNotEquals(base, keyer.key(config.copy(cacheVersion = 8L), options))
    }
}
