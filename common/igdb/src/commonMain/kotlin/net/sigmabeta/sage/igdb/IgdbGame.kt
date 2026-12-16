package net.sigmabeta.sage.igdb

/**
 * A game on IGDB: its numeric [id] (as a string, since callers treat it as an opaque identifier),
 * display [name], URL [slug], the platforms it released on (IGDB platform ids, plus their short
 * names such as "SNES" where IGDB has one, else the full name), its first release year (UTC) if
 * known, and its cover art's IGDB image id.
 */
data class IgdbGame(
    val id: String,
    val name: String,
    val slug: String,
    val platformIds: List<Int> = emptyList(),
    val platformNames: List<String> = emptyList(),
    val releaseYear: Int? = null,
    val coverImageId: String? = null,
) {
    /** The game's public IGDB page. */
    val url: String get() = "$IGDB_GAME_PAGE_BASE/$slug"

    /** The cover art at [IGDB_COVER_BIG_2X] (528×748), or null if the game has none. */
    val coverUrl: String? get() = coverImageId?.let(::igdbImageUrl)
}

/** IGDB's `cover_big_2x` image size (528×748), the default for [igdbImageUrl]. */
const val IGDB_COVER_BIG_2X: String = "t_cover_big_2x"

/** The CDN URL of IGDB image [imageId] at [size], an IGDB size name such as [IGDB_COVER_BIG_2X]. */
fun igdbImageUrl(imageId: String, size: String = IGDB_COVER_BIG_2X): String = "$IGDB_IMAGE_BASE/$size/$imageId.jpg"

private const val IGDB_GAME_PAGE_BASE = "https://www.igdb.com/games"
private const val IGDB_IMAGE_BASE = "https://images.igdb.com/igdb/image/upload"
