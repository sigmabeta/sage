package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.list.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavScaffoldPolicyTest {
    private fun item(key: String, placement: ShellNavPlacement = ShellNavPlacement.Both) =
        ShellNavItem(key = key, label = key, icon = {}, placement = placement)

    private val home = item("home")
    private val search = item("search")
    private val profile = item("profile", ShellNavPlacement.RailOnly)
    private val items = listOf(home, search, profile)

    @Test
    fun `compact windows with the nav bar shown use the bottom bar`() {
        assertEquals(NavLayout.BottomBar, navLayoutFor(WidthClass.COMPACT, showNavBar = true))
    }

    @Test
    fun `medium windows with the nav bar shown use the rail`() {
        assertEquals(NavLayout.Rail, navLayoutFor(WidthClass.MEDIUM, showNavBar = true))
    }

    @Test
    fun `expanded windows with the nav bar shown use the rail`() {
        assertEquals(NavLayout.Rail, navLayoutFor(WidthClass.EXPANDED, showNavBar = true))
    }

    @Test
    fun `hiding the nav bar removes it on every width class`() {
        assertEquals(NavLayout.None, navLayoutFor(WidthClass.COMPACT, showNavBar = false))
        assertEquals(NavLayout.None, navLayoutFor(WidthClass.MEDIUM, showNavBar = false))
        assertEquals(NavLayout.None, navLayoutFor(WidthClass.EXPANDED, showNavBar = false))
    }

    @Test
    fun `the rail shows every item`() {
        assertEquals(items, navItemsFor(NavLayout.Rail, items))
    }

    @Test
    fun `the bottom bar omits rail-only items and keeps their order`() {
        assertEquals(listOf(home, search), navItemsFor(NavLayout.BottomBar, items))
    }

    @Test
    fun `no layout shows items when the nav bar is hidden`() {
        assertEquals(emptyList(), navItemsFor(NavLayout.None, items))
    }

    @Test
    fun `a matching item is selected in the rail and the bar`() {
        assertTrue(isNavItemSelected(home, selectedKey = "home", layout = NavLayout.Rail))
        assertTrue(isNavItemSelected(home, selectedKey = "home", layout = NavLayout.BottomBar))
    }

    @Test
    fun `a rail-only item is selected in the rail but never in the bottom bar`() {
        assertTrue(isNavItemSelected(profile, selectedKey = "profile", layout = NavLayout.Rail))
        assertFalse(isNavItemSelected(profile, selectedKey = "profile", layout = NavLayout.BottomBar))
    }

    @Test
    fun `an item whose key is not selected is unselected`() {
        assertFalse(isNavItemSelected(search, selectedKey = "home", layout = NavLayout.BottomBar))
        assertFalse(isNavItemSelected(home, selectedKey = null, layout = NavLayout.BottomBar))
    }

    @Test
    fun `the rail pads start and vertical edges only`() {
        assertEquals(WindowInsetsSides.Start + WindowInsetsSides.Vertical, railInsetSides)
    }

    @Test
    fun `the column consumes the start inset only beside the rail`() {
        assertEquals(WindowInsetsSides.Start, columnConsumedInsetSides(railVisible = true))
        assertNull(columnConsumedInsetSides(railVisible = false))
    }

    @Test
    fun `list side insets are end only beside the rail and horizontal without it`() {
        assertEquals(WindowInsetsSides.End, listSideInsetSides(railVisible = true))
        assertEquals(WindowInsetsSides.Horizontal, listSideInsetSides(railVisible = false))
    }

    @Test
    fun `the snackbar keeps clear of the bottom edge only when no bottom bar covers it`() {
        assertEquals(WindowInsetsSides.Horizontal, snackbarInsetSides(bottomBarVisible = true))
        assertEquals(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
            snackbarInsetSides(bottomBarVisible = false),
        )
    }

    @Test
    fun `content consumes the bottom navigation bar only while the bottom bar shows`() {
        assertEquals(WindowInsetsSides.Bottom, contentConsumedInsetSides(bottomBarVisible = true))
        assertNull(contentConsumedInsetSides(bottomBarVisible = false))
    }

    @Test
    fun `the bottom overlay pads horizontal and bottom edges`() {
        assertEquals(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom, bottomOverlayInsetSides)
    }

    @Test
    fun `a shown overlay reserves its measured height`() {
        assertEquals(
            64.dp,
            reservedBottomOverlayHeight(measuredHeight = 64.dp, showOverlay = true, hasOverlay = true),
        )
    }

    @Test
    fun `an overlay hidden by chrome reserves nothing`() {
        assertEquals(
            0.dp,
            reservedBottomOverlayHeight(measuredHeight = 64.dp, showOverlay = false, hasOverlay = true),
        )
    }

    @Test
    fun `no overlay reserves nothing even while chrome shows it`() {
        assertEquals(
            0.dp,
            reservedBottomOverlayHeight(measuredHeight = 64.dp, showOverlay = true, hasOverlay = false),
        )
    }

    @Test
    fun `an overlay that has not measured yet reserves nothing`() {
        assertEquals(
            0.dp,
            reservedBottomOverlayHeight(measuredHeight = null, showOverlay = true, hasOverlay = true),
        )
    }

    @Test
    fun `always collapse attaches the nested-scroll connection at every height`() {
        assertTrue(shouldAttachTopBarNestedScroll(TopBarCollapse.Always, windowHeight = 0.dp))
        assertTrue(shouldAttachTopBarNestedScroll(TopBarCollapse.Always, windowHeight = 480.dp))
        assertTrue(shouldAttachTopBarNestedScroll(TopBarCollapse.Always, windowHeight = 1200.dp))
    }

    @Test
    fun `short-windows collapse attaches below the default 480 dp height`() {
        val collapse = TopBarCollapse.ShortWindowsOnly()
        assertTrue(shouldAttachTopBarNestedScroll(collapse, windowHeight = 479.dp))
        assertFalse(shouldAttachTopBarNestedScroll(collapse, windowHeight = 480.dp))
        assertFalse(shouldAttachTopBarNestedScroll(collapse, windowHeight = 481.dp))
    }

    @Test
    fun `short-windows collapse respects a custom max height`() {
        val collapse = TopBarCollapse.ShortWindowsOnly(maxHeight = 300.dp)
        assertTrue(shouldAttachTopBarNestedScroll(collapse, windowHeight = 299.dp))
        assertFalse(shouldAttachTopBarNestedScroll(collapse, windowHeight = 300.dp))
    }

    @Test
    fun `ShellChrome defaults show every part`() {
        assertEquals(ShellChrome(true, true, true), ShellChrome.Default)
    }
}
