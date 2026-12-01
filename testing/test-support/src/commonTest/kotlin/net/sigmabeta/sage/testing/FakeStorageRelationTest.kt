package net.sigmabeta.sage.testing

import net.sigmabeta.sage.storage.common.AreaStorage
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.storage.common.StorageArea

class FakeSeparateStorageCases : StorageRelationCases() {
    override val keySharing = KeySharing.SEPARATE
    override val saveVisibleImmediately = true

    override fun open(): Storage = FakeStorage(keySharing = keySharing)
}

class FakeBrowserStorageCases : StorageRelationCases() {
    override val keySharing = KeySharing.SAVE_INT_MOVES_STRING_FLOW
    override val saveVisibleImmediately = true

    override fun open(): Storage = FakeStorage(keySharing = keySharing)
}

class FakeTypedSlotStorageCases : StorageRelationCases() {
    override val keySharing = KeySharing.ONE_TYPED_SLOT
    override val saveVisibleImmediately = true

    override fun open(): Storage = FakeStorage(keySharing = keySharing)
}

/** The default relation is the browser's. */
class FakeDefaultStorageCases : StorageRelationCases() {
    override val keySharing = KeySharing.SAVE_INT_MOVES_STRING_FLOW
    override val saveVisibleImmediately = true

    override fun open(): Storage = FakeStorage()
}

/** The real browser-style backend, so the browser relation is checked against what it does. */
class AreaStorageRelationCases : StorageRelationCases() {
    override val keySharing = KeySharing.SAVE_INT_MOVES_STRING_FLOW
    override val saveVisibleImmediately = true

    private val area = object : StorageArea {
        private val items = mutableMapOf<String, String>()

        override fun getItem(key: String): String? = items[key]

        override fun setItem(key: String, value: String) {
            items[key] = value
        }
    }

    override fun open(): Storage = AreaStorage(area)
}
