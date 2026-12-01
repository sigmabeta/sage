package net.sigmabeta.sage.list

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModelStateTest {
    private val dispatcher = StandardTestDispatcher()
    private val threads = FakeThreads()
    private val main = NamedDispatcher(dispatcher, "main", threads)
    private val derivation = NamedDispatcher(dispatcher, "derivation", threads)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `the initial state is rendered before anything is dispatched`() = runTest(dispatcher) {
        val viewModel = TestListViewModel(derivation)

        assertEquals("count 0", viewModel.uiStateActual.value.title.title)
        assertEquals(0, viewModel.state.value.count)
    }

    @Test
    fun `rows are derived on the derivation dispatcher and never on main`() = runTest(dispatcher) {
        val derivedOn = mutableListOf<Pair<Int, String>>()
        val viewModel = TestListViewModel(derivation) { derivedOn += it to threads.current }
        viewModel.uiStateActual.value
        advanceUntilIdle()

        viewModel.setCount(1)
        advanceUntilIdle()
        viewModel.setCount(2)
        advanceUntilIdle()

        assertEquals("count 2", viewModel.uiStateActual.value.title.title)
        assertEquals(listOf(0 to "caller", 1 to "derivation", 2 to "derivation"), derivedOn)
    }

    @Test
    fun `the seed renders the initial state even when the first read comes after an update`() = runTest(dispatcher) {
        val derived = mutableListOf<Int>()
        val viewModel = TestListViewModel(derivation) { derived += it }
        viewModel.setCount(7)

        assertEquals("count 0", viewModel.uiStateActual.value.title.title)
        assertEquals(listOf(0), derived)

        advanceUntilIdle()
        assertEquals("count 7", viewModel.uiStateActual.value.title.title)
    }

    @Test
    fun `returning to the initial state renders it again`() = runTest(dispatcher) {
        val viewModel = TestListViewModel(derivation)
        viewModel.uiStateActual.value
        viewModel.setCount(1)
        advanceUntilIdle()
        viewModel.setCount(0)
        advanceUntilIdle()

        assertEquals("count 0", viewModel.uiStateActual.value.title.title)
    }
}
