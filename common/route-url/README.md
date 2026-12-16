# `:common:route-url`

> Compose-free route ↔ URL codec and deep-link parser, generic over the app's route type: typed
> path and query arguments, explicit URL syntax policies, capability filter and tab
> canonicalisation hooks.

Pure Kotlin Multiplatform. The app owns its route type, its URL table (`RouteRule` list), its
capability filter and its shell-target adapter. This module supplies the grammar, typed argument
codecs, URL decoding policies, encode/decode loop and deep-link scheme handling.

## Contents

| File | What it is |
| --- | --- |
| `RouteArg.kt` | `RouteArg<T>` with `encode`/`decode`; built-ins `PositiveLongArg`, `NonNegativeIntArg`, `RestrictedStringArg`, `PercentEncodedStringArg`, `RawStringArg`. |
| `PercentEncoding.kt` | `percentEncode(value)` and `percentDecode(value, plusAsSpace)`: UTF-8 percent encoding with the unreserved ASCII set, malformed escapes and invalid UTF-8 rejected on decode. |
| `RoutePattern.kt` | `routePattern { literal(…) / arg(name, arg) }`, `RoutePattern`, `RouteSegment`, `RouteQuery`, `queryArg(name, arg, required)`. |
| `RouteRule.kt` | `RouteRule<R>(pattern, query, encode, decode)` and `RouteValues` (typed decoded values by name). |
| `RouteUrlOptions.kt` | `RouteUrlOptions<R>` and the URL syntax policy enums. |
| `RouteUrlCodec.kt` | `RouteUrlCodec<R>` (`encode`, `decode`, `decodeRoute`, `needsCanonicalization`) and `DecodedRoute<R>`. |
| `DeepLinkParser.kt` | `DeepLinkParser<R>` and `DeepLinkPolicy<R>` (scheme, bare path, syntax policy, linkable predicate). |

## Using it

```kotlin
sealed interface Route {
    data object Home : Route
    data object Library : Route
    data class Playlist(val id: Long) : Route
    data class ArtistTracks(val artistId: Long, val name: String) : Route
}

val rules = listOf(
    RouteRule(
        pattern = RoutePattern.ROOT,
        encode = { route -> if (route == Route.Home) emptyMap() else null },
        decode = { Route.Home },
    ),
    RouteRule(
        pattern = routePattern { literal("library") },
        encode = { route -> if (route == Route.Library) emptyMap() else null },
        decode = { Route.Library },
    ),
    RouteRule(
        pattern = routePattern { literal("library"); literal("playlists"); arg("id", PositiveLongArg) },
        encode = { route -> if (route is Route.Playlist) mapOf("id" to route.id) else null },
        decode = { values -> Route.Playlist(values.long("id")!!) },
    ),
    RouteRule(
        pattern = routePattern { literal("artist"); arg("id", PositiveLongArg); literal("tracks") },
        query = listOf(
            queryArg("name", PercentEncodedStringArg(plusAsSpace = true), required = false),
        ),
        encode = { route ->
            if (route is Route.ArtistTracks) mapOf("id" to route.artistId, "name" to route.name) else null
        },
        decode = { values -> Route.ArtistTracks(values.long("id")!!, values.string("name").orEmpty()) },
    ),
)

val codec = RouteUrlCodec(
    rules = rules,
    options = RouteUrlOptions(
        query = QueryPolicy.Parse,
        trailingSlash = TrailingSlashPolicy.Accept,
        whitespace = WhitespacePolicy.Trim,
        routeFilter = { route -> !withheld(route) },
    ),
)

codec.encode(Route.Playlist(7))                 // "/library/playlists/7"
codec.decode("/artist/4/tracks?name=Bach")      // DecodedRoute(ArtistTracks(4, "Bach"), …)
codec.decode("/admin")                          // null

val deepLinks = DeepLinkParser(
    codec = codec,
    policy = DeepLinkPolicy(
        scheme = "myapp",
        allowBarePath = true,
        query = QueryPolicy.Ignore,
        fragment = FragmentPolicy.Ignore,
        trailingSlash = TrailingSlashPolicy.Accept,
        emptySegments = EmptySegmentPolicy.Ignore,
        whitespace = WhitespacePolicy.Trim,
        linkable = { route -> route != Route.Home },
    ),
)
deepLinks.parse("myapp://library/playlists/7")  // Route.Playlist(7)
```

Then pass `codec::encode` and `{ url -> codec.decodeRoute(url) }` to `:common:web-shell`'s
`BrowserHistoryBridge`. The bridge stays independent of this module: it accepts any lambdas, so an
app can use the codec directly or wrap it in a facade.

## Policies

Every policy is explicit on `RouteUrlOptions<R>`; defaults are strict except where noted.

| Option | Values | Default | Effect |
| --- | --- | --- | --- |
| `absoluteUrls` | `Reject`, `AcceptHttp` | `Reject` | `AcceptHttp` accepts a case-insensitive `http://` or `https://` URL and parses its path, query and fragment; any other scheme is rejected. |
| `query` | `Ignore`, `Parse`, `Reject` | `Ignore` | `Parse` decodes `?` pairs into named parameters (last duplicate wins, unknown names ignored) and fills rule query arguments; `Ignore` strips the query and leaves query arguments absent; `Reject` refuses any `?`. |
| `fragment` | `Ignore`, `Reject` | `Ignore` | `Ignore` strips `#fragment` and exposes it on `DecodedRoute`; `Reject` refuses any `#`. |
| `trailingSlash` | `Reject`, `Accept` | `Reject` | `Accept` removes trailing slashes on a non-root path before matching. The root `/` is always valid. |
| `emptySegments` | `Reject`, `Ignore` | `Reject` | `Ignore` filters empty segments (`/a//b` becomes `/a/b`). |
| `whitespace` | `Reject`, `Trim` | `Reject` | `Trim` trims leading and trailing whitespace; inner whitespace stays in the path. `Reject` refuses any whitespace. |
| `routeFilter` | `(R) -> Boolean` | `{ true }` | Gates decoding and `needsCanonicalization`; encoding is governed by rules and argument codecs. `decode(input, accept)` overrides it per call. |
| `canonicalizePath` | `(List<String>) -> List<String>` | identity | Tab canonicalisation hook: rewrites decoded segments before rule matching (for example, prepend a default tab to a tab-less `/settings` path so one `/home/settings` rule matches both). |

`DeepLinkPolicy<R>` has its own grammar for link text, defaulting to strict: `query`/`fragment`
`Reject`, `trailingSlash`/`emptySegments`/`whitespace` `Reject`, `scheme = null`,
`allowBarePath = false`, `linkable = { true }`. A scheme matches case-insensitively; any other
scheme is rejected even with `allowBarePath`. Bare paths may start with `/` or not; `/x` and `x`
both normalise to `/x`. The policy's grammar applies to the link text rather than the codec's path
options, and both `linkable` and the codec's `routeFilter` must accept the decoded route.

## Argument policies

| Argument | URL form | Decode rejects | Encode refuses |
| --- | --- | --- | --- |
| `PositiveLongArg` | decimal `Long` > 0 | signs, non-digits, overflow, zero | zero and negative |
| `NonNegativeIntArg` | decimal `Int` 0..`Int.MAX_VALUE` | signs, non-digits, overflow, negative | negative |
| `RestrictedStringArg` | exact allowed charset, no percent coding | empty, any character outside the set (including `%` unless allowed) | same |
| `PercentEncodedStringArg(plusAsSpace)` | UTF-8 percent encoding; unreserved ASCII literal, space as `%20` | malformed `%XX`, invalid UTF-8; `+` decodes to space only when `plusAsSpace` | never (any string encodes) |
| `RawStringArg` | unchanged raw segment, no percent decoding | empty segment | empty, whitespace, `/`, `?`, `#` |

All numeric arguments decode leading zeros to the canonical value and encode without them. A path
argument that encodes to an empty segment makes `encode` return null. A route with no matching rule,
or a rule whose `encode`/argument returns null, has no URL (`encode` returns null).

## Behaviour to know

- **Rule order matters.** `encode` takes the first rule that returns a URL; put the canonical rule
  before an alias. `decode` takes the first rule whose pattern and arguments match and whose decode
  lambda returns a route; if that route is denied by the filter, the result is null rather than
  falling through to another rule.
- **Query values are raw.** Rule query arguments decode still-encoded values, so choose
  `PercentEncodedStringArg(plusAsSpace = true)` for form-style query parameters. Query parameter
  names are matched literally; unknown parameters are ignored. Encoding writes declared query
  parameters in declaration order as `name=value`; an optional parameter with no value is omitted.
- **Canonicalisation is host policy.** `needsCanonicalization(input)` is `decode(input) == null` by
  default (true when the URL named no allowed route, so the host should rewrite the entry). It is
  open so an app can layer another policy.
- **No platform URL classes.** Absolute URL splitting, percent encoding and decoding are pure string
  operations, so `commonTest` runs on the JVM and under Node.
- **App concerns stay app-side.** URL tables, capability filters, tab canonicalisation, shell-target
  adapters and host query decoration (`?api=`-style parameters) are supplied by the app. The module
  does not depend on Compose or `:common:ui:tab-shell`.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android, JVM, JS (when `-Psage.js=true`)
- **Source sets:** `commonMain`, `commonTest`
- **Namespace:** `net.sigmabeta.sage.common.routeurl`
- **SAGE dependencies:** `:common:nav` (`api`, descriptor vocabulary for apps; the codec itself is
  generic over any route type)
- **Tests:** encode/decode policies, argument bounds and percent encoding, absolute URLs,
  query/fragment/trailing-slash/empty-segment/whitespace policies, filter and tab-canonicalisation
  hooks, deep-link scheme/bare-path/linkable policies.
