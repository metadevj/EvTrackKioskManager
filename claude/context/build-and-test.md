# Build and test

| What | Command | Notes |
|---|---|---|
| Debug build | `./gradlew assembleDebug` | JDK 17 (`build.sh` pins it); a JRE-only `java` fails the toolchain check |
| Compile only | `./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin` | the quickest check of a code change |
| Lint | `./gradlew lintRelease` | judge by `app/build/reports/lint-results-release.xml`, not the BUILD line |
| Signed release | `eval "$(AWS_PROFILE=evtrack-releases ./scripts/fetch-signing-env.sh)"`, `./build.sh --clean`, `./scripts/fetch-signing-env.sh --clean` | cert must be `29b5f0b4…a8ab` (`apksigner verify --print-certs`) |
| Publish-script test | `scripts/test/publish-release-test.sh` | the only automated test |
| Guard tests | `TMPDIR=~/data/tmp python3 -I claude/hooks/test_guard.py` | after any change to `claude/hooks/guard.py` |

**No unit tests.** There is no `app/src/test`; say so instead of implying tests ran.

**On a kiosk.** A user-build kiosk refuses a lower versionCode, and the Manager in the OS image is a system app: a
bench build installs over it with the SDK's adb (`~/Android/Sdk/platform-tools/adb install -r`) only when signed with
the release key and at least the installed version, and only when the owner asks. `adb uninstall
com.evtrack.kioskmanager` then removes just the update. Read the outcome with `logcat -s UpdateManager ApkDownloader
ApkInstaller`.
