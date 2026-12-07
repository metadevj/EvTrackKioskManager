# Rule: git

- Branches (`WORKFLOW.md`): `dev` and `feature/*` / `fix/*` for development, `beta` for bench testing, `master` for
  the main release. Work flows **forward only**, `dev` → `beta` → `master`, never back (owner 2026-12-07).
- **Development branches are Claude's to commit and push**: on `dev`, `feature/*` and `fix/*` Claude may commit, push
  and open a pull request to `beta`. Commit messages follow Conventional Commits (`WORKFLOW.md`) and end with the
  attribution line the session gives. Never force-push, rewrite pushed history, delete a branch or tag, or commit a
  secret (`local.properties` with the ARCS licence, keystores, `S3/rclone.conf`, `.env`) or anything in `.claude/`.
- **`beta` and `master` are the developer's**: Claude never commits, merges, pushes or tags on them, never merges a
  pull request into them, and never runs `release.sh`, `push-release.sh`, `scripts/publish-release.sh` or
  `publish-cdn.sh`. The `pr-beta`, `pr-main`, `cut-release` and `ship` skills prepare and check, then hand the owner
  the commands. If the checkout is on `beta` or `master`, stop and say so before changing anything.
- **VERSION is bumped on `dev` when new work starts**, at the level of the work (`scripts/bump-version.sh
  build|minor|major`), and its `RELEASE.md` entry is written on `dev` too (owner 2026-12-07). `beta` and `master`
  are never bumped.
- A skill or plugin's git steps follow these rules: committing on a development branch is fine; merging into or
  pushing to `beta` / `master`, or making a worktree the owner did not ask for, is not (stop and report instead).
- Never `git init`, never change the remote or the git configuration.

Enforced in part by `claude/hooks/guard.py`.
