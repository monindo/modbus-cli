// The help of the page: the terms of the protocol, the help panel of each view, and the advice with an error.

/** A term: the text of its (i) button, and of the help panel. */
export const TERMS = Object.freeze({
  unit: ['Unit', [
    'The number of a device on its line, also named slave address or unit identifier.',
    'On a serial line, each device has its own number from 1 to 247. A device that you reach directly with TCP often accepts each number; 1 and 255 are usual. A gateway uses the number to choose the device behind it.',
    'Unit 0 is a broadcast on a serial line: each device takes the write, and none answers.',
  ]],
  address: ['Address, from 0 or from 1', [
    'The page counts as the protocol does, from 0, with the table first: hr:100 is holding register 100.',
    'Many device documents count from 1 and put a digit for the table first: 40101 is the same register. The page shows the two forms and accepts the two.',
    'When each value seems to be the value of the next line of the document, the document counts the other way.',
  ]],
  tables: ['The four tables', [
    'coil: one bit that a client reads and writes. Functions 1, 5 and 15.',
    'di, discrete input: one bit, read only. Function 2.',
    'ir, input register: 16 bits, read only. Function 4.',
    'hr, holding register: 16 bits, read and write. Functions 3, 6 and 16.',
    'A device can keep the same value in two tables, or have only some of them.',
  ]],
  type: ['Type', [
    'A register holds 16 bits. A larger value uses registers that follow each other: 2 for int32, uint32 and float32, 4 for int64, uint64 and float64. A text uses one register for two characters.',
    'The device document gives the type. Without it, read the registers and look for the type that gives a value that you know.',
  ]],
  order: ['Word order', [
    'Devices do not agree on the order of the registers and bytes of a value of 2 or 4 registers.',
    'abcd: the high word first. This is the usual order. cdab: the low word first. badc and dcba: the same two, with the bytes of each word swapped.',
    'A wrong order gives a value that is clearly wrong: very large, very small or not a number.',
  ]],
  scale: ['Scale and offset', [
    'value = number in the device × scale + offset.',
    'A device that sends 235 for 23.5 °C has a scale of 0.1.',
  ]],
  exception: ['Exception', [
    'The answer of a device that refuses a request. It holds a number.',
    '1: the device does not have this function. 2: no item at this address. 3: the value or the count is not accepted. 4: a failure in the device. 5 and 6: the device is busy. 10 and 11: a gateway cannot reach the unit.',
    'An exception proves that the device is there and that the line works.',
  ]],
  lock: ['Read-only lock', [
    'With the lock, the page sends no request that changes a device. The controls that change are absent.',
    'The lock comes from the start of the program or from the site. The page cannot take it off. To change values, start the program without the lock, or turn it off in the site profile.',
  ]],
  plan: ['A change in two steps', [
    'A button that ends with … sends nothing. The page reads the items first and shows the values now beside the values after.',
    'You then send exactly this change, or cancel. If an item changed in the device in between, nothing is sent.',
    'A write is sent once. After a timeout you do not know if the device got it: read the value.',
  ]],
  open: ['Modbus TCP has no authentication', [
    'Each program that reaches the port of the device can read it and write to it. The traffic is not encrypted.',
    'Modbus/TCP Security adds TLS with certificates. Else, keep the device on a separate network.',
  ]],
  serial: ['One request at a time', [
    'A serial line carries one request at a time, and each device shares it. The page sends the requests of all its jobs one after the other.',
    'A unit that is absent costs one timeout. A scan can therefore keep the line busy for a long time.',
    'Only one program can hold the port of this computer.',
  ]],
  timeout: ['Timeout', ['The time that the page waits for an answer, from 100ms to 60s. A slow line or gateway needs more. A long timeout makes a scan slow.']],
  retries: ['Retries', ['A read without an answer is sent again this many times. A write is never sent again: the device could do it twice.']],
  registerWrites: ['Register writes', [
    'Function 6 writes one register; function 16 writes several. Some devices have only one of them.',
    'both: 6 for one register, 16 for more. single: only 6. multiple: only 16.',
  ]],
  map: ['Point map', [
    'A table that gives a name, a type, a scale and a unit of measure to addresses. With it, the page shows flow-temperature 71.9 degC in place of ir:0 719.',
    'It is a CSV file that the site keeps. Only the name and the address are needed on a line.',
  ]],
  site: ['Site', ['A saved device: its address, its settings and its point map. A device that you only typed has no place for a map.']],
  age: ['Age of a value', [
    'The time since the device gave the value. With Live, the page reads again at each interval.',
    'A value shows as old after three intervals without a new reading, and at least 5 seconds. "no value" means that the device refused the read or did not answer.',
  ]],
  mask: ['Change bits', [
    'Function 22 sets and clears chosen bits of a holding register in one request. The other bits stay, also when the device changes them at the same moment.',
    'A device without function 22 answers with exception 1. Then write the whole register.',
  ]],
  queue: ['Queue', ['Function 24 reads a queue of registers that the device fills: at most 31 values, the oldest first. Few devices have one.']],
  record: ['File record', ['Functions 20 and 21 read and write records of numbered files in the device. A record is one register. Few devices have files: the device document names them.']],
  snapshot: ['Snapshot', [
    'A file with the raw items of the device at one moment: the points of the map, or the ranges that you give.',
    'Take one before a change. You can compare it with the device later, and write it back.',
  ]],
  undo: ['Undo', [
    'Each change that this computer sends is written to the audit trail first, with the values before.',
    'Undo writes each item of one session straight back to its value before. An item that something else changed since stays as it is.',
  ]],
  session: ['Session', ['One run of the command, or one start of this page. The changes of one session are undone together.']],
  checkout: ['Checkout plan', [
    'A YAML file that lists points to command and to read, with the values to expect. The page commands each point, waits, compares, and writes the value before back.',
    'The report shows each point as pass or fail.',
  ]],
  listen: ['Listen on', [
    'The address and the port of this computer that accept clients. 127.0.0.1 accepts only programs of this computer.',
    'Another address lets other computers connect. Then name the clients that may, by address or subnet.',
  ]],
  writers: ['Clients that may write', ['A server of this page refuses each write until you name the clients that may write, by address or subnet. With certificates, name roles in place of addresses.']],
  certificates: ['Certificates', ['Modbus/TCP Security needs a certificate for each side. Test certificates make a small authority of your own for tests. They are not for a plant.']],
  skills: ['Agent skills', ['Texts that teach an AI agent to use the command safely. They are files in the project directory or in your home directory.']],
  anomaly: ['Protocol anomaly', ['An answer of a device that does not follow the standard, such as a wrong length. The page can note each one. A report can hold bytes of your traffic: read it before you give it to somebody.']],
  listenOnly: ['Listen-only mode', ['The device hears the line and answers nothing, until its communication restarts. Use it to take a device off a line without a power cut.']],
  custom: ['User-defined function', ['Function codes 65 to 72 and 100 to 110 are free for device makers. The page sends the bytes that you give and shows the answer. It cannot know the effect, and it cannot undo it.']],
  pause: ['Pause', ['A wait between two requests of a scan, such as 20ms. Old devices and busy lines need one.']],
  every: ['Interval', ['The time between two readings, such as 500ms, 1s or 1m. A short interval on a serial line leaves no room for other requests.']],
});

const reads = (what, text) => [what, 'reads', text];
const changes = (what, text) => [what, 'changes', text];
const local = (what, text) => [what, 'this computer', text];

/**
 * The help panel of each view and tab: what you see, what you can do, good to know, when it fails. An action says
 * whether it reads or changes, and how to take it back.
 */
export const PAGES = Object.freeze({
  'connect/devices': {
    see: 'Your saved sites, the last devices, and the form for a new one.',
    can: [
      local('Connect', 'Opens a device by its address. The page then identifies it and checks the connection. On a serial line it waits for you, because the line is shared.'),
      local('Read-only', 'Opens the device with the lock: nothing on this page can change it.'),
      local('Forget them', 'Deletes the list of the last devices. The saved sites stay.'),
    ],
    know: ['unit', 'site', 'open', 'lock'],
    fails: ['Nothing is sent before you press Connect. A wrong address shows as "no answer" on the device page, with the checks that failed.', 'A serial port that another program holds cannot be opened: close that program.'],
  },
  'connect/units': {
    see: 'The units that answer behind the address of the open device, with what the page knows about each one.',
    can: [
      reads('Find units', 'Reads holding register 0 of each unit of the range. A unit that refuses the read is found too.'),
      reads('Identify them', 'Asks each unit that answers for its vendor, product and revision. It can also look for readable addresses, and make a report.'),
      reads('Measure the line', 'Reads each unit several times and counts the lost answers.'),
      local('Open', 'Makes this unit the unit of the page.'),
    ],
    know: ['unit', 'serial', 'pause', 'exception'],
    fails: ['No unit: check the address and the settings of the line, then ask for a larger range. A TCP device can answer to one number only.', 'A scan sends many requests. Ask before you scan a plant in operation.'],
  },
  'device/overview': {
    see: 'What the device says it is, the checks of the connection, how fast it answers, and what needs your attention.',
    can: [
      reads('Read again', 'Identifies the device and runs the checks again.'),
      reads('Measure', 'Times some reads of holding register 0.'),
      local('More', 'Save the device as a site, change the unit, or close the device.'),
    ],
    know: ['unit', 'open', 'exception', 'timeout'],
    fails: ['Each check that fails names what to do.', 'A device without a name is normal: the functions that identify a device are optional.', 'No answer on TCP: some devices accept only one or two clients. Close the other program.'],
  },
  'device/points': {
    see: 'The points of the map with their values. A click on a point opens its detail, with a trend and the write. Below, you read and write an address that has no name.',
    can: [
      reads('Live', 'Reads the points of the list again at each interval, 1000 points at most. Filter the list to read less.'),
      reads('Read again', 'Reads the points of the list once.'),
      reads('Read', 'Reads addresses that you type, as the type that you give.'),
      changes('Write…', 'In the detail of a point or an address. You see the value now and the value after, then you send. Undo in Changes writes the value before back.'),
    ],
    know: ['age', 'plan', 'map', 'address', 'type', 'order', 'scale'],
    fails: ['"no value" on one point: the address is not in the device, or the type needs more registers than the device has there. Look at the address in Registers.', 'A wrong number: check the type, the word order and the scale in Point map.'],
  },
  'device/registers': {
    see: 'The raw items of one table, in each form. A click on a register shows it as each type, and its bits.',
    can: [
      reads('Read', 'Reads the range. Where the device has no items, the table shows a gap.'),
      reads('Find addresses', 'Looks for the ranges that the device lets a client read.'),
      local('Add to the map', 'Puts the register, with the type that fits, into the draft of the point map.'),
      changes('Change bits…', 'Sets and clears bits of a holding register. The other bits stay.'),
      changes('Write…', 'Writes a holding register or a coil. Undo in Changes writes the value before back.'),
      reads('Queues and file records', 'Functions 24 and 20 read them. Function 21 writes a file record: you see the plan first.'),
    ],
    know: ['tables', 'address', 'type', 'order', 'mask', 'exception', 'queue', 'record'],
    fails: ['A refused part of a range is normal: devices have gaps between their registers.', 'Nothing in the range: try another table, or find the addresses.'],
  },
  'device/diagnostics': {
    see: 'The diagnostic counters and the status of a serial device, the commands that control its communication, and a request that you write yourself.',
    can: [
      reads('Read', 'Reads the status, the counters and an echo: functions 7, 8, 11 and 12.'),
      changes('Restart… and the other commands', 'Change how the device communicates. You type the name of the device to confirm. The page cannot undo them.'),
      changes('Send…', 'Sends the function code and the data that you give. The page cannot know the effect, or undo it.'),
    ],
    know: ['listenOnly', 'custom', 'exception', 'serial'],
    fails: ['Exception 1 on a TCP device is normal: the standard has these functions for serial lines.'],
  },
  'device/checks': {
    see: 'Three kinds of checks: a checkout plan of your installation, and the read and write checks of how the device follows the protocol.',
    can: [
      changes('Run the plan…', 'Commands each point of the plan, compares what follows, then writes the values before back. You see each change first. Stop also writes the values back.'),
      reads('Run', 'The read checks try each read function at its limits. They change no value. They need the line for themselves.'),
      changes('Run the checks…', 'The write checks write other values to each chosen point several times, then the value before. For a test bench only. You type the name of the device to confirm.'),
      local('Save report, Save JSON', 'A report holds the address, the names and the values of the device: you decide who gets it.'),
    ],
    know: ['checkout', 'plan', 'undo', 'anomaly'],
    fails: ['A value that is not back in the device stays on the screen until you say that you read it. Changes shows each write.', '"fail" means that an answer does not follow the standard. "not applicable" means that the device does not have the function.', 'Unit 0 is refused for write checks: it can be a broadcast.'],
  },
  'device/compare': {
    see: 'The snapshots of this session. Choose one to compare it or to write it back.',
    can: [
      reads('Take a snapshot', 'Reads the points of the map, or the ranges that you give, into a file.'),
      reads('Compare with the device', 'Reads the device again and shows each item that differs.'),
      changes('Write back…', 'Writes the coils and holding registers that differ. You see each change and type the name of the device.'),
    ],
    know: ['snapshot', 'plan', 'tables'],
    fails: ['The snapshots are deleted when the program stops: save the ones to keep.', 'Input registers and discrete inputs cannot be written back.'],
  },
  watch: {
    see: 'Recordings: points that the page reads at an interval, with their trends.',
    can: [
      reads('Watch', 'Starts a recording of the points or addresses that you name. It goes on when you change the view. Stop ends it.'),
      local('Save CSV', 'The file holds each change of each point, with its time.'),
    ],
    know: ['every', 'age', 'serial', 'address'],
    fails: ['A point that fails shows "no value" and a gap in its trend. The other points go on.', 'When the browser is closed, the recording goes on until the program stops.'],
  },
  'map/draft': {
    see: 'A draft of the point map. The draft is in this page only, until you use it for the site.',
    can: [
      local('Check', 'Finds the errors and shows each one at its line. It sends nothing to the device.'),
      local('Use for the site…', 'Replaces the point map of the site with the draft. You type the name of the site to confirm.'),
      local('Save CSV', 'The map of the site as a file.'),
    ],
    know: ['map', 'address', 'type', 'order', 'scale'],
    fails: ['An error names its line. A warning does not stop the import.', 'To add lines from the device, select a register in Registers and press "Add to the map".'],
  },
  'map/compare': {
    see: 'The points that differ between two map files.',
    can: [local('Compare', 'Shows what was added, removed and changed. It sends nothing to the device.')],
    know: ['map'],
    fails: ['A file that is not a point map gives an error with its line.'],
  },
  'servers/sim': {
    see: 'A simulated device on this computer: the built-in boiler room, the point map of the site, a file or a snapshot.',
    can: [local('Start', 'Listens until you press Stop, or until the program stops. Connect to it as to a device.')],
    know: ['listen', 'writers', 'certificates'],
    fails: ['"Address already in use": another program has the port. Choose another one.'],
  },
  'servers/serve': {
    see: 'A server that publishes values of your programs and files.',
    can: [local('Check', 'Reads each source once. This starts the programs of the configuration.'), local('Start', 'Listens until you press Stop.')],
    know: ['listen', 'writers', 'certificates'],
    fails: ['The page runs only the configurations that were named at the start of the program, because a configuration can start programs.'],
  },
  'servers/gateway': {
    see: 'A gateway that lets TCP clients reach the open device through this computer.',
    can: [local('Start', 'Forwards the requests of the clients to the device. Each write is refused until you name who may write; then the page shows each forwarded write.')],
    know: ['listen', 'writers', 'unit', 'serial'],
    fails: ['A gateway that accepts writes holds the device: the page cannot change it until the gateway stops.'],
  },
  changes: {
    see: 'Each change that this computer sent, with the value before. A click on a line shows its session.',
    can: [
      local('Read again', 'Reads the audit trail again.'),
      changes('Undo…', 'Writes each item of one session back to its value before. You see each change first.'),
    ],
    know: ['undo', 'session', 'plan'],
    fails: ['Undo needs the same site as the changes.', 'A write without an answer can have changed the device or not: undo looks at the value in the device to decide.'],
  },
  'settings/session': {
    see: 'The settings that each request of the page uses.',
    can: [local('Use', 'For this session only.'), local('Save to the site', 'Also for the next start. The rest of the site profile stays.')],
    know: ['unit', 'timeout', 'retries', 'registerWrites', 'anomaly', 'lock'],
    fails: ['Stop the jobs of the device before a change of the settings.'],
  },
  'settings/sites': {
    see: 'The saved sites.',
    can: [local('Add a site', 'Saves an address with a name.'), local('Remove…', 'Deletes the site with its point map. You type its name to confirm.')],
    know: ['site', 'map', 'unit', 'lock'],
    fails: ['A name that exists is refused, unless you choose to replace it.'],
  },
  'settings/tls': {
    see: 'The sets of test certificates.',
    can: [local('Make', 'Makes an authority, a server certificate and client certificates. An existing set is never replaced. The page never shows a private key.')],
    know: ['certificates'],
    fails: ['A name that exists is refused: give another name.'],
  },
  'settings/agents': {
    see: 'How to give the command to an AI agent, the skills that teach it, and the completion script for your shell.',
    can: [local('Install, Update, Remove', 'Change skill files in the project directory or in your home directory. Preview shows the files first.')],
    know: ['skills', 'lock'],
    fails: ['A skill file that you changed is kept, unless you choose to replace it.'],
  },
  'settings/reference': { see: 'Each command and option of the command line, and its limits.', can: [], know: [], fails: [] },
  'settings/about': { see: 'The versions, the licence and the third-party software.', can: [], know: [], fails: [] },
});

const EXCEPTIONS = {
  1: ['The device does not have this function.', 'The device refuses this write function. Some devices have only function 6 or only function 16 for registers: choose it below.'],
  2: ['The device has no item at this address, or the range passes the end of a table. Find the addresses that answer in Registers.'],
  3: ['The device does not accept this count or this value. Look at the limits in its document.'],
  4: ['The device reports a failure of its own. Look at the device.'],
  5: ['The device needs more time. Wait, then read the result.'],
  6: ['The device is busy. Wait, then try again.'],
  10: ['The gateway has no path to this unit. Check the unit number and the settings of the gateway.'],
  11: ['The gateway got no answer from the unit. Check the unit number, and the power and the wiring of the device behind the gateway.'],
};

/** The number of the exception in the texts of a failure, or null. */
export function exceptionOf(texts) {
  const found = /exception (\d+)/i.exec(texts.join(' '));
  return found ? Number(found[1]) : null;
}

/**
 * What to do. With an error: one sentence for the line under it, or null. Without one: the list "When it fails" of
 * the help panel of a view.
 *
 * @param error null, or the exit code of the command, its messages, whether the request was a change, and whether
 *     the line is serial
 * @param view the key of the view and its tab
 */
export function advice(error, view) {
  if (!error) return PAGES[view]?.fails || [];
  const { code, texts = [], change = false, serial = false } = error;
  const exception = exceptionOf(texts);
  if (exception && EXCEPTIONS[exception]) return EXCEPTIONS[exception][change && EXCEPTIONS[exception][1] ? 1 : 0];
  const all = texts.join(' ').toLowerCase();
  if (all.includes('another job') || all.includes('wait for its end') || all.includes('stop it first')) return 'Another job uses the device. Wait for its end, or stop it in Activity.';
  if (all.includes('jobs run already')) return 'Stop a job in Activity, then try again.';
  switch (code) {
    case 1: return 'Try again. If the error stays, report it.';
    case 2: return 'Correct the field that the message names.';
    case 3: return serial ? 'Check the speed, the parity, the stop bits and the wiring. Then look for the unit in Site, Units. A slow line needs a longer timeout: set it below.'
      : 'Check the address, the port and the unit. Some devices accept only one or two clients: close the other program. A slow device needs a longer timeout: set it below.';
    case 4: return 'The device is there but refused the request. Check the function and the address in its document.';
    case 5: return change ? 'Read the value, then plan the change again.' : null;
    default: return null;
  }
}

/** The setting that the page asks in place under an error, or null. */
export function settingFor({ code, texts = [], change = false }) {
  if (change && exceptionOf(texts) === 1) return 'registerWrites';
  return code === 3 ? 'timeout' : null;
}
