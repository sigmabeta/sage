#!/usr/bin/env bash
#
# gen-download-page.sh — print an app's docs/download.md from its published GitHub releases.
#
# Usage:
#   scripts/ci/gen-download-page.sh            # the page, on stdout
#   scripts/ci/gen-download-page.sh --check    # validate the config only; no gh, no network
#   scripts/ci/gen-download-page.sh --help
#
# An app includes this script through an entry point at scripts/ci/gen-download-page.sh (a copy of
# sage/scripts/templates/dev-entry-point.sh). Its settings are in .sage/download-page.conf at the
# app root (read, never sourced; see scripts/README.md):
#
#   DOWNLOAD_REPO=owner/name                   # required; GH_REPO in the environment wins
#   DOWNLOAD_BUILD_PAGE=build.md               # required; a file name under docs/, which must exist
#   DOWNLOAD_PLAY_ID=com.example.app           # optional; set = print the Google Play block
#
# The page has two channels, each a content tab:
#   - Stable: the latest release, `GET /repos/<repo>/releases/latest`, from cut-release.yml's X.Y.Z
#             tag;
#   - Nightly: the rolling `nightly` prerelease, `GET /repos/<repo>/releases/tags/nightly`, replaced
#              every night by nightly.yml.
# A missing one is not an error — a repository that has not released yet renders "No release yet" —
# and links are built from each release's real asset names, so nothing reconstructs a file name: the
# APKs' app-versioning name is picked up as published, and a platform with no asset in that release
# is simply omitted. A 404 from `gh api` never reaches the page.
#
# Needs an authenticated `gh` (GH_TOKEN in CI) unless --check is given.
#
# Exit status: 0 the page (or --check OK) is printed; 2 usage or config error; 1 anything else.
set -euo pipefail

usage() {
  cat <<'EOF'
Usage: gen-download-page.sh [--check] [--help]

Print an app's docs/download.md from its published GitHub releases.

  --check   validate .sage/download-page.conf at the app root and exit 0; needs no gh or network
  --help    print this text

Settings in .sage/download-page.conf at the app root (read, never sourced):
  DOWNLOAD_REPO        GitHub repository as owner/name (required; GH_REPO in the environment wins)
  DOWNLOAD_BUILD_PAGE  the site's build-from-source page, a file name under docs/ such as build.md
                       (required; it must exist there)
  DOWNLOAD_PLAY_ID     applicationId on Google Play (optional; set prints the Google Play block)
EOF
}

CHECK=0
while [ $# -gt 0 ]; do
  case "$1" in
    --check) CHECK=1 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "error: unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

# ---- app root and libraries --------------------------------------------------------------------
src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
# shellcheck source=lib/app.sh
. "$HERE/lib/app.sh"

app="$(sage_app_root "$HERE")" || { echo "error: not inside a git checkout of an app" >&2; exit 2; }
app="$(cd "$app" 2>/dev/null && pwd -P)" || { echo "error: app root is not accessible" >&2; exit 2; }

# ---- config ------------------------------------------------------------------------------------
CONF="$app/.sage/download-page.conf"
DOWNLOAD_CONF_KEYS="DOWNLOAD_REPO DOWNLOAD_BUILD_PAGE DOWNLOAD_PLAY_ID"

# check_repo <value>: a GitHub repository as owner/name, nothing else.
repo_ok() {
  local val="$1" owner name
  case "$val" in */*/*) return 1 ;; esac
  case "$val" in */*) ;; *) return 1 ;; esac
  owner="${val%%/*}"
  name="${val#*/}"
  case "$owner" in ""|[-]*|*[-]) return 1 ;; esac
  case "$owner" in *[!A-Za-z0-9-]*) return 1 ;; esac
  case "$name" in ""|.|..) return 1 ;; esac
  case "$name" in *[!A-Za-z0-9._-]*) return 1 ;; esac
  return 0
}

[ -f "$CONF" ] || {
  echo "error: $CONF: config file not found (required keys: DOWNLOAD_REPO, DOWNLOAD_BUILD_PAGE)" >&2
  exit 2
}

unset DOWNLOAD_REPO DOWNLOAD_BUILD_PAGE DOWNLOAD_PLAY_ID
sage_conf_parse "$CONF" "$DOWNLOAD_CONF_KEYS" "" 1 || exit 2

if [ -z "${DOWNLOAD_REPO:-}" ]; then
  echo "error: $CONF: missing required key DOWNLOAD_REPO" >&2
  exit 2
fi
if [ -z "${DOWNLOAD_BUILD_PAGE:-}" ]; then
  echo "error: $CONF: missing required key DOWNLOAD_BUILD_PAGE" >&2
  exit 2
fi

if ! repo_ok "$DOWNLOAD_REPO"; then
  echo "error: $CONF: DOWNLOAD_REPO must be a GitHub repository as owner/name" >&2
  exit 2
fi
REPO="${GH_REPO:-$DOWNLOAD_REPO}"
if [ -n "${GH_REPO:-}" ] && ! repo_ok "$GH_REPO"; then
  echo "error: GH_REPO must be a GitHub repository as owner/name" >&2
  exit 2
fi

case "$DOWNLOAD_BUILD_PAGE" in
  ""|*/*|.|..)
    echo "error: $CONF: DOWNLOAD_BUILD_PAGE must be a file name under docs/ such as build.md" >&2
    exit 2 ;;
esac
case "$DOWNLOAD_BUILD_PAGE" in
  *[[:space:]]*)
    echo "error: $CONF: DOWNLOAD_BUILD_PAGE must not contain whitespace" >&2
    exit 2 ;;
esac
if [ ! -f "$app/docs/$DOWNLOAD_BUILD_PAGE" ]; then
  echo "error: $CONF: DOWNLOAD_BUILD_PAGE not found: docs/$DOWNLOAD_BUILD_PAGE" >&2
  exit 2
fi

if [ -n "${DOWNLOAD_PLAY_ID:-}" ]; then
  if ! printf '%s\n' "$DOWNLOAD_PLAY_ID" | grep -Eq '^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$'; then
    echo "error: $CONF: DOWNLOAD_PLAY_ID must be an Android applicationId such as com.example.app" >&2
    exit 2
  fi
fi

if [ "$CHECK" = 1 ]; then
  printf 'gen-download-page: config OK: repo %s, build page docs/%s\n' "$REPO" "$DOWNLOAD_BUILD_PAGE"
  exit 0
fi

# ---- page --------------------------------------------------------------------------------------
RELEASES="https://github.com/$REPO/releases"
BUILD_PAGE="$DOWNLOAD_BUILD_PAGE"

# tag_of <api-path>: the release's tag, or nothing when there is no such release (a 404). `gh api`
# prints a 404's JSON body to stdout and exits 1, so output is kept only when the call succeeds; the
# body would otherwise read as a release whose tag is {"message":"Not Found",…}.
tag_of() {
  local tag
  tag="$(gh api "$1" --jq '.tag_name' 2>/dev/null)" || return 0
  printf '%s\n' "$tag"
}

# assets_of <tag>: the release's asset URLs, one per line. Empty when the release has none, and empty
# when the release itself is missing, for the same reason.
assets_of() {
  local urls
  urls="$(gh api "repos/$REPO/releases/tags/$1" --jq '.assets[].browser_download_url' 2>/dev/null)" || return 0
  if [ -n "$urls" ]; then sort <<<"$urls"; fi
}

# dmg_app_name <url>: the app bundle name for the .dmg, from its file name without the version:
# example-app-1.2.3-arm64.dmg -> example-app, example-app-nightly-261210-arm64.dmg -> example-app-nightly.
dmg_app_name() {
  local base="${1##*/}"
  base="${base%.dmg}"
  base="${base%-arm64}"
  printf '%s\n' "$base" | sed 's/-[0-9][A-Za-z0-9._+-]*$//'
}

# render_channel <tag> <asset listing>: the Android + Desktop sections for one release, unindented.
render_channel() {
  local tag="$1" listing="$2"

  printf 'Version **[%s](%s/tag/%s)**. See its release page for the changelog and every asset.\n\n' \
    "$tag" "$RELEASES" "$tag"

  # The first URL whose file name matches. Every pattern is anchored on the extension, so a release
  # never picks the R8 mapping (`<app>-<version>-mapping.txt.gz`) published beside the APKs.
  pick() { grep -E "$1" <<<"$listing" | head -1 || true; }
  # button <label> <url> [extra-classes]
  button() { printf '[%s](%s){ .md-button%s }\n' "$1" "$2" "${3:-}"; }

  local apk_universal apk_arm64 apk_arm32 apk_x86 any_apk deb rpm msi dmg per_abi app_name
  apk_universal=$(pick 'universal\.apk$')
  apk_arm64=$(pick 'arm64-v8a\.apk$')
  apk_arm32=$(pick 'armeabi-v7a\.apk$')
  apk_x86=$(pick 'x86_64\.apk$')
  any_apk=$(pick '\.apk$')
  deb=$(pick '\.deb$')
  rpm=$(pick '\.rpm$')
  msi=$(pick '\.msi$')
  dmg=$(pick '\.dmg$')

  printf '### Android\n\n'
  if [ -n "$apk_universal" ] && [ -n "$apk_arm64$apk_arm32$apk_x86" ]; then
    printf 'Android 8.0 (API 26) or newer. The universal APK runs on any device; the\nper-architecture builds are smaller.\n\n'
  else
    printf 'Android 8.0 (API 26) or newer.\n\n'
  fi
  if [ -n "$apk_universal" ]; then
    button ':material-android: Download APK (universal) :material-download:' "$apk_universal" ' .md-button--primary'
  elif [ -z "$any_apk" ]; then
    printf 'No APK in this release.\n\n'
  fi
  printf '[Build it yourself](%s){ .md-button }\n' "$BUILD_PAGE"

  # A release has a build only for the ABIs it was cut with; older ones have no armeabi-v7a.
  per_abi=""
  [ -n "$apk_arm64" ] && per_abi+=" · [arm64-v8a]($apk_arm64)"
  [ -n "$apk_arm32" ] && per_abi+=" · [armeabi-v7a (32-bit)]($apk_arm32)"
  [ -n "$apk_x86" ] && per_abi+=" · [x86_64]($apk_x86)"
  if [ -n "$per_abi" ]; then
    printf '\nSmaller per-architecture builds: %s.\n' "${per_abi# · }"
  fi

  printf '\n### Desktop\n\n'
  if [ -z "$deb$rpm$msi$dmg" ]; then
    printf 'No desktop installer in this release.\n'
    return 0
  fi

  printf 'Windows and macOS installers bundle a Java runtime. Linux packages use Java 25 or newer from the system, which apt and dnf install automatically; a plain `dpkg -i` or `rpm -i` needs it already installed.\n'

  if [ -n "$msi" ]; then
    printf '\n#### Windows\n\n'
    button ':material-microsoft-windows: Download .msi :material-download:' "$msi" ' .md-button--primary'
  fi

  if [ -n "$deb" ] || [ -n "$rpm" ]; then
    printf '\n#### Linux\n\n'
    if [ -n "$deb" ]; then
      button ':material-debian: .deb (Debian / Ubuntu) :material-download:' "$deb" ' .md-button--primary'
      [ -n "$rpm" ] && button ':material-redhat: .rpm (Fedora / RHEL) :material-download:' "$rpm"
    else
      button ':material-redhat: .rpm (Fedora / RHEL) :material-download:' "$rpm" ' .md-button--primary'
    fi
  fi

  if [ -n "$dmg" ]; then
    printf '\n#### macOS (Apple Silicon)\n\n'
    app_name="$(dmg_app_name "$dmg")"
    printf 'The .dmg is unsigned, so Gatekeeper warns on the first open: right-click then **Open**, or\nrun `xattr -dr com.apple.quarantine /Applications/%s.app`.\n\n' "$app_name"
    button ':material-apple: Download .dmg :material-download:' "$dmg" ' .md-button--primary'
  fi
  return 0
}

# Tab bodies are indented four spaces (pymdownx.tabbed); blank lines stay empty.
indent() { sed 's/^\(.\)/    \1/'; }

cat <<EOF
<!-- Generated by scripts/ci/gen-download-page.sh from the GitHub releases. Do not edit by hand. -->
# Download

Pick a channel. **Stable** is the recommended build. **Nightly** is what \`main\` has tonight,
built every night; it installs beside the stable app. Older builds are on the
[releases page]($RELEASES).

EOF

if [ -n "${DOWNLOAD_PLAY_ID:-}" ]; then
  PLAY="https://play.google.com/store/apps/details?id=$DOWNLOAD_PLAY_ID"
  PLAY_BETA="https://play.google.com/apps/testing/$DOWNLOAD_PLAY_ID"
  cat <<EOF
## Google Play

Android 8.0 (API 26) or newer, on phones, tablets and foldables. Google Play is the easiest way to
install and update the app:

[:material-google-play: Get it on Google Play :material-open-in-new:]($PLAY){ .md-button .md-button--primary }

!!! tip "Want new features first?"
    Join the [beta testing program]($PLAY_BETA) on Google Play. Beta builds are each release before it
    reaches everyone and may have rough edges; you can leave the program at any time and go back to the
    stable release.

## Direct downloads

The downloads below are the same app delivered by GitHub instead of Play: for a device without
Play services, or to pin a version. If installing one over a Play-installed copy (or the reverse)
fails with a signature error, uninstall the other copy first.

EOF
fi

stable=$(tag_of "repos/$REPO/releases/latest")
printf '=== "Stable"\n\n'
if [ -n "$stable" ]; then
  render_channel "$stable" "$(assets_of "$stable")" | indent
else
  printf '    No release yet: nothing has been cut from `main`.\n'
fi
echo

nightly=$(tag_of "repos/$REPO/releases/tags/nightly")
printf '=== "Nightly"\n\n'
if [ -n "$nightly" ]; then
  render_channel "$nightly" "$(assets_of "$nightly")" | indent
else
  printf '    No nightly yet: it is built every night from `main`.\n'
fi
echo

printf 'Prefer to build from source? See **[Build from source](%s)**.\n' "$BUILD_PAGE"
