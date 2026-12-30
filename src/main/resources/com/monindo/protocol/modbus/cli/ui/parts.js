// The pieces that the views share: panes, chips, notes of the help, tables, trends, the fields and the result of a task.
import icons from './icons.js';
import { TERMS, advice, settingFor } from './help.js';
import { cancel, deviceName, ended, go, last, operation, post, say, settings, start, state, jobs, texts, upload, filled } from './core.js';
import { age, clock, safe, show, size } from './format.js';

const { h, computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } = Vue;
const V = Vuetify.components;

export const icon = (name, { size: px = 18, ...props } = {}) => h(V.VIcon, { icon: icons[name], 'aria-hidden': 'true', style: { fontSize: `${px}px`, width: `${px}px`, height: `${px}px` }, ...props });

/** Binds a control to a field of an object. */
export const bind = (object, key) => ({ modelValue: object[key], 'onUpdate:modelValue': v => { object[key] = v; } });

/**
 * A button. A read is plain (`tonal`), or `flat` for the main action of a view. A change has the kind `change`: its
 * label ends with "…", and it never looks like a read.
 */
export const button = (label, onClick, { kind = 'outlined', name, ...props } = {}) => h(V.VBtn, {
  variant: kind === 'change' ? 'outlined' : kind, color: kind === 'flat' || kind === 'change' ? 'accent' : undefined, onClick, size: 'small',
  class: kind === 'change' ? 'changes' : undefined, ...props,
}, () => [name || kind === 'change' ? icon(name || 'edit', { start: true }) : null, label]);

/** A button with an icon only: its label is for a tooltip and a screen reader. */
export const iconButton = (name, label, onClick, props = {}) => h(V.VBtn, {
  icon: true, variant: 'text', size: 'small', 'aria-label': label, title: label, onClick, ...props,
}, () => icon(name));

export async function copy(text) {
  try {
    await navigator.clipboard.writeText(text);
    say('Copied');
  } catch {
    say('The browser did not let the page copy: select the text and copy it.', true);
  }
}

/** A line of text to copy. */
export const copyLine = text => h('div', { class: 'copy-line' }, [
  h('code', { tabindex: 0 }, safe(text)), iconButton('copy', 'Copy', () => copy(text)),
]);

const CHIPS = { ok: 'good', warning: 'warning', error: 'bad', quiet: 'none', busy: 'jobs' };
/** A state: an icon and a word. The kinds are ok, warning, error, quiet and busy. */
export const chip = (kind, word) => h('span', { class: ['chip', 'chip-' + kind] }, [icon(CHIPS[kind] || 'none', { size: 15 }), word ?? kind]);

/**
 * The (i) of a term of the protocol: a small button that opens a short note. A click opens and closes it. Focus from
 * the keyboard opens it too. Esc, a click outside, or focus on another control closes it.
 */
const Term = {
  props: { id: String },
  setup(p) {
    const open = ref(false);
    return () => h(V.VMenu, { modelValue: open.value, 'onUpdate:modelValue': v => { open.value = v; }, location: 'bottom', closeOnContentClick: false, openOnClick: false, maxWidth: 380, offset: 4 }, {
      activator: ({ props }) => h('button', {
        ...props, type: 'button', class: 'term', 'aria-label': `About: ${TERMS[p.id][0]}`,
        onClick: e => { e.stopPropagation(); open.value = !open.value; },
        onFocus: e => { if (e.target.matches(':focus-visible')) open.value = true; },
        onBlur: e => { if (!e.relatedTarget?.closest?.('.term-note')) open.value = false; },
      }, icon('info', { size: 15 })),
      default: () => h('div', { class: 'term-note', role: 'note', tabindex: -1 }, [h('strong', TERMS[p.id][0]), TERMS[p.id][1].map((x, i) => h('p', { key: i }, x)), TERMS[p.id][2] ? h('p', ['Example: ', TERMS[p.id][2]]) : null]),
    });
  },
};
export const term = id => h(Term, { key: 'term-' + id, id });

/** A pane: one task, with its title, one sentence, its controls and its result. */
export const pane = ({ title, lead, about, actions, ...attrs }, children) => h('section', { class: 'pane', ...attrs }, [
  title ? h('header', { class: 'pane-head' }, [
    h('div', [h('h2', [title, about ? term(about) : null]), lead ? h('p', { class: 'lead' }, lead) : null]),
    actions ? h('div', { class: 'actions' }, actions) : null,
  ]) : null,
  children,
]);

const NOTES = { info: 'info', tip: 'tip', warning: 'warning', error: 'bad', lock: 'lock', ok: 'good' };
/** A note in the flow of a view: something to know, with what to do. */
export const note = (kind, children, actions) => h('div', { class: ['note', 'note-' + kind], role: kind === 'error' ? 'alert' : undefined }, [
  icon(NOTES[kind]), h('div', { class: 'note-body' }, children), actions ? h('div', { class: 'actions' }, actions) : null,
]);

/** The line under an error. */
export const todo = text => (text ? h('p', { class: 'todo' }, [h('strong', 'What to do: '), text]) : null);

/** The tabs of a view. An item is its key, its title and, perhaps, a mark such as a count. */
export const tabs = (label, list, at, choose) => h('div', { class: 'tabs', role: 'tablist', 'aria-label': label }, list.map(([k, t, mark]) => h('button', {
  key: k, class: 'tab', type: 'button', role: 'tab', 'aria-selected': at === k, 'data-tab': k, onClick: () => choose(k),
}, [t, mark ? h('span', { class: 'tab-mark' }, mark) : null])));

/** A choice between a few things, of which one is always chosen. */
export const seg = (label, list, at, choose) => h('div', { class: 'seg', role: 'radiogroup', 'aria-label': label }, list.map(([k, t]) => h('button', {
  key: String(k), type: 'button', role: 'radio', 'aria-checked': at === k, class: ['seg-item', at === k && 'seg-on'], onClick: () => choose(k),
}, t)));

/** A value: a lamp for a boolean, else its text. */
export const cell = value => (typeof value === 'boolean'
  ? h('span', { class: ['lamp', value && 'lamp-on'] }, [icon(value ? 'lampOn' : 'lampOff', { size: 12 }), value ? 'on' : 'off'])
  : show(value));

/** An empty state: what this is, and the next action. */
export const empty = (title, text, actions) => h('div', { class: 'empty' }, [
  h('p', { class: 'empty-title' }, title), text ? h('p', text) : null, actions ? h('div', { class: 'actions' }, actions) : null,
]);

/** A short list of names and values. A third item names a term of the help. */
export const facts = (pairs, { narrow = false } = {}) => h('dl', { class: ['facts', narrow && 'facts-narrow'] }, pairs.filter(p => p).map(([k, v, about]) => h('div', [h('dt', [k, about ? term(about) : null]), h('dd', v)])));

/** A small table with every row in the page. */
export const rows = (label, heads, list) => h('div', { class: 'table-scroll', tabindex: 0, role: 'region', 'aria-label': label }, h('table', { class: 'plain' }, [
  h('thead', h('tr', heads.map(x => h('th', { scope: 'col', class: x.right && 'right' }, x.hidden ? h('span', { class: 'd-sr-only' }, x.title) : x.title ?? x)))),
  h('tbody', list.map((r, i) => h('tr', { key: i }, r.map((c, k) => h('td', { class: heads[k]?.right && 'right' }, [c]))))),
]));

/** Reads a list of names and values that a device gave. */
export const named = k => safe(k.replace(/([A-Z])/g, ' $1').toLowerCase().replace(/^./, c => c.toUpperCase()));

// ---- a list and its detail

let closer = null;
/** Closes the detail pane that is open; gives whether there was one. Esc calls it. */
export function closeDetail() {
  if (!closer) return false;
  closer();
  return true;
}

/** A table at the left and, when a row is chosen, its detail at the right. */
export const split = (main, side) => h('div', { class: ['split', side && 'split-open'] }, [h('div', { class: 'split-main' }, main), side]);

/** The detail pane of a row. */
export function detail({ title, lead, close, ...attrs }, children) {
  closer = close;
  return h('aside', { class: 'detail', 'aria-label': typeof title === 'string' ? title : 'Detail', key: attrs['data-detail'], onVnodeMounted: shown, ...attrs }, [
    h('header', { class: 'detail-head' }, [h('div', [h('h2', title), lead ? h('p', { class: 'lead' }, lead) : null]), iconButton('close', 'Close (Esc)', close)]),
    children,
  ]);
}
/** In a narrow window the detail is under the table: the page goes to it. */
function shown(vnode) {
  if (matchMedia('(max-width: 1200px)').matches) vnode.el.scrollIntoView({ behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth', block: 'start' });
}

/** Call it when a view draws no detail pane. */
export const noDetail = () => { closer = null; };

// ---- a large table

const ROW = 30;
/** A table that draws only the rows on the screen. Arrows move, Enter opens. */
export const Grid = {
  props: { columns: Array, rows: Array, id: Function, label: String, height: { type: Number, default: 480 }, open: Function, tone: Function, selected: null },
  setup(p) {
    const top = ref(0);
    const at = ref(0);
    const sort = ref(null);
    const box = ref(null);
    const sorted = computed(() => {
      const c = sort.value && p.columns.find(x => x.key === sort.value.key);
      if (!c) return p.rows;
      const of = c.sort;
      const list = p.rows.map(r => [of(r), r]);
      list.sort(([a], [b]) => (a === b ? 0 : a === null || a === undefined ? 1 : b === null || b === undefined ? -1 : (a < b ? -1 : 1) * sort.value.way));
      return list.map(x => x[1]);
    });
    const move = i => {
      at.value = Math.max(0, Math.min(sorted.value.length - 1, i));
      const y = at.value * ROW;
      const room = box.value.clientHeight - ROW;
      if (y < box.value.scrollTop) box.value.scrollTop = y;
      else if (y + ROW > box.value.scrollTop + room) box.value.scrollTop = y + ROW - room;
    };
    const key = e => {
      if (e.target !== box.value) return;
      const page = Math.floor(p.height / ROW) - 2;
      const to = { ArrowDown: at.value + 1, ArrowUp: at.value - 1, PageDown: at.value + page, PageUp: at.value - page, Home: 0, End: sorted.value.length - 1 }[e.key];
      if (to !== undefined) { e.preventDefault(); move(to); }
      if (e.key === 'Enter' && p.open && sorted.value[at.value]) { e.preventDefault(); p.open(sorted.value[at.value]); }
    };
    const order = c => {
      if (!c.sort) return;
      sort.value = sort.value?.key !== c.key ? { key: c.key, way: 1 } : sort.value.way === 1 ? { key: c.key, way: -1 } : null;
    };
    const prefix = 'grid-' + Math.random().toString(36).slice(2);
    return () => {
      const list = sorted.value;
      const width = p.columns.map(c => c.width || 'minmax(120px, 1fr)').join(' ');
      const from = Math.max(0, Math.floor(top.value / ROW) - 6);
      const to = Math.min(list.length, from + Math.ceil(p.height / ROW) + 12);
      return h('div', {
        class: 'grid', role: 'grid', tabindex: 0, ref: box, 'aria-label': p.label, 'aria-rowcount': list.length + 1,
        'aria-activedescendant': list.length ? `${prefix}-${at.value}` : undefined, onKeydown: key,
        style: { maxHeight: p.height + 'px' }, onScroll: e => { top.value = e.target.scrollTop; },
      }, [
        h('div', { class: 'grid-head', role: 'row', style: { gridTemplateColumns: width } }, p.columns.map(c => h('div', {
          role: 'columnheader', class: [c.right && 'right', c.sort && 'sortable'], title: c.title,
          'aria-sort': sort.value?.key === c.key ? (sort.value.way === 1 ? 'ascending' : 'descending') : undefined,
          onClick: () => order(c),
        }, [c.hidden ? h('span', { class: 'd-sr-only' }, c.title) : c.title, sort.value?.key === c.key ? icon(sort.value.way === 1 ? 'up' : 'down', { size: 14 }) : null]))),
        h('div', { class: 'grid-body', role: 'presentation', style: { height: list.length * ROW + 'px' } }, list.slice(from, to).map((r, k) => {
          const i = from + k;
          const id = p.id(r);
          return h('div', {
            key: id, id: `${prefix}-${i}`, role: 'row', 'aria-rowindex': i + 2, 'aria-selected': p.selected !== undefined && p.selected === id,
            class: ['grid-row', i === at.value && 'grid-at', p.selected !== undefined && p.selected === id && 'grid-selected', p.open && 'grid-open', p.tone?.(r)],
            style: { gridTemplateColumns: width, transform: `translateY(${i * ROW}px)` },
            onClick: () => { at.value = i; p.open?.(r); },
          }, p.columns.map(c => {
            const x = c.cell(r);
            return h('div', { role: 'gridcell', class: [c.right && 'right', c.mono && 'mono'], title: typeof x === 'string' ? x : undefined }, [x]);
          }));
        })),
      ]);
    };
  },
};

// ---- trends

function bounds(points) {
  let min = Infinity;
  let max = -Infinity;
  for (const [, v] of points) if (v !== null) { min = Math.min(min, v); max = Math.max(max, v); }
  if (min === Infinity) return [0, 1];
  return min === max ? [min - 1, max + 1] : [min, max];
}

/** The line of values that stay until the next one; a failed reading makes a gap. */
function path(points, x, y, end) {
  let d = '';
  let on = false;
  points.forEach(([t, v], i) => {
    if (v === null) { if (on) d += `H${x(t).toFixed(1)}`; on = false; return; }
    d += on ? `H${x(t).toFixed(1)}V${y(v).toFixed(1)}` : `M${x(t).toFixed(1)},${y(v).toFixed(1)}`;
    on = true;
    if (i === points.length - 1) d += `H${x(end).toFixed(1)}`;
  });
  return d;
}

/** A trend of the last minutes, in a cell. */
export function spark(history, end, span = 120000) {
  const w = 96;
  const t = 20;
  let first = history.length;
  while (first > 0 && history[first - 1][0] > end - span) first--;
  const list = history.slice(Math.max(0, first - 1));
  if (!list.some(p => p[1] !== null)) return null;
  const [min, max] = bounds(list);
  const x = v => Math.max(0, (v - (end - span)) / span * w);
  const y = v => t - 2 - (v - min) / (max - min) * (t - 4);
  return h('svg', { class: 'spark', width: w, height: t, viewBox: `0 0 ${w} ${t}`, 'aria-hidden': 'true' }, h('path', { d: path(list, x, y, end) }));
}

function steps(min, max, count) {
  const raw = (max - min) / count;
  const base = 10 ** Math.floor(Math.log10(raw));
  const by = [1, 2, 5, 10].map(m => m * base).find(s => s >= raw);
  const list = [];
  for (let v = Math.ceil(min / by) * by; v <= max + by / 1e6; v += by) list.push(Number(v.toPrecision(12)));
  return list;
}

/** One value over time, with its reading under the pointer. */
export const Trend = {
  props: { history: Array, end: Number, span: Number, title: String, unit: String, tick: Number, height: { type: Number, default: 168 } },
  setup(p) {
    const box = ref(null);
    const width = ref(600);
    const pointer = ref(null);
    let look;
    onMounted(() => {
      look = new ResizeObserver(e => { width.value = Math.max(240, e[0].contentRect.width); });
      look.observe(box.value);
    });
    onBeforeUnmount(() => look?.disconnect());
    return () => {
      void p.tick;
      const H = p.height;
      const L = 56;
      const R = 12;
      const B = 22;
      const T = 10;
      const begin = p.end - p.span;
      let first = p.history.length;
      while (first > 0 && p.history[first - 1][0] > begin) first--;
      const list = p.history.slice(Math.max(0, first - 1));
      const [lo, hi] = bounds(list);
      const room = (hi - lo) * 0.08;
      const min = lo - room;
      const max = hi + room;
      const x = t => L + Math.max(0, (t - begin) / p.span) * (width.value - L - R);
      const y = v => H - B - (v - min) / (max - min) * (H - B - T);
      let hit = null;
      if (pointer.value !== null) {
        const t = begin + (pointer.value - L) / (width.value - L - R) * p.span;
        for (const q of list) if (q[0] <= t) hit = [t, q[1]];
      }
      const times = (width.value < 480 ? [0, 0.5, 1] : [0, 0.25, 0.5, 0.75, 1]).map(f => begin + f * p.span);
      return h('figure', { class: 'trend', ref: box }, [
        h('figcaption', [h('strong', safe(p.title)), p.unit ? ` ${safe(p.unit)}` : '', h('span', { class: 'quiet' }, hit ? `${clock(hit[0])}  ${show(hit[1])}` : `minimum ${show(lo)}, maximum ${show(hi)}`)]),
        h('svg', { width: width.value, height: H, role: 'img', 'aria-label': `Trend of ${p.title}: minimum ${lo}, maximum ${hi}`,
          onPointermove: e => { pointer.value = e.clientX - e.currentTarget.getBoundingClientRect().left; }, onPointerleave: () => { pointer.value = null; } }, [
          steps(min, max, 4).map(v => h('g', { key: 'y' + v }, [h('line', { class: 'rule', x1: L, x2: width.value - R, y1: y(v), y2: y(v) }), h('text', { x: L - 8, y: y(v) + 4, 'text-anchor': 'end' }, String(v))])),
          times.map((t, i) => h('text', { key: 'x' + i, x: x(t), y: H - 5, 'text-anchor': i === 0 ? 'start' : i === times.length - 1 ? 'end' : 'middle' }, clock(t))),
          h('path', { class: 'curve', d: path(list, x, y, p.end) }),
          hit && hit[1] !== null ? [h('line', { class: 'cross', x1: x(hit[0]), x2: x(hit[0]), y1: T, y2: H - B }), h('circle', { class: 'dot', cx: x(hit[0]), cy: y(hit[1]), r: 4 })] : null,
        ]),
      ]);
    };
  },
};

// ---- the result of a job, in its place

const HEADS = {
  1: ['error', 'error', 'An error inside the program.'], 2: ['error', 'error', 'The input is not valid.'], 3: ['error', 'no answer', 'The device did not answer.'],
  4: ['error', 'refused', 'The device refused the request.'], 5: ['quiet', 'not sent', 'Nothing was sent.'], 6: ['warning', 'warning', 'A part failed.'],
  130: ['quiet', 'stopped', 'Stopped before the end.'], 143: ['quiet', 'stopped', 'Stopped before the end.'],
};

/** The state of a task in one word, with its kind of chip. */
export function stateWord(j) {
  if (!ended(j)) return ['busy', j.state === 'asking' ? 'asks you' : j.state === 'stopping' ? 'stops' : /^waiting/.test(j.notes.at(-1) || '') ? 'waits' : 'runs'];
  return { 0: ['ok', 'ended'], 5: ['quiet', 'not sent'], 6: ['warning', 'in part'], 130: ['quiet', 'stopped'], 143: ['quiet', 'stopped'] }[j.code] || ['error', 'failed'];
}

/** The state of a job, for a check of the page: none, running, asking, stopping, done or failed. */
export const stateOf = j => (!j ? 'none' : !ended(j) ? j.state : j.code === 0 || (j.code === 6 && (j.result !== undefined || j.files.length > 0)) ? 'done' : 'failed');

/** Says that a job has more events than the command keeps for the page. */
export const older = j => (j.dropped ? h('p', { class: 'hint' }, `After a reload, the page does not show the first ${j.dropped} events of this task.`) : null);

/** A setting that is missing, asked where it is needed. It applies to the session. */
export const Ask = {
  props: { name: String },
  setup(p) {
    const value = ref(state.info.settings[p.name]);
    const SPEC = { timeout: ['Timeout', 'timeout', 'Such as 5s'], registerWrites: ['Register writes', 'registerWrites', null], retries: ['Retries of a read', 'retries', null] };
    const use = async () => {
      if (await settings({ [p.name]: value.value })) say(`${SPEC[p.name][0]}: ${value.value}, for this session. Try again.`);
    };
    return () => {
      const [label, about, hint] = SPEC[p.name];
      const common = { modelValue: value.value, 'onUpdate:modelValue': v => { value.value = v; }, label, hint, persistentHint: Boolean(hint), hideDetails: hint ? false : true, class: 'field' };
      return h('div', { class: 'ask' }, [
        p.name === 'timeout' ? h(V.VTextField, { ...common, onKeydown: e => { if (e.key === 'Enter') use(); } }, { append: () => term(about) })
          : h(V.VSelect, { ...common, items: p.name === 'retries' ? [0, 1, 2, 3, 4, 5] : ['both', 'single', 'multiple'] }, { append: () => term(about) }),
        button('Use', use),
      ]);
    };
  },
};

/**
 * The state of a job under its control: a chip and one sentence. While it runs: the progress and Stop. After a
 * failure: what happened, then what to do. `summary` gives the sentence of a good result, or a kind and a sentence;
 * without one, a good result shows no line, because the data says it.
 */
export function outcome(j, { summary } = {}) {
  if (!j) return null;
  const said = texts(j);
  const change = j.effect.endsWith('CHANGE');
  if (!ended(j)) {
    const p = j.progress;
    const spent = state.now - j.started;
    const share = p && p.total ? Math.min(100, p.done / p.total * 100) : null;
    const left = share > 3 && spent > 2000 ? spent / share * (100 - share) : null;
    const sentence = j.state === 'asking' ? 'Waits for your answer.' : [age(spent), p ? `${p.at || ''} · ${p.done} of ${p.total}${p.found ? ` · ${p.found} found` : ''}${left ? ` · about ${age(left)} left` : ''}` : ''].filter(x => x).join(' ');
    return h('div', { class: 'outcome', role: 'status' }, [
      h('div', { class: 'outcome-line' }, [chip(...stateWord(j)), h('span', { class: 'num' }, sentence), h(V.VSpacer),
        button('Stop', () => cancel(j), { name: 'stop', disabled: j.state === 'stopping' })]),
      share !== null ? h(V.VProgressLinear, { modelValue: share, color: 'accent', height: 4, 'aria-label': 'Progress' }) : null,
      said.length ? h('ul', { class: 'notes' }, said.slice(-3).map((n, i) => h('li', { key: i }, safe(n)))) : null,
      older(j),
    ]);
  }
  if (stateOf(j) === 'done') {
    // With the code 6, a part failed: a sentence without a kind is a warning then, and the messages say which part.
    const partial = j.code === 6;
    let s = null;
    try { s = summary ? summary(j) : null; } catch { s = null; /* A result without the data that the sentence needs. */ }
    if (!s && j.outcome) s = ['ok', j.outcome.reason];
    if (!s && !partial) return older(j);
    const [kind, sentence, word] = Array.isArray(s) ? s : [partial ? 'warning' : 'ok', s || 'A part failed.'];
    return h('div', { class: 'outcome', role: 'status' }, [
      h('div', { class: 'outcome-line' }, [chip(kind, word), h('span', sentence)]),
      partial && kind !== 'ok' && said.length ? h('ul', { class: 'notes' }, said.slice(-4).map((n, i) => h('li', { key: i }, safe(n)))) : null,
      older(j),
    ]);
  }
  const [kind, word, what] = HEADS[j.code] || HEADS[1];
  const error = { code: j.code, texts: said, change, serial: state.info.serial };
  const fix = settingFor(error);
  return h('div', { class: 'outcome', role: kind === 'error' ? 'alert' : 'status' }, [
    h('div', { class: 'outcome-line' }, [chip(kind, word), h('span', j.outcome && !j.outcome.sent ? safe(j.outcome.reason) : what)]),
    said.length ? h('ul', { class: 'notes' }, said.slice(-4).map((n, i) => h('li', { key: i }, safe(n)))) : null,
    todo(advice(error)),
    fix ? h(Ask, { key: fix, name: fix }) : null,
    older(j),
  ]);
}

const SAVE = { csv: 'Save CSV', json: 'Save JSON', html: 'Save report', xml: 'Save JUnit' };
/** The "Save …" buttons of the files of a job, and all of them as one archive. */
export const saves = j => (j?.files.length ? h('div', { class: 'actions' }, [j.files.map(f => h(V.VBtn, {
  key: f.id, class: 'save', href: '/api/files/' + encodeURIComponent(f.id), download: '', variant: 'outlined', size: 'small',
  title: j.operation === 'watch' ? safe(f.name) : `${safe(f.name)}, ${size(f.size)}`,
}, () => [icon('download', { start: true }), SAVE[f.name.split('.').pop()] || `Save ${safe(f.name)}`])),
  j.files.length > 1 ? h(V.VBtn, { class: 'save', href: '/api/archives/' + j.id, download: '', variant: 'outlined', size: 'small' }, () => [icon('download', { start: true }), `Save all ${j.files.length} as one archive`]) : null]) : null);

/** The messages of a job. */
export const notes = (j, all = false) => {
  const list = texts(j);
  if (!list.length) return null;
  return h('ul', { class: 'notes' }, (all ? list : list.slice(-6)).map((n, i) => h('li', { key: i }, safe(n))));
};

/** One folded line: the same request for a terminal, ready to copy. `also` names more operations with the same arguments. */
export const CommandLine = {
  props: { name: String, args: Function, also: { type: Array, default: () => [] } },
  setup(p) {
    const open = ref(false);
    const lines = ref([]);
    const problem = ref(null);
    const load = async () => {
      try {
        const found = [];
        for (const name of [p.name, ...p.also]) found.push((await post('/api/line', { operation: name, arguments: p.args(), place: state.info.place })).line);
        lines.value = found;
        problem.value = null;
      } catch (e) {
        lines.value = [];
        problem.value = e.message;
      }
    };
    watch(() => open.value && JSON.stringify(p.args()), on => { if (on) load(); });
    return () => h('div', { class: 'fold fold-quiet' }, [
      h('button', { type: 'button', class: 'fold-head', 'aria-expanded': open.value, onClick: () => { open.value = !open.value; } }, [icon(open.value ? 'down' : 'right', { size: 16 }), 'Command line']),
      open.value ? (lines.value.length ? lines.value.map((x, i) => h('div', { key: i }, copyLine(x))) : h('p', { class: 'hint' }, problem.value ? `Fill the fields first: ${safe(problem.value)}.` : '…')) : null,
    ]);
  },
};

/** A part of a pane that is folded: for what few people need. */
export const Fold = {
  props: { title: String, lead: String, open: Boolean },
  setup(p, { slots }) {
    const on = ref(p.open);
    return () => h('div', { class: 'fold' }, [
      h('button', { type: 'button', class: 'fold-head', 'aria-expanded': on.value, onClick: () => { on.value = !on.value; } }, [icon(on.value ? 'down' : 'right', { size: 16 }), p.title, p.lead ? h('span', { class: 'hint' }, p.lead) : null]),
      on.value ? h('div', { class: 'fold-body' }, slots.default()) : null,
    ]);
  },
};

// ---- the fields of an operation

const uploads = reactive([]);
/** The files that the page can give to an operation: uploads, and results of jobs. */
export const known = () => jobs.flatMap(j => (j.operation === 'watch' ? [] : j.files)).concat(uploads).slice().reverse();

/** Sends files that the person chose. */
export async function send(list, done) {
  for (const f of list) {
    try {
      const made = await upload(f.name, f);
      uploads.push(made);
      done?.(made);
    } catch (e) {
      say(`${f.name}: ${e.message}`, true);
    }
  }
}

/** A button that chooses a file of the computer and sends it. */
export function choose(label, done, accept) {
  const input = document.createElement('input');
  input.type = 'file';
  if (accept) input.accept = accept;
  input.addEventListener('change', () => send([...input.files], done));
  return button(label, () => input.click(), { name: 'upload' });
}

const forms = reactive({});
/** The values of the form of an operation: they stay when the view changes. A key gives a second form. */
export function form(name, key = '') {
  const id = name + '|' + key;
  if (!forms[id]) {
    const values = {};
    operation(name).args.forEach(a => {
      values[a.name] = a.kind === 'FLAG' || a.kind === 'RESULT' ? a.initial === 'true' : a.initial ?? (a.kind === 'CHOICE' ? null : '');
    });
    forms[id] = values;
  }
  return forms[id];
}

/** The points of a text. A name can have a space: then commas are between the points. */
export function words(text) {
  const all = text.trim();
  if (state.info.points.some(p => p.name === all)) return [all];
  return all.split(all.includes(',') ? ',' : /\s+/).map(x => x.trim()).filter(x => x);
}

/** The arguments of a form, with their types. */
export function read(name, extra = {}, key = '') {
  const given = { ...form(name, key), ...extra };
  const out = {};
  for (const a of operation(name).args) {
    let v = given[a.name];
    if (v === '' || v === null || v === undefined) continue;
    if (a.kind === 'INTEGER' && typeof v === 'string') v = /^-?\d{1,9}$/.test(v.trim()) ? Number(v) : v;
    if (a.kind === 'LIST' && typeof v === 'string') {
      v = name === 'write' && !given.count ? [v] : a.name === 'points' ? words(v) : v.split(/[\s,]+/).filter(x => x);
    }
    out[a.name] = v;
  }
  return filled(out);
}

const picker = reactive({ open: false, search: '', chosen: [], done: null, single: false });
export function pick(current, single, done) {
  Object.assign(picker, { open: true, search: '', chosen: current, done, single });
}

export const Picker = {
  setup: () => () => {
    const wanted = picker.search.toLowerCase().split(/\s+/).filter(w => w);
    const list = (state.info?.points || []).filter(p => wanted.every(w => `${p.name} ${p.table}:${p.address}`.toLowerCase().includes(w)));
    const end = () => { picker.done(picker.chosen); picker.open = false; };
    const open = p => {
      if (picker.single) { picker.chosen = [p.name]; end(); return; }
      picker.chosen = picker.chosen.includes(p.name) ? picker.chosen.filter(x => x !== p.name) : picker.chosen.concat([p.name]);
    };
    return h(V.VDialog, { modelValue: picker.open, 'onUpdate:modelValue': v => { picker.open = v; }, width: 640, 'aria-label': picker.single ? 'Choose a point' : 'Choose points' }, () => h(V.VCard, null, () => [
      h('div', { class: 'dialog-head' }, h('h2', picker.single ? 'Choose a point' : 'Choose points')),
      h('div', { class: 'dialog-body' }, [
        h(V.VTextField, { ...bind(picker, 'search'), label: 'Filter', autofocus: true, hideDetails: true }),
        list.length ? h(Grid, {
          label: 'Points of the map', rows: list, id: p => p.name, height: 360, open,
          columns: [
            picker.single ? null : { key: 'on', title: 'Chosen', hidden: true, width: '36px', cell: p => icon(picker.chosen.includes(p.name) ? 'checkOn' : 'checkOff') },
            { key: 'name', title: 'Point', cell: p => safe(p.name), sort: p => p.name },
            { key: 'address', title: 'Address', width: '110px', mono: true, cell: p => `${p.table}:${p.address}` },
            { key: 'unit', title: 'Unit', width: '60px', right: true, cell: p => String(p.unit) },
          ].filter(c => c),
        }) : empty('No point', 'The map of the site has no point with this text.'),
      ]),
      h('div', { class: 'dialog-foot' }, [
        picker.single ? null : h('span', { class: 'quiet' }, `${picker.chosen.length} chosen`), h(V.VSpacer),
        button('Cancel', () => { picker.open = false; }), picker.single ? null : button('Use', end, { kind: 'flat' }),
      ]),
    ]));
  },
};

/** The control of one argument. `about` names a term of the help: its (i) is beside the field. */
export function field(name, a, { label, hint, about, onEnter, key = '' } = {}) {
  const values = form(name, key);
  const help = hint ?? a.hint;
  const common = {
    label: (label || a.label) + (a.required ? ' *' : ''), hint: help || undefined, persistentHint: Boolean(help), hideDetails: help ? false : 'auto',
    onKeydown: e => { if (e.key === 'Enter') onEnter?.(); },
  };
  const side = about ? { append: () => term(about) } : undefined;
  const names = a.name === 'points' || a.name === 'point';
  if (a.name === 'site' && name !== 'site add') return h(V.VSelect, { ...bind(values, a.name), ...common, items: state.info.sites.map(s => ({ title: safe(s), value: s })), noDataText: 'No site yet' });
  switch (a.kind) {
    case 'FLAG': case 'RESULT':
      return h('div', { class: 'check' }, [h(V.VCheckbox, { ...bind(values, a.name), label: label || a.label, hint: common.hint, persistentHint: common.persistentHint, hideDetails: common.hideDetails }), about ? term(about) : null]);
    case 'CHOICE':
      return h(V.VSelect, { ...bind(values, a.name), ...common, items: a.choices, clearable: !a.required }, side);
    case 'TLS':
      return h(V.VSelect, { ...bind(values, a.name), ...common, items: state.info.certificates, clearable: true, noDataText: 'No certificates yet. Make a set in Settings, Certificates.' }, side);
    case 'SERVE':
      return h(V.VSelect, { ...bind(values, a.name), ...common, items: state.info.serveFiles.map((f, i) => ({ title: safe(f), value: i })), noDataText: 'No configuration was named at the start' });
    case 'FILE':
      return h('div', { class: 'file-field' }, [
        h(V.VSelect, { ...bind(values, a.name), ...common, clearable: !a.required, noDataText: 'No file yet: upload one',
          items: known().map(f => ({ title: `${safe(f.name)}${f.job ? ` (task ${f.job})` : ''}`, value: f.id })) }),
        choose('Upload…', f => { values[a.name] = f.id; }),
      ]);
    case 'INTEGER':
      return h(V.VTextField, { ...bind(values, a.name), ...common, inputmode: 'numeric',
        ...(a.name === 'unit' ? { placeholder: ['connect', 'site add'].includes(name) ? '1' : String(state.info.unit), persistentPlaceholder: true } : {}),
        rules: [v => !v || (/^\d{1,9}$/.test(String(v).trim()) && Number(v) >= (a.min ?? 0) && (a.max === null || Number(v) <= a.max)) || `${a.min ?? 0} to ${a.max}`] }, side);
    default:
      return h(V.VTextField, { ...bind(values, a.name), ...common }, {
        ...side,
        ...(names && state.info.points.length ? { 'append-inner': () => iconButton('points', 'Choose from the map', () => pick(
          words(String(values[a.name] || '')).filter(x => state.info.points.some(p => p.name === x)), a.name === 'point',
          list => { values[a.name] = list.join(', '); }), { size: 'x-small' }) } : {}),
      });
  }
}

/** The (i) that an argument has by default. */
const ABOUT = { unit: 'unit', type: 'type', order: 'order', scale: 'scale', offset: 'scale', listen: 'listen', allowWrite: 'writers', allowWriteRole: 'writers', timeout: 'timeout',
  retries: 'retries', registerWrites: 'registerWrites', pause: 'pause', poll: 'every', tls: 'certificates', listenTls: 'certificates', certificates: 'certificates', readOnly: 'lock' };

/** Some fields of an operation, two columns at most. */
export function fieldsOf(name, list, { labels = {}, hints = {}, about = {}, onEnter, key = '', more = false } = {}) {
  const op = operation(name);
  const args = list.map(n => op.args.find(a => a.name === n)).filter(a => a);
  return args.length ? h('div', { class: ['fields', more && 'fields-more'] }, args.map(a => h('div', { key: a.name, class: ['field', 'field-' + a.kind.toLowerCase(), 'field-' + a.name] }, [
    field(name, a, { label: labels[a.name], hint: hints[a.name], about: about[a.name] ?? ABOUT[a.name], onEnter, key }),
  ]))) : null;
}

/** Whether the person must type a name before the start. */
export function nameNeeded(name, args) {
  const op = operation(name);
  if (op.effect === 'LOCAL' && (op.typed || (args.force && args.site))) return String(args.site || '');
  if (name === 'gateway run' && (args.allowWrite?.length || args.allowWriteRole?.length)) return state.info.name;
  return null;
}

const asked = reactive({ open: false, name: '', text: '', what: '', why: '', go: null });
/** Asks for the name, then goes on. */
export function askName(name, what, run, why = '') {
  Object.assign(asked, { open: true, name, what, why, text: '', go: run });
}
export const NameDialog = {
  setup: () => () => {
    const end = () => { if (asked.text !== asked.name) return; asked.open = false; asked.go(asked.text); };
    return h(V.VDialog, { modelValue: asked.open, 'onUpdate:modelValue': v => { asked.open = v; }, width: 460, 'aria-label': asked.what }, () => h(V.VCard, { 'data-name': '' }, () => [
      h('div', { class: 'dialog-head' }, h('h2', asked.what)),
      h('div', { class: 'dialog-body' }, [
        asked.why ? h('p', asked.why) : null,
        h('p', ['Type ', h('strong', safe(asked.name)), ' to confirm.']),
        h(V.VTextField, { ...bind(asked, 'text'), label: 'Name', autofocus: true, hideDetails: true, autocomplete: 'off', onKeydown: e => { if (e.key === 'Enter') end(); } }),
      ]),
      h('div', { class: 'dialog-foot' }, [h(V.VSpacer), button('Cancel', () => { asked.open = false; }),
        button('Confirm', end, { kind: 'flat', disabled: asked.text !== asked.name })]),
    ]));
  },
};

/** The target of a request for a person: the device, and the site where a wrong one is a risk. */
export const targetName = () => deviceName() + (state.info.profile ? ` · site ${state.info.profile}` : '');

/** Values that a task did not put back. The block stays on each view until the person says that they read it. */
export const attention = () => jobs.filter(j => j.attention && j.notBack.length).map(j => h('section', { key: 'attention-' + j.id, class: 'pane pane-error', role: 'alert', 'data-attention': j.id }, [
  h('h2', [icon('bad'), `A value is not back on ${safe(j.site ? `unit ${j.unit} of site ${j.site}` : j.device)}`]),
  h('p', 'Write these values yourself now.'),
  rows('Values that are not back', ['Target', 'Value to write back', 'Why'], j.notBack.map(x => [h('span', { class: 'mono' }, safe(x.target ?? x)), h('strong', show(x.before)), show(x.reason)])),
  h('div', { class: 'actions' }, [saves(j), button('I read it', () => post('/api/jobs/read', { job: j.id }).then(() => { j.attention = false; }).catch(e => say(e.message, true)), { kind: 'flat' })]),
]));

/** Starts an operation with these arguments. Shows an error; gives the job, or null. */
export async function begin(name, args = {}, typed = null) {
  try {
    return await start(name, args, typed);
  } catch (e) {
    say(e.message, true);
    return null;
  }
}

/** Starts an operation from its form. Shows an error; gives the job, or null. */
export async function launch(name, extra = {}, key = '') {
  const args = read(name, extra, key);
  const wanted = nameNeeded(name, args);
  if (wanted) { askName(wanted, operation(name).title, typed => begin(name, args, typed)); return null; }
  return begin(name, args);
}

/** The reason why an operation is refused, or null. */
export const locked = name => (['CHANGE', 'LONG_CHANGE'].includes(operation(name).effect) ? state.info.readOnly : null);

/** The one line in place of the controls of a change, with the read-only lock. */
export const lockLine = name => h('p', { class: 'locked', 'data-operation': name, 'data-state': name ? 'locked' : undefined }, [icon('lock'), `No change from this page: ${safe(state.info.readOnly)}.`, term('lock')]);

/**
 * A task: the fields that the context does not give, its button, then the result in place. `main` names the fields
 * that always show; the others are under "More options". `fixed` gives the arguments of the context.
 */
export const Task = {
  props: {
    name: String, formKey: { type: String, default: '' }, main: { type: Array, default: () => [] }, hide: { type: Array, default: () => [] }, fixed: Function,
    label: String, icon: String, primary: Boolean, labels: { type: Object, default: () => ({}) }, hints: { type: Object, default: () => ({}) }, about: { type: Object, default: () => ({}) },
    summary: Function, result: Function, before: Function, many: Boolean, row: Boolean, line: { type: Boolean, default: true }, disabled: [Boolean, String], started: Function, job: Function,
  },
  setup(p) {
    const more = ref(false);
    const busy = ref(false);
    const args = () => read(p.name, p.fixed?.(), p.formKey);
    const go1 = async () => {
      if (busy.value) return;
      busy.value = true;
      try {
        const j = await launch(p.name, p.fixed?.(), p.formKey);
        if (j) p.started?.(j);
      } finally { busy.value = false; }
    };
    return () => {
      const op = operation(p.name);
      const j = p.job ? p.job() : last(p.name);
      const change = op.effect.endsWith('CHANGE');
      if (op.target && !state.info.connected) return note('info', 'Open a device first.', [button('Site', () => go('site'))]);
      if (change && locked(p.name)) return lockLine(p.name);
      const fixed = Object.keys(p.fixed?.() || {});
      const other = op.args.map(a => a.name).filter(n => !p.main.includes(n) && !p.hide.includes(n) && !fixed.includes(n)
        // The device of the bar has one unit. Only a form for a typed address asks for another one.
        && !(n === 'unit' && op.target && p.formKey !== 'address'));
      const active = j && !ended(j);
      const options = { labels: p.labels, hints: p.hints, about: p.about, onEnter: go1, key: p.formKey };
      return h('div', { class: ['task', p.row && 'task-row'], 'data-operation': p.name, 'data-state': stateOf(j), 'data-code': j?.code ?? '', 'data-job': j?.id ?? '' }, [
        h('div', { class: 'task-controls' }, [
          fieldsOf(p.name, p.main, options),
          p.before?.(),
          more.value ? fieldsOf(p.name, other, { ...options, more: true }) : null,
          h('div', { class: 'actions' }, [
            button(p.label || (change ? `${op.title}…` : 'Run'), go1, { kind: change ? 'change' : p.primary ? 'flat' : 'outlined', name: change ? undefined : p.icon,
              disabled: Boolean(active && !p.many) || busy.value || Boolean(p.disabled), title: typeof p.disabled === 'string' ? p.disabled : undefined }),
            other.length ? button('More options', () => { more.value = !more.value; }, { kind: 'text', color: 'accent', name: more.value ? 'up' : 'down', 'aria-expanded': more.value }) : null,
          ]),
        ]),
        j && !(op.effect === 'SERVER' && active) ? outcome(j, { summary: p.summary }) : null,
        j && j.result !== undefined && p.result ? h('div', { class: 'result' }, [p.result(j)]) : null,
        j ? saves(j) : null,
        p.line ? h(CommandLine, { name: p.name, args }) : null,
      ]);
    };
  },
};

export const task = (name, props) => h(Task, { key: name + (props?.formKey || ''), name, ...props });

export { nextTick };
