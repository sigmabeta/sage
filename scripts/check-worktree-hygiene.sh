#!/usr/bin/env bash
#
# check-worktree-hygiene.sh — pre-merge and pre-handoff checks for a checkout and its siblings.
#
# Checks (select with --checks; the default is all of them):
#   stash      the stash is empty. It is shared by every linked worktree, so one agent's stash can be
#              popped by another and transplant a foreign change. (--allow-stash skips this check.)
#   clean      the working tree has no changes and no untracked files; a detached HEAD is a warning.
#   submodule  each initialised submodule matches the commit recorded for it, and that commit is on a
#              remote branch (otherwise a CI checkout would fail). An uninitialised one is a warning.
#   stray      none of the directories named with --stray exists in a linked worktree (an app uses
#              this for a legacy per-checkout scratch directory that belongs only in the main checkout).
#
# Usage:
#   check-worktree-hygiene.sh [options] [dir]
#
# Options:
#   --all              check every worktree of the repository, not just one
#   --checks <list>    comma-separated subset of: stash,clean,submodule,stray
#   --allow-stash      do not fail on a non-empty stash
#   --stray <name>     directory name that must not exist in a linked worktree; repeatable
#   --submodule <path> check only this submodule; repeatable (default: every submodule)
#   --repo <dir>       the checkout to check when no dir is given (default: the app's, see below)
#   --worktree <dir>   the same as giving dir
#
# dir defaults to the top of the app checkout the script serves: the current directory's, or the
# app whose sage/ the script is in when it runs from inside sage/ or from outside any checkout.
# The app's .sage/scripts.conf (scripts/README.md) sets defaults that options win over:
# HYGIENE_CHECKS for --checks, HYGIENE_STRAY for --stray, WORKTREE_SUBMODULES for --submodule, and
# HYGIENE_ALL=1 for --all when no dir is given (a dir narrows the check to that one worktree).
#
# Exit 0 when everything passes, 1 on any failure, 2 on a usage error (an unknown check name
# included). A git command that fails fails its check, and so does a worktree that git lists but
# whose directory is missing.
#
set -uo pipefail

src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
# shellcheck source=lib/app.sh
. "$HERE/lib/app.sh"
# shellcheck source=worktree-lib.sh
. "$HERE/worktree-lib.sh"

ALL=""
CHECKS=""
ALLOW_STASH=0
STRAYS=""
SUBS=""
REPO=""
DIR=""

usage() { wt_usage "${BASH_SOURCE[0]}"; }

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --all) ALL=1; shift ;;
    --checks) CHECKS="${2:?--checks needs a value}"; shift 2 ;;
    --allow-stash) ALLOW_STASH=1; shift ;;
    --stray) STRAYS="$STRAYS${2:?--stray needs a value}"$'\n'; shift 2 ;;
    --submodule) SUBS="$SUBS${2:?--submodule needs a value}"$'\n'; shift 2 ;;
    --repo) REPO="${2:?--repo needs a value}"; shift 2 ;;
    --worktree)
      if [ -n "$DIR" ]; then echo "unexpected argument: --worktree $2" >&2; exit 2; fi
      DIR="${2:?--worktree needs a value}"; shift 2 ;;
    -*) echo "unknown option: $1" >&2; exit 2 ;;
    *) if [ -z "$DIR" ]; then DIR="$1"; else echo "unexpected argument: $1" >&2; exit 2; fi; shift ;;
  esac
done

# The app's defaults, from the checkout that is checked; an option given above wins over each.
CONF_FROM="${DIR:-${REPO:-$(sage_app_root "$HERE" || printf '%s' "$PWD")}}"
if [ -d "$CONF_FROM" ]; then sage_conf_load "$CONF_FROM" || exit 2; else sage_conf_load /nonexistent; fi
if [ -z "$CHECKS" ]; then CHECKS="${SAGE_CONF_HYGIENE_CHECKS:-stash,clean,submodule,stray}"; fi
if [ -z "$STRAYS" ]; then
  set -f
  for s in $SAGE_CONF_HYGIENE_STRAY; do STRAYS="$STRAYS$s"$'\n'; done
  set +f
fi
if [ -z "$SUBS" ]; then
  set -f
  for s in $SAGE_CONF_WORKTREE_SUBMODULES; do SUBS="$SUBS$s"$'\n'; done
  set +f
fi
if [ -z "$ALL" ]; then
  if [ -z "$DIR" ] && [ "$SAGE_CONF_HYGIENE_ALL" = 1 ]; then ALL=1; else ALL=0; fi
fi

rest="$CHECKS,"
while [ -n "$rest" ]; do
  case "${rest%%,*}" in
    stash|clean|submodule|stray) ;;
    *) echo "unknown check in --checks: '${rest%%,*}' (know: stash,clean,submodule,stray)" >&2; exit 2 ;;
  esac
  rest="${rest#*,}"
done

DIR="${DIR:-$CONF_FROM}"
if [ ! -d "$DIR" ]; then echo "no such directory: $DIR" >&2; exit 2; fi
if ! git -C "$DIR" rev-parse --git-dir >/dev/null 2>&1; then echo "not a git worktree: $DIR" >&2; exit 2; fi
DIR="$(wt_toplevel "$DIR")" || { echo "not a git worktree: $DIR" >&2; exit 2; }
MAIN="$(wt_main "$DIR")"

if [ -t 1 ]; then R=$'\e[31m'; G=$'\e[32m'; Y=$'\e[33m'; Z=$'\e[0m'; else R= G= Y= Z=; fi
fail=0
bad() { printf '%sFAIL%s %s\n' "$R" "$Z" "$1"; fail=1; }
warn() { printf '%sWARN%s %s\n' "$Y" "$Z" "$1"; }
ok() { printf '%sPASS%s %s\n' "$G" "$Z" "$1"; }

wants() { case ",$CHECKS," in *",$1,"*) return 0 ;; *) return 1 ;; esac; }

check_stash() {
  local stash
  if ! stash="$(git -C "$1" stash list 2>/dev/null)"; then
    bad "could not check for stash entries"
  elif [ -n "$stash" ]; then
    bad "git stash is not empty — the stash is shared across linked worktrees; drop or pop it first"
    printf '%s\n' "$stash" | sed 's/^/       /'
  else
    ok "no stash entries"
  fi
}

check_clean() {
  local status rc
  if ! status="$(git -C "$1" status --porcelain 2>/dev/null)"; then
    bad "could not check the working tree status"
  elif [ -n "$status" ]; then
    bad "working tree is dirty"
    printf '%s\n' "$status" | head -20 | sed 's/^/       /'
  else
    ok "working tree clean"
  fi
  git -C "$1" symbolic-ref -q HEAD >/dev/null 2>&1
  rc=$?
  case "$rc" in
    0) ;;
    1) warn "detached HEAD — check out the ticket branch before committing" ;;
    *) bad "could not check which branch is checked out" ;;
  esac
}

check_submodules() {
  local d="$1" subs="$SUBS" s st pin on
  if [ -z "$subs" ] && ! subs="$(wt_gitlinks "$d")"; then
    bad "could not list the submodules"
    return 0
  fi
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    if [ ! -e "$d/$s/.git" ]; then
      warn "submodule $s not initialised"
      sage_init_hint "$s" "$d"
      continue
    fi
    if ! st="$(git -C "$d" submodule status -- "$s" 2>/dev/null)" || [ -z "$st" ]; then
      bad "could not check the status of submodule $s"
      continue
    fi
    case "$st" in
      "-"*|"+"*|"U"*) bad "submodule $s is uninitialised, out of date, or conflicted" ;;
      *) ok "submodule $s matches the commit recorded for it" ;;
    esac
    if ! pin="$(wt_pin "$d" "$s")"; then
      bad "could not read the commit recorded for submodule $s"
    elif [ -n "$pin" ]; then
      if ! on="$(git -C "$d/$s" branch -r --contains "$pin" 2>/dev/null)"; then
        bad "$s: could not check whether the pinned submodule commit ${pin:0:8} is on a remote branch"
      elif [ -n "$on" ]; then
        ok "$s: pinned submodule commit is on a remote branch"
      else
        bad "$s: pinned submodule commit ${pin:0:8} is not on any remote branch — a CI checkout would fail"
      fi
    fi
  done <<EOF
$subs
EOF
}

check_stray() {
  local d="$1" name
  [ -n "$STRAYS" ] || return 0
  if [ -z "$MAIN" ]; then bad "could not find the main checkout"; return 0; fi
  [ "$d" != "$MAIN" ] || return 0
  while IFS= read -r name; do
    [ -n "$name" ] || continue
    if [ -d "$d/$name" ]; then
      bad "stray $name copy in worktree: $d/$name"
      echo "       edit it only by absolute path in the main checkout: $MAIN"
    fi
  done <<EOF
$STRAYS
EOF
}

if [ "$ALL" = 1 ]; then
  if ! DIRS="$(git -C "$DIR" worktree list --porcelain 2>/dev/null | sed -n 's/^worktree //p')"; then
    bad "could not list the worktrees"
    DIRS=""
  fi
else
  DIRS="$DIR"
fi

if wants stash && [ "$ALLOW_STASH" = 0 ]; then check_stash "$DIR"; fi

while IFS= read -r d; do
  [ -n "$d" ] || continue
  echo
  echo "worktree: $d"
  if [ ! -d "$d" ]; then bad "the directory is missing, but git still lists the worktree"; continue; fi
  echo "branch:   $(git -C "$d" rev-parse --abbrev-ref HEAD 2>/dev/null)"
  if wants clean; then check_clean "$d"; fi
  if wants submodule; then check_submodules "$d"; fi
  if wants stray; then check_stray "$d"; fi
done <<EOF
$DIRS
EOF

echo
if [ "$fail" = 0 ]; then echo "hygiene: OK"; else echo "hygiene: FAILED"; fi
exit "$fail"
