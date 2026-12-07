# Rule: working with the owner

- **Spec first.** New features and behaviour changes start as a design spec (`claude/specs/`, Superpowers
  brainstorming) and an implementation plan (`claude/plans/`), approved by the owner before code is written
  (`claude/superpowers.md`). A one-line fix or a bug with an obvious cause needs no spec; say so when skipping it.
- **The owner decides.** A product, design or scope question is the owner's: ask it (one question at a time when
  brainstorming) and record the answer, dated, in the spec or context file. Do not settle it by judgement.
- **Evidence before claims.** Before saying something works, is fixed or passes, run the commands from
  `claude/context/build-and-test.md` that cover the change and show the result. This app has no unit tests: say
  plainly what was only compiled, what ran on a kiosk, and what was not run.
- **Security review before landing.** Run the `security-reviewer` agent (`/review-security`) on a change before it
  lands on `beta` (pr-beta does), and fix its `high` findings first.
- **Report what changed.** End a piece of work with the files changed, what was verified, what was not, and anything
  left for the owner (kiosk checks, releases, ARCS promotion).
- **Kiosks are shared and live.** The Manager is Device Owner: never clear its data, remove the Device Owner, wipe or
  factory-reset a kiosk, or uninstall FrontDesk/Lobby without the owner's go. APKs reach kiosks through the Manager and
  ARCS; installing a build by adb is a one-off the owner asks for. Stop driving a kiosk when the owner is using it.
- **Keep the knowledge current.** A change that alters what a `claude/context/` file says updates that file in the same
  change; a new area gets a new file and its rows in `CLAUDE.md` and `claude/index.md`.
