package net.sigmabeta.sage.list

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.assertEquals
import kotlin.test.assertIs

internal data class Row(val id: Long, val text: String = "Row $id")

internal data class PageRequest(val offset: Int, val limit: Int)

internal fun rows(range: IntRange): List<Row> = range.map { Row(it.toLong()) }

internal fun content(range: IntRange): LCE<List<Row>> = LCE.Content(rows(range))

/** The duplicate-id invariant every emitted window and every list built from one must hold. */
internal fun assertNoDuplicateIds(window: PagedWindow<Row>) {
    val ids = (window.content as? LCE.Content)?.data.orEmpty().map { it.id }
    assertEquals(ids.distinct(), ids, "Duplicate row ids in the window")

    val itemIds = window.testItems().map { it.dataId }
    assertEquals(itemIds.distinct(), itemIds, "Duplicate dataIds in the list items")
    checkForDupes(window.testItems())
}

internal fun PagedWindow<Row>.testItems(): List<ListModel> =
    toListItems(TEST_PAGINATION, OPERATION) { _, row -> row.toListModel() }

internal fun Row.toListModel(): ListModel = NameCaptionListModel(
    dataId = id,
    name = text,
    caption = "",
    clickAction = SageAction.Noop,
)

internal const val OPERATION = "rows"
internal const val PAGE_SIZE = 10
internal val TEST_PAGINATION = PaginationType.Standard(LoadingType.SQUARE, PAGE_SIZE)

/**
 * Drives a [PagedWindowController] whose every fetch is held until the test answers it. Every window
 * it publishes is checked with [assertNoDuplicateIds].
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class Harness(private val test: TestScope, pageSize: Int = PAGE_SIZE) {
    val requests = mutableListOf<PageRequest>()
    val uncaught = mutableListOf<Throwable>()
    val published = mutableListOf<PagedWindow<Row>>()
    private val answers = mutableListOf<CompletableDeferred<suspend () -> LCE<List<Row>>>>()

    val scope = CoroutineScope(
        StandardTestDispatcher(test.testScheduler) +
            SupervisorJob() +
            CoroutineExceptionHandler { _, error -> uncaught += error },
    )

    val controller = PagedWindowController<Row>(
        scope = scope,
        operationName = OPERATION,
        pageSize = pageSize,
        idOf = { it.id },
    ) { offset, limit ->
        requests += PageRequest(offset, limit)
        val answer = CompletableDeferred<suspend () -> LCE<List<Row>>>().also { answers += it }
        answer.await()()
    }

    val window get() = controller.window
    val lastRequest get() = requests.last()
    val ids get() = assertIs<LCE.Content<List<Row>>>(window.content).data.map { it.id }
    val loaders
        get() = window.testItems().filterIsInstance<LoadingItemListModel>().map { it.loadOperationName }

    init {
        controller.windows
            .onEach {
                assertNoDuplicateIds(it)
                published += it
            }
            .launchIn(
                CoroutineScope(
                    test.backgroundScope.coroutineContext + UnconfinedTestDispatcher(test.testScheduler),
                ),
            )
    }

    fun act(block: PagedWindowController<Row>.() -> Unit) {
        controller.block()
        test.runCurrent()
    }

    fun answer(page: LCE<List<Row>>, request: Int = answers.lastIndex) = answerWith(request) { page }

    fun answerWith(request: Int = answers.lastIndex, block: suspend () -> LCE<List<Row>>) {
        answers[request].complete(block)
        test.runCurrent()
    }

    /** Opens the window at [offset] and answers its first page. */
    fun opened(range: IntRange, offset: Int = 0) = apply {
        act { open(offset) }
        answer(content(range))
    }

    /** Answers [request] with a fetch that ignores cancellation; the result lands when the returned lambda runs. */
    fun blockUncancellably(request: Int, page: LCE<List<Row>>): () -> Unit {
        val gate = CompletableDeferred<Unit>()
        answerWith(request) {
            withContext(NonCancellable) { gate.await() }
            page
        }
        return {
            gate.complete(Unit)
            test.runCurrent()
        }
    }

    fun testAdvance(millis: Long) {
        test.advanceTimeBy(millis)
        test.runCurrent()
    }

    fun close() = scope.cancel()
}

internal fun pagingTest(pageSize: Int = PAGE_SIZE, block: suspend Harness.() -> Unit) = runTest {
    val harness = Harness(this, pageSize)
    try {
        harness.block()
        assertNoDuplicateIds(harness.window)
    } finally {
        harness.close()
    }
}

internal val IntRange.longs get() = map { it.toLong() }
