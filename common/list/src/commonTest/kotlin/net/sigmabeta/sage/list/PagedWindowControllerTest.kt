package net.sigmabeta.sage.list

import net.sigmabeta.sage.appcomm.LCE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PagedWindowControllerTest {
    @Test
    fun `nothing is requested before the window is opened`() = pagingTest {
        act { loadMore() }
        act { loadPrevious() }

        assertEquals(PagedWindow(), window)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `opening shows loading at once and requests only the first page`() = pagingTest {
        controller.open()
        assertEquals(LCE.Loading(OPERATION), window.content)
        act { }

        assertEquals(listOf(PageRequest(0, 10)), requests)
        answer(content(1..10))

        assertEquals((1..10).longs, ids)
        assertEquals(
            PagedWindow(content = content(1..10), start = 0, end = 10, hasMoreAfter = true),
            window,
        )
        assertTrue(loaders.isEmpty())
    }

    @Test
    fun `load more appends the next page and drops the boundary loader`() = pagingTest {
        opened(1..10)

        act { loadMore() }
        assertEquals(PageRequest(10, 10), lastRequest)
        assertEquals(listOf("rows.load_more"), loaders)

        answer(content(11..20))
        assertEquals((1..20).longs, ids)
        assertTrue(loaders.isEmpty())
    }

    @Test
    fun `a burst of load more requests starts one page request`() = pagingTest {
        opened(1..10)

        repeat(5) { act { loadMore() } }

        assertEquals(listOf(PageRequest(0, 10), PageRequest(10, 10)), requests)
    }

    @Test
    fun `an empty next page keeps rows and stops paging`() = pagingTest {
        opened(1..10)

        act { loadMore() }
        answer(LCE.Content(emptyList()))
        assertEquals((1..10).longs, ids)
        assertTrue(loaders.isEmpty())

        act { loadMore() }
        assertEquals(2, requests.size)
        assertFalse(window.hasMoreAfter)
    }

    @Test
    fun `a short final page still appends but stops further requests`() = pagingTest {
        opened(1..10)

        act { loadMore() }
        answer(content(11..15))
        assertEquals((1..15).longs, ids)

        act { loadMore() }
        assertEquals(2, requests.size)
    }

    @Test
    fun `an initial empty page is empty content and never pages`() = pagingTest {
        act { open() }
        answer(LCE.Content(emptyList()))

        act { loadMore() }
        act { loadPrevious() }

        assertEquals(LCE.Content(emptyList()), window.content)
        assertEquals(1, requests.size)
        assertTrue(window.testItems().isEmpty())
    }

    @Test
    fun `an initial error is the content and never pages`() = pagingTest {
        val error = LCE.Error("custom operation", IllegalStateException("boom"))
        act { open() }
        answer(error)

        act { loadMore() }
        act { loadPrevious() }

        assertEquals(error, window.content)
        assertEquals(1, requests.size)
        assertTrue(window.testItems().isEmpty())
    }

    @Test
    fun `prepending at offset zero does nothing`() = pagingTest {
        opened(1..10)

        act { loadPrevious() }

        assertEquals(1, requests.size)
        assertEquals((1..10).longs, ids)
        assertTrue(loaders.isEmpty())
    }

    @Test
    fun `a window opened at a page prepends earlier rows and stops at zero`() = pagingTest {
        opened(1..10)
        act { openPage(1L) }
        assertEquals(PageRequest(10, 10), lastRequest)
        assertIs<LCE.Loading>(window.content)
        answer(content(11..20))
        assertTrue(window.hasMoreBefore)

        act { loadPrevious() }
        assertEquals(PageRequest(0, 10), lastRequest)
        assertEquals(listOf("rows.load_previous"), loaders)
        answer(content(1..10))

        assertEquals((1..20).longs, ids)
        assertEquals(0, window.start)
        assertTrue(loaders.isEmpty())

        act { loadPrevious() }
        assertEquals(3, requests.size)

        act { loadMore() }
        assertEquals(PageRequest(20, 10), lastRequest)
    }
}
