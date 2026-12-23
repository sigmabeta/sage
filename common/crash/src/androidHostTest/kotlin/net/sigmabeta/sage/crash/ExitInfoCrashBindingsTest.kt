@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.crash

import android.content.Context
import android.content.ContextWrapper
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.createGraphFactory
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.di.AppScope
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.telemetry.Telemetry
import net.sigmabeta.sage.telemetry.TelemetryConsent
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.FakeTelemetry
import net.sigmabeta.sage.testing.FakeTelemetryConsent
import net.sigmabeta.sage.testing.RecordingHatchet
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull

@SingleIn(AppScope::class)
@DependencyGraph(AppScope::class, bindingContainers = [CrashBindings::class, ExitInfoCrashBindings::class])
interface AndroidCrashGraph {
    val crashReporter: CrashReporter
    val drain: CrashTelemetryDrain

    @DependencyGraph.Factory
    interface Factory {
        fun create(
            @Provides context: Context,
            @Provides directory: CrashDirectory,
            @Provides storage: Storage,
            @Provides consent: TelemetryConsent,
            @Provides telemetry: Telemetry,
            @Provides appInfo: AppInfo,
            @Provides hatchet: Hatchet,
        ): AndroidCrashGraph
    }
}

class ExitInfoCrashBindingsTest {
    @Test
    fun `an Android graph drains the exit records next to the crash files`() = runTest {
        val storage = FakeStorage()
        val graph = createGraphFactory<AndroidCrashGraph.Factory>().create(
            context = object : ContextWrapper(null) {
                override fun getPackageName() = "com.example.app"
            },
            directory = CrashDirectory(File("no-such-directory")),
            storage = storage,
            consent = FakeTelemetryConsent(),
            telemetry = FakeTelemetry(),
            appInfo = AppInfo(false, versionName = "1.0", versionCode = 1, buildTimeMs = null, buildBranch = "main"),
            hatchet = RecordingHatchet(),
        )

        backgroundScope.launch { graph.drain.run() }
        runCurrent()

        assertNotNull(storage.raw("telemetry.crash.reported_through_ms"))
        assertNotNull(storage.raw("telemetry.exit_info.reported_through_ms"))
    }
}
