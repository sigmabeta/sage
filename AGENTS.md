# AGENTS.md — SAGE orientation

Orientation for coding agents. Prefer a pointer over repeating the docs below.

- [`README.md`](README.md): modules, convention plugins, and how apps consume SAGE.
- [`CODING_STANDARDS.md`](CODING_STANDARDS.md): architecture rules for code built on SAGE.

The gate is `scripts/verify.sh`: it runs what CI's `verify` job runs and ends with `OVERALL: PASS`
(see "The gate for SAGE itself" in the README). JavaScript compiles and tests only in CI. A change
to a plugin, a shared script or a public API should also pass a consuming app's
`scripts/ci/verify.sh` with SAGE pinned to the change.

This repo is public: keep private infrastructure details out of files, branch names, commit
messages and PR bodies.

## Agent skills

### Issue tracker

Configured in the agent's machine-level instructions, not in this repo, so there is no
`docs/agents/issue-tracker.md`.

### Triage labels

The five default roles, each label equal to its name (`needs-triage`, `needs-info`,
`ready-for-agent`, `ready-for-human`, `wontfix`). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: one `GLOSSARY.md` plus `docs/adr/` at the repo root. See
`docs/agents/domain.md`.
