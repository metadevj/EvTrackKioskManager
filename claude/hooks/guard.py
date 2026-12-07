"""PreToolUse hook: blocks the tool calls the project's rules forbid (claude/hooks/README.md).

Claude Code runs it before every Bash, Write, Edit, MultiEdit and NotebookEdit call, with the call as JSON on stdin.
Exit 2 blocks the call and shows stderr to Claude; exit 0 lets it through. Four guards:

1. beta and master are the developer's (claude/rules/git.md): no commit, merge, push, tag, rebase or cherry-pick on
   them, no push to them from anywhere, no force-push or branch/tag deletion, and never the RELEASE_SCRIPTS
   (release.sh, push-release.sh, publish-release.sh, publish-cdn.sh, promote.sh), pr-beta.sh --merge or gh pr merge.
2. .claude/, .env and secrets never reach git: no `git add` of them, no `git add -f`, no commit with one staged.
3. No temporary files on the OS drive (~/.claude/CLAUDE.md): no writes under /tmp or /var/tmp; use ~/data/tmp.
4. The SDK adb (~/Android/Sdk/platform-tools/adb), never a bare `adb` that resolves to another one.

It reads shell commands token by token (quotes respected, heredoc bodies skipped), so a commit message that mentions
master is not a push to master. It cannot see inside `bash -c "..."`, `eval` or scripts; those still rely on the
rules. Anything it cannot parse is let through: a guard, not a sandbox.
"""
import json
import os
import re
import shlex
import shutil
import subprocess
import sys

PROTECTED = ("beta", "master")
# Tag, release and publish scripts: release.sh tags on beta/master, push-release.sh pushes the tag and uploads,
# publish-release.sh registers with ARCS, publish-cdn.sh uploads to the CDN (promote.sh: other EvTrack repos).
RELEASE_SCRIPTS = ("release.sh", "promote.sh", "push-release.sh", "publish-release.sh", "publish-cdn.sh")
SEPARATORS = {";", "&&", "||", "|", "&", "|&", "(", ")", "\n", ";;"}
REDIRECTS = {">", ">>", ">|", "&>", "&>>"}
WRAPPERS = {"env", "sudo", "nohup", "time", "command", "exec", "nice", "stdbuf"}
SHELLS = {"bash", "sh", "zsh"}
TMP_ROOTS = ("/tmp", "/var/tmp")
TMP_WRITERS = {"cp", "mv", "mkdir", "touch", "tee", "rsync", "ln", "rm", "rmdir", "install", "unzip", "tar", "curl",
               "wget", "dd", "scp", "truncate", "7z"}
SECRET_SUFFIXES = (".jks", ".keystore", ".p12", ".pfx", ".pem", ".key")


class Blocked(Exception):
    pass


def block(rule, message):
    raise Blocked(f"Blocked by claude/hooks/guard.py ({rule}): {message}")


# --- parsing ----------------------------------------------------------------------------------------------------

HEREDOC = re.compile(r"<<-?\s*(['\"]?)([A-Za-z_][A-Za-z0-9_]*)\1")


def strip_heredocs(command):
    """Drops heredoc bodies (they are data, not commands); the `<<EOF` marker itself stays."""
    out, lines, i = [], command.split("\n"), 0
    while i < len(lines):
        line = lines[i]
        out.append(line)
        ends = [m.group(2) for m in HEREDOC.finditer(line)]
        i += 1
        for end in ends:
            while i < len(lines) and lines[i].strip() != end:
                i += 1
            i += 1  # the terminator
    return "\n".join(out)


def segments(command):
    """The simple commands in `command`, each a list of words (redirect operators kept as their own words)."""
    lex = shlex.shlex(strip_heredocs(command), posix=True, punctuation_chars=";&|()<>\n")
    lex.whitespace = " \t\r"
    lex.whitespace_split = True
    lex.commenters = ""
    tokens = list(lex)
    segs, cur = [], []
    for t in tokens:
        if t in SEPARATORS or (set(t) <= set(";&|()\n") and not set(t) <= set("<>")):
            if cur:
                segs.append(cur)
            cur = []
        else:
            cur.append(t)
    if cur:
        segs.append(cur)
    return segs


def split_command(words):
    """(assignments, program, args) after leading VAR=value words and wrappers such as `timeout 5` or `env`."""
    assigns, i = {}, 0
    while i < len(words):
        w = words[i]
        m = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)=(.*)$", w)
        if m:
            assigns[m.group(1)] = m.group(2)
            i += 1
        elif os.path.basename(w) in WRAPPERS:
            i += 1
            while i < len(words) and words[i].startswith("-"):
                i += 1
        elif os.path.basename(w) == "timeout":
            i += 1
            while i < len(words) and (words[i].startswith("-") or re.match(r"^[0-9.]+[smhd]?$", words[i])):
                i += 1
        else:
            break
    if i >= len(words):
        return assigns, None, []
    return assigns, words[i], words[i + 1:]


def expand(path, cwd):
    path = os.path.expandvars(os.path.expanduser(path))
    return os.path.normpath(path if os.path.isabs(path) else os.path.join(cwd, path))


# --- 1 and 2: git -----------------------------------------------------------------------------------------------

def current_branch(cwd):
    try:
        p = subprocess.run(["git", "-C", cwd, "branch", "--show-current"], capture_output=True, text=True, timeout=5)
        return p.stdout.strip() if p.returncode == 0 else None
    except (OSError, subprocess.SubprocessError):
        return None


def secret_path(path):
    """Why `path` must never be committed, or None."""
    parts = path.replace("\\", "/").split("/")
    name = parts[-1]
    if ".claude" in parts:
        return ".claude/ is personal"
    if name == ".env" or (name.startswith(".env.") and name != ".env.example"):
        return ".env holds per-machine settings"
    if name == "local.properties":
        return "local.properties holds machine paths and keys"
    if name.lower().endswith(SECRET_SUFFIXES):
        return "it looks like a key or certificate"
    return None


def staged_files(cwd):
    try:
        p = subprocess.run(["git", "-C", cwd, "diff", "--cached", "--name-only"], capture_output=True, text=True,
                           timeout=5)
        return p.stdout.split() if p.returncode == 0 else []
    except (OSError, subprocess.SubprocessError):
        return []


def check_git(args, cwd):
    # Global options before the subcommand; -C changes the directory the branch is read from.
    i = 0
    while i < len(args) and args[i].startswith("-"):
        if args[i] in ("-C", "-c", "--git-dir", "--work-tree", "--namespace") and i + 1 < len(args):
            if args[i] == "-C":
                cwd = expand(args[i + 1], cwd)
            i += 2
        else:
            i += 1
    if i >= len(args):
        return
    sub, rest = args[i], args[i + 1:]
    opts = [a for a in rest if a.startswith("-")]
    plain = [a for a in rest if not a.startswith("-")]
    rule1 = "beta and master are the developer's"

    if sub == "push":
        if any(o in ("-f", "--force", "--mirror", "-d", "--delete") or o.startswith("--force") for o in opts):
            block("git", "force-push and deleting remote branches or tags rewrite shared history; never do it "
                         "(claude/rules/git.md).")
        for ref in plain[1:]:
            if ref.startswith("+") or ref.startswith(":"):
                block("git", f"`{ref}` would force-push or delete a remote ref and rewrite shared history; never "
                             "do it (claude/rules/git.md).")
            dst = ref.split(":")[-1].removeprefix("refs/heads/")
            if dst in PROTECTED:
                block("git", f"{rule1}: never push to {dst}. Push dev or a feature branch and open a pull request "
                             "(claude/rules/git.md).")
    if sub == "branch" and any(o in ("-d", "-D", "--delete") for o in opts):
        block("git", "deleting a branch can rewrite what others rely on; never do it (claude/rules/git.md). Ask "
                     "the owner.")
    if sub == "tag" and any(o in ("-d", "--delete") for o in opts):
        block("git", "deleting a tag would rewrite a release; never do it (claude/rules/git.md). Ask the owner.")

    writes = sub in ("commit", "merge", "push", "rebase", "cherry-pick", "revert", "am")
    if sub == "tag" and plain and not any(o in ("-l", "--list", "-v", "--verify", "-n") for o in opts):
        writes = True
    if writes:
        branch = current_branch(cwd)
        if branch in PROTECTED:
            block("git", f"{rule1}: the checkout is on {branch}, and Claude never runs `git {sub}` there. Stop and "
                         "tell the owner; work goes on dev or a feature branch (claude/rules/git.md, and the owner "
                         "may be using this checkout: say what you are about to do).")

    if sub == "add":
        if any(o in ("-f", "--force") for o in opts):
            block("git", "`git add -f` adds git-ignored files: .claude/, .env, local.properties and keys must "
                         "never be committed (claude/rules/git.md).")
        for p in plain:
            why = secret_path(p)
            if why:
                block("git", f"never commit {p}: {why} (claude/rules/git.md, where-things-go.md).")
    if sub == "commit":
        for p in staged_files(cwd):
            why = secret_path(p)
            if why:
                block("git", f"{p} is staged, and must never be committed: {why}. Unstage it with "
                             f"`git restore --staged {p}` (claude/rules/git.md).")


def check_program(prog, args, cwd):
    name = os.path.basename(prog)
    if name in SHELLS and args and not args[0].startswith("-"):
        name, args = os.path.basename(args[0]), args[1:]
    rule = "beta and master are the developer's"
    if name in RELEASE_SCRIPTS:
        block("git", f"{rule}: Claude never runs {name}; the developer tags, releases, publishes and promotes "
                     "(claude/rules/git.md). Tell the owner what to run instead.")
    if name == "pr-beta.sh" and "--merge" in args:
        block("git", f"{rule}: Claude never merges into beta; run scripts/pr-beta.sh without --merge and let the "
                     "developer merge (claude/rules/git.md).")
    if name == "gh" and args[:2] == ["pr", "merge"]:
        block("git", f"{rule}: Claude never merges a pull request; the developer does (claude/rules/git.md).")


# --- 3: /tmp ----------------------------------------------------------------------------------------------------

TMP_MESSAGE = ("temporary files never go on the OS drive (/tmp, /var/tmp, the /tmp scratchpad included): use "
               "~/data/tmp/claude/<project>-<date>/ or TMPDIR=~/data/tmp (~/.claude/CLAUDE.md).")


def under_tmp(path, cwd):
    p = expand(path, cwd)
    return any(p == r or p.startswith(r + "/") for r in TMP_ROOTS)


def mentions_tmp(word, cwd):
    if under_tmp(word, cwd) and word.startswith(("/", "~", "$")):
        return True
    return "=" in word and under_tmp(word.split("=", 1)[1], cwd) and word.split("=", 1)[1].startswith("/")


def check_tmp(words, assigns, prog, args, cwd):
    for k, v in assigns.items():
        if k in ("TMPDIR", "TMP", "TEMP") and under_tmp(v, cwd):
            block("tmp", TMP_MESSAGE)
    for a, b in zip(words, words[1:]):
        if a in REDIRECTS and under_tmp(b, cwd):
            block("tmp", TMP_MESSAGE)
    if prog is None:
        return
    name = os.path.basename(prog)
    if name in TMP_WRITERS and any(mentions_tmp(a, cwd) for a in args):
        block("tmp", TMP_MESSAGE)
    if name == "mktemp":
        target, i = None, 0
        while i < len(args):
            a = args[i]
            if a in ("-p", "--tmpdir") and i + 1 < len(args):
                target = args[i + 1]
                i += 1
            elif a.startswith("--tmpdir="):
                target = a.split("=", 1)[1]
            elif "/" in a and not a.startswith("-"):
                target = os.path.dirname(a) or target  # a template with a folder: mktemp /tmp/x.XXX
            i += 1
        if target is None:
            target = assigns.get("TMPDIR") or os.environ.get("TMPDIR") or "/tmp"
        if under_tmp(target, cwd):
            block("tmp", TMP_MESSAGE)


def check_file_tool(tool_input):
    path = tool_input.get("file_path") or tool_input.get("notebook_path")
    if path and under_tmp(path, os.getcwd()):
        block("tmp", TMP_MESSAGE)


# --- 4: adb -----------------------------------------------------------------------------------------------------

def sdk_adb():
    homes = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT")]
    project = os.environ.get("CLAUDE_PROJECT_DIR")
    if project:
        try:
            with open(os.path.join(project, "local.properties")) as f:
                for line in f:
                    if line.startswith("sdk.dir="):
                        homes.append(line.split("=", 1)[1].strip())
        except OSError:
            pass
    homes.append(os.path.expanduser("~/Android/Sdk"))
    for h in homes:
        if h:
            adb = os.path.join(h, "platform-tools", "adb")
            if os.path.isfile(adb):
                return os.path.realpath(adb)
    return None


def check_adb(prog, cwd, path_env):
    if prog is None or os.path.basename(prog) != "adb":
        return
    sdk = sdk_adb()
    if sdk is None:
        return  # no SDK found: nothing to compare against
    resolved = shutil.which(prog, path=path_env) if "/" not in prog else expand(prog, cwd)
    if resolved and os.path.realpath(resolved) == sdk:
        return
    block("adb", f"`{prog}` is not the SDK's adb; run {sdk} by its full path (the distro adb disagrees with "
                 "the SDK one on authorisation). If a kiosk shows `unauthorized`, ask the owner once; do not "
                 "reconnect in a loop.")


# --- main -------------------------------------------------------------------------------------------------------

def check_bash(command, cwd):
    for words in segments(command):
        assigns, prog, args = split_command(words)
        check_tmp(words, assigns, prog, args, cwd)
        if prog is None:
            continue
        name = os.path.basename(prog)
        if name == "cd" and args:
            cwd = expand(args[0], cwd)
            continue
        if name == "git":
            check_git(args, cwd)
        check_program(prog, args, cwd)
        check_adb(prog, cwd, os.environ.get("PATH"))


def main():
    try:
        event = json.load(sys.stdin)
        tool, tool_input = event.get("tool_name"), event.get("tool_input") or {}
        cwd = event.get("cwd") or os.getcwd()
    except (ValueError, AttributeError):
        return 0
    try:
        if tool == "Bash":
            try:
                check_bash(tool_input.get("command") or "", cwd)
            except ValueError:
                return 0  # unparseable shell (an unbalanced quote): let the shell report it
        elif tool in ("Write", "Edit", "MultiEdit", "NotebookEdit"):
            check_file_tool(tool_input)
    except Blocked as b:
        print(str(b), file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
