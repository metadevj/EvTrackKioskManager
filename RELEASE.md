# Release Notes

All notable changes to EvTrack Kiosk Manager are documented here.
This file is the source for GitHub release notes when publishing a release.

---

## [1.3.5] - unreleased

### Changed
- `publish-release.sh` and `publish-cdn.sh` publish from master only (`--dry-run` works anywhere): ARCS keeps
  one build per VERSION, so a beta build published first blocked the main release (1.3.2, 1.3.3).
- `push-release.sh` on beta no longer suggests publishing; it says the pre-release stays on GitHub.

## [1.3.4] - 2026-12-07

### Fixed
- Install only APKs from an ARCS release. Lobby releases also carry the Windows installer, which the
  Manager downloaded as the APK and Android refused, again on every retry.
- Download logs no longer carry the signed ARCS URL (its signature and key id); they show the URL without its query.

### Changed
- Merge forward only (dev -> beta -> master); VERSION is bumped on dev when work starts, and the
  release notes are written on dev.
- Spec-driven development with Superpowers; shared Claude rules, context and a guard hook in `claude/`
  (`scripts/setup_claude.sh`).

## [1.3.3] - 2026-12-02

### Changed
- Installs are user installs, so the launcher adds a home screen icon
- Kiosk app setting (FrontDesk or Lobby); no installs on their own
- Beta is a pre-release, master the main release; only master goes to ARCS

## [1.3.2] - 2026-12-01

### Changed
- Gitignore resume.txt
- Version bump
- Rename AxLobby to Lobby; larger titles on the choice buttons
- Install page: "no release yet", and no Install without a release
- Brand the app with AxLobby's look
- Add AxLobby, and a paged install screen
- CLAUDE.md: bring up to date with ARCS, IPC, lockdown and release flow
- push-release.sh: accept beta too
## [1.3.1] - 2026-10-06

### Changed
- Release from beta as well as master, with a branch-suffixed tag
- Docs: versionCode is now derived from the whole version
- Bump to 1.3.1; derive versionCode from the whole version
- WORKFLOW: feature -> dev -> beta -> master
- Skills: dev -> beta -> master, not a rename of dev
- Release skills in claude/, local context ignored
- Settings screen: Manager update and Device Owner move off the main screen
- Self-update the Manager from ARCS, by hand
## [1.2.5] - 2026-10-05

### Added
- The Manager can hand Device Owner back, with a script to drive it.
- Releases are published to ARCS and registered there, so a new Kiosk Manager
  no longer needs a new OS image once self-update ships.

### Changed
- Signing material is fetched from AWS Secrets Manager per build
  (`scripts/fetch-signing-env.sh`) instead of a local `keys.sh`, which no
  longer exists on the build machine.
- `build.sh` pins JDK 17; the machine default java-21 is JRE-only and fails
  the build.

### Fixed
- The publish script refuses debug-signed APKs and ones whose versionName
  does not match `VERSION`, and never uploads after a failed existence check.

## [1.1.4] - 2026-09-15

### Added
- Install the Emirates ID build of FrontDesk as well as the standard one, on either the main or the
  beta channel: four install options instead of two.

### Changed
- Releases are now discovered through ARCS rather than the public CDN at downloads.evtrack.com.
  Publishing moved to ARCS some releases ago and that CDN was frozen from then on, so every kiosk
  has been told 2.24.5366 was the newest build while beta had reached 2.30.5374. Devices see the
  current releases again.
- A device is no longer locked down until FrontDesk says it should be. FrontDesk pins itself as soon
  as the Manager allows it to, so granting that permission on every boot was itself the lockdown,
  and it applied to kiosks nobody had paired yet. FrontDesk now decides, being the only side that
  knows whether the kiosk is paired and what the server asked for.

### Fixed
- A device that lost its FrontDesk is no longer reinstalled onto a different channel, or moved
  backwards onto an older build than the one it already had.
- A download is no longer reported as failed when the file was in fact written.

---

## [1.0.2] - 2026-07-06

### Added
- Release pipeline: `VERSION` file (single source of truth), `scripts/bump-version.sh`,
  `release.sh`, `push-release.sh`, and a GitHub Actions workflow that publishes a
  GitHub Release on every `v*` tag.
- APK naming convention `evtrack-kiosk-manager-universal-release.apk` (CDN-consistent,
  mirrorable, stable `releases/latest/download/` permalink).

### Notes
- First public GitHub release of the Device-Owner Kiosk Manager: installs / updates /
  recovers the FrontDesk kiosk app from the CDN (silent install, rollback), enforces
  kiosk lock-task lockdown, signature-gated install trigger, and first-boot bootstrap.
- Releases are cut from `master` only.
