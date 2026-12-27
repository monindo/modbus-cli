// The diagnostic functions of a serial device, the commands of its communication, and a request that a person writes.
import { exceptionOf } from '../help.js';
import { ended, last, run, say, state, texts } from '../core.js';
import { bits, safe, show } from '../format.js';
import { begin, button, CommandLine, empty, facts, lockLine, locked, named, note, outcome, pane, task } from '../parts.js';

const { h, ref } = Vue;
const READS = [['diag status', 'Status'], ['diag counters', 'Counters'], ['diag echo', 'Echo']];
const NAMES = { diagnosticRegister: 'Diagnostic register', exceptionStatus: 'Exception status', status: 'Status word', eventCount: 'Events', messageCount: 'Messages', events: 'Event bytes, the newest first' };
const values = j => {
  const { schema, unit, values: inner, ...rest } = j.result;
  void schema;
  void unit;
  return facts(Object.entries(inner && typeof inner === 'object' ? inner : rest).map(([k, v]) => [NAMES[k] || named(k),
    ['diagnosticRegister', 'exceptionStatus'].includes(k) && typeof v === 'number' ? `${v}  (${bits(v)})` : typeof v === 'object' && v !== null ? safe(JSON.stringify(v)) : show(v)]));
};

const busy = ref(false);
/** Reads the status, the counters and an echo, one after the other. */
async function again() {
  if (busy.value) return;
  busy.value = true;
  try { for (const [name] of READS) await run(name); } catch (e) { say(e.message, true); } finally { busy.value = false; }
}

const CONTROLS = [
  ['restart', 'Restart…', 'Restarts the communication of the device and clears its counters. It does not answer for a moment.'],
  ['listen-only', 'Listen only…', 'The device stops answering, until a restart.'],
  ['clear-counters', 'Clear the counters…', 'Sets the counters and the diagnostic register to 0.'],
  ['clear-overrun', 'Clear the overrun…', 'Clears the overrun counter and its flag.'],
];

const Body = {
  setup: () => () => {
    const jobsOf = READS.map(([name, title]) => [title, last(name)]);
    const none = jobsOf.every(([, j]) => j && ended(j) && j.code === 4 && exceptionOf(texts(j)) === 1);
    const control = last('diag control');
    return [
      pane({ title: 'Diagnostics of the serial line', lead: 'The status, the counters and an echo: functions 7, 8, 11 and 12. Reads only.', 'data-operation': 'diag counters',
        'data-state': busy.value ? 'running' : jobsOf.some(([, j]) => j) ? 'done' : 'none' }, [
        state.info.serial ? null : h('p', { class: 'hint' }, 'The standard has these functions for devices on a serial line. Many TCP devices do not have them.'),
        none ? note('info', [h('strong', 'This device does not have the diagnostic functions. '), 'It answered each of them with exception 1. This is usual on TCP, and it is not a fault of the line.'])
          : jobsOf.some(([, j]) => j) ? h('div', { class: 'columns columns-3' }, jobsOf.map(([title, j]) => h('div', { key: title, class: 'stack' }, [h('h3', title), j ? (j.result ? values(j) : outcome(j)) : h('p', { class: 'hint' }, 'Not read yet')])))
            : empty('Not read yet', 'Three short requests. A device that does not have a function answers with an exception.', [button('Read', again, { kind: 'flat', name: 'refresh', disabled: busy.value })]),
        h(CommandLine, { name: 'diag status', also: ['diag counters', 'diag echo'], args: () => ({}) }),
      ]),
      pane({ title: 'Control the communication', about: 'listenOnly', lead: 'Changes how the device communicates. You type the name of the device to confirm. The page cannot undo these commands.', 'data-operation': 'diag control' }, [
        locked('diag control') ? lockLine() : h('ul', { class: 'choices' }, CONTROLS.map(([action, label, text]) => h('li', { key: action }, [
          button(label, () => begin('diag control', { action }), { kind: 'change', disabled: Boolean(control && !ended(control)) }), h('span', text),
        ]))),
        control ? outcome(control) : null,
      ]),
      pane({ title: 'User-defined function', about: 'custom', lead: 'A request that you write yourself. The page cannot know its effect, or undo it: you type the name of the device to confirm.' }, [
        task('raw', { main: ['function', 'data'], label: 'Send…', hints: { function: 'Such as 65. From 1 to 127', data: 'Hexadecimal bytes, such as 01 0A FF. Empty: no data' }, result: values }),
      ]),
    ];
  },
};

export default { title: 'Diagnostics', body: Body, again };
