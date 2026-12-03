package net.sigmabeta.sage.events

import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent

/** Analytics that ignores everything; the dispatcher tests only observe sinks. */
internal object SilentAnalytics : Analytics {
    override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) = Unit

    override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) = Unit

    override fun logEvent(event: SageEvent) = Unit

    override fun logAutoRefresh() = Unit

    override fun logError(failedOperationName: String, errorString: String, error: Throwable) = Unit
}

internal class NumberedEvent(val number: Int) : SageEvent()
