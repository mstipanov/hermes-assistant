bundle 0.57 (80)

# Install the Hermes job bundle

This bundle is the app's own task machinery, handed to the Hermes server this phone is connected
to. Run every step on that server, in the user's shell (not in a container, unless the Hermes
installation lives there). Do not skip a check: each one is the proof the next step depends on.

Paths are relative to the current user's home. If `$HOME` is set to a sandbox while testing,
honour it — the whole bundle lives under `~`.

## 0. Unpack

```sh
mkdir -p "$HOME/.hermes/bootstrap-src"
tar -xzf hermes-bootstrap.tar.gz -C "$HOME/.hermes/bootstrap-src"
cd "$HOME/.hermes/bootstrap-src/bootstrap"
```

Check: `ls` lists `hermes-job`, `SKILL.md`, `hermes-job-bridge.js`,
`session-list-ended-at.patch`, `INSTALL.md`, `VERSION`, `install.sh`.

The one-line form of steps 1–3 is `sh install.sh`; it is exactly the same operations and prints
the same checks. Steps 4–6 still need a human decision.

## 1. Write the four files

```sh
mkdir -p "$HOME/.hermes/bin" \
         "$HOME/.hermes/skills/autonomous-ai-agents/long-jobs" \
         "$HOME/.config/opencode/plugins" \
         "$HOME/.hermes/patches"
cp hermes-job                    "$HOME/.hermes/bin/hermes-job"
cp SKILL.md                      "$HOME/.hermes/skills/autonomous-ai-agents/long-jobs/SKILL.md"
cp hermes-job-bridge.js          "$HOME/.config/opencode/plugins/hermes-job-bridge.js"
cp session-list-ended-at.patch   "$HOME/.hermes/patches/session-list-ended-at.patch"
chmod +x "$HOME/.hermes/bin/hermes-job"
```

Check:

```sh
test -x "$HOME/.hermes/bin/hermes-job" && echo "hermes-job: executable"
test -s "$HOME/.hermes/skills/autonomous-ai-agents/long-jobs/SKILL.md" && echo "skill: present"
test -s "$HOME/.config/opencode/plugins/hermes-job-bridge.js" && echo "bridge: present"
test -s "$HOME/.hermes/patches/session-list-ended-at.patch" && echo "patch: present"
```

All four lines must print.

## 2. Configure the engine (only if missing)

```sh
mkdir -p "$HOME/.hermes/state/jobs"
if [ ! -f "$HOME/.hermes/state/jobs/config.json" ]; then
  printf '%s\n' '{"engine":"hermes","dev_engine":"opencode"}' \
    > "$HOME/.hermes/state/jobs/config.json"
  echo "config: written"
else
  echo "config: kept (already exists)"
fi
```

Check: `cat "$HOME/.hermes/state/jobs/config.json"` prints a JSON object. Never overwrite an
existing file: it holds the user's engine choice.

## 3. Check the CLIs

```sh
command -v opencode || echo "opencode: MISSING"
command -v hermes   || echo "hermes: MISSING"
```

- `opencode` present: `dev_engine: opencode` works and development tasks run in OpenCode with the
  `[opencode]` chip in the app.
- `opencode` missing: that is not an error. Say plainly that **tasks will stay on hermes** —
  `dev_engine` is ignored without the CLI, and nothing fails silently. Do not pretend the
  OpenCode path is available.
- `hermes` missing: the wrapper can do nothing. Stop and report it; the user has to point
  `HERMES_BIN` at the real binary (or put `hermes` on `PATH`).
- Optional: set `HERMES_OPENCODE_HOST=https://<your-opencode-console>` to get console links.
  Without it the wrapper and the bridge omit the link instead of using someone else's host.

Check: every missing line was mentioned in the report.

## 4. Verify the wrapper

```sh
"$HOME/.hermes/bin/hermes-job" --list
```

Check: it exits 0 with either nothing (a fresh install) or one status line per job. A Python
traceback means the install is not usable — fix that before reporting success.

## 5. Optional: apply the session.list patch

Only with the user's explicit consent. It adds `ended_at` and `last_activity_at` to the gateway's
`session.list`, which is what lets the app tell a finished job from a running one.

```sh
cd <the Hermes source tree that owns tui_gateway/methods_session.py>
git apply --check "$HOME/.hermes/patches/session-list-ended-at.patch" &&
  git apply "$HOME/.hermes/patches/session-list-ended-at.patch"
```

Check: `git apply --check` prints nothing and exits 0 before the real apply; afterwards
`git diff -- tui_gateway/methods_session.py` shows the two added fields.

**`hermes update` wipes this patch** because it replaces the source tree. Re-apply it after every
update, or skip it if the app already shows correct running/finished states.

## 6. Report

Finish with exactly three lines:

1. `written: <files and the config file, with their paths>` — or `written: nothing`.
2. `skipped: <what was not installed and why>` — e.g. `skipped: session.list patch (no consent)`.
3. `needs you: <what only the user can decide or fix>` — or `needs you: nothing`.

Mention the CLIs in line 2 or 3: if `opencode` is missing, line 3 says tasks stay on hermes.
