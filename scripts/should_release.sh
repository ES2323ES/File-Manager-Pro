#!/usr/bin/env bash
set -euo pipefail

# Determines whether a push/commit range bumped versionName or versionCode in app/build.gradle.
# Usage: scripts/should_release.sh [BEFORE_SHA] [HEAD_SHA]
# Prints "true" or "false" on stdout.

BEFORE_SHA="${1:-}"
HEAD_SHA="${2:-HEAD}"
ZERO_SHA="0000000000000000000000000000000000000000"

extract_version_at() {
  local sha="$1"
  local content=""
  if git cat-file -e "${sha}:app/build.gradle" 2>/dev/null; then
    content="$(git show "${sha}:app/build.gradle")"
  elif git cat-file -e "${sha}:android-app/app/build.gradle" 2>/dev/null; then
    content="$(git show "${sha}:android-app/app/build.gradle")"
  else
    echo ""
    return 0
  fi
  local vname vcode
  vname="$(printf '%s
' "$content"     | grep -E '^[[:space:]]*versionName[[:space:]]+"'     | head -n 1     | sed -E 's/.*versionName[[:space:]]+"([^"]+)".*/\1/' || true)"
  vcode="$(printf '%s
' "$content"     | grep -E '^[[:space:]]*versionCode[[:space:]]+[0-9]+'     | head -n 1     | sed -E 's/^[[:space:]]*versionCode[[:space:]]+([0-9]+).*/\1/' || true)"
  if [ -z "$vname" ] && [ -z "$vcode" ]; then
    echo ""
    return 0
  fi
  echo "${vname}|${vcode}"
}

HEAD_RESOLVED="$(git rev-parse --verify "${HEAD_SHA}^{commit}" 2>/dev/null || true)"
if [ -z "$HEAD_RESOLVED" ]; then
  echo "false"
  exit 0
fi

CURR_VER="$(extract_version_at "$HEAD_RESOLVED")"
if [ -z "$CURR_VER" ]; then
  echo "false"
  exit 0
fi

BASE_RESOLVED=""
if [ -n "$BEFORE_SHA" ] && [ "$BEFORE_SHA" != "$ZERO_SHA" ]; then
  if git cat-file -e "${BEFORE_SHA}^{commit}" 2>/dev/null      && git merge-base --is-ancestor "$BEFORE_SHA" "$HEAD_RESOLVED" 2>/dev/null; then
    BASE_RESOLVED="$(git rev-parse --verify "${BEFORE_SHA}^{commit}")"
  fi
fi

# Fallback cleanly for new branches (all-zero before), force-pushes, or missing ancestors
if [ -z "$BASE_RESOLVED" ]; then
  for cand_branch in origin/main main origin/master master; do
    if git rev-parse --verify "$cand_branch" >/dev/null 2>&1; then
      CAND_HASH="$(git rev-parse --verify "$cand_branch")"
      if [ "$CAND_HASH" != "$HEAD_RESOLVED" ]; then
        MB="$(git merge-base "$cand_branch" "$HEAD_RESOLVED" 2>/dev/null || true)"
        if [ -n "$MB" ] && [ "$MB" != "$HEAD_RESOLVED" ]; then
          BASE_RESOLVED="$MB"
          break
        fi
      fi
    fi
  done
  if [ -z "$BASE_RESOLVED" ]; then
    BASE_RESOLVED="$(git rev-parse --verify "${HEAD_RESOLVED}^1" 2>/dev/null || true)"
  fi
fi

if [ -z "$BASE_RESOLVED" ]; then
  echo "true"
  exit 0
fi

PREV_VER="$(extract_version_at "$BASE_RESOLVED")"
if [ "$CURR_VER" != "$PREV_VER" ]; then
  echo "true"
  exit 0
fi

if git log --format='%H' "${BASE_RESOLVED}..${HEAD_RESOLVED}" | while IFS= read -r c; do
  P1="$(git rev-parse --verify "${c}^1" 2>/dev/null || true)"
  if [ -n "$P1" ]; then
    V_C="$(extract_version_at "$c")"
    V_P="$(extract_version_at "$P1")"
    if [ -n "$V_C" ] && [ "$V_C" != "$V_P" ]; then
      echo "CHANGED"
      break
    fi
  fi
done | grep -q "CHANGED"; then
  echo "true"
else
  echo "false"
fi
