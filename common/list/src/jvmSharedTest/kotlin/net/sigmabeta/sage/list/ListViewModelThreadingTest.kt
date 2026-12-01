package net.sigmabeta.sage.list

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import net.sigmabeta.sage.appcomm.SageAction
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** What virtual time cannot show: real threads, the default dispatcher and real contention. */
@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModelThreadingTest {
    private val mainExecutor = Executors.newSingleThreadExecutor { Thread(it, "test-main") }
    private val main = mainExecutor.asCoroutineDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    @Test
    fun `without an injected dispatcher rows are derived on a background thread`() = runBlocking<Unit> {
        val derivedOn = ConcurrentHashMap<Int, String>()
        val viewModel = withContext(main) {
            BareListViewModel { derivedOn[it] = Thread.currentThread().name }
                .also { it.uiStateActual.value }
        }

        withContext(main) { viewModel.setCount(1) }
        viewModel.awaitTitle("count 1")

        assertNotEquals("test-main", derivedOn.getValue(1).substringBefore(" @"))
        assertEquals("DefaultDispatcher-worker", derivedOn.getValue(1).substringBeforeLast("-"))
    }

    @Test
    fun `a slow derivation of an old state never replaces a newer one`() = runBlocking<Unit> {
        val slowStarted = CountDownLatch(1)
        val releaseSlow = CountDownLatch(1)
        val viewModel = BareListViewModel { count ->
            if (count == 1) {
                slowStarted.countDown()
                releaseSlow.await()
            }
        }
        val rendered = mutableListOf<String?>()
        val collector = launch(Dispatchers.Default) {
            viewModel.uiStateActual.collect { rendered += it.title.title }
        }
        viewModel.setCount(1)
        slowStarted.await()

        // The derivation of 1 is stuck while 2 is ready to derive at once.
        viewModel.setCount(2)
        Thread.sleep(OVERTAKING_WINDOW_MILLIS)
        releaseSlow.countDown()

        viewModel.awaitTitle("count 2")
        Thread.sleep(OVERTAKING_WINDOW_MILLIS)
        collector.cancel()
        assertEquals("count 2", viewModel.uiStateActual.value.title.title)
        assertEquals(rendered.sortedBy { it }, rendered)
    }

    @Test
    fun `no concurrent update is lost`() = runBlocking<Unit> {
        val viewModel = BareListViewModel()
        viewModel.uiStateActual.value

        withContext(Dispatchers.Default) {
            repeat(WRITERS) {
                launch { repeat(UPDATES_PER_WRITER) { viewModel.increment() } }
            }
        }

        assertEquals(WRITERS * UPDATES_PER_WRITER, viewModel.state.value.count)
        viewModel.awaitTitle("count ${WRITERS * UPDATES_PER_WRITER}")
    }

    @Test
    fun `racing Resumes are one foreground entry`() = runBlocking<Unit> {
        repeat(RACES) {
            val viewModel = FullListViewModel(main)
            val start = CountDownLatch(1)
            withContext(Dispatchers.IO) {
                repeat(WRITERS) {
                    launch {
                        start.await()
                        viewModel.sendAction(SageAction.Resume)
                    }
                }
                start.countDown()
            }
            withContext(main) {
                assertEquals(listOf<SageAction>(SageAction.Resume), viewModel.handled)
            }
        }
    }

    private suspend fun ListViewModel<*>.awaitTitle(title: String) = withTimeout(TIMEOUT_MILLIS) {
        uiStateActual.first { it.title.title == title }
    }

    private companion object {
        const val RACES = 200
        const val WRITERS = 8
        const val UPDATES_PER_WRITER = 1_000
        const val OVERTAKING_WINDOW_MILLIS = 100L
        const val TIMEOUT_MILLIS = 10_000L
    }
}
