#!/usr/bin/env bash
#
# nightly.sh — gate, build and publish a SAGE app's Nightly from its checkout.
#
# Usage:
#   scripts/nightly.sh
#   scripts/nightly.sh -h | --help
#
# Reads .sage/nightly.conf at the app root (read, never sourced; see scripts/README.md):
#
#   NIGHTLY_APP=example-app                         # required, [a-z0-9-]+
#   NIGHTLY_HOST=https://apps.example.org           # required, http:// or https://
#   NIGHTLY_TOKEN=...                               # required, never printed
#   NIGHTLY_INSTALLABLES=APK,RPM                    # required, APK/RPM list
#   NIGHTLY_APK_TASK=:apps:android:collectReleaseApks  # when APK is listed; must produce one APK
#                                                      # per ABI (arm64-v8a, x86_64) directly under
#                                                      # <module>/build/outputs/release-apks/, with no
#                                                      # universal APK; set abiApks = true
#   NIGHTLY_RPM_TASK=:apps:jvm:packageRpm           # when RPM is listed
#   NIGHTLY_GATE=scripts/ci/verify.sh               # optional, default scripts/ci/verify.sh
#   NIGHTLY_TELEMETRY_URL=https://telemetry.example.org/v1/logs  # optional, with NIGHTLY_TELEMETRY_TOKEN
#   NIGHTLY_TELEMETRY_TOKEN=...                     # optional, with NIGHTLY_TELEMETRY_URL, never printed
#
# The flow: check the tree is clean, ask the host for the last Nightly's commit (skipping when
# it is HEAD), run the Gate without SAGE_NIGHTLY_DATE or the Telemetry build variables, build each
# Installable with SAGE_NIGHTLY_DATE=<YYMMDD> (and SAGE_TELEMETRY_BUILD_URL/TOKEN when the
# Telemetry keys are set), compute the changelog, upload the Nightly, and report a Failed Attempt
# when the Gate, a build or the upload fails. See docs/releasing.md.
#
# Exit status: 0 published or skipped; 1 Gate/build/host failure; 2 usage, config, dirty tree or
# other precondition error.
#
set -uo pipefail

usage() {
  cat <<'EOF'
Usage: scripts/nightly.sh [-h|--help]

Gate, build the Installables and upload the Nightly described by .sage/nightly.conf at the app
root. Runs with no arguments; -h/--help prints this text.

Keys in .sage/nightly.conf (read, never sourced):
  NIGHTLY_APP            Hosted App name in URLs [a-z0-9-]+ (required)
  NIGHTLY_HOST           Host base URL, http:// or https:// (required)
  NIGHTLY_TOKEN          Bearer token for the write routes (required, never printed)
  NIGHTLY_INSTALLABLES   Comma-separated list of APK and RPM (required)
  NIGHTLY_APK_TASK       Gradle task that builds the release APK set (when APK is listed). It
                         must produce exactly two APKs directly under
                         <module>/build/outputs/release-apks/ (plain release variant, no flavour
                         subdirectory such as <variant>/): one ending -arm64-v8a.apk and one
                         ending -x86_64.apk, with no universal APK. Set abiApks = true in
                         sageAndroidApp. Uploaded as the parts apk-arm64-v8a then apk-x86_64.
  NIGHTLY_RPM_TASK       Gradle task that builds the RPM, such as :apps:jvm:packageRpm or, for a
                         shrunk one, :apps:jvm:packageReleaseRpm (when RPM is listed)
  NIGHTLY_GATE           Gate script relative to the app root (default scripts/ci/verify.sh)
  NIGHTLY_TELEMETRY_URL  Full http:// or https:// Telemetry URL for the Installable builds
                         (optional; set together with NIGHTLY_TELEMETRY_TOKEN)
  NIGHTLY_TELEMETRY_TOKEN Write token for those builds (optional; never printed; the Gate never sees it)
EOF
}

# ---- arguments ---------------------------------------------------------------------------------
while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    *) echo "error: unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done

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

app="$(sage_app_root "$HERE")" || { echo "error: not inside a git checkout of an app" >&2; exit 2; }
app="$(cd "$app" 2>/dev/null && pwd -P)" || { echo "error: app root is not accessible" >&2; exit 2; }

# ---- config ------------------------------------------------------------------------------------
CONF="$app/.sage/nightly.conf"
nightly_conf_load "$CONF" "$app" || exit 2

# ---- precondition: commit, clean tree, UTC date ------------------------------------------------
head="$(git -C "$app" rev-parse HEAD 2>/dev/null)" || { echo "error: $app is not a git checkout" >&2; exit 2; }
[ -n "$head" ] || { echo "error: cannot read HEAD in $app" >&2; exit 2; }

dirty="$(git -C "$app" status --porcelain 2>/dev/null)" || { echo "error: cannot read the working tree status in $app" >&2; exit 2; }
if [ -n "$dirty" ]; then
  echo "error: $app has uncommitted changes; the Nightly publishes a commit and a dirty tree is not that commit" >&2
  exit 2
fi

today="$(date -u +%Y-%m-%d 2>/dev/null)" || { echo "error: cannot read the UTC date" >&2; exit 2; }
case "$today" in
  [0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]) ;;
  *) echo "error: date -u returned an unexpected date: $today" >&2; exit 2 ;;
esac
digits="$(printf '%s' "$today" | tr -d '-')"
yymmdd="${digits#??}"

api="$NIGHTLY_HOST/api/apps/$NIGHTLY_APP"

# ---- temp files --------------------------------------------------------------------------------
RUN_TMP="$(mktemp -d "${TMPDIR:-/tmp}/sage-nightly.XXXXXX")" || { echo "error: cannot create a temp directory" >&2; exit 1; }
cleanup() { [ -n "${RUN_TMP:-}" ] && rm -rf -- "$RUN_TMP"; }
trap 'cleanup' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

auth_cfg=""
ensure_auth() {
  [ -n "$auth_cfg" ] && return 0
  auth_cfg="$RUN_TMP/auth.conf"
  ( umask 077; printf 'header = "Authorization: Bearer %s"\n' "$NIGHTLY_TOKEN" >"$auth_cfg" )
  chmod 600 "$auth_cfg" 2>/dev/null || true
}

failed_reported=0
report_failed_attempt() {
  [ "$failed_reported" -eq 0 ] || return 0
  failed_reported=1
  ensure_auth
  local bodyfile="$RUN_TMP/failed.json" out="$RUN_TMP/failed.body" err="$RUN_TMP/failed.err" st rc
  ( umask 077; printf '{"date":"%s","commit":"%s"}' "$today" "$head" >"$bodyfile" )
  chmod 600 "$bodyfile" 2>/dev/null || true
  st="$(curl -q -sS --connect-timeout 30 --max-time 60 -K "$auth_cfg" -H 'Content-Type: application/json' --data-binary "@$bodyfile" -o "$out" -w '%{http_code}' "$api/failed-attempts" 2>"$err")"
  rc=$?
  if [ "$rc" -ne 0 ]; then
    echo "warning: could not report the Failed Attempt: $(cat "$err" 2>/dev/null)" >&2
    return 0
  fi
  if [ "$st" != 201 ]; then
    echo "warning: reporting the Failed Attempt returned HTTP $st: $(cat "$out" 2>/dev/null)" >&2
  fi
  return 0
}

fail_run() {
  echo "error: $*" >&2
  report_failed_attempt
  exit 1
}

# ---- 4. last Nightly commit --------------------------------------------------------------------
last_body="$RUN_TMP/last.body"
last_err="$RUN_TMP/last.err"
status="$(curl -q -sS --connect-timeout 30 --max-time 60 -o "$last_body" -w '%{http_code}' "$api/last-nightly-commit" 2>"$last_err")"
rc=$?
if [ "$rc" -ne 0 ]; then
  echo "error: could not reach $NIGHTLY_HOST: $(cat "$last_err" 2>/dev/null)" >&2
  exit 1
fi
if [ "$status" != 200 ]; then
  echo "error: last-nightly-commit returned HTTP $status: $(cat "$last_body" 2>/dev/null)" >&2
  exit 1
fi
flat="$(tr '\r\n' '  ' <"$last_body")"
prev="$(printf '%s' "$flat" | sed -n 's/.*"commit"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -n 1)"
is_null=no
case "$flat" in
  *'"commit"'*) printf '%s' "$flat" | grep -Eq '"commit"[[:space:]]*:[[:space:]]*null' && is_null=yes ;;
esac
last_ok=1
if [ -n "$prev" ]; then
  case "$prev" in
    *[!0123456789abcdefABCDEF]*) last_ok=0 ;;
  esac
  if [ "${#prev}" -ne 40 ] && [ "${#prev}" -ne 64 ]; then last_ok=0; fi
else
  [ "$is_null" = yes ] || last_ok=0
fi
if [ "$last_ok" -ne 1 ]; then
  echo "error: unparsable last-nightly-commit response: $(cat "$last_body" 2>/dev/null)" >&2
  exit 1
fi
if [ -n "$prev" ] && [ "$prev" = "$head" ]; then
  echo "nightly: $NIGHTLY_APP's last Nightly is already at commit $head; nothing to do"
  exit 0
fi

# ---- 5. Gate -----------------------------------------------------------------------------------
echo "nightly: running gate $NIGHTLY_GATE"
if [ -x "$app/$NIGHTLY_GATE" ]; then
  ( cd "$app" && unset SAGE_NIGHTLY_DATE SAGE_TELEMETRY_BUILD_URL SAGE_TELEMETRY_BUILD_TOKEN && exec "./$NIGHTLY_GATE" )
else
  ( cd "$app" && unset SAGE_NIGHTLY_DATE SAGE_TELEMETRY_BUILD_URL SAGE_TELEMETRY_BUILD_TOKEN && exec bash "./$NIGHTLY_GATE" )
fi
rc=$?
if [ "$rc" -ne 0 ]; then
  fail_run "Gate failed (exit $rc)"
fi

# ---- 6. build each Installable -----------------------------------------------------------------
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
      artdir="$app/$module/build/outputs/release-apks"; artglob="*.apk" ;;
    RPM)
      task="$NIGHTLY_RPM_TASK"; kind=rpm; module="$RPM_MODULE"
      artdir="$app/$module/$(nightly_rpm_dir "$task")"; artglob="*.rpm" ;;
  esac
  echo "nightly: building $kind with $task"
  # Only what this build writes may be uploaded, not an earlier night's file or one from the Gate.
  # Gradle runs the task again when its file is gone.
  rm -f "$artdir"/$artglob || fail_run "cannot remove an older $kind from $artdir"
  if [ -n "${NIGHTLY_TELEMETRY_URL:-}" ]; then
    ( cd "$app" && SAGE_NIGHTLY_DATE="$yymmdd" SAGE_TELEMETRY_BUILD_URL="$NIGHTLY_TELEMETRY_URL" SAGE_TELEMETRY_BUILD_TOKEN="$NIGHTLY_TELEMETRY_TOKEN" ./gradlew "$task" )
  else
    ( cd "$app" && unset SAGE_TELEMETRY_BUILD_URL SAGE_TELEMETRY_BUILD_TOKEN && SAGE_NIGHTLY_DATE="$yymmdd" ./gradlew "$task" )
  fi
  rc=$?
  if [ "$rc" -ne 0 ]; then
    fail_run "build failed for $task (exit $rc)"
  fi
  if ! installable_collect "$kind" "$artdir"; then
    fail_run "$INSTALLABLE_ERROR"
  fi
  [ "$more" = 1 ] || break
done

# ---- 7. changelog ------------------------------------------------------------------------------
json_escape() {
  local s="$1" out="" ch code
  local i=0 len=${#1}
  while [ "$i" -lt "$len" ]; do
    ch="${s:$i:1}"
    case "$ch" in
      '\') out="$out\\\\" ;;
      '"') out="$out\\\"" ;;
      $'\t') out="$out\\t" ;;
      $'\r') out="$out\\r" ;;
      *)
        case "$ch" in
          [[:cntrl:]])
            code="$(printf '%d' "'$ch" 2>/dev/null)" || code=0
            out="$out$(printf '\\u%04x' "$code")" ;;
          *) out="$out$ch" ;;
        esac
        ;;
    esac
    i=$((i + 1))
  done
  printf '%s' "$out"
}

raw=""
if [ -n "$prev" ]; then
  if ! raw="$(git -C "$app" log --format=%s "$prev..$head" 2>"$RUN_TMP/git.err")"; then
    echo "warning: could not compute the changelog for $prev: $(cat "$RUN_TMP/git.err" 2>/dev/null)" >&2
    raw=""
  fi
fi
changelog_json=""
if [ -n "$raw" ]; then
  while IFS= read -r subject || [ -n "$subject" ]; do
    [ -n "$subject" ] || continue
    esc="$(json_escape "$subject")"
    if [ -z "$changelog_json" ]; then
      changelog_json="\"$esc\""
    else
      changelog_json="$changelog_json,\"$esc\""
    fi
  done <<<"$raw"
fi

meta="$RUN_TMP/metadata.json"
( umask 077; printf '{"date":"%s","commit":"%s","changelog":[%s]}' "$today" "$head" "$changelog_json" >"$meta" )
chmod 600 "$meta" 2>/dev/null || true

# ---- 8. upload the Nightly ---------------------------------------------------------------------
echo "nightly: uploading $NIGHTLY_APP $today ($head)"
ensure_auth
upload_body="$RUN_TMP/upload.body"
upload_err="$RUN_TMP/upload.err"
set -- -q -sS --connect-timeout 30 --max-time 3600 -K "$auth_cfg" -o "$upload_body" -w '%{http_code}' -F "metadata=<$meta"
i=0
while [ "$i" -lt "${#PART_NAMES[@]}" ]; do
  set -- "$@" -F "${PART_NAMES[$i]}=@${PART_FILES[$i]}"
  i=$((i + 1))
done
set -- "$@" "$api/nightlies"
status="$(curl "$@" 2>"$upload_err")"
rc=$?
if [ "$rc" -ne 0 ]; then
  fail_run "upload failed: $(cat "$upload_err" 2>/dev/null)"
fi

if [ "$status" = 201 ]; then
  artifacts=""
  i=0
  while [ "$i" -lt "${#PART_NAMES[@]}" ]; do
    base="${PART_FILES[$i]##*/}"
    artifacts="${artifacts:+$artifacts, }$base"
    i=$((i + 1))
  done
  short="${head:0:7}"
  echo "nightly: published $NIGHTLY_APP $today at commit $short: $artifacts"
  exit 0
fi

body="$(cat "$upload_body" 2>/dev/null || true)"
if [ "$status" = 409 ]; then
  flat="$(printf '%s' "$body" | tr '\r\n' '  ')"
  err="$(printf '%s' "$flat" | sed -n 's/.*"error"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -n 1)"
  if [ "$err" = "A Nightly already exists for that date" ]; then
    echo "nightly: a Nightly for $today is already published for $NIGHTLY_APP; nothing to do"
    exit 0
  fi
  fail_run "upload rejected with HTTP 409: $body"
fi
fail_run "upload failed with HTTP $status: $body"
