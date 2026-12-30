// The checks of the site: the setup of this computer and the way to the device, and a checkout plan of the installation.
import { ended, last, state } from '../core.js';
import { safe } from '../format.js';
import { chip, pane, rows, task } from '../parts.js';

const { h } = Vue;
export const TONE = { pass: 'ok', fail: 'error', error: 'error', 'not-applicable': 'quiet', 'not-run': 'quiet', anomaly: 'warning' };
const STATUS = { ok: 'ok', warning: 'warning', fail: 'error', error: 'error', failed: 'error' };

const counted = list => {
  const count = {};
  list.forEach(c => { count[c.outcome || c.status] = (count[c.outcome || c.status] || 0) + 1; });
  return count;
};
/** The sentence of a result: how many of each verdict. */
export const verdict = list => {
  const count = counted(list);
  const bad = (count.fail || 0) + (count.error || 0);
  return [bad ? 'error' : count.anomaly || count['not-run'] ? 'warning' : 'ok', Object.entries(count).map(([k, n]) => `${n} ${k}`).join(', ') + '.'];
};

/** The lines of a check of the setup. Each failure says what to do. */
export const setupLines = j => h('ul', { class: 'check-list' }, j.result.checks.map(c => h('li', { key: c.check, class: 'check-line' }, [
  chip(STATUS[c.status] || 'quiet', safe(c.status)), h('div', [h('strong', safe(c.check)), h('span', { class: 'quiet' }, ` ${safe(c.detail)}`), c.fix ? h('p', { class: 'todo' }, [h('strong', 'What to do: '), safe(c.fix)]) : null]),
])));

const setup = () => pane({ title: 'Check the setup', about: 'timeout', lead: 'This computer, the site profile, the certificates, the way to the device, and one read. Reads only.' }, [
  task('doctor', { label: 'Check the setup', icon: 'checks', primary: true, result: setupLines,
    summary: j => { const bad = j.result.checks.filter(c => STATUS[c.status] === 'error').length; return bad ? ['error', `${bad} of ${j.result.checks.length} checks failed.`] : `${j.result.checks.length} checks, no failure.`; } }),
]);

const steps = list => rows('Points of the plan', ['State', 'Point', 'Expected', 'Read'], list.map(p => [chip(TONE[p.status] || 'warning', safe(p.status)), safe(p.name), safe(p.expected), safe(p.actual)]));
const live = () => { const j = last('checkout'); return j && !ended(j) && j.checks.length ? h('div', { class: 'result' }, steps(j.checks)) : null; };

const checkout = () => pane({ title: 'Checkout plan', about: 'checkout', lead: 'Commands each point of your plan, compares what follows, then writes the values before back. Changes the device: you see each change first.' }, [
  task('checkout', { main: ['plan', 'report', 'junit'], label: 'Run the plan…', labels: { plan: 'Plan', report: 'Make a report to print', junit: 'Make a JUnit file' }, hints: { plan: 'A YAML file that lists the points to command and to read' },
    before: live, summary: j => { const [kind, text] = verdict(j.result.points); const n = j.notBack.length; return n ? ['error', `${text} ${n === 1 ? 'A value is' : `${n} values are`} not back.`] : [kind, text]; }, result: j => steps(j.result.points) }),
]);

const Body = { props: { tab: String }, setup: p => () => (p.tab === 'checkout' ? checkout() : setup()) };

export default {
  title: 'Checks', body: Body, tabs: [['setup', 'Setup'], ['checkout', 'Checkout plan']],
  get lead() { return state.info.connected ? 'The way to the device, and a plan of the installation.' : 'The setup of this computer, and a plan of the installation.'; },
};
