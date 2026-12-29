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
# Environment (for tests): BUILD_TIMING_SYS_ROOT and BUILD_TIMING_PROC_ROOT replace /sys and /proc.
#
# Exit status: 0 success; 1 build failure; 2 usage error; 129/130/143 interrupted.
#
set -uo pipefail
set -m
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
      APP_FILE_ARG="$2"
      shift 2 ;;
    --sage-file)
      [ $# -ge 2 ] || usage_error "missing value for --sage-file"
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
GRADLEW="./gradlew"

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
STATUS="ok"
REASON=""
RESULT_PRINTED=0
TMP_DIR=""
VERSIONS_FILE=""
CHILD_PID=""
RUN_RC=0
RUN_SECS=""
TIMINGS_JSON=""
ACTIVE_FILE=""
ACTIVE_BACKUP=""
RESTORE_FAILED=0
EDIT_FILE=""
EDIT_SEQ=0

STARTED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ 2>/dev/null || true)"
START_EPOCH="$(date +%s 2>/dev/null || echo 0)"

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
TEMP_SAMPLES_FILE=""
CLOCK_SAMPLES_FILE=""
SAMPLER_PID=""
SAMPLER_STOP_FILE=""

ignore_shutdown_signals() {
  trap '' INT TERM HUP 2>/dev/null || true
}

restore_active() {
  local file bak ok=1
  if [ -z "${ACTIVE_FILE:-}" ]; then
    return 0
  fi
  file="$ACTIVE_FILE"
  bak="$ACTIVE_BACKUP"
  if [ -n "$bak" ] && [ -f "$bak" ]; then
    if cp -p "$bak" "$file" 2>/dev/null; then
      ok=0
    elif cat "$bak" >"$file" 2>/dev/null; then
      ok=0
    fi
  fi
  if [ "$ok" -eq 0 ]; then
    ACTIVE_FILE=""
    ACTIVE_BACKUP=""
    return 0
  fi
  RESTORE_FAILED=1
  if [ -n "$bak" ]; then
    echo "error: could not restore $file; backup kept at $bak" >&2
  else
    echo "error: could not restore $file" >&2
  fi
  return "$ok"
}

remove_tmp_dir() {
  if [ -n "${TMP_DIR:-}" ] && [ "${RESTORE_FAILED:-0}" -eq 0 ]; then
    rm -rf -- "$TMP_DIR"
    TMP_DIR=""
  fi
}

cleanup() {
  ignore_shutdown_signals
  stop_sampler
  if [ "${RESTORE_FAILED:-0}" -eq 0 ]; then
    restore_active || true
  fi
  remove_tmp_dir
}

begin_edit() { # label file
  local label="$1" file="$2" bak="$TMP_DIR/backup.$1"
  cp -p "$file" "$bak.part" || fail_run "cannot back up $file" 1
  mv -f "$bak.part" "$bak" || fail_run "cannot back up $file" 1
  ACTIVE_FILE="$file"
  ACTIVE_BACKUP="$bak"
}

append_probe() { # file label
  local file="$1" label="$2" nonce seq
  EDIT_SEQ=$((EDIT_SEQ + 1))
  seq=$EDIT_SEQ
  nonce="$(date +%s)_$$_${seq}"
  {
    printf '\n\n'
    printf '// __sage_build_probe__ (auto-added by build-timing.sh, restored after the timing)\n'
    printf 'public fun __sageBuildProbe_%s_%s(): Int = %s\n' "$label" "$nonce" "$seq"
  } >>"$file" || fail_run "cannot edit $file" 1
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
if [ "$SAGE_IS_SELF" -eq 0 ]; then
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

sample_temp() {
  [ -n "${TEMP_SAMPLES_FILE:-}" ] || return 0
  local val
  val="$(read_cpu_temp_milli 2>/dev/null)" || return 0
  [ -n "$val" ] || return 0
  printf '%s\n' "$val" >>"$TEMP_SAMPLES_FILE" 2>/dev/null || true
}

sample_clock() {
  [ -n "${CLOCK_SAMPLES_FILE:-}" ] || return 0
  local f val any=0
  for f in "$SYS_ROOT"/devices/system/cpu/cpu[0-9]*/cpufreq/scaling_cur_freq; do
    [ -r "$f" ] || continue
    val="$(read_trimmed "$f" 2>/dev/null)" || continue
    if valid_freq_khz "$val"; then
      printf '%s\n' "$val" >>"$CLOCK_SAMPLES_FILE" 2>/dev/null || true
      any=1
    fi
  done
  if [ "$any" -eq 0 ]; then
    for f in "$SYS_ROOT"/devices/system/cpu/cpufreq/policy*/scaling_cur_freq; do
      [ -r "$f" ] || continue
      val="$(read_trimmed "$f" 2>/dev/null)" || continue
      if valid_freq_khz "$val"; then
        printf '%s\n' "$val" >>"$CLOCK_SAMPLES_FILE" 2>/dev/null || true
      fi
    done
  fi
}

start_sampler() {
  [ "${UNAME_S:-}" = Linux ] || return 0
  [ -n "${TEMP_SAMPLES_FILE:-}" ] || return 0
  local stop="$TMP_DIR/sampler.stop"
  SAMPLER_STOP_FILE="$stop"
  rm -f "$stop"
  sample_temp
  sample_clock
  (
    sp=""
    trap 'if [ -n "$sp" ]; then kill -TERM "$sp" 2>/dev/null || true; fi; exit 0' TERM INT HUP
    while [ ! -f "$stop" ]; do
      sleep "$SAMPLE_INTERVAL" &
      sp=$!
      wait "$sp" 2>/dev/null || true
      sp=""
      [ -f "$stop" ] && break
      sample_temp
      sample_clock
    done
  ) &
  SAMPLER_PID=$!
}

stop_sampler() {
  local pid="${SAMPLER_PID:-}" i=0
  [ -n "$pid" ] || return 0
  if [ -n "${SAMPLER_STOP_FILE:-}" ]; then : >"$SAMPLER_STOP_FILE" 2>/dev/null || true; fi
  kill -TERM -"$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
  while { kill -0 "$pid" 2>/dev/null || kill -0 -"$pid" 2>/dev/null; } && [ "$i" -lt 40 ]; do
    sleep 0.05
    i=$((i + 1))
  done
  if kill -0 "$pid" 2>/dev/null || kill -0 -"$pid" 2>/dev/null; then
    kill -KILL -"$pid" 2>/dev/null || kill -KILL "$pid" 2>/dev/null || true
  fi
  wait "$pid" 2>/dev/null || true
  SAMPLER_PID=""
  SAMPLER_STOP_FILE=""
}

resolve_cpu_readings() {
  local mean
  [ "${UNAME_S:-}" = Linux ] || return 0
  if [ -z "$CPU_TEMP_C" ] && [ -n "${TEMP_SAMPLES_FILE:-}" ] && [ -s "$TEMP_SAMPLES_FILE" ]; then
    mean="$(awk '{ s += $1; n++ } END { if (n == 0) exit 1; printf "%.1f", s / 1000 / n }' "$TEMP_SAMPLES_FILE" 2>/dev/null)" || mean=""
    [ -n "$mean" ] && CPU_TEMP_C="$mean"
  fi
  if [ -z "$CPU_CLOCK_MHZ" ] && [ -n "${CLOCK_SAMPLES_FILE:-}" ] && [ -s "$CLOCK_SAMPLES_FILE" ]; then
    mean="$(awk '{ s += $1; n++ } END { if (n == 0) exit 1; printf "%.1f", s / 1000 / n }' "$CLOCK_SAMPLES_FILE" 2>/dev/null)" || mean=""
    [ -n "$mean" ] && CPU_CLOCK_MHZ="$mean"
  fi
}

parse_build_versions() {
  [ -n "${VERSIONS_FILE:-}" ] && [ -s "$VERSIONS_FILE" ] || return 0
  local k v
  while IFS='=' read -r k v || [ -n "$k" ]; do
    v="${v%$'\r'}"
    case "$k" in
      gradle) V_GRADLE="$v" ;;
      jdk) V_JDK="$v" ;;
    esac
  done <"$VERSIONS_FILE"
}

# --- result ------------------------------------------------------------------------------------
emit_result() {
  parse_build_versions
  stop_sampler
  resolve_cpu_readings
  local now secs json tasks_json vpairs piece i rpairs
  now="$(date +%s 2>/dev/null || echo "$START_EPOCH")"
  secs=$((now - START_EPOCH))
  [ "$secs" -lt 0 ] && secs=0

  json="{\"schema\":1,\"status\":\"$STATUS\""
  if [ "$STATUS" = failed ]; then
    json="$json,\"reason\":$(json_string "$REASON")"
  fi
  if [ -n "$STARTED_AT" ]; then
    json="$json,\"started_at\":$(json_string "$STARTED_AT")"
  fi
  json="$json,\"seconds\":${secs}.0"

  tasks_json=""
  i=0
  while [ "$i" -lt "$NTASKS" ]; do
    piece="$(json_string "${TASKS[$i]}")"
    if [ -z "$tasks_json" ]; then tasks_json="$piece"; else tasks_json="$tasks_json,$piece"; fi
    i=$((i + 1))
  done
  json="$json,\"tasks\":[$tasks_json]"
  json="$json,\"discard\":$DISCARD,\"record\":$RECORD"

  if [ -n "$APP_COMMIT" ]; then json="$json,\"app_commit\":$(json_string "$APP_COMMIT")"; fi
  if [ -n "$SAGE_COMMIT" ]; then json="$json,\"sage_commit\":$(json_string "$SAGE_COMMIT")"; fi

  vpairs=""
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
  rpairs=""
  if [ -n "$CPU_LOAD_BEFORE" ]; then rpairs="$rpairs,\"cpu_load_before\":$CPU_LOAD_BEFORE"; fi
  if [ -n "$CPU_TEMP_C" ]; then rpairs="$rpairs,\"cpu_temperature_c\":$CPU_TEMP_C"; fi
  if [ -n "$CPU_CLOCK_MHZ" ]; then rpairs="$rpairs,\"cpu_clock_mhz\":$CPU_CLOCK_MHZ"; fi
  if [ -n "$rpairs" ]; then
    json="$json,\"readings\":{${rpairs#,}}"
  fi
  json="$json}"
  printf 'BUILD_TIMING %s\n' "$json"
}

finish_ok() {
  ignore_shutdown_signals
  stop_sampler
  if [ "${RESTORE_FAILED:-0}" -eq 0 ]; then
    restore_active || true
  fi
  if [ "${RESTORE_FAILED:-0}" -ne 0 ]; then
    fail_run "cannot restore edited file" 1
    return
  fi
  parse_build_versions
  stop_sampler
  resolve_cpu_readings
  remove_tmp_dir
  RESULT_PRINTED=1
  STATUS=ok
  emit_result
  cleanup
  exit 0
}

fail_run() { # reason exit-code
  local reason="$1" code="$2"
  ignore_shutdown_signals
  stop_sampler
  if [ "${RESTORE_FAILED:-0}" -eq 0 ]; then
    restore_active || true
  fi
  if [ "${RESTORE_FAILED:-0}" -ne 0 ] && [ "$code" -eq 0 ]; then
    code=1
  fi
  parse_build_versions
  stop_sampler
  resolve_cpu_readings
  remove_tmp_dir
  if [ "$RESULT_PRINTED" -eq 0 ]; then
    RESULT_PRINTED=1
    STATUS=failed
    REASON="$reason"
    emit_result
  fi
  cleanup
  exit "$code"
}

stop_child() {
  local pid="${CHILD_PID:-}" i=0
  if [ -z "$pid" ]; then
    return 0
  fi
  kill -TERM -"$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
  while { kill -0 "$pid" 2>/dev/null || kill -0 -"$pid" 2>/dev/null; } && [ "$i" -lt 40 ]; do
    sleep 0.05
    i=$((i + 1))
  done
  if kill -0 "$pid" 2>/dev/null || kill -0 -"$pid" 2>/dev/null; then
    kill -KILL -"$pid" 2>/dev/null || kill -KILL "$pid" 2>/dev/null || true
  fi
  wait "$pid" 2>/dev/null || true
  CHILD_PID=""
}

on_signal() { # exit-code
  local code="$1"
  ignore_shutdown_signals
  stop_child
  fail_run "interrupted" "$code"
}

trap 'on_signal 130' INT
trap 'on_signal 143' TERM
trap 'on_signal 129' HUP
trap 'cleanup' EXIT

# --- temp files and Gradle version init script -------------------------------------------------
TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/sage-build-timing.XXXXXX")" || fail_run "cannot create temp directory" 1
VERSIONS_FILE="$TMP_DIR/versions.txt"
TEMP_SAMPLES_FILE="$TMP_DIR/cpu_temp.samples"
CLOCK_SAMPLES_FILE="$TMP_DIR/cpu_clock.samples"
: >"$TEMP_SAMPLES_FILE"
: >"$CLOCK_SAMPLES_FILE"
INIT_SCRIPT="$TMP_DIR/versions.init.gradle"
esc_path="$(printf '%s' "$VERSIONS_FILE" | sed "s/\\\\/\\\\\\\\/g; s/'/\\\\'/g")"
{
  printf "def out = new File('%s')\n" "$esc_path"
  printf 'out.text = "gradle=" + gradle.gradleVersion + "\\njdk=" + System.getProperty("java.version") + "\\n"\n'
} >"$INIT_SCRIPT"

[ -x "$GRADLEW" ] || fail_run "gradlew not found or not executable" 1

# --- untimed build: online, cache allowed, output streamed ---------------------------------------
"$GRADLEW" "${TASKS[@]}" --console=plain -I "$INIT_SCRIPT" &
CHILD_PID=$!
wait "$CHILD_PID"
RUN_RC=$?
CHILD_PID=""
parse_build_versions
if [ "$RUN_RC" -ne 0 ]; then
  echo "error: untimed build failed" >&2
  fail_run "untimed build failed" 1
fi

# --- timing helpers ----------------------------------------------------------------------------
normalize_secs() {
  local s
  s="$(printf '%s' "$1" | tr -d '[:space:]')"
  case "$s" in
    '') printf '0.0' ;;
    .*) printf '0%s' "$s" ;;
    *.*) printf '%s' "$s" ;;
    *) printf '%s.0' "$s" ;;
  esac
}

run_timed_pass() { # log gradle args...
  local log="$1"
  shift
  local tfile="$TMP_DIR/time.txt"
  rm -f "$tfile"
  TIMEFORMAT='%R'
  { time "$GRADLEW" "$@" >"$log" 2>&1; } 2>"$tfile" &
  CHILD_PID=$!
  wait "$CHILD_PID"
  RUN_RC=$?
  CHILD_PID=""
  RUN_SECS=""
  if [ -s "$tfile" ]; then
    RUN_SECS="$(tr -d '\r\n' <"$tfile")"
  fi
  RUN_SECS="$(normalize_secs "$RUN_SECS")"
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

# time_passes <label> <gradle args...>: run discard + record passes, print progress, record timing.
time_passes() {
  local label="$1"
  shift
  local total=$((DISCARD + RECORD))
  local pass=1 rc secs log median nrec=0 sample_pass=0
  local csv=""
  local recorded=()
  log="$TMP_DIR/$label.log"
  while [ "$pass" -le "$total" ]; do
    if [ -n "${EDIT_FILE:-}" ]; then
      append_probe "$EDIT_FILE" "$label"
    fi
    sample_pass=0
    if [ "$label" = full ] && [ "$pass" -gt "$DISCARD" ]; then
      sample_pass=1
      start_sampler
    fi
    run_timed_pass "$log" "$@"
    if [ "$sample_pass" -eq 1 ]; then
      stop_sampler
    fi
    rc=$RUN_RC
    secs=$RUN_SECS
    if [ "$rc" -ne 0 ]; then
      printf '%s pass %d/%d: failed\n' "$label" "$pass" "$total"
      echo "error: $label pass $pass failed; last lines of the build log:" >&2
      tail -n 30 "$log" >&2 2>/dev/null || true
      fail_run "$label pass $pass failed" 1
    fi
    printf '%s pass %d/%d: %ss\n' "$label" "$pass" "$total" "$secs"
    if [ -z "$csv" ]; then csv="$secs"; else csv="$csv,$secs"; fi
    if [ "$pass" -gt "$DISCARD" ]; then
      recorded[$nrec]="$secs"
      nrec=$((nrec + 1))
    fi
    pass=$((pass + 1))
  done
  median="$(compute_median ${recorded[@]+"${recorded[@]}"})" || median=""
  if [ -z "$median" ]; then
    fail_run "$label produced no median" 1
  fi
  append_timing "$label" "$median" "$csv"
}

run_settle() { # label
  local label="$1" log="$TMP_DIR/$1-settle.log"
  "$GRADLEW" "${TASKS[@]}" --console=plain --no-build-cache --offline >"$log" 2>&1 &
  CHILD_PID=$!
  wait "$CHILD_PID"
  RUN_RC=$?
  CHILD_PID=""
  if [ "$RUN_RC" -ne 0 ]; then
    echo "error: $label settle build failed; last lines of the build log:" >&2
    tail -n 30 "$log" >&2 2>/dev/null || true
    fail_run "$label settle failed" 1
  fi
}

time_incremental() { # label file
  local label="$1" file="$2"
  run_settle "$label"
  begin_edit "$label" "$file"
  EDIT_FILE="$file"
  time_passes "$label" "${TASKS[@]}" --console=plain --no-build-cache --offline
  EDIT_FILE=""
  restore_active || fail_run "cannot restore $file" 1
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

finish_ok
