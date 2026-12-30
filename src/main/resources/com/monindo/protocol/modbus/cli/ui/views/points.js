// The points of the map with their live values, the detail of a point with its write, and reads by address.
import { advice } from '../help.js';
import { cancel, ended, go, jobs, keep, keyOf, say, start, state, values, version } from '../core.js';
import { address, age, clock, millis, reference, safe, show } from '../format.js';
import { bind, button, cell, chip, detail, empty, facts, form, Grid, lockLine, locked, noDetail, outcome, pane, spark, split, task, todo, Trend } from '../parts.js';

const { h, computed, onMounted, reactive, watch } = Vue;
const V = Vuetify.components;
const MAX = 1000;
/** What the tab shows: the filter, the interval of Live, and the point or the address that is open. */
export const view = reactive({ filter: '', table: null, at: null, reads: null, typed: null, typedJob: null, busy: false });
const wrote = reactive({});
export const EVERY = ['500ms', '1s', '2s', '5s', '10s', '30s', '1m'];

// ---- live values

export const liveJob = () => {
  const kept = sessionStorage.getItem('live') || '';
  const mine = j => j.operation === 'watch' && j.device === state.info.name && j.unit === state.info.unit;
  if (!kept.startsWith('>')) return jobs.find(j => j.id === Number(kept) && mine(j));
  // The page loaded again before it knew the number of the task that it started: it is the first one after this number.
  const found = jobs.find(j => j.id > Number(kept.slice(1)) && mine(j));
  if (found) sessionStorage.setItem('live', found.id);
  return found;
};
/** The interval of Live stays for the next start. */
export const setEvery = v => { state.live = v; keep({ live: v }); };
/** The time of the newest value of the open device, or null. */
export const readAt = () => { void version.value; let t = 0; for (const p of state.info.points) t = Math.max(t, values.get(keyOf(p.unit, p.name))?.time || 0); return t || null; };
export const liveOn = () => { const j = liveJob(); return Boolean(j && !ended(j)); };

const list = computed(() => {
  const wanted = view.filter.toLowerCase().split(/\s+/).filter(w => w);
  return state.info.points.filter(p => (!view.table || p.table === view.table)
    && wanted.every(w => `${p.name} ${p.table}:${p.address} ${reference(p.table, p.address)} ${p.measure || ''} unit${p.unit}`.toLowerCase().includes(w)));
});

async function ask(name, more) {
  if (list.value.length > MAX) { say(`At most ${MAX} points at one time: filter the list first.`, true); return null; }
  if (!list.value.length) { say('The list has no point to read.', true); return null; }
  view.busy = true;
  try {
    return await start(name, { points: list.value.map(p => p.name), ...more });
  } catch (e) { say(e.message, true); return null; } finally { view.busy = false; }
}

/** Reads the points of the list at each interval, or stops. */
export async function setLive(on) {
  const job = liveJob();
  if (!on) { if (job && !ended(job)) cancel(job); return; }
  sessionStorage.setItem('live', '>' + Math.max(0, ...jobs.map(j => j.id)));
  const j = await ask('watch', { poll: state.live });
  if (j) sessionStorage.setItem('live', j.id); else sessionStorage.removeItem('live');
}

/** Reads the points of the list once. */
async function again() {
  const j = await ask('read');
  if (j) view.reads = j.id;
}

/** The state of a value on the screen: never read, old, failed or good. */
export function reading(v, job, every) {
  if (!v) return { state: 'none' };
  const seen = job && !ended(job) && job.keys.has(keyOf(v.unit, v.point)) && job.poll ? Math.max(v.time, job.poll.time) : v.time;
  const old = state.now - seen > (job && !ended(job) ? Math.max(5000, 3 * (every || 1000)) : 30000);
  return { state: v.error ? 'error' : old ? 'stale' : 'good', seen };
}
export const valueCell = (v, r) => {
  if (r.state === 'none') return h('span', { class: 'quiet' }, '—');
  if (r.state === 'error') return h('span', { class: 'fault', title: safe(v.error) }, 'no value');
  return h('span', { key: v.changed, class: ['value', r.state === 'stale' && 'stale', v.changed && r.state === 'good' && 'fresh'] }, [cell(v.value)]);
};

// ---- the detail of a point or of an address

/** The write of the thing that is open: the value is the only field that the context does not give. */
function write(s, key) {
  if (locked('write')) return lockLine('write');
  if (!s.writable) return h('p', { class: 'hint' }, s.bit !== null && s.bit !== undefined ? 'This point is one bit of a register. Change it in Registers, with "Change bits".' : 'Input registers and discrete inputs are read only.');
  return task('write', {
    formKey: s.named ? 'point' : 'address', fixed: () => ({ point: s.named ? s.name : address(s.table, s.address) }), main: ['values'],
    hide: s.named ? ['type', 'order', 'scale', 'offset', 'length', 'unit'] : [], label: 'Write…', labels: { values: 'New value', count: 'Values that follow each other', multiple: 'Always use function 16' },
    hints: { values: s.table === 'coil' ? 'on or off' : s.measure ? `In ${safe(s.measure)}` : s.named ? undefined : 'As the type of the options. Empty type: one register' },
    job: () => jobs.find(j => j.id === wrote[key]), started: j => { wrote[key] = j.id; },
  });
}

function sheet(s, v, job, every, close) {
  const r = reading(v, job, every);
  const key = keyOf(s.unit, s.name);
  const both = `${address(s.table, s.address)} · ${reference(s.table, s.address)}`;
  return detail({ title: safe(s.name), lead: `${s.named ? both + ' · ' : ''}unit ${s.unit}`, close, 'data-detail': s.name }, [
    h('div', { class: 'big' }, v && r.state !== 'none' && r.state !== 'error' ? [valueCell(v, r), s.measure ? h('span', { class: 'measure' }, safe(s.measure)) : null] : h('span', { class: 'quiet' }, r.state === 'error' ? 'no value' : 'not read yet')),
    r.state === 'error' ? [h('div', { class: 'outcome-line' }, [chip('error', 'no value'), h('span', safe(v.error))]), todo(advice({ code: 4, texts: [String(v.error)], serial: state.info.serial }))] : null,
    r.state === 'stale' ? h('div', { class: 'outcome-line' }, [chip('quiet', 'old'), h('span', `Read ${age(state.now - r.seen)} ago. Turn Live on, or read again.`)]) : null,
    r.state === 'good' ? h('p', { class: 'hint num' }, `Read ${age(state.now - r.seen)} ago`) : null,
    v && v.history.some(x => x[1] !== null) ? h(Trend, { history: v.history, end: r.seen, span: 300000, title: 'Last 5 minutes', unit: '', tick: version.value, height: 132 }) : null,
    facts([
      ['Address', both, 'address'],
      ['Type', s.bit !== null && s.bit !== undefined ? `bit ${s.bit} of the register` : `${s.type}${s.length > 1 ? `, ${s.length} registers` : ''}`, 'type'],
      s.length > 1 && s.order ? ['Word order', s.order, 'order'] : null,
      s.scale !== undefined && (s.scale !== 1 || s.offset) ? ['Scale', `× ${s.scale}${s.offset ? ` + ${s.offset}` : ''}`, 'scale'] : null,
      v?.raw ? ['Raw', h('span', { class: 'mono' }, show(v.raw))] : null,
    ], { narrow: true }),
    h('h3', 'Write'),
    write(s, key),
  ]);
}

/** The values of the last read by address, as lines to open. */
function typedValues(j) {
  const rowsOf = j.result.values;
  return h(Grid, { label: 'Values by address', rows: rowsOf, id: x => keyOf(x.unit, x.point), height: Math.min(320, 32 + rowsOf.length * 30), selected: view.at || '',
    open: x => {
      const asked = form('read', 'address');
      Object.assign(form('write', 'address'), { values: '', type: asked.type, order: asked.order, scale: asked.scale, offset: asked.offset, length: asked.length });
      go('device/points');
      Object.assign(view, { at: keyOf(x.unit, x.point), typed: { ...x, name: x.point, writable: x.table === 'hr' || x.table === 'coil' } });
    },
    columns: [
      { key: 'p', title: 'Address', width: 'minmax(120px, 1fr)', mono: true, cell: x => safe(x.point) },
      { key: 'n', title: 'From 1', width: '90px', mono: true, cell: x => reference(x.table, x.address) },
      { key: 'v', title: 'Value', width: 'minmax(140px, 1fr)', right: true, cell: x => (x.error ? h('span', { class: 'fault' }, safe(x.error)) : h('span', { class: 'value' }, [cell(x.value)])) },
      { key: 't', title: 'Type', width: '90px', cell: x => safe(x.type || '') },
      { key: 'r', title: 'Raw', width: 'minmax(120px, 1fr)', mono: true, cell: x => show(x.raw) },
    ] });
}

const byAddress = () => pane({ title: 'Read by address', about: 'address', lead: 'For an address that has no name yet. Reads only. A click on a line opens it, with the write.' }, [
  task('read', { formKey: 'address', main: ['points', 'type', 'order'], label: 'Read', labels: { points: 'Addresses' }, hints: { points: 'Such as hr:100 or 40101. Several with a space between them', type: 'Empty: one register, or one bit' },
    job: () => jobs.find(j => j.id === view.typedJob), started: j => { view.typedJob = j.id; }, result: typedValues }),
]);

const Body = {
  setup() {
    watch(() => state.item, p => { if (p) { view.at = null; form('write', 'point').values = ''; } });
    // The first values, without a click. On a serial line, the person starts each read: another program can use the line.
    onMounted(() => {
      const all = state.info.points;
      if (!state.info.serial && all.length && all.length <= MAX && !liveOn() && !all.some(p => values.has(keyOf(p.unit, p.name)))) again();
    });
    const pick = p => go('device/points', p.name);
    return () => {
      void version.value;
      const all = state.info.points;
      const job = liveJob();
      const on = job && !ended(job);
      const every = millis(state.live);
      const of = p => values.get(keyOf(p.unit, p.name));
      const chosen = state.item && all.find(p => p.name === state.item);
      const typed = !chosen && view.at ? view.typed : null;
      const reads = jobs.find(j => j.id === view.reads);
      const close = () => { if (state.item) go('device/points'); view.at = null; };
      const side = chosen ? sheet({ ...chosen, named: true }, of(chosen), job, every, close) : typed ? sheet(typed, values.get(view.at), null, every, close) : null;
      if (!side) noDetail();
      if (!all.length) {
        return split([
          pane({}, empty('This device has no point map', 'A point map gives a name, a type and a unit of measure to an address. Without one, read the raw registers, or read an address below.',
            [button('Look at the registers', () => go('device/registers'), { kind: 'flat' }), button('Make a point map', () => go('map'))])),
          byAddress(),
        ], side);
      }
      const several = new Set(all.map(p => p.unit)).size > 1;
      return split([
        h('div', { class: 'toolbar' }, [
          h(V.VTextField, { ...bind(view, 'filter'), class: 'filter field', label: 'Filter ( / )', hideDetails: true, clearable: true, 'onClick:clear': () => { view.filter = ''; } }),
          h(V.VSelect, { ...bind(view, 'table'), class: 'field field-small', label: 'Table', items: ['hr', 'ir', 'coil', 'di'], clearable: true, hideDetails: true }),
          h(V.VSpacer),
          h('span', { class: 'hint num', role: 'status' }, `${list.value.length} of ${all.length} points${on && job.poll ? ` · read at ${clock(job.poll.time)}${job.poll.failed ? ` · ${job.poll.failed} without a value` : ''}` : ''}`),
        ]),
        job && ended(job) && ![0, 6, 130, 143].includes(job.code) ? outcome(job) : null,
        reads && ended(reads) && ![0, 6].includes(reads.code) ? outcome(reads) : null,
        list.value.length ? h(Grid, {
          label: 'Points', rows: list.value, id: p => `${p.unit}|${p.name}`, height: 560, open: pick, selected: chosen ? `${chosen.unit}|${chosen.name}` : '',
          columns: [
            { key: 'name', title: 'Point', width: 'minmax(170px, 2fr)', cell: p => safe(p.name), sort: p => p.name },
            { key: 'value', title: 'Value', width: '130px', right: true, cell: p => valueCell(of(p), reading(of(p), job, every)), sort: p => of(p)?.value },
            { key: 'measure', title: 'Unit of measure', width: '115px', cell: p => safe(p.measure || '') },
            side || state.help ? null : { key: 'trend', title: 'Last 2 minutes', width: 'minmax(110px, 1fr)', cell: p => (of(p) ? spark(of(p).history, reading(of(p), job, every).seen) : '') },
            { key: 'age', title: 'Age', width: '80px', right: true, cell: p => { const r = reading(of(p), job, every); return r.state === 'none' ? '' : h('span', { class: r.state === 'stale' ? 'stale' : 'quiet' }, r.state === 'stale' ? `old, ${age(state.now - r.seen)}` : age(state.now - r.seen)); } },
            { key: 'address', title: 'Address', width: '90px', mono: true, cell: p => address(p.table, p.address), sort: p => `${p.table}${String(p.address).padStart(5, '0')}` },
            several ? { key: 'device', title: 'Unit', width: '55px', right: true, cell: p => String(p.unit), sort: p => p.unit } : null,
            side ? null : { key: 'type', title: 'Type', width: '80px', cell: p => (p.bit === null ? p.type : `bit ${p.bit}`), sort: p => p.type },
          ].filter(c => c),
        }) : pane({}, empty('No point with this text', 'Change the filter.', [button('Show all points', () => { view.filter = ''; view.table = null; })])),
        byAddress(),
      ], side);
    };
  },
};

export default { title: 'Points', body: Body, again };
