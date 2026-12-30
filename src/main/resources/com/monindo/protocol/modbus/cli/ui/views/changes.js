// What this computer changed, and the way back.
import { ended, jobs, last, start, state, say } from '../core.js';
import { moment, safe, show } from '../format.js';
import { begin, bind, button, chip, detail, empty, Grid, lockLine, noDetail, outcome, pane, rows, split, stateOf, task } from '../parts.js';

const { h, onMounted, reactive, watch } = Vue;
const V = Vuetify.components;
const view = reactive({ session: null, undo: null, device: null });
/** The device of a line: its site or its address, then its unit. */
const deviceOf = e => `${e.site || e.target}${e.unit === undefined || e.unit === null ? '' : ` · unit ${e.unit}`}`;

const look = () => { if (!jobs.some(j => j.operation === 'audit log' && !ended(j))) start('audit log', { last: 200 }).catch(e => say(e.message, true)); };
const target = e => (e.point ? safe(e.point) : e.table ? `${e.table}:${e.address}` : safe(e.service));

/** The changes of one session, and its undo. */
function sheet(entries) {
  const list = entries.filter(e => e.session === view.session);
  const first = list.at(-1);
  const site = first?.site;
  const undo = jobs.find(j => j.id === view.undo);
  return detail({ title: `Session ${safe(view.session.slice(0, 8))}`, lead: `${list.length} ${list.length === 1 ? 'change' : 'changes'} on ${safe(site || first?.target || '')}, from ${safe(first?.via ?? 'the command')}`, close: () => { view.session = null; }, 'data-detail': view.session }, [
    h('p', { class: 'hint mono' }, safe(view.session)),
    rows('Changes of the session', ['Time', 'Target', { title: 'Before', right: true }, { title: 'Sent', right: true }], list.map(e => [moment(Date.parse(e.time)).slice(11), target(e), show(e.before), show(e.sent)])),
    h('h3', 'Undo'),
    h('div', { class: 'stack', 'data-operation': 'undo', 'data-state': stateOf(undo) }, [
      h('p', { class: 'hint' }, 'Writes each item of this session back to its value before. An item that something else changed since stays as it is. You see each change first.'),
      state.info.readOnly ? lockLine() : !state.info.connected || site !== state.info.profile ? h('p', { class: 'locked' }, site ? `Open the site ${safe(site)} to undo this session: an undo uses the same site as the changes.` : 'These changes were sent without a site: undo them with the command line, with the same address.')
        : h('div', { class: 'actions' }, button('Undo this session…', async () => { const j = await begin('undo', { session: view.session }); if (j) view.undo = j.id; }, { kind: 'change', disabled: Boolean(undo && !ended(undo)) })),
      undo ? outcome(undo) : null,
    ]),
  ]);
}

function trail(j, side) {
  const all = j.result.entries.slice().reverse().map((e, i) => ({ ...e, i }));
  const names = [...new Set(all.map(deviceOf))].sort();
  if (view.device && !names.includes(view.device)) names.unshift(view.device);
  const list = view.device ? all.filter(e => deviceOf(e) === view.device) : all;
  const filter = h('div', { class: 'toolbar' }, h(V.VSelect, { ...bind(view, 'device'), class: 'field', label: 'Device', items: names.map(n => ({ title: safe(n), value: n })), clearable: true, hideDetails: true }));
  if (all.length && !list.length) return [filter, empty('No change of this device', 'The list has changes of other devices.')];
  if (!list.length) return empty('No change yet', 'Each change that the command, this page, an agent or a gateway sends is written here first, with the value before.');
  return [filter, h(Grid, { label: 'Audit trail', rows: list, id: e => e.i, height: 520, open: e => { if (e.session) { view.session = e.session; view.undo = null; } }, tone: e => (e.session && e.session === view.session ? 'grid-selected' : null), columns: [
    { key: 'time', title: 'Time', width: side ? '90px' : '160px', cell: e => (side ? moment(Date.parse(e.time)).slice(11) : moment(Date.parse(e.time))), sort: e => e.time },
    { key: 'result', title: 'Result', width: '100px', cell: e => chip(e.result === 'ok' ? 'ok' : 'error', safe(e.result)), sort: e => e.result },
    { key: 'site', title: 'Device', width: 'minmax(90px, 1fr)', cell: e => safe(e.site || e.target), sort: deviceOf },
    { key: 'point', title: 'Target', width: 'minmax(120px, 1.4fr)', cell: target },
    { key: 'before', title: 'Before', width: '85px', right: true, cell: e => show(e.before) },
    { key: 'sent', title: 'Sent', width: '85px', right: true, cell: e => show(e.sent) },
    side ? null : { key: 'unit', title: 'Unit', width: '55px', right: true, cell: e => show(e.unit) },
    side ? null : { key: 'via', title: 'From', width: '80px', cell: e => safe(e.via ?? ''), sort: e => e.via },
    side ? null : { key: 'command', title: 'With', width: '110px', cell: e => safe(e.command), sort: e => e.command },
    side ? null : { key: 'session', title: 'Session', width: '90px', mono: true, cell: e => safe((e.session ?? '').slice(0, 8)), sort: e => e.session },
  ].filter(c => c) })];
}

const Body = {
  setup() {
    onMounted(look);
    const take = d => { if (d) { view.device = d; state.preset.changes = null; } };
    take(state.preset.changes);
    watch(() => state.preset.changes, take);
    watch(() => jobs.filter(j => j.effect.endsWith('CHANGE') && ended(j)).length, look);
    return () => {
      const j = last('audit log');
      const entries = j?.result?.entries || [];
      const side = view.session && entries.some(e => e.session === view.session) ? sheet(entries.slice().reverse()) : null;
      if (!side) noDetail();
      return split([
        pane({ title: 'Audit trail', about: 'undo', lead: 'A click on a change shows its session, with the undo.' }, [
          task('audit log', { row: true, label: 'Read again', icon: 'refresh', labels: { session: 'Only this session', last: 'Newest lines to read' }, summary: x => (x.result.entries.length ? `${x.result.entries.length} changes, the newest first.` : null),
            result: x => trail(x, side) }),
        ]),
      ], side);
    };
  },
};

export default { title: 'Changes', lead: 'Each change that this computer sent to a device, with the value before, and the way back.', body: Body };
