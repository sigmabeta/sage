# `:testing:perfbench`

> The host-side `perfbench` CLI: compare two result documents, record a Baseline, name a device's
> Baseline key. Built on [`:testing:perfbench-core`](../perfbench-core/README.md).

A measurement tool run through an explicit `run` task. Nothing here ships in an app.

## Running it from an app

An app that includes SAGE as a composite build runs it from the app root:

```sh
./gradlew :sage:testing:perfbench:run --args="diff --a <baseline.json> --b <current.json> --json"
```

Inside the SAGE repo it is `./gradlew :testing:perfbench:run --args="…"`. Gradle prints its own
noise on stderr; pass `-q` and read stdout.

## Commands

### `diff --a <baseline> --b <current> [--threshold <ratio>] [--json]`

Compares every axis of two runs. Ratio = baseline ÷ current over each axis's primary cost, so above 1
means B is better. The verdict is `regressed` when the overall geometric mean is below `--threshold`
(default 0.95). `--json` emits the report (`axes`, `geometric_mean`, `threshold`, `regressed`).

It **refuses** instead of printing a ratio when the runs are not comparable: scenario sets differ,
or fixture hashes differ (including one side having none). A refusal prints one prose line and **no
JSON**, and still exits 0 (Gradle would flatten any exit code to 1), so a caller treats "no JSON" as
"not comparable".

```text
Refusing to compare: fixture hash differs (baseline has none, current abc123) — the runs were not measured over the same fixture
```

### `baseline --runs <a.json,b.json,...> --out <baseline.json>`

Merges one device's recordings (oldest first; the caller decides how many passes, default
`DEFAULT_RECORD_PASSES` = 3) into a Baseline: per scenario, the whole entry of the recording with
the median primary metric. Prints each scenario's spread. Refuses, writing nothing, if a recording
is unreadable or the recordings are not comparable with each other.

### `label --result <results.json>`

Prints the key that result's Baseline is kept under, `<model>-<abi>` with characters outside
`[A-Za-z0-9._-]` replaced by `_` (e.g. `Pixel_7-arm64-v8a`).

## Tests

`src/test`: argument parsing for `diff` and `baseline`, the unreadable-result refusal, `label`. The
comparison and merge logic is tested in `:testing:perfbench-core`. Run both with:

```sh
./gradlew :testing:perfbench-core:check :testing:perfbench:check
```

## Module facts

- **Plugin:** `sage.jvm` + `kotlin.serialization`; **Target:** JVM; **Source set:** `src/main/java`.
- **Dependencies:** `:testing:perfbench-core`; JUnit 4 in tests.
- **Catalog alias:** `libs.sage.testing.perfbench`.
