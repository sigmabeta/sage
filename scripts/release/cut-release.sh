#!/usr/bin/env bash
#
# cut-release.sh — cut one release of a SAGE app: a commit on `release` whose tree is exactly the
# source tree, and a strict X.Y.Z tag on that commit.
#
# `main` is the only development branch. `release` holds one commit per release, and each of those
# commits is built with `git commit-tree` from the source tree, so the branch never merges and never
# conflicts; a `Source-Commit: <sha>` trailer keeps the main commit findable. The tag goes on the
# release commit itself, so a release build's commits-since-tag is always 0.
#
# The hand-edit guard: a release commit must carry a Source-Commit trailer whose tree is the release
# commit's tree. A release tip that fails either check was edited on `release` itself, which is how
# a release stops being reproducible from main. `--adopt-existing-release` skips the check once, for
# a repository whose `release` branch predates this script.
#
# Run from the app's repository root. An app includes SAGE as the submodule `sage`, so it calls
# `sage/scripts/release/cut-release.sh`.
#
# Usage:
#   cut-release.sh [options] <X.Y.Z>
#
# Options:
#   --remote <name>              remote to fetch, check and push (default origin)
#   --source <ref>               commit to release (default <remote>/main, or main with no remote)
#   --push                       push the release branch and the tag, atomically
#   --adopt-existing-release     skip the hand-edit guard, once, for a pre-existing release branch
#   -h, --help                   print this help
#
# Output, on stdout, one `key=value` line per key, for `$GITHUB_OUTPUT`:
#   version=1.2.3
#   release-commit=<sha>
#   source-commit=<sha>
#
# Everything meant for a person goes to stderr.
#
# Exit status: 0 if the release was cut, 1 if a check refused, 2 on a usage error.
#
set -euo pipefail

REMOTE=origin
SOURCE=""
PUSH=0
ADOPT=0
VERSION=""

usage() { sed -n '/^# Usage:/,/^# Exit status:/p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//; s/^#$//'; }
die() { printf 'error: %s\n' "$*" >&2; exit 1; }
note() { printf '%s\n' "$*" >&2; }

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --remote) REMOTE="${2:?--remote needs a value}"; shift 2 ;;
    --source) SOURCE="${2:?--source needs a value}"; shift 2 ;;
    --push) PUSH=1; shift ;;
    --adopt-existing-release) ADOPT=1; shift ;;
    -*) note "unknown option: $1"; usage >&2; exit 2 ;;
    *)
      if [ -n "$VERSION" ]; then note "unexpected argument: $1"; usage >&2; exit 2; fi
      VERSION="$1"; shift ;;
  esac
done

if [ -z "$VERSION" ]; then usage >&2; exit 2; fi

git rev-parse --git-dir >/dev/null 2>&1 || die "not a git repository: $PWD (run this from the app's repository root)"

# ---- the version ------------------------------------------------------------------------------
# Strict, with no prefix and no pre-release label: the beta *track* is Play's pre-release, so a tag
# never needs a label. The standard version-code layout gives minor and patch one digit each, and it
# is frozen because published codes depend on it; 10 in either one means the next component moves.
if ! printf '%s' "$VERSION" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$'; then
  die "version '$VERSION' is not a strict X.Y.Z release version: releases are tagged without a prefix or a pre-release label"
fi
minor="$(printf '%s' "${VERSION#*.}" | sed 's/\..*$//')"
patch="${VERSION##*.}"
if [ $((10#$minor)) -gt 9 ] || [ $((10#$patch)) -gt 9 ]; then
  die "version $VERSION cannot be packed into a version code: minor and patch are one digit each (0-9), so bump the next component up instead (1.10.0 -> 2.0.0, 1.2.10 -> 1.3.0)"
fi

# ---- the remote, the source and the existing tags ----------------------------------------------
HAVE_REMOTE=0
if git remote get-url "$REMOTE" >/dev/null 2>&1; then
  HAVE_REMOTE=1
  note "Fetching $REMOTE (with tags)"
  # Tags are only added, never removed: a tag that exists in this checkout but not on the remote
  # (cut locally, or on a mirror) must survive the run. That rules out --prune-tags.
  git fetch --tags "$REMOTE" >&2 || die "could not fetch the remote '$REMOTE'"
elif [ "$PUSH" = 1 ]; then
  die "--push needs the remote '$REMOTE', which this repository does not have"
fi

if [ -z "$SOURCE" ]; then
  if [ "$HAVE_REMOTE" = 1 ]; then SOURCE="$REMOTE/main"; else SOURCE=main; fi
fi
SRC_SHA="$(git rev-parse --verify --quiet "${SOURCE}^{commit}")" \
  || die "unknown source ref: $SOURCE (is it fetched, and does '$REMOTE' exist?)"

if git rev-parse --verify --quiet "refs/tags/$VERSION" >/dev/null; then
  die "tag $VERSION already exists locally"
fi
if [ "$HAVE_REMOTE" = 1 ]; then
  lsr=0
  git ls-remote --exit-code --tags "$REMOTE" "refs/tags/$VERSION" >/dev/null 2>&1 || lsr=$?
  case "$lsr" in
    0) die "tag $VERSION already exists on $REMOTE" ;;
    2) : ;;
    *) die "could not list the tags on $REMOTE (git ls-remote exited $lsr)" ;;
  esac
fi

# Every strict tag, from local refs (which the fetch above updates from the remote). A version only
# goes up: published codes are ordered by it, and a lowered version would ship below what Play has.
LATEST=""
while IFS= read -r tag; do
  [ -n "$tag" ] || continue
  printf '%s' "$tag" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' || continue
  if [ -z "$LATEST" ]; then LATEST="$tag"; continue; fi
  if [ "$(printf '%s\n%s\n' "$LATEST" "$tag" | sort -V | tail -n 1)" = "$tag" ]; then LATEST="$tag"; fi
done < <(git tag -l)
if [ -n "$LATEST" ] && [ "$(printf '%s\n%s\n' "$LATEST" "$VERSION" | sort -V | tail -n 1)" != "$VERSION" ]; then
  die "version $VERSION is not greater than the latest release tag, $LATEST: versions only go up"
fi

# ---- the release tip ---------------------------------------------------------------------------
TIP=""
TIP_NAME=""
if [ "$HAVE_REMOTE" = 1 ] && git rev-parse --verify --quiet "refs/remotes/$REMOTE/release^{commit}" >/dev/null; then
  TIP="$(git rev-parse "refs/remotes/$REMOTE/release^{commit}")"
  TIP_NAME="$REMOTE/release"
elif git rev-parse --verify --quiet "refs/heads/release^{commit}" >/dev/null; then
  TIP="$(git rev-parse "refs/heads/release^{commit}")"
  TIP_NAME="release"
fi

# ---- the hand-edit guard -----------------------------------------------------------------------
if [ -n "$TIP" ] && [ "$ADOPT" = 0 ]; then
  tip_source="$(git log -1 --format='%(trailers:key=Source-Commit,valueonly)' "$TIP" | sed -n '/[^[:space:]]/{s/^[[:space:]]*//; s/[[:space:]]*$//; p; q;}')"
  if [ -z "$tip_source" ]; then
    die "the tip of $TIP_NAME carries no Source-Commit trailer, so it was not cut by this script; releases are cut only from main (pass --adopt-existing-release once for a release branch that predates it)"
  fi
  tip_source_sha="$(git rev-parse --verify --quiet "${tip_source}^{commit}")" \
    || die "the tip of $TIP_NAME names a source commit this checkout does not have: $tip_source"
  if [ "$(git rev-parse "$tip_source_sha^{tree}")" != "$(git rev-parse "$TIP^{tree}")" ]; then
    die "release was edited by hand; releases are cut only from main (pass --adopt-existing-release once for a release branch that predates this script)"
  fi
fi

if [ -n "$TIP" ] && [ "$(git rev-parse "$SRC_SHA^{tree}")" = "$(git rev-parse "$TIP^{tree}")" ]; then
  die "nothing to release: the tree of $SOURCE ($SRC_SHA) is already the tree of $TIP_NAME ($TIP)"
fi

# ---- the release commit ------------------------------------------------------------------------
if [ -n "$TIP" ]; then
  COMMIT="$(git commit-tree "$SRC_SHA^{tree}" -p "$TIP" -m "Release $VERSION" -m "Source-Commit: $SRC_SHA")"
else
  note "No release branch yet: this is the first release, so its commit has no parent."
  COMMIT="$(git commit-tree "$SRC_SHA^{tree}" -m "Release $VERSION" -m "Source-Commit: $SRC_SHA")"
fi

# The branch moves only through update-ref, so `release` need not be checked out and cannot be. If it
# is checked out, a checkout would own the ref and the update would fight it.
while IFS= read -r line; do
  if [ "$line" = "branch refs/heads/release" ]; then
    die "release is checked out in a worktree; remove that worktree and try again (git worktree list)"
  fi
done < <(git worktree list --porcelain)

if git rev-parse --verify --quiet "refs/heads/release" >/dev/null; then
  OLD="$(git rev-parse "refs/heads/release")"
  git update-ref -m "release $VERSION" refs/heads/release "$COMMIT" "$OLD"
else
  OLD=""
  git update-ref -m "release $VERSION" refs/heads/release "$COMMIT" ""
fi
git tag -a -m "Release $VERSION" "$VERSION" "$COMMIT"

# ---- push, or say how to -----------------------------------------------------------------------
if [ "$PUSH" = 1 ]; then
  note "Pushing $VERSION to $REMOTE"
  if ! git push --atomic "$REMOTE" "$COMMIT:refs/heads/release" "refs/tags/$VERSION" >&2; then
    # Nothing left the remote, so undo the local refs: a retry must not meet its own tag.
    git tag -d "$VERSION" >/dev/null 2>&1 || true
    if [ -n "$OLD" ]; then
      git update-ref refs/heads/release "$OLD" "$COMMIT" || true
    else
      git update-ref -d refs/heads/release "$COMMIT" || true
    fi
    die "the push failed; the local release ref and tag were removed"
  fi
else
  note "Nothing was pushed. Push the release branch and the tag together with:"
  note "  git push --atomic $REMOTE $COMMIT:refs/heads/release refs/tags/$VERSION"
fi

printf 'version=%s\n' "$VERSION"
printf 'release-commit=%s\n' "$COMMIT"
printf 'source-commit=%s\n' "$SRC_SHA"
