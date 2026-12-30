#!/usr/bin/env bash
#
# build-timing.sh - time an app's Gradle build and print one machine-readable result line.
#
# Runs one untimed online build to fetch dependencies, then timed passes for full, configuration
# and any incremental timing given a source file. The first discard passes warm the build; the
# median of the rest is reported. Incremental timings edit a source file and always restore it.
# Prints one progress line per pass, then a final line:
#
#   BUILD_TIMING {json}
#
# Usage:
#   scripts/dev/build-timing.sh [options] <gradle task>...
#     (or sage/scripts/build-timing.sh). Run from anywhere inside the app's checkout: the app is
#     found the same way as the other scripts (scripts/lib/app.sh), and --repo acts on that
#     checkout instead. On SAGE's own checkout it acts on SAGE and leaves sage_commit out.
#
# Options:
#   --repo <dir>         Act on the checkout in <dir>.
#   --discard <N>        Discarded warm-up passes per timing.       (default: 2)
#   --record <N>         Recorded passes per timing.                 (default: 5)
#   --app-file <path>    App source file for the incremental_app timing, relative to the
#                        app's root. The file is restored after the timing.
#   --sage-file <path>   SAGE source file for the incremental_sage timing, relative to the
#                        app's root. The file is restored after the timing.
#   -h | --help          Show this help.
#
# Environment (for tests): BUILD_TIMING_SYS_ROOT and BUILD_TIMING_PROC_ROOT replace /sys and /proc;
# BUILD_TIMING_SAMPLE_INTERVAL is the seconds between two CPU samples (default 5).
#
# Exit status: 0 success; 1 the run failed or its result line could not be written; 2 usage error;
# 128 + the signal's number when interrupted.
#
set -uo pipefail
set -m   # each background job is its own process group, so stop_group ends all of it
# Numbers here need the C locale. Gradle runs in the caller's own.
if [ -n "${LC_ALL+set}" ]; then
  GRADLE=(env "LC_ALL=$LC_ALL" ./gradlew)
else
  GRADLE=(env -u LC_ALL ./gradlew)
fi
export LC_ALL=C
SYS_ROOT="${BUILD_TIMING_SYS_ROOT:-/sys}"
PROC_ROOT="${BUILD_TIMING_PROC_ROOT:-/proc}"
SAMPLE_INTERVAL="${BUILD_TIMING_SAMPLE_INTERVAL:-5}"

usage_error() {
  echo "error: $*" >&2
  exit 2
}

usage() {
  awk 'NR==1{next} /^#/{sub(/^# ?/,""); print; next} {exit}' "$0"
}

# --- arguments ---------------------------------------------------------------------------------
REPO_ARG=""
DISCARD=2
RECORD=5
APP_FILE_ARG=""
SAGE_FILE_ARG=""
TASKS=()
NTASKS=0

is_number() {
  case "$1" in
    ''|*[!0-9]*) return 1 ;;
  esac
  return 0
}

while [ $# -gt 0 ]; do
  case "$1" in
    --repo)
      [ $# -ge 2 ] || usage_error "missing value for --repo"
      REPO_ARG="$2"
      shift 2 ;;
    --discard)
      [ $# -ge 2 ] || usage_error "missing value for --discard"
      is_number "$2" || usage_error "--discard expects a non-negative number, got '$2'"
      DISCARD=$((10#$2))
      shift 2 ;;
    --record)
      [ $# -ge 2 ] || usage_error "missing value for --record"
      is_number "$2" || usage_error "--record expects a positive number, got '$2'"
      RECORD=$((10#$2))
      [ "$RECORD" -ge 1 ] || usage_error "--record must be at least 1"
      shift 2 ;;
    --app-file)
      [ $# -ge 2 ] || usage_error "missing value for --app-file"
      [ -n "$2" ] || usage_error "--app-file expects a path"
      APP_FILE_ARG="$2"
      shift 2 ;;
    --sage-file)
      [ $# -ge 2 ] || usage_error "missing value for --sage-file"
      [ -n "$2" ] || usage_error "--sage-file expects a path"
      SAGE_FILE_ARG="$2"
      shift 2 ;;
    -h|--help)
      usage
      exit 0 ;;
    --)
      shift
      while [ $# -gt 0 ]; do
        TASKS[$NTASKS]="$1"
        NTASKS=$((NTASKS + 1))
        shift
      done ;;
    -*)
      usage_error "unknown option '$1' (try --help)" ;;
    *)
      TASKS[$NTASKS]="$1"
      NTASKS=$((NTASKS + 1))
      shift ;;
  esac
done

[ "$NTASKS" -ge 1 ] || usage_error "at least one Gradle task is required (try --help)"

# --- app root ----------------------------------------------------------------------------------
src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
# shellcheck source=lib/app.sh
. "$HERE/lib/app.sh"

if [ -n "$REPO_ARG" ]; then
  [ -d "$REPO_ARG" ] || usage_error "$REPO_ARG is not a directory"
  REPO_ROOT="$(cd "$REPO_ARG" && pwd -P)"
else
  REPO_ROOT="$(sage_app_root "$HERE")" || usage_error "not inside a git checkout of an app"
fi
cd "$REPO_ROOT" || usage_error "cannot enter $REPO_ROOT"
REPO_ROOT="$(pwd -P)"

SAGE_ROOT="$(cd "$HERE/.." && pwd -P)"

# --- incremental source files ------------------------------------------------------------------
RESOLVED_FILE=""
resolve_inside_app() { # option raw; sets RESOLVED_FILE or exits 2
  local opt="$1" raw="$2" cand p dir link base i
  case "$raw" in
    /*) cand="$raw" ;;
    *) cand="$REPO_ROOT/$raw" ;;
  esac
  [ -e "$cand" ] || usage_error "$opt $raw: no such file"
  [ -f "$cand" ] || usage_error "$opt $raw: not a regular file"
  [ -w "$cand" ] || usage_error "$opt $raw: not writable"
  p="$cand"
  i=0
  while [ -L "$p" ] && [ "$i" -lt 40 ]; do
    dir="$(cd -P "$(dirname "$p")" 2>/dev/null && pwd)" || usage_error "$opt $raw: no such file"
    link="$(readlink "$p" 2>/dev/null)" || usage_error "$opt $raw: no such file"
    case "$link" in
      /*) p="$link" ;;
      *) p="$dir/$link" ;;
    esac
    i=$((i + 1))
  done
  [ -f "$p" ] || usage_error "$opt $raw: not a regular file"
  dir="$(cd -P "$(dirname "$p")" 2>/dev/null && pwd)" || usage_error "$opt $raw: no such file"
  base="$(basename "$p")"
  p="$dir/$base"
  case "$p" in
    "$REPO_ROOT"/*) ;;
    *) usage_error "$opt $raw: outside the app" ;;
  esac
  RESOLVED_FILE="$p"
}

APP_FILE=""
SAGE_FILE=""
if [ -n "$APP_FILE_ARG" ]; then
  resolve_inside_app --app-file "$APP_FILE_ARG"
  APP_FILE="$RESOLVED_FILE"
fi
if [ -n "$SAGE_FILE_ARG" ]; then
  resolve_inside_app --sage-file "$SAGE_FILE_ARG"
  SAGE_FILE="$RESOLVED_FILE"
fi

# --- state -------------------------------------------------------------------------------------
STATUS=failed
REASON=interrupted   # what a run that ends without saying why was
TMP_DIR=""
KEEP_TMP_DIR=0
RUN_SECS=""
TIMINGS_JSON=""
ACTIVE_FILE=""
ACTIVE_BACKUP=""
EDIT_FILE=""
EDIT_SEQ=0

STARTED_AT=""
START_EPOCH=""

APP_COMMIT=""
SAGE_COMMIT=""
V_GRADLE=""
V_KOTLIN=""
V_AGP=""
V_JDK=""
V_OS=""
V_KERNEL=""

CPU_LOAD_BEFORE=""
CPU_TEMP_C=""
CPU_CLOCK_MHZ=""

# --- editing and restoring a source file -------------------------------------------------------
restore_active() {
  [ -n "$ACTIVE_FILE" ] || return 0
  local rc=0
  if [ ! -f "$ACTIVE_BACKUP" ] || [ ! -r "$ACTIVE_BACKUP" ]; then
    echo "error: the backup of $ACTIVE_FILE is gone; the file still holds the added functions" >&2
    rc=1
  # The backup is opened first, so the file is not emptied if the backup goes at this moment.
  elif ! cp -p "$ACTIVE_BACKUP" "$ACTIVE_FILE" 2>/dev/null &&
    ! { cat <"$ACTIVE_BACKUP" >"$ACTIVE_FILE"; } 2>/dev/null; then
    KEEP_TMP_DIR=1
    echo "error: could not restore $ACTIVE_FILE; backup kept at $ACTIVE_BACKUP" >&2
    rc=1
  fi
  ACTIVE_FILE=""
  return "$rc"
}

begin_edit() { # label file
  local file="$2" bak="$TMP_DIR/backup.$1"
  cp -p "$file" "$bak" || fail_run "cannot back up $file"
  ACTIVE_BACKUP="$bak"
  ACTIVE_FILE="$file"
}

append_probe() { # file label
  local file="$1" label="$2" probe="$TMP_DIR/probe.kt"
  EDIT_SEQ=$((EDIT_SEQ + 1))
  # Written to a file of its own first: a signal's trap runs between two builtins, and its output
  # would follow their redirection into the source file.
  printf '\n\n%s\npublic fun __sageBuildProbe_%s_%s(): Int = %s\n' \
    '// __sage_build_probe__ (auto-added by build-timing.sh, restored after the timing)' \
    "$label" "$(date +%s)_$$_$EDIT_SEQ" "$EDIT_SEQ" >"$probe" &&
    cat "$probe" >>"$file" || fail_run "cannot edit $file"
}

# --- JSON helpers ------------------------------------------------------------------------------
json_string() {
  local s out c i n
  s="$1"
  out=""
  i=0
  n=${#s}
  while [ "$i" -lt "$n" ]; do
    c="${s:$i:1}"
    if [ "$c" = '\' ]; then
      out="$out"'\\'
    elif [ "$c" = '"' ]; then
      out="$out"'\"'
    else
      case "$c" in
        [[:cntrl:]]) ;;
        *) out="$out$c" ;;
      esac
    fi
    i=$((i + 1))
  done
  printf '"%s"' "$out"
}

# --- result ------------------------------------------------------------------------------------
emit_result() {
  local now secs json tasks_json="" vpairs="" piece i=0 rpairs=""
  now="$(date +%s 2>/dev/null || echo "${START_EPOCH:-0}")"
  secs=$((now - ${START_EPOCH:-$now}))
  [ "$secs" -lt 0 ] && secs=0

  json="{\"schema\":1,\"status\":\"$STATUS\""
  if [ "$STATUS" = failed ]; then
    json="$json,\"reason\":$(json_string "$REASON")"
  fi
  if [ -n "$STARTED_AT" ]; then
    json="$json,\"started_at\":$(json_string "$STARTED_AT")"
  fi
  json="$json,\"seconds\":${secs}.0"

  while [ "$i" -lt "$NTASKS" ]; do
    piece="$(json_string "${TASKS[$i]}")"
    if [ -z "$tasks_json" ]; then tasks_json="$piece"; else tasks_json="$tasks_json,$piece"; fi
    i=$((i + 1))
  done
  json="$json,\"tasks\":[$tasks_json]"
  json="$json,\"discard\":$DISCARD,\"record\":$RECORD"

  if [ -n "$APP_COMMIT" ]; then json="$json,\"app_commit\":$(json_string "$APP_COMMIT")"; fi
  if [ -n "$SAGE_COMMIT" ]; then json="$json,\"sage_commit\":$(json_string "$SAGE_COMMIT")"; fi

  if [ -n "$V_GRADLE" ]; then vpairs="$vpairs,\"gradle\":$(json_string "$V_GRADLE")"; fi
  if [ -n "$V_KOTLIN" ]; then vpairs="$vpairs,\"kotlin\":$(json_string "$V_KOTLIN")"; fi
  if [ -n "$V_AGP" ]; then vpairs="$vpairs,\"agp\":$(json_string "$V_AGP")"; fi
  if [ -n "$V_JDK" ]; then vpairs="$vpairs,\"jdk\":$(json_string "$V_JDK")"; fi
  if [ -n "$V_OS" ]; then vpairs="$vpairs,\"os\":$(json_string "$V_OS")"; fi
  if [ -n "$V_KERNEL" ]; then vpairs="$vpairs,\"kernel\":$(json_string "$V_KERNEL")"; fi
  if [ -n "$vpairs" ]; then
    json="$json,\"versions\":{${vpairs#,}}"
  fi

  if [ "$STATUS" = ok ] && [ -n "$TIMINGS_JSON" ]; then
    json="$json,\"timings\":{$TIMINGS_JSON}"
  fi
  if [ -n "$CPU_LOAD_BEFORE" ]; then rpairs="$rpairs,\"cpu_load_before\":$CPU_LOAD_BEFORE"; fi
  if [ -n "$CPU_TEMP_C" ]; then rpairs="$rpairs,\"cpu_temperature_c\":$CPU_TEMP_C"; fi
  if [ -n "$CPU_CLOCK_MHZ" ]; then rpairs="$rpairs,\"cpu_clock_mhz\":$CPU_CLOCK_MHZ"; fi
  if [ -n "$rpairs" ]; then
    json="$json,\"readings\":{${rpairs#,}}"
  fi
  json="$json}"
  # The untimed build may have left an unfinished line.
  { printf '\nBUILD_TIMING %s\n' "$json" >&3; } 2>/dev/null
}

read_versions() { # what the untimed build's init script reported
  [ -s "$TMP_DIR/versions.txt" ] || return 0
  local k v
  while IFS='=' read -r k v || [ -n "$k" ]; do
    v="${v%$'\r'}"
    case "$k" in
      gradle) V_GRADLE="$v" ;;
      jdk) V_JDK="$v" ;;
    esac
  done <"$TMP_DIR/versions.txt"
}

# --- ending a run ------------------------------------------------------------------------------
# Every way out ends in finish, the EXIT trap: success, fail_run and a caught signal.
STOP_SIGNALS="HUP INT QUIT PIPE ALRM TERM USR1 USR2"

mean_of_samples() { # file of thousandths
  [ -s "$1" ] || return 0
  awk '{ s += $1 } END { printf "%.1f", s / 1000 / NR }' "$1" 2>/dev/null
}

stop_group() { # pid of a background job: ends its process group, by force after about 2 seconds
  local i=0
  kill -TERM -"$1" 2>/dev/null
  while kill -0 -"$1" 2>/dev/null && [ "$i" -lt "${SAGE_BUILD_TIMING_TEST_STOP_TICKS:-40}" ]; do
    sleep 0.05
    i=$((i + 1))
  done
  kill -KILL -"$1" 2>/dev/null
  wait "$1" 2>/dev/null
}

finish() {
  local rc=$? pid this_shell
  trap '' $STOP_SIGNALS
  # A signal that reaches a new job before it has reset these traps runs them in that copy of the script too. Only the
  # script itself ends the run. bash 3.2 has no BASHPID, so a child tells whose child it is.
  this_shell="$(exec sh -c 'echo "$PPID"' 2>/dev/null)"
  if [ -n "$this_shell" ] && [ "$this_shell" != "$$" ]; then return; fi
  # From the job table, not a variable: a signal can come before a new job's pid is stored.
  for pid in $(jobs -p); do stop_group "$pid"; done
  restore_active
  if [ -n "$TMP_DIR" ]; then
    read_versions
    CPU_TEMP_C="$(mean_of_samples "$TMP_DIR/cpu_temp.samples")"
    CPU_CLOCK_MHZ="$(mean_of_samples "$TMP_DIR/cpu_clock.samples")"
    [ "$KEEP_TMP_DIR" -eq 1 ] || rm -rf -- "$TMP_DIR"
  fi
  emit_result || [ "$rc" -ne 0 ] || exit 1
}

# Signals are ignored before the exit, so none can end the shell before finish has run.
end_run() { # exit-code
  trap '' $STOP_SIGNALS
  exit "$1"
}

fail_run() { # reason
  trap '' $STOP_SIGNALS
  REASON="$1"
  end_run 1
}

# The result line goes to this copy of stdout, wherever stdout points when a trap runs. Jobs get it
# closed, so that they can't hold the caller's stdout open.
# If stdout is closed, fd 3 can't be written, so the lost result line fails the run.
{ exec 3>&1; } 2>/dev/null || exec 3</dev/null >/dev/null
trap finish EXIT
# A signal the caller ignored stays ignored: bash can't trap it.
for sig in $STOP_SIGNALS; do trap "end_run $((128 + $(kill -l "$sig")))" "$sig"; done

STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || true)"
START_EPOCH="$(date +%s 2>/dev/null || true)"

# --- facts -------------------------------------------------------------------------------------
get_commit() {
  local dir="$1" c
  c="$(git -C "$dir" rev-parse HEAD 2>/dev/null)" || return 1
  case "$c" in *[!0-9a-f]*) return 1 ;; esac
  if [ "${#c}" -ne 40 ] && [ "${#c}" -ne 64 ]; then return 1; fi
  printf '%s' "$c"
}

SAGE_IS_SELF=0
[ "$REPO_ROOT" = "$SAGE_ROOT" ] && SAGE_IS_SELF=1
APP_COMMIT="$(get_commit "$REPO_ROOT" 2>/dev/null || true)"
# Without its .git, sage/ is an uninitialised submodule and git would answer for the app.
if [ "$SAGE_IS_SELF" -eq 0 ] && [ -e "$REPO_ROOT/sage/.git" ]; then
  SAGE_COMMIT="$(get_commit "$REPO_ROOT/sage" 2>/dev/null || true)"
fi

catalog_version() { # file key
  [ -f "$1" ] || return 1
  awk -v key="$2" '
    /^[[:space:]]*\[/ {
      line = $0
      sub(/^[[:space:]]*/, "", line)
      sub(/[[:space:]]*$/, "", line)
      inver = (line == "[versions]")
      next
    }
    inver {
      line = $0
      sub(/#.*/, "", line)
      if (line ~ "^[[:space:]]*" key "[[:space:]]*=") {
        sub(/^[^=]*=[[:space:]]*/, "", line)
        sub(/[[:space:]]*$/, "", line)
        if (line ~ /^".*"$/ || line ~ /^\047.*\047$/) {
          line = substr(line, 2, length(line) - 2)
        }
        if (line != "") { print line; exit }
      }
    }
  ' "$1"
}

if [ "$SAGE_IS_SELF" -eq 1 ]; then
  CATALOG="$REPO_ROOT/gradle/libs.versions.toml"
else
  CATALOG="$REPO_ROOT/sage/gradle/libs.versions.toml"
fi
V_KOTLIN="$(catalog_version "$CATALOG" kotlin 2>/dev/null || true)"
V_AGP="$(catalog_version "$CATALOG" androidGradlePlugin 2>/dev/null || true)"

detect_os() {
  local line val name ver
  if [ -r /etc/os-release ]; then
    while IFS= read -r line || [ -n "$line" ]; do
      case "$line" in
        PRETTY_NAME=*)
          val="${line#PRETTY_NAME=}"
          case "$val" in
            \"*\")
              val="${val#\"}"
              val="${val%\"}"
              val="${val//\\\"/\"}"
              ;;
            \'*\')
              val="${val#\'}"
              val="${val%\'}"
              ;;
          esac
          if [ -n "$val" ]; then printf '%s' "$val"; return 0; fi ;;
      esac
    done <"/etc/os-release"
  fi
  if command -v sw_vers >/dev/null 2>&1; then
    name="$(sw_vers -productName 2>/dev/null || true)"
    ver="$(sw_vers -productVersion 2>/dev/null || true)"
    if [ -n "$name" ] && [ -n "$ver" ]; then
      printf '%s %s' "$name" "$ver"
      return 0
    fi
    if [ -n "$name" ]; then printf '%s' "$name"; return 0; fi
  fi
  return 1
}
V_OS="$(detect_os 2>/dev/null || true)"
V_KERNEL="$(uname -r 2>/dev/null || true)"
UNAME_S="$(uname -s 2>/dev/null || true)"

normalize_decimal() { # value -> two decimals, fails unless non-negative decimal
  awk -v s="$1" 'BEGIN {
    if (s !~ /^[0-9]+(\.[0-9]+)?$/ && s !~ /^\.[0-9]+$/) exit 1
    printf "%.2f", s + 0
  }'
}

detect_cpu_load() {
  local raw="" val=""
  case "$UNAME_S" in
    Linux)
      [ -r "$PROC_ROOT/loadavg" ] || return 0
      { IFS= read -r raw <"$PROC_ROOT/loadavg"; } 2>/dev/null || true
      ;;
    Darwin)
      raw="$(sysctl -n vm.loadavg 2>/dev/null || true)"
      raw="${raw#\{}"
      raw="${raw%\}}"
      ;;
    *) return 0 ;;
  esac
  set -f
  set -- $raw
  set +f
  val="${1:-}"
  [ -n "$val" ] || return 0
  val="$(normalize_decimal "$val" 2>/dev/null)" || return 0
  [ -n "$val" ] || return 0
  CPU_LOAD_BEFORE="$val"
}
detect_cpu_load

read_trimmed() { # file -> trimmed first line
  local file="$1" line=""
  [ -r "$file" ] || return 1
  { IFS= read -r line <"$file" || [ -n "$line" ]; } 2>/dev/null || return 1
  line="${line%$'\r'}"
  line="${line#"${line%%[![:space:]]*}"}"
  line="${line%"${line##*[![:space:]]}"}"
  [ -n "$line" ] || return 1
  printf '%s' "$line"
}

valid_temp_milli() {
  case "$1" in
    ''|*[!0-9]*) return 1 ;;
  esac
  [ "${#1}" -le 9 ] || return 1
  [ "$((10#$1))" -gt 0 ] && [ "$((10#$1))" -le 150000 ]
}

valid_freq_khz() {
  case "$1" in
    ''|*[!0-9]*) return 1 ;;
  esac
  [ "${#1}" -le 12 ] || return 1
  [ "$((10#$1))" -gt 0 ]
}

hwmon_has_labels() {
  local lf
  for lf in "$1"/temp*_label; do
    [ -f "$lf" ] && return 0
  done
  return 1
}

read_hwmon_input() { # hwmon-dir label ("" for first input)
  local d="$1" want="$2" lf f lbl val
  if [ -n "$want" ]; then
    for lf in "$d"/temp*_label; do
      [ -f "$lf" ] || continue
      lbl="$(read_trimmed "$lf" 2>/dev/null)" || continue
      [ "$lbl" = "$want" ] || continue
      f="${lf%_label}_input"
      val="$(read_trimmed "$f" 2>/dev/null)" || continue
      if valid_temp_milli "$val"; then printf '%s' "$val"; return 0; fi
    done
    return 1
  fi
  for f in "$d"/temp*_input; do
    [ -f "$f" ] || continue
    val="$(read_trimmed "$f" 2>/dev/null)" || continue
    if valid_temp_milli "$val"; then printf '%s' "$val"; return 0; fi
  done
  return 1
}

read_cpu_temp_milli() {
  local d name val z type
  for d in "$SYS_ROOT"/class/hwmon/hwmon*; do
    [ -d "$d" ] || continue
    name="$(read_trimmed "$d/name" 2>/dev/null)" || continue
    case "$name" in
      k10temp|zenpower)
        val="$(read_hwmon_input "$d" Tdie 2>/dev/null)" && { printf '%s' "$val"; return 0; }
        val="$(read_hwmon_input "$d" Tctl 2>/dev/null)" && { printf '%s' "$val"; return 0; }
        if ! hwmon_has_labels "$d"; then
          val="$(read_hwmon_input "$d" "" 2>/dev/null)" && { printf '%s' "$val"; return 0; }
        fi
        ;;
      coretemp)
        val="$(read_hwmon_input "$d" "Package id 0" 2>/dev/null)" && { printf '%s' "$val"; return 0; }
        ;;
    esac
  done
  for z in "$SYS_ROOT"/class/thermal/thermal_zone*; do
    [ -d "$z" ] || continue
    type="$(read_trimmed "$z/type" 2>/dev/null)" || continue
    [ "$type" = "x86_pkg_temp" ] || continue
    val="$(read_trimmed "$z/temp" 2>/dev/null)" || continue
    if valid_temp_milli "$val"; then printf '%s' "$val"; return 0; fi
  done
  return 1
}

# --- CPU sampler -------------------------------------------------------------------------------
sample_cpu() {
  local f val
  if val="$(read_cpu_temp_milli)"; then
    printf '%s\n' "$val" >>"$TMP_DIR/cpu_temp.samples"
  fi
  for f in "$SYS_ROOT"/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_cur_freq; do
    val="$(read_trimmed "$f")" || continue
    if valid_freq_khz "$val"; then printf '%s\n' "$val" >>"$TMP_DIR/cpu_clock.samples"; fi
  done
}

start_sampler() { # sets SAMPLER_PID
  # $$ is the script's own pid here too: the loop ends with the script even if that was killed.
  {
    sleep 0.5
    while kill -0 "$$"; do
      sample_cpu
      sleep "$SAMPLE_INTERVAL"
    done
  } </dev/null >/dev/null 2>&1 3>&- &
  SAMPLER_PID=$!
}

# --- temp files and Gradle version init script -------------------------------------------------
TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/sage-build-timing.XXXXXX")" || fail_run "cannot create temp directory"
esc_path="$(printf '%s' "$TMP_DIR/versions.txt" | sed "s/\\\\/\\\\\\\\/g; s/'/\\\\'/g")"
printf "def out = new File('%s')\n%s\n" "$esc_path" \
  'out.text = "gradle=" + gradle.gradleVersion + "\njdk=" + System.getProperty("java.version") + "\n"' \
  >"$TMP_DIR/versions.init.gradle"

[ -x ./gradlew ] || fail_run "gradlew not found or not executable"

# --- untimed build: online, cache allowed, output streamed ---------------------------------------
# Gradle never gets the terminal as stdin: a background job that reads it is stopped.
"${GRADLE[@]}" "${TASKS[@]}" --console=plain -I "$TMP_DIR/versions.init.gradle" </dev/null 3>&- &
GRADLE_PID=$!
if ! wait "$GRADLE_PID"; then
  echo "error: untimed build failed" >&2
  fail_run "untimed build failed"
fi

# --- timing helpers ----------------------------------------------------------------------------
run_logged() { # sample(0|1) gradle args...: output goes to a log; sets RUN_SECS, returns Gradle's status
  local sample="$1" time_file="$TMP_DIR/time.txt" rc
  shift
  local TIMEFORMAT='%R'
  { time "${GRADLE[@]}" "$@" >"$TMP_DIR/build.log" 2>&1; } </dev/null >/dev/null 2>"$time_file" 3>&- &
  GRADLE_PID=$!
  if [ "$sample" -eq 1 ]; then start_sampler; fi
  wait "$GRADLE_PID"
  rc=$?
  if [ "$sample" -eq 1 ]; then stop_group "$SAMPLER_PID"; fi
  RUN_SECS="$(cat "$time_file" 2>/dev/null)"
  return "$rc"
}

fail_logged() { # what
  echo "error: $1 failed; last lines of the build log:" >&2
  tail -n 30 "$TMP_DIR/build.log" >&2
  fail_run "$1 failed"
}

compute_median() {
  printf '%s\n' "$@" | awk '
    { v[NR] = $1 + 0 }
    END {
      n = NR
      for (i = 1; i <= n; i++) for (j = i + 1; j <= n; j++)
        if (v[j] < v[i]) { t = v[i]; v[i] = v[j]; v[j] = t }
      if (n % 2 == 1) m = v[(n + 1) / 2]
      else m = (v[n / 2] + v[n / 2 + 1]) / 2
      s = sprintf("%.3f", m)
      sub(/0+$/, "", s)
      sub(/\.$/, ".0", s)
      print s
    }'
}

append_timing() { # label median passes-csv
  local entry
  entry="\"$1\":{\"median\":$2,\"passes\":[$3]}"
  if [ -z "$TIMINGS_JSON" ]; then
    TIMINGS_JSON="$entry"
  else
    TIMINGS_JSON="$TIMINGS_JSON,$entry"
  fi
}

# With SIGPIPE trapped, a closed pipe ends the run in the trap, before printf's status is seen here.
print_progress() { # text: fails if it can't be written, as when SIGPIPE is ignored
  { printf '%s\n' "$1"; } 2>/dev/null && return 0
  echo "error: cannot write to stdout" >&2
  return 1
}

# time_passes <label> <gradle args...>: run discard + record passes, print progress, record timing.
time_passes() {
  local label="$1"
  shift
  local total=$((DISCARD + RECORD))
  local pass=1 median nrec=0 sample csv=""
  local recorded=()
  while [ "$pass" -le "$total" ]; do
    if [ -n "$EDIT_FILE" ]; then append_probe "$EDIT_FILE" "$label"; fi
    sample=0
    if [ "$label" = full ] && [ "$pass" -gt "$DISCARD" ] && [ "$UNAME_S" = Linux ]; then sample=1; fi
    if ! run_logged "$sample" "$@"; then
      print_progress "$label pass $pass/$total: failed"   # the run ends here anyway
      fail_logged "$label pass $pass"
    fi
    [[ $RUN_SECS =~ ^[0-9]+\.[0-9]+$ ]] || fail_run "$label pass $pass gave no time"
    print_progress "$label pass $pass/$total: ${RUN_SECS}s" || fail_run "cannot write to stdout"
    csv="$csv,$RUN_SECS"
    if [ "$pass" -gt "$DISCARD" ]; then
      recorded[$nrec]="$RUN_SECS"
      nrec=$((nrec + 1))
    fi
    pass=$((pass + 1))
  done
  median="$(compute_median "${recorded[@]}")"
  [ -n "$median" ] || fail_run "$label produced no median"
  append_timing "$label" "$median" "${csv#,}"
}

time_incremental() { # label file
  run_logged 0 "${TASKS[@]}" --console=plain --no-build-cache --offline || fail_logged "$1 settle"
  begin_edit "$1" "$2"
  EDIT_FILE="$2"
  time_passes "$1" "${TASKS[@]}" --console=plain --no-build-cache --offline
  EDIT_FILE=""
  restore_active || fail_run "cannot restore edited file"
}

# --- full timing -------------------------------------------------------------------------------
time_passes full "${TASKS[@]}" --console=plain --rerun-tasks --no-build-cache --offline

# --- configuration timing ----------------------------------------------------------------------
time_passes configuration "${TASKS[@]}" --console=plain --dry-run --no-configuration-cache --offline --no-build-cache

# --- incremental timings -----------------------------------------------------------------------
if [ -n "$APP_FILE" ]; then
  time_incremental incremental_app "$APP_FILE"
fi
if [ -n "$SAGE_FILE" ]; then
  time_incremental incremental_sage "$SAGE_FILE"
fi

trap '' $STOP_SIGNALS
STATUS=ok
end_run 0
