# `:common:ui:icons-real`

> Maps the platform-agnostic `Icon` sealed interface to concrete Compose `ImageVector`s.

The `:real` half of the icons abstraction: `:common:ui:icons-api` declares the
`Icon` sealed interface (a `data object` per logical icon) with no Compose dependency,
and this module supplies the actual `ImageVector` for each via the `Icon.vector()`
extension. Every icon resolves to a lazily-built vector under `SageMaterialVectors`:
copies of the Material icons this module uses (from Compose Multiplatform's
`material-icons-core`/`material-icons-extended` 1.7.3, for example `Settings` and
`Android`) and the handful of custom vectors that are not compared with the library.

The module does **not** depend on `material-icons-extended` at runtime: the vectors
it uses are copied into `icons/Ic*24dp.kt`. All eight copied vectors keep their
upstream path shape, size (24 dp), viewport dimensions (24×24, or 960×960 for the
Material Symbols vector) and `autoMirror` (false), and all are renamed from the
upstream icon name to the `Ic*` extension property. Of the seven Material icons
1.7.3 copies, five keep their upstream path data and black fill; `IcAlbum24dp`
and `IcDescription24dp` keep the path data but use SAGE's `#FF999999` fill instead
of black. The Material Symbols `cloud_download` copy keeps the black fill; its
path is translated by +960 in y into the 0..960 viewport, with relative curves
written as absolute `quadTo`s (the same shape). Each copied vector keeps its
upstream copyright and Apache License 2.0 header (Android Open Source Project for
the vectors from Compose's `material-icons` 1.7.3, Google LLC for the Material
Symbols one), and each is marked as modified for SAGE. The full licence text is in
[LICENSE-APACHE-2.0.txt](LICENSE-APACHE-2.0.txt); it covers only the vectors copied
from Material icons and Material Symbols, not the rest of SAGE. The library is a
`jvmTest`-only dependency, where a test asserts every Material-backed icon still
equals the library vector it was copied from.

## Custom vectors and their sources

The icons the library test exempts from comparison, with their sources and what
differs from the source:

| Icon | Vector file | Source | Differs from source |
|---|---|---|---|
| `Icon.Album` | `IcAlbum24dp.kt` | Material icons 1.7.3 `Filled.Album` | Name; fill (`#FF999999` vs black); unused stroke defaults |
| `Icon.CrossOut` | `IcCrossOut24dp.kt` | Original SAGE vector: a line and an offset halo | — |
| `Icon.CrossOutError` | `IcCrossOutError24dp.kt` | Original SAGE vector: a line and an offset halo | — |
| `Icon.CrossOutMenu` | `IcCrossOutMenu24dp.kt` | Original SAGE vector: a line and an offset halo | — |
| `Icon.Description` | `IcDescription24dp.kt` | Material icons 1.7.3 `Filled.Description` | Name; fill (`#FF999999` vs black); unused stroke defaults |
| `Icon.Difficulty` | `IcBarChart24dp.kt` | Material icons 1.7.3 `Filled.BarChart` | Name; unused stroke defaults |
| `Icon.FavoriteEmpty` | `IcFavoriteEmpty.kt` | Original SAGE vector: an outlined jam bottle | — |
| `Icon.FavoriteFilled` | `IcFavoriteFilled.kt` | Original SAGE vector: a filled jam bottle | — |
| `Icon.Minus` | `IcRemove24dp.kt` | Material icons 1.7.3 `Filled.Remove` | Name; unused stroke defaults |
| `Icon.OfflineFilled` | `IcCloudDone24dp.kt` | Material icons 1.7.3 `Filled.CloudDone` | Name; unused stroke defaults |
| `Icon.OfflineOutline` | `IcCloudDownloadOutline24dp.kt` | Material Symbols Outlined `cloud_download`, 24px | Name; path translated +960 in y and relative curves made absolute (same shape) |
| `Icon.SearchYoutube` | `IcPlayCircleFilled24.kt` | Material icons 1.7.3 `Filled.PlayCircleFilled` | Name; unused stroke defaults |
| `Icon.Tag` | `IcTagBlack24dp.kt` | Material icons 1.7.3 `Filled.LocalOffer` | Name; unused stroke defaults |

The seven Material icons 1.7.3 copies set their fill-only path defaults
(`stroke = null`, `strokeLineWidth = 0`, Miter join, miter limit 4) rather than
`materialPath`'s unused stroke defaults (width 1, Bevel join, limit 1); the drawn
paths are unchanged.

## Contents

- **Mapping** — `Icon.kt` defines `fun Icon.vector(): ImageVector`, an exhaustive
  `when` over every `Icon` subtype returning the matching `ImageVector`.
- **Vector namespace** — `SageMaterialVectors.kt` is an empty `object` namespace;
  each `icons/Ic*24dp.kt` file adds a lazily-built `internal` extension
  `ImageVector` (or builder function) on it, e.g. `IcAlbum24dp`, `IcBarChart24dp`,
  `IcCloudDone24dp`, `IcCrossOut*24dp`, `IcDescription24dp`, `IcFavoriteEmpty/Filled`,
  `IcPlayCircleFilled24`, `IcRemove24dp`, `IcTagBlack24dp`, the copied Material
  vectors such as `IcSettings24dp` and `IcArrowBack24dp`, plus the imported
  `IcOutlineCloudDownload24dp`.

## Adding an icon

1. Add a `data object` to the `Icon` sealed interface in `:common:ui:icons-api`.
2. Add its lazily-built `SageMaterialVectors.Ic<Name>24dp` vector under
   `src/commonMain/kotlin/net/sigmabeta/sage/ui/icons/`. For a Material icon, copy
   the exact vector from `material-icons-core`/`material-icons-extended` 1.7.3 and
   keep its copyright and Apache-2.0 header; for a Material Symbols icon, copy its
   SVG from `google/material-design-icons` and keep the Apache-2.0 notice; otherwise
   add a custom vector like the existing custom vectors and add its source to
   [Custom vectors and their sources](#custom-vectors-and-their-sources).
3. Map the new `Icon` subtype to its vector in `Icon.kt`.
4. Add it to `expectedLibraryVector()` in `IconVectorTest.kt` — returning the
   library vector if it came from Material, or `null` for a custom vector. The
   `when` is exhaustive, so a new `Icon` does not compile in the test until it is
   accounted for, and the library icons are checked for structural equality.

## Why depend on this module

Depend on `:common:ui:icons-api` for the `Icon` type (it stays Compose-free, so UI
state/model code can name an icon without importing Compose). Depend on
`:common:ui:icons-real` only where you actually render — typically the appui layer that
turns an `Icon` from a `ListModel` into a Compose `Icon(imageVector = ...)`. Keeping the
mapping here means the `:api` side, and everything that depends on it, never pulls in
vector assets or Compose icon libraries.

## Using it

```kotlin
@Composable
fun rememberIconVector(icon: Icon): ImageVector = icon.vector()

// e.g. rendering a model that carries an Icon placeholder:
Icon(imageVector = model.imagePlaceholder.vector(), contentDescription = null)
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain`
- **SAGE/module dependencies:** `:common:ui:icons-api` (`implementation`);
  `jvmTest`: `jetbrains-compose-material-icons-extended`, `kotlin-reflect`,
  `kotlin-test`
