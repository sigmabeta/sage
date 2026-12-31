package net.sigmabeta.sage.ui.composables.subs

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import okio.Buffer

/**
 * A tall test picture through Coil's normal pipeline: its top three tenths red and the rest blue.
 *
 * Cropped to a square, the default centre alignment shows blue and top alignment shows red, so a
 * test can tell where a picture is anchored without painting it itself.
 */
internal object SplitImageFetcher {
    const val SCHEME = "sage-uitest-split"
    const val URL = "$SCHEME://picture.png"

    /** 2 x 10 PNG: rows 0..2 red, rows 3..9 blue. */
    private val PNG = (
        "89504e470d0a1a0a0000000d49484452000000020000000a08060000009ee58f49" +
            "0000001549444154789c63f8cfc0f01f84193019509a4c0600e5c827d9331d78660000000049454e44ae426082"
        )
        .chunked(2)
        .map { it.toInt(16).toByte() }
        .toByteArray()

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme == SCHEME) {
                object : Fetcher {
                    override suspend fun fetch(): FetchResult = SourceFetchResult(
                        source = ImageSource(
                            source = Buffer().apply { write(PNG) },
                            fileSystem = options.fileSystem,
                        ),
                        mimeType = "image/png",
                        dataSource = DataSource.DISK,
                    )
                }
            } else {
                null
            }
    }
}
