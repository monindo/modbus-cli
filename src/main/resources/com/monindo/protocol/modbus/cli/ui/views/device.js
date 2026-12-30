// The device that is open: its title with the health, Live and the actions on the whole device, its tabs, and the
// overview: what it is, how it answers, and what needs attention.
import { go, health, last, leave, openUnit, say, start, state } from '../core.js';
import { age, safe, show } from '../format.js';
import { bind, button, chip, empty, facts, icon, named, note, outcome, pane, stateOf, task, term } from '../parts.js';
import { setupLines } from './checks.js';
import checks from './conformance.js';
import diagnostics from './diagnostics.js';
import points, { EVERY, liveOn, readAt, setEvery, setLive, view as live } from './points.js';
import registers from './registers.js';
import { addToSite, canSave, saveAsSite } from './site.js';

const { h, reactive, ref } = Vue;
const V = Vuetify.components;

const busy = ref(false);
/** Identifies the device and checks the connection. */
async function look() {
  busy.value = true;
  try { await start('identify'); await start('doctor'); } catch (e) { say(e.message, true); } finally { busy.value = false; }
}

const identity = () => {
  const j = last('identify');
  return j?.result && j.result.unit === state.info.unit ? j.result : null;
};
const productOf = id => [id?.vendorName, id?.productName || id?.productCode].filter(x => x).join(' ');

// ---- the title of the device

const unit = reactive({ open: false, value: '' });
async function useUnit() {
  if (!/^\d{1,3}$/.test(unit.value.trim()) || Number(unit.value) > 255) { say('A unit is a number from 0 to 255.', true); return; }
  unit.open = false;
  await openUnit(unit.value.trim());
}
const unitDialog = () => h(V.VDialog, { modelValue: unit.open, 'onUpdate:modelValue': v => { unit.open = v; }, width: 420, 'aria-label': 'Change the unit' }, () => h(V.VCard, { 'data-unit': '' }, () => [
  h('div', { class: 'dialog-head' }, [h('h2', ['Change the unit', term('unit')]), h('p', { class: 'lead' }, 'For this session. To find the units that answer, use Site, Units.')]),
  h('div', { class: 'dialog-body' }, h(V.VTextField, { ...bind(unit, 'value'), label: 'Unit', hint: 'Such as 1. From 0 to 255', persistentHint: true, autofocus: true, inputmode: 'numeric', onKeydown: e => { if (e.key === 'Enter') useUnit(); } })),
  h('div', { class: 'dialog-foot' }, [h(V.VSpacer), button('Cancel', () => { unit.open = false; }), button('Use', useUnit, { kind: 'flat' })]),
]));

const TABS = { overview: null, points, registers, diagnostics, checks };
const tabOf = () => state.tabs.device || 'overview';

const Head = {
  setup: () => () => {
    const i = state.info;
    const id = identity();
    const product = productOf(id?.identification);
    const again = tabOf() === 'overview' ? look : TABS[tabOf()]?.again;
    const on = liveOn();
    const why = !i.points.length ? 'Live follows the points of a map. This device has no map yet.' : tabOf() === 'overview' || tabOf() === 'points' ? null : 'Live follows the points of the map. Turn it on in Overview or Points.';
    const item = (title, name, run, props = {}) => h(V.VListItem, { title, prependIcon: undefined, onClick: run, ...props }, { prepend: () => icon(name) });
    return h('div', { class: 'view-head device-head' }, [
      h('div', [
        h('h1', safe(i.devices[i.unit] || i.name)),
        h('p', { class: 'lead' }, [product ? safe(product) : id ? 'A device without a name' : 'Not identified yet', ` · unit ${i.unit} · `, h('span', { class: 'mono' }, safe(i.target)), i.profile ? ` · site ${safe(i.profile)}` : '']),
      ]),
      h('div', { class: 'actions' }, [
        chip(...health.value),
        !on && readAt() ? [h('span', { class: 'hint num' }, `read ${age(state.now - readAt())} ago`), state.now - readAt() > 30000 ? chip('quiet', 'old') : null] : null,
        h('div', { class: 'live', title: why || (on ? 'The page reads the points of the list at each interval' : 'Read the points of the map at each interval') }, [
          h(V.VSwitch, { modelValue: on, 'onUpdate:modelValue': v => setLive(v), label: 'Live', disabled: live.busy || (Boolean(why) && !on), 'aria-label': 'Live values' }),
          h(V.VSelect, { modelValue: state.live, 'onUpdate:modelValue': setEvery, class: 'every', items: EVERY, hideDetails: true, disabled: on, 'aria-label': 'Interval of Live', variant: 'plain' }),
        ]),
        again ? button('Read again', again, { name: 'refresh', disabled: busy.value || live.busy }) : null,
        h(V.VMenu, { location: 'bottom end' }, {
          activator: ({ props }) => h(V.VBtn, { ...props, variant: 'outlined', size: 'small', 'aria-label': 'More actions on the device' }, () => ['More', icon('down', { size: 16 })]),
          default: () => h(V.VList, { density: 'compact', class: 'menu' }, () => [
            canSave() ? item('Save as a site…', 'save', () => saveAsSite()) : null,
            i.profile && !i.readOnly ? item(i.devices[i.unit] ? 'Change the name…' : 'Add to the site…', 'save', addToSite) : null,
            item('Take a snapshot', 'camera', () => go('compare/snapshots')),
            item('Compare with a snapshot', 'compare', () => go('compare/snapshots')),
            item('Changes sent to this device', 'changes', () => { state.preset.changes = `${i.name} · unit ${i.unit}`; go('changes'); }),
            item('Change the unit…', 'units', () => { Object.assign(unit, { open: true, value: String(i.unit) }); }),
            item('Find the units behind this address', 'search', () => go('site/units')),
            item('Settings of the requests', 'settings', () => go('settings/session')),
            item(i.profile ? 'Close the site' : 'Close the device', 'close', leave),
          ]),
        }),
      ]),
      unitDialog(),
    ]);
  },
};

// ---- the overview

function times(j) {
  const good = j.result.replies.filter(x => x.result === 'ok').map(x => x.millis);
  if (!good.length) return null;
  const most = Math.max(...good);
  return h('div', { class: 'bars', role: 'img', 'aria-label': `Answer times: ${good.map(x => `${x} ms`).join(', ')}` }, j.result.replies.map((x, n) => h('div', {
    key: n, class: ['bar-item', x.result !== 'ok' && 'bar-lost'], title: x.result === 'ok' ? `${x.millis} ms` : safe(x.result), style: { height: `${x.result === 'ok' ? Math.max(8, x.millis / most * 100) : 100}%` },
  })));
}
const speed = j => {
  const r = j.result;
  const good = r.replies.filter(x => x.result === 'ok').map(x => x.millis);
  if (!good.length) return ['error', `0 of ${r.sent} answered.`];
  const mean = good.reduce((a, b) => a + b, 0) / good.length;
  return [r.answered < r.sent ? 'warning' : 'ok', `${r.answered} of ${r.sent} answered, ${mean.toFixed(1)} ms mean, ${Math.min(...good)} to ${Math.max(...good)} ms.`];
};

/** What needs attention, with a link to the place that deals with it. */
function attention() {
  const i = state.info;
  const list = [];
  const [kind, word] = health.value;
  if (kind === 'error') list.push(['error', word === 'refused' ? 'The device refused the connection or each read.' : 'The device gives no answer.', 'See the connection below.', button('Check the setup', () => go('checks/setup'), { kind: 'text', name: 'go' })]);
  if (word === 'some values fail') list.push(['warning', 'Some points give no value.', 'Their address or type does not fit the device.', button('Open Points', () => go('device/points'), { kind: 'text', name: 'go' })]);
  if (!i.points.length) list.push(['info', 'No point map yet.', 'Until the addresses have names, the page shows raw registers only.', [button('Look at the registers', () => go('device/registers'), { kind: 'text', name: 'go' }), button('Make a point map', () => go('map'), { kind: 'text', name: 'go' })]]);
  if (canSave()) list.push(['info', 'This device is not saved.', 'A site keeps its address, its settings and its point map.', button('Save as a site…', () => saveAsSite(), { kind: 'text', name: 'save' })]);
  if (!i.serial && !i.tls) list.push(['warning', ['Modbus TCP has no authentication.', term('open')], 'Each program that reaches the device can write to it.', null]);
  if (i.readOnly) list.push(['lock', ['The read-only lock is on.', term('lock')], 'This page cannot change the device.', null]);
  if (i.serial) list.push(['info', ['A serial line: one request at a time.', term('serial')], 'A scan keeps the line busy.', null]);
  return list;
}

const Overview = {
  setup: () => () => {
    const i = state.info;
    const ij = last('identify');
    const id = identity();
    const doctor = last('doctor');
    const todoList = attention();
    const waits = i.serial && !ij && !doctor;
    return [
      waits ? note('info', 'On a serial line, the page asks nothing by itself: another program can use the line.', [button('Read the device', look, { kind: 'flat', name: 'refresh', disabled: busy.value })]) : null,
      h('div', { class: 'columns' }, [
        pane({ title: 'Identity', lead: 'What the device says about itself.', 'data-operation': 'identify' }, [
          id ? [
            productOf(id.identification) ? null : h('p', { class: 'hint' }, 'The device does not give its name: the functions 43/14 and 17 are optional.'),
            facts([
              ...Object.entries(id.identification || {}).filter(([, v]) => v !== null).map(([k, v]) => [named(k), show(v)]),
              id.serverId ? ['Server id', typeof id.serverId === 'object' ? safe(JSON.stringify(id.serverId)) : show(id.serverId)] : null,
              ['Unit', String(id.unit), 'unit'],
              ['Line', i.serial ? 'Serial line' : i.tls ? 'Modbus/TCP Security' : 'Modbus TCP', i.serial ? 'serial' : i.tls ? null : 'open'],
              ['Points in the map', String(i.points.length), 'map'],
            ]),
          ] : ij ? outcome(ij) : empty('Not identified yet', 'Read the device to see what it is.'),
        ]),
        pane({ title: 'Needs attention', lead: todoList.length ? null : 'Nothing now.' }, todoList.length ? h('ul', { class: 'attention' }, todoList.map(([kind, what, why, actions], n) => h('li', { key: n, class: 'note note-' + kind }, [
          icon({ info: 'info', warning: 'warning', error: 'bad', lock: 'lock' }[kind]), h('div', { class: 'note-body' }, [h('strong', what), ' ', why]), actions ? h('div', { class: 'actions' }, actions) : null,
        ]))) : null),
      ]),
      h('div', { class: 'columns' }, [
        pane({ title: 'Connection', lead: 'The settings, the line, and one read. Each failure says what to do.', 'data-operation': 'doctor', 'data-state': stateOf(doctor) }, [
          doctor?.result ? setupLines(doctor) : doctor ? outcome(doctor) : empty('Not checked yet'),
        ]),
        pane({ title: 'Answer time', lead: 'Times some reads of holding register 0. Reads only.' }, [
          task('ping', { main: ['count'], label: 'Measure', labels: { count: 'Reads' }, hints: { count: 'Empty: 4' }, summary: speed, result: times }),
        ]),
      ]),
    ];
  },
};

const Body = { props: { tab: String }, setup: p => () => (p.tab === 'overview' || !TABS[p.tab] ? h(Overview) : h(TABS[p.tab].body, { key: p.tab })) };

export default {
  title: 'Device', head: Head, body: Body,
  tabs: [['overview', 'Overview'], ['points', 'Points'], ['registers', 'Registers'], ['diagnostics', 'Diagnostics'], ['checks', 'Checks']],
};
