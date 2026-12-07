#!/usr/bin/env bash
#
# worktree-add.sh — create a build-ready worktree for a ticket or chore branch.
#
# Unlike a bare `git worktree add`, this copies untracked per-machine files from the main checkout
# (local.properties, plus any --copy) and populates each submodule as a reference clone of the main
# checkout's own: the new worktree borrows its objects instead of fetching them again, and is left at
# the commit the base ref pins. The submodule is cloned directly, so the git config shared by every
# worktree (.git/config) is never written. If anything fails, nothing is left behind: no directory,
# no registration, and no branch that this run created. (The branch is made once the checkout has
# succeeded, so a post-checkout hook of the new worktree runs with HEAD detached at the base.)
#
# Usage:
#   worktree-add.sh <name> [base-ref] [options]
#
# Options:
#   --branch <branch>        branch to create, or to check out if it exists (default <prefix><name>)
#   --branch-prefix <p>      prefix for the default branch name (default: env WORKTREE_BRANCH_PREFIX,
#                            then the app's WORKTREE_BRANCH_PREFIX, then worktree/)
#   --dir <path>             where to put the worktree (default $WORKTREE_BASE/<name>, where
#                            WORKTREE_BASE defaults to <main checkout>-worktrees)
#   --copy <file>            also copy this file from the main checkout; repeatable
#   --submodule <path>       populate only this submodule; repeatable (default: the app's
#                            WORKTREE_SUBMODULES, else every submodule)
#   --no-submodule           leave submodules empty
#   --repo <dir>             act on the checkout in <dir> instead of the app's (see below)
#
# The checkout is the app the script serves: the current directory's, or the app whose sage/ the
# script is in when it runs from inside sage/ or from outside any checkout. App defaults come from
# that checkout's .sage/scripts.conf (scripts/README.md); options win over it.
# base-ref defaults to HEAD of that checkout. Run it from the main checkout or from any linked
# worktree; files are copied from, and submodules borrowed from, the main checkout.
#
set -uo pipefail

src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
# shellcheck source=lib/app.sh
. "$HERE/lib/app.sh"
# shellcheck source=worktree-lib.sh
. "$HERE/worktree-lib.sh"

NAME=""
BASE=""
BRANCH=""
PREFIX=""
PREFIX_SET=0
DIR=""
REPO=""
COPY="local.properties"
SUBS=""
SUBMODULE=1

usage() { wt_usage "${BASH_SOURCE[0]}"; }

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --branch) BRANCH="${2:?--branch needs a value}"; shift 2 ;;
    --branch-prefix) PREFIX="${2?--branch-prefix needs a value}"; PREFIX_SET=1; shift 2 ;;
    --dir) DIR="${2:?--dir needs a value}"; shift 2 ;;
    --copy) COPY="$COPY"$'\n'"${2:?--copy needs a value}"; shift 2 ;;
    --submodule) SUBS="$SUBS${2:?--submodule needs a value}"$'\n'; shift 2 ;;
    --no-submodule) SUBMODULE=0; shift ;;
    --repo) REPO="${2:?--repo needs a value}"; shift 2 ;;
    -*) echo "unknown option: $1" >&2; exit 2 ;;
    *)
      if [ -z "$NAME" ]; then NAME="$1"
      elif [ -z "$BASE" ]; then BASE="$1"
      else echo "unexpected argument: $1" >&2; exit 2
      fi
      shift ;;
  esac
done

if [ -z "$NAME" ]; then usage >&2; exit 2; fi

HERE_DIR="${REPO:-$(sage_app_root "$HERE" || printf '%s' "$PWD")}"
MAIN="$(wt_main "$HERE_DIR")"
if [ -z "$MAIN" ]; then echo "not inside a git repository: $HERE_DIR" >&2; exit 2; fi
sage_conf_load "$HERE_DIR" || exit 2
if [ "$PREFIX_SET" = 0 ]; then
  if [ -n "${WORKTREE_BRANCH_PREFIX:-}" ]; then PREFIX="$WORKTREE_BRANCH_PREFIX"
  elif [ -n "$SAGE_CONF_WORKTREE_BRANCH_PREFIX" ]; then PREFIX="$SAGE_CONF_WORKTREE_BRANCH_PREFIX"
  else PREFIX="worktree/"
  fi
fi
if [ -z "$SUBS" ] && [ -n "$SAGE_CONF_WORKTREE_SUBMODULES" ]; then
  set -f
  for s in $SAGE_CONF_WORKTREE_SUBMODULES; do SUBS="$SUBS$s"$'\n'; done
  set +f
fi
BASE_SHA="$(git -C "$HERE_DIR" rev-parse --verify --quiet "${BASE:-HEAD}^{commit}")" \
  || { echo "unknown base ref: ${BASE:-HEAD}" >&2; exit 2; }
BRANCH="${BRANCH:-$PREFIX$NAME}"
if [ "$(git check-ref-format --branch "$BRANCH" 2>/dev/null)" != "$BRANCH" ]; then
  echo "not a valid branch name: $BRANCH" >&2
  exit 2
fi
if [ -z "$DIR" ]; then
  DIR="${WORKTREE_BASE:-$MAIN-worktrees}/$NAME"
fi
case "$DIR" in /*) ;; *) DIR="$PWD/$DIR" ;; esac

if [ -e "$DIR" ] || [ -L "$DIR" ]; then echo "refusing to reuse existing path: $DIR" >&2; exit 2; fi

# The topmost directory this run will have to create: what is removed if it fails.
TOP=""
p="$DIR"
while [ ! -e "$p" ] && [ ! -L "$p" ] && [ "$p" != "/" ] && [ "$p" != "." ]; do
  TOP="$p"
  p="$(dirname "$p")"
done

BRANCH_CREATED=0   # set only once this run has created the branch: the branch is then ours
OWN_DIR=0          # likewise for the directory
DONE=0
# On failure remove only what this run made. The worktree directory goes, with its own registration
# and no other; the directories it had to create above it go only while they are empty, so another add
# that has since put its worktree under the same new base directory keeps it. The branch is deleted
# only if it still points at the commit this run created it at (update-ref checks that atomically).
# A worktree that someone has locked in the meantime is left alone.
cleanup() {
  local admin
  [ "$DONE" = 1 ] && return 0
  if [ "$OWN_DIR" = 1 ]; then
    admin="$(wt_admin_dir "$MAIN" "$DIR")" || admin=""
    if [ -n "$admin" ] && wt_admin_locked "$admin"; then
      echo "worktree-add failed; $DIR is locked, so it is left as it is" >&2
      return 0
    fi
    echo "worktree-add failed; removing what it created" >&2
    rm -rf -- "$DIR"
    wt_forget "$MAIN" "$admin" "$DIR" || echo "could not remove the registration $admin" >&2
  else
    echo "worktree-add failed; removing what it created" >&2
  fi
  if [ -n "$TOP" ]; then
    p="$(dirname "$DIR")"
    while :; do
      case "$p/" in "$TOP"/*) ;; *) break ;; esac
      rmdir "$p" 2>/dev/null || break
      p="$(dirname "$p")"
    done
  fi
  if [ "$BRANCH_CREATED" = 1 ]; then git -C "$MAIN" update-ref -d "refs/heads/$BRANCH" "$BASE_SHA" >/dev/null 2>&1; fi
  return 0
}
trap cleanup EXIT
trap 'exit 130' INT TERM

fail() { echo "$1" >&2; exit 1; }

mkdir -p "$(dirname "$DIR")" || fail "cannot create $(dirname "$DIR")"

# `git worktree add` can fail after it has made the directory and the registration (a post-checkout
# hook, a filter). mkdir settles whose directory it is before that: it fails if anyone else made it.
mkdir "$DIR" || fail "cannot create $DIR"
OWN_DIR=1
if git -C "$MAIN" show-ref --verify --quiet "refs/heads/$BRANCH"; then
  echo "branch $BRANCH already exists; checking it out in the new worktree" >&2
  git -C "$MAIN" worktree add -q "$DIR" "$BRANCH" || fail "git worktree add failed"
else
  git -C "$MAIN" worktree add -q --detach "$DIR" "$BASE_SHA" || fail "git worktree add failed"
  # The empty old value makes this fail, atomically, if the branch exists by now.
  git -C "$MAIN" update-ref --create-reflog -m "branch: Created from $BASE_SHA" "refs/heads/$BRANCH" "$BASE_SHA" "" \
    || fail "cannot create the branch $BRANCH"
  BRANCH_CREATED=1
  git -C "$DIR" symbolic-ref HEAD "refs/heads/$BRANCH" || fail "cannot check out the branch $BRANCH"
fi

while IFS= read -r f; do
  [ -n "$f" ] || continue
  if [ -e "$MAIN/$f" ]; then
    mkdir -p "$(dirname "$DIR/$f")" && cp -p "$MAIN/$f" "$DIR/$f" || fail "cannot copy $f"
  else
    echo "warning: $f is missing in the main checkout; not copied" >&2
  fi
done <<EOF
$COPY
EOF

if [ "$SUBMODULE" = 1 ]; then
  [ -n "$SUBS" ] || SUBS="$(wt_gitlinks "$DIR")"
  GITDIR="$(git -C "$DIR" rev-parse --absolute-git-dir)" || fail "cannot find the new worktree's git dir"
  while IFS= read -r s; do
    [ -n "$s" ] || continue
    pin="$(wt_pin "$DIR" "$s")"
    if [ -z "$pin" ]; then echo "warning: $s is not a submodule at $BASE_SHA; skipped" >&2; continue; fi
    ref="$MAIN/$s"
    [ -e "$ref/.git" ] || fail "submodule $s is not initialised in the main checkout ($MAIN)"$'\n'"$(sage_init_hint "$s" "$MAIN")"
    url="$(git -C "$ref" config --get remote.origin.url)" || fail "submodule $s has no origin remote in the main checkout"
    name="$(wt_submodule_name "$DIR" "$s")"
    mkdir -p "$(dirname "$GITDIR/modules/$name")" || fail "cannot create the submodule git dir"
    git clone -q --no-checkout --reference "$ref" --separate-git-dir "$GITDIR/modules/$name" "$url" "$DIR/$s" \
      || fail "cloning submodule $s failed"
    git -C "$DIR/$s" checkout -q --detach "$pin" || fail "submodule $s: pinned commit $pin is not available"
    if [ -f "$DIR/$s/.gitmodules" ]; then
      git -C "$DIR/$s" submodule update -q --init --recursive || fail "submodule $s: nested submodules failed"
    fi
  done <<EOF
$SUBS
EOF
fi

DONE=1
echo
echo "worktree: $DIR"
echo "branch:   $BRANCH"
if [ "$SUBMODULE" = 1 ]; then
  while IFS= read -r s; do
    [ -n "$s" ] && [ -e "$DIR/$s/.git" ] && echo "$s: $(git -C "$DIR/$s" rev-parse --short HEAD 2>/dev/null)"
  done <<EOF
$SUBS
EOF
fi
exit 0
