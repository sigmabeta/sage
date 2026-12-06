# Shared CI

Two pieces an app's workflows can call instead of repeating the same steps:

| Piece | Path | What it does |
| --- | --- | --- |
| Setup action | `.github/actions/setup` | Checkout (optional), Java, the Android SDK packages, the build cache, Gradle. |
| Static-analysis workflow | `.github/workflows/static-analysis.yml` | The setup above, then a caller-chosen Gradle command, optional scripts around it, and a report upload. |

SAGE's own `ci.yml` uses the setup action by local path, so every CI run here exercises it.
`scripts/tests/ci-actions-test.sh` checks the structure of all three files (it runs in `scripts/verify.sh`).

## Who checks out

The setup action does, by default. A remote reference (`uses: <owner>/sage/.github/actions/setup@v4`)
is downloaded by the runner before any step of the job runs, so it does not need the caller's
checkout, and so does not need the caller's SAGE submodule, which is not there until checkout has
initialised it. The action therefore owns checkout, with `submodules`, `fetch-depth`, `lfs` and
`ref` as inputs.

A local reference (`uses: ./.github/actions/setup`, as SAGE's `ci.yml` does) is read out of the
workspace, so the caller must check out first and pass `checkout: 'false'`.

The workflow cannot call the action by either route: a local path would resolve in the caller's
workspace, and a remote path would have to name the tag the workflow itself is loaded from, which a
workflow cannot know. It repeats the same steps; the test fails if the two drift apart.

## Calling them

An app passes only what is its own: the build-cache URL and secrets. Everything else is a default
(see [Defaults](#defaults)).

Setup action, from an app:

```yaml
jobs:
  build:
    runs-on: ubuntu-latest
    permissions:
      contents: read
    steps:
      - uses: <owner>/sage/.github/actions/setup@v4
        with:
          cache-url: ${{ vars.GRADLE_CACHE_URL }}
          cache-user: ${{ secrets.GRADLE_CACHE_USER }}
          cache-password: ${{ secrets.GRADLE_CACHE_PASSWORD }}
      - run: ./gradlew test
```

Static-analysis workflow, from an app:

```yaml
jobs:
  static-analysis:
    permissions:
      contents: read
    uses: <owner>/sage/.github/workflows/static-analysis.yml@v4
    with:
      cache-url: ${{ vars.GRADLE_CACHE_URL }}
    secrets:
      cache-user: ${{ secrets.GRADLE_CACHE_USER }}
      cache-password: ${{ secrets.GRADLE_CACHE_PASSWORD }}
```

Neither the action nor the called workflow can read the caller's `vars`, so the URL is passed in.
Concurrency groups stay in the app's own workflow; the shared workflow sets none. The calling job
must set `permissions` itself, since a job that omits it gets the repository's default token
permissions. Secrets are listed one by one. Do not use `secrets: inherit`: it hands the called
workflow every secret the caller has.

### Inputs

Both take the same settings. The setup action's names are the workflow's with the same defaults.

| Input | Default | For |
| --- | --- | --- |
| `submodules` | `recursive` | `false`, `true` or `recursive`. A no-op in a repository without submodules. |
| `fetch-depth` | `0` | Full history and tags (version codes and names from `git describe`). |
| `lfs` | `true` | Fetches Git LFS objects. |
| `java-version`, `java-distribution` | `21`, `temurin` | |
| `android-packages` | `sage` | `sage` reads SAGE's SDK spec (below). Otherwise a space-separated package list, installed as given with no native packages. `''` skips the SDK steps. The installer's own default asks for a package Google removed, so the action always passes a list. |
| `android-native` | `auto` | With `android-packages: sage`, whether the spec's native packages (NDK, CMake) are installed: `auto` when the repository tracks a `CMakeLists.txt` outside `sage/`, `true` always, `false` never (the spec's `packages` still are). Any other value fails. Jobs that never build native code (lint, static analysis) can set `android-native: 'false'`. |
| `cache-url` | empty | `https://` URL of the remote build cache, exported as `GRADLE_CACHE_URL` and masked. Pass `${{ vars.GRADLE_CACHE_URL }}`. Empty leaves it unset. |
| `cache-user`, `cache-password` | empty | Remote build-cache credentials. Empty (a fork's pull request) leaves the cache read-only. |
| `cache-user-var`, `cache-password-var` | `GRADLE_CACHE_USER`, `GRADLE_CACHE_PASSWORD` | The environment variables the app's build reads them from. |
| `env` | empty | Extra environment, one `NAME=value` per line. Not for secrets. |
| `maven-mirror` | `https://maven-central.storage-download.googleapis.com/maven2/` | A Maven Central mirror that every Gradle build in the job (root, included, plugin-management and buildscript classpaths) tries before Maven Central, which stays the fallback; it is also tried before the Gradle Plugin Portal, including the implicit one a build without plugin repositories uses, since the portal redirects Maven-Central-hosted artifacts to Maven Central. Hosted-runner IPs are rate-limited by Maven Central (`429 Too Many Requests`). `''` turns it off. Needs `https://`. The workflow carries an inlined copy of the action's init script (`maven-central-mirror.init.gradle`), since it cannot read the action's directory; `ci-actions-test.sh` fails if the copies differ. |
| `checkout`, `ref`, `gradle` | `true`, empty, `true` | Setup action only: skip checkout, check out another ref, skip the Gradle step. |
| `tasks`, `gradle-args` | `ktlintCheck detekt`, `--continue --build-cache --no-daemon --max-workers=2` | Workflow only. Split on spaces and run as `./gradlew $tasks $gradle-args`. |
| `pre-script`, `post-script` | empty | Workflow only. Bash run before and after Gradle, for an app's own checks. They are code from the caller's own file. |
| `report-name`, `report-path`, `if-no-files-found` | `static-analysis-reports`, `**/build/reports/**`, `warn` | Workflow only. Uploaded on success and failure. |

In the workflow, `cache-user` and `cache-password` are secrets (optional), not inputs.

### The SDK spec

With `android-packages: sage`, the packages come from SAGE's `gradle/android-sdk.properties`, read
as `sage/gradle/android-sdk.properties` in an app (so SAGE must be checked out, which the
`submodules` default does) and `gradle/android-sdk.properties` in SAGE itself. A missing file fails
the step. It is `key=value` lines with `#` comments; values are space-separated sdkmanager ids:

```properties
packages=platform-tools platforms;android-37.0 build-tools;37.0.0
native-packages=ndk;29.0.14206865 cmake;3.22.1
```

`packages` is always installed. `native-packages` follows `android-native`: by default (`auto`) it
is installed only when the repository tracks a `CMakeLists.txt` outside `sage/`
(`git ls-files -- '*CMakeLists.txt' ':!sage'`). It is cached
with `actions/cache` under `<SDK root>/<id with ; as />`, keyed on the runner OS and the exact ids,
so a version bump in the spec misses the cache. The SDK root is `ANDROID_SDK_ROOT`, else
`ANDROID_HOME`. Other keys are ignored. The file is read line by line, never sourced, and every id
must match `[A-Za-z0-9._-]` components separated by `;`, none of them only dots; anything else fails
the step. An explicit `android-packages` list is validated the same way.

The logic is `.github/actions/setup/android-sdk.sh`. The workflow carries an inlined copy;
`ci-actions-test.sh` fails if the copies differ, and runs the script against throwaway repositories.

Every `run:` here takes its inputs through `env:` and reads shell variables. No `${{ }}` expression
is written into a script, so an input cannot become shell. Cache values (URL included) are masked in logs and
written to the environment with a fresh delimiter, so a value with a newline cannot add variables.

## Defaults

Apps no longer differ in their setup. The defaults are what every SAGE app needs:

| Default | Why |
| --- | --- |
| Full history (`fetch-depth: '0'`) | Version codes and names come from tags. |
| LFS (`lfs: 'true'`) | Paparazzi goldens are in Git LFS. |
| Submodules (`submodules: recursive`) | SAGE is vendored as a submodule. |
| SDK (`android-packages: sage`) | From SAGE's spec; native packages only when the app has CMake sources. |
| Build cache | URL, user and password from the caller's variables and secrets (`cache-url`, `cache-user`, `cache-password`). |

Each is still an input, so a job can override it (a release job checking out another `ref`, say).

What stays per app:

- The Gradle command: the steps after the setup action, or the workflow's `tasks` and `gradle-args`.
- The secrets and the cache URL, passed in as above.
- Concurrency and permissions. These belong to the calling workflow, because GitHub does not let a
  called workflow or an action set them for it. (The static-analysis workflow declares read-only
  permissions for its own job, which can only narrow what the caller grants.)

## Tags

A tag `vN` names a state of the action and the workflow. Apps pin it, so a change to either
reaches an app only when the app takes the bump.

- **Needs a new tag:** any change to `.github/actions/setup/`, to `.github/workflows/static-analysis.yml`,
  or to a third-party action version pinned inside them. Publish after merge, from the merged commit.
- **Does not:** `ci.yml`, tests, and docs.
- **Compatible change** (a new input with a default that keeps today's behaviour): the next
  number, same `vN` scheme. Apps move when they want the input.
- **Breaking change** (a removed or renamed input, a changed default): the next number, and the
  commit message says what an app must change.
- Never move or delete a published tag.
- The tag is a bare `vN`, not `ci-vN`, because Dependabot decides whether a tag is a version with
  `GitCommitChecker::VERSION_REGEX` (dependabot-core, `common/lib/dependabot/git_commit_checker.rb`), which
  accepts `v<digits>` only when the `v` is at the very start, and its github_actions
  `Version.remove_leading_v` (`github_actions/lib/dependabot/github_actions/version.rb`) strips only a leading
  `v` or a `<path>/v` prefix. `ci-v1` matches neither, so Dependabot would never propose `ci-v2`.
- `ci-v1` stays published, at the same commit as `v1`, for references made before the switch.

**v4** (not yet tagged) is a breaking change: the defaults above changed (`submodules`,
`fetch-depth`, `lfs`, `android-packages`) and `cache-url` is new. Moving to v4, an app:

- removes the inputs that now repeat the defaults: `submodules: recursive`, `fetch-depth: '0'`,
  `lfs: 'true'`, and an `android-packages` list that matches SAGE's spec;
- removes its own NDK and CMake cache and install steps, which the action now runs when the app
  has CMake sources;
- passes `cache-url: ${{ vars.GRADLE_CACHE_URL }}` (and keeps passing `cache-user` and
  `cache-password`), with the URL defined as a repository variable;
- passes `lfs: 'false'` or `android-packages: ''` only on a job that must not fetch LFS objects or
  install the SDK.

Dependabot keeps the reference up to date. An app that calls either piece remotely needs this
(`directory: "/"` is the documented value for workflow files):

```yaml
version: 2
updates:
  - package-ecosystem: "github-actions"
    directory: "/"
    schedule:
      interval: "weekly"
```

Dependabot's documentation for this ecosystem says: "Dependabot only supports updates to GitHub
Actions using the GitHub repository syntax, such as `actions/checkout@v6` or
`actions/checkout@<commit>`. Dependabot will ignore actions or reusable workflows referenced
locally (for example, `./.github/actions/foo.yml`)." (Supported ecosystems and repositories,
"GitHub Actions".) It also says that references to reusable workflows are kept up to date.

**Still unconfirmed:** whether Dependabot bumps a reference with a path
(`owner/sage/.github/actions/setup@v1`). The first `v2` will show it. If it doesn't, pin by commit with a
trailing `# vN` comment (the documentation says Dependabot updates that comment).

## Reading SAGE's actions from an app

SAGE is a public repository. The documentation for reusable workflows says a workflow in a public
repository can be used by another workflow if "the called workflow is stored in a public repository,
and your organization allows you to use public reusable workflows", and the table of access has a
`public` caller reaching `public` workflow repositories (and a `private` one reaching both). That page is about reusable workflows; the setup action is
an ordinary action in a public repository, which the documentation was not checked for separately.
Two settings can still block either: the app repository's *Actions permissions* must allow
actions and reusable workflows from outside the owner (or list this one), and an organisation can
restrict public ones. Confirm both on each app repository before its first call.
