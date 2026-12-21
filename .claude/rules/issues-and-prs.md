# Issues and pull requests

How every session and agent writes issues and pull requests in this repository.

The issue is the source of truth: what is asked and when it is done stand there and nowhere else. A pull request points at its issue and adds only the facts of what it changed.

The repository is public: nothing from an account's data, no token, host name or home path, in either.

## Issues

Title: what is wrong or wanted, and where, in the user's words ("Shopping list: a ticked row comes back unticked after rotating"), not what to change.

Body:

```
<One to three sentences: what is wrong or missing now, and who it matters to.>

## Requirements
- <what must be true afterwards, as behaviour, one line each>

## Definition of done
- [ ] <something a reviewer can check: do this, see that; or a test that exists>

## Context
<Only when needed: steps to reproduce, evidence, a decision already taken and why, related issues.>
```

- Requirements say what, not how. A design choice is a requirement only when it is decided and binding (a route the installed app depends on).
- Every item of the definition of done can be checked by someone who knows only the issue and the diff. "Works well" is not an item. More than about seven items: split the issue.
- Keep both lists brief. Everything that is not a requirement or a check goes under Context or is left out.
- The body is kept current. When what is asked changes (the owner decides, the work or a review finds something), the body is edited so it reads as the truth of today, with a one-line comment saying what changed and why. The truth is never spread over comments or left in a pull request.
- The owner or the session directing the work edits the body. A coder or reviewer who finds a requirement wrong, missing or impossible comments on the issue with the proposed change and says so in its reply; it does not edit the lists its work is judged against.
- When a pull request with `Refs` merges, the session directing the work ticks the items the reviewer found met, so the issue shows what is left.

## Pull requests

Title: one sentence saying what changed for the user, ending in `(Closes #<n>)` or `(Refs #<n>)`. It becomes the squash commit's title and a line under "What's new" in the app (`scripts/release-notes.sh`).

A change nobody using the app can notice (tests, refactors, removed unused code, tooling) has a title that starts with `Internal: `, as in "Internal: the comparison's tests use the new compose rules (Closes #732)". It gets no line under "What's new". Every other title gets one, also a change only on the server.

Body, and nothing more than this:

```
Closes #<n>

## Changes
- <one fact per line: what now exists or behaves differently>

## App release
<required | wanted | not needed>: <one clause saying why>
```

- `Closes #<n>` when every item of the definition of done is met. Otherwise `Refs #<n>, items 1 to 3 of its definition of done`: the items this pull request meets, counted from the top.
- Changes is the changelog: at most about five lines, each a fact a user or the next developer would notice (a route, a screen, a rule, a migration). No reasons, no design, no account of the work, no list of tests, and nothing the issue already says.
- One more line is allowed for what CI cannot show: "Checked by hand: the migration on a copy of the real database".
- Where the rest goes:
  - why the code is as it is: a comment in the code, or `README.md` and `docs/` when it is lasting behaviour;
  - a decision that changes what is asked, and work left undone: the issue, as a comment (see above);
  - the commands run, the risks checked, the doubts: the reply to whoever started the agent.
- Review findings and the answers to them are comments on the pull request; the body does not grow with them.
- A pull request has an issue. The exceptions are the merger's "Freeze the API of <tag>" and a small fix the owner asked for directly: their body is Changes and App release only.
