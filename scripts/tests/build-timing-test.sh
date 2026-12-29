#!/usr/bin/env bash
#
# build-timing-test.sh - tests for scripts/build-timing.sh.
#
# Builds throwaway git apps in a temp directory, each with a real sage/ submodule, a fake Gradle
# wrapper, and a version catalog. No network and no real Gradle.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/build-timing-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
BUILD_TIMING="$SCRIPTS/build-timing.sh"
APP_SH="$SCRIPTS/lib/app.sh"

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
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }
assert_match() { if printf '%s' "$3" | grep -Eq -- "$2"; then ok; else bad "$1: expected to match '$2' in: $3"; fi; }
assert_rc() { assert_eq "$1: exit code" "$2" "$RC"; }

fatal() { echo "FATAL: $*" >&2; exit 1; }
[ -f "$BUILD_TIMING" ] || fatal "script not found: $BUILD_TIMING"
[ -f "$APP_SH" ] || fatal "app library not found: $APP_SH"

REAL_UNAME="$(command -v uname)"
mkdir -p "$TMP/bin" "$TMP/empty-sys" "$TMP/empty-proc"
export PATH="$TMP/bin:$PATH"
cat >"$TMP/bin/uname" <<SCRIPT
#!/usr/bin/env bash
if [ "\${1:-}" = "-s" ] && [ -n "\${FAKE_UNAME_S:-}" ]; then
  printf '%s\\n' "\$FAKE_UNAME_S"
  exit 0
fi
if [ -n "\${FAKE_UNAME_R:-}" ]; then printf '%s\\n' "\$FAKE_UNAME_R"; else exec "$REAL_UNAME" "\$@"; fi
SCRIPT
chmod +x "$TMP/bin/uname"

REAL_SYSCTL="$(command -v sysctl 2>/dev/null || true)"
cat >"$TMP/bin/sysctl" <<SCRIPT
#!/usr/bin/env bash
if [ -n "\${FAKE_SYSCTL_LOADAVG:-}" ]; then
  case "\$*" in *vm.loadavg*) printf '%s\\n' "\$FAKE_SYSCTL_LOADAVG"; exit 0 ;; esac
fi
if [ -n "\${FAKE_SYSCTL_FAIL:-}" ]; then exit 1; fi
if [ -n "$REAL_SYSCTL" ]; then exec "$REAL_SYSCTL" "\$@"; fi
exit 1
SCRIPT
chmod +x "$TMP/bin/sysctl"

REAL_DATE="$(command -v date)"
cat >"$TMP/bin/date" <<SCRIPT
#!/usr/bin/env bash
if [ -n "\${FAKE_DATE_WAIT_MARKER:-}" ] && [ -f "\$FAKE_DATE_WAIT_MARKER" ]; then
  if [ -n "\${FAKE_DATE_STARTED_MARKER:-}" ]; then : >"\$FAKE_DATE_STARTED_MARKER"; fi
  sleep 1
  rm -f "\$FAKE_DATE_WAIT_MARKER"
fi
exec "$REAL_DATE" "\$@"
SCRIPT
chmod +x "$TMP/bin/date"

# ---- fake Gradle wrapper: records each call, sleeps/fails/hangs on demand ----------------------
cat >"$TMP/fake-gradlew" <<'GRADLE'
#!/usr/bin/env bash
set -u
if [ "${FAKE_GRADLE_IGNORE_TERM:-0}" = 1 ]; then trap '' TERM; fi
log="${GRADLE_LOG:?}"
state="${FAKE_GRADLE_STATE:?}"
_marker_call=""
if [ -n "${FAKE_GRADLE_TOUCH_FILE:-}" ] && [ -n "${FAKE_GRADLE_TOUCH_CALL:-}" ]; then _marker_call="$FAKE_GRADLE_TOUCH_CALL"; fi
mkdir -p "$state"
call=0
if [ -f "$state/calls" ]; then call="$(cat "$state/calls")"; fi
call=$((call + 1))
printf '%s\n' "$call" >"$state/calls"
if [ -n "$_marker_call" ] && [ "$_marker_call" = "$call" ]; then : >"$FAKE_GRADLE_TOUCH_FILE"; fi
probe_names="$(find . -name '*.kt' -not -path './.git/*' -exec grep -ho 'public fun __sageBuildProbe_[A-Za-z0-9_]*' {} + 2>/dev/null | sed 's/^public fun //' | sort | tr '\n' ' ' | sed 's/ $//')"
probe_count=0
if [ -n "$probe_names" ]; then probe_count="$(printf '%s\n' "$probe_names" | wc -w | tr -d ' ')"; fi
timed=0
all_args="$*"
case " $all_args " in
  *" --rerun-tasks "*|*" --dry-run "*) timed=1 ;;
  *)
    case " $all_args " in
      *" --offline "*) if [ "$probe_count" -gt 0 ]; then timed=1; fi ;;
    esac ;;
esac
is_settle=0
case " $all_args " in
  *" --offline "*)
    case " $all_args " in
      *" --rerun-tasks "*|*" --dry-run "*) ;;
      *)
        case " $all_args " in
          *" --no-build-cache "*) if [ "$probe_count" -eq 0 ]; then is_settle=1; fi ;;
        esac ;;
    esac ;;
esac
tcount=0
if [ "$timed" = 1 ]; then
  if [ -f "$state/timed" ]; then tcount="$(cat "$state/timed")"; fi
  tcount=$((tcount + 1))
  printf '%s\n' "$tcount" >"$state/timed"
fi
init=""
prev=""
for a in "$@"; do
  if [ "$prev" = "-I" ] || [ "$prev" = "--init-script" ]; then init="$a"; prev=""; continue; fi
  case "$a" in -I|--init-script) prev="$a" ;; esac
done
{
  printf '=== call %s timed=%s tcount=%s ===\n' "$call" "$timed" "$tcount"
  printf 'PWD=%s\n' "$(pwd)"
  printf 'LC_ALL=%s\n' "${LC_ALL-.__unset__}"
  printf 'PROBES=%s\n' "$probe_names"
  for a in "$@"; do printf 'ARG:%s\n' "$a"; done
  if [ -n "$init" ]; then
    if [ -f "$init" ]; then printf 'INIT_EXISTS=yes\n'; else printf 'INIT_EXISTS=no\n'; fi
    printf 'INIT=%s\n' "$init"
  fi
} >>"$log"
if [ -n "$init" ] && [ "${FAKE_GRADLE_NO_VERSIONS:-0}" != 1 ]; then
  out="$(sed -n "s/^def out = new File('\(.*\)')\$/\1/p" "$init" | head -n 1)"
  if [ -n "$out" ]; then
    printf 'gradle=%s\njdk=%s\n' "${FAKE_GRADLE_VERSION:-9.6.0}" "${FAKE_GRADLE_JDK:-25.0.1}" >"$out"
  fi
fi
printf 'fake gradle call %s output\n' "$call"
if [ "$timed" = 0 ] && [ "${FAKE_GRADLE_FAIL_UNTIMED:-0}" = 1 ]; then
  echo "FAKE_GRADLE_FAILED_UNTIMED" >&2
  exit 1
fi
if [ "$timed" = 1 ] && [ "${FAKE_GRADLE_FAIL_TIMED_PASS:-0}" = "$tcount" ]; then
  echo "fake gradle timed pass $tcount failed" >&2
  echo "FAKE_GRADLE_TAIL_MARKER" >&2
  exit 1
fi
if [ "$timed" = 1 ] && [ "${FAKE_GRADLE_FAIL_PROBE_COUNT:-0}" != 0 ] && [ "$probe_count" = "$FAKE_GRADLE_FAIL_PROBE_COUNT" ]; then
  echo "fake gradle probe pass $probe_count failed" >&2
  echo "FAKE_GRADLE_TAIL_MARKER" >&2
  exit 1
fi
if [ "$timed" = 1 ]; then
  if [ "${FAKE_GRADLE_HANG_TIMED:-0}" = 1 ] && [ "$tcount" = "${FAKE_GRADLE_HANG_PASS:-1}" ]; then
    if [ -n "${FAKE_GRADLE_STARTED_MARKER:-}" ]; then : >"$FAKE_GRADLE_STARTED_MARKER"; fi
    if [ -n "${FAKE_GRADLE_PID_FILE:-}" ]; then printf '%s\n' "$$" >"$FAKE_GRADLE_PID_FILE"; fi
    exec sleep 30
  fi
  if [ "${FAKE_GRADLE_HANG_PROBE_COUNT:-0}" != 0 ] && [ "$probe_count" = "$FAKE_GRADLE_HANG_PROBE_COUNT" ]; then
    if [ -n "${FAKE_GRADLE_STARTED_MARKER:-}" ]; then : >"$FAKE_GRADLE_STARTED_MARKER"; fi
    if [ -n "${FAKE_GRADLE_PID_FILE:-}" ]; then printf '%s\n' "$$" >"$FAKE_GRADLE_PID_FILE"; fi
    exec sleep 30
  fi
  delay="${FAKE_GRADLE_TIMED_SLEEP:-0}"
  if [ -n "${FAKE_GRADLE_DELAY_FILE:-}" ]; then
    delay="$(sed -n "${tcount}p" "$FAKE_GRADLE_DELAY_FILE")"
    [ -n "$delay" ] || delay=0
  fi
  if [ "$delay" != 0 ]; then sleep "$delay"; fi
fi
if [ "$is_settle" = 1 ] && [ -n "${FAKE_GRADLE_TOUCH_ON_SETTLE:-}" ]; then : >"$FAKE_GRADLE_TOUCH_ON_SETTLE"; fi
if [ -n "${FAKE_GRADLE_BREAK_PATH:-}" ] && [ "${FAKE_GRADLE_BREAK_PROBE_COUNT:-0}" != 0 ] && [ "$probe_count" = "$FAKE_GRADLE_BREAK_PROBE_COUNT" ]; then
  break_path="$FAKE_GRADLE_BREAK_PATH"
  case "$break_path" in /*) ;; *) break_path="$PWD/$break_path";; esac
  rm -f -- "$break_path"
  mkdir -p -- "$break_path/backup.incremental_app"
fi
if [ -n "${FAKE_GRADLE_READINGS_TABLE:-}" ] && [ -f "$FAKE_GRADLE_READINGS_TABLE" ]; then
  _line="$(sed -n "${call}p" "$FAKE_GRADLE_READINGS_TABLE")"
  if [ -n "$_line" ]; then
    set -- $_line
    if [ -n "${1:-}" ] && [ "$1" != - ] && [ -n "${FAKE_GRADLE_TEMP_FILE:-}" ]; then printf '%s\n' "$1" >"$FAKE_GRADLE_TEMP_FILE"; fi
    if [ -n "${2:-}" ] && [ "$2" != - ] && [ -n "${FAKE_GRADLE_CPU0_FILE:-}" ]; then printf '%s\n' "$2" >"$FAKE_GRADLE_CPU0_FILE"; fi
    if [ -n "${3:-}" ] && [ "$3" != - ] && [ -n "${FAKE_GRADLE_CPU1_FILE:-}" ]; then printf '%s\n' "$3" >"$FAKE_GRADLE_CPU1_FILE"; fi
  fi
fi
exit 0
GRADLE
chmod +x "$TMP/fake-gradlew"

g() { git -c protocol.file.allow=always -c init.defaultBranch=main -c advice.defaultBranchName=false "$@"; }

# ---- SAGE upstream: the script, app.sh, and a version catalog --------------------------------
SAGE_UP="$TMP/sage-up.git"
SAGE_SRC="$TMP/sage-src"
g init -q --bare "$SAGE_UP"
g init -q -b main "$SAGE_SRC"
mkdir -p "$SAGE_SRC/scripts/lib" "$SAGE_SRC/gradle"
cp "$BUILD_TIMING" "$SAGE_SRC/scripts/build-timing.sh"
chmod +x "$SAGE_SRC/scripts/build-timing.sh"
cp "$APP_SH" "$SAGE_SRC/scripts/lib/app.sh"
cat >"$SAGE_SRC/gradle/libs.versions.toml" <<'TOML'
[versions]
kotlin = "2.5.0"
androidGradlePlugin = "9.5.3"
other = "1.0"
[libraries]
kotlin = { group = "x", name = "y", version = "9.9.9" }
androidGradlePlugin = { group = "x", name = "z", version = "8.8.8" }
TOML
g -C "$SAGE_SRC" add -A
g -C "$SAGE_SRC" commit -qm "sage"
g -C "$SAGE_SRC" remote add origin "$SAGE_UP"
g -C "$SAGE_SRC" push -q origin main 2>/dev/null

APP="$TMP/app"
make_app() {
  local dir="$1"
  rm -rf "$dir"
  mkdir -p "$dir/src"
  echo app >"$dir/src/a.txt"
  printf 'package demo\n\npublic fun existing(): Int = 1\n' >"$dir/src/Edit.kt"
  printf 'package demo\n\npublic fun noNewline(): Int = 1' >"$dir/src/NoNewline.kt"
  printf 'package demo\n\npublic fun breakable(): Int = 1\n' >"$dir/src/Break.kt"
  chmod 0755 "$dir/src/Edit.kt"
  cp "$TMP/fake-gradlew" "$dir/gradlew"
  chmod +x "$dir/gradlew"
  g init -q -b main "$dir"
  g -C "$dir" submodule add -q "$SAGE_UP" sage 2>/dev/null
  g -C "$dir" add -A
  g -C "$dir" commit -qm "app"
}
make_app "$APP"
APP_HEAD="$(g -C "$APP" rev-parse HEAD)"
SAGE_HEAD="$(g -C "$APP/sage" rev-parse HEAD)"

reset_env() {
  export GRADLE_LOG="$TMP/gradle.log"
  export FAKE_GRADLE_STATE="$TMP/state"
  : >"$GRADLE_LOG"
  rm -rf "$FAKE_GRADLE_STATE"
  mkdir -p "$FAKE_GRADLE_STATE"
  unset FAKE_GRADLE_FAIL_UNTIMED FAKE_GRADLE_FAIL_TIMED_PASS FAKE_GRADLE_TIMED_SLEEP
  unset FAKE_GRADLE_DELAY_FILE FAKE_GRADLE_NO_VERSIONS FAKE_GRADLE_VERSION FAKE_GRADLE_JDK
  unset FAKE_GRADLE_HANG_TIMED FAKE_GRADLE_HANG_PASS FAKE_GRADLE_STARTED_MARKER FAKE_GRADLE_PID_FILE
  unset FAKE_GRADLE_FAIL_PROBE_COUNT FAKE_GRADLE_HANG_PROBE_COUNT FAKE_GRADLE_TOUCH_ON_SETTLE
  unset FAKE_GRADLE_IGNORE_TERM FAKE_GRADLE_BREAK_PATH FAKE_GRADLE_BREAK_PROBE_COUNT
  unset FAKE_GRADLE_TOUCH_FILE FAKE_GRADLE_TOUCH_CALL
  unset FAKE_DATE_WAIT_MARKER FAKE_DATE_STARTED_MARKER
  unset FAKE_UNAME_R FAKE_UNAME_S FAKE_SYSCTL_LOADAVG FAKE_SYSCTL_FAIL
  unset BUILD_TIMING_SYS_ROOT BUILD_TIMING_PROC_ROOT BUILD_TIMING_SAMPLE_INTERVAL
  export BUILD_TIMING_SYS_ROOT="$TMP/empty-sys"
  export BUILD_TIMING_PROC_ROOT="$TMP/empty-proc"
  export FAKE_UNAME_S=Linux
  unset FAKE_GRADLE_READINGS_TABLE FAKE_GRADLE_TEMP_FILE FAKE_GRADLE_CPU0_FILE FAKE_GRADLE_CPU1_FILE
  unset LC_ALL LC_NUMERIC LANG
  : >"$TMP/out"
  : >"$TMP/err"
}

run_bt() { # run_bt <dir> <command...>
  local dir="$1"
  shift
  (cd "$dir" && "$@") >"$TMP/out" 2>"$TMP/err" </dev/null
  RC=$?
  OUT="$(cat "$TMP/out")"
  ERR="$(cat "$TMP/err")"
}

python_json_ok() {
  command -v python3 >/dev/null 2>&1 && python3 -c 'import json' >/dev/null 2>&1 </dev/null
}

validate_json() { # validate_json <label> <json>
  if python_json_ok; then
    if printf '%s' "$2" | python3 -c 'import json,sys; json.loads(sys.stdin.read())' >/dev/null 2>&1; then ok; else bad "$1: invalid JSON: $2"; fi
  else
    ok
  fi
}

assert_result_last() { # assert_result_last <label>
  local last count
  last="$(printf '%s\n' "$OUT" | tail -n 1)"
  case "$last" in
    BUILD_TIMING\ *) ok ;;
    *) bad "$1: last stdout line is not a BUILD_TIMING result: $last"; LAST_JSON=""; return ;;
  esac
  count="$(printf '%s\n' "$OUT" | grep -c '^BUILD_TIMING ' || true)"
  assert_eq "$1: exactly one result line" "1" "$count"
  LAST_JSON="${last#BUILD_TIMING }"
  validate_json "$1: result is valid JSON" "$LAST_JSON"
}

assert_temp_clean() {
  local n
  n="$(find "$TMPDIR" -mindepth 1 -maxdepth 1 2>/dev/null | wc -l | tr -d ' ')"
  assert_eq "$1: no temporary files left" "0" "$n"
}

assert_app_clean() { # assert_app_clean <label> <app>
  assert_eq "$1: app checkout untouched" "" "$(g -C "$2" status --porcelain)"
}

call_block() { # call_block <n>
  awk -v want="$1" '
    /^=== call / { split($0, p, " "); cur=p[3]; next }
    cur == want { print }
  ' "$GRADLE_LOG"
}
call_args() { call_block "$1" | sed -n 's/^ARG://p'; }
call_probes() { call_block "$1" | sed -n 's/^PROBES=//p'; }
call_timed() { awk -v want="$1" '/^=== call / { split($0, p, " "); if (p[3] == want) { for (i = 1; i <= NF; i++) if ($i ~ /^timed=/) { sub(/^timed=/, "", $i); print $i; exit } } }' "$GRADLE_LOG"; }
call_count() { grep -c '^=== call ' "$GRADLE_LOG" || true; }
file_mode() {
  if stat -c '%a' "$1" >/dev/null 2>&1; then
    stat -c '%a' "$1"
  else
    stat -f '%Lp' "$1"
  fi
}
assert_file_same() { # label expected-file actual-file
  if cmp -s "$2" "$3"; then ok; else bad "$1: bytes differ"; fi
  assert_eq "$1: mode" "$(file_mode "$2")" "$(file_mode "$3")"
}
assert_probe_growth() { # label first-call last-call
  local label="$1" first="$2" last="$3" i="$2" want=1 names prev="" n
  local prev_names=""
  while [ "$i" -le "$last" ]; do
    names="$(call_probes "$i")"
    n="$(printf '%s\n' $names | wc -w | tr -d ' ')"
    assert_eq "$label call $i: $want accumulated probes" "$want" "$n"
    if [ -n "$prev_names" ]; then
      for n in $prev_names; do
        case " $names " in *" $n "*) ;; *) bad "$label call $i: lost probe $n" ;; esac
      done
    fi
    prev_names="$names"
    i=$((i + 1))
    want=$((want + 1))
  done
  names="$(call_probes "$last")"
  assert_eq "$label: all probe names unique" "$((last - first + 1))" "$(printf '%s\n' $names | sort -u | wc -l | tr -d ' ')"
}

passes_of() { printf '%s' "$1" | sed -n 's/.*"passes":\[\([^]]*\)\].*/\1/p'; }
median_of() { printf '%s' "$1" | sed -n 's/.*"median":\([0-9][0-9.]*\).*/\1/p'; }
seconds_of() { printf '%s' "$1" | sed -n 's/.*"seconds":\([0-9][0-9.]*\).*/\1/p'; }
timing_has() { case "$1" in *"\"$2\":{"median":"*) return 0 ;; esac; return 1; }
timing_median() { printf '%s' "$1" | sed -n 's/.*"'"$2"'":{"median":\([0-9][0-9.]*\),"passes":\[[^]]*\]}.*/\1/p'; }
timing_passes() { printf '%s' "$1" | sed -n 's/.*"'"$2"'":{"median":[0-9][0-9.]*,"passes":\[\([^]]*\)\]}.*/\1/p'; }

pass_count() { # pass_count <json>
  local csv
  csv="$(passes_of "$1")"
  if [ -z "$csv" ]; then printf '0'; else printf '%s' "$csv" | awk -F, '{ print NF }'; fi
}

expected_median() { # expected_median <numbers...>
  printf '%s\n' "$@" | awk '
    { a[NR] = $1 + 0 }
    END {
      n = NR
      for (i = 1; i <= n; i++) for (j = i + 1; j <= n; j++)
        if (a[j] < a[i]) { t = a[i]; a[i] = a[j]; a[j] = t }
      if (n % 2 == 1) m = a[(n + 1) / 2]
      else m = (a[n / 2] + a[n / 2 + 1]) / 2
      printf "%.3f", m
    }'
}

assert_num_close() { # assert_num_close <label> <want> <got> [tol]
  awk -v want="$2" -v got="$3" -v tol="${4:-0.003}" 'BEGIN { d = want - got; if (d < 0) d = -d; exit !(d <= tol) }' \
    && ok || bad "$1: expected about $2, got $3"
}

# ============================================================================
# 1. Help and usage errors: no build, no result line
# ============================================================================
reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --help
assert_rc "help" 0
assert_contains "help: prints usage" "$OUT" "Usage:"
assert_eq "help: no result line" "0" "$(printf '%s\n' "$OUT" | grep -c '^BUILD_TIMING ' || true)"
assert_eq "help: no gradle call" "0" "$(call_count)"
assert_temp_clean "help"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh -h
assert_rc "-h" 0
assert_contains "-h: prints usage" "$OUT" "Usage:"
assert_eq "-h: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --bogus :app:test
assert_rc "unknown option" 2
assert_contains "unknown option: message on stderr" "$ERR" "unknown option"
assert_not_contains "unknown option: no result line" "$OUT" "BUILD_TIMING"
assert_eq "unknown option: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh
assert_rc "no task" 2
assert_contains "no task: message on stderr" "$ERR" "task"
assert_not_contains "no task: no result line" "$OUT" "BUILD_TIMING"
assert_eq "no task: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard abc :app:test
assert_rc "non-number discard" 2
assert_contains "non-number discard: message on stderr" "$ERR" "discard"
assert_not_contains "non-number discard: no result line" "$OUT" "BUILD_TIMING"
assert_eq "non-number discard: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --record xyz :app:test
assert_rc "non-number record" 2
assert_not_contains "non-number record: no result line" "$OUT" "BUILD_TIMING"
assert_eq "non-number record: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --record 0 :app:test
assert_rc "record 0" 2
assert_contains "record 0: message on stderr" "$ERR" "record"
assert_not_contains "record 0: no result line" "$OUT" "BUILD_TIMING"
assert_eq "record 0: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard
assert_rc "missing option value" 2
assert_not_contains "missing option value: no result line" "$OUT" "BUILD_TIMING"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --repo "$TMP/no-such-dir" :app:test
assert_rc "bad repo" 2
assert_contains "bad repo: message on stderr" "$ERR" "not a directory"
assert_not_contains "bad repo: no result line" "$OUT" "BUILD_TIMING"

# ============================================================================
# 2. Defaults: one untimed build, then 7 full passes
# ============================================================================
reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh :apps:android:assembleDebug :apps:jvm:assemble
assert_rc "defaults" 0
assert_result_last "defaults"
assert_contains "defaults: schema" "$LAST_JSON" '"schema":1'
assert_contains "defaults: status" "$LAST_JSON" '"status":"ok"'
assert_match "defaults: started_at" '"started_at":"[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]T[0-9][0-9]:[0-9][0-9]:[0-9][0-9]Z"' "$LAST_JSON"
assert_match "defaults: seconds is a plain decimal" '^[0-9]+\.[0-9]+$' "$(seconds_of "$LAST_JSON")"
assert_contains "defaults: tasks" "$LAST_JSON" '"tasks":[":apps:android:assembleDebug",":apps:jvm:assemble"]'
assert_contains "defaults: discard" "$LAST_JSON" '"discard":2'
assert_contains "defaults: record" "$LAST_JSON" '"record":5'
assert_contains "defaults: app_commit" "$LAST_JSON" "\"app_commit\":\"$APP_HEAD\""
assert_contains "defaults: sage_commit" "$LAST_JSON" "\"sage_commit\":\"$SAGE_HEAD\""
assert_contains "defaults: gradle version" "$LAST_JSON" '"gradle":"9.6.0"'
assert_contains "defaults: kotlin version" "$LAST_JSON" '"kotlin":"2.5.0"'
assert_contains "defaults: agp version" "$LAST_JSON" '"agp":"9.5.3"'
assert_contains "defaults: jdk version" "$LAST_JSON" '"jdk":"25.0.1"'
assert_contains "defaults: os present" "$LAST_JSON" '"os":"'
assert_contains "defaults: kernel present" "$LAST_JSON" '"kernel":"'
assert_not_contains "defaults: no readings" "$LAST_JSON" '"readings"'
assert_contains "defaults: timings full" "$LAST_JSON" '"timings":{"full":'
assert_contains "defaults: timings configuration" "$LAST_JSON" '"configuration":{'
assert_not_contains "defaults: no incremental_app" "$LAST_JSON" '"incremental_app"'
assert_not_contains "defaults: no incremental_sage" "$LAST_JSON" '"incremental_sage"'
assert_eq "defaults: 1 untimed + 7 full + 7 configuration calls" "15" "$(call_count)"

U="$(call_block 1)"
assert_contains "untimed: streams its output" "$OUT" "fake gradle call 1 output"
assert_contains "untimed: first task" "$U" "ARG::apps:android:assembleDebug"
assert_contains "untimed: second task" "$U" "ARG::apps:jvm:assemble"
assert_contains "untimed: console plain" "$U" "ARG:--console=plain"
assert_contains "untimed: init script exists" "$U" "INIT_EXISTS=yes"
assert_not_contains "untimed: no rerun" "$U" "ARG:--rerun-tasks"
assert_not_contains "untimed: build cache allowed" "$U" "ARG:--no-build-cache"
assert_not_contains "untimed: online" "$U" "ARG:--offline"

T="$(call_block 2)"
assert_eq "timed: exact args" ":apps:android:assembleDebug :apps:jvm:assemble --console=plain --rerun-tasks --no-build-cache --offline" "$(call_args 2 | tr '\n' ' ' | sed 's/ $//')"
assert_contains "timed: flags kept on every call" "$(call_args 8 | tr '\n' ' ')" "--rerun-tasks --no-build-cache --offline"
for i in 3 4 5 6 7 8; do
  assert_eq "full call $i: exact args" ":apps:android:assembleDebug :apps:jvm:assemble --console=plain --rerun-tasks --no-build-cache --offline" "$(call_args "$i" | tr '\n' ' ' | sed 's/ $//')"
done
C="$(call_block 9)"
assert_eq "configuration: exact args" ":apps:android:assembleDebug :apps:jvm:assemble --console=plain --dry-run --no-configuration-cache --offline --no-build-cache" "$(call_args 9 | tr '\n' ' ' | sed 's/ $//')"
assert_contains "configuration: console plain" "$C" "ARG:--console=plain"
assert_not_contains "configuration: no rerun" "$C" "ARG:--rerun-tasks"
assert_not_contains "configuration: init script absent" "$C" "INIT_EXISTS"
for i in 10 11 12 13 14 15; do
  assert_eq "configuration call $i: exact args" ":apps:android:assembleDebug :apps:jvm:assemble --console=plain --dry-run --no-configuration-cache --offline --no-build-cache" "$(call_args "$i" | tr '\n' ' ' | sed 's/ $//')"
done
assert_not_contains "timed: output logged, not streamed" "$OUT" "fake gradle call 2 output"
assert_contains "defaults: progress names label and pass" "$OUT" "full pass 1/7:"
assert_contains "defaults: progress last pass" "$OUT" "full pass 7/7:"
assert_eq "defaults: one progress line per pass" "7" "$(printf '%s\n' "$OUT" | grep -c '^full pass ' || true)"
assert_contains "configuration: progress names label and pass" "$OUT" "configuration pass 1/7:"
assert_contains "configuration: progress last pass" "$OUT" "configuration pass 7/7:"
assert_eq "configuration: one progress line per pass" "7" "$(printf '%s\n' "$OUT" | grep -c '^configuration pass ' || true)"
assert_eq "defaults: 7 full passes" "7" "$(pass_count "$(printf '%s' "$LAST_JSON" | sed -n 's/.*"full":{"median"[^}]*}.*/&/p')")"
assert_eq "defaults: 7 full passes recorded" "7" "$(timing_passes "$LAST_JSON" full | awk -F, '{ print NF }')"
MED="$(timing_median "$LAST_JSON" full)"
VALS="$(timing_passes "$LAST_JSON" full | tr ',' '\n' | awk 'NR > 2 { printf "%s ", $1 }')"
assert_num_close "defaults: median of last 5" "$(expected_median $VALS)" "$MED"
assert_eq "defaults: 7 configuration passes" "7" "$(timing_passes "$LAST_JSON" configuration | awk -F, '{ print NF }')"
assert_num_close "defaults: configuration median of last 5" "$(expected_median $(timing_passes "$LAST_JSON" configuration | tr ',' '\n' | awk 'NR > 2 { printf "%s ", $1 }'))" "$(timing_median "$LAST_JSON" configuration)"
assert_temp_clean "defaults"
assert_app_clean "defaults" "$APP"

# ============================================================================
# 3. Custom counts, discard, and median for odd and even counts
# ============================================================================
printf '%s\n' 0.20 0.10 0.02 0.03 >"$TMP/delays"
reset_env
export FAKE_GRADLE_DELAY_FILE="$TMP/delays"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 1 --record 3 :app:custom
assert_rc "custom discard/record" 0
assert_result_last "custom discard/record"
assert_contains "custom: discard field" "$LAST_JSON" '"discard":1'
assert_contains "custom: record field" "$LAST_JSON" '"record":3'
assert_eq "custom: 1 untimed + 4 full + 4 configuration calls" "9" "$(call_count)"
assert_eq "custom: 4 passes kept" "4" "$(pass_count "$LAST_JSON")"
assert_eq "custom: 4 full passes recorded" "4" "$(timing_passes "$LAST_JSON" full | awk -F, '{ print NF }')"
VALS="$(timing_passes "$LAST_JSON" full | tr ',' '\n' | awk 'NR > 1 { printf "%s ", $1 }')"
assert_num_close "custom: median over recorded 3" "$(expected_median $VALS)" "$(timing_median "$LAST_JSON" full)"
assert_contains "custom: progress is N/4" "$OUT" "full pass 4/4:"
assert_temp_clean "custom discard/record"

printf '%s\n' 0.10 0.02 >"$TMP/delays2"
reset_env
export FAKE_GRADLE_DELAY_FILE="$TMP/delays2"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 2 :app:even
assert_rc "even median" 0
assert_result_last "even median"
assert_eq "even median: 2 passes" "2" "$(pass_count "$LAST_JSON")"
VALS="$(timing_passes "$LAST_JSON" full | tr ',' '\n' | awk '{ printf "%s ", $1 }')"
assert_num_close "even median: average of two middle passes" "$(expected_median $VALS)" "$(timing_median "$LAST_JSON" full)"
MED="$(timing_median "$LAST_JSON" full)"
assert_match "even median: plain decimal" '^[0-9]+\.[0-9]+$' "$MED"
assert_temp_clean "even median"

# ============================================================================
# 4. Run from a subdirectory and through --repo
# ============================================================================
reset_env
run_bt "$APP/src" /bin/bash ../sage/scripts/build-timing.sh :app:subdir
assert_rc "from a subdirectory" 0
assert_result_last "from a subdirectory"
assert_contains "from a subdirectory: app commit" "$LAST_JSON" "\"app_commit\":\"$APP_HEAD\""
assert_contains "from a subdirectory: untimed ran in the app root" "$(call_block 1)" "PWD=$APP"
assert_contains "from a subdirectory: task passed" "$LAST_JSON" '":app:subdir"'
assert_temp_clean "from a subdirectory"

mkdir -p "$TMP/outside"
reset_env
run_bt "$TMP/outside" /bin/bash "$APP/sage/scripts/build-timing.sh" --repo "$APP" :app:repo
assert_rc "through --repo" 0
assert_result_last "through --repo"
assert_contains "through --repo: app commit" "$LAST_JSON" "\"app_commit\":\"$APP_HEAD\""
assert_contains "through --repo: untimed ran in the repo root" "$(call_block 1)" "PWD=$APP"
assert_contains "through --repo: task passed" "$LAST_JSON" '":app:repo"'
assert_temp_clean "through --repo"

# ============================================================================
# 5. Unknown values are left out; SAGE's own checkout leaves sage_commit out
# ============================================================================
reset_env
export FAKE_GRADLE_NO_VERSIONS=1
mv "$APP/sage/gradle/libs.versions.toml" "$TMP/catalog.bak"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh :app:nocatalog
mv "$TMP/catalog.bak" "$APP/sage/gradle/libs.versions.toml"
assert_rc "unknown values" 0
assert_result_last "unknown values"
for key in gradle jdk kotlin agp; do
  assert_not_contains "unknown values: no $key" "$LAST_JSON" "\"$key\""
done
assert_contains "unknown values: os still present" "$LAST_JSON" '"os":"'
assert_not_contains "unknown values: no null" "$LAST_JSON" ':null'
assert_not_contains "unknown values: no empty string" "$LAST_JSON" ':""'
assert_temp_clean "unknown values"
assert_app_clean "unknown values" "$APP"

cp "$TMP/fake-gradlew" "$SAGE_SRC/gradlew"
chmod +x "$SAGE_SRC/gradlew"
SAGE_SELF_HEAD="$(g -C "$SAGE_SRC" rev-parse HEAD)"
reset_env
run_bt "$SAGE_SRC" /bin/bash scripts/build-timing.sh :app:fromsage
assert_rc "SAGE's own checkout" 0
assert_result_last "SAGE's own checkout"
assert_contains "SAGE's own checkout: app_commit is SAGE HEAD" "$LAST_JSON" "\"app_commit\":\"$SAGE_SELF_HEAD\""
assert_not_contains "SAGE's own checkout: no sage_commit" "$LAST_JSON" '"sage_commit"'
assert_contains "SAGE's own checkout: reads its own catalog" "$LAST_JSON" '"kotlin":"2.5.0"'
assert_contains "SAGE's own checkout: ran in SAGE root" "$(call_block 1)" "PWD=$SAGE_SRC"
assert_temp_clean "SAGE's own checkout"

# ============================================================================
# 6. Failures: untimed build and the 3rd timed pass
# ============================================================================
reset_env
export FAKE_GRADLE_FAIL_UNTIMED=1
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh :app:failuntimed
assert_rc "untimed failure" 1
assert_result_last "untimed failure"
assert_contains "untimed failure: status" "$LAST_JSON" '"status":"failed"'
assert_contains "untimed failure: reason" "$LAST_JSON" '"reason":"untimed build failed"'
assert_not_contains "untimed failure: no timings" "$LAST_JSON" '"timings"'
assert_contains "untimed failure: keeps tasks" "$LAST_JSON" '":app:failuntimed"'
assert_contains "untimed failure: keeps commits" "$LAST_JSON" "\"app_commit\":\"$APP_HEAD\""
assert_contains "untimed failure: keeps versions known so far" "$LAST_JSON" '"gradle":"9.6.0"'
assert_contains "untimed failure: output was streamed" "$OUT" "fake gradle call 1 output"
assert_contains "untimed failure: error was streamed" "$ERR" "FAKE_GRADLE_FAILED_UNTIMED"
assert_eq "untimed failure: no timed calls" "1" "$(call_count)"
assert_temp_clean "untimed failure"
assert_app_clean "untimed failure" "$APP"

reset_env
export FAKE_GRADLE_FAIL_TIMED_PASS=3
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh :app:failpass
assert_rc "3rd pass failure" 1
assert_result_last "3rd pass failure"
assert_contains "3rd pass failure: status" "$LAST_JSON" '"status":"failed"'
assert_contains "3rd pass failure: reason" "$LAST_JSON" '"reason":"full pass 3 failed"'
assert_not_contains "3rd pass failure: no timings" "$LAST_JSON" '"timings"'
assert_eq "3rd pass failure: stops after 3 timed calls" "4" "$(call_count)"
assert_contains "3rd pass failure: progress marks the failed pass" "$OUT" "full pass 3/7: failed"
assert_contains "3rd pass failure: prints log tail" "$ERR" "FAKE_GRADLE_TAIL_MARKER"
assert_temp_clean "3rd pass failure"
assert_app_clean "3rd pass failure" "$APP"

# ============================================================================
# 7. SIGTERM during a timed pass: stops Gradle now, cleans up, reports interrupted
# ============================================================================
reset_env
export FAKE_GRADLE_HANG_TIMED=1
export FAKE_GRADLE_HANG_PASS=1
export FAKE_GRADLE_STARTED_MARKER="$TMP/started.marker"
export FAKE_GRADLE_PID_FILE="$TMP/gradle.pid"
rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"
: >"$TMP/sig.out"
: >"$TMP/sig.err"
(cd "$APP" && exec /bin/bash sage/scripts/build-timing.sh :app:sigterm) >"$TMP/sig.out" 2>"$TMP/sig.err" </dev/null &
spid=$!
i=0
while [ ! -f "$FAKE_GRADLE_STARTED_MARKER" ] && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
if [ -f "$FAKE_GRADLE_STARTED_MARKER" ]; then ok; else bad "SIGTERM: timed pass did not start"; fi
gpid="$(cat "$FAKE_GRADLE_PID_FILE" 2>/dev/null || true)"
kill -TERM "$spid" 2>/dev/null || true
i=0
while kill -0 "$spid" 2>/dev/null && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
if kill -0 "$spid" 2>/dev/null; then
  kill -KILL "$spid" 2>/dev/null || true
  wait "$spid" 2>/dev/null || true
  bad "SIGTERM: script did not exit after SIGTERM"
  RC=999
else
  wait "$spid"
  RC=$?
fi
OUT="$(cat "$TMP/sig.out")"
ERR="$(cat "$TMP/sig.err")"
assert_rc "SIGTERM" 143
assert_result_last "SIGTERM"
assert_contains "SIGTERM: status" "$LAST_JSON" '"status":"failed"'
assert_contains "SIGTERM: reason" "$LAST_JSON" '"reason":"interrupted"'
assert_not_contains "SIGTERM: no timings" "$LAST_JSON" '"timings"'
assert_eq "SIGTERM: one untimed and one started timed call" "2" "$(call_count)"
if [ -n "$gpid" ] && kill -0 "$gpid" 2>/dev/null; then
  bad "SIGTERM: Gradle process still running"
  kill -KILL "$gpid" 2>/dev/null || true
else
  ok
fi
assert_temp_clean "SIGTERM"
rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"

# ============================================================================
# 8. A comma-decimal locale does not leak into the JSON numbers
# ============================================================================
COMMA_LOCALE=""
for loc in $(locale -a 2>/dev/null); do
  case "$loc" in
    de_DE*|fr_FR*|es_ES*|it_IT*|pt_BR*|nl_NL*) ;;
    *) continue ;;
  esac
  if LC_ALL="$loc" awk 'BEGIN { exit !(sprintf("%.1f", 0.5) ~ /,/) }' 2>/dev/null; then
    COMMA_LOCALE="$loc"
    break
  fi
done
if [ -z "$COMMA_LOCALE" ]; then
  COMMA_LOCALE="de_DE.UTF-8"   # not installed here; the LC_ALL=C check still runs
fi
printf '%s\n' 0.05 0.02 >"$TMP/locale-delays"
reset_env
export FAKE_GRADLE_DELAY_FILE="$TMP/locale-delays"
export LC_ALL="$COMMA_LOCALE" LC_NUMERIC="$COMMA_LOCALE"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 2 :app:locale
assert_rc "comma locale: run" 0
assert_result_last "comma locale"
assert_contains "comma locale: forces LC_ALL=C for Gradle" "$(call_block 1)" "LC_ALL=C"
assert_eq "comma locale: 2 passes, not split on commas" "2" "$(pass_count "$LAST_JSON")"
assert_match "comma locale: passes are plain decimals" '^[0-9]+\.[0-9]+,[0-9]+\.[0-9]+$' "$(passes_of "$LAST_JSON")"
assert_match "comma locale: median is a plain decimal" '^[0-9]+\.[0-9]+$' "$(median_of "$LAST_JSON")"
assert_match "comma locale: seconds is a plain decimal" '^[0-9]+\.[0-9]+$' "$(seconds_of "$LAST_JSON")"
assert_temp_clean "comma locale"
unset LC_ALL LC_NUMERIC

# ============================================================================
# 9. JSON quoting and control-character dropping
# ============================================================================
reset_env
export FAKE_UNAME_R="kernel\"with\\slash$(printf '\001')control"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh ':app:"quoted"\back'
assert_rc "quoting" 0
assert_result_last "quoting"
assert_contains "quoting: kernel escaped and control dropped" "$LAST_JSON" '"kernel":"kernel\"with\\slashcontrol"'
assert_contains "quoting: task escaped" "$LAST_JSON" '"tasks":[":app:\"quoted\"\\back"]'
assert_temp_clean "quoting"

# ============================================================================
# 10. Incremental options: usage errors, checked before the first build
# ============================================================================
printf 'package outside\n' >"$TMP/outside.kt"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file
assert_rc "app-file missing value" 2
assert_not_contains "app-file missing value: no result" "$OUT" "BUILD_TIMING"
assert_eq "app-file missing value: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --sage-file
assert_rc "sage-file missing value" 2
assert_not_contains "sage-file missing value: no result" "$OUT" "BUILD_TIMING"
assert_eq "sage-file missing value: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/NoSuch.kt :app:x
assert_rc "missing app file" 2
assert_contains "missing app file: message" "$ERR" "no such file"
assert_not_contains "missing app file: no result" "$OUT" "BUILD_TIMING"
assert_eq "missing app file: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src :app:x
assert_rc "directory app file" 2
assert_contains "directory app file: message" "$ERR" "not a regular file"
assert_not_contains "directory app file: no result" "$OUT" "BUILD_TIMING"
assert_eq "directory app file: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file "$TMP/outside.kt" :app:x
assert_rc "absolute outside app file" 2
assert_contains "absolute outside app file: message" "$ERR" "outside the app"
assert_not_contains "absolute outside app file: no result" "$OUT" "BUILD_TIMING"
assert_eq "absolute outside app file: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --sage-file ../outside.kt :app:x
assert_rc "relative outside sage file" 2
assert_contains "relative outside sage file: message" "$ERR" "outside the app"
assert_not_contains "relative outside sage file: no result" "$OUT" "BUILD_TIMING"
assert_eq "relative outside sage file: no gradle call" "0" "$(call_count)"

ln -s "$TMP/outside.kt" "$APP/src/link.kt"
reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/link.kt :app:x
rm -f "$APP/src/link.kt"
assert_rc "symlink outside app file" 2
assert_contains "symlink outside app file: message" "$ERR" "outside the app"
assert_not_contains "symlink outside app file: no result" "$OUT" "BUILD_TIMING"
assert_eq "symlink outside app file: no gradle call" "0" "$(call_count)"

printf 'package demo\n' >"$APP/src/ro.kt"
chmod 0444 "$APP/src/ro.kt"
reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/ro.kt :app:x
RC_RO="$RC"
ERR_RO="$ERR"
chmod 0644 "$APP/src/ro.kt"
rm -f "$APP/src/ro.kt"
if [ "$(id -u)" -ne 0 ]; then
  assert_rc "unwritable app file" 2
  assert_contains "unwritable app file: message" "$ERR_RO" "not writable"
  assert_not_contains "unwritable app file: no result" "$OUT" "BUILD_TIMING"
  assert_eq "unwritable app file: no gradle call" "0" "$(call_count)"
else
  ok; ok; ok
fi

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --sage-file src/Nope.kt :app:x
assert_rc "missing sage file with valid app file" 2
assert_contains "missing sage file: message names it" "$ERR" "Nope.kt"
assert_not_contains "missing sage file: no result" "$OUT" "BUILD_TIMING"
assert_eq "missing sage file: checked before first build" "0" "$(call_count)"
assert_app_clean "incremental usage errors" "$APP"

# ============================================================================
# 11. Timings left out when not asked for: one file at a time
# ============================================================================
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
cp -p "$APP/src/NoNewline.kt" "$TMP/nonl.before"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:apponly
assert_rc "app file only" 0
assert_result_last "app file only"
assert_contains "app file only: full present" "$LAST_JSON" '"full":{'
assert_contains "app file only: configuration present" "$LAST_JSON" '"configuration":{'
assert_contains "app file only: incremental_app present" "$LAST_JSON" '"incremental_app":{'
assert_not_contains "app file only: no incremental_sage" "$LAST_JSON" '"incremental_sage"'
assert_eq "app file only: 1 untimed + 1 full + 1 config + 1 settle + 1 pass" "5" "$(call_count)"
assert_eq "app file only: settling build not timed" "0" "$(call_timed 4)"
assert_eq "app file only: pass is timed" "1" "$(call_timed 5)"
assert_eq "app file only: pass sees one edit" "1" "$(printf '%s\n' $(call_probes 5) | wc -w | tr -d ' ')"
assert_file_same "app file only: restores the file" "$TMP/edit.before" "$APP/src/Edit.kt"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --sage-file src/NoNewline.kt --discard 0 --record 1 :app:sageonly
assert_rc "sage file only" 0
assert_result_last "sage file only"
assert_contains "sage file only: full present" "$LAST_JSON" '"full":{'
assert_contains "sage file only: configuration present" "$LAST_JSON" '"configuration":{'
assert_contains "sage file only: incremental_sage present" "$LAST_JSON" '"incremental_sage":{'
assert_not_contains "sage file only: no incremental_app" "$LAST_JSON" '"incremental_app"'
assert_eq "sage file only: 1 untimed + 1 full + 1 config + 1 settle + 1 pass" "5" "$(call_count)"
assert_file_same "sage file only: restores the file without a final newline" "$TMP/nonl.before" "$APP/src/NoNewline.kt"

# ============================================================================
# 12. Both files in one run: order, flags, accumulated edits, restoration
# ============================================================================
chmod 0750 "$APP/src/Edit.kt"
chmod 0600 "$APP/src/NoNewline.kt"
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
cp -p "$APP/src/NoNewline.kt" "$TMP/nonl.before"
reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --sage-file src/NoNewline.kt :apps:a :apps:b
assert_rc "both files" 0
assert_result_last "both files"
assert_contains "both: status ok" "$LAST_JSON" '"status":"ok"'
assert_match "both: timing order full then configuration then app then sage" '"timings":\{"full":.*"configuration":.*"incremental_app":.*"incremental_sage":' "$LAST_JSON"
assert_match "both: full before configuration before app before sage" '"full":{"median".*"configuration":{"median".*"incremental_app":{"median".*"incremental_sage":{"median"' "$LAST_JSON"
assert_eq "both: 1 untimed + 7 full + 7 config + 8 app + 8 sage calls" "31" "$(call_count)"
for i in 2 3 4 5 6 7 8; do
  assert_eq "both full call $i: exact args" ":apps:a :apps:b --console=plain --rerun-tasks --no-build-cache --offline" "$(call_args "$i" | tr '\n' ' ' | sed 's/ $//')"
done
for i in 9 10 11 12 13 14 15; do
  assert_eq "both configuration call $i: exact args" ":apps:a :apps:b --console=plain --dry-run --no-configuration-cache --offline --no-build-cache" "$(call_args "$i" | tr '\n' ' ' | sed 's/ $//')"
done
for i in 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31; do
  assert_eq "both incremental call $i: exact args" ":apps:a :apps:b --console=plain --no-build-cache --offline" "$(call_args "$i" | tr '\n' ' ' | sed 's/ $//')"
done
assert_not_contains "both: untimed online build has no offline" "$(call_block 1)" "ARG:--offline"
assert_eq "both: app settling build not timed" "0" "$(call_timed 16)"
assert_eq "both: app settling build sees no edit" "" "$(call_probes 16)"
assert_eq "both: sage settling build not timed" "0" "$(call_timed 24)"
assert_eq "both: sage settling build sees no edit after restore" "" "$(call_probes 24)"
assert_eq "both: only the 28 timed passes count as timed" "28" "$(cat "$FAKE_GRADLE_STATE/timed")"
assert_probe_growth "incremental_app" 17 23
assert_probe_growth "incremental_sage" 25 31
assert_eq "both: 7 incremental_app passes recorded" "7" "$(timing_passes "$LAST_JSON" incremental_app | awk -F, '{ print NF }')"
assert_eq "both: 7 incremental_sage passes recorded" "7" "$(timing_passes "$LAST_JSON" incremental_sage | awk -F, '{ print NF }')"
assert_eq "both: 7 full passes recorded" "7" "$(timing_passes "$LAST_JSON" full | awk -F, '{ print NF }')"
assert_eq "both: 7 configuration passes recorded" "7" "$(timing_passes "$LAST_JSON" configuration | awk -F, '{ print NF }')"
assert_contains "both: progress app" "$OUT" "incremental_app pass 7/7:"
assert_contains "both: progress sage" "$OUT" "incremental_sage pass 7/7:"
assert_eq "both: one progress line per app pass" "7" "$(printf '%s\n' "$OUT" | grep -c '^incremental_app pass ' || true)"
assert_eq "both: one progress line per sage pass" "7" "$(printf '%s\n' "$OUT" | grep -c '^incremental_sage pass ' || true)"
app_names="$(call_probes 23)"
sage_names="$(call_probes 31)"
for n in $sage_names; do
  case " $app_names " in *" $n "*) bad "both: probe name reused across timings: $n" ;; esac
done
ok
assert_file_same "both: restores app file bytes and mode" "$TMP/edit.before" "$APP/src/Edit.kt"
assert_file_same "both: restores sage file bytes and mode" "$TMP/nonl.before" "$APP/src/NoNewline.kt"
assert_app_clean "both files" "$APP"
assert_temp_clean "both files"

# ============================================================================
# 13. A pre-existing uncommitted edit survives
# ============================================================================
printf '\n// local uncommitted edit\n' >>"$APP/src/Edit.kt"
cp -p "$APP/src/Edit.kt" "$TMP/edit.local"
reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:local
assert_rc "uncommitted edit" 0
assert_result_last "uncommitted edit"
assert_file_same "uncommitted edit: restored byte for byte and mode" "$TMP/edit.local" "$APP/src/Edit.kt"
assert_contains "uncommitted edit: still in the diff" "$(g -C "$APP" diff -- src/Edit.kt)" "local uncommitted edit"
assert_temp_clean "uncommitted edit"
g -C "$APP" checkout -- src/Edit.kt

# ============================================================================
# 14. A failed incremental pass: no timings at all, file restored
# ============================================================================
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
cp -p "$APP/src/NoNewline.kt" "$TMP/nonl.before"
reset_env
export FAKE_GRADLE_FAIL_PROBE_COUNT=2
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --sage-file src/NoNewline.kt --discard 0 --record 2 :app:failinc
assert_rc "failed incremental_app pass" 1
assert_result_last "failed incremental_app pass"
assert_contains "failed incremental_app pass: status" "$LAST_JSON" '"status":"failed"'
assert_contains "failed incremental_app pass: reason" "$LAST_JSON" '"reason":"incremental_app pass 2 failed"'
assert_not_contains "failed incremental_app pass: no timings" "$LAST_JSON" '"timings"'
assert_contains "failed incremental_app pass: keeps commits" "$LAST_JSON" "\"app_commit\":\"$APP_HEAD\""
assert_contains "failed incremental_app pass: prints log tail" "$ERR" "FAKE_GRADLE_TAIL_MARKER"
assert_file_same "failed incremental_app pass: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
assert_file_same "failed incremental_app pass: leaves sage file alone" "$TMP/nonl.before" "$APP/src/NoNewline.kt"
assert_eq "failed incremental_app pass: calls up to the failure" "8" "$(call_count)"
assert_temp_clean "failed incremental_app pass"

reset_env
export FAKE_GRADLE_FAIL_PROBE_COUNT=1
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --sage-file src/NoNewline.kt --discard 0 --record 1 :app:failincsage
assert_rc "failed incremental_sage pass" 1
assert_result_last "failed incremental_sage pass"
assert_contains "failed incremental_sage pass: reason" "$LAST_JSON" '"reason":"incremental_sage pass 1 failed"'
assert_not_contains "failed incremental_sage pass: no timings" "$LAST_JSON" '"timings"'
assert_file_same "failed incremental_sage pass: restores sage file" "$TMP/nonl.before" "$APP/src/NoNewline.kt"
assert_temp_clean "failed incremental_sage pass"
assert_app_clean "failed incremental passes" "$APP"

# ============================================================================
# 15. Signals during an incremental pass restore the file
# ============================================================================
for spec in INT:130 TERM:143 HUP:129; do
  sig="${spec%%:*}"
  want="${spec##*:}"
  cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
  reset_env
  export FAKE_GRADLE_HANG_PROBE_COUNT=1
  export FAKE_GRADLE_STARTED_MARKER="$TMP/started.marker"
  export FAKE_GRADLE_PID_FILE="$TMP/gradle.pid"
  rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"
  : >"$TMP/sig.out"
  : >"$TMP/sig.err"
  set -m
  (cd "$APP" && exec /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:sig) >"$TMP/sig.out" 2>"$TMP/sig.err" </dev/null &
  spid=$!
  set +m
  i=0
  while [ ! -f "$FAKE_GRADLE_STARTED_MARKER" ] && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
  if [ -f "$FAKE_GRADLE_STARTED_MARKER" ]; then ok; else bad "incremental SIG$sig: pass did not start"; fi
  gpid="$(cat "$FAKE_GRADLE_PID_FILE" 2>/dev/null || true)"
  kill -"$sig" "$spid" 2>/dev/null || true
  i=0
  while kill -0 "$spid" 2>/dev/null && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
  if kill -0 "$spid" 2>/dev/null; then
    kill -KILL "$spid" 2>/dev/null || true
    wait "$spid" 2>/dev/null || true
    bad "incremental SIG$sig: script did not exit"
    RC=999
  else
    wait "$spid"
    RC=$?
  fi
  OUT="$(cat "$TMP/sig.out")"
  ERR="$(cat "$TMP/sig.err")"
  assert_rc "incremental SIG$sig" "$want"
  assert_result_last "incremental SIG$sig"
  assert_contains "incremental SIG$sig: status" "$LAST_JSON" '"status":"failed"'
  assert_contains "incremental SIG$sig: reason" "$LAST_JSON" '"reason":"interrupted"'
  assert_not_contains "incremental SIG$sig: no timings" "$LAST_JSON" '"timings"'
  assert_file_same "incremental SIG$sig: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
  if [ -n "$gpid" ] && kill -0 "$gpid" 2>/dev/null; then
    bad "incremental SIG$sig: Gradle process still running"
    kill -KILL "$gpid" 2>/dev/null || true
  else
    ok
  fi
  assert_temp_clean "incremental SIG$sig"
  rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"
done

# ============================================================================
# 16. A signal between the backup and the edit still restores the file
# ============================================================================
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
reset_env
export FAKE_GRADLE_TOUCH_ON_SETTLE="$TMP/datewait"
export FAKE_DATE_WAIT_MARKER="$TMP/datewait"
export FAKE_DATE_STARTED_MARKER="$TMP/datestart"
rm -f "$FAKE_GRADLE_TOUCH_ON_SETTLE" "$FAKE_DATE_STARTED_MARKER"
: >"$TMP/sig.out"
: >"$TMP/sig.err"
(cd "$APP" && exec /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:between) >"$TMP/sig.out" 2>"$TMP/sig.err" </dev/null &
spid=$!
i=0
while [ ! -f "$FAKE_DATE_STARTED_MARKER" ] && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
if [ -f "$FAKE_DATE_STARTED_MARKER" ]; then ok; else bad "between backup and edit: did not reach the edit"; fi
kill -TERM "$spid" 2>/dev/null || true
i=0
while kill -0 "$spid" 2>/dev/null && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
if kill -0 "$spid" 2>/dev/null; then
  kill -KILL "$spid" 2>/dev/null || true
  wait "$spid" 2>/dev/null || true
  bad "between backup and edit: script did not exit"
  RC=999
else
  wait "$spid"
  RC=$?
fi
OUT="$(cat "$TMP/sig.out")"
ERR="$(cat "$TMP/sig.err")"
assert_rc "between backup and edit" 143
assert_result_last "between backup and edit"
assert_contains "between backup and edit: reason" "$LAST_JSON" '"reason":"interrupted"'
assert_not_contains "between backup and edit: no timings" "$LAST_JSON" '"timings"'
assert_file_same "between backup and edit: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
assert_eq "between backup and edit: no pass build started" "4" "$(call_count)"
assert_temp_clean "between backup and edit"
rm -f "$TMP/datewait" "$TMP/datestart"

# ============================================================================
# 17. Two TERMs in quick succession during an incremental pass still restore
# ============================================================================
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
reset_env
export FAKE_GRADLE_HANG_PROBE_COUNT=1
export FAKE_GRADLE_IGNORE_TERM=1
export FAKE_GRADLE_STARTED_MARKER="$TMP/started.marker"
export FAKE_GRADLE_PID_FILE="$TMP/gradle.pid"
rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"
: >"$TMP/sig.out"
: >"$TMP/sig.err"
set -m
(cd "$APP" && exec /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:twoterm) >"$TMP/sig.out" 2>"$TMP/sig.err" </dev/null &
spid=$!
set +m
i=0
while [ ! -f "$FAKE_GRADLE_STARTED_MARKER" ] && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
if [ -f "$FAKE_GRADLE_STARTED_MARKER" ]; then ok; else bad "two TERMs: pass did not start"; fi
gpid="$(cat "$FAKE_GRADLE_PID_FILE" 2>/dev/null || true)"
kill -TERM "$spid" 2>/dev/null || true
sleep 0.1
kill -TERM "$spid" 2>/dev/null || true
i=0
while kill -0 "$spid" 2>/dev/null && [ "$i" -lt 120 ]; do sleep 0.05; i=$((i + 1)); done
if kill -0 "$spid" 2>/dev/null; then
  kill -KILL "$spid" 2>/dev/null || true
  wait "$spid" 2>/dev/null || true
  bad "two TERMs: script did not exit"
  RC=999
else
  wait "$spid"
  RC=$?
fi
OUT="$(cat "$TMP/sig.out")"
ERR="$(cat "$TMP/sig.err")"
assert_rc "two TERMs" 143
assert_result_last "two TERMs"
assert_contains "two TERMs: status" "$LAST_JSON" '"status":"failed"'
assert_contains "two TERMs: reason" "$LAST_JSON" '"reason":"interrupted"'
assert_not_contains "two TERMs: no timings" "$LAST_JSON" '"timings"'
assert_file_same "two TERMs: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
if [ -n "$gpid" ] && kill -0 "$gpid" 2>/dev/null; then
  bad "two TERMs: Gradle process still running"
  kill -KILL "$gpid" 2>/dev/null || true
else
  ok
fi
assert_temp_clean "two TERMs"
rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"
g -C "$APP" checkout -- src/Edit.kt

# ============================================================================
# 18. Gradle ignores TERM: the wait is bounded and it is killed
# ============================================================================
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
reset_env
export FAKE_GRADLE_HANG_PROBE_COUNT=1
export FAKE_GRADLE_IGNORE_TERM=1
export FAKE_GRADLE_STARTED_MARKER="$TMP/started.marker"
export FAKE_GRADLE_PID_FILE="$TMP/gradle.pid"
rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"
: >"$TMP/sig.out"
: >"$TMP/sig.err"
set -m
(cd "$APP" && exec /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:ignterm) >"$TMP/sig.out" 2>"$TMP/sig.err" </dev/null &
spid=$!
set +m
i=0
while [ ! -f "$FAKE_GRADLE_STARTED_MARKER" ] && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
if [ -f "$FAKE_GRADLE_STARTED_MARKER" ]; then ok; else bad "Gradle ignores TERM: pass did not start"; fi
gpid="$(cat "$FAKE_GRADLE_PID_FILE" 2>/dev/null || true)"
kill -TERM "$spid" 2>/dev/null || true
i=0
while kill -0 "$spid" 2>/dev/null && [ "$i" -lt 120 ]; do sleep 0.05; i=$((i + 1)); done
if kill -0 "$spid" 2>/dev/null; then
  kill -KILL "$spid" 2>/dev/null || true
  wait "$spid" 2>/dev/null || true
  bad "Gradle ignores TERM: script did not exit within its bound"
  RC=999
else
  wait "$spid"
  RC=$?
fi
OUT="$(cat "$TMP/sig.out")"
ERR="$(cat "$TMP/sig.err")"
assert_rc "Gradle ignores TERM" 143
assert_result_last "Gradle ignores TERM"
assert_contains "Gradle ignores TERM: reason" "$LAST_JSON" '"reason":"interrupted"'
assert_file_same "Gradle ignores TERM: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
if [ -n "$gpid" ] && kill -0 "$gpid" 2>/dev/null; then
  bad "Gradle ignores TERM: Gradle process still running"
  kill -KILL "$gpid" 2>/dev/null || true
else
  ok
fi
assert_temp_clean "Gradle ignores TERM"
rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"
g -C "$APP" checkout -- src/Edit.kt

# ============================================================================
# 19. A restore failure keeps the backup, says where, and fails the result
# ============================================================================
cp -p "$APP/src/Break.kt" "$TMP/break.before"
reset_env
export FAKE_GRADLE_BREAK_PATH="src/Break.kt"
export FAKE_GRADLE_BREAK_PROBE_COUNT=1
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/Break.kt --discard 0 --record 1 :app:breakrestore
assert_rc "restore failure" 1
assert_result_last "restore failure"
assert_contains "restore failure: status" "$LAST_JSON" '"status":"failed"'
assert_not_contains "restore failure: no timings" "$LAST_JSON" '"timings"'
assert_contains "restore failure: says restore failed" "$ERR" "could not restore"
bak="$(printf '%s\n' "$ERR" | sed -n 's/.*backup kept at \(.*\)$/\1/p' | head -n 1)"
if [ -n "$bak" ] && [ -f "$bak" ]; then ok; else bad "restore failure: backup kept path not reported: $ERR"; fi
if [ -n "$bak" ] && [ -f "$bak" ]; then
  assert_file_same "restore failure: kept backup matches original" "$TMP/break.before" "$bak"
fi
rm -rf "$APP/src/Break.kt"
cp -p "$TMP/break.before" "$APP/src/Break.kt"
if [ -n "$bak" ]; then rm -rf -- "$(dirname "$bak")"; fi
assert_temp_clean "restore failure"
assert_app_clean "restore failure" "$APP"

# ============================================================================
# 20. Closed stdout and a SIGPIPE while printing the result still restore
# ============================================================================
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
reset_env
( cd "$APP" && /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:closed >&- 2>"$TMP/closed.err" )
RC=$?
ERR="$(cat "$TMP/closed.err")"
assert_file_same "stdout closed: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
assert_temp_clean "stdout closed"
g -C "$APP" checkout -- src/Edit.kt

cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
reset_env
export FAKE_GRADLE_TOUCH_FILE="$TMP/pipe-wait"
export FAKE_GRADLE_TOUCH_CALL=5
export FAKE_DATE_WAIT_MARKER="$TMP/pipe-wait"
export FAKE_DATE_STARTED_MARKER="$TMP/pipe-date-started"
rm -f "$FAKE_GRADLE_TOUCH_FILE" "$FAKE_DATE_STARTED_MARKER"
set +o pipefail 2>/dev/null || true
( cd "$APP" && /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:pipe 2>"$TMP/pipe.err" | head -n 4 >/dev/null )
set -o pipefail 2>/dev/null || true
assert_file_same "result SIGPIPE: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
assert_temp_clean "result SIGPIPE"
rm -f "$FAKE_GRADLE_TOUCH_FILE" "$FAKE_DATE_STARTED_MARKER"
g -C "$APP" checkout -- src/Edit.kt

# ============================================================================
# 21. CPU load before the first build, on Linux and macOS
# ============================================================================
mkdir -p "$TMP/read-sys" "$TMP/read-proc"
reset_env
export BUILD_TIMING_SYS_ROOT="$TMP/read-sys"
export BUILD_TIMING_PROC_ROOT="$TMP/read-proc"
printf '0.42 0.15 0.10 1/100 1234\n' >"$TMP/read-proc/loadavg"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 1 :app:loadlinux
assert_rc "Linux load: run" 0
assert_result_last "Linux load"
assert_contains "Linux load: from /proc/loadavg" "$LAST_JSON" '"readings":{"cpu_load_before":0.42}'
assert_not_contains "Linux load: no temperature" "$LAST_JSON" '"cpu_temperature_c"'
assert_not_contains "Linux load: no clock" "$LAST_JSON" '"cpu_clock_mhz"'
assert_temp_clean "Linux load"

reset_env
export BUILD_TIMING_SYS_ROOT="$TMP/read-sys"
export BUILD_TIMING_PROC_ROOT="$TMP/read-proc"
printf '0.00 0.00 0.00 1/100 1234\n' >"$TMP/read-proc/loadavg"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 1 :app:loadzero
assert_rc "Linux load zero: run" 0
assert_result_last "Linux load zero"
assert_contains "Linux load zero: zero is kept" "$LAST_JSON" '"cpu_load_before":0.00'
assert_temp_clean "Linux load zero"

for bad in missing garbage negative; do
  reset_env
  export BUILD_TIMING_SYS_ROOT="$TMP/read-sys"
  export BUILD_TIMING_PROC_ROOT="$TMP/read-proc"
  rm -f "$TMP/read-proc/loadavg"
  case "$bad" in
    garbage) printf 'not-a-number 0.1 0.1\n' >"$TMP/read-proc/loadavg" ;;
    negative) printf -- '-0.50 0.15 0.10\n' >"$TMP/read-proc/loadavg" ;;
  esac
  run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 1 :app:loadbad
  assert_rc "Linux load $bad: run" 0
  assert_result_last "Linux load $bad"
  assert_not_contains "Linux load $bad: no readings" "$LAST_JSON" '"readings"'
  assert_temp_clean "Linux load $bad"
done
rm -f "$TMP/read-proc/loadavg"

reset_env
export FAKE_UNAME_S=Darwin
export FAKE_SYSCTL_LOADAVG="{ 1.25 1.10 0.95 2/200 4321 }"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 1 :app:loadmac
assert_rc "macOS load: run" 0
assert_result_last "macOS load"
assert_contains "macOS load: from sysctl" "$LAST_JSON" '"readings":{"cpu_load_before":1.25}'
assert_not_contains "macOS load: no temperature" "$LAST_JSON" '"cpu_temperature_c"'
assert_not_contains "macOS load: no clock" "$LAST_JSON" '"cpu_clock_mhz"'
assert_temp_clean "macOS load"

reset_env
export FAKE_UNAME_S=Darwin
export FAKE_SYSCTL_FAIL=1
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 1 :app:loadmacfail
assert_rc "macOS load failure: run" 0
assert_result_last "macOS load failure"
assert_not_contains "macOS load failure: no readings" "$LAST_JSON" '"readings"'
assert_temp_clean "macOS load failure"

# ============================================================================
# 22. Temperature and clock readings, sampling and sampler lifecycle
# ============================================================================
R_SYS=""
R_PROC=""
reset_readings_dirs() {
  R_SYS="$TMP/read-sys-fake"
  R_PROC="$TMP/read-proc-fake"
  rm -rf "$R_SYS" "$R_PROC"
  mkdir -p "$R_SYS/class/hwmon" "$R_SYS/class/thermal" "$R_SYS/devices/system/cpu" "$R_PROC"
  export BUILD_TIMING_SYS_ROOT="$R_SYS"
  export BUILD_TIMING_PROC_ROOT="$R_PROC"
  export FAKE_UNAME_S=Linux
  printf '0.42 0.15 0.10 1/100 1234\n' >"$R_PROC/loadavg"
}
set_hwmon() { # hwmon-dir name label=value...
  local hw="$1" name="$2" spec label val n=1
  shift 2
  mkdir -p "$R_SYS/class/hwmon/$hw"
  printf '%s\n' "$name" >"$R_SYS/class/hwmon/$hw/name"
  for spec in "$@"; do
    label="${spec%%=*}"
    val="${spec#*=}"
    if [ "$label" != "-" ]; then printf '%s\n' "$label" >"$R_SYS/class/hwmon/$hw/temp${n}_label"; fi
    if [ "$val" != "MISSING" ]; then printf '%s\n' "$val" >"$R_SYS/class/hwmon/$hw/temp${n}_input"; fi
    n=$((n + 1))
  done
}
set_thermal() { # zone type temp
  mkdir -p "$R_SYS/class/thermal/$1"
  printf '%s\n' "$2" >"$R_SYS/class/thermal/$1/type"
  if [ "$3" != "MISSING" ]; then printf '%s\n' "$3" >"$R_SYS/class/thermal/$1/temp"; fi
}
set_cpu_freq() { # cpu khz ...
  while [ $# -ge 2 ]; do
    mkdir -p "$R_SYS/devices/system/cpu/cpu$1/cpufreq"
    if [ "$2" != "MISSING" ]; then printf '%s\n' "$2" >"$R_SYS/devices/system/cpu/cpu$1/cpufreq/scaling_cur_freq"; fi
    shift 2
  done
}
run_readings_once() { # [options...] task
  run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 1 "$@"
}

# k10temp prefers Tdie over Tctl, by label not file order; clock is the mean over CPUs.
reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tctl=55000" "Tdie=61000"
set_cpu_freq 0 2000000 1 4000000
run_readings_once :app:k10temp
assert_rc "k10temp: run" 0
assert_result_last "k10temp"
assert_contains "k10temp: prefers Tdie" "$LAST_JSON" '"cpu_temperature_c":61.0'
assert_contains "k10temp: clock mean over CPUs in MHz" "$LAST_JSON" '"cpu_clock_mhz":3000.0'
assert_contains "k10temp: load kept too" "$LAST_JSON" '"cpu_load_before":0.42'
assert_temp_clean "k10temp"

# k10temp falls back to Tctl when Tdie is impossible.
reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=0" "Tctl=52000"
run_readings_once :app:k10tc
assert_rc "k10temp Tdie zero: run" 0
assert_result_last "k10temp Tdie zero"
assert_contains "k10temp Tdie zero: falls back to Tctl" "$LAST_JSON" '"cpu_temperature_c":52.0'
assert_temp_clean "k10temp Tdie zero"

# coretemp uses Package id 0, not a core label.
reset_env
reset_readings_dirs
set_hwmon hwmon0 coretemp "Core 0=70000" "Package id 0=65000"
run_readings_once :app:coretemp
assert_rc "coretemp: run" 0
assert_result_last "coretemp"
assert_contains "coretemp: Package id 0" "$LAST_JSON" '"cpu_temperature_c":65.0'
assert_temp_clean "coretemp"

# zenpower is accepted, with Tdie and without a label.
reset_env
reset_readings_dirs
set_hwmon hwmon0 zenpower "Tdie=48000"
run_readings_once :app:zenpower
assert_rc "zenpower: run" 0
assert_result_last "zenpower"
assert_contains "zenpower: Tdie" "$LAST_JSON" '"cpu_temperature_c":48.0'
assert_temp_clean "zenpower"

reset_env
reset_readings_dirs
set_hwmon hwmon0 zenpower "-=49000"
run_readings_once :app:zenpower-nolabel
assert_rc "zenpower no label: run" 0
assert_result_last "zenpower no label"
assert_contains "zenpower no label: first input" "$LAST_JSON" '"cpu_temperature_c":49.0'
assert_temp_clean "zenpower no label"

# No accepted hwmon sensor: an x86_pkg_temp thermal zone is used, not acpitz.
reset_env
reset_readings_dirs
set_thermal thermal_zone0 acpitz 30000
set_thermal thermal_zone1 x86_pkg_temp 52000
run_readings_once :app:thermal
assert_rc "thermal zone: run" 0
assert_result_last "thermal zone"
assert_contains "thermal zone: x86_pkg_temp" "$LAST_JSON" '"cpu_temperature_c":52.0'
assert_temp_clean "thermal zone"

# Wrong-sensor-only machines give no temperature or clock reading.
reset_env
reset_readings_dirs
set_hwmon hwmon0 nouveau "GPU=72000"
set_hwmon hwmon1 nvme "Composite=80000"
set_hwmon hwmon2 nct6775 "SYSTIN=45000"
set_thermal thermal_zone0 acpitz 40000
set_cpu_freq 0 MISSING
run_readings_once :app:wrongsensors
assert_rc "wrong sensors: run" 0
assert_result_last "wrong sensors"
assert_contains "wrong sensors: only load remains" "$LAST_JSON" '"readings":{"cpu_load_before":0.42}'
assert_temp_clean "wrong sensors"

# Missing, garbage, empty, zero, negative and above 150 degree values are left out.
for spec in "Tdie=MISSING" "Tdie=abc" "Tdie=" "Tdie=0" "Tdie=-5000" "Tdie=151000"; do
  reset_env
  reset_readings_dirs
  set_hwmon hwmon0 k10temp "$spec"
  run_readings_once :app:badtemp
  assert_rc "bad temp $spec: run" 0
  assert_result_last "bad temp $spec"
  assert_not_contains "bad temp $spec: no temperature" "$LAST_JSON" '"cpu_temperature_c"'
  assert_temp_clean "bad temp $spec"
done

reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=150000"
run_readings_once :app:temptop
assert_rc "temp 150: run" 0
assert_result_last "temp 150"
assert_contains "temp 150: allowed" "$LAST_JSON" '"cpu_temperature_c":150.0'
assert_temp_clean "temp 150"

# Clock skips impossible per-CPU values, and is absent when none are valid.
reset_env
reset_readings_dirs
set_cpu_freq 0 2000000 1 0 2 abc
run_readings_once :app:clockskip
assert_rc "clock skips bad CPUs: run" 0
assert_result_last "clock skips bad CPUs"
assert_contains "clock skips bad CPUs: valid CPU only" "$LAST_JSON" '"cpu_clock_mhz":2000.0'
assert_temp_clean "clock skips bad CPUs"

reset_env
reset_readings_dirs
set_cpu_freq 0 0 1 MISSING 2 abc
run_readings_once :app:clockbad
assert_rc "clock all bad: run" 0
assert_result_last "clock all bad"
assert_not_contains "clock all bad: no clock" "$LAST_JSON" '"cpu_clock_mhz"'
assert_temp_clean "clock all bad"

# macOS gives load only even if a Linux sys tree is present.
reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=61000"
set_cpu_freq 0 3000000
export FAKE_UNAME_S=Darwin
export FAKE_SYSCTL_LOADAVG="{ 0.75 0.50 0.25 1/100 999 }"
run_readings_once :app:macread
assert_rc "macOS readings: run" 0
assert_result_last "macOS readings"
assert_contains "macOS readings: load from sysctl" "$LAST_JSON" '"cpu_load_before":0.75'
assert_not_contains "macOS readings: no temperature" "$LAST_JSON" '"cpu_temperature_c"'
assert_not_contains "macOS readings: no clock" "$LAST_JSON" '"cpu_clock_mhz"'
assert_temp_clean "macOS readings"

# Sampling happens only in recorded full passes: mean over samples and CPUs.
reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=0"
set_cpu_freq 0 0 1 0
export FAKE_GRADLE_TEMP_FILE="$R_SYS/class/hwmon/hwmon0/temp1_input"
export FAKE_GRADLE_CPU0_FILE="$R_SYS/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq"
export FAKE_GRADLE_CPU1_FILE="$R_SYS/devices/system/cpu/cpu1/cpufreq/scaling_cur_freq"
export FAKE_GRADLE_READINGS_TABLE="$TMP/readings-table"
cat >"$FAKE_GRADLE_READINGS_TABLE" <<'TABLE'
11000 1100000 1300000
31000 2100000 3300000
57000 3100000 4500000
73000 4100000 5300000
91000 5100000 6300000
112000 6100000 7300000
131000 7100000 8300000
151000 8100000 9300000
171000 9100000 10300000
191000 10100000 11300000
211000 11100000 12300000
TABLE
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 1 --record 2 --app-file src/Edit.kt :app:phase
assert_rc "phase sampling: run" 0
assert_result_last "phase sampling"
assert_contains "phase sampling: mean over recorded full samples and CPUs" "$LAST_JSON" '"cpu_temperature_c":44.0'
assert_contains "phase sampling: clock mean over samples and CPUs" "$LAST_JSON" '"cpu_clock_mhz":3250.0'
assert_temp_clean "phase sampling"
g -C "$APP" checkout -- src/Edit.kt

# A failed run still carries the readings it has.
reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=60000"
set_cpu_freq 0 2000000 1 4000000
export FAKE_GRADLE_FAIL_TIMED_PASS=2
run_readings_once :app:failread
assert_rc "failed run readings: exit" 1
assert_result_last "failed run readings"
assert_contains "failed run readings: status" "$LAST_JSON" '"status":"failed"'
assert_not_contains "failed run readings: no timings" "$LAST_JSON" '"timings"'
assert_contains "failed run readings: load" "$LAST_JSON" '"cpu_load_before":0.42'
assert_contains "failed run readings: temperature" "$LAST_JSON" '"cpu_temperature_c":60.0'
assert_contains "failed run readings: clock" "$LAST_JSON" '"cpu_clock_mhz":3000.0'
assert_temp_clean "failed run readings"

# The sampler does not outlive the script after success, failure or SIGTERM.
sampler_running() {
  if command -v pgrep >/dev/null 2>&1; then
    pgrep -f "sleep 37.5" >/dev/null 2>&1
  else
    ps -axo command= 2>/dev/null | grep -F "sleep 37.5" | grep -v grep >/dev/null 2>&1
  fi
}

reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=60000"
export BUILD_TIMING_SAMPLE_INTERVAL=37.5
run_readings_once :app:samplersuccess
assert_rc "sampler after success: run" 0
if sampler_running; then bad "sampler after success: still running"; else ok; fi
assert_temp_clean "sampler after success"
rm -f "$R_SYS/class/hwmon/hwmon0/temp1_input" 2>/dev/null || true

reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=60000"
export BUILD_TIMING_SAMPLE_INTERVAL=37.5
export FAKE_GRADLE_FAIL_TIMED_PASS=2
run_readings_once :app:samplerfail
assert_rc "sampler after failure: exit" 1
if sampler_running; then bad "sampler after failure: still running"; else ok; fi
assert_temp_clean "sampler after failure"

reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=60000"
export BUILD_TIMING_SAMPLE_INTERVAL=37.5
export FAKE_GRADLE_HANG_TIMED=1
export FAKE_GRADLE_HANG_PASS=1
export FAKE_GRADLE_STARTED_MARKER="$TMP/started.marker"
export FAKE_GRADLE_PID_FILE="$TMP/gradle.pid"
rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"
: >"$TMP/sig.out"
: >"$TMP/sig.err"
set -m
(cd "$APP" && exec /bin/bash sage/scripts/build-timing.sh --discard 0 --record 1 :app:samplersig) >"$TMP/sig.out" 2>"$TMP/sig.err" </dev/null &
spid=$!
set +m
i=0
while [ ! -f "$FAKE_GRADLE_STARTED_MARKER" ] && [ "$i" -lt 100 ]; do sleep 0.05; i=$((i + 1)); done
if [ -f "$FAKE_GRADLE_STARTED_MARKER" ]; then ok; else bad "sampler after SIGTERM: pass did not start"; fi
gpid="$(cat "$FAKE_GRADLE_PID_FILE" 2>/dev/null || true)"
kill -TERM "$spid" 2>/dev/null || true
i=0
while kill -0 "$spid" 2>/dev/null && [ "$i" -lt 120 ]; do sleep 0.05; i=$((i + 1)); done
if kill -0 "$spid" 2>/dev/null; then
  kill -KILL "$spid" 2>/dev/null || true
  wait "$spid" 2>/dev/null || true
  bad "sampler after SIGTERM: script did not exit"
  RC=999
else
  wait "$spid"
  RC=$?
fi
OUT="$(cat "$TMP/sig.out")"
ERR="$(cat "$TMP/sig.err")"
assert_rc "sampler after SIGTERM" 143
assert_result_last "sampler after SIGTERM"
assert_contains "sampler after SIGTERM: failed" "$LAST_JSON" '"status":"failed"'
assert_contains "sampler after SIGTERM: keeps readings" "$LAST_JSON" '"cpu_temperature_c":60.0'
if sampler_running; then bad "sampler after SIGTERM: still running"; else ok; fi
if [ -n "$gpid" ] && kill -0 "$gpid" 2>/dev/null; then
  bad "sampler after SIGTERM: Gradle process still running"
  kill -KILL "$gpid" 2>/dev/null || true
else
  ok
fi
assert_temp_clean "sampler after SIGTERM"
rm -f "$FAKE_GRADLE_STARTED_MARKER" "$FAKE_GRADLE_PID_FILE"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
