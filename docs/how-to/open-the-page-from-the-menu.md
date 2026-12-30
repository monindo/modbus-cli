# Open the page from the menu

Add `modbus ui` to the applications of your computer, and start the page without a terminal. You need the installed
command: see [Get it](../../README.md#get-it).

Each start opens a new page. It asks for the site, or opens your default site. With `--idle 10m`, the program stops 10 minutes after you close its last page. It never
stops while a task runs. To stop it at once, press **Quit** in the page.

## Windows

In PowerShell, with the folder of the [installation](../../README.md#windows):

```powershell
$dir = "$env:LOCALAPPDATA\Programs\modbus"
$programs = [Environment]::GetFolderPath('Programs')
$link = (New-Object -ComObject WScript.Shell).CreateShortcut("$programs\Modbus.lnk")
$link.TargetPath = (Get-Command javaw.exe).Source
$link.Arguments = "-jar `"$dir\modbus.jar`" ui --open --idle 10m"
$link.Save()
```

Then open the Start menu and type `Modbus`. To remove the entry, delete `Modbus.lnk` from that folder.

## macOS

Make a small application that starts the command:

```bash
app=~/Applications/Modbus.app/Contents
mkdir -p "$app/MacOS"
cat > "$app/MacOS/Modbus" <<EOF
#!/bin/sh
nohup "$(command -v modbus)" ui --open --idle 10m > /dev/null 2>&1 &
EOF
chmod +x "$app/MacOS/Modbus"
cat > "$app/Info.plist" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>CFBundleName</key><string>Modbus</string>
<key>CFBundleIdentifier</key><string>com.monindo.modbus.menu</string>
<key>CFBundleExecutable</key><string>Modbus</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>LSUIElement</key><true/>
<key>NSLocalNetworkUsageDescription</key><string>To read and write Modbus devices.</string>
</dict></plist>
EOF
```

Then open **Modbus** from Spotlight or from the Applications folder of your user. If macOS asks for access to the
devices of your local network, allow it. To remove the entry, delete `~/Applications/Modbus.app`.

## Linux

Make a desktop entry:

```bash
mkdir -p ~/.local/share/applications
cat > ~/.local/share/applications/modbus.desktop <<EOF
[Desktop Entry]
Type=Application
Name=Modbus
Comment=Work with Modbus devices in the browser
Exec="$(command -v modbus)" ui --open --idle 10m
Terminal=false
Categories=Development;
EOF
```

Then open **Modbus** from the applications of your desktop. To remove the entry, delete the file.

## If no page opens

Run `modbus ui --open` in a terminal: it shows the problem. On macOS and Linux, `command -v modbus` must print the path
of a file. For an alias, write the path of the program in the entry.
