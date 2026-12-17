#!/usr/bin/env bash
# Prints the release notes for the commits after FROM up to TO: one "- " line per squash commit
# title, newest first. The references at the end are removed: the pull request's " (#n)" and the
# issues it closes or refers to, " (Closes #n)", " (Refs #n)", also with several numbers
# ("#1, #2", "#1 and #2"). A commit is listed only when it changes the app: a file under
# composeApp/, androidApp/ or shared/ that is not in a test source folder (src/*Test*/,
# src/test/, which includes the reference pictures there). A change that only concerns the server
# is not news to someone who uses the app. A commit that changes both stays.
# A commit whose message has a "## App release" section (the pull request's description, which the
# repository's squash setting puts into the message) saying "not needed" first is left out too, whatever
# its files; "required" and "wanted" keep it. A commit without the section is judged by its files.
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

# One record per commit, started by \001 (so RS is that byte): title, \002, body, \003, then git's list of
# files. Control characters keep a body that holds lines like file names, or a "## App release" of its own
# in a quote, from being taken for the separators; no commit message holds them.
git log "$range" --format='%x01%s%x02%b%x03' --name-only -- composeApp androidApp shared \
  | awk '
      BEGIN { RS = "\001" }
      # True when the body has a "## App release" heading whose first non-empty line starts with "not needed".
      function not_needed(body,    n, lines, i, line, inside) {
        n = split(body, lines, "\n")
        for (i = 1; i <= n; i++) {
          line = tolower(lines[i]); sub(/\r$/, "", line)
          if (inside) {
            if (line ~ /^[ \t]*$/) continue
            return line ~ /^[ \t]*(-[ \t]*)?not needed/
          }
          if (line ~ /^#+[ \t]*app release[ \t]*$/) inside = 1
        }
        return 0
      }
      NR > 1 {
        t = index($0, "\002"); e = index($0, "\003")
        title = substr($0, 1, t - 1); body = substr($0, t + 1, e - t - 1); files = substr($0, e + 1)
        sub(/( \((Closes_X |Refs )?#[0-9]+((, | and |, and )#[0-9]+)*\))+$/, "", title)
        if (title == "" || not_needed(body)) next
        n = split(files, names, "\n")
        for (i = 1; i <= n; i++)
          if (names[i] != "" && names[i] !~ /(^|\/)src\/([^\/]*Test[^\/]*|test)\//) { print "- " title; break }
      }
    '
