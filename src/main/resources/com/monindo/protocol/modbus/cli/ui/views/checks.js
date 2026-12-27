// The checks of a device: a checkout plan of the installation, and how the device follows the protocol.
import { ended, last, post, run, say, state } from '../core.js';
import { safe, show } from '../format.js';
import { button, chip, form, icon, note, pane, rows, seg, task } from '../parts.js';

const { h, reactive } = Vue;
const right = title => ({ title, right: true });
const view = reactive({ kind: 'checkout' });
const KINDS = [['checkout', 'Checkout plan'], ['reads', 'Read checks'], ['writes', 'Write checks']];
const TONE = { pass: 'ok', fail: 'error', error: 'error', 'not-applicable': 'quiet', 'not-run': 'quiet', anomaly: 'warning' };
const FIRST = { fail: 0, anomaly: 1 };

const counted = list => {
  const count = {};
  list.forEach(c => { count[c.outcome || c.status] = (count[c.outcome || c.status] || 0) + 1; });
  return count;
};
/** The sentence of a result: how many of each verdict. */
const verdict = list => {
  const count = counted(list);
  const bad = (count.fail || 0) + (count.error || 0);
  return [bad ? 'error' : count.anomaly ? 'warning' : 'ok', Object.entries(count).map(([k, n]) => `${n} ${k}`).join(', ') + '.'];
};

function verdicts(j) {
  const list = (j.result?.checks || j.checks).slice().sort((a, b) => (FIRST[a.outcome] ?? 2) - (FIRST[b.outcome] ?? 2));
  return [
    rows('Verdicts', ['Verdict', 'Check', right('Function'), 'Target', 'Expected', 'Answer'], list.map(c => [chip(TONE[c.outcome] || 'warning', safe(c.outcome)), safe(c.check), show(c.function), h('span', { class: 'mono' }, safe(c.target || '')), safe(c.expected),
      [safe(c.actual || ''), c.reason ? h('div', { class: 'quiet' }, safe(c.reason)) : null]])),
    j.result?.anomalies?.length ? note('warning', `${j.result.anomalies.length} protocol anomalies are in the report.`) : null,
  ];
}

const live = name => () => {
  const j = last(name);
  return j && !ended(j) && j.checks.length ? h('div', { class: 'result' }, name === 'checkout' ? steps(j.checks) : verdicts(j)) : null;
};
const privacy = () => note('lock', 'A report holds the address, the names and the values of the device. The page does not send it: you decide who gets it.');

/** Values that a job did not put back: they stay on the screen until the person says that they read them. */
export function kept(j) {
  const list = j.result?.notRestored || [];
  if (!list.length) return null;
  return note('error', [h('strong', 'These values are not back in the device:'), h('ul', { class: 'notes' }, list.map((x, i) => h('li', { key: i }, safe(typeof x === 'object' ? JSON.stringify(x) : x)))),
    h('p', { class: 'todo' }, [h('strong', 'What to do: '), 'Write the values before yourself, or use Undo in Changes.'])],
  j.attention ? [button('I have read this', () => post('/api/jobs/read', { job: j.id }).then(() => { j.attention = false; }).catch(e => say(e.message, true)), { kind: 'flat' })] : null);
}

const steps = list => rows('Points of the plan', ['State', 'Point', 'Expected', 'Read'], list.map(p => [chip(TONE[p.status] || 'warning', safe(p.status)), safe(p.name), safe(p.expected), safe(p.actual)]));

const checkout = () => pane({ title: 'Checkout plan', about: 'checkout', lead: 'Commands each point of your plan, compares what follows, then writes the values before back. Changes the device: you see each change first.' }, [
  task('checkout', { main: ['plan', 'report', 'junit'], label: 'Run the plan…', labels: { plan: 'Plan', report: 'Make a report to print', junit: 'Make a JUnit file' }, hints: { plan: 'A YAML file that lists the points to command and to read' },
    before: live('checkout'), summary: j => verdict(j.result.points), result: j => [kept(j), steps(j.result.points)] }),
]);

const reads = () => pane({ title: 'Read checks', about: 'exception', lead: 'Tries each read function at its limits, to see how the device follows the protocol. Reads only. The checks need the line for themselves.' }, [
  task('probe', { main: ['ranges', 'record', 'fifo', 'report'], label: 'Run', icon: 'run', primary: true, labels: { ranges: 'Also read these ranges', record: 'Also read this file record', fifo: 'Also read the queue at address', report: 'Make a report' },
    before: live('probe'), summary: j => verdict(j.result.checks), result: verdicts }),
  privacy(),
]);

const writes = () => {
  const plan = last('probe-write plan');
  const f = form('probe-write');
  const picked = () => String(f.points || '').split(',').map(x => x.trim()).filter(x => x);
  const toggle = name => { f.points = (picked().includes(name) ? picked().filter(x => x !== name) : picked().concat([name])).join(', '); };
  return pane({ title: 'Write checks', about: 'plan', lead: 'Writes other values to each point that you choose, several times, then the value before. Changes the device. For a test bench only: you type the name of the device to confirm.' }, [
    state.info.readOnly ? null : h('div', { class: 'stack', 'data-operation': 'probe-write plan' }, [
      h('div', { class: 'actions' }, [button('Which points can be written?', () => run('probe-write plan').catch(e => say(e.message, true)), { name: 'points' }), h('span', { class: 'hint' }, 'It sends nothing.')]),
      plan?.result?.points ? rows('Points that can be written', [{ title: 'Check', hidden: true }, 'Point', 'Address', 'Type'], plan.result.points.map(p => [
        h('button', { type: 'button', class: 'tick', role: 'checkbox', 'aria-checked': picked().includes(p.name), 'aria-label': `Check ${safe(p.name)}`, onClick: () => toggle(p.name) }, icon(picked().includes(p.name) ? 'checkOn' : 'checkOff')),
        safe(p.name), h('span', { class: 'mono' }, safe(p.address)), safe(p.type)])) : null,
    ]),
    task('probe-write', { main: ['points', 'ranges', 'report'], label: 'Run the checks…', labels: { points: 'Points to check', ranges: 'Ranges to check', report: 'Make a report' }, hints: { points: 'Names of the map, with a comma between them' },
      before: live('probe-write'), summary: j => verdict(j.result.checks), result: j => [kept(j), verdicts(j)] }),
    privacy(),
  ]);
};

const Body = {
  setup: () => () => [
    seg('Kind of check', KINDS, view.kind, k => { view.kind = k; }),
    { checkout, reads, writes }[view.kind](),
  ],
};

export default { title: 'Checks', body: Body };
