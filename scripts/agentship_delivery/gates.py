"""Bounded evidence gates for the offline task list Full Delivery profile."""
from contextlib import contextmanager
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from urllib.parse import urlencode
import uuid


PROBE = Path(__file__).resolve().parent / "browser" / "probe.cjs"
MAX_APP = 512 * 1024
CHANGE = "offline-task-list"
CASES = ("empty-list blank-input literal-add duplicate-toggle reload-complete reopen reload-reopen "
         "delete reload-delete keyboard narrow-layout zoom-200 storage-denied storage-recovered").split()
ANSWER = "AGENTSHIP_BROWSER_RESULT "


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def nodes(record):
    return [node for stage in record["stages"] for node in stage["nodes"]]


def browser_request(question):
    return question["text"].strip().removesuffix("?").strip() == "AGENTSHIP_BROWSER_CHECK"


def executable(name):
    path = shutil.which(name)
    require(path, f"Missing {name} on PATH.")
    return os.path.abspath(path)


def tool_env():
    keep = {"SYSTEMROOT", "USERPROFILE", "PATH", "LOCALAPPDATA", "WINDIR", "COMSPEC",
            "HOME", "PATHEXT", "TEMP", "TMP", "APPDATA", "PROGRAMFILES", "PROGRAMFILES(X86)",
            "PLAYWRIGHT_CORE_PATH"}
    return {**{k: v for k, v in os.environ.items() if k.upper() in keep},
            "OPENSPEC_TELEMETRY": "0", "GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": os.devnull,
            "GIT_TERMINAL_PROMPT": "0", "GIT_NO_REPLACE_OBJECTS": "1"}


def checked(command, cwd, failure, timeout=30):
    result = subprocess.run(command, cwd=cwd, timeout=timeout, env=tool_env(), stdin=subprocess.DEVNULL,
                            capture_output=True)
    require(result.returncode == 0, failure)
    return result.stdout


def identifier(value):
    return str(uuid.UUID(value))


def sha(data):
    return hashlib.sha256(data).hexdigest()


def read_file(path, limit=MAX_APP):
    require(path.is_file() and not path.is_symlink() and path.stat().st_nlink == 1,
            f"Expected a single regular file for {path.name}.")
    with path.open("rb") as stream:
        data = stream.read(limit + 1)
    require(0 < len(data) <= limit, f"Invalid size for {path.name}.")
    return data


def browser_summary(target, app, exit_code, allow_failure):
    failure = f"Browser gate failed. See {target.name}/report.json."
    require((target / "report.json").is_file(), failure)
    raw = read_file(target / "report.json", 32_768)
    report = json.loads(raw)
    require(report.get("cleanup") == "complete"
            and report["sha256"] == sha(app) and report["probeSha256"] == sha(PROBE.read_bytes())
            and report["blockedRequests"] == report["pageErrors"] == 0, failure)
    evidence = {k: report[k] for k in ("status", "sha256", "probeSha256", "cases", "blockedRequests",
                                       "pageErrors", "cleanup")}
    if exit_code:
        require(allow_failure and exit_code == 1 and report["status"] == "fail" and report.get("failed") in CASES
                and set(report["cases"]).issubset(CASES), failure)
        evidence["failed"] = report["failed"]
        evidence["diagnostic"] = "The named case failed. Correct the candidate and request a fresh browser check."
    else:
        require(report["status"] == "pass" and sorted(report["cases"]) == sorted(CASES), failure)
    for version in ("node", "browser", "playwright"):
        require(re.fullmatch(r"v?[0-9.]{1,40}", report[version]), "Unexpected browser tool version.")
        evidence[version] = report[version]
    evidence["captures"] = {}
    for shot in report["captures"]:
        name = shot["file"]
        require(re.fullmatch(r"[\w-]{1,80}\.png", name) and shot["sha256"] == sha(read_file(target / name, 8 << 20)),
                "Invalid browser screenshot evidence.")
        evidence["captures"][name] = shot["sha256"]
    evidence["reportSha256"] = sha(raw)
    evidence["command"] = "node scripts/agentship_delivery/browser/probe.cjs <isolated-index.html> <output>"
    evidence["context"] = "Offline Edge, fresh disposable profile, local file, automated checks only, no human review."
    evidence["exitCode"] = exit_code
    return evidence


def git(source, *args):
    return checked(["git", "-c", "core.longpaths=true", "-c", "core.fsmonitor=false", *args],
                   source, "Git could not verify the candidate or parent commit.")


def revision(value):
    require(re.fullmatch("[a-f0-9]{40}", value), "Invalid Git revision.")
    return value


def final_files(workspace, commit):
    """Read the committed allowlist, never the worker's mutable checkout."""
    prefix = f"openspec/changes/{CHANGE}/"
    paths = git(workspace, "ls-tree", "-rz", commit, "--", "index.html", "TESTS.md", prefix)
    selected = {}
    for entry in paths.split(b"\0"):
        if not entry:
            continue
        metadata, path = entry.decode("utf-8").split("\t", 1)
        if path not in ("index.html", "TESTS.md") and not path.endswith(".md"):
            continue
        require(metadata.startswith("100644 blob ") and all(re.fullmatch(r"[\w-]+(?:\.md|\.html)?", p)
                for p in path.split("/")), "Unexpected delivery path or mode.")
        selected[path] = git(workspace, "cat-file", "blob", commit + ":" + path)
        require(0 < len(selected[path]) <= MAX_APP, "Invalid delivery file size.")
    require({"index.html", "TESTS.md", prefix + "tasks.md"} <= selected.keys(), "Missing delivery files.")
    tasks = re.findall(rb"(?m)^\s*[-*]\s+\[(.)\]\s+", selected[prefix + "tasks.md"])
    require(tasks and all(t.lower() == b"x" for t in tasks), "Expected all OpenSpec tasks to be complete.")
    return selected


def export_report(report, destination):
    from release import _SENSITIVE
    lines = report.splitlines(keepends=True)
    public = b"".join(b"[sensitive line removed]\n" if _SENSITIVE.search(line) else line for line in lines)
    destination.write_bytes(public)
    return sha(public)


class DeliveryGates:
    def __init__(self, api, state, output, github_owner=None):
        self.api = api
        self.state = Path(state).resolve()
        self.output = Path(output).resolve()
        self.github_owner = github_owner
        self.answered = set()

    def preflight(self, flow):
        graph = flow["data"]
        chain = nodes(graph)
        msg = "Expected the six-stage serial Skill Library - Full Delivery v1 workflow."
        require(flow["name"] == "Skill Library - Full Delivery" and flow["workflowVersion"] == 1
                and [len(s["nodes"]) for s in graph["stages"]] == [4, 2, 3, 1, 10, 2], msg)
        require(len({n["id"] for n in chain}) == 22
                and len({n.get("coordinatorId") for n in chain[:-1]}) == 16, msg)
        for i, n in enumerate(chain):
            require(n["dependencies"] == ([chain[i - 1]["id"]] if i else [])
                    and n["type"] == ("end" if i == 21 else "work")
                    and not n.get("agentIds") and (i == 21 or n.get("coordinatorId")), msg)

        pw = Path(os.environ.get("PLAYWRIGHT_CORE_PATH", ""))
        require(pw.is_absolute() and (pw / "package.json").is_file()
                and json.loads((pw / "package.json").read_bytes()).get("name") == "playwright-core",
                "Set PLAYWRIGHT_CORE_PATH to the trusted playwright-core module directory.")
        self.node = executable("node")
        self.openspec = executable("openspec.cmd" if os.name == "nt" else "openspec")
        require(PROBE.is_file(), "The delivery browser probe is missing.")
        checked([self.node, "--check", str(PROBE)], PROBE.parent, "Cannot parse the browser probe.")
        checked([self.openspec, "--version"], PROBE.parent, "Cannot run the OpenSpec CLI.")
        if os.name == "nt":
            require(any((Path(os.environ.get(root, "")) / "Microsoft/Edge/Application/msedge.exe").is_file()
                        for root in ("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA")), "Install Microsoft Edge.")
        else:
            executable("microsoft-edge")
        self.workflow = flow["id"]
        self.chain = [n["id"] for n in chain]

    @contextmanager
    def chat(self, path):
        lease = self.api(path + "/chat", {"action": "acquire", "tabId": str(uuid.uuid4())})
        query = {"tabId": lease["tabId"], "epoch": lease["epoch"]}
        proof = dict(query, leaseCredential=lease["credential"])
        try:
            view = self.api(path + "/chat?" + urlencode(query), headers={"X-Chat-Lease": lease["credential"]})
            yield proof, view["questions"]
        finally:
            self.api(path + "/chat", dict(proof, action="release"))

    def workspace(self, run, task, attempt):
        directory = self.state / "agent-jobs" / identifier(run) / identifier(task) / identifier(attempt) / "workspace"
        require(directory.resolve(strict=True) == directory, "Unexpected worker workspace link.")
        return directory

    def browser(self, app, label, allow_failure=False):
        target = Path(tempfile.mkdtemp(prefix=label + "-", dir=self.output))
        with tempfile.TemporaryDirectory() as scratch:
            page = Path(scratch) / "index.html"
            page.write_bytes(app)
            result = subprocess.run([self.node, str(PROBE), str(page), str(target)], cwd=PROBE.parent,
                                    timeout=120, env=tool_env(), stdin=subprocess.DEVNULL, capture_output=True)
        return browser_summary(target, app, result.returncode, allow_failure)

    def respond(self, detail):
        if detail["state"] != "waiting" or detail.get("blockerCode") != "AGENT_QUESTION_PENDING":
            return False
        run = identifier(detail["id"])
        path = "/runs/" + run
        with self.chat(path) as (proof, questions):
            pending = [q for q in questions if q["canReply"]]
            if len(pending) != 1:
                return False
            question = pending[0]
            if not browser_request(question):
                return False
            key = identifier(question["id"])
            if key in self.answered:
                return True
            task = identifier(question["taskId"])
            current, = [t for n in nodes(detail) if n["nodeId"] == question["nodeId"]
                        for t in n["tasks"] if t["taskId"] == task and t["state"] == "waiting_reply"]
            history = self.api(path + "/attempts?taskId=" + task + "&pageSize=100")
            attempt, = [a for a in history["items"] if a["taskId"] == task and a["state"] == "waiting_reply"
                        and a["attemptNumber"] == current["attemptNumber"]]
            page = self.workspace(run, task, attempt["attemptId"]) / "index.html"
            app = read_file(page)
            repairs = self.output / ("repairs-" + task)
            role = current.get("roleId", "")
            allow_failure = ((role == "implementation-agent" or role.endswith("-implementation-agent"))
                             and question["nodeId"] == self.chain[9]
                             and len(list(repairs.glob("*.json"))) < 3)
            evidence = self.browser(app, key, allow_failure)
            require(read_file(page) == app, "Page changed during the browser check.")
            text = ANSWER + json.dumps(evidence, separators=(",", ":"))
            require(len(text) <= 10_000, "Browser evidence exceeds the chat limit.")
            if evidence["status"] == "fail":
                repairs.mkdir(exist_ok=True)
                (repairs / (key + ".json")).write_text(json.dumps(evidence), encoding="utf-8")
            self.api(path + "/actions", dict(proof, action="reply", targetId=key, text=text))
            self.answered.add(key)
            return True

    def remote(self, detail):
        requirement = identifier(detail["requirementId"])
        name = (self.github_owner or "local") + "/agentship-" + requirement
        plan, context = detail["gitPlan"], detail["git"]
        executed = context["repository"]
        provider = "github" if self.github_owner else "local"
        require(detail["mode"] == ("codex" if self.github_owner else "local")
                and plan["createRepository"] and plan["provider"] == executed["provider"] == provider
                and plan["repositoryName"] == executed["displayName"] == name
                and plan["workBranch"] == context["workBranch"] == "feature/" + identifier(detail["id"])
                and plan["baseBranch"] == context["baseBranch"] == "dev"
                and executed["defaultBranch"] == "main", "Git context differs from the approved plan.")
        if self.github_owner:
            record = self.api("/objects/requirements/" + requirement)
            linked = record.get("repository")
            require(record["id"] == requirement and plan["visibility"] == "private" and linked
                    and all(linked[k] == executed[k] for k in ("provider", "repositoryId", "displayName")),
                    "GitHub repository is not linked to this requirement.")
            return name
        bare = self.state / "repositories" / (sha(name.encode()) + ".git")
        require(bare.resolve(strict=True) == bare and git(bare, "config", "--local", "--get",
                "agentship.requirement").decode().strip() == requirement, "Wrong local Git repository marker.")
        return str(bare)

    def verify_reports(self, detail):
        reports = self.output / "reports"
        reports.mkdir(exist_ok=True)
        rows, threads = [], set()
        previous = revision(detail["git"]["baseCommit"])
        chain = nodes(detail)
        require([n["nodeId"] for n in chain] == self.chain and all(n["state"] == "complete" for n in chain)
                and chain[-1]["type"] == "end" and not chain[-1]["tasks"], "Unexpected or unfinished nodes.")
        for i, node in enumerate(chain[:-1], 1):
            require(node["type"] == "work" and len(node["tasks"]) == len(node["artifacts"]) == 1
                    and node["dependencies"] == ([self.chain[i-2]] if i > 1 else []), "Invalid node dependency.")
            task, item = node["tasks"][0], node["artifacts"][0]
            require(task["kind"] == "coordinator" and task["state"] == "succeeded",
                    "Only succeeded coordinator tasks can deliver.")
            require(item["runId"] == detail["id"] and item["nodeId"] == node["nodeId"]
                    and item["mode"] == detail["mode"] and item["requirementRevision"] == 1
                    and item["repositoryId"] == detail["git"]["repository"]["repositoryId"]
                    and item["workBranch"] == detail["git"]["workBranch"], "Artifact is outside the approved run.")
            attempt = identifier(item["attemptId"])
            source = self.workspace(detail["id"], task["taskId"], attempt)
            thread = json.loads(read_file(source.parent / "journal.json", 2 << 20)).get("threadId")
            require(thread and not thread.startswith("demo-") and thread not in threads, "Missing or reused Codex thread.")
            threads.add(thread)
            current = revision(item["commit"])
            git(source, "merge-base", "--is-ancestor", previous, current)
            report = git(source, "cat-file", "blob", f"{current}:.agentship-results/{attempt}/result.md")
            require(report.strip() and "sha256:" + sha(report) == item["contentDigest"], "Report digest mismatch.")
            filename = f"{i:02d}.md"
            exported = export_report(report, reports / filename)
            rows.append(dict(nodeId=node["nodeId"], role=task["roleId"], state=task["state"],
                             attempt=task["attemptNumber"], commit=current, at=item["createdAt"],
                             report="reports/" + filename, originalSha256=sha(report), exportedSha256=exported))
            previous = current
        require(b"AGENTSHIP_CONVERGED" in report.splitlines(), "Missing the convergence decision.")
        rows.append(dict(nodeId=chain[-1]["nodeId"], state="complete", type="end"))
        return source, current, rows

    def reconcile_replays(self, detail, app):
        """Bind each required reply to a delivered question and the retained host report."""
        with self.chat("/runs/" + identifier(detail["id"])) as (_, questions):
            delivered = [q for q in questions if q["state"] == "answered"
                         and q.get("deliveryState") == "delivered" and browser_request(q)]
        evidence = {}
        for index, role in [(9, "implementation-agent"), (14, "ui-testing-agent")]:
            node = nodes(detail)[index]
            task = node["tasks"][0]
            for q in delivered:
                if (q["nodeId"] != node["nodeId"] or q["taskId"] != task["taskId"]
                        or q["roleId"] != task["roleId"] or not q["roleId"].endswith(role)
                        or not q["answer"].startswith(ANSWER)):
                    continue
                reply = json.loads(q["answer"][len(ANSWER):])
                if reply.get("status") != "pass" or reply.get("sha256") != sha(app):
                    continue
                for folder in self.output.glob(identifier(q["id"]) + "-*"):
                    report = folder / "report.json"
                    if (folder.resolve() != folder or not report.is_file()
                            or sha(read_file(report, 32_768)) != reply.get("reportSha256")):
                        continue
                    if browser_summary(folder, app, 0, False) == reply:
                        evidence[role] = dict(questionId=q["id"], report=folder.name + "/report.json",
                                              sha256=reply["reportSha256"])
                        break
                if role in evidence:
                    break
            require(role in evidence, f"Missing matching delivered browser replay for {role}.")
        return evidence

    def finish(self, detail):
        from release import _SENSITIVE, promote
        require(detail["state"] == "completed" and detail["workflowId"] == self.workflow
                and detail["workType"] == "feature" and detail["workflowVersion"] == 1
                and detail["requirementRevision"] == 1, "Expected a completed, unchanged workflow.")
        remote = self.remote(detail)
        source, commit, rows = self.verify_reports(detail)
        payload = final_files(source, commit)
        files = ["index.html", "TESTS.md"]
        require(not any(_SENSITIVE.search(payload[f]) for f in files), "Potential private data in delivery files.")
        replays = self.reconcile_replays(detail, payload["index.html"])
        with tempfile.TemporaryDirectory() as scratch:
            for path, content in payload.items():
                if path.startswith("openspec/"):
                    target = Path(scratch) / path
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_bytes(content)
            checked([self.openspec, "validate", CHANGE, "--strict", "--no-interactive"], scratch,
                    "Strict OpenSpec validation failed.")
        browser = self.browser(payload["index.html"], "final")
        evidence = dict(runId=detail["id"], workflowId=self.workflow, mode=detail["mode"],
                        requirementId=detail["requirementId"], state=detail["state"], nodes=rows,
                        strictOpenSpec=True, browser=browser, replays=replays, files={f: sha(payload[f]) for f in files})
        (self.output / "workflow.json").write_text(json.dumps(evidence, indent=2), encoding="utf-8")
        return promote(source=source, commit=commit, base=detail["git"]["baseCommit"],
                       branch=detail["git"]["workBranch"], remote=remote, output=self.output / "git",
                       files=files, github=bool(self.github_owner))
