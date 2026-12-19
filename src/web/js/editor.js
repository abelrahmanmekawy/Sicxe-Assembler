import { h, esc } from './util.js';

const F3 = 'ADD ADDF AND COMP COMPF DIV DIVF J JEQ JGT JLT JSUB LDA LDB LDCH LDF LDL LDS LDT LDX LPS MUL MULF OR RD RSUB SSK STA STB STCH STF STI STL STS STSW STT STX SUB SUBF TD TIX WD'.split(' ');
const F2 = 'ADDR CLEAR COMPR DIVR MULR RMO SHIFTL SHIFTR SUBR SVC TIXR'.split(' ');
const F1 = 'FIX FLOAT NORM'.split(' ');
const F5 = ['ADDK', 'SUBK'];
const DIRS = 'START END LTORG RESW RESB WORD BYTE BASE NOBASE EQU ORG USE CSECT'.split(' ');
const ALL = new Set([...F3, ...F2, ...F1, ...F5, ...DIRS]);
const REGS = new Set('A X L B S T F PC SW'.split(' '));
const isOp = w => ALL.has(w.replace(/^[+&]+/, '').toUpperCase());
const NOARG = new Set([...F1, 'RSUB', 'LTORG']);
const span = (c, t) => t ? `<span class="${c}">${esc(t)}</span>` : '';

function tokens(line) {
  const out = []; let i = 0;
  while (i < line.length) {
    if (/\s/.test(line[i])) { let j = i; while (j < line.length && /\s/.test(line[j])) j++; out.push({ ws: true, t: line.slice(i, j), at: i }); i = j; continue; }
    let j = i, q = false;
    while (j < line.length && (q || !/\s/.test(line[j]))) { if (line[j] === "'") q = !q; j++; }
    out.push({ ws: false, t: line.slice(i, j), at: i }); i = j;
  }
  return out;
}

function operandHtml(text, op) {
  const re = /(=[CXcx]'[^']*'?)|([#@])|(,\s*[Xx]\b)|(-?\b\d+\b)|([A-Za-z_][A-Za-z0-9_]*)|(.)/g;
  let m, out = '';
  while ((m = re.exec(text))) {
    if (m[1]) out += span('t-lit', m[1]);
    else if (m[2]) out += span('t-mode', m[2]);
    else if (m[3]) out += span('t-mode', m[3]);
    else if (m[4]) out += span('t-num', m[4]);
    else if (m[5]) out += span(F2.includes(op) || F5.includes(op) ? (REGS.has(m[5].toUpperCase()) ? 't-reg' : 't-sym') : 't-sym', m[5]);
    else out += esc(m[6]);
  }
  if (/^[CXcx]'/.test(text)) return span('t-lit', text);
  return out;
}

export function highlightLine(line) {
  if (line.trim().startsWith('.')) return span('t-cmt', line);
  const tk = tokens(line);
  const words = tk.filter(t => !t.ws);
  if (!words.length) return esc(line);
  let idx = 0, role = new Map();
  if (/^\d+$/.test(words[0].t) && words.length > 1) { role.set(words[0], 't-cmt'); idx = 1; }
  const colOne = !/^\s/.test(line);
  const first = words[idx], second = words[idx + 1];
  const firstOp = first && isOp(first.t), secondOp = second && isOp(second.t);
  const hasLabel = first && (colOne ? (!firstOp || secondOp) : (!firstOp && secondOp));
  if (hasLabel) { role.set(first, 't-lab'); idx++; }
  const opTok = words[idx];
  let opName = '';
  if (opTok) {
    opName = opTok.t.replace(/^[+&]+/, '').toUpperCase();
    role.set(opTok, { op: true });
    const next = words[idx + 1];
    const noarg = NOARG.has(opName);
    const inCommentField = next && opTok.at <= 17 && next.at >= 35;
    let k = idx + 1;
    if (next && !next.t.startsWith('.') && !inCommentField && (!noarg || next.at < 35)) {
      let operand = next; role.set(next, { operand: true }); k++;
      while (words[k] && (operand.t.endsWith(',') || words[k].t.startsWith(','))) { role.set(words[k], { operand: true }); operand = words[k]; k++; }
    }
    for (; k < words.length; k++) role.set(words[k], 't-cmt');
  }
  let out = '';
  for (const t of tk) {
    if (t.ws) { out += t.t; continue; }
    const r = role.get(t);
    if (typeof r === 'string') out += span(r, t.t);
    else if (r && r.op) {
      const m = /^([+&]*)(.*)$/.exec(t.t);
      out += span('t-pre', m[1]) + span(DIRS.includes(m[2].toUpperCase()) ? 't-dir' : ALL.has(m[2].toUpperCase()) ? 't-op' : 't-bad', m[2]);
    } else if (r && r.operand) out += operandHtml(t.t, opName);
    else out += esc(t.t);
  }
  return out;
}

export class Editor {
  constructor(host, { onChange, onLineClick }) {
    this.onChange = onChange; this.onLineClick = onLineClick;
    this.gut = h('div.ed-gutter-in');
    this.hl = h('pre.ed-hl');
    this.band = h('div.ed-band.hidden');
    this.ta = h('textarea.ed-ta', { spellcheck: 'false', wrap: 'off', autocapitalize: 'off', autocomplete: 'off', 'aria-label': 'Assembly source' });
    host.append(h('div.ed-gutter', this.gut), h('div.ed-layer', this.band, this.hl, this.ta));
    this.errors = new Map(); this.now = null;
    this.ta.addEventListener('input', () => { this.render(); this.onChange(); });
    this.ta.addEventListener('scroll', () => this.sync());
    this.ta.addEventListener('keydown', e => this.key(e));
  }

  get value() { return this.ta.value; }
  set value(v) { this.ta.value = v; this.render(); }

  render() {
    const lines = this.ta.value.split('\n');
    this.hl.innerHTML = lines.map(highlightLine).join('\n') + '\n';
    this.gut.replaceChildren(...lines.map((_, i) => {
      const n = i + 1;
      const d = h('div', { title: this.errors.get(n)?.join('\n') || 'jump to this line in the pass', onclick: () => this.onLineClick(n) }, String(n));
      if (this.errors.has(n)) d.classList.add('err');
      if (this.now === n) d.classList.add('now');
      return d;
    }));
    this.paintBand();
    this.sync();
  }

  setErrors(map) { this.errors = map; this.render(); }
  setNow(n) { this.now = n; this.paintBand(); this.gut.querySelectorAll('.now').forEach(e => e.classList.remove('now')); const g = this.gut.children[n - 1]; if (g) g.classList.add('now'); }

  paintBand() {
    if (!this.now) { this.band.classList.add('hidden'); return; }
    this.band.classList.remove('hidden');
    this.band.style.transform = `translateY(${10 + (this.now - 1) * 20 - this.ta.scrollTop}px)`;
  }

  sync() {
    const { scrollLeft: x, scrollTop: y } = this.ta;
    this.hl.style.transform = `translate(${-x}px, ${-y}px)`;
    this.gut.style.transform = `translateY(${-y}px)`;
    this.paintBand();
  }

  reveal(line) {
    const y = 10 + (line - 1) * 20, vh = this.ta.clientHeight;
    if (y < this.ta.scrollTop + 20 || y > this.ta.scrollTop + vh - 50) this.ta.scrollTop = Math.max(0, y - vh / 2);
  }

  goto(line) {
    const lines = this.ta.value.split('\n');
    let pos = 0; for (let i = 0; i < line - 1 && i < lines.length; i++) pos += lines[i].length + 1;
    this.ta.focus(); this.ta.setSelectionRange(pos, pos + (lines[line - 1] || '').length); this.reveal(line);
  }

  /** Tab jumps to the next field column: operation 10, operand 19, comment 36. */
  key(e) {
    if (e.key !== 'Tab' || e.shiftKey || e.ctrlKey || e.altKey) return;
    e.preventDefault();
    const ta = this.ta, pos = ta.selectionStart, start = ta.value.lastIndexOf('\n', pos - 1) + 1, col = pos - start;
    const stop = [9, 18, 35].find(c => c > col) ?? col + 4;
    ta.setRangeText(' '.repeat(stop - col), pos, ta.selectionEnd, 'end');
    this.render(); this.onChange();
  }
}
