# Hermes Assistant (beta)

Beta builds ship features before they reach the stable release. The app keeps the same package and
is signed with the same key, so installing a beta replaces the stable build on your phone.

## 0.60-beta2
- **Manje gumba.** Kartica odgovora ima samo jednu kontrolu za ponovno slušanje, a zasebni „Prekini" je maknut — prekid je dodir na orb (ikona se pretvori u Stop), kako i piše u uputi ispod statusa.

## 0.60-beta1
- **Glasovni odgovori se čuju i preko Android Auta.** Zvuk se šalje kao navigacijsko navođenje uz stvarni audio fokus, pa ga auto projicira na zvučnike umjesto da ostane na telefonu. U diagnostici piše je li auto-mode prepoznat.

## 0.59-beta6
- **Jedan chip po zadatku.** Red s OpenCode niti prikazuje samo „OpenCode ↗" (naziv enginea i ulaz u konzolu), umjesto dva chipa koja su govorila isto.

## 0.59-beta5
- **„OpenCode ↗" chip se može pogoditi prstom.** Dodirna površina je 48dp (3× veća nego prije), a red zadatka ostaje iste visine.

## 0.59-beta4
- **Status zadatka se čita iz najnovije poruke s oznakom**, a ne iz cijelog prozora zadnjih poruka. Nit koja je završena više ne može ostati crvena zbog stare `DECISION:` linije, a pravo parkiranje i dalje stoji crveno.

## 0.59-beta3
- **Back ide jednu razinu po pritisku.** Nit -> popis niti tog zadatka -> ladica iz koje si ušao -> razgovor. Prije se preskakala razina ili padalo ravno u razgovor.
- **Back na korijenu Postavki vraća u razgovor**, umjesto da zatvori aplikaciju.
- **Ažuriranje ima izbor kanala** (Stabilno/Beta) i uvijek kaže što je našlo: nova verzija, „već si na zadnjoj verziji ovog kanala", ili objašnjenje kad je kanal stariji od instalirane verzije.

## 0.59-beta2
- **Popravljena back navigacija za sve ulaze iz liste.** Nit otvorena iz hamburger popisa sesija ili iz „Zadataka" vraća se u taj isti popis na isto mjesto; notifikacijski ulaz i dalje vraća u razgovor. (beta1 je popravljala samo jedan ulaz, ostali su i dalje padali u chat.)

## 0.59-beta1
- **Back iz zadatka vraća u listu zadataka**, na isto mjesto gdje si bio; tek sljedeći back vodi u razgovor. Notifikacijski ulaz i dalje vraća u razgovor.
- **Status zadatka se čita iz oznake koju piše hermes-job** (`[hermes-job status: …]`), pa nit koja je završena više ne stoji crvena zbog stare `DECISION:` linije. Stara pravila ostaju kao rezerva kad oznake nema.

## 0.58-beta2
- Bundle koji se predaje Hermesu osvježen je iz živih skripti (hermes-job s popravkom lažnih pitanja, aktualni long-jobs skill i OpenCode bridge). Bundle se više ne može ostariti tiho: `tools/refresh-bootstrap.sh` povlači žive datoteke, a `--check` pada ako se raziđu.

## 0.58-beta1
- Postavke glasa su pregrupirane: sažetak stanja u jednoj liniji, grupe Slušanje / Glas asistenta (TTS) / Prepoznavanje (STT), a test i dijagnostika su sklopljeni.
- Aplikacija sad može predati svoje zadatke Hermesu na koji je spojena: Settings → „Postavi na ovaj Hermes" pošalje jednu poruku s bundleom (hermes-job, long-jobs skill, OpenCode bridge, patch) i agent ih sam instalira uz provjere.
- Zadatak koji izvršava OpenCode više ne piše „gotovo" dok proces radi — status se čita iz sadržaja niti.
- Dijalog predaje je na hrvatskom, s objašnjenjem po datoteci i uputom kako se poništi.

## 0.56-beta23
- **Permissions are handled inside the app.** When a device action needs an Android permission you never granted, the app now shows what it needs and asks for it, instead of pointing you at a settings screen that only controls the app's own action list. Settings → Action permissions also gained a "Dozvole sustava" section listing every required permission with its live state and a button that requests it or opens the right system page.
- **"Hey Hermes" has its own switch.** It no longer rides on hands-free: turning it off stops the keyword spotter and releases the microphone, dictation by button still works, and the voice service (with its notification) exists only while the wake word is on or a dictation is running.
- **Every message says where it came from** — "ti · tipkano", "ti · glas", "ti · iz reda", "ti · nit" — so an unexpected message is traceable at a glance instead of pulling the history from the server and guessing.
- **Debug builds start in their own test session**, so an automated test can never type into your real conversation.
- Job threads executed by OpenCode carry an "opencode" chip.

## 0.56-beta22
- **Old threads finally show their history.** A job thread that was opened lazily used to come up empty ("Ova nit još nema poruka") even with hundreds of messages on the server; the transcript is now fetched over REST and the newest page appears immediately, with "Učitaj starije" paging backwards without moving what you are reading.

## 0.56-beta21
- **Rename a conversation.** Long-press a conversation in the session sheet, pick "Preimenuj", and the new name is saved on the server and shown immediately in the list and in the chat header. Job threads ("⚙ Job · Thread") are deliberately not renameable — the app parses those names to group them.

## 0.56-beta20
- **The "Hermes needs an answer" card scrolls.** A prompt with several questions used to run past the bottom of the dialog with no way to scroll — the last question and both buttons were unreachable. The card now has a fixed header with an "N/M answered" counter, a scrollable middle, and a Cancel/Send bar that stays visible (keyboard included).

## 0.55-beta19
- **The composer stops eating the screen.** The "voice service is not running" notice is one compact line with a "Pokreni" button and an X to dismiss it, and the dead space above the keyboard is gone.
- **A jump-to-latest button** appears above the composer when you scroll up and new messages arrive, with a badge counting them; tapping it goes straight to the newest message.
- **The session sheet is tidier**: finished jobs collapse behind their own "Više", and the conversation list is gone from Settings (it lives in the sheet).
- **A job thread is a "nit"** in Croatian, not a "dretva".
- **The app can be self-hosted**: no owner defaults (empty server URL, optional Cloudflare Access), optional updater and FCM via `-PwithUpdater=false` / `-PwithFcm=false`, plus SELF-HOSTING.md and the `android-device` plugin vendored under `server/`.

## 0.55-beta18
- **The session sheet is organised by what you actually do.** It opens with your last session and a "Više" toggle for the rest, then "Aktivni zadaci" (only jobs that are running or waiting for a decision, with a quiet hint when there are none), then "Povijest" with the finished jobs and older conversations.

## 0.55-beta17
- **Large job sessions open again.** A thread with a long transcript is now resumed lazily (the newest part first) instead of being refused by the gateway's size guard, and a failed resume restores the previous conversation instead of leaving an empty screen.
- **No more permanent "radi".** A session that a CLI run left open is treated as finished once it has been quiet for five minutes.

## 0.55-beta16
- **Zadaci have threads.** One job can now hold several sessions — `⚙ Tetris · razvoj`, `⚙ Tetris · istraživanje` — and the "Zadaci" group shows one row per job with its aggregated status. Tapping a job opens its thread list, with a "Nova sesija" button that names a new thread inside the same job.
- **Internal gateway events no longer look like your messages.** A background process finishing, an async delegation returning — those wake the agent and stay in history, but they render as a quiet system line with "prikaži detalje" instead of a green bubble with a machine footer.

## 0.55-beta15
- **The app reports its push token and version.** `device_status` now returns `fcm_token`, `app_version` and `version_code`, so Hermes can see which build the phone runs and send a notification without any extra server endpoint.
- Removed the dead token-upload path that pointed at a push hostname that does not exist.

## 0.55-beta14
- **"Zadaci" stay fresh.** The session list refreshes every 60 seconds while connected, so a job that finished stops showing "radi" and a parked job shows "traži odluku".
- **The app tells you when a job needs a decision**, and tapping the notification opens that job's session so you can answer it right there.
- **Firebase Cloud Messaging is wired in** (project hermes-assistant-hr): the app registers a push token, so job notifications can arrive as real pushes instead of waiting for the next app open.

## 0.55-beta13
- **Messages typed while Hermes is answering are queued, not dropped.** Keep typing while a turn runs: a row above the composer shows what is waiting (with an X to drop it) and the message is sent as soon as the turn ends. The queue belongs to the conversation it was typed in — switching sessions drops it rather than posting it elsewhere.

## 0.55-beta12
- **Files need confirmation.** `save_file` and `open_file` now ask before they run, refuse payloads over 8 MB, only accept a non-executable MIME allowlist (images, text, PDF, audio, video, archives, office documents) and never hand an APK or another executable to a viewer.
- **The audio-only screen no longer recomposes every frame.** The orb's pulse is read in the draw phase and only runs while listening or speaking, so an idle screen schedules no frames at all (it used to re-sanitise the last reply and rebuild two gradients 60 times a second).
- **Screen capture can no longer get stuck on "busy"**: if the consent dialog goes away without an answer, the pending request is failed instead of blocking every later capture until the app restarts.

## 0.55-beta11
- **Switching sessions stops the turn you are leaving.** The abandoned turn no longer keeps running (and spending) on the server, a message typed during the switch can no longer land in the previous session, and two quick taps no longer race — the newest switch wins.
- **The watchdog measures silence, not total time.** A turn that streams for ten minutes, or that waits on an approval, is no longer declared dead halfway through; if the watchdog does fire, it also stops the server turn so the next message is not rejected with "active turn lease".
- **Chat no longer yanks you to the bottom** while you are scrolled up reading history; new messages follow the bottom only when you are already there.
- Job rows in "Zadaci" now show **"needs a decision"** (red) when a job parks on a `DECISION:` question.

## 0.55-beta10
- **"Zadaci" in the session switcher.** Sessions started outside the phone — a long CLI job run, a kanban worker, a headless run — now appear in their own group above the conversations, with a running/done status, and open like any other chat. Long work can run there while the phone conversation stays free.
- **Attachment thumbnails are decoded off the main thread** (downsampled to the 42 dp slot), so adding a photo no longer blocks the UI or materialises a full-resolution bitmap.

## 0.55-beta9
- **Stop works at once.** The stop button clears the turn in the UI immediately (no more "still answering" spinner that never ends) and sends the interrupt with a short timeout instead of waiting on a 35 s Ready handshake.
- **Screen capture works on Android 14+.** The media projection now registers its required callback; without it every capture failed with "Must register a callback before starting capture".
- **Fewer crashes in the wake-word service.** Stopping the service while the detector is mid-frame no longer frees native memory still in use, and a microphone error can no longer kill the process and leave the wake loop dead.
- **Speech never outlives a cancelled turn.** A text-to-speech request that finishes after stop/barge-in is dropped instead of played, and the two fallback paths can no longer speak the same reply twice.
- **No reconnect storm** after the server closes the socket cleanly: reconnects now back off (with jitter) instead of re-authenticating in a tight loop.
- **"Do Not Disturb" refuses an empty request** instead of silently turning DND off.
- Settings: the keyboard no longer covers the connection fields, and each page opens scrolled to the top.
- Two last untranslated strings (tool fallback, "Wake word model") are now localized.

## 0.55-beta8
- The APK is about 23% smaller (37.9 MB instead of 49.2 MB): code shrinking (R8) and resource shrinking are now enabled for the release and beta builds, with keep rules for the sherpa-onnx JNI classes.
- The updater now verifies that the downloaded APK is the same package **signed with the same key** as the installed app before handing it to the installer. The distributor publishes no checksum, so this is the check that actually stops a swapped or re-signed build; a failing APK is deleted and the install is aborted.

## 0.55-beta7
- Start–stop mode now transcribes **live while you speak**: partial text streams into the orb like in auto mode, and tapping send only ends the recording and hands the final transcript to Hermes.
- While a start–stop recording runs, the orb shows a **send arrow** instead of a stop square — it no longer looks like it will discard the sentence.
- With Google STT the dictation streams on the phone itself (segments are appended when Google pauses, so a pause never cuts the message); with Hermes server STT it uses the server's live stream when available, otherwise it transcribes the recording after you stop.

## 0.55-beta6
- "Show alarms" no longer fails with "Permission Denial" on phones whose clock app does not export the alarm list: Hermes now falls back to opening the clock app itself.
- "Set alarm" falls back to the pre-filled create-alarm screen when the silent insert is refused.
- Background/blocked activity starts now return an actionable message ("open Hermes and try again") instead of the raw Android denial.

## 0.55-beta5
- Session actions moved off the main voice screen into **Settings → Conversations**: new session and the list of previous sessions are no longer one stray tap away from the orb.
- The Conversations page shows the current session, a "New session" button and every previous session; picking one closes Settings and reopens that conversation.

## 0.55-beta4
- Settings is now a short menu instead of one long scroll: **Connection**, **Voice**, **Assistant & permissions**, **Updates** and **Diagnostics**, each opening its own page with a back arrow.
- The connection page holds the server/token/Access fields together with Save, Test connection and Reconnect; voice tests stay on the Voice page; the permission matrix lives under Assistant & permissions; logs, diagnostics and sign out under Diagnostics.
- Every entry shows a one-line summary (server URL, STT/microphone mode, version, available update).

## 0.55-beta3
- Telegram session sharing is gone: no "Share session with Telegram" switch, no automatic resume of the bot's session and no history sync. The app's conversations are now completely separate, and Telegram sessions are no longer listed in the app.
- New history button on the main voice screen: it opens a sheet with the previous sessions, so you can jump back into an older conversation (or start a new one) without going through the chat drawer.
- Starting a new session while Hermes is answering stops that turn first.

## 0.55-beta2
- New-session button on the main voice screen (the "+" next to chat and settings), so a fresh conversation can be started without digging through the drawer.
- Starting a new session while Hermes is answering now stops that turn first instead of leaving it running in the background.

## 0.55-beta1
- The orb no longer drops to "Ready" while Hermes is still working: a `tool.start` keeps the turn running, so the orb keeps breathing and the status stays "Thinking…" while scripts and tools execute.
- The turn timeout no longer fires after 35 s of tool execution; it now waits 10 minutes of total silence and says the answer may be incomplete instead of claiming the turn ended.
- Interim `message.complete` frames (auto-continue / multi-step turns) re-arm the running state when the next message or tool starts.

## 0.54-beta1
- Device actions accept natural aliases: `battery` / `status` / `wifi` / `network` for `device_status`, `torch`/`lamp`, `timer`, `alarm`, `sms`, `call`, `screenshot`, `clipboard`, `notifications`, `ringer`, `dnd`, `media`, `volume`, `contacts`, `map`, `directions`.
- So "kolika je baterija" now answers with battery level and charging state instead of "the bridge cannot read the battery".

## 0.53-beta1
- Fixed the "Modify system settings" permission being greyed out on Android: the app was missing the `WRITE_SETTINGS` declaration, so the brightness action could never be enabled. Added `ACCESS_NOTIFICATION_POLICY` for Do Not Disturb too.

## 0.52-beta1
- New **Settings → Action permissions** matrix: every device action can be set to **Allow** (silent), **Confirm** (asks first) or **Deny**, plus one place to grant the Android access the actions need (contacts, phone, SMS, calendar, location, notifications, Do Not Disturb, system settings).
- Hermes can now use 37 device actions: send/read SMS, dial and direct calls, contacts, timers, alarms, navigation and maps, web search, text sharing, voice command, vibration, flashlight, speaking, device status, media and volume, calendar read/add, saving and opening files, clipboard read/write, notifications, location, Do Not Disturb, ringer, brightness, screen capture and more.
- Sensitive actions (calls, SMS, calendar writes, location, DND, brightness, notifications, clipboard, screen capture) ask for confirmation by default; the old "Confirm device actions" switch still works as a master fallback.
- Screen capture uses Android's own consent dialog every time and saves the PNG into Pictures/Hermes.

## 0.51-beta1
- Landscape is now built around the orb: it sits in the middle of the screen at full size, the status, mode switch and buttons are to its left, the last answer to its right.
- While the microphone is listening (or the answer is being transcribed/thought about) the orb icon turns into a Stop symbol, so the separate "Stop listening" button is gone in both orientations.
- Portrait keeps the same layout as before.

## 0.50-beta1
- Landscape: the orb is large again — it keeps the portrait size instead of shrinking; status, mode switch and buttons sit in the column next to it, the last answer stays on the right.
- The Send/Cancel buttons fit the narrower landscape column.

## 0.49-beta1
- The microphone mode switch (Automatic / Start–stop) is now on the main voice screen, right under the status, so it can be changed on the fly without opening Settings.
- New landscape layout for the voice screen: orb, status and the mode switch on the left, the last answer and any error/approval cards on the right — nothing gets cut off or hidden in landscape any more.
- The choice is remembered and applies to the big orb, the chat mic, "Hey Hermes", the Quick Settings tile and the assistant key.

## 0.48-beta1
- New microphone mode in Settings → Microphone: **Automatic** (as before — recording ends after a short pause) and **Start–stop** (recording keeps going until you tap the big orb again, then it is sent). Start–stop uses the local recorder and Hermes STT, so a pause to think can never cut the sentence in half.
- In Start–stop mode the orb shows "Recording…" with a Send/Cancel pair, and while a capture is running the mic/orb tap finishes it instead of discarding it.
- Continuous listening is skipped in Start–stop mode — the microphone never re-opens by itself.

## 0.47-beta1
- The app now has a real beta channel: "Check for updates" in a beta build finds new betas and installs them from hermes-beta.sting.hr. Stable builds keep checking the stable channel only.
- The first start after a reboot or an app update retries the connection by itself — and reconnects as soon as the network is back — instead of staying offline until "Connect" is tapped.
- Chat messages can be selected and copied; when the server really is unreachable the error is a clear message instead of the raw DNS text.

## 0.46-beta2
- The first start after a reboot or an app update no longer gets stuck offline: the app keeps retrying the connection with backoff (about two minutes) and reconnects by itself as soon as the phone has a network again.
- When the server really cannot be reached, the error is now a clear "Can't reach the server. Check your internet connection." instead of the raw DNS message.

## 0.46-beta1
- Chat messages can now be selected and copied: long-press a message — yours or Hermes's — then tap Copy, or Select all for the whole message.
- Code blocks, the collapsible reasoning text, system notices, and the latest reply on the voice (audio-only) screen are selectable as well.
