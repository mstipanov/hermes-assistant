# Self-hosting Hermes Assistant

Hermes Assistant is a client — it has no server of its own and ships no server address. On first run
it asks for **your** Hermes URL, and every feature is backed by a piece of your installation. This
file is the checklist for getting a build to work against your own server, and the honest list of
what silently degrades when a piece is missing.

If you only want to *use* an existing Hermes, none of this applies: install the APK from
[Releases](https://github.com/mstipanov/hermes-assistant/releases) and type your server URL.

- [1. Server](#1-server)
- [2. Device actions](#2-device-actions-android-device-plugin)
- [3. Job statuses](#3-job-statuses-the-sessionlist-patch)
- [4. Push](#4-push-firebase-optional)
- [5. Update channel](#5-update-channel-optional)
- [6. Build](#6-build)
- [7. What breaks without each piece](#7-what-breaks-without-each-piece)

## 1. Server

The app talks to the **Hermes dashboard** API only: REST for authentication, uploads and tickets,
plus the `/api/ws` WebSocket gateway for chat, sessions, approvals and device actions.

1. Run the dashboard on the machine that hosts your Hermes:

   ```bash
   hermes dashboard            # 127.0.0.1:9119, your browser opens on the same box
   ```

2. Publish it over **HTTPS**. A Cloudflare Tunnel, a reverse proxy with a certificate, or any
   hostname that terminates TLS works — the app accepts any absolute `https://` URL. Cleartext HTTP
   is blocked by the app (`cleartextTrafficPermitted="false"` in
   `app/src/main/res/xml/network_security_config.xml`), so a LAN-only setup needs your own entry
   there and a rebuild.

3. Make sure dashboard authentication is configured. The app supports either an **API token** or the
   dashboard **username + password**; a dashboard with neither cannot be used at all. Generate a
   token on the server:

   ```bash
   python3 tools/make_api_key.py --days 90
   ```

   It reads `dashboard.basic_auth` from `~/.hermes/config.yaml`, writes the token to
   `~/.hermes-assistant/api.key` (mode 600) and never prints it. Enter that token in the app.

If your host sits behind **Cloudflare Access**, open *Connection → Cloudflare Access (optional)* and
enter the service token (Client ID + Client Secret). It is optional for everybody: the app never asks
for it based on the hostname.

## 2. Device actions (`android-device` plugin)

Device actions are **server-side tools**; the app just executes what the agent calls. The plugin is
the server half of the same interface (its action names must match `device/DeviceActionCatalog.kt`)
and ships in this repository at [`server/android-device/`](server/android-device/) — tool schema,
handler and `plugin.yaml`, with a short README. Copy the directory into your Hermes plugin directory:

```bash
mkdir -p ~/.hermes/plugins
cp -R server/android-device ~/.hermes/plugins/android-device
```

Then **restart the dashboard backend**. A plugin's tool schema is read once, when the backend starts,
so installing or updating the plugin without a restart leaves every device action failing with
`not one of [...]` while chat keeps working:

```bash
launchctl kickstart -k gui/$(id -u)/ai.hermes.dashboard   # macOS hosted by launchd
# otherwise: stop and start `hermes dashboard` however you run it
```

Without it the agent has no way to reach the phone: no calls, SMS, alarms, app launching, media,
notification reading, screen capture or `device_status`. A stale schema (plugin updated but backend
not restarted) is worse than a missing one — the call fails with `not one of [...]` while chat keeps
working.

## 3. Job statuses (the `session.list` patch)

The app groups job sessions (`source` `local`/`cli`/`kanban`) into **"Zadaci"** and decides between
`radi` (running) and `gotovo` (finished) from two fields of each `session.list` row — `ended_at` and
`last_activity_at`. The gateway projects those rows through a whitelist
(`_session_row_summary()` in `tui_gateway/methods_session.py`), and upstream Hermes does not include
them, so every job reads `radi` forever.

The patch is in this repository at [`server/session-list-ended-at.patch`](server/session-list-ended-at.patch)
(the same file that lives at `~/.hermes/patches/session-list-ended-at.patch` on the machine it came
from). Apply it to your Hermes installation:

```bash
cd ~/.hermes/hermes-agent                      # your Hermes install
git apply ~/.hermes/patches/session-list-ended-at.patch
# no git there?  patch -p1 < session-list-ended-at.patch
launchctl kickstart -k gui/$(id -u)/ai.hermes.dashboard
```

It adds exactly two entries to the projection:

```python
"ended_at": row.get("ended_at"),
"last_activity_at": row.get("last_activity_at") or row.get("started_at"),
```

**`hermes update` overwrites `tui_gateway/methods_session.py`.** Re-apply the patch (and restart the
backend) after every update, or the app goes back to showing every job as running. Check with:

```bash
grep -n '"ended_at"' ~/.hermes/hermes-agent/tui_gateway/methods_session.py
```

## 4. Push (Firebase, optional)

Push is the only way a job that parks on a decision hours later reaches the phone while the app is
killed. It is entirely optional and needs your own Firebase project:

1. In the Firebase console create a project and an **Android app** with the package name
   `hr.sting.hermes`.
2. Download its `google-services.json` into `app/google-services.json`. The Gradle build fails
   without that file — which is the point: it must describe *your* project, not someone else's.
3. Create a **service account** with the role `roles/firebasecloudmessaging.admin` and keep its
   JSON key on the server (never in the repo).
4. Send through `hermes-push` (from the `long-jobs` tooling):

   ```bash
   hermes-push --type job_decision --title "Tetris · razvoj" \
       --body "Koji font?" --session-id <session-id>
   ```

   It posts a data-only message to every device token in
   `~/.hermes/state/push/tokens.json` (`[{"token": "...", "device": "..."}]`).
5. Register the phone: call `android_device` with `{"action": "device_status"}` — the answer carries
   `fcm_token` (empty when Firebase has not handed one out yet). Write that token into
   `tokens.json`.

Build without push instead: `./gradlew :app:assembleBeta -PbetaNumber=1 -PwithFcm=false`. That build
compiles without any Firebase project, never asks for a token, keeps the messaging service disabled
in the manifest and reports `fcm_token: ""`. Local notifications still appear while the app is running.

## 5. Update channel (optional)

The in-app updater polls `<channel base>/version` for the channel chosen in Settings → Ažuriranje
and only installs an APK served from that same host. Stable and Beta each have a default base
pointing at this project's own distributor, so a build for your server must either:

- **point both channels at your distributor** — edit `UPDATE_BASE_URL` (Stable) and
  `UPDATE_BETA_BASE_URL` (Beta) in `app/build.gradle.kts`; both may be the same host. The endpoint
  must answer
  `{"versionCode": 74, "versionName": "0.56", "apkUrl": "https://updates.example.com/Hermes-0.56.apk", "sha256": "…", "changelog": ["…"]}`
  with `apkUrl` on the same host, or
- **drop the updater** — `./gradlew :app:assembleBeta -PbetaNumber=1 -PwithUpdater=false`. The
  Settings entry disappears, the check is never issued, and updates come from wherever you install
  the APK from.

The updater refuses any APK whose package or signing key differs from the installed app, so a
foreign channel can never silently replace your build — it reports the refusal instead.

## 6. Build

Requires JDK 21, Android SDK 36 and the Gradle wrapper (see [README](README.md#build)).

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
./gradlew :app:assembleBeta -PbetaNumber=1
```

The APK lands in `app/build/outputs/apk/beta/Hermes-<version>-beta1.apk`. A stable build without the
suffix is `./gradlew :app:assembleRelease` → `app/build/outputs/apk/release/`, and needs
`keystore.properties` in the repository root (gitignored) — without it the APK stays unsigned.

Build switches, all optional and all defaulting to the previous behaviour:

| Flag | Effect |
|---|---|
| `-PwithUpdater=false` | no in-app updater, no update check, no Settings entry |
| `-PwithFcm=false` | no Firebase: no `google-services.json` needed, no token, service disabled |
| `-PbetaNumber=N` | version suffix for the beta channel (`0.56-betaN`) |

## 7. What breaks without each piece

| Missing piece | Symptom |
|---|---|
| Dashboard / HTTPS / token | onboarding cannot connect (`invalid server URL`, TLS errors, 401) |
| `android-device` plugin | chat and voice work; the agent cannot touch the phone at all |
| plugin added, backend not restarted | every device action fails with `not one of [...]` |
| `session.list` patch | finished jobs stay on `radi`; `gotovo` never appears |
| patch not re-applied after `hermes update` | same as above, only after an update |
| FCM project / `google-services.json` | no push; notifications only while the app runs |
| own `UPDATE_BASE_URL` + `UPDATE_BETA_BASE_URL` or `-PwithUpdater=false` | updater offers a foreign build that the signer check refuses |

## 8. Android permissions

Device actions run **on the phone**, so the app needs the matching Android permission before it can do
anything the agent asks. Nothing is granted at install time:

- The first time an action needs one (contacts, phone, SMS, calendar, microphone, notifications), the app
  shows what it needs with a **„Dopusti"** button that raises the system prompt, then retries the action
  once.
- **Settings → Action permissions → „Dozvole sustava"** lists every permission with its live state and a
  button that requests it (or opens the right system page for the ones without a runtime prompt: display
  over other apps, accessibility, Do Not Disturb access, all-files access, notification listener).
- The separate action-policy list on the same screen is the app's own allow/confirm/deny layer; it does
  not grant the Android permission above it.

Voice: „Slušaj Hey Hermes" is its own switch, independent of hands-free. Off means no keyword spotter, no
foreground service and no notification; dictation by button keeps working. That is the switch to turn off
for a phone that should never listen in the background.

## 9. Job threads run by OpenCode

`hermes-job --dev` can execute a task through the OpenCode CLI; the task still appears under „Zadaci" with
an **opencode** chip, and the thread carries the console link the wrapper wrote. The app does not know or
care which host that console is on — it links whatever URL of the shape
`<host>/server/<workspace>/session/<session id>` appears in the thread — so a self-hoster's own OpenCode
console works without a rebuild. Nothing in the app has to be configured for this.
