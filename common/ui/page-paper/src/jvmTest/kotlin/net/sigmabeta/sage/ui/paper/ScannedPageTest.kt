package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.testing.setUpSkiko
import net.sigmabeta.sage.ui.paper.ScanFixtures.embed
import net.sigmabeta.sage.ui.paper.ScanFixtures.page
import java.awt.image.BufferedImage
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import java.awt.Color as AwtColor

/** A scan's own paper becomes the chosen paper, and its ink stays readable on it. */
class ScannedPageTest {
    @BeforeTest
    fun setUp() = setUpSkiko()

    private companion object {
        /** Blank patches in points: the four corners, the binding, and between two staves. */
        val BLANK = listOf(
            IntRect(12, 12, 60, 60),
            IntRect(550, 12, 600, 60),
            IntRect(12, 735, 60, 780),
            IntRect(550, 735, 600, 780),
            IntRect(0, 400, 30, 440),
            IntRect(300, 462, 560, 490),
        )
    }

    private suspend fun assertReadable(scan: BufferedImage, name: String, leastLine: Map<Int, Float>) {
        ScanFixtures.source(ScanFixtures.pdf(scan)).open(ScanFixtures.config).use { plain ->
            for (paper in PagePaper.entries) {
                for ((sampleSize, least) in leastLine) {
                    val shown = PagePaperDecoder(plain, paper).wholePage(sampleSize)
                    val case = "$name, $paper at $sampleSize"
                    assertReadable(shown, paper, least, case)
                }
            }
        }
    }

    private fun assertReadable(shown: Shown, paper: PagePaper, leastLine: Float, case: String) {
        for (patch in BLANK) {
            val share = shown.shareOfPaper(patch, paper, tolerance = 0.08f)
            assertTrue(share > 0.995f, "$case: only $share of $patch is paper")
        }
        for (staff in 0 until ScanFixtures.STAVES) {
            val strength = shown.lineStrength(staff, line = 2, paper)
            assertTrue(strength >= leastLine, "$case: staff $staff has a line of only $strength")
        }
    }

    @Test
    fun aBlackAndWhiteScanTakesTheChosenPaper() = runTest {
        assertReadable(ScanFixtures.blackAndWhite(), "black and white", mapOf(1 to 0.9f, 2 to 0.6f, 4 to 0.3f))
    }

    @Test
    fun aGreyScanTakesTheChosenPaperAndKeepsItsThinLines() = runTest {
        assertReadable(ScanFixtures.grey(), "grey", mapOf(1 to 0.5f, 2 to 0.35f, 4 to 0.15f))
    }

    /** Scanners and their software often clip the middle of the paper to white and leave the shadows. */
    @Test
    fun aScanThatIsWhiteOnlyInTheMiddleLosesItsShadows() = runTest {
        for (shading in ScanFixtures.Shading.entries) {
            for (noise in listOf(0f, 4f)) {
                val least = mapOf(1 to 0.5f, 2 to 0.35f, 4 to 0.15f)
                assertReadable(ScanFixtures.whiteCentred(shading, noise), "$shading, noise $noise", least)
            }
        }
    }

    /** A dark line one pixel high is most of a cell in an image this small, and must not pass for paper. */
    @Test
    fun aLineAcrossATinyImageStaysInk() = runTest {
        val scan = BufferedImage(37, 48, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 48) {
            val level = if (y == 2) 180 else 238
            for (x in 0 until 37) scan.setRGB(x, y, AwtColor(level, level, level).rgb)
        }
        for (paper in PagePaper.entries) {
            val shown = scan.toComposeImageBitmap().onPaper(paper).pixels()
            for (i in shown.indices) {
                val fromPaper = Color(shown[i]).distanceTo(paper.paperColor)
                val asExpected = if (i / 37 == 2) fromPaper > 0.2f else fromPaper < 0.01f
                assertTrue(asExpected, "$paper: ${i % 37}, ${i / 37} is $fromPaper from paper")
            }
        }
    }

    /**
     * Measured where the notes are, against the ink the scan really has there: with ink over without. The rest
     * is fainter than what counts as noise.
     */
    @Test
    fun smallThumbnailsKeepTheirInk() = runTest {
        val notes = IntRect(66, 84, 260, 740)
        for ((height, least) in mapOf(48 to 0.45f, 96 to 0.65f, 144 to 0.7f, 198 to 0.85f)) {
            val inked = ScanFixtures.thumbnail(ScanFixtures.grey(), height)
            val bare = ScanFixtures.thumbnail(ScanFixtures.grey(inked = false), height)
            val missing = Shown(inked).inkIn(notes, PagePaper.LIGHT) - Shown(bare).inkIn(notes, PagePaper.LIGHT)
            for (paper in PagePaper.entries) {
                val shown = Shown(inked.onPaper(paper)).inkIn(notes, paper)
                assertTrue(shown > missing * least, "$paper, $height high: $shown of $missing")
            }
        }
    }

    /** Yellowed paper: each colour is judged against the paper's own, so no tint is left. */
    @Test
    fun aYellowedScanLeavesNoTint() = runTest {
        val scan = BufferedImage(612, 792, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until scan.height) for (x in 0 until scan.width) scan.setRGB(x, y, AwtColor(236, 224, 190).rgb)
        for (staff in 0 until ScanFixtures.STAVES) {
            val y = ScanFixtures.lineY(staff, 2).toInt()
            for (x in 40 until 572) scan.setRGB(x, y, AwtColor(60, 50, 40).rgb)
        }
        for (paper in PagePaper.entries) {
            val shown = PagePaperDecoder(ImageDecoder(scan), paper).wholePage(sampleSize = 1)
            for (patch in BLANK) assertTrue(shown.shareOfPaper(patch, paper, 0.01f) == 1f, "$paper, $patch")
            assertTrue(shown.lineStrength(4, 2, paper) > 0.8f, "$paper")
        }
    }

    /** Paper with almost no blue and a white speck on it, and images smaller than the grid of paper levels. */
    @Test
    fun oddPagesStillComeOutOnPaper() = runTest {
        for ((width, height) in listOf(306 to 396, 5 to 3, 1 to 1)) {
            for (level in 0..2) {
                val scan = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                val yellow = AwtColor(255, 255, level).rgb
                for (y in 0 until height) for (x in 0 until width) scan.setRGB(x, y, yellow)
                scan.setRGB(width / 2, height / 2, AwtColor.WHITE.rgb)
                val shown = scan.toComposeImageBitmap().onPaper(PagePaper.LIGHT).pixels()
                assertTrue(shown.all { Color(it).red == 1f && Color(it).green == 1f }, "$width x $height, $level")
            }
        }
    }

    /** A grey scan pasted over the top half, and staves drawn as vector ink below and across its edge. */
    @Test
    fun aPageOfScanAndTypesetInkShowsBothOnOnePaper() = runTest {
        val scan = ScanFixtures.grey().getSubimage(0, 0, 2550, 1650)
        val image = BufferedImage(2550, 1650, BufferedImage.TYPE_BYTE_GRAY)
        image.raster.setRect(scan.data.createTranslatedChild(0, 0))
        val path = ScanFixtures.document { document ->
            document.page { content ->
                content.drawImage(document.embed(image), 0f, 396f, ScanFixtures.PAGE_WIDTH, 396f)
                content.setNonStrokingColor(AwtColor.BLACK)
                content.addRect(200f, 340f, 100f, 112f)
                content.fill()
            }
        }
        ScanFixtures.source(path).open(ScanFixtures.config).use { plain ->
            for (paper in PagePaper.entries) {
                val shown = PagePaperDecoder(plain, paper).wholePage(sampleSize = 2)
                for (patch in listOf(IntRect(576, 12, 606, 388), IntRect(12, 404, 180, 780))) {
                    val share = shown.shareOfPaper(patch, paper, tolerance = 0.08f)
                    assertTrue(share > 0.995f, "$paper: only $share of $patch is paper")
                }
                for (y in listOf(350f, 385f, 407f, 440f)) {
                    val ink = shown.at(250f, y)
                    assertTrue(ink.distanceTo(paper.contentColor) < 0.02f, "$paper at $y: $ink")
                }
            }
        }
    }

    @Test
    fun aThumbnailOfAScanTakesTheChosenPaper() = runTest {
        ScanFixtures.source(ScanFixtures.pdf(ScanFixtures.grey())).open(ScanFixtures.config).use { plain ->
            val thumbnail = plain.decodeRegion(IntRect(0, 0, 2448, 3168), sampleSize = 16)
            for (paper in PagePaper.entries) {
                val shown = Shown(thumbnail.onPaper(paper))
                for (patch in BLANK) assertTrue(shown.shareOfPaper(patch, paper, 0.1f) > 0.99f, "$paper, $patch")
                assertTrue(shown.at(74f, ScanFixtures.lineY(3, 3) - 3f).distanceTo(paper.paperColor) > 0.4f, "$paper")
            }
        }
    }
}
