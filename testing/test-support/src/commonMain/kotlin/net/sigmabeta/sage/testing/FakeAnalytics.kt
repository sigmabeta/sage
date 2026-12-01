package net.sigmabeta.sage.testing

import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent

/** An [Analytics] that does nothing but remember what it was asked to log. Needs no arguments. */
open class FakeAnalytics : Analytics {
    data class LoggedError(val operationName: String, val message: String, val error: Throwable)

    val actions: MutableList<Pair<SageAction, AnalyticsScreenId>> = mutableListOf()
    val screenViews: MutableList<Pair<SageAction, AnalyticsScreenId>> = mutableListOf()
    val events: MutableList<SageEvent> = mutableListOf()
    val errors: MutableList<LoggedError> = mutableListOf()
    var autoRefreshCount: Int = 0
        private set

    override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) {
        screenViews += action to screen
    }

    override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) {
        actions += action to fromScreen
    }

    override fun logEvent(event: SageEvent) {
        events += event
    }

    override fun logAutoRefresh() {
        autoRefreshCount++
    }

    override fun logError(failedOperationName: String, errorString: String, error: Throwable) {
        errors += LoggedError(failedOperationName, errorString, error)
    }
}
