'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { createHash } = require('node:crypto');

function probe(t, content, env = {}) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'agentship-probe-test-'));
  t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
  const page = path.join(dir, 'index.html');
  const output = path.join(dir, 'output');
  fs.writeFileSync(page, content);
  const result = spawnSync(process.execPath, [path.join(__dirname, 'probe.cjs'), page, output], {
    encoding: 'utf8', timeout: 60000, env: { ...process.env, ...env }
  });
  assert.ifError(result.error);
  const file = path.join(output, 'report.json');
  assert.ok(fs.existsSync(file), 'Every probe must return a structured report');
  const report = JSON.parse(fs.readFileSync(file, 'utf8'));
  assert.equal(report.sha256, createHash('sha256').update(content).digest('hex'));
  assert.equal(JSON.stringify(report).includes(dir.split(path.sep).pop()), false);
  assert.equal(result.status, report.status === 'pass' ? 0 : 1);
  return { report, output };
}

test('a missing browser module prevents acceptance with a sanitized reason', t => {
  const { report } = probe(t, '<h1>Example</h1>', { PLAYWRIGHT_CORE_PATH: path.join(os.tmpdir(), 'missing-probe-module') });
  assert.equal(report.status, 'fail');
  assert.equal(report.failed, 'load-playwright');
  assert.deepEqual(report.cases, []);
});

test('Edge opens a sealed offline snapshot and rejects an incomplete DOM', t => {
  const { report } = probe(t, '<h1>Incomplete</h1>');
  assert.equal(report.failed, 'empty-list');
  assert.ok(report.browser);
  assert.equal(report.cleanup, 'complete');
});

test('forbidden subrequests cannot pass even if the page swallows them', t => {
  const { report } = probe(t, '<script>fetch("https://never.invalid/").catch(() => {});</script>');
  assert.equal(report.status, 'fail');
  assert.equal(report.failed, 'offline-isolation');
  assert.ok(report.blockedRequests > 0);
});

const example = `<!doctype html><meta charset="utf-8">
<style>
* { box-sizing:border-box }
:focus-visible { outline: 3px solid blue }
.task-text { white-space:pre-wrap; overflow-wrap:anywhere }
li { padding:6px }
</style>
<form><input id="task-input"><button type="submit">Add</button></form>
<div id="input-error" hidden>Required</div>
<div id="storage-status" hidden>Unable to save</div>
<div id="remaining"></div><div id="completed-count"></div><ul id="tasks"></ul>
<script>
const input = document.querySelector('input'), warning = document.querySelector('#storage-status');
const error = document.querySelector('#input-error'), list = document.querySelector('#tasks');
let rows = [];
try { rows = JSON.parse(localStorage.getItem('example') || '[]'); }
catch { warning.hidden = false; }
function save() {
  try { localStorage.setItem('example', JSON.stringify(rows)); warning.hidden = true; }
  catch { warning.hidden = false; }
}
function render() {
  document.querySelector('#remaining').textContent = rows.filter(r => !r.done).length + ' remaining';
  document.querySelector('#completed-count').textContent = rows.filter(r => r.done).length + ' completed';
  list.replaceChildren();
  rows.forEach((row, i) => {
    const li = document.createElement('li');
    const box = document.createElement('input'), del = document.createElement('button');
    const span = document.createElement('span');
    span.className = 'task-text';
    span.textContent = row.text;
    box.type = 'checkbox';
    box.checked = row.done;
    box.onchange = () => {
      row.done = box.checked; render(); save();
      list.children[i].querySelector('input').focus();
    };
    del.textContent = 'Delete';
    del.onclick = () => {
      rows.splice(i, 1); render(); save();
      const target = list.children[i] || list.children[i - 1];
      (target ? target.querySelector('button') : input).focus();
    };
    li.append(box, span, del); list.append(li);
  });
}
document.querySelector('form').onsubmit = event => {
  event.preventDefault();
  const text = input.value.trim();
  error.hidden = !!text;
  if (text) { rows.push({ text, done:false }); input.value = ''; render(); save(); }
  input.focus();
};
render();
</script>`;

test('task mutations retain literal labels and independent states across three reloads', t => {
  const { report } = probe(t, example);
  assert.equal(report.status, 'pass', report.failed);
  assert.deepEqual(report.cases.slice(0, 9), [
    'empty-list', 'blank-input', 'literal-add', 'duplicate-toggle', 'reload-complete',
    'reopen', 'reload-reopen', 'delete', 'reload-delete'
  ]);
});

test('a page losing persisted tasks fails at its first required reload', t => {
  const broken = example.replace("localStorage.getItem('example')", 'null');
  assert.equal(probe(t, broken).report.failed, 'reload-complete');
});

test('a completed count stuck at zero fails when a duplicate is completed', t => {
  const broken = example.replace('rows.filter(r => r.done).length', '0');
  assert.equal(probe(t, broken).report.failed, 'duplicate-toggle');
});

test('keyboard deletion must keep focus on the next or previous delete control', t => {
  const broken = example.replace('(target ? target.querySelector(\'button\') : input).focus();', 'input.focus();');
  assert.equal(probe(t, broken).report.failed, 'keyboard');
});

test('unbroken labels must reflow without horizontal overflow at 320 pixels', t => {
  const broken = example.replace('overflow-wrap:anywhere', 'white-space:nowrap');
  assert.equal(probe(t, broken).report.failed, 'narrow-layout');
});

test('native 200% zoom evidence includes full-width viewport screenshots', t => {
  // At DPR 2 Edge exposes the 707-device-pixel viewport as 353 CSS pixels.
  const { report, output } = probe(t, example.replace('<style>', '<style>body{min-height:844px}'));
  assert.equal(report.status, 'pass', report.failed);
  assert.equal(report.zoom, 2);
  assert.ok(report.cases.includes('zoom-200'));
  for (const label of ['narrow', 'zoom']) {
    const frames = report.captures.filter(frame => frame.label === label);
    assert.ok(frames.length > 0);
    assert.equal(frames[0].y, 0);
    let bottom = 0;
    for (const frame of frames) {
      assert.ok(frame.y <= bottom);
      bottom = frame.y + frame.height;
      const png = fs.readFileSync(path.join(output, frame.file));
      assert.equal(createHash('sha256').update(png).digest('hex'), frame.sha256);
      assert.equal(png.readUInt32BE(16), Math.round(frame.width * frame.scale));
      assert.equal(png.readUInt32BE(20), Math.round(frame.height * frame.scale));
    }
    assert.ok(bottom >= frames.at(-1).documentHeight);
  }
});

test('storage getter denial and recovery are exercised in the same document', t => {
  const { report } = probe(t, example);
  assert.equal(report.status, 'pass', report.failed);
  assert.deepEqual(report.cases.slice(-2), ['storage-denied', 'storage-recovered']);
  assert.ok(report.deniedReads > 0);
  assert.equal(report.cleanup, 'complete');
  assert.equal(report.pageErrors + report.blockedRequests, 0);
});

test('a stale storage warning cannot pass recovery', t => {
  const broken = example.replace('warning.hidden = true;', '');
  assert.equal(probe(t, broken).report.failed, 'storage-recovered');
});
