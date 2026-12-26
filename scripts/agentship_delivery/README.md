# Full Delivery acceptance runner

This command exercises the running AgentShip API with the saved **Skill Library - Full Delivery** v1 workflow. It pairs a real Codex worker, creates a requirement, schedules all six stages and records the results. On success it verifies and promotes the feature to the repository selected during creation. It leaves the saved workflow and agent permissions intact.

The supplied acceptance profile is an [offline task list with live totals](offline-task-list.md). Its DOM, evidence contract, OpenSpec change and two publishable files are explicit. For other features, supply an appropriate reviewed profile, probe and file allowlist before enabling unattended delivery. Launching a normal dashboard run does not implicitly authorize publishing.

## Prepare the host

Use Windows PowerShell 7, Python 3.12, Java 21, Git, Node 22.15 or compatible, installed Edge and a signed-in Codex CLI with the configured skills. Build the updated worker and platform together using the [local setup](../../LOCAL-DEVELOPMENT.md). Start the platform. Install tools once from the repository root.

```powershell
npm.cmd ci --prefix scripts/agentship_delivery --ignore-scripts --no-audit --no-fund
```

The runner uses an installed Edge browser with a fresh, disposable profile. It never runs agent-supplied host scripts. The pinned Node packages provide the OpenSpec CLI and Playwright Core. Use a short private local worker path outside any repository. Give local and GitHub workers distinct state directories. The state retains device credentials and job journals. Do not publish it.

## Start a run

Run these commands in the repository root. Substitute your AgentShip username, project ID and workflow ID from the signed-in account. The runner prompts for the AgentShip password before it starts. Once started, it never fills in arbitrary decisions on the operator's behalf.

```powershell
$tools = (Resolve-Path scripts/agentship_delivery).Path
$env:Path = "$tools/node_modules/.bin;$env:Path"
$env:PLAYWRIGHT_CORE_PATH = "$tools/node_modules/playwright-core"
$env:OPENSPEC_TELEMETRY = "0"
$runOptions = @(
    "--username", "<username>",
    "--project", "<project-uuid>",
    "--workflow", "<workflow-uuid>",
    "--jar", "platform/target/agentship-platform-0.1.0-SNAPSHOT.jar",
    "--state", "$env:LOCALAPPDATA/AgentShip/w1",
    "--output", "output/delivery-01",
    "--port", "4786"
)
python -u "$tools/runner.py" @runOptions --name "Offline task list with live totals" --requirement "$tools/offline-task-list.md"
```

By default, AgentShip creates a local bare Git repository in the worker state directory. The final step performs an atomic push of the work branch, dev and main after checking the original refs. No GitHub credentials are needed for this mode.

For **private GitHub delivery**, sign in to GitHub CLI on the host. Before the first invocation above, add the following option to the argument array. Keep it for any resume. This authorizes creating the new private repository, pushing the feature, opening two pull requests, and merging them if GitHub permits. Use a different worker state directory and output folder if you already ran the local version.

```powershell
$runOptions += @("--github-owner", "<authorized-account-or-organization>")
```

AgentShip names the new repository `<owner>/agentship-<requirementId>`. The supervisor verifies the run plan, worker, requirement association, remote visibility and branch names. It expects new branches at the same baseline, default branch main, merge commits allowed and automatic branch deletion disabled. It pushes a reviewed snapshot containing only `index.html` and `TESTS.md` on top of the original files. It merges the feature into dev and dev into main through ordinary pull requests and checks the resulting trees, parents and refs. It never force-pushes or bypasses required reviews.

## Evidence and recovery

* `status.json` records the latest state. The dashboard displays the original workflow and task progress.
* A role can request measured evidence by asking exactly `AGENTSHIP_BROWSER_CHECK`. A trusted host probe runs offline on the matching HTML. A failed implementation probe may return bounded failure evidence to its owner for repair. Unknown questions remain open.
* The independent UI step also runs a companion probe that verifies native input and deletion behavior, focus, layout, storage access restoration before mutation and the subsequent save. It measures actual colors, outlines and dimensions in the rendered page. Implementation or UI can ask `AGENTSHIP_BROWSER_DETAILS` after a matching delivered replay. Only measured evidence from that task and candidate is supplied. The UI role must use the committed page. Human accessibility certification remains outside this profile.
* The verifier checks report hashes, commit ancestry, distinct real Codex threads, the final convergence decision, completed tasks and strict OpenSpec validation. It requires matching Implementation and UI evidence, then runs the browser checks again. Read-only agents retain their reports in the exported `reports` directory.
* `workflow.json` captures the verified candidate. Check `git/delivery.json` for the separate promotion result, final commit IDs and any PR links. A completed end node alone does not imply a Git merge.

After an interrupted process, reuse the original directory, arguments and account. The following command does not create another requirement.

```powershell
python -u "$tools/runner.py" @runOptions --resume "<run-uuid>"
```

Check the reported reason before resuming. If the worker is offline, the same state directory restores its device identity. If Git preparation definitively failed before a usable repository existed, use AgentShip's fresh run recovery for that requirement. If a check fails or a real decision is missing, resolve it in the appropriate workflow before promotion. Keep the probe, candidate and evidence unchanged during recovery.

## Regression checks

```powershell
python -m unittest discover -s scripts/agentship_delivery -p 'test_*.py'
node --test scripts/agentship_delivery/browser/probe.test.cjs scripts/agentship_delivery/browser/supplement.test.cjs
```

The Python suite uses disposable Git repositories and mock hosted responses.
The browser suite exercises real Edge with synthetic fixtures. Set
`AGENTSHIP_UI_FIXTURE` to the absolute path of an approved offline task list
`index.html` to include the optional live-candidate test. Neither suite pushes
to GitHub.
