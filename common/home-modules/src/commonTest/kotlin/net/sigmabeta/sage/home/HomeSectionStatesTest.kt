package net.sigmabeta.sage.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.LCE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class HomeSectionStatesTest {
    @Test
    fun aCancellationThatIsNotTheCollectorsOwnIsAFailure() = runTest {
        val stray = CancellationException("stray")

        val states = flow<HomeModuleSection?> { throw stray }.asSectionStates("Stray").toList()

        assertEquals(listOf(LCE.Loading("home.Stray.load"), LCE.Error("home.Stray.load", stray)), states)
    }

    @Test
    fun theCollectorsOwnCancellationIsNotAFailure() = runTest {
        val seen = mutableListOf<LCE<HomeModuleSection>>()
        val collection = flow<HomeModuleSection?> { awaitCancellation() }
            .asSectionStates("Cancelled")
            .onEach { seen += it }
            .launchIn(this)
        runCurrent()

        collection.cancel()
        runCurrent()

        assertEquals(listOf<LCE<HomeModuleSection>>(LCE.Loading("home.Cancelled.load")), seen)
    }

    @Test
    fun aNullSectionBecomesUninitialized() = runTest {
        val states = flowOf<HomeModuleSection?>(null).asSectionStates("Empty").toList()

        assertEquals(listOf(LCE.Loading("home.Empty.load"), LCE.Uninitialized), states)
    }

    @Test
    fun anOrdinaryFailureBecomesAnErrorState() = runTest {
        val failure = IllegalStateException("boom")

        val states = flow<HomeModuleSection?> { throw failure }.asSectionStates("Broken").toList()

        assertEquals(listOf(LCE.Loading("home.Broken.load"), LCE.Error("home.Broken.load", failure)), states)
    }

    @Test
    fun aSectionFlowPassesContentThrough() = runTest {
        val section = HomeModuleSection("Continue", items("a"))

        val states = flowOf<HomeModuleSection?>(section).asSectionStates("Loaded").toList()

        assertEquals(listOf(LCE.Loading("home.Loaded.load"), LCE.Content(section)), states)
    }

    @Test
    fun aStateFlowEmitsLoadingFirstAndCarriesEveryStateUnderItsOperation() = runTest {
        val section = HomeModuleSection("Continue", items("a"))
        val failure = IllegalStateException("boom")

        val states = flowOf<LCE<HomeModuleSection>>(
            LCE.Content(section),
            LCE.Uninitialized,
            LCE.Loading("other"),
            LCE.Error("other", failure),
        ).asSectionStates("Streamed").toList()

        assertEquals(
            listOf(
                LCE.Loading("home.Streamed.load"),
                LCE.Content(section),
                LCE.Uninitialized,
                LCE.Loading("home.Streamed.load"),
                LCE.Error("home.Streamed.load", failure),
            ),
            states,
        )
    }

    @Test
    fun aStateFlowNeverDoublesALoadingThatUpstreamStartsWith() = runTest {
        val section = HomeModuleSection("Continue", items("a"))

        val states = flowOf<LCE<HomeModuleSection>>(
            LCE.Loading("home.Busy.load"),
            LCE.Loading("other"),
            LCE.Content(section),
        ).asSectionStates("Busy").toList()

        assertEquals(listOf(LCE.Loading("home.Busy.load"), LCE.Content(section)), states)
    }

    @Test
    fun anEmptyStateFlowEmitsOnlyLoading() = runTest {
        val states = emptyFlow<LCE<HomeModuleSection>>().asSectionStates("Idle").toList()

        assertEquals(listOf(LCE.Loading("home.Idle.load")), states)
    }

    @Test
    fun aThrownFailureInAStateFlowBecomesAnErrorState() = runTest {
        val failure = IllegalStateException("boom")

        val states = flow<LCE<HomeModuleSection>> { throw failure }.asSectionStates("Broken").toList()

        assertEquals(listOf(LCE.Loading("home.Broken.load"), LCE.Error("home.Broken.load", failure)), states)
    }

    @Test
    fun aStrayCancellationInAStateFlowBecomesAnErrorState() = runTest {
        val stray = CancellationException("stray")

        val states = flow<LCE<HomeModuleSection>> { throw stray }.asSectionStates("Stray").toList()

        assertEquals(listOf(LCE.Loading("home.Stray.load"), LCE.Error("home.Stray.load", stray)), states)
    }

    @Test
    fun theCollectorsOwnCancellationOfAStateFlowIsNotAFailure() = runTest {
        val seen = mutableListOf<LCE<HomeModuleSection>>()
        val collection = flow<LCE<HomeModuleSection>> { awaitCancellation() }
            .asSectionStates("Cancelled")
            .onEach { seen += it }
            .launchIn(this)
        runCurrent()

        collection.cancel()
        runCurrent()

        assertEquals(listOf<LCE<HomeModuleSection>>(LCE.Loading("home.Cancelled.load")), seen)
    }

    @Test
    fun aHiddenStateFlowWithOnlyUninitializedEmitsOnlyUninitialized() = runTest {
        val states = flowOf<LCE<HomeModuleSection>>(LCE.Uninitialized)
            .asSectionStates("Hidden", loadingFirst = false)
            .toList()

        assertEquals(listOf<LCE<HomeModuleSection>>(LCE.Uninitialized), states)
    }

    @Test
    fun aHiddenStateFlowKeepsOneOpeningLoading() = runTest {
        val section = HomeModuleSection("Continue", items("a"))

        val states = flowOf<LCE<HomeModuleSection>>(
            LCE.Loading("other"),
            LCE.Content(section),
        ).asSectionStates("Hidden", loadingFirst = false).toList()

        assertEquals(
            listOf<LCE<HomeModuleSection>>(LCE.Loading("home.Hidden.load"), LCE.Content(section)),
            states,
        )
    }

    @Test
    fun aThrownFailureInAHiddenStateFlowBecomesAnErrorState() = runTest {
        val failure = IllegalStateException("boom")

        val states = flow<LCE<HomeModuleSection>> { throw failure }
            .asSectionStates("Hidden", loadingFirst = false)
            .toList()

        assertEquals(
            listOf<LCE<HomeModuleSection>>(LCE.Error("home.Hidden.load", failure)),
            states,
        )
    }

    @Test
    fun aStrayCancellationInAHiddenStateFlowBecomesAnErrorState() = runTest {
        val stray = CancellationException("stray")

        val states = flow<LCE<HomeModuleSection>> { throw stray }
            .asSectionStates("Hidden", loadingFirst = false)
            .toList()

        assertEquals(
            listOf<LCE<HomeModuleSection>>(LCE.Error("home.Hidden.load", stray)),
            states,
        )
    }

    @Test
    fun theCollectorsOwnCancellationOfAHiddenStateFlowIsNotAFailure() = runTest {
        val seen = mutableListOf<LCE<HomeModuleSection>>()
        val collection = flow<LCE<HomeModuleSection>> { awaitCancellation() }
            .asSectionStates("Hidden", loadingFirst = false)
            .onEach { seen += it }
            .launchIn(this)
        runCurrent()

        collection.cancel()
        runCurrent()

        assertEquals(emptyList<LCE<HomeModuleSection>>(), seen)
    }

    @Test
    fun anExceptionThrownByTheCollectorOfANullableSectionFlowPropagates() = runTest {
        val failure = IllegalStateException("collector")
        val section = HomeModuleSection("Continue", items("a"))
        val seen = mutableListOf<LCE<HomeModuleSection>>()

        val thrown = assertFailsWith<IllegalStateException> {
            flowOf<HomeModuleSection?>(section)
                .asSectionStates("Collector")
                .onEach { state ->
                    seen += state
                    if (state is LCE.Content) throw failure
                }
                .toList()
        }

        assertEquals(failure, thrown)
        assertEquals(listOf(LCE.Loading("home.Collector.load"), LCE.Content(section)), seen)
    }

    @Test
    fun anExceptionThrownByTheCollectorOfAStateFlowPropagates() = runTest {
        val failure = IllegalStateException("collector")
        val section = HomeModuleSection("Continue", items("a"))
        val seen = mutableListOf<LCE<HomeModuleSection>>()

        val thrown = assertFailsWith<IllegalStateException> {
            flowOf<LCE<HomeModuleSection>>(LCE.Content(section))
                .asSectionStates("Collector")
                .onEach { state ->
                    seen += state
                    if (state is LCE.Content) throw failure
                }
                .toList()
        }

        assertEquals(failure, thrown)
        assertEquals(listOf(LCE.Loading("home.Collector.load"), LCE.Content(section)), seen)
    }
}
