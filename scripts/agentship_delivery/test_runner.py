"""Boundary tests for the unattended runner. No platform or external Git access."""
import io
import json
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest.mock import Mock, patch

import runner

ORIGIN = "http://127.0.0.1:4173"


class TransportTests(unittest.TestCase):
    def test_cookie_and_csrf_scoped_to_platform(self):
        client = runner.Api(ORIGIN)
        client.platform = Mock()
        client.worker = Mock()
        client.platform.open.side_effect = [io.BytesIO(b'{"csrfToken":"synthetic"}'), io.BytesIO(b'{}')]
        client.worker.open.return_value = io.BytesIO(b'{}')
        client.login("example", "fixture")
        client("/devices/challenge", {})
        client.bridge(4786, "/proof", {"nonce": "fixture"})
        request = client.platform.open.call_args.args[0]
        self.assertEqual(request.full_url, ORIGIN + "/api/devices/challenge")
        self.assertEqual(request.get_header("X-csrf-token"), "synthetic")
        self.assertTrue(request.has_header("Idempotency-key"))
        proof = client.worker.open.call_args.args[0]
        self.assertEqual(proof.full_url, "http://127.0.0.1:4786/proof")
        self.assertEqual(proof.get_header("Origin"), ORIGIN)
        self.assertIsNone(proof.get_header("Cookie"))
        self.assertIsNone(proof.get_header("X-csrf-token"))

    def test_no_credentials_to_remote_or_userinfo(self):
        for origin in ["http://external.example", "http://127.0.0.1:80@external.example", ORIGIN + "/x"]:
            with self.subTest(origin=origin), self.assertRaises(ValueError):
                runner.Api(origin)

    def test_error_redacts_server_content(self):
        client = runner.Api(ORIGIN)
        client.platform = Mock()
        error = b'{"error":{"code":"TOKEN_REJECTED","message":"private"}}'
        client.platform.open.side_effect = urllib.error.HTTPError(
            ORIGIN, 403, "private", {}, io.BytesIO(error))
        with self.assertRaises(RuntimeError) as caught:
            client("/runs", {})
        self.assertIn("TOKEN_REJECTED", str(caught.exception))
        self.assertNotIn("private", str(caught.exception))


def options(output, *extra):
    return runner.options(["--username", "fixture", "--project", "62a641a4-1e11-4ab8-ae9f-62113b52a223",
                           "--workflow", "ceb2c715-991d-412a-825e-4ba36c7a6e76",
                           "--state", str(output / "state"), "--output", str(output / "out"),
                           "--jar", "worker.jar", "--java", "java", *extra])


class WorkerTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.args = options(self.root, "--requirement", "item.md", "--name", "Test feature")
        self.api = Mock(return_value={"code": "pair"})
        self.api.bridge.return_value = {"deviceId": "dev", "mode": "local",
                                        "connectivity": "online", "codexStatus": "available",
                                        "executeGit": True, "executeAgents": True}

    @patch("runner.subprocess.Popen")
    def test_local_launch_pairs_and_terminates_on_failure(self, popen):
        popen.return_value.poll.return_value = None
        with patch.dict("os.environ", {"AGENTSHIP_GITHUB_TOKEN": "private"}):
            with self.assertRaisesRegex(RuntimeError, "test failed"):
                with runner.worker(self.args, self.api) as device:
                    self.assertEqual(device, "dev")
                    raise RuntimeError("test failed")
        command = popen.call_args.args[0]
        self.assertIn("--pair-code", command)
        self.assertIn("--execute-agents", command)
        self.assertIn("--execute-git", command)
        self.assertEqual(command[command.index("--mode") + 1], "local")
        self.assertNotIn("AGENTSHIP_GITHUB_TOKEN", popen.call_args.kwargs["env"])
        popen.return_value.terminate.assert_called_once()
        popen.return_value.wait.assert_called_once()

    @patch("runner.subprocess.Popen")
    def test_reuses_pairing_and_stops_on_mode_mismatch(self, popen):
        self.args.state.mkdir()
        (self.args.state / "device-state.json").touch()
        self.api.bridge.return_value["mode"] = "demo"
        popen.return_value.poll.return_value = None
        with self.assertRaisesRegex(RuntimeError, "mode"):
            with runner.worker(self.args, self.api):
                self.fail("wrong device")
        self.api.assert_not_called()
        self.assertNotIn("--pair-code", popen.call_args.args[0])
        popen.return_value.terminate.assert_called_once()

    @patch("runner.subprocess.Popen")
    def test_requires_worker_with_execution_capabilities(self, popen):
        popen.return_value.poll.return_value = None
        self.api.bridge.return_value.pop("executeAgents")
        with self.assertRaisesRegex(RuntimeError, "execution"):
            with runner.worker(self.args, self.api):
                self.fail("legacy worker")
        popen.return_value.terminate.assert_called_once()

    @patch("runner.subprocess.Popen")
    def test_github_only_on_explicit_request(self, popen):
        self.args.github_owner = "owner"
        self.api.bridge.return_value["mode"] = "codex"
        popen.return_value.poll.return_value = None
        with patch.dict("os.environ", {"AGENTSHIP_GITHUB_TOKEN": "private"}):
            with runner.worker(self.args, self.api):
                command = popen.call_args.args[0]
                self.assertEqual(command[command.index("--git-provider") + 1], "github")
                self.assertNotIn("private", command)
                self.assertEqual(popen.call_args.kwargs["env"]["AGENTSHIP_GITHUB_TOKEN"], "private")


class DeliveryTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.text = self.root / "item.md"
        self.text.write_text("Offline tasks", encoding="utf-8")
        self.args = options(self.root, "--requirement", str(self.text), "--name", "Test")
        self.flow = {"id": self.args.workflow, "workflowVersion": 3}
        self.device = "device"
        self.run_id = "f196c068-de9d-413a-abf0-3e20b713436e"
        self.api = Mock()
        self.api.bridge.return_value = {"deviceId": self.device, "signature": "proof"}
        self.gates = Mock()
        self.gates.respond.return_value = False
        self.gates.finish.return_value = {"main": "b" * 40}
        self.states = []
        self.posts = {}
        self.api.side_effect = self.request
        sleep = patch("runner.time.sleep")
        sleep.start()
        self.addCleanup(sleep.stop)

    def request(self, path, body=None):
        if body is not None:
            self.posts[path] = body
        if path == "/runs/" + self.run_id:
            return self.states.pop(0)
        return {
            "/objects/flows/" + self.args.workflow: self.flow,
            "/objects/requirements": {"id": "req", "version": 1},
            "/devices/challenge": {"nonce": "test"},
            "/runs": {"runId": self.run_id}
        }[path]

    def detail(self, state, **kwargs):
        return dict(self.flow, id=self.run_id, state=state, projectId=self.args.project,
                    workflowId=self.args.workflow, mode=runner.mode(self.args), workType="feature",
                    deviceStatus={"id": self.device, "connectivity": "online"},
                    requirementId="req", requirementRevision=1, eventsCursor="omit",
                    gitPlan={"createRepository": True, "provider": "github" if self.args.github_owner else "local",
                             "visibility": "private" if self.args.github_owner else None, "baseBranch": "dev",
                             "repositoryName": (self.args.github_owner or "local") + "/agentship-req",
                             "workBranch": "feature/" + self.run_id},
                    stages=[{"name": "Stage", "nodes": [
                        {"nodeId": "first", "name": "First", "state": "complete",
                         "type": "work", "tasks": [], "artifacts": []}]}], **kwargs)

    def execute(self):
        return runner.deliver(self.args, self.api, self.gates, self.device)

    def test_local_happy_path_records_only_safe_progress(self):
        done = self.detail("completed")
        self.states = [self.detail("queued"), self.detail("running"), done]
        self.execute()
        self.gates.preflight.assert_called_once_with(self.flow)
        self.assertEqual(self.posts["/objects/requirements"]["data"]["description"], "Offline tasks")
        self.assertEqual(self.posts["/runs"], dict(
            requirementId="req", requirementVersion=1, workflowId=self.args.workflow,
            workflowVersion=3, workType="feature", deviceProof=self.api.bridge.return_value))
        self.gates.finish.assert_called_once_with(done)
        status = json.loads((self.args.output / "status.json").read_text())
        self.assertEqual(status["state"], "completed")
        self.assertEqual(status["nodes"][0]["nodeId"], "first")
        self.assertNotIn("eventsCursor", status)
        self.assertNotIn("signature", status)

    def test_preflight_failure_never_creates_requirement(self):
        self.gates.preflight.side_effect = RuntimeError("missing dependency")
        with self.assertRaisesRegex(RuntimeError, "missing dependency"):
            self.execute()
        self.assertFalse(self.posts)

    def test_resume_does_not_start_second_run(self):
        self.args.resume = self.run_id
        self.states = [self.detail("completed")]
        self.execute()
        self.assertFalse(self.posts)
        self.gates.finish.assert_called_once()

    def test_wrong_device_blocks_resume(self):
        self.args.resume = self.run_id
        self.states = [self.detail("completed")]
        self.states[0]["deviceStatus"]["id"] = "elsewhere"
        with self.assertRaisesRegex(RuntimeError, "device"):
            self.execute()
        self.gates.finish.assert_not_called()

    def test_resume_private_run_during_scheduler_handoff(self):
        self.args.resume = self.run_id
        self.args.github_owner = "owner"
        self.states = [self.detail("waiting", blockerCode="AGENT_EXECUTION_PENDING"),
                       self.detail("running"), self.detail("completed")]
        self.execute()
        self.assertFalse(self.posts)
        self.gates.respond.assert_not_called()
        self.gates.finish.assert_called_once()

    @patch("runner.time.monotonic", side_effect=[0, 121])
    def test_stalled_scheduler_stops(self, clock):
        self.states = [self.detail("waiting", blockerCode="AGENT_EXECUTION_PENDING")] * 2
        with self.assertRaisesRegex(RuntimeError, "scheduler"):
            self.execute()
        self.gates.respond.assert_not_called()
        self.gates.finish.assert_not_called()

    def test_only_evidence_gate_handles_questions(self):
        self.states = [self.detail("waiting", blockerCode="AGENT_QUESTION_PENDING"), self.detail("completed")]
        self.gates.respond.return_value = True
        self.execute()
        self.gates.respond.assert_called_once()
        self.gates.finish.assert_called_once()
        self.assertFalse(any(path.endswith("/actions") for path in self.posts))

    def test_unhandled_question_never_merges(self):
        self.states = [self.detail("waiting", blockerCode="AGENT_QUESTION_PENDING")]
        with self.assertRaisesRegex(RuntimeError, "AGENT_QUESTION_PENDING"):
            self.execute()
        self.gates.finish.assert_not_called()

    def test_failed_run_never_replies_or_merges(self):
        self.states = [self.detail("needs_attention", blockerCode="GIT_PREPARATION_FAILED")]
        with self.assertRaisesRegex(RuntimeError, "GIT_PREPARATION_FAILED"):
            self.execute()
        self.gates.respond.assert_not_called()
        self.gates.finish.assert_not_called()

    def test_resume_forbids_public_or_existing_repositories(self):
        self.args.resume = self.run_id
        self.args.github_owner = "owner"
        for change in [{"visibility": "public"}, {"createRepository": False},
                       {"repositoryName": "other/agentship-req"}]:
            with self.subTest(change=change):
                detail = self.detail("completed")
                detail["gitPlan"].update(change)
                self.states = [detail]
                with self.assertRaisesRegex(RuntimeError, "Git plan"):
                    self.execute()
                self.gates.finish.assert_not_called()

    def test_temporary_poll_network_loss_does_not_restart_run(self):
        done = self.detail("completed")
        self.states = [done]
        history = []

        def intermittent(path, body=None):
            if path.startswith("/runs/") and path not in history:
                history.append(path)
                raise TimeoutError()
            history.append(path)
            return self.request(path, body)

        self.api.side_effect = intermittent
        self.execute()
        self.assertEqual(history.count("/runs"), 1)
        self.assertEqual(history.count("/objects/requirements"), 1)
        self.gates.finish.assert_called_once_with(done)

    def test_github_run_pins_owner(self):
        self.args.github_owner = "owner"
        self.states = [self.detail("completed")]
        self.execute()
        self.assertEqual(self.posts["/runs"]["githubNamespace"], "owner")

    def test_resume_rejects_other_run_output(self):
        self.args.resume = self.run_id
        self.args.output.mkdir()
        (self.args.output / "status.json").write_text('{"id":"another"}', encoding="utf-8")
        with self.assertRaisesRegex(RuntimeError, "output"):
            self.execute()
        self.gates.finish.assert_not_called()

    @patch("runner.worker")
    def test_cli_rejects_unsafe_resume_before_starting_worker(self, worker):
        self.args.resume = self.run_id
        self.args.github_owner = "owner"
        danger = self.detail("running")
        danger["gitPlan"]["visibility"] = "public"
        self.states = [danger]
        with self.assertRaisesRegex(RuntimeError, "Git plan"):
            runner.supervise(self.args, self.api, self.gates)
        worker.assert_not_called()

    @patch("runner.worker")
    def test_cli_supervises_worker_until_finish(self, worker):
        worker.return_value.__enter__.return_value = self.device
        self.states = [self.detail("completed")]

        def finish(detail):
            worker.return_value.__exit__.assert_not_called()
            return {"main": "c" * 40}

        self.gates.finish.side_effect = finish
        runner.supervise(self.args, self.api, self.gates)
        worker.return_value.__exit__.assert_called_once()

    @patch("runner.subprocess.check_output", return_value="temporary\n")
    def test_gh_private_token_only_in_worker_env(self, capture):
        self.args.github_owner = "owner"
        with patch.dict("os.environ", {}, clear=True):
            env = runner.worker_environment(self.args)
            self.assertEqual(env["AGENTSHIP_GITHUB_TOKEN"], "temporary")
            self.assertFalse(runner.os.environ)
        self.assertEqual(capture.call_args.args[0], ["gh", "auth", "token", "-h", "github.com"])


if __name__ == "__main__":
    unittest.main()
