#!/usr/bin/env bash
#
# worktree-rm.sh — remove linked worktrees, including ones that contain a submodule.
#
# `git worktree remove` refuses a worktree with a submodule unless it is forced; this removes it with
# --force once it has checked that nothing would be lost, and if git still will not, deletes the
# directory and prunes the registration. Nothing here touches the main checkout's submodules: their
# configuration lives in the git config that every worktree shares, so a submodule command run from
# a linked worktree can change the main checkout's.
#
# It refuses (exit 1, nothing deleted) a path that is:
#   - the main checkout, or a submodule, or anything that is not the top of a linked worktree
#   - the worktree that contains the current directory
#   - locked (`git worktree unlock` it first; --force does not override a lock)
# and, unless --force is given, one that has:
#   - uncommitted changes or untracked files (ignored files do not count)
#   - commits that are neither pushed to a remote nor in another local branch
#   - submodule commits that no remote has
# Several paths may be given; the ones that pass are removed even if another is refused. Paths may
# contain spaces and be symlinks (the worktree the link points to is removed, not the link).
# The branch is kept.
#
# Usage:
#   worktree-rm.sh [--force] <path> [<path> ...]
#
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=worktree-lib.sh
. "$HERE/worktree-lib.sh"

FORCE=0
PATHS=""

usage() { wt_usage "${BASH_SOURCE[0]}"; }

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --force) FORCE=1; shift ;;
    -*) echo "unknown option: $1" >&2; exit 2 ;;
    *) PATHS="$PATHS$1"$'\n'; shift ;;
  esac
done
if [ -z "$PATHS" ]; then usage >&2; exit 2; fi

CWD="$(pwd -P)"
rc=0

refuse() { echo "refuse $1: $2" >&2; rc=1; }

# is_locked <main> <real>: whether git lists the worktree at <real> as locked.
is_locked() {
  local line cur="" locked=0
  while IFS= read -r line; do
    case "$line" in
      "worktree "*) cur="$(wt_physical "${line#worktree }")" ;;
      locked|"locked "*) [ "$cur" = "$2" ] && locked=1 ;;
    esac
  done <<EOF
$(git -C "$1" worktree list --porcelain 2>/dev/null)
EOF
  [ "$locked" = 1 ]
}

# unsafe <real>: prints why removing the worktree would lose work; succeeds if it would.
unsafe() {
  local real="$1" status tracked untracked br n s found=1
  status="$(git -C "$real" status --porcelain 2>/dev/null)"
  tracked="$(printf '%s\n' "$status" | grep -v '^??' | grep -v '^$')"
  untracked="$(printf '%s\n' "$status" | grep '^??')"
  if [ -n "$tracked" ]; then
    echo "uncommitted changes (pass --force to discard)"
    printf '%s\n' "$tracked" | head -10 | sed 's/^/    /'
    found=0
  fi
  if [ -n "$untracked" ]; then
    echo "untracked files (pass --force to discard)"
    printf '%s\n' "$untracked" | head -10 | sed 's/^/    /'
    found=0
  fi
  br="$(git -C "$real" symbolic-ref -q --short HEAD 2>/dev/null)"
  if [ -n "$br" ]; then
    n="$(git -C "$real" rev-list --count HEAD --not --exclude="$br" --branches --remotes 2>/dev/null)"
  else
    n="$(git -C "$real" rev-list --count HEAD --not --branches --remotes 2>/dev/null)"
  fi
  if [ "${n:-0}" -gt 0 ]; then
    echo "$n unpushed commit(s), in no remote and no other local branch (pass --force to discard)"
    found=0
  fi
  while IFS= read -r s; do
    [ -n "$s" ] && [ -e "$real/$s/.git" ] || continue
    n="$(git -C "$real/$s" rev-list --count HEAD --not --remotes 2>/dev/null)"
    if [ "${n:-0}" -gt 0 ]; then
      echo "submodule $s has $n unpushed commit(s) that no remote has (pass --force to discard)"
      found=0
    fi
  done <<EOF
$(wt_gitlinks "$real")
EOF
  return "$found"
}

while IFS= read -r arg; do
  [ -n "$arg" ] || continue
  if [ ! -d "$arg" ]; then refuse "$arg" "no such directory"; continue; fi
  real="$(wt_physical "$arg")"
  top="$(wt_toplevel "$real")"
  if [ -z "$top" ] || [ "$top" != "$real" ]; then
    refuse "$arg" "not a linked worktree (it is not the top of a git working tree)"
    continue
  fi
  if [ -n "$(git -C "$real" rev-parse --show-superproject-working-tree 2>/dev/null)" ]; then
    refuse "$arg" "not a linked worktree (it is a submodule)"
    continue
  fi
  main="$(wt_main "$real")"
  if [ -z "$main" ] || [ "$main" = "$real" ]; then
    refuse "$arg" "it is the main checkout"
    continue
  fi
  case "$CWD/" in
    "$real"/*) refuse "$arg" "it contains the current directory (move out of it first)"; continue ;;
  esac
  if is_locked "$main" "$real"; then
    refuse "$arg" "locked (git worktree unlock it first; --force does not override a lock)"
    continue
  fi
  if [ "$FORCE" != 1 ]; then
    why="$(unsafe "$real")"
    if [ -n "$why" ]; then
      refuse "$arg" "$why"
      continue
    fi
  fi
  if git -C "$main" worktree remove --force "$real" >/dev/null 2>&1; then
    echo "removed $real"
  else
    rm -rf "$real"
    git -C "$main" worktree prune
    if [ -e "$real" ]; then
      echo "FAILED $real" >&2
      rc=1
    else
      echo "removed $real (deleted directly; registration pruned)"
    fi
  fi
done <<EOF
$PATHS
EOF
exit "$rc"
