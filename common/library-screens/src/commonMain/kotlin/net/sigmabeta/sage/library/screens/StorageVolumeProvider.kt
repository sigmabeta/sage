package net.sigmabeta.sage.library.screens

/**
 * A mounted storage volume the picker can jump between: [label] is the human-readable name
 * ("Internal shared storage", "SD card", ...) and [path] is the volume's root directory
 * (`/storage/emulated/0`, `/storage/1A2B-3C4D`, ...).
 */
data class StorageVolumeInfo(
    val label: String,
    val path: String,
)

/**
 * Supplies the device's mounted storage volumes to the picker. An Android app passes `AndroidStorageVolumeProvider`,
 * which asks the system, because apps can't list the `/storage` folder the volumes are in. A desktop has no such notion
 * and uses [None].
 *
 * With more than one volume the picker opens on a list of them, and "Go up a folder" from a volume's root goes back
 * there. With one or none it opens on the default folder.
 */
fun interface StorageVolumeProvider {
    fun volumes(): List<StorageVolumeInfo>

    companion object {
        /** No volumes to choose between. */
        val None: StorageVolumeProvider = StorageVolumeProvider { emptyList() }
    }
}
