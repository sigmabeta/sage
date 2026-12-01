# Worktree scripts

Three scripts for apps that keep parallel linked worktrees of a checkout that contains the SAGE
submodule. They live in `sage/scripts/` and an app calls them from thin wrappers that supply the
app's own parameters, the way an app's `verify.sh` wraps `verify-lib.sh`.

| Script | What it does |
|---|---|
| `worktree-add.sh <name> [base-ref]` | A build-ready worktree: copies `local.properties` (and any `--copy`), and populates each submodule as a reference clone of the main checkout's, at the commit the base ref pins. |
| `worktree-rm.sh [--force] <path>...` | Removes linked worktrees, including ones with a submodule, after checking that no work would be lost. |
| `check-worktree-hygiene.sh [dir]` | Fails on a shared stash, a dirty tree, a submodule that is out of date or pinned to a commit no remote has, and (named per app) stray directories in linked worktrees. |

They run under bash 3.2 (macOS) and bash 5, on macOS and Linux, and need only git. Each prints its
full options with `--help`. `worktree-lib.sh` holds the few helpers they share.

## Why the removal never touches the submodule's configuration

A submodule's configuration (`submodule.<name>.url`, `.active`) lives in the git config that the main
checkout and every linked worktree **share**. Any submodule command that deletes it, run from a linked
worktree, deletes it for the main checkout too: its submodule then reads as uninitialised, and its
directory is emptied on the next update. So `worktree-rm.sh` only ever runs `git worktree remove
--force`, or, if git refuses, deletes the directory and runs `git worktree prune`. The tests build a
real repository with a real submodule and two linked worktrees, remove one (also with git's own removal
forced to fail), and check that the main checkout's submodule is still initialised, its config present,
its files intact.

`worktree-add.sh` is careful for the same reason: it clones the submodule itself (`git clone
--reference <main checkout's submodule> --separate-git-dir <the worktree's own git dir>/modules/<name>`)
and checks out the pinned commit, so the shared config is not written at all.

## What `worktree-rm.sh` refuses

Exit 1, nothing deleted, for a path that is: the main checkout; a submodule or a subdirectory or any
directory that is not the top of a linked worktree; the worktree containing the current directory; or
locked (`git worktree unlock` first; `--force` does not override a lock). Unless `--force` is given
it also refuses a worktree with uncommitted changes, untracked files (ignored files such as
`local.properties` do not count), commits that are neither pushed nor in another local branch, or
submodule commits that no remote has. Paths with spaces work; a symlink to a worktree removes the
worktree, not the link. The branch is kept.

## What `worktree-add.sh` leaves behind on failure

Nothing: the worktree directory and every parent directory it created are removed, the registration is
pruned, and a branch the run created is deleted (an existing branch is never deleted).

## Wrappers

An app keeps what is its own: the submodule path, the base directory, the branch naming, the files to
copy, and its ticket gates (which are not shared). The shared scripts take those as options or
environment variables (`WORKTREE_BASE`, `WORKTREE_BRANCH_PREFIX`).

### An app that has one submodule, `sage`, and names branches `worktree/<name>`

`scripts/dev/worktree-add.sh`:

```bash
#!/usr/bin/env bash
# Create a build-ready worktree: scripts/dev/worktree-add.sh <name> [base-ref] [options]
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
exec "$ROOT/sage/scripts/worktree-add.sh" --repo "$ROOT" --submodule sage --branch-prefix worktree/ "$@"
```

`scripts/dev/worktree-rm.sh`:

```bash
#!/usr/bin/env bash
# Remove worktrees: scripts/dev/worktree-rm.sh [--force] <path>...
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)/sage/scripts/worktree-rm.sh" "$@"
```

`scripts/dev/check-worktree-hygiene.sh` (checks the one checkout it is called for, or the directory given):

```bash
#!/usr/bin/env bash
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
exec "$ROOT/sage/scripts/check-worktree-hygiene.sh" --repo "$ROOT" --submodule sage "$@"
```

### An app that checks every worktree for a stray scratch directory, and keeps no worktree script of its own

`scripts/dev/check-worktree-hygiene.sh` checks the shared stash and the stray directory in every
worktree, and not the working tree itself:

```bash
#!/usr/bin/env bash
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
exec "$ROOT/sage/scripts/check-worktree-hygiene.sh" --repo "$ROOT" --all --checks stash,stray --stray .scratch "$@"
```

`scripts/dev/worktree-rm.sh` is the same one-line wrapper as above. Its own branch naming, if it has
any, goes in an add wrapper the same way: `--branch-prefix <prefix>`, or `WORKTREE_BASE` for the
directory.
