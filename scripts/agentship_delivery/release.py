"""Explicit, post-verification Git delivery for AgentShip."""
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import time


_SENSITIVE = re.compile(
    rb"(?i)(?:github_pat_|gh[pousr]_[a-z0-9]{20,}|sk-[a-z0-9_-]{20,}|AKIA[A-Z0-9]{16}"
    rb"|-----BEGIN [A-Z ]*PRIVATE KEY-----|bearer [\w.-]{12,}"
    rb"|[a-z]:[\\/]+users[\\/]+|/(?:home|users)/[^/]+/|https?://[^/\s]+:[^/\s]+@"
    rb"|(?:api[_-]?key|password|client_secret|access_token)['\"]?\s*[:=]\s*['\"]?[\w./+=-]{10,})"
)


def _validate_inputs(source, output, branch, commit, base, files):
    if not re.fullmatch(r"feature/[a-zA-Z0-9][a-zA-Z0-9_-]{0,100}", branch):
        raise ValueError("A prepared AgentShip feature branch is required")
    if not all(re.fullmatch(r"[a-f0-9]{40}", sha) for sha in (commit, base)):
        raise ValueError("Expected full commit IDs")
    if source.is_symlink() or not (source / ".git").is_dir() or (source / ".git").is_symlink():
        raise ValueError("Expected a local checkout")
    if output.is_symlink() or output.resolve().is_relative_to(source.resolve()):
        raise ValueError("A separate output directory is required")
    if not files or len(set(p.casefold() for p in files)) != len(files):
        raise ValueError("Empty or duplicate file paths")
    for path in files:
        for part in path.split("/"):
            if (not part or part.startswith((".", " ")) or part.endswith((" ", "."))
                    or re.search(r'[\x00-\x1f:*?"<>|\\]', part)
                    or re.fullmatch(r"(?i)(aux|con|nul|prn|lpt\d|com\d)(\..*)?", part)
                    or part.casefold().endswith((".key", ".pem", ".pfx", ".env"))):
                raise ValueError("Invalid or private delivery path")


def _validate_local(remote, output):
    bare = Path(remote)
    if (not bare.is_absolute() or str(remote).startswith(("//", "\\\\"))
            or bare.is_symlink() or not (bare / "HEAD").is_file() or not (bare / "objects").is_dir()
            or output.resolve().is_relative_to(bare.resolve())):
        raise ValueError("Expected a separate, absolute bare repository")
    if _git(bare, "rev-parse", "--is-bare-repository").strip() != b"true":
        raise ValueError("Local remote must be bare")


def _environment(github):
    tokens = ("AGENTSHIP_GITHUB_TOKEN", "GH_TOKEN", "GITHUB_TOKEN")
    env = {k: v for k, v in os.environ.items()
           if not k.upper().startswith("GIT_") and k.upper() not in tokens}
    if github:
        env.update(GH_HOST="github.com", GH_PROMPT_DISABLED="1", GH_NO_UPDATE_NOTIFIER="1")
        for key in tokens:
            if os.environ.get(key):
                env["GH_TOKEN"] = os.environ[key]
                break
    return env


def _gh(*args):
    result = subprocess.run(["gh", *args], env=_environment(True), input=b"", capture_output=True, timeout=90)
    if result.returncode:
        raise RuntimeError(f"gh {args[0]} {args[1]} failed. Check gh authentication and repository access")
    return json.loads(result.stdout) if "--json" in args else None


def _github_remote(name):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9-]*/[A-Za-z0-9_][A-Za-z0-9._-]*", name):
        raise ValueError("Expected owner/repository")
    repo = _gh("repo", "view", name, "--json",
               "nameWithOwner,visibility,defaultBranchRef,deleteBranchOnMerge,mergeCommitAllowed")
    if repo["nameWithOwner"].casefold() != name.casefold() or repo["visibility"] != "PRIVATE":
        raise ValueError("Expected the authorized private repository")
    if ((repo.get("defaultBranchRef") or {}).get("name") != "main"
            or repo["deleteBranchOnMerge"] or not repo["mergeCommitAllowed"]):
        raise ValueError("Expected main, merge commits enabled and automatic branch deletion disabled")
    return "https://github.com/" + name + ".git"


def _git(repo, *args, data=b"", date=None):
    github = any(str(a).startswith("https://github.com/") for a in args)
    env = _environment(github)
    env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1", GIT_TERMINAL_PROMPT="0",
               GIT_AUTHOR_NAME="AgentShip", GIT_COMMITTER_NAME="AgentShip",
               GIT_AUTHOR_EMAIL="delivery@agentship.invalid", GIT_COMMITTER_EMAIL="delivery@agentship.invalid",
               GIT_NO_REPLACE_OBJECTS="1")
    if date:
        env.update(GIT_AUTHOR_DATE=date, GIT_COMMITTER_DATE=date)
    command = ["git", "-C", str(repo), "-c", "core.longpaths=true", "-c", "core.hooksPath=/dev/null"]
    if github:
        command.extend(["-c", "credential.https://github.com.helper=!gh auth git-credential",
                        "-c", "http.followRedirects=false"])
    result = subprocess.run([*command, *args],
                            env=env, input=data, capture_output=True, timeout=90)
    if result.returncode:
        raise RuntimeError(f"Git {args[0]} failed during delivery")
    return result.stdout


def _tree(repo, revision):
    result = {}
    for row in _git(repo, "ls-tree", "-rz", revision).split(b"\0"):
        if row:
            entry, name = row.split(b"\t", 1)
            result[name.decode()] = entry
    return result


def _select(repo, original, reviewed, files):
    if len({name.casefold() for name in [*original, *files]}) != len(set(original).union(files)):
        raise ValueError("Selected path collides with existing file")
    selected = {}
    for name in files:
        entry = reviewed.get(name, b"")
        if not entry.startswith((b"100644 blob ", b"100755 blob ")):
            raise ValueError("Each approved path must be a tracked regular file")
        selected[name] = entry
    query = b"".join(item.split()[2] + b"\n" for item in selected.values())
    blobs = _git(repo, "cat-file", "--batch", data=query)
    if _SENSITIVE.search(blobs):
        raise ValueError("Delivery blocked by possible credential or private profile path")
    if all(original.get(path) == entry for path, entry in selected.items()):
        raise ValueError("The approved files contain no changes")
    return selected


def _snapshot(repo, source, commit, base, files):
    # Borrow immutable objects in place. Do not fetch private agent report
    # history into the delivery directory, even during interrupted execution.
    objects = source / ".git" / "objects"
    if not objects.is_dir() or objects.is_symlink() or re.search(r"[\r\n]", str(objects)):
        raise ValueError("Invalid source object directory")
    alternate = Path(repo) / "objects" / "info" / "alternates"
    alternate.write_bytes((objects.as_posix() + "\n").encode())
    _git(repo, "merge-base", "--is-ancestor", base, commit)
    original = _tree(repo, base)
    reviewed = _tree(repo, commit)
    selected = _select(repo, original, reviewed, files)
    _git(repo, "read-tree", base)
    entries = b"".join(entry + b"\t" + path.encode() + b"\0" for path, entry in selected.items())
    _git(repo, "update-index", "-z", "--index-info", data=entries)
    tree = _git(repo, "write-tree").decode().strip()
    if _tree(repo, tree) != {**original, **selected}:
        raise RuntimeError("Delivery changed a path outside the approved list")
    date = _git(repo, "show", "-s", "--format=%cI", commit).decode().strip()
    feature = _git(repo, "commit-tree", tree, "-p", base, "-m",
                   f"Deliver AgentShip snapshot {commit}", date=date).decode().strip()
    return tree, feature, date


def _refs(repo, remote, branch):
    lines = _git(repo, "ls-remote", "--heads", remote, f"refs/heads/{branch}",
                 "refs/heads/dev", "refs/heads/main").decode().splitlines()
    return {ref.removeprefix("refs/heads/"): oid for oid, ref in (line.split() for line in lines)}


def _publish_local(repo, remote, branch, base, feature, tree, date):
    merged = _git(repo, "commit-tree", tree, "-p", base, "-p", feature, "-m",
                  f"Merge {branch} into dev", date=date).decode().strip()
    target = {branch: feature, "dev": merged, "main": merged}
    # Rebuild the same commit IDs on restart. An atomic push can only have
    # applied the entire change or left all three branches at the base.
    previous = _refs(repo, remote, branch)
    if previous == dict.fromkeys(target, base):
        _git(repo, "push", "--atomic", remote,
             *(f"{sha}:refs/heads/{name}" for name, sha in target.items()))
    elif previous != target:
        raise RuntimeError("Remote branches changed since preparation")
    return target, []


def _find_or_create_pr(name, head, target, oid, create):
    def lookup():
        rows = _gh("pr", "list", "--repo", name, "--head", head, "--base", target, "--state", "all",
                   "--json", "number,headRefOid,isCrossRepository")
        return [r["number"] for r in rows if r["headRefOid"] == oid and not r["isCrossRepository"]]

    numbers = lookup()
    if not numbers and create:
        _gh("pr", "create", "--repo", name, "--head", head, "--base", target,
            "--title", f"Deliver {head} to {target}", "--body", f"AgentShip verified head: {oid}")
        # GitHub can acknowledge creation before the PR appears in list results.
        # Only repeat the read, never the creation.
        for attempt in range(6):
            if attempt:
                time.sleep(2)
            numbers = lookup()
            if numbers:
                break
    if len(numbers) != 1:
        raise RuntimeError(f"Expected exactly one matching {head} to {target} pull request")
    return str(numbers[0])


def _checks_ready(pr, link):
    if pr["isDraft"] or pr["reviewDecision"] not in (None, "", "APPROVED"):
        raise RuntimeError(f"Review or draft status prevents merging {link}")
    ready = pr["mergeStateStatus"] == "CLEAN"
    for check in pr["statusCheckRollup"] or []:
        status = check.get("state") or check.get("conclusion") or check.get("status")
        if status in ("PENDING", "IN_PROGRESS", "QUEUED", "REQUESTED", "WAITING"):
            ready = False
        elif status not in ("SUCCESS", "SKIPPED", "NEUTRAL"):
            raise RuntimeError(f"A check failed or is unresolved on {link}")
    return ready


def _merge_pr(name, head, target, oid, base, current):
    number = _find_or_create_pr(name, head, target, oid, current == base)
    link = f"https://github.com/{name}/pull/{number}"
    fields = ("state,headRefName,baseRefName,headRefOid,baseRefOid,isCrossRepository,"
              "isDraft,reviewDecision,statusCheckRollup,mergeStateStatus,mergeCommit")
    deadline = time.monotonic() + 300
    submitted = False
    while True:
        pr = _gh("pr", "view", number, "--repo", name, "--json", fields)
        if (pr["isCrossRepository"] or pr["baseRefName"] != target or pr["headRefName"] != head
                or pr["headRefOid"] != oid):
            raise RuntimeError(f"Pull request identity changed on {link}")
        if pr["state"] == "MERGED":
            return pr["mergeCommit"]["oid"], link
        if pr["state"] != "OPEN" or pr["baseRefOid"] != base or current != base:
            raise RuntimeError(f"Pull request closed or target changed on {link}")
        if not submitted and _checks_ready(pr, link):
            _github_remote(name)
            _gh("pr", "merge", number, "--repo", name, "--merge", "--match-head-commit", oid)
            submitted = True
            continue
        if time.monotonic() >= deadline:
            raise RuntimeError(f"Merge or checks still pending on {link}. Retry to reconcile")
        time.sleep(5)


def _publish_github(repo, name, remote, branch, base, feature, tree):
    refs = _refs(repo, remote, branch)
    if refs == dict.fromkeys([branch, "dev", "main"], base):
        _github_remote(name)
        _git(repo, "push", remote, f"{feature}:refs/heads/{branch}")
        refs[branch] = feature
    if (set(refs) != {branch, "dev", "main"} or refs[branch] != feature
            or (refs["dev"] == base and refs["main"] != base)):
        raise RuntimeError("Remote branches changed since preparation")
    links = []
    for head, target in [(branch, "dev"), ("dev", "main")]:
        merged, link = _merge_pr(name, head, target, refs[head], base, refs[target])
        _git(repo, "fetch", "--no-tags", remote, f"refs/heads/{target}")
        evidence = _git(repo, "show", "-s", "--format=%H %T %P", "FETCH_HEAD").decode().split()
        if evidence != [merged, tree, base, refs[head]]:
            raise RuntimeError(f"Unexpected merge parents or contents for {link}")
        refs[target] = merged
        links.append(link)
    return refs, links


def promote(*, source: Path, commit: str, base: str, branch: str, remote: str,
            output: Path, files: list[str], github: bool = False) -> dict:
    """Promote a verified feature snapshot using a fresh bare index, leaving source untouched."""
    _validate_inputs(source, output, branch, commit, base, files)
    if github:
        url = _github_remote(remote)
    else:
        _validate_local(remote, output)
        url = remote
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as scratch:
        _git(scratch, "init", "--bare", "--template=")
        tree, feature, date = _snapshot(scratch, source.resolve(), commit, base, files)
        if github:
            target, links = _publish_github(scratch, remote, url, branch, base, feature, tree)
        else:
            target, links = _publish_local(scratch, url, branch, base, feature, tree, date)
        if _refs(scratch, url, branch) != target:
            raise RuntimeError("Unable to verify published branches")
        proof = dict(source=commit, base=base, branch=branch, tree=tree, files=files,
                     feature=feature, dev=target["dev"], main=target["main"], pullRequests=links)
        pending = Path(scratch) / "delivery.json"
        pending.write_text(json.dumps(proof, indent=2), encoding="utf-8")
        pending.replace(output / "delivery.json")
    return proof
