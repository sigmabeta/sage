package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.ConstraintsSizeResolver
import coil3.compose.LocalPlatformContext
import coil3.compose.asPainter
import coil3.memory.MemoryCache
import coil3.SingletonImageLoader
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Dimension
import coil3.size.Size as CoilSize
import coil3.size.SizeResolver
import net.sigmabeta.sage.components.GridImageSize
import net.sigmabeta.sage.images.ImageCollage
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.SageMaterialVectors
import net.sigmabeta.sage.ui.composables.CollageLayout
import net.sigmabeta.sage.ui.composables.LocalSageRenderers
import net.sigmabeta.sage.ui.composables.SageImageContent
import net.sigmabeta.sage.ui.composables.SageRenderers
import net.sigmabeta.sage.ui.icons.CrossOutColor
import net.sigmabeta.sage.ui.icons.IcCrossOut24dp
import net.sigmabeta.sage.ui.vector
import androidx.compose.runtime.getValue

@Composable
fun CrossfadeImage(
    sourceInfo: SourceInfo,
    imagePlaceholder: Icon,
    contentDescription: String?,
    modifier: Modifier,
    // A second image to draw while this request is unresolved — typically the one the user
    // navigated away from. It is resolved from the memory cache before this request's own entry is
    // tried, so a destination that reuses another screen's artwork starts on that artwork.
    placeholderSourceInfo: SourceInfo? = null,
    // Whether an unresolved request may draw the model's placeholder icon. Off, it draws nothing
    // instead — used by a surface that must never flash a grey icon (a hero), where an empty frame
    // reads better than the loader's stand-in.
    placeholderIcon: Boolean = true,
    // In a preview / Paparazzi render (LocalInspectionMode = true), or when the debug "image loader"
    // setting selects FAKE ([LocalForceFakeImages]; default on in UI tests), Coil can't / shouldn't
    // fetch — render a deterministic generated gradient via FakeImage instead.
    forceGenBitmap: Boolean = LocalInspectionMode.current || LocalForceFakeImages.current,
    simulateError: Boolean = false,
    onImageLoadedChange: ((Boolean) -> Unit)? = null,
    // Hero / showcase surfaces (HeroImage) want the source-resolution bitmap so the upscale
    // into a large display rect is filtered from real pixels, not from a sub-sampled
    // approximation. Setting this true drops the ConstraintsSizeResolver and lets
    // AsyncImagePainter fall back to SizeResolver.ORIGINAL.
    loadOriginalSize: Boolean = false,
    // Where a cropped picture is anchored in its frame. The centre keeps today's look; a tall
    // picture can ask for its top instead.
    alignment: Alignment = Alignment.Center,
) {
    // The first image cell to compose is the first content the app shows; hosts that measure
    // startup (the Android benchmark build) provide a reporter that reports the app fully drawn.
    // The local is static, so the branch is stable within a host; production leaves it null.
    val reportFirstContent = LocalFirstContentReporter.current
    if (reportFirstContent != null) {
        LaunchedEffect(reportFirstContent) { reportFirstContent() }
    }

    // Perfetto section the device scroll macrobenchmark sums as "CrossfadeImage" — the image
    // composition/dispatch cost, nested inside the outer "GridImage" section.
    TraceSection("CrossfadeImage") {
        CrossfadeImageContent(
            sourceInfo = sourceInfo,
            imagePlaceholder = imagePlaceholder,
            contentDescription = contentDescription,
            modifier = modifier,
            placeholderSourceInfo = placeholderSourceInfo,
            placeholderIcon = placeholderIcon,
            forceGenBitmap = forceGenBitmap,
            simulateError = simulateError,
            onImageLoadedChange = onImageLoadedChange,
            loadOriginalSize = loadOriginalSize,
            alignment = alignment,
        )
    }
}

/** The dispatch body, split out so [CrossfadeImage] can wrap it in a Perfetto trace section. */
@Composable
private fun CrossfadeImageContent(
    sourceInfo: SourceInfo,
    imagePlaceholder: Icon,
    contentDescription: String?,
    modifier: Modifier,
    placeholderSourceInfo: SourceInfo?,
    placeholderIcon: Boolean,
    forceGenBitmap: Boolean,
    simulateError: Boolean,
    onImageLoadedChange: ((Boolean) -> Unit)?,
    loadOriginalSize: Boolean,
    alignment: Alignment,
) {
    // An app image renderer draws (and labels) this source itself, so the container must not label
    // it too; every other path is drawn by the branches below and is labelled here. The lookup runs
    // once per composition — this is a scroll-hot path — and the branch it dispatches to reuses it.
    val renderers = LocalSageRenderers.current
    val appContent = appImageContent(sourceInfo, forceGenBitmap, simulateError, renderers)
    val labelOnContainer = contentDescription != null && appContent == null
    val containerModifier = if (labelOnContainer) {
        modifier.imageLabel(contentDescription)
    } else {
        modifier
    }
    // The container's label already speaks for every branch; an app renderer is the one branch that
    // labels its own content, so it keeps receiving the description.
    val branchDescription = if (labelOnContainer) null else contentDescription

    // AnimatedContent gives each `sourceInfo` its own composition scope so the outgoing
    // branch can keep rendering the previous painter (and its loaded image) while the
    // incoming branch starts a fresh Coil load. Without this, a re-keyed request mutates the
    // same AsyncImagePainter and we lose the old frame the moment the source changes.
    //
    // [crossfadeImagesEnabled] is false on JS — the AnimatedContent slot footprint compounds
    // with Kotlin/JS's emulated `Long` ops during grid scroll. JS skips the wrapper entirely
    // and renders the active branch directly; source-change transitions become hard cuts.
    if (crossfadeImagesEnabled) {
        AnimatedContent(
            targetState = sourceInfo,
            contentKey = { it.info },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = containerModifier,
            label = "CrossfadeImage.source",
        ) { current ->
            sourceBranch(
                current = current,
                // A crossfade's outgoing slot draws the previous source, so it resolves that one;
                // every other composition reuses the container's lookup.
                appContent = if (current == sourceInfo) {
                    appContent
                } else {
                    appImageContent(current, forceGenBitmap, simulateError, renderers)
                },
                imagePlaceholder = imagePlaceholder,
                contentDescription = branchDescription,
                placeholderSourceInfo = placeholderSourceInfo,
                placeholderIcon = placeholderIcon,
                forceGenBitmap = forceGenBitmap,
                simulateError = simulateError,
                onImageLoadedChange = onImageLoadedChange,
                loadOriginalSize = loadOriginalSize,
                alignment = alignment,
            )
        }
    } else {
        Box(modifier = containerModifier) {
            sourceBranch(
                current = sourceInfo,
                appContent = appContent,
                imagePlaceholder = imagePlaceholder,
                contentDescription = branchDescription,
                placeholderSourceInfo = placeholderSourceInfo,
                placeholderIcon = placeholderIcon,
                forceGenBitmap = forceGenBitmap,
                simulateError = simulateError,
                onImageLoadedChange = onImageLoadedChange,
                loadOriginalSize = loadOriginalSize,
                alignment = alignment,
            )
        }
    }
}

/**
 * The image's accessibility label, once, on the container that holds every load-state branch.
 *
 * The branch under this container changes as the load progresses — nothing, the placeholder icon, the
 * cached or delivered picture, the error stand-in — so a label attached to the branch would appear
 * and disappear while a list that has not moved stays put. That makes the accessibility tree, and
 * anything fingerprinting it, change just because a download finished. One node at the image's own
 * bounds is the same label in every state: every branch fills the container, so the label covers
 * exactly the frame the picture occupies.
 */
private fun Modifier.imageLabel(contentDescription: String): Modifier = semantics {
    this.contentDescription = contentDescription
    role = Role.Image
}

/**
 * The app renderer that draws [sourceInfo], if any.
 *
 * Mirrors [sourceBranch]'s dispatch: a simulated error, the generated preview art, the empty source
 * and the collage are all drawn by SAGE, so an override is never consulted for them.
 */
private fun appImageContent(
    sourceInfo: SourceInfo,
    forceGenBitmap: Boolean,
    simulateError: Boolean,
    renderers: SageRenderers,
): SageImageContent? = when {
    simulateError -> null
    forceGenBitmap -> null
    sourceInfo.info == null -> null
    sourceInfo.info is ImageCollage -> null
    else -> renderers.imageContentFor(sourceInfo)
}

/**
 * The decoded bitmap the image loader still holds for [sourceInfo], if any.
 *
 * A cache lookup rather than a request: it runs during composition and returns the picture another
 * screen already drew, so a destination that reuses that screen's artwork can paint it on its very
 * first frame. `null` when the entry has been evicted, or the source is not a URL.
 */
@Composable
private fun rememberCachedPainter(sourceInfo: SourceInfo?): Painter? {
    val context = LocalPlatformContext.current
    val url = sourceInfo?.info as? String ?: return null

    return remember(context, url) {
        SingletonImageLoader.get(context)
            .memoryCache
            ?.get(MemoryCache.Key(url))
            ?.image
            ?.asPainter(context)
    }
}

/** Pulled out so both the animated + plain branches above share the dispatch logic. */
@Composable
private fun sourceBranch(
    current: SourceInfo,
    appContent: SageImageContent?,
    imagePlaceholder: Icon,
    contentDescription: String?,
    placeholderSourceInfo: SourceInfo?,
    placeholderIcon: Boolean,
    forceGenBitmap: Boolean,
    simulateError: Boolean,
    onImageLoadedChange: ((Boolean) -> Unit)?,
    loadOriginalSize: Boolean,
    alignment: Alignment,
) {
    val info = current.info
    when {
        info == null -> PlaceHolderImage(imagePlaceholder, Modifier.fillMaxSize())

        info is ImageCollage -> CollageImage(
            collage = info,
            imagePlaceholder = imagePlaceholder,
            placeholderIcon = placeholderIcon,
            forceGenBitmap = forceGenBitmap,
            simulateError = simulateError,
            onImageLoadedChange = onImageLoadedChange,
            alignment = alignment,
        )

        forceGenBitmap -> FakeImage(current, Modifier.fillMaxSize())

        else -> {
            if (appContent != null) {
                appContent(current, imagePlaceholder, contentDescription, Modifier.fillMaxSize())
            } else {
                RealImage(
                    sourceInfo = current,
                    imagePlaceholder = imagePlaceholder,
                    placeholderSourceInfo = placeholderSourceInfo,
                    placeholderIcon = placeholderIcon,
                    simulateError = simulateError,
                    onImageLoadedChange = onImageLoadedChange,
                    modifier = Modifier.fillMaxSize(),
                    loadOriginalSize = loadOriginalSize,
                    alignment = alignment,
                )
            }
        }
    }
}

/**
 * Several images in one frame. The collage is one image to a screen reader, so [CrossfadeImage]'s
 * container carries the description for the group; the first tile stands for the whole when a caller
 * tracks loading.
 */
@Composable
private fun CollageImage(
    collage: ImageCollage,
    imagePlaceholder: Icon,
    placeholderIcon: Boolean,
    forceGenBitmap: Boolean,
    simulateError: Boolean,
    onImageLoadedChange: ((Boolean) -> Unit)?,
    alignment: Alignment,
) {
    CollageLayout(
        tileCount = collage.sources.size,
        modifier = Modifier.fillMaxSize(),
    ) { index, tileModifier ->
        CrossfadeImage(
            sourceInfo = SourceInfo(collage.sources[index]),
            imagePlaceholder = imagePlaceholder,
            contentDescription = null,
            modifier = tileModifier,
            placeholderIcon = placeholderIcon,
            forceGenBitmap = forceGenBitmap,
            simulateError = simulateError,
            onImageLoadedChange = onImageLoadedChange?.takeIf { index == 0 },
            alignment = alignment,
        )
    }
}

@Composable
private fun RealImage(
    sourceInfo: SourceInfo,
    imagePlaceholder: Icon,
    placeholderSourceInfo: SourceInfo?,
    placeholderIcon: Boolean,
    simulateError: Boolean,
    onImageLoadedChange: ((Boolean) -> Unit)?,
    modifier: Modifier,
    loadOriginalSize: Boolean,
    alignment: Alignment,
) {
    if (simulateError) {
        ErrorImage(imagePlaceholder, contentDescription = null, modifier)
        return
    }

    val context = LocalPlatformContext.current
    // Without an explicit SizeResolver, rememberAsyncImagePainter falls back to
    // SizeResolver.ORIGINAL inside AsyncImagePainter.updateRequest and decodes every
    // cover at its source resolution — a 4K cover for a 64dp list thumb ends up as a
    // multi-MB native bitmap. ConstraintsSizeResolver is the same resolver AsyncImage
    // uses internally: applied as a Modifier it records the layout constraints during
    // measurement and feeds them to the request, so Coil samples to the displayed size.
    val sizeResolver = remember { ConstraintsSizeResolver() }
    // Snap the request to one of the GridImageSize buckets — cells with slightly different
    // measured pixels (different densities, column counts, paddings) collapse to the same
    // Coil memory-cache key instead of pinning a separate decoded bitmap each. Each bucket
    // is a square max-dim target; Coil's Scale.FILL + INEXACT then decides what gets
    // decoded against the source aspect.
    val bucketedSizeResolver = remember(sizeResolver) {
        SizeResolver { bucketRequestSize(sizeResolver.size()) }
    }
    val request = remember(context, sourceInfo.info, bucketedSizeResolver, loadOriginalSize) {
        val builder = ImageRequest.Builder(context).data(platformImageModel(sourceInfo.info))
        if (!loadOriginalSize) builder.size(bucketedSizeResolver)
        builder.build()
    }
    val asyncPainter = rememberAsyncImagePainter(
        model = request,
        contentScale = ContentScale.Crop,
        // Default for the painter is FilterQuality.Low (bilinear). When the decoded
        // bitmap doesn't match the cell pixel-for-pixel — e.g. Crop on a landscape
        // source into a portrait cell, or any case where Precision.INEXACT lets the
        // decoder return a slightly off size — bilinear can look soft. Medium picks up
        // mipmap-aware sampling where the backend supports it without the per-frame
        // bicubic cost of High.
        filterQuality = FilterQuality.Medium,
    )

    // Remeasure → reload, but only when the bucket changes. ConstraintsSizeResolver
    // updates its latestConstraints on every measure pass; AsyncImagePainter only consumes
    // sizeResolver.size() once per launchJob() execution. Calling painter.restart() pushes
    // the painter back through Empty → Loading → Success — during Loading the Crossfade
    // shows the dark placeholder, which is what you see as a black flicker when a window
    // resize keeps the cell in the same bucket. Restart only when the bucket flips so
    // the cached bitmap stays painted while the cell's measured size drifts within a
    // bucket. (Skip entirely for original-size since pixel-size changes can't change
    // what gets loaded.)
    var measuredSize by remember(sourceInfo.info) { mutableStateOf(IntSize.Zero) }
    var lastBucket by remember(sourceInfo.info) { mutableStateOf<GridImageSize?>(null) }
    LaunchedEffect(measuredSize, loadOriginalSize) {
        // A cell measured 0 in either axis (a collapsed layout region — e.g. a tiny desktop window
        // or a squeezed landscape pane) has nothing to bucket, and Coil's Size(w, h) rejects a
        // non-positive pixel dimension ("px must be > 0"). Skip until both axes are positive.
        if (loadOriginalSize || measuredSize.width <= 0 || measuredSize.height <= 0) return@LaunchedEffect
        val newBucket = bucketFor(CoilSize(measuredSize.width, measuredSize.height)) ?: return@LaunchedEffect
        val previousBucket = lastBucket
        lastBucket = newBucket
        if (previousBucket != null && previousBucket != newBucket) {
            asyncPainter.restart()
        }
    }

    val sizingModifier = if (loadOriginalSize) {
        modifier
    } else {
        modifier.then(sizeResolver).onSizeChanged { measuredSize = it }
    }

    RealStandardImage(
        asyncPainter,
        sourceInfo,
        imagePlaceholder,
        // The handoff first (another screen's artwork), then this request's own entry: a URL the
        // loader has already decoded — this screen revisited, or the same artwork seen elsewhere —
        // is painted from the cache in the very first frame instead of after an engine round trip.
        rememberCachedPainter(placeholderSourceInfo ?: sourceInfo),
        placeholderIcon,
        onImageLoadedChange,
        sizingModifier,
        alignment,
    )
}

@Composable
private fun RealStandardImage(
    asyncPainter: AsyncImagePainter,
    sourceInfo: SourceInfo,
    imagePlaceholder: Icon,
    placeholderPainter: Painter?,
    placeholderIcon: Boolean,
    onImageLoadedChange: ((Boolean) -> Unit)?,
    modifier: Modifier,
    alignment: Alignment,
) {
    val state by asyncPainter.state.collectAsState()
    val isLoaded = state is AsyncImagePainter.State.Success
    // rememberUpdatedState so the callback can be a fresh lambda each recomposition
    // without re-firing the LaunchedEffect — if the outer AnimatedContent / Crossfade keeps
    // this branch alive during a transition we don't want to re-report a stale loaded=true.
    val latestCallback by rememberUpdatedState(onImageLoadedChange)
    LaunchedEffect(isLoaded) {
        latestCallback?.invoke(isLoaded)
    }

    // Coil's engine only calls Target.onStart (which transitions us to State.Loading) on a
    // memory-cache MISS; a hit skips the engine pipeline and goes Empty -> Success directly.
    // We can't pre-check the memory cache from composition (Coil's MemoryCache.Key includes
    // size extras, and the size isn't resolved until layout), so we infer hit-vs-miss from the
    // state trajectory: a Loading we've observed means a real fetch.
    var sawLoading by remember(sourceInfo.info) { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state is AsyncImagePainter.State.Loading) {
            sawLoading = true
        }
    }

    // Only wrap in a Crossfade once a real fetch has been seen. A memory-cache hit goes
    // Empty -> Success without ever passing through Loading, so it renders through the direct
    // branch below (a hard cut) and skips the Crossfade slot/layout footprint entirely — the
    // common case while scrolling through already-seen cells. A real fetch still crossfades.
    if (crossfadeImagesEnabled && sawLoading) {
        Crossfade(
            targetState = state,
            label = "Image Crossfade",
            modifier = modifier,
        ) { loadingState ->
            stateBranch(
                loadingState,
                asyncPainter,
                imagePlaceholder,
                placeholderPainter,
                placeholderIcon,
                alignment,
            )
        }
    } else {
        Box(modifier = modifier) {
            stateBranch(
                state,
                asyncPainter,
                imagePlaceholder,
                placeholderPainter,
                placeholderIcon,
                alignment,
            )
        }
    }
}

/** Pulled out so both the Crossfade'd + plain branches above share the state dispatch. */
@Composable
private fun stateBranch(
    loadingState: AsyncImagePainter.State,
    asyncPainter: AsyncImagePainter,
    imagePlaceholder: Icon,
    placeholderPainter: Painter?,
    placeholderIcon: Boolean,
    alignment: Alignment,
) {
    when (loadingState) {
        is AsyncImagePainter.State.Success -> Image(
            painter = asyncPainter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = alignment,
            modifier = Modifier.fillMaxSize(),
        )

        is AsyncImagePainter.State.Error -> ErrorImage(
            imagePlaceholder,
            contentDescription = null,
            Modifier.fillMaxSize(),
        )

        // A decoded bitmap is the picture the loader is about to deliver anyway; drawing it now
        // (rather than waiting for the async hit) is what keeps a destination that reuses another
        // screen's artwork from flashing a stand-in.
        else -> when {
            placeholderPainter != null -> Image(
                painter = placeholderPainter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = alignment,
                modifier = Modifier.fillMaxSize(),
            )

            placeholderIcon -> PlaceHolderImage(imagePlaceholder, Modifier.fillMaxSize())

            // Nothing to draw yet and this surface refuses the stand-in: leave the frame empty and
            // let the container's own background show until the image arrives.
            else -> Unit
        }
    }
}

/**
 * The stand-in drawn while an image loads; public for [LocalSageRenderers]' `imageContentFor`. The
 * background fills the frame, and the whole icon is centred in it whatever the frame's shape.
 */
@Composable
fun PlaceHolderImage(
    imagePlaceholder: Icon,
    modifier: Modifier
) {
    Image(
        imageVector = imagePlaceholder.vector(),
        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
    )
}

/**
 * The stand-in for an image that failed; public for [LocalSageRenderers]' `imageContentFor`. Like
 * [PlaceHolderImage], it shows the whole icon in a frame of any shape, with the cross-out over it.
 */
@Composable
fun ErrorImage(
    imagePlaceholder: Icon,
    contentDescription: String?,
    modifier: Modifier
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.errorContainer)
            .fillMaxSize()
            .padding(4.dp),
    ) {
        Image(
            imageVector = imagePlaceholder.vector(),
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.error),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )

        val errorContainer = MaterialTheme.colorScheme.errorContainer
        val errorBackground = MaterialTheme.colorScheme.error
        val crossOutVector = remember(errorBackground, errorContainer) {
            SageMaterialVectors.IcCrossOut24dp(
                mapOf(
                    CrossOutColor.Line to errorBackground,
                    CrossOutColor.Halo to errorContainer,
                )
            )
        }
        // Icon draws with ContentScale.Fit, like the image above, so the two line up in any frame.
        Icon(
            imageVector = crossOutVector,
            tint = Color.Unspecified,
            contentDescription = null,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * The [GridImageSize] bucket a measured cell falls into, or `null` if both axes are
 * unbounded (Dimension.Undefined) — in which case Coil's own fallbacks resolve the
 * request to the source's original size.
 *
 * Uses the largest measured dimension to pick the smallest bucket that contains it; if
 * the measurement is larger than every bucket, the largest bucket is used.
 */
private fun bucketFor(measured: CoilSize): GridImageSize? {
    val w = (measured.width as? Dimension.Pixels)?.px ?: 0
    val h = (measured.height as? Dimension.Pixels)?.px ?: 0
    val maxDim = maxOf(w, h)
    if (maxDim <= 0) return null
    return GridImageSize.entries.firstOrNull { maxDim <= it.pixels }
        ?: GridImageSize.entries.last()
}

/**
 * Snap a measured size to one of the [GridImageSize] buckets so cells with slightly
 * different pixel measurements still share Coil memory-cache entries. Result is a square
 * ([pixels] × [pixels]); Coil's [coil3.size.Scale.FILL] + `Precision.INEXACT` then samples
 * the source bitmap to cover that square, preserving source aspect (so square buckets
 * don't force the decoded bitmap to be square).
 */
private fun bucketRequestSize(measured: CoilSize): CoilSize {
    val bucket = bucketFor(measured) ?: return measured
    return CoilSize(bucket.pixels, bucket.pixels)
}
