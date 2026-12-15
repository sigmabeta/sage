#!/usr/bin/env bash
#
# check-user-facing-strings.sh — fail when a user-facing SAGE event is handed a literal string.
#
# The SAGE convention is that every user-facing string comes from a string resource, resolved through
# the app's `StringProvider`, never from a Kotlin literal. The judgement part — what counts as
# user-facing — stays human. This is the mechanical part, over the SAGE events that carry user text:
#
#   SageEvent.ShowSnackbar(message = ...)                        the snackbar message
#   SageEvent.UpdateTitle(title = ..., subtitle = ...)           the top-bar title and subtitle
#   SageEvent.ShowSnackbar.SnackbarActionDetails(clickActionLabel = ...)
#                                                                the snackbar action's button label
#
# In each of those the offending argument must not be a string literal: not `"..."`, not an
# interpolated template `"Saved $name"`, and not a multiline call whose literal starts on a later
# line. It must be an expression such as `stringProvider.getString(...)` or a variable already
# resolved from one. `SageEvent.ScreenOnTimerEnded(reason = ...)` is a diagnostic log and is left
# alone, as are the navigation events (`destination` is a route, not text).
#
# Scope (deliberately narrow, so the result is deterministic and reviewable):
#   SCANNED  Kotlin files in a main source set: any path containing `/src/main/`, `/src/commonMain/`,
#            `/src/androidMain/`, `/src/jvmMain/`, `/src/jsMain/`, `/src/nativeMain/`,
#            `/src/wasmJsMain/` or `/src/jvmSharedMain/`, whether the module is nested or the
#            repository root. Tracked files plus untracked-not-ignored files, so a new file is
#            caught before commit.
#   EXCLUDED the top-level `sage/` (SAGE vendored as a submodule), `build/`, test source sets
#            (`src/commonTest`, `src/test`, `src/*Test`), screenshot/Paparazzi code and previews
#            (`screenshot/`, `preview/`, `*Preview*.kt`).
#   NOT YET checked: other user-facing literals an app may emit (notification descriptions, error
#            text, empty states). The SAGE events above are what this check knows about.
#
# Matching is textual and conservative: a commented-out `// ShowSnackbar("...")` is skipped
# (full-line comments only), a Kotlin raw string is treated as a literal, and anything the scanner
# cannot parse as a literal passes. A call's arguments are read across line breaks until its
# parentheses balance, so a multiline call is inspected in full.
#
# Output: one `file:line: Call(...) — message` per violation, sorted by path then line. Exit 0 =
# clean, 1 = violation(s) found, 2 = usage error or not inside a git repository.
#
# Usage:
#   scripts/check-user-facing-strings.sh [options]
#
# The app root comes from scripts/lib/app.sh (the same rule paparazzi-diff.sh uses):
# the checkout containing the current directory, or the app itself when run from inside its
# sage/ submodule or from outside any checkout. An app runs it from anywhere inside its repository.
#
# Options:
#   --include <glob>        scan files matching this shell glob instead of the defaults above;
#                           repeatable. A glob is matched against the path as written and with a
#                           leading `/`, so `*/src/main/*.kt` covers `src/main/A.kt` and
#                           `module/src/main/A.kt`, while `sage/*` anchors at the repository root.
#   --exclude <glob>        also skip files matching this shell glob; repeatable.
#   --string-id-type <name>
#                           the app's string-id type, named in the hint (e.g. `AppStringId`). With
#                           none, the hint names a generic `…StringId` value.
#   --list-files            print the files that would be scanned, then exit 0.
#   -h, --help              print this usage.
#
# Environment: CHECK_USER_FACING_STRINGS_INCLUDE and CHECK_USER_FACING_STRINGS_EXCLUDE hold
# newline-separated globs, read only when no --include / no --exclude is given. Useful in a CI job
# that cannot spell a long option list.
#
# Running it from CI: SAGE's reusable static-analysis workflow takes a `pre-script` input, a bash
# snippet run after setup and before Gradle. An app with SAGE vendored at `sage/` adds:
#
#   pre-script: sage/scripts/check-user-facing-strings.sh --string-id-type AppStringId
#
# See check-user-facing-strings.md for the whole recipe.
#
# bash 3.2 compatible (macOS ships 3.2): no associative arrays, mapfile, or ${var,,}.

set -uo pipefail

src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
# shellcheck source=lib/app.sh
. "$HERE/lib/app.sh"

DEFAULT_INCLUDE=(
  '*/src/main/*.kt'
  '*/src/commonMain/*.kt'
  '*/src/androidMain/*.kt'
  '*/src/jvmMain/*.kt'
  '*/src/jsMain/*.kt'
  '*/src/nativeMain/*.kt'
  '*/src/wasmJsMain/*.kt'
  '*/src/jvmSharedMain/*.kt'
)

DEFAULT_EXCLUDE=(
  'sage/*'
  '*/build/*'
  '*/src/commonTest/*'
  '*/src/test/*'
  '*/src/*Test/*'
  '*/screenshot/*'
  '*/preview/*'
  '*Preview*.kt'
)

INCLUDE=()
EXCLUDE=()
STRING_ID_TYPE=""
LIST_FILES=0

usage() {
  cat >&2 <<'EOF'
usage: scripts/check-user-facing-strings.sh [options]

Fails when a user-facing SAGE event (ShowSnackbar's message, UpdateTitle's title or
subtitle, SnackbarActionDetails' clickActionLabel) is given a string literal.

  --include <glob>         scan files matching this shell glob instead of the defaults;
                           repeatable. A glob may anchor at the root (`sage/*`) or match
                           anywhere (`*/src/main/*.kt`).
  --exclude <glob>         also skip files matching this shell glob; repeatable.
  --string-id-type <name>  the app's string-id type, named in the hint.
  --list-files             print the files that would be scanned, then exit 0.
  -h, --help               print this message.

Environment: CHECK_USER_FACING_STRINGS_INCLUDE and CHECK_USER_FACING_STRINGS_EXCLUDE hold
newline-separated globs, read only when no --include / no --exclude is given.
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --include)  INCLUDE[${#INCLUDE[@]}]="${2:?--include needs a glob}"; shift 2 ;;
    --exclude)  EXCLUDE[${#EXCLUDE[@]}]="${2:?--exclude needs a glob}"; shift 2 ;;
    --string-id-type) STRING_ID_TYPE="${2:?--string-id-type needs a name}"; shift 2 ;;
    --list-files) LIST_FILES=1; shift ;;
    -*) echo "check-user-facing-strings: unknown option: $1" >&2; exit 2 ;;
    *)  echo "check-user-facing-strings: unexpected argument: $1" >&2; exit 2 ;;
  esac
done

if [ "${#INCLUDE[@]}" -eq 0 ] && [ -n "${CHECK_USER_FACING_STRINGS_INCLUDE:-}" ]; then
  while IFS= read -r glob; do
    [ -n "$glob" ] && INCLUDE[${#INCLUDE[@]}]="$glob"
  done <<< "$CHECK_USER_FACING_STRINGS_INCLUDE"
fi
if [ "${#EXCLUDE[@]}" -eq 0 ] && [ -n "${CHECK_USER_FACING_STRINGS_EXCLUDE:-}" ]; then
  while IFS= read -r glob; do
    [ -n "$glob" ] && EXCLUDE[${#EXCLUDE[@]}]="$glob"
  done <<< "$CHECK_USER_FACING_STRINGS_EXCLUDE"
fi
if [ "${#INCLUDE[@]}" -eq 0 ]; then
  INCLUDE=("${DEFAULT_INCLUDE[@]}")
fi
EXCLUDE=("${DEFAULT_EXCLUDE[@]}" "${EXCLUDE[@]+"${EXCLUDE[@]}"}")

APP_ROOT="$(sage_app_root "$HERE")" || {
  echo "check-user-facing-strings: not inside a git repository" >&2
  exit 2
}
cd "$APP_ROOT" || exit 2

# `$1` is the path; the rest are shell globs. Both the bare path and `/path` are tried, so a glob
# may anchor at the repository root (`sage/*`) or match anywhere (`*/src/main/*.kt`).
matches_any() {
  local path="$1" glob
  shift
  for glob in "$@"; do
    # shellcheck disable=SC2254
    case "$path" in $glob) return 0 ;; esac
    # shellcheck disable=SC2254
    case "/$path" in $glob) return 0 ;; esac
  done
  return 1
}

if [ -n "$STRING_ID_TYPE" ]; then
  HINT="add a $STRING_ID_TYPE value in strings-*.xml and resolve it through StringProvider"
else
  HINT="add a string resource (a …StringId value in strings-*.xml) and resolve it through StringProvider"
fi

# One pass per file. `lines[]` holds it whole, because a call's arguments may span lines: after the
# event name's `(` the scanner reads forward until the parentheses balance, stepping over quoted
# strings so a `)` inside a message cannot end the call early. `"` as the first non-blank character
# of the first argument, or `name = "` for a user-text argument, is the violation. Reporting the
# line of the call is what a reviewer opens.
CHECK_AWK='
function report(li, event, desc, call,    snip) {
  snip = call
  gsub(/[\r\n\t]+/, " ", snip)
  gsub(/  +/, " ", snip)
  sub(/^ /, "", snip)
  sub(/ $/, "", snip)
  if (length(snip) > 90) snip = substr(snip, 1, 87) "…"
  printf "%s:%d: %s(%s) — %s is a hardcoded literal; %s\n", FILENAME, li, event, snip, desc, HINT
}

# The argument text of the call whose `(` is at line li, column col: from just after it to the
# matching `)`, crossing line breaks and skipping quoted strings.
function arg_text(li, col,    depth, out, s, ch, k, in_str, esc) {
  depth = 1; out = ""; in_str = 0; esc = 0
  while (li <= n) {
    s = lines[li]
    while (col <= length(s)) {
      ch = substr(s, col, 1)
      if (in_str) {
        out = out ch
        if (esc) esc = 0
        else if (ch == "\\") esc = 1
        else if (ch == "\"") in_str = 0
      } else if (ch == "\"") {
        in_str = 1; out = out ch
      } else if (ch == "(") {
        depth++; out = out ch
      } else if (ch == ")") {
        depth--
        if (depth == 0) return out
        out = out ch
      } else {
        out = out ch
      }
      col++
    }
    out = out "\n"
    li++; col = 1
  }
  return out
}

# Finds the `(` of a call whose event name ends just before column col on line li, allowing the
# `(` to sit on a later line (`ShowSnackbar\n    ("Saved")`), stepping over blank lines and
# full-line comments. Sets LP_LINE and LP_COL to its line and column; returns 1 when found.
function find_lparen(li, col,    j, s, p) {
  j = li
  while (j <= n) {
    s = lines[j]
    p = (j == li) ? col : 1
    while (p <= length(s) && (substr(s, p, 1) == " " || substr(s, p, 1) == "\t")) p++
    if (p > length(s)) { j++; continue }
    if (substr(s, p, 2) == "//") { j++; continue }
    if (substr(s, p, 1) == "(") { LP_LINE = j; LP_COL = p; return 1 }
    return 0
  }
  return 0
}

# Every call to `event` on line li. `desc` is what the first argument is; empty means the event has
# no positional user text. `names` is the space-separated user-text arguments, checked as `name = "`.
function scan(li, line, event, desc, names,    re, from, m, call, flat, parts, k, name, first, j, start, len, after) {
  re = "(^|[^A-Za-z0-9_])" event
  from = 1
  while (from <= length(line)) {
    m = substr(line, from)
    if (!match(m, re)) return
    # gsub/match inside report() and below reset RSTART/RLENGTH, so keep the offsets first.
    start = RSTART; len = RLENGTH
    after = from + start + len - 1
    if (after > length(line) || substr(line, after, 1) !~ /[A-Za-z0-9_]/) {
      if (find_lparen(li, after)) {
        call = arg_text(LP_LINE, LP_COL + 1)
        flat = call
        gsub(/[\r\n\t]+/, " ", flat)
        first = flat
        sub(/^[ ]+/, "", first)

        if (desc != "" && substr(first, 1, 1) == "\"") {
          report(li, event, desc, flat)
        }
        if (names != "") {
          k = split(names, parts, " ")
          for (j = 1; j <= k; j++) {
            name = parts[j]
            if (match(flat, "(^[ ]*|,[ ]*)" name "[ ]*=[ ]*\"")) {
              report(li, event, "the " name " argument", flat)
            }
          }
        }
      }
    }
    from = after
  }
}

{ lines[++n] = $0 }

END {
  for (i = 1; i <= n; i++) {
    line = lines[i]
    trimmed = line
    sub(/^[ \t]+/, "", trimmed)
    if (trimmed ~ /^\/\//) continue

    scan(i, line, "ShowSnackbar", "the snackbar message", "message")
    scan(i, line, "UpdateTitle", "the title", "title subtitle")
    scan(i, line, "SnackbarActionDetails", "", "clickActionLabel")
  }
}
'

scanned=0
violations=0
while IFS= read -r -d '' file; do
  case "$file" in *.kt) ;; *) continue ;; esac
  matches_any "$file" "${EXCLUDE[@]}" && continue
  matches_any "$file" "${INCLUDE[@]}" || continue

  scanned=$((scanned + 1))
  if [ "$LIST_FILES" -eq 1 ]; then
    printf '%s\n' "$file"
    continue
  fi

  hit="$(awk -v HINT="$HINT" "$CHECK_AWK" "$file")"
  if [ -n "$hit" ]; then
    printf '%s\n' "$hit"
    violations=$((violations + $(printf '%s\n' "$hit" | wc -l | tr -d ' ')))
  fi
done < <(git ls-files -z --cached --others --exclude-standard | LC_ALL=C sort -z)

if [ "$LIST_FILES" -eq 1 ]; then
  exit 0
fi

if [ "$violations" -gt 0 ]; then
  echo >&2
  echo "check-user-facing-strings: $violations hardcoded user-facing string(s) in $scanned file(s); see the script's header" >&2
  exit 1
fi

exit 0
