package net.sigmabeta.sage.ui.library

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How wide the entries are, so that a row that goes on never looks like one that ends. */
class ShelfEntryWidthTest {
    /** After the 16 dp margin, 96 dp a step: three entries and 58 of 88 dp of a fourth. */
    @Test
    fun anEntryThatIsClearlyCutKeepsItsWidth() = assertWidth(88.dp, cardWidth = 362.dp, entryWidth = 88.dp)

    /** Exactly six steps of 112 dp. Five and a half take their place. */
    @Test
    fun entriesThatWouldFitExactlyAreWidened() = assertWidth(114.909.dp, cardWidth = 688.dp, entryWidth = 104.dp)

    /** 83 of 88 dp of the fourth would show. */
    @Test
    fun anEntryThatIsAlmostWholeIsCutInHalf() = assertWidth(99.143.dp, cardWidth = 387.dp, entryWidth = 88.dp)

    @Test
    fun aShelfThatDoesNotOverflowKeepsItsWidth() =
        assertWidth(104.dp, cardWidth = 688.dp, entryWidth = 104.dp, count = 5)

    /** At large text 40 of 140 dp would show, but none of the picture in its middle. Widened they would be 219 dp. */
    @Test
    fun anEntryCutBesideItsPictureIsNarrowed() = assertWidth(128.dp, cardWidth = 352.dp, entryWidth = 140.dp)

    /** 105 of 140 dp would show, and the whole picture, as if the row ended there. */
    @Test
    fun anEntryCutBehindItsPictureIsNarrowed() = assertWidth(105.714.dp, cardWidth = 410.dp, entryWidth = 140.dp)

    /** A circle is wider than a page, so the same cut shows enough of it. */
    @Test
    fun theWidthOfThePictureDecides() {
        assertWidth(140.dp, cardWidth = 371.dp, entryWidth = 140.dp, pictureWidth = 72.dp)
        assertWidth(135.6.dp, cardWidth = 371.dp, entryWidth = 140.dp, pictureWidth = 60.dp)
    }

    @Test
    fun aCardWithRoomForOneEntryKeepsItsWidth() = assertWidth(88.dp, cardWidth = 114.dp, entryWidth = 88.dp)

    /** On every card that overflows, at every text size, a third of the cut entry's picture shows and not all of it. */
    @Test
    fun everyCardCutsAnEntryThroughItsPicture() {
        for (cardWidth in 288..1_400) {
            val (base, pictures) = if (cardWidth < 600) 88 to listOf(60, 72) else 104 to listOf(72, 88)
            for (picture in pictures) {
                for (entryWidth in base..140) {
                    val width = widthOf(cardWidth.dp, entryWidth.dp, picture.dp).value
                    val cut = (cardWidth - 16) % (width + 8)
                    val shows = (cut - (width - picture) / 2) / picture
                    assertTrue(shows in 0.33f..0.951f, "$cardWidth dp card, $entryWidth dp entry, $picture dp: $shows")
                }
            }
        }
    }

    private fun assertWidth(
        expected: Dp,
        cardWidth: Dp,
        entryWidth: Dp,
        pictureWidth: Dp = if (cardWidth < 600.dp) 60.dp else 72.dp,
        count: Int = 50,
    ) = assertEquals(expected.value, widthOf(cardWidth, entryWidth, pictureWidth, count).value, 0.01f)

    private fun widthOf(cardWidth: Dp, entryWidth: Dp, pictureWidth: Dp, count: Int = 50): Dp = shelfEntryWidth(
        cardWidth = cardWidth,
        entryWidth = entryWidth,
        pictureWidth = pictureWidth,
        count = count,
        allowed = (if (cardWidth < 600.dp) 88.dp else 104.dp)..140.dp,
    )
}
