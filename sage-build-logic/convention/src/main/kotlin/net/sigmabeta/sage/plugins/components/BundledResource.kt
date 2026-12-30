package net.sigmabeta.sage.plugins.components

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/** Reads a text resource bundled with the build logic. */
internal fun bundledResourceText(resource: String, missingMessage: String): String =
    requireNotNull(BundledResource::class.java.getResourceAsStream(resource)) {
        "$missingMessage: $resource"
    }.use { it.readBytes().toString(Charsets.UTF_8) }

/** Names resources looked up on the build logic's classpath. */
private object BundledResource

/**
 * Writes a text resource bundled with the build logic to a file, because R8, ProGuard and detekt
 * read their rules from files and the bundled copy lives in the build-logic jar.
 */
@CacheableTask
internal abstract class WriteBundledResourceTask : DefaultTask() {
    /** The resource's path from the classpath root, such as `/net/sigmabeta/sage/r8/sage-android-app-rules.pro`. */
    @get:Input
    abstract val resource: Property<String>

    /** The error message's text when the resource is missing, without the resource path. */
    @get:Input
    abstract val missingMessage: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun write() {
        val path = resource.get()
        val text = bundledResourceText(path, missingMessage.get())
        outputFile.get().asFile.apply {
            parentFile.mkdirs()
            writeText(text)
        }
    }
}
