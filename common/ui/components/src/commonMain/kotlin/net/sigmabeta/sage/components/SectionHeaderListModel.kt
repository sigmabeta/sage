package net.sigmabeta.sage.components

data class SectionHeaderListModel(
    val title: String,
    override val dataId: Long = title.hashCode().toLong(),
) : ListModel() {
    override val columns = ListModel.COLUMNS_ALL
}
