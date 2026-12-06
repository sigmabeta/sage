# Shared CI

Two pieces an app's workflows can call instead of repeating the same steps:

| Piece | Path | What it does |
| --- | --- | --- |
| Setup action | `.github/actions/setup` | Checkout (optional), Java, Android SDK packages (optional), the build-cache credentials, Gradle. |
| Static-analysis workflow | `.github/workflows/static-analysis.yml` | The setup above, then a caller-chosen Gradle command, optional scripts around it, and a report upload. |

SAGE's own `ci.yml` uses the setup action by local path, so every CI run here exercises it.
`scripts/tests/ci-actions-test.sh` checks the structure of all three files (it runs in `scripts/verify.sh`).

## Who checks out

The setup action does, by default. A remote reference (`uses: <owner>/sage/.github/actions/setup@v1`)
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

Setup action, from an app:

```yaml
jobs:
  build:
    runs-on: ubuntu-latest
    permissions:
      contents: read
    steps:
      - uses: <owner>/sage/.github/actions/setup@v1
        with:
          submodules: recursive
          fetch-depth: '0'
          android-packages: 'platform-tools platforms;android-37.0 build-tools;37.0.0'
          cache-user: ${{ secrets.<name> }}
          cache-password: ${{ secrets.<name> }}
      - run: ./gradlew test
```

Static-analysis workflow, from an app:

```yaml
jobs:
  static-analysis:
    permissions:
      contents: read
    uses: <owner>/sage/.github/workflows/static-analysis.yml@v1
    with:
      submodules: recursive
      fetch-depth: '0'
      gradle-args: '--continue --build-cache --no-daemon --max-workers=2'
    secrets:
      cache-user: ${{ secrets.<name> }}
      cache-password: ${{ secrets.<name> }}
```

Concurrency groups stay in the app's own workflow; the shared workflow sets none. The calling job
must set `permissions` itself, since a job that omits it gets the repository's default token
permissions. Secrets are listed one by one. Do not use `secrets: inherit`: it hands the called
workflow every secret the caller has.

### Inputs

Both take the same settings. The setup action's names are the workflow's with the same defaults.

| Input | Default | For |
| --- | --- | --- |
| `submodules` | `false` | `false`, `true` or `recursive`. |
| `fetch-depth` | `1` | `0` for full history and tags (version names from `git describe`). |
| `lfs` | `false` | `true` when goldens or other files are in Git LFS. |
| `java-version`, `java-distribution` | `21`, `temurin` | |
| `android-packages` | empty | Space-separated SDK packages. Empty skips the SDK step. Always give the list: the installer's own default asks for a package Google removed. |
| `cache-user`, `cache-password` | empty | Remote build-cache credentials. Empty (a fork's pull request) leaves the cache read-only. |
| `cache-user-var`, `cache-password-var` | `GRADLE_CACHE_USER`, `GRADLE_CACHE_PASSWORD` | The environment variables the app's build reads them from. |
| `env` | empty | Extra environment, one `NAME=value` per line. Not for secrets. |
| `maven-mirror` | `https://maven-central.storage-download.googleapis.com/maven2/` | A Maven Central mirror that every Gradle build in the job (root, included, plugin-management and buildscript classpaths) tries before Maven Central, which stays the fallback; it is also tried before the Gradle Plugin Portal, including the implicit one a build without plugin repositories uses, since the portal redirects Maven-Central-hosted artifacts to Maven Central. Hosted-runner IPs are rate-limited by Maven Central (`429 Too Many Requests`). `''` turns it off. Needs `https://`. The workflow carries an inlined copy of the action's init script (`maven-central-mirror.init.gradle`), since it cannot read the action's directory; `ci-actions-test.sh` fails if the copies differ. |
| `checkout`, `ref`, `gradle` | `true`, empty, `true` | Setup action only: skip checkout, check out another ref, skip the Gradle step. |
| `tasks`, `gradle-args` | `ktlintCheck detekt`, `--continue --build-cache --no-daemon --max-workers=2` | Workflow only. Split on spaces and run as `./gradlew $tasks $gradle-args`. |
| `pre-script`, `post-script` | empty | Workflow only. Bash run before and after Gradle, for an app's own checks. They are code from the caller's own file. |
| `report-name`, `report-path`, `if-no-files-found` | `static-analysis-reports`, `**/build/reports/**`, `warn` | Workflow only. Uploaded on success and failure. |

In the workflow, `cache-user` and `cache-password` are secrets (optional), not inputs.

Every `run:` here takes its inputs through `env:` and reads shell variables. No `${{ }}` expression
is written into a script, so an input cannot become shell. Cache values are masked in logs and
written to the environment with a fresh delimiter, so a value with a newline cannot add variables.

## What differs between apps

Every app's setup is checkout, Java 21 (temurin) and Gradle, but the apps disagree on: whether
submodules, full history or LFS are fetched; which Android SDK packages are installed, if any;
whether Gradle's setup step runs at all; whether remote build-cache credentials are passed;
the concurrency group; declared token permissions; and the Gradle flags. Each is an input here.
Where an app has no concurrency group, default fetch depth or undeclared permissions, the shared
pieces do not choose for it; its own adoption does.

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
