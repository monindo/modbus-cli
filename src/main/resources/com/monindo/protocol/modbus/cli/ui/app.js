// The frame of the page: the bar, the rail, the title of a view with its tabs, the help panel, the activity, the
// confirmation of a change and the search.
import brand from './brand.js';
import icons from './icons.js';
import { PAGES, TERMS, advice } from './help.js';
import { ended, firstLook, go, health, jobs, load, post, quit, say, settings, state } from './core.js';
import { bits, moment, safe } from './format.js';
import { bind, button, chip, closeDetail, icon, iconButton, NameDialog, outcome, Picker, rows, saves, tabs, empty } from './parts.js';
import changes from './views/changes.js';
import connect, { SaveSite } from './views/connect.js';
import device from './views/device.js';
import map from './views/map.js';
import servers from './views/servers.js';
import settingsView from './views/settings.js';
import watchView from './views/watch.js';

const { createApp, h, computed, onMounted, reactive, ref, watch } = Vue;
const V = Vuetify.components;

const VIEWS = { connect, device, watch: watchView, map, servers, changes, settings: settingsView };
const RAIL = [['Operate', ['connect', 'device', 'watch']], ['Engineer', ['map']], ['This computer', ['servers', 'changes', 'settings']]];
/** The tabs of the device were views once: their names still open them. */
const OLD = { points: 'device/points', registers: 'device/registers', diagnostics: 'device/diagnostics', checks: 'device/checks', compare: 'device/compare' };
/** Where the result of an operation shows, when it is not the first tab of its module. */
const PLACE = { 'scan units': 'connect/units', survey: 'connect/units', 'audit health': 'connect/units', connect: 'connect/devices', sim: 'servers/sim', serve: 'servers/serve',
  'serve check': 'servers/serve', 'gateway run': 'servers/gateway', 'map diff': 'map/compare', 'tls cert': 'settings/tls', describe: 'settings/reference', 'describe page': 'settings/reference',
  version: 'settings/about', completion: 'settings/agents' };
const routeOf = o => PLACE[o.name] || (o.name.startsWith('site ') ? 'settings/sites' : o.name.startsWith('skills ') ? 'settings/agents' : OLD[o.view] || o.view);

// ---- theme

const theme = dark => {
  const c = dark ? brand.dark : brand.light;
  return { dark, colors: {
    background: c.background, surface: c.surface, 'surface-variant': c.raised, 'on-surface-variant': c.text, 'surface-light': c.raised, 'surface-bright': c.surface,
    raised: c.raised, line: c.line, text: c.text, quiet: c.quiet, 'on-background': c.text, 'on-surface': c.text,
    accent: c.accent, 'on-accent': c.onAccent, primary: c.accent, 'on-primary': c.onAccent, secondary: c.accent, 'on-secondary': c.onAccent,
    good: c.good, warn: c.warning, bad: c.bad, success: c.good, warning: c.warning, error: c.bad, info: c.accent,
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
  post('/api/theme', { theme: state.dark ? 'dark' : 'light' }).catch(e => say(e.message, true));
};

const name = () => h('span', { class: 'brand' }, [h('span', { class: 'company' }, brand.company), h('span', { class: 'tool' }, brand.tool)]);

// ---- the views and their tabs

const tabsOf = view => { const t = VIEWS[view]?.tabs; return typeof t === 'function' ? t() : t || []; };

function open(route) {
  const [view, tab] = (OLD[route] || route).split('/');
  if (!VIEWS[view]) return;
  state.view = view;
  const list = tabsOf(view);
  if (list.length) state.tabs[view] = list.some(t => t[0] === tab) ? tab : state.tabs[view] || list[0][0];
  const hash = '#' + view + (list.length ? '/' + state.tabs[view] : '');
  if (location.hash !== hash) history.replaceState(null, '', hash);
  const at = list.find(t => t[0] === state.tabs[view]);
  document.title = `${at && view === 'device' ? at[1] : VIEWS[view].title} · ${brand.tool} · ${brand.company}`;
}
addEventListener('hashchange', () => open(location.hash.slice(1)));

/** The view on the screen: a view of one device shows the site when no device is open. */
const shown = () => (!state.info.connected && state.view === 'device' ? 'connect' : state.view);
const helpKey = () => { const v = shown(); return tabsOf(v).length ? `${v}/${state.tabs[v] || tabsOf(v)[0][0]}` : v; };

// ---- the bar

const HELP = `${brand.tool}-ui-help`;
function setHelp(on) {
  state.help = on;
  try { localStorage.setItem(HELP, on ? '1' : '0'); } catch { /* The state is for this start only. */ }
}
try { state.help = localStorage.getItem(HELP) === '1'; } catch { state.help = false; }

const told = (label, lines) => () => h('div', { class: 'term-note', role: 'note' }, [h('strong', label), lines.map((x, i) => h('p', { key: i }, x))]);
const lock = () => {
  const i = state.info;
  const [kind, word, title, lines] = i.readOnly ? ['lock', 'read-only', TERMS.lock[0], [`The lock is on: ${safe(i.readOnly)}.`, ...TERMS.lock[1]]] : ['edit', 'changes ask first', TERMS.plan[0], TERMS.plan[1]];
  return h(V.VMenu, { location: 'bottom', closeOnContentClick: false, maxWidth: 380, offset: 4 }, {
    activator: ({ props }) => h('button', { ...props, type: 'button', class: ['lock-chip', i.readOnly && 'lock-on'] }, [icon(kind, { size: 15 }), word]),
    default: told(title, lines),
  });
};

const bar = () => {
  const i = state.info;
  const running = jobs.filter(j => !ended(j)).length;
  return h('div', { class: 'bar' }, [
    name(),
    i ? h('button', { type: 'button', class: 'place', title: i.connected ? 'Open the device' : 'Choose a device', onClick: () => go(i.connected ? 'device' : 'connect') }, i.connected ? [
      h('strong', safe(i.name)), i.name !== i.target ? h('span', { class: 'address quiet mono' }, safe(i.target)) : null,
      h('span', { class: 'quiet hide-narrow' }, `unit ${i.unit}`), chip(...health.value),
    ] : h('span', { class: 'quiet' }, 'No device')) : null,
    h(V.VSpacer),
    i ? [
      lock(),
      button(['Activity', running ? h('span', { class: 'badge num', 'aria-label': `${running} running` }, String(running)) : null], () => { state.panel = !state.panel; },
        { kind: state.panel ? 'tonal' : 'text', name: 'jobs', title: 'What the page did and does' }),
      button('Search', () => { state.palette = true; }, { kind: 'text', name: 'search', title: 'Ctrl+K or Cmd+K', class: 'hide-narrow' }),
      iconButton('help', state.help ? 'Close the help (?)' : 'Help for this view (?)', () => setHelp(!state.help), { 'aria-pressed': state.help, class: state.help ? 'pressed' : undefined }),
    ] : null,
    iconButton(state.dark ? 'light' : 'dark', state.dark ? 'Use the light theme' : 'Use the dark theme', toggleDark),
    i ? iconButton('quit', 'Quit modbus ui', () => { leaving.value = true; }) : null,
  ]);
};

const leaving = ref(false);
const leave = () => {
  const running = jobs.filter(j => !ended(j));
  return h(V.VDialog, { modelValue: leaving.value, 'onUpdate:modelValue': v => { leaving.value = v; }, width: 480, 'aria-label': 'Quit modbus ui?' }, () => h(V.VCard, { 'data-quit': '' }, () => [
    h('div', { class: 'dialog-head' }, [name(), h('h2', 'Quit modbus ui?')]),
    h('div', { class: 'dialog-body' }, running.length ? [
      h('p', running.length === 1 ? 'This job stops too:' : `These ${running.length} jobs stop too:`),
      h('ul', { class: 'notes' }, running.map(j => h('li', { key: j.id }, `${j.id} · ${j.title}, ${safe(j.device)}`))),
      running.some(j => j.effect === 'LONG_CHANGE') ? h('p', { class: 'notice' }, [icon('warning'), 'The values before are written back first.']) : null,
    ] : h('p', 'The program stops, and its temporary files are deleted. Save what you want to keep.')),
    h('div', { class: 'dialog-foot' }, [h(V.VSpacer), button('Stay', () => { leaving.value = false; }), button('Quit', () => { leaving.value = false; quit(); }, { kind: 'flat', name: 'quit' })]),
  ]));
};

// ---- the activity: each job of the page

const activity = () => h(V.VNavigationDrawer, { modelValue: state.panel, 'onUpdate:modelValue': v => { state.panel = v; }, location: 'right', width: 440, temporary: true }, () => [
  h('div', { class: 'side-head' }, [h('h2', 'Activity'), iconButton('close', 'Close the activity', () => { state.panel = false; })]),
  jobs.length ? h('div', { class: 'jobs-list' }, jobs.slice().reverse().map(j => h('div', { key: j.id, class: 'jobs-item' }, [
    h('div', { class: 'jobs-title' }, [h('strong', `${j.id} · ${j.title}`), button('Show', () => { go(routeOf({ name: j.operation, view: j.view })); state.panel = false; }, { kind: 'text' })]),
    h('span', { class: 'hint' }, [j.device ? safe(j.device) : null, moment(j.started)].filter(x => x).join(' · ')), h('code', safe(j.line)),
    outcome(j, { summary: () => ['ok', 'Ended without an error.'] }), saves(j),
  ]))) : empty('Nothing yet', 'Each request that the page sends shows here with its command line, also after you load the page again.'),
]);

// ---- the help panel

const KINDS = { reads: 'reads only', changes: 'changes the device', 'this computer': 'this computer' };
const folded = reactive({});
const helpPanel = () => {
  const key = helpKey();
  const page = PAGES[key] || { see: '', can: [], know: [], fails: [] };
  const view = VIEWS[shown()];
  const tab = tabsOf(shown()).find(t => t[0] === state.tabs[shown()]);
  const fails = advice(null, key);
  return h(V.VNavigationDrawer, { modelValue: state.help, 'onUpdate:modelValue': v => { if (!v) setHelp(false); }, location: 'right', width: 340, border: 's', color: 'surface', tag: 'aside', 'aria-label': 'Help', permanent: state.help, 'data-help': key }, () => (!state.help ? null : [
    h('div', { class: 'side-head' }, [h('div', [h('p', { class: 'hint' }, 'Help'), h('h2', [view.title, tab ? ` · ${tab[1]}` : ''])]), iconButton('close', 'Close the help (?)', () => setHelp(false))]),
    h('div', { class: 'help' }, [
      h('h3', 'What you see'), h('p', page.see),
      page.can.length ? [h('h3', 'What you can do'), h('dl', page.can.map(([what, kind, text]) => h('div', { key: what }, [h('dt', [what, h('span', { class: ['kind', 'kind-' + kind.split(' ')[0]] }, KINDS[kind])]), h('dd', text)])))] : null,
      page.know.length ? [h('h3', 'Good to know'), page.know.map(id => h('div', { key: id, class: 'fold' }, [
        h('button', { type: 'button', class: 'fold-head', 'aria-expanded': Boolean(folded[id]), onClick: () => { folded[id] = !folded[id]; } }, [icon(folded[id] ? 'down' : 'right', { size: 16 }), TERMS[id][0]]),
        folded[id] ? h('div', { class: 'fold-body' }, TERMS[id][1].map((x, i) => h('p', { key: i }, x))) : null,
      ]))] : null,
      fails.length ? [h('h3', 'When it fails'), h('ul', fails.map((x, i) => h('li', { key: i }, x)))] : null,
      h('h3', 'Keys'),
      h('dl', { class: 'keys' }, [['/', 'filter the list'], ['Ctrl+K, Cmd+K', 'search'], ['?', 'this help'], ['Esc', 'close a pane or a dialog'], ['↑ ↓ Enter', 'move in a list, open a line']].map(([k, t]) => h('div', { key: k }, [h('dt', k), h('dd', t)]))),
      h('p', { class: 'hint' }, 'An (i) beside a word explains it.'),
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

/** The question of the dialog names the action. */
const ASKS = {
  write: n => (n === 1 ? 'Write this value?' : `Write these ${n} values?`), 'mask-write': () => 'Change these bits?', 'file put': () => 'Write this file record?',
  restore: () => 'Write this snapshot back?', undo: () => 'Undo this session?', checkout: () => 'Run this checkout plan?', 'diag control': () => 'Send this control request?',
  raw: () => 'Send this request?', 'probe-write': () => 'Run these write checks?',
};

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
    h('div', { class: 'dialog-head' }, [name(), h('h2', ask)]),
    h('div', { class: 'dialog-body' }, [
      one ? [
        h('p', [h('strong', where(q.changes[0])), h('span', { class: 'quiet' }, ` · unit ${q.changes[0].unit} · on `), h('strong', safe(q.device))]),
        h('div', { class: 'change-one' }, [h('div', [h('div', { class: 'hint' }, 'Value now'), side(q.changes[0], 'before')]), icon('go'), h('div', [h('div', { class: 'hint' }, 'New value'), side(q.changes[0], 'after')])]),
        h('p', { class: 'quiet' }, safe(q.changes[0].summary)),
      ] : [h('p', ['On ', h('strong', safe(q.device)), `: ${n} ${n === 1 ? 'change' : 'changes'}`]),
        rows('Changes', [{ title: '#', right: true }, 'What', { title: 'Unit', right: true }, 'Value now', 'New value', 'Request'], q.changes.map((c, i) =>
          [String(i + 1), where(c), String(c.unit), side(c, 'before'), side(c, 'after'), [safe(c.summary), asks(c) ? h('div', { class: 'quiet mono' }, asks(c)) : null]]))],
      j.effect === 'LONG_CHANGE' ? h('p', { class: 'notice' }, [icon('warning'), 'The device changes several times. The values before are written back at the end, and also when you stop.']) : null,
      q.typed ? h(V.VTextField, { ...bind(answer, 'typed'), label: `Type ${safe(q.device)} to confirm`, autofocus: true, hideDetails: true, autocomplete: 'off' }) : null,
    ]),
    h('div', { class: 'dialog-foot' }, [
      h('span', { class: 'hint num' }, `Nothing is sent yet. No answer in ${Math.min(q.seconds, Math.max(0, Math.round((q.until - state.now) / 1000)))} s means no.`), h(V.VSpacer),
      button('Cancel', () => reply(false), { autofocus: !q.typed }),
      button(n === 1 ? 'Send' : `Send ${n} changes`, () => reply(true), { kind: 'flat', name: 'send', disabled: answer.busy || (q.typed && answer.typed !== q.device) }),
    ]),
  ]) : null));
};

// ---- the search

const find = reactive({ text: '', at: 0, term: null });
const choices = computed(() => {
  if (!state.info) return [];
  const on = state.info.connected;
  const all = [
    ...Object.entries(VIEWS).filter(([k]) => on || k !== 'device').flatMap(([k, v]) => [{ icon: k, text: v.title, kind: 'View', go: () => go(k) },
      ...tabsOf(k).map(t => ({ icon: k, text: `${v.title}: ${t[1]}`, kind: 'Tab', go: () => go(`${k}/${t[0]}`) }))]),
    ...state.operations.filter(o => on || !o.target).map(o => ({ icon: 'go', text: o.title, kind: (PAGES[routeOf(o)] ? routeOf(o) : routeOf(o).split('/')[0]).replace('connect', 'site').replace('servers', 'simulate').replace('/', ' · '), go: () => go(routeOf(o)) })),
    ...[...(state.info.start ? [null] : []), ...state.info.sites].map(s => ({ icon: 'connect', text: s === null ? 'Device of the start' : safe(s), kind: 'Site', go: () => settings({ site: s }).then(ok => { if (ok) { go('device/overview'); firstLook(); } }) })),
    ...state.info.points.map(p => ({ icon: 'points', text: safe(p.name), kind: `${p.table}:${p.address}`, go: () => { state.preset.point = p.name; go('device/points'); } })),
    ...Object.entries(TERMS).map(([id, t]) => ({ icon: 'info', text: t[0], kind: 'Help', go: () => { find.term = id; } })),
  ];
  const w = find.text.toLowerCase().split(/\s+/).filter(x => x);
  return all.filter(x => w.every(t => `${x.text} ${x.kind}`.toLowerCase().includes(t))).slice(0, 60);
});
const palette = () => h(V.VDialog, { modelValue: state.palette, 'onUpdate:modelValue': v => { state.palette = v; }, width: 600, 'aria-label': 'Search' }, () => h(V.VCard, null, () => h('div', { class: 'dialog-body' }, [
  h(V.VTextField, { modelValue: find.text, 'onUpdate:modelValue': v => { find.text = v || ''; find.at = 0; }, label: 'Search a view, a function, a site, a point or a term', autofocus: true, hideDetails: true,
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
  }, [icon(c.icon), h('span', c.text), h('span', { class: 'hint' }, c.kind)])) : empty('Nothing found')),
])));
const termDialog = () => h(V.VDialog, { modelValue: Boolean(find.term), 'onUpdate:modelValue': v => { if (!v) find.term = null; }, width: 480, 'aria-label': find.term ? TERMS[find.term][0] : undefined }, () => (find.term ? h(V.VCard, null, () => [
  h('div', { class: 'dialog-head' }, h('h2', TERMS[find.term][0])),
  h('div', { class: 'dialog-body' }, TERMS[find.term][1].map((x, i) => h('p', { key: i }, x))),
  h('div', { class: 'dialog-foot' }, [h(V.VSpacer), button('Close', () => { find.term = null; })]),
]) : null));

addEventListener('keydown', e => {
  const typing = e.target.closest?.('input, textarea, select, [contenteditable]');
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k' && state.ready) {
    e.preventDefault();
    find.text = '';
    find.at = 0;
    state.palette = !state.palette;
  }
  if (!state.ready || e.ctrlKey || e.metaKey || e.altKey) return;
  if (e.key === '/' && !typing) {
    const filter = document.querySelector('.filter input');
    if (filter) { e.preventDefault(); filter.focus(); }
  }
  if (e.key === '?' && !typing) { e.preventDefault(); setHelp(!state.help); }
  if (e.key === 'Escape' && !document.querySelector('.v-overlay--active') && closeDetail()) e.preventDefault();
});

// ---- the page

const startScreen = text => h('div', { class: 'start' }, [h('p', { class: 'start-company' }, brand.company), h('p', { class: 'start-tool' }, brand.tool), text]);

const App = {
  setup() {
    const message = ref(false);
    watch(() => state.message, () => { message.value = Boolean(state.message); });
    onMounted(async () => {
      await load();
      const wanted = location.hash.slice(1);
      open(VIEWS[(OLD[wanted] || wanted).split('/')[0]] ? wanted : state.info?.connected ? 'device' : 'connect');
      setTimeout(() => { if (state.ready && !jobs.length) firstLook(); }, 400);
    });
    return () => h(V.VApp, null, () => {
      if (!state.ready) {
        return h(V.VMain, null, () => startScreen(state.failure ? h('p', state.failure) : h('p', { class: 'quiet' }, 'Loading…')));
      }
      if (state.quit) return h(V.VMain, null, () => startScreen(h('p', { role: 'status' }, 'modbus ui is stopped. You can close this tab.')));
      const at = shown();
      const view = VIEWS[at];
      const list = tabsOf(at);
      const tab = list.length ? state.tabs[at] || list[0][0] : null;
      return [
        h(V.VAppBar, { density: 'default', flat: true, border: 'b', color: 'surface', height: 47 }, () => bar()),
        h(V.VNavigationDrawer, { permanent: true, width: 208, border: 'e', color: 'surface', tag: 'nav', 'aria-label': 'Views' }, {
          default: () => RAIL.map(([title, items]) => [h('div', { class: 'nav-group', id: 'nav-' + title.replaceAll(' ', '-') }, title),
            h(V.VList, { density: 'compact', nav: true, 'aria-labelledby': 'nav-' + title.replaceAll(' ', '-'), class: 'py-0' }, () => items.filter(k => k !== 'device' || state.info.connected).map(k => h(V.VListItem, {
              key: k, class: 'nav-item', active: at === k, prependIcon: icons[k], title: VIEWS[k].title, subtitle: k === 'device' ? safe(state.info.name) : undefined, onClick: () => go(k),
              'aria-current': at === k ? 'page' : undefined, 'data-nav': k,
            })))]),
          append: () => h('div', { class: 'foot' }, [`${brand.company} ${brand.tool} ${state.info.versions['modbus-cli']}`, h('br'), brand.licence]),
        }),
        activity(),
        helpPanel(),
        h(V.VMain, null, () => [
          state.online ? null : h('div', { class: 'offline', role: 'alert' }, [icon('warning'), state.full
            ? 'The page is open too many times, or its key is not valid any more. Close another one, then load this page again.'
            : 'No connection to modbus ui. The values on this page are old. Start it again.']),
          h('div', { class: 'view', 'data-view': at, 'data-tab': tab || '' }, [
            h('div', { class: 'print-only print-head' }, name()),
            view.head ? h(view.head, { key: 'head' + state.info.name }) : h('div', { class: 'view-head' }, [h('div', [h('h1', view.title), h('p', { class: 'lead' }, view.lead)]), view.action ? h('div', { class: 'actions' }, view.action()) : null]),
            list.length ? tabs(view.title, list, tab, k => go(`${at}/${k}`)) : null,
            h(view.body, { key: at + state.info.name, tab }),
            h('div', { class: 'print-only print-foot' }, `${brand.company} ${brand.tool} ${state.info.versions['modbus-cli']} · ${brand.licence} · ${moment(state.now).slice(0, 16)}`),
          ]),
        ]),
        confirm(), palette(), termDialog(), leave(), h(Picker), h(NameDialog), h(SaveSite),
        h(V.VSnackbar, { modelValue: message.value, 'onUpdate:modelValue': v => { message.value = v; }, timeout: state.message?.bad ? 9000 : 2500, color: 'surface-variant', location: 'bottom' }, () =>
          h('div', { class: 'notice', role: state.message?.bad ? 'alert' : 'status' }, [icon(state.message?.bad ? 'bad' : 'good'), safe(state.message?.text || '')])),
      ];
    });
  },
};

createApp(App).use(vuetify).mount('#app');
