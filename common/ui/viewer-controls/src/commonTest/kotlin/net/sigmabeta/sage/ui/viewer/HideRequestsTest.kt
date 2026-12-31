package net.sigmabeta.sage.ui.viewer

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HideRequestsTest {
    private val requests = HideRequests()

    @Test
    fun `one viewer's bars come back when it goes`() {
        requests.add()
        assertTrue(requests.remove())
    }

    @Test
    fun `the bars stay hidden until the last of two overlapping viewers goes`() {
        requests.add()
        requests.add()
        assertFalse(requests.remove(), "the first to go showed the bars over the other")
        assertTrue(requests.remove())
    }

    @Test
    fun `a chain of viewers each opened over the last keeps the bars hidden`() {
        requests.add()
        repeat(3) {
            requests.add()
            assertFalse(requests.remove())
        }
        assertTrue(requests.remove())
    }
}
