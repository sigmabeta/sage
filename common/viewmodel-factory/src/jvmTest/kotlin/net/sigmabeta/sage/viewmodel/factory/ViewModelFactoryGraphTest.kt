package net.sigmabeta.sage.viewmodel.factory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.IntoMap
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import dev.zacsweers.metro.createGraph
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactoryKey
import dev.zacsweers.metrox.viewmodel.ViewModelGraph
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import net.sigmabeta.sage.di.AppScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotSame

@Inject
class PlainViewModel : ViewModel()

private val ID_KEY = object : CreationExtras.Key<String> {}

@AssistedInject
class AssistedViewModel(@Assisted val id: String) : ViewModel()

@AssistedInject
class ManualViewModel(@Assisted val id: String) : ViewModel()

@AssistedFactory
fun interface AssistedViewModelFactory : ViewModelAssistedFactory {
    override fun create(extras: CreationExtras): ViewModel = create(requireNotNull(extras[ID_KEY]))

    fun create(@Assisted id: String): AssistedViewModel
}

@AssistedFactory
fun interface ManualViewModelFactory : ManualViewModelAssistedFactory {
    fun create(@Assisted id: String): ManualViewModel
}

@BindingContainer
object ViewModelsBindings {
    @Provides
    @IntoMap
    @ViewModelKey(PlainViewModel::class)
    fun plain(): ViewModel = PlainViewModel()

    @Provides
    @IntoMap
    @ViewModelAssistedFactoryKey(AssistedViewModel::class)
    fun assisted(factory: AssistedViewModelFactory): ViewModelAssistedFactory = factory

    @Provides
    @IntoMap
    @ManualViewModelAssistedFactoryKey(ManualViewModelFactory::class)
    fun manual(factory: ManualViewModelFactory): ManualViewModelAssistedFactory = factory
}

@SingleIn(AppScope::class)
@DependencyGraph(AppScope::class, bindingContainers = [ViewModelFactoryBindings::class, ViewModelsBindings::class])
interface FullViewModelGraph : ViewModelGraph

@SingleIn(AppScope::class)
@DependencyGraph(AppScope::class, bindingContainers = [ViewModelFactoryBindings::class])
interface EmptyViewModelGraph : ViewModelGraph

abstract class FeatureScope

/** How a feature registers its screen's ViewModel. Its own scope, so the other graphs do not see it. */
@Inject
@ViewModelKey
@ContributesIntoMap(FeatureScope::class, binding = binding<ViewModel>())
class ContributedViewModel : ViewModel()

@SingleIn(AppScope::class)
@DependencyGraph(
    AppScope::class,
    additionalScopes = [FeatureScope::class],
    bindingContainers = [ViewModelFactoryBindings::class],
)
interface ContributedViewModelGraph : ViewModelGraph

class OwnFactory(
    override val viewModelProviders: Map<kotlin.reflect.KClass<out ViewModel>, () -> ViewModel>,
) : MetroViewModelFactory()

@BindingContainer
object OwnFactoryBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun factory(providers: Map<kotlin.reflect.KClass<out ViewModel>, () -> ViewModel>): MetroViewModelFactory =
        OwnFactory(providers)
}

@SingleIn(AppScope::class)
@DependencyGraph(AppScope::class, bindingContainers = [OwnFactoryBindings::class, ViewModelsBindings::class])
interface ReplacedFactoryGraph : ViewModelGraph

abstract class OtherScope

/** What an app that does not opt in looks like: its own factory, contributed to its own scope. */
@Inject
@SingleIn(OtherScope::class)
@ContributesBinding(OtherScope::class)
class ContributedFactory(
    override val viewModelProviders: Map<kotlin.reflect.KClass<out ViewModel>, () -> ViewModel>,
) : MetroViewModelFactory()

@SingleIn(OtherScope::class)
@DependencyGraph(OtherScope::class)
interface NotOptedInGraph : ViewModelGraph

class ViewModelFactoryGraphTest {
    @Test
    fun createsPlainViewModelFromTheProviderMap() {
        val factory = createGraph<FullViewModelGraph>().metroViewModelFactory

        val first = factory.create(PlainViewModel::class, CreationExtras.Empty)

        assertIs<PlainViewModel>(first)
        assertNotSame(first, factory.create(PlainViewModel::class, CreationExtras.Empty))
    }

    @Test
    fun createsAContributedViewModel() {
        val factory = createGraph<ContributedViewModelGraph>().metroViewModelFactory

        assertIs<ContributedViewModel>(factory.create(ContributedViewModel::class, CreationExtras.Empty))
    }

    @Test
    fun createsAssistedViewModelFromTheExtras() {
        val factory = createGraph<FullViewModelGraph>().metroViewModelFactory
        val extras = MutableCreationExtras().apply { set(ID_KEY, "42") }

        val viewModel = factory.create(AssistedViewModel::class, extras)

        assertEquals("42", viewModel.id)
    }

    @Test
    fun createsManuallyAssistedViewModel() {
        val factory = createGraph<FullViewModelGraph>().metroViewModelFactory

        val viewModel = factory.createManuallyAssistedFactory(ManualViewModelFactory::class)().create("7")

        assertEquals("7", viewModel.id)
    }

    @Test
    fun emptyProviderMapsAreAccepted() {
        val factory = createGraph<EmptyViewModelGraph>().metroViewModelFactory

        assertFailsWith<IllegalArgumentException> { factory.create(PlainViewModel::class, CreationExtras.Empty) }
    }

    @Test
    fun anAppCanReplaceTheBindingWithItsOwn() {
        val factory = createGraph<ReplacedFactoryGraph>().metroViewModelFactory

        assertIs<OwnFactory>(factory)
        assertIs<PlainViewModel>(factory.create(PlainViewModel::class, CreationExtras.Empty))
    }

    @Test
    fun anAppThatDoesNotOptInKeepsItsOwnContributedBinding() {
        val factory = createGraph<NotOptedInGraph>().metroViewModelFactory

        assertIs<ContributedFactory>(factory)
    }
}
