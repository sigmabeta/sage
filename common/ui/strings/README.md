# `:common:ui:strings`

> Platform-agnostic string lookup — the `StringProvider`/`SageStringId` indirection, a map-backed provider with a multiplatform placeholder formatter, and a placeholder-text generator.

The contract for resolving localized strings from common code without touching
platform resource APIs: an opaque `SageStringId` key type and a `StringProvider`
that turns a key (with optional arguments) into a `String`. The resource-backed
implementation lives elsewhere and is wired via DI; `MapStringProvider` covers an app
that preloads its text into a map. Also
ships `StringGenerator`, a deterministic lorem/name/title generator for
fakes, previews, and screenshot data.

## Contents

| File | What it is |
| --- | --- |
| `SageStringId.kt` | Marker `interface SageStringId` — the opaque key each platform's string enum implements. |
| `StringProvider.kt` | `interface StringProvider`: `getString` plus `getStringOneArg` / `getStringOneInt` / `getStringTwoArgs` formatting variants. |
| `PlaceholderFormatter.kt` | `formatPlaceholders(template, args)`: `%s` / `%d` and positional `%1$s` / `%2$d`, multiplatform. |
| `MapStringProvider.kt` | `StringProvider` over a `Map<SageStringId, String>`; an id with no entry goes to an `onMissing` function (default: fail naming the id). |
| `SageComponentStrings.kt` | `SageComponentStrings.english`: default English text for every `SageComponentStringId`, exhaustive by a `when`. |
| `PreviewStringProvider.kt` | `previewStringProvider(probePath, ids, classLoader, lookup)` and `hasClasspathResource`: previews read the app's strings through `lookup` if the probe resource is on the classpath, else show each id's name. `jvmSharedMain` only. |
| `StringGenerator.kt` | Seeded-`Random` generator of fake names, titles, and lorem text (`generateName`/`generateTitle`/`generateLorem`). Uses `java.util.*`, so it lives in `jvmSharedMain` (`src/main/java`). |

## Why depend on this module

Depend on `:common:ui:strings` when common/feature code needs to display
user-facing text but must stay multiplatform — reference `StringProvider` and
`SageStringId` instead of platform resources, and let the app inject the real
provider. Pull it in for `StringGenerator` when building fakes or screenshot
fixtures that need plausible placeholder text.

## Formatting rules

- `%s` and `%d` are interchangeable (every argument is text); `%n$s` / `%n$d` take argument *n*.
- A plain specifier takes the next argument, counting from the first, whatever positional ones appear.
- A specifier with no argument, another conversion (`%f`), a lone or trailing `%` and `%%` stay as written.
- Arguments are inserted verbatim; a `%` or `$` inside one is not read as a specifier.

## Using it

```kotlin
val strings = MapStringProvider(SageComponentStrings.english + myAppStrings)
```


```kotlin
class Greeter(private val strings: StringProvider) {
    fun greeting(name: String): String =
        strings.getStringOneArg(MyStrings.GREETING, name)
}

// Fake/preview data:
val fakeTitle = StringGenerator(Random(42)).generateTitle()
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain` (interfaces, `MapStringProvider`, formatter, defaults) + `src/main/java` (`jvmSharedMain`, `StringGenerator`, preview provider)
- **SAGE/module dependencies:** `:common:connectivity`
