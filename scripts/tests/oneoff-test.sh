#!/usr/bin/env bash
#
# oneoff-test.sh — tests for scripts/oneoff.sh and scripts/templates/oneoff-entry-point.sh.
#
# Builds throwaway git apps in a temp directory, each with a real sage/ submodule whose upstream
# holds the shared oneoff script and two commits (differing marker and pinned commit), a fake gate,
# a fake Gradle wrapper, a fake `date` pinned to one UTC day, and a fake `curl` that records every
# argument, every -K config file and the multipart metadata/body contents. No network, no Gradle,
# no host and no real HOME.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/oneoff-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
ONEOFF="$SCRIPTS/oneoff.sh"
TEMPLATE="$SCRIPTS/templates/oneoff-entry-point.sh"
APP_SH="$SCRIPTS/lib/app.sh"
CONF_SH="$SCRIPTS/lib/nightly-conf.sh"
INSTALLABLES_SH="$SCRIPTS/lib/installables.sh"
WT_LIB="$SCRIPTS/worktree-lib.sh"
WT_RM="$SCRIPTS/worktree-rm.sh"

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"   # physical: /var/folders is a symlink on macOS
trap '/bin/rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"
mkdir -p "$HOME"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE

TMPDIR="$TMP/sys-tmp"
mkdir -p "$TMPDIR"
export TMPDIR

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_ne() { if [ "$2" != "$3" ]; then ok; else bad "$1: expected something other than '$2'"; fi; }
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
[ -f "$ONEOFF" ] || fatal "script not found: $ONEOFF"
[ -f "$TEMPLATE" ] || fatal "template not found: $TEMPLATE"
[ -f "$APP_SH" ] || fatal "app library not found: $APP_SH"
[ -f "$CONF_SH" ] || fatal "config library not found: $CONF_SH"
[ -f "$INSTALLABLES_SH" ] || fatal "installables library not found: $INSTALLABLES_SH"
[ -f "$WT_LIB" ] || fatal "worktree library not found: $WT_LIB"
[ -f "$WT_RM" ] || fatal "worktree-rm script not found: $WT_RM"

mkdir -p "$TMP/bin"
export PATH="$TMP/bin:$PATH"
export CURL_LOG="$TMP/curl.log"
export CURL_AUTH_LOG="$TMP/curl-auth.log"
export GRADLE_LOG="$TMP/gradle.log"
export GATE_LOG="$TMP/gate.log"
export ORDER_LOG="$TMP/order.log"
: >"$CURL_LOG"; : >"$CURL_AUTH_LOG"; : >"$GRADLE_LOG"; : >"$GATE_LOG"; : >"$ORDER_LOG"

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

# ---- fake curl: records argv, -K content/mode and metadata/body at call time --------------------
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
        { echo "=== config ==="; printf 'MODE:%s\n' "$(ls -l "$cfg" | cut -c1-10)"; cat "$cfg"; echo; } >>"$authlog"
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
  */api/apps/*/one-off-builds)
    if [ "${CURL_UPLOAD_FAIL:-0}" = 1 ]; then echo "curl: (7) fake connection refused" >&2; exit 7; fi
    status="${CURL_UPLOAD_STATUS:-201}"
    if [ -n "${CURL_UPLOAD_BODY+x}" ]; then body="$CURL_UPLOAD_BODY"; else body='{"ok":true}'; fi ;;
  *) echo "fake curl: unexpected URL: $url" >&2; exit 98 ;;
esac

if [ -n "$out" ]; then printf '%s' "$body" >"$out"; else printf '%s' "$body"; fi
if [ -n "$writeout" ]; then printf '%s' "$status"; fi
exit 0
SCRIPT
chmod +x "$TMP/bin/curl"

g() { git -c protocol.file.allow=always -c init.defaultBranch=main -c advice.defaultBranchName=false "$@"; }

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

# ---- SAGE upstream: two commits, PINA with marker A and PINB with marker B -----------------------
SAGE_UP="$TMP/sage-up.git"
SAGE_SRC="$TMP/sage-src"
g init -q --bare "$SAGE_UP"
g init -q "$SAGE_SRC"
mkdir -p "$SAGE_SRC/scripts/lib" "$SAGE_SRC/scripts/templates"
cp "$ONEOFF" "$SAGE_SRC/scripts/oneoff.sh"
cp "$WT_LIB" "$SAGE_SRC/scripts/worktree-lib.sh"
cp "$WT_RM" "$SAGE_SRC/scripts/worktree-rm.sh"
cp "$APP_SH" "$SAGE_SRC/scripts/lib/app.sh"
cp "$CONF_SH" "$SAGE_SRC/scripts/lib/nightly-conf.sh"
cp "$INSTALLABLES_SH" "$SAGE_SRC/scripts/lib/installables.sh"
cp "$TEMPLATE" "$SAGE_SRC/scripts/templates/oneoff-entry-point.sh"
chmod +x "$SAGE_SRC/scripts/oneoff.sh" "$SAGE_SRC/scripts/worktree-rm.sh"
echo "A" >"$SAGE_SRC/marker"
g -C "$SAGE_SRC" add -A
g -C "$SAGE_SRC" commit -qm "sage A"
PINA="$(g -C "$SAGE_SRC" rev-parse HEAD)"
g -C "$SAGE_SRC" remote add origin "$SAGE_UP"
g -C "$SAGE_SRC" push -q origin main 2>/dev/null
echo "B" >"$SAGE_SRC/marker"
g -C "$SAGE_SRC" commit -qam "sage B"
PINB="$(g -C "$SAGE_SRC" rev-parse HEAD)"
g -C "$SAGE_SRC" push -q origin main 2>/dev/null

# make_app <dir> <conf text>: a fresh app repo with the oneoff entry point, fake gate and Gradle,
# sage/ as a real submodule, and two commits: the first pins PINA, HEAD pins PINB.
make_app() {
  local dir="$1" conf="$2"
  rm -rf "$dir"
  mkdir -p "$dir/sage-tmp" "$dir/scripts/ci" "$dir/.sage" "$dir/src"
  rmdir "$dir/sage-tmp"
  cp -p "$TEMPLATE" "$dir/scripts/oneoff.sh"
  chmod +x "$dir/scripts/oneoff.sh"
  echo "app" >"$dir/src/README"
  printf 'local.properties\nbuild/\n' >"$dir/.gitignore"

  cat >"$dir/gradlew" <<'GRADLE'
#!/usr/bin/env bash
set -u
log="${GRADLE_LOG:?}"
{
  printf 'PWD=%s\n' "$(pwd)"
  printf 'DATE=%s\n' "${SAGE_NIGHTLY_DATE-.__unset__}"
  printf 'ARG=%s\n' "$*"
  env | sed 's/^/ENV:/' | sort
  if [ -f sage/marker ]; then printf 'SAGE_MARKER=%s\n' "$(cat sage/marker)"; fi
  if [ -f local.properties ]; then printf 'LOCAL_PROPS=%s\n' "$(cat local.properties)"; fi
  if [ -e sage/.git ]; then
    gd="$(git -C sage rev-parse --absolute-git-dir 2>/dev/null)"
    if [ -f "$gd/objects/info/alternates" ]; then printf 'ALTERNATES=%s\n' "$(cat "$gd/objects/info/alternates")"; fi
  fi
} >>"$log"
printf 'gradle\n' >>"${ORDER_LOG:?}"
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
  if [ -f sage/marker ]; then printf 'SAGE_MARKER=%s\n' "$(cat sage/marker)"; fi
} >>"${GATE_LOG:?}"
printf 'gate\n' >>"${ORDER_LOG:?}"
echo "fake gate ran"
if [ -n "${FAKE_GATE_LEAVES:-}" ]; then mkdir -p "$(dirname "$FAKE_GATE_LEAVES")"; : >"$FAKE_GATE_LEAVES"; fi
if [ "${FAKE_GATE_FAIL:-0}" = 1 ]; then echo "fake gate failed" >&2; exit 1; fi
exit 0
GATE
  chmod +x "$dir/scripts/ci/verify.sh"

  printf '%s\n' "$conf" >"$dir/.sage/nightly.conf"

  g init -q -b main "$dir"
  g -C "$dir" submodule add -q "$SAGE_UP" sage 2>/dev/null
  g -C "$dir/sage" checkout -q --detach "$PINA"
  g -C "$dir" add -A
  g -C "$dir" commit -qm "app pinned at sage A"
  g -C "$dir/sage" checkout -q --detach "$PINB"
  g -C "$dir" add -A
  g -C "$dir" commit -qm "app pinned at sage B"
  echo "sdk.dir=/somewhere" >"$dir/local.properties"
}

reset_env() {
  export FAKE_DATE="$DATE"
  export CURL_UPLOAD_STATUS=201
  export CURL_UPLOAD_BODY='{"ok":true}'
  export ORDER_LOG="$TMP/order.log"
  unset CURL_UPLOAD_FAIL FAKE_GATE_FAIL FAKE_GATE_LEAVES FAKE_GRADLE_FAIL FAKE_RPM_COUNT SAGE_NIGHTLY_DATE
  unset FAKE_APK_ARM64 FAKE_APK_X86_64 FAKE_APK_ARM64_NAME FAKE_APK_X86_64_NAME FAKE_APK_EXTRA_NAME
  unset NIGHTLY_TELEMETRY_URL NIGHTLY_TELEMETRY_TOKEN SAGE_TELEMETRY_BUILD_URL SAGE_TELEMETRY_BUILD_TOKEN
  : >"$CURL_LOG"; : >"$CURL_AUTH_LOG"; : >"$GRADLE_LOG"; : >"$GATE_LOG"; : >"$ORDER_LOG"
}

run_oneoff() {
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

assert_temp_clean() {
  local n
  n="$(find "$TMPDIR" -mindepth 1 -maxdepth 1 2>/dev/null | wc -l | tr -d ' ')"
  assert_eq "$1: no temporary worktree or temp dir left" "0" "$n"
}

wt_count() { g -C "$1" worktree list --porcelain | grep -c '^worktree '; }
app_branches() { g -C "$1" for-each-ref --format='%(refname)' refs/heads | sort; }

snap() { # snap <app>
  SNAP_HEAD="$(g -C "$1" rev-parse HEAD)"
  SNAP_BRANCH="$(g -C "$1" symbolic-ref -q --short HEAD || true)"
  SNAP_STATUS="$(g -C "$1" status --porcelain)"
  SNAP_INDEX="$(g -C "$1" diff --cached --stat)"
  SNAP_WTS="$(wt_count "$1")"
  SNAP_BRANCHES="$(app_branches "$1")"
  SNAP_SAGE="$(g -C "$1/sage" rev-parse HEAD 2>/dev/null || true)"
}

assert_untouched() { # assert_untouched <label> <app>
  assert_eq "$1: HEAD unchanged" "$SNAP_HEAD" "$(g -C "$2" rev-parse HEAD)"
  assert_eq "$1: branch unchanged" "$SNAP_BRANCH" "$(g -C "$2" symbolic-ref -q --short HEAD || true)"
  assert_eq "$1: working tree status unchanged" "$SNAP_STATUS" "$(g -C "$2" status --porcelain)"
  assert_eq "$1: index unchanged" "$SNAP_INDEX" "$(g -C "$2" diff --cached --stat)"
  assert_eq "$1: worktree list unchanged" "$SNAP_WTS" "$(wt_count "$2")"
  assert_eq "$1: branches unchanged" "$SNAP_BRANCHES" "$(app_branches "$2")"
  assert_eq "$1: main checkout's sage unchanged" "$SNAP_SAGE" "$(g -C "$2/sage" rev-parse HEAD 2>/dev/null || true)"
}

# ============================================================================
# 1. Entry-point template
# ============================================================================
if [ -x "$TEMPLATE" ]; then ok; else bad "template is executable"; fi
assert_eq "template: two comment lines and one command" "3" "$(wc -l <"$TEMPLATE" | tr -d ' ')"
while IFS= read -r line; do
  if grep -qxF -- "$line" "$SCRIPTS/README.md"; then ok; else bad "template: scripts/README.md quotes it as it is: $line"; fi
done <"$TEMPLATE"

MISSING="$TMP/missing"
mkdir -p "$MISSING/scripts"
cp -p "$TEMPLATE" "$MISSING/scripts/oneoff.sh"
chmod +x "$MISSING/scripts/oneoff.sh"
reset_env
run_oneoff "$MISSING" scripts/oneoff.sh --help
assert_rc "missing sage/ submodule" 2
assert_contains "missing sage/: first line" "$ERR" "error: sage/scripts/oneoff.sh is missing: the SAGE submodule is not initialised, or is too old to have it."
assert_contains "missing sage/: second line" "$ERR" "       run: git submodule update --init sage"
assert_empty_log "missing sage/: no curl" "$CURL_LOG"
assert_empty_log "missing sage/: no gate" "$GATE_LOG"
assert_empty_log "missing sage/: no gradle" "$GRADLE_LOG"
assert_temp_clean "missing sage/"

mkdir -p "$MISSING/sage/scripts"
reset_env
run_oneoff "$MISSING" scripts/oneoff.sh --help
assert_rc "missing shared script" 2
assert_contains "missing shared script: first line" "$ERR" "error: sage/scripts/oneoff.sh is missing: the SAGE submodule is not initialised, or is too old to have it."
assert_contains "missing shared script: second line" "$ERR" "       run: git submodule update --init sage"
assert_empty_log "missing shared script: no curl" "$CURL_LOG"

# ============================================================================
# 2. Help, arguments and missing/unknown commits
# ============================================================================
APP="$TMP/help"
make_app "$APP" "$(conf_apk)"
B_SHA="$(g -C "$APP" rev-parse HEAD)"
A_SHA="$(g -C "$APP" rev-list --max-parents=0 HEAD)"

reset_env
run_oneoff "$APP" scripts/oneoff.sh --help
assert_rc "--help" 0
assert_contains "--help prints usage" "$OUT" "Usage: scripts/oneoff.sh [--gate] [-h|--help] <commit>"
assert_empty_log "--help: no curl" "$CURL_LOG"
assert_empty_log "--help: no gate" "$GATE_LOG"
assert_empty_log "--help: no gradle" "$GRADLE_LOG"
assert_temp_clean "--help"

reset_env
run_oneoff "$APP" scripts/oneoff.sh -h
assert_rc "-h" 0
assert_contains "-h prints usage" "$OUT" "Usage: scripts/oneoff.sh"

reset_env
run_oneoff "$APP" scripts/oneoff.sh --bogus "$B_SHA"
assert_rc "unknown option" 2
assert_contains "unknown option names argument" "$ERR" "unknown option"
assert_empty_log "unknown option: no curl" "$CURL_LOG"
assert_empty_log "unknown option: no gate" "$GATE_LOG"
assert_empty_log "unknown option: no gradle" "$GRADLE_LOG"
assert_temp_clean "unknown option"

reset_env
run_oneoff "$APP" scripts/oneoff.sh
assert_rc "missing commit" 2
assert_contains "missing commit says so" "$ERR" "missing commit"
assert_empty_log "missing commit: no curl" "$CURL_LOG"
assert_empty_log "missing commit: no gradle" "$GRADLE_LOG"
assert_temp_clean "missing commit"

reset_env
run_oneoff "$APP" scripts/oneoff.sh "$A_SHA" "$B_SHA"
assert_rc "two commits" 2
assert_contains "two commits says unexpected" "$ERR" "unexpected argument"
assert_temp_clean "two commits"

snap "$APP"
reset_env
run_oneoff "$APP" scripts/oneoff.sh deadbeefdeadbeefdeadbeefdeadbeefdeadbeef
assert_rc "unknown commit" 2
assert_contains "unknown commit names it" "$ERR" "unknown commit"
assert_empty_log "unknown commit: no curl" "$CURL_LOG"
assert_empty_log "unknown commit: no gate" "$GATE_LOG"
assert_empty_log "unknown commit: no gradle" "$GRADLE_LOG"
assert_temp_clean "unknown commit"
assert_untouched "unknown commit" "$APP"

# ============================================================================
# 3. Config errors (shared with nightly.sh)
# ============================================================================
bad_config() { # bad_config <name> <conf> <want> <where>
  local name="$1" conf="$2" want="$3" where="${4:-}"
  make_app "$TMP/$name" "$conf"
  reset_env
  run_oneoff "$TMP/$name" scripts/oneoff.sh "$(g -C "$TMP/$name" rev-parse HEAD)"
  assert_rc "config $name" 2
  assert_contains "config $name: names problem" "$ERR" "$want"
  if [ -n "$where" ]; then assert_contains "config $name: names where" "$ERR" "$where"; fi
  assert_empty_log "config $name: curl" "$CURL_LOG"
  assert_empty_log "config $name: gate" "$GATE_LOG"
  assert_empty_log "config $name: gradle" "$GRADLE_LOG"
  assert_temp_clean "config $name"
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
bad_config "bad-host-shape" "$(conf_apk | sed 's#^NIGHTLY_HOST=.*#NIGHTLY_HOST=ftp://apps.example.org#')" "NIGHTLY_HOST" "nightly.conf"
bad_config "missing-rpm-task" "$(conf_apk | sed 's/^NIGHTLY_INSTALLABLES=.*/NIGHTLY_INSTALLABLES=RPM/')" "NIGHTLY_RPM_TASK" "nightly.conf"
bad_config "token-backslash" "$(conf_apk | sed 's|^NIGHTLY_TOKEN=.*|NIGHTLY_TOKEN=test\\token|')" "NIGHTLY_TOKEN" "nightly.conf"
assert_not_contains "config token-backslash: token not printed" "$ERR" 'test\token'
bad_config "token-quote" "$(conf_apk | sed 's|^NIGHTLY_TOKEN=.*|NIGHTLY_TOKEN=test"token|')" "NIGHTLY_TOKEN" "nightly.conf"
assert_not_contains "config token-quote: token not printed" "$ERR" 'test"token'
bad_config "token-space" "$(conf_apk | sed 's|^NIGHTLY_TOKEN=.*|NIGHTLY_TOKEN=test token|')" "NIGHTLY_TOKEN" "nightly.conf"
assert_not_contains "config token-space: token not printed" "$ERR" "test token"
bad_config "no-module" "$(conf_apk | sed 's/^NIGHTLY_APK_TASK=.*/NIGHTLY_APK_TASK=collectReleaseApks/')" "NIGHTLY_APK_TASK" "nightly.conf"
bad_config "telemetry-url-only" "$(conf_apk)
NIGHTLY_TELEMETRY_URL=$TELEM_URL" "NIGHTLY_TELEMETRY_TOKEN" "nightly.conf"
assert_not_contains "config telemetry-url-only: url value not printed" "$ERR" "$TELEM_URL"
bad_config "telemetry-bad-url" "$(conf_apk)
NIGHTLY_TELEMETRY_URL=ftp://telemetry.example.net/v1/logs
NIGHTLY_TELEMETRY_TOKEN=$TELEM_TOKEN" "NIGHTLY_TELEMETRY_URL" "nightly.conf"
assert_not_contains "config telemetry-bad-url: url value not printed" "$ERR" "ftp://telemetry.example.net/v1/logs"
assert_not_contains "config telemetry-bad-url: token value not printed" "$ERR" "$TELEM_TOKEN"
bad_config "telemetry-bad-token" "$(conf_apk)
NIGHTLY_TELEMETRY_URL=$TELEM_URL
NIGHTLY_TELEMETRY_TOKEN=bad telemetry token" "NIGHTLY_TELEMETRY_TOKEN" "nightly.conf"
assert_not_contains "config telemetry-bad-token: token value not printed" "$ERR" "bad telemetry token"

APP="$TMP/no-conf"
make_app "$APP" "$(conf_apk)"
rm -f "$APP/.sage/nightly.conf"
reset_env
run_oneoff "$APP" scripts/oneoff.sh "$(g -C "$APP" rev-parse HEAD)"
assert_rc "missing config" 2
assert_contains "missing config names missing key" "$ERR" "missing required key NIGHTLY_APP"
assert_temp_clean "missing config"

# ============================================================================
# 4. Full run without --gate: default build, pinned date, upload, cleanup
# ============================================================================
APP="$TMP/full"
make_app "$APP" "$(conf_apk_rpm)"
B_SHA="$(g -C "$APP" rev-parse HEAD)"
A_SHA="$(g -C "$APP" rev-list --max-parents=0 HEAD)"
snap "$APP"
reset_env
export SAGE_NIGHTLY_DATE=991231
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "full run" 0
assert_contains "full run: summary names app" "$OUT" "one-off: uploaded $APPNAME at commit ${B_SHA:0:7}:"
assert_contains "full run: summary names the arm64-v8a APK" "$OUT" "app-${YYMMDD}-arm64-v8a.apk"
assert_contains "full run: summary names the x86_64 APK" "$OUT" "app-${YYMMDD}-x86_64.apk"
assert_contains "full run: summary names the RPM" "$OUT" "example-app-nightly-${YYMMDD}.rpm"
assert_no_token_output "full run"
assert_empty_log "full run: gate off by default" "$GATE_LOG"

G="$(cat "$GRADLE_LOG")"
assert_contains "full run: gradle gets YYMMDD from the clock, not env var" "$G" "DATE=$YYMMDD"
assert_not_contains "full run: gradle ignores exported SAGE_NIGHTLY_DATE" "$G" "DATE=991231"
assert_contains "full run: APK task" "$G" "ARG=:apps:android:collectReleaseApks"
assert_contains "full run: RPM task" "$G" "ARG=:apps:jvm:packageRpm"
assert_order "full run: APK built before RPM" "$GRADLE_LOG" "ARG=:apps:android:collectReleaseApks" "ARG=:apps:jvm:packageRpm"
assert_eq "full run: two gradle calls" "2" "$(grep -c '^ARG=' "$GRADLE_LOG")"
assert_contains "full run: built the requested commit's pinned sage submodule" "$G" "SAGE_MARKER=B"
assert_contains "full run: local.properties copied from main checkout" "$G" "LOCAL_PROPS=sdk.dir=/somewhere"
assert_contains "full run: sage borrows the main checkout's objects" "$G" "$APP/.git/modules/sage/objects"
assert_contains "full run: gradle ran in temp worktree" "$G" "PWD=$TMPDIR/sage-oneoff."
if printf '%s\n' "$G" | grep -qxF "PWD=$APP"; then bad "full run: gradle did not run in caller checkout"; else ok; fi

C="$(cat "$CURL_LOG")"
assert_contains "full run: upload URL" "$C" "URL:$HOST/api/apps/$APPNAME/one-off-builds"
assert_contains "full run: metadata commit" "$C" "METADATA:{\"commit\":\"$B_SHA\"}"
assert_not_contains "full run: metadata has no date" "$C" '"date"'
assert_not_contains "full run: metadata has no changelog" "$C" '"changelog"'
assert_contains "full run: metadata part first" "$C" "FORM:metadata=<"
assert_contains "full run: arm64-v8a APK part from temp worktree" "$C" "FORM:apk-arm64-v8a=@$TMPDIR/sage-oneoff."
assert_contains "full run: x86_64 APK part from temp worktree" "$C" "FORM:apk-x86_64=@$TMPDIR/sage-oneoff."
assert_contains "full run: arm64-v8a APK artifact path" "$C" "/worktree/apps/android/build/outputs/release-apks/app-${YYMMDD}-arm64-v8a.apk"
assert_contains "full run: x86_64 APK artifact path" "$C" "/worktree/apps/android/build/outputs/release-apks/app-${YYMMDD}-x86_64.apk"
assert_contains "full run: RPM artifact path" "$C" "/worktree/apps/jvm/build/compose/binaries/main/rpm/example-app-nightly-${YYMMDD}.rpm"
assert_order "full run: arm64-v8a APK part before x86_64 APK part" "$CURL_LOG" "FORM:apk-arm64-v8a=@" "FORM:apk-x86_64=@"
assert_order "full run: x86_64 APK part before RPM part" "$CURL_LOG" "FORM:apk-x86_64=@" "FORM:rpm=@"
assert_not_contains "full run: never a plain apk part" "$C" "FORM:apk=@"
assert_not_contains "full run: no artifact from caller checkout" "$C" "FORM:apk-arm64-v8a=@$APP/"
assert_not_contains "full run: no x86_64 artifact from caller checkout" "$C" "FORM:apk-x86_64=@$APP/"
assert_not_contains "full run: token never in curl argv" "$C" "$TOKEN"
assert_not_contains "full run: no failed-attempts call" "$C" "failed-attempts"
assert_not_contains "full run: no nightlies route" "$C" "/nightlies"
assert_contains "full run: token in -K config" "$(cat "$CURL_AUTH_LOG")" "header = \"Authorization: Bearer $TOKEN\""
assert_contains "full run: auth config is private" "$(cat "$CURL_AUTH_LOG")" "MODE:-rw-------"
assert_eq "full run: one auth config (upload only)" "1" "$(grep -c '=== config ===' "$CURL_AUTH_LOG")"
assert_eq "full run: one curl call" "1" "$(grep -c '^=== call ===$' "$CURL_LOG")"
assert_eq "full run: every curl call starts with -q" "$(grep -c '^ARG:-q$' "$CURL_LOG")" "$(grep -c '^=== call ===$' "$CURL_LOG")"
assert_contains "full run: curl connect timeout" "$C" "ARG:--connect-timeout"
assert_contains "full run: upload max-time 3600" "$C" "ARG:3600"

assert_untouched "full run" "$APP"
assert_temp_clean "full run"

# 200 (replaced existing one-off) is accepted too.
reset_env
export CURL_UPLOAD_STATUS=200
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "upload 200 accepted" 0
assert_contains "upload 200 summary" "$OUT" "one-off: uploaded $APPNAME at commit ${B_SHA:0:7}:"
assert_contains "upload 200 posted" "$(cat "$CURL_LOG")" "URL:$HOST/api/apps/$APPNAME/one-off-builds"
assert_not_contains "upload 200: no failed-attempts" "$(cat "$CURL_LOG")" "failed-attempts"
assert_temp_clean "upload 200"

# 201 default accepted; 200 already covered; unknown status is failure.
reset_env
export CURL_UPLOAD_STATUS=201
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "upload 201 accepted" 0

# ============================================================================
# 5. A commit different from HEAD builds that commit with its pinned sage/
# ============================================================================
snap "$APP"
reset_env
run_oneoff "$APP" scripts/oneoff.sh "${A_SHA:0:7}"
assert_rc "older commit by short SHA" 0
G="$(cat "$GRADLE_LOG")"
assert_contains "older commit: builds the commit's pinned sage submodule" "$G" "SAGE_MARKER=A"
assert_not_contains "older commit: not HEAD's sage pin" "$G" "SAGE_MARKER=B"
assert_contains "older commit: metadata expands to full SHA" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$A_SHA\"}"
assert_contains "older commit: summary uses short SHA" "$OUT" "one-off: uploaded $APPNAME at commit ${A_SHA:0:7}:"
assert_untouched "older commit" "$APP"
assert_temp_clean "older commit"

# ============================================================================
# 6. Dirty caller checkout still builds; caller untouched
# ============================================================================
APP="$TMP/dirty"
make_app "$APP" "$(conf_apk)"
B_SHA="$(g -C "$APP" rev-parse HEAD)"
echo "staged change" >>"$APP/src/README"
g -C "$APP" add src/README
echo "unstaged change" >>"$APP/src/README"
echo "untracked" >"$APP/notes.txt"
snap "$APP"
reset_env
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "dirty caller checkout" 0
assert_contains "dirty caller: uploads the commit" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$B_SHA\"}"
assert_contains "dirty caller: built in temp worktree" "$(cat "$GRADLE_LOG")" "PWD=$TMPDIR/sage-oneoff."
assert_contains "dirty caller: temp worktree has sage at pin" "$(cat "$GRADLE_LOG")" "SAGE_MARKER=B"
assert_untouched "dirty caller" "$APP"
assert_temp_clean "dirty caller"

# ============================================================================
# 7. Gate: --gate runs first with SAGE_NIGHTLY_DATE unset; failure stops the run
# ============================================================================
APP="$TMP/gate"
make_app "$APP" "$(conf_apk_rpm)"
B_SHA="$(g -C "$APP" rev-parse HEAD)"
snap "$APP"
reset_env
export SAGE_NIGHTLY_DATE=991231
run_oneoff "$APP" scripts/oneoff.sh --gate "$B_SHA"
assert_rc "gate run" 0
Gb="$(cat "$GATE_LOG")"
assert_contains "gate run: gate ran without SAGE_NIGHTLY_DATE" "$Gb" "DATE=.__unset__"
assert_contains "gate run: gate ran in temp worktree" "$Gb" "PWD=$TMPDIR/sage-oneoff."
assert_contains "gate run: gate sees commit's sage pin" "$Gb" "SAGE_MARKER=B"
assert_order "gate run: gate runs before gradle" "$ORDER_LOG" "gate" "gradle"
assert_eq "gate run: gate ran once" "1" "$(grep -c '^PWD=' "$GATE_LOG")"
assert_contains "gate run: gradle still gets clock date" "$(cat "$GRADLE_LOG")" "DATE=$YYMMDD"
assert_contains "gate run: uploaded" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$B_SHA\"}"
assert_untouched "gate run" "$APP"
assert_temp_clean "gate run"

reset_env
export FAKE_GATE_FAIL=1
run_oneoff "$APP" scripts/oneoff.sh --gate "$B_SHA"
assert_rc "gate failure" 1
assert_contains "gate failure: says Gate failed" "$ERR" "Gate failed"
assert_contains "gate failure: gate ran" "$(cat "$GATE_LOG")" "PWD=$TMPDIR/sage-oneoff."
assert_empty_log "gate failure: no gradle" "$GRADLE_LOG"
assert_empty_log "gate failure: no upload or Failed Attempt" "$CURL_LOG"
assert_untouched "gate failure" "$APP"
assert_temp_clean "gate failure"

# Without --gate, a failing gate is never run.
reset_env
export FAKE_GATE_FAIL=1
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "gate off by default despite FAKE_GATE_FAIL" 0
assert_empty_log "gate off by default: gate not run" "$GATE_LOG"
assert_temp_clean "gate off"

# A missing gate file in the caller does not block a build without --gate.
GATE_OFF_APP="$TMP/gate-missing-off"
make_app "$GATE_OFF_APP" "$(conf_apk)
NIGHTLY_GATE=scripts/ci/missing.sh"
GATE_OFF_SHA="$(g -C "$GATE_OFF_APP" rev-parse HEAD)"
reset_env
run_oneoff "$GATE_OFF_APP" scripts/oneoff.sh "$GATE_OFF_SHA"
assert_rc "missing gate without --gate" 0
assert_contains "missing gate without --gate: uploaded" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$GATE_OFF_SHA\"}"
assert_empty_log "missing gate without --gate: gate not run" "$GATE_LOG"
assert_contains "missing gate without --gate: gradle built" "$(cat "$GRADLE_LOG")" "ARG=:apps:android:collectReleaseApks"
assert_temp_clean "missing gate without --gate"

# With --gate, the gate must exist at the target commit (not just in the caller): a target
# commit without the default gate exits 2 naming the commit, without running Gradle or uploading.
GATE_TARGET_APP="$TMP/gate-missing-target"
make_app "$GATE_TARGET_APP" "$(conf_apk)"
g -C "$GATE_TARGET_APP" rm -q scripts/ci/verify.sh
g -C "$GATE_TARGET_APP" commit -qm "commit without gate"
NO_GATE_SHA="$(g -C "$GATE_TARGET_APP" rev-parse HEAD)"
g -C "$GATE_TARGET_APP" checkout -q HEAD~1 -- scripts/ci/verify.sh
g -C "$GATE_TARGET_APP" add scripts/ci/verify.sh
g -C "$GATE_TARGET_APP" commit -qm "gate restored"
snap "$GATE_TARGET_APP"
reset_env
run_oneoff "$GATE_TARGET_APP" scripts/oneoff.sh --gate "$NO_GATE_SHA"
assert_rc "gate missing at target commit" 2
assert_contains "gate missing at target: starts with error" "$ERR" "error:"
assert_contains "gate missing at target: names the commit" "$ERR" "$NO_GATE_SHA"
assert_contains "gate missing at target: names the gate" "$ERR" "NIGHTLY_GATE not found: scripts/ci/verify.sh"
assert_empty_log "gate missing at target: no gate" "$GATE_LOG"
assert_empty_log "gate missing at target: no gradle" "$GRADLE_LOG"
assert_empty_log "gate missing at target: no upload" "$CURL_LOG"
assert_untouched "gate missing at target" "$GATE_TARGET_APP"
assert_temp_clean "gate missing at target"

# ============================================================================
# 8. Build and artifact failures: exit 1, no Failed Attempt, cleanup
# ============================================================================
reset_env
export FAKE_GRADLE_FAIL=1
snap "$APP"
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "build failure" 1
assert_contains "build failure: says build failed" "$ERR" "build failed"
assert_empty_log "build failure: no upload or Failed Attempt" "$CURL_LOG"
assert_untouched "build failure" "$APP"
assert_temp_clean "build failure"

run_artifact_failure() { # run_artifact_failure <name> <conf> <label> <env assignment...>
  local name="$1" conf="$2" label="$3"
  shift 3
  local app="$TMP/$name" sha
  make_app "$app" "$conf"
  sha="$(g -C "$app" rev-parse HEAD)"
  snap "$app"
  reset_env
  for _e in "$@"; do export "$_e"; done
  run_oneoff "$app" scripts/oneoff.sh "$sha"
  assert_rc "$label" 1
  assert_empty_log "$label: no upload or Failed Attempt" "$CURL_LOG"
  assert_untouched "$label" "$app"
  assert_temp_clean "$label"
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
run_artifact_failure "rpm-two" "$(conf_rpm)" "two RPMs" FAKE_RPM_COUNT=2

# Each RPM task has its own folder, and an RPM the Gate built is never uploaded.
gate_rpm() { # gate_rpm <label> <conf> <folder>
  local label="$1" dir="apps/jvm/build/compose/binaries/$3/rpm" app="$TMP/gate-rpm-$3" sha
  make_app "$app" "$2"
  sha="$(g -C "$app" rev-parse HEAD)"
  reset_env
  export FAKE_GATE_LEAVES="$dir/from-the-gate.rpm"
  run_oneoff "$app" scripts/oneoff.sh --gate "$sha"
  assert_rc "$label after a Gate that built one" 0
  assert_eq "$label after a Gate that built one: one upload" "1" "$(grep -c 'FORM:rpm' "$CURL_LOG")"
  assert_contains "$label after a Gate that built one: the build's" "$(cat "$CURL_LOG")" "/worktree/$dir/example-app-nightly-${YYMMDD}.rpm"
  export FAKE_RPM_COUNT=0
  : >"$CURL_LOG"
  run_oneoff "$app" scripts/oneoff.sh --gate "$sha"
  assert_rc "$label that builds none after a Gate that did" 1
  assert_contains "$label that builds none after a Gate that did: found none" "$ERR" "$dir, found 0"
  assert_empty_log "$label that builds none after a Gate that did: no upload" "$CURL_LOG"
}
gate_rpm "packageRpm" "$(conf_rpm)" main
gate_rpm "packageReleaseRpm" "$(conf_release_rpm)" main-release

# ============================================================================
# 9. Upload failures: exit 1 with status/body, no Failed Attempt, cleanup
# ============================================================================
APP="$TMP/upload"
make_app "$APP" "$(conf_apk)"
B_SHA="$(g -C "$APP" rev-parse HEAD)"
snap "$APP"

reset_env
export CURL_UPLOAD_STATUS=500
export CURL_UPLOAD_BODY='{"error":"internal"}'
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "upload 500" 1
assert_contains "upload 500: reports status" "$ERR" "500"
assert_contains "upload 500: reports body" "$ERR" '{"error":"internal"}'
assert_contains "upload 500: upload attempted" "$(cat "$CURL_LOG")" "URL:$HOST/api/apps/$APPNAME/one-off-builds"
assert_not_contains "upload 500: no failed-attempts" "$(cat "$CURL_LOG")" "failed-attempts"
assert_not_contains "upload 500: token not in argv" "$(cat "$CURL_LOG")" "$TOKEN"
assert_no_token_output "upload 500"
assert_untouched "upload 500" "$APP"
assert_temp_clean "upload 500"

reset_env
export CURL_UPLOAD_STATUS=409
export CURL_UPLOAD_BODY='{"error":"conflict"}'
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "upload 409" 1
assert_contains "upload 409: reports status" "$ERR" "409"
assert_not_contains "upload 409: no failed-attempts" "$(cat "$CURL_LOG")" "failed-attempts"
assert_temp_clean "upload 409"

reset_env
export CURL_UPLOAD_STATUS=401
export CURL_UPLOAD_BODY='{"error":"unauthorized"}'
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "upload 401" 1
assert_contains "upload 401: reports status" "$ERR" "401"
assert_not_contains "upload 401: no failed-attempts" "$(cat "$CURL_LOG")" "failed-attempts"
assert_no_token_output "upload 401"
assert_temp_clean "upload 401"

reset_env
export CURL_UPLOAD_FAIL=1
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "upload network error" 1
assert_contains "upload network error: says failed" "$ERR" "upload failed"
assert_not_contains "upload network error: no failed-attempts" "$(cat "$CURL_LOG")" "failed-attempts"
assert_temp_clean "upload network error"

# ============================================================================
# 10. Works from a subdirectory, inside sage/, directly via sage/scripts/oneoff.sh,
#     from outside any checkout, and from a linked worktree (caller's config wins)
# ============================================================================
APP="$TMP/locations"
make_app "$APP" "$(conf_apk)"
B_SHA="$(g -C "$APP" rev-parse HEAD)"
snap "$APP"

reset_env
run_oneoff "$APP/src" ../scripts/oneoff.sh "$B_SHA"
assert_rc "from a subdirectory" 0
assert_contains "from a subdirectory: metadata" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$B_SHA\"}"
assert_temp_clean "from a subdirectory"

reset_env
run_oneoff "$APP/sage" ../scripts/oneoff.sh "$B_SHA"
assert_rc "from inside sage/" 0
assert_contains "from inside sage/: metadata" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$B_SHA\"}"
assert_temp_clean "from inside sage/"

# Direct shared script, under the test's /bin/bash too.
reset_env
run_oneoff "$APP" /bin/bash sage/scripts/oneoff.sh "$B_SHA"
assert_rc "direct sage/scripts/oneoff.sh under /bin/bash" 0
assert_contains "direct sage/scripts/oneoff.sh: metadata" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$B_SHA\"}"
assert_temp_clean "direct sage/scripts/oneoff.sh"

mkdir -p "$TMP/outside"
reset_env
run_oneoff "$TMP/outside" /bin/bash "$APP/sage/scripts/oneoff.sh" "$B_SHA"
assert_rc "from outside any checkout" 0
assert_contains "from outside any checkout: metadata" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$B_SHA\"}"
assert_temp_clean "from outside any checkout"

# Linked worktree: its own config is read, and the temp worktree borrows main's sage clone.
LINKED="$TMP/linked-app"
g -C "$APP" worktree add -q -b linked "$LINKED"
g -c protocol.file.allow=always -C "$LINKED" submodule update -q --init sage
sed 's/^NIGHTLY_APP=.*/NIGHTLY_APP=linked-app/' "$LINKED/.sage/nightly.conf" >"$TMP/linked.conf"
mv "$TMP/linked.conf" "$LINKED/.sage/nightly.conf"
g -C "$LINKED" commit -qam "linked config"
LINKED_BEFORE="$(g -C "$LINKED" rev-parse HEAD)"
MAIN_BEFORE="$(g -C "$APP" rev-parse HEAD)"
WTS_BEFORE="$(wt_count "$APP")"
reset_env
run_oneoff "$LINKED" scripts/oneoff.sh "$B_SHA"
assert_rc "from a linked worktree" 0
assert_contains "linked worktree: reads caller's config" "$(cat "$CURL_LOG")" "URL:$HOST/api/apps/linked-app/one-off-builds"
assert_contains "linked worktree: uploads requested commit" "$(cat "$CURL_LOG")" "METADATA:{\"commit\":\"$B_SHA\"}"
assert_contains "linked worktree: builds with commit's sage pin" "$(cat "$GRADLE_LOG")" "SAGE_MARKER=B"
assert_contains "linked worktree: borrows main checkout's sage objects" "$(cat "$GRADLE_LOG")" "$APP/.git/modules/sage/objects"
assert_eq "linked worktree: caller HEAD unchanged" "$LINKED_BEFORE" "$(g -C "$LINKED" rev-parse HEAD)"
assert_eq "linked worktree: main HEAD unchanged" "$MAIN_BEFORE" "$(g -C "$APP" rev-parse HEAD)"
assert_eq "linked worktree: temp worktree removed (worktree list)" "$WTS_BEFORE" "$(wt_count "$APP")"
assert_temp_clean "linked worktree"

# ============================================================================
# 11. Uninitialised sage/ in the main checkout: exit 2 with sage_init_hint
# ============================================================================
APP="$TMP/no-sage-main"
make_app "$APP" "$(conf_apk)"
B_SHA="$(g -C "$APP" rev-parse HEAD)"
snap "$APP"
rm -f "$APP/sage/.git"
reset_env
run_oneoff "$APP" scripts/oneoff.sh "$B_SHA"
assert_rc "uninitialised main sage/" 2
assert_contains "uninitialised main sage/: says so" "$ERR" "submodule sage is not initialised in the main checkout"
assert_contains "uninitialised main sage/: hint" "$ERR" "git submodule update --init sage"
assert_empty_log "uninitialised main sage/: no curl" "$CURL_LOG"
assert_empty_log "uninitialised main sage/: no gate" "$GATE_LOG"
assert_empty_log "uninitialised main sage/: no gradle" "$GRADLE_LOG"
assert_temp_clean "uninitialised main sage/"
assert_eq "uninitialised main sage/: temp worktree removed" "$SNAP_WTS" "$(wt_count "$APP")"

# ============================================================================
# 12. Telemetry keys are accepted, and builds and Gate run with the build variables unset
# ============================================================================
APP="$TMP/telemetry"
make_app "$APP" "$(conf_apk)
NIGHTLY_TELEMETRY_URL=$TELEM_URL
NIGHTLY_TELEMETRY_TOKEN=$TELEM_TOKEN"
B_SHA="$(g -C "$APP" rev-parse HEAD)"
snap "$APP"
reset_env
export NIGHTLY_TELEMETRY_URL="https://caller.example.net/v1/logs"
export NIGHTLY_TELEMETRY_TOKEN="caller-nightly-telemetry-token"
export SAGE_TELEMETRY_BUILD_URL="https://caller.example.net/build"
export SAGE_TELEMETRY_BUILD_TOKEN="caller-build-telemetry-token"
run_oneoff "$APP" scripts/oneoff.sh --gate "$B_SHA"
assert_rc "telemetry one-off with keys and caller vars" 0
assert_env_absent "telemetry one-off: gate has no build URL" "$GATE_LOG" SAGE_TELEMETRY_BUILD_URL
assert_env_absent "telemetry one-off: gate has no build token" "$GATE_LOG" SAGE_TELEMETRY_BUILD_TOKEN
assert_env_absent "telemetry one-off: build has no build URL" "$GRADLE_LOG" SAGE_TELEMETRY_BUILD_URL
assert_env_absent "telemetry one-off: build has no build token" "$GRADLE_LOG" SAGE_TELEMETRY_BUILD_TOKEN
assert_env_absent "telemetry one-off: gate has no NIGHTLY_TELEMETRY_URL" "$GATE_LOG" NIGHTLY_TELEMETRY_URL
assert_env_absent "telemetry one-off: gate has no NIGHTLY_TELEMETRY_TOKEN" "$GATE_LOG" NIGHTLY_TELEMETRY_TOKEN
assert_env_absent "telemetry one-off: build has no NIGHTLY_TELEMETRY_URL" "$GRADLE_LOG" NIGHTLY_TELEMETRY_URL
assert_env_absent "telemetry one-off: build has no NIGHTLY_TELEMETRY_TOKEN" "$GRADLE_LOG" NIGHTLY_TELEMETRY_TOKEN
assert_not_contains "telemetry one-off: config token not in gate" "$(cat "$GATE_LOG")" "$TELEM_TOKEN"
assert_not_contains "telemetry one-off: config token not in build" "$(cat "$GRADLE_LOG")" "$TELEM_TOKEN"
assert_not_contains "telemetry one-off: caller nightly token not in gate" "$(cat "$GATE_LOG")" "caller-nightly-telemetry-token"
assert_not_contains "telemetry one-off: caller build token not in build" "$(cat "$GRADLE_LOG")" "caller-build-telemetry-token"
assert_no_telemetry_token_output "telemetry one-off"
assert_no_stub_arg_token "telemetry one-off: gate" "$GATE_LOG"
assert_no_stub_arg_token "telemetry one-off: build" "$GRADLE_LOG"
assert_untouched "telemetry one-off" "$APP"
assert_temp_clean "telemetry one-off"

reset_env
export NIGHTLY_TELEMETRY_URL="https://caller.example.net/v1/logs"
export NIGHTLY_TELEMETRY_TOKEN="caller-nightly-telemetry-token"
export SAGE_TELEMETRY_BUILD_URL="https://caller.example.net/build"
export SAGE_TELEMETRY_BUILD_TOKEN="caller-build-telemetry-token"
export FAKE_GATE_FAIL=1
run_oneoff "$APP" scripts/oneoff.sh --gate "$B_SHA"
assert_rc "telemetry one-off gate failure" 1
assert_no_telemetry_token_output "telemetry one-off gate failure"
assert_no_stub_arg_token "telemetry one-off gate failure: gate" "$GATE_LOG"
assert_not_contains "telemetry one-off gate failure: caller token not in gate" "$(cat "$GATE_LOG")" "caller-build-telemetry-token"
assert_temp_clean "telemetry one-off gate failure"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
