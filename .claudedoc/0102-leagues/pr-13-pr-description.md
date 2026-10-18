# PR 13 — iCal feeds, icalToken + rotateIcalToken, persona journey tests

Calendar subscription feeds for leagues and groups, the per-user token that unlocks private ones, and
end-to-end persona journeys. Last PR of the leagues plan. Spec: `.claudedoc/0102-leagues/pr-13-progress.md`
(plan / PM / design review notes at the top, §8 the user-approved decisions). Requirements §4.17 and design
§11.3 / §12 are amended to match.

## What this adds

**Feeds** (`league.ical`, plain Spring MVC)

```
GET /ical/league/{orgSlug}/{leagueSlug}.ics[?token=]    token optional for PUBLIC leagues
GET /ical/group/{groupSlug}.ics?token=
```

- **Content:** games starting within ±90 days of now (all seasons, all statuses), plus — for groups —
  future virtual occurrences of ACTIVE series. Cancelled / forfeited games and skipped dates stay in the
  feed with `STATUS:CANCELLED` and a `Cancelled: ` / `Forfeited: ` prefix. League games have no end time →
  start + 2h (also when an end isn't after the start).
- **Stable UIDs:** `game-{id}@sports-playground.fyi`; a series occurrence keeps
  `series-{seriesId}-{date}@…` whether virtual or materialized, so materializing updates the event in
  place instead of duplicating it. A materialized date is never re-emitted as a virtual occurrence, even
  if its game was moved (at most one event per date).
- **Access:** Cerbos `read` on the league / group, evaluated live per request, as the token's user —
  or anonymous when there's no / an unknown token. PUBLIC league → anyone (no token, so a shared link
  never carries the sharer's token); UNLISTED → members + org admins; group → members.
- **Every non-success case is the same response:** unknown slug, missing / unknown token, or denied →
  200 with an identical empty calendar named "Playground". Calendar clients keep the last events on any
  error, so a rotated-away or revoked subscription must clear itself rather than freeze stale (maybe
  cancelled) games; and with token-less PUBLIC feeds, any difference would let anyone probe which
  private slugs exist.
- **RFC 5545** via a hand-rolled serializer: CRLF, TEXT escaping, 75-octet folding that never splits a
  UTF-8 character, UTC times, `DESCRIPTION` with league · season (or group) and the app link (Google /
  Outlook don't show `URL`), `REFRESH-INTERVAL` / `X-PUBLISHED-TTL` 1h.
- Response: `text/calendar; charset=UTF-8`, `Cache-Control: no-store, private`, no `produces` (an odd
  `Accept` can't 406). `/ical/**` is `permitAll` for every method (some clients `HEAD`).
- No N+1: entity-graph window finders, team names / seasons / series each one batched query; new
  indexes `(league_id, start_date)` and `(group_id, start_date)` (the latter replaces `game_group_idx`).

**Token** (`user` module)
- `user_ical_token(user_id PK, token UNIQUE, created_at)` — its own table, so `updateUser` saving the
  whole user row can't resurrect a rotated-away token. Replaces the unused `playground_user.ical_token`.
- `CurrentUser.icalToken: String!` (self-only, created on first read, race-safe via
  `ON CONFLICT DO NOTHING` + scalar re-read) and `rotateIcalToken: RotateIcalTokenResult!` (upsert; the
  old token stops matching on the next request).

**Other**
- `GameSeriesService.expandAllSeriesInWindow` (principal-free) — PR 9's deferred expansion.
- `playground.web-base-url` per profile (local / test `http://localhost:3000`, dev / prod real hosts).
- `AbstractIntegrationTest.http(method, path)` — plain HTTP to the running server, never throws on status.
- **Test-infra fix:** `AbstractIntegrationTest` no longer restarts sequences after each test. Hibernate's
  pooled optimizer keeps its in-memory block, so a sequence restarted at 1 handed out ids ≤ 0; a user
  landing on -1 / -2 was treated as anonymous / system. This PR's extra tests shifted the ids so
  `OccurrenceRsvpIntegrationTest` failed in every full run; it is also the likely cause of the
  intermittent `GameSeriesIntegrationTest` FORBIDDEN flake.

## Breaking changes (nothing consumes the API yet)
- V1: `playground_user.ical_token` + its index dropped; `user_ical_token` added; `game_group_idx` replaced.

## Ops / frontend notes
- **Redact `token` in ingress logs** (LB / nginx / CDN log query strings by default). The app never logs
  it, but DEBUG on `org.springframework.web` / `org.springframework.security` would log the full URI —
  keep those at INFO in prod.
- Frontend: PUBLIC league "Subscribe" always builds the **token-less** URL, even for logged-in users;
  label the league button "Subscribe to all league games"; copy "shows ±3 months" and the refresh lag
  (Google up to ~24h); rotate confirmation: "Your existing calendar subscriptions will go blank on their
  next refresh (Google: up to 24h). Remove them from your calendar app and re-add using the new links."
- Event links assume frontend routes `/game/{id}` and `/group/{slug}` — confirm.

## Not in this PR
- **Personal "My games" feed** — one subscription across leagues and groups; the top-priority follow-up
  (players in a 12-team league otherwise see every team's games). `?mine=true` deliberately not added.
- CalDAV / writeback, attendee RSVP sync, per-device tokens, `SEQUENCE` / `VTIMEZONE`, ETags, feed rate
  limiting.

## Tests
- Unit: `UserIcalTokenServiceImpl`, `IcalSerializer` (golden calendars, escaping, folding incl. a
  multi-byte boundary), `IcalFeedServiceImpl` (principal choice, not found / denied → empty, summary /
  description / location / UID / URL rules, DTEND guard, cancel / forfeit / skip mapping, merge + sort),
  `GameSeriesServiceImpl.expandAllSeriesInWindow` (overlap at both bounds incl. past local midnight,
  materialized excluded even when moved, skipped kept, invalid rule omitted).
- Repository: `UserIcalTokenRepository` (insert-if-absent, upsert, uniqueness, cascade), the two feed
  window finders.
- GraphQL slice: `me { icalToken }`, `rotateIcalToken` (anonymous rejected).
- Integration (`IcalFeedIntegrationTest`, real HTTP): PUBLIC league without a token + headers + `HEAD`;
  rotated-away token still sees PUBLIC data; UNLISTED league → stranger / no token / unknown token /
  unknown slug byte-identical with identical headers, org admin sees games; group virtual occurrence →
  same UID once after materialization with the game URL; rotation empties the old token at once;
  removed member's next refresh is empty.
- Persona journeys (`LeaguePersonaJourneyIntegrationTest`, ~5 s of test time on a shared context):
  - **Rick (league admin):** org → UNLISTED league → season + two teams → invite a player (accept) and
    roster them → second season via `copyTeamsFromPreviousSeason` (roster carries into the game) →
    schedule → the **player's** feed shows `Reds vs Blues — Basketball` → `rescheduleGame` keeps the UID,
    moves DTSTART → score reported and self-confirmed by the admin → standings → a cancelled game shows
    `STATUS:CANCELLED` + prefix → `archiveLeague` → feed still served; a stranger's feed is empty.
  - **Maya (group organizer):** group → two friends invited and accepted → weekly singles series →
    standing YES + sweep job → explicit YES with a guest → materialize the next date (participants = both
    friends + guest) → skip the following date → a **friend's** feed: materialized date once under the
    series UID with the game URL, skipped date cancelled, later date still virtual with the group URL →
    friend removed → their feed empty, Maya's unchanged.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
