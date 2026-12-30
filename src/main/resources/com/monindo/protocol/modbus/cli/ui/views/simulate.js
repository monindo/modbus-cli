// What listens on this computer: a simulated device, served values, and a gateway to the open device.
import { cancel, connect, ended, jobs, state } from '../core.js';
import { clock, moment, safe, show } from '../format.js';
import { button, chip, copyLine, empty, facts, form, note, notes, pane, rows, seg, task } from '../parts.js';

const { h, reactive } = Vue;
const view = reactive({ source: 'room' });
const KIND = { sim: 'sim', serve: 'serve', 'gateway run': 'gateway' };
const running = kind => jobs.filter(j => j.effect === 'SERVER' && !ended(j) && KIND[j.operation] === kind);
const mark = kind => { const n = running(kind).length; return n ? `${n} on` : null; };

/** The address that a program of this computer uses to reach a server that listens. */
const local = where => String(where).replace(/^(0\.0\.0\.0|\[?::\]?)(?=:)/, '127.0.0.1');

/** A server that runs: where it listens, who may write, what it did, and Stop. */
function card(j) {
  const l = j.listening;
  const people = j.events.filter(e => e.type);
  const secure = / --tls-files[ =]/.test(j.line);
  return pane({ key: j.id, title: l ? `${j.title} on ${safe(l.where)}` : j.title, lead: `Started ${moment(j.started)}. It runs until you stop it, or until the program stops.`, 'data-server': j.operation, 'data-state': l ? 'listening' : 'starting',
    actions: [
      chip(l ? 'ok' : 'busy', l ? 'listens' : 'starts'),
      l && j.operation === 'sim' && !secure && !/ --serial/.test(j.line) ? button('Open it as a device', () => connect({ args: { tcp: local(l.where), unit: l.units?.[0] } }), { name: 'go' }) : null,
      button('Stop', () => cancel(j), { name: 'stop', disabled: j.state === 'stopping' }),
    ] }, [
    facts([
      l ? ['Units', show(l.units), 'unit'] : null,
      l ? ['Writes', l.writes ? chip('warning', 'allowed for the named clients') : 'refused', 'writers'] : null,
      j.operation === 'gateway run' ? ['Forwards to', safe(j.device)] : null,
      j.metrics ? ['Metrics', copyLine(`http://${j.metrics.where}/metrics`)] : null,
    ]),
    j.writes.length ? [h('h3', 'Forwarded writes'), rows('Forwarded writes', ['Time', 'Client', { title: 'Unit', right: true }, { title: 'Function', right: true }, 'Address', 'Values', 'Result'], j.writes.slice().reverse().map(w =>
      [clock(w.at), safe(w.client || ''), show(w.unit), show(w.function), show(w.address), show(w.sent), chip(w.result === 'ok' ? 'ok' : 'error', safe(w.result))]))] : null,
    people.length ? [h('h3', 'Clients'), rows('Events', ['Event', 'Client', 'Detail'], people.slice(-20).reverse().map(e => [safe(e.type.toLowerCase().replaceAll('_', ' ')), safe(e.peer), safe(e.detail)]))] : null,
    notes(j),
    h('div', { class: 'fold fold-quiet' }, copyLine(j.line)),
  ]);
}

/** Who can reach the address of the form. */
const reach = name => () => {
  const listen = form(name).listen || '127.0.0.1:1502';
  const near = /^(127\.|localhost|\[?::1)/.test(listen);
  return note(near ? 'lock' : 'warning', near ? `Listens on ${safe(listen)}: only programs of this computer can connect.` : `Listens on ${safe(listen)}: other computers can connect. Name the clients that may.`);
};
const hide = () => (state.info.port ? [] : ['line']);
const LABELS = { listen: 'Listen on', allowWrite: 'Clients that may write', allowFrom: 'Clients that may connect', duration: 'Stop after', line: 'Listen on the serial line of the open device', unit: 'Unit of the server' };

const SOURCES = [['room', 'A boiler room'], ['map', 'The point map'], ['snapshot', 'A snapshot'], ['file', 'A simulation file']];
const ABOUT = {
  room: 'A boiler room with values that move: enough to try each view of the page.',
  map: 'The points of the map of the site, with values that you can write.',
  snapshot: 'The items of a snapshot: a copy of a real device, at the time of the snapshot.',
  file: 'Your own device, as a YAML file: its points, their values and how they move.',
};

function sim() {
  const f = form('sim');
  const s = view.source === 'map' && !state.info.profile ? 'room' : view.source;
  return [
    running('sim').map(card),
    pane({ title: 'Simulate a device', about: 'listen', lead: 'A device on this computer, to try the page or a client without a real device.' }, [
      seg('What to simulate', SOURCES.filter(([k]) => k !== 'map' || state.info.profile), s, k => { view.source = k; }),
      h('p', { class: 'hint' }, ABOUT[s]),
      task('sim', { main: [...(s === 'snapshot' ? ['from'] : s === 'file' ? ['file'] : []), 'listen', 'allowWrite'], hide: ['file', 'from', 'map', ...hide()].filter(n => !(s === 'snapshot' && n === 'from') && !(s === 'file' && n === 'file')),
        fixed: () => ({ map: s === 'map', file: s === 'file' ? f.file : null, from: s === 'snapshot' ? f.from : null }), label: 'Start', icon: 'run', primary: true, many: true, labels: { ...LABELS, from: 'Snapshot', file: 'Simulation file' },
        hints: { listen: 'Empty: 127.0.0.1:1502, this computer only' }, before: reach('sim'), job: () => null }),
    ]),
  ];
}

const checked = j => (j.result.sources.length ? rows('Sources', Object.keys(j.result.sources[0]).map(k => safe(k)), j.result.sources.map(x => Object.values(x).map(v => (typeof v === 'object' && v !== null ? safe(JSON.stringify(v)) : show(v))))) : null);

function serve() {
  if (!state.info.serveFiles.length) {
    return [running('serve').map(card), pane({ title: 'Serve a configuration' }, [
      empty('No configuration was named', 'A configuration can start programs of this computer. Therefore the page runs only the files that you name at the start, in a terminal:'),
      copyLine('modbus ui --serve-config serve.yaml'),
    ])];
  }
  const f = form('serve');
  return [
    running('serve').map(card),
    pane({ title: 'Serve a configuration', about: 'listen', lead: 'Publishes values of programs, files and HTTP addresses as a Modbus device. A configuration can start programs of this computer.' }, [
      task('serve', { main: ['config', 'listen', 'allowWrite', 'metrics'], hide: hide(), label: 'Start', icon: 'run', primary: true, many: true, labels: { ...LABELS, reload: 'Load the file again when it changes', metrics: 'Metrics on' },
        hints: { listen: 'Empty: 127.0.0.1:1502, this computer only' }, before: reach('serve'), job: () => null }),
      h('h3', 'Check the configuration first'),
      h('p', { class: 'hint' }, 'Reads each source once, and starts nothing that listens. It starts the programs of the sources.'),
      task('serve check', { hide: ['config', 'unit'], fixed: () => ({ config: f.config }), label: 'Check', disabled: f.config === '' || f.config === null ? 'Choose a configuration first' : false, result: checked,
        summary: j => (j.result.sources.length ? `${j.result.sources.length} sources were read.` : 'The configuration is valid. It has no source to read.') }),
    ]),
  ];
}

function gateway() {
  const i = state.info;
  return [
    running('gateway').map(card),
    pane({ title: i.connected ? `Gateway to ${safe(i.name)}` : 'Gateway', about: 'writers', lead: i.connected ? `Lets TCP clients reach ${safe(i.name)} through this computer. Each write is refused until you name a client or a role.` : 'Lets TCP clients reach the open device through this computer.' }, [
      i.serial ? h('p', { class: 'hint' }, 'The gateway needs the serial line for itself: stop the other tasks of the device first.') : null,
      task('gateway run', { main: ['units', 'listen', 'allowFrom', 'allowWrite'], label: 'Start', icon: 'run', primary: true, many: true, labels: { ...LABELS, units: 'Units to forward', listenTls: 'Certificates' },
        hints: { units: 'Such as 1-10', listen: 'Empty: 127.0.0.1:1502, this computer only' }, before: reach('gateway run'), job: () => null }),
    ]),
  ];
}

const Body = { props: { tab: String }, setup: p => () => ({ serve, gateway }[p.tab] || sim)() };

export default {
  title: 'Simulate', lead: 'Be a device, publish values, or let clients reach the open device through this computer.', body: Body,
  tabs: () => [['devices', 'Devices', mark('sim')], ['serve', 'Serve a configuration', mark('serve')], ['gateway', 'Gateway', mark('gateway')]],
};
