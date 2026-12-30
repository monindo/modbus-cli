// The state of the page: the session, the place, the jobs with their events, and the last values.
const { computed, reactive, shallowReactive, markRaw } = Vue;

export const state = reactive({
  info: null, operations: [], ready: false, failure: null, online: false, full: false, view: 'site', tabs: {}, item: null, gone: null, now: Date.now(),
  message: null, palette: false, panel: false, help: false, term: null, dark: false, quit: false, preset: {}, live: '1s', width: innerWidth, rail: false,
  sites: { default: null, sites: [] }, alone: false, blocked: null,
});

/** The open device in an address: its site or its address, then its unit. The unit alone repeats at each site. */
export const deviceId = () => `${state.info.name}~${state.info.unit}`;
/** The name of the open device for a person. */
export const deviceName = () => { const i = state.info; return !i.connected ? '' : i.devices[i.unit] || (i.profile ? `unit ${i.unit}` : i.target); };

/** The address of a place: `#/<view>/<tab>`, and `#/device/<name>/<tab>/<item>`. */
export function hashOf(view, tab, item) {
  const parts = view === 'device' && state.info?.connected ? ['device', deviceId(), tab || 'overview', item] : [view, tab];
  return '#/' + parts.filter(x => x).map(encodeURIComponent).join('/');
}
/** Opens a view, a tab of a view, or a thing in it: `device`, `device/points`. Back comes here again. */
export function go(route, item) {
  const [view, tab] = route.split('/');
  location.hash = hashOf(view, tab, item);
}

/** Every job that the server keeps, the newest last. */
export const jobs = shallowReactive([]);
/** The last value of each point or address, by unit and name. */
export const values = new Map();
/** Changes when a value is new for the page. */
export const version = Vue.ref(0);

const MAX_HISTORY = 3600;
const MAX_KEPT = 500;
const waiting = new Map();

// ---- requests

async function request(path, options) {
  let response;
  try {
    response = await fetch(path, options);
  } catch {
    throw new Error('No connection to the program. Look at its terminal.');
  }
  let body = null;
  if ((response.headers.get('Content-Type') || '').startsWith('application/json')) body = await response.json();
  if (response.status === 401) throw new Error('This browser has no key for the session. Open the address that modbus ui printed in the terminal.');
  if (!response.ok) throw Object.assign(new Error(body?.error || `The request failed (${response.status}).`), { tasks: body?.tasks, stale: body?.stale });
  return body;
}

export const get = path => request(path, {});
export const post = (path, body) => request(path, {
  method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
});

/** Sends a file to the server and gives its identifier. */
export function upload(name, content) {
  return request('/api/uploads?name=' + encodeURIComponent(name), {
    method: 'POST', headers: { 'Content-Type': 'application/octet-stream' }, body: content,
  });
}

/** Shows a short message. */
export function say(text, bad = false) {
  state.message = { text, bad, id: (state.message?.id || 0) + 1 };
}

export const operation = name => state.operations.find(o => o.name === name);

/** Removes the arguments without a value. */
export function filled(args) {
  return Object.fromEntries(Object.entries(args).filter(([, v]) =>
    v !== null && v !== undefined && v !== '' && v !== false && !(Array.isArray(v) && v.length === 0)));
}

/** Starts an operation; gives the job. */
export async function start(name, args = {}, typed = null) {
  try {
    return job(await post('/api/jobs', { operation: name, arguments: filled(args), typed, place: state.info.place }));
  } catch (e) {
    if (e.stale) await reload();
    throw e;
  }
}

/** Starts an operation and waits for its end; gives the job. */
export async function run(name, args = {}) {
  const j = await start(name, args);
  return ended(j) ? j : new Promise(done => waiting.set(j.id, done));
}

export const cancel = j => post('/api/jobs/cancel', { job: j.id }).catch(e => say(e.message, true));

// ---- jobs

export const ended = j => j.state === 'done' || j.state === 'failed';

/** The views whose results are about one unit: another unit of the same site never shows them as its own. */
const OF_UNIT = ['device', 'points', 'registers', 'diagnostics', 'conformance'];
/** Whether a job is about the device that is open, or about no device. A job of a site that it names is always shown. */
export function here(j) {
  const o = operation(j.operation);
  if (!o || !j.device || o.args.some(a => a.name === 'site')) return true;
  return j.device === state.info?.name && (!OF_UNIT.includes(j.view) && j.operation !== 'doctor' || j.unit === state.info.unit);
}

/** The newest job of an operation, or of one of several, for the device that is open. */
export function last(...names) {
  for (let i = jobs.length - 1; i >= 0; i--) if (names.includes(jobs[i].operation) && here(jobs[i])) return jobs[i];
  return null;
}

/** The messages of a job, without the name of the program. */
export const texts = j => j.notes.map(n => n.replace(/^(modbus|error|note|warning): /, '').replace(/^Run 'modbus .* to see the options\.$/, '')).filter(n => n);

const QUIET = ['map', 'simulate', 'settings', 'changes', 'site'];
/** The health of the device that is open: the newest result that says if it answers. A kind of chip, and a word. */
export const health = computed(() => {
  if (!state.info?.connected) return ['quiet', 'no device'];
  let reading = false;
  for (let i = jobs.length - 1; i >= 0; i--) {
    const j = jobs[i];
    if (j.effect === 'SERVER' || j.effect === 'LOCAL' || j.device !== state.info.name || j.unit !== state.info.unit || QUIET.includes(j.view)) continue;
    if (j.poll) return j.poll.failed === j.poll.points ? ['error', 'refused'] : j.poll.failed ? ['warning', 'some values fail'] : ['ok', 'answers'];
    if (!ended(j)) { reading = reading || j.effect === 'READ'; continue; }
    if (j.code === 3) return ['error', j.notes.some(n => /connection refused/i.test(n)) ? 'refused' : 'no answer'];
    if ([0, 4, 6].includes(j.code)) return ['ok', 'answers'];
  }
  return reading ? ['busy', 'reading'] : ['quiet', 'not read'];
});

function job(data) {
  let j = jobs.find(x => x.id === data.job);
  if (!j) {
    j = shallowReactive({
      id: data.job, operation: data.operation, title: data.title, view: data.view, effect: data.effect, device: data.device, site: data.site, unit: data.unit,
      asked: 0, line: data.line, started: Date.parse(data.started), state: 'running', code: null, dropped: 0, attention: data.attention, notBack: data.notBack || [],
      notes: [], progress: null, checks: [], result: undefined, files: [], question: null, outcome: null, events: [],
      listening: null, metrics: null, writes: [], poll: null, keys: markRaw(new Set()), ended: null,
    });
    jobs.push(j);
    jobs.sort((a, b) => a.id - b.id);
    if (jobs.length > 60) {
      const old = jobs.findIndex(x => ended(x) && !x.attention);
      if (old >= 0 && old < jobs.length - 1) jobs.splice(old, 1);
    }
  }
  return j;
}

const more = (list, item) => (list.length >= MAX_KEPT ? list.slice(1) : list).concat([item]);

function progress(j, d) {
  switch (d.kind) {
    case 'scan': j.progress = d; break;
    case 'check': case 'step': j.checks = more(j.checks, d); break;
    case 'poll': j.poll = { time: Date.parse(d.time), failed: d.failed, points: d.points }; break;
    case 'listening': j.listening = d; break;
    case 'metrics': j.metrics = d; break;
    case 'write': j.writes = more(j.writes, { ...d, at: Date.now() }); break;
    default: j.events = more(j.events, d);
  }
}

export const keyOf = (unit, point) => unit + '|' + point;

/** Keeps a value, with its history. */
function value(d, time) {
  const key = keyOf(d.unit, d.point);
  let v = values.get(key);
  if (!v) {
    v = shallowReactive({ point: d.point, unit: d.unit, table: d.table, address: d.address, type: d.type, measure: d.measure,
      value: null, error: null, raw: null, time: 0, changed: 0, history: markRaw([]), first: true });
    values.set(key, v);
  }
  const different = v.value !== d.value || v.error !== d.error;
  if (time < v.time) return key;
  if (different && v.time) v.changed++;
  v.table = d.table; v.address = d.address; v.type = d.type; v.measure = d.measure;
  v.value = d.value; v.error = d.error; v.raw = d.raw; v.time = time;
  v.history.push([time, typeof d.value === 'boolean' ? Number(d.value) : typeof d.value === 'number' ? d.value : null]);
  if (v.history.length > MAX_HISTORY) v.history.splice(0, v.history.length - MAX_HISTORY);
  return key;
}

function event(e) {
  if (e.type === 'place') {
    // Another page changed the site, the device or a setting: this page must not work on the old one.
    if (!changing && e.data !== state.info.place) reload().then(() => say('Another page changed the site, the device or a setting.')).catch(x => say(x.message, true));
    return;
  }
  const j = e.type === 'state' ? job(e.data) : jobs.find(x => x.id === e.job);
  if (!j) return;
  const d = e.data;
  switch (e.type) {
    case 'state':
      j.state = d.state; j.code = d.code; j.dropped = d.dropped; j.attention = d.attention; j.notBack = d.notBack || [];
      if (d.state !== 'asking') j.question = null;
      if (ended(j)) {
        j.ended = Date.now();
        waiting.get(j.id)?.(j);
        waiting.delete(j.id);
        if (j.effect === 'LOCAL') refresh();
      }
      break;
    case 'question': j.asked = batch; j.question = { ...d, until: Date.now() + d.seconds * 1000 }; break;
    case 'dropped': j.dropped = d; break;
    case 'note': j.notes = more(j.notes, d); break;
    case 'progress': progress(j, d); break;
    case 'result':
      j.result = markRaw(typeof d === 'object' ? d : { text: d });
      if (j.operation === 'read') {
        const at = Date.now();
        d.values.forEach(v => value(v, at));
      }
      break;
    case 'file': j.files = j.files.concat([d]); break;
    case 'outcome':
      j.outcome = d;
      // The messages of the past come in one batch at a load: they are not news.
      if (!d.sent && j.asked !== batch) say('Not sent.');
      break;
    case 'read': j.attention = false; break;
    case 'line': j.keys.add(value(d, Date.parse(d.time))); break;
    default:
  }
}

let refreshing = false;
/** Reads the session again: a job changed the sites, the map or the certificates. */
async function refresh() {
  if (refreshing) return;
  refreshing = true;
  try {
    use(await post('/api/refresh', {}));
    await loadSites();
  } catch (e) {
    say(e.message, true);
  } finally {
    refreshing = false;
  }
}

/** Takes the answer of the server about the device. */
function use(info) {
  const other = info.name !== state.info.name || info.target !== state.info.target;
  state.info = info;
  if (other) values.clear();
  version.value++;
}

/** Reads the session again, without a change. */
async function reload() { use(await get('/api/info')); }

/** Reads the saved sites for the chooser and for the list of the bar. */
export const loadSites = () => get('/api/sites').then(s => { state.sites = s; }).catch(e => say(e.message, true));

/** Keeps a choice of the person for the next start: the help panel, the interval of Live, the last place. */
export const keep = what => post('/api/memory', what).catch(e => say(e.message, true));

/** One look at the device. On a serial line, the person starts it: another program can use the line. */
export function firstLook() {
  if (state.info.connected && !state.info.serial) start('identify').then(() => start('doctor')).catch(e => say(e.message, true));
}

let changing = 0;
/**
 * Asks the server for another site, device or setting. The server stops the live values of the page itself. When other
 * tasks work on the device, the page names them, and changes nothing before the person says so.
 */
async function move(path, body, stop = false) {
  changing++;
  try {
    use(await post(path, { ...body, live: Number(sessionStorage.getItem('live')) || null, stop }));
    return true;
  } catch (e) {
    if (!e.tasks) { say(e.message, true); return false; }
    return new Promise(done => { state.blocked = { tasks: e.tasks, done: yes => { state.blocked = null; done(yes ? move(path, body, true) : false); } }; });
  } finally {
    changing--;
  }
}

/** Goes to the last place of the site or the device that opened now. */
function opened() {
  state.alone = false;
  state.gone = null;
  const place = state.info.memory.place;
  // The person who opens a site from the list of the sites wants its device, not the list again.
  const [view, tab, ...item] = (!place || place.startsWith('site') ? 'device/overview' : place).split('/');
  go(view + (tab ? '/' + tab : ''), item.join('/'));
  firstLook();
  loadSites();
}

/** Works on a device that the person typed, or on a site; gives whether it is valid. */
export async function connect({ site, args }) {
  const done = await (site ? move('/api/settings', { site }) : move('/api/connect', { arguments: args }));
  if (done) opened();
  return done;
}

/** Closes the site and the device. */
export async function leave() {
  if (state.info.connected || state.info.site) { if (!await move('/api/settings', { site: null })) return false; }
  state.alone = true;
  go('site/devices');
  return true;
}

/** Goes back to the device that the command line named. */
export async function backToStart() {
  if (await move('/api/settings', { start: true })) opened();
}

export const forget = () => post('/api/forget', {}).then(use).then(loadSites).catch(e => say(e.message, true));

/** Stops the program. The page says so and follows nothing any more. */
export async function quit() {
  try {
    await post('/api/quit', { jobs: true });
    state.quit = true;
    source?.close();
  } catch (e) { say(e.message, true); }
}

/** Changes the unit or the settings; gives whether the server took them. */
export const settings = change => move('/api/settings', change);

/** Another unit behind the same address. */
export async function openUnit(unit) {
  if (!await settings({ unit: String(unit) })) return;
  state.gone = null;
  go('device/overview');
  firstLook();
}

const REDRAW = 100;
let inbox = [];
let pending = null;
let taken = 0;
let batch = 0;
/** Takes all messages that came: a fast watch sends more of them than a page can draw one by one. */
function take() {
  const all = inbox;
  inbox = [];
  pending = null;
  batch++;
  all.forEach(m => JSON.parse(m).forEach(event));
  version.value++;
  taken = Date.now();
}

let source = null;
function follow(after = '0') {
  let last = after;
  source = new EventSource(`/api/events?after=${last}`);
  source.onopen = () => { state.online = true; state.full = false; };
  source.onmessage = m => {
    state.online = true;
    last = m.lastEventId || last;
    inbox.push(m.data);
    if (!pending) pending = setTimeout(take, Math.max(0, taken + REDRAW - Date.now()));
  };
  source.onerror = () => {
    state.online = false;
    if (source.readyState === EventSource.CLOSED) {
      state.full = true;
      setTimeout(() => { if (!state.quit) follow(last); }, 3000);
    }
  };
}

/** Loads the session and follows the jobs. */
export async function load() {
  setInterval(() => { state.now = Date.now(); }, 1000);
  window.addEventListener('beforeunload', e => {
    if (!state.quit && jobs.some(j => !ended(j) && (j.effect.endsWith('CHANGE') || j.state === 'asking'))) e.preventDefault();
  });
  try {
    const [info, operations] = await Promise.all([get('/api/info'), get('/api/operations')]);
    state.info = info;
    state.operations = operations.operations.concat([operations.connect]);
    state.help = info.memory.help;
    state.live = info.memory.live || '1s';
    await loadSites();
    if (info.memory.problem) say(info.memory.problem, true);
    state.ready = true;
    follow();
  } catch (e) {
    state.failure = e.message;
  }
}
