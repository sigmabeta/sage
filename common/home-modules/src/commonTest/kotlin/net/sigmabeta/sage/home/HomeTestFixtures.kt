package net.sigmabeta.sage.home

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingType

internal data class TestItem(val name: String) : ListModel() {
    override val dataId = name.hashCode().toLong()
    override val columns = 1
}

internal fun items(vararg names: String): ImmutableList<ListModel> =
    persistentListOf(*names.map { TestItem(it) }.toTypedArray())

/** A module that overrides nothing optional, so tests see the interface defaults. */
internal class MinimalModule(
    override val id: String,
    override val priority: Int = 0,
) : HomeModule {
    override fun state(): Flow<LCE<HomeModuleSection>> = emptyFlow()
}

internal class TestModule(
    override val id: String,
    override val priority: Int = 0,
    override val showHeader: Boolean = true,
    override val singleItemAsCard: Boolean = false,
    override val keepHeaderWhenEmpty: Boolean = false,
    override val loadingType: LoadingType = LoadingType.COVER,
    override val loadingItemCount: Int = 6,
) : HomeModule {
    override fun state(): Flow<LCE<HomeModuleSection>> = emptyFlow()
}

internal fun section(
    id: String = "sample",
    priority: Int = 0,
    lce: LCE<HomeModuleSection>,
    showHeader: Boolean = true,
    hasEmitted: Boolean = true,
    singleItemAsCard: Boolean = false,
    keepHeaderWhenEmpty: Boolean = false,
    loadingType: LoadingType = LoadingType.COVER,
    loadingItemCount: Int = 6,
) = HomeSectionState(
    id = id,
    priority = priority,
    lce = lce,
    showHeader = showHeader,
    hasEmitted = hasEmitted,
    singleItemAsCard = singleItemAsCard,
    keepHeaderWhenEmpty = keepHeaderWhenEmpty,
    loadingType = loadingType,
    loadingItemCount = loadingItemCount,
)
