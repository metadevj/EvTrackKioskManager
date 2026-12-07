---
description: Basic security review of the uncommitted changes (or "branch" for everything since origin/beta)
argument-hint: "[branch]"
---

Run the `security-reviewer` agent on: $ARGUMENTS

- No argument: the uncommitted changes (`git diff HEAD` and untracked files).
- `branch`: everything on this branch not yet on beta (`git fetch origin beta`, then `origin/beta...HEAD`).

Show its findings as it reports them, highest severity first. Do not fix anything unless asked; for each `high`
finding, say what the fix would be.
