# Claude hooks

Shared Claude Code hooks: scripts Claude Code runs around Claude's tool calls, so that the project's hardest rules are
enforced rather than only written down. Added 2026-12-02 at the owner's request (from AxLobby; Kiosk Manager's
release scripts added 2026-12-07).

| File | What it is |
|---|---|
| `guard.py` | The PreToolUse guard: runs before every Bash, Write, Edit, MultiEdit and NotebookEdit call and blocks the ones below, telling Claude why and what to do instead. |
| `settings.json` | The wiring: the `hooks` block that `scripts/setup_claude.sh` merges into each developer's `.claude/settings.json`. |
| `test_guard.py` | Its tests: `python3 -I claude/hooks/test_guard.py` (set `TMPDIR` to the data drive, for example `TMPDIR=~/data/tmp`). |

## What the guard blocks

1. **`beta` and `master` are the developer's** (`claude/rules/git.md`): `git commit`, `merge`, `push`, `tag`, `rebase`,
   `cherry-pick`, `revert` or `am` while the checkout is on `beta` or `master` (also through `cd` or `git -C`); a push
   to `beta` or `master` from any branch; a force-push, a `+ref` or `:ref` push, deleting a branch or a tag; and, on any
   branch, the release scripts (`release.sh`, `push-release.sh`, `scripts/publish-release.sh`, `publish-cdn.sh`, and
   other EvTrack repos' `promote.sh`), `pr-beta.sh --merge` and `gh pr merge`.
2. **`.claude/`, `.env` and secrets never reach git**: `git add` of anything in `.claude/`, `.env` (but not
   `.env.example`), `local.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.pem`, `*.key`; `git add -f`; and
   `git commit` while one of them is staged.
3. **No temporary files on the OS drive**: Write, Edit or NotebookEdit under `/tmp` or `/var/tmp` (the session
   scratchpad included); in the shell a redirect there, `cp`, `mv`, `mkdir`, `touch`, `tee`, `rm`, `curl -o`, `unzip`
   and the like with a path there, `TMPDIR=/tmp`, and `mktemp` without a folder elsewhere. Reading `/tmp` (`ls`, `du`,
   `cat`) is fine. Use `~/data/tmp/claude/<project>-<date>/` or `TMPDIR=~/data/tmp`.
4. **The SDK adb**: an `adb` that is not the SDK's `platform-tools/adb` (found through `ANDROID_HOME`,
   `ANDROID_SDK_ROOT`, `local.properties`' `sdk.dir` or `~/Android/Sdk`), such as the distro's `/usr/bin/adb` that a
   bare `adb` resolves to. No SDK found: nothing is blocked.

It reads shell commands word by word, quotes respected and heredoc bodies skipped, so a commit message that mentions
`master` is not a push to master. It cannot see inside `bash -c "..."`, `eval` or the scripts Claude runs, and lets
through anything it cannot parse: it is a guard, not a sandbox, and the rules still apply in full. The owner's own
commands (typed in a terminal, or with `!` in Claude Code) are not affected.

## Setting it up

`scripts/setup_claude.sh` merges `settings.json` into `.claude/settings.json` (replacing an earlier copy of ours,
keeping everything else) along with linking the commands, agents and skills; `--check` reports whether it is in place.
Claude Code reads hooks when a session starts: start a new session (or review them in `/hooks`) after setup. It needs
`python3` on the PATH; where there is none (some Windows machines) the hook errors without blocking, so the rules are
then only written ones.

## Changing it

Add the test to `test_guard.py` first and watch it fail, then change `guard.py`. A false block (a harmless command
stopped) is a bug: add it to the tests as an allowed command. Update this file and `claude/index.md` when what the guard
blocks changes.
