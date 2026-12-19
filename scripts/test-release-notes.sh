#!/usr/bin/env bash
# Test of scripts/release-notes.sh on a throw-away repository of made-up commits.
# Usage: scripts/test-release-notes.sh      (exit status 0 when every case holds)
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/release-notes.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cd "$work"
git init -q .
git config user.email test@example.invalid
git config user.name test
git commit -q --allow-empty -m "Start"
git tag v0.0.1

# commit "title" file...: a commit that adds the given files.
commit() {
  local title="$1"; shift
  local f
  for f in "$@"; do mkdir -p "$(dirname "$f")"; echo "$title" >> "$f"; git add "$f"; done
  git commit -q -m "$title"
}

commit 'Server only (Closes #1) (#2)' server/src/main/Foo.kt
commit 'App with two issues (Closes #3, #4) (#5)' composeApp/src/commonMain/A.kt
commit 'App refers (Refs #8) (#9)' androidApp/src/main/C.kt
commit 'Shared refers to two (Refs #10 and #11) (#12)' shared/src/commonMain/D.kt
commit 'Plain number (#13)' composeApp/src/commonMain/E.kt
commit 'Internal: test only (Closes #14) (#15)' composeApp/src/commonTest/ETest.kt
commit 'Internal: refactor on the server (#16)' server/src/main/G.kt
commit 'Docs only (#17)' README.md
commit 'Number (#18) in the middle stays (#19)' shared/src/commonMain/H.kt
commit 'Freeze the API of v0.0.2 (#20)' server/src/test/released/F.json
commit 'Internal in the middle: not a mark (#21)' shared/src/commonMain/I.kt

# commit_body "title" "body" file: a commit with a message body; the body does not decide.
commit_body() {
  local title="$1" body="$2" f="$3"
  mkdir -p "$(dirname "$f")"; echo "$title" >> "$f"; git add "$f"
  git commit -q -m "$title" -m "$body"
}

commit_body 'Says not needed in the body (#22)' $'## App release\nnot needed: no behaviour changed' composeApp/src/commonMain/J.kt
commit_body 'Internal: says wanted in the body (#23)' $'## App release\nwanted: a new screen' composeApp/src/commonMain/K.kt

expected='- Says not needed in the body
- Internal in the middle: not a mark
- Number (#18) in the middle stays
- Docs only
- Plain number
- Shared refers to two
- App refers
- App with two issues
- Server only'

failed=0
check() {
  local what="$1" got="$2" want="$3"
  if [ "$got" != "$want" ]; then
    echo "FAIL $what" >&2; echo "got:" >&2; echo "$got" >&2; echo "wanted:" >&2; echo "$want" >&2
    failed=1
  fi
}

check "notes after a tag" "$("$script" v0.0.1 HEAD)" "$expected"
check "notes without a tag" "$("$script" "" HEAD)" "$expected"$'\n- Start'
check "nothing left" "$("$script" HEAD HEAD; echo "status $?")" "status 0"
check "only internal changes" "$("$script" HEAD~8 HEAD~6; echo "status $?")" "status 0"

if [ "$failed" = 0 ]; then echo "release-notes tests passed"; else echo "release-notes tests failed" >&2; exit 1; fi
