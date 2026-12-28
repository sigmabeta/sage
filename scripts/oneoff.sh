#!/usr/bin/env bash
#
# oneoff.sh — build a commit of a SAGE app in a temporary worktree and upload it as a One-off Build.
#
# Usage:
#   scripts/oneoff.sh [--gate] [-h|--help] <commit>
#
# Reads .sage/nightly.conf from the caller's app checkout (same keys and validation as nightly.sh,
# see scripts/README.md). Works from a clean or dirty checkout and from linked worktrees; never
# touches the caller's worktree, index, HEAD, branches or files. Builds in a detached temporary
# worktree at <commit> with sage/ at that commit's pinned submodule commit, borrowing objects from
# the main checkout's initialised sage/. A Gate runs there with --gate only, without
# SAGE_NIGHTLY_DATE; each Installable is built there with SAGE_NIGHTLY_DATE=<today's UTC YYMMDD>.
# For an app with APK in NIGHTLY_INSTALLABLES the commit must already set abiApks = true: an APK
# is split per ABI (arm64-v8a then x86_64) and uploaded as parts apk-arm64-v8a and apk-x86_64,
# never a plain apk.
# NIGHTLY_TELEMETRY_URL and NIGHTLY_TELEMETRY_TOKEN are accepted from the shared config, but both
# the Gate and the builds run with SAGE_TELEMETRY_BUILD_URL and SAGE_TELEMETRY_BUILD_TOKEN unset:
# a One-off Build never reports Telemetry.
# Uploads to <host>/api/apps/<app>/one-off-builds with metadata {"commit":"<full sha>"}. One-off
# failures are not Nightly Failed Attempts: nothing is ever reported to /failed-attempts.
#
# Exit status: 0 uploaded; 1 Gate/build/artifact/upload failure; 2 usage, config or precondition
# error (including a missing or unknown commit).
#
set -uo pipefail

usage() {
  cat <<'EOF'
Usage: scripts/oneoff.sh [--gate] [-h|--help] <commit>

Build a commit in a temporary detached worktree and upload it to the host as a One-off Build,
using .sage/nightly.conf at the app root. The caller's checkout is never modified. For an app with
APK in NIGHTLY_INSTALLABLES the commit must already set abiApks = true.
  --gate       run NIGHTLY_GATE in the temporary worktree before building
  <commit>     a commit in the app repo (short or full SHA, or any commit-ish)
  -h, --help   print this text

Uploads go to <host>/api/apps/<app>/one-off-builds with metadata {"commit":"<full resolved sha>"}.
For an app with APK in NIGHTLY_INSTALLABLES the commit must already set abiApks = true in
sageAndroidApp; its APK is uploaded as the parts apk-arm64-v8a then apk-x86_64, never a plain apk.
NIGHTLY_TELEMETRY_URL and NIGHTLY_TELEMETRY_TOKEN are validated from the shared config but never
passed on: the Gate and the builds run without the Telemetry build variables.
EOF
}

# ---- arguments ---------------------------------------------------------------------------------
GATE=0
COMMIT_ARG=""
while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --gate) GATE=1 ;;
    -*) echo "error: unknown option: $1" >&2; usage >&2; exit 2 ;;
    *)
      if [ -n "$COMMIT_ARG" ]; then
        echo "error: unexpected argument: $1" >&2; usage >&2; exit 2
      fi
      COMMIT_ARG="$1" ;;
  esac
  shift
done
if [ -z "$COMMIT_ARG" ]; then
  echo "error: missing commit argument" >&2; usage >&2; exit 2
fi

# ---- app root ----------------------------------------------------------------------------------
src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
# shellcheck source=lib/app.sh
. "$HERE/lib/app.sh"
# shellcheck source=lib/nightly-conf.sh
. "$HERE/lib/nightly-conf.sh"
# shellcheck source=lib/installables.sh
. "$HERE/lib/installables.sh"
# shellcheck source=worktree-lib.sh
. "$HERE/worktree-lib.sh"

app="$(sage_app_root "$HERE")" || { echo "error: not inside a git checkout of an app" >&2; exit 2; }
app="$(cd "$app" 2>/dev/null && pwd -P)" || { echo "error: app root is not accessible" >&2; exit 2; }

# ---- config ------------------------------------------------------------------------------------
CONF="$app/.sage/nightly.conf"
nightly_conf_load "$CONF" "$app" 0 || exit 2

# ---- precondition: commit, UTC date ------------------------------------------------------------
full="$(git -C "$app" rev-parse --verify --quiet "${COMMIT_ARG}^{commit}" 2>/dev/null)" \
  || { echo "error: unknown commit in $app: $COMMIT_ARG" >&2; exit 2; }
[ -n "$full" ] || { echo "error: unknown commit in $app: $COMMIT_ARG" >&2; exit 2; }

main="$(wt_main "$app")" || main=""
[ -n "$main" ] || { echo "error: cannot find the main checkout of $app" >&2; exit 2; }

today="$(date -u +%Y-%m-%d 2>/dev/null)" || { echo "error: cannot read the UTC date" >&2; exit 2; }
case "$today" in
  [0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]) ;;
  *) echo "error: date -u returned an unexpected date: $today" >&2; exit 2 ;;
esac
digits="$(printf '%s' "$today" | tr -d '-')"
yymmdd="${digits#??}"

# ---- temporary worktree and cleanup ------------------------------------------------------------
RUN_TMP="$(mktemp -d "${TMPDIR:-/tmp}/sage-oneoff.XXXXXX")" \
  || { echo "error: cannot create a temp directory" >&2; exit 2; }
WT_DIR="$RUN_TMP/worktree"

remove_worktree() {
  [ -n "${WT_DIR:-}" ] && [ -e "$WT_DIR" ] || return 0
  if ! ( cd "$HERE" && bash "$HERE/worktree-rm.sh" --force "$WT_DIR" ) >/dev/null 2>"$RUN_TMP/rm.err"; then
    echo "warning: could not remove temporary worktree $WT_DIR: $(cat "$RUN_TMP/rm.err" 2>/dev/null)" >&2
    return 1
  fi
  return 0
}

cleanup() {
  local rc=$?
  trap - EXIT INT TERM HUP
  remove_worktree || true
  [ -n "${RUN_TMP:-}" ] && rm -rf -- "$RUN_TMP"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

git -C "$app" worktree add -q --detach "$WT_DIR" "$full" \
  || { echo "error: cannot create a temporary worktree at $full" >&2; exit 2; }

if [ "$GATE" -eq 1 ] && [ ! -f "$WT_DIR/$NIGHTLY_GATE" ]; then
  echo "error: commit $full: NIGHTLY_GATE not found: $NIGHTLY_GATE" >&2
  exit 2
fi

pin="$(wt_pin "$WT_DIR" sage)"
if [ -z "$pin" ]; then
  echo "error: commit $full has no sage submodule" >&2
  exit 2
fi
if [ ! -e "$main/sage/.git" ]; then
  echo "error: submodule sage is not initialised in the main checkout ($main)" >&2
  sage_init_hint sage "$main" >&2
  exit 2
fi
gitdir="$(git -C "$WT_DIR" rev-parse --absolute-git-dir 2>/dev/null)" \
  || { echo "error: cannot find the temporary worktree's git dir" >&2; exit 2; }
wt_populate_submodule "$main" "$WT_DIR" "$gitdir" sage "$pin" || exit 2

if [ -e "$main/local.properties" ]; then
  cp -p "$main/local.properties" "$WT_DIR/local.properties" \
    || { echo "error: cannot copy local.properties from $main" >&2; exit 2; }
fi

# ---- Gate (--gate only) ------------------------------------------------------------------------
if [ "$GATE" -eq 1 ]; then
  echo "one-off: running gate $NIGHTLY_GATE"
  if [ -x "$WT_DIR/$NIGHTLY_GATE" ]; then
    ( cd "$WT_DIR" && unset SAGE_NIGHTLY_DATE SAGE_TELEMETRY_BUILD_URL SAGE_TELEMETRY_BUILD_TOKEN && exec "./$NIGHTLY_GATE" )
  else
    ( cd "$WT_DIR" && unset SAGE_NIGHTLY_DATE SAGE_TELEMETRY_BUILD_URL SAGE_TELEMETRY_BUILD_TOKEN && exec bash "./$NIGHTLY_GATE" )
  fi
  rc=$?
  if [ "$rc" -ne 0 ]; then
    echo "error: Gate failed (exit $rc)" >&2
    exit 1
  fi
fi

# ---- build each Installable --------------------------------------------------------------------
PART_NAMES=()
PART_FILES=()
rest="$NIGHTLY_INSTALLABLES"
while :; do
  case "$rest" in
    *,*) item="${rest%%,*}"; rest="${rest#*,}"; more=1 ;;
    *) item="$rest"; more=0 ;;
  esac
  case "$item" in
    APK)
      task="$NIGHTLY_APK_TASK"; kind=apk; module="$APK_MODULE"
      artdir="$WT_DIR/$module/build/outputs/release-apks"; artglob="*.apk" ;;
    RPM)
      task="$NIGHTLY_RPM_TASK"; kind=rpm; module="$RPM_MODULE"
      artdir="$WT_DIR/$module/$(nightly_rpm_dir "$task")"; artglob="*.rpm" ;;
  esac
  echo "one-off: building $kind with $task"
  # Only what this build writes may be uploaded, not an earlier night's file or one from the Gate.
  # Gradle runs the task again when its file is gone.
  rm -f "$artdir"/$artglob || { echo "error: cannot remove an older $kind from $artdir" >&2; exit 1; }
  ( cd "$WT_DIR" && unset SAGE_TELEMETRY_BUILD_URL SAGE_TELEMETRY_BUILD_TOKEN && SAGE_NIGHTLY_DATE="$yymmdd" ./gradlew "$task" )
  rc=$?
  if [ "$rc" -ne 0 ]; then
    echo "error: build failed for $task (exit $rc)" >&2
    exit 1
  fi
  if ! installable_collect "$kind" "$artdir"; then
    echo "error: $INSTALLABLE_ERROR" >&2
    exit 1
  fi
  [ "$more" = 1 ] || break
done

# ---- upload the One-off Build ------------------------------------------------------------------
api="$NIGHTLY_HOST/api/apps/$NIGHTLY_APP"
meta="$RUN_TMP/metadata.json"
( umask 077; printf '{"commit":"%s"}' "$full" >"$meta" )
chmod 600 "$meta" 2>/dev/null || true

auth_cfg="$RUN_TMP/auth.conf"
( umask 077; printf 'header = "Authorization: Bearer %s"\n' "$NIGHTLY_TOKEN" >"$auth_cfg" )
chmod 600 "$auth_cfg" 2>/dev/null || true

echo "one-off: uploading $NIGHTLY_APP at commit $full"
upload_body="$RUN_TMP/upload.body"
upload_err="$RUN_TMP/upload.err"
set -- -q -sS --connect-timeout 30 --max-time 3600 -K "$auth_cfg" -o "$upload_body" -w '%{http_code}' -F "metadata=<$meta"
i=0
while [ "$i" -lt "${#PART_NAMES[@]}" ]; do
  set -- "$@" -F "${PART_NAMES[$i]}=@${PART_FILES[$i]}"
  i=$((i + 1))
done
set -- "$@" "$api/one-off-builds"
status="$(curl "$@" 2>"$upload_err")"
rc=$?
if [ "$rc" -ne 0 ]; then
  echo "error: upload failed: $(cat "$upload_err" 2>/dev/null)" >&2
  exit 1
fi

if [ "$status" = 201 ] || [ "$status" = 200 ]; then
  artifacts=""
  i=0
  while [ "$i" -lt "${#PART_NAMES[@]}" ]; do
    base="${PART_FILES[$i]##*/}"
    artifacts="${artifacts:+$artifacts, }$base"
    i=$((i + 1))
  done
  short="${full:0:7}"
  echo "one-off: uploaded $NIGHTLY_APP at commit $short: $artifacts"
  exit 0
fi

body="$(cat "$upload_body" 2>/dev/null || true)"
echo "error: upload failed with HTTP $status: $body" >&2
exit 1
