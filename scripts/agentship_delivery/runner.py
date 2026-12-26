"""Start a local AgentShip worker and supervise one authenticated feature run."""

import argparse
import contextlib
import getpass
import http.cookiejar
import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


class Api:
    """Keep session cookies and CSRF off the worker even on the same hostname."""

    def __init__(self, origin):
        if not re.fullmatch(r"http://(?:127\.0\.0\.1|localhost):[1-9][0-9]{0,4}", origin):
            raise ValueError("Provide the loopback platform origin including its port.")
        self.origin = origin
        self.csrf = None
        self.platform = urllib.request.build_opener(
            urllib.request.ProxyHandler({}), NoRedirect(),
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.worker = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())

    def login(self, username, password):
        self.csrf = self("/login", {"identifier": username, "password": password})["csrfToken"]

    def __call__(self, path, body=None, method=None, headers=None):
        outgoing = dict(headers or {})
        if body is not None:
            outgoing.setdefault("Idempotency-Key", str(uuid.uuid4()))
            if self.csrf:
                outgoing["X-CSRF-Token"] = self.csrf
        return self._send(self.platform, self.origin + "/api" + path, outgoing, body, method)

    def bridge(self, port, path, body=None):
        return self._send(self.worker, f"http://127.0.0.1:{port}{path}", {}, body)

    def _send(self, opener, url, headers, body, method=None):
        headers.update({"Origin": self.origin, "Accept": "application/json"})
        payload = None
        if body is not None:
            headers["Content-Type"] = "application/json"
            payload = json.dumps(body).encode()
        request = urllib.request.Request(url, data=payload, headers=headers, method=method)
        try:
            with opener.open(request, timeout=20) as response:
                return json.loads(response.read() or b"{}")
        except urllib.error.HTTPError as exc:
            code = "REQUEST_REJECTED"
            with exc, contextlib.suppress(ValueError, AttributeError, TypeError):
                value = json.loads(exc.read(8192)).get("error", {}).get("code")
                if re.fullmatch("[A-Z0-9_]{1,64}", value):
                    code = value
            raise RuntimeError(f"AgentShip HTTP {exc.code} {code}") from None


def options(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--username", required=True)
    parser.add_argument("--workflow", type=lambda arg: str(uuid.UUID(arg)), required=True)
    parser.add_argument("--project", type=lambda arg: str(uuid.UUID(arg)), required=True)
    parser.add_argument("--name")
    parser.add_argument("--requirement", type=Path, help="UTF-8 approved requirement text")
    parser.add_argument("--state", type=Path, required=True, help="Dedicated private worker directory")
    parser.add_argument("--output", type=Path, required=True, help="Dedicated evidence directory")
    parser.add_argument("--jar", type=Path, required=True)
    parser.add_argument("--java", help="Path to java 21")
    parser.add_argument("--platform", default="http://127.0.0.1:4173")
    parser.add_argument("--port", type=int, default=4786)
    parser.add_argument("--github-owner", help="Opt in to private GitHub delivery under this account")
    parser.add_argument("--resume", type=lambda arg: str(uuid.UUID(arg)), help="Resume an existing run ID")
    args = parser.parse_args(argv)
    if not args.resume and not (args.name and args.requirement):
        parser.error("Fresh runs require --name and --requirement")
    if not 1024 <= args.port <= 65535:
        parser.error("Worker port must be in 1024..65535")
    if args.github_owner is not None and not re.fullmatch("[A-Za-z0-9][A-Za-z0-9-]{0,38}", args.github_owner):
        parser.error("Invalid GitHub owner")
    args.output = args.output.resolve()
    args.state = args.state.resolve()
    args.jar = args.jar.resolve()
    if args.output.is_relative_to(args.state) or args.state.is_relative_to(args.output):
        parser.error("Keep worker state separate from delivery output")
    if not args.java:
        runtime = Path(os.environ.get("LOCALAPPDATA", "")) / "AgentShip/runtime"
        args.java = str(next(runtime.glob("jdk-21*/bin/java.exe"), "java"))
    return args


def mode(args):
    return "codex" if args.github_owner else "local"


def worker_environment(args):
    env = os.environ.copy()
    for key in ("GH_TOKEN", "GITHUB_TOKEN", "AGENTSHIP_GITHUB_TOKEN"):
        env.pop(key, None)
    if args.github_owner:
        env["AGENTSHIP_GITHUB_TOKEN"] = os.environ.get("AGENTSHIP_GITHUB_TOKEN") or subprocess.check_output(
            ["gh", "auth", "token", "-h", "github.com"], text=True, timeout=15).strip()
    return env


@contextlib.contextmanager
def worker(args, api):
    command = [args.java, "-jar", str(args.jar), "--worker", "--platform", args.platform,
               "--state-dir", str(args.state), "--name", "AgentShip delivery " + mode(args),
               "--port", str(args.port), "--mode", mode(args),
               "--git-provider", "github" if args.github_owner else "local",
               "--execute-git", "--execute-agents"]
    env = worker_environment(args)
    if not (args.state / "device-state.json").exists():
        command.extend(["--pair-code", api("/devices/pair", {})["code"]])
    process = subprocess.Popen(command, env=env, stdin=subprocess.DEVNULL)
    try:
        yield wait_online(args, api, process)
    finally:
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)


def wait_online(args, api, process):
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError("Worker exited. Check the worker diagnostic, state folder, mode and port.")
        try:
            status = api.bridge(args.port, "/status")
        except OSError:
            time.sleep(1)
            continue
        if status.get("mode") != mode(args):
            raise RuntimeError("Unexpected worker mode. Check the state folder and port.")
        if status.get("executeGit") is not True or status.get("executeAgents") is not True:
            raise RuntimeError("Worker execution capabilities missing. Rebuild and use the updated worker JAR.")
        if status.get("connectivity") == "online" and status.get("codexStatus") == "available":
            return status["deviceId"]
        time.sleep(1)
    raise RuntimeError("Worker did not come online with Codex available in 90 seconds.")


def start(args, api, flow, device):
    description = args.requirement.read_text(encoding="utf-8-sig").strip()
    if not description or len(description) > 16_000:
        raise ValueError("The approved requirement must contain 1–16000 characters.")
    proof = api.bridge(args.port, "/proof", api("/devices/challenge", {}))
    if proof["deviceId"] != device:
        raise RuntimeError("Device proof came from another worker.")
    requirement = api("/objects/requirements", {
        "name": args.name, "data": {"projectId": args.project, "description": description}})
    print("Created requirement", requirement["id"], flush=True)
    request = dict(requirementId=requirement["id"], requirementVersion=requirement["version"],
                   workflowId=flow["id"], workflowVersion=flow["workflowVersion"],
                   workType="feature", deviceProof=proof)
    if args.github_owner:
        request["githubNamespace"] = args.github_owner
    receipt = api("/runs", request)
    return receipt["runId"], requirement["id"]


def check_run(args, detail, run_id, flow_version, device=None, requirement=None):
    if (detail["id"] != run_id or detail["mode"] != mode(args)
            or detail["projectId"] != args.project or detail["workflowId"] != args.workflow
            or detail["workflowVersion"] != flow_version or detail["workType"] != "feature"
            or detail["requirementRevision"] != 1
            or (requirement and detail["requirementId"] != requirement)):
        raise RuntimeError("Run identity, requirement revision or workflow changed.")
    if device and detail["deviceStatus"]["id"] != device:
        raise RuntimeError("Run belongs to another device. Resume on its original worker.")
    owner = args.github_owner or "local"
    expected = dict(createRepository=True, workBranch="feature/" + run_id, baseBranch="dev",
                    provider="github" if args.github_owner else "local",
                    visibility="private" if args.github_owner else None,
                    repositoryName=owner + "/agentship-" + detail["requirementId"])
    if any(detail["gitPlan"].get(k) != value for k, value in expected.items()):
        raise RuntimeError("Git plan must target this requirement's new private or local repository.")


def snapshot(detail):
    """Keep credentials, questions, logs and agent text out of the progress file."""
    def select(item, keys):
        return {k: item[k] for k in keys.split() if k in item}

    progress = select(detail, "id mode state projectId workflowId workflowVersion "
                              "requirementId requirementRevision blockerCode")
    progress["nodes"] = []
    for stage in detail["stages"]:
        for node in stage["nodes"]:
            progress["nodes"].append({
                **select(node, "nodeId type state wave"),
                "phase": stage["name"], "node": node["name"],
                "tasks": [select(t, "roleDisplayName state attemptNumber reasonCode") for t in node["tasks"]],
                "artifacts": [select(a, "id commit contentDigest createdAt") for a in node["artifacts"]]})
    return progress


def save_progress(output, progress):
    stamp = datetime.now(timezone.utc).isoformat(timespec="seconds")
    temp = output / "status.tmp"
    temp.write_text(json.dumps(dict(progress, observedAt=stamp), indent=2), encoding="utf-8")
    temp.replace(output / "status.json")
    nodes = progress["nodes"]
    completed = sum(n["state"] == "complete" for n in nodes)
    active = [n["node"] for n in nodes if n["state"] not in ("blocked", "complete")]
    print(stamp, progress["state"], f"{completed}/{len(nodes)}", progress.get("blockerCode", ""),
          ascii(active), flush=True)


def validate_output(args):
    status = args.output / "status.json"
    if status.exists() and (not args.resume or json.loads(status.read_bytes())["id"] != args.resume):
        raise RuntimeError("Choose a separate output directory or resume its original run.")
    args.output.mkdir(parents=True, exist_ok=True)


def poll(api, run_id):
    # Retry only the progress read. A timed-out command may already have taken effect.
    for delay in (1, 2, 4, 8):
        try:
            return api("/runs/" + run_id)
        except OSError:
            time.sleep(delay)
    return api("/runs/" + run_id)


def deliver(args, api, gates, device):
    validate_output(args)
    flow = api("/objects/flows/" + args.workflow)
    gates.preflight(flow)
    run_id, requirement = (args.resume, None) if args.resume else start(args, api, flow, device)
    print("Monitoring", args.platform + "/runs/" + run_id, flush=True)
    previous = None
    answered_version = None
    scheduling_deadline = None
    while True:
        detail = poll(api, run_id)
        check_run(args, detail, run_id, flow["workflowVersion"], device, requirement)
        current = snapshot(detail)
        if current != previous:
            save_progress(args.output, current)
            previous = current
        state = detail["state"]
        # Git preparation commits this handoff before the next worker heartbeat schedules node one.
        if state == "waiting" and detail.get("blockerCode") == "AGENT_EXECUTION_PENDING":
            now = time.monotonic()
            if scheduling_deadline is None:
                scheduling_deadline = now + 120
            if now >= scheduling_deadline:
                raise RuntimeError("Agent scheduler did not pick up the run within 120 seconds.")
            time.sleep(5)
            continue
        scheduling_deadline = None
        if state == "completed":
            print("Workflow completed. Verifying the candidate and Git handoff.", flush=True)
            result = gates.finish(detail)
            if not result or not result.get("main"):
                raise RuntimeError("Git handoff did not return a verified main commit.")
            print("Delivered main", result["main"], flush=True)
            return result
        if state == "waiting" and detail.get("blockerCode") == "AGENT_QUESTION_PENDING":
            version = detail.get("version", 0)
            if version != answered_version and gates.respond(detail):
                answered_version = version
            if version == answered_version:
                time.sleep(5)
                continue
        if state not in {"queued", "preparing", "running"}:
            raise RuntimeError("Run blocked by " + (detail.get("blockerCode") or state))
        time.sleep(5)


def supervise(args, api, gates):
    validate_output(args)
    if args.resume:
        # Check the planned destination before a paired worker can poll for more work.
        detail = api("/runs/" + args.resume)
        check_run(args, detail, args.resume, detail["workflowVersion"])
        if not (args.state / "device-state.json").is_file():
            raise RuntimeError("Resume requires the original paired worker state.")
    with worker(args, api) as device:
        return deliver(args, api, gates, device)


def main(argv):
    from gates import DeliveryGates

    args = options(argv)
    if not args.jar.is_file() or not shutil.which(args.java):
        raise ValueError("Provide the packaged platform JAR and Java 21 executable.")
    for tool in ("git", "codex", *(["gh"] if args.github_owner else [])):
        if not shutil.which(tool):
            raise RuntimeError(f"Required tool is missing from PATH: {tool}")
    if not args.resume and not args.requirement.is_file():
        raise ValueError("Provide the approved requirement file.")
    if not sys.stdin.isatty():
        raise RuntimeError("Start the runner in a terminal for masked password entry.")
    api = Api(args.platform)
    api.login(args.username, getpass.getpass("AgentShip password: "))
    try:
        gates = DeliveryGates(api, args.state, args.output, args.github_owner)
        supervise(args, api, gates)
    finally:
        with contextlib.suppress(OSError, RuntimeError):
            api("/logout", {})


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except (RuntimeError, ValueError) as error:
        sys.exit(f"Delivery stopped. {error}")
    except (OSError, subprocess.SubprocessError, KeyError) as error:
        # Commands may contain a pairing code. Do not print process arguments.
        sys.exit(f"Delivery stopped ({type(error).__name__}). Check prerequisites and worker connectivity.")
