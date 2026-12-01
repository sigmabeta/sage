package net.sigmabeta.sage.storage.common

import kotlinx.browser.window
import org.w3c.dom.StorageEvent

private object LocalStorageArea : StorageArea {
    override fun getItem(key: String): String? = window.localStorage.getItem(key)

    override fun setItem(key: String, value: String) = window.localStorage.setItem(key, value)
}

/**
 * A [Storage] over `window.localStorage`, kept live across tabs: the `storage` event, which fires
 * in the other tabs of the origin, is passed to the shared [AreaStorage]. [keyPrefix] is added to
 * every key. Use one instance per page so consumers of a key share one flow.
 */
class LocalStorageStorage private constructor(private val inner: AreaStorage) : Storage by inner {
    constructor(keyPrefix: String = "") : this(AreaStorage(LocalStorageArea, keyPrefix))

    init {
        window.addEventListener("storage", { event ->
            val storageEvent = event.unsafeCast<StorageEvent>()
            // The event also fires for sessionStorage, which this class never uses; a null area
            // is treated as localStorage.
            val area = storageEvent.storageArea
            if (area == null || area == window.localStorage) {
                inner.onExternalChange(storageEvent.key, storageEvent.newValue)
            }
        })
    }
}
