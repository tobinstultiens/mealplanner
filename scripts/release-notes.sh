#!/usr/bin/env bash
# Prints the release notes for the commits after FROM up to TO: one "- " line per squash commit
# title, newest first. The references at the end are removed: the pull request's " (#n)" and the
# issues it closes or refers to, " (Closes #n)", " (Refs #n)", also with several numbers
# ("#1, #2", "#1 and #2"). The title alone decides what is listed: a title starting with
# "Internal: " (a change nobody using the app can notice: tests, refactors, tooling) or with
# "Freeze the API of" (the merger's pull request after a release) gets no line; every other
# commit does, also one that only changes the server, since a user can notice that too. The files
# and the body of a commit are not read.
# The app shows this text under "What's new" when it offers the update.
#
# Usage: scripts/release-notes.sh [FROM] [TO]
#   FROM  the previous release tag; empty or missing (the first release): every commit up to TO
#   TO    the released commit (default HEAD)
# Prints nothing when there is nothing to list; never fails for that.
set -euo pipefail

from="${1:-}"
to="${2:-HEAD}"

range="$to"
if [ -n "$from" ]; then
  range="$from..$to"
fi

git log "$range" --format='%s' \
  | grep -v -E '^(Internal: |Freeze the API of)' \
  | sed -E 's/( \((Closes |Refs )?#[0-9]+((, | and |, and )#[0-9]+)*\))+$//' \
  | grep -v '^$' \
  | sed 's/^/- /' || true
