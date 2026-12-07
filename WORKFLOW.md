# Development Workflow

Daily development and release workflow for the **EvTrack Kiosk Manager**
(`com.evtrack.kioskmanager`) — the Device-Owner app that installs / updates /
recovers the FrontDesk kiosk app and enforces kiosk lockdown.

## Branching

```
feature/*  →  dev  →  beta  →  master
```

| Branch | Purpose |
|--------|---------|
| `feature/*` | Larger pieces of work, cut from `dev` |
| `dev`       | Day-to-day development and on-device testing |
| `beta`      | Integration and bench testing — **pre-release** `v<VERSION>-beta` |
| `master`    | Production — **main release** `v<VERSION>` (GitHub "Latest") |

**Merge forward only: `dev` → `beta` → `master`. Never merge back.** Everything `beta`
and `master` carry is written on `dev`, so they only ever receive merges and tags:

1. **Start the work on `dev`:** bump VERSION first, at the level the work warrants
   (`./scripts/bump-version.sh build|minor|major`, see [Versioning](#versioning)), and commit it.
2. **Do the work** on `dev` (or a feature branch off it).
3. **Write the notes on `dev`:** `./release.sh` drafts and commits the RELEASE.md entry for VERSION.
4. **Land on `beta`** and bench-test the pre-release: `release.sh` on `beta` tags `v<VERSION>-beta`.
5. **Promote `beta` to `master`** and cut the main release with the same VERSION: `release.sh` on
   `master` tags `v<VERSION>`.

Each tag is its own signed build. On GitHub the beta tag is a pre-release and never "Latest"; the
master tag is the main release and becomes "Latest".

```bash
git checkout beta   && git merge dev  && git push origin beta     # land work for bench testing
git checkout master && git merge beta && git push origin master   # promote for release
```

Nothing is committed on `beta` or `master`, so `dev` never falls behind and needs no merge
back. The next piece of work starts with the next bump on `dev`.

### Claude Code skills

The steps above have skills, with their gates and guards, in `claude/skills/`. Claude runs the checks, gates
and builds; every merge into `beta`/`master`, tag, release script and publish is the developer's, and the skill
hands over the exact commands (`claude/rules/git.md`, enforced by `claude/hooks/guard.py`):

| Skill | Runs from | Does |
|-------|-----------|------|
| `pr-beta` | `dev` or `feature/*` | check the bump and notes, gate, push, open the PR; the developer merges |
| `pr-main` | `beta` only | show what promotes, gate `beta`'s tree; the developer merges to `master` |
| `cut-release` | `master` | check, signed build; the developer tags, pushes and publishes |
| `publish-apks` | — | stage the APK from the GitHub release; the developer publishes to ARCS |
| `ship` | — | all three phases, one approval for the plan, the developer's steps handed over |

`claude/` is the shared, reviewable copy and is committed (index: `claude/index.md`). `/.claude/` is
gitignored and personal; `scripts/setup_claude.sh` links the shared skills into it and wires the hooks.
New work is spec-driven with the Superpowers plugin: `claude/superpowers.md`.

## Development

```bash
./gradlew assembleDebug      # build debug APK
./gradlew installDebug       # build + install on connected device
./gradlew lintDebug          # lint
```

Commit convention: `feat:` / `fix:` / `chore:` / `docs:` / `refactor:` / `perf:`.

## Versioning

Single source of truth is the root **`VERSION`** file (`MAJOR.MINOR.BUILD`).
`app/build.gradle` reads it: `versionName` = the full string, `versionCode` =
`MAJOR*10000 + MINOR*100 + BUILD`, so the code rises with the version itself:

| VERSION | versionCode |
|---------|-------------|
| 1.2.5   | 10205 |
| 1.3.1   | 10301 |
| 2.0.0   | 20000 |

**Bump when new work starts, on `dev`**, at the level of the work: `build` for fixes and small
changes, `minor` for features, `major` for breaking changes. A bump that turns out too small is
raised on `dev` before the work lands on `beta`. `beta` and `master` are never bumped
(`bump-version.sh` refuses there), and `release.sh` on `dev` refuses a VERSION that is not above
the last released tag.

Keep **MINOR and BUILD each below 100**, or the arithmetic collides (1.2.100
and 1.3.0 would both be 10300). Any version you pick must be numerically
greater than the last released one — Android refuses a lower `versionCode` as
a downgrade, and the Manager's self-update is upgrade-only.

> Before 1.3.1 the code was the BUILD component alone, so it only stayed
> monotonic while that one number never went down (1.2.5 was code 5). Codes
> under the new scheme start at 10301, well clear of every old one.

```bash
./scripts/bump-version.sh          # increment build number (1.0.2 -> 1.0.3)
./scripts/bump-version.sh minor    # bump minor  (1.0.2 -> 1.1.3)
./scripts/bump-version.sh major    # bump major  (1.0.2 -> 2.0.3)
```

## APK naming convention

The build emits a single **universal** APK (no ABI splits) at
`app/build/outputs/apk/release/app-release.apk`. Following the EvTrack-wide
scheme `<app-slug>-universal-release.apk` (cf. FrontDesk's
`evtrack-front-desk-universal-release.apk`), `build.sh` stages it and
`push-release.sh` publishes it as:

```
evtrack-kiosk-manager-universal-release.apk
```

Same name the CDN uses under `evtrack-kiosk-manager/<version>.<build>/…`, so a
GitHub asset mirrors to the CDN with no rename (needed for QR provisioning), and
the stable permalink works:

```
https://github.com/metadevj/EvTrackKioskManager/releases/latest/download/evtrack-kiosk-manager-universal-release.apk
```

## Releasing

VERSION and the RELEASE.md entry already came from `dev` (see [Branching](#branching)).

```bash
git checkout master && git merge beta  # 1. promote beta (which already carries dev)
./build.sh --clean                     # 2. build the signed release APK
./release.sh                           # 3. tag v<VERSION> (v<VERSION>-beta on beta)
./push-release.sh                      # 4. push branch + tag, upload the APK
```

On `beta` and `master`, `release.sh` only tags: it refuses a VERSION already tagged, a missing
or undated RELEASE.md entry, and uncommitted changes. On `master` the VERSION is the one the beta
pre-release used. Pushing the `v*`
tag triggers `.github/workflows/release.yaml`, which creates the GitHub Release
from the matching `RELEASE.md` section; `push-release.sh` attaches the APK.

### Signing

Signed with the **shared** `evtrack-release` keystore (same key as FrontDesk),
driven entirely by environment variables — nothing secret lives in-tree:

```
EVTRACK_KEYSTORE_FILE   EVTRACK_KEYSTORE_PASSWORD
EVTRACK_KEY_ALIAS       EVTRACK_KEY_PASSWORD
```

`build.sh` sources these from `keys.sh` (override path via `EVTRACK_KEYS_SH`).

## Publishing to the CDN

**Only the master build is published** (CDN and ARCS); both scripts refuse other branches except with
`--dry-run`. ARCS keeps one build per VERSION and refuses different bytes for it, so a beta build
published first would block the main release. The beta pre-release stays on GitHub; bench-test the
master build through ARCS's BETA channel before promoting it to STABLE.

Separately from the GitHub release, the same signed APK is published to the
EvTrack APK CDN (`downloads.evtrack.com/public/apk`) — what QR provisioning and
fresh-device bootstrap pull from. Run it as its own step after a release:

```bash
./publish-cdn.sh              # publish dist/<apk> to the CDN
./publish-cdn.sh --dry-run    # stage + show the rclone plan, upload nothing
```

It follows the live CDN convention — **version sorted by folder, constant
filename**:

```
evtrack-kiosk-manager/<version>.<build>/evtrack-kiosk-manager-universal-release.apk
evtrack-kiosk-manager/latest/evtrack-kiosk-manager-universal-release.json
    { name, version, build, sha256 }
```

version/build come from `VERSION` (1.0.2 → version `1.0`, build `2`). Upload is
`rclone copy` (no deletes — old versions are kept). Requires `S3/rclone.conf`
with an `[evtrack-downloads]` R2 remote — copy `S3/rclone.conf.example` and fill
in the Cloudflare R2 credentials (the real config is gitignored).

## Publishing to ARCS

The same signed APK is also registered in ARCS, which is where kiosks look for Kiosk Manager
updates. Run it after `publish-cdn.sh`:

```bash
EVTRACK_RELEASES_AWS_PROFILE=evtrack-releases scripts/publish-release.sh             # upload + register
EVTRACK_RELEASES_AWS_PROFILE=evtrack-releases scripts/publish-release.sh --dry-run   # show the plan only
```

A new release lands on **BETA**. Kiosks only self-update from **STABLE**, so nothing rolls out until
an ARCS admin promotes the release (Admin > Releases). The branch a release was cut from does not
decide the channel — every publish lands on beta, and promotion is a deliberate human step after
the build has run on a bench kiosk.

Self-update is **manual**: Settings (gear) → Kiosk Manager update → Main or Beta. There is no
scheduled or boot-time check anywhere in the app. Full details, including the self-update
contract: [docs/ARCS-RELEASES.md](docs/ARCS-RELEASES.md).

## Quick reference

| Task | Command |
|------|---------|
| Debug build | `./gradlew assembleDebug` |
| Install debug | `./gradlew installDebug` |
| Release build | `./build.sh --clean` |
| Bump version | `./scripts/bump-version.sh` |
| Release notes (dev) / tag (beta, master) | `./release.sh` |
| Release dry run | `./release.sh --dry-run` |
| Push release | `./push-release.sh` |
