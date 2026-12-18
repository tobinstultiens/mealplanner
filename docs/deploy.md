# Deploying to the homelab

The server runs as the `mealplanner` container on the home server, deployed by the Ansible repo
(`docker/mealplanner.yml`, also imported by `deploy.yml`). It sits on the `proxy` network behind
Traefik at `https://mealplanner.<DOMAIN>`, without Authelia's forward-auth: the app and the web
client log in with Authelia themselves (OpenID Connect) and the server checks their access tokens.
Gatus checks `/health`.

## One-time steps

1. **Docker Hub secrets for CI.** `DOCKER_USERNAME` and `DOCKER_PASSWORD` in this repo's GitHub
   secrets. CI pushes `kick1999/mealplanner:latest` and `kick1999/mealplanner:<commit sha>`. The `image` job
   also logs in with them on pull requests before it pulls the Dockerfile's base image
   (`eclipse-temurin`, from Docker Hub), because Docker Hub limits anonymous pulls from CI runners; it
   builds with the plain docker driver, so no buildkit image is pulled. A pull request from a fork or
   from Dependabot has no secrets and pulls anonymously.
2. **Authelia client.** `local/authelia/configuration.yml` in the Ansible repo has the client
   `mealplanner`: public, PKCE, two-factor, JWT access tokens, refresh tokens, redirects to
   `https://mealplanner.<DOMAIN>/app/login` (Android) and `https://mealplanner.<DOMAIN>/` (web), and
   CORS for the web client's token requests. Deploy it with `ansible-playbook -Kk docker/authelia.yml`.
   The app's login in a Custom Tab (since #184) uses the same redirects, so the client needs no change.
   How long a login lasts is the server's to say since issue 578 (see "How long a login lasts, and ending one"):
   the app trades Authelia's access token for a login of the server right after logging in. The refresh token's
   lifespan there still decides for installed apps up to v0.1.18, which keep Authelia's tokens: when Authelia
   refuses to renew one, that app ends on its login screen saying the login ran out.
3. **Vault keys** in the Ansible repo's `vars/vault.yml`:
   - `mealplanner_owner`: your LLDAP username, so your existing data goes to your account. Empty:
     whoever logs in first gets it.
   - `mealplanner_nevo_csv`: path on your machine to `NEVO2025_v9.0.csv`. The playbook copies it
     to `<docker_config_dir>/mealplanner/nevo/`. The NEVO data may not be redistributed, so it is
     never baked into the image or committed.
4. **DNS** for `mealplanner.<DOMAIN>`, as for `cooking.<DOMAIN>`.
5. Deploy: `ansible-playbook -Kk docker/mealplanner.yml`. It sets `MEALPLANNER_OIDC_ISSUER`,
   `MEALPLANNER_OWNER` and `MEALPLANNER_ANDROID_CERTS` (the release key's certificate fingerprint, for
   the App Link).
6. **Open Food Facts** (optional, issue 354): for a barcode AH cannot answer to be looked up there, the
   container needs `MEALPLANNER_OPENFOODFACTS_CONTACT`, an e-mail address or web page by which Open Food
   Facts can reach you; it goes in the `User-Agent` its terms ask for. Keep it in the vault like the other
   personal values. Without it the product lookup asks AH only.

## Who may use it (the group `mealplanner`)

> **Not run on the real server.** Nothing below was run against the homelab's Authelia or LLDAP. The server side
> was tested with signed tokens in `:server:test`, and end to end against the stand-in
> (`scripts/dev-oidc-provider.py --users`, see README "Run the server locally"). What is said about Authelia comes
> from its documentation and source (the `master` branch, read on 2026-11-20), not from the version that runs here:
> check each step as it says.

Today every account in Authelia (LLDAP) may use the meal planner. `MEALPLANNER_OIDC_GROUP` (issue 314) lets in only
the members of one group, `mealplanner`. Two places check it: Authelia, when someone logs in to the client, and the server, on
every request (Authelia's check applies to logins only, not to renewals). The server's check is unset, and changes
nothing, until step 4.

**The Authelia lines**, for `local/authelia/configuration.yml` in the Ansible repo. Keep what the client has; add the
`groups` scope, the claims policy and the authorization policy:

```yaml
identity_providers:
  oidc:
    claims_policies:
      mealplanner:
        # Authelia gives the groups at the userinfo endpoint only; the server reads them from the access token.
        access_token: ['groups']
    authorization_policies:
      mealplanner:
        default_policy: 'deny'
        rules:
          - policy: 'two_factor'          # what the client asks for now
            subject: 'group:mealplanner'
    clients:
      - client_id: 'mealplanner'
        # ... everything it has now, and:
        scopes: ['openid', 'profile', 'email', 'offline_access', 'groups']
        claims_policy: 'mealplanner'
        authorization_policy: 'mealplanner'   # step 3; until then keep the one it has
```

The scope is `groups`; the claim is `groups`, an array of the account's group names, which the server reads from the
access token (`access_token_signed_response_alg: RS256`, as now). Authelia reads the groups from LLDAP again for every
token it issues, a renewal too.

**Switching it on, in this order.** Each step can stay as it is for days; nobody is locked out by steps 1 and 2.

1. **Everyone who uses it, in the group.** In LLDAP, add every person who uses the meal planner to `mealplanner` (the
   group exists). Who has an account in the meal planner: on the server, as the database's owner (see "Which user"),
   `sqlite3 -readonly <docker_config_dir>/mealplanner/mealplanner.db "select username from appUser"`. Check: each of
   those user names is a member of `mealplanner` in LLDAP's web page (Groups, `mealplanner`).
2. **The scope and the claims policy.** Add the `groups` scope and `claims_policy: 'mealplanner'` to the client, and
   the `claims_policies` block; deploy Authelia (`ansible-playbook -Kk docker/authelia.yml`). Nothing changes for the
   apps: they ask for the `groups` scope only once the server names it (step 4). Check: logging in on the web client
   still works; `docker logs authelia` shows no error about the client or the claims policy.
3. **The authorization policy.** Add the `authorization_policies` block and `authorization_policy: 'mealplanner'` to the
   client; deploy Authelia. From now on a person outside the group is refused on Authelia's page when logging in
   (`access_denied`); sessions from before keep renewing. Check: log in as a member on the web client (works), and as
   an account outside the group, if you have one to test with (refused by Authelia).
4. **The server.** Add `MEALPLANNER_OIDC_GROUP: mealplanner` to the container's `env` in `docker/mealplanner.yml`;
   deploy (`ansible-playbook -Kk docker/mealplanner.yml`). Every session from before ends once: its tokens were made
   without the `groups` scope, so the server answers them `no_groups`, and a login of the server made without the
   setting ends at its next use (401: the app says the login ran out or was ended). The app (from the release after this change)
   ends the session and asks to log in again; an installed v0.1.9 shows the server's sentence ("This login does not
   say which groups the account is in. Log out and log in again; ...") where a screen fails to load, until the user
   chooses Settings, Log out, then Log in. Logging in again works: every app asks for the scopes the server names.
   Check: `curl -s https://mealplanner.<DOMAIN>/api/auth/config` lists `"groups"`; log out and in on the web client
   and the app, and the screens load. If a member still gets "does not say which groups" after logging in again,
   the access token has no `groups` claim: step 2 is not in effect (go back, below, and look at the claims policy).
   `docker logs mealplanner 2>&1 | grep '403 Forbidden'` shows the requests refused.

**Going back.** Remove `MEALPLANNER_OIDC_GROUP` from the container's `env` and deploy: at once every account of
Authelia may use the server again, with or without the claim, and no session needs a new login. To open the login
to everyone at Authelia too, remove `authorization_policy: 'mealplanner'` from the client (or put back the one it had)
and deploy Authelia. The scope and the claims policy can stay; they change nothing without the server setting.

**Adding and removing a person**: add them to `mealplanner` in LLDAP;
they can log in at once. Taking them out of the group stops an installed app up to v0.1.18 at its next renewal, at most an
access token's life later (Authelia's `lifespans.access_token`, an hour by default); it then shows "This account may
not use the meal planner yet." A newer app has a login of the server, which the group no longer decides once it is made:
end the person's logins as well ("How long a login lasts, and ending one", below); logging in again is then refused.
Their data stays, and is theirs again if they are put back. Deleting the LLDAP account ends their
renewals as well. Do not give a deleted person's user name to someone else: Authelia keeps one `sub` per user name (its
table of opaque identifiers), and the meal planner knows an account by its `sub`, so the new person would log in to
the old one's data, which stays (not checked against the running Authelia).

**Other services behind Authelia.** An account of LLDAP in no group (one a person asked for while registration was
there, below, and nobody approved) must open nothing. Check in `local/authelia/configuration.yml`:

- `access_control.default_policy` is `deny`, and every `access_control.rules` entry for a service is limited to a group
  (`subject: 'group:...'`). A rule with only a `domain` and `policy: one_factor` or `two_factor` lets any account of
  LLDAP in, an account in no group too.
- Every other OpenID Connect client has an `authorization_policy` limited to a group. A client without one uses
  `two_factor` for every account.
- The services that check groups themselves (with the groups from Authelia's headers or tokens) do not let in an
  account in no group.

`grep -n -E "default_policy|subject|authorization_policy|client_id|domain" local/authelia/configuration.yml` lists
the lines to read.

## Registration (removed)

People could ask for an account themselves (issue 314), through a registration helper next to LLDAP. The app stopped
offering it in issue 478, and the server no longer has it since issue 479: `/api/registration` and the owner's
`/api/registrations` routes answer 404, and the table of waiting requests (`accountRequest`) is dropped by the migration
to database version 34. A person is added by hand ("Adding and removing a person", above).

**Before deploying that server**, decide on every request still waiting with the server that runs now, as the requests
go with the table: an LLDAP account of a request still waiting then stays in LLDAP in no group, and is removed by hand.

**Afterwards**, in the Ansible repo *(not run)*: remove `MEALPLANNER_REGISTRATION`, `MEALPLANNER_REGISTRATION_HELPER_URL`
and `MEALPLANNER_REGISTRATION_HELPER_SECRET` from the container's `env` (the server reads them no more), the helper's
container, network and folder (`mealplanner-registration`), the vault's `mealplanner_registration_secret` and
`lldap_registration_password`, and the LLDAP user `mealplanner-registration`.

Recipe generation went in issue 479 too: remove `ANTHROPIC_API_KEY` and `MEALPLANNER_MODEL` from the container's `env`
as well, and the API key from the vault if it is kept there; the server reads neither any more.

## The cooking site

`COOKING_REPO_URL` (set in the container's `env`, with `COOKING_REPO_PATH` for where its clone goes) is the
server's cooking site. Since issue 208 it is the recipe bank of every account that has not chosen another site
or none in the app, not only the owner's: each account finds its recipes in its bank and adds the ones it cooks.
The server fetches it once every six hours into one clone and imports it into each account; the owner's data and
clone stay where they were. Any account's Sync fetches it too, but not within five minutes of the last fetch (then
it imports the clone as it is), so that nobody's taps keep the others waiting on the fetch: an edit pushed to the
site arrives with the first Sync at least five minutes after the last fetch. `COOKING_REPO_FETCH_INTERVAL_MINUTES` changes
the five minutes (`0`: every Sync fetches, as before issue 215); nothing needs setting. An account that had set a repository of its own keeps it. Every account sees the
site's address in the app, without a user name or password in it; the owner sees it as configured. To keep the
site to the owner, as before, set `COOKING_REPO_SHARED=0` (in the Ansible repo's `docker/mealplanner.yml`); other
accounts then set a site of their own on the recipe bank screen, or have none.

The database and the cooking repo checkout live next to the NEVO file in
`<docker_config_dir>/mealplanner`, owned by the uid the container runs as (see "Which user" under "Backing up the database"). So do the
recipe pictures, in `recipe-images/` next to the database (`MEALPLANNER_IMAGE_DIR` moves them): that
folder must be on the same persistent volume as the database, since the database records which
pictures exist. With `MEALPLANNER_DB_URL=jdbc:sqlite:/data/mealplanner.db` and `/data` mounted, as now,
nothing needs setting. Lost pictures come back at the next cooking-site sync. A copy is about 130 KB
(the one photo on the site today, 800 × 600).

The photos an account gives its own recipes (issue 538) are not in that folder: no sync could bring one back, so they
are kept in the database itself (table `recipePhoto`), which every backup below already holds. Each is reduced by the
server to at most 800 pixels on its longest side, about 100 KB; an account may keep 50 MB of them (some 500 photos), so
the database grows by about 100 KB a photo and by at most 50 MB an account. A deleted recipe or account takes its photos
with it; SQLite reuses the room they leave rather than shrinking the file (`VACUUM`, with the container stopped,
shrinks it). Nothing needs setting.

## How long a login lasts, and ending one

Since issue 578 the app logs in once through Authelia and then holds a login of the server for that device. It lasts
90 days since the device last used it, and every use renews it (the server writes the last use at most once an hour,
so it may last up to an hour longer); a device unused for that long asks to log in again. `MEALPLANNER_LOGIN_DAYS` in
the container's `env` (in `docker/mealplanner.yml` of the Ansible repo) sets another number of whole days; a value
that is not one stops the server at start. Shortening it ends, at their next use, the logins unused for longer. "Log out" in the app ends that
device's login; the account's other devices stay logged in.

The database keeps no token: only a part that finds the login's row and a hash of its secret (`serverLogin`), so
neither the file nor a backup can be used to log in. Putting back a backup ends the logins made after it was taken.

**Ending all logins of an account**, for someone taken out of the group, a lost phone, or to make every device log in
again: delete them on the host, as the database's owner (see "Which user" under "Backing up the database"). The server
reads the login on every request and keeps nothing of it in memory, so the account's next request is refused (401), and
the app says the login ran out or was ended. With `<name>` the account's user name:

    sudo -u '#<uid>' sqlite3 -cmd '.timeout 10000' <docker_config_dir>/mealplanner/mealplanner.db \
      "DELETE FROM serverLogin WHERE userId = (SELECT id FROM appUser WHERE username = '<name>')"

`DELETE FROM serverLogin` ends every account's. Which accounts have logins, and when each was last used:

    sudo -u '#<uid>' sqlite3 -readonly <docker_config_dir>/mealplanner/mealplanner.db \
      "SELECT u.username, count(*), datetime(max(l.lastUsedAt), 'unixepoch') FROM serverLogin l JOIN appUser u ON u.id = l.userId GROUP BY u.id"

Ending the logins does not stop someone logging in again through Authelia: to keep a person out, take them out of
the group `mealplanner` (or delete their LLDAP account) first, as "Adding and removing a person" says.

## Updating

Watchtower pulls the new `:latest` nightly, like every other container. Database migrations run when
the new container starts (take a backup first, see below). To update right away, run the playbook again or `docker restart` after a
`docker pull`.

## Backing up the database

> **Not yet run on the real server.** The commands below were run against a throwaway WAL database on a
> development machine (a live writer with an uncheckpointed write, `.backup`, the restore steps on a
> copy), not on the server and not in the container. Everything marked "unverified" waits for the owner's
> one real backup and restore (issue 166); remove the marks then.

The container applies pending migrations when it starts, all of them and the new schema version in one
transaction (SQLDelight's `JdbcSqliteDriver`), and SQLite's DDL is transactional. A migration that fails
(an error in its SQL) is rolled back as a whole and the file stays as it was; `MigrationTest` forces
such a failure after all migrations ran and shows the file unchanged. The server then does not start, and
the old image can run on the old file. So a backup does not guard against a migration that stops
half-way. It guards against what the transaction cannot see: a migration that succeeds and moves data
wrongly (`13.sqm` moved rows), a release that writes wrong data, a disk that fails. Without a copy, the
old state cannot be got back.

Take it with SQLite's own copy, not with `cp`. The database is in WAL mode, so the newest writes live in
`mealplanner.db-wal` until a checkpoint, and `cp mealplanner.db` of a running server can give a file
that lacks them or that is torn. `.backup` copies a consistent state while the server runs, including
what is still only in the log; the container has no `sqlite3`, so run it on the host, on the file the
container's `/data` is mounted from (a local disk, not a network share). Run it as the user that owns the
database (see "Which user" below): a reader needs write access to the `-shm` file of a live database.
Create the folder once, with the same owner:

    sudo -u '#<uid>' mkdir <docker_config_dir>/mealplanner/backup
    sudo -u '#<uid>' sqlite3 <docker_config_dir>/mealplanner/mealplanner.db ".backup '<docker_config_dir>/mealplanner/backup/mealplanner-$(date +%F).db'"

(`VACUUM INTO 'file'` does the same, to a file that does not exist yet.) In a crontab every `%` must be
written `\%`, or cron takes it as a line end, so there the line is

    0 3 * * * sqlite3 <docker_config_dir>/mealplanner/mealplanner.db ".backup '<docker_config_dir>/mealplanner/backup/mealplanner-$(date +\%F).db'"

in the crontab of that user (`sudo crontab -u '#<uid>' -e`; unverified: that cron accepts a numeric user
here and the line runs). Or use a systemd timer, which has no such rule. Run it before Watchtower's
nightly pull, and delete the copies older than a week
(`find <docker_config_dir>/mealplanner/backup -name 'mealplanner-*.db' -mtime +7 -delete`). Or stop the
container first (`docker stop mealplanner`) and copy `mealplanner.db` together with `mealplanner.db-wal`
and `mealplanner.db-shm`, if there are any. A copy on the same disk does not guard against the disk:
keep one on another machine as well. The cooking site's pictures need none (see above); the photos of the
account's own recipes are in the database, so its backup holds them.

**Which user.** The Dockerfile creates `mealplanner` with uid **10001** and runs the container as it; the
compose file or playbook is in the Ansible repo, not here. This document used to say 1000:1000, which is
right only if that file sets `user: 1000:1000` (or the folder was created as 1000 and the container is
run as 1000). Unverified: which one the deployed volume has. Find out with
`docker exec mealplanner id` and `ls -ln <docker_config_dir>/mealplanner`: the uid the container
runs as must own `mealplanner.db`, and that is the `<uid>` above and in the `chown` below. A container
that cannot write the file fails to start or to write ("readonly database").

**Before an update**, note the commit that runs now: `curl -s https://mealplanner.<DOMAIN>/health`
shows `commit`. After the update `/health` shows the new one, so the old one is only to be found in what
you wrote down, or among the `kick1999/mealplanner:<commit sha>` tags on Docker Hub (CI pushes one per
commit; find the one of the commit before the merge in `git log`). Writing it down can be left to the
backup job: `curl -s https://mealplanner.<DOMAIN>/health > <docker_config_dir>/mealplanner/backup/health-$(date +%F).json`
(unverified; in a crontab mind the `\%`).

**Going back** after a bad update:

1. `docker stop mealplanner`.
2. Put the copy in place of `mealplanner.db` and delete `mealplanner.db-wal` and `mealplanner.db-shm`
   next to it (a leftover log of the new state would be replayed into the old file). Done as root, the
   file belongs to root and the container cannot write it: `chown <uid>:<uid> mealplanner.db` (the uid
   of "Which user"), or copy as that user.
3. Start the image of before, not `:latest`: `kick1999/mealplanner:<commit sha>`, the commit you noted
   before the update. The old image does not know the new schema, and Watchtower would pull `:latest`
   again, so pin the tag in the container's `image` until a fix is merged.

Everything written since the copy is lost, so check the data of a release that has migrations (`git log`
shows the new `.sqm` files) soon after the nightly update.

## What runs, and whether its data is fresh

All three answers are public and say nothing about any account.

- **What runs.** `curl -s https://mealplanner.<DOMAIN>/health` answers
  `{"status":"ok","version":"0.1.3","commit":"<sha>"}`: the latest `v*` tag the build can see (without
  tags, such as a shallow checkout, `mealplanner.version` in `gradle.properties`, which may lag the
  latest tag) and the commit it was built from (`GITHUB_SHA` in CI). After Watchtower's nightly update, compare `commit` with
  `main`'s head. A local build says `dev` for what it cannot know.
- **Whether the store data is fresh.** `curl -s -o /dev/null -w '%{http_code}\n' https://mealplanner.<DOMAIN>/health/data`
  prints 200 when it is, and 503 with the reasons when it is not (`curl -s .../health/data` shows
  `{"status":"stale","problems":["..."]}`). It is 503 when offer fetching is on and a store's last
  successful fetch is more than 48 hours ago (or it never succeeded and keeps failing), when the Lidl
  check warns that its page looks stale, or when the last complete regular-price lookup is more than 14
  days ago. The texts are the ones the apps show and the server logs, except that a store's error is cut to its first line and about 200 characters here (the Offers screen has all of it). With `MEALPLANNER_FETCH_OFFERS=off`
  it is always 200. Nothing recorded yet (a new server) is not a problem.

- **What the night's fetch ahead did.** `curl -s https://mealplanner.<DOMAIN>/health/fetch-ahead` answers
  `{"on":true,"hour":4,"wordsPerNight":50,"running":false,"lastRun":{"startedAt":"...","endedAt":"...","words":42,"stores":[{"store":"AH","due":42,"fetched":40,"failed":2,"stopped":false},...]}}`:
  whether it is on, when it starts, how many words it may fetch at each store, whether it runs now, and when its last run
  started and ended, how many words the foods in use came to, and per store how many were due, fetched and failed and
  whether it stopped after 3 failures in a row. `lastRun` is null until the first run ends; it is kept in the database,
  so a restart does not lose it. Counts only, never a word. It is always 200: the run only saves people a wait, so a
  night it could not fetch is no reason for an alarm (see "Fetched ahead at night").

To be told about a broken scraper, add a Gatus check on `/health/data` next to the one on `/health`
(in the Ansible repo), e.g. condition `[STATUS] == 200` with an interval of an hour. Keep `/health`
for the readiness probe: it stays "ok" whatever the data looks like, so a stale store never makes
Traefik or Docker treat the container as down.

## Pages fetched for a pasted link

A link pasted in the app's "Paste a recipe" makes the server fetch that page from the internet, on the account's
request, to read the recipe it publishes (issue 537; README, "Reading a link"). Only a logged-in account can ask, at
most 10 links in any 10 minutes each. The server fetches only `https` addresses of public names and refuses every
address of a private or local network, its own included (the home network, Docker's networks, `localhost`, the
router), also after a redirect; it waits at most 15 seconds and reads at most 3 MB. The sites see the home's public
address and the user agent `MealPlanner/<version> (recipe reader)`, nothing of the account.

To switch it off, give the container `MEALPLANNER_READ_LINKS=off` (in `docker/mealplanner.yml` of the Ansible repo) and
deploy. The server then fetches nothing for a link, and the app says that links are not read on this server and that
the recipe's text can be pasted instead; pasting a text works as before. The server's log says at start that links are
not read.

## Products stored for the comparison

A word compared in the app (`GET /api/products/compare`, issue 678; README, "Comparing a food's products (server)") makes
the server ask AH and Jumbo for their products and values, on the account's request, and store the answer in three tables:
`productSearch` (per store and word, when its list was fetched), `productSearchHit` (the products of that list, in the
store's order) and `searchedProduct` (each product: name, brand, pack, regular price, picture address, values per 100 g
or 100 ml, pieces, the barcode where Jumbo gives one, the store's shelf of it, and when its values were fetched). They belong to no account and hold nothing of one: not who asked
a word, nor when, nor what else they asked. AH and Jumbo see the home's public address and the word.

A word is answered from these tables without asking the stores for 7 days after it was fetched; asked later, it is fetched
again then (the list, prices and promotions). `MEALPLANNER_PRODUCT_DAYS` in the container's `env` (in
`docker/mealplanner.yml` of the Ansible repo) sets another number of whole days. A product's nutrition values are kept
90 days, whichever word lists it, and fetched again at the next word that lists the product after that (AH costs a call
each, so a word asked again after the week asks only for the new products and the old values);
`MEALPLANNER_PRODUCT_VALUES_DAYS` sets another number of whole days. A value of either that is not one stops the server
at start. A word not fetched again for 30 days after the 7 is removed, the next time any word is fetched, and its
products with it, unless another word lists them or their values are younger than the 90 days; so the tables hold the
words asked in the last weeks and the products of the last months, with at most 18 products each from AH and about 27
from Jumbo per word.

The tables can be emptied at any time without losing anything: the next word asked is fetched from the store again.
The accounts' verdicts on the products ("Good", "Fine", "Not again" in `productVerdict`, issue 681) are the accounts' own
data and not among these tables: emptying the three leaves them, and they show again when a word lists their products.
So are the products the accounts take for their foods on the shopping list (`shoppingProduct`, issue 711): emptied, the
rows keep naming them with the last price the list showed and from when, until a word lists them again.
As the database's owner (see "Which user" under "Backing up the database"):

    sudo -u '#<uid>' sqlite3 -cmd '.timeout 10000' <docker_config_dir>/mealplanner/mealplanner.db \
      "DELETE FROM productSearchHit; DELETE FROM productSearch; DELETE FROM searchedProduct"

All three: the `sqlite3` shell does not enforce foreign keys unless told to, so deleting `productSearch` alone does not
delete the places of the products in each list (`productSearchHit`). The server copes with such leftovers (it deletes a
word's hits before it stores the word again, and the hits of no list whenever it removes old lists), but the command
leaves none.

### Fetched ahead at night

Every night at 04:00 (the server's time zone, Amsterdam) the server fetches, at AH and Jumbo, the products of the foods
the accounts use: the ingredients of their own recipes and the rows of their shopping lists of this week and the next,
one word per food (issue 690; README, "Comparing a food's products (server)", "Fetched ahead at night"). It goes through
the comparison's own fetch, so it fills the three tables above exactly as a search does: nothing in them says that a
word came from the night, or from whose foods. Only the word reaches the stores, and the log has counts only.

At each store it fetches at most 50 words a night, those never fetched first and then the oldest lists, and only words
whose list is missing or goes stale within a day. A new word costs AH one search and one call per product whose values
are not kept from the last 90 days (up to 19 calls, half a second apart, so about 15 seconds), a word fetched before one
search; Jumbo one call a word, a second apart. So the first nights take about 13 minutes at AH for 50 new words and a
minute or two at Jumbo, and after that a few minutes a night, as each word comes back every 6 days at one search. It
cannot take longer than 50 words of 2 minutes each (a store's fetch of a word is given up after 2) at each store, and a
store that fails 3 words in a row is left for the night. Its calls are a background run's in the store's turn, as the
weekly price lookup's are: people's calls go first, and a run that meets the price lookup takes turns with it.

The settings go in the container's `env` (in `docker/mealplanner.yml` of the Ansible repo):

- `MEALPLANNER_FETCH_AHEAD=off` (or `false`, `0`) switches it off: nothing is fetched ahead, and a food is fetched when
  someone compares it, as before. What was fetched stays until it is removed as any word is.
- `MEALPLANNER_FETCH_AHEAD_HOUR` sets another hour, 0 to 23, in the server's time zone. Keep it clear of the database
  backup and Watchtower's nightly update: a restart during the run ends it, and the words it did not reach are fetched
  the next night.
- `MEALPLANNER_FETCH_AHEAD_WORDS` sets another number of words a night at each store, 1 or more.

A value that is not one of these stops the server at start. `/health/fetch-ahead` (above, "What runs, and whether its
data is fresh") says what the last run did.

## Connecting the app

A release built with the server's address (README, "Releases") opens Authelia's login page at once.
Otherwise the app's login screen asks for the server: `https://mealplanner.<DOMAIN>`. The web client
is served on the same address and goes to the same login page. Each account's recipe bank is the
server's cooking site unless it chooses a repository of its own, or none, on the recipe bank screen.

## Kubernetes

`homelab-gitops/workloads/mealplanner/` holds a k3s version of the same setup for when the stack
moves to the cluster. Don't run both: they would each use their own database.
