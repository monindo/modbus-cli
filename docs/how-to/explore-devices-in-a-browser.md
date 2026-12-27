# Work with a device in a browser

`modbus ui` gives the functions of the command in a page. The page starts from your devices and your tasks: open a
device, look at its points and its registers, change a value, check it, or simulate one.

## Start

1. Start the page:

```bash
modbus ui --open
```

2. Without `--open`, open the address that the command prints. It holds the key of the session: do not share it.
3. In **Site**, choose the kind of line, give the address of the device and press **Connect**. Or open a saved site or
   one of the last devices.
4. To stop, press the **Quit** button at the top right, or Ctrl+C in the terminal. The jobs of the page stop too. A
   checkout that runs writes the values back first.

To start with a device, name it: `modbus --site plant ui --open`, or `modbus --tcp 192.0.2.10 -u 1 ui --open`. A
default site is also used at the start.

On a TCP target, the page identifies the device and checks the connection when you open it. On a serial line or a
converter, it waits until you press **Read the device**.

To start the page without a terminal, [add it to the menu of your system](open-the-page-from-the-menu.md).

## Keep a device and its settings

- **Save as a site…** keeps the address of the device that you typed. It is in **Site**, and in **More** on the page
  of the device.
- **Settings**, **This session**, **Save to** and the name of the site keeps the unit, the timeout, the retries and
  the register writes. The rest of the profile stays.

The page also keeps the theme and the last 8 devices in the state directory. It connects to none of them by itself.
**Forget them** deletes the list.

## Find your way

The bar at the top shows the open device and its health. Click it to open the page of the device. The chip beside it
tells you if the page can change the device.

| Place | Use it to |
|---|---|
| Site, Devices | open a device, add one, save it as a site |
| Site, Units | find the units behind an address, identify them, measure the line |
| Device, Overview | see what the device is, the checks of the connection, the answer time, and what needs attention |
| Device, Points | read the points of the map, live or once; open a point to see its trend and to write it |
| Device, Registers | read raw items; open a register to try types and word orders, to give it a name, to change bits or to write it; find the addresses that answer |
| Device, Diagnostics | read the status and the counters of a serial device, control its communication, send a user-defined function |
| Device, Checks | run a checkout plan; check how a device on a test bench follows the protocol |
| Device, Compare | take a snapshot, compare it, write it back |
| Watch | follow values in a trend and record them in a CSV file |
| Point map | make, correct, check and use a map; compare two maps |
| Simulate | start a simulator, a server of your values, or a gateway |
| Changes | see the audit trail, undo a session |
| Settings | change the settings of the session, the sites, the certificates and the agent skills; read the command reference |

To go to a place quickly, press Ctrl+K, or Cmd+K on a Mac, and type a part of a name. The list has the views, their
tabs, the functions, the sites, the points and the terms of the help.

**Activity** shows each request that the page sent. **Command line**, under a result, shows the same request for a
terminal, ready to copy.

## Get help in the page

- Press `?`, or the help button in the bar. The help panel opens at the right and stays open. It follows the view: what
  you see, what you can do, and what to do when a request fails.
- Press the small information button beside a term, such as *Unit* or *Word order*, to read what it means.
- After a failure, read the line **What to do** under the message. When a setting is the cause, such as the timeout,
  the page shows it there: change it and try again.

## Change a value

1. In **Device**, **Points**, select a point. Its detail opens at the right.
2. Give the new value and press **Write…**. Nothing is sent yet.
3. Read the values now and after, then press **Send**.

Each button with a label that ends with "…" changes the device, and shows the change first. For a change with a large
effect, also type the name of the site or the address. No answer in 5 minutes means no. If the value in the device
changed after the plan, nothing is sent and the page tells you.

A read-only site, or `--read-only`, refuses each change. The page then shows no control that changes the device. The
page cannot take this lock away.

## Use the keyboard

| Key | Effect |
|---|---|
| `/` | go to the filter of the list |
| Ctrl+K, or Cmd+K on a Mac | search |
| `?` | open or close the help panel |
| Esc | close the detail of a line, or a dialog |
| Up, Down, Enter | move in a list, open a line |

## Run your serve configuration

The page can only run the configurations that you name at the start, because they can start programs:

```bash
modbus --site plant ui --serve-config values.yaml
```

Then open **Simulate**, **Serve values**.

## Use it from another computer

The page listens on this computer only. Use an SSH tunnel:

```bash
ssh -L 8080:127.0.0.1:8080 user@gateway-computer
```

Start it there with `modbus ui --listen 127.0.0.1:8080`, without `--open`.

The [limits](../reference/limits.md) of the page are in the reference.
