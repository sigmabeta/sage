#!/usr/bin/env bash
#
# app.sh — how a SAGE developer script finds the app it serves and that app's defaults. Sourced,
# never executed. Runs under bash 3.2 and bash 5. See scripts/README.md for the app-side layout.
#
# A script finds its own directory first (following symlinks, so an app may link
# scripts/dev/<name>.sh to sage/scripts/<name>.sh), then sources this file:
#
#   src="${BASH_SOURCE[0]}"
#   while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
#   HERE="$(cd "$(dirname "$src")" && pwd -P)"
#   . "$HERE/lib/app.sh"

# The app's config file, relative to the app root.
SAGE_CONF_FILE=".sage/scripts.conf"

# The keys the config file may set. Anything else is reported as a typo.
SAGE_CONF_KEYS="WORKTREE_SUBMODULES WORKTREE_BRANCH_PREFIX HYGIENE_CHECKS HYGIENE_STRAY HYGIENE_ALL"

# sage_app_root <script dir>: the root of the app checkout the script serves, as a real path.
#   - the toplevel of the current directory's checkout;
#   - but when that is the SAGE checkout the script lives in and SAGE is a submodule there (the
#     script was run from inside the app's sage/), or the current directory is in no checkout at all,
#     the superproject of the script's SAGE checkout.
# Fails if there is neither. In SAGE's own checkout (no superproject) it is the current toplevel.
sage_app_root() {
  local sage="" super="" top=""
  if sage="$(git -C "$1" rev-parse --show-toplevel 2>/dev/null)" && [ -n "$sage" ]; then
    sage="$(cd "$sage" 2>/dev/null && pwd -P)" || sage=""
  fi
  if [ -n "$sage" ]; then
    super="$(git -C "$sage" rev-parse --show-superproject-working-tree 2>/dev/null)" || super=""
  fi
  if top="$(git rev-parse --show-toplevel 2>/dev/null)" && [ -n "$top" ]; then
    top="$(cd "$top" 2>/dev/null && pwd -P)" || top=""
  fi
  if [ -n "$top" ] && { [ -z "$super" ] || [ "$top" != "$sage" ]; }; then
    printf '%s\n' "$top"
    return 0
  fi
  [ -n "$super" ] || return 1
  (cd "$super" 2>/dev/null && pwd -P)
}

# sage_conf_parse <file> <allowed-keys> <var-prefix> <strict>: reads a read-not-sourced config file
# into <var-prefix><KEY> variables. Every allowed key is reset to empty first, even when the file is
# absent, so a key the file does not set is empty. A missing file is not an error; the caller
# validates anything required.
#
# The file is read, not executed: KEY=value lines (a value may be wrapped in '...' or "..."), blank
# lines and # comments. No expansion, no commands, so `$HOME` stays literally `$HOME`. A `#` preceded
# by whitespace and outside quotes starts a comment in an unquoted value; a quoted value keeps its
# content and may be followed by a comment. Leading blanks in an unquoted value are kept; trailing
# blanks left by a stripped comment are trimmed.
#
# strict=0: an unknown key is a warning and a line that is not KEY=value is an error (returns 1
# after collecting every line's problem, as scripts.conf has always behaved).
# strict=1: an unknown key and a malformed line are errors. A malformed line's message names the
# file and line and never echoes the line (it could contain a secret); returns 1 at the first
# problem.
sage_conf_parse() {
  local file="$1" keys="$2" prefix="$3" strict="$4"
  local k line n=0 key val inner closed rest tail rc=0
  set -f
  for k in $keys; do printf -v "${prefix}${k}" '%s' ""; done
  set +f
  [ -f "$file" ] || return 0
  while IFS= read -r line || [ -n "$line" ]; do
    n=$((n + 1))
    line="${line%$'\r'}"
    # trim leading and trailing blanks
    line="${line#"${line%%[![:space:]]*}"}"
    line="${line%"${line##*[![:space:]]}"}"
    case "$line" in ""|"#"*) continue ;; esac
    case "$line" in
      [A-Za-z_]*=*) ;;
      *)
        if [ "$strict" = 1 ]; then
          echo "error: $file:$n: malformed line (expected KEY=value)" >&2
          return 1
        fi
        echo "error: $file:$n: not KEY=value: $line" >&2
        rc=1
        continue ;;
    esac
    key="${line%%=*}"
    val="${line#*=}"
    case "$key" in
      *[!A-Za-z0-9_]*)
        if [ "$strict" = 1 ]; then
          echo "error: $file:$n: malformed line (expected KEY=value)" >&2
          return 1
        fi
        echo "error: $file:$n: not KEY=value: $line" >&2
        rc=1
        continue ;;
    esac
    # Strip a trailing comment: a # preceded by whitespace and outside quotes.
    # A quoted value case is detected by its leading quote; anything after the
    # closing quote and before a whitespace-then-# may be a comment.  An
    # unquoted value's comment starts at the first whitespace-then-#, or at a
    # leading # (an empty value plus a comment).
    case "$val" in
      \"*)
        # Double-quoted.  Find the closing quote; the text after it may hold a comment.
        inner="${val#\"}"
        closed="${inner%%\"*}"
        rest="${inner#"$closed"}"
        rest="${rest#\"}"
        if [ "$rest" != "$inner" ]; then
          # A closing " was found.  Strip trailing whitespace; if what follows is
          # a # it is a comment and the value keeps only the quoted part.
          tail="${rest#"${rest%%[![:space:]]*}"}"
          case "$tail" in \#*) val="\"$closed\"" ;; esac
        fi
        ;;
      \'*)
        inner="${val#\'}"
        closed="${inner%%\'*}"
        rest="${inner#"$closed"}"
        rest="${rest#\'}"
        if [ "$rest" != "$inner" ]; then
          tail="${rest#"${rest%%[![:space:]]*}"}"
          case "$tail" in \#*) val="'$closed'" ;; esac
        fi
        ;;
      *)
        # Unquoted: strip from the first # that is preceded by whitespace, or a leading #.
        case "$val" in
          "#"*) val="" ;;
          *" #"*) val="${val%% #*}" ;;
          *$'\t#'*) val="${val%%$'\t'#*}" ;;
        esac
        # Trim trailing blanks that the comment left behind.
        val="${val%"${val##*[![:space:]]}"}"
        ;;
    esac
    case "$val" in
      \"*\") val="${val#\"}"; val="${val%\"}" ;;
      \'*\') val="${val#\'}"; val="${val%\'}" ;;
    esac
    case " $keys " in
      *" $key "*) printf -v "${prefix}${key}" '%s' "$val" ;;
      *)
        if [ "$strict" = 1 ]; then
          echo "error: $file:$n: unknown key $key (known: $keys)" >&2
          return 1
        fi
        echo "warning: $file:$n: unknown key $key (known: $keys)" >&2 ;;
    esac
  done <"$file"
  return "$rc"
}

# sage_conf_load <dir>: reads <toplevel of dir>/.sage/scripts.conf, if there is one, into SAGE_CONF_<KEY>
# variables. Every SAGE_CONF_<KEY> is reset first, so a key the file does not set is empty.
#
# The file is read, not executed: KEY=value lines (a value may be wrapped in '...' or "..."), blank lines
# and # comments. No expansion, no commands, so `$HOME` stays literally `$HOME`. An unknown key is a
# warning; a line that is not KEY=value is an error (returns 1, after saying where).
sage_conf_load() {
  local top k
  top="$(git -C "$1" rev-parse --show-toplevel 2>/dev/null)" || {
    set -f
    for k in $SAGE_CONF_KEYS; do printf -v "SAGE_CONF_$k" '%s' ""; done
    set +f
    return 0
  }
  sage_conf_parse "$top/$SAGE_CONF_FILE" "$SAGE_CONF_KEYS" "SAGE_CONF_" 0
}

# sage_init_hint <submodule path> [<checkout>]: the line that says how to initialise a submodule.
sage_init_hint() {
  if [ -n "${2:-}" ]; then
    printf '       run (in %s): git submodule update --init %s\n' "$2" "$1"
  else
    printf '       run: git submodule update --init %s\n' "$1"
  fi
}
