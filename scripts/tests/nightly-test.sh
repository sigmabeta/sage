#!/usr/bin/env bash
#
# nightly-test.sh — tests for scripts/nightly.sh and scripts/templates/nightly-entry-point.sh.
#
# Builds throwaway git apps in a temp directory with a copy of the shared script under sage/, a
# fake gate, a fake Gradle wrapper, a fake `date` pinned to one UTC day, and a fake `curl` that
# records every argument, every -K config file and the multipart metadata/body contents. No
# network, no Gradle, no host and no real HOME.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/nightly-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
NIGHTLY="$SCRIPTS/nightly.sh"
TEMPLATE="$SCRIPTS/templates/nightly-entry-point.sh"
APP_SH="$SCRIPTS/lib/app.sh"
CONF_SH="$SCRIPTS/lib/nightly-conf.sh"
INSTALLABLES_SH="$SCRIPTS/lib/installables.sh"

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"   # physical: /var/folders is a symlink on macOS
trap '/bin/rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"
mkdir -p "$HOME"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }
assert_rc() { assert_eq "$1: exit code" "$2" "$RC"; }
assert_empty_log() { if [ -s "$2" ]; then bad "$1: expected $2 to be empty, got:"$'\n'"$(cat "$2")"; else ok; fi; }
assert_order() { # assert_order <label> <file> <first> <second>
  local a b
  a="$(grep -nF -- "$3" "$2" | head -n 1 | cut -d: -f1)"
  b="$(grep -nF -- "$4" "$2" | head -n 1 | cut -d: -f1)"
  if [ -n "$a" ] && [ -n "$b" ] && [ "$a" -lt "$b" ]; then ok; else bad "$1: expected '$3' before '$4' in $2"; fi
}
assert_env_has() { # assert_env_has <label> <log> <name> <value>
  if grep -qxF -- "ENV:$3=$4" "$2"; then ok; else bad "$1: expected ENV:$3=$4 in $2"; fi
}
assert_env_absent() { # assert_env_absent <label> <log> <name>
  if grep -q "^ENV:$3=" "$2"; then bad "$1: expected no ENV:$3 in $2"; else ok; fi
}

TOKEN="test-token-123"
HOST="https://apps.example.org"
APPNAME="example-app"
DATE="2026-12-17"
YYMMDD="261217"
TELEM_URL="https://telemetry.example.net/v1/logs"
TELEM_TOKEN="telemetry-write-token-9f3a7c"

fatal() { echo "FATAL: $*" >&2; exit 1; }
[ -f "$NIGHTLY" ] || fatal "script not found: $NIGHTLY"
[ -f "$TEMPLATE" ] || fatal "template not found: $TEMPLATE"
[ -f "$APP_SH" ] || fatal "app library not found: $APP_SH"
[ -f "$CONF_SH" ] || fatal "config library not found: $CONF_SH"
[ -f "$INSTALLABLES_SH" ] || fatal "installables library not found: $INSTALLABLES_SH"

mkdir -p "$TMP/bin"
export PATH="$TMP/bin:$PATH"
export CURL_LOG="$TMP/curl.log"
export CURL_AUTH_LOG="$TMP/curl-auth.log"
export GRADLE_LOG="$TMP/gradle.log"
export GATE_LOG="$TMP/gate.log"
: >"$CURL_LOG"; : >"$CURL_AUTH_LOG"; : >"$GRADLE_LOG"; : >"$GATE_LOG"

# ---- fake date: pins the UTC day, answering both formats from one place --------------------------
cat >"$TMP/bin/date" <<'SCRIPT'
#!/usr/bin/env bash
d="${FAKE_DATE:-2026-12-17}"
case "$*" in
  *%Y-%m-%d*) printf '%s\n' "$d" ;;
  *%y%m%d*) printf '%s\n' "$d" | tr -d '-' | cut -c3-8 ;;
  *) echo "fake date: unexpected arguments: $*" >&2; exit 1 ;;
esac
SCRIPT
chmod +x "$TMP/bin/date"

# ---- fake curl: records argv, -K content and metadata/body at call time -------------------------
cat >"$TMP/bin/curl" <<'SCRIPT'
#!/usr/bin/env bash
set -u
log="${CURL_LOG:?}"
authlog="${CURL_AUTH_LOG:?}"

{
  echo "=== call ==="
  for a in "$@"; do printf 'ARG:%s\n' "$a"; done
} >>"$log"

if [ "${1:-}" != "-q" ]; then
  echo "fake curl: first argument must be -q, got: ${1:-none}" >&2
  exit 97
fi

out=""; writeout=""; url=""; cfg=""
while [ $# -gt 0 ]; do
  case "$1" in
    -q|-s|--silent|-S|--show-error|-sS) shift ;;
    --connect-timeout|--max-time) shift 2 ;;
    -K|--config)
      cfg="$2"
      if [ -n "$cfg" ]; then
        { echo "=== config ==="; cat "$cfg"; echo; } >>"$authlog"
      fi
      shift 2 ;;
    -o|--output) out="$2"; shift 2 ;;
    -w|--write-out) writeout="$2"; shift 2 ;;
    -F|--form)
      printf 'FORM:%s\n' "$2" >>"$log"
      case "$2" in
        metadata=*)
          mf="${2#metadata=}"; mf="${mf#<}"
          if [ -f "$mf" ]; then printf 'METADATA:%s\n' "$(cat "$mf")" >>"$log"; fi ;;
        *@*)
          ff="${2#*@}"
          if [ -f "$ff" ]; then printf 'FORMFILE:%s size=%s\n' "$ff" "$(wc -c <"$ff" | tr -d ' ')" >>"$log"; fi ;;
      esac
      shift 2 ;;
    -H|--header)
      printf 'HEADER:%s\n' "$2" >>"$log"
      shift 2 ;;
    --data-binary|-d)
      df="${2#@}"
      if [ -f "$df" ]; then printf 'DATA:%s\n' "$(cat "$df")" >>"$log"; else printf 'DATA:%s\n' "$2" >>"$log"; fi
      shift 2 ;;
    http://*|https://*) url="$1"; shift ;;
    *) echo "fake curl: unexpected argument: $1" >&2; exit 99 ;;
  esac
done
printf 'URL:%s\n' "$url" >>"$log"

status=""; body=""
case "$url" in
  */api/apps/*/last-nightly-commit)
    if [ "${CURL_LAST_FAIL:-0}" = 1 ]; then echo "curl: (7) fake connection refused" >&2; exit 7; fi
    status="${CURL_LAST_STATUS:-200}"
    if [ -n "${CURL_LAST_BODY+x}" ]; then body="$CURL_LAST_BODY"; else body='{"commit":null}'; fi ;;
  */api/apps/*/nightlies)
    if [ "${CURL_UPLOAD_FAIL:-0}" = 1 ]; then echo "curl: (7) fake connection refused" >&2; exit 7; fi
    status="${CURL_UPLOAD_STATUS:-201}"
    if [ -n "${CURL_UPLOAD_BODY+x}" ]; then body="$CURL_UPLOAD_BODY"; else body='{"ok":true}'; fi ;;
  */api/apps/*/failed-attempts)
    if [ "${CURL_FAILED_FAIL:-0}" = 1 ]; then echo "curl: (7) fake connection refused" >&2; exit 7; fi
    status="${CURL_FAILED_STATUS:-201}"
    if [ -n "${CURL_FAILED_BODY+x}" ]; then body="$CURL_FAILED_BODY"; else body='{"ok":true}'; fi ;;
  *) echo "fake curl: unknown URL: $url" >&2; exit 98 ;;
esac

if [ -n "$out" ]; then printf '%s' "$body" >"$out"; else printf '%s' "$body"; fi
if [ -n "$writeout" ]; then printf '%s' "$status"; fi
exit 0
SCRIPT
chmod +x "$TMP/bin/curl"

g() { git -c init.defaultBranch=main -c advice.defaultBranchName=false "$@"; }

conf_apk() {
  cat <<'EOF'
NIGHTLY_APP=example-app
NIGHTLY_HOST=https://apps.example.org
NIGHTLY_TOKEN=test-token-123
NIGHTLY_INSTALLABLES=APK
NIGHTLY_APK_TASK=:apps:android:collectReleaseApks
EOF
}
conf_rpm() {
  cat <<'EOF'
NIGHTLY_APP=example-app
NIGHTLY_HOST=https://apps.example.org
NIGHTLY_TOKEN=test-token-123
NIGHTLY_INSTALLABLES=RPM
NIGHTLY_RPM_TASK=:apps:jvm:packageRpm
EOF
}
conf_release_rpm() {
  conf_rpm | sed 's/:packageRpm$/:packageReleaseRpm/'
}
conf_apk_rpm() {
  cat <<'EOF'
NIGHTLY_APP=example-app
NIGHTLY_HOST=https://apps.example.org
NIGHTLY_TOKEN=test-token-123
NIGHTLY_INSTALLABLES=APK, RPM
NIGHTLY_APK_TASK=:apps:android:collectReleaseApks
NIGHTLY_RPM_TASK=:apps:jvm:packageRpm
EOF
}
conf_telemetry_apk_rpm() {
  conf_apk_rpm
  printf 'NIGHTLY_TELEMETRY_URL=%s\nNIGHTLY_TELEMETRY_TOKEN=%s\n' "$TELEM_URL" "$TELEM_TOKEN"
}

# make_app <dir> <conf text>: a clean git app with sage/ holding the shared script, the entry
# point template at scripts/nightly.sh, and three commits whose newest is HEAD.
make_app() {
  local dir="$1" conf="$2"
  rm -rf "$dir"
  mkdir -p "$dir/sage/scripts/lib" "$dir/scripts/ci" "$dir/.sage" "$dir/src"
  cp "$NIGHTLY" "$dir/sage/scripts/nightly.sh"
  cp "$APP_SH" "$dir/sage/scripts/lib/app.sh"
  cp "$CONF_SH" "$dir/sage/scripts/lib/nightly-conf.sh"
  cp "$INSTALLABLES_SH" "$dir/sage/scripts/lib/installables.sh"
  cp -p "$TEMPLATE" "$dir/scripts/nightly.sh"
  chmod +x "$dir/scripts/nightly.sh" "$dir/sage/scripts/nightly.sh"
  echo "src" >"$dir/src/README"
  printf 'build/\n' >"$dir/.gitignore"

  cat >"$dir/gradlew" <<'GRADLE'
#!/usr/bin/env bash
set -u
log="${GRADLE_LOG:?}"
{
  printf 'PWD=%s\n' "$(pwd)"
  printf 'DATE=%s\n' "${SAGE_NIGHTLY_DATE-.__unset__}"
  printf 'ARG=%s\n' "$*"
  env | sed 's/^/ENV:/' | sort
} >>"$log"
if [ "${FAKE_GRADLE_FAIL:-0}" = 1 ]; then echo "fake gradle failed" >&2; exit 1; fi
task="${1:-}"
case "$task" in
  :*) t="${task#:}" ;;
  *) t="$task" ;;
esac
case "$t" in
  *:*) mod="${t%:*}"; name="${t##*:}" ;;
  *) echo "fake gradlew: task with no module: $task" >&2; exit 3 ;;
esac
modpath="$(printf '%s' "$mod" | tr ':' '/')"
case "$name" in
  *Rpm*|*RPM*) kind=rpm ;;
  *) kind=apk ;;
esac
if [ "$kind" = rpm ]; then
  case "$name" in
    packageRelease*) outdir="$modpath/build/compose/binaries/main-release/rpm" ;;
    *) outdir="$modpath/build/compose/binaries/main/rpm" ;;
  esac
  count="${FAKE_RPM_COUNT:-1}"
  mkdir -p "$outdir"
  if [ "$count" -ge 1 ]; then : >"$outdir/example-app-nightly-${SAGE_NIGHTLY_DATE}.rpm"; fi
  if [ "$count" -ge 2 ]; then : >"$outdir/example-app-nightly-2-${SAGE_NIGHTLY_DATE}.rpm"; fi
else
  outdir="$modpath/build/outputs/release-apks"
  mkdir -p "$outdir"
  if [ "${FAKE_APK_ARM64:-1}" = 1 ]; then
    : >"$outdir/${FAKE_APK_ARM64_NAME:-app-${SAGE_NIGHTLY_DATE}-arm64-v8a.apk}"
  fi
  if [ "${FAKE_APK_X86_64:-1}" = 1 ]; then
    : >"$outdir/${FAKE_APK_X86_64_NAME:-app-${SAGE_NIGHTLY_DATE}-x86_64.apk}"
  fi
  if [ -n "${FAKE_APK_EXTRA_NAME:-}" ]; then : >"$outdir/$FAKE_APK_EXTRA_NAME"; fi
fi
exit 0
GRADLE
  chmod +x "$dir/gradlew"

  cat >"$dir/scripts/ci/verify.sh" <<'GATE'
#!/usr/bin/env bash
set -u
{
  printf 'PWD=%s\n' "$(pwd)"
  printf 'DATE=%s\n' "${SAGE_NIGHTLY_DATE-.__unset__}"
  printf 'ARG=%s\n' "$*"
  env | sed 's/^/ENV:/' | sort
} >>"${GATE_LOG:?}"
echo "fake gate ran"
if [ -n "${FAKE_GATE_LEAVES:-}" ]; then mkdir -p "$(dirname "$FAKE_GATE_LEAVES")"; : >"$FAKE_GATE_LEAVES"; fi
if [ "${FAKE_GATE_FAIL:-0}" = 1 ]; then echo "fake gate failed" >&2; exit 1; fi
exit 0
GATE
  chmod +x "$dir/scripts/ci/verify.sh"

  printf '%s\n' "$conf" >"$dir/.sage/nightly.conf"

  g init -q "$dir"
  g -C "$dir" add -A
  g -C "$dir" commit -qm "initial app"
  g -C "$dir" commit -q --allow-empty -m "$(printf 'Fix "quoted"\tand back\\slash')"
  g -C "$dir" commit -q --allow-empty -m "Add nightly script"
}

reset_env() {
  export FAKE_DATE="$DATE"
  export CURL_LAST_STATUS=200
  export CURL_LAST_BODY='{"commit":null}'
  export CURL_UPLOAD_STATUS=201
  export CURL_UPLOAD_BODY='{"ok":true}'
  export CURL_FAILED_STATUS=201
  export CURL_FAILED_BODY='{"ok":true}'
  unset CURL_LAST_FAIL CURL_UPLOAD_FAIL CURL_FAILED_FAIL FAKE_GATE_FAIL FAKE_GATE_LEAVES FAKE_GRADLE_FAIL FAKE_RPM_COUNT SAGE_NIGHTLY_DATE
  unset FAKE_APK_ARM64 FAKE_APK_X86_64 FAKE_APK_ARM64_NAME FAKE_APK_X86_64_NAME FAKE_APK_EXTRA_NAME
  unset NIGHTLY_TELEMETRY_URL NIGHTLY_TELEMETRY_TOKEN SAGE_TELEMETRY_BUILD_URL SAGE_TELEMETRY_BUILD_TOKEN
  : >"$CURL_LOG"; : >"$CURL_AUTH_LOG"; : >"$GRADLE_LOG"; : >"$GATE_LOG"
}

run_nightly() {
  local dir="$1"
  shift
  (cd "$dir" && "$@") >"$TMP/out" 2>"$TMP/err" </dev/null
  RC=$?
  OUT="$(cat "$TMP/out")"
  ERR="$(cat "$TMP/err")"
}

assert_no_token_output() { # assert_no_token_output <label>
  assert_not_contains "$1: token not on stdout" "$OUT" "$TOKEN"
  assert_not_contains "$1: token not on stderr" "$ERR" "$TOKEN"
}

assert_no_telemetry_token_output() { # assert_no_telemetry_token_output <label>
  assert_not_contains "$1: telemetry token not on stdout" "$OUT" "$TELEM_TOKEN"
  assert_not_contains "$1: telemetry token not on stderr" "$ERR" "$TELEM_TOKEN"
}

assert_no_stub_arg_token() { # assert_no_stub_arg_token <label> <log>
  local args=""
  args="$(grep '^ARG=' "$2" 2>/dev/null || true)"
  assert_not_contains "$1: telemetry token not in stub arguments" "$args" "$TELEM_TOKEN"
}

# ============================================================================
# 1. Config errors
# ============================================================================
bad_config() { # bad_config <name> <conf> <want> <where>
  local name="$1" conf="$2" want="$3" where="${4:-}"
  make_app "$TMP/$name" "$conf"
  reset_env
  run_nightly "$TMP/$name" scripts/nightly.sh
  assert_rc "config $name" 2
  assert_contains "config $name: names problem" "$ERR" "$want"
  if [ -n "$where" ]; then assert_contains "config $name: names where" "$ERR" "$where"; fi
  assert_empty_log "config $name: curl" "$CURL_LOG"
  assert_empty_log "config $name: gate" "$GATE_LOG"
  assert_empty_log "config $name: gradle" "$GRADLE_LOG"
}

bad_config "missing-key" "$(conf_apk | grep -v '^NIGHTLY_TOKEN=')" "NIGHTLY_TOKEN" "nightly.conf"
bad_config "unknown-key" "$(conf_apk)
NIGHTLY_BOGUS=1" "NIGHTLY_BOGUS" "nightly.conf"
assert_not_contains "config unknown-key: value not echoed" "$ERR" "NIGHTLY_BOGUS=1"
bad_config "bad-installable" "$(conf_apk | sed 's/^NIGHTLY_INSTALLABLES=.*/NIGHTLY_INSTALLABLES=APK,DEB/')" "DEB" "nightly.conf"
bad_config "empty-installable" "$(conf_apk | sed 's/^NIGHTLY_INSTALLABLES=.*/NIGHTLY_INSTALLABLES=APK, ,RPM/')" "bad entry" "nightly.conf"
bad_config "malformed-line" "$(conf_apk)
this is not a setting" "nightly.conf:6:" ""
assert_not_contains "config malformed-line: raw line not echoed" "$ERR" "this is not a setting"
bad_config "bad-app-shape" "$(conf_apk | sed 's/^NIGHTLY_APP=.*/NIGHTLY_APP=Example_App/')" "NIGHTLY_APP" "nightly.conf"
bad_config "unquoted-leading-space" "$(conf_apk | sed 's/^NIGHTLY_APP=.*/NIGHTLY_APP= example-app/')" "NIGHTLY_APP" "nightly.conf"
bad_config "bad-host-shape" "$(conf_apk | sed 's#^NIGHTLY_HOST=.*#NIGHTLY_HOST=ftp://apps.example.org#')" "NIGHTLY_HOST" "nightly.conf"
bad_config "missing-rpm-task" "$(conf_apk | sed 's/^NIGHTLY_INSTALLABLES=.*/NIGHTLY_INSTALLABLES=RPM/')" "NIGHTLY_RPM_TASK" "nightly.conf"
bad_config "missing-gate" "$(conf_apk)
NIGHTLY_GATE=scripts/ci/missing.sh" "NIGHTLY_GATE" "nightly.conf"
bad_config "token-backslash" "$(conf_apk | sed 's|^NIGHTLY_TOKEN=.*|NIGHTLY_TOKEN=test\\token|')" "NIGHTLY_TOKEN" "nightly.conf"
assert_not_contains "config token-backslash: token not printed" "$ERR" 'test\token'
bad_config "token-quote" "$(conf_apk | sed 's|^NIGHTLY_TOKEN=.*|NIGHTLY_TOKEN=test"token|')" "NIGHTLY_TOKEN" "nightly.conf"
assert_not_contains "config token-quote: token not printed" "$ERR" 'test"token'
bad_config "token-space" "$(conf_apk | sed 's|^NIGHTLY_TOKEN=.*|NIGHTLY_TOKEN=test token|')" "NIGHTLY_TOKEN" "nightly.conf"
assert_not_contains "config token-space: token not printed" "$ERR" "test token"

bad_config "telemetry-url-only" "$(conf_apk)
NIGHTLY_TELEMETRY_URL=$TELEM_URL" "NIGHTLY_TELEMETRY_TOKEN" "nightly.conf"
assert_not_contains "config telemetry-url-only: url value not printed" "$ERR" "$TELEM_URL"
bad_config "telemetry-token-only" "$(conf_apk)
NIGHTLY_TELEMETRY_TOKEN=$TELEM_TOKEN" "NIGHTLY_TELEMETRY_URL" "nightly.conf"
assert_not_contains "config telemetry-token-only: token value not printed" "$ERR" "$TELEM_TOKEN"
bad_config "telemetry-blank-url" "$(conf_apk)
NIGHTLY_TELEMETRY_URL=
NIGHTLY_TELEMETRY_TOKEN=$TELEM_TOKEN" "NIGHTLY_TELEMETRY_URL" "nightly.conf"
assert_not_contains "config telemetry-blank-url: token value not printed" "$ERR" "$TELEM_TOKEN"
bad_config "telemetry-bad-url" "$(conf_apk)
NIGHTLY_TELEMETRY_URL=ftp://telemetry.example.net/v1/logs
NIGHTLY_TELEMETRY_TOKEN=$TELEM_TOKEN" "NIGHTLY_TELEMETRY_URL" "nightly.conf"
assert_not_contains "config telemetry-bad-url: url value not printed" "$ERR" "ftp://telemetry.example.net/v1/logs"
assert_not_contains "config telemetry-bad-url: token value not printed" "$ERR" "$TELEM_TOKEN"
bad_config "telemetry-url-quote" "$(conf_apk)
NIGHTLY_TELEMETRY_URL='https://telemetry.example.net/v1/logs\"'
NIGHTLY_TELEMETRY_TOKEN=$TELEM_TOKEN" "NIGHTLY_TELEMETRY_URL" "nightly.conf"
bad_config "telemetry-bad-token" "$(conf_apk)
NIGHTLY_TELEMETRY_URL=$TELEM_URL
NIGHTLY_TELEMETRY_TOKEN=bad telemetry token" "NIGHTLY_TELEMETRY_TOKEN" "nightly.conf"
assert_not_contains "config telemetry-bad-token: token value not printed" "$ERR" "bad telemetry token"

# ============================================================================
# 2. Dirty tree
# ============================================================================
APP="$TMP/dirty"
make_app "$APP" "$(conf_apk)"
echo "untracked" >"$APP/notes.txt"
reset_env
run_nightly "$APP" scripts/nightly.sh
assert_rc "dirty tree" 2
assert_contains "dirty tree says why" "$ERR" "uncommitted changes"
assert_empty_log "dirty tree: curl" "$CURL_LOG"
assert_empty_log "dirty tree: gate" "$GATE_LOG"
assert_empty_log "dirty tree: gradle" "$GRADLE_LOG"

# ============================================================================
# 3. HEAD is already the last Nightly's commit
# ============================================================================
APP="$TMP/skip"
make_app "$APP" "$(conf_apk)"
HEAD="$(g -C "$APP" rev-parse HEAD)"
reset_env
export CURL_LAST_BODY="{\"commit\":\"$HEAD\"}"
run_nightly "$APP" scripts/nightly.sh
assert_rc "skip when commit matches" 0
assert_contains "skip says the last Nightly is already at commit" "$OUT" "last Nightly is already at commit $HEAD"
assert_empty_log "skip: gate never runs" "$GATE_LOG"
assert_empty_log "skip: gradle never runs" "$GRADLE_LOG"
assert_contains "skip: checked last-nightly-commit" "$(cat "$CURL_LOG")" "$HOST/api/apps/$APPNAME/last-nightly-commit"
assert_not_contains "skip: no upload POST" "$(cat "$CURL_LOG")" "/nightlies"
assert_not_contains "skip: no Failed Attempt" "$(cat "$CURL_LOG")" "failed-attempts"
assert_empty_log "skip: GET has no auth" "$CURL_AUTH_LOG"

# ============================================================================
# 4. Full run with no previous Nightly: gate, build APK+RPM, upload
# ============================================================================
APP="$TMP/full"
make_app "$APP" "$(conf_apk_rpm)"
HEAD="$(g -C "$APP" rev-parse HEAD)"
reset_env
export SAGE_NIGHTLY_DATE=991231
run_nightly "$APP" scripts/nightly.sh
assert_rc "full run" 0
assert_contains "full run: output names the app" "$OUT" "$APPNAME"
assert_contains "full run: output names the date" "$OUT" "$DATE"
assert_contains "full run: output names the short sha" "$OUT" "${HEAD:0:7}"
assert_contains "full run: output names the arm64-v8a APK" "$OUT" "app-${YYMMDD}-arm64-v8a.apk"
assert_contains "full run: output names the x86_64 APK" "$OUT" "app-${YYMMDD}-x86_64.apk"
assert_contains "full run: output names the RPM" "$OUT" "example-app-nightly-${YYMMDD}.rpm"
assert_no_token_output "full run"

G="$(cat "$GRADLE_LOG")"
assert_contains "full run: gradle gets YYMMDD from the clock, not the env var" "$G" "DATE=$YYMMDD"
assert_not_contains "full run: gradle ignores exported SAGE_NIGHTLY_DATE" "$G" "DATE=991231"
assert_contains "full run: APK task" "$G" "ARG=:apps:android:collectReleaseApks"
assert_contains "full run: RPM task" "$G" "ARG=:apps:jvm:packageRpm"
assert_order "full run: APK built before RPM" "$GRADLE_LOG" "ARG=:apps:android:collectReleaseApks" "ARG=:apps:jvm:packageRpm"
assert_eq "full run: two gradle calls" "2" "$(grep -c '^ARG=' "$GRADLE_LOG")"

assert_contains "full run: gate ran without SAGE_NIGHTLY_DATE" "$(cat "$GATE_LOG")" "DATE=.__unset__"
assert_contains "full run: gate ran from app root" "$(cat "$GATE_LOG")" "PWD=$APP"

C="$(cat "$CURL_LOG")"
assert_contains "full run: GET last-nightly-commit" "$C" "URL:$HOST/api/apps/$APPNAME/last-nightly-commit"
assert_contains "full run: POST nightlies" "$C" "URL:$HOST/api/apps/$APPNAME/nightlies"
assert_contains "full run: metadata is empty changelog" "$C" "METADATA:{\"date\":\"$DATE\",\"commit\":\"$HEAD\",\"changelog\":[]}"
assert_contains "full run: metadata part first" "$C" "FORM:metadata=<"
assert_contains "full run: arm64-v8a APK part" "$C" "FORM:apk-arm64-v8a=@$APP/apps/android/build/outputs/release-apks/app-${YYMMDD}-arm64-v8a.apk"
assert_contains "full run: x86_64 APK part" "$C" "FORM:apk-x86_64=@$APP/apps/android/build/outputs/release-apks/app-${YYMMDD}-x86_64.apk"
assert_contains "full run: RPM part" "$C" "FORM:rpm=@$APP/apps/jvm/build/compose/binaries/main/rpm/example-app-nightly-${YYMMDD}.rpm"
assert_order "full run: arm64-v8a APK part before x86_64 APK part" "$CURL_LOG" "FORM:apk-arm64-v8a=@" "FORM:apk-x86_64=@"
assert_order "full run: x86_64 APK part before RPM part" "$CURL_LOG" "FORM:apk-x86_64=@" "FORM:rpm=@"
assert_not_contains "full run: never a plain apk part" "$C" "FORM:apk=@"
assert_not_contains "full run: token never in curl argv" "$C" "$TOKEN"
assert_not_contains "full run: no Failed Attempt" "$C" "failed-attempts"
assert_contains "full run: token in -K config" "$(cat "$CURL_AUTH_LOG")" "header = \"Authorization: Bearer $TOKEN\""
assert_eq "full run: one auth config (upload only)" "1" "$(grep -c '=== config ===' "$CURL_AUTH_LOG")"
assert_eq "full run: every curl call starts with -q" "$(grep -c '^ARG:-q$' "$CURL_LOG")" "$(grep -c '^=== call ===$' "$CURL_LOG")"
assert_contains "full run: curl connect timeout" "$C" "ARG:--connect-timeout"
assert_contains "full run: GET max-time 60" "$C" "ARG:--max-time"
assert_contains "full run: upload max-time 3600" "$C" "ARG:3600"

# ============================================================================
# 5. Previous commit present: changelog order and JSON escaping
# ============================================================================
APP="$TMP/changelog"
make_app "$APP" "$(conf_apk)"
HEAD="$(g -C "$APP" rev-parse HEAD)"
FIRST="$(g -C "$APP" rev-list --max-parents=0 HEAD)"
reset_env
export CURL_LAST_BODY="{\"commit\":\"$FIRST\"}"
run_nightly "$APP" scripts/nightly.sh
assert_rc "changelog run" 0
esc2='Fix \"quoted\"\tand back\\slash'
expected_meta='{"date":"'"$DATE"'","commit":"'"$HEAD"'","changelog":["Add nightly script","'"$esc2"'"]}'
assert_contains "changelog: newest first and escaped" "$(cat "$CURL_LOG")" "METADATA:$expected_meta"
assert_not_contains "changelog: raw quote not unescaped" "$(cat "$CURL_LOG")" 'METADATA:{"date":"'"$DATE"'","commit":"'"$HEAD"'","changelog":["Add nightly script","Fix "'
assert_contains "changelog: gate without SAGE_NIGHTLY_DATE" "$(cat "$GATE_LOG")" "DATE=.__unset__"
assert_no_token_output "changelog run"

# Unknown previous commit: changelog is empty, run still succeeds.
reset_env
export CURL_LAST_BODY='{"commit":"ffffffffffffffffffffffffffffffffffffffff"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "unknown previous commit still publishes" 0
assert_contains "unknown previous commit: empty changelog" "$(cat "$CURL_LOG")" "METADATA:{\"date\":\"$DATE\",\"commit\":\"$HEAD\",\"changelog\":[]}"

# ============================================================================
# 6. Gate failure -> Failed Attempt, no build, no upload
# ============================================================================
APP="$TMP/gatefail"
make_app "$APP" "$(conf_apk)"
HEAD="$(g -C "$APP" rev-parse HEAD)"
reset_env
export FAKE_GATE_FAIL=1
run_nightly "$APP" scripts/nightly.sh
assert_rc "gate failure" 1
assert_contains "gate failure: gate ran" "$(cat "$GATE_LOG")" "ARG="
assert_empty_log "gate failure: no build" "$GRADLE_LOG"
C="$(cat "$CURL_LOG")"
assert_contains "gate failure: Failed Attempt URL" "$C" "URL:$HOST/api/apps/$APPNAME/failed-attempts"
assert_contains "gate failure: Failed Attempt body" "$C" "DATA:{\"date\":\"$DATE\",\"commit\":\"$HEAD\"}"
assert_contains "gate failure: JSON content type" "$C" "HEADER:Content-Type: application/json"
assert_not_contains "gate failure: no upload" "$C" "URL:$HOST/api/apps/$APPNAME/nightlies"
assert_not_contains "gate failure: token not in argv" "$C" "$TOKEN"
assert_contains "gate failure: token in -K config" "$(cat "$CURL_AUTH_LOG")" "header = \"Authorization: Bearer $TOKEN\""
assert_eq "gate failure: Failed Attempt curl starts with -q" "ARG:-q" "$(grep -A1 '^=== call ===$' "$CURL_LOG" | sed -n '2p')"
assert_contains "gate failure: Failed Attempt has timeouts" "$C" "ARG:--connect-timeout"
assert_contains "gate failure: Failed Attempt max-time 60" "$C" "ARG:--max-time"
assert_eq "gate failure: Failed Attempt posted once" "1" "$(grep -c 'URL:.*failed-attempts' "$CURL_LOG")"
assert_no_token_output "gate failure"

# ============================================================================
# 7. Build failure -> Failed Attempt, no upload
# ============================================================================
APP="$TMP/buildfail"
make_app "$APP" "$(conf_apk)"
HEAD="$(g -C "$APP" rev-parse HEAD)"
reset_env
export FAKE_GRADLE_FAIL=1
run_nightly "$APP" scripts/nightly.sh
assert_rc "build failure" 1
assert_contains "build failure: gradle ran" "$(cat "$GRADLE_LOG")" "ARG=:apps:android:collectReleaseApks"
C="$(cat "$CURL_LOG")"
assert_contains "build failure: Failed Attempt body" "$C" "DATA:{\"date\":\"$DATE\",\"commit\":\"$HEAD\"}"
assert_not_contains "build failure: no upload" "$C" "/nightlies"
assert_eq "build failure: Failed Attempt posted once" "1" "$(grep -c 'URL:.*failed-attempts' "$CURL_LOG")"
assert_no_token_output "build failure"

# ============================================================================
# 8. Artifact discovery: RPM exactly one file, APK one per ABI (arm64-v8a, x86_64)
# ============================================================================
run_artifact_failure() { # run_artifact_failure <name> <conf> <gradle-env assignments...> <label>
  local name="$1" conf="$2" label="$3"
  shift 3
  APP="$TMP/$name"
  make_app "$APP" "$conf"
  reset_env
  for _e in "$@"; do export "$_e"; done
  run_nightly "$APP" scripts/nightly.sh
  assert_rc "$label" 1
  C="$(cat "$CURL_LOG")"
  assert_contains "$label: Failed Attempt posted" "$C" "URL:$HOST/api/apps/$APPNAME/failed-attempts"
  assert_not_contains "$label: no upload" "$C" "/nightlies"
  assert_no_token_output "$label"
}

run_artifact_failure "apk-missing-arm64" "$(conf_apk)" "missing arm64-v8a APK" FAKE_APK_ARM64=0
assert_contains "missing arm64-v8a APK: message names found" "$ERR" "found 1: app-${YYMMDD}-x86_64.apk"
assert_contains "missing arm64-v8a APK: message says to set abiApks" "$ERR" "set abiApks = true"
run_artifact_failure "apk-missing-x86-64" "$(conf_apk)" "missing x86_64 APK" FAKE_APK_X86_64=0
assert_contains "missing x86_64 APK: message names found" "$ERR" "found 1: app-${YYMMDD}-arm64-v8a.apk"
assert_contains "missing x86_64 APK: message says to set abiApks" "$ERR" "set abiApks = true"
run_artifact_failure "apk-universal-only" "$(conf_apk)" "only a universal APK" FAKE_APK_ARM64=0 FAKE_APK_X86_64=0 "FAKE_APK_EXTRA_NAME=app-${YYMMDD}-universal.apk"
assert_contains "only a universal APK: message names found" "$ERR" "found 1: app-${YYMMDD}-universal.apk"
assert_contains "only a universal APK: message says to set abiApks" "$ERR" "set abiApks = true"
run_artifact_failure "apk-none" "$(conf_apk)" "no APKs" FAKE_APK_ARM64=0 FAKE_APK_X86_64=0
assert_contains "no APKs: message names none found" "$ERR" "found 0: none"
assert_contains "no APKs: message says to set abiApks" "$ERR" "set abiApks = true"
run_artifact_failure "apk-universal" "$(conf_apk)" "universal APK" "FAKE_APK_EXTRA_NAME=app-${YYMMDD}-universal.apk"
assert_contains "universal APK: message names found" "$ERR" "app-${YYMMDD}-universal.apk"
assert_contains "universal APK: message says to set abiApks" "$ERR" "set abiApks = true"
run_artifact_failure "apk-extra" "$(conf_apk)" "extra APK" "FAKE_APK_EXTRA_NAME=app-extra-${YYMMDD}.apk"
assert_contains "extra APK: message names found" "$ERR" "app-extra-${YYMMDD}.apk"
assert_contains "extra APK: message says to set abiApks" "$ERR" "set abiApks = true"
run_artifact_failure "apk-x86-not-x86-64" "$(conf_apk)" "x86 APK does not match x86_64" FAKE_APK_X86_64=0 "FAKE_APK_EXTRA_NAME=app-${YYMMDD}-x86.apk"
assert_contains "x86 APK: message names x86 file" "$ERR" "app-${YYMMDD}-x86.apk"
run_artifact_failure "apk-semicolon" "$(conf_apk)" "APK path with semicolon" 'FAKE_APK_ARM64_NAME=app;bad-arm64-v8a.apk'
assert_contains "APK path with semicolon: clear message" "$ERR" "artifact path contains an unsafe character"
run_artifact_failure "apk-quote" "$(conf_apk)" "APK path with double quote" 'FAKE_APK_ARM64_NAME=app"bad-arm64-v8a.apk'
assert_contains "APK path with double quote: clear message" "$ERR" "artifact path contains an unsafe character"
run_artifact_failure "rpm-zero" "$(conf_rpm)" "zero RPMs" FAKE_RPM_COUNT=0
run_artifact_failure "rpm-two" "$(conf_rpm)" "two RPMs in module path wildcard" FAKE_RPM_COUNT=2
assert_eq "two RPMs: discovered in derived apps/jvm module dir" "2" "$(find "$TMP/rpm-two/apps/jvm/build/compose/binaries/main/rpm" -name '*.rpm' | wc -l | tr -d ' ')"

# Each RPM task has its own folder, and a file this run did not build is never uploaded: neither one
# from an earlier night nor one the Gate built.
stale_rpm() { # stale_rpm <label> <conf> <folder>
  local label="$1" conf="$2" dir="apps/jvm/build/compose/binaries/$3/rpm"
  APP="$TMP/stale-$3"
  make_app "$APP" "$conf"
  mkdir -p "$APP/$dir"
  : >"$APP/$dir/last-night.rpm"
  reset_env
  export FAKE_GATE_LEAVES="$dir/from-the-gate.rpm"
  run_nightly "$APP" scripts/nightly.sh
  assert_rc "$label, stale files" 0
  assert_eq "$label, stale files: only this run's is uploaded" "FORM:rpm=@$APP/$dir/example-app-nightly-${YYMMDD}.rpm" "$(grep 'FORM:rpm' "$CURL_LOG")"
  run_artifact_failure "stale-only-$3" "$conf" "$label, only a stale file" FAKE_RPM_COUNT=0 "FAKE_GATE_LEAVES=$dir/from-the-gate.rpm"
  assert_contains "$label, only a stale file: found none" "$ERR" "$dir, found 0"
}
stale_rpm "packageRpm" "$(conf_rpm)" main
stale_rpm "packageReleaseRpm" "$(conf_release_rpm)" main-release

# A task with no module is a configuration error before anything runs.
APP="$TMP/no-module"
make_app "$APP" "$(conf_apk | sed 's/^NIGHTLY_APK_TASK=.*/NIGHTLY_APK_TASK=collectReleaseApks/')"
reset_env
run_nightly "$APP" scripts/nightly.sh
assert_rc "task with no module" 2
assert_contains "task with no module: names the key" "$ERR" "NIGHTLY_APK_TASK"
assert_empty_log "task with no module: curl" "$CURL_LOG"
assert_empty_log "task with no module: gate" "$GATE_LOG"
assert_empty_log "task with no module: gradle" "$GRADLE_LOG"

# ============================================================================
# Host check failures: exit 1, nothing built, no Failed Attempt
# ============================================================================
APP="$TMP/hostfail"
make_app "$APP" "$(conf_apk)"

reset_env
export CURL_LAST_FAIL=1
run_nightly "$APP" scripts/nightly.sh
assert_rc "last-nightly-commit unreachable" 1
assert_empty_log "host unreachable: gate" "$GATE_LOG"
assert_empty_log "host unreachable: gradle" "$GRADLE_LOG"
assert_not_contains "host unreachable: no Failed Attempt" "$(cat "$CURL_LOG")" "failed-attempts"

reset_env
export CURL_LAST_STATUS=500 CURL_LAST_BODY='{"error":"broken"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "last-nightly-commit non-200" 1
assert_contains "last-nightly-commit non-200: reports status" "$ERR" "500"
assert_empty_log "host non-200: gate" "$GATE_LOG"
assert_empty_log "host non-200: gradle" "$GRADLE_LOG"
assert_not_contains "host non-200: no Failed Attempt" "$(cat "$CURL_LOG")" "failed-attempts"

reset_env
export CURL_LAST_BODY='not json'
run_nightly "$APP" scripts/nightly.sh
assert_rc "last-nightly-commit unparsable" 1
assert_empty_log "host unparsable: gate" "$GATE_LOG"
assert_empty_log "host unparsable: gradle" "$GRADLE_LOG"
assert_not_contains "host unparsable: no Failed Attempt" "$(cat "$CURL_LOG")" "failed-attempts"

reset_env
export CURL_LAST_BODY='{"commit":"--output=/tmp/evil"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "last-nightly-commit --output value rejected" 1
assert_empty_log "host --output value: gate" "$GATE_LOG"
assert_empty_log "host --output value: gradle" "$GRADLE_LOG"
assert_not_contains "host --output value: no Failed Attempt" "$(cat "$CURL_LOG")" "failed-attempts"

reset_env
export CURL_LAST_BODY='{"commit":"deadbeef"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "last-nightly-commit short hex rejected" 1
assert_empty_log "host short hex: gate" "$GATE_LOG"
assert_empty_log "host short hex: gradle" "$GRADLE_LOG"
assert_not_contains "host short hex: no Failed Attempt" "$(cat "$CURL_LOG")" "failed-attempts"

# ============================================================================
# 9. Upload responses
# ============================================================================
APP="$TMP/upload"
make_app "$APP" "$(conf_apk)"
HEAD="$(g -C "$APP" rev-parse HEAD)"

reset_env
export CURL_UPLOAD_STATUS=409
export CURL_UPLOAD_BODY='{"error":"A Nightly already exists for that date"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "409 duplicate date is success" 0
assert_contains "409 duplicate date says already published" "$OUT" "already published"
C="$(cat "$CURL_LOG")"
assert_contains "409 duplicate date: upload attempted" "$C" "URL:$HOST/api/apps/$APPNAME/nightlies"
assert_not_contains "409 duplicate date: no Failed Attempt" "$C" "failed-attempts"
assert_no_token_output "409 duplicate date"

reset_env
export CURL_UPLOAD_STATUS=409
export CURL_UPLOAD_BODY='{"error":"Nightly date is outside the retention window"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "409 retention window is failure" 1
C="$(cat "$CURL_LOG")"
assert_contains "409 retention window: Failed Attempt posted" "$C" "DATA:{\"date\":\"$DATE\",\"commit\":\"$HEAD\"}"
assert_not_contains "409 retention window: token not in argv" "$C" "$TOKEN"
assert_no_token_output "409 retention window"

reset_env
export CURL_UPLOAD_STATUS=500
export CURL_UPLOAD_BODY='{"error":"internal"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "upload 500" 1
assert_contains "upload 500: reports status" "$ERR" "500"
assert_contains "upload 500: Failed Attempt posted" "$(cat "$CURL_LOG")" "URL:$HOST/api/apps/$APPNAME/failed-attempts"
assert_eq "upload 500: Failed Attempt posted once" "1" "$(grep -c 'URL:.*failed-attempts' "$CURL_LOG")"
assert_no_token_output "upload 500"

reset_env
export CURL_UPLOAD_STATUS=401
export CURL_UPLOAD_BODY='{"error":"unauthorized"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "upload 401" 1
assert_contains "upload 401: reports status" "$ERR" "401"
assert_contains "upload 401: Failed Attempt posted" "$(cat "$CURL_LOG")" "URL:$HOST/api/apps/$APPNAME/failed-attempts"
assert_no_token_output "upload 401"

reset_env
export CURL_UPLOAD_FAIL=1
run_nightly "$APP" scripts/nightly.sh
assert_rc "upload network error" 1
assert_contains "upload network error: Failed Attempt posted" "$(cat "$CURL_LOG")" "URL:$HOST/api/apps/$APPNAME/failed-attempts"
assert_no_token_output "upload network error"

# ============================================================================
# 10. A Failed Attempt that cannot be reported is a warning, still exit 1
# ============================================================================
reset_env
export FAKE_GATE_FAIL=1
export CURL_FAILED_STATUS=500
export CURL_FAILED_BODY='{"error":"nope"}'
run_nightly "$APP" scripts/nightly.sh
assert_rc "Failed Attempt POST 500 still exits 1" 1
assert_contains "Failed Attempt POST 500 warns" "$ERR" "warning:"
assert_no_token_output "Failed Attempt POST 500"

reset_env
export FAKE_GATE_FAIL=1
export CURL_FAILED_FAIL=1
run_nightly "$APP" scripts/nightly.sh
assert_rc "Failed Attempt POST unreachable still exits 1" 1
assert_contains "Failed Attempt POST unreachable warns" "$ERR" "warning:"
assert_no_token_output "Failed Attempt POST unreachable"

# ============================================================================
# 11. Help and unknown options
# ============================================================================
APP="$TMP/help"
make_app "$APP" "$(conf_apk)"
reset_env
run_nightly "$APP" scripts/nightly.sh --help
assert_rc "--help" 0
assert_contains "--help prints usage" "$OUT" "Usage: scripts/nightly.sh"
assert_empty_log "--help: no curl" "$CURL_LOG"
assert_empty_log "--help: no gate" "$GATE_LOG"
assert_empty_log "--help: no gradle" "$GRADLE_LOG"

reset_env
run_nightly "$APP" scripts/nightly.sh -h
assert_rc "-h" 0
assert_contains "-h prints usage" "$OUT" "Usage: scripts/nightly.sh"

reset_env
run_nightly "$APP" scripts/nightly.sh --bogus
assert_rc "unknown option" 2
assert_contains "unknown option names argument" "$ERR" "unknown argument"
assert_empty_log "unknown option: no curl" "$CURL_LOG"
assert_empty_log "unknown option: no gate" "$GATE_LOG"
assert_empty_log "unknown option: no gradle" "$GRADLE_LOG"

# ============================================================================
# 12. Entry-point template: executable, byte-identical copy, missing-submodule message
# ============================================================================
if [ -x "$TEMPLATE" ]; then ok; else bad "template is executable"; fi
APP="$TMP/template"
make_app "$APP" "$(conf_apk)"
if cmp -s "$TEMPLATE" "$APP/scripts/nightly.sh"; then ok; else bad "app entry point is a byte-identical copy of the template"; fi
while IFS= read -r line; do
  if grep -qxF -- "$line" "$SCRIPTS/README.md"; then ok; else bad "template: scripts/README.md quotes it as it is: $line"; fi
done <"$TEMPLATE"

MISSING="$TMP/missing"
mkdir -p "$MISSING/scripts"
cp -p "$TEMPLATE" "$MISSING/scripts/nightly.sh"
chmod +x "$MISSING/scripts/nightly.sh"
reset_env
run_nightly "$MISSING" scripts/nightly.sh
assert_rc "missing sage/ submodule" 2
assert_contains "missing sage/: first line" "$ERR" "error: sage/scripts/nightly.sh is missing: the SAGE submodule is not initialised, or is too old to have it."
assert_contains "missing sage/: second line" "$ERR" "       run: git submodule update --init sage"
assert_empty_log "missing sage/: no curl" "$CURL_LOG"
assert_empty_log "missing sage/: no gate" "$GATE_LOG"
assert_empty_log "missing sage/: no gradle" "$GRADLE_LOG"

mkdir -p "$MISSING/sage/scripts"
reset_env
run_nightly "$MISSING" scripts/nightly.sh
assert_rc "missing shared script" 2
assert_contains "missing shared script: first line" "$ERR" "error: sage/scripts/nightly.sh is missing: the SAGE submodule is not initialised, or is too old to have it."
assert_contains "missing shared script: second line" "$ERR" "       run: git submodule update --init sage"
assert_empty_log "missing shared script: no curl" "$CURL_LOG"

# ============================================================================
# 13. Running from a subdirectory or from inside sage/ resolves the app root
# ============================================================================
APP="$TMP/subdir"
make_app "$APP" "$(conf_apk)"
HEAD="$(g -C "$APP" rev-parse HEAD)"
reset_env
run_nightly "$APP/src" ../scripts/nightly.sh
assert_rc "from a subdirectory" 0
assert_contains "from a subdirectory: gate at app root" "$(cat "$GATE_LOG")" "PWD=$APP"
assert_contains "from a subdirectory: gradle at app root" "$(cat "$GRADLE_LOG")" "PWD=$APP"
assert_contains "from a subdirectory: metadata" "$(cat "$CURL_LOG")" "METADATA:{\"date\":\"$DATE\",\"commit\":\"$HEAD\",\"changelog\":[]}"

reset_env
run_nightly "$APP/sage" ../scripts/nightly.sh
assert_rc "from inside sage/" 0
assert_contains "from inside sage/: gate at app root" "$(cat "$GATE_LOG")" "PWD=$APP"
assert_contains "from inside sage/: gradle at app root" "$(cat "$GRADLE_LOG")" "PWD=$APP"
assert_contains "from inside sage/: metadata" "$(cat "$CURL_LOG")" "METADATA:{\"date\":\"$DATE\",\"commit\":\"$HEAD\",\"changelog\":[]}"

# ============================================================================
# 14. Config syntax: quotes, comments (including quoted #), no expansion
# ============================================================================
APP="$TMP/syntax"
make_app "$APP" "$(cat <<'EOF'
# nightly settings for the app
NIGHTLY_APP="example-app" # the hosted app name
NIGHTLY_HOST='https://apps.example.org/'   # trailing slash stripped
NIGHTLY_TOKEN='test-token-#123-$HOME' # quoted # and literal $HOME
NIGHTLY_INSTALLABLES="APK" # kinds
NIGHTLY_APK_TASK=':apps:android:collectReleaseApks'
NIGHTLY_GATE=scripts/ci/verify.sh
EOF
)"
HEAD="$(g -C "$APP" rev-parse HEAD)"
reset_env
run_nightly "$APP" scripts/nightly.sh
assert_rc "config syntax run" 0
C="$(cat "$CURL_LOG")"
assert_contains "config syntax: host trailing slash stripped" "$C" "URL:$HOST/api/apps/$APPNAME/last-nightly-commit"
assert_not_contains "config syntax: no double slash" "$C" "$HOST//api"
assert_contains "config syntax: metadata" "$C" "METADATA:{\"date\":\"$DATE\",\"commit\":\"$HEAD\",\"changelog\":[]}"
literal_auth='header = "Authorization: Bearer test-token-#123-$HOME"'
assert_contains "config syntax: quoted # kept and no expansion" "$(cat "$CURL_AUTH_LOG")" "$literal_auth"
assert_not_contains "config syntax: token not on stdout" "$OUT" 'test-token-#123-$HOME'
assert_not_contains "config syntax: token not on stderr" "$ERR" 'test-token-#123-$HOME'

# ============================================================================
# 15. Telemetry endpoint: Installable builds only, Gate always without it
# ============================================================================
APP="$TMP/telemetry-set"
make_app "$APP" "$(conf_telemetry_apk_rpm)"
reset_env
run_nightly "$APP" scripts/nightly.sh
assert_rc "telemetry set" 0
assert_env_has "telemetry set: build sees URL" "$GRADLE_LOG" SAGE_TELEMETRY_BUILD_URL "$TELEM_URL"
assert_env_has "telemetry set: build sees token" "$GRADLE_LOG" SAGE_TELEMETRY_BUILD_TOKEN "$TELEM_TOKEN"
assert_eq "telemetry set: URL in every Installable build" "2" "$(grep -cxF -- "ENV:SAGE_TELEMETRY_BUILD_URL=$TELEM_URL" "$GRADLE_LOG")"
assert_eq "telemetry set: token in every Installable build" "2" "$(grep -cxF -- "ENV:SAGE_TELEMETRY_BUILD_TOKEN=$TELEM_TOKEN" "$GRADLE_LOG")"
assert_env_absent "telemetry set: build has no NIGHTLY_TELEMETRY_URL" "$GRADLE_LOG" NIGHTLY_TELEMETRY_URL
assert_env_absent "telemetry set: build has no NIGHTLY_TELEMETRY_TOKEN" "$GRADLE_LOG" NIGHTLY_TELEMETRY_TOKEN
assert_env_absent "telemetry set: gate has no build URL" "$GATE_LOG" SAGE_TELEMETRY_BUILD_URL
assert_env_absent "telemetry set: gate has no build token" "$GATE_LOG" SAGE_TELEMETRY_BUILD_TOKEN
assert_env_absent "telemetry set: gate has no NIGHTLY_TELEMETRY_URL" "$GATE_LOG" NIGHTLY_TELEMETRY_URL
assert_env_absent "telemetry set: gate has no NIGHTLY_TELEMETRY_TOKEN" "$GATE_LOG" NIGHTLY_TELEMETRY_TOKEN
assert_not_contains "telemetry set: gate sees no URL" "$(cat "$GATE_LOG")" "$TELEM_URL"
assert_not_contains "telemetry set: gate sees no token" "$(cat "$GATE_LOG")" "$TELEM_TOKEN"
assert_no_telemetry_token_output "telemetry set"
assert_no_stub_arg_token "telemetry set: gradle" "$GRADLE_LOG"
assert_no_stub_arg_token "telemetry set: gate" "$GATE_LOG"

APP="$TMP/telemetry-absent"
make_app "$APP" "$(conf_apk)"
reset_env
export NIGHTLY_TELEMETRY_URL="https://caller.example.net/v1/logs"
export NIGHTLY_TELEMETRY_TOKEN="caller-nightly-telemetry-token"
export SAGE_TELEMETRY_BUILD_URL="https://caller.example.net/build"
export SAGE_TELEMETRY_BUILD_TOKEN="caller-build-telemetry-token"
run_nightly "$APP" scripts/nightly.sh
assert_rc "telemetry absent with caller env" 0
assert_env_absent "telemetry absent: build has no build URL" "$GRADLE_LOG" SAGE_TELEMETRY_BUILD_URL
assert_env_absent "telemetry absent: build has no build token" "$GRADLE_LOG" SAGE_TELEMETRY_BUILD_TOKEN
assert_env_absent "telemetry absent: gate has no build URL" "$GATE_LOG" SAGE_TELEMETRY_BUILD_URL
assert_env_absent "telemetry absent: gate has no build token" "$GATE_LOG" SAGE_TELEMETRY_BUILD_TOKEN
assert_env_absent "telemetry absent: build has no NIGHTLY_TELEMETRY_URL" "$GRADLE_LOG" NIGHTLY_TELEMETRY_URL
assert_env_absent "telemetry absent: build has no NIGHTLY_TELEMETRY_TOKEN" "$GRADLE_LOG" NIGHTLY_TELEMETRY_TOKEN
assert_env_absent "telemetry absent: gate has no NIGHTLY_TELEMETRY_URL" "$GATE_LOG" NIGHTLY_TELEMETRY_URL
assert_env_absent "telemetry absent: gate has no NIGHTLY_TELEMETRY_TOKEN" "$GATE_LOG" NIGHTLY_TELEMETRY_TOKEN
assert_not_contains "telemetry absent: caller nightly token not in build" "$(cat "$GRADLE_LOG")" "caller-nightly-telemetry-token"
assert_not_contains "telemetry absent: caller build token not in build" "$(cat "$GRADLE_LOG")" "caller-build-telemetry-token"
assert_not_contains "telemetry absent: caller nightly token not in gate" "$(cat "$GATE_LOG")" "caller-nightly-telemetry-token"
assert_not_contains "telemetry absent: caller build token not in gate" "$(cat "$GATE_LOG")" "caller-build-telemetry-token"
assert_not_contains "telemetry absent: caller build token not on stdout" "$OUT" "caller-build-telemetry-token"
assert_not_contains "telemetry absent: caller build token not on stderr" "$ERR" "caller-build-telemetry-token"

APP="$TMP/telemetry-buildfail"
make_app "$APP" "$(conf_telemetry_apk_rpm)"
reset_env
export FAKE_GRADLE_FAIL=1
run_nightly "$APP" scripts/nightly.sh
assert_rc "telemetry build failure" 1
assert_no_telemetry_token_output "telemetry build failure"
assert_no_stub_arg_token "telemetry build failure: gradle" "$GRADLE_LOG"
assert_no_stub_arg_token "telemetry build failure: gate" "$GATE_LOG"

APP="$TMP/telemetry-gatefail"
make_app "$APP" "$(conf_telemetry_apk_rpm)"
reset_env
export FAKE_GATE_FAIL=1
run_nightly "$APP" scripts/nightly.sh
assert_rc "telemetry gate failure" 1
assert_no_telemetry_token_output "telemetry gate failure"
assert_no_stub_arg_token "telemetry gate failure: gate" "$GATE_LOG"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
