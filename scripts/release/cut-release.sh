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
# A cut is all or nothing: the annotated tag object is made before either ref moves, and a failure
# after the branch moves (the tag, the push) puts both refs back, so a retry starts clean. Versions
# only go up, counted against every tag that starts like `X.Y.Z`, so a legacy `3.1.0-beta05` sets the
# floor at 3.1.0 without blocking 3.1.0 itself.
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
# A release starts at 1.0.0. macOS refuses a package version whose major is 0, so a 0.x tag
# packages on the desktop as 1.x (`0.2.0` becomes `1.2.0`), and the first real 1.x release would
# then install as a downgrade, which dpkg and MSI both refuse. Tags already published as 0.x keep
# building: the versioning code still coerces their major, so an old one can be rebuilt.
#
# Strict, with no prefix, no pre-release label and no leading zeros: the beta *track* is Play's
# pre-release, so a tag never needs a label, and `1.02.3` would pack exactly like `1.2.3`. The
# standard version-code layout gives minor and patch one digit each, and it is frozen because
# published codes depend on it; 10 in either one means the next component moves. That rule is
# checked before strictness, so 1.10.0 gets the advice to bump rather than "not a strict X.Y.Z".
if printf '%s' "$VERSION" | grep -Eq '^0\.[0-9]+\.[0-9]+$'; then
  die "version $VERSION starts below 1.0.0: the first tagged release is 1.0.0 or higher, because a major of 0 packages on desktop as 1 (0.2.0 becomes 1.2.0) and the first 1.x release would then install as a downgrade"
fi
if printf '%s' "$VERSION" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$'; then
  minor="$(printf '%s' "${VERSION#*.}" | sed 's/\..*$//')"
  patch="${VERSION##*.}"
  if [ $((10#$minor)) -gt 9 ] || [ $((10#$patch)) -gt 9 ]; then
    die "version $VERSION cannot be packed into a version code: minor and patch are one digit each (0-9), so bump the next component up instead (1.10.0 -> 2.0.0, 1.2.10 -> 1.3.0)"
  fi
fi
if ! printf '%s' "$VERSION" | grep -Eq '^(0|[1-9][0-9]*)\.[0-9]\.[0-9]$'; then
  die "version '$VERSION' is not a strict X.Y.Z release version: releases are tagged without a prefix, a pre-release label or a leading zero in a component"
fi

# ---- the remote, the source and the existing tags ----------------------------------------------
HAVE_REMOTE=0
if git remote get-url "$REMOTE" >/dev/null 2>&1; then
  HAVE_REMOTE=1
  note "Fetching $REMOTE (with tags)"
  # Tags are only added, never removed: a tag that exists in this checkout but not on the remote
  # (cut locally, or on a mirror) must survive the run. That rules out --prune-tags. --force is the
  # other half: the rolling `nightly` tag moves every night, and without it the second night's fetch
  # refuses the update ("would clobber existing tag") and exits non-zero. --force updates a moved tag
  # and deletes nothing.
  git fetch --tags --force "$REMOTE" >&2 || die "could not fetch the remote '$REMOTE'"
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

# Every tag that starts like a version, compared by its numeric X.Y.Z prefix, from local refs (which
# the fetch above updates from the remote). A version only goes up: published codes are ordered by
# it, and a lowered version would ship below what Play has. A legacy pre-release tag counts by its
# prefix, because `3.1.0-beta05` shipped a code below `3.1.0`: cutting 3.1.0 after it is the next
# step up (equal prefix, the final outranks the pre-release), and anything lower is refused.
LATEST=""
LATEST_TAG=""
while IFS= read -r tag; do
  [ -n "$tag" ] || continue
  prefix="$(printf '%s' "$tag" | sed -n 's/^\([0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*\).*$/\1/p')"
  [ -n "$prefix" ] || continue
  if [ -z "$LATEST" ] || [ "$(printf '%s\n%s\n' "$LATEST" "$prefix" | sort -V | tail -n 1)" = "$prefix" ]; then
    LATEST="$prefix"
    LATEST_TAG="$tag"
  fi
done < <(git tag -l)
if [ -n "$LATEST" ] && [ "$LATEST" != "$VERSION" ] &&
  [ "$(printf '%s\n%s\n' "$LATEST" "$VERSION" | sort -V | tail -n 1)" != "$VERSION" ]; then
  die "version $VERSION is not greater than the latest release tag, $LATEST_TAG: versions only go up"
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
# is checked out, a checkout would own the ref and the update would fight it. Checked before anything
# is written.
while IFS= read -r line; do
  if [ "$line" = "branch refs/heads/release" ]; then
    die "release is checked out in a worktree; remove that worktree and try again (git worktree list)"
  fi
done < <(git worktree list --porcelain)

# The annotated tag is an object of its own, so it is made before any ref moves: a failure here
# leaves `release` and the tags exactly as they were. (`git tag -a` would create the tag after the
# branch had already moved, and a refused tag would leave a release nobody can retry.)
TAG_OBJECT="$(printf 'object %s\ntype commit\ntag %s\ntagger %s\n\nRelease %s\n' \
  "$COMMIT" "$VERSION" "$(git var GIT_COMMITTER_IDENT)" "$VERSION" | git mktag)" \
  || die "could not create the annotated tag $VERSION"

if git rev-parse --verify --quiet "refs/heads/release" >/dev/null; then
  OLD="$(git rev-parse "refs/heads/release")"
else
  OLD=""
fi

# A half-cut release is not a release: from the first ref move on, any failure (the tag's update, the
# push) puts both refs back where they were, so a retry does not meet its own tag or branch commit.
MOVED=0
undo_release() {
  [ "$MOVED" = 1 ] || return 0
  git update-ref -d "refs/tags/$VERSION" "$TAG_OBJECT" >/dev/null 2>&1 || true
  if [ -n "$OLD" ]; then
    git update-ref -m "undo release $VERSION" refs/heads/release "$OLD" "$COMMIT" >/dev/null 2>&1 || true
  else
    git update-ref -d refs/heads/release "$COMMIT" >/dev/null 2>&1 || true
  fi
}
trap undo_release EXIT

MOVED=1
git update-ref -m "release $VERSION" refs/heads/release "$COMMIT" "$OLD" \
  || die "could not move release to $COMMIT"
git update-ref -m "release $VERSION" "refs/tags/$VERSION" "$TAG_OBJECT" \
  || die "could not create the tag $VERSION; the release branch was not left moved"

# ---- push, or say how to -----------------------------------------------------------------------
if [ "$PUSH" = 1 ]; then
  note "Pushing $VERSION to $REMOTE"
  if ! git push --atomic "$REMOTE" "$COMMIT:refs/heads/release" "refs/tags/$VERSION" >&2; then
    # Nothing left the remote, so the trap undoes the local refs: a retry must not meet its own tag.
    die "the push failed; the local release ref and tag were removed"
  fi
else
  note "Nothing was pushed. Push the release branch and the tag together with:"
  note "  git push --atomic $REMOTE $COMMIT:refs/heads/release refs/tags/$VERSION"
fi

MOVED=0
printf 'version=%s\n' "$VERSION"
printf 'release-commit=%s\n' "$COMMIT"
printf 'source-commit=%s\n' "$SRC_SHA"
