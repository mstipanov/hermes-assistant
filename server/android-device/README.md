# android-device — Hermes server plugin

The server half of this app. It gives the agent two tools that reach the paired phone through the
gateway's `device.action` and `file.send` server requests; the app executes them and answers with a
JSON result.

| Tool | What it does |
|---|---|
| `android_device` | one device action — apps, media, timers/alarms, maps, web search, calls, SMS, contacts, calendar, files, notifications, clipboard, Do Not Disturb, brightness, screen capture, `device_status` |
| `send_file` | asks the phone to download a file from this machine into `Download/Hermes` |

`tools.py` carries the tool schema and the alias map (`battery` → `device_status`, `torch` →
`flashlight`, …); `__init__.py` registers the tools and the request contracts; `plugin.yaml` is the
plugin metadata (`android-device`, version 1.1.0).

## Install

Paths are relative to the repository root; nothing here is tied to one machine.

```bash
mkdir -p ~/.hermes/plugins
cp -R server/android-device ~/.hermes/plugins/android-device
```

Then restart the dashboard backend, because a plugin's tool schema is read **once**, when the backend
starts:

```bash
launchctl kickstart -k gui/$(id -u)/ai.hermes.dashboard   # macOS/launchd
# otherwise: stop and start `hermes dashboard` however you run it
```

Installing or editing the plugin without that restart leaves the backend on the old schema: every
device action is then rejected with `not one of [...]` while chat keeps working normally.

## Keeping both sides in sync

The action names live in two places and must match: this plugin's `ANDROID_DEVICE_SCHEMA` /
`_ACTION_ALIASES`, and the app's `device/DeviceActionCatalog.kt` plus the handlers in
`device/DeviceActions.kt`. Adding or renaming an action means editing both, bumping `plugin.yaml`'s
version, and restarting the dashboard backend.

See [SELF-HOSTING.md](../../SELF-HOSTING.md) for the full server checklist.
