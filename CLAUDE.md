# CLAUDE.md

Guidance for Claude Code when working in this repository.

## Rules (every task)

@claude/rules/git.md
@claude/rules/working.md
@claude/rules/where-things-go.md
@claude/rules/code.md
@claude/rules/privacy.md

**Spec-driven, with Superpowers:** new features and behaviour changes start as a spec in `claude/specs/` and a
plan in `claude/plans/`; read [`claude/superpowers.md`](claude/superpowers.md) before any Superpowers skill.
Shared Claude material is indexed in [`claude/index.md`](claude/index.md); run `scripts/setup_claude.sh` once
after cloning (links the skills, wires the hooks).

## Context index

| File | What it covers |
|---|---|
| [`claude/context/build-and-test.md`](claude/context/build-and-test.md) | Build, lint, signed release, tests, bench installs on a kiosk |
| [`claude/context/superpowers.md`](claude/context/superpowers.md) | Spec and plan house style, Global Constraints |

## What this is

**EvTrackKioskManager** — a small, stable **Device Owner** app for the EvTrack Android 14
kiosk fleet (Raspberry Pi 5). It manages the lifecycle of the main kiosk app
`com.evtrack.frontdesk`: install, update (with SHA-256 verify), and rollback from ARCS.
It also grants kiosk lockdown on FrontDesk's behalf and can update itself. It is
deliberately minimal and rarely changed.

**Triggers:** installs happen from the manual buttons in `MainActivity`, from FrontDesk via a
signature-gated broadcast (`ipc/InstallRequestReceiver`, a pinned `{version, build}`). Nothing
installs on its own: there is no install at boot or provisioning (the fresh-device bootstrap of
#31 was removed; the technician installs the kiosk app). Direct server-push is **phase 2** — do
NOT implement it; keep the seam at `UpdateManager.onServerPushTrigger()` clean.

## Conventions (match sibling app EvTrackFrontDeskBeta)

- Groovy Gradle DSL (`build.gradle`, `settings.gradle` — never `.kts`).
- Gradle wrapper 8.13, AGP 8.5.x, Kotlin 1.9.x, Java 17.
- Package / namespace / applicationId: `com.evtrack.kioskmanager`.
- minSdk 26, compileSdk 34, targetSdk 34.
- Version: root `VERSION` file is the single source of truth. Bump it on `dev` when new
  work STARTS, at the level of the work (`scripts/bump-version.sh build|minor|major`), never on
  `beta`/`master`. versionCode = `MAJOR*10000 + MINOR*100 + BUILD` (1.3.1 → 10301) — see
  `app/build.gradle`.
- Merges go forward only: `dev` → `beta` → `master`, never back. RELEASE.md notes are written on
  `dev`; `beta`/`master` take merges and tags only (WORKFLOW.md).
- Dependencies stay MINIMAL: androidx core/appcompat/constraintlayout/material/lifecycle +
  kotlinx-coroutines-android. **No Firebase, no Compose, no OkHttp** — plain
  `HttpURLConnection` + `org.json`, XML layouts.

## Layout

`app/src/main/java/com/evtrack/kioskmanager/`

- `MainActivity.kt` — manual UI: Device Owner status, installed version, and an install button
  per channel (Main = "latest", Beta) × flavour (Normal, Eida).
- `SettingsActivity.kt` — device-level actions kept off the main screen (Manager self-update,
  release Device Owner).
- `ManagerUpdateActivity.kt` — manual self-update of the Manager from ARCS.
- `AdminReceiver.kt` — `DeviceAdminReceiver`; holds Device Owner.
- `cdn/CdnClient.kt` — discovery → `ReleaseMeta`, per `Flavour` and channel.
- `cdn/arcs/` — ARCS catalogue client, licence credentials, request proof signing.
- `update/ApkDownloader.kt` — stream + SHA-256 verify.
- `update/ApkInstaller.kt` — silent `PackageInstaller` install/uninstall; async→suspend bridge.
- `update/InstallResultReceiver.kt` — receives PackageInstaller result, resolves the bridge.
- `update/UpdateManager.kt` — orchestration + last-known-good rollback; phase-2 stubs.
- `update/SelfUpdater.kt` — finds/installs a newer Manager build on ARCS.
- `ipc/` — FrontDesk → Manager entry points and their durability:
  - `InstallRequestReceiver` / `LockdownRequestReceiver` — signature-permission-gated broadcasts.
  - `PendingInstall` — durable request record in `filesDir/pending_install.json` (retry queue).
  - `InstallService` — foreground service that executes a `PendingInstall`.
  - `BootReceiver` — starts the kiosk app (`LockdownManager.startKioskApp`), or resumes a
    pending install first.
  - `PackageReplacedReceiver` — re-applies lockdown after the Manager replaces itself.
- `lockdown/` — `LockdownManager` (lock-task allowlist as Device Owner) + `LockdownState`.
- `provisioning/` — QR/NFC Device Owner provisioning activities (Android 12+).
- `KioskApp` — the device's kiosk app (FrontDesk or Lobby), set by the technician in Settings;
  boot and launch follow it. Default `KioskApp.DEFAULT` (FrontDesk): changing
  the standard app is a Manager release that changes it; a technician's choice is kept. The
  other app stays installed and paired.

## Key invariants

- **Silent install requires Device Owner.** Provision with
  `adb shell dpm set-device-owner com.evtrack.kioskmanager/.AdminReceiver` (device must
  have NO accounts), or via QR/NFC (`provisioning/`). On the fleet it is baked into the OS
  image (EvTrackOS issue #27). Hand a device back with `scripts/release-device-owner.sh`.
- **Releases are discovered from ARCS**, not the old public CDN at downloads.evtrack.com
  (frozen at 2.24.5366). Normal and Eida share one package and differ only by the
  `-releaseEida.apk` filename suffix, so they are mutually exclusive.
- **ARCS licence is a credential.** It comes from `arcs.licenseJwt` in `local.properties`
  (gitignored) into `BuildConfig`. Never commit it or move it into source.
- **Rollback:** snapshot the installed APK to `filesDir/apks/last_good.apk` BEFORE
  installing; reinstall it on failure.
- **Lockdown:** FrontDesk uses `lockTaskMode="if_whitelisted"`, so granting the lock-task
  allowlist IS the lockdown. Only grant it when FrontDesk has said lockdown is on.
- `InstallRequestReceiver` / `LockdownRequestReceiver` are guarded by the signature-level
  permission `com.evtrack.kioskmanager.permission.INSTALL_REQUEST` (shared evtrack-release key).
- `InstallResultReceiver` is `exported=false` and targeted by explicit component.

## Build

```
./gradlew assembleDebug
```

Signed release: `eval "$(./scripts/fetch-signing-env.sh)"` then `./build.sh --clean` (JDK 17;
signed with the shared evtrack-release key from AWS Secrets Manager). Install on one device with
`scripts/install.sh <serial>`.

No unit tests/linters configured (`scripts/test/` holds a publish-script test only). Requires
Android SDK (`local.properties` `sdk.dir` or `ANDROID_HOME`).

## Branching & release

`feature/*` → `dev` → `beta` → `master`, forward only — see `WORKFLOW.md`. VERSION and the
`RELEASE.md` entry are written on `dev`; releases are tagged on `beta` (`vX.Y.Z-beta`) and
`master` (`vX.Y.Z`) via `release.sh` / `push-release.sh`. `scripts/publish-release.sh` uploads to `evtrack-releases` and
registers with ARCS (beta channel; an admin promotes to stable). `publish-cdn.sh` is still
needed because QR provisioning downloads the Manager from the CDN. See `docs/ARCS-RELEASES.md`.

These steps have skills in `claude/skills/` (linked into `.claude/` by `scripts/setup_claude.sh`):
`pr-beta`, `pr-main`, `cut-release`, `publish-apks`, `ship`. Claude checks, gates and builds; merges into
`beta`/`master`, tags, release scripts and publishing are the owner's (`claude/rules/git.md`).

## Issue map

scaffold #21 · CDN updater #22 · install+rollback #23 · watchdog #24 (stub
`checkManagedAppHealth()`) · UI #25 · server-push #26 (stub `onServerPushTrigger()`) ·
OS integration/auto-provision #27 · bootstrap on fresh device #31 (removed: the technician installs).
