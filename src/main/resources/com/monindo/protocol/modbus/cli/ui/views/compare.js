// Snapshots of the raw items: take, compare, write back. And the comparison of two point maps.
import { ended, jobs, state } from '../core.js';
import { address, moment, reference, show, safe, size } from '../format.js';
import { begin, button, choose, detail, empty, Grid, icon, known, lockLine, locked, noDetail, outcome, pane, rows, split, stateOf, task } from '../parts.js';

const { h, reactive, watch } = Vue;
const V = Vuetify.components;
const view = reactive({ at: null, other: null, diff: null, restore: null, taking: null });

/** The snapshots that the page has: those that it took, and those that the person uploaded. */
const snapshots = () => known().filter(f => f.name.endsWith('.json') && (!f.job || jobs.find(j => j.id === f.job)?.operation === 'snapshot'));
const taken = f => { const j = f.job && jobs.find(x => x.id === f.job); return j ? moment(j.started) : 'uploaded'; };

function differences(j) {
  const r = j.result;
  if (r.same) return null;
  return h(Grid, { label: 'Differences', rows: r.changes, id: c => `${c.unit}${c.table}${c.address}`, height: 360, columns: [
    { key: 'u', title: 'Unit', width: '60px', right: true, cell: c => String(c.unit), sort: c => c.unit },
    { key: 'a', title: 'From 0', width: '110px', mono: true, cell: c => address(c.table, c.address), sort: c => c.table + String(c.address).padStart(5, '0') },
    { key: 'n', title: 'From 1', width: '90px', mono: true, cell: c => reference(c.table, c.address) },
    { key: 'b', title: 'In the snapshot', right: true, cell: c => show(c.before), sort: c => c.before },
    { key: 'c', title: 'Now', right: true, cell: c => show(c.after), sort: c => c.after },
  ] });
}

function sheet(f, list) {
  const others = list.filter(x => x.id !== f.id);
  const diff = jobs.find(j => j.id === view.diff);
  const restore = jobs.find(j => j.id === view.restore);
  const compare = async args => { const j = await begin('diff', { snapshot: f.id, ...args }); if (j) view.diff = j.id; };
  return detail({ title: safe(f.name), lead: `${taken(f)} · ${size(f.size)}`, close: () => { view.at = null; }, 'data-detail': f.name }, [
    h('h3', 'Compare'),
    h('div', { class: 'stack', 'data-operation': 'diff', 'data-state': stateOf(diff) }, [
      state.info.connected ? h('div', { class: 'actions' }, button('Compare with the device', () => compare({ live: true }), { name: 'compare', disabled: Boolean(diff && !ended(diff)) })) : null,
      others.length ? h('div', { class: 'inline' }, [
        h(V.VSelect, { modelValue: view.other, 'onUpdate:modelValue': v => { view.other = v; }, label: 'Another snapshot', items: others.map(x => ({ title: `${safe(x.name)}, ${taken(x)}`, value: x.id })), hideDetails: true }),
        button('Compare', () => compare({ other: view.other }), { disabled: !view.other }),
      ]) : null,
      diff ? outcome(diff, { summary: j => (j.result.same ? 'Each item is the same.' : ['warning', `${j.result.changes.length} ${j.result.changes.length === 1 ? 'item differs' : 'items differ'}. See Differences, under the snapshots.`]) }) : null,
    ]),
    h('h3', 'Write back'),
    h('div', { class: 'stack', 'data-operation': 'restore', 'data-state': locked('restore') ? 'locked' : stateOf(restore) }, [
      h('p', { class: 'hint' }, 'Writes the coils and holding registers that differ from the snapshot. You see each change first, and type the name of the device.'),
      locked('restore') ? lockLine() : h('div', { class: 'actions' }, button('Write back…', async () => { const j = await begin('restore', { snapshot: f.id }); if (j) view.restore = j.id; }, { kind: 'change', disabled: Boolean(restore && !ended(restore)) })),
      restore ? outcome(restore) : null,
    ]),
    h('h3', 'Keep'),
    h('div', { class: 'actions' }, h(V.VBtn, { href: '/api/files/' + encodeURIComponent(f.id), download: '', variant: 'outlined', size: 'small', class: 'save' }, () => [icon('download', { start: true }), 'Save JSON'])),
    h('p', { class: 'hint' }, 'The snapshots of the page are deleted when the program stops.'),
  ]);
}

const Body = {
  setup() {
    // A new snapshot opens when its file is there.
    watch(() => { const j = jobs.find(x => x.id === view.taking); return j && ended(j) && j.files.length ? j.files.at(-1).id : null; }, id => { if (id) Object.assign(view, { at: id, taking: null }); });
    return draw;
  },
};
function draw() {
  {
    const list = snapshots();
    const chosen = list.find(f => f.id === view.at);
    const side = chosen ? sheet(chosen, list) : null;
    if (!side) noDetail();
    const diff = jobs.find(j => j.id === view.diff);
    return split([
      pane({ title: 'Take a snapshot', about: 'snapshot', lead: 'Reads the raw items of the device into a file, to compare or to write back later. Reads only.' }, [
        task('snapshot', { main: ['ranges'], hide: ['save'], fixed: () => ({ save: true }), label: 'Take a snapshot', icon: 'camera', primary: true, labels: { ranges: 'Ranges' },
          hints: { ranges: state.info.points.length ? 'Such as hr:0-99 coil:0-15. Empty: the points of the map' : 'Such as hr:0-99 coil:0-15' },
          started: j => { view.taking = j.id; }, summary: j => (j.code === 6 ? ['warning', `The snapshot is in ${safe(j.files.at(-1)?.name || 'a file')}, without the items that the device refused.`] : `The snapshot is in ${safe(j.files.at(-1)?.name || 'a file')}.`) }),
      ]),
      pane({ title: 'Snapshots', lead: 'Those of this session, and those that you upload. A click opens one.', 'data-list': 'snapshots', actions: [choose('Upload…', f => { view.at = f.id; }, '.json,application/json')] }, [
        list.length ? h('ul', { class: 'device-list' }, list.map(f => h('li', { key: f.id, class: ['device-line', 'device-pick', view.at === f.id && 'device-open'] }, [
          h('button', { type: 'button', class: 'line-button', 'aria-pressed': view.at === f.id, onClick: () => { view.at = f.id; view.other = null; } }, [h('strong', safe(f.name)), h('span', { class: 'hint' }, `${taken(f)} · ${size(f.size)}`)]),
        ]))) : empty('No snapshot yet', 'Take one before you change the device: then you can see what changed, and go back.'),
      ]),
      diff?.result && !diff.result.same ? pane({ title: 'Differences', lead: 'Each item that is not the same.' }, differences(diff)) : null,
    ], side);
  }
}

function mapDifferences(j) {
  const r = j.result;
  const name = p => safe(typeof p === 'object' ? p.name ?? JSON.stringify(p) : p);
  if (!r.added.length && !r.removed.length && !r.changed.length) return null;
  return rows('Differences', ['Change', 'Point', 'Detail'], [...r.added.map(p => ['Added', name(p), '']), ...r.removed.map(p => ['Removed', name(p), '']), ...r.changed.map(p => ['Changed', name(p), typeof p === 'object' ? safe(JSON.stringify(p)) : ''])]);
}

const mapsTab = () => pane({ title: 'Compare two maps', lead: 'What was added, removed and changed between two CSV files. It sends nothing to a device.' }, [
  task('map diff', { main: ['old', 'new'], label: 'Compare', labels: { old: 'Old map', new: 'New map' }, result: mapDifferences,
    summary: j => { const n = j.result.added.length + j.result.removed.length + j.result.changed.length; return n ? ['warning', `${j.result.added.length} added, ${j.result.removed.length} removed, ${j.result.changed.length} changed.`] : 'The maps are the same.'; } }),
]);
const Page = { props: { tab: String }, setup: p => () => (p.tab === 'maps' ? mapsTab() : h(Body)) };

export default { title: 'Compare', lead: 'What changed: in a device, or between two point maps.', body: Page, tabs: [['snapshots', 'Snapshots'], ['maps', 'Point maps']] };
