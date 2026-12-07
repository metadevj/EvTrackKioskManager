---
name: cut-release
description: Use when the user asks to cut, tag, or publish a Kiosk Manager release - "cut a release", "release this", "tag it", "/cut-release" - after pr-main has promoted beta to master. It releases the VERSION that came from dev; it never bumps.
---

# Cut a Kiosk Manager release

> **Who runs what** (`claude/rules/git.md`, enforced by `claude/hooks/guard.py`): Claude checks, gates and builds,
> and may commit and push on `dev` / feature branches and open a PR. Every merge into `beta` or `master`, every tag,
> push to them, release script and publish is the owner's: Claude shows the exact commands, waits, then verifies.

## Purpose

Turn the current state of `master` into a tagged GitHub Release with a signed APK, then register
it with ARCS: **check the version and notes that came from dev, build signed from AWS-held keys,
pause once for approval, hand the owner the tag, push and publish, verify.** Merges only go forward (`dev` -> `beta` ->
`master`), so nothing is committed on master and nothing is merged back.

The owner runs the repo's own scripts (`./release.sh`, `./push-release.sh`,
`scripts/publish-release.sh`), so their checks still run; Claude runs only `./build.sh`.

## Choosing the version

`versionCode` is derived from the WHOLE version in `app/build.gradle`:
`MAJOR*10000 + MINOR*100 + BUILD` (1.2.5 -> 10205, 1.3.1 -> 10301, 2.0.0 -> 20000).

Rules:

- The new version must be numerically greater than the last released one. Android refuses a lower
  `versionCode` as a downgrade, and the Manager's self-update is upgrade-only - it would offer a
  version it cannot install.
- Keep MINOR and BUILD each below 100, or the arithmetic collides (1.2.100 and 1.3.0 both give
  10300).
- VERSION is bumped on dev when the work starts (`scripts/bump-version.sh build|minor|major`).
  `bump-version.sh` always increments BUILD, which is always safe. A hand-picked version is fine
  under this scheme as long as it goes up - 1.3.1 after 1.2.5 is legal (10301 > 10205).

Before 1.3.1 the code was the BUILD component alone, so codes ran 2, 4, 5. Everything under the new
scheme starts at 10301 and stays clear of them.

## Signing comes from AWS, nowhere else

Secret `evtrack/frontdesk/android-signing`, region `eu-central-1` - shared with FrontDesk, because
the Manager is signed with the SAME `evtrack-release` key (cert SHA-256 `29b5f0b4…`). That shared
identity is load-bearing: it is what lets a new Manager replace the running one, and what the OS
image's `presigned`/`preprocessed` import depends on.

```bash
eval "$(./scripts/fetch-signing-env.sh)"     # writes the keystore to a private runtime dir
./scripts/fetch-signing-env.sh --clean       # right after the build, always
```

Never print the exported values; never write the keystore or passwords into the repo or a shell
profile. If the fetch fails, ABORT - if `build.sh` asks "Continue without signing?", answer no. An
unsigned Manager cannot update any kiosk and cannot go in an OS image.

Note `RELEASING.md` in EvTrackFrontDesk names `evtrack/android/signing`; that secret is not
readable. The script's `evtrack/frontdesk/android-signing` is the live one.

## Preconditions (abort if any fails)

- `origin/master` contains `origin/beta` (pr-main done). Claude builds from a detached
  `git checkout --detach origin/master`, never on the `master` branch itself.
- Everything intended is already promoted (pr-main).
- `gh auth status` logged in.
- `aws sts get-caller-identity --profile "${EVTRACK_RELEASES_AWS_PROFILE:-evtrack-releases}"` works.
- `apksigner` and `aapt2` on PATH - `publish-release.sh` needs them and does NOT find them itself:
  `export PATH="$HOME/Android/Sdk/build-tools/37.0.0:$PATH"`.

## Step 1 - Check the version and notes

VERSION and the RELEASE.md entry were written on dev and merged forward; this skill writes neither.

```bash
cat VERSION
git tag --list 'v[0-9]*' | sed -E 's/^v//; s/-.*$//' | sort -t. -k1,1n -k2,2n -k3,3n | tail -1
awk "/^## \[$(cat VERSION)\]/{f=1; print; next} /^## \[/{f=0} f" RELEASE.md
```

- VERSION must be above every released version except its own beta (`v<VERSION>-beta` is
  expected; `v<VERSION>` must not exist).
- The entry must exist and be dated (not `unreleased`).

If either fails, STOP: the fix is on dev (bump, or write the entry there), then pr-beta and
pr-main again. Never bump or edit RELEASE.md on master.

## Step 2 - Build

```bash
eval "$(./scripts/fetch-signing-env.sh)" && ./build.sh --clean
./scripts/fetch-signing-env.sh --clean
```

Expect ONE signed universal APK, staged as `dist/evtrack-kiosk-manager-universal-release.apk`.
`push-release.sh` checks its versionCode against VERSION with aapt2.

Confirm before going on:

```bash
apksigner verify --print-certs dist/evtrack-kiosk-manager-universal-release.apk | grep SHA-256
# must be 29b5f0b45d9a3d67a15460f9f94444f78288fc7c211bbc95c01391fd8df2a8ab
```

## Step 3 - The approval pause

Show the RELEASE.md entry, the version and the tag (`v<VERSION>`), and the commands below. STOP for an explicit yes.

## Step 4 - The owner tags, pushes and publishes

Claude never runs these (the guard blocks them). The owner, in a terminal:

```bash
git checkout master && git pull --ff-only
./release.sh                       # checks the entry, tags v<VERSION>, commits nothing
./push-release.sh                  # pushes the tag, waits for the GitHub Release, uploads the APK
export PATH="$HOME/Android/Sdk/build-tools/37.0.0:$PATH"
EVTRACK_RELEASES_AWS_PROFILE=evtrack-releases scripts/publish-release.sh <apk from the GitHub release>
```

`push-release.sh` uploads the APK that Claude built in Step 2 (`app/build/outputs/apk/release/`), so the owner runs it
in the same checkout. The publish-apks skill stages the APK from the GitHub release for the last line.

## Step 5 - Verify

```bash
git fetch origin --tags
git show "v$(cat VERSION):RELEASE.md" | grep "\[$(cat VERSION)\]"     # notes are in the tagged commit
gh release view "v$(cat VERSION)" --json url,assets \
  --jq '{url, apks: [.assets[].name | select(endswith(".apk"))]}'
aws s3 ls "s3://evtrack-releases/releases/evtrack-kiosk-manager/$(cat VERSION)/" --profile evtrack-releases
```

Pass: the tag carries the notes, the release lists the APK, and S3 has the APK and `manifest.json`. Never delete or
move a pushed tag; a bad release is fixed by new work on dev.

## Red Flags - STOP

- "Tag exists, delete and re-tag" - a published tag is immutable; bump on dev instead.
- "Bump it here on master, it's quicker" - VERSION and notes come from dev; master takes merges only.
- "Merge master back into beta/dev" - merges only go forward.
- "Continue without signing, fix it later" - an unsigned Manager is useless; abort.
- "Use 1.3.1, it reads better" - that is versionCode 1 after 5; see the versionCode trap.
- "Skip the notes approval, it's urgent" - it is the release's only human check.
- "Release from beta" - `release.sh` refuses; promote with pr-main first.
- "Promote it to stable while publishing" - publishing lands on BETA by design; promoting is a
  separate human action in ARCS admin.

## Quick reference

| Step | Command | Pass condition |
|---|---|---|
| Check | VERSION vs tags, RELEASE.md entry | above last release, entry dated |
| Build | `eval "$(./scripts/fetch-signing-env.sh)" && ./build.sh --clean` | 1 signed APK, cert `29b5f0b4…`; then `--clean` |
| Approve | show entry, version, tag, owner's commands | explicit yes |
| Tag + push (owner) | `./release.sh`, `./push-release.sh` | tag exists AND contains the notes entry; APK uploaded |
| Verify | `gh release view --json url,assets` | release URL with the APK |
| ARCS (owner) | publish-apks: Claude stages, owner publishes | S3 verified + registration succeeded |
