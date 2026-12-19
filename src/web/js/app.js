import { $, $$, h, hex, toast, download, clamp } from './util.js';
import { Editor, highlightLine } from './editor.js';
import { renderDecode } from './decode.js';
import { drawMemory } from './memmap.js';
import { renderRearrange, renderObject, renderLoader, renderFiles } from './views.js';

// ------------------------------------------------------------------ state
const store = {
  get(k, d) { try { const v = localStorage.getItem('anvil.' + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { localStorage.setItem('anvil.' + k, JSON.stringify(v)); } catch { /* private mode */ } },
};
const S = {
  name: store.get('name', 'program.asm'), res: null, cur: 0, view: 'work', tab: 'sym', playing: false, speed: 600, timer: null,
  student: store.get('student', 'student'), rearrange: store.get('rearrange', true), sep: store.get('sep', 'none'), back: store.get('back', false),
  selRec: null, loader: { at: null }, file: 0, symsAt: [], litsAt: [], fixHex: new Map(), dirty: new Set(), busy: false,
};

// ------------------------------------------------------------------ build the workbench
const els = {};
const edHost = h('div.ed');
els.problems = h('div.problems');
els.edFoot = h('div.ed-foot');
els.stepper = h('div.stepper');
els.list = h('div.card-b.flush.list');
els.decode = h('div.card-b');
els.events = h('div.card-b');
els.tabsBody = h('div.card-b', { style: { maxHeight: '320px' } });
els.itabs = h('div.itabs');
els.mm = h('div.mm-scroll');
els.decodeChip = h('span.chip');
els.passChips = h('div', { style: { display: 'flex', flex: '1', gap: '6px', alignItems: 'center' } });
els.backBox = h('input', { type: 'checkbox', onchange: e => { S.back = e.target.checked; store.set('back', S.back); renderMemory(); } });

$('#v-work').append(h('div.work',
  h('div.card.c-ed', h('div.card-h', h('h3', 'Source'), h('span.sp'), els.nameChip = h('span.chip', S.name)), edHost, els.problems, els.edFoot),
  h('div.card.c-pass', h('div.card-h', h('h3', 'One pass over the rearranged source'), els.passChips), els.stepper, els.list),
  h('div.insp',
    h('div.card', h('div.card-h', h('h3', 'Decode'), h('span.sp'), els.decodeChip), els.decode),
    h('div.card', h('div.card-h', h('h3', 'What happened'), h('span.sp')), els.events),
    h('div.card', h('div.card-h', els.itabs), els.tabsBody)),
  h('div.card.c-mm', h('div.card-h', h('h3', 'Reference map'), h('span.sp'),
    h('div.mm-head-r', legend('var(--blue)', 'code'), legend('var(--violet)', 'data'), legend('var(--teal)', 'pool'), legend('var(--faint)', 'reserved'), legend('var(--amber)', 'forward ref'), legend('var(--green)', 'corrected'),
      h('label.lg', { style: { cursor: 'pointer' } }, els.backBox, ' backward refs'))), els.mm)));
els.backBox.checked = S.back;
function legend(c, t) { return h('span.lg', h('span.sw', { style: { background: c } }), t); }

const editor = new Editor(edHost, { onChange: () => { store.set('source', editor.value); schedule(); }, onLineClick: n => jumpToSource(n) });

// ------------------------------------------------------------------ talking to the engine
let timer = null, seq = 0;
function schedule() { clearTimeout(timer); timer = setTimeout(assemble, 220); }

async function assemble() {
  const mine = ++seq;
  try {
    const q = new URLSearchParams({ name: S.name, student: S.student, sep: S.sep, rearrange: S.rearrange ? '1' : '0' });
    const r = await fetch('/api/assemble?' + q, { method: 'POST', body: editor.value });
    const res = await r.json();
    if (mine !== seq) return;
    if (!res.ok) throw new Error(res.error);
    $('.banner')?.remove();
    accept(res);
  } catch (e) {
    $('.banner')?.remove();
    document.body.append(h('div.banner', 'The workbench server is not reachable: ' + e.message));
  }
}

function accept(res) {
  S.res = res;
  S.cur = clamp(S.cur, 0, Math.max(0, res.steps.length - 1));
  // forward fill the tables and index the corrections
  let sy = [], li = [];
  S.symsAt = res.steps.map(s => (s.syms ? (sy = s.syms) : sy));
  S.litsAt = res.steps.map(s => (s.lits ? (li = s.lits) : li));
  S.fixHex = new Map();
  res.steps.forEach((s, i) => s.items.forEach(it => { if (it.kind === 'fix' && !S.fixHex.has(it.addr + ':' + it.target)) S.fixHex.set(it.addr + ':' + it.target, { hex: it.hex, step: i }); }));
  S.dirty = new Set(['rearr', 'object', 'loader', 'files']);
  S.selRec = null;

  const errs = new Map();
  res.problems.forEach(p => { if (!errs.has(p.orig)) errs.set(p.orig, []); errs.get(p.orig).push(p.text); });
  editor.setErrors(errs);
  renderProblems();
  renderStatus();
  renderPass();
  showDirty();
}

// ------------------------------------------------------------------ rendering: status and problems
function renderStatus() {
  const { res } = S, n = res.program.errors;
  const pill = $('#pill');
  pill.className = 'pill ' + (n ? 'bad' : 'ok');
  pill.lastChild.textContent = n ? `${n} error${n > 1 ? 's' : ''}` : 'assembled \u00B7 no errors';
  els.nameChip.textContent = S.name;
  const b = $('#tabs button[data-view=work]');
  b.querySelector('.n')?.remove();
  if (n) b.append(h('span.n', String(n)));
  els.edFoot.replaceChildren(h('span', `${editor.value.split('\n').length} lines`), h('span.sp', { style: { flex: 1 } }),
    h('span', 'Tab jumps to the next column'), h('span.chip.accent', res.rearrange.enabled ? `R1: ${res.rearrange.moved} moved` : 'R1 off'));
}

function renderProblems() {
  const { res } = S;
  els.problems.classList.toggle('hidden', !res.problems.length);
  els.problems.replaceChildren(...res.problems.map(p => h('div.p', { onclick: () => { editor.goto(p.orig); jumpToSource(p.orig, true); } },
    h('span.ln', 'L' + p.orig), h('span', h('span.cat', p.category), p.text))));
}

// ------------------------------------------------------------------ rendering: the pass
function stepOf(i) { return S.res.steps[i]; }

function renderPass() {
  renderStepper();
  renderList();
  renderInspector();
  renderMemory();
  const st = stepOf(S.cur);
  if (st) { editor.setNow(st.orig); editor.reveal(st.orig); }
  renderFoot();
}

function go(i) { S.cur = clamp(i, 0, S.res.steps.length - 1); renderPass(); }
function jumpToSource(n, soft) {
  const i = S.res.steps.findIndex(s => s.orig === n);
  if (i >= 0) go(i); else if (!soft) toast('That line is not part of the pass (comment after END, or blank)');
}

function renderStepper() {
  const { res } = S, n = res.steps.length;
  const btn = (title, icon, fn, cls = '') => h('button.sbtn' + cls, { title, onclick: fn, 'aria-label': title }, h('span', { html: icon }));
  const svg = d => `<svg viewBox="0 0 16 16"><path d="${d}"/></svg>`;
  const ticks = h('div.ticks', res.steps.map((s, i) => h('div.tk.k-' + s.kind + (i < S.cur ? '.past' : '') + (i === S.cur ? '.now' : ''))));
  const track = h('div.track', { title: 'click or drag to scrub' }, ticks);
  res.steps.forEach((s, i) => { if (s.items.some(it => it.kind === 'fix')) track.append(h('span.fixmark', { style: { left: ((i + .5) / n * 100) + '%' } })); });
  const scrub = e => { const r = track.getBoundingClientRect(); go(Math.round(clamp((e.clientX - r.left) / r.width, 0, 1) * (n - 1))); };
  track.addEventListener('pointerdown', e => { track.setPointerCapture(e.pointerId); scrub(e); track.onpointermove = scrub; });
  track.addEventListener('pointerup', () => { track.onpointermove = null; });
  const st = stepOf(S.cur);
  const speed = h('select.speed', { title: 'speed', onchange: e => { S.speed = +e.target.value; if (S.playing) { play(false); play(true); } } },
    [['1000', '0.5\u00D7'], ['600', '1\u00D7'], ['300', '2\u00D7'], ['120', '5\u00D7']].map(([v, t]) => h('option', { value: v, selected: +v === S.speed }, t)));
  els.stepper.replaceChildren(
    btn('First (Home)', svg('M3 2h2v12H3zM14 2v12L6 8z'), () => go(0)),
    btn('Previous (\u2190)', svg('M12 2v12L4 8z'), () => go(S.cur - 1)),
    btn(S.playing ? 'Pause (Space)' : 'Play (Space)', S.playing ? svg('M4 2h3v12H4zM9 2h3v12H9z') : svg('M4 2l10 6-10 6z'), () => play(!S.playing), '.play'),
    btn('Next (\u2192)', svg('M4 2v12l8-6z'), () => go(S.cur + 1)),
    btn('Last (End)', svg('M11 2h2v12h-2zM2 2v12l8-6z'), () => go(n - 1)),
    track, speed,
    h('div.stepinfo', 'line ', h('b', st ? String(st.no) : '-'), ` \u00B7 ${S.cur + 1}/${n}`));
}

function play(on) {
  S.playing = on; clearInterval(S.timer);
  if (on) {
    if (S.cur >= S.res.steps.length - 1) S.cur = 0;
    S.timer = setInterval(() => { if (S.cur >= S.res.steps.length - 1) { play(false); renderStepper(); return; } go(S.cur + 1); }, S.speed);
  }
  renderStepper();
}

function renderList() {
  const prevTop = els.list.scrollTop;
  const rows = S.res.steps.map((s, i) => {
    const state = i < S.cur ? 'past' : i === S.cur ? 'now' : 'future';
    const objs = [], fixes = [];
    s.items.forEach(it => {
      if (it.kind === 'fix') { if (i <= S.cur) fixes.push(it); return; }
      let kind = it.kind, text = it.hex, title = '';
      if (it.kind === 'dummy') {
        const f = S.fixHex.get(it.addr + ':' + it.target);
        if (f && f.step <= S.cur) { kind = 'fixed'; text = f.hex; title = `patched at line ${stepOf(f.step).no}`; } else title = `${it.target} is not defined yet`;
      }
      objs.push(h('span.oc' + (kind === 'code' ? '' : '.' + kind), { title }, text));
    });
    const src = h('span.r-src', { html: highlightLine(s.text) });
    const row = h('div.row.k-' + s.kind + '.' + state + (fixes.length ? '.hasfix' : ''), { onclick: () => go(i) },
      h('span.r-no', String(s.no)), h('span.r-loc', s.loc == null || state === 'future' ? '' : hex(s.loc)), h('span.r-obj', state === 'future' ? [] : objs), src);
    fixes.forEach(f => row.append(h('div.fixrow', h('span', '\u21B3 patch ' + hex(f.addr) + ' \u2190'), h('span.oc', f.hex), h('span.sub', f.target))));
    return row;
  });
  els.list.replaceChildren(...rows);
  els.list.scrollTop = prevTop;
  const now = els.list.children[S.cur];
  if (now) {
    const top = now.offsetTop, bottom = top + now.offsetHeight;
    if (top < els.list.scrollTop + 10 || bottom > els.list.scrollTop + els.list.clientHeight - 10) els.list.scrollTop = Math.max(0, top - els.list.clientHeight / 2);
  }
  els.passChips.replaceChildren(h('span', { style: { flex: 1 } }), h('span.chip', `${S.res.steps.length} lines`), h('span.chip.blue', `${S.res.program.records} T records`));
}

function refChips(refs) { return h('div.refs', refs.length ? refs.map(r => h('span.ref', { title: `line ${r.line}, ${r.kind}` }, hex(r.addr, 4) + '\u00B7L' + r.line)) : h('span.sub', '\u2014')); }

function renderInspector() {
  const st = stepOf(S.cur);
  els.decode.replaceChildren(renderDecode(st));
  els.decodeChip.className = 'chip ' + ({ code: 'blue', data: 'violet', reserve: '', error: 'red', end: 'accent', start: 'accent', ltorg: 'teal' }[st.kind] || '');
  els.decodeChip.textContent = st.kind;
  els.events.replaceChildren(h('div.evs', st.events.length ? st.events.map(e => h('div.ev.' + e.t, h('span.dot'), h('span.t', e.text))) : [h('span.sub', 'Nothing changes on this line.')]));

  const syms = S.symsAt[S.cur] || [], lits = S.litsAt[S.cur] || [];
  const done = st.done;
  const tabs = [['sym', 'Symbols', syms.length], ['lit', 'Literals', lits.length], ['rec', 'Records', done + (st.open ? 1 : 0)]];
  els.itabs.replaceChildren(...tabs.map(([k, t, n]) => h('button' + (S.tab === k ? '.on' : ''), { onclick: () => { S.tab = k; renderInspector(); } }, t, h('span.n', String(n)))));
  const prevSyms = S.cur > 0 ? S.symsAt[S.cur - 1] : [], prevLits = S.cur > 0 ? S.litsAt[S.cur - 1] : [];
  const changed = (a, b, key) => { const m = new Map(b.map(x => [x[key], JSON.stringify(x)])); return x => m.get(x[key]) !== JSON.stringify(x); };

  if (S.tab === 'sym') {
    const ch = changed(null, prevSyms, 'name');
    els.tabsBody.replaceChildren(syms.length ? h('table.tbl', h('thead', h('tr', ['Symbol', 'Address', 'State', 'Pending references'].map(t => h('th', t)))),
      h('tbody', syms.map(x => h('tr' + (ch(x) ? '.flash' : ''), h('td', x.name), h('td', x.def ? hex(x.addr) : '------'),
        h('td', h('span.chip.' + (x.def ? 'green' : 'amber'), x.def ? 'defined' : 'undefined')), h('td', refChips(x.refs)))))) : h('div.empty', 'No symbols yet.'));
  } else if (S.tab === 'lit') {
    const ch = changed(null, prevLits, 'text');
    els.tabsBody.replaceChildren(lits.length ? h('table.tbl', h('thead', h('tr', ['Literal', 'Len', 'Address', 'State', 'Pending references'].map(t => h('th', t)))),
      h('tbody', lits.map(x => h('tr' + (ch(x) ? '.flash' : ''), h('td', x.text), h('td', String(x.len)), h('td', x.placed ? hex(x.addr) : '------'),
        h('td', h('span.chip.' + (x.placed ? 'teal' : 'amber'), x.placed ? 'placed' : 'waiting')), h('td', refChips(x.refs)))))) : h('div.empty', 'No literals yet.'));
  } else {
    const prevDone = S.cur > 0 ? stepOf(S.cur - 1).done : 0;
    const out = [h('div.rec', h('div.rh', h('span.badge.h', 'H'), h('span', st.h)))];
    S.res.records.slice(0, done).forEach((r, i) => out.push(h('div.rec' + (i >= prevDone ? '.new' : ''),
      h('div.rh', h('span.badge.t', 'T'), r.fix ? h('span.badge.fix', 'correction') : null, h('span.sub', `${r.bytes} B \u00B7 mask ${r.mask.toString(16).toUpperCase().padStart(3, '0')}`)), h('div.rb', r.text))));
    if (st.open) out.push(h('div.rec.open', h('div.rh', h('span.badge.open', 'open'), h('span.sub', 'still being filled')), h('div.rb', st.open)));
    if (st.e) out.push(h('div.rec', h('div.rh', h('span.badge.e', 'E')), h('div.rb', st.e)));
    els.tabsBody.replaceChildren(...out);
    els.tabsBody.scrollTop = els.tabsBody.scrollHeight;
  }
}

function renderMemory() {
  const svg = drawMemory(S.res, S.cur, S.back);
  els.mm.replaceChildren(svg);
  if (svg._empty) els.mm.replaceChildren(h('div.empty', 'Memory fills up as the pass runs.'));
  else els.mm.scrollTo({ left: Math.max(0, svg._curX - els.mm.clientWidth / 2), behavior: 'smooth' });
}

function renderFoot() {
  const st = stepOf(S.cur), p = S.res.program;
  $('#foot').replaceChildren(
    h('span', 'LOCCTR ', h('b', st.loc == null ? '------' : hex(st.loc)), ' \u2192 ', h('b', hex(st.next))),
    h('span', 'length ', h('b', hex(p.length))), h('span', 'entry ', h('b', hex(p.entry))), h('span', 'program ', h('b', p.name || '-')),
    h('span', { style: { flex: 1 } }),
    h('span', h('kbd', '\u2190'), ' ', h('kbd', '\u2192'), ' step   ', h('kbd', 'Space'), ' play   ', h('kbd', '?'), ' help'));
}

// ------------------------------------------------------------------ other views
const loaderState = S.loader, fileState = { get file() { return S.file; }, set file(v) { S.file = v; }, get student() { return S.student; }, set student(v) { S.student = v; store.set('student', v); } };
const actions = { refresh: () => assemble(), zip: downloadZip };

function showDirty() {
  const v = S.view;
  if (!S.dirty.has(v) || !S.res) return;
  S.dirty.delete(v);
  const root = $('#v-' + v);
  if (v === 'rearr') renderRearrange(root, S.res, editor.value);
  if (v === 'object') renderObject(root, S.res, S.selRec, i => { S.selRec = i; S.dirty.add('object'); showDirty(); });
  if (v === 'loader') renderLoader(root, S.res, loaderState);
  if (v === 'files') renderFiles(root, S.res, fileState, actions);
}

async function downloadZip() {
  const q = new URLSearchParams({ name: S.name, student: S.student, sep: S.sep, rearrange: S.rearrange ? '1' : '0' });
  const r = await fetch('/api/zip?' + q, { method: 'POST', body: editor.value });
  const blob = await r.blob();
  const a = h('a', { href: URL.createObjectURL(blob), download: S.name.replace(/\.[^.]*$/, '') + '_outputs.zip' });
  document.body.append(a); a.click(); a.remove();
}

function switchView(v) {
  S.view = v;
  $$('#tabs button').forEach(b => b.classList.toggle('on', b.dataset.view === v));
  $$('.view').forEach(s => s.classList.toggle('on', s.id === 'v-' + v));
  if (v !== 'work') play(false);
  showDirty();
}
$('#tabs').addEventListener('click', e => { const b = e.target.closest('button'); if (b) switchView(b.dataset.view); });

// ------------------------------------------------------------------ loading programs
function load(name, text) {
  S.name = name; store.set('name', name); store.set('source', text);
  editor.value = text; S.cur = 0; play(false);
  els.nameChip.textContent = name;
  assemble();
  switchView('work');
}

$('#btnOpen').addEventListener('click', () => $('#file').click());
$('#file').addEventListener('change', async e => { const f = e.target.files[0]; if (f) load(f.name, await f.text()); e.target.value = ''; });
let dragDepth = 0;
addEventListener('dragenter', e => { e.preventDefault(); if (++dragDepth === 1) document.body.append(h('div.dropzone', 'Drop an assembly file')); });
addEventListener('dragleave', () => { if (--dragDepth <= 0) { dragDepth = 0; $('.dropzone')?.remove(); } });
addEventListener('dragover', e => e.preventDefault());
addEventListener('drop', async e => { e.preventDefault(); dragDepth = 0; $('.dropzone')?.remove(); const f = e.dataTransfer.files[0]; if (f) load(f.name, await f.text()); });

// popovers
function popover(anchor, content) {
  $('.pop')?.remove();
  const r = anchor.getBoundingClientRect();
  const p = h('div.pop', { style: { top: r.bottom + 8 + 'px', right: Math.max(10, innerWidth - r.right) + 'px' } }, content);
  document.body.append(p);
  const close = e => { if (!p.contains(e.target) && e.target !== anchor) { p.remove(); removeEventListener('pointerdown', close, true); } };
  setTimeout(() => addEventListener('pointerdown', close, true));
  return p;
}

$('#btnExamples').addEventListener('click', async e => {
  const anchor = e.currentTarget;
  const list = await (await fetch('/api/examples')).json();
  const p = popover(anchor, list.map(x => h('button.it', { onclick: async () => { p.remove(); load(x.file, await (await fetch('/api/example?file=' + x.file)).text()); } }, h('b', x.title), h('span', x.about))));
});

$('#btnSettings').addEventListener('click', e => {
  const sw = (label, key, fn) => h('label.switch', h('span', label), h('input', { type: 'checkbox', checked: S[key], onchange: ev => { S[key] = ev.target.checked; store.set(key, S[key]); fn(); } }));
  const sep = h('select.inp', { onchange: ev => { S.sep = ev.target.value; store.set('sep', S.sep); assemble(); } },
    [['space', 'spaces:  T 001000 0A 000 ...'], ['caret', 'carets:  T^001000^0A^000^...'], ['none', 'packed:  T0010000A000...']].map(([v, t]) => h('option', { value: v, selected: S.sep === v }, t)));
  const p = popover(e.currentTarget, h('div.set',
    sw('Rearrange the source first (R1)', 'rearrange', () => assemble()),
    sw('Show backward references in the map', 'back', () => { els.backBox.checked = S.back; renderMemory(); }),
    h('div.field', 'Field separator in records', sep),
    h('button.btn.sm', { onclick: async () => { await fetch('/api/quit'); p.remove(); document.body.append(h('div.banner', 'Workbench stopped. You can close this tab.')); } }, 'Quit the workbench')));
});

function theme(t) { document.documentElement.dataset.theme = t; store.set('theme', t); try { localStorage.setItem('anvil.theme', t); } catch { /* ignore */ } }
$('#btnTheme').addEventListener('click', () => theme(document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark'));
function help() {
  const close = () => scrim.remove();
  const keys = [['\u2190  \u2192', 'previous / next line of the pass'], ['Home  End', 'first / last line'], ['Space', 'play or pause'], ['Alt + \u2190 \u2192', 'step while typing in the editor'],
    ['1 \u2013 5', 'switch view'], ['Tab', 'in the editor: jump to the next field column'], ['T', 'toggle light and dark'], ['?', 'this help']];
  const scrim = h('div.scrim', { onclick: e => e.target === scrim && close() }, h('div.dialog', h('h2', 'Anvil'),
    h('div.sub', 'A one-pass SIC/XE assembler. Edit on the left, scrub the pass in the middle, read the machine state on the right.'),
    h('div.keys', keys.flatMap(([k, t]) => [h('span', k.split('  ').map(x => [h('kbd', x), ' '])), h('span', t)])),
    h('button.btn.primary', { onclick: close }, 'Got it')));
  document.body.append(scrim);
}
$('#btnHelp').addEventListener('click', help);

// ------------------------------------------------------------------ keyboard
addEventListener('keydown', e => {
  if (e.key === 'Escape') { $('.pop')?.remove(); $('.scrim')?.remove(); return; }
  if (!S.res) return;
  const typing = /^(TEXTAREA|INPUT|SELECT)$/.test(document.activeElement?.tagName);
  if (typing && !e.altKey) return;
  if (e.ctrlKey || e.metaKey) return;
  const n = S.res.steps.length;
  const k = e.key;
  if (k === 'ArrowRight' && S.view === 'work') { e.preventDefault(); go(S.cur + 1); }
  else if (k === 'ArrowLeft' && S.view === 'work') { e.preventDefault(); go(S.cur - 1); }
  else if (typing) return;
  else if (k === 'Home' && S.view === 'work') go(0);
  else if (k === 'End' && S.view === 'work') go(n - 1);
  else if (k === ' ' && S.view === 'work') { e.preventDefault(); play(!S.playing); }
  else if (/^[1-5]$/.test(k)) switchView(['work', 'rearr', 'object', 'loader', 'files'][+k - 1]);
  else if (k === '?') help();
  else if (k === 't' || k === 'T') theme(document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark');
});

// ------------------------------------------------------------------ start
(async function boot() {
  let name = S.name, text = store.get('source', null);
  try {
    const pre = await (await fetch('/api/preload')).json();
    if (pre.text) { name = pre.name; text = pre.text; }
    else if (text == null) { text = await (await fetch('/api/example?file=stock_count.asm')).text(); name = 'stock_count.asm'; }
  } catch { /* the banner appears when assembling fails */ }
  S.name = name;
  editor.value = text || '';
  await assemble();
})();
