#!/usr/bin/env bash
#
# gen-download-page-test.sh — tests for scripts/gen-download-page.sh through the app entry point
# (scripts/templates/dev-entry-point.sh) against a stub `gh` and fixture release JSON: the page's
# Google Play block, Stable and Nightly tabs, each platform's links, what it says when a release,
# the nightly, or only a release's assets are missing, and the strict .sage/download-page.conf.
# No network, no build, no GitHub token.
#
# Each case runs a scratch app whose scripts/ci/gen-download-page.sh is the real entry-point
# template and whose sage/ is a link to the SAGE checkout under test. The stub applies the script's
# own --jq filter to the fixture, so a filter that stops matching the API's shape fails here. A
# missing fixture is a 404 the way `gh api` reports one: the JSON body on stdout, exit 1 — the case
# the script has to drop rather than read as a release.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/gen-download-page-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
SAGE_ROOT="$(cd "$SCRIPTS/.." && pwd)"
SCRIPT="$SCRIPTS/gen-download-page.sh"
TEMPLATE="$SCRIPTS/templates/dev-entry-point.sh"
FIXTURES="$HERE/fixtures/download-page"
REPO_SLUG="owner/name"
RELEASES="https://github.com/$REPO_SLUG/releases"

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"
trap '/bin/rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"
mkdir -p "$HOME"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE GH_REPO DOWNLOAD_REPO DOWNLOAD_BUILD_PAGE DOWNLOAD_PLAY_ID

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }
assert_rc() { assert_eq "$1: exit code" "$2" "$RC"; }
assert_order() { # assert_order <label> <text> <first> <second>
  local a b
  a="$(printf '%s\n' "$2" | grep -nF -- "$3" | head -n 1 | cut -d: -f1)"
  b="$(printf '%s\n' "$2" | grep -nF -- "$4" | head -n 1 | cut -d: -f1)"
  if [ -n "$a" ] && [ -n "$b" ] && [ "$a" -lt "$b" ]; then ok; else bad "$1: expected '$3' before '$4'"; fi
}

fatal() { echo "FATAL: $*" >&2; exit 1; }
[ -f "$SCRIPT" ] || fatal "script not found: $SCRIPT"
[ -f "$TEMPLATE" ] || fatal "entry-point template not found: $TEMPLATE"
command -v jq >/dev/null 2>&1 || fatal "jq is required: the stub gh applies the script's --jq filter to the fixtures"

mkdir -p "$TMP/bin"
cat >"$TMP/bin/gh" <<'STUB'
#!/usr/bin/env bash
path=""
filter="."
while [ $# -gt 0 ]; do
  case "$1" in
    api) shift ;;
    --jq) filter="$2"; shift 2 ;;
    *) path="$1"; shift ;;
  esac
done
[ -z "${STUB_GH_LOG:-}" ] || printf '%s\n' "$path" >>"$STUB_GH_LOG"
file="$STUB_FIXTURES/${path##*/}.json"
# A 404 as gh does it: the JSON body on stdout, a non-zero status, nothing on stderr. A reader that
# keeps stdout after a failure therefore keeps this body, not an empty tag.
[ -f "$file" ] || { echo '{"message":"Not Found","documentation_url":"https://docs.github.com/rest/releases/releases#get-a-release","status":"404"}'; exit 1; }
jq -r "$filter" "$file"
STUB
chmod +x "$TMP/bin/gh"

# write_conf <app> [play-id]: the app's .sage/download-page.conf; quoted and commented, read-only.
write_conf() {
  local app="$1" play="${2:-}"
  {
    printf '# Download page settings for this app (sage/scripts/README.md).\n'
    printf 'DOWNLOAD_REPO="%s" # the GitHub repository\n' "$REPO_SLUG"
    printf 'DOWNLOAD_BUILD_PAGE=build.md\n'
    [ -z "$play" ] || printf 'DOWNLOAD_PLAY_ID=%s\n' "$play"
  } >"$app/.sage/download-page.conf"
}

# new_app <name> [play-id]: a scratch app with the real entry-point template, docs/build.md and a conf.
new_app() {
  local name="$1" play="${2:-}"
  APP="$TMP/apps/$name"
  mkdir -p "$APP/scripts/ci" "$APP/docs" "$APP/.sage"
  cp "$TEMPLATE" "$APP/scripts/ci/gen-download-page.sh"
  chmod +x "$APP/scripts/ci/gen-download-page.sh"
  ln -s "$SAGE_ROOT" "$APP/sage"
  printf '# Build it yourself\n' >"$APP/docs/build.md"
  git -C "$APP" init -q
  write_conf "$APP" "$play"
}

# fixtures <case> [<fixture>…]: a copy of the fixtures in $APP_TEST_CASE_FIXTURES with the named
# ones deleted, so the path they back is a 404.
fixtures() {
  local case="$1"; shift
  APP_TEST_CASE_FIXTURES="$TMP/fixtures-$case"
  /bin/rm -rf "$APP_TEST_CASE_FIXTURES"
  mkdir -p "$APP_TEST_CASE_FIXTURES"
  cp "$FIXTURES"/*.json "$APP_TEST_CASE_FIXTURES/"
  local name
  for name in "$@"; do /bin/rm -f "$APP_TEST_CASE_FIXTURES/$name.json"; done
}

# latest_tag <tag>: point releases/latest at the fixture named <tag>.
latest_tag() {
  printf '{"tag_name":"%s","name":"%s","prerelease":false}\n' "$1" "$1" >"$APP_TEST_CASE_FIXTURES/latest.json"
}

# run_page <app> [NAME=value…] [-- [arg…]]: run the entry point from the app root; sets RC, OUT, ERR.
run_page() {
  local app="$1"; shift
  local -a envs
  envs=()
  while [ $# -gt 0 ] && [ "$1" != "--" ]; do envs+=("$1"); shift; done
  if [ $# -gt 0 ]; then shift; fi
  OUT="$(cd "$app" && env STUB_FIXTURES="$APP_TEST_CASE_FIXTURES" PATH="$TMP/bin:$PATH" \
    ${envs[@]+"${envs[@]}"} /bin/bash "$app/scripts/ci/gen-download-page.sh" "$@" 2>"$TMP/err")"
  RC=$?
  ERR="$(cat "$TMP/err")"
}

# stable_tab / nightly_tab: the indented body of one tab from $OUT.
stable_tab() { printf '%s\n' "$OUT" | sed -n '/^=== "Stable"$/,/^=== "Nightly"$/p' | sed '1d;$d'; }
nightly_tab() { printf '%s\n' "$OUT" | sed -n '/^=== "Nightly"$/,/^Prefer to build from source/p' | sed '1d;$d'; }

# expect_config_error <label> <app> [<needle>…]: exit 2, nothing on stdout, the config file and each
# needle named on stderr.
expect_config_error() {
  local label="$1" app="$2"; shift 2
  run_page "$app" --
  assert_rc "$label: exit 2" 2 "$RC"
  assert_eq "$label: nothing on stdout" "" "$OUT"
  assert_contains "$label: names the config file" "$ERR" ".sage/download-page.conf"
  local n
  for n in "$@"; do assert_contains "$label: names $n" "$ERR" "$n"; done
}

# ============================================================================
# with and without Google Play
# ============================================================================
new_app with-play com.example.app
fixtures both
run_page "$APP" --
assert_rc "with play: the page is generated" 0 "$RC"
assert_eq "with play: nothing on stderr" "" "$ERR"
assert_contains "with play: the page is marked generated" "$OUT" "Generated by scripts/ci/gen-download-page.sh"
assert_contains "with play: the title" "$OUT" "# Download"
assert_contains "with play: the channel intro" "$OUT" "Pick a channel. **Stable** is the recommended build. **Nightly** is what \`main\` has tonight,"
assert_contains "with play: the releases page link" "$OUT" "[releases page]($RELEASES)"
assert_contains "with play: the Google Play heading" "$OUT" "## Google Play"
assert_contains "with play: the Play button is primary" "$OUT" \
  "](https://play.google.com/store/apps/details?id=com.example.app){ .md-button .md-button--primary }"
assert_contains "with play: the beta tip links the testing program" "$OUT" \
  "Join the [beta testing program](https://play.google.com/apps/testing/com.example.app) on Google Play."
assert_contains "with play: the direct downloads paragraph" "$OUT" \
  "The downloads below are the same app delivered by GitHub instead of Play"
assert_contains "with play: the signature error workaround" "$OUT" "fails with a signature error, uninstall the other copy first."
assert_order "with play: Play comes before the tabs" "$OUT" "## Google Play" '=== "Stable"'
assert_order "with play: the tabs have a heading of their own" "$OUT" "## Direct downloads" '=== "Stable"'
PLAY_BLOCK="$(printf '%s\n' "$OUT" | sed -n '/^## Google Play$/,/^=== "Stable"$/p')"
assert_not_contains "with play: no Build it yourself button in the Play block" "$PLAY_BLOCK" "Build it yourself"

new_app without-play
fixtures both
run_page "$APP" --
assert_rc "without play: the page is generated" 0 "$RC"
assert_not_contains "without play: no Google Play section" "$OUT" "Google Play"
assert_not_contains "without play: no Play link" "$OUT" "play.google.com"
assert_not_contains "without play: no beta tip" "$OUT" "Want new features first?"

# ============================================================================
# both channels: links for every platform, from the assets' own names
# ============================================================================
new_app both
run_page "$APP" --
assert_rc "both: the page is generated" 0 "$RC"
assert_contains "both: the stable tab is a content tab" "$OUT" '=== "Stable"'
assert_contains "both: the nightly tab is a content tab" "$OUT" '=== "Nightly"'
assert_contains "both: the stable tab names the release" "$OUT" \
  "Version **[1.2.3]($RELEASES/tag/1.2.3)**"
assert_contains "both: the universal APK is the primary button" "$OUT" \
  "]($RELEASES/download/1.2.3/example-app-1.2.3-universal.apk){ .md-button .md-button--primary }"
assert_contains "both: the Android heading is indented in the tab" "$OUT" "    ### Android"
assert_contains "both: the Android requirement is stated" "$OUT" "Android 8.0 (API 26) or newer."
assert_contains "both: the universal APK is the Build it yourself neighbour" "$OUT" \
  "    [Build it yourself](build.md){ .md-button }"
assert_contains "both: the per-ABI arm64 APK is linked" "$OUT" "example-app-1.2.3-arm64-v8a.apk"
assert_contains "both: the per-ABI x86_64 APK is linked" "$OUT" "example-app-1.2.3-x86_64.apk"
# The 1.2.3 fixture has no armeabi-v7a APK, like every release cut before that build existed.
assert_contains "both: a release without a 32-bit APK links the two it has" "$OUT" \
  "Smaller per-architecture builds: [arm64-v8a]($RELEASES/download/1.2.3/example-app-1.2.3-arm64-v8a.apk) · [x86_64]($RELEASES/download/1.2.3/example-app-1.2.3-x86_64.apk)."
assert_contains "both: the per-ABI sentence accompanies the list" "$OUT" \
  "The universal APK runs on any device; the"
assert_contains "both: the nightly's 32-bit APK is linked between the other two" "$OUT" \
  "-arm64-v8a.apk) · [armeabi-v7a (32-bit)]($RELEASES/download/nightly/example-app-nightly-261210-armeabi-v7a.apk) · [x86_64]("
assert_contains "both: the .deb is linked" "$OUT" "example-app-1.2.3-amd64.deb"
assert_contains "both: the .rpm is linked" "$OUT" "example-app-1.2.3-x86_64.rpm"
assert_contains "both: the .msi is linked" "$OUT" "example-app-1.2.3-x64.msi"
assert_contains "both: the .dmg is linked" "$OUT" "example-app-1.2.3-arm64.dmg"
assert_contains "both: the Windows heading" "$OUT" "    #### Windows"
assert_contains "both: the Linux heading" "$OUT" "    #### Linux"
assert_contains "both: the macOS heading names Apple Silicon" "$OUT" "    #### macOS (Apple Silicon)"
assert_not_contains "both: the macOS unsupported line is gone" "$OUT" "macOS is not supported"
assert_contains "both: chipbox's Windows button label" "$OUT" "Download .msi :material-download:"
assert_contains "both: chipbox's .deb button label" "$OUT" ".deb (Debian / Ubuntu) :material-download:"
assert_contains "both: chipbox's .rpm button label" "$OUT" ".rpm (Fedora / RHEL) :material-download:"
assert_contains "both: chipbox's macOS button label" "$OUT" "Download .dmg :material-download:"
assert_contains "both: the .dmg is said to be unsigned with the right-click workaround" "$OUT" \
  "The .dmg is unsigned, so Gatekeeper warns on the first open: right-click then **Open**, or"
assert_contains "both: the stable xattr path names the app bundle" "$OUT" \
  "xattr -dr com.apple.quarantine /Applications/example-app.app"
assert_not_contains "both: the R8 mapping is never a platform link" "$OUT" "mapping.txt.gz"
assert_contains "both: the nightly tab names its tag" "$OUT" "Version **[nightly]($RELEASES/tag/nightly)**"
assert_contains "both: the nightly APK is linked" "$OUT" \
  "example-app-nightly-261210-universal.apk"
assert_contains "both: the nightly's desktop installers carry its name" "$OUT" \
  "example-app-nightly-261210-x64.msi"
assert_contains "both: the nightly xattr path names the nightly app bundle" "$OUT" \
  "xattr -dr com.apple.quarantine /Applications/example-app-nightly.app"
assert_contains "both: Linux packages use the system Java runtime" "$OUT" \
  "Linux packages use Java 25 or newer from the system"
assert_contains "both: Windows and macOS bundle a Java runtime" "$OUT" \
  "Windows and macOS installers bundle a Java runtime."
assert_not_contains "both: the page no longer claims every installer bundles Java" "$OUT" \
  "Self-contained installers with a bundled Java runtime"
assert_contains "both: the closing build-from-source line" "$OUT" \
  "Prefer to build from source? See **[Build from source](build.md)**."
assert_not_contains "both: the closing line is not indented" "$OUT" "    Prefer to build from source?"
assert_not_contains "both: nothing says a channel is missing" "$OUT" "yet"

# ============================================================================
# per-ABI APKs: absent, no universal, no APK at all, no desktop installers
# ============================================================================
new_app universal-only
fixtures universal-only latest
latest_tag universal-only
run_page "$APP" --
assert_rc "no per-ABI: the page is generated" 0 "$RC"
STABLE="$(stable_tab)"
assert_contains "no per-ABI: the universal APK is still primary" "$STABLE" \
  "]($RELEASES/download/universal-only/example-app-2.0.1-universal.apk){ .md-button .md-button--primary }"
assert_not_contains "no per-ABI: no per-architecture sentence" "$STABLE" "per-architecture builds are smaller"
assert_not_contains "no per-ABI: no per-architecture list" "$STABLE" "Smaller per-architecture builds"
assert_not_contains "no per-ABI: no No APK claim" "$STABLE" "No APK in this release"
assert_contains "no desktop: says there is no installer" "$STABLE" "No desktop installer in this release."
assert_not_contains "no desktop: no Java runtime paragraph" "$STABLE" "Windows and macOS installers bundle a Java runtime"
assert_not_contains "no desktop: no Windows heading" "$STABLE" "#### Windows"
assert_not_contains "no desktop: no Linux heading" "$STABLE" "#### Linux"
assert_not_contains "no desktop: no macOS heading" "$STABLE" "#### macOS"

new_app no-universal
fixtures no-universal latest
latest_tag no-universal
run_page "$APP" --
assert_rc "no universal: the page is generated" 0 "$RC"
STABLE="$(stable_tab)"
assert_not_contains "no universal: no universal button" "$STABLE" "Download APK (universal)"
assert_not_contains "no universal: never claims No APK" "$STABLE" "No APK in this release"
assert_contains "no universal: the arm64 APK still shows" "$STABLE" "example-app-2.0.0-arm64-v8a.apk"
assert_contains "no universal: the x86_64 APK still shows" "$STABLE" "example-app-2.0.0-x86_64.apk"
assert_not_contains "no universal: nothing claims a universal APK" "$STABLE" "The universal APK runs on any device"
assert_contains "no universal: the per-ABI list is present" "$STABLE" \
  "Smaller per-architecture builds: [arm64-v8a]($RELEASES/download/no-universal/example-app-2.0.0-arm64-v8a.apk) · [x86_64]($RELEASES/download/no-universal/example-app-2.0.0-x86_64.apk)."
assert_contains "no universal: the Android requirement is still stated" "$STABLE" "Android 8.0 (API 26) or newer."
assert_contains "no universal: Build it yourself still shows" "$STABLE" "[Build it yourself](build.md){ .md-button }"
assert_contains "no universal: no desktop installer message" "$STABLE" "No desktop installer in this release."

new_app no-apk
fixtures no-apk latest
latest_tag no-apk
run_page "$APP" --
assert_rc "no APK: the page is generated" 0 "$RC"
STABLE="$(stable_tab)"
assert_contains "no APK: says the release has none" "$STABLE" "No APK in this release."
assert_not_contains "no APK: no universal button" "$STABLE" "Download APK (universal)"
assert_contains "no APK: Build it yourself still shows" "$STABLE" "[Build it yourself](build.md){ .md-button }"
assert_not_contains "no APK: per-architecture sentence is omitted" "$STABLE" "per-architecture builds are smaller"
assert_contains "no APK: the desktop installer still renders" "$STABLE" "example-app-2.0.2-x64.msi"
assert_contains "no APK: Windows still renders" "$STABLE" "#### Windows"
assert_not_contains "no APK: no Linux heading" "$STABLE" "#### Linux"
assert_not_contains "no APK: no macOS heading" "$STABLE" "#### macOS"

new_app rpm-only
fixtures rpm-only latest
latest_tag rpm-only
run_page "$APP" --
assert_rc "rpm only: the page is generated" 0 "$RC"
STABLE="$(stable_tab)"
assert_contains "rpm only: the Linux heading" "$STABLE" "#### Linux"
assert_not_contains "rpm only: no Windows heading" "$STABLE" "#### Windows"
assert_not_contains "rpm only: no macOS heading" "$STABLE" "#### macOS"
assert_not_contains "rpm only: no .deb button" "$STABLE" ".deb (Debian / Ubuntu)"
assert_contains "rpm only: the first Linux button is primary" "$STABLE" \
  "]($RELEASES/download/rpm-only/example-app-2.0.3-x86_64.rpm){ .md-button .md-button--primary }"

# ============================================================================
# missing channels and a 404 from gh
# ============================================================================
new_app no-stable
fixtures no-stable latest
run_page "$APP" --
assert_rc "no stable: the page is still generated" 0 "$RC"
assert_contains "no stable: the tab says so" "$OUT" "No release yet"
assert_contains "no stable: the nightly is still linked" "$OUT" "example-app-nightly-261210-arm64.dmg"

new_app no-nightly
fixtures no-nightly nightly
run_page "$APP" --
assert_rc "no nightly: the page is still generated" 0 "$RC"
assert_contains "no nightly: the tab says so" "$OUT" "No nightly yet"
assert_contains "no nightly: the release is still linked" "$OUT" "example-app-1.2.3-universal.apk"

new_app no-both
fixtures nothing latest nightly
run_page "$APP" --
assert_rc "nothing published: the page is still generated" 0 "$RC"
assert_contains "nothing published: the stable tab says so" "$OUT" "No release yet"
assert_contains "nothing published: the nightly tab says so" "$OUT" "No nightly yet"

# releases/latest resolves (latest.json), but that release's assets call 404s. A reader that keeps
# stdout after the failure would see {"message":"Not Found"} as the asset list — and print the body
# into the page — instead of the section's "no APK" text.
new_app assets-404
fixtures assets-404 1.2.3
run_page "$APP" --
assert_rc "404: the page is still generated" 0 "$RC"
STABLE="$(stable_tab)"
assert_contains "404: the release is still named" "$STABLE" "Version **[1.2.3]($RELEASES/tag/1.2.3)**"
assert_not_contains "404: the JSON body never reaches the page" "$OUT" "Not Found"
assert_contains "404: the section says the release has no APK" "$STABLE" "No APK in this release"
assert_contains "404: the section says the release has no desktop installer" "$STABLE" "No desktop installer in this release."
assert_contains "404: the nightly is unaffected" "$OUT" "example-app-nightly-261210-universal.apk"

# ============================================================================
# GH_REPO overrides DOWNLOAD_REPO
# ============================================================================
new_app override
fixtures both
run_page "$APP" GH_REPO=other/repo --
assert_rc "override: the page is generated" 0 "$RC"
assert_contains "override: the tab links the override's repository" "$OUT" \
  "Version **[1.2.3](https://github.com/other/repo/releases/tag/1.2.3)**"
assert_contains "override: the intro links the override's repository" "$OUT" \
  "[releases page](https://github.com/other/repo/releases)"
assert_not_contains "override: links do not use the config's repository" "$OUT" "github.com/$REPO_SLUG/releases/tag"

STUB_GH_LOG="$TMP/gh-override.log"
run_page "$APP" GH_REPO=other/repo STUB_GH_LOG="$STUB_GH_LOG" -- --check
assert_rc "override check: exit 0" 0 "$RC"
assert_contains "override check: names the override's repository" "$OUT" "other/repo"
assert_eq "override check: no gh call" "" "$(cat "$STUB_GH_LOG" 2>/dev/null || true)"
/bin/rm -f "$STUB_GH_LOG"

still_has_repo_assets="$(printf '%s\n' "$OUT" | grep -c "github.com/other/repo" || true)"
[ -n "$still_has_repo_assets" ] && ok || bad "override check: expected the repo in the OK line"

# ============================================================================
# --check: validates only, never runs gh; --help; an unknown argument
# ============================================================================
new_app check
fixtures both
STUB_GH_LOG="$TMP/gh-check.log"
run_page "$APP" STUB_GH_LOG="$STUB_GH_LOG" -- --check
assert_rc "check: exit 0" 0 "$RC"
assert_eq "check: nothing on stderr" "" "$ERR"
assert_contains "check: prints an OK line" "$OUT" "OK"
assert_contains "check: names the repository" "$OUT" "$REPO_SLUG"
assert_contains "check: names the build page" "$OUT" "docs/build.md"
assert_eq "check: one line" 1 "$(printf '%s\n' "$OUT" | wc -l | tr -d ' ')"
assert_eq "check: never runs gh" "" "$(cat "$STUB_GH_LOG" 2>/dev/null || true)"

run_page "$APP" STUB_GH_LOG="$STUB_GH_LOG" -- --help
assert_rc "help: exit 0" 0 "$RC"
assert_eq "help: nothing on stderr" "" "$ERR"
assert_contains "help: prints the usage" "$OUT" "Usage: gen-download-page.sh"
assert_eq "help: never runs gh" "" "$(cat "$STUB_GH_LOG" 2>/dev/null || true)"

run_page "$APP" -- --bogus
assert_rc "unknown argument: exit 2" 2 "$RC"
assert_eq "unknown argument: nothing on stdout" "" "$OUT"
assert_contains "unknown argument: names it" "$ERR" "unknown argument: --bogus"
/bin/rm -f "$STUB_GH_LOG"

# ============================================================================
# strict .sage/download-page.conf: each error exits 2, nothing on stdout
# ============================================================================
new_app err-missing-file
/bin/rm -f "$APP/.sage/download-page.conf"
expect_config_error "missing file" "$APP" "not found"

new_app err-unknown-key
printf 'DOWNLOAD_BOGUS=1\n' >>"$APP/.sage/download-page.conf"
expect_config_error "unknown key" "$APP" "DOWNLOAD_BOGUS"

new_app err-malformed
printf 'this is not a setting\n' >>"$APP/.sage/download-page.conf"
expect_config_error "malformed line" "$APP" "malformed line"

new_app err-no-repo
printf 'DOWNLOAD_BUILD_PAGE=build.md\n' >"$APP/.sage/download-page.conf"
expect_config_error "missing DOWNLOAD_REPO" "$APP" "DOWNLOAD_REPO"

new_app err-no-build-page-key
printf 'DOWNLOAD_REPO=owner/name\n' >"$APP/.sage/download-page.conf"
expect_config_error "missing DOWNLOAD_BUILD_PAGE" "$APP" "DOWNLOAD_BUILD_PAGE"

new_app err-bad-repo
printf 'DOWNLOAD_REPO=not-a-repo\nDOWNLOAD_BUILD_PAGE=build.md\n' >"$APP/.sage/download-page.conf"
expect_config_error "bad DOWNLOAD_REPO" "$APP" "DOWNLOAD_REPO"

new_app err-bad-repo-extra
printf 'DOWNLOAD_REPO=a/b/c\nDOWNLOAD_BUILD_PAGE=build.md\n' >"$APP/.sage/download-page.conf"
expect_config_error "bad DOWNLOAD_REPO with two slashes" "$APP" "DOWNLOAD_REPO"

new_app err-bad-build-page
printf 'DOWNLOAD_REPO=owner/name\nDOWNLOAD_BUILD_PAGE=../build.md\n' >"$APP/.sage/download-page.conf"
expect_config_error "bad DOWNLOAD_BUILD_PAGE" "$APP" "DOWNLOAD_BUILD_PAGE"

new_app err-build-page-missing
printf 'DOWNLOAD_REPO=owner/name\nDOWNLOAD_BUILD_PAGE=missing.md\n' >"$APP/.sage/download-page.conf"
expect_config_error "missing DOWNLOAD_BUILD_PAGE file" "$APP" "DOWNLOAD_BUILD_PAGE"

new_app err-bad-play
printf 'DOWNLOAD_REPO=owner/name\nDOWNLOAD_BUILD_PAGE=build.md\nDOWNLOAD_PLAY_ID=not-an-id\n' >"$APP/.sage/download-page.conf"
expect_config_error "bad DOWNLOAD_PLAY_ID" "$APP" "DOWNLOAD_PLAY_ID"

new_app err-bad-gh-repo
run_page "$APP" GH_REPO=not-a-repo --
assert_rc "bad GH_REPO: exit 2" 2 "$RC"
assert_eq "bad GH_REPO: nothing on stdout" "" "$OUT"
assert_contains "bad GH_REPO: names GH_REPO" "$ERR" "GH_REPO"

# --check reports config errors too, still with nothing on stdout.
new_app err-check
printf 'DOWNLOAD_REPO=not-a-repo\nDOWNLOAD_BUILD_PAGE=build.md\n' >"$APP/.sage/download-page.conf"
run_page "$APP" -- --check
assert_rc "check bad config: exit 2" 2 "$RC"
assert_eq "check bad config: nothing on stdout" "" "$OUT"
assert_contains "check bad config: names the key" "$ERR" "DOWNLOAD_REPO"

# The config is read, never executed.
new_app err-read-only
printf 'DOWNLOAD_BUILD_PAGE=$(touch %s/pwned)\n' "$TMP" >>"$APP/.sage/download-page.conf"
/bin/rm -f "$TMP/pwned"
run_page "$APP" -- --check
assert_rc "config is not executed: exit 2 (bad value)" 2 "$RC"
if [ -e "$TMP/pwned" ]; then bad "config is not executed: command ran"; else ok; fi

echo "gen-download-page-test: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
