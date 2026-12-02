import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files

/**
 * Copies the source file unless the copy exists; an existing copy is never touched.
 *
 * A value source because Gradle does not record the files one reads. Plain file access here would make
 * "the copy is missing" a configuration cache input, which the copy itself then invalidates. Gradle also
 * obtains it again when it reuses a cache entry, so a deleted copy comes back.
 */
internal abstract class LocalPropertiesCopy : ValueSource<Boolean, LocalPropertiesCopy.Parameters> {
    interface Parameters : ValueSourceParameters {
        val source: RegularFileProperty
        val copy: RegularFileProperty
    }

    /** The same answer whether or not it copied, so that the configuration cache entry stays valid. */
    override fun obtain(): Boolean {
        val source = parameters.source.get().asFile.toPath()
        val copy = parameters.copy.get().asFile.toPath()
        if (Files.exists(source) && !Files.exists(copy)) {
            try {
                Files.copy(source, copy)
            } catch (_: FileAlreadyExistsException) {
                // Another build of this checkout got there first; its copy stays.
            }
        }
        return true
    }
}
