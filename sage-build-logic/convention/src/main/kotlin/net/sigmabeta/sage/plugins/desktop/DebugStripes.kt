package net.sigmabeta.sage.plugins.desktop

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.language.jvm.tasks.ProcessResources
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** The task that stamps the splash image in a dev build. */
internal const val DEBUG_SPLASH_TASK = "stampDebugSplash"

/** The task that stamps the app's PNG window icons in a dev build. */
internal const val DEBUG_ICONS_TASK = "stampDebugIcons"

/** Where the stamped splash and icons go under the build folder. */
internal const val DEBUG_STRIPES_DIRECTORY = "generated/sage/debugStripes"

/** The y coordinate of the top edge of the striped band in the 100-unit square. */
private const val BAND_TOP = 86.0

/** The number of white and black stripe pairs across the square. */
private const val STRIPE_COUNT = 12

/** The near-black of the dark stripes, which reads as black over the images. */
private val STRIPE_BLACK = Color(0x11, 0x11, 0x11)

/**
 * Draws a band of diagonal black and white warning stripes along the bottom 14% of [image], on the same size.
 * Each stripe is a slanted parallelogram six units wide at the bottom; the band is drawn source-atop, so
 * transparent corners stay transparent and pixels above the band are unchanged.
 */
internal fun stampDebugStripes(image: BufferedImage): BufferedImage {
    val stamped = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
    val graphics = stamped.createGraphics()
    try {
        graphics.drawImage(image, 0, 0, null)
        graphics.composite = AlphaComposite.SrcAtop
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        graphics.scale(image.width / 100.0, image.height / 100.0)
        for (j in 0 until STRIPE_COUNT) {
            paintStripe(graphics, j, -20, Color.WHITE)
            paintStripe(graphics, j, -14, STRIPE_BLACK)
        }
    } finally {
        graphics.dispose()
    }
    return stamped
}

/** Paints one parallelogram stripe, in units of a 100-unit square, offset from the pattern's 12-unit step. */
private fun paintStripe(graphics: Graphics2D, j: Int, offset: Int, color: Color) {
    val stripe = Path2D.Double()
    stripe.moveTo(j * 12.0 + offset, 100.0)
    stripe.lineTo(j * 12.0 + offset + 14.0, BAND_TOP)
    stripe.lineTo(j * 12.0 + offset + 20.0, BAND_TOP)
    stripe.lineTo(j * 12.0 + offset + 6.0, 100.0)
    stripe.closePath()
    graphics.color = color
    graphics.fill(stripe)
}

/**
 * Stamps [images] into [outputDirectory] with Java2D's offscreen images, one file per input under its own file
 * name. A square image is written as PNG bytes, while a non-square image is copied byte for byte, so only square
 * images get the band. Java's splash loader detects the format from the content, so PNG bytes under a `.gif` or
 * `.jpg` name are fine.
 */
@CacheableTask
internal abstract class StampDebugStripes : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val images: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun stamp() {
        val output = outputDirectory.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        images.files.sortedBy { it.name }.forEach { source ->
            if (!source.isFile) {
                throw GradleException("SAGE: the image $source doesn't exist, so debug stripes can't be stamped on it.")
            }
            val picture = ImageIO.read(source)
                ?: throw GradleException("SAGE: $source is not an image that debug stripes can be stamped on.")
            val destination = File(output, source.name)
            if (picture.width == picture.height) {
                ImageIO.write(stampDebugStripes(picture), "png", destination)
            } else {
                source.copyTo(destination, overwrite = true)
            }
        }
    }
}

/**
 * Replaces the PNGs in the `icons` folder of the main resources with stamped copies in `processResources`, leaving
 * any other resource and any non-square icon as the app has it. The stamped directory is added as the `icons`
 * folder and the originals are excluded, so there is one copy of each file.
 */
internal fun Project.configureDebugStripesIcons() {
    val resources = extensions.getByType<SourceSetContainer>().getByName("main").resources
    val icons = resources.matching { include("icons/*.png") }
    val stamp = tasks.register<StampDebugStripes>(DEBUG_ICONS_TASK) {
        description = "Stamps debug stripes on the app's PNG window icons."
        images.from(icons)
        outputDirectory.set(layout.buildDirectory.dir("$DEBUG_STRIPES_DIRECTORY/icons"))
    }
    tasks.named<ProcessResources>("processResources") {
        exclude("icons/*.png")
        from(stamp.flatMap { it.outputDirectory }) { into("icons") }
    }
}
