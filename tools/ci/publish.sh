#!/bin/bash
# Keeps the newest report of each branch on the branch "ci-reports", as a single commit so that it never grows.
# Usage: publish.sh <folder with the report> <branch it is about>
set -euo pipefail
from=$(realpath "$1")
name=${2//\//-}
git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
work=$(mktemp -d)
git worktree prune
if git fetch -q --depth 1 origin ci-reports; then git worktree add -q --detach "$work" FETCH_HEAD; else git worktree add -q --detach "$work"; git -C "$work" rm -rfq .; fi
rm -rf "${work:?}/$name"
cp -r "$from" "$work/$name"
cd "$work"
git checkout -q --orphan fresh-report
git add -A
git commit -q -m "Reports, newest: $2"
git push -q --force origin HEAD:refs/heads/ci-reports
