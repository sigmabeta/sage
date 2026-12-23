package net.sigmabeta.sage.telemetry

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.di.AppScope
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage

/**
 * The platform-independent half of an app graph's Telemetry: this launch's [TelemetrySession], the
 * [InstallIdStore] over the app's [Storage], the [Analytics] and [Telemetry] of the
 * [TelemetryReporter] the graph provides, and a [ScreenViewRecorder] for the app's shell. A graph lists
 * it in `bindingContainers` together with [StoredTelemetryConsentBindings] or, for a server,
 * [AlwaysOnTelemetryConsentBindings].
 */
@BindingContainer
object TelemetryBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideTelemetrySession(): TelemetrySession = TelemetrySession()

    @Provides
    @SingleIn(AppScope::class)
    fun provideInstallIdStore(storage: Storage): InstallIdStore = InstallIdStore(storage)

    @Provides
    fun provideAnalytics(reporter: TelemetryReporter): Analytics = reporter.analytics

    @Provides
    fun provideTelemetry(reporter: TelemetryReporter): Telemetry = reporter.telemetry

    @Provides
    fun provideScreenViewRecorder(telemetry: Telemetry, consent: TelemetryConsent): ScreenViewRecorder =
        ScreenViewRecorder(telemetry, consent)
}

/** Binds the user's stored choice as the [TelemetryConsent], for every app with a UI. */
@BindingContainer
object StoredTelemetryConsentBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideTelemetryConsent(storage: Storage, scope: CoroutineScope, hatchet: Hatchet): TelemetryConsent =
        StorageTelemetryConsent(storage, scope, hatchet)
}

/** Binds [AlwaysOnTelemetryConsent], for a server: it has no user to ask. */
@BindingContainer
object AlwaysOnTelemetryConsentBindings {
    @Provides
    fun provideTelemetryConsent(): TelemetryConsent = AlwaysOnTelemetryConsent
}
