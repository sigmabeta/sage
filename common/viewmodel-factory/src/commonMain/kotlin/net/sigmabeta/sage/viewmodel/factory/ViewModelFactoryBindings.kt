package net.sigmabeta.sage.viewmodel.factory

import androidx.lifecycle.ViewModel
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactory
import net.sigmabeta.sage.di.AppScope
import kotlin.reflect.KClass

private typealias ManualAssistedFactoryProviders =
    Map<KClass<out ManualViewModelAssistedFactory>, () -> ManualViewModelAssistedFactory>

/**
 * The [MetroViewModelFactory] behind `metroViewModel<T>()`: it takes the plain, assisted and
 * manually-assisted provider maps that the graph's ViewModel multibindings fill.
 */
class SageMetroViewModelFactory(
    override val viewModelProviders: Map<KClass<out ViewModel>, () -> ViewModel>,
    override val assistedFactoryProviders: Map<KClass<out ViewModel>, () -> ViewModelAssistedFactory>,
    override val manualAssistedFactoryProviders: ManualAssistedFactoryProviders,
) : MetroViewModelFactory()

/**
 * Binds [MetroViewModelFactory] to a [SageMetroViewModelFactory]. Not auto-contributed: a graph
 * opts in by listing it in `bindingContainers`, so an app that keeps its own factory cannot get a
 * duplicate binding from this module.
 */
@BindingContainer
object ViewModelFactoryBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideViewModelFactory(
        viewModelProviders: Map<KClass<out ViewModel>, () -> ViewModel>,
        assistedFactoryProviders: Map<KClass<out ViewModel>, () -> ViewModelAssistedFactory>,
        manualAssistedFactoryProviders: ManualAssistedFactoryProviders,
    ): MetroViewModelFactory =
        SageMetroViewModelFactory(viewModelProviders, assistedFactoryProviders, manualAssistedFactoryProviders)
}
