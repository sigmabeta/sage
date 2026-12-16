package net.sigmabeta.sage.igdb

import io.ktor.client.HttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import net.sigmabeta.sage.connectivity.HttpException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * Looks up games on IGDB by name, id or slug.
 *
 * Authenticates with Twitch's client-credentials grant and caches the token until a minute before it
 * expires. Searches the `games` endpoint with progressively simplified spellings of the name, keeps
 * only results whose name matches well enough, and ranks them (see [searchGames]). Platforms are
 * IGDB platform ids: the app maps its own platform model onto them.
 *
 * Safe to share across coroutines: every IGDB round trip runs behind one [Mutex], which also spaces
 * requests to IGDB's rate limit. A failed round trip is retried up to three times in all: an I/O
 * failure (a Ktor timeout included), a 401 (after dropping the cached token), a 408, a 429 or a 5xx.
 * Retries wait two seconds, or the response's `Retry-After` when that is longer (up to a minute).
 * Any other non-2xx status throws [HttpException] at once, as does the last failure once the attempts
 * run out. A response that isn't the JSON IGDB documents throws a serialization exception.
 *
 * The app owns [httpClient], including its engine and timeouts, and closes it. [clock] times token
 * expiry and the request spacing; [sleep] does the waiting. Both are injectable for tests.
 */
class IgdbClient(
    private val credentials: IgdbCredentials,
    httpClient: HttpClient,
    private val clock: Clock = Clock.System,
    private val sleep: suspend (Duration) -> Unit = { delay(it) },
) {
    private val transport = IgdbTransport(httpClient)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    // Guarded by mutex.
    private var cachedToken: String? = null
    private var tokenExpiry = Instant.DISTANT_PAST
    private var lastRequestAt = Instant.DISTANT_PAST

    /**
     * The IGDB game best matching [name], preferring games on any of [platformIds]; null if nothing
     * matched under any fallback spelling. The first result of [searchGames].
     */
    suspend fun findGame(name: String, platformIds: Set<Int> = emptySet()): IgdbGame? =
        searchGames(name, platformIds).firstOrNull()

    /**
     * Searches IGDB for [name], best match first; results whose name doesn't match well enough are
     * dropped. Tries each fallback spelling in turn (as given, without parentheticals, the part before
     * " & ", then letters, digits and spaces only), pooling what they find, until one finds a good
     * match: an exact or equivalent name that isn't DLC-like and is on one of [platformIds] (when
     * given). A spelling that finds none is searched again without DLC-like entries and restricted to
     * [platformIds], since the right release can sit below IGDB's first page, behind ports, mods and
     * updates of the same name.
     *
     * Ranking: not a DLC, mod, episode, season, fork, pack or update; then released (IGDB lists
     * announced games without a date); then not an edition of another game; then on any of
     * [platformIds]; then the closest name, a primary name ahead of an alternative one; then the most
     * IGDB ratings (the well-known release); then a main game over a port, remake or remaster; then
     * the earliest release. Ties keep IGDB's order.
     *
     * Platforms outrank the name so "Batman" on the NES finds "Batman: The Video Game" over a
     * same-named computer game; the name match already rejects sequels and unrelated names, so a
     * platform can't pull in the wrong title. It is whether a game is on a wanted platform that
     * counts, not on how many: IGDB lists some releases on two ids of one platform family.
     */
    suspend fun searchGames(name: String, platformIds: Set<Int> = emptySet()): List<IgdbGame> {
        val pool = LinkedHashMap<Long, Scored>()
        for (candidate in nameCandidates(name)) {
            addToPool(pool, candidate, queryWithRetry(searchBody(candidate)))
            if (pool.values.none { it.isGoodMatch(platformIds) }) {
                addToPool(pool, candidate, queryWithRetry(searchBody(candidate, platformIds, filtered = true)))
            }
            if (pool.values.any { it.isGoodMatch(platformIds) }) break
        }
        return rank(pool.values.filter { it.tier != NameTier.NONE }, platformIds).map { it.game.toModel() }
    }

    /** The game with IGDB id (numeric) or slug [idOrSlug], or null if there is none. */
    suspend fun fetchGame(idOrSlug: String): IgdbGame? {
        val clause = idOrSlug.toLongOrNull()?.let { "id = $it" } ?: "slug = \"${escape(idOrSlug)}\""
        return queryWithRetry("fields $FIELDS; where $clause;").firstOrNull()?.toModel()
    }

    /** A search for [name]; [filtered] leaves out DLC-like entries and games on none of [platformIds]. */
    private fun searchBody(name: String, platformIds: Set<Int> = emptySet(), filtered: Boolean = false): String {
        val conditions = buildList {
            if (filtered) add("game_type = (${WANTED_GAME_TYPES.joinToString(",")})")
            if (filtered && platformIds.isNotEmpty()) add("platforms = (${platformIds.sorted().joinToString(",")})")
        }
        val filter = if (conditions.isEmpty()) "" else " where ${conditions.joinToString(" & ")};"
        return "fields $FIELDS; search \"${escape(name)}\";$filter limit $SEARCH_LIMIT;"
    }

    /**
     * Adds [results] to [pool], keeping each game's best name tier across the spellings searched and
     * the game's own names, alternative ones included (a game can be known by another title in another
     * region).
     */
    private fun addToPool(pool: MutableMap<Long, Scored>, searched: String, results: List<GameDto>) {
        for (game in results) {
            val primaryTier = nameTier(searched, game.name)
            val alternativeTier = game.alternativeNames.mapNotNull { it.name }
                .minOfOrNull { nameTier(searched, it) } ?: NameTier.NONE
            val viaAlternativeName = alternativeTier < primaryTier
            val scored = Scored(game, minOf(primaryTier, alternativeTier), viaAlternativeName)
            val existing = pool[game.id]
            if (existing == null || compareByMatch.compare(scored, existing) < 0) pool[game.id] = scored
        }
    }

    private fun rank(results: List<Scored>, platformIds: Set<Int>): List<Scored> =
        results.sortedWith(
            compareBy<Scored> { it.isJunk }
                .thenBy { it.game.firstReleaseDate == null }
                .thenBy { it.game.versionParent != null }
                .thenByDescending { it.isOnAny(platformIds) }
                .then(compareByMatch)
                .thenByDescending { it.game.totalRatingCount ?: 0 }
                .thenByDescending { it.game.gameType == MAIN_GAME }
                .thenBy { it.game.firstReleaseDate ?: Long.MAX_VALUE },
        )

    /**
     * [tier] is the best across the game's names; [viaAlternativeName] says it came from an
     * alternative name, which IGDB sometimes attaches to the wrong game.
     */
    private class Scored(val game: GameDto, val tier: NameTier, val viaAlternativeName: Boolean) {
        val isJunk: Boolean get() = game.gameType in JUNK_GAME_TYPES

        fun isOnAny(platformIds: Set<Int>): Boolean = game.platforms.any { it.id in platformIds }

        /** An exact or equivalent name, not DLC-like, and on one of [platformIds] when there are any. */
        fun isGoodMatch(platformIds: Set<Int>): Boolean =
            tier <= NameTier.EQUIVALENT && !isJunk && (platformIds.isEmpty() || isOnAny(platformIds))
    }

    private suspend fun queryWithRetry(body: String): List<GameDto> = mutex.withLock {
        var lastError: Exception? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            if (attempt > 0) sleep(retryWait(lastError))
            rateLimit()
            try {
                return@withLock query(body)
            } catch (error: HttpException) {
                if (error.code == UNAUTHORIZED) cachedToken = null
                if (error.code !in RETRYABLE_STATUSES && error.code < FIRST_SERVER_ERROR) throw error
                lastError = error
            } catch (error: IOException) {
                lastError = error
            }
        }
        throw lastError ?: IOException("IGDB query failed")
    }

    private suspend fun query(body: String): List<GameDto> {
        val headers = mapOf(
            "Client-ID" to credentials.clientId,
            "Authorization" to "Bearer ${ensureToken()}",
        )
        return json.decodeFromString(transport.postQuery("$IGDB_API_BASE/games", headers, body))
    }

    private fun escape(text: String): String = text.replace("\\", "\\\\").replace("\"", "\\\"")

    private suspend fun ensureToken(): String {
        val current = cachedToken
        if (current != null && clock.now() < tokenExpiry) return current
        val token = json.decodeFromString<TwitchToken>(
            transport.postForm(
                TWITCH_TOKEN_URL,
                mapOf(
                    "client_id" to credentials.clientId,
                    "client_secret" to credentials.clientSecret,
                    "grant_type" to "client_credentials",
                ),
            ),
        )
        cachedToken = token.accessToken
        tokenExpiry = clock.now() + token.expiresIn.seconds - TOKEN_EXPIRY_MARGIN
        return token.accessToken
    }

    /** Spaces successive requests at least [RATE_LIMIT_SPACING] apart, IGDB's rate limit. */
    private suspend fun rateLimit() {
        val wait = RATE_LIMIT_SPACING - (clock.now() - lastRequestAt)
        if (wait.isPositive()) sleep(wait)
        lastRequestAt = clock.now()
    }

    private fun retryWait(error: Exception?): Duration {
        val retryAfter = (error as? HttpException)?.retryAfterMs?.milliseconds ?: Duration.ZERO
        return retryAfter.coerceIn(RETRY_WAIT, MAX_RETRY_WAIT)
    }

    /**
     * Progressively simplified search names: as given, then without parentheticals, then the part
     * before " & " (so "Pokémon X & Y" finds "Pokémon X"), then letters, digits and spaces only.
     */
    private fun nameCandidates(name: String): List<String> = buildList {
        add(name)
        val withoutParens = name.replace(PARENS_REGEX, "").trim()
        if (withoutParens.isNotEmpty() && withoutParens != name) add(withoutParens)
        val firstOfPair = withoutParens.substringBefore(" & ").trim()
        if (firstOfPair.isNotEmpty() && firstOfPair != withoutParens) add(firstOfPair)
        val sanitized = name.replace(NON_ALNUM_REGEX, " ").split(WHITESPACE_REGEX)
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (sanitized.isNotEmpty() && sanitized != name) add(sanitized)
    }.distinct()

    private companion object {
        const val TWITCH_TOKEN_URL = "https://id.twitch.tv/oauth2/token"
        const val IGDB_API_BASE = "https://api.igdb.com/v4"
        const val FIELDS = "id,name,slug,first_release_date,platforms.abbreviation,platforms.name," +
            "game_type,version_parent,total_rating_count,cover.image_id,alternative_names.name"

        /** Best name match first: the better tier, then a primary name over an alternative one. */
        val compareByMatch: Comparator<Scored> = compareBy<Scored> { it.tier }.thenBy { it.viaAlternativeName }

        // IGDB game_type ids (see its /game_types endpoint). Bundles aren't junk: some games are
        // compilations, and "Double Pack"-style bundles already fail the name match.
        const val MAIN_GAME = 0
        val JUNK_GAME_TYPES = setOf(
            1, // DLC
            5, // Mod
            6, // Episode
            7, // Season
            12, // Fork
            13, // Pack / Addon
            14, // Update
        )
        const val LAST_GAME_TYPE = 14
        val WANTED_GAME_TYPES = (0..LAST_GAME_TYPE).filterNot { it in JUNK_GAME_TYPES }

        // Wider than one match needs: without a platform filter, platform-correct games must survive
        // in the relevance-ranked page before rank() can sort them to the top.
        const val SEARCH_LIMIT = 20
        const val MAX_ATTEMPTS = 3

        const val UNAUTHORIZED = 401

        // 401 (after dropping the token), 408 Request Timeout and 429 Too Many Requests; every 5xx too.
        val RETRYABLE_STATUSES = setOf(UNAUTHORIZED, 408, 429)
        const val FIRST_SERVER_ERROR = 500

        // IGDB allows 4 requests a second.
        val RATE_LIMIT_SPACING = 300.milliseconds
        val RETRY_WAIT = 2.seconds
        val MAX_RETRY_WAIT = 60.seconds
        val TOKEN_EXPIRY_MARGIN = 60.seconds
        val PARENS_REGEX = Regex("""\s*\([^)]*\)""")
        val NON_ALNUM_REGEX = Regex("[^a-zA-Z0-9 ]")
        val WHITESPACE_REGEX = Regex("\\s+")
    }
}
