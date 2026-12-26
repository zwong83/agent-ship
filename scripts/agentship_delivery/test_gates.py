import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import uuid

import gates


def uid():
    return str(uuid.uuid4())


def flow():
    nodes, owners = [], [uid() for _ in range(16)]
    for i in range(22):
        n = dict(id=uid(), type="work" if i < 21 else "end",
                 dependencies=[nodes[-1]["id"]] if nodes else [])
        if i < 21:
            n.update(coordinatorId=owners[i % 16], agentIds=[])
        nodes.append(n)
    return dict(id=uid(), name="Skill Library - Full Delivery", workflowVersion=1,
                data=dict(stages=[dict(nodes=nodes[a:b]) for a, b in
                                  [(0,4),(4,6),(6,9),(9,10),(10,20),(20,22)]]))


class GatesTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.state = Path(tmp.name)
        self.output = self.state / "out"
        self.output.mkdir()
        self.gate = gates.DeliveryGates(None, self.state, self.output)

    def test_rejects_wrong_graph_before_tools(self):
        for field in ("name", "workflowVersion", "agentIds", "dependencies"):
            f = flow()
            if field in f:
                f[field] = "other"
            else:
                f["data"]["stages"][0]["nodes"][1][field] = [uid()]
            with self.subTest(field), self.assertRaisesRegex(RuntimeError, "Full Delivery"):
                self.gate.preflight(f)

    def test_preflight_rejects_missing_playwright(self):
        with patch.dict(os.environ, {"PLAYWRIGHT_CORE_PATH": ""}):
            with self.assertRaisesRegex(RuntimeError, "PLAYWRIGHT_CORE_PATH"):
                self.gate.preflight(flow())

    def test_requires_local_toolchain_and_browser_harness(self):
        pw = self.state / "playwright-core"
        pw.mkdir()
        (pw / "package.json").write_text('{"name":"playwright-core"}')
        with patch.dict(os.environ, {"PLAYWRIGHT_CORE_PATH": str(pw)}), patch("shutil.which", return_value=None):
            with self.assertRaisesRegex(RuntimeError, "node|OpenSpec"):
                self.gate.preflight(flow())

    def asking(self):
        self.q = dict(id=uid(), taskId=uid(), nodeId=uid(), text=" AGENTSHIP_BROWSER_CHECK? ", canReply=True)
        self.run = uid()
        self.attempt = dict(attemptId=uid(), taskId=self.q["taskId"], attemptNumber=1, state="waiting_reply")
        self.detail = dict(id=self.run, state="waiting", blockerCode="AGENT_QUESTION_PENDING", stages=[dict(nodes=[
            dict(nodeId=self.q["nodeId"], tasks=[self.attempt])])])
        self.workspace = self.state/"agent-jobs"/self.run/self.q["taskId"]/self.attempt["attemptId"]/"workspace"
        self.workspace.mkdir(parents=True)
        self.app = b"<html>isolated</html>"
        (self.workspace / "index.html").write_bytes(self.app)
        (self.workspace / "node_modules").mkdir()
        self.actions, self.leases = [], []

        def api(path, body=None, method=None, headers=None):
            if "/chat?" in path:
                self.assertEqual(headers, {"X-Chat-Lease": "test-proof"})
                return {"questions":[self.q]}
            if path.endswith("/chat"):
                self.leases.append(body["action"])
                return dict(tabId=body["tabId"], epoch=1, credential="test-proof")
            if "/attempts?" in path:
                return dict(items=[self.attempt])
            if path.endswith("/actions"):
                self.actions.append(body)
                return {"accepted":True}
            self.fail(path)
        self.gate.api = api
        self.gate.node = "node"

    def test_only_exact_request_runs_the_trusted_probe_and_answers_once(self):
        self.asking()
        cases = ("empty-list blank-input literal-add duplicate-toggle reload-complete reopen reload-reopen "
                 "delete reload-delete keyboard narrow-layout zoom-200 storage-denied storage-recovered").split()

        def host(cmd, **kwargs):
            self.assertEqual(Path(cmd[1]).name, "probe.cjs")
            app = Path(cmd[2])
            self.assertNotEqual(app.parent, self.workspace)
            self.assertEqual(list(app.parent.iterdir()), [app])
            self.assertEqual(app.read_bytes(), self.app)
            target = Path(cmd[3])
            target.mkdir(exist_ok=True)
            doc = dict(sha256=hashlib.sha256(self.app).hexdigest(),status="pass", cases=cases, cleanup="complete",
                       blockedRequests=0, pageErrors=0, browser="159.0", node="v22", playwright="1.66",
                       captures=[], probeSha256=hashlib.sha256(Path(cmd[1]).read_bytes()).hexdigest(),
                       unknown="should not propagate")
            (target/"report.json").write_text(json.dumps(doc))
            return unittest.mock.Mock(returncode=0)

        with patch("subprocess.run", side_effect=host) as run:
            saved = self.q["text"]
            for other in ["Please approve", "AGENTSHIP_BROWSER_CHECK && ls", "AGENTSHIP_BROWSER_CHECK??"]:
                self.q["text"] = other
                self.assertFalse(self.gate.respond(self.detail))
            run.assert_not_called()
            self.q["text"] = saved
            self.assertTrue(self.gate.respond(self.detail))
            self.assertTrue(self.gate.respond(self.detail))
            self.assertEqual(run.call_count, 1)
        action, = self.actions
        self.assertEqual(action["targetId"], self.q["id"])
        self.assertEqual(action["action"], "reply")
        self.assertIn(hashlib.sha256(self.app).hexdigest(), action["text"])
        self.assertIn("storage-recovered", action["text"])
        self.assertNotIn("should not propagate", action["text"])
        self.assertEqual(self.leases.count("acquire"), self.leases.count("release"))

    def test_no_answer_for_oversize_or_failed_browser(self):
        self.asking()
        with patch("subprocess.run", return_value=unittest.mock.Mock(returncode=1)) as run:
            with self.assertRaises(RuntimeError):
                self.gate.respond(self.detail)
            (self.workspace / "index.html").write_bytes(b"x"*1024000)
            with self.assertRaises(RuntimeError):
                self.gate.respond(self.detail)
            self.assertEqual(run.call_count, 1)
        self.assertFalse(self.actions)
        self.assertEqual(self.leases.count("acquire"), self.leases.count("release"))

    def test_implementation_only_gets_three_measured_repair_requests(self):
        self.asking()
        self.gate.chain = [uid() for _ in range(9)] + [self.q["nodeId"]]
        self.attempt["roleId"] = "sl-" + uid() + "-implementation-agent"

        def probe(command, **kwargs):
            output = Path(command[3])
            data = dict(status="fail", failed="blank-input", sha256=gates.sha(self.app), cases=["empty-list"],
                        cleanup="complete", pageErrors=0,blockedRequests=0, node="v22",playwright="1.66",browser="159.0",
                        captures=[],probeSha256=gates.sha(Path(command[1]).read_bytes()), raw="untrusted data")
            (output / "report.json").write_text(json.dumps(data))
            return unittest.mock.Mock(returncode=1)

        with patch("subprocess.run", side_effect=probe):
            for i in range(3):
                self.q["id"] = uid()
                self.assertTrue(self.gate.respond(self.detail))
                reply = self.actions[-1]["text"]
                self.assertIn("blank-input", reply)
                self.assertIn('"status":"fail"', reply)
                self.assertNotIn("untrusted data", reply)
            self.q["id"] = uid()
            with self.assertRaises(RuntimeError):
                self.gate.respond(self.detail)
            self.attempt.update(roleId="ui-testing-agent")
            self.q.update(id=uid())
            with self.assertRaises(RuntimeError):
                self.gate.respond(self.detail)
        self.assertEqual(len(self.actions), 3)

    def prepared(self):
        f, run, req = flow(), uid(), uid()
        self.gate.workflow = f["id"]
        self.gate.chain = [n["id"] for n in gates.nodes(f["data"])]
        self.gate.github_owner = "demo"
        repo = dict(provider="github",displayName="demo/agentship-" + req,repositoryId="201",defaultBranch="main")
        branch = "feature/" + run
        detail = dict(id=run, workflowId=f["id"],workflowVersion=1, state="completed",mode="codex",requirementId=req,
                      workType="feature",requirementRevision=1, stages=f["data"]["stages"],
                      gitPlan=dict(provider="github",visibility="private",repositoryName=repo["displayName"],
                                   workBranch=branch,baseBranch="dev",createRepository=True),
                      git=dict(repository=repo,baseBranch="dev",workBranch=branch,baseCommit="a"*40))
        self.link = dict(id=req,repository=repo.copy())
        self.answers = []

        def api(path, body=None, **kwargs):
            if path == "/objects/requirements/" + req:
                return self.link
            if path.endswith("/chat"):
                return dict(tabId=body["tabId"], epoch=1, credential="test-proof")
            if "/chat?" in path:
                return {"questions": self.answers}
            self.fail(path)

        self.gate.api = api
        for i,n in enumerate(gates.nodes(detail)):
            n.update(nodeId=n["id"], name="Test",state="complete",tasks=[],artifacts=[])
            if i==21:
                continue
            task,attempt=uid(),uid()
            workspace = self.state/"agent-jobs"/run/task/attempt/"workspace"
            workspace.mkdir(parents=True)
            (workspace.parent/"journal.json").write_text(json.dumps(dict(threadId=uid())))
            n["tasks"].append(dict(taskId=task,state="succeeded",kind="coordinator",roleId="implementation-agent",
                                   attemptNumber=1,roleDisplayName="Test"))
            n["artifacts"].append(dict(attemptId=attempt,runId=run,nodeId=n["id"],contentDigest="sha256:"+gates.sha(b"ok"),
                                       commit="b"*40,mode="codex",repositoryId="201", workBranch=branch,
                                       requirementRevision=1,createdAt="2026-12-26T00:00:00Z"))
        return detail

    def test_finish_rejects_unlinked_repository_or_wrong_workflow(self):
        detail=self.prepared()
        self.link["repository"]["repositoryId"]="202"
        with self.assertRaisesRegex(RuntimeError, "linked"):
            self.gate.finish(detail)
        detail["state"]="waiting"
        with self.assertRaisesRegex(RuntimeError, "completed"):
            self.gate.finish(detail)

    def test_no_demo_or_unfinished_tasks(self):
        detail=self.prepared()
        first=gates.nodes(detail)[0]
        task=first["tasks"][0]
        path=self.gate.workspace(detail["id"],task["taskId"],first["artifacts"][0]["attemptId"])
        (path.parent/"journal.json").write_text(json.dumps(dict(threadId="demo-123")))
        with self.assertRaisesRegex(RuntimeError, "thread"):
            self.gate.finish(detail)
        task["state"]="failed"
        with self.assertRaisesRegex(RuntimeError, "succeeded"):
            self.gate.finish(detail)

    def test_only_verified_candidate_reaches_promotion(self):
        detail=self.prepared()
        chain=gates.nodes(detail)
        for i,node in enumerate(chain[:-1],1):
            node["artifacts"][0]["commit"]=f"{i:040x}"
        final=chain[-2]["artifacts"][0]
        text=b"Result\nAGENTSHIP_CONVERGED\n"
        final["contentDigest"]="sha256:"+gates.sha(text)
        app=b"<p>test</p>"
        tasks=b"- [x] Good\n"*3
        docs="openspec/changes/offline-task-list/"
        payload={docs+"tasks.md":tasks,docs+"proposal.md":b"proposal",docs+"specs/tasks/spec.md":b"spec",
                 "index.html":app,"TESTS.md":b"Procedure"}
        self.gate.node="node"
        self.gate.openspec="openspec"

        def host(command, **kw):
            if command[0]=="node":
                report=dict(sha256=gates.sha(app),status="pass",cases=gates.CASES,cleanup="complete",
                            blockedRequests=0,pageErrors=0,node="v22",playwright="1.66",browser="159.0",
                            captures=[],probeSha256=gates.sha(Path(command[1]).read_bytes()))
                (Path(command[3])/"report.json").write_text(json.dumps(report))
            elif command[0]=="openspec":
                self.assertIn("--strict", command)
                self.assertEqual((Path(kw["cwd"])/docs/"tasks.md").read_bytes(),tasks)
            elif command[0]=="git":
                if "merge-base" in command:
                    self.assertIn("--is-ancestor",command)
                elif "ls-tree" in command:
                    data=b"".join(b"100644 blob "+b"a"*40+b"\t"+p.encode()+b"\0" for p in payload)
                    return unittest.mock.Mock(returncode=0,stdout=data)
                else:
                    rev,p=command[-1].split(":",1)
                    data=(text if rev==final["commit"] else b"ok") if p.endswith("/result.md") else payload[p]
                    return unittest.mock.Mock(returncode=0,stdout=data)
            else:
                self.fail(command)
            return unittest.mock.Mock(returncode=0,stdout=b"")

        with patch("subprocess.run", side_effect=host),patch("release.promote",return_value={"main":"m"}) as promote:
            payload["TESTS.md"]=b"Sensitive C:\\Users\\localuser\\documents"
            with self.assertRaisesRegex(RuntimeError,"private"):
                self.gate.finish(detail)
            payload["TESTS.md"]=b"Procedure"
            payload[docs+"tasks.md"]=b"- [ ] pending"
            with self.assertRaisesRegex(RuntimeError,"tasks"):
                self.gate.finish(detail)
            payload[docs+"tasks.md"]=tasks
            final["contentDigest"]="sha256:"+gates.sha(b"other")
            with self.assertRaisesRegex(RuntimeError,"digest"):
                self.gate.finish(detail)
            promote.assert_not_called()
            final["contentDigest"]="sha256:"+gates.sha(text)
            for index,role in [(9, "implementation-agent"), (14, "ui-testing-agent")]:
                with self.assertRaisesRegex(RuntimeError,"browser replay"):
                    self.gate.finish(detail)
                node=chain[index]
                task=node["tasks"][0]
                task["roleId"]=role
                qid=uid()
                reply=self.gate.browser(app,qid)
                self.answers.append(dict(id=qid, taskId=task["taskId"],nodeId=node["nodeId"],roleId=role,
                                         text="AGENTSHIP_BROWSER_CHECK", deliveryState="delivered",
                                         state="answered", answer="AGENTSHIP_BROWSER_RESULT " + json.dumps(reply)))
            self.answers[1]["deliveryState"]="pending"
            with self.assertRaisesRegex(RuntimeError,"browser replay"):
                self.gate.finish(detail)
            self.answers[1]["deliveryState"]="delivered"
            promote.assert_not_called()
            self.assertEqual(self.gate.finish(detail),{"main":"m"})
            self.assertEqual(promote.call_args.kwargs["files"],["index.html","TESTS.md"])
            self.assertEqual(promote.call_args.kwargs["remote"],self.link["repository"]["displayName"])
            self.assertEqual(len(list((self.output/"reports").glob("*.md"))),21)
            self.assertEqual(len(json.loads((self.output/"workflow.json").read_bytes())["nodes"]),22)

    def test_local_bare_marker_and_exact_repository(self):
        import subprocess
        detail = self.prepared()
        self.gate.github_owner = None
        name = "local/agentship-" + detail["requirementId"]
        detail["git"]["repository"].update(provider="local", displayName=name)
        detail["gitPlan"].update(provider="local", visibility=None, repositoryName=name)
        detail["mode"] = "local"
        bare = self.gate.state / "repositories" / (gates.sha(name.encode()) + ".git")
        subprocess.run(["git", "init", "--bare", "--quiet", "--template=", str(bare)], check=True)
        command = ["git", "-C", str(bare), "config", "--local", "agentship.requirement"]
        subprocess.run(command + [uid()], check=True)
        with self.assertRaisesRegex(RuntimeError, "marker"):
            self.gate.remote(detail)
        subprocess.run(command + [detail["requirementId"]], check=True)
        self.assertEqual(self.gate.remote(detail), str(bare))

    def test_private_report_paths_removed_only_in_local_export(self):
        original = b"# Regression\nMachine C:\\Users\\operator\\app\nResult passed\n"
        exported = self.output / "regression.md"
        fingerprint = gates.export_report(original, exported)
        self.assertNotIn(b"operator", exported.read_bytes())
        self.assertIn(b"Result passed", exported.read_bytes())
        self.assertEqual(fingerprint, gates.sha(exported.read_bytes()))

    def test_declines_hardlinks_and_mismatched_browser_fingerprints(self):
        self.asking()
        linked = self.workspace / "index.html"
        os.link(linked, self.state / "extra.html")
        with patch("subprocess.run") as host:
            with self.assertRaisesRegex(RuntimeError, "regular file"):
                self.gate.respond(self.detail)
            host.assert_not_called()
        self.assertFalse(self.actions)

        report = dict(status="pass", cleanup="complete", sha256=gates.sha(b"different candidate"))
        (self.output / "report.json").write_text(json.dumps(report))
        with self.assertRaisesRegex(RuntimeError, "Browser gate failed"):
            gates.browser_summary(self.output, self.app, 0, False)
