import net.sigmabeta.sage.plugins.components.installSageLintConfig
import java.io.File
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Writing SAGE's lint configuration, which every Android project does while the build configures them in parallel.
 * Windows refuses to replace a file another thread has open or is moving into place, so the writes must not overlap,
 * and a refused move must not fail the build when the file already holds the configuration.
 */
class SageLintConfigFileTest {
    private val dir: File = Files.createTempDirectory("lint-config").toFile().also { it.deleteOnExit() }
    private val target = File(dir, "sage/sage-lint.xml")

    @Test
    fun `projects installing at once write the file once and leave no temporary files`() {
        val moves = AtomicInteger()
        val pool = Executors.newFixedThreadPool(THREADS)
        val start = CountDownLatch(1)
        val results = (1..THREADS).map {
            pool.submit {
                start.await()
                installSageLintConfig(target, TEXT) { from, to ->
                    moves.incrementAndGet()
                    Files.move(from, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
        start.countDown()
        results.forEach { it.get(30, TimeUnit.SECONDS) }
        pool.shutdown()

        assertEquals(TEXT, target.readText())
        assertEquals(1, moves.get())
        assertEquals(listOf("sage-lint.xml"), target.parentFile.list()!!.toList())
    }

    @Test
    fun `a refused move counts as done when the file already holds the configuration`() {
        installSageLintConfig(target, TEXT) { _, to ->
            // Another process won the race: the file is in place, and this move is refused.
            to.toFile().writeText(TEXT)
            throw AccessDeniedException(to.toString())
        }

        assertEquals(TEXT, target.readText())
        assertEquals(listOf("sage-lint.xml"), target.parentFile.list()!!.toList())
    }

    @Test
    fun `a refused move is retried`() {
        val attempts = AtomicInteger()
        installSageLintConfig(target, TEXT) { from, to ->
            if (attempts.incrementAndGet() < 3) throw AccessDeniedException(to.toString())
            Files.move(from, to)
        }

        assertEquals(3, attempts.get())
        assertEquals(TEXT, target.readText())
    }

    @Test
    fun `a move that keeps being refused fails, leaving no temporary files`() {
        val attempts = AtomicInteger()
        assertFailsWith<AccessDeniedException> {
            installSageLintConfig(target, TEXT) { _, to ->
                attempts.incrementAndGet()
                throw AccessDeniedException(to.toString())
            }
        }

        assertTrue(attempts.get() > 1)
        assertEquals(emptyList(), target.parentFile.list()!!.toList())
    }

    @Test
    fun `a stale file is replaced`() {
        target.parentFile.mkdirs()
        target.writeText("<lint/>")

        installSageLintConfig(target, TEXT)

        assertEquals(TEXT, target.readText())
    }

    private companion object {
        const val THREADS = 16
        const val TEXT = "<lint>\n    <issue id=\"Example\" severity=\"ignore\" />\n</lint>\n"
    }
}
