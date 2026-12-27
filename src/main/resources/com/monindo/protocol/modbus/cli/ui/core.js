// The state of the page: the session, the jobs with their events, and the last values.
const { computed, reactive, shallowReactive, markRaw } = Vue;

export const state = reactive({
  info: null, operations: [], ready: false, failure: null, online: false, full: false, view: 'connect', tabs: {}, now: Date.now(),
  message: null, palette: false, panel: false, help: false, dark: false, draft: null, quit: false, preset: {},
});

/** Opens a view, or a tab of a view: `device`, or `device/points`. */
export const go = route => { location.hash = route; };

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
    throw new Error('modbus ui does not answer. Start it again.');
  }
  let body = null;
  if ((response.headers.get('Content-Type') || '').startsWith('application/json')) body = await response.json();
  if (response.status === 401) throw new Error('The key of the session is not valid any more. Open the address that modbus ui printed, or start it again.');
  if (!response.ok) throw new Error(body?.error || `The request failed (${response.status}).`);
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
  const made = await post('/api/jobs', { operation: name, arguments: filled(args), typed });
  return job(made);
}

/** Starts an operation and waits for its end; gives the job. */
export async function run(name, args = {}) {
  const j = await start(name, args);
  return ended(j) ? j : new Promise(done => waiting.set(j.id, done));
}

export const cancel = j => post('/api/jobs/cancel', { job: j.id }).catch(e => say(e.message, true));

// ---- jobs

export const ended = j => j.state === 'done' || j.state === 'failed';

/** Whether a job is about the device that is open, or about no device. A job of a site that it names is always shown. */
export function here(j) {
  const o = operation(j.operation);
  return !o || !j.device || j.device === state.info?.name || o.args.some(a => a.name === 'site');
}

/** The newest job of an operation, or of one of several, for the device that is open. */
export function last(...names) {
  for (let i = jobs.length - 1; i >= 0; i--) if (names.includes(jobs[i].operation) && here(jobs[i])) return jobs[i];
  return null;
}

/** The messages of a job, without the name of the program. */
export const texts = j => j.notes.map(n => n.replace(/^(modbus|error|note|warning): /, '').replace(/^Run 'modbus .* to see the options\.$/, '')).filter(n => n);

const QUIET = ['map', 'servers', 'settings', 'changes'];
/** The health of the device that is open: the newest result that says if it answers. A kind of chip, and a word. */
export const health = computed(() => {
  if (!state.info?.connected) return ['quiet', 'no device'];
  for (let i = jobs.length - 1; i >= 0; i--) {
    const j = jobs[i];
    if (j.effect === 'SERVER' || j.effect === 'LOCAL' || j.device !== state.info.name || QUIET.includes(j.view)) continue;
    if (j.poll) return j.poll.failed === j.poll.points ? ['error', 'no values'] : j.poll.failed ? ['warning', 'some points fail'] : ['ok', 'answers'];
    if (!ended(j)) continue;
    if (j.code === 3) return ['error', 'no answer'];
    if ([0, 4, 6].includes(j.code)) return ['ok', 'answers'];
  }
  return ['quiet', 'not checked'];
});

function job(data) {
  let j = jobs.find(x => x.id === data.job);
  if (!j) {
    j = shallowReactive({
      id: data.job, operation: data.operation, title: data.title, view: data.view, effect: data.effect, device: data.device,
      line: data.line, started: Date.parse(data.started), state: 'running', code: null, dropped: 0, attention: false,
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
  const j = e.type === 'state' ? job(e.data) : jobs.find(x => x.id === e.job);
  if (!j) return;
  const d = e.data;
  switch (e.type) {
    case 'state':
      j.state = d.state; j.code = d.code; j.dropped = d.dropped; j.attention = d.attention;
      if (d.state !== 'asking') j.question = null;
      if (ended(j)) {
        j.ended = Date.now();
        waiting.get(j.id)?.(j);
        waiting.delete(j.id);
        if (j.effect === 'LOCAL') refresh();
      }
      break;
    case 'question': j.question = { ...d, until: Date.now() + d.seconds * 1000 }; break;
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
    case 'outcome': j.outcome = d; break;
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
    state.info = await post('/api/refresh', {});
  } catch (e) {
    say(e.message, true);
  } finally {
    refreshing = false;
  }
}

/** Takes the answer of the server about the device. */
function use(info) {
  const other = info.name !== state.info.name;
  state.info = info;
  if (other) values.clear();
  version.value++;
}

/** One look at the device. On a serial line, the person starts it: another program can use the line. */
export function firstLook() {
  if (state.info.connected && !state.info.serial) start('identify').then(() => start('doctor')).catch(e => say(e.message, true));
}

/**
 * Stops the live values of the page and waits for their end. The server refuses another device or setting while a job
 * works on the device; the reading that the page started itself must not keep the person from it.
 */
async function free() {
  const j = jobs.find(x => x.id === Number(sessionStorage.getItem('live')) && x.operation === 'watch' && !ended(x));
  if (j) await new Promise(done => { waiting.set(j.id, done); post('/api/jobs/cancel', { job: j.id }).catch(done); });
}

/** Works on a device that the person typed, or on a site; gives whether it is valid. */
export async function connect({ site, args }) {
  try {
    await free();
    use(await (site ? post('/api/settings', { site }) : post('/api/connect', { arguments: args })));
  } catch (e) {
    say(e.message, true);
    return false;
  }
  go('device/overview');
  firstLook();
  return true;
}

export const forget = () => post('/api/forget', {}).then(use).catch(e => say(e.message, true));

/** Stops the program. The page says so and follows nothing any more. */
export async function quit() {
  try {
    await post('/api/quit', { jobs: true });
    state.quit = true;
    source?.close();
  } catch (e) { say(e.message, true); }
}

/** Changes the target or the settings. */
export async function settings(change) {
  try {
    await free();
    use(await post('/api/settings', change));
    return true;
  } catch (e) {
    say(e.message, true);
    return false;
  }
}

const REDRAW = 100;
let inbox = [];
let pending = null;
let taken = 0;
/** Takes all messages that came: a fast watch sends more of them than a page can draw one by one. */
function take() {
  const all = inbox;
  inbox = [];
  pending = null;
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
    if (!state.quit && jobs.some(j => !ended(j))) e.preventDefault();
  });
  try {
    const [info, operations] = await Promise.all([get('/api/info'), get('/api/operations')]);
    state.info = info;
    state.operations = operations.operations.concat([operations.connect]);
    state.ready = true;
    follow();
  } catch (e) {
    state.failure = e.message;
  }
}
