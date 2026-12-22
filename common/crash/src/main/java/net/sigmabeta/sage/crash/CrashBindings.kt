package net.sigmabeta.sage.crash

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.di.AppScope
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.telemetry.Telemetry
import net.sigmabeta.sage.telemetry.TelemetryConsent
import java.io.File

/** Where an app keeps its crash reports: a directory of its own, holding nothing else. */
class CrashDirectory(val file: File)

/**
 * Crash reporting for an Android, desktop or server graph, listed in `bindingContainers` next to
 * `TelemetryBindings`. The graph provides the [CrashDirectory], [AppInfo], [Hatchet] and [Storage].
 *
 * The drain takes every [CrashSource] in the graph's set; this container adds the crash files.
 */
@BindingContainer
object CrashBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideCrashReporter(directory: CrashDirectory, appInfo: AppInfo, hatchet: Hatchet): CrashReporter =
        FileCrashReporter(directory.file, appInfo, hatchet)

    @Provides
    @SingleIn(AppScope::class)
    fun provideCrashReportStore(directory: CrashDirectory, hatchet: Hatchet): CrashReportStore =
        FileCrashReportStore(directory.file, hatchet)

    @Provides
    @IntoSet
    fun provideStoredCrashes(store: CrashReportStore): CrashSource = StoredCrashes(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideCrashTelemetryDrain(
        sources: Set<CrashSource>,
        storage: Storage,
        consent: TelemetryConsent,
        telemetry: Telemetry,
        hatchet: Hatchet,
    ): CrashTelemetryDrain = CrashTelemetryDrain(sources, storage, consent, telemetry, hatchet)
}
