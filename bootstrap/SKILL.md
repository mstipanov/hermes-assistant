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

Do **not** use for: a one-file edit you can finish in a turn. A job has no *interactive* channel, but it
can still ask: the hermes engine parks on a `DECISION:` line, the OpenCode engine on a question form (see
"Engine: hermes or opencode"), and either way the thread turns red in the app and a notification reaches
the phone.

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
   `git diff`, run the build, and look for the trap the fix usually introduces. **For a UI job, the
   claim "verified on the emulator" needs a method in the prompt**: require node-based taps
   (`uiautomator dump` → find by text → tap its bounds → confirm the screen changed) and one screenshot
   per step, because a job that taps remembered coordinates reports success from a screenshot of a screen
   it never left. When the user then says "nothing changed", re-run the exact path he names before
   patching anything a third time.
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

## The DECISION protocol (how a job asks)

Headless runs have no approval or clarify channel and one-shot mode bypasses approvals, so a job
must never guess. Every job prompt ends with:

> If you need a decision from the user, end your reply with a line `DECISION: <question>` instead
> of guessing.

**That line is protocol the wrapper appends; never let it into a job's own output.** A job that reads
`~/.hermes/bin/hermes-job` or this skill (or echoes its prompt) prints the literal placeholder, and an
old runner parked the whole job on `"<question>"`. The parser now reads only the last 15 lines and
drops the placeholder text, so a deeper echo cannot park a job — but a prompt that pastes the template
unquoted still teaches the job to end on it.

**A DECISION is for a product choice, not for housekeeping.** Name in the prompt which low-stakes details
the job may settle itself — emulator/test-device state, formatting, two equivalent implementations,
whether to leave a debug build installed — or it will park the thread on one of them and wait for an
answer that changes nothing the user cares about. Reserve DECISION for what changes what he gets: scope,
behaviour, wording he will read, which designs get published. Answering a parked housekeeping question
costs a resume plus a notification for zero information.

**Ask the scope question in the launching turn, not after the job parks on it.** A planning or analysis
job whose output hinges on one product choice („does this capability stay gone?“, „read-only forever?“)
will read both codebases and then stop on exactly that question. If you know the answer, write it into the
prompt; if you do not, ask the user in the same turn you launch, so the answer is already there while the
job is still reading — otherwise the first run produces nothing but a notification.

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

The phone's session switcher shows the same jobs under **Zadaci**. The wrapper states the status itself:
every marker message it writes ends with a machine-readable line

    [hermes-job status: running|done|failed|needs_decision]

The token is appended by the wrapper itself (`marker_turn(..., status=…)`), never requested from the model —
Hermes paraphrases the wrapper's turn in its reply, so a token asked for in prose would not survive into the
thread. Because of that split the client has to scan the thread's **last few** messages, not just the newest
one: the deterministic user turn carries the token, the assistant reply above it does not. The client maps
that token to `radi` / `gotovo` / `neuspjelo` / `traži odluku`. **Prefer the token over
anything inferred from prose**, because prose statuses go stale: a `DECISION:` line stays in a thread's last
message long after the question was answered, so a row keyed on it reads red forever. Fall back to
`DECISION:`/marker text (and only then to `ended_at`) for threads written before the token existed — but
evaluate that fallback on the **newest message that carries any marker**, never on the window joined into
one blob: a blob scan lets an old DECISION line outrank the later „odgovoreno … (status: done)" marker and
keeps a finished job red forever. That view is a list, not an alert — the Telegram message is what reaches the user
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

A software-development job runs through the OpenCode CLI:

```bash
hermes-job --repo ~/IdeaProjects/x --job "X" --thread "t" --dev --prompt-file p.txt
```

`--dev` picks `dev_engine` from `~/.hermes/state/jobs/config.json`; `--engine hermes|opencode` overrides
it. The wrapper writes a marker thread `⚙ <Job> · <Thread> [opencode]` (so the task shows under „Zadaci"
with the chip and a console link), runs `opencode run --session ses-job-<job id>` in the repo, and writes
the outcome back into that thread. A question parks the job as `needs_decision` and `--answer` resumes the
same OpenCode session.

Deep link, bridge plugin, `hermes-oc`, the status-from-marker rule and the question protocol:
[`references/opencode-engine.md`](references/opencode-engine.md).

**A running OpenCode task is silent**, so status must come from the marker text, not from message
activity — see the reference for the rule and why the activity rule lies.

**Never answer a job's question on Marko's behalf.** OpenCode cancels the form in `run` mode, but the
question was still addressed to him; answering it (e.g. resuming with `opencode run --session <id>`)
replaces his decision with yours and silently finishes work he wanted to steer. Report the question with
the console link and stop — `hermes-oc` gives both lines. He also gets the phone notification from the
`opencode-notify` plugin (Telegram + deep link), so a second push is duplication, not redundancy.

**A parked OpenCode job is `needs_decision`, and `--answer` drives it.** The wrapper reads the bridge
record after every `--dev` run, parks the job with `decision = "OpenCode pita: <question>"`, and
`hermes-job --job-id <id> --answer "<choice>"` resumes `ses-job-<id>` in the job's repo, then closes the
thread with a marker turn so the DECISION line stops being its last message.

Use plain `hermes` (no `--dev`) only when the task needs Hermes-side tooling — vision checks, Home
Assistant, the phone, files that only exist on this Mac — or when the deliverable is a review or an
analysis rather than code. **"It might need a decision" is not a reason to pick hermes** (a `--dev` run
parks on the question and `--answer` resumes it in the same session), and **neither is "it needs a
careful UI judgement plus emulator screenshots"** — an OpenCode job installs, taps and screenshots the
same as a Hermes one. When you do deviate, say in one line why, before the job reports.

**`exit 0` from an OpenCode run proves nothing.** A cancelled question, an assumed answer or an agent that
gave up all end with status 0, and the wrapper then reports `done` for a tree that never changed (a
test job asked for a colour, got the form cancelled, wrote no file at all — and looked successful).
Verify the artifact after every `--dev` job: the file, the commit, the build output, `git status` in the
repo. Never report an OpenCode task as finished from its exit code alone.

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
- **A DECISION can be recorded as prompt echo.** `parse_decision` only reads the last 15 lines and
  ignores `<question>`/`question`, so the runner's own docstring is no longer mistaken for a question.
  Records written before that fix can still carry `"<question>"`: they report `done` with no
  question, and the stale marker thread keeps the task red until a closing marker turn (no decision
  line) lands in it. When the recorded `decision` text starts mid-sentence, read the job log's tail
  before answering — otherwise you answer a fragment.
- **The OpenCode bridge can report a placeholder question too.** A `--dev` run whose form was cancelled
  sometimes leaves `questionPending: true` with `question` literally `"<question>"`, parking a job that
  actually finished. The wrapper now ignores a bridge question that strips to `<question>`/`question`, but
  when a record is already stuck that way: read the log tail, confirm the work landed, then set
  `status: done` in `~/.hermes/state/jobs/<id>.json` rather than spending an `--answer` turn on it.
- **Stale red rows are repaired with a message, not a rebuild.** A thread whose last message still
  carries `DECISION:` keeps painting red until something newer lands in it. Insert one closing message
  that contains no DECISION line —
  `insert into messages (session_id, role, content, timestamp) values ('<id>', 'assistant',
  'Završeno.\n[hermes-job status: done]', strftime('%s','now'))` in `~/.hermes/state.db` — and the client
  reads the token on its next 60 s poll. Do this only after checking the job's own status file says
  `done`; the row is a display bug, not evidence the work finished.
  **Scope the repair to `[opencode]` threads** (`select id from sessions where title like '%[opencode]%'`):
  the token is only read there, and one extra message in a plain thread bumps `last_activity_at`, which is
  exactly what the activity rule uses — a cosmetic fix turns finished jobs into „radi" and litters the
  user's real conversations. A backfill that ran across every `⚙` thread has to be undone by deleting the
  rows it wrote from the non-opencode sessions.
- **A marker thread is bound to its repo.** It stores the repo as its working folder, so reusing the same
  job/thread name against a different (or deleted) directory makes the next marker turn fail with
  “This chat's working folder no longer exists”. Use a stable repo path per job/thread, and a new
  thread name when the repo really moves.
- **Never put a backtick or an unbalanced quote in `--answer`**: the shell eats it, the answer arrives
  truncated and the job runs with half an instruction.

- **An interrupted turn can leave a half-applied version bump in the tree.** A prompt whose launch was
  killed (a cancelled tool call, a turn cut off mid-way) may still have edited `app/build.gradle.kts`, so a
  beta gets cut on top of a `versionCode`/`versionName` nobody chose — it happened here and only showed up as
  "2 modified files" before the release job. Before any publish job, read `git status --short` and the
  version lines, and decide deliberately whether that pending edit is the one to ship.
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
