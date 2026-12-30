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

# Bash can't trap a signal that was ignored when it started, and some callers ignore some: CI runners
# SIGPIPE, nohup SIGHUP. Start again with the default for each, so the tests don't depend on the caller.
# The cases that need a signal ignored set that themselves.
STOP_SIGNALS="HUP INT QUIT PIPE ALRM TERM USR1 USR2"
if [ "${1:-}" != --default-signals ]; then
  exec perl -e '$SIG{$_} = "DEFAULT" for split " ", shift; exec @ARGV; die "exec: $!\n"' \
    "$STOP_SIGNALS" "$BASH" "${BASH_SOURCE[0]}" --default-signals
  echo "FATAL: this test needs perl" >&2
  exit 1
fi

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
# A hold file stops date until the test removes it; <file>.reached says it got there.
if [ -n "\${FAKE_DATE_HOLD:-}" ] && [ -f "\$FAKE_DATE_HOLD" ]; then
  : >"\$FAKE_DATE_HOLD.reached"
  i=0
  while [ -f "\$FAKE_DATE_HOLD" ] && [ "\$i" -lt 1200 ]; do sleep 0.05; i=\$((i + 1)); done
fi
exec "$REAL_DATE" "\$@"
SCRIPT
chmod +x "$TMP/bin/date"

# A sampled pass is a handshake, with no real waiting: Gradle writes its sensor values and creates
# "ready"; the sampler's first sleep (0.5) returns once that exists; the sleep after each sample
# creates "sampled" once FAKE_SAMPLES samples are taken; and Gradle's pass ends when that exists.
REAL_SLEEP="$(command -v sleep)"
cat >"$TMP/bin/sleep" <<SCRIPT
#!/bin/sh
if [ -n "\${FAKE_SAMPLES:-}" ]; then
  s="\$FAKE_GRADLE_STATE"
  case "\$1" in
    0.5)
      echo x >>"\$s/samplers"
      while [ ! -e "\$s/ready" ]; do "$REAL_SLEEP" 0.02; done
      rm -f "\$s/ready"
      exit 0 ;;
    "\$BUILD_TIMING_SAMPLE_INTERVAL")
      echo x >>"\$s/taken"
      n=\$(wc -l <"\$s/taken")
      if [ "\$n" -lt "\$FAKE_SAMPLES" ]; then
        printf '%s\\n' "\$FAKE_NEXT_TEMP" >"\$FAKE_GRADLE_TEMP_FILE"
        exit 0
      fi
      rm -f "\$s/taken"
      : >"\$s/sampled" ;;
  esac
fi
exec "$REAL_SLEEP" "\$@"
SCRIPT
chmod +x "$TMP/bin/sleep"

# ---- fake Gradle wrapper: records each call, sleeps/fails/hangs on demand ----------------------
cat >"$TMP/fake-gradlew" <<'GRADLE'
#!/usr/bin/env bash
set -u
hang() { # publishes its pid in one step, so a reader never sees an empty file, then never ends in time
  if [ -n "${FAKE_GRADLE_PID_FILE:-}" ]; then
    printf '%s\n' "$$" >"$FAKE_GRADLE_PID_FILE.part"
    mv -f "$FAKE_GRADLE_PID_FILE.part" "$FAKE_GRADLE_PID_FILE"
  fi
  exec sleep 120
}
await() { # file: up to 60 s
  local i=0
  while [ ! -e "$1" ] && [ "$i" -lt 1200 ]; do sleep 0.05; i=$((i + 1)); done
}
if [ "${FAKE_GRADLE_IGNORE_TERM:-0}" = 1 ]; then trap '' TERM; fi
log="${GRADLE_LOG:?}"
state="${FAKE_GRADLE_STATE:?}"
mkdir -p "$state"
call=0
if [ -f "$state/calls" ]; then call="$(cat "$state/calls")"; fi
call=$((call + 1))
printf '%s\n' "$call" >"$state/calls"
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
  printf 'LC_ALL=%s\n' "${LC_ALL-(unset)}"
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
if [ -n "${FAKE_GRADLE_READINGS_TABLE:-}" ] && [ -f "$FAKE_GRADLE_READINGS_TABLE" ]; then
  _line="$(sed -n "${call}p" "$FAKE_GRADLE_READINGS_TABLE")"
  if [ -n "$_line" ]; then
    set -- $_line
    if [ -n "${1:-}" ] && [ "$1" != - ] && [ -n "${FAKE_GRADLE_TEMP_FILE:-}" ]; then printf '%s\n' "$1" >"$FAKE_GRADLE_TEMP_FILE"; fi
    if [ -n "${2:-}" ] && [ "$2" != - ] && [ -n "${FAKE_GRADLE_CPU0_FILE:-}" ]; then printf '%s\n' "$2" >"$FAKE_GRADLE_CPU0_FILE"; fi
    if [ -n "${3:-}" ] && [ "$3" != - ] && [ -n "${FAKE_GRADLE_CPU1_FILE:-}" ]; then printf '%s\n' "$3" >"$FAKE_GRADLE_CPU1_FILE"; fi
  fi
fi
case " ${FAKE_GRADLE_SAMPLED_CALLS:-} " in
  *" $call "*)
    : >"$state/ready"
    await "$state/sampled"
    rm -f "$state/sampled" ;;
esac
if [ "${FAKE_GRADLE_SPOIL_TIME_CALL:-0}" = "$call" ]; then # replace the file the pass's time goes to
  for f in "$TMPDIR"/sage-build-timing.*/time*; do
    rm -f "$f"
    if [ -n "${FAKE_GRADLE_SPOIL_TIME:-}" ]; then printf '%s\n' "$FAKE_GRADLE_SPOIL_TIME" >"$f"; fi
  done
fi
if [ "${FAKE_GRADLE_READ_STDIN:-0}" = 1 ] && IFS= read -r _; then echo "$call" >>"$state/read-stdin"; fi
if [ "${FAKE_GRADLE_LOSE_TMP_CALL:-0}" = "$call" ]; then rm -rf "$TMPDIR"/sage-build-timing.*; fi
printf 'fake gradle call %s output\n' "$call"
if [ "$call" = 1 ] && [ "${FAKE_GRADLE_HANG_UNTIMED:-0}" = 1 ]; then printf 'unfinished line'; hang; fi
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
  if [ "${FAKE_GRADLE_HANG_TIMED:-0}" = 1 ] && [ "$tcount" = 1 ]; then hang; fi
  if [ "${FAKE_GRADLE_HANG_PROBE_COUNT:-0}" != 0 ] && [ "$probe_count" = "$FAKE_GRADLE_HANG_PROBE_COUNT" ]; then hang; fi
  delay=0
  if [ -n "${FAKE_GRADLE_DELAY_FILE:-}" ]; then
    delay="$(sed -n "${tcount}p" "$FAKE_GRADLE_DELAY_FILE")"
    [ -n "$delay" ] || delay=0
  fi
  if [ "$delay" != 0 ]; then sleep "$delay"; fi
fi
if [ "${FAKE_GRADLE_WAIT_CALL:-0}" = "$call" ]; then await "$FAKE_GRADLE_WAIT_FILE"; fi
if [ "$is_settle" = 1 ] && [ -n "${FAKE_GRADLE_TOUCH_ON_SETTLE:-}" ]; then : >"$FAKE_GRADLE_TOUCH_ON_SETTLE"; fi
if [ -n "${FAKE_GRADLE_BREAK_PATH:-}" ] && [ "${FAKE_GRADLE_BREAK_PROBE_COUNT:-0}" != 0 ] && [ "$probe_count" = "$FAKE_GRADLE_BREAK_PROBE_COUNT" ]; then
  break_path="$FAKE_GRADLE_BREAK_PATH"
  case "$break_path" in /*) ;; *) break_path="$PWD/$break_path";; esac
  rm -f -- "$break_path"
  mkdir -p -- "$break_path/backup.incremental_app"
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
  unset FAKE_GRADLE_FAIL_UNTIMED FAKE_GRADLE_FAIL_TIMED_PASS
  unset FAKE_GRADLE_DELAY_FILE FAKE_GRADLE_NO_VERSIONS FAKE_GRADLE_VERSION FAKE_GRADLE_JDK
  unset FAKE_GRADLE_HANG_TIMED FAKE_GRADLE_PID_FILE FAKE_GRADLE_WAIT_CALL FAKE_GRADLE_WAIT_FILE
  unset FAKE_GRADLE_FAIL_PROBE_COUNT FAKE_GRADLE_HANG_PROBE_COUNT FAKE_GRADLE_TOUCH_ON_SETTLE
  unset FAKE_GRADLE_IGNORE_TERM FAKE_GRADLE_BREAK_PATH FAKE_GRADLE_BREAK_PROBE_COUNT
  unset FAKE_GRADLE_READ_STDIN FAKE_DATE_HOLD FAKE_GRADLE_HANG_UNTIMED FAKE_GRADLE_SPOIL_TIME_CALL FAKE_GRADLE_SPOIL_TIME
  unset FAKE_SAMPLES FAKE_NEXT_TEMP FAKE_GRADLE_SAMPLED_CALLS BASH_ENV SIGNAL_BEFORE SIGNAL_NTH
  unset SIGNAL_NAME FAKE_GRADLE_LOSE_TMP_CALL IGNORED_SIGNALS SAGE_BUILD_TIMING_TEST_STOP_TICKS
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
# A process gets 2 seconds to end on SIGTERM before SIGKILL. For a case whose process ignores SIGTERM, and only for
# such a case, a tenth of that: any other process may need the time on a loaded machine.
shorten_stop_grace() { export SAGE_BUILD_TIMING_TEST_STOP_TICKS=4; }

run_bt() { # run_bt <dir> <command...>
  local dir="$1"
  shift
  (cd "$dir" && "$@") >"$TMP/out" 2>"$TMP/err" </dev/null
  RC=$?
  OUT="$(cat "$TMP/out")"
  ERR="$(cat "$TMP/err")"
}

# A run in the background, for signals. Every wait allows 60 s, so a busy machine doesn't fail it.
await_file() { # file failure-message
  local i=0
  while [ ! -e "$1" ] && [ "$i" -lt 1200 ]; do sleep 0.05; i=$((i + 1)); done
  if [ -e "$1" ]; then ok; else bad "$2"; fi
}
ignore_signals() { if [ -n "${IGNORED_SIGNALS:-}" ]; then trap '' $IGNORED_SIGNALS; fi; }
start_bt() { # script args...: sets spid. In its own process group, so that SIGINT is not ignored.
  export FAKE_GRADLE_PID_FILE="$TMP/gradle.pid"
  rm -f "$FAKE_GRADLE_PID_FILE" "${FAKE_DATE_HOLD:-$TMP/date-hold}.reached"
  set -m
  (ignore_signals; cd "$APP" && exec /bin/bash sage/scripts/build-timing.sh "$@") >"$TMP/out" 2>"$TMP/err" </dev/null &
  spid=$!
  set +m
}
await_gradle() { # label: waits for a hanging Gradle pass, sets gpid
  await_file "$FAKE_GRADLE_PID_FILE" "$1: the hanging pass did not start"
  gpid="$(cat "$FAKE_GRADLE_PID_FILE" 2>/dev/null || true)"
}
await_exit() { # label: sets RC, OUT and ERR
  local i=0
  while kill -0 "$spid" 2>/dev/null && [ "$i" -lt 1200 ]; do sleep 0.05; i=$((i + 1)); done
  if kill -0 "$spid" 2>/dev/null; then
    bad "$1: script did not exit"
    kill -KILL "$spid" 2>/dev/null || true
  fi
  { wait "$spid"; RC=$?; } 2>/dev/null
  OUT="$(cat "$TMP/out")"
  ERR="$(cat "$TMP/err")"
}
assert_gradle_stopped() { # label
  if [ -z "$gpid" ]; then
    bad "$1: no Gradle pid to check"
  elif kill -0 "$gpid" 2>/dev/null; then
    bad "$1: Gradle process still running"
    kill -KILL "$gpid" 2>/dev/null || true
  else
    ok
  fi
}
assert_interrupted() { # label exit-code
  assert_rc "$1" "$2"
  assert_result_last "$1"
  assert_contains "$1: status" "$LAST_JSON" '"status":"failed"'
  assert_contains "$1: reason" "$LAST_JSON" '"reason":"interrupted"'
  assert_not_contains "$1: no timings" "$LAST_JSON" '"timings"'
  if [ -e "$FAKE_GRADLE_PID_FILE" ]; then assert_gradle_stopped "$1"; fi
  assert_temp_clean "$1"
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

# This and assert_file_same clean up after a failure, so that it doesn't spoil the next cases.
assert_temp_clean() {
  local n
  n="$(find "$TMPDIR" -mindepth 1 -maxdepth 1 2>/dev/null | wc -l | tr -d ' ')"
  assert_eq "$1: no temporary files left" "0" "$n"
  if [ "$n" != 0 ]; then rm -rf "$TMPDIR"/sage-build-timing.*; fi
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
  cp -p "$2" "$3"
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
assert_at_least() { # label min got
  if awk -v min="$2" -v got="$3" 'BEGIN { exit !(got ~ /^[0-9.]+$/ && got + 0 >= min + 0) }'; then ok; else bad "$1: expected at least $2, got '$3'"; fi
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
for i in 1 2 9; do
  assert_contains "defaults: Gradle call $i has LC_ALL unset, as the caller had" "$(call_block "$i")" "LC_ALL=(unset)"
done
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
assert_at_least "custom: a 0.20 s pass" 0.20 "$(timing_passes "$LAST_JSON" full | cut -d, -f1)"
assert_at_least "custom: a 0.10 s pass" 0.10 "$(timing_passes "$LAST_JSON" full | cut -d, -f2)"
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

# An app whose sage/ is not initialised: git would find the app's own commit from inside it.
g clone -q "$APP" "$TMP/app-nosub" 2>/dev/null
reset_env
run_bt "$TMP/app-nosub" /bin/bash "$APP/sage/scripts/build-timing.sh" --discard 0 --record 1 :app:nosub
assert_rc "uninitialised sage" 0
assert_result_last "uninitialised sage"
assert_contains "uninitialised sage: app commit" "$LAST_JSON" "\"app_commit\":\"$APP_HEAD\""
assert_not_contains "uninitialised sage: no sage_commit" "$LAST_JSON" '"sage_commit"'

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

# Gradle never gets the caller's stdin: a background job that reads a terminal is stopped.
reset_env
export FAKE_GRADLE_READ_STDIN=1
printf '%s\n' 1 2 3 4 5 >"$TMP/stdin"
(cd "$APP" && /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:stdin) \
  >/dev/null 2>&1 <"$TMP/stdin"
assert_eq "stdin: every build ran" "5" "$(call_count)"
assert_eq "stdin: no build read it" "" "$(cat "$FAKE_GRADLE_STATE/read-stdin" 2>/dev/null)"

# A pass whose time is missing or not a number fails; it never counts as 0.
for time in "" "0m1.2s"; do
  reset_env
  export FAKE_GRADLE_SPOIL_TIME_CALL=4
  export FAKE_GRADLE_SPOIL_TIME="$time"
  run_bt "$APP" /bin/bash sage/scripts/build-timing.sh :app:notime
  assert_rc "time '$time'" 1
  assert_result_last "time '$time'"
  assert_contains "time '$time': reason" "$LAST_JSON" '"reason":"full pass 3 gave no time"'
done

# ============================================================================
# 7. SIGTERM during a timed pass: stops Gradle now, cleans up, reports interrupted
# ============================================================================
reset_env
export FAKE_GRADLE_HANG_TIMED=1
start_bt :app:sigterm
await_gradle "SIGTERM"
kill -TERM "$spid" 2>/dev/null || true
await_exit "SIGTERM"
assert_interrupted "SIGTERM" 143
assert_eq "SIGTERM: one untimed and one started timed call" "2" "$(call_count)"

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
  COMMA_LOCALE="de_DE.UTF-8"   # not installed here; the check that Gradle gets it still runs
fi
printf '%s\n' 0.05 0.02 >"$TMP/locale-delays"
reset_env
export FAKE_GRADLE_DELAY_FILE="$TMP/locale-delays"
export LC_ALL="$COMMA_LOCALE" LC_NUMERIC="$COMMA_LOCALE"
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --discard 0 --record 2 :app:locale
assert_rc "comma locale: run" 0
assert_result_last "comma locale"
for i in 1 2 4; do
  assert_contains "comma locale: Gradle call $i keeps the caller's LC_ALL" "$(call_block "$i")" "LC_ALL=$COMMA_LOCALE"
done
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
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file "" :app:x
assert_rc "app-file empty value" 2
assert_not_contains "app-file missing value: no result" "$OUT" "BUILD_TIMING"
assert_eq "app-file missing value: no gradle call" "0" "$(call_count)"

reset_env
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --sage-file
assert_rc "sage-file missing value" 2
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --sage-file "" :app:x
assert_rc "sage-file empty value" 2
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
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
# USR1 and USR2 have other numbers on macOS than on Linux.
for spec in INT:130 TERM:143 HUP:129 QUIT:131 PIPE:141 ALRM:142 USR1:$((128 + $(kill -l USR1))) USR2:$((128 + $(kill -l USR2))); do
  sig="${spec%%:*}"
  reset_env
  export FAKE_GRADLE_HANG_PROBE_COUNT=1
  start_bt --app-file src/Edit.kt --discard 0 --record 1 :app:sig
  await_gradle "incremental SIG$sig"
  kill -"$sig" "$spid" 2>/dev/null || true
  await_exit "incremental SIG$sig"
  assert_interrupted "incremental SIG$sig" "${spec##*:}"
  assert_file_same "incremental SIG$sig: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
done

# Signals that were ignored when the script started stay ignored, and the run still ends normally. Its
# own jobs ignore SIGTERM then too, so the sampler has to be killed.
reset_env
export IGNORED_SIGNALS="$STOP_SIGNALS"
shorten_stop_grace
export FAKE_GRADLE_WAIT_CALL=5 FAKE_GRADLE_WAIT_FILE="$TMP/signals-sent"
rm -f "$FAKE_GRADLE_WAIT_FILE"
start_bt --app-file src/Edit.kt --discard 0 --record 1 :app:ignored
i=0
while [ "$(call_count)" != 5 ] && [ "$i" -lt 1200 ]; do sleep 0.05; i=$((i + 1)); done
for sig in $STOP_SIGNALS; do kill -"$sig" "$spid" 2>/dev/null || true; done
: >"$FAKE_GRADLE_WAIT_FILE"
await_exit "ignored signals"
assert_rc "ignored signals" 0
assert_result_last "ignored signals"
assert_contains "ignored signals: status" "$LAST_JSON" '"status":"ok"'
assert_temp_clean "ignored signals"
assert_file_same "ignored signals: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"

# ============================================================================
# 16. A signal between the backup and the edit still restores the file
# ============================================================================
reset_env
export FAKE_DATE_HOLD="$TMP/date-hold"
export FAKE_GRADLE_TOUCH_ON_SETTLE="$FAKE_DATE_HOLD"
start_bt --app-file src/Edit.kt --discard 0 --record 1 :app:between
await_file "$FAKE_DATE_HOLD.reached" "between backup and edit: did not reach the edit"
kill -TERM "$spid" 2>/dev/null || true
rm -f "$FAKE_DATE_HOLD"
await_exit "between backup and edit"
assert_interrupted "between backup and edit" 143
assert_file_same "between backup and edit: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
assert_eq "between backup and edit: no pass build started" "4" "$(call_count)"

# ============================================================================
# 17. Gradle ignores TERM: the wait is bounded, it is killed, and a second TERM changes nothing
# ============================================================================
for terms in 1 2; do
  reset_env
  export FAKE_GRADLE_HANG_PROBE_COUNT=1
  export FAKE_GRADLE_IGNORE_TERM=1
  shorten_stop_grace
  start_bt --app-file src/Edit.kt --discard 0 --record 1 :app:ignterm
  await_gradle "Gradle ignores $terms TERM"
  kill -TERM "$spid" 2>/dev/null || true
  if [ "$terms" -eq 2 ]; then sleep 0.1; kill -TERM "$spid" 2>/dev/null || true; fi
  await_exit "Gradle ignores $terms TERM"
  assert_interrupted "Gradle ignores $terms TERM" 143
  assert_file_same "Gradle ignores $terms TERM: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
done


# ============================================================================
# 18. Signals at the moments between two commands
# ============================================================================
# BASH_ENV makes the script send itself a signal just before the SIGNAL_NTH command that matches
# SIGNAL_BEFORE, or that runs in the function of that name: in an EXIT trap, some bash versions keep
# giving "exit" as the command.
cat >"$TMP/signal-env.sh" <<'ENV'
signal_before() {
  case "$0" in *build-timing.sh) ;; *) return ;; esac
  case "$1" in
    $SIGNAL_BEFORE) ;;
    *) [ "$2" = "$SIGNAL_BEFORE" ] || return ;;
  esac
  SIGNAL_NTH=$((SIGNAL_NTH - 1))
  [ "$SIGNAL_NTH" -eq 0 ] || return
  : >"$FAKE_GRADLE_STATE/signalled"
  # A new job that gets SIGTERM before it has reset the script's traps runs them itself. That moment is too short to
  # hit on purpose, so this makes such a copy of the script.
  if [ "$SIGNAL_NAME" = copy ]; then (trap finish EXIT; end_run 143); else kill -"$SIGNAL_NAME" "$$"; fi
}
set -T
trap 'signal_before "$BASH_COMMAND" "${FUNCNAME[0]:-}"' DEBUG
ENV
signal_run() { # label pattern nth signal: sends it just before the nth command matching the pattern
  export SIGNAL_BEFORE="$2" SIGNAL_NTH="$3" SIGNAL_NAME="$4" BASH_ENV="$TMP/signal-env.sh"
  start_bt --app-file src/Edit.kt --discard 0 --record 1 ":app:awkward$$"
  await_exit "$1"
  if [ -e "$FAKE_GRADLE_STATE/signalled" ]; then ok; else bad "$1: the signal was never sent"; fi
  assert_file_same "$1: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
}
run_signalled() { # label pattern [nth]: the same with SIGTERM, which ends the run
  signal_run "$1" "$2" "${3:-1}" TERM
  assert_interrupted "$1" 143
}

reset_env
run_signalled "SIGTERM while reading the start time" '*date -u*'
assert_eq "SIGTERM while reading the start time: no gradle call" "0" "$(call_count)"

reset_env
run_signalled "SIGTERM while reading the facts" '*uname -r*'
assert_eq "SIGTERM while reading the facts: no gradle call" "0" "$(call_count)"

reset_env
run_signalled "SIGTERM while writing the init script" "printf*def out*"
reset_env
run_signalled "SIGTERM while writing the init script's last line" "printf*java.version*"
reset_env
run_signalled "SIGTERM while writing the edit" 'printf*public fun*'

# Between starting a job and noting its pid. Any job left behind has the script's own command line.
script_running() { ps -axo command= 2>/dev/null | grep -F "$1" | grep -v grep >/dev/null; }
for nth in 1 2 3; do # the untimed build, then a full pass and its sampler
  reset_env
  run_signalled "SIGTERM as job $nth starts" '*PID=$!' "$nth"
  if script_running ":app:awkward$$"; then
    bad "SIGTERM as job $nth starts: it still runs"
    pkill -KILL -f ":app:awkward$$" 2>/dev/null || true
  else
    ok
  fi
done

# A job that gets the signal while it is still a copy of the script leaves the result, the temporary files and the edit
# to the script, so the run goes on as if nothing happened.
for nth in 1 2 6; do # the untimed build, the full pass and the pass with the edited file
  label="SIGTERM in job $nth before it has reset the traps"
  reset_env
  signal_run "$label" '*PID=$!' "$nth" copy
  assert_rc "$label" 0
  assert_result_last "$label"
  assert_contains "$label: status" "$LAST_JSON" '"status":"ok"'
  assert_temp_clean "$label"
done

# A second signal while the run is already ending changes nothing: before the exit, and at the start of
# finish, the EXIT trap.
for at in 'exit "$1"/1' finish/1; do
  reset_env
  export FAKE_GRADLE_FAIL_PROBE_COUNT=1
  signal_run "SIGALRM before ${at%/*}" "${at%/*}" "${at#*/}" ALRM
  assert_rc "SIGALRM before ${at%/*}" 1
  assert_result_last "SIGALRM before ${at%/*}"
  assert_contains "SIGALRM before ${at%/*}: reason" "$LAST_JSON" '"reason":"incremental_app pass 1 failed"'
  assert_temp_clean "SIGALRM before ${at%/*}"
done
reset_env
signal_run "SIGALRM after success" 'end_run 0' 1 ALRM
assert_rc "SIGALRM after success" 0
assert_result_last "SIGALRM after success"
assert_contains "SIGALRM after success: status" "$LAST_JSON" '"status":"ok"'
assert_temp_clean "SIGALRM after success"

# The untimed build streams, so a signal can leave its last line unfinished.
reset_env
export FAKE_GRADLE_HANG_UNTIMED=1
start_bt :app:unfinished
await_gradle "SIGTERM in the untimed build"
kill -TERM "$spid" 2>/dev/null || true
await_exit "SIGTERM in the untimed build"
assert_interrupted "SIGTERM in the untimed build" 143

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

# The backup is gone, as when a cleaner empties /tmp: the edited file is left as it is.
assert_backup_gone() { # label exit-code reason
  assert_rc "$1" "$2"
  assert_result_last "$1"
  assert_contains "$1: status" "$LAST_JSON" '"status":"failed"'
  assert_contains "$1: reason" "$LAST_JSON" "\"reason\":\"$3\""
  head -c "$(wc -c <"$TMP/edit.before" | tr -d ' ')" "$APP/src/Edit.kt" >"$TMP/edit.prefix"
  if cmp -s "$TMP/edit.before" "$TMP/edit.prefix"; then ok; else bad "$1: the original content is lost"; fi
  assert_contains "$1: says the backup is gone" "$ERR" "is gone"
  assert_contains "$1: says what the file holds" "$ERR" "still holds the added functions"
  assert_not_contains "$1: does not claim a backup" "$ERR" "backup kept at"
  assert_temp_clean "$1"
  cp -p "$TMP/edit.before" "$APP/src/Edit.kt"
}
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
reset_env
export FAKE_GRADLE_HANG_PROBE_COUNT=1
start_bt --app-file src/Edit.kt --discard 0 --record 1 :app:gonesig
await_gradle "backup gone, SIGTERM"
rm -rf "$TMPDIR"/sage-build-timing.*
kill -TERM "$spid" 2>/dev/null || true
await_exit "backup gone, SIGTERM"
assert_backup_gone "backup gone, SIGTERM" 143 interrupted
assert_gradle_stopped "backup gone, SIGTERM"

reset_env
export FAKE_GRADLE_LOSE_TMP_CALL=5
run_bt "$APP" /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:gone
assert_backup_gone "backup gone" 1 "incremental_app pass 1 gave no time"

# ============================================================================
# 20. A closed stdout, and a pipe that breaks during an incremental timing, still restore
# ============================================================================
cp -p "$APP/src/Edit.kt" "$TMP/edit.before"
reset_env
( cd "$APP" && /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 1 :app:closed >&- 2>"$TMP/closed.err" )
RC=$?
assert_rc "stdout closed: the result line is lost" 1
assert_eq "stdout closed: every build ran" "5" "$(call_count)"
assert_file_same "stdout closed: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
assert_temp_clean "stdout closed"
g -C "$APP" checkout -- src/Edit.kt

# The reader leaves after the configuration line, and the first incremental pass waits until it has
# gone, so the first write to the broken pipe is that pass's progress line, with the file edited.
broken_pipe() { # label exit-code ignored-signals
  reset_env
  export IGNORED_SIGNALS="$3"
  case " $3 " in *" TERM "*) shorten_stop_grace ;; esac
  export FAKE_GRADLE_WAIT_CALL=7 FAKE_GRADLE_WAIT_FILE="$TMP/pipe-closed"
  rm -f "$FAKE_GRADLE_WAIT_FILE"
  ( cd "$APP" && {
    ( ignore_signals
      exec /bin/bash sage/scripts/build-timing.sh --app-file src/Edit.kt --discard 0 --record 2 ":app:pipe$$" 2>"$TMP/pipe.err" )
    echo $? >"$TMP/pipe.rc"
  } | { head -n 5 >/dev/null; exec 0<&-; : >"$FAKE_GRADLE_WAIT_FILE"; } )
  assert_eq "$1: ends at the first incremental pass" "7" "$(call_count)"
  assert_eq "$1: exit code" "$2" "$(cat "$TMP/pipe.rc")"
  if [ "$2" = 1 ]; then assert_contains "$1: says why" "$(cat "$TMP/pipe.err")" "cannot write to stdout"; fi
  assert_file_same "$1: restores app file" "$TMP/edit.before" "$APP/src/Edit.kt"
  assert_temp_clean "$1"
  if script_running ":app:pipe$$"; then
    bad "$1: a process still runs"
    pkill -KILL -f ":app:pipe$$" 2>/dev/null || true
  else
    ok
  fi
}
broken_pipe "broken pipe" 141 ""
broken_pipe "broken pipe, SIGPIPE ignored" 1 PIPE
broken_pipe "broken pipe, all signals ignored" 1 "$STOP_SIGNALS"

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
# The sampler's interval holds this run's pid, so no other process on the machine can match.
SAMPLER_MARK="37.5$$"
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
  export BUILD_TIMING_SAMPLE_INTERVAL="$SAMPLER_MARK" FAKE_SAMPLES=1 FAKE_GRADLE_SAMPLED_CALLS=2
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
unset FAKE_GRADLE_SAMPLED_CALLS # there is no sampler to wait for
export FAKE_UNAME_S=Darwin
export FAKE_SYSCTL_LOADAVG="{ 0.75 0.50 0.25 1/100 999 }"
run_readings_once :app:macread
assert_rc "macOS readings: run" 0
assert_result_last "macOS readings"
assert_contains "macOS readings: load from sysctl" "$LAST_JSON" '"cpu_load_before":0.75'
assert_not_contains "macOS readings: no temperature" "$LAST_JSON" '"cpu_temperature_c"'
assert_not_contains "macOS readings: no clock" "$LAST_JSON" '"cpu_clock_mhz"'
assert_temp_clean "macOS readings"

# Sampling happens only in recorded full passes: mean over samples and CPUs. Each line is what one
# Gradle call sets the sensors to; calls 3 and 4 are the recorded full passes.
reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=0"
set_cpu_freq 0 0 1 0
export FAKE_GRADLE_TEMP_FILE="$R_SYS/class/hwmon/hwmon0/temp1_input"
export FAKE_GRADLE_CPU0_FILE="$R_SYS/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq"
export FAKE_GRADLE_CPU1_FILE="$R_SYS/devices/system/cpu/cpu1/cpufreq/scaling_cur_freq"
export FAKE_GRADLE_READINGS_TABLE="$TMP/readings-table"
export FAKE_GRADLE_SAMPLED_CALLS="3 4"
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
assert_contains "phase sampling: mean over recorded full samples and CPUs" "$LAST_JSON" '"cpu_temperature_c":65.0'
assert_contains "phase sampling: clock mean over samples and CPUs" "$LAST_JSON" '"cpu_clock_mhz":4250.0'
assert_eq "phase sampling: one sampler per recorded full pass" "2" "$(wc -l <"$FAKE_GRADLE_STATE/samplers" | tr -d ' ')"
assert_temp_clean "phase sampling"
g -C "$APP" checkout -- src/Edit.kt

# A long pass is sampled again after every interval.
reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=50000"
export FAKE_SAMPLES=3 FAKE_NEXT_TEMP=80000
export FAKE_GRADLE_TEMP_FILE="$R_SYS/class/hwmon/hwmon0/temp1_input"
run_readings_once :app:periodic
assert_rc "periodic sampling: run" 0
assert_result_last "periodic sampling"
assert_contains "periodic sampling: mean of 50, 80 and 80" "$LAST_JSON" '"cpu_temperature_c":70.0'

# A pass that ends before the first sample gives none: here that sample never comes.
reset_env
reset_readings_dirs
unset FAKE_GRADLE_SAMPLED_CALLS
set_hwmon hwmon0 k10temp "Tdie=60000"
set_cpu_freq 0 2000000
run_readings_once :app:short
assert_rc "short pass: run" 0
assert_result_last "short pass"
assert_contains "short pass: only load" "$LAST_JSON" '"readings":{"cpu_load_before":0.42}'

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
sampler_running() { # its sleep is the last thing on the command line
  ps -axo command= 2>/dev/null | grep -E "sleep ${SAMPLER_MARK}\$" >/dev/null
}

reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=60000"
run_readings_once :app:samplersuccess
assert_rc "sampler after success: run" 0
if sampler_running; then bad "sampler after success: still running"; else ok; fi
assert_temp_clean "sampler after success"
rm -f "$R_SYS/class/hwmon/hwmon0/temp1_input" 2>/dev/null || true

reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=60000"
export FAKE_GRADLE_FAIL_TIMED_PASS=2
run_readings_once :app:samplerfail
assert_rc "sampler after failure: exit" 1
if sampler_running; then bad "sampler after failure: still running"; else ok; fi
assert_temp_clean "sampler after failure"

reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=60000"
export FAKE_GRADLE_HANG_TIMED=1
start_bt --discard 0 --record 1 :app:samplersig
await_gradle "sampler after SIGTERM"
if sampler_running; then ok; else bad "sampler after SIGTERM: was not running during the pass"; fi
kill -TERM "$spid" 2>/dev/null || true
await_exit "sampler after SIGTERM"
assert_interrupted "sampler after SIGTERM" 143
assert_contains "sampler after SIGTERM: keeps readings" "$LAST_JSON" '"cpu_temperature_c":60.0'
if sampler_running; then bad "sampler after SIGTERM: still running"; else ok; fi


# SIGKILL can't be caught. The caller's stdout still closes at once, though Gradle hangs on, and the
# sampler ends by itself.
reset_env
reset_readings_dirs
set_hwmon hwmon0 k10temp "Tdie=60000"
export BUILD_TIMING_SAMPLE_INTERVAL="0.2$$"
export FAKE_GRADLE_HANG_TIMED=1
export FAKE_GRADLE_PID_FILE="$TMP/gradle.pid"
rm -f "$FAKE_GRADLE_PID_FILE" "$TMP/eof" "$TMP/script.pid"
( cd "$APP" && /bin/sh -c 'echo $$ >"$0"; exec /bin/bash sage/scripts/build-timing.sh --discard 0 --record 1 "$1"' "$TMP/script.pid" ":app:orphan$$" 2>/dev/null </dev/null |
  { cat >/dev/null; : >"$TMP/eof"; } ) &
await_gradle "SIGKILL"
kill -KILL "$(cat "$TMP/script.pid")"
await_file "$TMP/eof" "SIGKILL: something still holds the caller's stdout"
if [ -n "$gpid" ] && kill -0 "$gpid" 2>/dev/null; then ok; else bad "SIGKILL: Gradle ended before stdout was checked"; fi
kill -KILL "$gpid" 2>/dev/null || true
i=0
while script_running ":app:orphan$$" && [ "$i" -lt 200 ]; do sleep 0.05; i=$((i + 1)); done
if script_running ":app:orphan$$"; then
  bad "SIGKILL: the sampler still runs"
  pkill -KILL -f ":app:orphan$$" 2>/dev/null || true
else
  ok
fi
wait 2>/dev/null

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
