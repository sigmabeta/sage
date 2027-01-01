# Releasing a SAGE app

Every SAGE app releases the same way: one development branch, one release branch whose commits mirror
it, a strict `X.Y.Z` tag on each release commit, and reusable workflows that publish, promote and
build nightlies. The pieces are one script,
[`scripts/release/cut-release.sh`](../scripts/release/cut-release.sh), and five reusable workflows in
[`.github/workflows`](../.github/workflows), all described below.

How a version name and code are read from the tag is [App versioning](app-versioning.md)'s job; this
document is about producing the tag and publishing what it points at.

## The branches

| Branch | Holds | Written by |
|---|---|---|
| `main` | All development. The only branch anyone commits to. | People, through pull requests. |
| `release` | One commit per release. Each commit's tree is exactly `main`'s tree at the released commit, and its message carries a `Source-Commit: <full sha>` trailer. | `cut-release.sh` only. |

A release commit is made with `git commit-tree` from the source commit's tree, with the previous
release commit as its parent. It is never a merge and never a rebase, so it cannot conflict, and a
release's contents are provably the ones CI passed on `main`. `git log release` is the release list;
`git log --format=%T release` shows the trees.

`release` is never checked out to work in, and the script refuses if it is checked out in any worktree.
A repository that needs the released code checked out (a build host, say) uses a worktree, then
removes it before the next release.

**Retired:** `beta`, `release/<maj>.<min>` and `master`. Two branches for two phases of one build is
what Play tracks already do, and a per-line release branch turns the release branch into a second
development line. `main`, plus a release branch that squashes each release, is the whole model.

## The tags

A release tag is strict `X.Y.Z` on the release commit itself: no `v`, no `-beta02`, no
`3.1` shorthand. The beta *track* on Play is the pre-release, so the tag never needs to say so. A
release build's commits-since-tag is therefore always 0.

- **The first release is `1.0.0`, never `0.x`.** A major of 0 packages on the desktop as 1
  (`0.2.0` becomes `1.2.0`, because macOS refuses a package version whose major is 0), so the
  first real `1.x` release would install as a downgrade, which dpkg and MSI refuse. The script
  refuses a `0.x` version. A tag already published as `0.x` still builds and can be rebuilt.
- **Minor and patch are one digit each**, because the standard version code packs them that way and
  published codes depend on it. `1.10.0` is refused; bump to `2.0.0`. `1.2.10` is refused; bump to
  `1.3.0`. The major is not limited.
- **No leading zero in a component.** `1.02.3` would pack to the same code as `1.2.3`, so two tags
  would name one release; it is refused.
- **Versions only go up.** The script refuses a version that is not greater (by `sort -V`) than every
  existing version-like tag, compared by its numeric `X.Y.Z` prefix and not by its label. A legacy
  pre-release tag such as `3.1.0-beta05` therefore sets the floor at `3.1.0`: 3.1.0 itself is the
  next step up (the final release outranks its pre-release), and 3.0.9 is refused, because it would
  ship below what Play already has.
- **No tag is ever moved or deleted.** A release is a record.
- `nightly` is not a version: it is a rolling prerelease (see [Nightlies](#nightlies)) and the
  versioning code ignores it.

A tag is spent the moment it is pushed. The pipeline never re-creates or moves one — deleting and
re-pushing is exactly what the no-move rule forbids — so a cut that fails after its tag exists costs
that version, and the retry is the next version. A **forced nightly** (see [Nightlies](#nightlies))
rehearses part of the release: the build, the artifact upload and publishing, and the site dispatch,
all on a name that is free to move. It does not rehearse the release-only steps — the `SAGE_RELEASE`
tag version, `release-publish.yml`'s tag and trailer check, and the Play upload — so those first run
on the tag itself.

A failed run may be re-run under the same tag only when what failed is infrastructure: a hosted runner
that never started, a job cancelled before it began. The commit and the release are unchanged, so the
rerun publishes the same thing. Anything else is a failure of the code or the build: the fix goes on
`main`, and the next version carries it. A rerun of a real failure only repeats it.

## Cutting a release

### From GitHub Actions

An app with GitHub Actions runs its own thin caller of `release-cut.yml` by hand. It needs an
`actions: read` permission for the CI check and `contents: write` for the push:

```yaml
name: Cut a release

on:
  workflow_dispatch:
    inputs:
      version:
        description: The X.Y.Z version to release
        required: true

permissions:
  contents: write
  actions: read

jobs:
  cut:
    uses: sigmabeta/sage/.github/workflows/release-cut.yml@v15
    with:
      version: ${{ inputs.version }}
    secrets:
      release-deploy-key: ${{ secrets.RELEASE_DEPLOY_KEY }}
```

The workflow checks out with the deploy key, then fetches the `sage/` submodule over https: an app
points at SAGE as `git@github.com:sigmabeta/sage.git`, and a deploy key opens only its own
repository. It refuses unless the source commit has a successful run of `ci.yml` (the `ci-workflow`
input names another workflow), then runs

```sh
sage/scripts/release/cut-release.sh --push --source <source-sha> <version>
```

with a bot git identity, and pushes `release` and the tag in one `--atomic` push. It exposes the
script's `version`, `release-commit` and `source-commit` lines as workflow outputs.

Pass `adopt-existing-release: true` for the one first cut of an app whose `release` branch predates
the script; it adds `--adopt-existing-release`. Every later cut runs on the deploy key alone, so the
`release` ruleset needs no bypass. Older setups fail in two different places: calling
`release-cut.yml` before v14 with the input fails when GitHub validates the call, because the input
is not defined there, and the run never reaches the cut — bump the reference rather than re-run;
leaving the input off while the `release` tip has no `Source-Commit` trailer reaches the script
without the flag, and the first cut stops on the [hand-edit guard](#the-hand-edit-guard).

The push goes over the deploy key on purpose: **a push made with `GITHUB_TOKEN` does not start another
workflow**, so the tag-triggered release workflow would never run. The tag push is what does the
publishing.

The release is cut from the commit CI passed, not from wherever `main` is when the build starts. If
`main` moves in between, the release is that commit and the next release picks up the rest.

### From a checkout, for an app hosted outside GitHub

The same script runs by hand from the app root. An app includes SAGE as the `sage/` submodule:

```sh
./sage/scripts/release/cut-release.sh --push 1.2.3
```

| Option | Means |
|---|---|
| `--remote <name>` | The remote to fetch, check and push (default `origin`). |
| `--source <ref>` | What to release (default `<remote>/main`, or `main` in a repository with no remote). |
| `--push` | Push the branch and the tag, atomically. Without it the script prints the `git push` to run and pushes nothing. |
| `--adopt-existing-release` | Skip the hand-edit guard, once, for a release branch that predates this script (see [Migrating](#migrating-from-beta)). |
| `-h`, `--help` | The usage text. |

It prints `version=…`, `release-commit=…` and `source-commit=…` on stdout and everything meant for a
person on stderr, so a workflow can append it to `$GITHUB_OUTPUT`.

The script fetches the remote with tags first, so the checks see the tags that exist, and it reads the
release tip from `<remote>/release` when there is one, else local `release`. A first release says so
and has no parent.

### The hand-edit guard

Before cutting, the script reads the release tip's `Source-Commit` trailer and compares that commit's
tree with the tip's tree. A tip without the trailer, or with a tree that differs, was edited on
`release` directly, and the release stops being reproducible from `main`:

```
error: release was edited by hand; releases are cut only from main
```

The fix is to land the change on `main` and cut the next version from there. There is no supported
way to release a tree `main` never had: that is what the guard is for.

## What the tag workflow does

The app's release workflow runs on a strict version tag and owns everything that is specific to the
app. It must:

1. build once, with `SAGE_RELEASE: 'true'` at the top level, so the build takes the git version. An
   Android release build without it fails on a tag rather than ship `0.0.0-dev` (see
   [App versioning](app-versioning.md#android));
2. upload the outputs as artifacts named `release-*`;
3. call `release-publish.yml`, which checks the tag and creates the GitHub release from those
   artifacts;
4. for a Play app, upload the bundle from the same build to the **beta** track, and stop there;
5. for a Pages app, dispatch the site build.

Every job that ships something waits for the tag check: the Play upload and the Pages dispatch both
have `needs: publish`. A tag pushed by hand onto a commit that is not a release commit then fails
before a byte reaches Play or the site.

A minimal workflow:

```yaml
name: Release

on:
  push:
    tags: ['[0-9]+.[0-9]+.[0-9]+']

env:
  SAGE_RELEASE: 'true'

permissions:
  contents: read

jobs:
  build:
    runs-on: ubuntu-latest
    permissions:
      contents: read
    steps:
      - uses: sigmabeta/sage/.github/actions/setup@v15
        with:
          cache-url: ${{ vars.GRADLE_CACHE_URL }}
      - run: ./gradlew :apps:android:collectReleaseApks :apps:desktop:packageReleaseDistributionForCurrentOS
      - uses: actions/upload-artifact@v4
        with:
          name: release-apks
          path: apps/android/build/outputs/release-apks/

  publish:
    needs: build
    permissions:
      contents: write
      actions: read
    uses: sigmabeta/sage/.github/workflows/release-publish.yml@v15
    with:
      artifact-pattern: 'release-*'

  play:
    needs: publish
    runs-on: ubuntu-latest
    permissions:
      contents: read
    steps:
      - uses: sigmabeta/sage/.github/actions/setup@v15
        with:
          cache-url: ${{ vars.GRADLE_CACHE_URL }}
      - run: ./gradlew :apps:android:publishReleaseBundle
        env:
          ANDROID_PUBLISHER_CREDENTIALS: ${{ secrets.PLAY_CREDENTIALS }}

  pages:
    needs: publish
    runs-on: ubuntu-latest
    permissions:
      actions: write
    steps:
      - name: Dispatch the Pages build
        env:
          GH_TOKEN: ${{ github.token }}
          GH_REPO: ${{ github.repository }}
        run: gh workflow run pages.yml
```

`release-publish.yml` refuses the tag unless all three hold:

- it is strict `X.Y.Z`;
- the tagged commit is the tip of, or on, `origin/release`;
- the commit carries a `Source-Commit` trailer.

Then it attaches the artifacts and runs `gh release create <tag> --verify-tag --generate-notes`. A tag
pushed by hand, or an old `-beta02` tag re-pushed, therefore publishes nothing.

The `tags:` filter above names digits-only components: `[0-9]` is one digit and `+` is one or more,
in GitHub's filter patterns as in globs, and `.` is literal. It still accepts a leading zero
(`1.02.3`) or a two-digit patch (`1.2.10`), which the versioning code and `release-publish.yml`
refuse, so a loose filter costs a failed run, never a wrong release.

The `pages` job is the app's own, not part of the reused workflows: a called workflow can only
narrow what its caller grants, and a job there asking for `actions: write` would fail every caller
that grants only `actions: read`, skipped or not. `gh workflow run` without `--ref` dispatches on the
default branch, which is where the site is built; naming `github.event.repository.default_branch`
would not work, because a scheduled run does not set it. See [Pages](#pages).

### Passing the Telemetry endpoint

An app that turns on [`telemetryEndpoint`](convention-plugins.md#telemetry-endpoint) sends Telemetry only from release
and nightly builds given both variables; a dev build sends nothing even with them. Set them on the Gradle step that
builds what people install, in the release workflow's `build` job and the nightly workflow's `build` job:

```yaml
      - run: ./gradlew :apps:android:collectReleaseApks
        env:
          SAGE_TELEMETRY_BUILD_URL: ${{ vars.TELEMETRY_URL }}
          SAGE_TELEMETRY_BUILD_TOKEN: ${{ secrets.TELEMETRY_TOKEN }}
```

- A Play upload that builds the bundle in its own job, as `play` does above, needs them on its Gradle step too.
- Never set them in CI, a pull request, a benchmark or a UI test job, and not in a workflow's top-level `env`, where
  every job and third-party action would see the token. Android's `debug` and `benchmark` builds stay blank even then,
  but desktop and browser builds would not.
- A repository without the variable and the secret passes two empty strings, which builds an app that sends nothing.
  With only one of them the build fails and names the missing variable.
- The shared web workflow (`web.yml`) can't carry the token. It has no secret for it, its `env` input is not for secrets,
  and it is there to check a bundle: the distribution it uploads and the image it smokes, and never pushes, send nothing.
  So a web release that reports is built in the app's own job, with both variables on the step that builds the bundle.
- A reusable build workflow takes the token under `secrets:`, never as an input, which GitHub shows in the log.

### Shrunk desktop packages

Compose's release tasks (`packageReleaseRpm`, `packageReleaseDistributionForCurrentOS`, …) shrink the app with ProGuard;
the plain ones (`packageRpm`, …) don't. The release ones write to `build/compose/binaries/main-release/` instead of
`main/`. [Convention plugins](convention-plugins.md#shrunk-release-packages) says which rules apply and how to opt out.

**Reading a stack trace.** Read it as it is. Class and method names and line numbers are the source's own, so there is
no mapping file to keep. That holds unless the app turns on obfuscation or the optimizer.

A `ClassNotFoundException`, `NoClassDefFoundError`, `NoSuchMethodError` or `UnsatisfiedLinkError` that only the shrunk app
has means that ProGuard removed something that is looked up by name. Add a `-keep` rule for it to the module's
`proguard-rules.pro`, or to SAGE's shared rules if other apps have the same library.

#### Checking a shrunk desktop app

[`check-desktop-image.sh`](../scripts/check-desktop-image.sh) starts a built app on a private virtual display with a
throwaway home, and checks its window, its log and that every class still links. It needs Linux with `Xvfb`, `python3` and
a JDK. Build both images, then compare them:

```sh
./gradlew :apps:desktop:createDistributable :apps:desktop:createReleaseDistributable
sage/scripts/check-desktop-image.sh --out build/desktop-check \
  --baseline apps/desktop/build/compose/binaries/main/app \
  --input 'click 548,173; type demo; key TAB; type secret; key ENTER; wait 4' \
  apps/desktop/build/compose/binaries/main-release/app
```

**Always give `--input` and `--baseline`.** Without them the check covers only what the first screen uses. In the sample,
leaving out the bundled SQLite's rule breaks sign-in and nothing before it: the window opens, the log is clean because the
app handles the error, and only the comparison with the unshrunk app after signing in shows it. Choose steps that reach
the app's database, network and other libraries that use reflection or native code. Take the positions from the
`window.png` of a first run without `--input`. In a text to type, write `\;` for `;` and `\\` for `\`.

**See that the steps work.** Look at `baseline-after-input.png`: it must show the screen the steps were meant to reach. If
a click misses, both apps stop at the same wrong screen, and the check passes.

The last screens must be the same up to 0.01% of the window's pixels, or 50 pixels in a small window. That allows a
blinking caret but not one short line of text. `--tolerance 0` allows nothing. A smaller difference, such as one changed
digit, can pass, so read the printed count, and `difference.png`, which shows in red what differs. End the steps on a screen
that holds still; only for an animation or a clock that you can't avoid, raise `--tolerance`, and keep it below the size
of an error message.

An app that needs a server or a test account gets a throwaway one through
`--env`, `--java-option` or `--arg`, never a real one: typed text can end up in the app's log and the screenshots.

`--help` lists the options and the exit codes. Look at the screenshots in the `--out` folder too.

### Checking a release

A green run says the jobs exited zero. It does not say the release is complete or that the site took
it, and the failure modes below all leave green jobs behind, so read the outputs:

- **The release and its assets.** `gh release view <tag> --json tagName,assets` shows the tag and what
  was attached to it. A release that exists proves only that some artifact matched:
  `release-publish.yml` fails its publish job when none does (`::error::no files matched`), so the
  quiet failure is a partial release — one platform's build produced nothing, and the release was
  created from the rest. Compare the assets with what the release should carry, the APKs, the mapping
  file and the desktop installers, one for each platform and variant the app ships.
- **The latest release.** `gh api repos/{owner}/{repo}/releases/latest --jq .tag_name` names the tag
  just cut, which is the release the site's stable download reads (see [Pages](#pages)).
- **The Play upload.** The upload log carries `Starting App Bundle upload` and its progress. A task
  line marked `NO-SOURCE` instead means Gradle found no bundle: the task succeeded, Play received
  nothing, and the beta track still has the previous build.
- **The site.** The dispatch job reports only that the build was queued. Open the run it started,
  check that its deploy succeeded, then look at the page itself (see [Pages](#pages)).

A nightly is proved the same way: its `nightly` release, one asset for each platform it builds, and
the site it links to.

## Play: beta, then promote

The beta track is the pre-release. An app uploads to beta only, from its release workflow, and
production is a separate, deliberate step:

- `play-promote.yml`, called by hand or on a schedule, or
- the Play Console's "Promote release" on the beta track.

Either way **nothing is rebuilt**. The bundle on production is byte-identical to the one testers have
been running, so promotion cannot introduce a difference no one has tested. Promotion changes the
track; it does not produce a new artifact.

```yaml
jobs:
  promote:
    permissions:
      contents: read
    uses: sigmabeta/sage/.github/workflows/play-promote.yml@v15
    with:
      release-status: inProgress
      user-fraction: '0.1'
    secrets:
      play-credentials: ${{ secrets.PLAY_CREDENTIALS }}
```

| Input | Default | Means |
|---|---|---|
| `from-track` | `beta` | The track whose bundle is promoted. |
| `to-track` | `production` | The track it is promoted to. |
| `release-status` | `completed` | `completed`, `draft`, `halted` or `inProgress`. |
| `user-fraction` | empty | A staged rollout, 0 to 1. Needs `release-status: inProgress` or `halted`; empty releases to everyone. |
| `gradle-task` | `:apps:android:promoteReleaseArtifact` | The gradle-play-publisher task, for an app that names its module differently. |

A user fraction is a staged rollout, and Play accepts one only while the release is `inProgress` or
`halted`. Asking for a fraction with the default `completed` status fails the job at once, before
Gradle runs, with a message saying so: a completed release already went to every user.

The workflow checks the app out, with the `sage/` submodule, to run the task through Gradle with the
SAGE setup action and the service-account JSON in `ANDROID_PUBLISHER_CREDENTIALS`. It builds nothing:
there is no build.

The app applies gradle-play-publisher's plugin (`com.github.triplet.play`) with its application id and
service account, because the promote task reads the bundle the Play API reports on `from-track`. It
does not read the filesystem.

## Nightlies

A nightly is for the apps with a Pages site: a build of the default branch, every night, that people
can install beside the release build and that the site links to. Apps without a site do not need one.

- **Name.** The UTC build date, `YYMMDD`: `261210`. Every job of one run reads the same date from
  `nightly-prepare.yml`; nothing reads the clock twice.
- **Separate identity.** A nightly installs beside the release and never replaces it:
  - Android: SAGE appends `.nightly` to the release variants' applicationId
    (`com.example.app.nightly`); any label or icon badge is the app's own;
  - desktop: the package name `<app>-nightly`;
  - web: `VERSION_NAME=261210`.
- **One rolling release.** Every night deletes the `nightly` GitHub prerelease, moves the `nightly`
  tag to the new commit and recreates it with the new assets. Old nightlies are not kept. The tag is
  not a version and the versioning code ignores it.
- **A short gap.** Deleting last night's release and creating tonight's are two API calls, so for a
  few seconds there is no `nightly` release and no assets: a download link taken from the previous
  night can 404 in that window and works again once the new release exists. The site build is
  dispatched after publishing, so what it renders is the new release; the gap only matters to a link
  someone already holds. Publishing a release under a temporary name and renaming it would remove the
  gap, and is not worth a second moving name.
- **Skipping.** A nightly is skipped when the `nightly` *release* exists and its tag points at the
  default branch's tip, so a quiet week builds one nightly, not seven. `force` builds anyway, which is
  the way to rehearse the build, publish and site steps before a tag is spent (see
  [The tags](#the-tags)). The release has to exist as well as the tag: a publish that failed after
  moving the tag leaves a commit with no release, and skipping on the tag alone would then skip it
  forever.

A minimal workflow:

```yaml
name: Nightly

on:
  schedule:
    - cron: '17 3 * * *'
  workflow_dispatch:
    inputs:
      force:
        type: boolean
        default: false

permissions:
  contents: read

jobs:
  prepare:
    permissions:
      contents: read
    uses: sigmabeta/sage/.github/workflows/nightly-prepare.yml@v15
    with:
      force: ${{ inputs.force || false }}

  build:
    needs: prepare
    if: needs.prepare.outputs.skip != 'true'
    runs-on: ubuntu-latest
    env:
      SAGE_NIGHTLY_DATE: ${{ needs.prepare.outputs.date }}
    steps:
      - uses: sigmabeta/sage/.github/actions/setup@v15
        with:
          ref: ${{ needs.prepare.outputs.sha }}
          cache-url: ${{ vars.GRADLE_CACHE_URL }}
      - run: ./gradlew :apps:android:collectReleaseApks
      - uses: actions/upload-artifact@v4
        with:
          name: nightly-apks
          path: apps/android/build/outputs/release-apks/

  publish:
    needs: [prepare, build]
    if: needs.prepare.outputs.skip != 'true'
    permissions:
      contents: write
      actions: read
    uses: sigmabeta/sage/.github/workflows/nightly-publish.yml@v15
    with:
      date: ${{ needs.prepare.outputs.date }}
      sha: ${{ needs.prepare.outputs.sha }}

  pages:
    needs: publish
    permissions:
      actions: write
    runs-on: ubuntu-latest
    steps:
      - name: Dispatch the Pages build
        env:
          GH_TOKEN: ${{ github.token }}
          GH_REPO: ${{ github.repository }}
        run: gh workflow run pages.yml
```

`nightly-prepare.yml` outputs `date`, `sha` (the default branch's tip) and `skip`; `nightly-publish.yml`
takes the `date` and `sha` back, attaches the `nightly-*` artifacts and replaces the release. The app
dispatches its site itself, from a job that needs `publish`; see [Pages](#pages).

### When one installer is optional

An app that builds for several platforms may want a nightly even when one of them is missing. The usual case is the
Mac installer: GitHub often has no macOS runner free, which cancels that job. A job that fails or is cancelled makes
the whole `build` fail, and `publish`, which needs it, is skipped. To publish without the optional file, decide from
the uploaded artifacts instead of from the result of `build`. In such an app `build` calls a workflow of the app's own
with one job per platform, and each job uploads its own artifact: `nightly-android`, `nightly-linux`,
`nightly-windows` and `nightly-macos` here, in place of the single `nightly-apks` above. Name the app's own artifacts
in the check. These jobs replace the ones above that follow `build`:

```yaml
  check-files:
    needs: [prepare, build]
    if: always() && needs.prepare.result == 'success' && needs.prepare.outputs.skip != 'true'
    permissions:
      actions: read
    runs-on: ubuntu-latest
    steps:
      - name: Check that every required file was built
        env:
          GH_TOKEN: ${{ github.token }}
          GH_REPO: ${{ github.repository }}
          RUN_ID: ${{ github.run_id }}
        run: |
          set -euo pipefail
          built="$(gh api --paginate "repos/$GH_REPO/actions/runs/$RUN_ID/artifacts" --jq '.artifacts[].name')"
          missing=0
          for name in nightly-android nightly-linux nightly-windows; do
            if ! grep -qxF "$name" <<<"$built"; then
              echo "::error::$name was not built, so there is no nightly tonight"
              missing=1
            fi
          done
          if ! grep -qxF nightly-macos <<<"$built"; then
            echo "::warning::The Mac installer was not built; publishing without it"
          fi
          exit "$missing"

  publish:
    needs: [prepare, check-files]
    if: always() && needs.check-files.result == 'success'
    permissions:
      contents: write
      actions: read
    uses: sigmabeta/sage/.github/workflows/nightly-publish.yml@v15
    with:
      date: ${{ needs.prepare.outputs.date }}
      sha: ${{ needs.prepare.outputs.sha }}

  pages:
    needs: publish
    if: always() && needs.publish.result == 'success'
    # permissions, runs-on and steps as above
```

- `always()` belongs on every job after `build`, not only on the first. Without it GitHub skips a job when any job
  before it in the chain failed or was cancelled, however far back, and a job cancelled for lack of a runner must not
  block publishing. Each one therefore also names the result it does need.
- `always()` also holds in a run someone cancels by hand: if every required file was already uploaded, that run still
  publishes. Cancelling is not a way to stop a nightly once its files are there.
- `check-files` lists the required artifacts by name. A required one that is missing fails the job, so nothing is
  published and last night's release stays; the optional one only leaves a warning.
- When `build` failed or was cancelled the run is marked that way even though the nightly was published. Look at the
  release, as in [Checking a release](#checking-a-release), not at the run's colour.

### Nightlies for apps hosted outside GitHub

An app without GitHub Actions, hosted on its own server, publishes its nightly with one shared
script, `sage/scripts/nightly.sh`, run once a day from its checkout (by cron, a timer or a runner).
The app commits a copy of `sage/scripts/templates/nightly-entry-point.sh` at `scripts/nightly.sh`
(the same copy-not-symlink design as the developer entry points; it runs
`sage/scripts/nightly.sh` and passes every argument), and its settings in `.sage/nightly.conf`. The
script works in the app root's existing git checkout: it runs the Gate, builds the Installables and
uploads the Nightly to the host.

`.sage/nightly.conf` is **read, not sourced** with the same syntax as `.sage/scripts.conf`
(`KEY=value` lines, values optionally in `'...'` or `"..."`, `#` comments, no expansion or command
execution). Its keys, their requiredness, the example configuration and the syntax details are in
[scripts/README.md](../scripts/README.md) (`.sage/nightly.conf`: the app's nightly settings).

A missing required key, an unknown key, a malformed line (reported with its file and line number,
without echoing the raw line, which could contain the token), a bad `NIGHTLY_INSTALLABLES` entry, a
Gradle task with no module (`collectReleaseApks`, which should be `:module:collectReleaseApks`), a
missing gate file, a bad `NIGHTLY_APP` or `NIGHTLY_HOST` shape, a `NIGHTLY_TOKEN` containing a
backslash, double quote or whitespace, or a bad Telemetry pair is a configuration error: a message
on stderr and exit 2, before anything runs or is posted. The optional `NIGHTLY_TELEMETRY_URL` and
`NIGHTLY_TELEMETRY_TOKEN` are both or neither; the URL is a full `http://` or `https://` URL
without whitespace, quotes or backslashes (kept exactly as written, not as a base URL), and the
token follows `NIGHTLY_TOKEN`'s rules. Errors name the key, never the value. `NIGHTLY_TOKEN` is
never printed, never in a process argument, and is passed to `curl` only through a private `-K`
config file; `NIGHTLY_TELEMETRY_TOKEN` is never printed and goes only into the Installable builds'
environment. The `NIGHTLY_APK_TASK` Gradle task must produce exactly two APKs directly under
`<module>/build/outputs/release-apks/`: one ending `-arm64-v8a.apk` and one ending `-x86_64.apk`,
with no universal APK. Set `sageAndroidApp { abiApks = true }` in the app module; the task builds
the plain release variant, with no flavour subdirectory such as `<variant>/`.

The flow, in order:

1. Resolve the app root and the commit (`HEAD` of the app checkout). The script never fetches or
   checks out anything.
2. Refuse a dirty working tree (untracked ignored files are fine): exit 2, before any network call.
   A Nightly publishes a commit, and a dirty tree is not that commit.
3. Read the UTC build date once, as `YYYY-MM-DD` and `YYMMDD` from the same instant.
   `SAGE_NIGHTLY_DATE` is not an input: the date is always today's UTC date.
4. `GET <host>/api/apps/<app>/last-nightly-commit` (no token). A `200` body is
   `{"commit":"<full sha>"}` or `{"commit":null}`, where the commit is a 40- or 64-character hex
   SHA. If `commit` equals `HEAD`, the last Nightly is already at that commit: print that and exit 0
   without running the Gate or building. A network error, non-200 or unparsable body exits 1
   without building and without posting a Failed Attempt.
5. Run the Gate script named by `NIGHTLY_GATE` (relative to the app root, default
   `scripts/ci/verify.sh`) from the app root **without** `SAGE_NIGHTLY_DATE`, `SAGE_TELEMETRY_BUILD_URL`
   or `SAGE_TELEMETRY_BUILD_TOKEN` exported, so it sees its ordinary dev-mode build and never the
   Telemetry endpoint. A non-zero exit reports a Failed Attempt and exits 1.
6. For each Installable listed in `NIGHTLY_INSTALLABLES`, in that order, run
   `SAGE_NIGHTLY_DATE="<YYMMDD>" ./gradlew <task>` from the app root (the variable is exported for
   that build only), with `SAGE_TELEMETRY_BUILD_URL` and `SAGE_TELEMETRY_BUILD_TOKEN` set from
   `NIGHTLY_TELEMETRY_URL` and `NIGHTLY_TELEMETRY_TOKEN` in that process's environment only. Without
   both keys the builds run with both Telemetry build variables unset, whatever the caller's
   environment holds; the Gate never sees them. The module directory is derived from the task:
   `:apps:android:collectReleaseApks` is module `apps/android`. An APK is discovered as
   `<module>/build/outputs/release-apks/*.apk` and must be exactly two files, one ending
   `-arm64-v8a.apk` and one ending `-x86_64.apk`; a missing ABI, an extra APK or a `-universal.apk`
   fails the run with a message naming what was found and saying to set `abiApks = true`. An RPM is
   discovered as `<module>/build/compose/binaries/main/rpm/*.rpm`, or `main-release/rpm/*.rpm` when
   the task is a release one such as `packageReleaseRpm`, and must match exactly one file. Files
   already there are deleted just before the build, so an older package is never uploaded.
   The APK task therefore has to produce one plain release APK per ABI directly in
   `<module>/build/outputs/release-apks/`, not in a flavour subdirectory such as `<variant>/`. A
   build or discovery failure reports a Failed Attempt and exits 1.
7. Build the changelog: when there was a previous Nightly, `git log --format=%s <previous>..<HEAD>`,
   one subject per line, newest first; otherwise it is empty. If the previous commit is unknown in
   this clone, the changelog is empty and a warning is printed. Empty lines are dropped and subjects
   are JSON-escaped.
8. Upload the Nightly (below). A `201` prints a short success line (app, date, short commit sha,
   artifacts) and exits 0.
9. On a Gate, build, discovery or upload failure, report a Failed Attempt (below) and exit 1. A
   failure to report it is a warning on stderr; the script still exits 1.

The HTTP contract, for an app `<app>` on a host `<host>`:

- **`GET <host>/api/apps/<app>/last-nightly-commit`**, no auth. Returns `200` and
  `{"commit":"<sha>"}` or `{"commit":null}`. It is the previous Nightly's commit.
- **`POST <host>/api/apps/<app>/nightlies`**, `Authorization: Bearer <token>`, multipart/form-data
  with a `metadata` part (plain form field, JSON
  `{"date":"YYYY-MM-DD","commit":"<full sha>","changelog":["subject",...]}`), file parts
  `apk-arm64-v8a` then `apk-x86_64` for an APK (never a plain `apk`) and `rpm` for an RPM, in
  configured order.
  - `201` means the Nightly is published.
  - `409` whose body's `error` is `A Nightly already exists for that date` means today's Nightly is
    already published: print that and exit 0 **without** posting a Failed Attempt. An earlier run
    that uploaded successfully is still a published Nightly even if a later step failed. Any other
    `409` (such as a date outside the retention window) is an upload failure.
  - Any other status prints the status and response body (never the token), reports a Failed Attempt
    and exits 1.
- **`POST <host>/api/apps/<app>/failed-attempts`**, `Authorization: Bearer <token>`,
  `Content-Type: application/json`, body `{"date":"YYYY-MM-DD","commit":"<full sha>"}`. Expects
  `201`. Reported at most once per run, after a Gate, build, discovery or upload failure while the
  host is reachable. Not reported when `last-nightly-commit` is unreachable, and not on a duplicate
  date.

**No early date check.** There is no "today's date already has a Nightly" call before the Gate: a
Failed Attempt is stored per date and must not be mistaken for tonight's Nightly. Only the `409`
from the upload decides that today's Nightly is already published, after the Gate and build. A
Nightly is skipped earlier only when `last-nightly-commit`'s commit is `HEAD`.

**Separate identity.** The Nightly is `<app>-nightly` (for example `example-app-nightly`) so it
installs beside the release and never replaces it, as in [Nightlies](#nightlies).

**Exit codes:** 0 published or skipped (the commit is already published, or the date's Nightly
already exists); 1 Gate, build, discovery or host failure (a Failed Attempt is reported when the
host is reachable); 2 usage, configuration, dirty tree or precondition error before work starts.

#### One-off builds

An app hosted outside GitHub can also build a commit on demand and upload it as a One-off Build. For
an app with `APK` in `NIGHTLY_INSTALLABLES`, the commit must already set `abiApks = true`:

```sh
scripts/oneoff.sh [--gate] <commit>
```

The entry point is a copy of `sage/scripts/templates/oneoff-entry-point.sh`, and the script reuses
the same `.sage/nightly.conf` (no new keys), read from the caller's app checkout. It accepts the
shared `NIGHTLY_TELEMETRY_URL` and `NIGHTLY_TELEMETRY_TOKEN` keys and validates them like
`nightly.sh`, but runs its Gate and its builds with both Telemetry build variables unset: a
One-off Build never reports Telemetry. The caller's
checkout may be dirty or on any branch and is never modified: the build happens in a detached
temporary worktree at `<commit>` inside a temp directory, with `sage/` at that commit's pinned
submodule commit borrowing objects from the main checkout's initialised `sage/`, and
`local.properties` copied from the main checkout when present. The temporary worktree is removed
on every exit. `--gate` runs `NIGHTLY_GATE` first in that worktree without `SAGE_NIGHTLY_DATE` or
the Telemetry build variables;
each Installable is built there with `SAGE_NIGHTLY_DATE` as today's UTC `YYMMDD`, located exactly
as for a Nightly, and uploaded to `POST <host>/api/apps/<app>/one-off-builds` with a `metadata`
part `{"commit":"<full sha>"}` and the same file parts as a Nightly: `apk-arm64-v8a` and `apk-x86_64` for
an APK, `rpm` for an RPM. `201` or `200`
(an existing build for the commit replaced) succeeds. One-off failures are never reported as
Nightly Failed Attempts, and nothing is ever posted to `/failed-attempts`. The 14-day retention
lives on the host, not here.

## Pages

The site is a build artifact of the app, published by a Pages workflow. It is **not** a file host:
GitHub Pages allows a 1 GB site and 100 MB per file, and the APKs are bigger than that. Instead, the
site build asks the Releases API at build time:

- `GET /repos/{owner}/{repo}/releases/latest` for the current stable release, its tag and its assets;
- the `nightly` release for the nightly build and the date it was made.

The download links point at the release assets, so the browser downloads from GitHub's release
storage, and the site itself only carries the page. There are **no bot commits** back to `release`
and no generated file to keep in sync.

The download page (`docs/download.md`) is generated by `sage/scripts/gen-download-page.sh`, run
through the app's entry point `scripts/ci/gen-download-page.sh` (a copy of
`sage/scripts/templates/dev-entry-point.sh`) before `mkdocs build`:

```yaml
      - uses: actions/checkout@v4
        with:
          submodules: true
      - name: Generate the download page
        env:
          GH_TOKEN: ${{ github.token }}
          GH_REPO: ${{ github.repository }}
        run: scripts/ci/gen-download-page.sh > docs/download.md
```

The Pages workflow must check out the `sage` submodule (`actions/checkout` with `submodules:
true`), because the entry point runs SAGE's script from it. If its `push` trigger filters
on `paths:`, list `.sage/download-page.conf` and `sage`, so a change to either rebuilds the page. The generator reads the app's settings
from `.sage/download-page.conf` at the app root (`DOWNLOAD_REPO`, `DOWNLOAD_BUILD_PAGE` and,
when the app is on Google Play, `DOWNLOAD_PLAY_ID`; see
[`scripts/README.md`](../scripts/README.md)) and needs an authenticated `gh` (the `GH_TOKEN` step
env); `--check` validates the conf without `gh` or the network. `docs/download.md` is a build
artifact: it is gitignored by the app and never committed, so the page cannot drift from the
published releases.

The site is dispatched by the app's own job, after the publish job, and never from the reusable
workflows: a called workflow can only narrow what its caller grants, and a job there asking for
`actions: write` fails every caller that grants only `actions: read`, skipped or not. The job is:

```yaml
  pages:
    needs: publish
    permissions:
      actions: write
    runs-on: ubuntu-latest
    steps:
      - name: Dispatch the Pages build
        env:
          GH_TOKEN: ${{ github.token }}
          GH_REPO: ${{ github.repository }}
        run: gh workflow run pages.yml
```

`gh workflow run` without `--ref` runs the workflow on the default branch, which is where the site is
built. Do not name the branch: `github.event.repository.default_branch` is empty in a scheduled or
dispatched run.

The dispatching job's success means the dispatch was accepted, nothing more. The build and its deploy
are a second run: whatever becomes of the deploy becomes of it there, not in the run that dispatched
it. Follow the dispatched run and then the page, as [Checking a release](#checking-a-release)
describes.

The deploy runs in the repository's `github-pages` environment, whose **deployment branch policy**
must permit the default branch, `main` (or all branches). A policy that names another branch, such as
`release`, refuses the deploy: the site keeps the previous build, and the run that dispatched it is
green either way. It is repository setup; see
[One-time setup](#one-time-setup-in-the-app-repository).

## One-time setup in the app repository

1. **The default branch is `main`.** Rename it if the app still uses `beta` or `master`, and update the
   workflows' `branches:` and any branch-name checks.
2. **Protect `release`.** A repository ruleset on `release` that blocks direct pushes, force pushes and
   deletion, with the release deploy key as a bypass actor. Nothing but the script writes the branch,
   and the ruleset is what keeps it that way.
3. **Add the release deploy key.** Generate one that is used for nothing else:

   ```sh
   ssh-keygen -t ed25519 -N '' -C sage-release -f release_deploy_key
   ```

   Add `release_deploy_key.pub` as a deploy key with write access (repository settings, "Deploy keys",
   "Allow write access"), delete both files, and store the private key as the `RELEASE_DEPLOY_KEY`
   secret. The same key is the ruleset's bypass actor: pushes made with any other credential are
   refused.
4. **Let Actions call SAGE's pieces.** Repository settings must allow actions and reusable workflows
   from outside the owner (see [CI workflows](../.github/README.md#reading-sages-actions-from-an-app)).
5. **Play apps only:** create a Google Cloud service account, give it **release** permission on the
   app in the Play Console (Administrator, or a custom role with "Release to production, exclude
   devices, and use managed publishing" and the track permissions), download its JSON key, and store
   it as the `PLAY_CREDENTIALS` secret. Upload-only permission cannot promote.
6. **Pages apps only:** enable Pages with "GitHub Actions" as the source, make sure the site workflow
   can be dispatched (`on: workflow_dispatch`), and leave the `github-pages` environment's
   **deployment branch policy** permitting the default branch, `main` (or all branches). A policy that
   names another branch refuses the deploy, and the site silently keeps its previous build; see
   [Pages](#pages).

The `RELEASE_DEPLOY_KEY` name is what the examples pass; any secret name works, passed as
`release-deploy-key`.

## Migrating from `beta`

An app that released from `beta` and per-line `release/<maj>.<min>` branches moves in this order:

1. Rename the default branch to `main` and fix the workflows that name `beta`.
2. Point the protected `release` branch at the current release commit. Its tip predates this script, so
   it has no `Source-Commit` trailer.
3. Cut the next version **once** with `adopt-existing-release`, from the app's own Cut a release
   workflow, which passes it on to `release-cut.yml`:

   ```yaml
       with:
         version: ${{ inputs.version }}
         ci-workflow: ci.yml
         adopt-existing-release: ${{ inputs.adopt-existing-release || false }}
   ```

   with the matching boolean input on the app's workflow, then

   ```sh
   gh workflow run cut-release.yml -f version=3.1.0 -f adopt-existing-release=true
   ```

   That skips the hand-edit guard for this one cut and starts the chain: every later release has a
   parent the guard can check. Do not use it routinely; a release that needs it was edited by hand.
   The cut still goes over the deploy key, so the `release` ruleset needs no bypass and the branch is
   never pushed by anything else.
4. Delete `beta` and the `release/<maj>.<min>` branches, and the workflows that targeted them.
5. Keep the old tags, but expect them to count. The script compares every tag that starts like
   `X.Y.Z` by its numeric prefix, so a legacy `3.0.1-beta02` sets the floor at `3.0.1`: the next
   release is `3.0.1` (the final release of that line) or higher, and anything below it is refused,
   because its code would ship under what Play already has. `release-publish.yml` never publishes
   one of those tags.
6. Move the Play upload to the beta track and add promotion, if the app still rebuilt for
   production.

## Known risks

- **Moving the `nightly` tag when the workflows changed.** The nightly tag is moved with the run's
  `GITHUB_TOKEN`, and GitHub refuses a token that would publish changes under `.github/workflows`
  unless the repository allows it, so a night whose commit changed the workflows may fail to move
  the tag; the job fails, the nightly is not published, and the next night tries again.
- **A Compose metrics path on an older `sage/` pin.** Build logic reaches an app through its `sage/`
  submodule, not the `vN` tag that versions the actions and workflows, so an app whose pin predates
  the opt-in still writes the Compose compiler's reports and metrics to a directory named after the
  Kotlin module. A multiplatform module's name contains a `:`, which Windows refuses as a file name,
  so a JVM compile there fails with "Invalid file path", including a desktop release build. From the
  opt-in on, the files are written only with `-Psage.compose.metrics=true`.
