# App versioning

Every SAGE app is versioned the same way on every platform, from its latest git tag, with no per-app setup. On
Android only a release build takes that version, when the release workflow asks for it; every other Android build is
`0.0.0-dev` (see [Android](#android)).

**Tags.** `<major>[.<minor>[.<patch>]][-<label>]`, e.g. `3.1.0`, `3.1`, `3.1.0-beta02`. The label is `alphaNN`,
`betaNN` or `rcNN`; any other label fails an Android release build (desktop and web: see
[Without a tag, or a tag the code can't hold](#without-a-tag-or-a-tag-the-code-cant-hold)). A missing number reads as 0.
On Android so does a tag that is no version at all (`prerelease` reads as the final release 0.0.0).

**Name.** `<tag>.<commits since the tag>`: `3.1.0-beta02.4`.

**Code.** `AppVersioning.standardLayout(platform)` packs the version into decimal digits, least significant first:

| Digits | Component | Values |
|---|---|---|
| 1 | branch | `release` 9, `beta` 8, anything else (tags, pull requests, local builds) 7 |
| 1 | platform | Android 1, desktop 2, web 3 |
| 2 | commits since the latest tag | 0–99 |
| 2 | pre-release | `alpha` 0–29, `beta` 30–69, `rc` 70–98, the final release 99 |
| 1 | patch | 0–9 |
| 1 | minor | 0–9 |
| rest | major | 0–20 (the Play maximum, 2,100,000,000) |

So `3.1.0-beta02` with 4 commits on `beta` is `310320418` on Android. Every alpha ranks below every beta, every beta
below every rc and every rc below the final release of the same version, so the code only goes up.

- **The 100-commit limit.** At most 99 commits may follow a tag: the hundredth would run into the pre-release digits.
  It fails an Android release build; desktop and web builds go on with code 0 and a warning. Tag again before then.
- **Branch.** The first non-blank of `SAGE_BRANCH` and `GITHUB_REF_NAME`. A push needs neither set by hand. Set
  `SAGE_BRANCH` to the branch being released in a workflow triggered by another workflow (`workflow_run`), where
  `GITHUB_REF_NAME` names the default branch.
- **Frozen.** Changing a capacity or band would move published codes. `StandardLayoutTest` pins the codes already
  published with this layout; check with `./gradlew buildLogicCheck`.

## Android

`sage.android.app` (and so `sage.compose.android.app`) applies `io.github.reactivecircus.app-versioning`. Only a real
release takes the version from git; every other build is versioned with a constant. Desktop and web are unaffected:
they take the git version in every build, as below.

### The synthetic version, by default

Without the release switch, every Android variant, release included, is `versionName = "0.0.0-dev"`,
`versionCode = 1` (from `defaultConfig`). That covers local builds and CI check builds alike.

Why: AGP hands the release version to R8's resource shrinking and writes it into the merged manifest, so a version that
changes on every commit makes `minifyReleaseWithR8` and `lintVitalAnalyzeRelease` miss the build cache on every commit
(over a minute and a half in one app). With a constant they hit it.

What follows: a release build needs no tag and no `.git` (the plugin's task exists but nothing runs it), and
`collect<Variant>Apks` names the files `<prefix>-0.0.0-dev-<abi>.apk`.

### The git version, in a release workflow

A release workflow turns the real version on with the environment variable `SAGE_RELEASE=true`, or the Gradle
property `sage.versioning.release=true` (either one, exactly `true`; anything else is off). Put it at the top level
of the workflow:

```yaml
env:
  SAGE_RELEASE: 'true'
```

That gives release variants what they always had:

- the standard code with platform digit 1 and the standard name (`releaseBuildOnly`); other variants stay synthetic;
- a release variant with no git tag reachable from HEAD (no tags, or a shallow clone) fails with a message saying so,
  instead of shipping the plugin's silent fallback of code 0. Release CI checks out with full history and tags.

`./gradlew :apps:android:printAppVersionInfoForRelease` shows the git version with or without the switch;
`printAppVersion --platform=android` (below) always prints it too, so release metadata is unaffected.

### The tag guard

Without the switch, a build of an Android release variant fails when `GITHUB_REF_TYPE` is `tag` (a GitHub Actions run
for a tag push), since it would ship `0.0.0-dev`:

```
SAGE: building the release variant on a tag without SAGE_RELEASE=true would ship version 0.0.0-dev. Set SAGE_RELEASE=true in the release workflow.
```

The check is the task `guardReleaseVersionFor<Variant>`, which the variant's `pre<Variant>Build` depends on, so only a
build that builds a release variant runs it, and it reads the variable when it runs (a reused configuration cache
still sees it). Debug, desktop and web builds on a tag work without the switch. A release published from a
`workflow_run` workflow is not a tag run, so the guard can't catch a missing switch there: set it.

### An app's own `appVersioning { }` block

There is nothing to declare. An app may still apply the plugin itself (by id or `alias(libs.plugins.git.version)`):
Gradle applies a plugin once, so the convention's settings stay. An app's own `appVersioning { }` block runs after the
convention and overrides it property by property, and shapes the version a release gets **with the switch**: a block
that sets only `overrideVersionCode` keeps the standard name. **Without the switch** the block doesn't change the
version: every variant keeps the one from `defaultConfig` (or a flavour's), whatever the block says, even with
`releaseBuildOnly = false`. An app that wants another non-release version sets it in `defaultConfig`.

### Release APKs

A release variant also gets `collect<variant>Apks` (`collectReleaseApks` for the plain `release` variant). It copies
each APK from AGP's APK artifact — one per ABI split, or the universal one — to `build/outputs/release-apks/` as:

- `<prefix>-<versionName>-<abi>.apk`, e.g. `my-app-3.1.0-beta02.4-arm64-v8a.apk`;
- `<prefix>-<versionName>-universal.apk` when the APK has no ABI split;
- `<prefix>-<versionName>-mapping.txt.gz`, the R8 mapping, when the release was minified.

`<prefix>` is the Gradle property `sage.releaseApk.prefix`, defaulting to the root project's name exactly as
written. Most apps set the property because the root name is capitalised or differs from the published name:
`sage.releaseApk.prefix=my-app` in `gradle.properties`. With the release switch, the version name is the one the
app-versioning plugin generated, so the task reads no git and works with the configuration cache; without it, the
name is the variant's own, `0.0.0-dev`. A flavoured release variant writes to `build/outputs/release-apks/<variant>/`.

Upload the directory as the release assets, with no renaming step, from a workflow that sets `SAGE_RELEASE`:

```yaml
- run: ./gradlew :apps:android:collectReleaseApks
- uses: actions/upload-artifact@v4
  with:
    name: release-apks
    path: apps/android/build/outputs/release-apks/
```

**Linked worktrees.** With the release switch, the plugin runs `git describe` in the root project directory, which works in any checkout,
but it also watches `<root>/.git/refs` and `<root>/.git/HEAD` and fails ("is not a git root directory") when they
don't exist, as in a `git worktree add` checkout, whose `.git` is a file. There the convention points the plugin's
task at the shared `refs` (branches and tags) and the worktree's own `HEAD`, so the plugin runs unchanged: same tag,
code and name as the main checkout, and the task reruns on a new commit (on a branch or detached) or a new tag. Every
plugin feature keeps working there, `printAppVersionInfoFor<Variant>`, customizers, `tagFilter` and
`fetchTagsWhenNoneExistsLocally` included. An app that sets `gitRootDirectory` or `bareGitRepoDirectory` itself keeps
its setting. Without any `.git` (a source archive), a release fails saying the build "has no .git" and must be built
from a git clone or a worktree of one (`SageAndroidAppVersioningWiringTest`).

## Desktop

`sage.desktop.app` versions the desktop app: `DesktopBuildInfo` holds the name and the code with platform digit 2, and
the jpackage tasks get the package version, with nothing to declare (see
[What `sage.desktop.app` configures](convention-plugins.md#what-sagedesktopapp-configures)). `packageVersion` drops the pre-release
label, and is at least `1.0.0` because macOS refuses a major of 0.

A module that needs the version elsewhere reads `sageAppVersion.desktop` (`Provider<AppVersion>`: `name`, `code`,
`packageVersion`), which `sage.app.versioning` adds; map it into a task input rather than calling `get()` while the
build configures.

## Web

`sage.js.app`'s `WebBuildInfo.VERSION_NAME` and `VERSION_CODE` (read at runtime from the generated `build-info.js`)
come from the same provider, with platform digit 3. The
overrides still win: `<prefix>_VERSION` / `<prefix>_VERSION_CODE` environment variables, then the `<prefix>.version` /
`<prefix>.versionCode` properties (see [What `sage.js.app` configures](convention-plugins.md#what-sagejsapp-and-sageserverweb-configure)),
for builds without `.git`.

## Printing a version for CI

`sage.app.versioning` (and so `sage.desktop.app`) registers `printAppVersion`, which prints one platform's standard
version as `key=value` lines:

```sh
$ ./gradlew -q :apps:jvm:printAppVersion --platform=web
name=3.1.0-beta02.4
code=310320437
packageVersion=3.1.0
```

`--platform` is `android`, `desktop` or `web`. Name the task by its path, or every module that has it prints. Any
module that applies either plugin works; the desktop app module is the usual one. Running it configures the build
as any task does, but compiles and runs nothing else, and needs no `-Psage.js=true`, so the web version comes without
Kotlin/JS. It reads git when it runs, never while configuring, and works with the configuration cache. Without a tag
it prints the fallback, as the builds do (the warning is hidden by `-q`). Android's line is the standard layout's
reading; an app that customizes `appVersioning {}` has `printAppVersionInfoForRelease` for its own.

A container build without `.git` takes the web version this way, as build arguments that become the overrides
above. In a GitHub Actions step:

```yaml
- id: version
  run: ./gradlew -q :apps:jvm:printAppVersion --platform=web >> "$GITHUB_OUTPUT"
# then, for the image: MYAPP_BUILD_VERSION=${{ steps.version.outputs.name }}
#                      MYAPP_BUILD_VERSION_CODE=${{ steps.version.outputs.code }}
```

## Without a tag, or a tag the code can't hold

Android release builds with the release switch fail in each case below, as above. Desktop and web resolve their version on every build, dev
builds included, so they never fail on it; the build logs one warning saying why instead:

| Case | Name | Code | Package version |
|---|---|---|---|
| No tag reachable (no tags, a shallow clone, no `.git`) | `0.0.0` | 0 | `1.0.0` |
| The layout can't pack the tag (100+ commits past it, an unknown label, a minor or patch of 10+) | `<tag>.<commits>` | 0 | the tag's numbers |
| The tag doesn't read as `<major>[.<minor>[.<patch>]][-<label>]` (`v1.2`, `prerelease`) | `<tag>.<commits>` | 0 | `1.0.0` |

On the desktop and the web, a version or version code override replaces the build info's value and silences its
warning.

## The helpers

The pieces are public in `net.sigmabeta.sage.plugins.versioning` for an app that needs to go its own way (apply
`sage.app.versioning` to see them from a build script): `VersionLayout` with `PrereleaseTier`, `BranchRules`,
`TagParsing` (`Lenient`, or `Strict`, which fails on a tag that isn't `<major>.<minor>.<patch>[-suffix]`) and
`CommitCounting` (`FromLatestTag`, or `FromLineStart`, which counts from the first tag of the release line so a
pre-release tag can't lower the code), and `AppVersioning.versionCode` / `versionName` for an `appVersioning { }`
block. Build a custom layout inside the `overrideVersionCode` lambda: one built at script level makes the lambda capture
the whole script, which the configuration cache can't serialize.
