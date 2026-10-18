# PR 13 — iCal feeds + icalToken + rotate mutation + persona journey tests

**Branch:** `0102-leagues/pr-13-ical` (off `main`)
**Plan ref:** `.claudedoc/0102-leagues/implementation-plan.md` §PR 13
**Requirements ref:** §4.17 (iCal), §10 (slugs / URL shapes); design §12 (iCal), §15.5 (tests)
**Depends on:** PR 12 (merged as #146). Last PR of the leagues plan.
**Status:** Spec final (step A). Implementation not started. `.mcp.json` is the user's unrelated local
change — never commit it.

> **Plan review incorporated (verified against `main` @ `26456020`).**
> **(1)** `playground_user.ical_token` + partial unique index exist in V1; the entity field exists;
> **nothing reads or writes it**. Replaced by a separate table (§2.1).
> **(2)** `ScheduleQueryService` (plan: "from PR 7") **does not exist**; nor do `findGamesInWindow`,
> `findGroupGames`, `expandAllSeriesInWindow` (PR 9 deferred the last to here). All new (§2.3).
> **(3)** Design §12.2's `leagueRepository.findByOrganizationSlugAndSlug` doesn't exist —
> `OrganizationRepository.findBySlug` + `LeagueRepository.findByOrganizationIdAndSlug`.
> **(4)** Plan names `SecurityConfig` / `CurrentUserController`; actual classes are
> `configuration/SecurityConfiguration` and `user/controller/UserController`.
> **(5)** Gap 13 / design §11.3 put `icalToken` on `User` — that would expose it to every viewer. It goes on
> the self-only `CurrentUser` via `extend type CurrentUser` (the `user-preferences.graphqls` precedent).
> **(6)** UNAUTHORIZED stays in the errors array (`errors.graphqls` convention); the rotate result union
> has one member and is registered in `ResultUnionTypeResolverConfiguration`.
> **(7)** `TeamInstance.locationName` (design §12.3) doesn't exist; venues live on `Game.location`, and
> series-materialized games have a null location — the venue is `GameSeries.locationName`. No home / away
> flag is persisted (team order = team-instance id order).
> **(8)** League games have no `endDate` (`createScheduledGame` sets start only) → default (user decision).
> **(9)** `LeagueServiceImpl.isVisibleTo` lets any authenticated user read an UNLISTED league (known
> permissive filter) — not reused. Access goes through Cerbos directly (§2.4).
> **(10)** No REST endpoint exists anywhere; no integration test calls one. `AbstractIntegrationTest`'s
> port is private (§6).
> **(11)** Plan's Rick journey uses `updateTeamMetadata` — no such mutation; score entry is
> `reportGameResultWithScore`. No `ical4j` on the classpath; design §16.5 chose no library — golden-string
> tests instead.
> **(12)** Requirements §4.17 / §10 show the flat `/ical/league/{slug}.ics`; design §12.1 / Gap 5 chose
> `/ical/league/{orgSlug}/{leagueSlug}.ics` (league slugs are unique per org only). Requirements amended.

> **PM review incorporated (2026-10-16 / 17).** **(P1)** PUBLIC league feeds work **without a token** — a
> shared "subscribe" link must not carry the sharer's token, which unlocks every private group / UNLISTED
> league they're in. **(P2)** Every "nothing for you" case (unknown slug, missing / unknown token, denied)
> is **one byte-identical 200 empty calendar** (apart from `DTSTAMP`): calendar apps keep the last events
> on any error, so a rotated-away or revoked subscription must clear itself rather than freeze stale (maybe
> cancelled) games, and since PUBLIC feeds need no token *anyone on the internet* could otherwise probe
> which private slugs exist. **(P3)** No placeholder / informational event in the empty calendar (Apple may
> alert on it, it sits in every day view, and it would reveal which empty case applies). The hint lives in
> the frontend's rotate-confirmation copy. **(P4)** League feed = whole league for every reader; the player
> noise is real but `?mine=true` is the wrong fix — a personal "My games" feed is the **top-priority
> follow-up** (§7). **(P5)** DESCRIPTION carries league / season (or group) name + app link, because Google /
> Outlook don't show `URL`. **(P6)** The frontend's "Subscribe" on a PUBLIC league page must always produce
> the token-less URL, even for logged-in users.

> **Design review incorporated.** **(D1)** Token in its own table `user_ical_token`, not on
> `playground_user`: the JPQL "set if null + re-read" draft returned the stale managed entity (null for
> `String!`), and `updateUser` / `updateAthleticProfile` save the whole user row and would resurrect a
> rotated-away token. Native upserts, PR 12 claim-table precedent (§2.1). **(D2)** Access via Cerbos
> (`league.yaml` / `group.yaml` already express the matrix), not hand-rolled membership checks; precedent
> `SeasonServiceImpl.findGamesForSeason` / `GroupServiceImpl` games read. **(D3)** No N+1: entity-graph
> window finders + one batched team-instance load + one batched series load. **(D4)** Indexes
> `(league_id, start_date)` and `(group_id, start_date)`. **(D5)** DTEND guard `end == null ||
> !end.isAfter(start)` → start + 2h (`startGame` overwrites `startDate`; `updateGame` allows end == start).
> **(D6)** `REFRESH-INTERVAL` / `X-PUBLISHED-TTL` = 1h. **(D7)** `/ical/**` permitted for all methods
> (some clients `HEAD`). **(D8)** No `produces`; explicit content type; `Cache-Control: private, no-store`.
> **(D9)** Serializer: continuation = CRLF + space, the space counts toward 75 octets; strip bare `\r`;
> escape TEXT only; date-times truncated to seconds; UID domain `@sports-playground.fyi`. **(D10)** Web base
> URL per profile (real hosts), read with `@Value`. **(D11)** Series expansion window starts at
> `from − duration` in the group tz; dedupe by materialized date, not by game window (a rescheduled
> materialized game must not resurrect its virtual twin). **(D12)** Integration HTTP via a client that
> doesn't throw on 4xx. **(D13)** Journeys made realistic (§6).

---

## 1. What already exists (DO NOT recreate)

| Piece | Where |
|---|---|
| `ical_token` column + partial unique index — **removed** by this PR | `V1__initial_schema.sql:1704-1706`, `PlaygroundUser.icalToken` (no readers / writers, no test refs) |
| `CurrentUser` self-only type, `extend type CurrentUser` precedent | `user.graphqls`, `user-preferences.graphqls` + `UserPreferencesController` |
| Result-union registration | `configuration/graphql/ResultUnionTypeResolverConfiguration` |
| `"ical"` reserved slug; slugs are `[a-z0-9-]` | `SlugGenerationServiceImpl` |
| Org / league / group slug lookup | `OrganizationRepository.findBySlug`, `LeagueRepository.findByOrganizationIdAndSlug`, `GroupRepository.findBySlug` |
| Cerbos check for an arbitrary principal | `LeaguePermissionContext.isAllowed(principal, resource, action)`; `buildPrincipal` only reads `principal.id()` and lazily loads **active** roles (`LeaguePrincipalAttributes`) |
| Read rules | `league.yaml` read: PUBLIC → `user` / `anonymous`; else `league_member` / `league_admin` (incl. org admins). `group.yaml` read: `group_member` / `group_admin` only |
| Resource-attribute precedents | `SeasonServiceImpl.leagueAttrs` (`leagueId`, `organizationId`, `leagueVisibility`); `GroupServiceImpl.attrsFor` (`groupId`) |
| Anonymous principal | `SecurityUtil.getAnonymousUser()` |
| Claim / upsert table precedent | `GameReminderSent` + `GameReminderSentRepository.claim` (plain `@Entity`, native `ON CONFLICT`) |
| Occurrence math (principal-free) | `SeriesOccurrenceCalculator` (`occurrenceDates`, `startInstant`, `endInstant`), `WeeklyRruleExpander` (≤ 100 / call) |
| Materialized game ↔ occurrence | `game.source_series_id` + `source_occurrence_date` (unique `game_series_occurrence_uidx`); materialized games carry `group_id`; `GameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn` |
| Batched team instances | `TeamInstanceRepository.findByGame_IdIn` |
| Security filter chain | `configuration/SecurityConfiguration` (permit-all matchers before `anyRequest().authenticated()`) |
| Persona-test building blocks | `StandingRsvpMaterializationJob`; helpers in `LeagueGameResultIntegrationTest`, `GameSeriesIntegrationTest`, `OccurrenceRsvpIntegrationTest` |

## 2. What PR 13 adds

### 2.1 icalToken (user module)

- **Schema (V1, edited in place):** drop `playground_user.ical_token` + `playground_user_ical_token_uidx`; add
  ```sql
  CREATE TABLE user_ical_token (
      user_id    BIGINT PRIMARY KEY REFERENCES playground_user(id) ON DELETE CASCADE,
      token      VARCHAR(64) NOT NULL UNIQUE,
      created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
  );
  ```
  Drop `PlaygroundUser.icalToken` + accessors.
- `user/domain/UserIcalToken` — plain `@Entity` (claim-table precedent; not auditing — no actor columns).
- `user/repository/UserIcalTokenRepository extends JpaRepository<UserIcalToken, Long>`:
  - `Optional<UserIcalToken> findByToken(String token)` (derived).
  - `int insertIfAbsent(Long userId, String token)` — native `INSERT … ON CONFLICT (user_id) DO NOTHING`.
  - `void upsert(Long userId, String token)` — native `INSERT … ON CONFLICT (user_id) DO UPDATE SET token =
    excluded.token, created_at = NOW()`.
  - `Optional<String> findTokenByUserId(Long userId)` — native scalar `SELECT token …` (bypasses the persistence
    context, so the race loser reads the winner's committed row).
- `user/service/UserIcalTokenService` (+ `impl/UserIcalTokenServiceImpl`):
  - `String getOrCreateIcalToken(Long userId)` — `insertIfAbsent(generated)` then `findTokenByUserId`.
    Lazy (first read), not at provisioning: race-free with the upsert and needs no fixture changes.
  - `String rotateIcalToken(Long userId)` — `upsert(generated)`, returns it. The old token stops matching on
    the next request (lookup by value, nothing cached).
  - `Optional<Long> findUserIdByIcalToken(String token)` — null / blank → empty.
  - Token = 32 bytes from one `SecureRandom`, lowercase hex (64 chars).
- GraphQL (`user-ical.graphqls`):
  ```graphql
  extend type CurrentUser {
    """
    Secret for your private calendar feed URLs (`/ical/...?token=`). Created on first read. Anyone with it
    can read the feeds you can read — rotate it if it leaks. Never put it in a PUBLIC league's shared link.
    """
    icalToken: String!
  }
  extend type Mutation {
    """
    Replaces your calendar token. Subscriptions using the old one go empty on their next refresh;
    re-subscribe with the new token.
    """
    rotateIcalToken: RotateIcalTokenResult!
  }
  union RotateIcalTokenResult = RotateIcalTokenResponse
  type RotateIcalTokenResponse { icalToken: String! }
  ```
- `user/controller/UserIcalTokenController` — `@PreAuthorize("isAuthenticated()")`
  `@SchemaMapping(typeName = "CurrentUser", field = "icalToken")` + `@MutationMapping rotateIcalToken`,
  mirroring `UserPreferencesController`. Union registered in `ResultUnionTypeResolverConfiguration`.

### 2.2 Feed content rules

- **Window:** games with `startDate ∈ [now − 90d, now + 90d]`; virtual occurrences with `end > now` and
  `start ≤ now + 90d` (future only — an unmaterialized past date was never a game).
- **League feed:** every game with `league_id = league` in the window (all seasons, all statuses), the same
  for every reader. Game-level `visibility` is ignored, matching in-app `Season.games` (pre-existing,
  accepted).
- **Group feed:** every game with `group_id = group` in the window (materialized; ad-hoc group games have
  no creator today but are handled), plus virtual occurrences of the group's ACTIVE series whose date is
  not materialized. ENDED series (incl. via group archive cascade) contribute no virtual occurrences; their
  materialized games stay.
- **Cancelled:** `CANCELLED` / `FORFEITED` games and skipped occurrences stay, `STATUS:CANCELLED` + summary
  prefix `Cancelled: ` / `Forfeited: ` (skipped → `Cancelled: `). Everything else `STATUS:CONFIRMED`.
- **Archived** league / group: served normally (archive freezes writes, not reads).
- **UID** (stable across refreshes so clients update instead of duplicating):
  - league / ad-hoc group game: `game-{id}@sports-playground.fyi`;
  - series occurrence, materialized or not: `series-{seriesId}-{yyyy-MM-dd}@sports-playground.fyi` — a
    materialization updates the event in place.
- **DTSTART / DTEND:** UTC `…Z`, truncated to seconds. Games: `endDate`, or start + 2h when
  `end == null || !end.isAfter(start)`. Virtual occurrences: calculator `startInstant` / `endInstant`.
- **SUMMARY:**
  - league game with exactly two team instances: `{teamA} vs {teamB} — {Sport}` (team-instance id order);
    otherwise `{league.name} — {Sport}`;
  - series occurrence (either form): `{series.name ?: group.name} — {Sport}`;
  - ad-hoc group game: `{group.name} — {Sport}`.
  - `{Sport}` = `SportType` name, first letter upper, rest lower, `_` → space (`PICKLEBALL` → `Pickleball`).
- **LOCATION:** `game.location` (`name`, then non-blank `street, city, state postalCode, country`) → else
  `series.locationName` → else omitted.
- **DESCRIPTION:** league games `{league.name} · {season.name}`; group events `{group.name}`; then a blank
  line and `Open in Playground: {url}`.
- **URL:** `{playground.web-base-url}/game/{id}` for games; `{base}/group/{groupSlug}` for virtual
  occurrences (no game page yet). Frontend routes assumed — confirm with the frontend before merge.
- **Header:** `VERSION:2.0`, `PRODID:-//Playground//Leagues//EN`, `CALSCALE:GREGORIAN`, `METHOD:PUBLISH`,
  `X-WR-CALNAME:{league.name | group.name}`, `X-WR-TIMEZONE:{timezone}`,
  `REFRESH-INTERVAL;VALUE=DURATION:PT1H`, `X-PUBLISHED-TTL:PT1H`. Each VEVENT gets `DTSTAMP` = response
  time.
- **Empty calendar** (every non-success case, §2.4): same header with `X-WR-CALNAME:Playground`,
  `X-WR-TIMEZONE:UTC`, no VEVENTs.

### 2.3 Data access

- `core/repository/GameRepository` (derived, `@EntityGraph(attributePaths = "location")`):
  - `findWithLocationByLeagueIdAndStartDateBetweenOrderByStartDateAscIdAsc(Long, Instant, Instant)`
  - `findWithLocationByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(Long, Instant, Instant)`
- Indexes (V1): add `game_league_start_idx ON game(league_id, start_date) WHERE league_id IS NOT NULL`
  (the league feed spans seasons; `(league_id, season_id)` stays for `Season.games`); replace
  `game_group_idx` with `game_group_start_idx ON game(group_id, start_date) WHERE group_id IS NOT NULL`.
- Team names: one `TeamInstanceRepository.findByGame_IdIn(leagueGameIds)`. Season names: one
  `findAllById(distinct seasonIds)`. Series for materialized games: one `findAllById(distinct
  sourceSeriesIds)` (includes ENDED).
- `GameSeriesService.expandAllSeriesInWindow(Long groupId, String timezone, Instant from, Instant to):
  List<GameSeriesOccurrence>` — principal-free (caller authorizes). For each ACTIVE series of the group:
  local dates from `(from − durationMinutes)` to `to` in the group tz via the calculator; keep `end > from`
  and `start ≤ to`; drop dates returned by `findBySourceSeriesIdAndSourceOccurrenceDateIn` (materialized —
  they come back as games, wherever the game was moved); skipped dates **kept** (`skipped = true`). A
  series that fails to expand is logged and skipped (PR 12 precedent). Windows longer than ~98 days can be
  truncated by the expander's 100-occurrence cap for daily rules — documented on the method; the feed's
  90 days is within it.

### 2.4 Feed endpoint (`league/ical/`)

- `IcalFeedController` (`@RestController @RequestMapping("/ical")`):
  - `GET /league/{orgSlug}/{leagueSlug}.ics[?token=]`
  - `GET /group/{groupSlug}.ics[?token=]`
  - Always **200**, `text/calendar; charset=UTF-8` (set on the `ResponseEntity`; no `produces`, so an odd
    `Accept` can't 406), `Content-Disposition: inline; filename="playground.ics"` (constant — the response
    must not vary by case), `Cache-Control: private, no-store`. `token` is `required = false`.
- `IcalFeedService` (+ impl, `@Transactional(readOnly = true)`, `Clock` two-constructor pattern) —
  `IcalCalendar leagueFeed(String token, String orgSlug, String leagueSlug)` /
  `groupFeed(String token, String groupSlug)`:
  1. **Principal:** token → `findUserIdByIcalToken` → a `PlaygroundPrincipal` with that id and `ROLE_USER`;
     missing / blank / unknown token → `SecurityUtil.getAnonymousUser()`. An unknown token is just an
     anonymous request: a rotated-away URL on a PUBLIC league keeps showing public data (correct, not
     stale), and on anything else it is denied like any stranger.
  2. **Resolve** org → league (or group); not found → `IcalCalendar.empty()`.
  3. **Authorize** via `LeaguePermissionContext.isAllowed(principal, resource, READ)` — `league` resource
     with `leagueAttrs` (`SeasonServiceImpl` shape), `group` resource with `groupId`. Denied →
     `IcalCalendar.empty()`. Membership is evaluated live per request (a removed member's next refresh is
     empty).
  4. Load window, map to events (§2.2).
- **Indistinguishability:** unknown slug, denied, missing / unknown token on non-public → identical bytes
  except `DTSTAMP` (and the calendar has no VEVENTs, so not even that). Tested (§6).
- `IcalCalendar(String name, String timezone, List<IcalEvent> events)` with `static empty()`;
  `IcalEvent(String uid, Instant start, Instant end, String summary, String description, String location,
  String url, boolean cancelled)` — records in `league/ical/service/dto`.
- `IcalSerializer` (`@Component`, pure): `String serialize(IcalCalendar, Instant dtstamp)` — CRLF; TEXT
  escaping (`\\`, `\;`, `\,`, newline → `\n`, bare `\r` stripped) for `X-WR-CALNAME` / SUMMARY / LOCATION /
  DESCRIPTION only; fold at 75 octets (UTF-8, never splitting a code point; continuation = CRLF + space,
  the space counted).
- `playground.web-base-url`: `http://localhost:3000` in `application.yaml` (local + tests), overridden to
  `https://dev.sports-playground.fyi` / `https://sports-playground.fyi` in dev / prod. Read with `@Value`
  (the `league` module can't depend on `configuration`'s properties class).
- `SecurityConfiguration`: `.requestMatchers("/ical/**").permitAll()` (all methods). A request carrying a
  bogus `Authorization: Bearer` still hits the bearer filter → 401 ProblemDetail; calendar clients send
  none — documented, not tested.

### 2.5 Module wiring

- `league` → `user :: service` (`UserIcalTokenService`) — existing dependency direction
  (`PlaygroundUserService` is already used); confirm the named interface exposes the new service.
  `league.ical` reads `league.competition` / `league.casual` repositories / services and
  `core :: repository`. `ApplicationModules.verify()` must stay green.

## 3. Critical correctness rules

1. The token appears only in `me.icalToken` / `rotateIcalToken` responses — never on `User`, in logs, or in
   exception messages.
2. Rotation invalidates the old token on the next request — lookup by current value, nothing cached.
3. Lazy creation is race-safe (`ON CONFLICT DO NOTHING` + scalar re-read); concurrent first reads return the
   same token.
4. Authorization is Cerbos, live per request; `LeagueServiceImpl.isVisibleTo` is never reused.
5. Every non-success outcome is the same 200 empty calendar — no 401 / 404, no varying header or name.
6. A series occurrence keeps one UID whether virtual or materialized; a materialized date is emitted once,
   even if its game was moved outside the window.
7. Output is valid RFC 5545: CRLF, escaped TEXT, 75-octet folding, UTC date-times.

## 4. Flows

- **Subscribe (private):** client reads `me { icalToken }`, builds `/ical/group/{slug}.ics?token=…`.
- **Subscribe (PUBLIC league):** client builds `/ical/league/{org}/{league}.ics` with **no** token, for
  everyone.
- **Refresh:** GET → principal → aggregate → Cerbos → window query → serialize.
- **Removed from group:** next refresh → empty calendar → client clears events.
- **Leaked link:** `rotateIcalToken` → old private subscriptions go empty on next refresh → user re-adds
  with the new token and deletes the old (now empty) subscriptions.
- **Occurrence materialized:** same `series-…` UID, now with the game URL / location → updated in place.

## 5. Sub-commit sequence (each compiles + tests green; code-reviewer + code-simplifier subagents on each step before committing)

- **A** spec (this file).
- **B** icalToken — V1 table, entity, repository, service, GraphQL field + mutation + union, tests.
- **C** data — window finders + indexes, `expandAllSeriesInWindow`, tests.
- **D** feed — `IcalSerializer` (golden tests), `IcalFeedService`, controller + security + base URL,
  `AbstractIntegrationTest` HTTP helper, `IcalFeedIntegrationTest`.
- **E** persona journeys, requirements / design amendments (§7.1), PR description.

## 6. Testing

- **Unit:**
  - `UserIcalTokenServiceImplTest` — create returns stored token; race loser (insert returns 0) returns the
    re-read; rotate upserts a new value; blank / null lookup empty; 64 lowercase hex.
  - `IcalSerializerTest` — golden two-event calendar; escaping; folding at 75 octets incl. a multi-byte char
    at the boundary; CRLF only, bare `\r` stripped; cancelled → `STATUS:CANCELLED`; no LOCATION when null;
    empty calendar golden.
  - `IcalFeedServiceImplTest` — principal choice (valid / unknown / blank token); not found → empty; denied
    → empty; summary / description / location / URL / UID rules; DTEND guard (null, equal, before);
    materialized-date dedupe; skipped / cancelled / forfeited mapping; window bounds passed to finders.
  - `GameSeriesServiceImplTest` — `expandAllSeriesInWindow`: ENDED excluded, skipped kept, materialized
    excluded (incl. game moved out of window), occurrence spanning `from` kept, broken series skipped.
- **Repository:** `GameRepositoryTest` — both finders (inclusive bounds, start+id ordering, other aggregate
  excluded); `UserIcalTokenRepositoryTest` — insert-if-absent returns 0 second time, upsert replaces,
  `findByToken`, cascade on user delete.
- **GraphQL slice:** `me { icalToken }`, `rotateIcalToken` (authenticated; anonymous → UNAUTHORIZED).
- **Integration (`IcalFeedIntegrationTest`, real HTTP on the random port; client that doesn't throw on
  4xx):** headers + content type; PUBLIC league without token populated; UNLISTED league non-member,
  unknown slug, no token, unknown token → **byte-identical** bodies; org admin of an UNLISTED league
  populated; removed group member → empty; rotation → old token empty (group) / still public (PUBLIC
  league), new token populated; virtual occurrence then same UID once after materialization; `HEAD` 200.
- **Persona journeys (`LeaguePersonaJourneyIntegrationTest`, target < 30 s combined):**
  - **Rick (league admin):** org → UNLISTED league → season 1 + teams → invitations → accept → season 2 →
    `copyTeamsFromPreviousSeason` → schedule a game → **player's** token sees it → `rescheduleGame` → same
    UID, new DTSTART → `reportGameResultWithScore` + admin self-confirm → `Season.standings` → schedule +
    `cancelGame` another → `STATUS:CANCELLED` + prefix → archive league → feed still served.
  - **Maya (group organizer):** group → invite friends → accept → weekly series starting relative to now →
    standing RSVP → sweep job → explicit YES + `guestName` on the **next** occurrence → materialize it (±7-day
    window) → skip the **following** occurrence → **friend's** token: materialized occurrence once (series
    UID, game URL), skipped one cancelled → remove a friend → their feed empty, Maya's still full.

## 7. Deferred / out of scope

- **Top-priority follow-up — personal "My games" feed:** one per-user, token-gated subscription covering
  league games where the user is on a participating team plus their groups' games and occurrences. Does
  **not** replace per-aggregate feeds (admins / public followers need them). Open product questions:
  include all groups' occurrences or only RSVP YES / standing RSVP? keep games of teams the user has left?
- `?mine=true` on the league feed — superseded by the personal feed.
- CalDAV / writeback, attendee RSVP sync, per-device tokens (requirements §4.17 v1 cuts).
- `SEQUENCE` / `LAST-MODIFIED`, `VTIMEZONE` (UTC times need none), ETags, feed rate limiting (256-bit
  tokens; design §13 lists no bucket).
- A GraphQL `icalUrl` field — the client builds URLs from slugs (+ token).

### 7.1 Requirement / design amendments (with step E)

- Requirements line 13 ("no GraphQL surface") → `CurrentUser.icalToken` + `rotateIcalToken`.
- Lines 60 / 409: `User.icalToken` → `CurrentUser.icalToken`, stored in `user_ical_token`.
- Line 740: "scheduled Games" → games of all statuses; cancelled shown as cancelled.
- Lines 743 / 935: rotation is the new `rotateIcalToken` mutation.
- §4.17 / §10 (line 918): league URL `/ical/league/{orgSlug}/{leagueSlug}.ics`.
- §4.17 additions: ±90-day window; PUBLIC league feeds need no token; UNLISTED = members + org admins,
  groups = members; **non-success responses** (PM wording: unknown slug, missing / unrecognised token and
  denied all return 200 + an identical empty calendar named "Playground"; no placeholder events);
  **league feed scope** (whole league, same for every reader; per-player filtering out of scope; personal
  feed = top follow-up); DTEND default start + 2h; LOCATION / DESCRIPTION rules; one UID across
  materialization; refresh-lag note ("the calendar is a convenience copy — push notifications are the
  source of truth for last-minute changes"); archived aggregates still served, ENDED series stop emitting
  virtual dates.
- Design §11.3 / §12.4 / §12.5: `User.icalToken` → `CurrentUser.icalToken` / `user_ical_token`.

### 7.2 PR description notes (ops / frontend)

- Redact the `token` query param in ingress logs (LB / nginx / CDN log query strings by default). The app
  never logs it, but DEBUG on `org.springframework.web` / `org.springframework.security` would log the
  full request URI — keep those at INFO in prod.
- Frontend: PUBLIC league "Subscribe" always token-less; league button labelled "Subscribe to all league
  games"; copy "shows ±3 months" and refresh lag (Google up to ~24h); rotate confirmation: "Your existing
  calendar subscriptions will go blank on their next refresh (Google: up to 24h). Remove them from your
  calendar app and re-add using the new links."
- Confirm frontend routes `/game/{id}` and `/group/{slug}`.

## 8. Decisions (user-approved)

| Question | Decision |
|---|---|
| Feed window | ±90 days (2026-10-16) |
| Cancelled / forfeited games, skipped dates | Shown, `STATUS:CANCELLED` + prefix (2026-10-16) |
| PUBLIC league "non-blocked" rule | Dropped (2026-10-16) |
| Missing league-game end time | Start + 2h (2026-10-16) |
| PUBLIC league feed token | Not required (2026-10-17) |
| Unknown slug / unknown token / denied | 200 + identical empty calendar, no placeholder event (2026-10-17) |
| League feed scope | Whole league; personal "My games" feed is the top follow-up (2026-10-17) |

## 9. Progress log

- A — spec: `8e2c4c5b`.
- B — icalToken: `user_ical_token` table, `UserIcalToken*` entity / repository / service / controller,
  `user-ical.graphqls`. Obsolete `PlaygroundUserIcalToken` block removed from
  `GameLeagueColumnsRoundTripTest` (uniqueness now covered by `UserIcalTokenRepositoryTest`). Reviewer: no
  findings ≥ 80; simplifier: test-only cleanups applied.
- C — data: `findWithLocationBy{League,Group}IdAndStartDateBetweenOrderByStartDateAscIdAsc`;
  `game_league_start_idx` + `game_group_start_idx` (replaces `game_group_idx` — design.md:538 to amend in
  E); `GameSeriesService.expandAllSeriesInWindow(groupId, timezone, from, to)`. Reviewer: tests didn't
  exercise the `from − duration` padding or the `start ≤ to` filter → two cases added; catch narrowed to
  `RRuleInvalidException` (a DB error inside the shared read-only tx must propagate, not log N misleading
  warnings), `ZoneId` parsed once outside the loop. Simplifier cleanups applied.
- D — feed: `league.ical` (`IcalFeedController`, `IcalSerializer`, `IcalFeedService(Impl)`,
  `IcalCalendar` / `IcalEvent`), `/ical/**` permitAll, `playground.web-base-url` per profile,
  `AbstractIntegrationTest.http(method, path)` (JDK `HttpClient`, never throws on status). Reviewer: no
  findings ≥ 80; took its sub-threshold notes — PUBLIC-league rotated-token check, DTEND equal case, null
  team name → league-name title, blank series location omitted; added the DEBUG-logging caveat to §7.2.
  Simplifier: access check folded into the `Optional`, stream-based `joinNonBlank`, home-first comment,
  two redundant tests dropped.
- E — `LeaguePersonaJourneyIntegrationTest` (Rick, Maya; written by a subagent, verified). Deviations:
  Maya's friends join by invitation + accept; the series is tennis singles (team formats materialize
  participant-less, so the guest check needs singles); standings via `league.currentSeason.standings` (no
  top-level `season` query). Requirements §4.17 / §1 / §3 / §9 / §10 / §11 / §12 / §14 and design §1 /
  §2.17 / §2.20 / §11.3 / §12 / §17 amended. PR description: `pr-13-pr-description.md`. Reviewer: four doc
  inaccuracies fixed; simplifier: token fetched once, `gameUid` helper, unused `source` field dropped.
- Full suite: `OccurrenceRsvpIntegrationTest` (singles waitlist) failed 3/3 full runs on this branch, 0/1
  on `main`, passed in isolation. Root cause (diagnostic run): Dave's user id was **-1** =
  `ANONYMOUS_USER_ID`. `AbstractIntegrationTest` restarted every sequence `WITH 1` after each test, but
  Hibernate's pooled optimizer (allocationSize 50) keeps its in-memory block, so a restarted sequence
  yields ids in `(1 − 50, 1]` — whichever user lands on -1 / -2 is treated as anonymous / system. PR 13's
  new tests shifted the id count so Dave landed on -1. Fix: stop restarting sequences (ids are opaque).
  Likely also the cause of the known `GameSeriesIntegrationTest` group-admin FORBIDDEN flake. Final full
  run: 2270 tests, 0 failures. (One run also hit a `GameIntegrationTest` end-before-start rejection from a
  backwards WSL wall-clock step between two `Instant.now()` calls — environmental, passed on rerun.)
