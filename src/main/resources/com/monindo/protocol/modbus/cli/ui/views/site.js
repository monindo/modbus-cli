// The site: the choice of a site at the start, its devices, the units behind its address, and the site report.
import { connect, ended, forget, go, jobs, last, leave, loadSites, openUnit, run, say, settings, start, state } from '../core.js';
import { moment, safe, show } from '../format.js';
import { bind, button, chip, empty, fieldsOf, form, Grid, note, pane, read, rows, seg, task, term } from '../parts.js';

const { h, reactive, nextTick } = Vue;
const V = Vuetify.components;
/** The lock is in the profile: then the command does not change the file. */
const lockedProfile = () => Boolean(state.info.profile && /site profile/.test(state.info.readOnly || ''));
const failure = j => j.notes.map(n => n.replace(/^modbus: /, '')).join(' ') || 'It failed.';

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

// ---- save what the session has: a new site, a name of a device, the settings

const saving = reactive({ kind: null, name: '', description: '', busy: false, then: null });

/** The address of the open device as arguments, or null when the page cannot write it to a profile. */
function addressArgs() {
  const i = state.info;
  if (i.typed) return i.typed;
  const m = /^(tcp|rtu-tcp|ascii-tcp|rtu-udp):(.+)$/.exec(i.target);
  return i.connected && !i.profile && m ? { [m[1].replace(/-(\w)/g, (_, c) => c.toUpperCase())]: m[2] } : null;
}
export const canSave = () => Boolean(addressArgs());
/** The settings of the session that are not the usual ones. */
function sessionArgs() {
  const { origins, settings: s, unit } = state.info;
  const all = { unit: Number(unit), timeout: s.timeout, retries: s.retries, registerWrites: s.registerWrites };
  return Object.fromEntries(Object.entries(all).filter(([k]) => k === 'unit' || origins[k] !== 'default'));
}

/** Asks for a name and saves the open device with its settings. Then the site is open. */
export function saveAsSite(then = null) { Object.assign(saving, { kind: 'site', name: '', description: '', busy: false, then }); }
/** Asks for the name of the open unit, and writes it to the profile of the site. */
export function addToSite() { Object.assign(saving, { kind: 'device', name: state.info.devices[state.info.unit] || '', busy: false, then: null }); }
/** Shows what the session changes in the profile, then writes it. */
export function saveSettings() { Object.assign(saving, { kind: 'settings', busy: false, then: null }); }

const KEYS = { unit: 'unit', timeout: 'timeout', retries: 'retries', registerWrites: 'register-writes' };
/** The settings of the session that the profile has not: name, value in the file, new value. */
export function unsaved() {
  const { own, settings: s, unit, origins, profile } = state.info;
  if (!profile) return [];
  return Object.entries(KEYS).filter(([k]) => ['session', 'start'].includes(origins[k])).map(([k, name]) => [k, name, own[name] ?? 'not in the file', String(k === 'unit' ? unit : s[k])]).filter(([, , a, b]) => a !== b);
}

const SAVES = {
  site: {
    title: 'Save as a site', button: 'Save', ready: () => saving.name.trim(),
    run: async () => {
      const site = saving.name.trim();
      const j = await run('site add', { ...addressArgs(), ...sessionArgs(), site, description: saving.description.trim() });
      if (j.code !== 0) throw new Error(failure(j));
      if (await settings({ site })) { state.alone = false; say(`${site} is a saved site now.`); return true; }
      return false;
    },
  },
  device: {
    title: 'Add to the site', button: 'Save', ready: () => saving.name.trim(),
    run: async () => {
      const j = await run('site set', { site: state.info.profile, devices: [`${state.info.unit}=${saving.name.trim()}`] });
      if (j.code !== 0) throw new Error(failure(j));
      say(`Unit ${state.info.unit} is ${saving.name.trim()} now.`);
      return true;
    },
  },
  settings: {
    title: 'Save to the site', button: 'Save', ready: () => unsaved().length,
    run: async () => {
      const args = Object.fromEntries(unsaved().map(([k, , , v]) => [k, k === 'unit' || k === 'retries' ? Number(v) : v]));
      const j = await run('site set', { site: state.info.profile, ...args });
      if (j.code !== 0) throw new Error(failure(j));
      await settings({ profile: true });
      say(`The site ${state.info.profile} has these settings now.`);
      return true;
    },
  },
};
async function save() {
  const s = SAVES[saving.kind];
  if (!s.ready() || saving.busy) return;
  saving.busy = true;
  try {
    if (await s.run()) { const then = saving.then; saving.kind = null; then?.(); }
  } catch (e) { say(e.message, true); } finally { saving.busy = false; }
}
const enterSaves = { onKeydown: e => { if (e.key === 'Enter') save(); } };
export const SaveSite = {
  setup: () => () => {
    const s = SAVES[saving.kind];
    const i = state.info;
    return h(V.VDialog, { modelValue: Boolean(s), 'onUpdate:modelValue': v => { if (!v) saving.kind = null; }, width: 500, 'aria-label': s?.title }, () => (s ? h(V.VCard, { 'data-save-site': saving.kind }, () => [
      h('div', { class: 'dialog-head' }, [h('h2', [s.title, term('site')]), h('p', { class: 'lead' }, 'It changes a file of this computer. No device changes.')]),
      h('div', { class: 'dialog-body' }, [
        saving.kind === 'site' ? [
          h(V.VTextField, { ...bind(saving, 'name'), label: 'Name of the site', hint: 'Such as boiler-room', persistentHint: true, autofocus: true, autocomplete: 'off', ...enterSaves }),
          h(V.VTextField, { ...bind(saving, 'description'), label: 'Description', hint: 'One line, at most 200 characters', persistentHint: true, maxlength: 200, autocomplete: 'off', ...enterSaves }),
          h('p', { class: 'hint' }, ['The profile gets the address ', h('span', { class: 'mono' }, safe(i.target)), ', the unit and the settings of this session.']),
        ] : saving.kind === 'device' ? [
          h(V.VTextField, { ...bind(saving, 'name'), label: `Name of unit ${i.unit}`, hint: 'Letters, digits, dot, hyphen and underscore. Such as meter', persistentHint: true, autofocus: true, autocomplete: 'off', ...enterSaves }),
        ] : rows('Changes of the profile', ['Setting', 'In the file', 'New'], unsaved().map(([, name, a, b]) => [name, safe(a), h('strong', safe(b))])),
        saving.kind === 'site' ? null : h('p', { class: 'hint' }, ['File: ', h('span', { class: 'mono' }, safe(i.profileFile || ''))]),
      ]),
      h('div', { class: 'dialog-foot' }, [h(V.VSpacer), button('Cancel', () => { saving.kind = null; }), button(s.button, save, { kind: 'flat', disabled: !s.ready() || saving.busy })]),
    ]) : null));
  },
};

// ---- the choice of a site

/** Whether the page asks for the site: nothing is open, and the person did not say "without a site". */
export const choosing = () => !state.info.connected && !state.info.site && !state.alone && state.sites.sites.length > 0;
const view = reactive({ busy: false, filter: '', writes: false, simulating: false });
const open = async what => {
  if (view.busy) return;
  view.busy = true;
  try { await connect(what); } finally { view.busy = false; }
};
const usual = async site => {
  try {
    const j = await run('site use', site ? { site } : { none: true });
    if (j.code !== 0) throw new Error(failure(j));
    say(site ? `${site} opens at each start now.` : 'The page asks for the site at each start now.');
    loadSites();
  } catch (e) { say(e.message, true); }
};
const addSite = () => { state.preset.addSite = true; go('settings/sites'); };
const found = () => {
  const words = view.filter.toLowerCase().split(/\s+/).filter(x => x);
  return state.sites.sites.filter(s => words.every(w => `${s.name} ${s.description || ''}`.toLowerCase().includes(w)));
};

function chooser() {
  const all = state.sites.sites;
  const list = found();
  return pane({ title: 'Choose a site', about: 'site', lead: 'Nothing is sent before you choose.', 'data-chooser': '', actions: [
    button('Add a site', addSite, { name: 'add' }), button('Work without a site', leave)] }, [
    state.info.problem ? note('warning', safe(state.info.problem)) : null,
    all.length > 8 ? h(V.VTextField, { ...bind(view, 'filter'), class: 'filter field', label: 'Filter ( / )', hideDetails: true, clearable: true, 'onClick:clear': () => { view.filter = ''; } }) : null,
    list.length ? h('ul', { class: 'device-list site-list', 'data-list': 'sites' }, list.map(s => h('li', { key: s.name, class: 'device-line' }, [
      h('div', [h('strong', safe(s.name)), h('span', { class: 'hint' }, s.problem ? safe(s.problem) : safe(s.description || 'No description')), s.opened ? h('span', { class: 'hint num' }, `Last open ${moment(Date.parse(s.opened)).slice(0, 16)}`) : null]),
      s.default ? [chip('quiet', 'at each start'), button('Ask at each start', () => usual(null), { kind: 'text' })] : button('Open this site at each start', () => usual(s.name), { kind: 'text' }),
      button('Open', () => open({ site: s.name }), { kind: s === list[0] ? 'flat' : 'outlined', disabled: view.busy || Boolean(s.problem), 'aria-label': `Open ${safe(s.name)}` }),
    ]))) : empty('No site with this text'),
  ]);
}

// ---- the devices

const enter = () => open({ args: deviceArgs('connect') });
const focus = () => nextTick(() => document.querySelector('[data-operation="connect"] input')?.focus());
const more = d => (d.arguments ? [d.arguments.unit !== undefined ? `unit ${d.arguments.unit}` : null, d.arguments.readOnly ? 'read-only' : null].filter(x => x).join(', ') : 'saved site');

const line = (key, name, text, isOpen, run1) => h('li', { key, class: ['device-line', isOpen && 'device-open'] }, [
  h('div', [h('strong', safe(name)), h('span', { class: 'hint' }, text)]),
  isOpen ? chip('ok', 'open') : null,
  isOpen ? button('Device page', () => go('device'), { kind: 'text', name: 'go' }) : button('Open', run1, { 'aria-label': `Open ${safe(name)}`, disabled: view.busy }),
]);

/** Starts the built-in device on this computer, and opens it. */
async function simulate() {
  view.simulating = true;
  try {
    let j;
    // Another program can have the usual port: a few more are tried.
    for (const port of [1502, 1503, 1504, 1505]) {
      j = await start('sim', { listen: `127.0.0.1:${port}`, allowWrite: view.writes ? ['127.0.0.1'] : [] });
      while (!j.listening && !ended(j)) await new Promise(done => setTimeout(done, 100));
      if (j.listening) break;
    }
    if (!j.listening) throw new Error(failure(j));
    await connect({ args: { tcp: j.listening.where, unit: j.listening.units?.[0] ?? 1 } });
  } catch (e) { say(e.message, true); } finally { view.simulating = false; }
}
const firstStart = () => pane({ title: 'Reach a device', lead: 'The page reaches Modbus devices over TCP, TLS, a serial line or a converter.', 'data-first': '' }, [
  h('p', 'Give the address of a device at the left and press Connect. Or try the page without a device: a simulated boiler room on this computer. It ends with the program.'),
  h(V.VCheckbox, { ...bind(view, 'writes'), label: 'Let it accept writes', hideDetails: true }),
  h('div', { class: 'actions' }, button('Start a simulated device', simulate, { name: 'run', disabled: view.simulating })),
]);

/** The devices of the open site: the units that have a name, and the open one. */
function ofSite() {
  const i = state.info;
  const units = [...new Set([...Object.keys(i.devices).map(Number), i.unit])].sort((a, b) => a - b);
  return pane({ title: i.profile ? `Devices of ${safe(i.profile)}` : 'Open now', lead: i.description ? safe(i.description) : null, 'data-list': 'devices' }, [
    h('ul', { class: 'device-list' }, units.map(u => line(u, i.devices[u] || (i.profile ? `unit ${u}` : i.target), `${safe(i.target)} · unit ${u}`, u === i.unit, () => openUnit(u)))),
    h('div', { class: 'actions' }, [
      i.profile ? lockedProfile() ? null : button(i.devices[i.unit] ? 'Change the name…' : 'Add to the site…', addToSite, { name: 'save', title: `Give unit ${i.unit} a name` }) : canSave() ? button('Save as a site…', () => saveAsSite(), { name: 'save' }) : null,
      button(i.profile ? 'Close the site' : 'Close the device', leave, { name: 'close' }),
    ]),
    i.profile && lockedProfile() ? h('p', { class: 'hint' }, 'The profile of this site is read-only: the page does not change it.') : null,
  ]);
}

function devices() {
  const i = state.info;
  if (choosing()) return chooser();
  return [
    i.problem && !i.connected ? note('warning', safe(i.problem)) : null,
    h('div', { class: 'columns' }, [
      pane({ title: 'Add a device', lead: 'One address is enough. Nothing is sent before you press Connect.', 'data-operation': 'connect' }, [
        deviceFields('connect', { onEnter: enter }),
        h('div', { class: 'actions' }, [button('Connect', enter, { kind: 'flat', name: 'site', disabled: view.busy }), moreButton('connect')]),
        i.site ? h('p', { class: 'hint' }, `A device at another address is not in ${safe(i.site)}: the page then works without this site.`) : null,
      ]),
      h('div', { class: 'stack' }, [
        i.connected ? ofSite() : null,
        !i.connected && !state.sites.sites.length ? firstStart() : null,
        state.sites.sites.length ? pane({ title: 'Saved sites', about: 'site', lead: 'With their devices, their settings and their point map.', 'data-list': 'sites' }, [
          h('ul', { class: 'device-list' }, state.sites.sites.slice(0, 8).map(s => line(s.name, s.name, safe(s.problem || s.description || 'saved site'), i.site === s.name, () => open({ site: s.name })))),
          state.sites.sites.length > 8 ? h('div', { class: 'actions' }, button(`All ${state.sites.sites.length} sites`, () => go('settings/sites'), { kind: 'text', name: 'go' })) : null,
        ]) : null,
        i.recent.length ? pane({ title: 'Last devices', lead: 'This computer keeps the last 8. It connects to none by itself.', 'data-list': 'recent', actions: [button('Forget them', forget, { kind: 'text' })] },
          h('ul', { class: 'device-list' }, i.recent.map((d, n) => line(n, d.name, more(d), false, () => open(d.site ? { site: d.site } : { args: d.arguments }))))) : null,
      ]),
    ]),
  ];
}

// ---- the units behind the address

const units = () => form('scan units').units || '';
const product = id => [id?.vendorName, id?.productName || id?.productCode].filter(x => x).join(' ');

/** One line for each unit that a task found, with what each task knows of it. */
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

const noDevice = text => pane({}, empty('No device is open', text, [button('Devices', () => go('site/devices'), { kind: 'flat' })]));

function table() {
  const i = state.info;
  return h(Grid, { label: 'Units', rows: known(), id: u => u.unit, height: 420, selected: i.unit, columns: [
    { key: 'unit', title: 'Unit', width: '70px', right: true, cell: u => String(u.unit), sort: u => u.unit },
    Object.keys(i.devices).length ? { key: 'name', title: 'Name', width: 'minmax(100px, 1fr)', cell: u => safe(i.devices[u.unit] || ''), sort: u => i.devices[u.unit] } : null,
    { key: 'answer', title: 'Answer', width: '120px', cell: u => safe(u.answer || ''), sort: u => u.answer },
    { key: 'product', title: 'Product', width: 'minmax(160px, 2fr)', cell: u => safe(u.product || ''), sort: u => u.product },
    { key: 'revision', title: 'Revision', width: '110px', cell: u => (u.revision === undefined || u.revision === null ? '' : show(u.revision)) },
    { key: 'readable', title: 'Readable', width: 'minmax(120px, 1fr)', mono: true, cell: u => safe((u.readable || []).join('  ')) },
    { key: 'lost', title: 'Answered', width: '100px', right: true, cell: u => (u.health ? h('span', { class: u.health.answered < u.health.sent && 'fault' }, `${u.health.answered} of ${u.health.sent}`) : ''), sort: u => (u.health ? u.health.sent - u.health.answered : null) },
    { key: 'mean', title: 'Mean', width: '90px', right: true, cell: u => (u.health?.meanMillis === undefined || u.health.meanMillis === null ? '' : `${show(u.health.meanMillis)} ms`), sort: u => u.health?.meanMillis },
    { key: 'problem', title: 'Problem', width: 'minmax(100px, 1fr)', cell: u => safe(u.problem || '') },
    { key: 'go', title: 'Open', hidden: true, width: '110px', cell: u => (u.unit === i.unit ? chip('ok', 'open') : button('Open', e => { e.stopPropagation(); openUnit(u.unit); }, { kind: 'text', size: 'x-small', 'aria-label': `Open unit ${u.unit}` })) },
  ].filter(c => c) });
}

function unitsTab() {
  const i = state.info;
  if (!i.connected) return noDevice('The units are behind the address of a device. Open one first.');
  return [
    pane({ title: `Units behind ${safe(i.target)}`, about: 'unit', lead: i.serial ? 'Each device of a serial line has its own number. A unit that is absent costs one timeout: the line is busy for that time.' : 'A gateway has one unit for each device behind it. A single TCP device has one, and often answers to each number.' }, [
      h('div', { class: 'columns' }, [
        h('div', { class: 'stack' }, [h('h3', 'Find the units'), task('scan units', { main: ['units'], label: 'Find units', icon: 'search', primary: true, hints: { units: 'Such as 1-10, or 1,5,20-30' },
          summary: j => (j.result.units.length ? `${j.result.units.length} ${j.result.units.length === 1 ? 'unit answers' : 'units answer'}.` : ['warning', 'No unit answered. Check the address and the line, or ask for more units.']) })]),
        h('div', { class: 'stack' }, [h('h3', 'Measure the line'), task('audit health', { main: ['count'], hide: ['units'], fixed: () => ({ units: units() }), label: 'Measure the line', hints: { count: 'Empty: 10' },
          summary: j => { const lost = j.result.units.reduce((n, u) => n + u.sent - u.answered, 0); return lost ? ['warning', `${lost} lost ${lost === 1 ? 'answer' : 'answers'}. Check the wiring, the termination and the timeout.`] : `No lost answer on ${j.result.units.length} ${j.result.units.length === 1 ? 'unit' : 'units'}.`; } })]),
      ]),
    ]),
    known().length ? table() : pane({}, empty('No unit found yet', 'Find the units to see which numbers answer behind this address.')),
  ];
}

function reportTab() {
  if (!state.info.connected) return noDevice('The report is about the units behind the address of a device. Open one first.');
  return [
    pane({ title: 'Site report', about: 'unit', lead: 'What each unit behind the address says about itself, as a table and as a report to print. Reads only.' }, [
      task('survey', { main: ['units', 'addresses', 'report'], label: 'Make the site report', icon: 'search', primary: true, labels: { addresses: 'Also look for the readable addresses', to: 'Last address to try', report: 'Make a report to print' }, hints: { units: 'Such as 1-10, or 1,5,20-30' },
        summary: j => `${j.result.units.length} of ${j.result.asked} units answered.${j.result.complete ? '' : ' The address scan stopped at its limit of requests.'}` }),
    ]),
    known().length ? table() : null,
  ];
}

const Body = { props: { tab: String }, setup: p => () => [
  state.gone ? note('warning', `${safe(state.gone)} is not in the open site. Open its site or its address first.`, [button('Close', () => { state.gone = null; }, { kind: 'text' })]) : null,
  p.tab === 'units' ? unitsTab() : p.tab === 'report' ? reportTab() : devices(),
] };

export default {
  title: 'Site', lead: 'The devices of the site, and the units behind an address. Reads only.', tabs: [['devices', 'Devices'], ['units', 'Units'], ['report', 'Site report']], body: Body,
  action: () => (choosing() ? [] : [button('Add a device', () => { go('site/devices'); focus(); }, { kind: 'flat', name: 'add' })]),
};
