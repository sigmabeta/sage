package net.sigmabeta.sage.igdb

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** The Twitch client-credentials grant's response. */
@Serializable
internal data class TwitchToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long,
)

/** One `games` result, with the fields [IgdbClient] asks for. */
@Serializable
internal data class GameDto(
    val id: Long = 0,
    val name: String = "",
    val slug: String = "",
    @SerialName("first_release_date") val firstReleaseDate: Long? = null,
    val platforms: List<PlatformDto> = emptyList(),
    @SerialName("game_type") val gameType: Int? = null,
    @SerialName("version_parent") val versionParent: Long? = null,
    @SerialName("total_rating_count") val totalRatingCount: Int? = null,
    val cover: CoverDto? = null,
    @SerialName("alternative_names") val alternativeNames: List<AlternativeNameDto> = emptyList(),
) {
    fun toModel(): IgdbGame = IgdbGame(
        id = id.toString(),
        name = name,
        slug = slug,
        platformIds = platforms.map { it.id },
        platformNames = platforms.mapNotNull { it.abbreviation ?: it.name },
        releaseYear = firstReleaseDate?.let { Instant.fromEpochSeconds(it).toLocalDateTime(TimeZone.UTC).year },
        coverImageId = cover?.imageId,
    )
}

@Serializable
internal data class AlternativeNameDto(val name: String? = null)

@Serializable
internal data class CoverDto(
    @SerialName("image_id") val imageId: String? = null,
)

@Serializable
internal data class PlatformDto(
    val id: Int = 0,
    val abbreviation: String? = null,
    val name: String? = null,
)
