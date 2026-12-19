import { hex, clamp } from './util.js';

const NS = 'http://www.w3.org/2000/svg';
const s = (tag, attrs = {}, ...kids) => {
  const el = document.createElementNS(NS, tag);
  for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, v);
  kids.forEach(k => el.append(k));
  return el;
};
const KIND = {
  code: ['var(--blue-bg)', 'var(--blue)'], data: ['var(--violet-bg)', 'var(--violet)'], pool: ['var(--teal-bg)', 'var(--teal)'],
  reserve: ['url(#hatch)', 'var(--faint)'], dummy: ['var(--amber-bg)', 'var(--amber)'], fixed: ['var(--green-bg)', 'var(--green)'],
};

/** Index of the step that corrects the reference written at each address. */
export function fixIndex(steps) {
  const m = new Map();
  steps.forEach((st, i) => st.items.forEach(it => { if (it.kind === 'fix' && !m.has(it.addr + ':' + it.target)) m.set(it.addr + ':' + it.target, i); }));
  return m;
}

/** Draw the memory strip: blocks in address order, arcs for references. */
export function drawMemory(res, cur, showBack) {
  const steps = res.steps, fixes = fixIndex(steps);
  const names = new Map();
  res.symbols.forEach(x => x.def && names.set(x.name, x.addr));
  res.literals.forEach(x => x.placed && names.set(x.text, x.addr));

  const blocks = [];
  for (let i = 0; i <= cur && i < steps.length; i++) {
    const st = steps[i];
    if (st.kind === 'reserve' && st.size > 0) blocks.push({ addr: st.loc, size: st.size, kind: 'reserve', step: i, text: st.text.trim() });
    for (const it of st.items) {
      if (it.kind === 'fix') continue;
      const kind = it.kind === 'dummy' && fixes.has(it.addr + ':' + it.target) && fixes.get(it.addr + ':' + it.target) <= cur ? 'fixed' : it.kind;
      blocks.push({ addr: it.addr, size: it.hex.length / 2, kind, step: i, text: st.text.trim(), item: it });
    }
  }
  const X0 = 14, GAP = 4, TOP = 96, BH = 30;
  let x = X0;
  blocks.forEach(b => { b.w = clamp(34 + Math.sqrt(b.size) * 8, 46, b.kind === 'reserve' ? 130 : 84); b.x = x; x += b.w + GAP; });
  const frontier = x + 34, width = Math.max(frontier + 40, 600);
  const svg = s('svg', { class: 'mm-svg', width, height: 168, viewBox: `0 0 ${width} 168` });
  svg.append(s('defs', {}, s('pattern', { id: 'hatch', width: 7, height: 7, patternUnits: 'userSpaceOnUse', patternTransform: 'rotate(45)' }, s('rect', { width: 7, height: 7, fill: 'transparent' }), s('line', { x1: 0, y1: 0, x2: 0, y2: 7, stroke: 'var(--faint)', 'stroke-width': 2, opacity: .55 }))));
  const at = a => blocks.find(b => a >= b.addr && a < b.addr + Math.max(b.size, 1));
  const labels = new Map();
  for (const [name, a] of names) { const b = at(a); if (b && b.addr === a && !labels.has(b)) labels.set(b, name); }

  // arcs first, so blocks sit on top
  const arcLayer = s('g'); svg.append(arcLayer);
  const baseY = 84, seen = new Map();
  const arc = (x1, x2, cls, k) => {
    const dx = Math.abs(x2 - x1), hgt = clamp(16 + dx * .28, 20, 70) + (k % 3) * 5;
    return s('path', { d: `M${x1},${baseY} C${x1},${baseY - hgt} ${x2},${baseY - hgt} ${x2},${baseY}`, class: 'arc ' + cls });
  };
  blocks.forEach(b => {
    const it = b.item;
    if (!it || !it.target || !(it.fmt >= 3 || it.fmt === 0)) return;
    const k = seen.get(it.target) ?? 0;
    if (it.kind === 'dummy' || b.kind === 'fixed') {
      const fixedAt = fixes.get(it.addr + ':' + it.target);
      const done = fixedAt !== undefined && fixedAt <= cur;
      const tgt = done ? at(names.get(it.target)) : null;
      seen.set(it.target, k + 1);
      if (done && tgt) { const p = arc(b.x + b.w / 2, tgt.x + tgt.w / 2, 'fixed' + (fixedAt === cur ? ' draw' : ''), k); p.append(s('title', {}, `${it.target}: corrected at step ${fixedAt + 1}`)); arcLayer.append(p); }
      else if (!done) { const p = arc(b.x + b.w / 2, frontier, 'pend', k); p.append(s('title', {}, `${it.target}: still unknown`)); arcLayer.append(p); }
    } else if (showBack && it.kind === 'code' && names.has(it.target)) {
      const tgt = at(names.get(it.target));
      if (tgt && tgt !== b) { seen.set(it.target, k + 1); arcLayer.append(arc(b.x + b.w / 2, tgt.x + tgt.w / 2, 'back', k)); }
    }
  });
  if (blocks.some(b => b.kind === 'dummy')) {
    svg.append(s('circle', { cx: frontier, cy: baseY, r: 9, fill: 'var(--amber-bg)', stroke: 'var(--amber)', 'stroke-dasharray': '3 3' }), s('text', { x: frontier, y: baseY + 4, 'text-anchor': 'middle', fill: 'var(--amber)', 'font-size': 12, 'font-weight': 700 }, '?'));
  }

  let lastLabel = -99;
  blocks.forEach(b => {
    const [fill, stroke] = KIND[b.kind] || KIND.code;
    const g = s('g', { class: 'blk' });
    g.append(s('title', {}, `${hex(b.addr)}  ${b.size} byte${b.size === 1 ? '' : 's'}  ${b.kind}\n${b.text}`));
    g.append(s('rect', { x: b.x, y: TOP, width: b.w, height: BH, rx: 5, fill, stroke, opacity: b.step === cur ? 1 : .88, 'stroke-width': b.step === cur ? 2 : 1 }));
    if (b.step === cur) g.append(s('rect', { x: b.x - 3, y: TOP - 3, width: b.w + 6, height: BH + 6, rx: 8, fill: 'none', stroke: 'var(--accent)', 'stroke-width': 1.5 }));
    if (b.kind === 'dummy') g.append(s('text', { x: b.x + b.w / 2, y: TOP + 19, 'text-anchor': 'middle', fill: 'var(--amber)', 'font-weight': 700 }, '0'));
    if (b.kind === 'fixed') g.append(s('text', { x: b.x + b.w / 2, y: TOP + 19, 'text-anchor': 'middle', fill: 'var(--green)', 'font-weight': 700 }, '\u2713'));
    const name = labels.get(b);
    if (name) g.append(s('text', { x: b.x, y: TOP - 8, fill: 'var(--text)', 'font-weight': 700 }, name.length > Math.floor(b.w / 6.4) ? name.slice(0, Math.max(2, Math.floor(b.w / 6.4) - 1)) + '\u2026' : name));
    if (b.x - lastLabel >= 52) { g.append(s('text', { x: b.x, y: TOP + BH + 16 }, hex(b.addr, 4))); lastLabel = b.x; }
    svg.append(g);
  });
  svg._curX = (blocks.filter(b => b.step === cur)[0] || blocks[blocks.length - 1] || { x: 0 }).x;
  svg._empty = !blocks.length;
  return svg;
}
