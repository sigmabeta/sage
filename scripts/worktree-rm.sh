#!/usr/bin/env bash
#
# worktree-rm.sh — remove linked worktrees, including ones that contain a submodule.
#
# `git worktree remove` refuses a worktree with a submodule unless it is forced; this removes it with
# --force once it has checked that nothing would be lost, and if git still will not, deletes the
# directory (only while git still lists it as a linked worktree, and after checking everything below
# again) and that worktree's own registration, never another's. Nothing here touches the main checkout's submodules: their configuration lives in the git config that every
# worktree shares, so a submodule command run from a linked worktree can change the main checkout's.
#
# It always refuses (exit 1, nothing deleted), even with --force, a path that is:
#   - the main checkout, a submodule, or anything that is not the top of a linked worktree
#   - the worktree that contains the current directory
#   - locked (`git worktree unlock` it first)
#   - "/", HOME or a directory containing HOME, or one containing the main checkout or another
#     worktree of the repository (remove those first)
# and, unless --force is given, one that has:
#   - uncommitted changes or untracked files (ignored files do not count)
#   - commits that are neither pushed to a remote nor in another local branch
#   - in a submodule: uncommitted or untracked changes (whatever the superproject's `ignore` or
#     `status` settings say), commits on any local branch or HEAD that no remote has, or a stash.
#     Submodules nested in one count too, and so does a submodule whose checkout is gone but whose
#     git dir (commits, stashes) is still among the worktree's own
#   - another git repository below it, which `git status` does not show if it is ignored (it is
#     found by looking for .git); its commits would be lost with the directory
# Any git command that fails while checking is a refusal ("could not check ..."), never "clean".
# Several paths may be given; the ones that pass are removed even if another is refused. Paths may
# contain spaces and be symlinks (the worktree the link points to is removed, not the link).
# The branch is kept.
#
# Usage:
#   worktree-rm.sh [--force] <path> [<path> ...]
#
set -uo pipefail

src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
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

# worktree_paths <main>: every worktree git lists for the repository, as real paths, one per line.
# Fails if git cannot list them.
worktree_paths() {
  local line out
  out="$(git -C "$1" worktree list --porcelain 2>/dev/null)" || return 1
  while IFS= read -r line; do
    case "$line" in
      "worktree "*) wt_physical "${line#worktree }" || printf '%s\n' "${line#worktree }" ;;
    esac
  done <<EOF
$out
EOF
}

# is_locked <main> <real>: whether the worktree at <real> is locked. Fails closed.
is_locked() {
  local admin
  admin="$(wt_admin_dir "$1" "$2")" || return 0
  wt_admin_locked "$admin"
}

# within <outer> <inner>: <inner> is <outer> or lies below it.
within() { case "$2/" in "$1"/*) return 0 ;; *) return 1 ;; esac; }

# forbidden <real> <main>: prints why <real> must never be removed (even with --force), if so.
forbidden() {
  local real="$1" main="$2" home="" p wt
  [ -z "${HOME:-}" ] || home="$(wt_physical "$HOME" || printf %s "$HOME")"
  if [ "$real" = "/" ]; then echo "it is the filesystem root"; return 0; fi
  if [ -n "$home" ] && within "$real" "$home"; then echo "it is HOME or contains HOME"; return 0; fi
  if within "$real" "$main"; then echo "it contains the main checkout"; return 0; fi
  p="$(worktree_paths "$main")" || { echo "could not list the repository's worktrees"; return 0; }
  while IFS= read -r wt; do
    [ -n "$wt" ] && [ "$wt" != "$real" ] || continue
    if within "$real" "$wt"; then echo "it contains another worktree of the repository: $wt"; return 0; fi
  done <<EOF
$p
EOF
  return 1
}

# registered <main> <real>: git lists <real> as a linked worktree of <main> (not as the main one).
registered() {
  local p wt
  [ "$2" != "$1" ] || return 1
  p="$(worktree_paths "$1")" || return 1
  while IFS= read -r wt; do [ "$wt" = "$2" ] && return 0; done <<EOF
$p
EOF
  return 1
}

# nested_repo <real> <submodule paths> <admin dir>: the first .git below <real> that belongs to neither
# a submodule of the worktree nor a submodule nested in one, if any. Fails if the search could not be
# completed. (A nested submodule's .git is a file naming a git dir among the worktree's own.)
nested_repo() {
  local real="$1" subs="$2" admin="$3" s found gd
  set -- -mindepth 1 \( -path "$real/.git"
  while IFS= read -r s; do
    if [ -n "$s" ]; then set -- "$@" -o -path "$real/$s/.git"; fi
  done <<EOF
$subs
EOF
  set -- "$@" \) -prune -o -name .git -print -prune
  found="$(find "$real" "$@" 2>/dev/null)" || return 1
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    if [ -f "$s" ] && gd="$(git -C "$(dirname "$s")" rev-parse --absolute-git-dir 2>/dev/null)" \
        && gd="$(wt_physical "$gd")" && within "$admin/modules" "$gd"; then
      continue
    fi
    printf '%s' "$s"
    return 0
  done <<EOF
$found
EOF
}

# git_dirs <dir>: every git dir at or below <dir>, one per line (a submodule's name may hold slashes, and
# its own submodules are in its modules/). Fails if the search could not be completed.
git_dirs() {
  local found d
  [ -e "$1" ] || return 0
  found="$(find -H "$1" -type d -name objects -print 2>/dev/null)" || return 1
  while IFS= read -r d; do
    d="${d%/objects}"
    if [ -n "$d" ] && [ -d "$d/refs" ] && { [ -e "$d/HEAD" ] || [ -L "$d/HEAD" ]; }; then printf '%s\n' "$d"; fi
  done <<EOF
$found
EOF
}

# unsafe_git_dir <git dir> <label> <real>: prints why deleting the submodule git dir might lose work.
# The work tree is named explicitly because the checkout the git dir is configured with may be gone.
unsafe_git_dir() {
  local n list
  # every local branch and HEAD: a commit on any of them that no remote has would be lost
  if ! n="$(git --git-dir="$1" --work-tree="$3" rev-list --count --branches HEAD --not --remotes 2>/dev/null)" || [ -z "$n" ]; then
    echo "could not check submodule $2 for unpushed commits; pass --force to remove it anyway"
  elif [ "$n" -gt 0 ]; then
    echo "submodule $2 has $n unpushed commit(s) that no remote has (pass --force to discard)"
  fi
  if ! list="$(git --git-dir="$1" --work-tree="$3" stash list 2>/dev/null)"; then
    echo "could not check submodule $2 for stashes; pass --force to remove it anyway"
  elif [ -n "$list" ]; then
    echo "submodule $2 has stashed changes (pass --force to discard)"
  fi
}

# unsafe <real> <main>: prints why removing the worktree might lose work, nothing if it would not.
# Every git command here that fails is a reason: an error is never read as "clean".
unsafe() {
  local real="$1" status tracked untracked br n s links sd list nested admin gd dirs all=""
  if ! status="$(git -C "$real" status --porcelain --ignore-submodules=none --untracked-files=normal 2>/dev/null)"; then
    echo "could not check the working tree status; pass --force to remove it anyway"
  else
    tracked="$(printf '%s\n' "$status" | grep -v '^??' | grep -v '^$')"
    untracked="$(printf '%s\n' "$status" | grep '^??')"
    if [ -n "$tracked" ]; then
      echo "uncommitted changes (pass --force to discard)"
      printf '%s\n' "$tracked" | head -10 | sed 's/^/    /'
    fi
    if [ -n "$untracked" ]; then
      echo "untracked files (pass --force to discard)"
      printf '%s\n' "$untracked" | head -10 | sed 's/^/    /'
    fi
  fi
  br="$(git -C "$real" symbolic-ref -q --short HEAD 2>/dev/null)"
  if [ -n "$br" ]; then
    n="$(git -C "$real" rev-list --count HEAD --not --exclude="$br" --branches --remotes 2>/dev/null)" || n="?"
  else
    n="$(git -C "$real" rev-list --count HEAD --not --branches --remotes 2>/dev/null)" || n="?"
  fi
  if [ "$n" = "?" ] || [ -z "$n" ]; then
    echo "could not check for unpushed commits; pass --force to remove it anyway"
  elif [ "$n" -gt 0 ]; then
    echo "$n unpushed commit(s), in no remote and no other local branch (pass --force to discard)"
  fi
  if ! links="$(wt_gitlinks "$real")"; then
    echo "could not list the submodules; pass --force to remove it anyway"
    links=""
  fi
  if ! admin="$(wt_admin_dir "$2" "$real")"; then
    echo "could not find the worktree's git dir; pass --force to remove it anyway"
    admin=""
  fi
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    [ -e "$real/$s/.git" ] || continue
    sd="$real/$s"
    if ! list="$(git -C "$sd" status --porcelain --ignore-submodules=none --untracked-files=normal 2>/dev/null)"; then
      echo "could not check submodule $s for changes; pass --force to remove it anyway"
    elif [ -n "$list" ]; then
      echo "submodule $s has uncommitted or untracked changes (pass --force to discard)"
      printf '%s\n' "$list" | head -10 | sed 's/^/    /'
    fi
    # normally among the worktree's own (below); a submodule can also keep it in its checkout
    if ! gd="$(git -C "$sd" rev-parse --absolute-git-dir 2>/dev/null)" || ! gd="$(wt_physical "$gd")"; then
      echo "could not find the git dir of submodule $s; pass --force to remove it anyway"
    elif [ -n "$admin" ] && within "$admin/modules" "$gd"; then
      :
    elif ! dirs="$(git_dirs "$gd")" || [ -z "$dirs" ]; then
      echo "could not search submodule $s for git dirs; pass --force to remove it anyway"
    else
      all="$all$dirs"$'\n'
    fi
  done <<EOF
$links
EOF
  # whether or not a checkout of it is present: they all go with the worktree
  if [ -n "$admin" ]; then
    if ! dirs="$(git_dirs "$admin/modules")"; then
      echo "could not search for submodule git dirs; pass --force to remove it anyway"
    else
      all="$all$dirs"
    fi
  fi
  while IFS= read -r gd; do
    [ -n "$gd" ] || continue
    s="${gd#"$admin/modules/"}"
    unsafe_git_dir "$gd" "${s#"$real/"}" "$real"
  done <<EOF
$all
EOF
  if ! nested="$(nested_repo "$real" "$links" "$admin")"; then
    echo "could not search for nested git repositories; pass --force to remove it anyway"
  elif [ -n "$nested" ]; then
    echo "contains another git repository (pass --force to discard): $nested"
  fi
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
  why="$(forbidden "$real" "$main")"
  if [ -n "$why" ]; then
    refuse "$arg" "$why"
    continue
  fi
  if is_locked "$main" "$real"; then
    refuse "$arg" "locked (git worktree unlock it first; --force does not override a lock)"
    continue
  fi
  if [ "$FORCE" != 1 ]; then
    why="$(unsafe "$real" "$main")"
    if [ -n "$why" ]; then
      refuse "$arg" "$why"
      continue
    fi
  fi
  if git -C "$main" worktree remove --force "$real" >/dev/null 2>&1; then
    echo "removed $real"
    continue
  fi
  # git would not remove it. Delete the directory ourselves only if it is still, right now, a
  # registered linked worktree of this repository, and still nothing that must not be deleted: locked,
  # forbidden or (unless --force) holding work that has appeared since the checks above.
  if ! registered "$main" "$real" || [ -n "$(forbidden "$real" "$main")" ]; then
    refuse "$arg" "git would not remove it and it is no longer a registered worktree of $main; left alone"
    continue
  fi
  if ! admin="$(wt_admin_dir "$main" "$real")" || wt_admin_locked "$admin"; then
    refuse "$arg" "git would not remove it and it is locked now; left alone"
    continue
  fi
  if [ "$FORCE" != 1 ]; then
    why="$(unsafe "$real" "$main")"
    if [ -n "$why" ]; then
      refuse "$arg" "git would not remove it, and $why"
      continue
    fi
  fi
  rm -rf -- "$real"
  if [ -e "$real" ]; then
    echo "FAILED $real" >&2
    rc=1
  elif ! wt_forget "$main" "$admin" "$real"; then
    echo "FAILED $real: the directory is deleted, but its registration $admin is not" >&2
    rc=1
  else
    echo "removed $real (deleted directly, with its registration)"
  fi
done <<EOF
$PATHS
EOF
exit "$rc"
