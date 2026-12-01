package net.sigmabeta.sage.testing

import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class FakeAnalyticsTest {
    private data object Home : AnalyticsScreenId

    @Test
    fun startsEmpty() {
        val analytics = FakeAnalytics()

        assertEquals(emptyList(), analytics.actions)
        assertEquals(emptyList(), analytics.screenViews)
        assertEquals(emptyList(), analytics.events)
        assertEquals(emptyList(), analytics.errors)
        assertEquals(0, analytics.autoRefreshCount)
    }

    @Test
    fun recordsEachKindOfCallInOrder() {
        val analytics = FakeAnalytics()
        val event = SageEvent.HideTopBar
        val cause = IllegalStateException("boom")

        analytics.logAction(SageAction.Resume, Home)
        analytics.logAction(SageAction.Pause, Home)
        analytics.logScreenView(SageAction.InitNoArgs, Home)
        analytics.logEvent(event)
        analytics.logAutoRefresh()
        analytics.logAutoRefresh()
        analytics.logError("load", "it broke", cause)

        val resumed: Pair<SageAction, AnalyticsScreenId> = SageAction.Resume to Home
        val paused: Pair<SageAction, AnalyticsScreenId> = SageAction.Pause to Home
        val viewed: Pair<SageAction, AnalyticsScreenId> = SageAction.InitNoArgs to Home
        assertEquals(listOf(resumed, paused), analytics.actions)
        assertEquals(listOf(viewed), analytics.screenViews)
        assertEquals(listOf<SageEvent>(event), analytics.events)
        assertEquals(2, analytics.autoRefreshCount)
        val error = analytics.errors.single()
        assertEquals("load", error.operationName)
        assertEquals("it broke", error.message)
        assertSame(cause, error.error)
    }
}
