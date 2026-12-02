package net.sigmabeta.sage.list

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.withTimeout
import net.sigmabeta.sage.appcomm.LCE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Dedupe, failure, end-of-content, reopening and offset edge cases. */
class PagedWindowRobustnessTest {
    // Dedupe

    @Test
    fun `duplicates within the first page are dropped and the next offset counts them`() = pagingTest {
        act { open() }
        answer(LCE.Content(rows(1..8) + rows(7..8)))
        assertEquals((1..8).longs, ids)
        assertTrue(window.hasMoreAfter)

        act { loadMore() }
        assertEquals(PageRequest(10, 10), lastRequest)
    }

    @Test
    fun `appending an overlapping page keeps each row once and the copy already shown`() = pagingTest {
        opened(1..10)

        act { loadMore() }
        answer(LCE.Content((6L..15L).map { Row(it, "new") }))

        assertEquals((1..15).longs, ids)
        val texts = assertIs<LCE.Content<List<Row>>>(window.content).data.map { it.text }
        assertEquals((1..10).map { "Row $it" } + List(5) { "new" }, texts)
    }

    @Test
    fun `after an overlapping append the next offset follows what was fetched`() = pagingTest {
        opened(1..10)
        act { loadMore() }
        // Five rows were inserted above the window, so everything moved down by five.
        answer(content(6..15))

        act { loadMore() }
        assertEquals(PageRequest(20, 10), lastRequest)
        answer(content(16..25))
        assertEquals((1..25).longs, ids)
    }

    @Test
    fun `prepending an overlapping page keeps each row once`() = pagingTest {
        opened(11..20, offset = 10)

        act { loadPrevious() }
        // Three rows were deleted above the window, so everything moved up by three.
        answer(content(4..13))

        assertEquals((4..20).longs, ids)
        assertEquals(0, window.start)
    }

    @Test
    fun `duplicates within a prepended page are dropped`() = pagingTest {
        opened(11..20, offset = 10)

        act { loadPrevious() }
        answer(LCE.Content(rows(1..9) + rows(9..9)))

        assertEquals((1..9).longs + (11..20).longs, ids)
    }

    @Test
    fun `an append after a deduplicated prepend continues from the end`() = pagingTest {
        opened(11..20, offset = 10)
        act { loadPrevious() }
        answer(content(4..13))

        act { loadMore() }

        assertEquals(PageRequest(20, 10), lastRequest)
    }

    // End of content

    @Test
    fun `an exactly full last page is followed by one empty page`() = pagingTest {
        opened(1..10)
        act { loadMore() }
        answer(content(11..20))
        assertTrue(window.hasMoreAfter)

        act { loadMore() }
        assertEquals(PageRequest(20, 10), lastRequest)
        answer(LCE.Content(emptyList()))

        repeat(3) { act { loadMore() } }
        assertEquals(3, requests.size)
        assertEquals((1..20).longs, ids)
    }

    @Test
    fun `a full appended page of only duplicates keeps rows and the next trigger continues past it`() = pagingTest {
        opened(1..10)

        act { loadMore() }
        // Ten rows were inserted above the window, so the next page is the one already shown.
        answer(content(1..10))
        assertEquals((1..10).longs, ids)
        assertTrue(window.hasMoreAfter)
        assertEquals(20, window.end)
        assertFalse(window.loadingMore)

        act { loadMore() }
        assertEquals(PageRequest(20, 10), lastRequest)
        answer(content(11..20))
        assertEquals((1..20).longs, ids)
    }

    @Test
    fun `a short appended page of only duplicates stops paging`() = pagingTest {
        opened(1..10)

        act { loadMore() }
        answer(content(1..9))
        repeat(3) { act { loadMore() } }

        assertEquals(2, requests.size)
        assertEquals((1..10).longs, ids)
    }

    @Test
    fun `a source that ignores the offset is asked once per trigger and never by itself`() = pagingTest {
        opened(1..10)

        for (trigger in 1..5) {
            act { loadMore() }
            answer(content(1..10))
            testAdvance(60_000)

            assertEquals(1 + trigger, requests.size)
            assertEquals(PageRequest(10 * trigger, 10), lastRequest)
            assertEquals((1..10).longs, ids)
            assertFalse(window.loadingMore)
        }
    }

    @Test
    fun `a prepended page of only duplicates moves up and ends at zero`() = pagingTest {
        opened(21..30, offset = 20)

        act { loadPrevious() }
        answer(content(21..30))
        act { loadPrevious() }
        answer(content(21..30))
        repeat(3) { act { loadPrevious() } }

        assertEquals(listOf(20, 10, 0), requests.map { it.offset })
        assertEquals((21..30).longs, ids)
    }

    @Test
    fun `a short first page never loads more`() = pagingTest {
        opened(1..9)

        act { loadMore() }

        assertEquals(1, requests.size)
    }

    @Test
    fun `a short prepended page is kept and stops paging up`() = pagingTest {
        opened(21..30, offset = 20)

        act { loadPrevious() }
        answer(content(11..15))
        assertEquals((11..15).longs + (21..30).longs, ids)
        assertEquals(10, window.start)

        act { loadPrevious() }
        assertEquals(2, requests.size)
        act { loadMore() }
        assertEquals(PageRequest(30, 10), lastRequest)
    }

    @Test
    fun `an empty prepended page keeps rows and stops paging up`() = pagingTest {
        opened(21..30, offset = 20)

        act { loadPrevious() }
        answer(LCE.Content(emptyList()))
        act { loadPrevious() }

        assertEquals(2, requests.size)
        assertEquals((21..30).longs, ids)
        assertFalse(window.loadingPrevious)
    }

    // Failure

    @Test
    fun `a failed append keeps rows, drops the loader and can be retried`() = pagingTest {
        opened(1..10)
        act { loadMore() }

        answer(LCE.Error(OPERATION, IllegalStateException("boom")))
        assertEquals((1..10).longs, ids)
        assertTrue(loaders.isEmpty())

        act { loadMore() }
        assertEquals(PageRequest(10, 10), lastRequest)
        assertEquals(3, requests.size)
        answer(content(11..20))
        assertEquals((1..20).longs, ids)
    }

    @Test
    fun `a throwing append keeps rows, drops the loader and can be retried`() = pagingTest {
        opened(1..10)
        act { loadMore() }

        answerWith { error("boom") }
        assertEquals((1..10).longs, ids)
        assertTrue(loaders.isEmpty())
        assertTrue(uncaught.isEmpty())

        act { loadMore() }
        answer(content(11..20))
        assertEquals((1..20).longs, ids)
    }

    @Test
    fun `a failed or throwing prepend keeps rows, drops the loader and can be retried`() = pagingTest {
        opened(11..20, offset = 10)
        act { loadPrevious() }
        answer(LCE.Error(OPERATION, IllegalStateException("boom")))
        assertEquals((11..20).longs, ids)
        assertTrue(loaders.isEmpty())

        act { loadPrevious() }
        answerWith { error("boom") }
        assertEquals((11..20).longs, ids)
        assertTrue(loaders.isEmpty())
        assertTrue(uncaught.isEmpty())

        act { loadPrevious() }
        answer(content(1..10))
        assertEquals((1..20).longs, ids)
    }

    @Test
    fun `a throwing first page is an error and reopening retries`() = pagingTest {
        val boom = IllegalStateException("boom")
        act { open() }

        answerWith { throw boom }
        assertEquals(LCE.Error(OPERATION, boom), window.content)
        assertTrue(uncaught.isEmpty())

        opened(1..10)
        assertEquals((1..10).longs, ids)
    }

    @Test
    fun `a page that times out is a failed page`() = pagingTest {
        opened(1..10)
        act { loadMore() }
        answerWith { withTimeout(1) { delay(2).let { content(11..20) } } }
        testAdvance(1)

        assertEquals((1..10).longs, ids)
        assertTrue(loaders.isEmpty())
    }

    @Test
    fun `a cancellation thrown by fetch while the scope is active is a failed page`() = pagingTest {
        opened(1..10)
        act { loadMore() }
        answerWith { throw CancellationException("someone else's job") }

        assertEquals((1..10).longs, ids)
        assertTrue(loaders.isEmpty())
        act { loadMore() }
        assertEquals(3, requests.size)
    }

    @Test
    fun `an Error from fetch reaches the scope but does not leave the loader on`() = pagingTest {
        val failure = AssertionError("invariant")
        opened(1..10)
        act { loadMore() }
        answerWith { throw failure }

        assertEquals(listOf<Throwable>(failure), uncaught)
        assertEquals((1..10).longs, ids)
        assertTrue(loaders.isEmpty())

        act { open() }
        answerWith { throw failure }
        assertEquals(LCE.Error(OPERATION, failure), window.content)
    }

    @Test
    fun `a page that is not a result is a failed page`() = pagingTest {
        opened(11..20, offset = 10)

        for (page in listOf(LCE.Loading("other"), LCE.Uninitialized)) {
            act { loadMore() }
            answer(page)
            assertEquals((11..20).longs, ids)
            assertTrue(loaders.isEmpty())

            act { loadPrevious() }
            answer(page)
            assertEquals((11..20).longs, ids)
            assertTrue(loaders.isEmpty())
        }
        assertEquals(5, requests.size)
    }

    @Test
    fun `a first page that is not a result stays loading and can be reopened`() = pagingTest {
        for (page in listOf(LCE.Loading("other"), LCE.Uninitialized)) {
            act { open() }
            answer(page)
            assertEquals(LCE.Loading(OPERATION), window.content)
        }

        opened(1..10)
        assertEquals((1..10).longs, ids)
    }

    // Scope cancellation

    @Test
    fun `cancelling the scope during the first page reports no error`() = pagingTest {
        act { open() }

        scope.cancel()
        act { }

        assertEquals(LCE.Loading(OPERATION), window.content)
        assertTrue(uncaught.isEmpty())
    }

    @Test
    fun `cancelling the scope during a page keeps rows and reports no error`() = pagingTest {
        opened(1..10)
        act { loadMore() }

        scope.cancel()
        act { }

        assertEquals((1..10).longs, ids)
        assertTrue(uncaught.isEmpty())
        assertTrue(published.none { it.content is LCE.Error })
    }

    @Test
    fun `nothing is fetched once the scope is cancelled`() = pagingTest {
        opened(1..10)
        scope.cancel()

        act { loadMore() }

        assertEquals(1, requests.size)
        assertFalse(window.loadingMore)
    }

    // One request at a time, and reopening

    @Test
    fun `an append and a prepend requested together issue one fetch`() = pagingTest {
        opened(11..20, offset = 10)

        controller.loadMore()
        controller.loadPrevious()
        act { }
        assertEquals(listOf(PageRequest(10, 10), PageRequest(20, 10)), requests)
        assertEquals(listOf("rows.load_more"), loaders)

        answer(content(21..30))
        act { loadPrevious() }
        controller.loadMore()
        act { }
        assertEquals(PageRequest(0, 10), lastRequest)
        assertEquals(3, requests.size)
    }

    @Test
    fun `triggers during the first page are ignored`() = pagingTest {
        act { open(20) }

        repeat(3) {
            act { loadMore() }
            act { loadPrevious() }
        }

        assertEquals(1, requests.size)
        assertFalse(window.loadingMore || window.loadingPrevious)
    }

    @Test
    fun `reopening while a page is in flight drops its result`() = pagingTest {
        opened(1..10)
        act { loadMore() }
        act { open() }

        answer(content(11..20), request = 1)
        assertEquals(LCE.Loading(OPERATION), window.content)

        answer(content(101..110), request = 2)
        assertEquals((101..110).longs, ids)
        assertFalse(window.loadingMore)
    }

    @Test
    fun `reopening cancels the fetch it replaces`() = pagingTest {
        var cancelled = false
        opened(1..10)
        act { loadMore() }
        answerWith {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }

        act { open() }

        assertTrue(cancelled)
        assertTrue(uncaught.isEmpty())
    }

    @Test
    fun `a stale page that ignores cancellation is still dropped`() = pagingTest {
        opened(1..10)
        act { loadMore() }
        val release = blockUncancellably(request = 1, page = content(11..20))
        act { open() }
        answer(content(101..110), request = 2)

        release()

        assertEquals((101..110).longs, ids)
        act { loadMore() }
        assertEquals(PageRequest(10, 10), lastRequest)
    }

    @Test
    fun `a stale failure neither shows an error nor clears the new request`() = pagingTest {
        act { open() }
        val release = blockUncancellably(request = 0, page = LCE.Error(OPERATION, IllegalStateException()))
        act { open() }

        release()
        assertEquals(LCE.Loading(OPERATION), window.content)

        answer(content(1..10), request = 1)
        act { loadMore() }
        repeat(2) { act { open() } }
        answer(content(1..10))
        assertEquals((1..10).longs, ids)
    }

    @Test
    fun `reopening discards what was loaded and the end of content`() = pagingTest {
        opened(1..5)
        assertFalse(window.hasMoreAfter)

        opened(1..10)
        act { loadMore() }

        assertEquals(PageRequest(10, 10), lastRequest)
    }

    // Offsets

    @Test
    fun `the initial page number is clamped`() = pagingTest {
        val lastPageOffset = (Int.MAX_VALUE / PAGE_SIZE - 1) * PAGE_SIZE
        val cases = listOf(
            Long.MIN_VALUE to 0,
            -1L to 0,
            0L to 0,
            1L to 10,
            (Int.MAX_VALUE / PAGE_SIZE - 1).toLong() to lastPageOffset,
            (Int.MAX_VALUE / PAGE_SIZE).toLong() to lastPageOffset,
            429_496_730L to lastPageOffset,
            Int.MAX_VALUE.toLong() to lastPageOffset,
            Long.MAX_VALUE / PAGE_SIZE + 1 to lastPageOffset,
            Long.MAX_VALUE to lastPageOffset,
        )

        for ((pageNumber, offset) in cases) {
            act { openPage(pageNumber) }
            assertEquals(PageRequest(offset, PAGE_SIZE), lastRequest, "page $pageNumber")
            assertEquals(offset, window.start, "page $pageNumber")
            assertEquals(offset > 0, window.hasMoreBefore, "page $pageNumber")
        }
    }

    @Test
    fun `the initial offset is clamped`() = pagingTest {
        act { open(-5) }
        assertEquals(PageRequest(0, 10), lastRequest)

        act { open(Int.MAX_VALUE) }
        assertEquals(PageRequest(Int.MAX_VALUE - 10, 10), lastRequest)
    }

    @Test
    fun `appending stops before the offset could overflow`() = pagingTest {
        opened(1..10, offset = Int.MAX_VALUE - 10)
        assertFalse(window.hasMoreAfter)

        act { loadMore() }

        assertEquals(1, requests.size)
        assertEquals(Int.MAX_VALUE, window.end)
    }

    @Test
    fun `a total that is not a multiple of the page size is walked once each way`() = pagingTest {
        val all = rows(1..25)
        fun page() = LCE.Content(all.drop(lastRequest.offset).take(lastRequest.limit))

        act { openPage(1) }
        answer(page())
        repeat(3) {
            act { loadMore() }
            if (window.loadingMore) answer(page())
        }
        repeat(3) {
            act { loadPrevious() }
            if (window.loadingPrevious) answer(page())
        }

        assertEquals(listOf(PageRequest(10, 10), PageRequest(20, 10), PageRequest(0, 10)), requests)
        assertEquals((1..25).longs, ids)
        assertEquals(0, window.start)
        assertEquals(25, window.end)
    }

    @Test
    fun `a window opened off a page boundary prepends only what is missing`() = pagingTest {
        opened(8..17, offset = 7)

        act { loadPrevious() }
        assertEquals(PageRequest(0, 7), lastRequest)
        answer(content(1..7))

        assertEquals((1..17).longs, ids)
        assertFalse(window.hasMoreBefore)
        act { loadMore() }
        assertEquals(PageRequest(17, 10), lastRequest)
    }

    @Test
    fun `a page larger than requested is kept and counted`() = pagingTest {
        opened(1..12)

        act { loadMore() }

        assertEquals(PageRequest(12, 10), lastRequest)
    }

    @Test
    fun `a page size of one works`() = pagingTest(pageSize = 1) {
        opened(1..1)
        act { loadMore() }
        answer(content(2..2))
        act { loadMore() }
        answer(LCE.Content(emptyList()))

        assertEquals(listOf(1L, 2L), ids)
        assertFalse(window.hasMoreAfter)
    }

    @Test
    fun `a page size below one is rejected`() {
        for (size in listOf(0, -1)) {
            assertFailsWith<IllegalArgumentException> {
                PagedWindowController<Row>(TestScope(), OPERATION, size, { it.id }) { _, _ -> LCE.Uninitialized }
            }
        }
    }

    @Test
    fun `the window does not change when the source list does`() = pagingTest {
        val source = rows(1..10).toMutableList()
        act { open() }
        answer(LCE.Content(source))

        source.clear()

        assertEquals((1..10).longs, ids)
    }
}
