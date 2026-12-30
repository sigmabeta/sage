package net.sigmabeta.sage.home

import kotlin.jvm.JvmName
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.appcomm.asLce

/**
 * The states of the Home module named [id] whose sections these are: loading first, so that Home hears
 * from the module promptly, then each section, or the failure.
 *
 * A `null` section means there is nothing to show at the moment. It becomes a reported
 * [LCE.Uninitialized], which hides the section without holding back the ones below it.
 *
 * A cancellation that is not the collector's own is a failure too. [asLce] rethrows it, which would end
 * a started module's collection and leave its section loading for as long as the app runs.
 */
fun Flow<HomeModuleSection?>.asSectionStates(id: String): Flow<LCE<HomeModuleSection>> {
    val operation = homeLoadOperation(id)
    return asLce(operation)
        .catchFailure(operation)
        .map { state ->
            when (state) {
                is LCE.Content -> state.data?.let { LCE.Content(it) } ?: LCE.Uninitialized
                is LCE.Loading -> state
                is LCE.Error -> state
                LCE.Uninitialized -> LCE.Uninitialized
            }
        }
}

/**
 * The states of the Home module named [id] whose states these already are: loading first, then each
 * state, or the failure.
 *
 * With [loadingFirst] true (the default) the leading [LCE.Loading] is emitted once, even when
 * upstream starts with its own: an upstream opening loading is dropped rather than shown twice.
 * Set [loadingFirst] false for a module that may turn out to have nothing to show and must stay
 * hidden rather than flash placeholders: nothing is emitted of its own first, and an upstream
 * opening [LCE.Loading] passes through under this module's operation name exactly as it arrives.
 *
 * [LCE.Content] and [LCE.Uninitialized] pass through unchanged; [LCE.Loading] and [LCE.Error] carry
 * this module's operation name (`home.$id.load`), keeping the error. A thrown failure, including a
 * cancellation that is not the collector's own, becomes [LCE.Error]; the collector's own
 * cancellation is not a failure.
 */
@JvmName("asSectionStatesOfStates")
fun Flow<LCE<HomeModuleSection>>.asSectionStates(
    id: String,
    loadingFirst: Boolean = true,
): Flow<LCE<HomeModuleSection>> {
    val operation = homeLoadOperation(id)
    return flow {
        if (loadingFirst) emit(LCE.Loading(operation))
        var leading = loadingFirst
        emitAll(
            map { state -> state.forOperation(operation) }
                .transform { state ->
                    // The opening Loading is already on screen; drop upstream's duplicate.
                    if (!(leading && state is LCE.Loading)) {
                        leading = false
                        emit(state)
                    }
                },
        )
    }.catchFailure(operation)
}

private fun LCE<HomeModuleSection>.forOperation(operation: String): LCE<HomeModuleSection> = when (this) {
    is LCE.Content -> this
    LCE.Uninitialized -> this
    is LCE.Loading -> LCE.Loading(operation)
    is LCE.Error -> LCE.Error(operation, error)
}

private fun <T> Flow<LCE<T>>.catchFailure(operation: String): Flow<LCE<T>> =
    catch { cancellation ->
        currentCoroutineContext().ensureActive()
        emit(LCE.Error(operation, cancellation))
    }
