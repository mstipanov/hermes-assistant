#!/usr/bin/env bash
# Keep bootstrap/ in step with the live copies on this machine.
#
# The APK ships whatever sits in bootstrap/, so a wrapper fix made today would otherwise reach a
# stranger only if someone remembered to copy it by hand. Run this before every release; CI-friendly
# `--check` exits 1 when the bundle has drifted.
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST="$REPO/bootstrap"
HOME_DIR="${HOME:?}"
CHECK=0
[ "${1:-}" = "--check" ] && CHECK=1

# name|live path|bundle name
FILES=(
  "hermes-job|$HOME_DIR/.hermes/bin/hermes-job|hermes-job"
  "SKILL.md|$HOME_DIR/.hermes/skills/autonomous-ai-agents/long-jobs/SKILL.md|SKILL.md"
  "hermes-job-bridge.js|$HOME_DIR/.config/opencode/plugins/hermes-job-bridge.js|hermes-job-bridge.js"
  "session-list-ended-at.patch|$HOME_DIR/.hermes/patches/session-list-ended-at.patch|session-list-ended-at.patch"
)

drift=0
for entry in "${FILES[@]}"; do
  IFS='|' read -r label src name <<<"$entry"
  if [ ! -f "$src" ]; then
    echo "MISSING  $label  ($src)" >&2
    drift=1
    continue
  fi
  if cmp -s "$src" "$DEST/$name"; then
    printf 'same     %-28s %s\n' "$label" "$(shasum -a 256 "$src" | cut -c1-8)"
  else
    drift=1
    if [ "$CHECK" = "1" ]; then
      printf 'DRIFT    %-28s bundle=%s live=%s\n' "$label" \
        "$(shasum -a 256 "$DEST/$name" 2>/dev/null | cut -c1-8)" "$(shasum -a 256 "$src" | cut -c1-8)"
    else
      cp "$src" "$DEST/$name"
      printf 'updated  %-28s %s\n' "$label" "$(shasum -a 256 "$src" | cut -c1-8)"
    fi
  fi
done

# VERSION mirrors the app's versionName/versionCode, read from the same Gradle file the build uses.
# A beta build records the suffix the APK carries, in the same shape the hand-over dialog shows:
# `BETA_NUMBER=5 ./tools/refresh-bootstrap.sh` writes "0.59-beta5 (88)". Without the variable the
# plain form is written, and `--check` accepts either, because the bundle's identity is the
# versionName plus the versionCode — the -beta<N> suffix is build metadata.
GRADLE="$REPO/app/build.gradle.kts"
VNAME=$(grep -oE 'versionName = "[^"]+"' "$GRADLE" | head -1 | sed -E 's/.*"([^"]+)"/\1/')
VCODE=$(grep -oE 'versionCode = [0-9]+' "$GRADLE" | head -1 | grep -oE '[0-9]+')
SUFFIX=""
[ -n "${BETA_NUMBER:-}" ] && SUFFIX="-beta$BETA_NUMBER"
EXPECTED="$VNAME$SUFFIX ($VCODE)"
CURRENT="$(cat "$DEST/VERSION" 2>/dev/null || true)"
if [ "$CURRENT" = "$EXPECTED" ]; then
  printf 'same     %-28s %s\n' "VERSION" "$CURRENT"
elif [ -z "$SUFFIX" ] && [[ "$CURRENT" =~ ^"$VNAME"-beta[0-9]+\ \("$VCODE"\)$ ]]; then
  printf 'same     %-28s %s\n' "VERSION" "$CURRENT"
elif [ "$CHECK" = '1' ]; then
  drift=1
  printf 'DRIFT    %-28s bundle=%s app=%s\n' "VERSION" "$CURRENT" "$EXPECTED"
else
  printf '%s\n' "$EXPECTED" >"$DEST/VERSION"
  printf 'updated  %-28s %s\n' "VERSION" "$EXPECTED"
fi

# install.sh is hand-written next to the bundle; report it so a missing script is never silent.
[ -f "$DEST/install.sh" ] && printf 'present  %-28s %s\n' "install.sh" "$(shasum -a 256 "$DEST/install.sh" | cut -c1-8)"

if [ "$CHECK" = "1" ] && [ "$drift" = "1" ]; then
  echo "bootstrap/ is stale — run tools/refresh-bootstrap.sh" >&2
  exit 1
fi
