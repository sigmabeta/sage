# App versioning

Every SAGE app is versioned the same way on every platform (Android, desktop, web, and [JVM services and
tools](#jvm-services-and-tools)), with no per-app setup. Each build
is exactly one of three modes, chosen by a switch:

| Mode | Turned on by | Name | Code | Desktop `packageVersion` |
|---|---|---|---|---|
| [release](#release) | `SAGE_RELEASE=true`, or `-Psage.versioning.release=true` | the tag, `3.1.0` | the [standard layout](#the-code-of-a-release) | `3.1.0` (major at least 1) |
| [nightly](#nightly) | `SAGE_NIGHTLY_DATE=<YYMMDD>`, or `-Psage.versioning.nightly=<YYMMDD>` | the date, `261210` | `YYMMDD * 10 + platform digit`: `2612101` on Android | `YY.M.D` without leading zeros: `26.12.10`, `26.1.5` |
| [dev](#dev) | neither | `0.0.0-dev` | `1` | `1.0.0` |

The platform digit is 1 for Android, 2 for desktop and 3 for web. Setting both switches fails the build. The release
switch is on only when it is exactly `true`; anything else is off. Each switch is read as the environment variable,
else the Gradle property, through Gradle's providers, so the configuration cache tracks it.

A **release** or **nightly** build is the only kind that can send Telemetry, and only when it was also given an
endpoint: a dev build, or a version that parses as neither, sends nothing even with one. At run time
`:common:appinfo`'s `appVersionKind(versionName)` classifies the version (`Release`, `Nightly`, `Dev` or `Other`)
with these rules, and `TelemetryReporter` gates reporting on it on every platform.

How a release is cut, step by step, is in [Releasing](releasing.md).

## Release

A release is built on the commit its tag names. The tag is strict `X.Y.Z`: digits only, no `v` prefix and no
pre-release label (`3.1.0`, not `v3.1.0` or `3.1.0-beta02`). The first tag is `1.0.0`, never `0.x`: desktop
packaging refuses a major of 0 (macOS fails with "The first number in an app-version cannot be zero or negative"),
so `packageVersion` coerces a major below 1 to 1, and `0.2.0` would ship as `1.2.0`; the first real `1.x` release
would then install as a downgrade, which dpkg and MSI refuse. `cut-release.sh` refuses a `0.x` version for that
reason. The coercion stays for tags already published: a `0.x` tag still builds, and still packages as `1.x.y`.
Tag the exact commit being released, then build it with the release switch:

```yaml
env:
  SAGE_RELEASE: 'true'
```

Git is read only for the tags that look like `X.Y.Z` (`git describe --match '[0-9]*.[0-9]*.[0-9]*'`), so another tag on
the same commit, such as the rolling `nightly` tag, is never taken for the release. Every platform then fails the
build, with a message saying which, when:

| Case | Example |
|---|---|
| no `X.Y.Z` tag is reachable from HEAD (no tags, a shallow clone, no `.git`) | |
| the latest tag isn't strict `X.Y.Z` | `3.0.1-beta02`, `1.2.3.4` |
| HEAD is past the tag | 2 commits after `3.1.0` |
| the code can't hold the tag | `3.10.0`, `3.0.10` (a minor or patch of 10 or more) |

Release CI checks out with full history and tags (`actions/checkout` with `fetch-depth: 0`).

### The code of a release

`AppVersioning.standardLayout(platform)` packs the version into decimal digits, least significant first:

| Digits | Component | Values |
|---|---|---|
| 1 | branch | `release` 9, `beta` 8, anything else (tags, pull requests, local builds) 7 |
| 1 | platform | Android 1, desktop 2, web 3 |
| 2 | commits since the tag | 0–99 |
| 2 | pre-release | `alpha` 0–29, `beta` 30–69, `rc` 70–98, the final release 99 |
| 1 | patch | 0–9 |
| 1 | minor | 0–9 |
| rest | major | 0–20 (the Play maximum, 2,100,000,000) |

So `3.1.0` built from a tag run is `310990017` on Android, `310990027` on desktop and `310990037` on the web.

- **Constant digits.** A release is always on its strict tag, so a new release always has pre-release 99 and 0 commits.
  Those digits stay because codes already published used them (with labels like `beta02` and commit counts), and a
  published code must never go down: a new release still outranks every one of them.
- **Branch.** The first non-blank of `SAGE_BRANCH` and `GITHUB_REF_NAME`. A push needs neither set by hand. Set
  `SAGE_BRANCH` to the branch being released in a workflow triggered by another workflow (`workflow_run`), where
  `GITHUB_REF_NAME` names the default branch.
- **Frozen.** Changing a capacity or band would move published codes. `StandardLayoutTest` pins the codes already
  published with this layout; check with `./gradlew buildLogicCheck`.

## Nightly

A nightly is a build of a day, versioned by the date the workflow passes in: `SAGE_NIGHTLY_DATE=261210` for
2026-12-10. The date is read only from the switch, never from the clock, so the same switch always builds the same
version. It must be six digits forming a real date in 20YY; `261332` or `26121` fails the build.

A nightly reads no git for its version, so it needs no tag and works without `.git`. It is a separate app, so it
installs beside the release instead of over it, and its codes never compete with a release's:

- **Android.** Release-build-type variants take the nightly name and code, and `.nightly` appended to their
  applicationId (`com.example.app.nightly`). Other variants, debug included, keep the [dev version](#dev) and their id.
- **Desktop.** `sage.desktop.app` doesn't own `nativeDistributions.packageName`, so the app names the nightly
  package itself from `sageAppVersion.nightly`, true in a nightly (see
  [A nightly's package name](convention-plugins.md#what-sagedesktopapp-configures)):
  `packageName = if (sageAppVersion.nightly.get()) "myapp-nightly" else "myapp"`.
- **Web.** The build info states the nightly version; where it is deployed is the workflow's choice.

## Dev

Every other build is a dev build: local builds, pull requests, CI checks. Its version is a constant, `0.0.0-dev` and
code 1, on every platform, and nothing reads git for it, so it needs no tag and no `.git`. A dev build never sends
Telemetry, even when it was given an endpoint.

Why a constant: on Android, AGP hands the release version to R8's resource shrinking and writes it into the merged
manifest, so a version that changes on every commit makes `minifyReleaseWithR8` and `lintVitalAnalyzeRelease` miss the
build cache on every commit (over a minute and a half in one app). With a constant they hit it.

On the desktop and the web, a dev build's info states the app's fallback version, which defaults to the dev version
(see [Desktop and web](#desktop-and-web)).

## Android

`sage.android.app` (and so `sage.compose.android.app`) applies `io.github.reactivecircus.app-versioning` and sets
`defaultConfig` to the dev version.

- **Dev.** Every variant, release included, is `versionName = "0.0.0-dev"`, `versionCode = 1` (from `defaultConfig`).
  The plugin's task exists but nothing runs it, and `collect<Variant>Apks` names the files
  `<prefix>-0.0.0-dev-<abi>.apk`.
- **Nightly.** As dev, except release-build-type variants: see [Nightly](#nightly).
- **Release.** Release variants take the standard code with platform digit 1 and the tag as name
  (`releaseBuildOnly`); other variants keep the dev version. The plugin's `tagFilter` is `[0-9]*.[0-9]*.[0-9]*`, and
  the release fails in each [release failure case](#release), including when no tag is reachable, rather than ship the
  plugin's silent fallback of code 0.

`./gradlew :apps:android:printAppVersionInfoForRelease` shows what the plugin reads from git in any mode;
`printAppVersion --platform=android` (below) prints the build's own version.

### The tag guard

In a dev build, a build of an Android release variant fails when `GITHUB_REF_TYPE` is `tag` (a GitHub Actions run for
a tag push), since it would ship `0.0.0-dev`:

```
SAGE: building the release variant on a tag without SAGE_RELEASE=true would ship version 0.0.0-dev. Set SAGE_RELEASE=true in the release workflow.
```

The check is the task `guardReleaseVersionFor<Variant>`, which the variant's `pre<Variant>Build` depends on, so only a
build that builds a release variant runs it, and it reads the variable when it runs (a reused configuration cache
still sees it). Debug, desktop and web builds on a tag work without the switch, and so does a nightly, which doesn't
ship the dev version. A release published from a `workflow_run` workflow is not a tag run, so the guard can't catch a
missing switch there: set it.

### An app's own `appVersioning { }` block

There is nothing to declare. An app may still apply the plugin itself (by id or `alias(libs.plugins.git.version)`):
Gradle applies a plugin once, so the convention's settings stay. An app's own `appVersioning { }` block runs after the
convention and overrides it property by property, and shapes the version a release gets: a block that sets only
`overrideVersionCode` keeps the standard name (and the strict-tag check, which the standard name makes). **Outside a
release** the block doesn't change the version: every variant keeps the one from `defaultConfig` (or a flavour's), or
the nightly's, whatever the block says, even with `releaseBuildOnly = false`. An app that wants another dev version
sets it in `defaultConfig`.

### Release APKs

A release variant also gets `collect<variant>Apks` (`collectReleaseApks` for the plain `release` variant). It copies
each APK from AGP's APK artifact — one per ABI split, or the universal one — to `build/outputs/release-apks/` as:

- `<prefix>-<versionName>-<abi>.apk`, e.g. `my-app-3.1.0-arm64-v8a.apk`;
- `<prefix>-<versionName>-universal.apk` when the APK has no ABI split;
- `<prefix>-<versionName>-mapping.txt.gz`, the R8 mapping, when the release was minified.

A nightly's version name is its date, and its APK and mapping add `nightly` before it, so they can't be mistaken for a
release's: `<prefix>-nightly-<date>-<abi>.apk` and `<prefix>-nightly-<date>-mapping.txt.gz`, e.g.
`my-app-nightly-261210-arm64-v8a.apk`. Only a nightly adds the word; a release and a dev build keep the plain
`<prefix>-<versionName>-…` shape (`my-app-3.1.0-arm64-v8a.apk`, `my-app-0.0.0-dev-universal.apk`).

`<prefix>` is the Gradle property `sage.releaseApk.prefix`, defaulting to the root project's name exactly as
written. Most apps set the property because the root name is capitalised or differs from the published name:
`sage.releaseApk.prefix=my-app` in `gradle.properties`. In a release, the version name is the one the app-versioning
plugin generated, so the task reads no git and works with the configuration cache; otherwise it is the variant's own,
the nightly's date or `0.0.0-dev`. A flavoured release variant writes to `build/outputs/release-apks/<variant>/`.

Upload the directory as the release assets, with no renaming step:

```yaml
- run: ./gradlew :apps:android:collectReleaseApks
- uses: actions/upload-artifact@v4
  with:
    name: release-apks
    path: apps/android/build/outputs/release-apks/
```

**Linked worktrees.** In a release, the plugin runs `git describe` in the root project directory, which works in any
checkout, but it also watches `<root>/.git/refs` and `<root>/.git/HEAD` and fails ("is not a git root directory") when
they don't exist, as in a `git worktree add` checkout, whose `.git` is a file. There the convention points the plugin's
task at the shared `refs` (branches and tags) and the worktree's own `HEAD`, so the plugin runs unchanged: same tag,
code and name as the main checkout, and the task reruns on a new commit (on a branch or detached) or a new tag. Every
plugin feature keeps working there, `printAppVersionInfoFor<Variant>`, customizers, `tagFilter` and
`fetchTagsWhenNoneExistsLocally` included. An app that sets `gitRootDirectory` or `bareGitRepoDirectory` itself keeps
its setting. Without any `.git` (a source archive), a release fails saying the build "has no .git" and must be built
from a git clone or a worktree of one (`SageAndroidAppVersioningWiringTest`).

## Desktop and web

`sage.desktop.app` versions the desktop app: `DesktopBuildInfo` holds the name and the code with platform digit 2, and
the jpackage tasks get the package version, with nothing to declare (see
[What `sage.desktop.app` configures](convention-plugins.md#what-sagedesktopapp-configures)). `sage.js.app`'s
`WebBuildInfo.VERSION_NAME` and `VERSION_CODE` (read at runtime from the generated `build-info.js`) take the same
version with platform digit 3.

- In a release, both read the tag when a task needs the version, never while the build configures, and fail as
  [above](#release).
- In a nightly, both state the nightly version.
- In a dev build, the build info states the app's `fallbackVersionName` and `fallbackVersionCode`, which default to
  `0.0.0-dev` and 1; the jpackage version is `1.0.0`.

The overrides still win over every mode: `<prefix>_VERSION` / `<prefix>_VERSION_CODE` environment variables, then the
`<prefix>.version` / `<prefix>.versionCode` properties (see
[What `sage.js.app` configures](convention-plugins.md#what-sagejsapp-and-sageserverweb-configure)). They version the
build info only: with both set, a build without its own version (a release built without `.git`, say) states the name
and code from them in `BuildInfo`. They do not supply the desktop's package version, because jpackage's
`packageVersion` reads `sageAppVersion.desktop`, which in a release still reads git and fails without it; a
distribution packaged from a release needs the git version.

A module that needs the version elsewhere reads `sageAppVersion.desktop` or `.web` (`Provider<AppVersion>`: `name`,
`code`, `packageVersion`), and `sageAppVersion.nightly` (`Provider<Boolean>`), which `sage.app.versioning` adds; map the
version into a task input rather than calling `get()` while the build configures, since in a release that reads git.

## JVM services and tools

A JVM service or command-line tool (a program shipped as jars, not as a packaged desktop app) is versioned by
`sage.jvm.app`: every jar of a module that applies it states the desktop version's name as its manifest's
`Implementation-Version`, read at runtime through `Package.getImplementationVersion()` (see
[What `sage.jvm.app` configures](convention-plugins.md#what-sagejvmapp-configures)).

- **Release.** The tag, `3.1.0`, read when a jar is written, never while the build configures; it fails as
  [above](#release).
- **Nightly.** The date, `261210`.
- **Dev.** `0.0.0-dev`, with no git. A program run from classes outside a jar has no manifest; fall back to the same
  `0.0.0-dev`.

It uses the desktop platform: a service ships as JVM artifacts as the desktop app does, and the standard layout is
frozen, so a new digit would be a format change for no gain (a service's code is published nowhere). Its code, which
`printAppVersion` prints, therefore has platform digit 2.

Nothing is passed in: a build switches mode only with the [switches above](#app-versioning), never with a
per-app `-P<app>.version` property. Neither `project.version` nor archive file names carry the version, since either
would make a release read git while the build configures.

## Printing a version for CI

`sage.app.versioning` (and so `sage.desktop.app` and `sage.jvm.app`) registers `printAppVersion`, which prints one platform's version in
the build's mode as `key=value` lines:

```sh
$ SAGE_RELEASE=true ./gradlew -q :apps:jvm:printAppVersion --platform=web
name=3.1.0
code=310990037
packageVersion=3.1.0
```

`--platform` is `android`, `desktop` or `web`; in a `sage.jvm.app` module it defaults to `desktop`. Name the task by its path, or every module that has it prints. Any
module that applies either plugin works; the desktop app module is the usual one. Running it configures the build
as any task does, but compiles and runs nothing else, and needs no `-Psage.js=true`, so the web version comes without
Kotlin/JS. In a release it reads git when it runs, never while configuring, works with the configuration cache, and
fails on a tag a release can't use, as the build does. In a nightly it prints the nightly version, and in a dev build
`0.0.0-dev`, `1`, `1.0.0`. Android's line is the standard reading; an app that customizes `appVersioning {}` has
`printAppVersionInfoForRelease` for its own.

A container build without `.git` takes the web version this way: the step runs in a checkout that has the tag, and
its values become the build arguments that turn into the overrides above. It needs the mode's switch, or it is a dev
build and prints `0.0.0-dev`, `1`, `1.0.0`:

```yaml
- id: version
  env:
    SAGE_RELEASE: 'true'          # or SAGE_NIGHTLY_DATE: ${{ needs.prepare.outputs.date }}
  run: ./gradlew -q :apps:jvm:printAppVersion --platform=web >> "$GITHUB_OUTPUT"
# then, for the image: MYAPP_BUILD_VERSION=${{ steps.version.outputs.name }}
#                      MYAPP_BUILD_VERSION_CODE=${{ steps.version.outputs.code }}
```

## The helpers

The pieces are public in `net.sigmabeta.sage.plugins.versioning` for an app that needs to go its own way (apply
`sage.app.versioning` to see them from a build script): `VersioningMode` and `versioningMode()`, `NightlyDate`,
`checkReleaseTag` and `RELEASE_TAG_GLOB`; `VersionLayout` with `PrereleaseTier`, `BranchRules`, `TagParsing`
(`Lenient`, or `Strict`, which fails on a tag that isn't `<major>.<minor>.<patch>[-suffix]`) and `CommitCounting`
(`FromLatestTag`, or `FromLineStart`, which counts from the first tag of the release line so a pre-release tag can't
lower the code); and `AppVersioning.versionCode` / `versionName` for an `appVersioning { }` block (`versionName` is
still `<tag>.<commits>`; the standard release name is the bare tag). Build a custom layout inside the
`overrideVersionCode` lambda: one built at script level makes the lambda capture the whole script, which the
configuration cache can't serialize.
