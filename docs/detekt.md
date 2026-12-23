# Detekt rules

Every base plugin (`sage.android`, `sage.jvm`, `sage.kmp`) reads the app's `detekt-config.yml` from the root
directory. A build that sets nothing keeps exactly that: the file alone, with detekt's built-in defaults off, so
bumping SAGE changes no findings. A file that lists only a few rules therefore runs only those.

Detekt's SARIF report is off by default in every SAGE convention plugin, because it writes about 125 KiB per
module per run, mostly rule descriptions, and nothing reads it. The checkstyle (XML), HTML and Markdown reports
stay on. A module can turn SARIF back on in its own build file:

```kotlin
tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
    reports.sarif.required.set(true)
}
```

SAGE also ships a rule set (`sage-build-logic/convention/src/main/resources/net/sigmabeta/sage/detekt/sage-detekt-config.yml`,
the one that includes the `ForbiddenImport` list of platform APIs newer than minSdk 26, such as `java.util.HexFormat`).
A build opts in with one line in its root `gradle.properties`:

```properties
sage.detekt.sharedRules=true
```

Then each module's detekt runs on detekt's defaults, with SAGE's rule set over them and the app's own
`detekt-config.yml` last, so the app's file overrides both property by property and only needs the rules it
changes. Opt in together with `sage.analyseAllSources=true`, which makes detekt and ktlint read every Kotlin source
set under `src` (a multiplatform module's `commonMain` is otherwise skipped, and detekt reports `NO-SOURCE`).

- The first run reports findings. Record them rather than fixing them in the same change: `./gradlew detektBaseline
  -Psage.detekt.sharedRules=true` writes each module's `detekt-baseline.xml`, and later runs fail only on new findings.
- To switch the platform-API guard off, set it inactive in the app's file:

  ```yaml
  style:
    ForbiddenImport:
      active: false
  ```

- The app's file only needs the rules it changes, but an app that already has a full copy can keep it: its values
  still win.
- Opting in makes the plugin register a `sageDetektConfig` task in each module, which writes the shared rules to
  `build/sage/detekt-config.yml` for detekt to read.

SAGE's own build opts in; its `detekt-config.yml` holds only what it sets differently from the shared rules.

## Moving an app to detekt 2

SAGE runs detekt 2 (`dev.detekt`, version from the catalog). The conventions keep the same tasks, sources,
layered config, baseline file and properties, so an app changes only its own files. Detekt's
[2.0 migration guide](https://detekt.dev/docs/introduction/migration) has the full lists.

- **`detekt-config.yml`**: detekt 2 rejects the renamed and removed rules and keys below as invalid config, which
  stops the run; detekt 1 accepted many of them with only a deprecation warning.
  - Remove the `build` block (`maxIssues` is gone: any finding at the default `Error` severity fails the
    build), plus `output-reports` and `processors` (`DetektProgressListener` is no longer a processor).
    `config: excludes` becomes a YAML list.
  - Move standard-library rules from `style`, `performance`, `potential-bugs` and `complexity` into a new
    `standard-library:` block, for example `UnnecessaryApply`, `UseCheckOrError`, `UselessCallOnNotNull`,
    `ArrayPrimitive`, `ForEachOnRange` and `IteratorNotThrowingNoSuchElementException`.
  - Rename rules: `UnusedImports` → `UnusedImport`, `UnusedPrivateMember` → `UnusedPrivateFunction`,
    `UnnecessaryAbstractClass` → `AbstractClassCanBeConcreteClass` + `AbstractClassCanBeInterface`,
    `MayBeConst` → `MayBeConstant`, `EmptyKtFile` → `EmptyKotlinFile`, `CommentOverPrivate*` →
    `DocumentationOverPrivate*`, `FunctionMin/MaxLength` → `FunctionNameMin/MaxLength`,
    `RedundantVisibilityModifierRule` → `RedundantVisibilityModifier`, `SpacingBetweenPackageAndImports` →
    `SpacingAfterPackageAndImports`, `UntilInsteadOfRangeTo` → `RangeUntilInsteadOfRangeTo`. Delete
    `PreferToOverPairSyntax` and `UnnecessaryAnnotationUseSiteTarget`.
  - Rename keys: `threshold`-style keys become `allowed…` (`LongMethod: allowedLines`, `ComplexCondition:
    allowedConditions`, `NestedBlockDepth: allowedDepth`, …) and report only *above* the value, so use the old
    threshold minus one to keep the same findings. `ForbiddenImport: imports` becomes `forbiddenImports`
    (globs over the whole name; `forbiddenPatterns` is gone). Drop `ignoreOverridden` from the naming rules
    other than `MemberNameEqualsClassName` (detekt 1 ignored it).
  - `ForbiddenPublicDataClass`, `LibraryCodeMustSpecifyReturnType` and `LibraryEntitiesShouldNotBePublic` live
    in the separate `libraries` rule set plugin; remove them from `style` (detekt 1 ignored them there too).
  - Detekt 2 turns on some rules by default (`StringShouldBeRawString`, `UnnecessaryBracesAroundTrailingLambda`,
    `RedundantConstructorKeyword`, `ExplicitCollectionElementAccessMethod`, `UseEmptyCounterpart`, …). With
    `sage.detekt.sharedRules=true` they apply unless the shared rules or the app's file switch them off.
- **Baselines**: regenerate every `detekt-baseline.xml` with `./gradlew detektBaseline`. Detekt 2 separates an
  ID's rule, file and signature with `:` instead of `$`, so a 1.x baseline silently matches nothing and every
  old finding fails the build again.
- **Rules that now need type resolution**: the plain `detekt` task runs without a classpath, and in detekt 2
  that skips more rules than before, among them `UnusedParameter`, `UnusedPrivateProperty`,
  `UnusedPrivateFunction`, `UnusedVariable`, `SpreadOperator`, `ImplicitDefaultLocale` and
  `MemberNameEqualsClassName`. They run in the per-compilation tasks (`detektMainJvm`, `detektMain`, …).
- **A module that applies detekt itself** (rather than through a SAGE plugin): plugin id
  `io.gitlab.arturbosch.detekt` → `dev.detekt`; imports `io.gitlab.arturbosch.detekt.*` →
  `dev.detekt.gradle.*`; extension values are lazy properties (`baseline.set(file(...))`); reports `xml` →
  `checkstyle` and `md` → `markdown`; the task's `classpath` → `libraries`; `detekt-formatting` →
  `dev.detekt:detekt-rules-ktlint-wrapper` with the `formatting:` block renamed `ktlint:`. Multiplatform task
  names changed too: `detektJvmMain` → `detektMainJvm`, `detektMetadataCommonMain` → `detektCommonMainSourceSet`.
