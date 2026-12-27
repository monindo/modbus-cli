// Text and numbers for the screen.
const MARKS = /[\u0000-\u001f\u007f-\u009f\u00ad\u061c\u180e\u200b-\u200f\u2028-\u202f\u2060-\u206f\ufeff\ufff9-\ufffb]/g;

/** The text of a device or a file: a control or invisible character shows as its number. */
export const safe = text => String(text).replace(MARKS, c => '\\u' + c.charCodeAt(0).toString(16).padStart(4, '0'));

/** A value for a cell. */
export function show(value) {
  if (value === null || value === undefined) return '—';
  if (typeof value === 'boolean') return value ? 'on' : 'off';
  if (Array.isArray(value)) return value.map(show).join(' ');
  return safe(value);
}

const BASE = { hr: 4, ir: 3, di: 1, coil: 0 };

/** The address as the protocol counts it: from 0. */
export const address = (table, n) => `${table}:${n}`;

/** The address as most device documents count it: from 1, after the digit of the table. */
export const reference = (table, n) => `${BASE[table]}${String(n + 1).padStart(n < 9999 ? 4 : 5, '0')}`;

export const hex = n => '0x' + n.toString(16).toUpperCase().padStart(4, '0');

/** The 16 bits of a word, in groups of four. */
export const bits = n => n.toString(2).padStart(16, '0').replace(/(.{4})(?=.)/g, '$1 ');

/** The two characters of a word. */
export const letters = n => [n >> 8, n & 255].map(c => (c >= 32 && c < 127 ? String.fromCharCode(c) : '·')).join('');

export function age(millis) {
  const s = Math.max(0, Math.round(millis / 1000));
  if (s < 60) return `${s} s`;
  if (s < 3600) return `${Math.floor(s / 60)} min ${s % 60} s`;
  return `${Math.floor(s / 3600)} h ${Math.floor(s % 3600 / 60)} min`;
}

const pad = n => String(n).padStart(2, '0');
export function clock(time) {
  const d = new Date(time);
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}
export function moment(time) {
  const d = new Date(time);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${clock(time)}`;
}

/** Milliseconds of a duration such as 500ms, 2s, 1m or 1h. */
export function millis(text) {
  const m = /^(\d+(?:\.\d+)?)(ms|s|m|h)$/.exec(text || '');
  return m ? Number(m[1]) * { ms: 1, s: 1000, m: 60000, h: 3600000 }[m[2]] : null;
}

export const size = n => (n < 1024 ? `${n} octets` : n < 1048576 ? `${(n / 1024).toFixed(1)} KiB` : `${(n / 1048576).toFixed(1)} MiB`);
