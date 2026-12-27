"""Real worker startup against a synthetic loopback platform. No stored user data."""
import argparse
import json
import os
import subprocess
import tempfile
import threading
import time
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path
from zipfile import ZipFile

from verify_first_batch import free_port
from verify_git_worker import Platform


def boundary_checks(args, root):
    classes = root / "classes"
    classes.mkdir()
    dependencies = [str(classes)]
    if args.jar:
        with ZipFile(args.jar) as jar:
            for name in jar.namelist():
                if name.endswith(".class") and name.startswith("BOOT-INF/classes/agentship/"):
                    jar.extract(name, root)
                if name.endswith(".jar") and name.startswith("BOOT-INF/lib/jackson-"):
                    dependencies.append(jar.extract(name, root))
        dependencies.append(str(root / "BOOT-INF" / "classes"))
    else:
        dependencies.extend(os.path.abspath(entry) for entry in args.classpath.split(os.pathsep))
    cp = os.pathsep.join(dependencies)
    compiler = Path(args.java).with_name("javac.exe" if os.name == "nt" else "javac")
    source = Path(__file__).with_name("WorkerPortabilityCheck.java")
    subprocess.run([str(compiler), "-encoding", "UTF-8", "-cp", cp, "-d", str(classes), str(source)],
                   check=True, timeout=40)
    env = {**os.environ, "AGENTSHIP_GITHUB_TOKEN": "synthetic", "GIT_SSH_COMMAND": "synthetic",
           "CODEX_SHELL_TEST": "synthetic"}
    subprocess.run([args.java, "-cp", cp, "agentship.worker.WorkerPortabilityCheck", str(root)],
                   check=True, timeout=75, env=env)


def run(args, root):
    platform = Platform()
    job = platform.prepare()
    job["input"]["gitPlan"]["provider"] = "local"
    server = ThreadingHTTPServer(("127.0.0.1", 0), platform.handler())
    threading.Thread(target=server.serve_forever, daemon=True).start()
    origin = f"http://127.0.0.1:{server.server_port}"
    port = free_port()
    entry = ["-jar", args.jar] if args.jar else ["-cp", args.classpath, "agentship.worker.WorkerMain"]
    cmd = [args.java, *entry, "--worker", "--platform", origin, "--state-dir", str(root / "private"),
           "--mode", "local", "--git-provider", "local", "--execute-git", "--execute-agents", "--port", str(port)]
    env = {key: value for key, value in os.environ.items() if key.upper() != "AGENTSHIP_GITHUB_TOKEN"}
    try:
        for extra in [["--pair-code", "synthetic-pair"], []]:
            with subprocess.Popen(cmd + extra, stderr=subprocess.PIPE, stdout=subprocess.DEVNULL, env=env) as proc:
                try:
                    request = urllib.request.Request(f"http://127.0.0.1:{port}/status", headers={"Origin": origin})
                    deadline = time.monotonic() + 25
                    while time.monotonic() < deadline:
                        if proc.poll() is not None:
                            raise AssertionError("Worker startup failed: " + proc.stderr.read(512).decode())
                        try:
                            with urllib.request.urlopen(request, timeout=1) as response:
                                status = json.load(response)
                            if status["connectivity"] == "online" and platform.events and platform.events[-1]["type"] == "complete":
                                break
                        except OSError:
                            pass
                        time.sleep(.1)
                    else:
                        raise AssertionError("Timed out waiting for local Git preparation")
                    assert status["mode"] == "local" and status["executeGit"] and status["executeAgents"]
                    assert status["codexStatus"] in ("available", "unavailable")
                    assert platform.events[-1]["result"]["external"]["git"]["repository"]["provider"] == "local"
                finally:
                    if proc.poll() is None:
                        proc.terminate()
                    proc.wait(timeout=8)
        failed = subprocess.run(cmd + ["--pair-code", "synthetic-pair"], capture_output=True, timeout=15, env=env)
        assert failed.returncode and b"already paired" in failed.stderr.lower()
        assert b"synthetic-pair" not in failed.stderr and b"synthetic-device-token" not in failed.stderr
        print("PASS local worker pairing, polling, capability flags, Git, restart and safe duplicate-pair error")
    finally:
        server.shutdown()
        server.server_close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--java", required=True)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--jar")
    mode.add_argument("--classpath")
    opts = parser.parse_args()
    parent = os.path.join(os.environ["LOCALAPPDATA"], "AgentShip") if os.name == "nt" else None
    if parent:
        Path(parent).mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="worker-", dir=parent) as folder:
        boundary_checks(opts, Path(folder))
        run(opts, Path(folder))
