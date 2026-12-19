// Small helpers shared by all modules.
export const $ = (sel, root = document) => root.querySelector(sel);
export const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

/** Create an element: h('div.card', {onclick}, child, 'text', ...). */
export function h(tag, attrs, ...kids) {
  const [name, ...cls] = tag.split('.');
  const el = document.createElement(name || 'div');
  if (cls.length) el.className = cls.join(' ');
  if (attrs && (typeof attrs !== 'object' || attrs instanceof Node || Array.isArray(attrs))) { kids.unshift(attrs); attrs = null; }
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'html') el.innerHTML = v;
    else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
    else if (k === 'data') Object.entries(v).forEach(([a, b]) => (el.dataset[a] = b));
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat(9)) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  return el;
}

export const hex = (n, w = 6) => n == null ? '-'.repeat(w) : (n >>> 0).toString(16).toUpperCase().padStart(w, '0');
export const esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
export const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v));

export function toast(text, ms = 1800) {
  document.querySelectorAll('.toast').forEach(t => t.remove());
  const t = h('div.toast', text);
  document.body.append(t);
  setTimeout(() => t.remove(), ms);
}

export function download(name, text, type = 'text/plain') {
  const url = URL.createObjectURL(new Blob([text], { type }));
  const a = h('a', { href: url, download: name });
  document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export async function copy(text) {
  try { await navigator.clipboard.writeText(text); }
  catch { const t = h('textarea', { style: { position: 'fixed', opacity: 0 } }); t.value = text; document.body.append(t); t.select(); document.execCommand('copy'); t.remove(); }
  toast('Copied to clipboard');
}

/** Add `offset` to the half-bytes marked by the 12-bit mask (bit 0 = last digit). Mirrors the Java loader. */
export function relocate(digits, mask, offset) {
  if (!mask) return digits;
  const marked = [];
  for (let bit = 11; bit >= 0; bit--) if ((mask >> bit & 1) && bit < digits.length) marked.push(digits.length - 1 - bit);
  const width = 16 ** marked.length;
  let v = (parseInt(marked.map(k => digits[k]).join(''), 16) + offset) % width;
  if (v < 0) v += width;
  const text = v.toString(16).toUpperCase().padStart(marked.length, '0');
  const out = digits.split('');
  marked.forEach((k, i) => (out[k] = text[i]));
  return out.join('');
}

/** Indexes of the hex digits of a record that its mask marks. */
export function markedDigits(len, mask) {
  const set = new Set();
  for (let bit = 0; bit < 12; bit++) if ((mask >> bit & 1) && bit < len) set.add(len - 1 - bit);
  return set;
}
