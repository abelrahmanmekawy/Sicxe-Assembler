import { h, hex, copy, download, markedDigits, relocate, toast } from './util.js';

// ------------------------------------------------------------------ rearrange
export function renderRearrange(root, res, source) {
  const rr = res.rearrange;
  const verdictByOrig = new Map(rr.verdicts.map(v => [v.orig, v]));
  const kept = new Set(rr.ordered.map(l => l.orig));
  const src = source.split('\n'); if (src.length && src[src.length - 1] === '') src.pop();
  const ROW = 26;

  const left = src.map((t, i) => {
    const n = i + 1, v = verdictByOrig.get(n);
    const cls = v ? (v.moved ? 'mv' : 'st') : (!kept.has(n) && t.trim() ? 'rm' : (t.trim().startsWith('.') ? 'cm' : ''));
    return h('div.ln' + (cls ? '.' + cls : ''), h('span.no', String(n)), h('span.tx', t), v ? h('span.chip.' + (v.moved ? 'accent' : 'amber'), v.moved ? '\u2192 ' + v.now : 'stays') : null);
  });
  const right = rr.ordered.map(l => {
    const v = verdictByOrig.get(l.orig);
    return h('div.ln' + (v && v.moved ? '.mv' : l.remark ? '.cm' : ''), h('span.no', String(l.no)), h('span.tx', l.text), v && v.moved ? h('span.chip.accent', 'was ' + l.orig) : null);
  });

  const rows = Math.max(left.length, right.length), H = rows * ROW;
  const svgNS = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(svgNS, 'svg'); svg.setAttribute('viewBox', `0 0 70 ${H}`); svg.setAttribute('preserveAspectRatio', 'none'); svg.style.height = H + 'px';
  const idxOf = new Map(rr.ordered.map((l, i) => [l.orig, i]));
  rr.verdicts.filter(v => v.moved).forEach(v => {
    const y1 = (v.orig - 1) * ROW + ROW / 2, y2 = idxOf.get(v.orig) * ROW + ROW / 2;
    const p = document.createElementNS(svgNS, 'path'); p.setAttribute('d', `M0,${y1} C35,${y1} 35,${y2} 70,${y2}`); svg.append(p);
  });
  const mid = h('div.rr-mid', { style: { height: H + 'px' } }); mid.append(svg);

  const verdicts = rr.verdicts.length ? rr.verdicts.map(v => h('div.verdict.' + (v.moved ? 'mv' : 'st'),
    h('span.nm', v.label), h('span.sub', v.moved ? `source line ${v.orig} \u2192 line ${v.now}` : `stays at line ${v.now}`),
    v.moved ? null : h('div.why', v.reason))) : [h('div.empty', 'No labeled variable definitions in this program.')];

  root.replaceChildren(h('div.rr',
    h('div.card', h('div.card-h', h('h3', 'Source \u2192 rearranged'), h('span.sp'), h('span.chip.accent', `${rr.moved} of ${rr.total} moved`), !rr.enabled ? h('span.chip.amber', 'R1 is switched off') : null),
      h('div.card-b', h('div.rr-cols', h('div.rr-col', left), mid, h('div.rr-col', right)))),
    h('div', { style: { display: 'flex', flexDirection: 'column', gap: '12px' } },
      h('div.card', h('div.card-h', h('h3', 'Decisions')), h('div.card-b', h('div.verdicts', verdicts))),
      h('div.card', h('div.card-h', h('h3', 'The rules')), h('div.card-b', h('ul.rules',
        h('li', 'START stays first and END stays last. Instructions and LTORG keep their order.'),
        h('li', 'A labeled RESW, RESB, BYTE or decimal WORD is a variable and moves under START.'),
        h('li', 'A WORD whose operand is a label never moves, and unlabeled data stays put.'),
        h('li', 'A variable moves only if no format 3 instruction that was in range gets pushed past \u22122048..2047.'),
        h('li', 'Every trial re-checks every instruction, so an earlier move cannot be broken by a later one.')))))));
}

// ------------------------------------------------------------------ object program
export function nibbles(digits, mask, items) {
  const mk = markedDigits(digits.length, mask);
  const out = []; let pos = 0, bound = new Set();
  if (items) { let p = 0; items.slice(0, -1).forEach(it => { p += it.length; bound.add(p); }); }
  [...digits].forEach((c, i) => { if (bound.has(i)) out.push(h('span.gap')); out.push(h(mk.has(i) ? 'span.mk' : 'span', c)); pos++; });
  return h('div.nib', out);
}

export function renderObject(root, res, sel, onSelect) {
  const p = res.program, recs = res.records;
  const bytes = recs.reduce((a, r) => a + (r.fix ? 0 : r.bytes), 0);
  const fixes = recs.filter(r => r.fix).length, masked = recs.filter(r => r.mask).length;
  const rows = [h('div.orec', h('div.meta', h('span.badge.h', 'H')), h('div.mono', `${p.name.padEnd(6)} \u00B7 start ${hex(p.start)} \u00B7 length ${hex(p.length)}`))];
  recs.forEach((r, i) => {
    const ladder = h('div.ladder', [...Array(12)].map((_, k) => h('i' + ((r.mask >> (11 - k)) & 1 ? '.on' : ''), String((r.mask >> (11 - k)) & 1))));
    rows.push(h('div.orec' + (sel === i ? '.sel' : ''), { onclick: () => onSelect(i) },
      h('div.meta', h('span.badge.t', 'T'), h('span', hex(r.start)), h('span', r.bytes + ' bytes'), r.fix ? h('span.badge.fix', 'correction') : null, h('span', 'mask ' + r.mask.toString(16).toUpperCase().padStart(3, '0'))),
      h('div', nibbles(r.digits, r.mask, r.items), r.mask ? h('div', h('span.sub', 'mask'), ladder) : null)));
  });
  rows.push(h('div.orec', h('div.meta', h('span.badge.e', 'E')), h('div.mono', 'entry point ' + hex(p.entry))));
  root.replaceChildren(
    h('div.obj-stats',
      stat(recs.length, 'T records'), stat(bytes, 'object bytes'), stat(fixes, 'correction records'), stat(masked, 'records with a mask'), stat(hex(p.length), 'program length')),
    h('div.legend', h('span.lgd', h('span.mkx', 'F'), ' a half-byte the loader must change'), h('span', 'the mask lines up with the last digit of the record'), h('span', 'gaps separate items')),
    h('div.card', h('div.card-h', h('h3', 'Object program'), h('span.sp'),
      h('button.btn.sm', { onclick: () => copy(res.files[0].text) }, 'Copy'), h('button.btn.sm', { onclick: () => download(res.files[0].name, res.files[0].text) }, 'Download')),
      h('div.card-b.flush', rows)));
}
const stat = (v, l) => h('div.stat', h('b', String(v)), h('span', l));

// ------------------------------------------------------------------ loader
export function renderLoader(root, res, state) {
  const p = res.program;
  if (state.at == null) state.at = p.start;
  const input = h('input.inp', { value: hex(state.at), size: 8, 'aria-label': 'load address in hex' });
  const go = () => { const v = parseInt(input.value, 16); if (Number.isNaN(v) || v < 0 || v > 0xFFFFFF) { toast('Enter a hex address'); return; } state.at = v; renderLoader(root, res, state); };
  input.addEventListener('keydown', e => e.key === 'Enter' && go());
  const off = state.at - p.start;
  const mem = new Map(); let relocated = 0, rewrites = 0;
  for (const r of res.records) {
    const d = relocate(r.digits, r.mask, off), mk = markedDigits(r.digits.length, r.mask);
    relocated += mk.size;
    for (let k = 0; k < d.length / 2; k++) {
      const a = r.start + off + k;
      if (mem.has(a)) rewrites++;
      mem.set(a, { v: d.slice(2 * k, 2 * k + 2), rl: mk.has(2 * k) || mk.has(2 * k + 1), fx: r.fix });
    }
  }
  const addrs = [...mem.keys()].sort((a, b) => a - b);
  const rowsOut = []; let prevRow = null;
  for (const row of new Set(addrs.map(a => a >> 4))) {
    if (prevRow !== null && row > prevRow + 1) rowsOut.push(h('div.gapr', `\u00B7 \u00B7 \u00B7  ${(row - prevRow - 1) * 16} bytes not loaded  \u00B7 \u00B7 \u00B7`));
    prevRow = row;
    const cells = [], chars = [];
    for (let k = 0; k < 16; k++) {
      const m = mem.get(row * 16 + k);
      cells.push(h('span' + (m ? (m.rl ? '.rl' : m.fx ? '.fx' : '') : '.z'), m ? m.v : '\u00B7\u00B7'));
      const c = m ? parseInt(m.v, 16) : 0; chars.push(m && c >= 32 && c < 127 ? String.fromCharCode(c) : '\u00B7');
    }
    rowsOut.push(h('div.dr', h('span.ad', hex(row * 16)), h('div.by', cells), h('span.ac', chars.join(''))));
  }
  root.replaceChildren(
    h('div.ld-bar', h('span.sub', 'Load the program at'), input, h('button.btn.primary', { onclick: go }, 'Load'),
      h('button.btn', { onclick: () => { state.at = p.start; renderLoader(root, res, state); } }, 'At START'),
      h('button.btn', { onclick: () => { state.at = p.start + 0x1000; renderLoader(root, res, state); } }, '+1000'),
      h('span.sp', { style: { flex: 1 } }),
      h('span.chip.accent', `offset ${off >= 0 ? '+' : '-'}${hex(Math.abs(off), 1)}`), h('span.chip', `${relocated} half-bytes relocated`), h('span.chip.green', `${rewrites} bytes overwritten by corrections`), h('span.chip', `entry ${hex(p.entry + off)}`)),
    h('div.legend', h('span', h('span.chip.accent', 'AB'), ' relocated by the mask'), h('span', h('span.chip.green', 'AB'), ' written by a correction record'), h('span', 'later records overwrite earlier ones')),
    h('div.card', h('div.card-h', h('h3', 'Memory image')), h('div.card-b.flush.dump', rowsOut.length ? rowsOut : h('div.empty', 'The program has no object code.'))));
}

// ------------------------------------------------------------------ files
export function renderFiles(root, res, state, actions) {
  const sel = res.files[state.file] || res.files[0];
  const titles = { obj: 'Object program', trace: 'Trace (R7)', rearranged: 'Rearranged source (R1)' };
  const student = h('input.inp', { value: state.student, 'aria-label': 'student name' });
  student.addEventListener('change', () => { state.student = student.value.trim() || 'student'; actions.refresh(); });
  root.replaceChildren(h('div.files',
    h('div.flist',
      h('div.card', h('div.card-b', h('div.field', 'Name used in the file names', student))),
      res.files.map((f, i) => h('button.fitem' + (f === sel ? '.on' : ''), { onclick: () => { state.file = i; renderFiles(root, res, state, actions); } },
        h('b', f.name), h('span', `${titles[f.kind]} \u00B7 ${f.text.split('\n').length - 1} lines`))),
      h('button.btn.primary', { onclick: actions.zip }, 'Download all three (.zip)'),
      h('div.note', 'The archive for the course also needs the source code, the README and the report. They are in the project folder.')),
    h('div.card', h('div.card-h', h('h3', { style: { textTransform: 'none', fontFamily: 'var(--mono)', letterSpacing: 0 } }, sel.name), h('span.sp'),
      h('button.btn.sm', { onclick: () => copy(sel.text) }, 'Copy'), h('button.btn.sm', { onclick: () => download(sel.name, sel.text) }, 'Download')),
      h('div.fview', h('pre', sel.text)))));
}
