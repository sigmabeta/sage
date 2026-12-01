package net.sigmabeta.sage.testing

import net.sigmabeta.sage.storage.common.PropertiesFileStorage
import net.sigmabeta.sage.storage.common.Storage
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest

/** The real file backend, so the separate-slots relation is checked against what it does. */
class PropertiesFileRelationCases : StorageRelationCases() {
    private val dir: File = Files.createTempDirectory("fake-storage-relation").toFile()

    override val keySharing = KeySharing.SEPARATE
    override val saveVisibleImmediately = true

    override fun open(): Storage = PropertiesFileStorage(File(dir, "settings.properties"), header = "Test settings")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }
}
