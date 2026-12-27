// The site: the devices that the page knows, the form for another one, and the units behind the open address.
import { connect, ended, firstLook, forget, go, jobs, last, run, say, settings, state } from '../core.js';
import { safe, show } from '../format.js';
import { bind, button, chip, empty, fieldsOf, form, Grid, note, pane, read, seg, task, term } from '../parts.js';

const { h, reactive, nextTick } = Vue;
const V = Vuetify.components;

// ---- the form of a device: one kind of line, then only its fields

const LINES = [['tcp', 'Modbus TCP'], ['tls', 'TCP with TLS'], ['serial', 'Serial line'], ['converter', 'Converter']];
const VIA = [{ value: 'rtuTcp', title: 'RTU over TCP' }, { value: 'asciiTcp', title: 'ASCII over TCP' }, { value: 'rtuUdp', title: 'RTU over UDP' }];
const TARGETS = ['tcp', 'tls', 'serial', 'rtuTcp', 'asciiTcp', 'rtuUdp'];
const SERIAL = ['mode', 'baud', 'parity', 'dataBits', 'stopBits', 'halfDuplex'];
const chosen = reactive({});
const lineOf = (name, key) => chosen[name + key] || (chosen[name + key] = reactive({ line: 'tcp', via: 'rtuTcp', more: false }));

/** The arguments of the form of a device: one address only, and nothing of another kind of line. */
export function deviceArgs(name, key = '') {
  const c = lineOf(name, key);
  const target = c.line === 'converter' ? c.via : c.line;
  const drop = TARGETS.filter(t => t !== target).concat(c.line === 'serial' ? [] : SERIAL, c.line === 'tls' ? [] : ['certificates']);
  return Object.fromEntries(Object.entries(read(name, {}, key)).filter(([k]) => !drop.includes(k)));
}

/** The fields of a device, for the form "Add a device" and for a new site. */
export function deviceFields(name, { onEnter, key = '' } = {}) {
  const c = lineOf(name, key);
  const options = { onEnter, key };
  const address = (arg, hint) => fieldsOf(name, [arg, 'unit'], { ...options, labels: { [arg]: arg === 'serial' ? 'Serial port' : 'Address' }, hints: { [arg]: hint, unit: 'Often 1. Empty: 1' } });
  return [
    seg('Kind of line', LINES, c.line, k => { c.line = k; }),
    c.line === 'tcp' ? address('tcp', 'Such as 192.0.2.10, or 192.0.2.10:502') : null,
    c.line === 'tls' ? [address('tls', 'Such as 192.0.2.10:802'), fieldsOf(name, ['certificates'], options)] : null,
    c.line === 'serial' ? [address('serial', 'Such as COM3 or /dev/ttyUSB0'), fieldsOf(name, SERIAL, { ...options, hints: { baud: 'Such as 9600 or 19200', parity: 'Empty: even' } })] : null,
    c.line === 'converter' ? [
      h('div', { class: 'fields' }, h('div', { class: 'field' }, h(V.VSelect, { ...bind(c, 'via'), label: 'The converter speaks', items: VIA, hideDetails: true }))),
      address(c.via, 'The address of the converter, such as 192.0.2.20:4001'),
    ] : null,
    fieldsOf(name, ['readOnly'], options),
    c.more ? fieldsOf(name, ['timeout', 'retries', 'registerWrites'], { ...options, more: true, hints: { timeout: 'Such as 2s. Empty: 1s', registerWrites: 'Empty: both' } }) : null,
  ];
}
export const moreButton = (name, key = '') => {
  const c = lineOf(name, key);
  return button('More options', () => { c.more = !c.more; }, { kind: 'text', color: 'accent', name: c.more ? 'up' : 'down', 'aria-expanded': c.more });
};

// ---- save the open device as a site, asked in place

const saving = reactive({ open: false, name: '', busy: false, then: null });
/** Asks for a name and saves the device that the person typed. Then the site is open. */
export function saveAsSite(then = null) {
  Object.assign(saving, { open: true, name: '', busy: false, then });
}
async function save() {
  const site = saving.name.trim();
  if (!site || saving.busy) return;
  saving.busy = true;
  try {
    const j = await run('site add', { ...state.info.typed, site });
    if (j.code !== 0) { say(j.notes.map(n => n.replace(/^modbus: /, '')).join(' ') || 'The site was not saved.', true); return; }
    if (!await settings({ site })) return;
    saving.open = false;
    say(`${site} is a saved site now.`);
    saving.then?.();
  } catch (e) { say(e.message, true); } finally { saving.busy = false; }
}
export const SaveSite = {
  setup: () => () => h(V.VDialog, { modelValue: saving.open, 'onUpdate:modelValue': v => { saving.open = v; }, width: 460, 'aria-label': 'Save as a site' }, () => h(V.VCard, { 'data-save-site': '' }, () => [
    h('div', { class: 'dialog-head' }, [h('h2', ['Save as a site', term('site')]), h('p', { class: 'lead' }, 'The site keeps the address and the settings of this device, and later its point map.')]),
    h('div', { class: 'dialog-body' }, h(V.VTextField, { ...bind(saving, 'name'), label: 'Name of the site', hint: 'Such as boiler-room', persistentHint: true, autofocus: true, autocomplete: 'off', onKeydown: e => { if (e.key === 'Enter') save(); } })),
    h('div', { class: 'dialog-foot' }, [h(V.VSpacer), button('Cancel', () => { saving.open = false; }), button('Save', save, { kind: 'flat', disabled: !saving.name.trim() || saving.busy })]),
  ])),
};

// ---- the devices

const view = reactive({ busy: false });
const open = async what => {
  if (view.busy) return;
  view.busy = true;
  try { await connect(what); } finally { view.busy = false; }
};
const enter = () => open({ args: deviceArgs('connect') });
const focus = () => nextTick(() => document.querySelector('[data-operation="connect"] input')?.focus());

/** What a list of devices shows of one that was typed. */
const more = d => (d.arguments ? [d.arguments.unit !== undefined ? `unit ${d.arguments.unit}` : null, d.arguments.readOnly ? 'read-only' : null].filter(x => x).join(', ') : 'saved site');

const line = (key, name, text, isOpen, go1) => h('li', { key, class: ['device-line', isOpen && 'device-open'] }, [
  h('div', [h('strong', safe(name)), h('span', { class: 'hint' }, text)]),
  isOpen ? chip('ok', 'open') : null,
  isOpen ? button('Device page', () => go('device'), { kind: 'text', name: 'go' }) : button('Open', go1, { 'aria-label': `Open ${safe(name)}`, disabled: view.busy }),
]);

function devices() {
  const i = state.info;
  return [
    i.problem && !i.connected ? note('warning', safe(i.problem)) : null,
    !i.connected && !i.sites.length && !i.recent.length ? note('tip', [h('strong', 'Start here. '), 'Give the address of a device at the left and press Connect. The page then identifies it and shows what it can read. Nothing is written to a device without your answer.']) : null,
    h('div', { class: 'columns' }, [
      pane({ title: 'Add a device', lead: 'One address is enough. Nothing is sent before you press Connect.', 'data-operation': 'connect' }, [
        deviceFields('connect', { onEnter: enter }),
        h('div', { class: 'actions' }, [button('Connect', enter, { kind: 'flat', name: 'connect', disabled: view.busy }), moreButton('connect')]),
      ]),
      h('div', { class: 'stack' }, [
        i.connected && !(i.profile && i.sites.includes(i.profile)) ? pane({ title: 'Open now', 'data-list': 'open' }, [
          h('ul', { class: 'device-list' }, line('open', i.name, `${safe(i.target)} · unit ${i.unit}${i.profile ? ' · saved site' : ''}`, true)),
          h('div', { class: 'actions' }, [
            i.typed ? button('Save as a site…', () => saveAsSite(), { name: 'save' }) : null,
            i.start ? null : button('Close the device', () => settings({ site: null }), { name: 'close' }),
          ]),
        ]) : null,
        pane({ title: 'Saved sites', about: 'site', lead: 'With their settings and point map.', 'data-list': 'sites' }, [
          i.sites.length ? h('ul', { class: 'device-list' }, i.sites.map(s => { const on = i.connected && i.profile === s && !i.typed; return line(s, s, on ? `${safe(i.target)} · unit ${i.unit}` : 'saved site', on, () => open({ site: s })); }))
            : empty('No site yet', 'Connect to a device, then save it as a site.'),
        ]),
        pane({ title: 'Last devices', lead: 'This computer keeps the last 8. It connects to none by itself.', 'data-list': 'recent', actions: i.recent.length ? [button('Forget them', forget, { kind: 'text' })] : null }, [
          i.recent.length ? h('ul', { class: 'device-list' }, i.recent.map((d, n) => line(n, d.name, more(d), false, () => open(d.site ? { site: d.site } : { args: d.arguments }))))
            : empty('No device yet'),
        ]),
      ]),
    ]),
  ];
}

// ---- the units behind the address

const units = () => form('scan units').units || '';
const product = id => [id?.vendorName, id?.productName || id?.productCode].filter(x => x).join(' ');

/** One line for each unit that a job found, with what each job knows of it. */
function known() {
  const all = new Map();
  const of = n => all.get(n) || all.set(n, { unit: n }).get(n);
  for (const u of last('scan units')?.result?.units || []) of(u.unit).answer = u.answer;
  for (const u of last('survey')?.result?.units || []) Object.assign(of(u.unit), { answer: u.answer, product: product(u.identification), revision: u.identification?.revision, readable: u.readable, problem: u.problem });
  for (const u of last('audit health')?.result?.units || []) Object.assign(of(u.unit), { health: u, problem: u.problem || all.get(u.unit)?.problem });
  for (const j of jobs) {
    if (j.operation === 'identify' && j.device === state.info.name && ended(j) && j.result?.identification && all.has(j.result.unit)) {
      Object.assign(of(j.result.unit), { product: product(j.result.identification) || of(j.result.unit).product, revision: j.result.identification.revision ?? of(j.result.unit).revision });
    }
  }
  return [...all.values()].sort((a, b) => a.unit - b.unit);
}

async function use(unit) {
  if (!await settings({ unit: String(unit) })) return;
  go('device/overview');
  firstLook();
}

function unitsTab() {
  const i = state.info;
  if (!i.connected) return pane({}, empty('No device is open', 'The units are behind the address of a device. Open one first.', [button('Devices', () => go('connect/devices'), { kind: 'flat' })]));
  const list = known();
  const shared = () => ({ units: units() });
  return [
    pane({ title: `Units behind ${safe(i.target)}`, about: 'unit', lead: i.serial ? 'Each device of a serial line has its own number. A unit that is absent costs one timeout: the line is busy for that time.' : 'A gateway has one unit for each device behind it. A single TCP device has one, and often answers to each number.' }, [
      h('div', { class: 'columns columns-3' }, [
        h('div', { class: 'stack' }, [h('h3', '1. Find the units'), task('scan units', { main: ['units'], label: 'Find units', icon: 'search', primary: true, hints: { units: 'Such as 1-10, or 1,5,20-30' },
          summary: j => (j.result.units.length ? `${j.result.units.length} ${j.result.units.length === 1 ? 'unit answers' : 'units answer'}.` : ['warning', 'No unit answered. Check the address and the line, or ask for more units.']) })]),
        h('div', { class: 'stack' }, [h('h3', '2. Identify them'), task('survey', { main: ['addresses', 'report'], hide: ['units'], fixed: shared, label: 'Identify them', labels: { addresses: 'Also look for the readable addresses', to: 'Last address to try', report: 'Make a report' },
          summary: j => `${j.result.units.length} of ${j.result.asked} units answered.${j.result.complete ? '' : ' The address scan stopped at its limit of requests.'}` })]),
        h('div', { class: 'stack' }, [h('h3', '3. Measure the line'), task('audit health', { main: ['count'], hide: ['units'], fixed: shared, label: 'Measure the line', hints: { count: 'Empty: 10' },
          summary: j => { const lost = j.result.units.reduce((n, u) => n + u.sent - u.answered, 0); return lost ? ['warning', `${lost} lost ${lost === 1 ? 'answer' : 'answers'}. Check the wiring, the termination and the timeout.`] : `No lost answer on ${j.result.units.length} ${j.result.units.length === 1 ? 'unit' : 'units'}.`; } })]),
      ]),
    ]),
    list.length ? h(Grid, { label: 'Units', rows: list, id: u => u.unit, height: 420, selected: i.unit, columns: [
      { key: 'unit', title: 'Unit', width: '70px', right: true, cell: u => String(u.unit), sort: u => u.unit },
      { key: 'answer', title: 'Answer', width: '120px', cell: u => safe(u.answer || ''), sort: u => u.answer },
      { key: 'product', title: 'Product', width: 'minmax(160px, 2fr)', cell: u => safe(u.product || ''), sort: u => u.product },
      { key: 'revision', title: 'Revision', width: '110px', cell: u => (u.revision === undefined || u.revision === null ? '' : show(u.revision)) },
      { key: 'readable', title: 'Readable', width: 'minmax(120px, 1fr)', mono: true, cell: u => safe((u.readable || []).join('  ')) },
      { key: 'lost', title: 'Answered', width: '100px', right: true, cell: u => (u.health ? h('span', { class: u.health.answered < u.health.sent && 'fault' }, `${u.health.answered} of ${u.health.sent}`) : ''), sort: u => (u.health ? u.health.sent - u.health.answered : null) },
      { key: 'mean', title: 'Mean', width: '90px', right: true, cell: u => (u.health?.meanMillis === undefined || u.health.meanMillis === null ? '' : `${show(u.health.meanMillis)} ms`), sort: u => u.health?.meanMillis },
      { key: 'problem', title: 'Problem', width: 'minmax(100px, 1fr)', cell: u => safe(u.problem || '') },
      { key: 'go', title: 'Open', hidden: true, width: '110px', cell: u => (u.unit === i.unit ? chip('ok', 'open') : button('Open', e => { e.stopPropagation(); use(u.unit); }, { kind: 'text', size: 'x-small', 'aria-label': `Open unit ${u.unit}` })) },
    ] }) : pane({}, empty('No unit found yet', 'Find the units to see which numbers answer behind this address.')),
  ];
}

const Body = { props: { tab: String }, setup: p => () => (p.tab === 'units' ? unitsTab() : devices()) };

export default {
  title: 'Site', lead: 'The devices that the page knows, and the units behind an address. Reads only.', tabs: [['devices', 'Devices'], ['units', 'Units']], body: Body,
  action: () => [button('Add a device', () => { go('connect/devices'); focus(); }, { kind: 'flat', name: 'add' })],
};
