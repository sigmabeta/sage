# `:common:igdb`

> Look games up on IGDB by name, id or slug, and keep the IGDB credentials in a small INI file.

`IgdbClient` turns a game name (plus the IGDB platform ids the app expects it on) into the best-matching
IGDB games. It authenticates with Twitch's client-credentials grant, searches with progressively simpler
spellings of the name, drops results whose name doesn't really match, and ranks the rest. The app
supplies the Ktor `HttpClient`, so it picks the engine and timeouts, and maps its own platform model onto
IGDB platform ids. The credentials live in an `[igdb]` INI file; this module parses it, writes a blank
template for the user to fill in, and masks the secret whenever the credentials are printed.

## Contents

| File | What it is |
| --- | --- |
| `IgdbClient.kt` | `class IgdbClient(credentials, httpClient, clock = Clock.System, sleep = { delay(it) })` with `suspend findGame(name, platformIds = emptySet()): IgdbGame?`, `suspend searchGames(name, platformIds = emptySet()): List<IgdbGame>` (best first) and `suspend fetchGame(idOrSlug): IgdbGame?`. Safe to share across coroutines. Details below. |
| `IgdbGame.kt` | `data class IgdbGame(id, name, slug, platformIds, platformNames, releaseYear, coverImageId)` with `url` (the IGDB page) and `coverUrl` (528×748 JPEG, or null). `igdbImageUrl(imageId, size = IGDB_COVER_BIG_2X)` builds any IGDB image URL. `platformNames` holds IGDB's abbreviation where it has one, else the full name. `releaseYear` is the UTC year of the first release. |
| `IgdbCredentials.kt` | `data class IgdbCredentials(clientId, clientSecret)` whose `toString()` shows the secret as `***`; `parseIgdbCredentials(lines): IgdbCredentials?`; `IGDB_CREDENTIALS_TEMPLATE`, the blank file. |
| `IgdbCredentialsFile.kt` | `object IgdbCredentialsFile` over an okio `FileSystem`: `load(fileSystem, file)` (null when the file is missing, not a regular file or incomplete) and `writeTemplate(fileSystem, file): Boolean` (writes the template only if nothing exists there, creating parent directories, through a temporary file and `atomicMove`). |
| `IgdbTransport.kt` | *internal*. The two HTTP calls over the app's client. A non-2xx response throws `HttpException` from `:common:connectivity` with its status and `Retry-After`, whatever the client's `expectSuccess`. |
| `IgdbDtos.kt` | *internal*. The Twitch token and IGDB `games` JSON shapes (unknown keys ignored) and their mapping to `IgdbGame`. |
| `NameTier.kt` | *internal*. How closely two names match: `EXACT` (same words, ignoring case, accents, punctuation; `&` is "and"), `EQUIVALENT` (roman numerals as digits, or the same letters split differently), `CONTAINS` (one name within the other covering at least half of it, or the other is the name plus a subtitle; never with an extra number, so "Gradius II" is not "Gradius"), `NONE`. Accent folding uses Unicode NFKD through a small `expect` seam: `java.text.Normalizer` on Android and the JVM, `String.prototype.normalize` on JS. |

## Why depend on this module

Depend on `:common:igdb` when the app needs to identify a game on IGDB, for its cover art, its IGDB link
or its release facts. Keep the platform mapping in the app: pass the IGDB platform ids for the platforms
the app thinks the game is on, and map `IgdbGame` onto the app's own types.

## Using it

```kotlin
val credentialsFile = configDir.toPath() / "igdb.cfg"
val credentials = IgdbCredentialsFile.load(FileSystem.SYSTEM, credentialsFile)
if (credentials == null) {
    IgdbCredentialsFile.writeTemplate(FileSystem.SYSTEM, credentialsFile) // the user fills it in
    return
}
val igdb = IgdbClient(credentials, HttpClient(OkHttp)) // any Ktor engine
val game = igdb.findGame("Chrono Trigger (USA)", platformIds = setOf(SNES_IGDB_ID))
val cover = game?.coverUrl
```

The file the template describes:

```
# IGDB credentials.
# Register an application at https://dev.twitch.tv to obtain these, then fill them in.
[igdb]
client_id = ...
client_secret = ...
```

`parseIgdbCredentials` reads only the `[igdb]` section (case-insensitive), trims keys and values,
ignores blank lines, `#` comments (whole-line or trailing) and other sections, lets a later value win,
and needs both keys non-blank. An app that also takes the credentials from the environment builds
`IgdbCredentials` itself and skips the file.

## How a search works

- **Spellings.** The name as given, then without parentheticals ("Chrono Trigger (USA)" → "Chrono
  Trigger"), then the part before " & " ("Pokémon X & Y" → "Pokémon X"), then letters, digits and
  spaces only. Results from every spelling tried are pooled, each game keeping its best name match
  across the spellings and its own primary and alternative names.
- **Second search.** When a spelling finds no good match (an exact or equivalent name, not DLC-like,
  on a wanted platform when any are given), it is searched again leaving out DLC-like entries and
  restricted to the wanted platforms. The search stops at the first spelling with a good match.
- **Ranking.** Not DLC, a mod, episode, season, fork, pack or update; then released; then not an
  edition of another game; then on any wanted platform (whether, not how many); then the closer name,
  a primary name ahead of an alternative one; then most IGDB ratings; then a main game over a port,
  remake or remaster; then the earliest release. Ties keep IGDB's order. Results whose name is `NONE`
  are dropped: a miss is better than a wrong game.
- **Token.** Fetched on first use and reused until a minute before it expires; a 401 drops it so the
  retry fetches a new one.
- **Rate limit.** Every round trip runs behind one `Mutex` and is spaced at least 300 ms after the
  previous one (IGDB allows four requests a second).
- **Retries.** Three attempts in all for an I/O failure (Ktor timeouts included), a 401, 408, 429 or
  any 5xx, two seconds apart or the `Retry-After` when longer, capped at a minute. Any other status
  throws `HttpException` at once, and the last failure is thrown once the attempts run out. On JS,
  Ktor reports a failed fetch as a `kotlin.Error`, which is not retried. Cancellation always
  propagates.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `kotlin.serialization`
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`; `src/main/java` (the `jvmShared` source set) and `jsMain` for the
  NFKD `actual`; `commonTest`, which uses Ktor's `MockEngine`, okio's `FakeFileSystem`, a hand-driven
  `Clock` and recorded sleeps
- **SAGE/module dependencies:** `:common:connectivity` (`api`, for `HttpException`)
- **Libraries:** `ktor-client-core` and `okio` (`api`, both in public signatures),
  `kotlinx-coroutines-core` (the `Mutex` and `delay`), `kotlinx-serialization-json` (the response
  shapes), `kotlinx-datetime` (the UTC release year)
- **Tests:** the ranking and filtering rules, fallback spellings, the second filtered search, alternative
  names, cover and image URLs, release year, escaping, `fetchGame` by id and slug; request headers,
  body and token form; token reuse and expiry, rate-limit spacing, retries (transport, 429, 5xx, 401
  with a new token), `Retry-After` and its cap, no retry on other client errors or rejected
  credentials, and concurrent lookups; name tiers; the credentials parser, masked `toString`, the
  template, and file load and template write. Run them with `./gradlew :common:igdb:check`.
