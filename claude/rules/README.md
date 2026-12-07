# Rules

Rules Claude must follow in this repository, in every task, whatever skill or plugin is running. `CLAUDE.md` imports
each file here with an `@claude/rules/<file>.md` line, so Claude Code loads them into every session; a rule file not
imported there is not seen.

Order of precedence: the owner's instruction in the conversation, then these rules and `CLAUDE.md`, then
`claude/superpowers.md`, then a skill's or plugin's own instructions.

## Files

| File | What it rules |
|---|---|
| [`git.md`](git.md) | Branches, forward-only merges, the version bump on `dev`; Claude commits and pushes on `dev` / feature branches only. |
| [`working.md`](working.md) | Spec first; how Claude works with the owner: decisions, verification, reporting, live kiosks. |
| [`where-things-go.md`](where-things-go.md) | Which folder each kind of material goes in (`claude/`, `.claude/`, `docs/`). |
| [`code.md`](code.md) | The code rules that hold everywhere (dependencies, Device Owner installs, receivers, signing). |
| [`privacy.md`](privacy.md) | Credentials, signed URLs and keys in logs and shared material. |

## Adding a rule

- A rule is short, imperative and checkable: "never X", "always Y", with the file that explains it in detail.
- Area knowledge (how something works) goes in `claude/context/`, not here; only what must hold everywhere is a rule.
- A new file gets an `@claude/rules/<file>.md` line in `CLAUDE.md` and a row above. Keep the set small: every line here
  is loaded into every session.
- Where `claude/hooks/guard.py` can enforce a rule, add the check there too (tests first) and name it in the rule.
