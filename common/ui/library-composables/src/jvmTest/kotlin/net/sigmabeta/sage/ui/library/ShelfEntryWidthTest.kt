package net.sigmabeta.sage.ui.library

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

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

    @Test
    fun aCardWithRoomForOneEntryKeepsItsWidth() = assertWidth(140.dp, cardWidth = 166.dp, entryWidth = 140.dp)

    private fun assertWidth(expected: Dp, cardWidth: Dp, entryWidth: Dp, count: Int = 50) =
        assertEquals(expected.value, shelfEntryWidth(cardWidth, entryWidth, count).value, 0.01f)
}
