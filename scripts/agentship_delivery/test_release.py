"""Git handoff checks using disposable repositories and no network access."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

if __package__:
    from . import release
else:
    import release


def git(path, *args, data=None):
    env = {k: v for k, v in os.environ.items() if not k.upper().startswith("GIT_")}
    env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1", GIT_TERMINAL_PROMPT="0")
    return subprocess.check_output(
        ["git", "-C", str(path), "-c", "user.name=Fixture", "-c", "user.email=test@example.invalid",
         "-c", "core.autocrlf=false", *args], input=data, env=env, timeout=20
    ).decode().strip()


class DeliveryCredentials(unittest.TestCase):
    @patch.dict(os.environ, {"AGENTSHIP_GITHUB_TOKEN": "worker-test-token", "GH_TOKEN": "other-token"})
    @patch("subprocess.run", return_value=subprocess.CompletedProcess([], 0, stdout=b"{}"))
    def test_worker_token_scoped_to_github_only(self, command):
        release._git("repo", "status")
        env = command.call_args.kwargs["env"]
        self.assertFalse({"AGENTSHIP_GITHUB_TOKEN", "GH_TOKEN", "GITHUB_TOKEN"} & env.keys())
        release._git("repo", "ls-remote", "https://github.com/org/test.git")
        release._gh("repo", "view", "org/test", "--json", "nameWithOwner")
        for call in command.call_args_list[-2:]:
            self.assertEqual("worker-test-token", call.kwargs["env"]["GH_TOKEN"])
            self.assertFalse("AGENTSHIP_GITHUB_TOKEN" in call.kwargs["env"])
            self.assertNotIn("worker-test-token", " ".join(call.args[0]))

    @patch("time.sleep")
    @patch("subprocess.run")
    def test_pull_request_indexing_delay_does_not_create_duplicate(self, command, sleep):
        def reply(payload):
            return subprocess.CompletedProcess([], 0, stdout=json.dumps(payload).encode())

        ready = dict(number=42, isCrossRepository=False, headRefOid="a" * 40)
        command.side_effect = [reply([]), reply(None), reply([]), reply([ready])]
        number = release._find_or_create_pr("org/test", "feature/a", "dev", "a" * 40, True)
        self.assertEqual("42", number)
        self.assertEqual(1, sum("create" in call.args[0] for call in command.call_args_list))
        sleep.assert_called_once()

    def test_pending_checks_and_unknown_merge_state_are_not_green(self):
        status = dict(isDraft=False, reviewDecision="", statusCheckRollup=[], mergeStateStatus="UNKNOWN")
        self.assertFalse(release._checks_ready(status, "test-link"))
        status.update(mergeStateStatus="CLEAN", statusCheckRollup=[dict(status="QUEUED")])
        self.assertFalse(release._checks_ready(status, "test-link"))
        status.update(statusCheckRollup=[dict(state="PENDING")])
        self.assertFalse(release._checks_ready(status, "test-link"))


class LocalDelivery(unittest.TestCase):
    branch = "feature/12345678-1234-1234-1234-123456789abc"

    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="delivery test ")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.source = self.root / "work"
        self.remote = self.root / "target.git"
        self.output = self.root / "report"
        git(self.root, "init", "-q", "-b", "main", str(self.source))
        (self.source / "notes.md").write_text("original")
        self.base = self.commit("Initial")
        git(self.source, "branch", "dev")
        git(self.source, "branch", self.branch)
        git(self.root, "clone", "-q", "--bare", str(self.source), str(self.remote))
        (self.source / "notes.md").write_text("unapproved change")
        (self.source / ".agentship-results").mkdir()
        (self.source / ".agentship-results/result.md").write_text("internal")
        (self.source / "index.html").write_bytes(b"approved\r\n")
        self.pin = self.commit("Agent")

    def commit(self, message):
        git(self.source, "add", "-A")
        git(self.source, "commit", "-qm", message)
        return git(self.source, "rev-parse", "HEAD")

    def deliver(self, **changes):
        args = dict(source=self.source, commit=self.pin, base=self.base, branch=self.branch,
                    remote=str(self.remote), output=self.output, files=["index.html"])
        return release.promote(**{**args, **changes})

    def test_pushes_exact_reviewed_files_and_merges(self):
        (self.source / "index.html").write_text("dirty")
        result = self.deliver()
        self.assertEqual(result, json.loads((self.output / "delivery.json").read_text()))
        self.assertEqual(result["source"], self.pin)
        self.assertEqual(result["main"], result["dev"])
        for ref, key in [(self.branch, "feature"), ("dev", "dev"), ("main", "main")]:
            self.assertEqual(result[key], git(self.remote, "rev-parse", ref))
        self.assertEqual(self.base, git(self.remote, "rev-parse", "main^1"))
        self.assertEqual(result["feature"], git(self.remote, "rev-parse", "main^2"))
        self.assertEqual(self.base, git(self.remote, "rev-parse", "main^2^"))
        self.assertEqual("original", git(self.remote, "show", "main:notes.md"))
        self.assertEqual(git(self.source, "rev-parse", self.pin + ":index.html"),
                         git(self.remote, "rev-parse", "main:index.html"))
        self.assertEqual("index.html\nnotes.md", git(self.remote, "ls-tree", "--name-only", "main"))
        self.assertEqual("dirty", (self.source / "index.html").read_text())

    def test_restart_after_remote_accepts_push_before_proof_written(self):
        prior = self.deliver()
        (self.output / "delivery.json").unlink()
        self.assertEqual(prior, self.deliver())

    def test_remote_race_leaves_all_refs_untouched(self):
        git(self.remote, "fetch", "-q", str(self.source), self.pin)
        git(self.remote, "update-ref", "refs/heads/main", self.pin)
        with self.assertRaisesRegex(RuntimeError, "branches changed"):
            self.deliver()
        self.assertEqual(self.pin, git(self.remote, "rev-parse", "main"))
        for branch in ("dev", self.branch):
            self.assertEqual(self.base, git(self.remote, "rev-parse", branch))
        self.assertFalse((self.output / "delivery.json").exists())

    @patch("subprocess.run", side_effect=AssertionError("unexpected command"))
    def test_rejects_internal_reports_and_noncanonical_paths_before_git_runs(self, command):
        for path in (".agentship-results/result.md", "../notes.md", "x/../../file",
                     ".ENV", "auth/token.pem", "config/.git/config", "CON.txt", "index.html:alt",
                     "/absolute", "x/./y", "a\\b", "a//b", ".github/workflows/run.yml"):
            with self.subTest(path=path), self.assertRaisesRegex(ValueError, "path"):
                self.deliver(files=[path])
        self.assertFalse(self.output.exists())

    def test_symlink_and_secret_never_published(self):
        (self.source / "keys.txt").write_text("github_pat_" + "x" * 50)
        git(self.source, "add", "keys.txt")
        blob = git(self.source, "hash-object", "-w", "--stdin", data=b"notes.md")
        git(self.source, "update-index", "--add", "--cacheinfo", "120000," + blob + ",link")
        git(self.source, "commit", "-qm", "Invalid candidate")
        commit = git(self.source, "rev-parse", "HEAD")
        for path in ("link", "keys.txt", "missing"):
            with self.subTest(path=path), self.assertRaises(ValueError) as caught:
                self.deliver(commit=commit, files=[path])
            self.assertNotIn("xxxx", str(caught.exception))
        self.assertEqual(self.base, git(self.remote, "rev-parse", "main"))

    @patch("subprocess.run", side_effect=AssertionError("unexpected command"))
    def test_rejects_ambiguous_targets_without_accessing_git(self, command):
        for changed in (dict(branch="main"), dict(commit="HEAD"), dict(base="origin/main"),
                        dict(remote="relative.git"), dict(remote="https://example.invalid"),
                        dict(files=[]), dict(files=["index.html", "INDEX.HTML"]),
                        dict(output=self.source / "out"), dict(remote=str(self.source))):
            with self.subTest(changed=changed), self.assertRaises(ValueError):
                self.deliver(**changed)
        self.assertFalse(self.output.exists())

    def test_github_requires_private_matching_repository(self):
        for visibility, name in (("PUBLIC", "org/test"), ("PRIVATE", "other/test")):
            response = json.dumps(dict(nameWithOwner=name, visibility=visibility)).encode()
            with self.subTest(name=name), patch("subprocess.run") as cli:
                cli.return_value = subprocess.CompletedProcess([], 0, stdout=response)
                with self.assertRaisesRegex(ValueError, "private"):
                    self.deliver(github=True, remote="org/test")
                self.assertEqual("gh", cli.call_args.args[0][0])
                cli.assert_called_once()

    def test_github_private_new_repository_two_prs_and_retry(self):
        host = PrivateHost(self.remote)
        with patch("subprocess.run", side_effect=host.command):
            proof = self.deliver(github=True, remote=host.name)
            again = self.deliver(github=True, remote=host.name)
        self.assertEqual(proof, again)
        self.assertEqual(host.merged, ["dev", "main"])
        self.assertEqual([f"https://github.com/{host.name}/pull/{n}" for n in (1, 2)],
                         proof["pullRequests"])
        self.assertEqual(proof["dev"], git(self.remote, "rev-parse", "main^2"))
        self.assertEqual(proof["feature"], git(self.remote, "rev-parse", "dev^2"))
        self.assertEqual("original", git(self.remote, "show", "main:notes.md"))

    def test_github_stops_for_protection_then_resumes_same_pr(self):
        host = PrivateHost(self.remote)
        with patch("subprocess.run", side_effect=host.command):
            for condition in [dict(reviewDecision="REVIEW_REQUIRED"), dict(reviewDecision="CHANGES_REQUESTED"),
                              dict(statusCheckRollup=[dict(state="FAILURE")]), dict(isDraft=True),
                              dict(statusCheckRollup=[dict(status="COMPLETED", conclusion="FAILURE")])]:
                with self.subTest(condition=condition), self.assertRaisesRegex(RuntimeError, "pull/1"):
                    host.conditions = condition
                    self.deliver(github=True, remote=host.name)
                self.assertEqual([], host.merged)
                self.assertEqual(1, len(host.requests))
                self.assertFalse((self.output / "delivery.json").exists())
            host.conditions = dict(statusCheckRollup=[dict(status="COMPLETED", conclusion="SUCCESS"),
                                                      dict(state="SUCCESS")], reviewDecision="APPROVED")
            self.deliver(github=True, remote=host.name)
        self.assertEqual(["dev", "main"], host.merged)

    def test_stale_main_after_approval_pause_does_not_move_dev(self):
        host = PrivateHost(self.remote)
        with patch("subprocess.run", side_effect=host.command):
            host.conditions = dict(reviewDecision="REVIEW_REQUIRED")
            with self.assertRaisesRegex(RuntimeError, "pull/1"):
                self.deliver(github=True, remote=host.name)
            git(self.remote, "fetch", "-q", str(self.source), self.pin)
            git(self.remote, "update-ref", "refs/heads/main", self.pin)
            host.conditions.clear()
            with self.assertRaises(RuntimeError):
                self.deliver(github=True, remote=host.name)
        self.assertEqual([], host.merged)
        self.assertEqual(self.base, git(self.remote, "rev-parse", "dev"))

    def test_private_source_history_not_copied_to_delivery_directory(self):
        with patch("subprocess.run", wraps=subprocess.run) as commands:
            self.deliver()
        for call in commands.call_args_list:
            args = call.args[0]
            self.assertFalse("fetch" in args and str(self.source.resolve()) in args and self.pin in args,
                             "Must not fetch internal report history into delivery output")


class PrivateHost:
    """Replace only the GitHub CLI and URL. Git still transfers and merges actual objects."""
    name = "org/test"
    command_runner = staticmethod(subprocess.run)

    def __init__(self, remote):
        self.remote = remote
        self.requests = []
        self.merged = []
        self.conditions = {}

    def command(self, args, **kwargs):
        if args[0] == "git":
            url = f"https://github.com/{self.name}.git"
            local = [str(self.remote) if s == url else s for s in args]
            if any("://" in s and s != "credential.https://github.com.helper=!gh auth git-credential"
                   for s in local):
                raise AssertionError("Unexpected URL")
            kwargs["env"].pop("GH_TOKEN", None)
            return self.command_runner(local, **kwargs)
        if args[0] != "gh" or "--admin" in args or "--auto" in args:
            raise AssertionError(args)
        result = self.respond(args[1:])
        return subprocess.CompletedProcess(args, 0, stdout=json.dumps(result).encode())

    def respond(self, args):
        if args[:2] == ["repo", "view"]:
            return dict(nameWithOwner=self.name, visibility="PRIVATE", deleteBranchOnMerge=False,
                        defaultBranchRef={"name": "main"}, mergeCommitAllowed=True)
        if args[0] != "pr" or self.name not in args:
            raise AssertionError(args)
        if args[1] in ("list", "create"):
            head = args[args.index("--head") + 1]
            base = args[args.index("--base") + 1]
            matches = [pr for pr in self.requests if pr["headRefName"] == head and pr["baseRefName"] == base]
            if args[1] == "list":
                return matches
            if matches:
                raise AssertionError("Duplicate pull request")
            n = len(self.requests) + 1
            self.requests.append(dict(number=n, headRefName=head, baseRefName=base, state="OPEN",
                                      headRefOid=git(self.remote, "rev-parse", head),
                                      baseRefOid=git(self.remote, "rev-parse", base),
                                      isDraft=False, isCrossRepository=False, mergeStateStatus="CLEAN",
                                      reviewDecision="", statusCheckRollup=[], mergeCommit=None,
                                      url=f"https://github.com/{self.name}/pull/{n}"))
            return None
        pr = self.requests[int(args[2]) - 1]
        if args[1] == "view":
            return {**pr, **self.conditions}
        if args[1] != "merge" or "--merge" not in args or pr["state"] != "OPEN":
            raise AssertionError(args)
        head = args[args.index("--match-head-commit") + 1]
        if head != pr["headRefOid"]:
            raise AssertionError("PR head not pinned")
        merged = git(self.remote, "commit-tree", head + "^{tree}", "-p", pr["baseRefOid"],
                     "-p", head, "-m", "Hosting provider merge")
        git(self.remote, "update-ref", "refs/heads/" + pr["baseRefName"], merged, pr["baseRefOid"])
        pr.update(state="MERGED", mergeCommit={"oid": merged})
        self.merged.append(pr["baseRefName"])


if __name__ == "__main__":
    unittest.main()
