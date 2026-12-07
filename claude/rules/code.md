# Rule: code

Detailed in `CLAUDE.md` (Conventions, Key invariants) and the `claude/context/` files.

- Groovy Gradle DSL (never `.kts`); AGP 8.5.x, Kotlin 1.9.x, JDK 17; minSdk 26, compile/target 34.
- Dependencies stay minimal: androidx core/appcompat/constraintlayout/material/lifecycle + coroutines. No Compose,
  no Firebase, no OkHttp: `HttpURLConnection` + `org.json`, XML layouts, strings in `res/values/strings.xml`.
- Silent installs need Device Owner; snapshot the installed APK to `last_good.apk` BEFORE installing, and restore it
  on failure.
- Only `*.apk` files from an ARCS release are installed (`ArcsFile.isApk`): releases also carry other platforms'
  builds.
- Cross-app entry points (`InstallRequestReceiver`, `LockdownRequestReceiver`) stay guarded by the signature
  permission; `InstallResultReceiver` stays `exported=false` and is targeted by explicit component.
- The ARCS licence comes from `local.properties` into `BuildConfig`; never into source.
- Releases must stay signed with the shared `evtrack-release` key (cert `29b5f0b4…`), or the Manager cannot replace
  itself and the OS image import breaks.
- New library, reflection or R8 rule: smoke-test the signed release build on a kiosk.
