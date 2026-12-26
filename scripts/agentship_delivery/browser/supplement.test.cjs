'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const crypto = require('node:crypto');
const { spawnSync } = require('node:child_process');

// Supply the isolated index.html from the TA 1.1 candidate for the live integration suite.
const fixture = process.env.AGENTSHIP_UI_FIXTURE;
function run(t, html) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'agentship-supplement-'));
  t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
  const input = path.join(dir, 'index.html'), out = path.join(dir, 'results');
  fs.writeFileSync(input, html);
  const child = spawnSync(process.execPath, [path.join(__dirname, 'supplement.cjs'), input, out],
    { timeout: 60000, encoding: 'utf8' });
  assert.ifError(child.error);
  assert.ok(fs.existsSync(path.join(out, 'report.json')), 'supplemental report required');
  const report = JSON.parse(fs.readFileSync(path.join(out, 'report.json')));
  assert.equal(child.status, report.status === 'pass' ? 0 : 1);
  assert.equal(report.sha256, crypto.createHash('sha256').update(html).digest('hex'));
  return report;
}
test('incomplete app fails closed', t => {
  assert.equal(run(t, '<main></main>').status, 'fail');
});
test('TA 1.1 G-02 rendered assertions and exact recovery fixture', { skip: !fixture }, t => {
  const r = run(t, fs.readFileSync(fixture));
  assert.equal(r.status, 'pass', r.failed);
  assert.deepEqual(r.cases, ['native-submit', 'keyboard-focus', 'reflow-320', 'reflow-200', 'storage-denied', 'storage-recovered']);
  assert.equal(r.measured.warningBeforeMutation, true);
  assert.equal(r.measured.narrow.width, 320);
  assert.equal(r.zoom, 2);
  assert.equal(r.measured.recovered, 'A:false,C:false (2,0) saved and reloaded');
});

// Independent synthetic fixture deliberately uses a different key and palette.
const alternate = `<!doctype html><style>
:focus-visible{outline:2px dotted teal;outline-offset:1px}
.task-text{white-space:break-spaces;overflow-wrap:break-word}
#input-error,#storage-status{color:purple}
</style><form><input id="task-input"><button type="submit">Add</button></form>
<div id="input-error" hidden>Invalid</div><p id="storage-status" hidden>Warning</p>
<span id="remaining"></span><span id="completed-count"></span><ul id="tasks"></ul>
<script>
const el=id=>document.getElementById(id), text=el('task-input'), warning=el('storage-status'),
      error=el('input-error'), list=el('tasks'), key='checklist-v47';
let items=[];
try { items=JSON.parse(localStorage.getItem(key)||'[]'); } catch { warning.hidden=false; }
function save(){
  try { localStorage.setItem(key,JSON.stringify(items)); warning.hidden=true; }
  catch { warning.hidden=false; }
}
function draw(){
  list.replaceChildren();
  el('remaining').textContent=items.filter(t=>!t.completed).length;
  el('completed-count').textContent=items.filter(t=>t.completed).length;
  items.forEach((item,i)=>{
    const row=document.createElement('li');
    row.innerHTML='<input type=checkbox><span class="task-text"></span><button>Delete</button>';
    row.children[1].textContent=item.text;
    row.firstChild.checked=item.completed;
    row.firstChild.onchange=()=>{
      item.completed=!item.completed; draw(); save(); list.children[i].firstChild.focus();
    };
    row.lastChild.onclick=()=>{
      items.splice(i,1); draw(); save();
      const target=list.children[i]||list.children[i-1];
      (target?target.lastChild:text).focus();
    };
    list.append(row);
  });
}
text.oninput=()=>{if(text.value.trim())error.hidden=true;};
text.form.onsubmit=e=>{
  e.preventDefault();
  const value=text.value.trim();
  error.hidden=!!value;
  if(value){items.push({text:value,completed:false}); draw(); save(); text.value='';}
  text.focus();
};
draw();
</script>`;

test('observes independent key and rendered styles without assuming design tokens', t => {
  const {status, measured, failed} = run(t, alternate);
  assert.equal(status, 'pass', failed);
  assert.equal(measured.singleOwnedKey, true);
  assert.equal(measured.alertRole, false);
  assert.equal(measured.ariaInvalid, false);
  assert.equal(measured.strike, false);
  assert.equal(measured.focusOutline[1], 'dotted');
  assert.equal(measured.errorColor, 'rgb(128, 0, 128)');
});

test('a second application write to an unrelated key fails the gate', t => {
  const html = alternate.replace('try { localStorage.setItem', "try { localStorage.setItem('other','x'); localStorage.setItem");
  assert.equal(run(t, html).failed, 'native-submit');
});

test('transparent focus outlines fail the gate', t => {
  assert.equal(run(t, alternate.replace('dotted teal', 'dotted transparent')).failed, 'keyboard-focus');
});
