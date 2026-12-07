# Directive for Superpowers

Install the plugin once per developer: `/plugin install superpowers@claude-plugins-official` (nothing in the
repository enables it; `.claude/` is personal and never committed).

**Work here is spec-driven** (owner 2026-12-07): a new feature or behaviour change goes brainstorming → spec in
`claude/specs/` → owner approval → plan in `claude/plans/` → execution → close. A one-line fix or a bug with an obvious
cause can skip the spec; say so.

Read this before any Superpowers skill runs in this repository (brainstorming, writing-plans, executing-plans,
subagent-driven-development, systematic-debugging, requesting-code-review, finishing-a-development-branch,
using-git-worktrees, writing-skills). Where a skill's instructions and this file differ, this file wins; `CLAUDE.md`
and the rules in `claude/rules/` win over both.

## Read before you start

| Before | Read |
|---|---|
| any skill | `CLAUDE.md` and `claude/rules/` (loaded every session) and this file |
| brainstorming a feature | the `claude/context/` files for the areas it touches (index in `claude/index.md`), the earlier specs in `claude/specs/`, and the code the feature touches |
| writing a plan | its spec in `claude/specs/`, the same context files, `claude/context/build-and-test.md` for the exact commands, and `claude/context/superpowers.md` for the plan's house style and Global Constraints |
| executing a plan | the plan in `claude/plans/`, its spec, and the Global Constraints in the plan; give each subagent the same |
| debugging | the context file of the area, and `claude/memory/` for known kiosk and environment facts |

## Write here, not at your defaults

| Skill output | Default | In this repository |
|---|---|---|
| Design spec | `docs/superpowers/specs/` | `claude/specs/YYYY-MM-DD-<topic>-design.md` |
| Implementation plan | `docs/superpowers/plans/` | `claude/plans/YYYY-MM-DD-<topic>.md` (`-phase-N` / `-part-N` when split) |
| Run notes (task briefs, reviews, research) | as the skill chooses | `.superpowers/sdd/<plan name>/` (git-ignored, this machine only) |
| New shared skill | `.claude/skills/` | `claude/skills/<name>/SKILL.md`, then `scripts/setup_claude.sh` |
| A fact or decision to keep | a memory | `claude/memory/` when the team needs it; the matching `claude/context/` file when it describes the code |

Never write project material under `.claude/`. Never create `docs/superpowers/`.

## Defaults that do not apply here

- **Git only on development branches** (`claude/rules/git.md`). Committing and pushing on `dev` or a feature branch
  is fine (a commit per task or per plan, Conventional Commits). Merging into, pushing to, tagging or committing on
  `beta` or `master` is the developer's: where a skill would do that (finishing-a-development-branch), stop and report.
- **Version first.** Before the first commit of new work, VERSION is bumped on `dev` at the level the spec warrants
  (`scripts/bump-version.sh build|minor|major`); the plan's first task says which.
- **No worktrees.** Work in the existing checkout on `dev` (or a feature branch). If it is on `beta` or `master`,
  stop and say so. Skip using-git-worktrees unless the owner asks for one.
- **No TDD harness.** The app has no unit tests; verification is a clean build, lint and, where behaviour changes, a
  check on a bench kiosk (`claude/context/build-and-test.md`). A plan that adds pure logic may add the first JVM
  unit tests, as its own task the owner approved in the spec.
- **Kiosks are live and shared** (`claude/rules/working.md`): never clear the Manager's data, remove Device Owner,
  wipe a kiosk or uninstall its apps.
- **The owner decides.** Brainstorming asks the owner, one question at a time, and records each answer in the spec as
  a dated decision. Do not settle an owner question by judgement.

## When the work is done

1. The spec's Status line: `implemented YYYY-MM-DD; plan claude/plans/<file>`.
2. The lasting facts go into the matching `claude/context/*.md` (a new area gets a new file, plus a row in
   `claude/index.md` and in `CLAUDE.md`'s context index).
3. The `RELEASE.md` entry for VERSION is written on `dev` (`./release.sh` is the owner's; edit the file directly).
4. Run `/review-security` (the `security-reviewer` agent) on the change and fix any `high` finding.
5. Report what changed, what was verified and what was not; commit it on the development branch.
