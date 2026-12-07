---
name: pr-main
description: Use when the user asks to promote beta to master, or to prepare a release - "promote beta", "merge beta into master", "PR to master", "prepare the release", "/pr-main". Runs ONLY from the beta branch and merges into master; releases are cut from master afterwards with cut-release.
---

# Promote beta to master

> **Who runs what** (`claude/rules/git.md`, enforced by `claude/hooks/guard.py`): Claude checks, gates and builds,
> and may commit and push on `dev` / feature branches and open a PR. Every merge into `beta` or `master`, every tag,
> push to them, release script and publish is the owner's: Claude shows the exact commands, waits, then verifies.

## Purpose

Move what is on `beta` onto `master` so a release can be cut: **check the branch, see exactly what
would promote, gate it, hand the owner the merge, verify** - and nothing else. No bump, no tag, no
artefacts. Those belong to cut-release.

## Preconditions - CHECK THE BRANCH FIRST (abort if any fails)

```bash
BRANCH=$(git branch --show-current)
[ "$BRANCH" = "beta" ] || { echo "ABORT: pr-main runs FROM beta, not ${BRANCH:-detached HEAD}"; exit 1; }
git fetch origin
git status --short      # must be empty
```

- **The current branch MUST be `beta`.** Promotion means "what we have been bench-testing on beta
  becomes production", so it starts there and nowhere else:
  - on a **feature branch**: the work has not been integrated or gated on beta yet - run pr-beta
    first, then come back;
  - on **master**: there is nothing to promote FROM; the user probably wants cut-release;
  - **detached HEAD**: stop.
- Working tree clean. This flow never commits source changes.
- `gh auth status` logged in.

## Step 1 - See exactly what would promote

```bash
git log --oneline origin/master..origin/beta
git diff --stat origin/master...origin/beta
```

Show the user this list first. If empty, STOP: `master` already contains `beta` and the next step
is cut-release, not this.

## Step 2 - Gate what would land

Merges only go forward, so `master` is an ancestor of `beta` and the promoted tree IS `beta`'s. Gate it without
touching either branch:

```bash
git merge-base --is-ancestor origin/master origin/beta || echo "STOP: master has commits beta lacks"
git checkout --detach origin/beta
./build.sh --clean
./gradlew lintRelease
git checkout -          # back where you started
```

This repo has **no unit tests**, so the gate is a clean release build plus lint - state that rather than implying
tests ran. Judge lint from `app/build/reports/lint-results-release.xml`; new `severity="Error"` entries touching
promoted files are red: stop. If `master` is not an ancestor of `beta`, STOP and show the user: something was
committed on master.

## Step 3 - The owner merges, then verify

Hand the owner the promotion (Claude never merges into or pushes `master`):

```bash
git checkout master && git pull --ff-only
git merge --no-ff origin/beta -m "Merge beta into master for <version>"
git push origin master
```

When they say it is done:

```bash
git fetch origin
git merge-base --is-ancestor origin/beta origin/master && echo "beta is contained in master"
git log --oneline -3 origin/master
```

## Step 4 - Hand over

Report what promoted (the Step 1 list), the merge commit, and that the next step is cut-release -
which does the signed build, tag, GitHub release and ARCS publish.

Do NOT bump the version or edit RELEASE.md here. Both were written on dev and merged forward;
master only takes merges and tags.

## Red Flags - STOP

- "Run it from master, it's the same merge" - the guard is the point: promotion starts on beta, so
  what you are promoting is what was bench-tested.
- "Promote straight from a feature branch" - that skips beta entirely; use pr-beta first.
- "Bump the version while promoting" - VERSION is bumped on dev when work starts, never here.
- "Merge master back into beta/dev afterwards" - merges only go forward; nothing is committed on
  master, so there is nothing to bring back.
- "Squash beta into master" - the history is merge commits; keep it.
- "Force push master to match beta" - never. Merge.
- "Run the merge myself, the owner said promote" - the merge is the owner's; the guard blocks it.
- "Nothing to promote, so merge anyway" - an empty promotion is a no-op commit; go to cut-release.
