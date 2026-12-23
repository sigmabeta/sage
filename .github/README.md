# Shared CI

Pieces an app's workflows can call instead of repeating the same steps:

| Piece | Path | What it does |
| --- | --- | --- |
| Setup action | `.github/actions/setup` | Checkout (optional), Java, the Android SDK packages, the build cache, Gradle. |
| Static-analysis workflow | `.github/workflows/static-analysis.yml` | The setup above, then a caller-chosen Gradle command, optional scripts around it, and a report upload. |
| Web workflow | `.github/workflows/web.yml` | The setup above, Node and Yarn, one host build of the browser bundle and server distribution, its upload, and optionally the app's image built from that distribution and smoked. See [The web workflow](#the-web-workflow). |
| Web Dockerfile template | `.github/templates/Dockerfile.web` | The two-target Dockerfile the web workflow expects. See [The web image: build once](#the-web-image-build-once). |
| Pull-request cache cleanup | `.github/workflows/pr-cache-cleanup.yml` | Deletes a closed pull request's Actions caches, which no other ref can restore. See [Pull-request caches](#pull-request-caches). |

SAGE's own `ci.yml` uses the setup action by local path, so every CI run here exercises it.
`scripts/tests/ci-actions-test.sh` checks the structure of all of these files (it runs in `scripts/verify.sh`).

## Who checks out

The setup action does, by default. A remote reference (`uses: <owner>/sage/.github/actions/setup@v15`)
is downloaded by the runner before any step of the job runs, so it does not need the caller's
checkout, and so does not need the caller's SAGE submodule, which is not there until checkout has
initialised it. The action therefore owns checkout, with `submodules`, `fetch-depth`, `lfs` and
`ref` as inputs.

A local reference (`uses: ./.github/actions/setup`, as SAGE's `ci.yml` does) is read out of the
workspace, so the caller must check out first and pass `checkout: 'false'`.

The workflows cannot call the action by either route: a local path would resolve in the caller's
workspace, and a remote path would have to name the tag the workflow itself is loaded from, which a
workflow cannot know. They repeat the same steps; the test fails if any copy drifts apart
(static-analysis against the action, web against static-analysis).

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
      - uses: <owner>/sage/.github/actions/setup@v15
        with:
          cache-url: ${{ vars.GRADLE_CACHE_URL }}
          cache-user: ${{ secrets.GRADLE_CACHE_USER }}
          cache-password: ${{ secrets.GRADLE_CACHE_PASSWORD }}
          cache-encryption-key: ${{ secrets.GRADLE_ENCRYPTION_KEY }}
      - run: ./gradlew test
```

Static-analysis workflow, from an app:

```yaml
jobs:
  static-analysis:
    permissions:
      contents: read
    uses: <owner>/sage/.github/workflows/static-analysis.yml@v15
    with:
      cache-url: ${{ vars.GRADLE_CACHE_URL }}
    secrets:
      cache-user: ${{ secrets.GRADLE_CACHE_USER }}
      cache-password: ${{ secrets.GRADLE_CACHE_PASSWORD }}
      cache-encryption-key: ${{ secrets.GRADLE_ENCRYPTION_KEY }}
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
| `java-version`, `java-distribution` | `25`, `temurin` | SAGE's build logic needs 25 or newer. An app pinned to an older SAGE can still pass `'21'`. |
| `android-packages` | `sage` | `sage` reads SAGE's SDK spec (below). Otherwise a space-separated package list, installed as given with no native packages. `''` skips the SDK steps. The packages are always passed explicitly, because sdkmanager's own default asks for a package Google removed. |
| `android-native` | `auto` | With `android-packages: sage`, whether the spec's native packages (NDK, CMake) are installed, and only those the runner image lacks: `auto` when the repository tracks a `CMakeLists.txt` outside `sage/`, `true` always, `false` never (the spec's `packages` still are). Any other value fails. Jobs that never build native code (lint, static analysis) can set `android-native: 'false'`. |
| `cache-url` | empty | `https://` URL of the remote build cache, exported as `GRADLE_CACHE_URL` and masked. Pass `${{ vars.GRADLE_CACHE_URL }}`. Empty leaves it unset. |
| `cache-user`, `cache-password` | empty | Remote build-cache credentials. Empty (a fork's pull request) leaves the cache read-only. |
| `cache-encryption-key` | empty | Pass a secret, e.g. `secrets.GRADLE_ENCRYPTION_KEY`. Encrypts the Gradle User Home cache and enables saving and restoring configuration-cache entries between runs. Empty keeps them out of CI. |
| `build-logic-cache` | `true` | Restores and saves the included build-logic builds' `build/` outputs (`sage-build-logic/`, `sage/sage-build-logic/`, `build-logic/`) with `actions/cache`, keyed exactly on the build logic and the Gradle pins. Gradle counts those outputs as configuration-cache inputs, so without them a fresh runner reuses the configuration cache and still rebuilds configuration (60–90 s per invocation). `'false'` turns it off. |
| `cache-read-only` | empty | Passed to `setup-gradle`'s `cache-read-only`. Empty keeps its default: the Gradle User Home cache is read-only off the default branch and written on it. `'true'` never writes it (a release job reading what earlier jobs saved), `'false'` always does. Any other value fails the setup. |
| `gradle-home-cache-excludes` | empty | Passed to `setup-gradle`'s `gradle-home-cache-excludes`: paths within the Gradle User Home it leaves out of the cache. Don't exclude the artifact transforms (`caches/*/transforms`): `setup-gradle` deletes excluded paths right after restoring, and a reused configuration cache loads build-logic classes from instrumented jars kept there. |
| `cache-user-var`, `cache-password-var` | `GRADLE_CACHE_USER`, `GRADLE_CACHE_PASSWORD` | The environment variables the app's build reads them from. |
| `env` | empty | Extra environment, one `NAME=value` per line. Not for secrets. |
| `maven-mirror` | `https://maven-central.storage-download.googleapis.com/maven2/` | A Maven Central mirror that every Gradle build in the job (root, included, plugin-management and buildscript classpaths) tries before Maven Central, which stays the fallback; it is also tried before the Gradle Plugin Portal, including the implicit one a build without plugin repositories uses, since the portal redirects Maven-Central-hosted artifacts to Maven Central. Hosted-runner IPs are rate-limited by Maven Central (`429 Too Many Requests`). `''` turns it off. Needs `https://`. The workflow carries an inlined copy of the action's init script (`maven-central-mirror.init.gradle`), since it cannot read the action's directory; `ci-actions-test.sh` fails if the copies differ. |
| `checkout`, `ref`, `gradle` | `true`, empty, `true` | Setup action only: skip checkout, check out another ref, skip the Gradle step. |
| `tasks`, `gradle-args` | `ktlintCheck detekt androidApiCheck`, `--continue --build-cache --no-daemon --max-workers=2` | Workflow only. Split on spaces and run as `./gradlew $tasks $gradle-args`. `androidApiCheck` exists only in `sage.jvm` modules (see [convention plugins](../docs/convention-plugins.md#what-sagejvm-configures)); a build with none passes its own list without it. |
| `pre-script`, `post-script` | empty | Workflow only. Bash run before and after Gradle, for an app's own checks. They are code from the caller's own file. |
| `report-name`, `report-path`, `if-no-files-found` | `static-analysis-reports`, `**/build/reports/**`, `warn` | Workflow only. Uploaded on success and failure. |

In the workflow, `cache-user`, `cache-password` and `cache-encryption-key` are secrets (optional),
not inputs.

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
(`git ls-files -- '*CMakeLists.txt' ':!sage'`). Of those, only what the runner image does not
already have is cached and installed: a package is present when
`<SDK root>/<id with ; as />/source.properties` exists, which covers the NDK the `ubuntu-latest`
image ships (the spec's CMake is the rest). The missing ones are cached with `actions/cache` under
`<SDK root>/<id with ; as />`, keyed on the runner OS and their exact ids, so a version bump in the
spec misses the cache; a run whose image has them all skips the cache and the install alike. The SDK
root is `ANDROID_SDK_ROOT`, else `ANDROID_HOME`. Other keys are ignored. The file is read line by
line, never sourced, and every id must match `[A-Za-z0-9._-]` components separated by `;`, none of
them only dots; anything else fails the step. An explicit `android-packages` list is validated the
same way.

The packages are installed with the runner image's own `sdkmanager`, not a downloaded one: the
script uses `<SDK root>/cmdline-tools/latest/bin/sdkmanager` when it exists, else the newest
`cmdline-tools/*` version (`<SDK root>` is `ANDROID_HOME`, else `ANDROID_SDK_ROOT`), and fails with
an error naming the root when there is none. It accepts the licences once and installs every
package in a single call, then exports `ANDROID_HOME`, `ANDROID_SDK_ROOT`, the `cmdline-tools/bin`
directory and `platform-tools` for the later steps.

The logic is `.github/actions/setup/android-sdk.sh`. The workflows carry inlined copies;
`ci-actions-test.sh` fails if a copy differs, and runs the script against throwaway repositories.

Every `run:` here takes its inputs through `env:` and reads shell variables. No `${{ }}` expression
is written into a script, so an input cannot become shell. Cache values (URL included) are masked in logs and
written to the environment with a fresh delimiter, so a value with a newline cannot add variables.

## The web workflow

For an app with a browser app (`sage.js.app`) and a server that ships it (`sage.server.web`). One job:

1. Check the web inputs (before anything slow, so a malformed call fails in seconds).
2. The setup steps, exactly as in static-analysis (checkout, Java, Android SDK, build cache, Gradle,
   Maven Central mirror). The SDK is still installed because Gradle configures the Android modules
   even for a web build; the NDK is not (`android-native` defaults to `'false'` here).
3. Node and Yarn, from `node-version`/`yarn-version` or the first line of `node-version-file`/
   `yarn-version-file` (the same files an app's Dockerfile reads, so CI and the image agree). The
   Yarn cache is keyed on `yarn-lock`.
4. `tool-cache-path`, restored and saved with `actions/cache` under a key from
   `hashFiles(tool-cache-key-files)`; then `pre-build`, which installs toolchains (an SDK the
   bundle's build needs, say) and exports them through `GITHUB_ENV`/`GITHUB_PATH`.
5. **The only build:** `./gradlew <gradle-tasks> -Psage.js=true -Dorg.gradle.isolated-projects=false
   -Dorg.gradle.configureondemand=false <gradle-args> <extra-gradle-args>`.
6. `verify-bundle`, the app's own assertion about what the build produced.
7. Upload `distribution-path` as `distribution-name`, before the image steps, so a failed smoke
   still leaves the distribution to inspect.
8. With `image-dockerfile` set: check that `image-dist-path` is an installDist directory, build the
   Dockerfile's `image-target` (`smoke`) with `--build-context dist=<image-dist-path>`, load it as
   `image-name` for `image-platform` (never pushed; layers cached in the Actions cache), then run
   `image-smoke` with the image in `SAGE_WEB_IMAGE` and the platform in `SAGE_WEB_PLATFORM`.

```yaml
jobs:
  web:
    needs: static-analysis
    permissions:
      contents: read
    uses: <owner>/sage/.github/workflows/web.yml@v15
    with:
      node-version-file: docker/node-version
      yarn-version-file: docker/yarn-version
      extra-gradle-args: -Pmyapp.skipNative --no-parallel
      verify-bundle: scripts/ci/verify-web-bundle.sh
      image-dockerfile: Dockerfile
      image-dist-path: apps/server/build/install/myapp-server
      image-smoke: scripts/ci/web-image-smoke.sh "$SAGE_WEB_IMAGE" --platform "$SAGE_WEB_PLATFORM"
      cache-url: ${{ vars.GRADLE_CACHE_URL }}
    secrets:
      cache-user: ${{ secrets.GRADLE_CACHE_USER }}
      cache-password: ${{ secrets.GRADLE_CACHE_PASSWORD }}
      cache-encryption-key: ${{ secrets.GRADLE_ENCRYPTION_KEY }}
```

An app without an image leaves the `image-*` inputs out; the job then ends at the upload.

### Web inputs

The setup inputs (`submodules` through `gradle-home-cache-excludes`, and the
`cache-user`/`cache-password` secrets) are static-analysis's, with the same defaults except
`android-native` (`'false'`).

| Input | Default | For |
| --- | --- | --- |
| `node-version`, `node-version-file` | `22`, empty | The Node pin, or a file whose first line is it. The file wins when set. |
| `yarn-version`, `yarn-version-file` | `1.22.22`, empty | The Yarn pin, installed with npm, or a file whose first line is it. |
| `yarn-lock` | `kotlin-js-store/yarn.lock` | Keys setup-node's Yarn cache. Empty turns the cache off. |
| `tool-cache-path`, `tool-cache-key-files` | empty | Paths that `pre-build` fills and that are cached, and the `hashFiles` pattern of the files pinning them. The path needs the pattern. |
| `pre-build` | empty | Bash before Gradle, usually a script path. |
| `gradle-tasks` | `:apps:js:jsBrowserDistribution :apps:server:installDist` | The host build. Add the app's JS-side tests here; one invocation does them all. |
| `gradle-args` | `--build-cache --no-daemon --max-workers=4` | After the tasks. |
| `extra-gradle-args` | empty | Appended after `gradle-args`, so an app adds its flags without restating the defaults. |
| `verify-bundle` | empty | Bash after Gradle, usually a script path. |
| `distribution-name`, `distribution-path`, `if-no-files-found` | `server-distribution`, `apps/server/build/install/`, `error` | The upload. |
| `image-dockerfile` | empty | Turns the image steps on. Must follow the two-target convention below. |
| `image-target` | `smoke` | The target that copies `dist`. |
| `image-dist-path` | empty | The installDist directory passed as `dist` (`apps/server/build/install/<name>`). Required with `image-dockerfile`. |
| `image-context` | `.` | The main build context, which `runtime-base` may copy from. |
| `image-name` | `sage-web:ci` | The local tag. |
| `image-platform` | `linux/amd64` | One platform: the image is loaded into the runner's Docker, which takes one. Multi-arch images belong to the release workflow. |
| `image-build-args` | empty | `NAME=value` lines. Not for secrets. |
| `image-smoke` | empty | Bash once the image is loaded, usually a script path. Empty leaves the build as the only check. |

Paths are workspace-relative (absolute paths and `..` are rejected), the platform is one
`os/arch[/variant]`, and build args are `NAME=value` lines; `ci-actions-test.sh` runs the check
against good and bad values.

## The web image: build once

**The browser bundle and server distribution are built once, on the runner. In CI the image copies
that distribution; it never runs Gradle.** Building it again inside `docker build` repeats the whole
JS (and any WASM) build with a cold Gradle cache, because the build context's `.dockerignore`
excludes `**/build` and the image has no Gradle home: it doubles the job's time and proves nothing
the host build did not.

The app's image still has to build from source for a release, where nothing outside Docker has
built it. One Dockerfile serves both, with two targets on a shared base. Copy
[`templates/Dockerfile.web`](templates/Dockerfile.web):

```dockerfile
FROM --platform=$BUILDPLATFORM <jdk image> AS build   # release path: COPY . . and ./gradlew installDist
FROM <jre image> AS runtime-base                       # everything the running image needs but the app
FROM runtime-base AS smoke                             # CI: --build-context dist=<installDist dir>
COPY --from=dist . /opt/app
FROM runtime-base AS runtime                           # default target: release
COPY --from=build /src/apps/server/build/install/<name> /opt/app
```

The rules, which `ci-actions-test.sh` checks on the template:

- **`smoke` and `runtime` are one `COPY` each**, from `runtime-base`. Packages, users, directories,
  environment, health check and entrypoint go in `runtime-base`, so the image CI smokes is the one a
  release ships, apart from where `/opt/app` came from. A check of the image's contents belongs in
  the smoke script, which runs against both.
- **Only `smoke` reads `dist`.** BuildKit builds only the stages the target needs, so
  `--target smoke` never starts `build`, and the default target never asks for `dist`.
- **`runtime` is the last stage**, so `docker build .` with no flags is the self-contained release
  build. The release workflow keeps using it.
- Building `smoke` without `--build-context dist=...` fails (BuildKit looks for an image called
  `dist`): that target is for a distribution built outside Docker, never for a release.

Two targets in one file, rather than a separate `Dockerfile.smoke` holding only the copy, because
the separate file would have to repeat the whole runtime stage, and the two copies would drift.

## Pull-request caches

A pull-request run saves its Actions caches under `refs/pull/<n>/merge`. No other ref can restore
them, so while the pull request is open they take space from the branch caches under the same 10 GB
per-repository limit, and once it closes they are dead weight until GitHub evicts them. Closing the
pull request deletes them.

In this repository the workflow runs on every `pull_request: closed`. An app adds the same trigger to
its own workflow and calls it; the calling job needs `actions: write`, because a job that omits
`permissions` gets the repository defaults, which cannot delete a cache:

```yaml
on:
  pull_request:
    types: [closed]

permissions: {}

jobs:
  caches:
    permissions:
      actions: write
    uses: sigmabeta/sage/.github/workflows/pr-cache-cleanup.yml@v15
```

The job checks nothing out and uses the runner's own `gh`: it lists the caches under the pull
request's merge ref, deletes them, and lists again until none are left, so a pull request with more
than one page of entries (100) is cleared too. A fork's pull request gets a read-only token even with
the permission above, so a failed delete warns in the log instead of failing the job.

## Release workflows

Every SAGE app releases the same way: `main` is the only development branch, `release` holds one
commit per release, a strict `X.Y.Z` tag names each release commit, and reusable workflows publish
it. The whole process — cutting, publishing, nightlies, Play promotion — is
[Releasing SAGE apps](../docs/releasing.md); the pieces are `scripts/release/cut-release.sh` and five
workflows: `release-cut.yml`, `release-publish.yml`, `nightly-prepare.yml`, `nightly-publish.yml` and
`play-promote.yml`.

A build is in one of three modes, chosen by a switch:

| Mode | Switch | Version |
| --- | --- | --- |
| release | `SAGE_RELEASE: 'true'` | the strict `X.Y.Z` tag it is built on |
| nightly | `SAGE_NIGHTLY_DATE: <YYMMDD>` | the date, e.g. `261210` |
| dev | neither | `0.0.0-dev` |

An Android build is versioned `0.0.0-dev` unless it asks for one of the other two, so that R8 and
lint-vital hit the build cache on every commit (see
[App versioning](../docs/app-versioning.md#android)). A workflow that publishes an Android release
(on a tag push, or from a `workflow_run`) puts this at its top level:

```yaml
env:
  SAGE_RELEASE: 'true'
```

Check workflows (`ci.yml`, static analysis) need nothing. Never set it in one: they would version
every build from git again and miss the cache. Without it, an Android release build in a tag-push run
fails, rather than ship `0.0.0-dev`. A nightly build sets `SAGE_NIGHTLY_DATE` to the date
`nightly-prepare.yml` reported, instead of the release switch.

## Defaults

Apps no longer differ in their setup. The defaults are what every SAGE app needs:

| Default | Why |
| --- | --- |
| Full history (`fetch-depth: '0'`) | Version codes and names come from tags. |
| LFS (`lfs: 'true'`) | Paparazzi goldens are in Git LFS. |
| Submodules (`submodules: recursive`) | SAGE is vendored as a submodule. |
| SDK (`android-packages: sage`) | From SAGE's spec; native packages only when the app has CMake sources, and only those the runner image lacks. |
| Build cache | URL, user and password from the caller's variables and secrets (`cache-url`, `cache-user`, `cache-password`). |
| Build-logic cache (`build-logic-cache: 'true'`) | The included build-logic builds' outputs are configuration-cache inputs, so restoring them is what lets a fresh runner reuse the configuration cache. |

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

- **Needs a new tag:** any change to `.github/actions/setup/`, to a workflow an app references
  (`.github/workflows/static-analysis.yml`, `web.yml`, `pr-cache-cleanup.yml`, `release-cut.yml`,
  `release-publish.yml`, `nightly-prepare.yml`, `nightly-publish.yml`, `play-promote.yml`), or to a
  third-party action version pinned inside them. Publish after merge, from the merged commit.
  (`templates/` is copied, not referenced, so it needs none.)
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

**v15** (not yet tagged) is a breaking change: `java-version` defaults to 25 instead of 21 in the setup action,
`static-analysis.yml` and `web.yml`, because SAGE's build logic and modules now need Java 25. An app takes it in the same
commit as the SAGE bump that needs it: an older tag's Java 21 cannot run the new build logic. An app staying on
an older SAGE stays on v14, or passes `java-version: '21'`. An app that passes `java-version` itself removes it or raises
it to 25, and one with a copy of `templates/Dockerfile.web` moves its two base images to 25. What else changes in the app is in
[Consuming SAGE](../docs/consuming-sage.md#1-add-sage-as-a-submodule).

**v14** is published (annotated, on `0986139`) and compatible. It adds the `adopt-existing-release` input to
`release-cut.yml`, so an app whose `release` branch predates `cut-release.sh` can cut its first
release from its own Cut a release workflow, with the deploy key, instead of a local run that needs a
temporary bypass on the `release` ruleset. It passes `--adopt-existing-release` to the script and
changes nothing else; every later cut leaves it off.

**v13** is published (annotated, on `ea76ed6`) and compatible. It states the first-release rule the
script now enforces:
the first tagged release is `1.0.0` or higher, and `cut-release.sh` refuses a `0.x` version,
because a major of 0 packages on the desktop as 1 (`0.2.0` becomes `1.2.0`) and the first `1.x`
release would then install as a downgrade. A tag already published as `0.x` still builds. An app
takes it to start its release line at `1.0.0`.

**v12** is published (annotated, on `59c9226`) and compatible. The setup action installs the Android
SDK packages on `windows-latest` as it does on Linux and macOS: `ANDROID_HOME` is a Windows path
there, and the command-line tools are `sdkmanager.bat`, which the old search never looked for, so
the SDK step failed on every Windows runner. The steps run in Git Bash, so the root is converted
with `cygpath` and the `.bat` is run by path from the SDK root. Linux and macOS resolve exactly as
before. An app takes it to use the action on a Windows runner.

**v11** is published (annotated, on `2175863`) and compatible. It fixes `nightly-prepare.yml`: a
`nightly` release that does not exist yet is read as missing, not as present. `gh api` prints a
404's JSON body to stdout and exits 1, so the step kept the body as the tag and skipped a build for a
release that was never published. An app takes it to stop missing nightlies.

**v10** is published (annotated, on `5e6d1b1`) and compatible. It adds the release process as
[Releasing SAGE apps](../docs/releasing.md) describes it: the five reusable workflows
`release-cut.yml`, `release-publish.yml`, `nightly-prepare.yml`, `nightly-publish.yml` and
`play-promote.yml`, plus the three versioning modes (release, nightly and dev) that
[App versioning](../docs/app-versioning.md) documents. An app takes it when it adopts the release
process; the pieces an app already calls are unchanged.

**v9** is published, and fixes v8: `gradle-home-cache-excludes` defaults to empty again. v8's default
(the artifact transforms) broke every reused configuration cache, because `setup-gradle` deletes
excluded paths right after restoring and Gradle loads build-logic classes from instrumented jars under
`caches/<version>/transforms`; the build failed with a class missing from the settings plugin's class
loader. Don't use v8. v9 keeps v8's other changes: native packages the runner image already has are
neither cached nor installed, and `pr-cache-cleanup.yml`.

**v8** (superseded by v9; don't use it) is compatible. It adds `gradle-home-cache-excludes`, passed to
setup-gradle and defaulting to Gradle's artifact transforms. Each app's Actions cache is over GitHub's
10 GB per-repository limit, so entries are evicted within minutes, the configuration-cache and
build-logic entries v7 relies on included; setup-gradle's Gradle User Home bundles are most of what is
stored, and the transforms in them are about half and are recomputable from the dependencies. A cold
job transforms again, in exchange for cache space the other entries can keep. Empty restores v7's
behaviour: cache everything.

Two more writers to the same limit go too. The setup caches and installs only the native SDK packages
the runner image lacks: the `ubuntu-latest` image ships the spec's NDK, so only CMake is left, instead
of a 763 MB entry no other ref needs. And `pr-cache-cleanup.yml` deletes a closed pull request's
caches, under `refs/pull/<n>/merge`, which no other ref can restore; an app adopts it by adding a
caller workflow ([Pull-request caches](#pull-request-caches)), and nothing changes for one that does
not. The SDK steps need nothing from an app.

**v7** is compatible. It restores the included build-logic builds' `build/` outputs
under an exact key (`build-logic-cache`, on by default): Gradle counts them as configuration-cache
inputs, so without them a fresh runner rebuilds configuration even with `cache-encryption-key` set.
It also adds `cache-read-only`, which forces setup-gradle's Gradle User Home cache writes on or off
(empty keeps its default), so an app can let one job write the cache and the rest only read it.

**v6** is a breaking change for apps that release on Android. Android builds are
`0.0.0-dev` unless `SAGE_RELEASE` is `true` (see [Release workflows](#release-workflows)), so an app
sets `SAGE_RELEASE: 'true'` at the top level of every workflow that publishes an Android release,
and updates anything that expects the old debug version `0.1.0`. v6 also installs the Android SDK
packages with the runner image's own `sdkmanager` instead of `android-actions/setup-android` (one
call for every package, nothing downloaded), and adds `cache-encryption-key`. Passed to
`setup-gradle`, it enables saving and restoring Gradle's configuration cache between runs. An app
passes `cache-encryption-key: ${{ secrets.GRADLE_ENCRYPTION_KEY }}` wherever it passes
`cache-password`, and creates the secret:

```sh
openssl rand -base64 16 | gh secret set GRADLE_ENCRYPTION_KEY
```

**v5** is compatible: it adds `web.yml` and changes nothing else. An app moves to
it when it adopts the web workflow.

**v4** is a breaking change: the defaults above changed (`submodules`,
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
