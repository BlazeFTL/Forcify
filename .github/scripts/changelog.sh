#!/usr/bin/env bash
set -euo pipefail

TAG="${1:?usage: changelog.sh <tag>}"

PREV="$(git tag --list 'v[0-9]*' --sort=-v:refname | grep -vxF "$TAG" | head -n1 || true)"
RANGE="HEAD"
if [ -n "$PREV" ]; then
  RANGE="$PREV..HEAD"
fi

declare -A body
re='^([a-zA-Z]+)(\([^)]*\))?!?:[[:space:]]*(.*)$'

while IFS=$'\x1f' read -r hash subject; do
  [ -n "${subject:-}" ] || continue
  case "$subject" in
    "chore: bump version"*|"Merge "*) continue ;;
  esac
  type="other"
  msg="$subject"
  if [[ $subject =~ $re ]]; then
    type="${BASH_REMATCH[1],,}"
    msg="${BASH_REMATCH[3]}"
  fi
  case "$type" in
    feat|feature) sec="Features" ;;
    fix|bugfix) sec="Fixes" ;;
    perf) sec="Performance" ;;
    refactor) sec="Refactor" ;;
    docs) sec="Docs" ;;
    build|ci) sec="Build & CI" ;;
    chore|style|test|revert) sec="Chores" ;;
    *) sec="Other"; msg="$subject" ;;
  esac
  body["$sec"]+="- ${msg} (${hash})"$'\n'
done < <(git log "$RANGE" --no-merges --pretty=tformat:'%h%x1f%s')

echo "## What's changed"
echo
found=0
for sec in "Features" "Fixes" "Performance" "Refactor" "Docs" "Build & CI" "Chores" "Other"; do
  if [ -n "${body[$sec]:-}" ]; then
    found=1
    printf '### %s\n%s\n' "$sec" "${body[$sec]}"
  fi
done
if [ "$found" = 0 ]; then
  echo "- No notable changes"
  echo
fi

if [ -n "$PREV" ] && [ -n "${GITHUB_REPOSITORY:-}" ]; then
  echo "**Full changelog**: ${GITHUB_SERVER_URL:-https://github.com}/${GITHUB_REPOSITORY}/compare/${PREV}...${TAG}"
fi
