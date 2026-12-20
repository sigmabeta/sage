# `:common:ui:string-resources`

> Load a string table from Compose Multiplatform resources, at startup or during composition.

This module bridges SAGE's string vocabulary (`:common:ui:strings`) and Compose Multiplatform's
`Res.allStringResources`. It provides a suspend table loader for startup and a composable provider
builder for screens, previews and apps that read strings in composition. The pure loader lives in
`:common:ui:strings`; this module adds only the Compose-resources half, so non-UI consumers of the
string vocabulary stay Compose-free.

## Contents

| File | What it is |
| --- | --- |
| `StringResources.kt` | `loadStringTable(ids, resources)` — suspend loader over a Compose string-resource map; `rememberStringProvider(ids, resources, onMissing)` and `rememberStringProvider(ids, onMissing, lookup)` — composable `StringProvider` builders. |
| `StringResourcesTest.kt` | Pins the key convention error and the composable provider's mapping, fallback and default failure. |

## Key convention

Each `SageStringId` maps to the resource whose name is its lowercased enum name
(`SageStringId.stringResourceKey()` in `:common:ui:strings`), matching `<string name="...">` keys
in `strings.xml`. An id that is not an enum has no default key and fails naming the id.

A key absent from the resource map fails explicitly, naming both the id and the looked up key. An
id outside the `ids` passed to a provider goes to `onMissing`; by default that fails naming the id
(see `MapStringProvider`). Callers that intentionally let some ids render as placeholders pass a
fallback instead.

## Using it

Load once at startup and hand the table to `MapStringProvider` so non-composable code can resolve
strings synchronously:

```kotlin
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStringId
import net.sigmabeta.sage.ui.SageSettingsStringId
import net.sigmabeta.sage.ui.strings.loadStringTable
import myapp.strings.generated.resources.Res

val table = loadStringTable(
    MyStringId.entries + SageComponentStringId.entries + SageSettingsStringId.entries,
    Res.allStringResources,
)
val stringProvider = MapStringProvider(table)
```

In composition, read through `stringResource` and remember the provider:

```kotlin
import net.sigmabeta.sage.ui.strings.rememberStringProvider
import myapp.strings.generated.resources.Res

val stringProvider = rememberStringProvider(
    ids = MyStringId.entries + SageComponentStringId.entries + SageSettingsStringId.entries,
    resources = Res.allStringResources,
)
```

For an app that maps ids to resources itself, or keeps an intentional fallback for ids it does not
map yet, pass a composable lookup:

```kotlin
val stringProvider = rememberStringProvider(
    ids = MyStringId.entries,
    onMissing = { id -> id.toString() },
) { id ->
    stringResource(id.resource())
}
```

Then install the provider with `ProvideSageRenderers` (in `:common:ui:composables`), which also
publishes `LocalSageStringProvider` for the `SageStringId.text*` helpers.

## Module facts

- **Plugins:** `sage.kmp`, `sage.kmp.js`, `sage.compose.kmp`, `sage.compose.uitest`
- **Targets:** Android, JVM, JS (Node) when built with `-Psage.js`
- **Source sets:** `commonMain`, `jvmTest`
- **Coordinate:** `net.sigmabeta.sage:string-resources`
- **Dependencies:** `api(projects.common.ui.strings)` (`SageStringId` and the pure loader are in
  public signatures), `api(libs.jetbrains.compose.resources)` (`StringResource` is in public
  signatures; `getString`/`stringResource` load it)
- **Tests:** `./gradlew :common:ui:string-resources:jvmTest` covers the missing-resource failure and
  the composable provider mapping, fallback and default failure.
