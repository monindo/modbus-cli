// The raw items of the tables, with each way to read them, the bits of a register, queues and file records.
import { jobs, last, say, state } from '../core.js';
import { address, bits, hex, letters, reference, safe, show } from '../format.js';
import { begin, button, cell, detail, empty, facts, Fold, form, Grid, lockLine, locked, noDetail, pane, read, rows, seg, split, task, term } from '../parts.js';
import { addLine } from './map.js';

const { h, reactive } = Vue;
const V = Vuetify.components;
const right = title => ({ title, right: true });
const view = reactive({ at: null, name: '' });
const wrote = reactive({});
const TABLES = [['hr', 'Holding registers'], ['ir', 'Input registers'], ['coil', 'Coils'], ['di', 'Discrete inputs']];
const wordsOf = table => table === 'hr' || table === 'ir';

/** The arguments that the page adds to a read of a range: each type, when the range is small enough. */
const typed = () => { const f = form('dump'); return { interpret: wordsOf(f.table) && Number(f.count || 0) <= 1000 }; };
const again = () => begin('dump', read('dump', typed()));
function show1(table, from, count) {
  Object.assign(form('dump'), { table, from: String(from), count: String(count) });
  view.at = null;
  again();
}

/** The items and the ranges that the device refused, in the order of the addresses. */
const lines = r => r.items.map(([a, v]) => ({ a, v })).concat(r.errors.map(e => ({ a: e.address, count: e.count, error: e.error }))).sort((x, y) => x.a - y.a);

const read1 = j => {
  const r = j.result;
  if (!r.items.length) return ['warning', `The device has no item in this range: ${safe(r.errors[0]?.error || 'no answer')}. Try another range or table, or find the addresses.`];
  return ['ok', `${r.items.length} items.${r.errors.length ? ` The device has no items in ${r.errors.length} ${r.errors.length === 1 ? 'part' : 'parts'} of the range: this is normal.` : ''}`];
};

const found = j => {
  const r = j.result;
  return r.ranges.length ? `${r.ranges.length} ${r.ranges.length === 1 ? 'range answers' : 'ranges answer'}, after ${r.requests} requests.${r.truncated ? ' The search stopped at its limit of requests: make the range smaller.' : ''} A click reads a range.`
    : ['warning', 'No address answers. Try another unit, or a larger range.'];
};
const ranges = j => (j.result.ranges.length ? h('div', { class: 'chips' }, j.result.ranges.map(x => h('button', {
  key: `${x.table}${x.from}`, type: 'button', class: 'pick', onClick: () => show1(x.table, x.from, x.to - x.from + 1), 'aria-label': `Read ${x.table} ${x.from} to ${x.to}`,
}, [h('strong', x.table), ` ${x.from}–${x.to}`, h('span', { class: 'hint' }, ` ${x.to - x.from + 1}`)]))) : null);

// ---- the detail of a register

/** The bits to set and to clear. A click goes from "keep" to the other state, then back. */
function editor(word) {
  const f = form('mask-write', 'register');
  const list = k => String(f[k] || '').split(/[\s,]+/).filter(x => x);
  const click = b => {
    const n = String(b);
    const isOn = Boolean(word >> b & 1);
    const set = list('set').filter(x => x !== n);
    const clear = list('clear').filter(x => x !== n);
    if (!list('set').includes(n) && !list('clear').includes(n)) (isOn ? clear : set).push(n);
    f.set = set.join(' ');
    f.clear = clear.join(' ');
  };
  return [
    h('div', { class: 'bits', role: 'group', 'aria-label': 'Bits 15 to 0' }, Array.from({ length: 16 }, (_, i) => 15 - i).map(b => {
      const now = word >> b & 1;
      const s = list('set').includes(String(b)) ? 'set' : list('clear').includes(String(b)) ? 'clear' : 'keep';
      const after = s === 'set' ? 1 : s === 'clear' ? 0 : now;
      return h('button', { key: b, type: 'button', class: ['bit', after && 'bit-on', s !== 'keep' && 'bit-changed'], 'aria-label': `Bit ${b}: ${now ? 'on' : 'off'}${s === 'keep' ? '' : `, to ${s}`}`, 'aria-pressed': s !== 'keep', onClick: () => click(b) }, [h('small', b), String(after)]);
    })),
    h('p', { class: 'hint' }, list('set').length + list('clear').length ? `To set: ${list('set').join(', ') || 'none'}. To clear: ${list('clear').join(', ') || 'none'}. The other bits stay.` : 'Click the bits to change. The other bits stay.'),
  ];
}

function sheet(r, x) {
  const words = wordsOf(r.table);
  const at = address(r.table, x.a);
  const seen = r.interpreted?.find(i => i.address === x.a);
  const writable = r.table === 'hr' || r.table === 'coil';
  const add = v => {
    const name = view.name.trim() || `${r.table}-${x.a}`;
    addLine({ name, unit: r.unit, address: at, type: v?.type, order: v?.order, length: v?.type === 'string' ? v.registers : null });
    view.name = '';
    say(`${name} is in the draft of the point map.`);
  };
  const mask = form('mask-write', 'register');
  return detail({ title: at, lead: `${reference(r.table, x.a)} in documents that count from 1 · unit ${r.unit}`, close: () => { view.at = null; }, 'data-detail': at }, [
    h('div', { class: 'big' }, words ? [h('span', { class: 'value' }, String(x.v)), h('span', { class: 'measure mono' }, hex(x.v))] : h('span', { class: 'value' }, [cell(Boolean(x.v))])),
    words ? facts([['Bits 15 to 0', h('span', { class: 'mono' }, bits(x.v))], ['Signed', String(x.v > 32767 ? x.v - 65536 : x.v)], ['Text', h('span', { class: 'mono' }, letters(x.v))]], { narrow: true }) : null,
    h('h3', ['Give it a name', term('map')]),
    h('div', { class: 'inline' }, [
      h(V.VTextField, { modelValue: view.name, 'onUpdate:modelValue': v => { view.name = v || ''; }, label: 'Name in the point map', hint: `Such as flow-temperature. Empty: ${r.table}-${x.a}`, persistentHint: true }),
      words ? null : button('Add to the map', () => add(null), { name: 'add' }),
    ]),
    seen ? [
      h('p', { class: 'hint' }, 'Find the line with a value that you know, then add it with its type.'),
      rows('The register as each type', [{ title: ['Type', term('type')] }, { title: ['Order', term('order')] }, right('Value'), { title: 'Add', hidden: true }], seen.values.map(v => [v.type, v.order, h('strong', show(v.value)),
        button('Add', () => add(v), { kind: 'text', size: 'x-small', name: 'add', 'aria-label': `Add to the map as ${v.type} ${v.order}` })])),
    ] : words ? h('p', { class: 'hint' }, 'Read at most 1000 registers to see each type.') : null,
    r.table === 'hr' ? [h('h3', ['Change bits', term('mask')]), locked('mask-write') ? lockLine('mask-write') : task('mask-write', {
      formKey: 'register', fixed: () => ({ point: at }), hide: ['set', 'clear'], label: 'Change bits…', before: () => editor(x.v), labels: { and: 'AND mask, in place of the bits', or: 'OR mask, in place of the bits' },
      disabled: !(mask.set || mask.clear || mask.and || mask.or) && 'Choose a bit first', job: () => jobs.find(j => j.id === wrote['m' + at]), started: j => { wrote['m' + at] = j.id; },
    })] : null,
    h('h3', 'Write'),
    !writable ? h('p', { class: 'hint' }, 'Input registers and discrete inputs are read only.') : locked('write') ? lockLine('write') : task('write', {
      formKey: 'register', fixed: () => ({ point: at }), main: ['values'], label: 'Write…', labels: { values: 'New value', count: 'Values that follow each other', multiple: 'Always use function 16' },
      hints: { values: words ? 'From 0 to 65535. For another type, see More options' : 'on or off' }, job: () => jobs.find(j => j.id === wrote['w' + at]), started: j => { wrote['w' + at] = j.id; },
    }),
  ]);
}

const items = j => rows('Registers', ['Register', right('Value'), 'Hexadecimal', 'Text'], j.result.items.map((v, i) => [String((j.result.record ?? 0) + i), String(v), h('span', { class: 'mono' }, hex(v)), h('span', { class: 'mono' }, letters(v))]));

const Body = {
  setup: () => () => {
    const f = form('dump');
    const j = last('dump');
    const r = j?.result;
    const list = r ? lines(r) : [];
    const words = r ? wordsOf(r.table) : true;
    const chosen = r ? list.find(x => x.a === view.at && !x.error) : null;
    const side = chosen ? sheet(r, chosen) : null;
    if (!side) noDetail();
    const pick = x => {
      if (x.error || view.at === x.a) return;
      view.at = x.a;
      Object.assign(form('mask-write', 'register'), { set: '', clear: '', and: '', or: '' });
      form('write', 'register').values = '';
    };
    return split([
      pane({ title: 'Range', about: 'tables', lead: 'The raw items of one table. Reads only.' }, [
        seg('Table', TABLES, f.table, k => { f.table = k; }),
        task('dump', { row: true, main: ['from', 'count'], hide: ['table', 'interpret'], fixed: typed, label: 'Read', icon: 'refresh', primary: true, labels: { count: 'Items' },
          hints: { from: 'Counts from 0', count: 'Such as 50' }, about: { from: 'address' }, summary: read1 }),
        h(Fold, { title: 'Find the addresses that answer', lead: state.info.serial ? 'Many requests: the line is busy for a time.' : 'For a device without a document.' }, () => task('scan addresses', {
          row: true, main: ['from', 'to'], label: 'Find addresses', icon: 'search', labels: { table: 'Only this table' }, hints: { to: 'Such as 999' }, summary: found, result: ranges })),
      ]),
      r?.items.length ? h(Grid, {
        label: 'Items', rows: list, id: x => x.a, height: 460, selected: chosen ? view.at : -1, open: pick, tone: x => (x.error ? 'gap' : null),
        columns: [
          { key: 'a', title: 'From 0', width: '110px', mono: true, cell: x => address(r.table, x.a), sort: x => x.a },
          { key: 'n', title: 'From 1', width: '90px', mono: true, cell: x => reference(r.table, x.a) },
          { key: 'v', title: words ? 'Unsigned' : 'State', width: '110px', right: true, cell: x => (x.error ? 'no item' : words ? String(x.v) : cell(Boolean(x.v))), sort: x => x.v },
          ...(words ? [
            { key: 's', title: 'Signed', width: '100px', right: true, cell: x => (x.error ? '' : String(x.v > 32767 ? x.v - 65536 : x.v)), sort: x => (x.v > 32767 ? x.v - 65536 : x.v) },
            { key: 'h', title: 'Hexadecimal', width: '110px', mono: true, cell: x => (x.error ? '' : hex(x.v)) },
            side || state.help ? null : { key: 'b', title: 'Bits 15 to 0', width: '175px', mono: true, cell: x => (x.error ? '' : bits(x.v)) },
            { key: 't', title: 'Text', width: '60px', mono: true, cell: x => (x.error ? '' : letters(x.v)) },
          ].filter(c => c) : []),
          { key: 'e', title: 'Note', hidden: true, width: 'minmax(250px, 1fr)', cell: x => (x.error ? `${x.count} ${x.count === 1 ? 'address' : 'addresses'}: ${safe(x.error)}` : '') },
        ],
      }) : r ? null : pane({}, empty('Nothing read yet', 'Choose a table and a range, then press Read. A click on a register then shows it as each type.', [button('Read', again, { kind: 'flat', name: 'refresh' })])),
      pane({ title: 'Queues and file records', lead: 'Few devices have them. The device document names their addresses.' }, [
        h(Fold, { title: 'Read a queue' }, () => [h('p', { class: 'lead' }, ['Function 24: the values that wait at one address. Reads only.', term('queue')]),
          task('fifo', { row: true, main: ['address'], label: 'Read', summary: q => (q.result.items.length ? `${q.result.items.length} values wait.` : 'The queue is empty.'), result: q => (q.result.items.length ? items(q) : null) })]),
        h(Fold, { title: 'Read a file record' }, () => [h('p', { class: 'lead' }, ['Function 20: registers of a file of the device. Reads only.', term('record')]),
          task('file get', { main: ['file', 'record', 'length'], label: 'Read', labels: { length: 'Number of registers' }, summary: q => `${q.result.items.length} registers.`, result: items })]),
        h(Fold, { title: 'Write a file record' }, () => [h('p', { class: 'lead' }, ['Function 21. Changes the device: you see the records now and after, then you send.', term('record')]),
          task('file put', { main: ['file', 'record', 'values'], label: 'Write…', labels: { values: 'New registers' }, hints: { values: 'Numbers with a space between them' } })]),
      ]),
    ], side);
  },
};

export default { title: 'Registers', body: Body, again };
