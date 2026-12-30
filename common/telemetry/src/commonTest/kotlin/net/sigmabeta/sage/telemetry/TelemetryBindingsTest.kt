@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.telemetry

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.createGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.di.AppScope
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.single
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame

/** What an app graph supplies itself: storage, a scope and the reporter with its platform's facts. */
@BindingContainer
object SamplePlatformBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideStorage(): Storage = FakeStorage(mapOf("setting.telemetry.enabled" to "false"))

    @Provides
    @SingleIn(AppScope::class)
    fun provideScope(): CoroutineScope = CoroutineScope(UnconfinedTestDispatcher())

    @Provides
    @SingleIn(AppScope::class)
    fun provideHatchet(): Hatchet = BluntHatchet()

    @Provides
    @SingleIn(AppScope::class)
    fun provideReporter(
        session: TelemetrySession,
        installIdStore: InstallIdStore,
        consent: TelemetryConsent,
        scope: CoroutineScope,
        hatchet: Hatchet,
    ): TelemetryReporter = TelemetryReporter(
        serviceName = "sage-sample",
        endpoint = TelemetryEndpoint(url = "https://collector.example.com/v1/logs", token = ""),
        device = TelemetryDevice(TelemetryPlatform.DESKTOP, osVersion = "", modelIdentifier = "", abi = ""),
        session = session,
        installIdStore = installIdStore,
        consent = consent,
        appInfo = AppInfo(
            isDebug = true,
            versionName = "1.2.3",
            versionCode = 1,
            buildTimeMs = null,
            buildBranch = "main",
        ),
        httpClient = { error("never started") },
        fileSystem = FakeFileSystem(),
        queuePath = "/queue.jsonl".toPath(),
        scope = scope,
        dispatchers = SageDispatchers.single(),
        hatchet = hatchet,
    )
}

interface TelemetryGraph {
    val session: TelemetrySession
    val installIdStore: InstallIdStore
    val consent: TelemetryConsent
    val reporter: TelemetryReporter
    val analytics: Analytics
    val telemetry: Telemetry

    // No test of its own: the graphs only compile if it is bound.
    val screenViewRecorder: ScreenViewRecorder
}

@SingleIn(AppScope::class)
@DependencyGraph(
    AppScope::class,
    bindingContainers = [
        TelemetryBindings::class,
        StoredTelemetryConsentBindings::class,
        SamplePlatformBindings::class,
    ],
)
interface AppTelemetryGraph : TelemetryGraph

@SingleIn(AppScope::class)
@DependencyGraph(
    AppScope::class,
    bindingContainers = [
        TelemetryBindings::class,
        AlwaysOnTelemetryConsentBindings::class,
        SamplePlatformBindings::class,
    ],
)
interface ServerTelemetryGraph : TelemetryGraph

class TelemetryBindingsTest {
    @Test
    fun `an app graph binds one session and the reporter's own analytics and telemetry`() {
        val graph = createGraph<AppTelemetryGraph>()

        assertSame(graph.session, graph.session)
        assertSame(graph.installIdStore, graph.installIdStore)
        assertSame(graph.reporter.analytics, graph.analytics)
        assertSame(graph.reporter.telemetry, graph.telemetry)
    }

    @Test
    fun `an app graph's consent is the stored choice`() = runTest {
        val consent = createGraph<AppTelemetryGraph>().consent

        assertFalse(consent.enabled.first())
        assertFalse(consent.isEnabled())
    }

    @Test
    fun `a server graph's consent is always on`() {
        assertSame<TelemetryConsent>(AlwaysOnTelemetryConsent, createGraph<ServerTelemetryGraph>().consent)
    }
}
