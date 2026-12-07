# Rule: where things go

- `claude/` (committed, shared): `rules/` these rules, `context/` project knowledge by topic, `specs/` design specs
  (`YYYY-MM-DD-<topic>-design.md`), `plans/` implementation plans (`YYYY-MM-DD-<topic>.md`), `skills/` shared skills,
  `commands/` and `agents/` shared commands and subagents, `hooks/` the hooks that enforce these rules, `memory/`
  shared decisions and facts. `claude/index.md` lists them.
- `.claude/` is personal and git-ignored as a whole: never commit anything in it, and never put project knowledge,
  specs, plans or rules there. `scripts/setup_claude.sh` links the shared material into it.
- `docs/` is product documentation (`ARCS-RELEASES.md`, licence notices), not Claude material. Release notes are
  `RELEASE.md`, the workflow `WORKFLOW.md`.
- Never create `docs/superpowers/`. Superpowers' output goes where `claude/superpowers.md` says (read it before any
  Superpowers skill); its run notes go to `.superpowers/` (git-ignored).
- Temporary files go under `~/data/tmp/`, never `/tmp` (the guard blocks it).
