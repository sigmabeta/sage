#!/usr/bin/env bash
#
# build-timing.sh - time an app's Gradle build and print one machine-readable result line.
#
# Runs one untimed online build to fetch dependencies, then timed passes for each timing. The
# first discard passes warm the build; the median of the rest is reported. Prints one progress
# line per pass, then a final line:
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
#   --repo <dir>     Act on the checkout in <dir>.
#   --discard <N>    Discarded warm-up passes per timing.       (default: 2)
#   --record <N>     Recorded passes per timing.                 (default: 5)
#   -h | --help      Show this help.
#
# Exit status: 0 success; 1 build failure; 2 usage error; 130/143 interrupted.
#
set -uo pipefail
set -m
export LC_ALL=C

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

SAGE_ROOT="$(cd "$HERE/.." && pwd -P)"
GRADLEW="./gradlew"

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

cleanup() {
  if [ -n "${TMP_DIR:-}" ]; then
    rm -rf -- "$TMP_DIR"
    TMP_DIR=""
  fi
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
  local now secs json tasks_json vpairs piece i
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
  json="$json}"
  printf 'BUILD_TIMING %s\n' "$json"
}

finish_ok() {
  RESULT_PRINTED=1
  STATUS=ok
  emit_result
  cleanup
  exit 0
}

fail_run() { # reason exit-code
  local reason="$1" code="$2"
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
  if [ -n "${CHILD_PID:-}" ]; then
    kill -TERM -"$CHILD_PID" 2>/dev/null || kill -TERM "$CHILD_PID" 2>/dev/null || true
    wait "$CHILD_PID" 2>/dev/null || true
    CHILD_PID=""
  fi
}

on_signal() { # exit-code
  local code="$1"
  trap - INT TERM HUP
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
  local pass=1 rc secs log median nrec=0
  local csv=""
  local recorded=()
  log="$TMP_DIR/$label.log"
  while [ "$pass" -le "$total" ]; do
    run_timed_pass "$log" "$@"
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

# --- full timing -------------------------------------------------------------------------------
time_passes full "${TASKS[@]}" --console=plain --rerun-tasks --no-build-cache --offline

# --- configuration timing ----------------------------------------------------------------------
time_passes configuration "${TASKS[@]}" --console=plain --dry-run --no-configuration-cache --offline --no-build-cache

finish_ok
