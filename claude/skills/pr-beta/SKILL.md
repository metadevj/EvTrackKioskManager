---
name: pr-beta
description: Use when the user asks to land, PR, or merge the current work into beta - "PR this to beta", "land this", "ship this to beta", "merge dev into beta", "/pr-beta". Runs FROM dev or a feature branch, never from beta or master; promoting beta to master is pr-main.
---

# PR to beta

> **Who runs what** (`claude/rules/git.md`, enforced by `claude/hooks/guard.py`): Claude checks, gates and builds,
> and may commit and push on `dev` / feature branches and open a PR. Every merge into `beta` or `master`, every tag,
> push to them, release script and publish is the owner's: Claude shows the exact commands, waits, then verifies.

## Purpose

Land the current work - `dev`, or a feature branch - on `beta` through a PR: **check the work
carries its version bump and release notes, gate locally, merge with a merge commit, verify it
landed.** Merges only go forward (`dev` -> `beta` -> `master`); nothing is ever merged back.

## The branch model

`dev` (and `feature/*`) `-> beta -> master`:

| Branch | Role |
|---|---|
| `dev` | day-to-day work; the usual source for this skill |
| `feature/*` | larger pieces of work, cut from `dev` |
| `beta` | integration and bench testing - this skill's destination |
| `master` | production; releases are cut here (`release.sh` refuses any other branch) |

`feature -> dev` is an ordinary merge and needs no skill. This one is the gated step: `dev` or a
feature branch into `beta`.

The ARCS channel is a separate thing from the branch: every publish lands on the **beta** channel
and a human promotes it to **stable** in ARCS admin.

Core principle: **no branch protection, no PR CI.** The only workflow (`.github/workflows/release.yaml`)
fires on version tags. Every gate below is local and mandatory.

## Preconditions - CHECK THE BRANCH FIRST (abort if any fails)

```bash
BRANCH=$(git branch --show-current)
case "$BRANCH" in
  beta|master|main) echo "ABORT: pr-beta lands dev or a feature branch ON beta - you are on $BRANCH"; exit 1 ;;
  "")               echo "ABORT: detached HEAD"; exit 1 ;;
esac
echo "source branch: $BRANCH"
```

- **Current branch must NOT be `beta`, `master` (or `main`), and must not be detached.** Check this
  before reading anything else about the change. On `beta` there is nothing to land and the PR would
  be beta-into-beta; on `master` it would drag production history backwards into the integration
  branch. If the user asks for pr-beta while standing on either, say which branch they are on and
  stop - what they want is probably pr-main (promote) or cut-release.
- `dev` is a perfectly normal source here, and the usual one.
- `gh auth status` shows a logged-in account.
- You know which issues the branch fixes; they go in the PR body.

## Step 1 - Settle the working tree

`git status --short`. If dirty: propose a commit message, wait for a yes, then commit. Invoking
this skill authorizes the commit - never invent the message silently.

## Step 2 - Version and notes (written on this branch, never on beta)

```bash
git fetch origin --tags
cat VERSION
git tag --list 'v[0-9]*' | sed -E 's/^v//; s/-.*$//' | sort -t. -k1,1n -k2,2n -k3,3n | tail -1
git log --oneline HEAD..origin/beta     # must be empty
```

- **VERSION must be above the last released version.** It was bumped when the work started
  (`./scripts/bump-version.sh build|minor|major`). If it was not, STOP and ask the user which level
  the work warrants, bump, and commit the bump on this branch.
- **RELEASE.md must have a dated entry for VERSION.** If not, write or date it (edit `RELEASE.md`
  directly, newest first, `## [<VERSION>] - <YYYY-MM-DD>`), show the user, and commit it on this
  branch. (`./release.sh` does the same for the owner; Claude does not run it.)
- **`beta` must hold nothing this branch lacks** (`git log HEAD..origin/beta` empty), because
  everything on beta came from here. If it is not empty, STOP and show the user: never merge beta
  into the branch to "sync".

## Step 3 - The gate (local, mandatory)

```bash
./build.sh --clean          # pins JDK 17 and builds the release variant
./gradlew lintRelease
```

This repo has **no unit tests** (no `testImplementation`, no `app/src/test`), so the gate is a
clean release build plus lint - say so in the PR body rather than implying tests ran. If the build
asks "Continue without signing?" the signing fetch failed: answer no. A gate build does not need
signing, but a silent fallback hides a broken AWS fetch you will hit at release time.

Then the basic security review of what lands: run the `security-reviewer` agent on `origin/beta...HEAD`. A `high`
finding is red: fix it on the branch or stop. Report the others in the PR body.

Judge lint by `app/build/reports/lint-results-release.xml`, not by the BUILD SUCCESSFUL line. No
`severity="Error"` may point at a file this branch touched. Anything NEW is red: fix or stop.

Gate the exact tree that lands: with nothing on beta that this branch lacks, it is this branch.

## Step 4 - Push and create the PR

```bash
git push -u origin "$BRANCH"
gh pr create --base beta --title "<descriptive title>" --body "<body>"
```

Body: issues fixed (`Fixes metadevj/EvTrackIssues#NNN`), a short summary per change, the gate
evidence (build result, lint result, and the explicit note that this repo has no unit tests), and
the footer:

```
🤖 Generated with [Claude Code](https://claude.com/claude-code)
```

Confirm `git log --oneline origin/beta..HEAD` shows exactly the commits you expect.

## Step 5 - The owner merges, then verify

Hand the owner the merge (Claude never merges into `beta`):

```bash
gh pr merge <pr-number> --merge          # merge commit, never squash
```

When they say it is merged:

```bash
gh pr view <pr-number> --json state,mergeCommit      # MERGED, non-null mergeCommit
git fetch origin && git log --oneline -3 origin/beta
```

Report the PR number/URL, the merge commit, and that the release itself is a separate step:
pr-main, then cut-release.

## Red Flags - STOP

- "CI will catch it" - there is no PR CI; `release.yaml` runs on tags only.
- "Merge beta into dev to sync" - merges only go forward. If beta has commits dev lacks, stop and
  ask.
- "Release straight from beta" - `release.sh` refuses any branch but `master`; use pr-main.
- "I'm on beta, just merge the feature in locally" - the guard exists because that skips the
  version and notes check, the gate and the record of what landed. Check out the feature branch and run this properly.
- "Bump VERSION on beta" - VERSION is bumped on dev when the work starts, never on beta or master.
- "Squash to keep history tidy" - this line lands merge commits.
