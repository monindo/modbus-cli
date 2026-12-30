# Work with a device in a browser

`modbus ui` gives the functions of the command in a page. The page starts from your devices and your tasks: open a
device, look at its points and its registers, change a value, check it, or simulate one.

## Start

1. Start the page:

```bash
modbus ui --open
```

2. Without `--open`, open the address that the command prints. It holds the key of the session: do not share it.
3. Under **Choose a site**, open one of your saved sites, or press **Work without a site**. Then choose the kind of
   line, give the address of the device and press **Connect**.
4. To stop, press the **Quit** button at the top right, or Ctrl+C in the terminal. The tasks of the page stop too. A
   checkout that runs writes the values back first.

The page sends nothing to a site or to a device before you choose. No device at hand? At the first start, **Start a
simulated device** gives one on this computer. It refuses each write until you tick **Let it accept writes**.

To start with a device, name it: `modbus --site plant ui --open`, or `modbus --tcp 192.0.2.10 -u 1 ui --open`. A
default site is also used at the start: **Open this site at each start** sets it, and **Ask at each start** removes it.

On a TCP target, the page identifies the device and checks the connection when you open it. On a serial line or a
converter, it waits until you press **Read the device**.

To start the page without a terminal, [add it to the menu of your system](open-the-page-from-the-menu.md).

## Change the site

1. Press the name of the site at the left of the bar.
2. Choose another site, or **Work without a site**.

The page then works on the address, the settings and the point map of that site. It stops the live values, and a
change that waits for your answer is not sent. When a task works on the open device, the page names it: press **Stop
them and change**, or let it end. A checkout writes the values back first. A simulated device goes on.

The options of the command line, such as `--timeout`, are for the site of the start only. `--read-only` is for each
site.

If the page is open in two tabs, the other tab follows. It sends nothing to the new site before it shows this site.

## Keep a device and its settings

- **Save as a site…** keeps the address of the device that you typed, with a name and a description. It is in
  **Site**, and in **More** on the page of the device.
- **Add to the site…** gives a name to the open unit. The other units behind the address can have a name too.
- **Settings**, **This session** shows where each setting comes from. **Save to** and the name of the site writes the
  unit, the timeout, the retries and the register writes to the profile. You see the changes of the file first. **Use
  the profile again** drops the settings of the session.

The page also keeps the theme, the help panel, the interval of **Live** and the last 8 sites and devices, with the
last place in each. **Settings**, **This session** shows the file and has **Forget the last sites and devices**. See
[the memory of the page](../reference/configuration.md#memory-of-the-page).

## Find your way

The bar at the top shows the site, then the open device and its health. Click the device to open its page. The chip at
the right tells you if the page can change the device.

| Place | Use it to |
|---|---|
| Site, Devices | open a site or a device, add one, save it as a site |
| Site, Units | find the units behind an address, measure the line |
| Site, Site report | identify the units, with a report to print |
| Device, Overview | see what the device is, the checks of the connection, the answer time, and what needs attention |
| Device, Points | read the points of the map, live or once; open a point to see its trend and to write it |
| Device, Registers | read raw items; open a register to try types and word orders, to give it a name, to change bits or to write it; find the addresses that answer |
| Device, Diagnostics | read the status and the counters of a serial device, control its communication, send a user-defined function |
| Device, Checks | check how a device on a test bench follows the protocol, and which writes it accepts |
| Watch | follow values in a trend and record them in a CSV file |
| Checks | check the setup of this computer and the way to the device; run a checkout plan |
| Compare | take a snapshot, compare it, write it back; compare two point maps |
| Point map | make, correct, check and use a map |
| Simulate | start a simulated device, a server of your values, or a gateway |
| Changes | see the audit trail, undo a session |
| Settings | change the settings of the session, the site profiles, the agent skills and the certificates; read the command reference |

The address in the browser holds the place: a bookmark, a reload, Back and Forward work. A link to a device of another
site does not change the site. It tells you which site to open.

To go to a place quickly, press Ctrl+K, or Cmd+K on a Mac, and type a part of a name. The list has the views, their
tabs, the tasks, the sites, the points and the terms of the help. Type an address to open a device.

**Activity** shows the tasks of the page that take time, each change, and what failed. Tick **Show the short reads
too** to see each one. **Command line**, under a result, shows the same task for a terminal, ready to copy.

## Get help in the page

- Press `?`, or the help button in the bar. The help panel opens at the right and stays open. It follows the view: what
  you see, what you can do, and what to do when a task fails.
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

If a checkout, a write check or an undo cannot write a value back, the page shows **A value is not back** on each view.
Write the values of the table yourself. Then press **I read it**.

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

Then open **Simulate**, **Serve a configuration**.

## Use it from another computer

The page listens on this computer only. Use an SSH tunnel:

```bash
ssh -L 8080:127.0.0.1:8080 user@gateway-computer
```

Start it there with `modbus ui --listen 127.0.0.1:8080`, without `--open`.

The [limits](../reference/limits.md) of the page are in the reference.
