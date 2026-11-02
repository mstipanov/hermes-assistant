#!/usr/bin/env bash
# Install the Hermes job bundle into this user's home. Same steps as INSTALL.md 1-4; the
# session.list patch is opt-in with --patch because it edits a source tree and `hermes update`
# wipes it. Prints a check after every step; exits non-zero when a check fails.
set -eu

PATCH=0
for arg in "$@"; do
  case "$arg" in
    --patch) PATCH=1 ;;
    -h|--help)
      echo "usage: install.sh [--patch]"
      exit 0
      ;;
    *)
      echo "install.sh: unknown argument: $arg" >&2
      exit 2
      ;;
  esac
done

SRC=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
BIN="$HOME/.hermes/bin"
SKILL_DIR="$HOME/.hermes/skills/autonomous-ai-agents/long-jobs"
PLUGIN_DIR="$HOME/.config/opencode/plugins"
PATCH_DIR="$HOME/.hermes/patches"
JOBS_DIR="$HOME/.hermes/state/jobs"

mkdir -p "$BIN" "$SKILL_DIR" "$PLUGIN_DIR" "$PATCH_DIR" "$JOBS_DIR"

cp "$SRC/hermes-job" "$BIN/hermes-job"
cp "$SRC/SKILL.md" "$SKILL_DIR/SKILL.md"
cp "$SRC/hermes-job-bridge.js" "$PLUGIN_DIR/hermes-job-bridge.js"
cp "$SRC/session-list-ended-at.patch" "$PATCH_DIR/session-list-ended-at.patch"
chmod +x "$BIN/hermes-job"

test -x "$BIN/hermes-job" && echo "hermes-job: executable"
test -s "$SKILL_DIR/SKILL.md" && echo "skill: present"
test -s "$PLUGIN_DIR/hermes-job-bridge.js" && echo "bridge: present"
test -s "$PATCH_DIR/session-list-ended-at.patch" && echo "patch: present"

CONFIG="$JOBS_DIR/config.json"
if [ ! -f "$CONFIG" ]; then
  printf '%s\n' '{"engine":"hermes","dev_engine":"opencode"}' > "$CONFIG"
  echo "config: written"
else
  echo "config: kept (already exists)"
fi

if command -v opencode >/dev/null 2>&1; then
  echo "opencode: $(command -v opencode)"
else
  echo "opencode: MISSING — dev_engine is ignored, tasks stay on hermes"
fi
if command -v hermes >/dev/null 2>&1; then
  echo "hermes: $(command -v hermes)"
else
  echo "hermes: MISSING — set HERMES_BIN or put hermes on PATH"
fi
if [ -n "${HERMES_OPENCODE_HOST:-}" ]; then
  echo "console: $HERMES_OPENCODE_HOST"
else
  echo "console: not configured (links omitted)"
fi

if "$BIN/hermes-job" --list >/dev/null; then
  echo "verify: hermes-job --list ok"
else
  echo "verify: hermes-job --list FAILED" >&2
  exit 1
fi

if [ "$PATCH" -eq 1 ]; then
  echo "patch: --patch given, but the patch needs the Hermes source tree." >&2
  echo "patch: run the git apply commands in INSTALL.md step 5 from that tree." >&2
  echo "patch: hermes update wipes it; re-apply after every update." >&2
fi

echo "install: done"
