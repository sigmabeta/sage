@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package net.sigmabeta.sage.crash

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.createGraphFactory
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appinfo.AppInfo
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.di.AppScope
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.telemetry.StoredTelemetryConsentBindings
import net.sigmabeta.sage.telemetry.TelemetryBindings
import net.sigmabeta.sage.telemetry.TelemetryReporter
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.single
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** The exits a device would have recorded: the two traces with a canary in every free-text field. */
@BindingContainer
object RecordedExitBindings {
    @Provides
    @IntoSet
    fun provideExits(): CrashSource = ExitInfoCrashes("com.example.app", sdkInt = 34) {
        listOf(
            ProcessExit(reason = 6, timestampMs = 2_000L, "com.example.app") { ANR_TRACE.byteInputStream() },
            ProcessExit(reason = 5, timestampMs = 1_000L, "com.example.app:player") { tombstone().inputStream() },
        )
    }
}

@SingleIn(AppScope::class)
@DependencyGraph(
    AppScope::class,
    bindingContainers = [
        TelemetryBindings::class,
        StoredTelemetryConsentBindings::class,
        CrashBindings::class,
        RecordedExitBindings::class,
        SampleBindings::class,
    ],
)
interface RecordedExitGraph {
    val drain: CrashTelemetryDrain
    val telemetryReporter: TelemetryReporter

    @DependencyGraph.Factory
    interface Factory {
        fun create(
            @Provides directory: CrashDirectory,
            @Provides storage: Storage,
            @Provides client: HttpClient,
            @Provides scope: CoroutineScope,
            @Provides dispatchers: SageDispatchers,
            @Provides appInfo: AppInfo,
        ): RecordedExitGraph
    }
}

/** From the recorded exits to the encoded request, wired by an app graph. */
class ExitInfoRequestTest {
    @Test
    fun `a native crash and an ANR are sent with none of their text`() = runTest {
        val bodies = mutableListOf<String>()
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val client = HttpClient(MockEngine) {
            engine {
                dispatcher = testDispatcher
                addHandler { request ->
                    bodies += request.body.toByteArray().decodeToString()
                    respond("", HttpStatusCode.OK)
                }
            }
        }
        val graph = createGraphFactory<RecordedExitGraph.Factory>().create(
            directory = CrashDirectory(File("no-such-directory")),
            storage = FakeStorage(mapOf("telemetry.exit_info.reported_through_ms" to "0")),
            client = client,
            scope = backgroundScope,
            dispatchers = SageDispatchers.single(testDispatcher),
            appInfo = AppInfo(
                isDebug = false,
                versionName = "1.2.3",
                versionCode = 7,
                buildTimeMs = null,
                buildBranch = "main",
            ),
        )

        graph.telemetryReporter.start()
        backgroundScope.launch { graph.drain.run() }
        advanceTimeBy(5.minutes)

        val body = bodies.single()
        assertTrue(record("1000", "SIGABRT", "unknown", TOMBSTONE_STACK) in body, body)
        assertTrue(record("2000", "ANR", "main", ANR_STACK) in body, body)
        listOf("Secret", "alice", "Title", "example.org", "elda").forEach { assertFalse(it in body, "$it in $body") }
    }

    /** One whole `crash` record. SampleBindings' logger has a recent error, of this launch: it is not in it. */
    private fun record(ms: String, exceptionClass: String, thread: String, stack: String): String {
        val encoded = stack.replace("\t", """\t""").replace("\n", """\n""")
        return """
            {"timeUnixNano":"${ms}000000","severityNumber":9,"severityText":"INFO","eventName":"crash",
            "body":{"stringValue":"crash"},
            "attributes":[{"key":"event.name","value":{"stringValue":"crash"}},
            {"key":"exception_class","value":{"stringValue":"$exceptionClass"}},
            {"key":"thread","value":{"stringValue":"$thread"}},
            {"key":"stack","value":{"stringValue":"$encoded"}},
            {"key":"recent_errors","value":{"stringValue":""}}]}
        """.trimIndent().replace("\n", "")
    }
}
