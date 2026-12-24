#!/usr/bin/env bash
#
# nightly-conf.sh — .sage/nightly.conf parsing and validation shared by nightly.sh and oneoff.sh.
# Sourced, never executed. Runs under bash 3.2 and bash 5. Requires sage_conf_parse from app.sh.

NIGHTLY_CONF_KEYS="NIGHTLY_APP NIGHTLY_HOST NIGHTLY_TOKEN NIGHTLY_TELEMETRY_URL NIGHTLY_TELEMETRY_TOKEN NIGHTLY_INSTALLABLES NIGHTLY_APK_TASK NIGHTLY_RPM_TASK NIGHTLY_GATE"
APK_MODULE=""
RPM_MODULE=""

# nightly_check_token <file> <key> <value>: validates a token value, naming the key and never the
# value on failure. No backslash, double quote or whitespace.
nightly_check_token() {
  local file="$1" key="$2" val="$3" bad=0
  case "$val" in *'\'*) bad=1 ;; esac
  case "$val" in *'"'*) bad=1 ;; esac
  case "$val" in *[[:space:]]*) bad=1 ;; esac
  if [ "$bad" -eq 1 ]; then
    echo "error: $file: $key must not contain a backslash, a double quote or whitespace" >&2
    return 1
  fi
  return 0
}

# nightly_check_telemetry_url <file> <value>: validates a full http(s) Telemetry URL, naming the
# key and never the value on failure. No whitespace, quotes or backslash; kept exactly as given.
nightly_check_telemetry_url() {
  local file="$1" url="$2" bad=0
  case "$url" in
    http://?*|https://?*) ;;
    *) echo "error: $file: NIGHTLY_TELEMETRY_URL must be a full http:// or https:// URL" >&2; return 1 ;;
  esac
  case "$url" in *'\'*) bad=1 ;; esac
  case "$url" in *'"'*) bad=1 ;; esac
  case "$url" in *"'"*) bad=1 ;; esac
  case "$url" in *[[:space:]]*) bad=1 ;; esac
  if [ "$bad" -eq 1 ]; then
    echo "error: $file: NIGHTLY_TELEMETRY_URL must not contain a backslash, a quote or whitespace" >&2
    return 1
  fi
  return 0
}

# nightly_task_module <task>: the module path for a Gradle task such as :apps:android:collectReleaseApks
# (apps/android). Fails when the task has no module.
nightly_task_module() {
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

# nightly_rpm_dir <task>: where Compose puts the RPM of a Gradle task, under the module's directory.
# Its release tasks, such as packageReleaseRpm, have a folder of their own.
nightly_rpm_dir() {
  case "${1##*:}" in
    packageRelease*) printf 'build/compose/binaries/main-release/rpm' ;;
    *) printf 'build/compose/binaries/main/rpm' ;;
  esac
}

# nightly_conf_load <file> <app_root> [check_gate]: reads and validates .sage/nightly.conf into the
# NIGHTLY_* variables (plus APK_MODULE and RPM_MODULE). Prints the problem and returns 1 on any
# error. A third argument of 0 skips checking that NIGHTLY_GATE exists under <app_root>; oneoff.sh
# checks it in the target commit's worktree instead.
nightly_conf_load() {
  local file="$1" app_root="$2" check_gate="${3:-1}" key val rest k item more inst_norm host
  # Drop any inherited values first: unset, not merely cleared, so the shell variables the parse
  # assigns are not exported to the Gate or to builds under their NIGHTLY_* names.
  unset NIGHTLY_TELEMETRY_URL NIGHTLY_TELEMETRY_TOKEN
  sage_conf_parse "$file" "$NIGHTLY_CONF_KEYS" "" 1 || return 1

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

  nightly_check_token "$file" NIGHTLY_TOKEN "$NIGHTLY_TOKEN" || return 1

  if [ -z "${NIGHTLY_TELEMETRY_URL:-}" ] && [ -z "${NIGHTLY_TELEMETRY_TOKEN:-}" ]; then
    :
  elif [ -z "${NIGHTLY_TELEMETRY_URL:-}" ]; then
    echo "error: $file: NIGHTLY_TELEMETRY_URL must be set together with NIGHTLY_TELEMETRY_TOKEN" >&2
    return 1
  elif [ -z "${NIGHTLY_TELEMETRY_TOKEN:-}" ]; then
    echo "error: $file: NIGHTLY_TELEMETRY_TOKEN must be set together with NIGHTLY_TELEMETRY_URL" >&2
    return 1
  else
    nightly_check_telemetry_url "$file" "$NIGHTLY_TELEMETRY_URL" || return 1
    nightly_check_token "$file" NIGHTLY_TELEMETRY_TOKEN "$NIGHTLY_TELEMETRY_TOKEN" || return 1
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
    item="${item#"${item%%[![:space:]]*}"}"
    item="${item%"${item##*[![:space:]]}"}"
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
      APK_MODULE="$(nightly_task_module "$NIGHTLY_APK_TASK")" || {
        echo "error: $file: NIGHTLY_APK_TASK must name a module, like :apps:android:collectReleaseApks" >&2; return 1
      } ;;
  esac
  case ",$NIGHTLY_INSTALLABLES," in
    *,RPM,*)
      if [ -z "${NIGHTLY_RPM_TASK:-}" ]; then
        echo "error: $file: missing required key NIGHTLY_RPM_TASK (RPM is listed)" >&2; return 1
      fi
      RPM_MODULE="$(nightly_task_module "$NIGHTLY_RPM_TASK")" || {
        echo "error: $file: NIGHTLY_RPM_TASK must name a module, like :apps:jvm:packageRpm" >&2; return 1
      } ;;
  esac

  if [ -z "${NIGHTLY_GATE:-}" ]; then
    NIGHTLY_GATE="scripts/ci/verify.sh"
  else
    case "$NIGHTLY_GATE" in ./*) NIGHTLY_GATE="${NIGHTLY_GATE#./}" ;; esac
  fi
  if [ "$check_gate" != 0 ] && [ ! -f "$app_root/$NIGHTLY_GATE" ]; then
    echo "error: $file: NIGHTLY_GATE not found: $NIGHTLY_GATE" >&2
    return 1
  fi
  return 0
}
