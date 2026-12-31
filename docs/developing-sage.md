# Developing SAGE

## Requirements

| Tool | Version |
|------|---------|
| JDK | 25 or newer |
| Gradle | 9.9.4 |
| Android Gradle Plugin | 9.5.3 |
| Kotlin | 2.5.0 |
| compileSdk | 37.1 |
| minSdk | 26 |

## Standalone Build

```bash
./gradlew help
```

## Coding Standards

App-architecture rules for code built on SAGE — KMP-first app modules, repository-backed list and
grid screens, the `api`/`fake`/`real`/`di` module split, and the sample as the reference — are in
[`CODING_STANDARDS.md`](../CODING_STANDARDS.md).

**Presenting screenshots to the user for review:** agents use `scripts/paparazzi-diff.sh`, following
[Presenting screenshots for review](ui-guidelines.md#presenting-screenshots-for-review).

**The gate for SAGE itself:** `scripts/verify.sh` runs everything CI's `verify` jobs run — the
configuration check, ktlint and detekt, every module's JVM, Android host and plain JVM unit tests (it
fails if a module with test sources ran none) with the screenshot modules' goldens compared (they are in
Git LFS, so run `git lfs pull` once in a new clone), the compile of every Android library and its device
tests, the build-logic checks and the shell tests — and ends with `OVERALL: PASS` or `OVERALL: FAIL`.
Run it before a change is called done. In SAGE's own build detekt and ktlint analyse every Kotlin source set under `src`
(commonMain, jvmSharedMain, jsMain, every test set), not only `src/main`; an app that includes SAGE keeps
the narrower default. Existing detekt findings are listed in each module's `detekt-baseline.xml`. Modules are picked up by Gradle task name, so a new module needs no edit to the script.
JavaScript is not in the gate: CI's `js` job compiles and tests it, and the same command runs locally
with system Node 22+ and Yarn 1.x: `./gradlew -Psage.js=true jsTest compileKotlinJs`. Run it (or its
per-module tasks) when a change touches a module with a JS target. The test-executable links run at
most two at a time; `-Psage.js.testLinkParallelism=N` changes that (see
[convention-plugins.md](convention-plugins.md#what-sagejsapp-and-sageserverweb-configure)).

**Verifying an app the way CI does:** an app's `verify.sh` sources `scripts/verify-lib.sh` (runner,
output-folder guard, submodule warnings, artifact collection) and keeps only its task table. See
[`scripts/verify-lib.md`](../scripts/verify-lib.md); its tests run with
`/bin/bash scripts/tests/verify-lib-test.sh`.

**Parallel worktrees of an app:** `scripts/worktree-add.sh`, `worktree-rm.sh` and
`check-worktree-hygiene.sh` create, safely remove and check linked worktrees that contain the SAGE
submodule, without ever touching the main checkout's submodule configuration. Apps call them through
the shared `scripts/dev/<name>.sh` entry point, with their defaults in `.sage/scripts.conf`; see
[`scripts/README.md`](../scripts/README.md) and [`scripts/worktree-scripts.md`](../scripts/worktree-scripts.md). Tests:
`/bin/bash scripts/tests/worktree-scripts-test.sh`.
