'use strict';

// A host-owned browser gate for the offline task-list contract. Only page bytes
// cross the trust boundary. Never require, spawn or evaluate a checkout script.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { pathToFileURL } = require('node:url');
const { createHash } = require('node:crypto');

const digest = bytes => createHash('sha256').update(bytes).digest('hex');

async function runBrowser(chromium, content, output, report, setStage) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'agentship-browser-'));
  let context;
  report.blockedRequests = 0;
  report.pageErrors = 0;
  const isolationFailure = () => report.blockedRequests ? 'offline-isolation'
    : report.pageErrors ? 'page-error' : null;
  try {
    const file = path.join(root, 'index.html');
    fs.writeFileSync(file, content, { flag: 'wx' });
    const url = pathToFileURL(file).href;
    const extension = path.join(root, 'zoom');
    fs.mkdirSync(extension);
    fs.writeFileSync(path.join(extension, 'manifest.json'), JSON.stringify({
      manifest_version: 3, name: 'AgentShip offline zoom', version: '1.0',
      background: { service_worker: 'worker.js' }
    }));
    fs.writeFileSync(path.join(extension, 'worker.js'), 'chrome.runtime.onInstalled.addListener(() => {});');
    context = await chromium.launchPersistentContext('', {
      channel: 'msedge', chromiumSandbox: true, headless: true, offline: true,
      viewport: null, acceptDownloads: false, timeout: 15000, locale: 'en-US',
      args: ['--window-size=1280,800', '--disable-background-networking',
        '--disable-extensions-except=' + extension, '--load-extension=' + extension,
        '--host-resolver-rules=MAP * ~NOTFOUND', '--force-webrtc-ip-handling-policy=disable_non_proxied_udp']
    });
    context.setDefaultTimeout(3500);
    const worker = context.serviceWorkers()[0] || await context.waitForEvent('serviceworker');
    const page = context.pages()[0];
    report.browser = context.browser().version();
    context.on('weberror', () => report.pageErrors++);
    context.on('page', popup => { report.blockedRequests++; void popup.close().catch(() => {}); });
    await context.route('**/*', route => {
      const request = route.request();
      if (request.url() === url && request.isNavigationRequest() && request.frame() === page.mainFrame()) {
        return route.continue();
      }
      report.blockedRequests++;
      return route.abort();
    });
    await context.routeWebSocket('**/*', socket => {
      report.blockedRequests++;
      return socket.close();
    });
    const check = async (name, action) => {
      setStage(name);
      await action();
      assert.equal(page.url(), url);
      assert.equal(isolationFailure(), null);
      report.cases.push(name);
    };
    await check('empty-list', async () => {
      await page.goto(url);
      assert.equal(await page.locator('#task-input').isVisible(), true);
      await expectList(page, []);
    });
    await exerciseTasks(page, check);
    await exerciseLayout({ page, check, worker, output, report });
    await exerciseStorage(page, check, report);
  } finally {
    try {
      await context?.close();
      fs.rmSync(root, { recursive: true, force: true, maxRetries: 2 });
      report.cleanup = 'complete';
    } catch (error) {
      setStage('cleanup');
      throw error;
    }
    if (isolationFailure()) {
      setStage(isolationFailure());
      throw new Error('Offline page boundary violation');
    }
  }
}

async function expectList(page, expected) {
  const rows = page.locator('#tasks > li');
  assert.equal(await rows.count(), expected.length);
  for (const [i, task] of expected.entries()) {
    const row = rows.nth(i);
    const label = row.locator('.task-text');
    assert.equal(await label.isVisible(), true);
    assert.equal(await label.textContent(), task.text);
    assert.equal(await label.locator('*').count(), 0);
    assert.equal(await row.locator('input[type=checkbox]').isChecked(), task.done);
  }
  const done = expected.filter(item => item.done).length;
  for (const [selector, count] of [['#remaining', expected.length - done], ['#completed-count', done]]) {
    const counter = page.locator(selector);
    assert.equal(await counter.isVisible(), true);
    assert.deepEqual((await counter.innerText()).match(/\d+/g), [String(count)]);
  }
}


async function expectMessage(page, selector, present) {
  const message = page.locator(selector);
  const visible = await message.isVisible() && (await message.innerText()).trim().length > 0;
  assert.equal(visible, present);
}

async function submit(page, value, button = false) {
  const input = page.locator('#task-input');
  await input.fill(value);
  if (button) await page.locator('form button[type=submit]').click();
  else await input.press('Enter');
  assert(await input.evaluate(element => element === document.activeElement));
  if (value.trim()) assert.equal(await input.inputValue(), '');
}

const task = (text, done = false) => ({ text, done });
const boxes = page => page.locator('#tasks > li input[type=checkbox]');
const deletes = page => page.locator('#tasks > li button');

async function exerciseTasks(page, check) {
  const literal = task('<b>Buy  milk</b>');
  const other = task('Water plants');
  const duplicate = task(literal.text, true);
  const reload = async expected => {
    await page.reload();
    await expectList(page, expected);
    await expectMessage(page, '#storage-status', false);
  };
  await check('blank-input', async () => {
    for (const button of [false, true]) {
      await submit(page, '   ', button);
      await expectList(page, []);
      await expectMessage(page, '#input-error', true);
    }
  });
  await check('literal-add', async () => {
    await submit(page, '  ' + literal.text + '  ', true);
    await expectMessage(page, '#input-error', false);
    await expectList(page, [literal]);
  });
  await check('duplicate-toggle', async () => {
    await submit(page, literal.text);
    await submit(page, other.text);
    await expectList(page, [literal, literal, other]);
    await boxes(page).nth(1).click();
    await expectList(page, [literal, duplicate, other]);
  });
  await check('reload-complete', () => reload([literal, duplicate, other]));
  await check('reopen', async () => {
    await boxes(page).nth(1).click();
    await expectList(page, [literal, literal, other]);
  });
  await check('reload-reopen', () => reload([literal, literal, other]));
  await check('delete', async () => {
    await boxes(page).first().click();
    await expectList(page, [duplicate, literal, other]);
    await deletes(page).first().click();
    await expectList(page, [literal, other]);
  });
  await check('reload-delete', () => reload([literal, other]));
  await check('keyboard', () => exerciseKeyboard(page, literal, other));
}

async function expectFocus(control) {
  const visible = await control.evaluate(el => {
    const style = getComputedStyle(el);
    const box = el.getBoundingClientRect();
    return el === document.activeElement && el.matches(':focus-visible')
      && !['none', 'hidden'].includes(style.outlineStyle) && parseFloat(style.outlineWidth) > 0
      && style.outlineColor !== 'rgba(0, 0, 0, 0)' && box.left >= 0 && box.right <= innerWidth;
  });
  assert(visible);
}

async function exerciseKeyboard(page, first, second) {
  const input = page.locator('#task-input');
  const add = page.locator('form button[type=submit]');
  const third = task('Study');
  const press = key => page.keyboard.press(key);
  if (!await input.evaluate(el => el === document.activeElement)) await press('Tab');
  await expectFocus(input);
  await page.keyboard.type(third.text);
  await press('Tab');
  await expectFocus(add);
  await press('Enter');
  await expectFocus(input);
  await expectList(page, [first, second, third]);
  const order = [input, add];
  for (let i = 0; i < 3; i++) order.push(boxes(page).nth(i), deletes(page).nth(i));
  for (const control of order.slice(1)) {
    await press('Tab');
    await expectFocus(control);
  }
  for (const control of order.slice(0, -1).reverse()) {
    await press('Shift+Tab');
    await expectFocus(control);
  }
  await press('Tab');
  await press('Tab');
  for (const done of [true, false]) {
    await press('Space');
    await expectFocus(boxes(page).first());
    await expectList(page, [task(first.text, done), second, third]);
  }
  for (let i = 0; i < 3; i++) await press('Tab');
  await expectFocus(deletes(page).nth(1));
  await press('Enter');
  await expectList(page, [first, third]);
  await expectFocus(deletes(page).nth(1));
  await press('Space');
  await expectList(page, [first]);
  await expectFocus(deletes(page).first());
  await press('Enter');
  await expectList(page, []);
  await expectFocus(input);
}

// A full-page screenshot at native zoom can crop the right or bottom edge.
// Capture contiguous browser viewports and retain proof of coverage and scale.
async function captureViews(session, page, label, output, report) {
  let bottom = 0;
  for (let i = 0; i < 20; i++) {
    const frame = await page.evaluate(async top => {
      window.scrollTo({ top, behavior: 'instant' });
      await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
      return {
        y: scrollY, width: innerWidth, height: innerHeight, scale: devicePixelRatio,
        documentHeight: document.documentElement.scrollHeight,
        documentWidth: document.documentElement.scrollWidth
      };
    }, bottom);
    assert(frame.documentWidth <= frame.width && frame.y <= bottom);
    const { data } = await session.send('Page.captureScreenshot', { format: 'png', fromSurface: true });
    const bytes = Buffer.from(data, 'base64');
    // innerHeight is an integer. At 2x an odd PNG dimension covers half
    // a CSS pixel more, so use device-pixel dimensions to advance the tile.
    const height = bytes.readUInt32BE(20) / frame.scale;
    const width = bytes.readUInt32BE(16) / frame.scale;
    assert(Math.abs(height - frame.height) <= 0.5 && Math.abs(width - frame.width) <= 0.5);
    frame.height = height;
    frame.width = width;
    assert(frame.y + height > bottom);
    const file = label + '-' + i + '.png';
    fs.writeFileSync(path.join(output, file), bytes, { flag: 'wx' });
    report.captures.push({ label, file, sha256: digest(bytes), ...frame });
    bottom = frame.y + frame.height;
    if (bottom >= frame.documentHeight) return;
  }
  throw new Error('Page exceeded screenshot coverage budget');
}

async function setBrowserZoom(worker, factor) {
  return worker.evaluate(async value => {
    const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
    await chrome.tabs.setZoom(tab.id, value);
    return chrome.tabs.getZoom(tab.id);
  }, factor);
}

async function exerciseLayout({ page, check, worker, output, report }) {
  const long = task('x'.repeat(256));
  const session = await page.context().newCDPSession(page);
  const original = await page.evaluate(() => ({ width: innerWidth, scale: devicePixelRatio }));
  await check('narrow-layout', async () => {
    await session.send('Emulation.setDeviceMetricsOverride', {
      width: 320, height: 640, deviceScaleFactor: 1, mobile: false
    });
    await page.waitForFunction(() => innerWidth === 320);
    await submit(page, long.text);
    await expectList(page, [long]);
    await captureViews(session, page, 'narrow', output, report);
    await session.send('Emulation.clearDeviceMetricsOverride');
    await page.waitForFunction(width => innerWidth === width, original.width);
  });
  await check('zoom-200', async () => {
    report.zoom = await setBrowserZoom(worker, 2);
    assert.equal(report.zoom, 2);
    await page.waitForFunction(({ width, scale }) => Math.abs(innerWidth * 2 - width) <= 1
      && Math.abs(devicePixelRatio - scale * 2) < 0.01, original);
    await expectList(page, [long]);
    await captureViews(session, page, 'zoom', output, report);
    assert.equal(await setBrowserZoom(worker, 1), 1);
    await page.waitForFunction(width => innerWidth === width, original.width);
  });
  await session.detach();
}

// Keep the native accessor descriptor. Copying enumerable values loses getters
// and can turn a storage failure test into a test of an unrelated mock.
function denyStorage() {
  const original = Object.getOwnPropertyDescriptor(window, 'localStorage');
  let reads = 0;
  Object.defineProperty(window, 'localStorage', {
    configurable: true, enumerable: false,
    get() { reads++; throw new DOMException('Storage unavailable', 'SecurityError'); }
  });
  Object.defineProperty(window, '__restoreProbeStorage', {
    value() {
      Object.defineProperty(window, 'localStorage', original);
      return reads;
    }
  });
}

async function exerciseStorage(page, check, report) {
  const retained = task('Read', true);
  const other = task('Leave');
  const recovered = task('Pack');
  const warning = '#storage-status';
  await check('storage-denied', async () => {
    const session = await page.context().newCDPSession(page);
    await session.send('Page.enable');
    const registration = await session.send('Page.addScriptToEvaluateOnNewDocument', {
      source: '(' + denyStorage.toString() + ')()'
    });
    await page.reload();
    await session.send('Page.removeScriptToEvaluateOnNewDocument', registration);
    await session.detach();
    await expectList(page, []);
    await expectMessage(page, warning, true);
    await submit(page, retained.text);
    await submit(page, other.text);
    await boxes(page).first().click();
    await expectList(page, [retained, other]);
    await deletes(page).last().click();
    await expectList(page, [retained]);
    await expectMessage(page, warning, true);
    report.deniedReads = await page.evaluate(() => window.__restoreProbeStorage());
    assert(report.deniedReads > 0);
  });
  await check('storage-recovered', async () => {
    await submit(page, recovered.text);
    await expectMessage(page, warning, false);
    await expectList(page, [retained, recovered]);
    await page.reload();
    await expectList(page, [retained, recovered]);
    await expectMessage(page, warning, false);
  });
}
async function main(source, output) {
  assert(path.isAbsolute(output));
  fs.mkdirSync(output, { recursive: true });
  assert(!fs.lstatSync(output).isSymbolicLink());
  assert.equal(fs.readdirSync(output).length, 0, 'Use an empty output directory');
  const report = {
    status: 'fail', sha256: null, cases: [], captures: [], node: process.version,
    probeSha256: digest(fs.readFileSync(__filename))
  };
  let stage = 'read-snapshot';
  try {
    assert(path.isAbsolute(source));
    const stat = fs.lstatSync(source);
    assert(stat.isFile() && stat.size > 0 && stat.size <= 2 * 1024 * 1024);
    const content = fs.readFileSync(source);
    report.sha256 = digest(content);
    stage = 'load-playwright';
    const modulePath = process.env.PLAYWRIGHT_CORE_PATH;
    assert(modulePath && path.isAbsolute(modulePath));
    const { chromium } = require(modulePath);
    report.playwright = require(path.join(modulePath, 'package.json')).version;
    stage = 'launch-edge';
    await runBrowser(chromium, content, output, report, name => { stage = name; });
    report.status = 'pass';
  } catch {
    // Browser failures may contain page text, local paths and child launch data.
    report.failed = stage;
    process.exitCode = 1;
  }
  fs.writeFileSync(path.join(output, 'report.json'), JSON.stringify(report, null, 2), { flag: 'wx' });
  console.log(JSON.stringify({ status: report.status, failed: report.failed, passed: report.cases.length }));
}

main(process.argv[2], process.argv[3]).catch(() => {
  console.error('Browser probe requires absolute paths and a fresh writable evidence directory.');
  process.exitCode = 1;
});
