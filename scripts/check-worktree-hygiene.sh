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
#   --repo <dir>       the checkout to check when no dir is given (default: the current one)
#
# dir defaults to the top of the current checkout. Exit 0 when everything passes, 1 on any
# failure, 2 on a usage error.
#
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=worktree-lib.sh
. "$HERE/worktree-lib.sh"

ALL=0
CHECKS="stash,clean,submodule,stray"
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
    -*) echo "unknown option: $1" >&2; exit 2 ;;
    *) if [ -z "$DIR" ]; then DIR="$1"; else echo "unexpected argument: $1" >&2; exit 2; fi; shift ;;
  esac
done

DIR="${DIR:-${REPO:-$PWD}}"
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
  stash="$(git -C "$1" stash list 2>/dev/null || true)"
  if [ -n "$stash" ]; then
    bad "git stash is not empty — the stash is shared across linked worktrees; drop or pop it first"
    printf '%s\n' "$stash" | sed 's/^/       /'
  else
    ok "no stash entries"
  fi
}

check_clean() {
  local status branch
  status="$(git -C "$1" status --porcelain 2>/dev/null || true)"
  if [ -n "$status" ]; then
    bad "working tree is dirty"
    printf '%s\n' "$status" | head -20 | sed 's/^/       /'
  else
    ok "working tree clean"
  fi
  branch="$(git -C "$1" rev-parse --abbrev-ref HEAD 2>/dev/null)"
  if [ "$branch" = "HEAD" ]; then warn "detached HEAD — check out the ticket branch before committing"; fi
}

check_submodules() {
  local d="$1" subs="$SUBS" s st pin on
  [ -n "$subs" ] || subs="$(wt_gitlinks "$d")"
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    if [ ! -e "$d/$s/.git" ]; then warn "submodule $s not initialised"; continue; fi
    st="$(git -C "$d" submodule status -- "$s" 2>/dev/null | cut -c1)"
    case "$st" in
      "-"|"+"|"U") bad "submodule $s is uninitialised, out of date, or conflicted" ;;
      *) ok "submodule $s matches the commit recorded for it" ;;
    esac
    pin="$(wt_pin "$d" "$s")"
    if [ -n "$pin" ]; then
      on="$(git -C "$d/$s" branch -r --contains "$pin" 2>/dev/null)"
      if [ -n "$on" ]; then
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
  DIRS="$(git -C "$DIR" worktree list --porcelain 2>/dev/null | sed -n 's/^worktree //p')"
else
  DIRS="$DIR"
fi

if wants stash && [ "$ALLOW_STASH" = 0 ]; then check_stash "$DIR"; fi

while IFS= read -r d; do
  [ -n "$d" ] || continue
  echo
  echo "worktree: $d"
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
