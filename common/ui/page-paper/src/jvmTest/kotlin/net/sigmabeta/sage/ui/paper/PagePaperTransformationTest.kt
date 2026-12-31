package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntRect
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.transformations
import coil3.toBitmap
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.logging.BasicHatchet
import net.sigmabeta.sage.pdf.PdfBoxImageDecoder
import net.sigmabeta.sage.pdf.PdfFile
import net.sigmabeta.sage.pdf.PdfImageFetcher
import net.sigmabeta.sage.testing.setUpSkiko
import okio.FileSystem
import java.awt.image.BufferedImage
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A thumbnail loaded through Coil, as an app loads one. */
class PagePaperTransformationTest {
    @BeforeTest
    fun setUp() = setUpSkiko()

    private suspend fun thumbnail(page: BufferedImage?, paper: PagePaper): Shown {
        val path = ScanFixtures.pdf(page)
        val context = PlatformContext.INSTANCE
        val loader = ImageLoader.Builder(context)
            .components {
                add(PdfImageFetcher.Factory({ PdfFile(path, fromNetwork = false) }, FileSystem.SYSTEM))
                add(PdfBoxImageDecoder.Factory(BasicHatchet()))
            }
            .build()
        val request = ImageRequest.Builder(context)
            .data(ScanFixtures.config.copy(pageNumber = 0, maxWidth = 306, maxHeight = 396))
            .transformations(PagePaperTransformation(paper))
            .build()
        val result = assertIs<SuccessResult>(loader.execute(request))
        return Shown(result.image.toBitmap().asComposeImageBitmap())
    }

    @Test
    fun aPageLoadsOnTheChosenPaper() = runTest {
        for (page in listOf(null, ScanFixtures.blackAndWhite(), ScanFixtures.grey())) {
            for (paper in PagePaper.entries) {
                val shown = thumbnail(page, paper)
                val case = "${page?.type ?: "typeset"} on $paper"
                assertTrue(shown.shareOfPaper(IntRect(300, 462, 560, 490), paper, 0.08f) > 0.99f, case)
                assertTrue(shown.at(74f, ScanFixtures.lineY(3, 3) - 3f).distanceTo(paper.paperColor) > 0.4f, case)
            }
        }
    }
}
