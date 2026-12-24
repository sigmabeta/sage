package net.sigmabeta.sage.testing.uitest

import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.testing.RecordingHatchet
import java.io.File
import java.nio.file.Files
import kotlin.test.assertFailsWith
import kotlin.time.Duration

/** The smallest app-side harness: content, a logger and a factory, and nothing else. */
@OptIn(ExperimentalTestApi::class)
internal class TestScreen(
    compose: ComposeUiTest,
    override val hatchet: Hatchet,
    override val viewModelFactory: MetroViewModelFactory?,
    private val onHosted: () -> Unit,
    private val screen: @Composable () -> Unit,
) : SageUiTest(compose) {
    @Composable
    override fun Content() = screen()

    override fun onHosted() = onHosted.invoke()

    /** The scene itself, which a real harness keeps to its own verbs. */
    fun onScene(block: ComposeUiTest.() -> Unit) = compose.block()
}

/** Everything one hosted test leaves behind. */
internal class Run {
    val hatchet = RecordingHatchet()
    val artifacts: File = Files.createTempDirectory("uitest-harness").toFile()

    @OptIn(ExperimentalTestApi::class)
    fun host(
        artifactDir: File = artifacts,
        actionDelay: Duration = Duration.ZERO,
        sceneWidthPx: Int? = null,
        sceneHeightPx: Int? = null,
        density: Float? = null,
        viewModelFactory: MetroViewModelFactory? = null,
        onHosted: () -> Unit = {},
        content: @Composable () -> Unit = { Text("hosted") },
        block: TestScreen.() -> Unit = {},
    ) = runSageUiTest(
        config = UiTestConfig(artifactDir, actionDelay, sceneWidthPx, sceneHeightPx, density),
        create = { TestScreen(it, hatchet, viewModelFactory, onHosted, content) },
        block = block,
    )

    /** Hosts a test that must fail with exactly [failure]. */
    fun failing(
        failure: Throwable,
        artifactDir: File = artifacts,
        content: @Composable () -> Unit = { Text("hosted") },
        block: TestScreen.() -> Unit = { throw failure },
    ): Throwable = assertFailsWith<Throwable> { host(artifactDir, content = content, block = block) }
        .also { thrown -> check(thrown.isOrWraps(failure)) { "Expected $failure, but $thrown was thrown" } }
}

/** A coroutine may rethrow a copy of the exception that names the original as its cause. */
private fun Throwable.isOrWraps(original: Throwable): Boolean =
    generateSequence(this) { it.cause }.any { it === original }

@Composable
internal fun ClickableText(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Text(text, modifier.clickable(onClick = onClick))
