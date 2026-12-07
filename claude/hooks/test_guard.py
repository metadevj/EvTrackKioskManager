"""Tests for guard.py, the PreToolUse hook (claude/hooks/README.md).

Run: python3 -I claude/hooks/test_guard.py   (temporary repositories go in $TMPDIR; on this project's machines point
it at the data drive, for example TMPDIR=~/data/tmp)
"""
import json
import os
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest

GUARD = os.path.join(os.path.dirname(os.path.abspath(__file__)), "guard.py")


def fake_repo(root, branch):
    """A minimal git repository on `branch` (no commits), made without running `git init`."""
    git = os.path.join(root, ".git")
    os.makedirs(os.path.join(git, "objects"))
    os.makedirs(os.path.join(git, "refs", "heads"))
    with open(os.path.join(git, "HEAD"), "w") as f:
        f.write(f"ref: refs/heads/{branch}\n")
    return root


def fake_exe(path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        f.write("#!/bin/sh\n")
    os.chmod(path, os.stat(path).st_mode | stat.S_IXUSR)
    return path


class GuardTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="guard-test-")
        self.dev = fake_repo(os.path.join(self.tmp, "dev"), "dev")
        self.beta = fake_repo(os.path.join(self.tmp, "beta"), "beta")
        self.master = fake_repo(os.path.join(self.tmp, "master"), "master")
        # An SDK adb and a distro adb; PATH holds only the distro one unless a test says otherwise.
        self.sdk = os.path.join(self.tmp, "sdk")
        self.sdk_adb = fake_exe(os.path.join(self.sdk, "platform-tools", "adb"))
        self.distro_bin = os.path.join(self.tmp, "usrbin")
        fake_exe(os.path.join(self.distro_bin, "adb"))
        self.env = {
            "PATH": self.distro_bin + os.pathsep + "/usr/bin:/bin",
            "HOME": os.environ.get("HOME", self.tmp),
            "ANDROID_HOME": self.sdk,
        }

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def run_guard(self, tool, tool_input, cwd=None, env=None):
        payload = {"hook_event_name": "PreToolUse", "tool_name": tool, "tool_input": tool_input,
                   "cwd": cwd or self.dev}
        p = subprocess.run([sys.executable, "-I", GUARD], input=json.dumps(payload), capture_output=True,
                           text=True, env=env or self.env, cwd=cwd or self.dev)
        return p.returncode, p.stderr

    def bash(self, command, cwd=None, env=None):
        return self.run_guard("Bash", {"command": command}, cwd, env)

    def assertBlocked(self, result, *words):
        code, err = result
        self.assertEqual(2, code, f"expected a block, got exit {code}: {err}")
        for w in words:
            self.assertIn(w, err)

    def assertAllowed(self, result):
        code, err = result
        self.assertEqual(0, code, f"expected no block, got exit {code}: {err}")

    # 1. beta and master are the developer's -------------------------------------------------------------------

    def test_git_writes_on_beta_and_master_are_blocked(self):
        for repo in (self.beta, self.master):
            for cmd in ("git commit -m x", "git push", "git merge dev", "git tag v1.0.5-beta", "git rebase dev",
                        "git cherry-pick abc", "git -C . commit -m x", "git status && git commit -am x"):
                self.assertBlocked(self.bash(cmd, cwd=repo), "beta and master")

    def test_reading_on_beta_is_allowed(self):
        for cmd in ("git status", "git log --oneline -3", "git diff", "git tag -l 'v1*'", "git tag", "git fetch",
                    "git pull --ff-only", "git switch dev"):
            self.assertAllowed(self.bash(cmd, cwd=self.beta))

    def test_cd_into_a_beta_checkout_counts(self):
        self.assertBlocked(self.bash(f"cd {self.beta} && git commit -m x"), "beta and master")
        self.assertBlocked(self.bash(f"git -C {self.beta} commit -m x"), "beta and master")

    def test_git_writes_on_dev_are_allowed(self):
        for cmd in ("git commit -m x", "git push", "git push -q origin dev", "git merge origin/beta",
                    "git log master..dev", "git push -u origin feature/x"):
            self.assertAllowed(self.bash(cmd))

    def test_pushing_to_beta_or_master_from_anywhere_is_blocked(self):
        for cmd in ("git push origin beta", "git push origin dev:master", "git push origin HEAD:refs/heads/beta"):
            self.assertBlocked(self.bash(cmd), "beta and master")

    def test_force_push_and_deleting_branches_or_tags_are_blocked(self):
        for cmd in ("git push --force", "git push -f origin dev", "git push --force-with-lease",
                    "git push origin +dev", "git push origin --delete feature/x", "git push origin :feature/x",
                    "git branch -D feature/x", "git tag -d v1"):
            self.assertBlocked(self.bash(cmd), "rewrite")

    def test_release_scripts_and_merging_prs_are_blocked_everywhere(self):
        for cmd in ("scripts/release.sh", "./scripts/release.sh --dry-run", "bash scripts/promote.sh",
                    "scripts/pr-beta.sh --merge", "EVTRACK_RELEASES_AWS_PROFILE=x scripts/release.sh",
                    "gh pr merge 78", "gh pr merge --squash 78"):
            self.assertBlocked(self.bash(cmd), "developer")

    def test_kiosk_manager_release_and_publish_scripts_are_blocked(self):
        for cmd in ("./release.sh", "printf 'Y\\n' | ./release.sh", "./push-release.sh", "bash push-release.sh",
                    "EVTRACK_RELEASES_AWS_PROFILE=evtrack-releases scripts/publish-release.sh --dry-run",
                    "./publish-cdn.sh --dry-run"):
            self.assertBlocked(self.bash(cmd), "developer")

    def test_reading_the_release_scripts_is_allowed(self):
        for cmd in ("bash -n release.sh", "sed -n 1,20p push-release.sh", "grep -n tag publish-cdn.sh",
                    "scripts/publish-release-test.sh"):
            self.assertAllowed(self.bash(cmd))

    def test_opening_a_pr_and_pr_beta_without_merge_are_allowed(self):
        for cmd in ("scripts/pr-beta.sh", "gh pr create --base beta --head dev --title x", "gh pr view 78",
                    "sed -n 1,20p scripts/release.sh", "bash -n scripts/release.sh"):
            self.assertAllowed(self.bash(cmd))

    def test_a_commit_message_mentioning_master_is_not_a_push(self):
        cmd = "git commit -q -F - <<'EOF'\nfix: x\n\ngit push origin master is the developer's; don't\nEOF\ngit push"
        self.assertAllowed(self.bash(cmd))
        self.assertAllowed(self.bash('git commit -m "promote to master; git push origin master later"'))

    # 2. .claude/, .env and secrets never reach git ----------------------------------------------------------

    def test_adding_personal_or_secret_files_is_blocked(self):
        for cmd in ("git add .claude/settings.json", "git add .env", "git add local.properties",
                    "git add keys/upload.jks", "git add a.keystore", "git add certs/x.p12", "git add id.pem",
                    "git add -f build/out.txt", "git add --force x", "git add scripts/a.sh .env"):
            self.assertBlocked(self.bash(cmd), "never")

    def test_adding_ordinary_files_is_allowed(self):
        for cmd in ("git add scripts/a.sh", "git add .env.example", "git add claude/hooks/guard.py", "git add -A",
                    "git add docs/android/RELEASE.md WORKFLOW.md"):
            self.assertAllowed(self.bash(cmd))

    def test_committing_a_staged_secret_is_blocked(self):
        with open(os.path.join(self.dev, ".env"), "w") as f:
            f.write("X=1\n")
        subprocess.run(["git", "-C", self.dev, "add", "-f", ".env"], check=True, capture_output=True)
        self.assertBlocked(self.bash("git commit -m x"), ".env", "never")

    def test_committing_ordinary_staged_files_is_allowed(self):
        with open(os.path.join(self.dev, "a.txt"), "w") as f:
            f.write("a\n")
        subprocess.run(["git", "-C", self.dev, "add", "a.txt"], check=True, capture_output=True)
        self.assertAllowed(self.bash("git commit -m x"))

    # 3. no temporary files on the OS drive -----------------------------------------------------------------

    def test_writing_files_under_tmp_is_blocked(self):
        for tool, key in (("Write", "file_path"), ("Edit", "file_path"), ("MultiEdit", "file_path"),
                          ("NotebookEdit", "notebook_path")):
            self.assertBlocked(self.run_guard(tool, {key: "/tmp/claude-1000/x/scratchpad/a.txt"}), "~/data/tmp")
        self.assertBlocked(self.run_guard("Write", {"file_path": "/var/tmp/a"}), "~/data/tmp")

    def test_writing_files_elsewhere_is_allowed(self):
        self.assertAllowed(self.run_guard("Write", {"file_path": os.path.expanduser("~/data/tmp/claude/a.txt")}))
        self.assertAllowed(self.run_guard("Edit", {"file_path": os.path.join(self.dev, "tmp", "a.txt")}))

    def test_shell_writes_under_tmp_are_blocked(self):
        for cmd in ("echo hi > /tmp/x", "./gradlew build >> /tmp/build.log 2>&1", "cp a.apk /tmp/",
                    "mkdir -p /tmp/foo", "touch /tmp/a", "ls | tee /tmp/l", "rm -rf /tmp/claude-x",
                    "curl -o /tmp/f https://example.invalid", "mktemp", "mktemp -d", "mktemp -p /tmp",
                    "TMPDIR=/tmp ./gradlew test", "unzip x.zip -d /tmp/x"):
            self.assertBlocked(self.bash(cmd), "~/data/tmp")

    def test_reading_tmp_and_temp_files_elsewhere_are_allowed(self):
        for cmd in ("ls /tmp", "du -sh /tmp/claude-*", "cat /tmp/x", "grep -r foo /tmp/a", "git diff 2>/dev/null",
                    "mktemp -p ~/data/tmp", "mktemp --tmpdir=$HOME/data/tmp x.XXX", "TMPDIR=~/data/tmp mktemp -d",
                    "echo hi > ~/data/tmp/claude/x", "./gradlew build > build/log.txt"):
            self.assertAllowed(self.bash(cmd))

    # 4. the SDK adb, not the distro one ---------------------------------------------------------------------

    def test_a_bare_adb_that_is_not_the_sdk_one_is_blocked(self):
        for cmd in ("adb devices", "timeout 5 adb connect 10.0.0.1:5555", "/usr/bin/adb devices",
                    f"{self.distro_bin}/adb devices", "adb devices | grep device"):
            self.assertBlocked(self.bash(cmd), "platform-tools/adb")

    def test_the_sdk_adb_is_allowed(self):
        self.assertAllowed(self.bash(f"{self.sdk_adb} devices"))
        env = dict(self.env, PATH=os.path.dirname(self.sdk_adb) + os.pathsep + self.env["PATH"])
        self.assertAllowed(self.bash("adb devices", env=env))

    def test_adb_mentioned_but_not_run_is_allowed(self):
        for cmd in ("echo adb", "grep -rn adb scripts", "./gradlew :shared:connectedAndroidDeviceTest"):
            self.assertAllowed(self.bash(cmd))

    # robustness ----------------------------------------------------------------------------------------------

    def test_other_tools_and_bad_input_pass(self):
        self.assertAllowed(self.run_guard("Read", {"file_path": "/tmp/x"}))
        self.assertAllowed(self.bash("echo 'unbalanced"))
        p = subprocess.run([sys.executable, "-I", GUARD], input="not json", capture_output=True, text=True)
        self.assertEqual(0, p.returncode)


if __name__ == "__main__":
    unittest.main(verbosity=1)
