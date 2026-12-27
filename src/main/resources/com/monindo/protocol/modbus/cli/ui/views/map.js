// The point map: a draft that a person checks and gives to the site, and the comparison of two maps.
import { run, say, start, state, upload } from '../core.js';
import { safe } from '../format.js';
import { askName, bind, button, chip, empty, Grid, pane, rows, task } from '../parts.js';
import { saveAsSite } from './connect.js';

const { h, reactive, computed } = Vue;
const V = Vuetify.components;
const HEAD = 'name,unit,address,type,length,order,scale,offset,measure,bit';
const draft = reactive({ text: '', from: null, edit: false, result: null, checked: null, busy: false, used: null });

const quote = v => (v === null || v === undefined ? '' : /[",\n]/.test(String(v)) ? `"${String(v).replaceAll('"', '""')}"` : String(v));

/** Adds a point to the draft. */
export function addLine(p) {
  if (!draft.text.trim()) draft.text = HEAD + '\n';
  const heads = split(draft.text.split('\n')[0]).map(x => x.trim());
  draft.text = `${draft.text.trimEnd()}\n${heads.map(k => quote(p[k])).join(',')}\n`;
}

/** The cells of one line of a CSV file, for the screen only: the command reads the file itself. */
function split(line) {
  const out = [];
  let cell = '';
  let inside = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (inside && c === '"' && line[i + 1] === '"') { cell += '"'; i++; } else if (c === '"') inside = !inside;
    else if (c === ',' && !inside) { out.push(cell); cell = ''; } else if (c !== '\r') cell += c;
  }
  return out.concat([cell]);
}

async function work(job) {
  draft.busy = true;
  try { await job(); } catch (e) { say(e.message, true); } finally { draft.busy = false; }
}
const load = () => work(async () => {
  const j = await run('map export', { save: false });
  if (j.code !== 0) throw new Error(j.notes[0]?.replace(/^modbus: /, '') || 'The site has no map.');
  Object.assign(draft, { text: j.result.text.replaceAll('\r', ''), from: `the map of ${state.info.name}`, result: null });
});
const check = () => work(async () => {
  const text = draft.text;
  const f = await upload('points.csv', text);
  const j = await run('map check', { file: f.id });
  if (!j.result) throw new Error(j.notes[0] || 'The check failed.');
  Object.assign(draft, { result: j.result, checked: text });
});
/** Saves the map of the site as a file of the person. */
const keep = () => work(async () => {
  const j = await run('map export', { save: true });
  const f = j.files.at(-1);
  if (j.code !== 0 || !f) throw new Error(j.notes[0]?.replace(/^modbus: /, '') || 'The site has no map.');
  const a = document.createElement('a');
  a.href = '/api/files/' + encodeURIComponent(f.id);
  a.download = '';
  a.click();
});
const put = () => askName(state.info.profile, 'Use the draft for the site', () => work(async () => {
  const f = await upload('points.csv', draft.text);
  const j = await run('map import', { file: f.id });
  if (j.code !== 0) throw new Error(j.notes.map(n => n.replace(/^modbus: /, '')).join(' ') || 'The map was not used.');
  draft.used = `${j.result.points} points are now the map of ${j.result.site}.`;
  say(draft.used);
}), state.info.points.length ? `${state.info.profile} has a map of ${state.info.points.length} points now. The draft replaces it.` : `${state.info.profile} has no map yet.`);
/** A device that the person typed has no place for a map: the page asks for a site name first. */
const use = () => (state.info.profile ? put() : saveAsSite(put));

const lines = computed(() => {
  const all = draft.text.split('\n');
  const current = draft.result && draft.checked === draft.text ? draft.result : null;
  const problems = new Map();
  for (const [kind, list] of [['error', current?.errors], ['warning', current?.warnings]]) {
    for (const p of list || []) if (p.line) problems.set(p.line, (problems.get(p.line) || []).concat([{ kind, text: p.message }]));
  }
  return all.slice(1).map((t, i) => ({ line: i + 2, cells: split(t), blank: !t.trim(), problems: problems.get(i + 2) || [] })).filter(x => !x.blank || x.problems.length);
});

function table() {
  const heads = split(draft.text.split('\n')[0]).map(x => x.trim());
  return h(Grid, { label: 'Lines of the map', rows: lines.value, id: x => x.line, height: 480, tone: x => (x.problems.some(p => p.kind === 'error') ? 'fault' : null), columns: [
    { key: 'line', title: 'Line', width: '60px', right: true, cell: x => String(x.line), sort: x => x.line },
    { key: 'problem', title: 'Problem', width: 'minmax(180px, 2fr)', cell: x => x.problems.map(p => chip(p.kind, safe(p.text))), sort: x => (x.problems.length ? 0 : 1) },
    ...heads.map((t, i) => ({ key: 'c' + i, title: safe(t), width: t === 'name' ? 'minmax(140px, 1.5fr)' : '90px', cell: x => safe(x.cells[i] ?? ''), sort: x => (Number.isNaN(Number(x.cells[i])) ? x.cells[i] : Number(x.cells[i])) })),
  ] });
}

const openFile = () => button('Open a file…', () => {
  const input = document.createElement('input');
  input.type = 'file';
  input.accept = '.csv,text/csv';
  input.addEventListener('change', () => work(async () => {
    const f = input.files[0];
    if (f.size > 8 << 20) throw new Error('The file is over 8 MiB.');
    Object.assign(draft, { text: (await f.text()).replaceAll('\r\n', '\n'), from: f.name, result: null });
  }));
  input.click();
}, { name: 'upload' });

function draftTab() {
  const i = state.info;
  const current = draft.result && draft.checked === draft.text ? draft.result : null;
  const free = [...(current?.errors || []), ...(current?.warnings || [])].filter(p => !p.line);
  const ready = current && !current.errors.length;
  return [
    pane({ title: 'Draft', about: 'map', 'data-operation': 'map check',
      lead: draft.text ? `${lines.value.length} lines${draft.from ? `, from ${safe(draft.from)}` : ''}. The draft is in this page only, until you use it for the site.` : 'Nothing changes on this computer until you use the draft for the site.' }, [
      h('div', { class: 'toolbar' }, [
        i.profile && i.points.length ? button('Open the map of the site', load, { name: 'map', disabled: draft.busy }) : null, openFile(),
        draft.text ? button(draft.edit ? 'Show as a table' : 'Edit as text', () => { draft.edit = !draft.edit; }, { name: 'edit' }) : null,
        h(V.VSpacer),
        draft.text ? button('Check', check, { kind: ready ? 'outlined' : 'flat', name: 'checks', disabled: draft.busy }) : null,
        draft.text && i.connected ? button(i.profile ? `Use for ${safe(i.profile)}…` : 'Use for the site…', use, { kind: ready ? 'flat' : 'outlined', name: 'save', disabled: draft.busy || !ready, title: ready ? undefined : 'Check the draft first' }) : null,
      ]),
      current ? h('div', { class: 'outcome-line', role: 'status' }, current.errors.length ? [chip('error', 'error'), `${current.errors.length} errors and ${current.warnings.length} warnings. Each one is at its line.`]
        : current.warnings.length ? [chip('warning', 'warning'), `${current.points} points, ${current.warnings.length} warnings. You can use the draft.`] : [chip('ok', 'ok'), `${current.points} points, no problem.`]) : null,
      draft.used && current ? h('p', { class: 'hint' }, draft.used) : null,
      free.length ? h('ul', { class: 'notes' }, free.map((p, n) => h('li', { key: n }, safe(p.message ?? p)))) : null,
      draft.text && !i.connected ? h('p', { class: 'hint' }, 'To use the draft, open the device or the site that it is for.') : null,
      draft.edit ? h(V.VTextarea, { ...bind(draft, 'text'), class: 'source', label: 'CSV', rows: 18, spellcheck: false, hint: 'One line for each point. Only name and address are needed, such as: pump-speed,,hr:100', persistentHint: true })
        : draft.text ? table() : empty('No draft yet', 'A point map gives a name, a type and a unit of measure to an address. Start from the map of the site, from a CSV file, or from the device: select a register in Registers and press "Add to the map".',
          [button('Start an empty map', () => { draft.text = HEAD + '\n'; draft.edit = true; }, { kind: 'flat' }), i.connected ? button('Look at the registers', () => { location.hash = 'device/registers'; }) : null]),
    ]),
    i.profile && i.points.length ? pane({ title: `The map of ${safe(i.profile)}`, lead: `${i.points.length} points. The page shows them in Points.`, 'data-operation': 'map export' }, h('div', { class: 'actions' }, button('Save CSV', keep, { name: 'download', disabled: draft.busy }))) : null,
  ];
}

function differences(j) {
  const r = j.result;
  const name = p => safe(typeof p === 'object' ? p.name ?? JSON.stringify(p) : p);
  if (!r.added.length && !r.removed.length && !r.changed.length) return null;
  return rows('Differences', ['Change', 'Point', 'Detail'], [...r.added.map(p => ['Added', name(p), '']), ...r.removed.map(p => ['Removed', name(p), '']), ...r.changed.map(p => ['Changed', name(p), typeof p === 'object' ? safe(JSON.stringify(p)) : ''])]);
}

const compareTab = () => pane({ title: 'Compare two maps', lead: 'What was added, removed and changed between two CSV files. It sends nothing to a device.' }, [
  task('map diff', { main: ['old', 'new'], label: 'Compare', labels: { old: 'Old map', new: 'New map' }, result: differences,
    summary: j => { const n = j.result.added.length + j.result.removed.length + j.result.changed.length; return n ? ['warning', `${j.result.added.length} added, ${j.result.removed.length} removed, ${j.result.changed.length} changed.`] : 'The maps are the same.'; } }),
]);
void start;
void 'map import';

const Body = { props: { tab: String }, setup: p => () => (p.tab === 'compare' ? compareTab() : draftTab()) };

export default { title: 'Point map', lead: 'Names, types and units of measure for the addresses of a device. Changes files of this computer only.', tabs: [['draft', 'Draft'], ['compare', 'Compare two maps']], body: Body };
