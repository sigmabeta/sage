#!/usr/bin/env bash
#
# check-daemon-args.sh — fail when an app's daemon JVM args drift from SAGE's, or when a build passes one
# on the command line.
#
# Gradle and the Kotlin compiler reuse a running daemon only when its JVM arguments match. Every repo
# that sets its own args therefore starts its own daemons, and two checkouts of different SAGE apps
# cannot share the ones already running. SAGE's root `gradle.properties` is the single source of truth:
# every app copies its `org.gradle.jvmargs` and `kotlin.daemon.jvmargs` lines verbatim.
#
# What it checks:
#   1. Both keys are set in SAGE's `gradle.properties`, and `<root>/gradle.properties` sets the same
#      values. Java-properties style: `#` and `!` comment lines are ignored, spaces around `=` or `:`
#      are allowed, the last occurrence wins, and trailing whitespace is trimmed.
#   2. No tracked build or CI file overrides those args: no `-D`/`-P` (with or without a space after
#      the flag) or `--system-prop`/`--project-prop` for `org.gradle.jvmargs`, `kotlin.daemon.jvmargs`
#      or `kotlin.daemon.jvm.options`, and no Gradle DSL `kotlinDaemonJvmArgs`/`kotlinDaemonJvmArguments`.
#      Scanned are tracked `*.sh`, `*.bash`, `*.yml`, `*.yaml`, `*.kts`, `*.kt`, `*.gradle`, `Makefile`
#      and `*.py`, excluding the SAGE submodule path and this check's own files. A `org.gradle.jvmargs=`
#      line written into a TestKit fixture's `gradle.properties` (or a `.kt` string) is not a command-line
#      flag and is not matched. Skipped, with a note, when `<root>` is not a git repository.
#
# Usage:
#   scripts/check-daemon-args.sh [--sage <dir>] [<root>]
#
#   <root>        the checkout to check; defaults to the git checkout's top level (falling back to the
#                 current directory outside a git repository).
#   --sage <dir>  the SAGE checkout whose `gradle.properties` is the source of truth. Defaults to
#                 `<root>/sage` when that holds a `gradle.properties`, else to the SAGE checkout this
#                 script lives in — so it works both from an app (`sage/scripts/check-daemon-args.sh`)
#                 and inside SAGE itself.
#
# Output: one failure line per missing or different property, or one `path:line: text` per command-line
# override; on success one `daemon args: OK (…)` line. Exit 0 = clean, 1 = drift or override found,
# 2 = usage error.
#
# bash 3.2 compatible (macOS ships 3.2): no associative arrays, mapfile, or ${var,,}.

set -uo pipefail

src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
SCRIPT_SAGE="$(cd "$HERE/.." && pwd -P)"

usage() {
  cat >&2 <<'EOF'
usage: scripts/check-daemon-args.sh [--sage <dir>] [<root>]

Fails when <root>/gradle.properties does not match SAGE's org.gradle.jvmargs and
kotlin.daemon.jvmargs, or when a tracked build/CI file overrides them on the command line.

  --sage <dir>  the SAGE checkout whose gradle.properties is authoritative; defaults to
                <root>/sage when it holds a gradle.properties, else this script's SAGE checkout.
  -h, --help    print this message.

<root> defaults to the repository top level, or the current directory outside git.
EOF
}

SAGE=""
ROOT_ARG=""
while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --sage)
      if [ $# -lt 2 ]; then
        echo "check-daemon-args: --sage needs a directory" >&2
        exit 2
      fi
      SAGE="$2"
      shift 2
      ;;
    --sage=*)
      SAGE="${1#--sage=}"
      shift
      ;;
    -*)
      echo "check-daemon-args: unknown option: $1" >&2
      exit 2
      ;;
    *)
      if [ -n "$ROOT_ARG" ]; then
        echo "check-daemon-args: unexpected argument: $1" >&2
        exit 2
      fi
      ROOT_ARG="$1"
      shift
      ;;
  esac
done

if [ -n "$ROOT_ARG" ]; then
  if [ ! -d "$ROOT_ARG" ]; then
    echo "check-daemon-args: not a directory: $ROOT_ARG" >&2
    exit 2
  fi
  ROOT="$(cd "$ROOT_ARG" && pwd -P)"
else
  cwd="$(pwd -P)"
  if top="$(git -C "$cwd" rev-parse --show-toplevel 2>/dev/null)" && [ -n "$top" ]; then
    ROOT="$(cd "$top" && pwd -P)"
  else
    ROOT="$cwd"
  fi
fi

if [ -n "$SAGE" ]; then
  if [ ! -d "$SAGE" ]; then
    echo "check-daemon-args: not a directory: $SAGE" >&2
    exit 2
  fi
  SAGE="$(cd "$SAGE" && pwd -P)"
elif [ -f "$ROOT/sage/gradle.properties" ]; then
  SAGE="$(cd "$ROOT/sage" && pwd -P)"
else
  SAGE="$SCRIPT_SAGE"
fi

SAGE_FILE="$SAGE/gradle.properties"
ROOT_FILE="$ROOT/gradle.properties"

# prop_value <file> <key> — the last value of `key` in a Java-properties file, trimmed; exit 1 when the
# key is absent (or the file does not exist). `#` and `!` comment lines are skipped, and spaces around
# `=` or `:` are allowed.
prop_value() {
  [ -f "$1" ] || return 1
  awk -v key="$2" '
    {
      line = $0
      sub(/\r$/, "", line)
      if (line ~ /^[ \t]*[#!]/) next
      if (!match(line, /[=:]/)) next
      k = substr(line, 1, RSTART - 1)
      v = substr(line, RSTART + 1)
      sub(/^[ \t]+/, "", k); sub(/[ \t]+$/, "", k)
      sub(/^[ \t]+/, "", v); sub(/[ \t]+$/, "", v)
      if (k == key) { val = v; found = 1 }
    }
    END { if (!found) exit 1; print val }
  ' "$1"
}

KEYS=(org.gradle.jvmargs kotlin.daemon.jvmargs)
failures=0

fail() {
  printf '%s\n' "$1"
  failures=$((failures + 1))
}

for key in "${KEYS[@]}"; do
  if ! sage_val="$(prop_value "$SAGE_FILE" "$key")"; then
    fail "$SAGE_FILE: $key is missing (found: none); expected: $key must be set in SAGE's gradle.properties"
    continue
  fi
  if ! root_val="$(prop_value "$ROOT_FILE" "$key")"; then
    fail "$ROOT_FILE: $key is missing (found: none); expected '$key=$sage_val'; copy the line from SAGE's gradle.properties ($SAGE_FILE)"
    continue
  fi
  if [ "$root_val" != "$sage_val" ]; then
    fail "$ROOT_FILE: $key is '$root_val'; expected '$sage_val'; copy the line from SAGE's gradle.properties ($SAGE_FILE)"
  fi
done

# Tracked build/CI files must not pass the args on the command line. The SAGE submodule's own files have
# their own check, and this check's files mention the flags as documentation and test fixtures.
scanned=0
override_hits=0
git_note=""
if git -C "$ROOT" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  case "$SAGE" in
    "$ROOT"/*) SAGE_REL="${SAGE#"$ROOT"/}/" ;;
    *) SAGE_REL="" ;;
  esac

  OVERRIDE_RE='(-[DP][[:space:]]*|--(project|system)-prop[[:space:]]+)(org\.gradle\.jvmargs|kotlin\.daemon\.jvmargs|kotlin\.daemon\.jvm\.options)|kotlinDaemonJvmArg'
  while IFS= read -r -d '' path; do
    case "$path" in
      *.sh|*.bash|*.yml|*.yaml|*.kts|*.kt|*.gradle|Makefile|*/Makefile|*.py) ;;
      *) continue ;;
    esac
    case "$path" in
      scripts/check-daemon-args.*|scripts/tests/check-daemon-args-test.sh) continue ;;
    esac
    if [ -n "$SAGE_REL" ]; then
      case "$path" in
        "$SAGE_REL"*) continue ;;
      esac
    fi
    scanned=$((scanned + 1))
    if matches="$(grep -nE -e "$OVERRIDE_RE" "$ROOT/$path" 2>/dev/null)"; then
      while IFS= read -r m; do
        printf '%s:%s: %s\n' "$path" "${m%%:*}" "${m#*:}"
        override_hits=$((override_hits + 1))
      done <<< "$matches"
    fi
  done < <(git -C "$ROOT" ls-files -z)
else
  git_note="command-line scan skipped: $ROOT is not a git repository"
  printf 'check-daemon-args: note: %s\n' "$git_note" >&2
fi

if [ "$failures" -gt 0 ] || [ "$override_hits" -gt 0 ]; then
  echo "check-daemon-args: $failures property problem(s), $override_hits command-line override(s)" >&2
  exit 1
fi

if [ -n "$git_note" ]; then
  echo "daemon args: OK (properties match SAGE's gradle.properties; $git_note)"
else
  echo "daemon args: OK (properties match SAGE's gradle.properties; $scanned tracked file(s) scanned)"
fi
exit 0
