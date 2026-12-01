# AGENTS.md — SAGE orientation

Orientation for coding agents. Prefer a pointer over repeating the docs below.

- [`README.md`](README.md): modules, convention plugins, and how apps consume SAGE.
- [`CODING_STANDARDS.md`](CODING_STANDARDS.md): architecture rules for code built on SAGE.

There is no CI workflow or `verify.sh` here. `./gradlew help` checks configuration only, so check
changes against a consuming app too.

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
