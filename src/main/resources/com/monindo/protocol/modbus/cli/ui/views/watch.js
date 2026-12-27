// Recordings: points that a job reads at an interval, with their trends and a file.
import { cancel, ended, go, here, jobs, values, version, state } from '../core.js';
import { address, age, clock, millis, moment, safe } from '../format.js';
import { button, empty, Grid, older, outcome, pane, saves, spark, tabs, task, Trend } from '../parts.js';
import { reading, valueCell } from './points.js';

const { h, reactive } = Vue;
const V = Vuetify.components;
const view = reactive({ job: null, chosen: [], span: 300000 });
const MOST = 6;
const every = j => millis(/--poll=(\S+)/.exec(j.line)?.[1]) || 1000;
const SPANS = [[60000, '1 minute'], [300000, '5 minutes'], [900000, '15 minutes'], [3600000, '1 hour']].map(([value, title]) => ({ value, title }));

function recording(j) {
  const points = [...j.keys].map(k => ({ key: k, v: values.get(k) })).filter(x => x.v);
  const chosen = view.chosen.length ? points.filter(x => view.chosen.includes(x.key)) : points.filter(x => typeof x.v.value === 'number').slice(0, 2);
  const end = ended(j) ? (j.poll?.time || state.now) : state.now;
  const range = x => {
    let lo = Infinity;
    let hi = -Infinity;
    for (const [, v] of x.v.history) if (v !== null) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
    return lo === Infinity ? ['', ''] : [String(lo), String(hi)];
  };
  const toggle = x => { const now = chosen.map(c => c.key); view.chosen = now.includes(x.key) ? now.filter(k => k !== x.key) : now.concat([x.key]).slice(-MOST); };
  return pane({ title: `Recording of ${moment(j.started)}`, lead: j.poll ? `${points.length} points, each ${safe(/--poll=(\S+)/.exec(j.line)?.[1] || '1s')}. Last reading at ${clock(j.poll.time)}${j.poll.failed ? `, ${j.poll.failed} without a value` : ''}.` : 'Waits for the first values.',
    'data-recording': j.id, actions: [
      h(V.VSelect, { modelValue: view.span, 'onUpdate:modelValue': v => { view.span = v; }, class: 'field field-small', label: 'Time of the trends', hideDetails: true, items: SPANS }),
      ended(j) ? null : button('Stop', () => cancel(j), { name: 'stop', disabled: j.state === 'stopping' }),
    ] }, [
    ended(j) ? outcome(j, { summary: () => ['quiet', 'The recording is ended. Its values stay on the screen.', 'ended'] }) : older(j),
    saves(j),
    points.length ? h('div', { class: 'columns' }, chosen.filter(x => x.v.history.some(p => p[1] !== null)).map(x => h(Trend, { key: x.key, history: x.v.history, end, span: view.span, title: x.v.point, unit: x.v.measure || '', tick: version.value }))) : null,
    points.length ? h(Grid, { label: 'Recorded points', rows: points, id: x => x.key, height: 420, open: toggle, tone: x => (chosen.includes(x) ? 'grid-selected' : null), columns: [
      { key: 'p', title: 'Point', cell: x => safe(x.v.point), sort: x => x.v.point },
      { key: 'v', title: 'Value', width: '150px', right: true, cell: x => valueCell(x.v, ended(j) ? { state: x.v.error ? 'error' : 'stale' } : reading(x.v, j, every(j))), sort: x => x.v.value },
      { key: 'm', title: 'Unit of measure', width: '130px', cell: x => safe(x.v.measure || '') },
      { key: 't', title: 'Last 2 minutes', width: '120px', cell: x => spark(x.v.history, end) },
      { key: 'lo', title: 'Minimum', width: '100px', right: true, cell: x => range(x)[0] },
      { key: 'hi', title: 'Maximum', width: '100px', right: true, cell: x => range(x)[1] },
      { key: 'c', title: 'Changed', width: '110px', right: true, cell: x => `${age(end - x.v.time)} ago`, sort: x => x.v.time },
      { key: 'a', title: 'Address', width: '95px', mono: true, cell: x => address(x.v.table, x.v.address) },
      { key: 'u', title: 'Unit', width: '60px', right: true, cell: x => String(x.v.unit) },
    ] }) : null,
    points.length ? h('p', { class: 'hint' }, `A click on a point shows or hides its trend, ${MOST} at most. The file holds each change, up to 32 MiB.`) : null,
  ]);
}

const Body = {
  setup: () => () => {
    void version.value;
    if (!state.info.connected) return pane({}, empty('No device is open', 'A recording reads the points of a device. Open one first.', [button('Site', () => go('connect'), { kind: 'flat' })]));
    const list = jobs.filter(j => j.operation === 'watch' && here(j)).reverse();
    const j = list.find(x => x.id === view.job) || list[0];
    const live = Number(sessionStorage.getItem('live'));
    return [
      pane({ title: 'New recording', about: 'every', lead: 'Reads points at an interval and keeps each change. Reads only. It goes on when you change the view.' }, [
        task('watch', { main: ['points', 'poll', 'duration'], label: 'Watch', icon: 'watch', primary: true, many: true, labels: { points: 'Points or addresses', poll: 'Interval', changes: 'Stop after this many changes', type: 'Type of the addresses' },
          hints: { points: state.info.points.length ? 'Empty: the points of the map, 1000 at most' : 'Such as hr:100 ir:0', poll: 'Such as 500ms or 5s', duration: 'Such as 10m. Empty: until you stop it' },
          job: () => null, started: x => { view.job = x.id; view.chosen = []; } }),
      ]),
      list.length > 1 ? tabs('Recordings', list.map(x => [x.id, x.id === live ? 'Live of Points' : `Recording ${x.id}`, ended(x) ? null : 'runs']), j.id, k => { view.job = k; view.chosen = []; }) : null,
      j ? recording(j) : pane({}, empty('Nothing is recorded yet', 'Name the points to follow, and press Watch. You then see their trends, and you can save each change as a CSV file.')),
    ];
  },
};

export default { title: 'Watch', lead: 'Values over time, with a recording to save. Reads only.', body: Body };
