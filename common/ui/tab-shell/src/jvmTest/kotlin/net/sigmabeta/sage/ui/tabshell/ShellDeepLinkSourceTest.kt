package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import cafe.adriel.voyager.core.screen.Screen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The native deep-link queue: a host offers a decoded target, the shell reads it once, and
 * consuming the applied target makes a recreated host unable to replay the link.
 */
class ShellDeepLinkSourceTest {
    private object DetailScreen : Screen {
        override val key: String = "detail"

        @Composable
        override fun Content() = Unit
    }

    private object SearchScreen : Screen {
        override val key: String = "search"

        @Composable
        override fun Content() = Unit
    }

    private val detail = ShellTarget("home", DetailScreen)
    private val search = ShellTarget("search", SearchScreen)

    @Test
    fun `a source starts with nothing pending`() {
        assertNull(MutableShellDeepLinkSource().pending.value)
    }

    @Test
    fun `an offered target stays pending until the shell consumes it`() {
        val source = MutableShellDeepLinkSource()

        source.offer(detail)

        assertEquals(detail, source.pending.value)
        source.consume(detail)
        assertNull(source.pending.value)
    }

    @Test
    fun `a plain launch leaves a pending link alone`() {
        val source = MutableShellDeepLinkSource(detail)

        source.offer(null)

        assertEquals(detail, source.pending.value)
    }

    @Test
    fun `a later link replaces the pending one`() {
        val source = MutableShellDeepLinkSource(detail)

        source.offer(search)

        assertEquals(search, source.pending.value)
    }

    @Test
    fun `the same target can be offered again after it was consumed`() {
        val source = MutableShellDeepLinkSource(detail)
        source.consume(detail)

        source.offer(detail)

        assertEquals(detail, source.pending.value)
    }

    @Test
    fun `consuming an applied target leaves a newer offer pending`() {
        val source = MutableShellDeepLinkSource(detail)

        source.offer(search)
        source.consume(detail)

        assertEquals(search, source.pending.value)
        source.consume(search)
        assertNull(source.pending.value)
    }
}
