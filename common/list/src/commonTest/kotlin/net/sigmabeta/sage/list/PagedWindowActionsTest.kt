package net.sigmabeta.sage.list

import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PagedWindowActionsTest {
    @Test
    fun `init opens the first page`() = pagingTest {
        act { assertTrue(handleAction(SageAction.InitNoArgs)) }

        assertEquals(listOf(PageRequest(0, 10)), requests)
    }

    @Test
    fun `init with a page number opens that page`() = pagingTest {
        act { assertTrue(handleAction(SageAction.InitWithPageNumber(id = 7L, pageNumber = 3L))) }

        assertEquals(listOf(PageRequest(30, 10)), requests)
    }

    @Test
    fun `load more requested appends`() = pagingTest {
        opened(11..20, offset = 10)

        act { assertTrue(handleAction(SageAction.LoadMoreRequested)) }

        assertEquals(PageRequest(20, 10), lastRequest)
    }

    @Test
    fun `load previous requested prepends`() = pagingTest {
        opened(11..20, offset = 10)

        act { assertTrue(handleAction(SageAction.LoadPreviousRequested)) }

        assertEquals(PageRequest(0, 10), lastRequest)
    }

    @Test
    fun `a paging action with nothing to load is still handled`() = pagingTest {
        opened(1..5)

        act {
            assertTrue(handleAction(SageAction.LoadMoreRequested))
            assertTrue(handleAction(SageAction.LoadPreviousRequested))
        }

        assertEquals(1, requests.size)
    }

    @Test
    fun `other actions are left to the screen`() = pagingTest {
        act {
            assertFalse(handleAction(SageAction.Resume))
            assertFalse(handleAction(SageAction.InitWithId(1L)))
            assertFalse(handleAction(SageAction.Noop))
        }

        assertTrue(requests.isEmpty())
    }
}
