package net.sigmabeta.sage.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.analytics.http.redact
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent

/**
 * The app's [Analytics] once Telemetry is configured. It calls [initial] until [attach] swaps in the
 * reporter's, and passes on type names only, where the reporter would also send values:
 *
 * - The action that opens a screen is sent without its argument, which can be an id, a query or a title.
 * - A screen id that is not an enum is sent as its simple class name, not its `toString()`.
 * - [logError] becomes an `error` **Event** through [telemetry], carrying the operation and neither
 *   message, under the same rule as logged errors ([ErrorEvents]).
 */
internal class ContentFreeAnalytics(
    initial: Analytics,
    private val telemetry: Telemetry,
) : Analytics {
    private val target = MutableStateFlow(initial)
    private val errors = ErrorEvents()

    fun attach(analytics: Analytics) {
        target.value = analytics
    }

    override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) =
        target.value.logScreenView(action.withoutArgument(), screen.typeOnly())

    override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) =
        target.value.logAction(action, fromScreen.typeOnly())

    override fun logEvent(event: SageEvent) = target.value.logEvent(event)

    override fun logAutoRefresh() = target.value.logAutoRefresh()

    override fun logError(failedOperationName: String, errorString: String, error: Throwable) =
        errors.record(telemetry, redact(failedOperationName, ErrorEvents.MAX_OPERATION_LENGTH))
}

private fun SageAction.withoutArgument(): SageAction = when (this) {
    is SageAction.InitWithId -> ArgumentFree.InitWithId
    is SageAction.InitWithString -> ArgumentFree.InitWithString
    is SageAction.InitWithPageNumber -> ArgumentFree.InitWithPageNumber
    else -> this
}

/**
 * Stand-ins for the [SageAction]s that carry a screen's argument. The reporter sends an action's simple
 * class name, so each must have the name of the action it replaces.
 */
private object ArgumentFree {
    object InitWithId : SageAction()

    object InitWithString : SageAction()

    object InitWithPageNumber : SageAction()
}

private fun AnalyticsScreenId.typeOnly(): AnalyticsScreenId =
    if (this is Enum<*>) this else ScreenType(this::class.simpleName ?: UNNAMED_SCREEN)

private class ScreenType(private val name: String) : AnalyticsScreenId {
    override fun toString(): String = name
}

// What the reporter calls any other class with no name.
private const val UNNAMED_SCREEN = "anonymous"
