import { h, hex, markedDigits } from './util.js';

const bin = (hexs) => hexs.split('').map(c => parseInt(c, 16).toString(2).padStart(4, '0')).join('');
const part = (bits, from, n) => bits.slice(from, from + n);
const toHex = (b) => b.length % 4 === 0 ? parseInt(b || '0', 2).toString(16).toUpperCase().padStart(b.length / 4, '0') : '';
const REG = ['A', 'X', 'L', 'B', 'S', 'T', 'F', '?', 'PC', 'SW'];
const FORMAT_NAME = { 1: 'format 1 · 1 byte', 2: 'format 2 · 2 bytes', 3: 'format 3 · 3 bytes', 4: 'format 4 · 4 bytes', 5: 'format 5 · 3 bytes', 6: 'format 6 · 3 bytes' };

/** Split an instruction into labelled bit fields. */
export function fields(fmt, hexs) {
  const b = bin(hexs);
  const f = (l, from, n, cls) => ({ l, n, cls, bits: part(b, from, n), h: toHex(part(b, from, n)) });
  switch (fmt) {
    case 1: return [f('opcode', 0, 8, 'op')];
    case 2: return [f('opcode', 0, 8, 'op'), f('r1', 8, 4, 'rg'), f('r2', 12, 4, 'rg')];
    case 5: return [f('opcode', 0, 8, 'op'), f('reg', 8, 4, 'rg'), f('0000', 12, 4, 'zz'), f('constant', 16, 8, 'kc')];
    case 6: return [f('opcode', 0, 6, 'op'), f('n', 6, 1, 'fl'), f('i', 7, 1, 'fl'), f('address', 8, 16, 'ad')];
    case 3: case 4: {
      const out = [f('opcode', 0, 6, 'op')];
      ['n', 'i', 'x', 'b', 'p', 'e'].forEach((l, k) => out.push(f(l, 6 + k, 1, 'fl')));
      out.push(f(fmt === 4 ? 'address' : 'disp', 12, fmt === 4 ? 20 : 12, 'ad'));
      return out;
    }
    default: return null;
  }
}

function modeFacts(fmt, hexs) {
  const b = bin(hexs), out = [];
  if (fmt === 3 || fmt === 4) {
    const n = b[6] === '1', i = b[7] === '1';
    out.push(n && i ? ['simple', 'blue'] : i ? ['immediate #', 'accent'] : ['indirect @', 'accent']);
    if (b[8] === '1') out.push(['indexed ,X', 'violet']);
    if (b[10] === '1') out.push(['PC-relative', 'teal']);
    if (fmt === 4) out.push(['e = 1 extended', 'blue']);
    if (b[9] === '0' && b[10] === '0' && fmt === 3) out.push(['absolute constant', 'green']);
  }
  if (fmt === 6) out.push(['direct, 16-bit address', 'violet']);
  if (fmt === 2) out.push([`${REG[parseInt(hexs[2], 16)] ?? '?'}, ${REG[parseInt(hexs[3], 16)] ?? '?'}`, 'teal']);
  if (fmt === 5) out.push([`register ${REG[parseInt(hexs[2], 16)] ?? '?'} += ${parseInt(hexs.slice(4), 16)}`, 'green']);
  return out;
}

function hexLine(digits, mask) {
  const mk = markedDigits(digits.length, mask);
  return h('div.hexline', [...digits].map((c, i) => h(mk.has(i) ? 'span.mk' : 'span', c)));
}

function ascii(hexs) {
  let s = '';
  for (let i = 0; i < hexs.length; i += 2) { const v = parseInt(hexs.slice(i, i + 2), 16); s += v >= 32 && v < 127 ? String.fromCharCode(v) : '·'; }
  return s;
}

function itemView(it, step) {
  const kids = [];
  const kindChip = { code: ['object code', 'blue'], dummy: ['dummy zeros', 'amber'], data: ['data', 'violet'], pool: ['literal pool', 'teal'], fix: ['correction record', 'green'] }[it.kind];
  const instr = it.fmt >= 1 && (it.kind === 'code' || it.kind === 'dummy' || it.kind === 'fix');
  const head = h('div.dec-head',
    h('b', it.kind === 'pool' ? it.target : it.kind === 'fix' ? `rewrite ${hex(it.addr)}` : (step.word + ' ' + step.operand).trim()),
    h('span.chip.' + kindChip[1], kindChip[0]),
    instr ? h('span.sub', FORMAT_NAME[it.fmt]) : h('span.sub', `${it.hex.length / 2} byte${it.hex.length > 2 ? 's' : ''} at ${hex(it.addr)}`));
  kids.push(head);

  if (instr && it.fmt === 0) { /* unreachable */ }
  const fl = instr ? fields(it.fmt, it.hex) : null;
  if (fl) {
    kids.push(h('div.bits', fl.map(x => h('div.bit.' + x.cls + (x.cls === 'fl' && x.bits === '0' ? '.zero' : ''), { data: { l: x.l }, style: { '--w': Math.max(x.n, x.n < 3 ? 2.2 : x.n) } },
      h('div.b', x.bits), x.h ? h('div.h', x.h) : null))));
  }
  kids.push(hexLine(it.hex, it.mask));

  const chips = [];
  if (instr) modeFacts(it.fmt, it.hex).forEach(([t, c]) => chips.push(h('span.chip.' + c, t)));
  if (it.mask) chips.push(h('span.chip.accent', `mask ${it.mask.toString(16).toUpperCase().padStart(3, '0')} · ${[...it.mask.toString(2)].filter(c => c === '1').length} half-bytes marked`));
  else if (it.kind !== 'pool') chips.push(h('span.chip', 'mask 000'));
  if (!instr && it.hex.length >= 2) chips.push(h('span.chip', `"${ascii(it.hex)}"`));
  if (!instr && it.hex.length === 6 && step.word === 'WORD') { let v = parseInt(it.hex, 16); if (v > 0x7FFFFF) v -= 0x1000000; chips.push(h('span.chip.violet', `= ${v}`)); }
  kids.push(h('div.facts', chips));

  if (it.kind === 'dummy') kids.push(h('div.note.amber', `${it.target} is not defined yet. The address field is written as zeros and the reference joins the list of ${it.target}.`));
  if (it.kind === 'fix') kids.push(h('div.note.green', 'The loader overwrites the earlier bytes at this address with this whole instruction.'));
  if (it.mask && it.kind !== 'fix') kids.push(h('div.note', 'The address is final, so the record is cut right after this item and its mask is not zero.'));
  return h('div.dec', kids);
}

export function renderDecode(step) {
  if (!step) return h('div.empty', 'Nothing to show yet.');
  const items = step.items;
  if (!items.length) {
    const msg = { remark: 'A comment line changes nothing.', start: 'START sets LOCCTR and names the program.', reserve: 'Storage is reserved. No object code, and the open T record is closed.',
      ltorg: 'No object code of its own. Waiting literals are placed here.', end: 'END places the last pool and closes the program.', error: 'This statement has an error, so no code is generated. LOCCTR still advances by its size.' }[step.kind]
      || 'This line produces no object code.';
    return h('div.dec', h('div.dec-head', h('b', (step.word + ' ' + step.operand).trim() || step.text.trim()), h('span.chip' + (step.kind === 'error' ? '.red' : ''), step.kind)), h('div.note', msg));
  }
  const nodes = []; const max = 6;
  items.slice(0, max).forEach(it => nodes.push(itemView(it, step)));
  if (items.length > max) nodes.push(h('div.sub', `+ ${items.length - max} more item${items.length - max > 1 ? 's' : ''} on this line`));
  return h('div.dec', nodes);
}
