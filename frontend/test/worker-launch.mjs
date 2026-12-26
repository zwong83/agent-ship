import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

// Disposable browser and mocked device/platform boundaries. Never contact an installed worker.
const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_CORE_PATH || 'playwright-core');
const app = await createServer({
  root: fileURLToPath(new URL('..', import.meta.url)),
  server: { host: '127.0.0.1', port: 0, hmr: false },
});
await app.listen();
let browser;
try {
  browser = await chromium.launch({ channel: process.env.PLAYWRIGHT_CHANNEL || 'chrome' });
  const origin = app.resolvedUrls.local[0].replace(/\/$/, '');
  const page = await browser.newPage({ viewport: {width: 1460, height:1400} });
  page.setDefaultTimeout(5000);
  const user = { id: 'user', displayName: 'Operator', username: 'operator' };
  const device = { id: 'worker', name: 'Test PC', mode: 'local', connectivity: 'online', codexStatus: 'available' };
  const requirement = { id: '10000000-0000-4000-8000-000000000001', name: 'Offline tasks', kind: 'requirements', version: 1, data: { projectId: 'p', description: 'Add a task.' }, allowedActions: ['edit', 'view', 'start'] };
  const flow = { id: 'flow', name: 'Local verification', kind: 'flows', workflowVersion: 2, allowedActions: ['use'], data: { stages: [] } };
  const launches = [];
  const keys = [];
  const run = {
    id: '10000000-0000-4000-8000-000000000002', state: 'needs_attention', mode: 'local', deviceStatus: device,
    workflowVersion: 2, workType: 'feature', requirementId: requirement.id, requirementName: requirement.name,
    requirementRevision: 1, allowedActions: [], stages: [{ id: 'stage', name: 'Acceptance', nodes: [
      { nodeId: 'done', name: 'Finish', type: 'end', state: 'blocked', tasks: [], artifactIds: [] },
    ] }],
    gitPlan: { provider: 'local', repositoryName: 'local/synthetic', createRepository: true, workBranch: 'feature/synthetic' },
    gitPreparation: { state: 'needs_attention', mode: 'local', attemptNumber: 1, reasonCode: 'GIT_PREPARATION_FAILED', steps: [] },
  };
  let proofId = device.id;
  let executeAgents = true;
  await page.route('http://127.0.0.1:4781/**', async route => {
    const req = route.request();
    const status = { ...device, deviceId: device.id, executeGit: true, executeAgents };
    await route.fulfill({
      headers: { 'Access-Control-Allow-Origin': origin },
      json: req.method() === 'GET' ? status : { deviceId: proofId, signature: 'fixture-proof', challengeId: 'challenge' },
    });
  });
  await page.route('**/api/**', async route => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/runs' && route.request().method() === 'POST') {
      launches.push(route.request().postDataJSON());
      keys.push(route.request().headers()['idempotency-key']);
      await route.abort('failed');
      return;
    }
    const data = {
      '/api/me': { user, csrfToken: 'fixture' },
      '/api/devices': { items: [device] },
      '/api/projects': { items: [{ id: 'p', name: 'Personal' }] },
      '/api/devices/challenge': { challengeId: 'challenge' },
      '/api/runs': { items: [] },
      ['/api/runs/' + run.id]: run,
      '/api/objects/requirements': route.request().method() === 'POST' ? requirement : { items: [requirement] },
      ['/api/objects/requirements/' + requirement.id]: requirement,
      '/api/objects/flows': { items: [flow] },
      '/api/objects/flows/flow': flow,
    };
    assert.ok(path in data, path);
    await route.fulfill({ json: data[path] });
  });
  await page.goto(origin + '/devices');
  await page.getByText(device.name, { exact: true }).waitFor();
  const mode = page.getByRole('button', { name: /^Local execution mode/ });
  await mode.click();
  assert.equal(await page.getByRole('option', { name: 'Local Git + local Codex' }).count(), 1, 'Pair a real local worker');
  await page.getByRole('option', { name: 'Local Git + local Codex' }).click();
  const command = page.getByLabel('Local worker command');
  assert.match(await command.innerText(), /--mode local --git-provider local/);
  assert.match(await command.innerText(), /--execute-git --execute-agents/);
  assert.doesNotMatch(await command.innerText(), /github/i);
  await mode.click();
  await page.getByRole('option', { name: 'GitHub + local Codex' }).click();
  assert.match(await command.innerText(), /--mode codex --git-provider github/);
  assert.match(await page.locator('.device-note').innerText(), /private/i);
  console.log('PASS worker setup and private GitHub guidance');
  async function selectRun() {
    await page.goto(origin + '/runs/new');
    await page.getByRole('button', { name: /^Select requirements: Select from/ }).click();
    await page.getByRole('option', { name: requirement.name }).click();
    await page.getByRole('button', { name: /^Select process: Select from/ }).click();
    await page.getByRole('option', { name: /Local verification/ }).click();
    await page.getByRole('textbox', { name: /Requirement description/ }).waitFor();
  }
  const start = page.getByRole('button', { name: 'Confirm and initiate the run' });
  device.connectivity = 'offline';
  await selectRun();
  assert.ok(await start.isDisabled(), 'Do not launch with an offline worker');
  await page.getByText(/worker is offline/i).waitFor();
  device.connectivity = 'online';
  executeAgents = false;
  await selectRun();
  await page.getByText(/--execute-agents/).waitFor();
  assert.ok(await start.isDisabled(), 'Do not launch with a Git-only worker');
  executeAgents = true;
  device.codexStatus = 'unavailable';
  await selectRun();
  await page.getByText(/Install the Codex CLI/).waitFor();
  assert.ok(await start.isDisabled(), 'Missing Codex blocks real agents');
  device.codexStatus = 'available';
  requirement.repository = { provider: 'github', displayName: 'team/example' };
  await selectRun();
  await page.getByText(/This requirement links to GitHub/).waitFor();
  assert.ok(await start.isDisabled(), 'A real local worker cannot run against a linked GitHub requirement');
  delete requirement.repository;
  await selectRun();
  assert.equal(await page.getByRole('textbox', { name: /GitHub username/ }).count(), 0);
  proofId = 'another-device';
  await start.click();
  await page.getByRole('alert').filter({ hasText: /worker changed/i }).waitFor();
  assert.equal(launches.length, 0);
  proofId = device.id;
  await start.click();
  await page.getByRole('button', { name: 'Retry to confirm startup' }).waitFor();
  assert.equal(launches.length, 1);
  assert.ok(!('githubNamespace' in launches[0]));
  assert.equal(launches[0].deviceProof.deviceId, device.id);
  console.log('PASS offline, Git-only, changed worker and local run');
  await page.goto(origin + '/requirements/new');
  await page.getByRole('textbox', { name: 'Requirement name' }).fill(requirement.name);
  await page.getByRole('textbox', { name: 'Requirement details' }).fill(requirement.data.description);
  await page.getByRole('button', { name: /^Workflow:/ }).click();
  await page.getByRole('option', { name: /Local verification/ }).click();
  await page.getByRole('button', { name: 'Ship ↗' }).click();
  await page.getByRole('button', { name: 'Retry Ship' }).waitFor();
  assert.equal(launches.length, 2);
  assert.ok(!('githubNamespace' in launches[1]));
  console.log('PASS new requirement dialog, local run');
  device.mode = 'codex';
  await selectRun();
  await page.getByText(/private GitHub repository/).waitFor();
  await page.getByRole('textbox', { name: /GitHub username/ }).fill(' example ');
  await start.click();
  await page.getByRole('button', { name: 'Retry to confirm startup' }).waitFor();
  assert.equal(launches[2].githubNamespace, 'example');
  console.log('PASS GitHub mode requires namespace');
  device.mode = 'local';
  device.connectivity = 'offline';
  await page.getByRole('button', { name: 'Retry to confirm startup' }).click();
  await page.getByRole('button', { name: 'Retry to confirm startup' }).waitFor();
  assert.deepEqual(launches[3], launches[2], 'An interrupted launch reuses its original proof and target');
  assert.ok(keys[2]);
  assert.equal(keys[3], keys[2]);
  device.connectivity = 'online';
  await page.goto(origin + '/runs/' + run.id);
  await page.getByRole('heading', { name: 'Git preparation record' }).waitFor();
  assert.doesNotMatch(await page.locator('.run-git').innerText(), /public/i, 'Local Git is local only');
  assert.match(await page.locator('.git-preparation').innerText(), /local Git/i);
  await page.getByRole('button', { name: 'Open requirement' }).click();
  await page.getByRole('button', { name: 'Ship another run' }).waitFor();
  assert.equal(launches.length, 4, 'Recovery must not auto-submit a second run');
  run.gitPreparation.steps = [{ effect: 'create_repository', operationKey: 'a', targetId: 'a', state: 'unknown' }];
  run.mode = run.gitPreparation.mode = device.mode = 'codex';
  run.gitPlan.provider = 'github';
  run.gitPlan.visibility = 'private';
  await page.goto(origin + '/runs/' + run.id);
  await page.getByRole('heading', { name: 'Git preparation record' }).waitFor();
  assert.match(await page.locator('.run-git').innerText(), /private/i);
  assert.equal(await page.getByRole('button', { name: 'Open requirement' }).count(), 0);
  console.log('PASS scoped Git recovery, pending outcomes and private plans');
  run.mode = device.mode = 'local';
  run.state = 'completed';
  delete run.gitPreparation;
  run.allowedActions = ['archive_deliverable'];
  run.stages[0].nodes[0].state = 'complete';
  run.stages[0].nodes[0].artifacts = [{ id: 'a', kind: 'code', commit: 'a'.repeat(40) }];
  await page.goto(origin + '/runs/' + run.id);
  let confirm;
  page.once('dialog', async dialog => { confirm = dialog.message(); await dialog.dismiss(); });
  await page.getByRole('button', { name: 'Review local archive' }).click();
  assert.match(confirm, /local Git repository/i);
  assert.doesNotMatch(confirm, /GitHub|demo/i);
  console.log('PASS local archive confirmation stays local');
} finally {
  await browser?.close();
  await app.close();
}
