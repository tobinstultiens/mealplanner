#!/usr/bin/env bash
# Prints the release notes for the commits after FROM up to TO: one "- " line per squash commit
# title, newest first. The references at the end are removed: the pull request's " (#n)" and the
# issues it closes or refers to, " (Closes #n)", " (Refs #n)", also with several numbers
# ("#1, #2", "#1 and #2"). A commit is listed only when it changes the app: a file under
# composeApp/, androidApp/ or shared/ that is not in a test source folder (src/*Test*/,
# src/test/, which includes the reference pictures there). A change that only concerns the server
# is not news to someone who uses the app. A commit that changes both stays.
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

git log "$range" --format='%x01%s' --name-only -- composeApp androidApp shared \
  | awk '
      function flush() { if (title != "" && code) print "- " title }
      /^\x01/ { flush(); title = substr($0, 2); sub(/( \((Closes |Refs )?#[0-9]+((, | and |, and )#[0-9]+)*\))+$/, "", title); code = 0; next }
      NF && $0 !~ /(^|\/)src\/([^\/]*Test[^\/]*|test)\// { code = 1 }
      END { flush() }
    '
