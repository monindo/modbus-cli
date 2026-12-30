// The frame of the page: the bar, the rail, the title of a view with its tabs, the help panel, the activity, the
// confirmation of a change and the search.
import brand from './brand.js';
import icons from './icons.js';
import { PAGES, TERMS, advice } from './help.js';
import { backToStart, cancel, connect, deviceId, deviceName, ended, firstLook, go, hashOf, health, jobs, keep, leave, load, openUnit, post, quit, say, settings, state } from './core.js';
import { age, bits, moment, safe } from './format.js';
import { attention, bind, button, chip, closeDetail, copyLine, empty, icon, iconButton, NameDialog, notes, Picker, rows, saves, stateWord, tabs, targetName } from './parts.js';
import changes from './views/changes.js';
import checks from './views/checks.js';
import compare from './views/compare.js';
import device from './views/device.js';
import map from './views/map.js';
import settingsView from './views/settings.js';
import simulate from './views/simulate.js';
import site, { choosing, SaveSite } from './views/site.js';
import watchView from './views/watch.js';

const { createApp, h, computed, onMounted, reactive, ref, watch } = Vue;
const V = Vuetify.components;

const VIEWS = { site, device, watch: watchView, checks, compare, map, simulate, changes, settings: settingsView };
const RAIL = [['Operate', ['site', 'device', 'watch']], ['Engineer', ['checks', 'compare', 'map']], ['This computer', ['simulate', 'changes', 'settings']]];
/** The places of earlier versions of the page: a bookmark still opens them. */
const OLD = { connect: 'site', 'connect/devices': 'site/devices', 'connect/units': 'site/units', points: 'device/points', registers: 'device/registers', diagnostics: 'device/diagnostics',
  'device/compare': 'compare/snapshots', 'map/draft': 'map', 'map/compare': 'compare/maps', servers: 'simulate', 'servers/sim': 'simulate/devices', 'servers/serve': 'simulate/serve', 'servers/gateway': 'simulate/gateway',
  'settings/tls': 'settings/certificates', 'settings/reference': 'settings/commands' };
/** Where the result of an operation shows, when it is not the first tab of its module. */
const PLACE = { 'scan units': 'site/units', 'audit health': 'site/units', survey: 'site/report', connect: 'site/devices', doctor: 'checks/setup', checkout: 'checks/checkout', 'map diff': 'compare/maps',
  sim: 'simulate/devices', serve: 'simulate/serve', 'serve check': 'simulate/serve', 'gateway run': 'simulate/gateway', 'tls cert': 'settings/certificates', describe: 'settings/commands',
  'describe page': 'settings/commands', completion: 'settings/commands', version: 'settings/about' };
const IN = { points: 'device/points', registers: 'device/registers', diagnostics: 'device/diagnostics', conformance: 'device/checks' };
const routeOf = o => PLACE[o.name] || (o.name.startsWith('site ') ? 'settings/sites' : o.name.startsWith('skills ') ? 'settings/agents' : IN[o.view] || o.view);

// ---- theme

const theme = dark => {
  const c = dark ? brand.themes.dark : brand.themes.light;
  return { dark, colors: {
    background: c.background, surface: c.surface, 'surface-variant': c.raised, 'on-surface-variant': c.text, 'surface-light': c.raised, 'surface-bright': c.surface,
    raised: c.raised, line: c.line, text: c.text, quiet: c.muted, 'on-background': c.text, 'on-surface': c.text,
    accent: c.accent, 'on-accent': c['on-accent'], primary: c.accent, 'on-primary': c['on-accent'], secondary: c.accent, 'on-secondary': c['on-accent'],
    good: c.ok, warn: c.warning, bad: c.error, success: c.ok, warning: c.warning, error: c.error, info: c.accent,
  }, variables: { 'medium-emphasis-opacity': 0.9, 'high-emphasis-opacity': 1, 'disabled-opacity': 0.5 } };
};
const Svg = { inheritAttrs: false, props: ['icon', 'tag'], setup: (p, { attrs }) => () => h(V.VSvgIcon, { ...attrs, icon: p.icon, tag: p.tag || 'i' }) };
const alias = { complete: 'good', cancel: 'close', close: 'close', delete: 'close', clear: 'close', success: 'good', info: 'info', warning: 'warning', error: 'bad',
  prev: 'left', next: 'right', checkboxOn: 'checkOn', checkboxOff: 'checkOff', checkboxIndeterminate: 'checkSome', sortAsc: 'up', sortDesc: 'down', expand: 'down',
  collapse: 'up', menu: 'down', subgroup: 'down', dropdown: 'down', radioOn: 'lampOn', radioOff: 'lampOff', edit: 'edit', loading: 'refresh', first: 'left', last: 'right',
  unfold: 'down', file: 'upload', plus: 'add', minus: 'none', treeviewCollapse: 'down', treeviewExpand: 'right' };
const vuetify = Vuetify.createVuetify({
  theme: { cspNonce: document.querySelector('meta[name=csp-nonce]').content, defaultTheme: 'light', themes: { light: theme(false), dark: theme(true) } },
  icons: { defaultSet: 'svg', sets: { svg: { component: Svg } }, aliases: Object.fromEntries(Object.entries(alias).map(([k, v]) => [k, icons[v]])) },
  defaults: { global: { density: 'compact' }, VTextField: { variant: 'outlined', color: 'accent' }, VSelect: { variant: 'outlined', color: 'accent' },
    VTextarea: { variant: 'outlined', color: 'accent' }, VCheckbox: { color: 'accent' }, VSwitch: { color: 'accent', inset: true, hideDetails: true } },
});
function setDark(dark) {
  state.dark = dark;
  vuetify.theme.global.name.value = dark ? 'dark' : 'light';
}
const stored = document.querySelector('meta[name=theme]').content;
setDark(stored ? stored === 'dark' : matchMedia('(prefers-color-scheme: dark)').matches);
const toggleDark = () => {
  setDark(!state.dark);
  keep({ theme: state.dark ? 'dark' : 'light' });
};

// Paper is white: the page prints in the light theme, and then shows the theme of the person again.
addEventListener('beforeprint', () => { vuetify.theme.global.name.value = 'light'; });
addEventListener('afterprint', () => setDark(state.dark));

const name = () => h('span', { class: 'brand' }, [h('span', { class: 'vendor' }, brand.vendor), h('span', { class: 'tool' }, brand.tool)]);

// ---- the views and their tabs

const tabsOf = view => { const t = VIEWS[view]?.tabs; return typeof t === 'function' ? t() : t || []; };
const plain = text => { try { return decodeURIComponent(text); } catch { return ''; } };

/** Reads an address: the view, its tab, the device and the thing in it. */
function placeOf(hash) {
  let parts = hash.replace(/^#?\/?/, '').split('/').map(plain);
  const old = OLD[parts.slice(0, 2).join('/')] || OLD[parts[0]];
  if (old) parts = old.split('/');
  if (parts[0] === 'device' && parts[1]?.includes('~')) return { view: 'device', device: parts[1], tab: parts[2], item: parts.slice(3).join('/') || null };
  return { view: parts[0], tab: parts[1], item: null };
}

let kept = null;
/** Keeps the place in the open site for the next start. */
function remember() {
  clearTimeout(kept);
  if (!state.info.connected || ['settings', 'simulate'].includes(state.view)) return;
  const place = [state.view, tabsOf(state.view).length ? state.tabs[state.view] : null, state.view === 'device' ? state.item : null].filter(x => x).join('/');
  kept = setTimeout(() => { if (place !== state.info.memory.place) { state.info.memory.place = place; keep({ place }); } }, 1500);
}

function open(hash) {
  const p = placeOf(hash);
  if (!VIEWS[p.view]) return;
  if (p.view === 'device' && p.device && p.device !== deviceId()) {
    const at = p.device.lastIndexOf('~');
    const unit = p.device.slice(at + 1);
    if (state.info.connected && p.device.slice(0, at) === state.info.name && /^\d{1,3}$/.test(unit)) {
      // Another unit of the open site: Back, Forward and a bookmark go to it.
      settings({ unit }).then(ok => (ok ? open(hash) : show()));
      return;
    }
    // A link never changes the site: a request could go to the plant of somebody else.
    state.gone = p.device.slice(0, at) + (at < 0 ? '' : `, unit ${unit}`);
    p.view = 'site';
    p.tab = 'devices';
  } else if (p.view !== 'site') state.gone = null;
  state.view = p.view;
  state.item = p.item;
  state.rail = false;
  const list = tabsOf(p.view);
  if (list.length) state.tabs[p.view] = list.some(t => t[0] === p.tab) ? p.tab : state.tabs[p.view] || list[0][0];
  show();
  remember();
}

/** Writes the place to the address and to the title of the browser tab. */
function show() {
  const list = tabsOf(state.view);
  const hash = hashOf(state.view, list.length ? state.tabs[state.view] : null, state.item);
  if (location.hash !== hash) history.replaceState(null, '', hash);
  document.title = `${state.view === 'device' && state.info.connected ? safe(deviceName()) : VIEWS[state.view].title} · ${brand.tool} · ${brand.vendor}`;
}
addEventListener('hashchange', () => { if (state.ready) open(location.hash); });

/** The view on the screen: a view of one device shows the site when no device is open. */
const shown = () => (!state.info.connected && state.view === 'device' ? 'site' : state.view);
const helpKey = () => { const v = shown(); return tabsOf(v).length ? `${v}/${state.tabs[v] || tabsOf(v)[0][0]}` : v; };

// ---- the bar

function setHelp(on) {
  state.help = on;
  state.term = null;
  keep({ help: on });
}
/** Opens the help panel with the note of a term at its top. */
const openTerm = id => { if (!state.help) setHelp(true); state.term = id; };
const narrow = () => state.width < 960;

const told = (label, lines) => () => h('div', { class: 'term-note', role: 'note' }, [h('strong', label), lines.map((x, i) => h('p', { key: i }, x))]);
const lock = () => {
  const i = state.info;
  const [kind, word, title, lines] = i.readOnly ? ['lock', 'read-only', TERMS.lock[0], [`The lock is on: ${safe(i.readOnly)}.`, ...TERMS.lock[1]]] : ['edit', 'changes ask first', TERMS.plan[0], TERMS.plan[1]];
  return h(V.VMenu, { location: 'bottom', closeOnContentClick: false, maxWidth: 380, offset: 4 }, {
    activator: ({ props }) => h('button', { ...props, type: 'button', id: 'lock', 'data-lock': i.readOnly ? 'read-only' : 'asks', class: ['lock-chip', i.readOnly ? 'lock-on' : 'hide-narrow'] }, [icon(kind, { size: 15 }), word]),
    default: told(title, lines),
  });
};

const siteList = reactive({ open: false, filter: '' });
/** The site of the bar: a list of the saved sites, and the ways out of it. */
const siteButton = () => {
  const i = state.info;
  const words = siteList.filter.toLowerCase().split(/\s+/).filter(x => x);
  const list = state.sites.sites.filter(s => words.every(w => `${s.name} ${s.description || ''}`.toLowerCase().includes(w)));
  const act = run => () => { siteList.open = false; run(); };
  return h(V.VMenu, { modelValue: siteList.open, 'onUpdate:modelValue': v => { siteList.open = v; if (v) siteList.filter = ''; }, location: 'bottom', closeOnContentClick: false }, {
    activator: ({ props }) => h('button', { ...props, type: 'button', id: 'site', 'data-site': i.site || '', class: 'place site-button', title: 'Change the site' }, [
      i.site ? h('strong', safe(i.site)) : h('span', { class: 'quiet' }, 'No site'), icon('down', { size: 16 })]),
    default: () => h(V.VCard, { class: 'site-menu' }, () => [
      state.sites.sites.length > 5 ? h(V.VTextField, { ...bind(siteList, 'filter'), class: 'filter', label: 'Filter', autofocus: true, hideDetails: true }) : null,
      list.length ? h(V.VList, { density: 'compact', class: 'menu', 'data-list': 'sites' }, () => list.map(s => h(V.VListItem, { key: s.name, title: safe(s.name), subtitle: s.description ? safe(s.description) : undefined, active: s.name === i.site, disabled: Boolean(s.problem),
        onClick: act(() => { if (s.name !== i.site) connect({ site: s.name }); }) }))) : null,
      h(V.VDivider),
      h(V.VList, { density: 'compact', class: 'menu' }, () => [
        i.start && !i.atStart ? h(V.VListItem, { title: 'Back to the device of the start', onClick: act(backToStart) }) : null,
        h(V.VListItem, { title: 'Add a site', onClick: act(() => { state.preset.addSite = true; go('settings/sites'); }) }),
        h(V.VListItem, { title: 'Work without a site', onClick: act(leave) }),
        h(V.VListItem, { title: 'Manage the sites', onClick: act(() => go('settings/sites')) }),
      ]),
    ]),
  });
};

const KEY = /Mac|iPhone|iPad/.test(navigator.platform) ? '⌘K' : 'Ctrl+K';
const search = () => { find.text = ''; find.at = 0; state.palette = true; };
const bar = () => {
  const i = state.info;
  const running = jobs.filter(j => !ended(j)).length;
  const small = narrow();
  return h('div', { class: 'bar' }, [
    small && i ? iconButton('menu', 'Views', () => { state.rail = !state.rail; }, { id: 'menu', 'aria-expanded': state.rail }) : null,
    name(),
    i ? [siteButton(), h('button', { type: 'button', class: 'place', id: 'current', 'data-device': i.connected ? deviceName() : '', title: i.connected ? 'Open the device' : 'Choose a device', onClick: () => go(i.connected ? 'device' : 'site') }, i.connected ? [
      h('strong', safe(deviceName())), i.profile ? h('span', { class: 'address quiet mono' }, safe(i.target)) : null,
      i.profile && !i.devices[i.unit] ? null : h('span', { class: 'quiet hide-narrow' }, `unit ${i.unit}`), chip(...health.value),
    ] : h('span', { class: 'quiet' }, 'No device'))] : null,
    h(V.VSpacer),
    i ? [
      lock(),
      h(V.VBtn, { variant: state.panel ? 'tonal' : 'text', size: 'small', id: 'activity', icon: small, title: 'What the page did and does', 'aria-label': `Activity${running ? `, ${running} running` : ''}`, 'aria-expanded': state.panel, onClick: () => { state.panel = !state.panel; } }, () => [
        icon('jobs', small ? {} : { start: true }), small ? null : 'Activity', running ? h('span', { class: 'badge num' }, String(running)) : null]),
      h(V.VBtn, { variant: 'text', size: 'small', id: 'search', icon: small, title: `Search (${KEY})`, 'aria-label': 'Search', onClick: search }, () => [icon('search', small ? {} : { start: true }), small ? null : ['Search', h('span', { class: 'key' }, KEY)]]),
      iconButton('help', state.help ? 'Close the help (?)' : 'Help for this view (?)', () => setHelp(!state.help), { id: 'help', 'aria-pressed': state.help, class: state.help ? 'pressed' : undefined }),
    ] : null,
    iconButton(state.dark ? 'light' : 'dark', state.dark ? 'Use the light theme' : 'Use the dark theme', toggleDark, { id: 'theme' }),
    i ? iconButton('quit', 'Quit modbus ui', () => { leaving.value = true; }, { id: 'quit' }) : null,
  ]);
};

const leaving = ref(false);
const taskLines = list => h('ul', { class: 'notes' }, list.map(j => h('li', { key: j.id ?? j.job }, `${j.title}, ${safe(j.site ? `unit ${j.unit} · site ${j.site}` : j.device)}`)));
const backFirst = list => (list.some(j => j.effect === 'LONG_CHANGE') ? h('p', { class: 'notice' }, [icon('warning'), 'The values before are written back first.']) : null);
const quitDialog = () => {
  const running = jobs.filter(j => !ended(j));
  return h(V.VDialog, { modelValue: leaving.value, 'onUpdate:modelValue': v => { leaving.value = v; }, width: 480, 'aria-label': 'Quit modbus ui?' }, () => h(V.VCard, { 'data-quit': '' }, () => [
    h('div', { class: 'dialog-head' }, h('h2', 'Quit modbus ui?')),
    h('div', { class: 'dialog-body' }, running.length ? [h('p', running.length === 1 ? 'This task stops too:' : `These ${running.length} tasks stop too:`), taskLines(running), backFirst(running)]
      : h('p', 'The program stops, and its temporary files are deleted. Save what you want to keep.')),
    h('div', { class: 'dialog-foot' }, [h(V.VSpacer), button('Stay', () => { leaving.value = false; }), button('Quit', () => { leaving.value = false; quit(); }, { kind: 'flat', name: 'quit' })]),
  ]));
};
/** Tasks work on the open device: the site, the device and the settings change only when the person stops them. */
const blockedDialog = () => {
  const b = state.blocked;
  return h(V.VDialog, { modelValue: Boolean(b), 'onUpdate:modelValue': v => { if (!v) b?.done(false); }, width: 480, 'aria-label': 'Stop these tasks?' }, () => (b ? h(V.VCard, { 'data-blocked': '' }, () => [
    h('div', { class: 'dialog-head' }, h('h2', b.tasks.length === 1 ? 'Stop this task and change?' : `Stop these ${b.tasks.length} tasks and change?`)),
    h('div', { class: 'dialog-body' }, [h('p', b.tasks.length === 1 ? 'It works on the open device:' : 'They work on the open device:'), taskLines(b.tasks), backFirst(b.tasks), h('p', { class: 'hint' }, 'A simulated device and served values go on.')]),
    h('div', { class: 'dialog-foot' }, [h(V.VSpacer), button('Cancel', () => b.done(false), { autofocus: true }), button('Stop them and change', () => b.done(true), { kind: 'flat', name: 'stop' })]),
  ]) : null));
};

// ---- the activity: the tasks of the page

const activityView = reactive({ all: false, open: {} });
/** A read that ended well, soon and without a file is a short one. */
const short = j => ended(j) && j.code === 0 && !j.files.length && !j.attention && !j.effect.endsWith('CHANGE');
const foldLine = (j, key, title, content) => {
  const id = key + j.id;
  return h('div', { class: 'fold fold-quiet' }, [
    h('button', { type: 'button', class: 'fold-head', 'aria-expanded': Boolean(activityView.open[id]), onClick: () => { activityView.open[id] = !activityView.open[id]; } }, [icon(activityView.open[id] ? 'down' : 'right', { size: 16 }), title]),
    activityView.open[id] ? content() : null]);
};
const activity = () => {
  const running = jobs.filter(j => !ended(j));
  const list = jobs.filter(j => activityView.all || !short(j)).reverse();
  return h(V.VNavigationDrawer, { modelValue: state.panel, 'onUpdate:modelValue': v => { state.panel = v; }, location: 'right', width: 420, temporary: true, 'data-activity': '', 'aria-label': 'Activity' }, () => (state.panel ? [
    h('div', { class: 'side-head' }, [h('h2', 'Activity'), iconButton('close', 'Close the activity (Esc)', () => { state.panel = false; })]),
    h('div', { class: 'jobs-filter' }, [
      h(V.VCheckbox, { ...bind(activityView, 'all'), label: 'Show the short reads too', hideDetails: true }),
      running.length > 1 ? button('Stop all', () => running.forEach(cancel), { name: 'stop' }) : null]),
    list.length ? h('div', { class: 'jobs-list' }, list.map(j => h('div', { key: j.id, class: 'jobs-item', 'data-operation': j.operation, 'data-state': j.state, 'data-code': j.code ?? '' }, [
      h('div', { class: 'jobs-title' }, [h('strong', j.title), h('span', { class: 'actions' }, [
        ended(j) ? null : button('Stop', () => cancel(j), { kind: 'text', disabled: j.state === 'stopping' }),
        button('Show', () => { go(routeOf({ name: j.operation, view: j.view })); state.panel = false; }, { kind: 'text' })])]),
      j.device ? h('span', { class: 'hint' }, safe(j.site ? `${state.info.profile === j.site && state.info.devices[j.unit] || `unit ${j.unit}`} · site ${j.site}` : `${j.device} · unit ${j.unit}`)) : null,
      h('div', { class: 'outcome-line' }, [chip(...stateWord(j)), h('span', { class: 'hint num' }, ended(j) ? moment(j.started) : age(state.now - j.started))]),
      saves(j),
      foldLine(j, 'line', 'Command line', () => copyLine(j.line)),
      j.notes.length ? foldLine(j, 'log', 'Log', () => notes(j, true)) : null,
    ]))) : empty('No task yet', 'A task that takes time, and each change, shows here.'),
  ] : null));
};

// ---- the help panel

const KINDS = { reads: 'reads only', changes: 'changes the device', 'this computer': 'this computer' };
const termNote = id => {
  const [title, lines, example] = TERMS[id];
  return h('div', { class: 'term-top', 'data-term': id }, [h('div', { class: 'jobs-title' }, [h('strong', title), iconButton('close', 'Close the note', () => { state.term = null; }, { size: 'x-small' })]), lines.map((x, i) => h('p', { key: i }, x)), example ? h('p', ['Example: ', example]) : null]);
};
const helpPanel = () => {
  const key = helpKey();
  const page = PAGES[key] || { see: '', can: [], know: [], fails: [] };
  const view = VIEWS[shown()];
  const tab = tabsOf(shown()).find(t => t[0] === state.tabs[shown()]);
  const fails = advice(null, key);
  const over = state.width < 1280;
  return h(V.VNavigationDrawer, { modelValue: state.help, 'onUpdate:modelValue': v => { if (!v && state.help) setHelp(false); }, location: 'right', width: 340, border: 's', color: 'surface', tag: 'aside', 'aria-label': 'Help', permanent: state.help && !over, temporary: over, scrim: false, 'data-help': key }, () => (!state.help ? null : [
    h('div', { class: 'side-head' }, [h('div', [h('p', { class: 'hint' }, 'Help'), h('h2', [view.title, tab ? ` · ${tab[1]}` : ''])]), iconButton('close', 'Close the help (?)', () => setHelp(false))]),
    h('div', { class: 'help' }, [
      state.term ? termNote(state.term) : null,
      h('h3', 'What you see'), page.see.split(/(?<=\.) /).map(x => h('p', { key: x }, x)),
      page.can.length || state.info.readOnly ? [h('h3', 'What you can do'), state.info.readOnly ? h('p', { class: 'notice' }, [icon('lock'), `No change from this page: ${safe(state.info.readOnly)}.`]) : null,
        h('dl', page.can.map(([what, kind, text]) => h('div', { key: what }, [h('dt', [what, h('span', { class: ['kind', 'kind-' + kind.split(' ')[0]] }, KINDS[kind])]), h('dd', text)])))] : null,
      page.know.length ? [h('h3', 'Good to know'), h('ul', page.know.map(id => h('li', { key: id }, [h('button', { type: 'button', class: 'fold-head', onClick: () => { state.term = id; } }, TERMS[id][0]), ' ', TERMS[id][1][0]])))] : null,
      fails.length ? [h('h3', 'When it fails'), h('ul', fails.map(([what, act], i) => h('li', { key: i }, [h('strong', what), ' ', act])))] : null,
      h('h3', 'Keys'),
      h('dl', { class: 'keys' }, [['/', 'filter the list'], [KEY, 'search'], ['?', 'this help'], ['Esc', 'close a pane or a dialog'], ['↑ ↓ Enter', 'move in a list, open a line']].map(([k, x]) => h('div', { key: k }, [h('dt', k), h('dd', x)]))),
    ]),
  ]));
};

// ---- the confirmation of a change

const answer = reactive({ typed: '', busy: false });
const list = values => (values && values.length ? values.join(' ') : '—');
function side(c, when) {
  const v = c[when + 'Value'];
  const raw = c[when];
  const text = v !== null && v !== undefined ? safe(v) : c.table === 'coil' && raw.length === 1 ? (raw[0] ? 'on' : 'off') : list(raw);
  return [h('div', { class: ['change-value', when === 'after' && 'change-new'] }, text),
    v !== null && v !== undefined ? h('div', { class: 'quiet mono' }, `raw ${list(raw)}`) : null,
    c.service === 'mask-write' && raw.length === 1 ? h('div', { class: 'mono' }, bits(raw[0])) : null];
}
const where = c => [c.point ? safe(c.point) : null, c.table ? `${c.table}:${c.address}` : null].filter(x => x).join(' · ') || safe(c.service);
const asks = c => Object.entries(c.request || {}).map(([k, v]) => `${k} ${safe(v)}`).join(', ');

/** How the person gets the value before, said before the answer. */
const BACK = { write: 'Undo, in Changes.', 'mask-write': 'Undo, in Changes.', restore: 'Undo, in Changes.', undo: 'Undo, in Changes.', checkout: 'the task writes the values before back at its end, and when you stop it.',
  'probe-write': 'the task writes the values before back at its end, and when you stop it.' };
/** The question of the dialog names the action. */
const ASKS = {
  write: n => (n === 1 ? 'Write this value?' : `Write these ${n} values?`), 'mask-write': () => 'Change these bits?', 'file put': () => 'Write this file record?',
  restore: () => 'Write this snapshot back?', undo: () => 'Undo this session?', checkout: () => 'Run this checkout plan?', 'diag control': () => 'Send this control request?',
  raw: () => 'Send this request?', 'probe-write': () => 'Run these write checks?',
};

/** The device and the site of a task, as it started: never those that the page shows now. */
function targetOf(j, changes) {
  const units = [...new Set(changes.map(c => c.unit))];
  const unit = units.length === 1 ? units[0] : null;
  const name = unit !== null && j.site === state.info.profile && state.info.devices[unit];
  return j.site ? `${name || (unit === null ? `${units.length} units` : `unit ${unit}`)} · site ${j.site}` : j.device;
}

const confirm = () => {
  const j = jobs.find(x => x.question);
  const q = j?.question;
  const n = q?.changes.length;
  const ask = q ? (ASKS[j.operation] || (() => `${j.title}?`))(n) : '';
  const reply = async yes => {
    answer.busy = true;
    try {
      await post('/api/jobs/answer', { job: j.id, question: q.id, yes, typed: answer.typed });
      j.question = null;
    } catch (e) {
      say(e.message, true);
    } finally {
      answer.busy = false;
      answer.typed = '';
    }
  };
  const one = q?.changes.length === 1 && q.changes[0].table && q.changes[0].before.length + q.changes[0].after.length > 0;
  return h(V.VDialog, { modelValue: Boolean(q), persistent: true, width: one ? 560 : 860, scrollable: true, 'aria-label': ask }, () => (q ? h(V.VCard, { 'data-confirm': j.operation }, () => [
    h('div', { class: 'dialog-head' }, [h('h2', ask), h('p', ['On ', h('strong', safe(targetOf(j, q.changes)))])]),
    h('div', { class: 'dialog-body' }, [
      one ? [
        h('p', [h('strong', where(q.changes[0])), h('span', { class: 'quiet' }, ` · unit ${q.changes[0].unit}`)]),
        h('div', { class: 'change-one' }, [h('div', [h('div', { class: 'hint' }, 'Value now'), side(q.changes[0], 'before')]), icon('go'), h('div', [h('div', { class: 'hint' }, 'New value'), side(q.changes[0], 'after')])]),
        h('p', { class: 'quiet' }, safe(q.changes[0].summary)),
      ] : [h('p', `${n} ${n === 1 ? 'change' : 'changes'}`),
        rows('Changes', [{ title: '#', right: true }, 'What', { title: 'Unit', right: true }, 'Value now', 'New value', 'Request'], q.changes.map((c, i) =>
          [String(i + 1), where(c), String(c.unit), side(c, 'before'), side(c, 'after'), [safe(c.summary), asks(c) ? h('div', { class: 'quiet mono' }, asks(c)) : null]]))],
      q.typed ? h(V.VTextField, { ...bind(answer, 'typed'), label: `Type ${safe(q.device)} to confirm`, hideDetails: true, autocomplete: 'off' }) : null,
      h('div', { class: 'hint' }, [h('p', `${q.changes.some(c => c.before.length) ? 'Sent only when the values now are still the same. ' : ''}No answer in ${Math.round(q.seconds / 60)} minutes means no.`), h('p', BACK[j.operation] ? `Way back: ${BACK[j.operation]}` : 'No way back.')]),
    ]),
    h('div', { class: 'dialog-foot' }, [h(V.VSpacer),
      button('Cancel', () => reply(false), { id: 'cancel', autofocus: true }),
      button('Send', () => reply(true), { kind: 'flat', name: 'send', id: 'send', disabled: answer.busy || (q.typed && answer.typed !== q.device) }),
    ]),
  ]) : null));
};

// ---- the search

const find = reactive({ text: '', at: 0 });
const inHelp = o => { const [v, k] = routeOf(o).split('/'); return [VIEWS[v].title, k && tabsOf(v).find(x => x[0] === k)?.[1]].filter(x => x).join(' · '); };
const choices = computed(() => {
  if (!state.info) return [];
  const i = state.info;
  const on = i.connected;
  const all = [
    ...state.sites.sites.filter(s => s.name !== i.site && !s.problem).map(s => ({ icon: 'site', text: safe(s.name), more: s.description, kind: 'Site', go: () => connect({ site: s.name }) })),
    ...(on ? Object.entries(i.devices).map(([u, n]) => ({ icon: 'device', text: safe(n), kind: `Device · unit ${u}`, go: () => (Number(u) === i.unit ? go('device') : openUnit(u)) })) : []),
    ...i.recent.filter(d => d.arguments).map(d => ({ icon: 'device', text: safe(d.name), kind: 'Device', go: () => connect({ args: d.arguments }) })),
    ...Object.entries(VIEWS).filter(([k]) => on || k !== 'device').flatMap(([k, v]) => [{ icon: k, text: v.title, kind: 'View', go: () => go(k) },
      ...tabsOf(k).map(t => ({ icon: k, text: t[1], kind: `Tab · ${v.title}`, go: () => go(`${k}/${t[0]}`) }))]),
    ...i.points.map(p => ({ icon: 'points', text: safe(p.name), kind: `Point · ${p.table}:${p.address}`, go: () => go('device/points', p.name) })),
    ...state.operations.filter(o => on || !o.target).map(o => ({ icon: 'go', text: o.title, kind: `Task · ${inHelp(o)}`, go: () => go(routeOf(o)) })),
    { icon: 'add', text: 'Add a device', kind: 'Action', go: () => { state.alone = true; go('site/devices'); } },
    { icon: 'jobs', text: 'Activity', kind: 'Action', go: () => { state.panel = true; } },
    { icon: 'help', text: 'Help', kind: 'Action', go: () => setHelp(true) },
    { icon: 'dark', text: state.dark ? 'Use the light theme' : 'Use the dark theme', kind: 'Action', go: toggleDark },
    ...Object.entries(TERMS).map(([id, t]) => ({ icon: 'info', text: t[0], kind: 'Help', go: () => openTerm(id) })),
  ];
  const text = find.text.trim();
  const w = text.toLowerCase().split(/\s+/).filter(x => x);
  const list = all.filter(x => w.every(t => `${x.text} ${x.more || ''} ${x.kind}`.toLowerCase().includes(t)))
    .sort((a, b) => Number(b.text.toLowerCase().startsWith(text.toLowerCase())) - Number(a.text.toLowerCase().startsWith(text.toLowerCase()))).slice(0, 12);
  if (!list.length && on && /^\d{1,3}$/.test(text) && Number(text) < 256) list.push({ icon: 'device', text: `Open ${text}`, kind: `Unit of ${safe(i.profile || i.target)}`, go: () => openUnit(text) });
  if (!list.length && /^([\w-]+(\.[\w-]+)+|localhost|\[[0-9a-fA-F:]+\])(:\d{1,5})?$/.test(text)) list.push({ icon: 'device', text: `Open ${safe(text)}`, kind: 'Modbus TCP', go: () => connect({ args: { tcp: text } }) });
  return list;
});
const palette = () => h(V.VDialog, { modelValue: state.palette, 'onUpdate:modelValue': v => { state.palette = v; }, width: 600, 'aria-label': 'Search' }, () => h(V.VCard, { 'data-search': '' }, () => h('div', { class: 'dialog-body' }, [
  h(V.VTextField, { modelValue: find.text, 'onUpdate:modelValue': v => { find.text = v || ''; find.at = 0; }, label: 'A site, a device, a point, a view or a word of the help', autofocus: true, hideDetails: true,
    role: 'combobox', 'aria-expanded': true, 'aria-controls': 'palette', 'aria-activedescendant': 'palette-' + find.at,
    onKeydown: e => {
      const n = choices.value.length;
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault();
        find.at = n ? (find.at + (e.key === 'ArrowDown' ? 1 : n - 1)) % n : 0;
        document.getElementById('palette-' + find.at)?.scrollIntoView({ block: 'nearest' });
      }
      if (e.key === 'Enter' && choices.value[find.at]) { state.palette = false; choices.value[find.at].go(); }
    } }),
  h('div', { class: 'palette-list', id: 'palette', role: 'listbox' }, choices.value.length ? choices.value.map((c, i) => h('div', {
    key: i, id: 'palette-' + i, role: 'option', 'aria-selected': i === find.at, class: ['palette-item', i === find.at && 'palette-at'], onClick: () => { state.palette = false; c.go(); },
  }, [icon(c.icon), h('span', c.text), h('span', { class: 'hint' }, c.kind)])) : h('p', { class: 'empty' }, 'Nothing has this text.')),
])));

addEventListener('keydown', e => {
  const typing = e.target.closest?.('input, textarea, select, [contenteditable]');
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k' && state.ready) {
    e.preventDefault();
    if (state.palette) state.palette = false; else search();
  }
  if (!state.ready || e.ctrlKey || e.metaKey || e.altKey) return;
  if (e.key === '/' && !typing) {
    const filter = document.querySelector('.filter input');
    if (filter) { e.preventDefault(); filter.focus(); }
  }
  if (e.key === '?' && !typing) { e.preventDefault(); setHelp(!state.help); }
  if (e.key === 'Escape' && !document.querySelector('.v-overlay--active')) {
    if (state.panel) state.panel = false; else if (state.rail) state.rail = false; else if (closeDetail()) e.preventDefault();
  }
});

// ---- the page

/** The last place in the open site, for a load without an address. */
const placeOfMemory = () => { const [view, tab, ...item] = (state.info.memory.place || 'device/overview').split('/'); return [view, tab, item.join('/')]; };
addEventListener('resize', () => { state.width = innerWidth; });

const startScreen = text => h('div', { class: 'start' }, [h('p', { class: 'start-vendor' }, brand.vendor), h('p', { class: 'start-tool' }, brand.tool), text]);

const App = {
  setup() {
    const message = ref(false);
    watch(() => state.message, () => { message.value = Boolean(state.message); });
    onMounted(async () => {
      await load();
      if (!state.ready) return;
      const place = placeOf(location.hash);
      const known = place.view === 'device' && place.device ? !choosing() || !state.info.connected : VIEWS[place.view];
      open(known ? location.hash : state.info.connected ? hashOf(...placeOfMemory()) : hashOf('site', 'devices'));
      // The device has its unit and its site in the address: a change of them changes the address.
      watch(() => state.info.name + state.info.unit, () => { if (state.view === 'device') { state.item = null; } show(); });
      setTimeout(() => { if (state.ready && !jobs.length) firstLook(); }, 400);
    });
    return () => h(V.VApp, null, () => {
      if (!state.ready) {
        return h(V.VMain, null, () => startScreen(state.failure ? h('p', state.failure) : h('p', { class: 'quiet' }, 'Loading…')));
      }
      if (state.quit) return h(V.VMain, null, () => startScreen(h('p', { role: 'status' }, [h('code', 'modbus ui'), ' is stopped. You can close this tab.'])));
      const at = shown();
      const view = VIEWS[at];
      const list = tabsOf(at);
      const tab = list.length ? state.tabs[at] || list[0][0] : null;
      return [
        h(V.VAppBar, { density: 'default', flat: true, border: 'b', color: 'surface', height: 47 }, () => bar()),
        h(V.VNavigationDrawer, { modelValue: !narrow() || state.rail, 'onUpdate:modelValue': v => { state.rail = v; }, permanent: !narrow(), temporary: narrow(), width: 208, border: 'e', color: 'surface', tag: 'nav', 'aria-label': 'Views' }, {
          default: () => RAIL.map(([title, items]) => [h('div', { class: 'nav-group', id: 'nav-' + title.replaceAll(' ', '-') }, title),
            h(V.VList, { density: 'compact', nav: true, 'aria-labelledby': 'nav-' + title.replaceAll(' ', '-'), class: 'py-0' }, () => items.filter(k => k !== 'device' || state.info.connected).map(k => h(V.VListItem, {
              key: k, class: 'nav-item', active: at === k, prependIcon: icons[k], title: VIEWS[k].title, subtitle: k === 'device' ? safe(deviceName()) : undefined, onClick: () => { state.rail = false; go(k); },
              'aria-current': at === k ? 'page' : undefined, 'data-nav': k,
            })))]),
          append: () => h('div', { class: 'foot' }, [`${brand.vendor} ${brand.tool} ${state.info.versions['modbus-cli']}`, h('br'), brand.licence]),
        }),
        activity(),
        helpPanel(),
        h(V.VMain, null, () => [
          state.online ? null : h('div', { class: 'offline fault', role: 'alert' }, [icon('warning'), state.full
            ? 'The page is open too many times, or its key is not valid any more. Close another one, then load this page again.'
            : 'No connection to the program. The values on this page are old. Look at its terminal: if it stopped, start it again and open the new address.']),
          h('div', { class: 'view', 'data-view': at, 'data-tab': tab || '' }, [
            h('div', { class: 'print-only print-head' }, [name(), state.info.connected ? h('span', safe(`${targetName()} · ${state.info.target}`)) : null]),
            attention(),
            view.head ? h(view.head, { key: 'head' + state.info.name + state.info.unit }) : h('div', { class: 'view-head' }, [h('div', [h('h1', view.title), h('p', { class: 'lead' }, view.lead)]), view.action ? h('div', { class: 'actions' }, view.action()) : null]),
            list.length ? tabs(view.title, list, tab, k => go(`${at}/${k}`)) : null,
            h(view.body, { key: at + (at === 'settings' || at === 'simulate' ? '' : state.info.name + (at === 'device' ? state.info.unit : '')), tab }),
            h('div', { class: 'print-only print-foot' }, `${brand.vendor} ${brand.tool} ${state.info.versions['modbus-cli']} · ${brand.licence} · ${moment(state.now).slice(0, 16)}`),
          ]),
        ]),
        confirm(), palette(), blockedDialog(), quitDialog(), h(Picker), h(NameDialog), h(SaveSite),
        h(V.VSnackbar, { modelValue: message.value, 'onUpdate:modelValue': v => { message.value = v; }, timeout: state.message?.bad ? 9000 : 2500, color: 'surface-variant', location: 'bottom' }, () =>
          h('div', { class: 'notice', role: state.message?.bad ? 'alert' : 'status' }, [icon(state.message?.bad ? 'bad' : 'good'), safe(state.message?.text || '')])),
      ];
    });
  },
};

createApp(App).use(vuetify).mount('#app');
