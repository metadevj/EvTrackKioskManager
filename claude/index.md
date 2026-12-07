# Claude project folder

Shared, committed Claude material for the EvTrack Kiosk Manager. `CLAUDE.md` at the repository root is the entry
point: the rules every task needs and the index of context files. This folder holds the rest.

Personal, local Claude data goes in `.claude/`: git-ignored as a whole, never on GitHub (settings, plugins, memory
are each developer's own).

## Start here

- [`rules/`](rules/README.md): **the rules Claude must follow here**, loaded into every session through `CLAUDE.md`.
- [`superpowers.md`](superpowers.md): **work is spec-driven with the Superpowers plugin**: what to read before each
  skill, where its specs, plans, notes and skills go, and which of its defaults do not apply.
- [`context/superpowers.md`](context/superpowers.md): the house style of the specs and plans, and the Global
  Constraints every plan carries.

## Folders

| Folder | What it holds | Written by |
|---|---|---|
| [`rules/`](rules/) | Rules Claude must follow in every task (git, working with the owner, where things go, code, privacy), imported by `CLAUDE.md`. | The owner, or Claude when asked |
| [`context/`](context/) | The project's knowledge, split by topic (below). Read the files a task touches first. | Anyone, as the code changes |
| [`specs/`](specs/README.md) | Design specs, `YYYY-MM-DD-<topic>-design.md`. | Superpowers brainstorming |
| [`plans/`](plans/README.md) | Implementation plans built from the specs, `YYYY-MM-DD-<topic>.md`. | Superpowers writing-plans |
| [`skills/`](skills/) | Shared skills: the release line `pr-beta`, `pr-main`, `cut-release`, `publish-apks`, `ship` (they check and prepare; merges, tags and publishing are the owner's). | Superpowers writing-skills, or by hand |
| [`hooks/`](hooks/README.md) | [`guard.py`](hooks/guard.py) runs before Claude's shell and file calls and blocks what the rules forbid (git writes on beta/master and the release scripts, `.claude/`/`.env`/keys in git, files under `/tmp`, the distro adb); its tests are `test_guard.py`. | By hand (tests first) |
| [`commands/`](commands/) | Shared slash commands: [`review-security.md`](commands/review-security.md) runs the security reviewer on the uncommitted changes (`/review-security branch`: everything since beta). | By hand |
| [`agents/`](agents/) | Shared subagents: [`security-reviewer`](agents/security-reviewer.md), a basic security review (secrets and signed URLs in code and logs, exported components, TLS, the install path, files, outside input). | By hand |
| `memory/` | Shared project memory: decisions and facts not in the code, the context files or git history. | Anyone |

Claude Code loads commands, agents and skills only from `.claude/`, so each developer runs `scripts/setup_claude.sh`
once after cloning, and again after pulling a new shared command, agent, skill or hook: it links everything in
`commands/`, `agents/` and `skills/` into `.claude/` (relative links), removes links whose shared file is gone, leaves
a developer's own files alone, and merges the hooks of `hooks/settings.json` into `.claude/settings.json`.
`scripts/setup_claude.sh --check` only reports.

Product documentation is in `docs/` (`ARCS-RELEASES.md`, licences); the workflow is `WORKFLOW.md`, release notes
`RELEASE.md`. Working notes of a plan run go to `.superpowers/` (git-ignored).

## Context

| File | What it covers |
|---|---|
| [`build-and-test.md`](context/build-and-test.md) | Build, lint, signed release, the only tests, and installing a bench build on a kiosk. |
| [`superpowers.md`](context/superpowers.md) | Spec and plan house style, the plans' Global Constraints. |

The app's structure, invariants and release flow are still in `CLAUDE.md`, `WORKFLOW.md` and
`docs/ARCS-RELEASES.md`; split them into context files here as specs touch those areas.
