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
#   NIGHTLY_APK_TASK=:apps:android:collectReleaseApks  # when APK is listed; must produce
#                                                      # exactly one APK directly under
#                                                      # <module>/build/outputs/release-apks/
#   NIGHTLY_RPM_TASK=:apps:jvm:packageRpm           # when RPM is listed
#   NIGHTLY_GATE=scripts/ci/verify.sh               # optional, default scripts/ci/verify.sh
#
# The flow: check the tree is clean, ask the host for the last Nightly's commit (skipping when
# it is HEAD), run the Gate without SAGE_NIGHTLY_DATE, build each Installable with
# SAGE_NIGHTLY_DATE=<YYMMDD>, compute the changelog, upload the Nightly, and report a Failed
# Attempt when the Gate, a build or the upload fails. See docs/releasing.md.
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
                         must produce exactly one APK directly under
                         <module>/build/outputs/release-apks/ (plain release variant, no flavour
                         subdirectory such as <variant>/, and no ABI splits producing several APKs)
  NIGHTLY_RPM_TASK       Gradle task that builds the RPM (when RPM is listed)
  NIGHTLY_GATE           Gate script relative to the app root (default scripts/ci/verify.sh)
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

app="$(sage_app_root "$HERE")" || { echo "error: not inside a git checkout of an app" >&2; exit 2; }
app="$(cd "$app" 2>/dev/null && pwd -P)" || { echo "error: app root is not accessible" >&2; exit 2; }

# ---- config ------------------------------------------------------------------------------------
CONF_KEYS="NIGHTLY_APP NIGHTLY_HOST NIGHTLY_TOKEN NIGHTLY_INSTALLABLES NIGHTLY_APK_TASK NIGHTLY_RPM_TASK NIGHTLY_GATE"
APK_MODULE=""
RPM_MODULE=""

# task_module <task>: the module path for a Gradle task such as :apps:android:collectReleaseApks
# (apps/android). Fails when the task has no module.
task_module() {
  local t="$1" mod
  case "$t" in :*) t="${t#:}" ;; esac
  case "$t" in
    *:|"") return 1 ;;
    *:*) ;;
    *) return 1 ;;
  esac
  mod="${t%:*}"
  case "$mod" in ""|:*|*:|*::*) return 1 ;; esac
  printf '%s' "$mod" | tr ':' '/'
}

# trim <string>: value with leading and trailing whitespace removed, printed.
trim() {
  local s="$1"
  s="${s#"${s%%[![:space:]]*}"}"
  s="${s%"${s##*[![:space:]]}"}"
  printf '%s' "$s"
}

load_config() {
  local file="$1" app_root="$2" line n=0 key val inner closed rest tail k item more inst_norm host badt
  unset NIGHTLY_APP NIGHTLY_HOST NIGHTLY_TOKEN NIGHTLY_INSTALLABLES NIGHTLY_APK_TASK NIGHTLY_RPM_TASK NIGHTLY_GATE 2>/dev/null || true
  [ -f "$file" ] || { echo "error: $file: not found (a nightly needs a configuration file)" >&2; return 1; }
  while IFS= read -r line || [ -n "$line" ]; do
    n=$((n + 1))
    line="${line%$'\r'}"
    line="$(trim "$line")"
    case "$line" in ""|"#"*) continue ;; esac
    case "$line" in
      [A-Za-z_]*=*) ;;
      *) echo "error: $file:$n: malformed line (expected KEY=value)" >&2; return 1 ;;
    esac
    key="${line%%=*}"
    val="${line#*=}"
    case "$key" in
      *[!A-Za-z0-9_]*) echo "error: $file:$n: malformed line (expected KEY=value)" >&2; return 1 ;;
    esac
    # Strip a trailing comment: a # preceded by whitespace and outside quotes.
    case "$val" in
      \"*)
        inner="${val#\"}"
        closed="${inner%%\"*}"
        rest="${inner#"$closed"}"
        rest="${rest#\"}"
        if [ "$rest" != "$inner" ]; then
          tail="$(trim "$rest")"
          case "$tail" in \#*) val="\"$closed\"" ;; esac
        fi
        ;;
      \'*)
        inner="${val#\'}"
        closed="${inner%%\'*}"
        rest="${inner#"$closed"}"
        rest="${rest#\'}"
        if [ "$rest" != "$inner" ]; then
          tail="$(trim "$rest")"
          case "$tail" in \#*) val="'$closed'" ;; esac
        fi
        ;;
      *)
        case "$val" in
          "#"*) val="" ;;
          *" #"*) val="${val%% #*}" ;;
          *$'\t#'*) val="${val%%$'\t'#*}" ;;
        esac
        val="$(trim "$val")"
        ;;
    esac
    case "$val" in
      \"*\") val="${val#\"}"; val="${val%\"}" ;;
      \'*\') val="${val#\'}"; val="${val%\'}" ;;
    esac
    case " $CONF_KEYS " in
      *" $key "*) printf -v "$key" '%s' "$val" ;;
      *) echo "error: $file:$n: unknown key $key (known: $CONF_KEYS)" >&2; return 1 ;;
    esac
  done <"$file"

  for k in NIGHTLY_APP NIGHTLY_HOST NIGHTLY_TOKEN NIGHTLY_INSTALLABLES; do
    eval "val=\${$k-}"
    if [ -z "$val" ]; then
      echo "error: $file: missing required key $k" >&2
      return 1
    fi
  done

  case "$NIGHTLY_APP" in
    *[!abcdefghijklmnopqrstuvwxyz0123456789-]*)
      echo "error: $file: NIGHTLY_APP must match [a-z0-9-]+" >&2
      return 1 ;;
  esac

  badt=0
  case "$NIGHTLY_TOKEN" in *'\'*) badt=1 ;; esac
  case "$NIGHTLY_TOKEN" in *'"'*) badt=1 ;; esac
  case "$NIGHTLY_TOKEN" in *[[:space:]]*) badt=1 ;; esac
  if [ "$badt" -eq 1 ]; then
    echo "error: $file: NIGHTLY_TOKEN must not contain a backslash, a double quote or whitespace" >&2
    return 1
  fi

  host="$NIGHTLY_HOST"
  while :; do
    case "$host" in
      */) host="${host%/}" ;;
      *) break ;;
    esac
  done
  case "$host" in
    http://?*|https://?*) ;;
    *) echo "error: $file: NIGHTLY_HOST must be an http:// or https:// base URL" >&2; return 1 ;;
  esac
  case "$host" in
    *[[:space:]]*) echo "error: $file: NIGHTLY_HOST must not contain whitespace" >&2; return 1 ;;
  esac
  NIGHTLY_HOST="$host"

  rest="$NIGHTLY_INSTALLABLES"
  inst_norm=""
  while :; do
    case "$rest" in
      *,*) item="${rest%%,*}"; rest="${rest#*,}"; more=1 ;;
      *) item="$rest"; more=0 ;;
    esac
    item="$(trim "$item")"
    case "$item" in
      APK|RPM) ;;
      *) echo "error: $file: NIGHTLY_INSTALLABLES: bad entry '$item' (expected APK or RPM)" >&2; return 1 ;;
    esac
    inst_norm="${inst_norm:+$inst_norm,}$item"
    [ "$more" = 1 ] || break
  done
  NIGHTLY_INSTALLABLES="$inst_norm"

  case ",$NIGHTLY_INSTALLABLES," in
    *,APK,*)
      if [ -z "${NIGHTLY_APK_TASK:-}" ]; then
        echo "error: $file: missing required key NIGHTLY_APK_TASK (APK is listed)" >&2; return 1
      fi
      APK_MODULE="$(task_module "$NIGHTLY_APK_TASK")" || {
        echo "error: $file: NIGHTLY_APK_TASK must name a module, like :apps:android:collectReleaseApks" >&2; return 1
      } ;;
  esac
  case ",$NIGHTLY_INSTALLABLES," in
    *,RPM,*)
      if [ -z "${NIGHTLY_RPM_TASK:-}" ]; then
        echo "error: $file: missing required key NIGHTLY_RPM_TASK (RPM is listed)" >&2; return 1
      fi
      RPM_MODULE="$(task_module "$NIGHTLY_RPM_TASK")" || {
        echo "error: $file: NIGHTLY_RPM_TASK must name a module, like :apps:jvm:packageRpm" >&2; return 1
      } ;;
  esac

  if [ -z "${NIGHTLY_GATE:-}" ]; then
    NIGHTLY_GATE="scripts/ci/verify.sh"
  else
    case "$NIGHTLY_GATE" in ./*) NIGHTLY_GATE="${NIGHTLY_GATE#./}" ;; esac
  fi
  if [ ! -f "$app_root/$NIGHTLY_GATE" ]; then
    echo "error: $file: NIGHTLY_GATE not found: $NIGHTLY_GATE" >&2
    return 1
  fi
  return 0
}

CONF="$app/.sage/nightly.conf"
load_config "$CONF" "$app" || exit 2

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
  echo "nightly: $NIGHTLY_APP $today is already published at commit $head; nothing to do"
  exit 0
fi

# ---- 5. Gate -----------------------------------------------------------------------------------
echo "nightly: running gate $NIGHTLY_GATE"
if [ -x "$app/$NIGHTLY_GATE" ]; then
  ( cd "$app" && unset SAGE_NIGHTLY_DATE; "./$NIGHTLY_GATE" )
else
  ( cd "$app" && unset SAGE_NIGHTLY_DATE; bash "./$NIGHTLY_GATE" )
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
      artdir="$app/$module/build/compose/binaries/main/rpm"; artglob="*.rpm" ;;
  esac
  echo "nightly: building $kind with $task"
  ( cd "$app" && SAGE_NIGHTLY_DATE="$yymmdd" ./gradlew "$task" )
  rc=$?
  if [ "$rc" -ne 0 ]; then
    fail_run "build failed for $task (exit $rc)"
  fi
  count=0
  found=""
  for f in "$artdir"/$artglob; do
    [ -f "$f" ] || continue
    count=$((count + 1))
    found="$f"
  done
  if [ "$count" -ne 1 ]; then
    fail_run "expected exactly one $kind artifact in $artdir, found $count"
  fi
  case "$found" in
    *';'*|*'"'*) fail_run "artifact path contains an unsafe character (';' or double quote): $found" ;;
  esac
  PART_NAMES[${#PART_NAMES[@]}]="$kind"
  PART_FILES[${#PART_FILES[@]}]="$found"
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
