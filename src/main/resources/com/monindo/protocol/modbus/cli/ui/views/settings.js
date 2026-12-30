// The settings of the session, the saved sites, test certificates, what an AI agent needs, and the reference.
import brand from '../brand.js';
import { connect, ended, forget, go, jobs, last, run, say, settings, start, state } from '../core.js';
import { safe, show } from '../format.js';
import { askName, begin, bind, button, chip, copy, copyLine, detail, empty, facts, fieldsOf, form, lockLine, named, nameNeeded, noDetail, outcome, pane, read, rows, split, stateOf, task, term } from '../parts.js';
import { deviceArgs, deviceFields, moreButton, saveSettings, unsaved } from './site.js';

const { h, reactive, onMounted, watch } = Vue;
const V = Vuetify.components;
const view = reactive({ filter: '', site: null, shown: {}, adding: false, skill: null, skillJob: null, changed: null });
const quiet = p => p.catch(e => say(e.message, true));
const more = reactive({ on: false });
const text = j => h('pre', { class: 'text', tabindex: 0 }, j.result.text.replaceAll('\r', '').split('\n').map(safe).join('\n'));

// ---- the session

const ORIGIN = { start: 'the start', profile: 'the profile', session: 'this session', default: 'the program' };
/** Whether the lock is in the profile of the site. */
const inProfile = () => /site profile/.test(state.info.readOnly || '');

const session = {
  setup() {
    const f = reactive({ unit: String(state.info.unit), ...state.info.settings });
    watch(() => state.info.place, () => Object.assign(f, { unit: String(state.info.unit), ...state.info.settings }));
    const use = () => settings({ ...f }).then(ok => { if (ok) say('The settings are in use for this session.'); });
    const one = (control, props, about) => h('div', { class: 'field' }, h(control, { ...props, persistentHint: true }, { append: () => term(about) }));
    return () => {
      const i = state.info;
      const busy = jobs.some(j => !ended(j) && j.device === i.name && j.effect !== 'LOCAL');
      return h('div', { class: 'columns' }, [
        pane({ title: 'Requests', lead: 'How the page asks the device. For this session, until you save them to the site.' }, [
          h('div', { class: 'fields' }, [
            one(V.VTextField, { ...bind(f, 'unit'), label: 'Unit', hint: 'For the points without their own. From 0 to 255', inputmode: 'numeric' }, 'unit'),
            one(V.VTextField, { ...bind(f, 'timeout'), label: 'Timeout', hint: 'From 100ms to 60s. Such as 2s' }, 'timeout'),
            one(V.VSelect, { ...bind(f, 'retries'), label: 'Retries of a read', items: [0, 1, 2, 3, 4, 5], hint: 'A write is sent once, always' }, 'retries'),
            one(V.VSelect, { ...bind(f, 'registerWrites'), label: 'Register writes', items: ['both', 'single', 'multiple'], hint: 'The write functions of the device: 6, 16 or both' }, 'registerWrites'),
          ]),
          h('div', { class: 'check' }, [h(V.VCheckbox, { ...bind(f, 'anomalyReports'), label: 'Note protocol anomalies', hideDetails: true }), term('anomaly')]),
          h('div', { class: 'check' }, h(V.VCheckbox, { ...bind(f, 'verbose'), label: 'Show each request in the log of a task', hideDetails: true })),
          busy ? h('p', { class: 'hint' }, 'A task of the device runs. The page asks before it stops the task.') : null,
          h('div', { class: 'actions' }, button('Use', use, { kind: 'flat' })),
          i.connected ? rows('Where each setting comes from', ['Setting', 'Value', 'Comes from'], [['Unit', String(i.unit), 'unit'], ['Timeout', i.settings.timeout, 'timeout'], ['Retries of a read', String(i.settings.retries), 'retries'], ['Register writes', i.settings.registerWrites, 'registerWrites']]
            .map(([label, value, key]) => [label, safe(value), ORIGIN[i.origins[key]]])) : null,
          unsaved().length ? h('div', { class: 'stack', 'data-unsaved': '' }, [
            h('p', `This session differs from the profile of ${safe(i.profile)}.`),
            h('div', { class: 'actions' }, [inProfile() ? null : button(`Save to ${safe(i.profile)}…`, saveSettings, { name: 'save' }), button('Use the profile again', () => settings({ profile: true }), { name: 'undo' })]),
            inProfile() ? h('p', { class: 'hint' }, 'The profile is read-only: the page does not change it.') : null,
          ]) : null,
          i.profile ? h('p', { class: 'hint' }, 'The profile can keep the unit, the timeout, the retries and the register writes. The other settings are for this session only.') : null,
        ]),
        h('div', { class: 'stack' }, [pane({ title: 'Device of the session', lead: 'What each view works on.', actions: [button(i.connected ? 'Change the device' : 'Open a device', () => go('site'), { name: 'go' })] }, [
          i.connected ? facts([['Name', safe(i.name)], ['Address', h('span', { class: 'mono' }, safe(i.target))], ['Unit', String(i.unit), 'unit'], ['Saved site', i.profile ? safe(i.profile) : 'no', 'site'], ['Points in the map', String(i.points.length), 'map']])
            : empty('No device is open'),
          i.readOnly ? lockLine() : null,
          i.readOnly ? h('p', { class: 'hint' }, 'The page cannot take this lock off. To change the device, start the program again without the lock, or change the profile of the site.') : null,
        ]),
        pane({ title: 'Memory of the page', lead: 'The theme, the help panel, the interval of Live, and the last sites and devices with their last place. It names the sites of your customers. It holds no key and no value of a device, and the program sends it to nobody.', 'data-memory': '' }, [
          h('p', ['File: ', h('span', { class: 'mono' }, safe(i.memory.file))]),
          h('div', { class: 'actions' }, button('Forget the last sites and devices', () => forget(), { name: 'remove', disabled: !i.recent.length })),
        ])]),
      ]);
    };
  },
};

// ---- the sites

const again = () => quiet(start('site list'));
async function showSite(name) {
  view.site = name;
  view.adding = false;
  try { view.shown[name] = (await start('site show', { site: name })).id; } catch (e) { say(e.message, true); }
}
const after = (job, then) => job.then(j => { if (j && j.code === 0) then(j); else if (j) say(j.notes.map(n => safe(n.replace(/^modbus: /, ''))).join(' ') || 'It failed.', true); }).catch(e => say(e.message, true));

function siteSheet(s) {
  const j = jobs.find(x => x.id === view.shown[s.name]);
  const isOpen = state.info.connected && state.info.profile === s.name;
  const remove = () => askName(s.name, `Remove the site ${s.name}`, typed => after(run2('site remove', { site: s.name }, typed),
    () => { say(`${s.name} is removed.`); view.site = null; again(); }), 'Its address, its settings and its point map are deleted from this computer. No device changes.');
  return detail({ title: safe(s.name), lead: [s.default ? 'The default site of the command line' : 'A saved site', isOpen ? ' · open now' : ''].join(''), close: () => { view.site = null; }, 'data-detail': s.name }, [
    h('div', { class: 'actions' }, [
      isOpen ? button('Device page', () => go('device'), { kind: 'flat', name: 'go' }) : button('Open', () => connect({ site: s.name }), { kind: 'flat', name: 'site' }),
      s.default ? button('Ask at each start', () => after(run('site use', { none: true }), () => { say('There is no default site now.'); again(); }), { title: 'The page asks for the site, and the command line needs --site' })
        : button('Open this site at each start', () => after(run('site use', { site: s.name }), () => { say(`${s.name} is the default site now.`); again(); }), { title: 'The command line uses it too when you name no site' }),
    ]),
    j?.result ? facts(Object.entries(j.result).filter(([k, v]) => k !== 'schema' && k !== 'site' && v !== null && v !== '' && !(Array.isArray(v) && !v.length)).map(([k, v]) => [named(k), typeof v === 'boolean' ? (v ? 'yes' : 'no')
      : typeof v !== 'object' ? show(v) : Array.isArray(v) ? v.map(show).join(', ') : Object.entries(v).map(([u, n]) => (typeof n === 'object' ? safe(JSON.stringify({ [u]: n })) : `${safe(u)}: ${show(n)}`)).join(', ')]), { narrow: true }) : j ? outcome(j) : null,
    h('h3', 'Remove'),
    h('p', { class: 'hint' }, 'Deletes the profile from this computer. You type the name of the site to confirm.'),
    h('div', { class: 'actions' }, button('Remove…', remove, { name: 'remove' })),
  ]);
}

function addSite() {
  const f = form('site add');
  const save = () => {
    const args = { ...deviceArgs('site add'), site: f.site, description: f.description, force: f.force };
    const done = typed => after(run2('site add', args, typed), j => { say(`${safe(j.result.site)} is saved.`); view.adding = false; again(); showSite(j.result.site); });
    const wanted = nameNeeded('site add', args);
    if (wanted) askName(wanted, `Replace the site ${wanted}`, done, 'The site has this name already. Its address and its settings are replaced.'); else done(null);
  };
  return pane({ title: 'Add a site', about: 'site', lead: 'A name, and the address of the device. Nothing is sent to the device.', 'data-operation': 'site add', actions: [button('Close', () => { view.adding = false; }, { kind: 'text', name: 'close' })] }, [
    fieldsOf('site add', ['site', 'description'], { labels: { site: 'Name of the site' }, hints: { site: 'Such as boiler-room' } }),
    deviceFields('site add', { onEnter: save }),
    fieldsOf('site add', ['force'], { labels: { force: 'Replace a site that has this name' } }),
    h('div', { class: 'actions' }, [button('Save', save, { kind: 'flat', name: 'save', disabled: !String(f.site || '').trim() }), moreButton('site add')]),
  ]);
}
/** Starts an operation and waits for its end, with what the person typed to confirm. */
async function run2(name, args, typed) {
  const j = await start(name, args, typed);
  return new Promise(done => { const wait = () => (ended(j) ? done(j) : setTimeout(wait, 100)); wait(); });
}

const sites = {
  setup() {
    onMounted(again);
    const adds = on => { if (on) { view.adding = true; view.site = null; state.preset.addSite = false; } };
    adds(state.preset.addSite);
    watch(() => state.preset.addSite, adds);
    return () => {
      const list = last('site list')?.result?.sites || [];
      const chosen = list.find(s => s.name === view.site);
      const side = chosen ? siteSheet(chosen) : null;
      if (!side) noDetail();
      return split([
        view.adding ? addSite() : null,
        pane({ title: 'Saved sites', about: 'site', lead: 'Each site keeps the address, the settings and the point map of a device.', 'data-operation': 'site list', 'data-list': 'profiles',
          actions: [view.adding ? null : button('Add a site', () => { view.adding = true; view.site = null; }, { kind: 'flat', name: 'add' })] }, [
          list.length ? h('ul', { class: 'device-list' }, list.map(s => h('li', { key: s.name, class: ['device-line', 'device-pick', view.site === s.name && 'device-open'] }, [
            h('button', { type: 'button', class: 'line-button', 'aria-pressed': view.site === s.name, onClick: () => showSite(s.name) }, [h('strong', safe(s.name)), h('span', { class: 'hint' }, safe(s.problem || s.description || '')),
              s.default ? chip('quiet', 'default') : null, state.info.connected && state.info.profile === s.name ? chip('ok', 'open') : null]),
          ]))) : empty('No site yet', 'Add one here, or connect to a device and save it as a site.'),
        ]),
      ], side);
    };
  },
};

// ---- certificates

const tls = () => [
  pane({ title: 'Make test certificates', about: 'certificates', lead: 'A test authority, with certificates for a server and its clients. For tests, not for a plant. The page never shows a key.' }, [
    task('tls cert', { main: ['set', 'server', 'client', 'days'], label: 'Make', primary: true, labels: { set: 'Name of the set', server: 'Names or addresses of the server', client: 'Clients', days: 'Valid for, in days' },
      hints: { set: 'Such as bench', server: 'Such as 127.0.0.1 localhost', client: 'A name, or name=role, such as panel=operator' },
      summary: j => `The set is made, with ${j.result.files.length} files. Choose it where a field has the name "Certificates".`,
      result: j => [h('p', ['The files are in ', h('code', safe(j.result.directory)), '.']), h('ul', { class: 'notes mono' }, j.result.files.map(f => h('li', { key: f }, safe(f))))] }),
  ]),
  pane({ title: 'Sets on this computer', lead: 'A field "Certificates" offers each of them.' }, state.info.certificates.length ? h('div', { class: 'chips' }, state.info.certificates.map(c => h('span', { key: c, class: 'pick pick-still' }, safe(c)))) : empty('No set yet')),
];

// ---- agents and the shell

const target = () => (state.info.profile ? `--site ${state.info.profile}` : state.info.connected ? `--${state.info.target.replace(/^(\w+(?:-\w+)*):/, '$1 ')}` : '--site NAME');
const changed = j => j.result.targets.map((t, i) => h('div', { key: i, class: 'stack' }, [
  h('p', [h('strong', `${safe(t.agent)}, ${safe(t.scope)}`), h('span', { class: 'hint' }, ` ${safe(t.directory)}${j.result.dryRun ? ' · preview: nothing was changed' : ''}`)]),
  rows('Files', ['File', 'Result'], t.files.map(f => [safe(f.path), safe(f.result)]))]));
const SKILL = { 'skills install': 'Install', 'skills update': 'Update', 'skills remove': 'Remove' };

const agents = {
  setup() {
    onMounted(() => quiet(start('skills list')));
    const act = async name => {
      const j = await begin(name, read('skills install'));
      if (!j) return;
      view.changed = j.id;
      const wait = () => (ended(j) ? quiet(start('skills list')) : setTimeout(wait, 200));
      wait();
    };
    const open = async s => {
      view.skill = s.name;
      const j = await begin('skills show', { skill: s.name });
      if (j) view.skillJob = j.id;
    };
    return () => {
      const list = last('skills list');
      const done = jobs.find(j => j.id === view.changed);
      const shown = jobs.find(j => j.id === view.skillJob);
      const side = view.skill ? detail({ title: safe(view.skill), lead: 'The text that an agent reads.', close: () => { view.skill = null; }, 'data-detail': view.skill }, [
        shown?.result ? [h('div', { class: 'actions' }, button('Copy', () => copy(shown.result.text), { name: 'copy' })), text(shown)] : shown ? outcome(shown) : null,
      ]) : null;
      if (!side) noDetail();
      return split([
        pane({ title: 'Connect an AI agent', lead: 'An agent that supports the Model Context Protocol starts the command itself, with this line. The page does not start it.' }, [
          copyLine(`claude mcp add modbus -- modbus ${target()} mcp`),
          h('p', 'The tools only read. An agent can write when both are true: the profile of the site lists the point as writable for agents, and the line has the option to allow writes.'),
          copyLine(`claude mcp add modbus -- modbus ${target()} mcp --allow-write --validate-each-write`),
          h('p', { class: 'hint' }, 'With the last option, the application of the agent asks you before each write.'),
        ]),
        pane({ title: 'Skills', about: 'skills', lead: 'Short texts that teach an agent how to use the command. Changes files of this computer only.', 'data-operation': 'skills list' }, [
          list?.result ? rows('Skills of this version', ['Skill', 'Use', { title: 'Read', hidden: true }], list.result.skills.map(s => [h('strong', safe(s.name)), safe(s.description), button('Read', () => open(s), { kind: 'text', size: 'x-small', 'aria-label': `Read ${safe(s.name)}` })])) : list ? outcome(list) : null,
          list?.result ? (list.result.installed.length ? rows('Installed', ['Agent', 'Where', 'Directory', 'Version', 'Problem'], list.result.installed.map(t => [safe(t.agent), safe(t.scope), h('span', { class: 'mono' }, safe(t.directory)), show(t.version), safe(t.error || '')]))
            : h('p', { class: 'hint' }, 'No skill is installed yet.')) : null,
          h('div', { class: 'task', 'data-operation': 'skills install', 'data-state': stateOf(done) }, [
            fieldsOf('skills install', ['agent', 'scope', 'skills', 'preview'], { labels: { skills: 'Only these skills', scope: 'Where', preview: 'Preview only: change no file' },
              hints: { agent: 'Empty: the agent that has a directory in the project. generic: a directory that many agents read', skills: 'Empty: all', scope: 'project: the directory where the program started. user: your home directory' } }),
            more.on ? fieldsOf('skills install', ['force'], { more: true }) : null,
            h('div', { class: 'actions' }, [...Object.entries(SKILL).map(([name, label]) => button(label, () => act(name), { kind: name === 'skills install' ? 'flat' : 'outlined', disabled: Boolean(done && !ended(done)) })),
              button('More options', () => { more.on = !more.on; }, { kind: 'text', color: 'accent', name: more.on ? 'up' : 'down', 'aria-expanded': more.on })]),
            done ? outcome(done, { summary: j => `${SKILL[j.operation]}: ${j.result.targets.reduce((n, t) => n + t.files.length, 0)} files${j.result.dryRun ? ', as a preview. Nothing was changed' : ''}.` }) : null,
            done?.result ? h('div', { class: 'result' }, changed(done)) : null,
          ]),
        ]),
      ], side);
    };
  },
};

// ---- the reference of the command line

function commands(j) {
  const words = (view.filter || '').toLowerCase().split(/\s+/).filter(x => x);
  const flat = [];
  const walk = c => (c.commands.length ? c.commands.forEach(walk) : flat.push({ name: c.path, text: c.description, options: c.options }));
  walk(j.result);
  const found = flat.filter(c => words.every(w => `${c.name} ${show(c.text)} ${c.options.map(o => `${show(o.names)} ${show(o.description)}`).join(' ')}`.toLowerCase().includes(w)));
  return found.length ? rows('Commands', ['Command', 'What it does', 'Options'], found.map(c => [h('code', safe(c.name)), show(c.text), h('span', { class: 'mono' }, c.options.map(o => show(o.names)).join(',  '))])) : empty('No command with this text', 'Change the filter.');
}
const reference = {
  setup() {
    onMounted(() => { if (!last('describe')) quiet(start('describe')); });
    return () => {
      const j = last('describe');
      return [
        pane({ title: 'Commands of the command line', lead: 'Each thing that the page does, the command line does too. Each result of the page has its command line, ready to copy.', 'data-operation': 'describe' }, [
          h('div', { class: 'toolbar' }, h(V.VTextField, { ...bind(view, 'filter'), class: 'filter field', label: 'Filter ( / )', hideDetails: true, clearable: true, 'onClick:clear': () => { view.filter = ''; } })),
          j?.result ? commands(j) : j ? outcome(j) : null,
        ]),
        pane({ title: 'Pages of the reference', lead: 'The limits of the command, or each command, as a text.' }, task('describe page', { row: true, main: ['page'], label: 'Show', result: text })),
        pane({ title: 'Completion in the shell', lead: 'A script that lets your shell complete the commands and the options. Its first lines say how to load it.' }, [
          task('completion', { row: true, main: ['shell'], label: 'Show', result: j => [h('div', { class: 'actions' }, button('Copy', () => copy(j.result.text), { name: 'copy' })), text(j)] }),
        ]),
      ];
    };
  },
};

// ---- about

const about = {
  setup() {
    onMounted(() => { if (!last('version')) quiet(start('version')); });
    return () => {
      const j = last('version');
      return h('div', { class: 'columns' }, [
        pane({ title: `${brand.vendor} ${brand.tool}`, lead: brand.copyright, 'data-operation': 'version' }, [
          facts([['Version', safe(state.info.versions['modbus-cli'])], ['Runtime', safe(state.info.runtime)], ...(j?.result ? Object.entries(j.result.libraries).map(([k, v]) => [safe(k), safe(v)]) : [])]),
          h('p', `Licence: ${brand.licence}. The source code is at this address:`), copyLine(brand.web),
        ]),
        pane({ title: 'Third-party software', lead: brand.notice }, rows('Third-party software', ['Name', 'Licence'], brand.thirdParty.map(t => [t.name, t.licence]))),
      ]);
    };
  },
};

const TABS = { session, sites, agents, commands: reference, about };
const Body = { props: { tab: String }, setup: p => () => (p.tab === 'certificates' ? tls() : h(TABS[p.tab] || session, { key: p.tab })) };

export default {
  title: 'Settings', lead: 'The settings of this session, the saved sites, and the tools around the command line.', body: Body,
  tabs: [['session', 'This session'], ['sites', 'Site profiles'], ['agents', 'AI agents'], ['commands', 'Command line'], ['certificates', 'Certificates'], ['about', 'About']],
};
