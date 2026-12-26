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
    await verifyDetails(page, url, worker, report, check);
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

async function setBrowserZoom(worker, factor) {
  return worker.evaluate(async value => {
    const [tab] = await chrome.tabs.query({ active: true, lastFocusedWindow: true });
    await chrome.tabs.setZoom(tab.id, value);
    return chrome.tabs.getZoom(tab.id);
  }, factor);
}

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

async function verifyDetails(page, url, worker, report, check) {
  const input = page.locator('#task-input');
  const add = page.locator('form button[type=submit]');
  const warning = '#storage-status';
  const measured = report.measured = {};
  const press = key => page.keyboard.press(key);
  const A = task('A'), B = task('B'), C = task('C');
  // This browser context is fresh and disposable. Learn the one owned key
  // from its first successful save, then only inspect and reset that entry.
  let ownedKey = null;
  const storage = async () => {
    const count = await page.evaluate(() => localStorage.length);
    if (!count) return null;
    assert.equal(count, 1);
    const actual = await page.evaluate(() => localStorage.key(0));
    if (ownedKey === null) {
      assert.equal(await writes(), 1);
      assert(actual);
      ownedKey = actual;
    }
    assert.equal(actual, ownedKey);
    return page.evaluate(key => JSON.parse(localStorage.getItem(key)), ownedKey);
  };
  const removeOwned = async () => {
    assert(ownedKey);
    await page.evaluate(key => localStorage.removeItem(key), ownedKey);
  };
  const writes = () => page.evaluate(() => window.probeWrites);
  const stored = async expected => {
    await expectList(page, expected);
    assert.deepEqual(await storage(), expected.map(({text,done}) => ({text,completed:done})));
  };
  const reset = async () => {
    await removeOwned();
    await page.goto('about:blank');
    await page.goto(url);
    await expectList(page, []);
    assert.equal(await writes(), 0);
  };
  const reload = async expected => {
    await page.reload();
    await stored(expected);
    assert.equal(await writes(), 0);
  };
  await page.addInitScript(() => {
    window.probeWrites = 0;
    const save = Storage.prototype.setItem;
    Storage.prototype.setItem = function(...args) {
      window.probeWrites++;
      return save.apply(this, args);
    };
  });
  await check('native-submit', async () => {
    await page.goto(url);
    await expectList(page, []);
    await expectMessage(page, warning, false);
    assert.equal(await storage(), null);
    assert.equal(await writes(), 0);
    assert.equal(await input.isEnabled() && await add.isEnabled(), true);
    measured.ariaInvalid = true;
    for (const button of [false, true]) {
      for (const blank of ['', '   ']) {
        await submit(page, blank, button);
        await expectList(page, []);
        await expectMessage(page, '#input-error', true);
        measured.ariaInvalid &&= await input.getAttribute('aria-invalid') === 'true';
        const error = page.locator('#input-error');
        measured.alertRole = await error.getAttribute('role') === 'alert';
        measured.errorColor = await error.evaluate(el => getComputedStyle(el).color);
        assert.notEqual(measured.errorColor, 'rgba(0, 0, 0, 0)');
        await input.fill('A');
        await expectMessage(page, '#input-error', false);
        assert.notEqual(await input.getAttribute('aria-invalid'), 'true');
        assert.equal(await writes(), 0);
        await submit(page, 'A', button);
        await stored([A]);
        assert.equal(await writes(), 1);
        await reset();
      }
    }
    const literal = task('<b>Buy  milk</b>');
    await submit(page, '  ' + literal.text + '  ');
    await stored([literal]);
    assert.equal(await page.locator('.task-text').innerText(), literal.text);
    measured.submission = 'Enter and click Add: empty and whitespace rejected, visible feedback, correction clears it, no writes, A saves once, input clears/refocuses. Trimmed literal markup and double spaces preserved.';
    await reset();
    const same = task('same');
    await submit(page, same.text);
    await submit(page, same.text);
    await boxes(page).first().click();
    await reload([task('same', true), same]);
    await boxes(page).first().click();
    await reload([same, same]);
    measured.duplicates = 'same twice, first completed (1,1), reopened (2,0), both reloads zero writes';
    await reset();
  });
  await check('keyboard-focus', async () => {
    if (!await input.evaluate(el => el === document.activeElement)) await press('Tab');
    await expectFocus(input);
    for (const value of ['A','B','C']) {
      await page.keyboard.type(value);
      if (value === 'B') {
        await press('Tab');
        await expectFocus(add);
        await press('Enter');
      } else await press('Enter');
      await expectFocus(input);
    }
    await stored([A,B,C]);
    const order = [input, add];
    for (let i=0; i<3; i++) order.push(boxes(page).nth(i), deletes(page).nth(i));
    for (const ctl of order.slice(1)) { await press('Tab'); await expectFocus(ctl); }
    for (const ctl of order.slice(0,-1).reverse()) { await press('Shift+Tab'); await expectFocus(ctl); }
    for (let i=0; i<4; i++) await press('Tab');
    await press('Space');
    await expectFocus(boxes(page).nth(1));
    await stored([A, task('B',true), C]);
    measured.strike = await page.locator('.task-text').nth(1).evaluate(el =>
      getComputedStyle(el).textDecorationLine.includes('line-through'));
    await press('Tab');
    await press('Enter');
    await stored([A,C]);
    await expectFocus(deletes(page).nth(1));
    assert.equal(await writes(), 5);
    await reload([A,C]);
    await input.focus();
    for (let i=0;i<5;i++) await press('Tab');
    await expectFocus(deletes(page).last());
    await press('Space');
    await expectFocus(deletes(page).first());
    await stored([A]);
    await press('Enter');
    await expectFocus(input);
    await stored([]);
    assert.equal(await writes(), 2);
    measured.focusOutline = await input.evaluate(el => {
      const style = getComputedStyle(el);
      return [style.outlineWidth, style.outlineStyle, style.outlineColor, style.outlineOffset];
    });

    measured.keyboard = 'Tab/Shift+Tab input/Add then checkbox/delete per row, Space retains B focus, delete B -> C Delete, A/C reload (2,0), delete C -> A Delete, delete sole A -> input. One write each.';
    await reset();
  });
  const session = await page.context().newCDPSession(page);
  const original = await page.evaluate(() => innerWidth);
  const long = task('A'.repeat(256));
  const geometry = async () => {
    await stored([long]);
    const data = await page.evaluate(() => {
      const label = document.querySelector('.task-text');
      const range = document.createRange();
      range.selectNodeContents(label);
      const lines = Array.from(range.getClientRects());
      const controls = [...document.querySelectorAll('input,button')];
      const style = getComputedStyle(label);
      const fits = rect => rect.left >= 0 && rect.right <= innerWidth && rect.width > 0;
      return {width:innerWidth,height:innerHeight,scrollWidth:document.documentElement.scrollWidth,
        lines:lines.length, fit:lines.every(fits) && label.scrollWidth<=label.clientWidth &&
          label.scrollHeight<=label.clientHeight && controls.every(el => !el.disabled && fits(el.getBoundingClientRect())),
        wrap:style.overflowWrap, spaces:style.whiteSpace};
    });
    assert(data.fit && data.lines>1 && data.width>=data.scrollWidth);
    await input.focus();
    for (const el of [add,boxes(page).first(),deletes(page).first()]) {
      await press('Tab');
      await expectFocus(el);
    }
    return data;
  };
  await check('reflow-320', async () => {
    await session.send('Emulation.setDeviceMetricsOverride', {width:320,height:640,deviceScaleFactor:1,mobile:false});
    await page.waitForFunction(() => innerWidth===320);
    await submit(page,long.text);
    measured.narrow=await geometry();
    await session.send('Emulation.clearDeviceMetricsOverride');
    await page.waitForFunction(width=>innerWidth===width,original);
  });
  await check('reflow-200', async () => {
    report.zoom = await setBrowserZoom(worker,2);
    assert.equal(report.zoom,2);
    await page.waitForFunction(width=>Math.abs(2*innerWidth-width)<=1,original);
    measured.zoom=await geometry();
    await setBrowserZoom(worker,1);
    await page.waitForFunction(width=>innerWidth===width,original);
    await removeOwned();
  });
  await check('storage-denied', async () => {
    await session.send('Page.enable');
    const {identifier}=await session.send('Page.addScriptToEvaluateOnNewDocument',{source:'('+denyStorage.toString()+')()'});
    await page.reload();
    await session.send('Page.removeScriptToEvaluateOnNewDocument',{identifier});
    const verify=async expected=>{
      await expectList(page,expected);
      await expectMessage(page,warning,true);
    };
    await verify([]);
    await submit(page,'A');
    await verify([A]);
    await submit(page,'B');
    await verify([A,B]);
    await boxes(page).first().click();
    await verify([task('A',true),B]);
    await boxes(page).first().click();
    await verify([A,B]);
    await deletes(page).last().click();
    await verify([A]);
    measured.warningColor=await page.locator(warning).evaluate(el=>getComputedStyle(el).color);
    assert.notEqual(measured.warningColor, 'rgba(0, 0, 0, 0)');
    measured.denied='throwing getter, add A/B, complete and reopen A, delete B, warning throughout (0,0),(1,0),(2,0),(1,1),(2,0),(1,0)';
  });
  await check('storage-recovered', async () => {
    report.deniedReads=await page.evaluate(()=>window.__restoreProbeStorage());
    assert(report.deniedReads>0);
    await expectMessage(page,warning,true);
    await expectList(page,[A]);
    assert.equal(await storage(),null);
    assert.equal(await writes(),0);
    measured.warningBeforeMutation=true;
    await submit(page,'C');
    await stored([A,C]);
    await expectMessage(page,warning,false);
    assert.equal(await writes(),1);
    await reload([A,C]);
    await expectMessage(page,warning,false);
    measured.singleOwnedKey = true;
    measured.recovered='A:false,C:false (2,0) saved and reloaded';
  });
  await session.detach();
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
