#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SHOULD_RELEASE="${SCRIPT_DIR}/should_release.sh"

if [ ! -f "$SHOULD_RELEASE" ]; then
  echo "ERROR: Missing $SHOULD_RELEASE"
  exit 1
fi

TMP_REPO="$(mktemp -d)"
trap 'rm -rf "$TMP_REPO"' EXIT

cd "$TMP_REPO"
git init -q -b main
git config user.email "ci-test@example.invalid"
git config user.name "CI Test"

mkdir -p app
cat > app/build.gradle <<'EOF'
android {
    defaultConfig {
        versionCode 46
        versionName "0.3.9"
    }
}
EOF
git add app/build.gradle
git commit -q -m "base 0.3.9"
BASE_MAIN="$(git rev-parse HEAD)"

# Case (a): 3 commits where version bump happens in the 1st commit, follow-up commits touch other files
sed -i 's/0.3.9/0.4.0/' app/build.gradle
git commit -q -am "bump version to 0.4.0"
echo "a1" > note.txt
git add note.txt
git commit -q -m "followup 1"
echo "a2" >> note.txt
git commit -q -am "followup 2"
HEAD_A="$(git rev-parse HEAD)"

RES_A="$(bash "$SHOULD_RELEASE" "$BASE_MAIN" "$HEAD_A")"
if [ "$RES_A" != "true" ]; then
  echo "FAIL Case (a): expected true when bump occurred in 1st of 3 commits, got '$RES_A'"
  exit 1
fi
echo "PASS Case (a): multi-commit with bump in 1st commit -> true"

# Case (b): 3 commits with no version bump at all
BEFORE_B="$HEAD_A"
echo "b1" >> note.txt
git commit -q -am "no bump 1"
echo "b2" >> note.txt
git commit -q -am "no bump 2"
echo "b3" >> note.txt
git commit -q -am "no bump 3"
HEAD_B="$(git rev-parse HEAD)"

RES_B="$(bash "$SHOULD_RELEASE" "$BEFORE_B" "$HEAD_B")"
if [ "$RES_B" != "false" ]; then
  echo "FAIL Case (b): expected false when no version bump occurred, got '$RES_B'"
  exit 1
fi
echo "PASS Case (b): 3 commits with no version bump -> false"

# Case (c): version bump in the last commit
BEFORE_C="$HEAD_B"
echo "c1" >> note.txt
git commit -q -am "prep commit"
sed -i 's/0.4.0/0.4.1/' app/build.gradle
git commit -q -am "bump version in last commit"
HEAD_C="$(git rev-parse HEAD)"

RES_C="$(bash "$SHOULD_RELEASE" "$BEFORE_C" "$HEAD_C")"
if [ "$RES_C" != "true" ]; then
  echo "FAIL Case (c): expected true when bump occurred in last commit, got '$RES_C'"
  exit 1
fi
echo "PASS Case (c): bump in last commit -> true"

# Case (d): new branch push (all-zero before SHA) + unreachable force-push fallback + merge commit
git checkout -q -b feature-release "$HEAD_C"
sed -i 's/0.4.1/0.4.2/' app/build.gradle
git commit -q -am "feature branch bump 0.4.2"
echo "d2" >> note.txt
git commit -q -am "feature follow-up"
HEAD_D="$(git rev-parse HEAD)"

RES_D="$(bash "$SHOULD_RELEASE" "0000000000000000000000000000000000000000" "$HEAD_D")"
if [ "$RES_D" != "true" ]; then
  echo "FAIL Case (d): expected true on new branch with bump relative to main, got '$RES_D'"
  exit 1
fi
echo "PASS Case (d): new branch (all-zero before SHA) -> true"

# Bonus Case (e): new branch with NO version bump
git checkout -q -b feature-no-bump "$HEAD_C"
echo "e1" >> note.txt
git commit -q -am "docs only branch"
HEAD_E="$(git rev-parse HEAD)"
RES_E="$(bash "$SHOULD_RELEASE" "0000000000000000000000000000000000000000" "$HEAD_E")"
if [ "$RES_E" != "false" ]; then
  echo "FAIL Case (e): expected false on new branch with no version bump, got '$RES_E'"
  exit 1
fi
echo "PASS Case (e): new branch without version bump -> false"

# Bonus Case (f): merge commit back into main
git checkout -q main
BEFORE_F="$(git rev-parse HEAD)"
git merge -q --no-ff feature-release -m "Merge feature-release"
HEAD_F="$(git rev-parse HEAD)"
RES_F="$(bash "$SHOULD_RELEASE" "$BEFORE_F" "$HEAD_F")"
if [ "$RES_F" != "true" ]; then
  echo "FAIL Case (f): expected true for merge commit bringing version bump, got '$RES_F'"
  exit 1
fi
echo "PASS Case (f): merge commit with version bump -> true"


# Case (g): dependency/config edit in app/build.gradle WITHOUT versionName/versionCode bump -> false
BEFORE_G="$(git rev-parse HEAD)"
cat >> app/build.gradle <<'EOF'
// dependency tweak without version bump
EOF
git commit -q -am "build.gradle tweak without version bump"
HEAD_G="$(git rev-parse HEAD)"
RES_G="$(bash "$SHOULD_RELEASE" "$BEFORE_G" "$HEAD_G")"
if [ "$RES_G" != "false" ]; then
  echo "FAIL Case (g): expected false when app/build.gradle changed without version bump, got '$RES_G'"
  exit 1
fi
echo "PASS Case (g): app/build.gradle edit without version bump -> false"

# Case (h): versionCode bump only (same versionName) -> true
BEFORE_H="$HEAD_G"
sed -i 's/versionCode 46/versionCode 47/' app/build.gradle
git commit -q -am "bump versionCode only"
HEAD_H="$(git rev-parse HEAD)"
RES_H="$(bash "$SHOULD_RELEASE" "$BEFORE_H" "$HEAD_H")"
if [ "$RES_H" != "true" ]; then
  echo "FAIL Case (h): expected true when versionCode bumped, got '$RES_H'"
  exit 1
fi
echo "PASS Case (h): versionCode bump only -> true"

echo "ALL should_release.sh tests PASSED"
