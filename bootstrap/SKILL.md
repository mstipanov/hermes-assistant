---
name: long-jobs
description: "Use when work outlives a turn: run it as a job session."
version: 1.1.0
author: Hermes Agent
license: MIT
platforms: [macos]
metadata:
  hermes:
    tags: [jobs, delegation, background, notifications, sessions]
    related_skills: [android-project, development, coding-agent-migration]
---

# Long jobs in their own session

A **job** is a named container; inside it live named **threads**. A thread is a headless Hermes run
pinned to a repo, living in a session titled

    ⚙ <Job> · <Thread>

so the user sees the conversation the agent is typing into stay free, and the Android app groups the
job's sessions under "Zadaci" by that title. Threads report to the phone when they finish, fail, or
park on a decision.

## When to use

- **Tripwire:** a third *consecutive* tool call in the parent that only transforms the same artifact
  (crop → encode → verify → re-crop, resize → compress → check size) is the signal that the judgment
  part is already done and the rest is repetition. Stop there and hand the remaining steps to a job
  with the decision written into the prompt. Grinding it in the parent is exactly what the user
  notices and asks about later ("why didn't you delegate this?"); on the phone every one of those
  calls is dead time. **A vision/read check of the artifact you just produced counts as another turn of
  the same loop** — crop → look → re-crop → look is the repetition, not judgment, once the first look
  told you what to change.
- The work needs more than ~2 minutes or a build (multi-file change, review pass, beta cycle).
- **Mechanical repetition with no judgment left in it** — cropping and encoding a batch of images,
  generating assets, sweeping links in docs, renaming a symbol across files. A dozen trivial tool
  calls block the phone session exactly as long as a build does. Split it: do the judgment pass in
  the parent (pick the crop box, choose the wording, decide the design), then hand the repetition to
  a job **with that decision written into the prompt** so it has nothing left to guess.
- The user is on the phone and would otherwise be blocked.
- Several independent pieces of work that could run while you keep talking.

Do **not** use for: a one-file edit you can finish in a turn, or anything needing a back-and-forth
with the user (a job cannot ask — see the DECISION protocol).

## Procedure

1. Write the task as a precise prompt in a file (say exactly which files, which defect, what
   "done" means, and the rules: no version bump, no changelog edit, no publish, the build must pass,
   and a commit IS allowed with a conventional message so the tree is clean when it reports).
   **Pre-authorize the adjacent files the fix will legitimately need** — the strings resources, a
   generated client config (`google-services.json`), the manifest — and say for each whether it may
   be committed. A job told "do not touch other files" stops and asks before adding a string or
   committing a config file, and that round trip costs more than the permission would have.
2. Run it through the wrapper, backgrounded:

```bash
~/.hermes/bin/hermes-job --job <job> --thread <thread> --repo ~/IdeaProjects/<project> \
    --prompt-file /path/to/prompt.txt
```

   `--thread` defaults to `glavni`. The wrapper resolves-or-creates the session titled
   `⚙ <Job> · <Thread>` (`hermes chat -c "⚙ <Job> · <Thread>" --create-if-missing --oneshot
   --source cli --in <repo> -q "…"`), tees the transcript to `~/.hermes/logs/jobs/<id>.log`,
   writes `~/.hermes/state/jobs/<id>.json` (with `job` and `thread` fields), and notifies with
   the title `<Job> · <Thread>` on exit (`HERMES_JOB_NOTIFY=none` disables Telegram,
   `HERMES_JOB_PUSH=0` the FCM push).

   **Re-running the same job+thread continues that thread**; a new thread name starts a second
   session inside the same job. Pick the thread by what the work is (`glavni`, `publish`, `review`),
   not per attempt — a fresh attempt in the same thread keeps its context, a different concern gets
   its own thread so it can run in parallel.

   Without `--job` the wrapper keeps the old behaviour: `--title` labels an auto-titled one-shot
   session. Nothing that already calls it breaks.
3. **`--source cli` is load-bearing.** The gateway stores it as `local`, which the app lists. A
   plain `hermes -z` run is stored as `oneshot`, and `oneshot`/`kanban`/`tool` are on the gateway's
   internal deny-list (`INTERNAL_LISTING_SOURCES`, `hermes_state_sessions.py`) — those sessions
   never reach the phone. `include_hidden: true` does **not** bypass it (`_denied_source` filters
   unconditionally), so do not try to fix visibility from the client side.
4. Review the diff yourself when it finishes. A job's self-report is a claim, not proof: check
   `git diff`, run the build, and look for the trap the fix usually introduces.
5. Publish — and treat publishing as part of the fix, not an afterthought. A fix the user cannot install
   does not exist: he tests the build on his phone, so **never report something as fixed before a beta
   containing it is live**. Sequence per change: job commits → publish job → `/version` check → one line
   to the user with the exact version to install. Do not stack several "fixed" messages on unpublished
   commits; that reads as "nothing changed" and burns his trust.
   Before launching the publish job, check `git status --short`: if another job is still editing the tree
   (files show as modified), publishing now ships a half-finished feature — wait for its commit.
   Write the changelog text **after** every commit that will be in the build is in: a section written
   from the plan silently omits whatever landed later.

## The parent chat is for the conversation, not for job output

The user's session is his conversation with the assistant; a job has its own chat and that is where its
work belongs. Never paste a job's diff, build log, file list or long summary into the parent session —
that is exactly what makes jobs feel like they are "loading into this chat".

- Report in the parent in ONE line: what finished, its status, and the job/thread to open for details
  (`⚙ Tetris · razvoj`). Nothing else.
- Put the detail where it belongs: the job thread (its own session), or the job status JSON
  (`hermes-job --status <id>`).
- When several jobs land together, one line each — no tables of results.

## Keep the parent turn short (the point of the whole thing)

The phone app refuses `sendMessage` while a turn is running, so **any minute the parent session spends
building, reviewing or publishing is a minute the user cannot talk to it**. A job that finishes but
leaves the tail in the parent defeats the purpose.

- Let the job do implement → build → verify → commit (allow the commit in the prompt, with a
  conventional message), so the tree is clean when it reports.
- Publish as a **second job** (version bump → changelog → `assembleBeta` → `/version` check), not in
  the parent.
- The parent only reads `git log --oneline -1` and `git diff --stat` (seconds) and reports, or
  spawns the next job.
- Never run `assembleBeta`/`assembleDebug` in the parent session for job work.

## Push notifications (FCM)

- **Firebase project** `hermes-assistant-hr` (display name "hermes-assistant"; the plain ids
  `hermes-assistant`/`hermesassistant` are taken globally). Android app `hr.sting.hermes`;
  `app/google-services.json` is committed in the repo.
- **Sender credentials**: `~/.hermes/secrets/fcm-hermes-assistant.json` (SA `fcm-sender@…`, role
  `roles/firebasecloudmessaging.admin`). Never print it.
- **Sender CLI**: `~/.hermes/bin/hermes-push --type job_decision --title "…" --body "…"
  --session-id …` sends one data-only FCM message to every token in
  `~/.hermes/state/push/tokens.json` (a plain list of `{"token", "device"}`, written externally).
  One JSON summary on stdout, progress on stderr; exit 1 if a send failed, 2 on usage/config error.
  Deliberately no HTTP server, no port, no shared secret and no public hostname: Mac → FCM is
  outbound only, so none of that is needed. OAuth2 is a self-signed RS256 JWT exchanged for an
  access token (system python has no google-auth; signing shells out to `openssl`).
- **Registration is somebody else's job** — write `tokens.json` yourself or take `fcm_token` from
  `android_device device_status`. The app's `PUSH_BASE_URL` POST is redundant and slated for removal.
- **App side**: `HermesMessagingService` reads `{type, title, body, session_id}` and opens that
  session on tap. It handles only `job_decision` and `job_done`: a `job_failed` push is dropped
  (data-only, no notification fallback) until the app grows a branch for it.
- The wrapper sends the push **after** writing the status file; a failed push never fails the job
  (`HERMES_JOB_PUSH=0` disables it).

## The DECISION protocol (a job cannot ask)

Headless runs have no approval or clarify channel and one-shot mode bypasses approvals, so a job
must never guess. Every job prompt ends with:

> If you need a decision from the user, end your reply with a line `DECISION: <question>` instead
> of guessing.

**A DECISION is for a product choice, not for housekeeping.** Name in the prompt which low-stakes details
the job may settle itself — emulator/test-device state, formatting, two equivalent implementations,
whether to leave a debug build installed — or it will park the thread on one of them and wait for an
answer that changes nothing the user cares about. Reserve DECISION for what changes what he gets: scope,
behaviour, wording he will read, which designs get published. Answering a parked housekeeping question
costs a resume plus a notification for zero information.

The wrapper parses that line and reports `needs_decision` (⏸) instead of `done`. Answer it with the
wrapper — it resumes the stored session, re-reads the status and notifies again:

```bash
~/.hermes/bin/hermes-job --job <Job> --thread <Thread> --answer "<the decision>"
~/.hermes/bin/hermes-job --job-id <job-id> --answer "<the decision>"
```

`--answer` resumes the recorded session id, so it lands back in the same thread. `--job` +`--thread`
picks the newest status record of that thread; `--job-id` picks one record exactly (a bare record id
passed as `--job` still works, that was the pre-thread form).

(`hermes chat --resume <session_id> --oneshot --source cli --in <repo> -q "…"` works by hand, but it
leaves the status file at `needs_decision` and pushes nothing further — use `--answer` unless you
are deliberately repairing the record afterwards.) The user can also open the job session in the app and answer there — it is a normal stored
session. Answer design questions with a rule, not a guess: he reads the resumed job's diff later.

## Watching a run Hermes does not control

When the long thing is an **external process** — a vendor app exporting files, a batch job, a download —
the parent session must not babysit it with a raw background shell loop: that process belongs to the
parent turn, fires its notifications there, and dies with the session. Spin up a **watch job** instead and
let the parent go quiet.

- Give the job a **sentinel** to wait for (a distinctive final line in the tool's own log) plus a time
  limit, and say explicitly: observe only, write one report file, touch no code, start no second watcher.
- Poll **inside a single terminal call** — `for i in $(seq 1 20); do grep -q '<sentinel>' file && break;
  sleep 30; done` — ten minutes per tool call. One sleep per call spends a whole agent turn every poll.
- Report a **stall**, not just a timeout: a watched log that stops growing for ~20 minutes means the GUI
  source is sitting on a modal dialog, and naming that is worth more than "still running".
- Make the deliverable a summary **plus a report path** (`_report.md` beside the data), so the next step
  resumes from a file instead of re-reading a transcript.

## Checking on jobs

```bash
~/.hermes/bin/hermes-job --list                      # id, status, job, thread, title
~/.hermes/bin/hermes-job --status <job-id>           # full JSON incl. summary + session_id
~/.hermes/bin/hermes-job --status <Job> [--thread <Thread>]
```

Statuses: `running`, `done`, `failed`, `needs_decision`.

**When he asks to "move this into a job" and it already is one**, do not launch a second run:
`hermes-job --list` and answer with the job, thread and id in one line. A re-launch opens a parallel
agent over the same files and both claim the thread.

The phone's session switcher shows the same jobs under **Zadaci**: `radi` while `ended_at` is null,
`gotovo` when it is set, and a red **`traži odluku`** when the job's last message carries a
`DECISION:` line. That view is a list, not an alert — the Telegram message is what reaches the user
while he is doing something else.

The list is a **snapshot**, so a finished job keeps reading `radi` until the app refreshes it. The
app polls `session.list` every 60 s while the link is Ready for exactly this reason; when the user
reports stale statuses, check whether that refresh is in the build he is running before debugging
the job itself.

**A stale status is also a payload problem, not only a refresh problem.** The gateway projects
`session.list` rows through a whitelist (`_session_row_summary` in `tui_gateway/methods_session.py`);
anything not named there never reaches the client, so `ended_at`/`last_activity_at` missing from it
made every job read `radi` forever no matter how often the app refreshed. Before blaming the app,
check the row shape the gateway actually sends, and patch the projection (a local patch is kept in
`~/.hermes/patches/` because `hermes update` reverts it; the dashboard backend must be restarted with
`launchctl kickstart -k gui/$(id -u)/ai.hermes.dashboard` for it to take effect).

## Engine: hermes or opencode

`hermes-job` can run a task through the OpenCode CLI instead of a Hermes session:

```bash
hermes-job --repo ~/IdeaProjects/x --job "X" --thread "t" --dev --prompt-file p.txt
```

**`--dev` marks a software-development task** and picks `dev_engine` from
`~/.hermes/state/jobs/config.json` (currently `opencode`); `--engine hermes|opencode` overrides it
explicitly. Every software-development job is launched with `--dev` — that is the standing rule.

What OpenCode mode does: the wrapper first writes a **marker message into a real Hermes thread** titled
`⚙ <Job> · <Thread> [opencode]`, so the task appears under „Zadaci" in the app (with the chip) and a
notification tap opens it; then it runs `opencode run --session ses-job-<job id> '<prompt>'` in the repo
(ids must start with `ses`), and finally writes the outcome, the log path, the OpenCode session id and
the console link into the same thread. OpenCode **does** ask questions — but `opencode run` is
non-interactive, so the run answers a form with „Asked N question failed / question was cancelled" and can
exit 0 having done nothing. The wrapper therefore parks the job as `needs_decision`: the
`hermes-job-bridge` plugin reports a pending question first, and the run's own output is the fallback
(`cancelled_question()` reads the text back). `hermes-job --job <id> --answer "…"` resumes the **same**
OpenCode session, so the console and the job keep one context. A dev task that may need a decision still
goes to `--dev`; there is no reason to keep it on hermes for that.

The console deep link is built, not guessed: OpenCode addresses a server by base64url of its own URL with
the padding stripped, so the link is
`https://opencode.sting.hr/server/<b64url(host)>/session/<session id>`
(for this host the segment is `aHR0cHM6Ly9vcGVuY29kZS5zdGluZy5ocg`). Put it in the marker messages; the
console is behind Cloudflare Access, so only a browser session that already passed the login can open it.

**A running OpenCode task is silent.** Nothing writes into the marker thread while it works, so any
status rule based on message activity (`ended_at`, `last_activity_at`) flips the task to finished after a
few quiet minutes even though the process is alive. Client-side status for `[opencode]` threads must come
from the marker text — still „OpenCode izvršava…" means running, „OpenCode je završio…" means done — and
the wrapper's own status record (`hermes-job --status`) stays the source of truth.

**What the job is doing comes from the bridge plugin, not from guessing.** `~/.config/opencode/plugins/hermes-job-bridge.js`
subscribes to the server event stream and, for sessions whose id starts `ses-job-`, writes
`~/.hermes/state/opencode/sessions/<session>.json` plus an append-only `events.jsonl`: `state`
(`running|question|permission|done|failed`), the question text, the console link, and `questionPending`
when the run ended while a question was still unanswered. Read it with `hermes-oc [job-id]` instead of
tailing the job log — an unanswered question shows as `⏸`. The plugin is not loaded until the background
server restarts (`opencode service restart`); the first restart after an edit can throw a `service.stop`
stack trace and still come up, so re-run it and check `opencode service status`.

**Never answer a job's question on Marko's behalf.** OpenCode cancels the form in `run` mode, but the
question was still addressed to him; answering it (e.g. resuming with `opencode run --session <id>`)
replaces his decision with yours and silently finishes work he wanted to steer. Report the question with
the console link and stop — `hermes-oc` gives both lines. He also gets the phone notification from the
`opencode-notify` plugin (Telegram + deep link), so a second push is duplication, not redundancy.

**A parked OpenCode job is `needs_decision`, and `--answer` drives it.** The wrapper reads the bridge
record after every `--dev` run: `questionPending` turns the status into `needs_decision` with
`decision = "OpenCode pita: <question>"`, and the marker turn is told to end its reply with the literal
`DECISION: …` line — without that line the app never paints the task red („traži odluku").
`hermes-job --job-id <id> --answer "<choice>"` branches on `engine == opencode` and resumes with
`opencode run --session ses-job-<id> "Odgovor na tvoje pitanje: <choice>"` in the job's repo, then
re-reads the bridge record (a question older than the answer does not count as still pending) and
writes a closing marker turn so the DECISION line stops being the thread's last message.

Use plain `hermes` (no `--dev`) when the task needs review, a decision, or heavy Hermes tooling.

## Pitfalls

- **A job that drives a client connected to the same gateway writes into the user's chat.** An emulator
  or test build of the phone app resumes the most recent session, so anything the job types or dictates
  there arrives as a `role=user` message in the parent conversation — the user sees sentences he never
  wrote and rightly rejects them. Tell the job to open a throwaway session first (or use a debug build
  that starts in its own `Test · …` conversation), to drive the UI with `adb input` only, and to stop
  the app when done.

- **`hermes-job --status <id>`'s `summary` is the prompt echo, not the report.** Read the tail of
  `~/.hermes/logs/jobs/<id>-<slug>.log` for what the job actually concluded (files, hashes, what it
  left out); the status JSON tells you only status, exit code, session id and duration.
- **A job can only do what a headless run can do.** If the deliverable needs a click inside a GUI
  application (running a vendor script from its own dialog, approving a modal), no job can finish it —
  do that part in the parent with the right permissions, or hand the single click to the user and say
  so, instead of launching a job that will stall.
- **A throwaway variant build deletes the published APK.** AGP prunes stale variant outputs, so a
  `-PbetaNumber=99` "just to check it compiles" wipes the current beta APK out of the served folder
  and the updater answers "no apk" until it is rebuilt and pushed back — check the channel's
  `/version` afterwards, or verify a gradle change with `assembleDebug` instead of a publishable
  variant.

- **A job that ends in seconds with `failed` did not run — its work may still be on disk.** Two shapes:
  a refused `--answer` ("This chat is open in another Hermes window/terminal" — a stale claim) or
  `Session not found: <garbage>` where the recorded `session_id` is itself corrupt (the status JSON can
  pick up a fragment of the job's code output instead of the id, e.g. a Kotlin `getString(...)` call).
  Neither means the work is lost: `git log`/`git status` in the repo first, verify the code compiles,
  and commit what is there. Re-launching replays the whole task over an uncommitted tree and risks
  fighting the version bump the first run already made. The same check applies to a **timeout**: the
  wrapper's `--answer` resume gives up after an hour with exit 1, but the run may have finished its
  edits and committed minutes earlier — the repo, not the exit code, tells you what happened.
- **A DECISION can be recorded as prompt echo.** When the recorded `decision` text starts mid-sentence or
  quotes the prompt's own closing line, the job misfiled it: read the tail of the job log for the real
  question before answering, or you answer a fragment.
- **A marker thread is bound to its repo.** It stores the repo as its working folder, so reusing the same
  job/thread name against a different (or deleted) directory makes the next marker turn fail with
  “This chat's working folder no longer exists”. Use a stable repo path per job/thread, and a new
  thread name when the repo really moves.
- **Never put a backtick or an unbalanced quote in `--answer`**: the shell eats it, the answer arrives
  truncated and the job runs with half an instruction.

- **Never key a job by a second-resolution timestamp alone.** Two jobs launched together overwrite
  each other's status and log; the wrapper appends a short random suffix — keep it if you rewrite it.
- **Parallel jobs on one repo collide.** Two jobs editing the same file fight over the working tree.
  One writer per file: split by file, or run them one after another. Cap ~2 concurrent jobs.
- **Never `git add -A` while a job is running.** Its version bump, changelog section and build edits are
  uncommitted in the same tree, so a blanket add sweeps them into your commit and the job's own commit
  step then finds nothing to stage — the release metadata ends up under the wrong message and the job
  reports a failure that is only cosmetic. Stage the exact paths you touched (`git add AGENTS.md
  marketing/plan.md`); everything else in `git status` belongs to the job until it reports.
- **One run per job+thread at a time.** A re-run of the same `--job`/`--thread` appends to the *same*
  session, so two concurrent runs interleave into one transcript and both claim the thread. A thread
  is a conversation, not a queue: parallelise with a second thread name, not by launching twice.
- **A job that touches the changelog or the version breaks the release loop.** Say it in the prompt
  every time; the job has no memory of the convention.
- **`--source job` (a custom source) fails** with `invalid_params` from the model connection — use
  `cli`.
- **The alert is Telegram today; FCM replaces it.** `hermes send` pings the phone now. The app also
  polls its session list and can raise a local notification, but a real push needs the FCM chain
  above to be running — say which one is live instead of promising a channel that is not wired yet.
- **A finished job is not a reviewed change.** It commits its own work, so the parent still reads
  `git diff` before publishing — but it never bumps the version, edits a shipped changelog section or
  publishes.
- **A long thread can be too big to open from the phone.** The gateway refuses a resume over
  `sessions.max_resume_messages` (a job thread with ~180 messages hits it), and a client that asks
  for the full transcript (`lazy: false, omit_messages: false`) gets an error and an empty screen.
  Large threads must be resumed lazily (`lazy: true, defer_history: true`); a job that grows past a
  few hundred messages is a signal to close it out and start a fresh thread rather than keep
  appending.
