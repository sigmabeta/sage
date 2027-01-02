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
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.floor

/** The task that stamps the splash image in a dev build. */
internal const val DEBUG_SPLASH_TASK = "stampDebugSplash"

/** The task that stamps the app's PNG window icons in a dev build. */
internal const val DEBUG_ICONS_TASK = "stampDebugIcons"

/** Where the stamped splash and icons go under the build folder. */
internal const val DEBUG_STRIPES_DIRECTORY = "generated/sage/debugStripes"

/** The y coordinate of the top edge of the striped band in the 100-unit square. */
private const val BAND_TOP = 86.0

/** Where the first white stripe starts in x + y on the 100-unit square, and each stripe's width. */
private const val FIRST_WHITE_STRIPE = 80.0
private const val STRIPE_WIDTH = 6.0

/** The white and near-black values of the stripes. */
private const val STRIPE_WHITE = 0xFF
private const val STRIPE_BLACK = 0x11

/** The sub-samples per axis in each pixel's anti-aliasing grid. */
private const val SUBSAMPLES = 4
private const val SUBSAMPLE_COUNT = SUBSAMPLES * SUBSAMPLES

/**
 * Draws a band of diagonal black and white warning stripes along the bottom 14% of [image], on the same size.
 * Each pixel is sampled on a 4x4 grid: sub-samples at or below the band's top edge take the white or near-black
 * stripe from their diagonal position x + y in the 100-unit square, with six-unit stripes. The averaged stripe
 * colour is blended over the original pixel by coverage while keeping the original alpha, so transparent pixels
 * stay transparent and pixels above the band are unchanged.
 */
internal fun stampDebugStripes(image: BufferedImage): BufferedImage {
    // Pure pixel arithmetic: initialising AWT's graphics environment fails in a Gradle daemon whose DISPLAY points
    // at no server.
    val width = image.width
    val height = image.height
    val stamped = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    for (y in 0 until height) {
        val aboveBand = (y + 1) * 100.0 / height <= BAND_TOP
        for (x in 0 until width) {
            val pixel = if (aboveBand) image.getRGB(x, y) else stampedPixel(image, x, y, width, height)
            stamped.setRGB(x, y, pixel)
        }
    }
    return stamped
}

/** The stamped colour of one pixel in the band: coverage-weighted stripe over the original, at its own alpha. */
private fun stampedPixel(image: BufferedImage, x: Int, y: Int, width: Int, height: Int): Int {
    val argb = image.getRGB(x, y)
    var count = 0
    var stripeSum = 0
    for (sy in 0 until SUBSAMPLES) {
        val yUnit = (y + (sy + 0.5) / SUBSAMPLES) * 100.0 / height
        if (yUnit < BAND_TOP) continue
        for (sx in 0 until SUBSAMPLES) {
            val xUnit = (x + (sx + 0.5) / SUBSAMPLES) * 100.0 / width
            stripeSum += stripeValue(xUnit + yUnit)
            count++
        }
    }
    val alpha = (argb ushr 24) and 0xFF
    val red = blend((argb shr 16) and 0xFF, stripeSum, count)
    val green = blend((argb shr 8) and 0xFF, stripeSum, count)
    val blue = blend(argb and 0xFF, stripeSum, count)
    return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}

/** Blends [stripeSum], the sum of the covered sub-samples' grey value, over [original] by the coverage. */
private fun blend(original: Int, stripeSum: Int, count: Int): Int =
    (original * (SUBSAMPLE_COUNT - count) + stripeSum + SUBSAMPLE_COUNT / 2) / SUBSAMPLE_COUNT

/** The stripe's grey value at a diagonal position x + y on the 100-unit square. */
private fun stripeValue(diagonal: Double): Int {
    val step = floor((diagonal - FIRST_WHITE_STRIPE) / STRIPE_WIDTH).toInt()
    return if (step % 2 == 0) STRIPE_WHITE else STRIPE_BLACK
}

/**
 * Stamps [images] into [outputDirectory] by pixel arithmetic, one file per input under its own file name. A square
 * image is written as PNG bytes, while a non-square image is copied byte for byte, so only square images get the
 * band. Java's splash loader detects the format from the content, so PNG bytes under a `.gif` or `.jpg` name are
 * fine.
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
