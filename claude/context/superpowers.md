# Spec and plan house style

## Specs

- Plain, short sentences; the owner's decisions as a dated list (`2026-12-07: only *.apk files are installed`).
- Name the files and classes the design touches, and what stays unchanged.
- Say how it will be verified: build, lint, and the kiosk check (what to do on the bench Pi or ROCK 5, what to read in
  logcat).
- Say what is out of scope, especially phase-2 work (`onServerPushTrigger()`, the watchdog) that must stay a seam.

## Plans: Global Constraints (copy into every plan)

1. Work on `dev` (or a feature branch); never commit, merge, push or tag on `beta` / `master`.
2. Task 1 bumps VERSION at the level the spec names and commits it.
3. No new dependencies beyond `claude/rules/code.md`; no Compose, no OkHttp, Groovy Gradle.
4. Every task ends with `./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin` passing; the last with
   `./gradlew lintRelease` and the kiosk check from the spec.
5. Logs follow `claude/rules/privacy.md`: no signed URLs, licences or keys.
6. The last task writes the `RELEASE.md` entry for VERSION and updates the `claude/context/` files the work changed.
