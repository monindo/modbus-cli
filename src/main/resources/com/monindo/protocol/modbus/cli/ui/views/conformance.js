// How the open device follows the protocol: the read checks, and the write checks for a test bench.
import { ended, last, run, say, state } from '../core.js';
import { safe, show } from '../format.js';
import { button, chip, form, icon, note, pane, rows, seg, task } from '../parts.js';
import { TONE, verdict } from './checks.js';

const { h, reactive } = Vue;
const right = title => ({ title, right: true });
const view = reactive({ kind: 'reads' });
const KINDS = [['reads', 'Read checks'], ['writes', 'Write checks']];
const FIRST = { fail: 0, anomaly: 1 };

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
  return j && !ended(j) && j.checks.length ? h('div', { class: 'result' }, verdicts(j)) : null;
};
const privacy = () => note('lock', 'A report holds the address, the names and the values of the device. The page does not send it: you decide who gets it.');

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
      before: live('probe-write'), summary: j => verdict(j.result.checks), result: verdicts }),
    privacy(),
  ]);
};

const Body = {
  setup: () => () => [
    seg('Kind of check', KINDS, view.kind, k => { view.kind = k; }),
    { reads, writes }[view.kind](),
  ],
};

export default { title: 'Checks', body: Body };
