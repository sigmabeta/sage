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
mkdir -p "$TMP/bin"
export PATH="$TMP/bin:$PATH"
cat >"$TMP/bin/uname" <<SCRIPT
#!/usr/bin/env bash
if [ -n "\${FAKE_UNAME_R:-}" ]; then printf '%s\\n' "\$FAKE_UNAME_R"; else exec "$REAL_UNAME" "\$@"; fi
SCRIPT
chmod +x "$TMP/bin/uname"

# ---- fake Gradle wrapper: records each call, sleeps/fails/hangs on demand ----------------------
cat >"$TMP/fake-gradlew" <<'GRADLE'
#!/usr/bin/env bash
set -u
log="${GRADLE_LOG:?}"
state="${FAKE_GRADLE_STATE:?}"
mkdir -p "$state"
call=0
if [ -f "$state/calls" ]; then call="$(cat "$state/calls")"; fi
call=$((call + 1))
printf '%s\n' "$call" >"$state/calls"
timed=0
all_args="$*"
case " $all_args " in
  *" --rerun-tasks "*|*" --dry-run "*) timed=1 ;;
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
if [ "$timed" = 1 ]; then
  if [ "${FAKE_GRADLE_HANG_TIMED:-0}" = 1 ] && [ "$tcount" = "${FAKE_GRADLE_HANG_PASS:-1}" ]; then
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
  unset FAKE_UNAME_R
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
call_count() { grep -c '^=== call ' "$GRADLE_LOG" || true; }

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

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
