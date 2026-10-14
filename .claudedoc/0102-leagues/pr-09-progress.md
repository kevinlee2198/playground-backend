# PR 9 — Casual: GameSeries + RRULE expander + materialization

**Branch:** `0102-leagues/pr-09-game-series` (off `main`)
**Plan ref:** `.claudedoc/0102-leagues/implementation-plan.md` §PR 9
**Requirements ref:** §3.12–3.13, §4.1 (Group.gameSeries / Group.games / upcomingOccurrences), §4.9, design §15.5
**Depends on:** PR 8 (Group surface, merged as #132). Mirrors PR 7's core-integration pattern (`LeagueScheduleServiceImpl`).
**Status:** **Implemented** — steps A–G landed on the branch (see §9 for the deviations taken during
implementation). The spec below is preserved as the design record.

> **Plan review incorporated.** Every §PR-9 claim in the implementation plan was verified against
> `main` (two explorer sweeps + direct reads). Material corrections, all folded in below:
> the plan's three named core APIs don't exist (§1.4 — use `GameService.createGame`; the guest
> write path must be **built**, not called); the pre-game-reminder "decide" resolves to **do
> nothing in PR 9** (PR 12's job scans `start_date` + `game_reminder_sent`; no event, no
> scheduler); materialization needs an explicit Cerbos gate and an occurrence-validity check
> (design §5.5 has neither); `Group.gameSeries`/`Group.games`/`Game.group` were unowned scope —
> assigned here; per-sport game metadata is **required** by core's `createGameMetadata` (sealed
> switch, no null branch) so `game_series` gains a `game_defaults JSONB` column — **the plan's
> "Flyway migrations: none" is overturned** (V1 edit, allowed by CLAUDE.md); Gap 4's
> cursor-pagination claim is false — `upcomingOccurrences(from, to)` is a plain capped list per
> requirements §4.1; the constraint-catch acceptance criterion describes unreachable code (§3.4);
> `GameSeriesCreated/Updated/EndedEvent` are **dropped** (no consumer in v1 — user-approved, PR 8
> precedent); RSVP-dependent integration tests defer to PR 10 (§6).

> **Design review incorporated** (3 blockers, ~10 should-fixes, nits — all resolved below).
> Material outcomes:
> 1. **TEAM-sport promotion (decision):** core's `createIndividualParticipant` throws for
>    TEAM-participation formats (basketball/football/volleyball/baseball — all formats;
>    tennis/pickleball DOUBLES too). RSVP promotion at materialization is **gated on
>    `ParticipationType.INDIVIDUAL`**; TEAM-sport games materialize **participant-less** (§3.6).
>    Amends requirements §4.9 item 2, written before core's guard was discovered.
> 2. **Group game reads (decision):** materialized games are PRIVATE, and `game.yaml` had no
>    group-aware role — members couldn't open their own group's games. `game.yaml` gains
>    `group_member`/`group_admin` on the PRIVATE `read` rule and `group_admin` on
>    `update`/`start`/`end` (the materializer-as-sole-owner single-point-of-failure fix); the game
>    resource carries `groupId` in both the read enricher and the query-plan attribute map (§2.4).
> 3. **No core `Location` for materialized games:** the series has no address, `Location` requires
>    one, and empty-address synthesis collapses all locations onto one shared row.
>    `CreateGameRequest.location` stays **null**; clients read location via `Game.sourceSeries`
>    (§4.3 step 6). Matches requirements deferring a `locationId` FK to §12.
> 4. **Expander anchoring invariant** stated + tested: iteration always starts at dtstart's local
>    date; COUNT/UNTIL bound all matches since dtstart, never window-relative (§2.2) — otherwise
>    the `[date,date]` validity check would let members materialize past COUNT/UNTIL.
> 5. **Auth-first ordering fixed:** unlocked `findById` → Cerbos → `findByIdForUpdate`; denial
>    returns `GameSeriesNotFoundError` to non-members (no ID enumeration, no lock held across the
>    Cerbos round-trip) (§3.1).
> 6. `PlaygroundResourceAction` needs `MATERIALIZE`/`ADD_SKIP_DATE`/`REMOVE_SKIP_DATE` (step A);
>    `GameGraphQLDto` + converter gain `sourceSeriesId` or `Game.sourceSeries` has nothing to
>    batch on (step D); `OccurrenceMaterializedEvent` provisionally kept for PR 11's #8 handler —
>    **superseded: dropped** (PM behavior review, next block); archived groups reject series writes
>    (`GroupArchivedError`, un-dropped from PR 8); skip-date mutations lock the series row now so
>    PR 10 inherits a uniform lock order; the two step-F open questions are resolved
>    (`gameDefaults` = reuse core's `GameMetadata`/`GameMetadataInput`; location = `Coordinates`,
>    not JSON); defaults errors renamed shared (`GameDefaultsRequiredError`/
>    `GameDefaultsSportMismatchError`); the "YES + not-tombstoned" finder already exists.

> **PM behavior review incorporated (post-design-review; user-approved).** "Option R" — relaxing
> core to allow unassigned `IndividualParticipant` attendees on TEAM-participation games for
> uniform RSVP promotion — was evaluated and **rejected**: the read benefit was already delivered
> by §2.4's `game.yaml` group rules; unassigned attendees would pass the `areUsersInGame` stat
> gate (`game_participant` may write anyone's stats in OPEN stat-entry mode) while being
> invisible through `Game.participants` (hard participation-type branch); standalone games
> already model "in, team pending" as ACCEPTED invitations (with team self-join in
> `team_instance.yaml`); and leftover attendee rows make the no-show record ambiguous. §3.6
> stands. The review surfaced four corrections, folded in: **`Game.sourceOccurrence`** (§2.7 —
> Gap 11 removed the scalar FKs, so the frozen who's-coming list was unreachable from the game),
> **`addGuestToTeamInstance`** (§2.4 — "bringing Dave" was unrepresentable on TEAM games),
> **`team_instance.yaml` `group_admin` rights** (§2.4 — without them a non-materializer admin
> could not build game-day teams), and **`OccurrenceMaterializedEvent` dropped** (#8 for
> group-materialized games is the wrong message/audience and redundant with #12/#13, which left
> the event with no consumer — PR 8 drop precedent; `withdrawFromOccurrence` recorded as required
> PR 10 scope for post-materialization dropouts + waitlist backfill; the frozen-plus-withdrawal
> model is confirmed over a live post-materialization RSVP list).

---

## 1. What already exists (DO NOT recreate)

**1.1 Domain (`league/casual/domain/`)** — `GameSeries` is complete: `@Table("game_series")`, extends
`AbstractAuditingEntity<Long>`, fields `groupId`, `name` (nullable), `rrule` (String), `dtstart`
(`Instant`), `durationMinutes`, `locationName`, `locationGeo` (`Point`), `sportType`,
`skipDates` (`LocalDate[]` via `@JdbcTypeCode(java.sql.Types.ARRAY)`, col `skip_dates DATE[]`),
`maxParticipants` (nullable), `status` (`GameSeriesStatus{ACTIVE,ENDED}`), `@Version version`.
**No timezone field** — wall-clock anchoring uses the parent `Group.timezone` (a `String`,
`Group.java:57-59`). **No game-defaults field** — PR 9 adds it (§2.1; note the JSONB mapping uses
`org.hibernate.type.SqlTypes.JSON`, *not* the `java.sql.Types` import the array field uses).
`OccurrenceRsvp` is complete (`guestName`, `resolvedToGameId`, `tombstonedAt`,
`RsvpStatus{YES,NO,MAYBE,WAITLIST}`, `RsvpSource`); `StandingRsvp` exists (untouched in PR 9).

**1.2 Repositories** — `GameSeriesRepository`: `findByIdForUpdate` (`@Lock(PESSIMISTIC_WRITE)`),
`findByGroupIdAndStatus`, `findByStatus`. `OccurrenceRsvpRepository`: `markResolvedToGame(seriesId,
localOccurrenceDate, gameId)` (native `@Modifying` UPDATE guarded by
`resolved_to_game_id IS NULL AND tombstoned_at IS NULL`), one pessimistic finder
(`findBySeriesIdAndLocalOccurrenceDateForUpdate`), and — **already present, step E adds no RSVP
finder** — `findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(seriesId, date,
status)` (lines 30-31), which is exactly the YES-promotion query.

**1.3 Exceptions (`league/exception/`)** — `GameSeriesNotFoundException(Long)`,
`OccurrenceSkippedException(Long, LocalDate)`, `RRuleInvalidException(String rrule, String reason)`,
`OccurrenceAlreadyMaterializedException(Long, LocalDate)` (**stays unused** — idempotent
return-existing wins per design §5.5; do not build an error type for it), and
`GroupArchivedException(Long)` (gains a producer in PR 9, §4.1).

**1.4 Core module — what's real (the plan's named APIs are wrong)**
- `GameService.createGame(CreateGameRequest, principal)` is the game-creation path
  (`GameServiceImpl:322`): copies `groupId`/`sourceSeriesId`/`sourceOccurrenceDate` (fields already
  on `CreateGameRequest`), saves `Location` via `locationService` **only when non-null** (line
  337 guard — PR 9 relies on this, §4.3 step 6), creates a `GameMember` **OWNER row for the
  caller** (the materializer becomes game owner — accepted; group admins gain an operational
  backstop via §2.4's `game.yaml` change), and calls
  `gameMetadataService.createGameMetadata(game, request.getMetadata())` — an **exhaustive sealed
  switch with no null branch**: a per-sport `GameMetadataRequest` is mandatory (§2.1, §4.3).
  `CreateGameRequest` has **no `endDate`** — PR 9 adds it (§2.4; the `Game` entity already has the
  column). There is no `GameLifecycleService.createGameFromSeries` and none is needed.
- `GameService.getGame(id, principal)` (`GameServiceImpl:165-187`) enforces `read` via
  `canUserPerformActionStrict` with attrs from `ResourceAttributeEnrichers.gameReadContext(ownerId,
  editorIds, visibility, participantUserIds, pendingInviteeIds, acceptedInviteeIds)` — **no
  `groupId` attr today** (§2.4 adds it). Query-plan filtering for game lists maps attrs in
  `core/security/GameVisibilityAttributeMaps` (also gains `groupId`, §2.4).
- `GameParticipantService.createIndividualParticipant(CreateIndividualParticipantRequest{gameId,
  userId}, principal)` exists (single-row) and **throws `IllegalArgumentException` when the game's
  metadata participation type is not INDIVIDUAL** (`GameParticipantServiceImpl:164-168`) — the
  root of the §3.6 promotion rule. TEAM rosters use `createTeamInstance(s)` +
  `addUserToTeamInstance`/`addUsersToTeamInstance` — the existing game-day flow. The plan's
  `addIndividualParticipants`/`addGuests` do not exist.
- **No guest write path exists anywhere.** `GuestParticipant{displayName, addedByUserId}` +
  `IndividualParticipant.guestParticipantId` (XOR partial unique indexes in V1) + the GraphQL
  union `IndividualParticipantWho = User | GuestParticipant` are all in place, but
  `GameParticipantController:473-479` **throws `IllegalStateException`** on the guest read branch,
  explicitly deferring to PR 9. PR 9 builds both the write path and that read resolution (§2.4).
  Adjacent pre-existing bug fixed in the same step: `TeamInstance.guests: [GuestParticipant!]!`
  is declared in the schema (`game.graphqls:253`) with **no resolver** — any query hits it today
  errors.
- `GameRepository` has no source-series and no by-group finders (PR 9 adds, §2.3).
- Core publishes **no** game-created event; `GameScheduledEvent` is a league/competition event.
- Integration pattern to mirror: `LeagueScheduleServiceImpl` — **direct constructor injection** of
  core `GameService`/`GameParticipantService` (no facade), build `CreateGameRequest`, publish own
  casual event.

**1.5 Migration (V1)** — `game_series`, `occurrence_rsvp`, `standing_rsvp` DDL all present.
`game.source_series_id`/`source_occurrence_date` + both-or-neither CHECK present, plus
`game_league_or_group_not_both` (setting `groupId` is valid only with `leagueId` null — always
true here). Idempotency index `game_series_occurrence_uidx UNIQUE(source_series_id,
source_occurrence_date) WHERE source_series_id IS NOT NULL` — **on the `game` table**.
`game_reminder_sent` / `game_series_upcoming_sent` exist (PR 12's, untouched).

**1.6 GraphQL / Cerbos / infra** — `Date` scalar registered in-repo (`DateScalar`; the design's
graphql-java-extended-scalars note is obsolete — CLAUDE.md forbids that dependency). Derived roles
`group_member`/`group_admin` live in `cerbos/policies/derived_roles_league.yaml` (roles-set name
`league_roles`) and resolve from resource attr `groupId` alone against `principal.groupRoles`;
copy `group.yaml`'s policy shape; `game_result.yaml` (`report`/`confirm`/`dispute`) is the
precedent for a custom verb like `materialize`. `ResourceKinds` has no `GAME_SERIES` (add, §2.6).
Cross-module Game-field pattern: `GameContextLeagueContributor` (`@BatchMapping(typeName =
"Game")` for `league`/`season`) — **shape template only: it does zero per-row authorization**;
§3.2's per-row filtering is deliberately stricter and has no in-repo precedent to copy.
`LeagueGameDefaults` (`league/competition/service/dto/`, sealed, 6 sport records:
Basketball/Football/Baseball/Tennis/Volleyball/Pickleball) is JSONB-mapped on
`league.game_defaults` via `@JdbcTypeCode(SqlTypes.JSON)` + `columnDefinition = "jsonb"`
(`League.java:91-93`) — the model for §2.1. **Its JSON discriminators are sport-keyed
(`@JsonTypeInfo(property = "sport")`, names `"BASKETBALL"` etc.), so the §2.1 rename is
persistence-safe — the step-C precondition is already verified.** League requires defaults at
`createLeague` (`LeagueGameDefaultsRequiredError`, `LeagueGameDefaultsSportMismatchError` —
renamed shared in §2.1). `GameSort` is a **league-competition** DTO
(`league/competition/controller/dto/GameSort.java`, schema enum in `league-common.graphqls:168`);
casual importing competition DTOs has precedent (`StaleWriteError`). Core's own sorting pair
(`GameSortField`/`GameSortInput`) is different — do not confuse them.

**1.7 PR 8 leftovers PR 9 inherits** — the archive-cascade **integration** test (now seedable via
`createGameSeries`); `GroupServiceImpl.archiveGroup` already cascades ACTIVE→ENDED and publishes
`GroupArchivedEvent(groupId, cascadedSeriesIds)`.

---

## 2. What PR 9 adds

### 2.1 Game defaults for series (new — plan gap; **V1 Flyway edit**)
- V1: `ALTER`-free — add `game_defaults JSONB NOT NULL` to the `game_series` CREATE TABLE.
- Relocate + rename the sealed hierarchy to `league/shared/service/dto/GameDefaults` (from
  `LeagueGameDefaults`; competition imports updated; rename is JSON-safe per §1.6). Move
  `LeagueGameDefaultsRoundTripTest` with it and add a `GameSeries` round-trip case.
- Mirroring League concretely means (verified against `main`, removes all step-F ambiguity):
  1. Entity: `GameSeries.gameDefaults` with `@JdbcTypeCode(SqlTypes.JSON)` **and**
     `@Column(name = "game_defaults", columnDefinition = "jsonb")` (both — `League.java:91-93`).
  2. Output schema: `GameSeries.gameDefaults: GameMetadata!` reusing core's `union GameMetadata`
     (`game.graphqls:121`). Non-null (League's is nullable only defensively; our column is
     NOT NULL).
  3. Input schema: `gameDefaults: GameMetadataInput!` on `CreateGameSeriesInput` (optional on
     update), reusing core's `input GameMetadataInput @oneOf` (`game.graphqls:1042`).
  4. Input binding: rename/move `LeagueGameDefaultsInputGraphQLDto` (record + six nested per-sport
     records) rather than writing a third copy.
  5. Input conversion: a **static helper, not a registered `Converter` bean** (it binds a nested
     field of the parent input — same reason as League's).
  6. Output resolver: `@SchemaMapping(typeName = "GameSeries", field = "gameDefaults")` returning
     `Object` via `GameMetadataResponseFactory` (mirror `LeagueController:304-324`) so instances
     match the union's type resolver.
  7. Validation: require on create, sport-match `defaults.sport() != sportType`, re-validate on
     update when changed.
  8. Errors — **shared, not twinned (rename)**: `GameDefaultsRequiredError(message, sportType,
     supportedSports)` / `GameDefaultsSportMismatchError(message, expectedSport, providedSport)`
     replace the League-named pair everywhere (records stay in
     `league/competition/controller/dto/error/` beside `StaleWriteError` per PR 8's shared-error
     precedent; schema blocks move from `league/game-defaults.graphqls` to `league-common.graphqls`;
     League's unions updated — breaking change, fine, nothing consumes the API).
- Consequence to document in the schema description: only the six `GameDefaults` sports can back a
  series — **SOFTBALL and SWIM series are impossible** (core's `createGameMetadata` forces this;
  `GameDefaultsRequiredError.supportedSports` already tells clients the list).

### 2.2 RRULE subsystem (`league/casual/rrule/`)
- `RruleSubset` (parsed record), `WeeklyRruleExpander`, `RruleValidator`.
- Subset: `FREQ=WEEKLY` only; `INTERVAL ∈ {1,2}`; `BYDAY` optional (absent → dtstart's weekday);
  `UNTIL` xor `COUNT` xor neither; `UNTIL ≤ dtstart+5y`; `COUNT ≤ 260`; expander hard cap 100 per
  call. Violations → `RRuleInvalidException(rrule, reason)`.
- Expander input: rrule + dtstart as wall-clock in the **group's** timezone + `[from, to]` window;
  output `List<LocalDate>`.
- **Anchoring invariant (blocker fix — state in javadoc, enforce in tests):** iteration always
  starts at dtstart's local date regardless of the query window. `COUNT` counts **all rule matches
  since dtstart**, never matches-inside-the-window; `UNTIL` is an absolute bound. INTERVAL=2
  week-parity anchors on **dtstart's week and weekday**, not RFC 5545 `WKST` — deliberate
  narrow-subset divergence, documented. Without this, a `[date, date]` validity probe (§3.3) would
  validate any matching weekday past COUNT/UNTIL.
- **UNTIL semantics (should-fix):** RFC 5545 `UNTIL` is a UTC instant; parse to `Instant`, convert
  to `LocalDate` in the group timezone, compare inclusively (else off-by-one west of UTC).
- **Standalone injectable components (should-fix):** `WeeklyRruleExpander` and the §3.5
  wall-clock→`startInstant` computation are injectable beans, not private methods on the service —
  PR 12's `GameSeriesUpcomingNotificationJob` must expand principal-less.

### 2.3 Repository additions (assign to first-needing step)
- `GameRepository` (core): `findBySourceSeriesIdAndSourceOccurrenceDate` *(step E)*;
  `findBySourceSeriesIdAndSourceOccurrenceDateIn` for the occurrence-window materialized-game
  lookup *(step E)*; windowed `findByGroupId` / `findByGroupIdAndGameStatus` (keyset, reuse
  `GameSort` — import the competition DTO, and hoist `SeasonController.toGameSort` into a shared
  mapper both controllers call) backing `Group.games` *(step F)*.
- `GameSeriesRepository`: windowed by-group (+ optional status) keyset query backing
  `Group.gameSeries` *(step F)*.
- ~~`OccurrenceRsvpRepository` YES finder~~ — already exists (§1.2). Nothing to add.

### 2.4 Core-module additions (coordinated, per plan §2.2 core+leagues rows)
- `CreateGameRequest.endDate` + copy in `GameServiceImpl.createGame`, with an end ≥ start guard
  mirroring `updateGame`'s (`GameServiceImpl:381-386`) *(step D)*.
- Guest write paths *(step D)* — one per participation side:
  - `GameParticipantService.createGuestParticipant(gameId, displayName, principal)` → saves
    `GuestParticipant(displayName, addedByUserId=principal)` + an
    `IndividualParticipant(game, guestParticipantId)` row; authorization mirrors
    `createIndividualParticipant`'s existing check, **including its INDIVIDUAL-participation
    guard** (§3.6).
  - `addGuestToTeamInstance(teamInstanceId, displayName, principal)` → saves the
    `GuestParticipant` directly into the existing `team_instance_guests` join (PM-review fix:
    `GuestParticipant` has no game link of its own, so "bringing Dave" was unrepresentable on a
    TEAM game — the organizer reads the guest name off the frozen occurrence and drops them onto
    a team at draft time); authorization mirrors `add_user` on the team instance.
- Guest read resolution *(step D)* — this is a **signature change, not a branch swap**:
  `GameParticipantController.participant` currently returns
  `Map<IndividualParticipantGraphQLDto, UserGraphQLDto>`; widen to `Map<…, Object>`, batch-fetch
  `GuestParticipant` rows → `GuestParticipantGraphQLDto`, and confirm the union type resolver maps
  it to schema type `GuestParticipant` (the resolver strips the `GraphQLDto` suffix). Fix the
  adjacent dead field in the same step: implement `TeamInstance.guests` (batch fetch; today it's
  schema-declared with no resolver and always errors).
- `GameGraphQLDto.sourceSeriesId` **and `sourceOccurrenceDate`** + the copies in
  `GameToGameGraphQLDto` *(step D)* — without them the `Game.sourceSeries` and
  `Game.sourceOccurrence` resolvers have nothing to key on (blocker fix + PM-review fix).
- **Group-aware game authorization (decision)** *(step D)*:
  - `cerbos/policies/game.yaml`: add `importDerivedRoles: league_roles`; PRIVATE `read` rule gains
    `group_member` + `group_admin`; `update`/`start`/`end` gain `group_admin` (admins are the
    operational backstop when the materializer-owner is unavailable — same single-point-of-failure
    logic as the PM's any-member-materializes decision; members still go through owner/admins).
  - `ResourceAttributeEnrichers.gameReadContext` (and the update-side enricher) gain a `groupId`
    attr sourced from `game.group_id` (null for non-group games — Cerbos conditions on an absent
    attr simply don't match).
  - `GameVisibilityAttributeMaps` gains the `request.resource.attr.groupId` → column mapping so
    **query-plan list filtering** keeps working once the read rule references `groupId`; verify
    the plan-adapter output at step E with a test.
  - `cerbos/policies/team_instance.yaml`: `create`/`add_user`/`remove_user` gain `group_admin`
    (team-instance resource context carries `groupId`) — PM-review fix: without it, §3.6's
    "teams form game-day by the owner **or a group admin**" was false; a group admin who didn't
    materialize could not build teams.
  - Follow-up (out of scope, recorded §7): league PRIVATE games have the same latent gap; leagues
    survive because schedulers choose visibility per request. Same mechanism fixes it later.

### 2.5 Services (`league/casual/service/` + `impl/`)
- **`GameSeriesService`** — `createGameSeries` (admin-gated; group must exist and be ACTIVE —
  archived → `GroupArchivedError`; RRULE + defaults validation), `updateGameSeries`
  (`@Version`/expectedVersion; re-validate on rrule/dtstart change), `endGameSeries` (admin;
  idempotent if already ENDED), `addGameSeriesSkipDate` / `removeGameSeriesSkipDate` (admin;
  **first statement `findByIdForUpdate(seriesId)`** so PR 10's tombstone hooks inherit the uniform
  series-row → rsvp-row lock order and can't deadlock against materialization; plain array
  mutation — no RSVP tombstoning here, PR 10 adds the hooks; a non-occurrence skip date is a
  harmless no-op), `upcomingOccurrences(seriesId, from, to, principal)` (member-read-gated;
  expander + `isSkipped` flags + batch materialized-game lookup; cap 100 — truncate),
  windowed `findForGroup(groupId, status, Scrollable)`.
- **`GameFromSeriesService`** — `createGameFromSeriesOccurrence(seriesId, date, principal)` (§4.3).
- Both take `PlaygroundPrincipal`, mirror League/Group service style; direct core injection per §1.4.

### 2.6 Events / Cerbos
- **No materialization event.** `OccurrenceMaterializedEvent` was provisionally kept for PR 11's
  #8 handler; the PM review reversed it (user-approved): "you've been scheduled into a game" is
  the wrong message for people who volunteered, the participant audience is empty for TEAM games,
  and #12 (upcoming → group members) + #13 (reminder → YES + non-responders, RSVP-keyed) already
  cover the moment. With no consumer it is dropped exactly like
  `GameSeriesCreated/Updated/EndedEvent` (PR 8 precedent) — re-add when a real consumer exists.
  League `GameScheduledEvent` → #8 is unaffected.
- `ResourceKinds.GAME_SERIES` **and** `PlaygroundResourceAction.MATERIALIZE` / `ADD_SKIP_DATE` /
  `REMOVE_SKIP_DATE` (blocker fix — action strings derive from `toString().toLowerCase()`;
  `END`/`READ`/`LIST`/`CREATE`/`UPDATE` already exist).
- `cerbos/policies/game_series.yaml` importing `league_roles`: `read` + `list` → `group_member` OR
  `group_admin`; `create`/`update`/`end`/`add_skip_date`/`remove_skip_date` → `group_admin`;
  `materialize` → `group_member` OR `group_admin` (PM decision, §3.1). Resource attrs carry
  `groupId`. Shape verified against `group.yaml` (incl. the `roles: [system]` wildcard first rule).
- `game.yaml` changes: §2.4.

### 2.7 GraphQL — `src/main/resources/graphql/group/game-series.graphqls`
- `type GameSeries implements Node`: id, name, rrule, dtstart (DateTime), durationMinutes,
  `locationName: String`, `locationCoordinates: Coordinates` (**resolved:** reuse
  `schema.graphqls`'s `Coordinates`/`CoordinatesInput`; nothing exposes Points as JSON; build the
  `Point` like `LocationInputGraphQlDtoToLocation` does, SRID 4326; `GameSeries` does **not**
  implement `HasLocation` — no address, see §4.3 step 6), sportType,
  `gameDefaults: GameMetadata!` (§2.1), skipDates `[Date!]!`, maxParticipants, status,
  `upcomingOccurrences(from: Date!, to: Date!): [GameSeriesOccurrence!]!` (plain capped list —
  **not** a connection; cap documented in the field description "truncated to the first 100
  occurrences in ascending date order" per the `ViewerFollowingUsers` precedent; `from > to`
  throws into the GraphQL errors array — query fields have no error unions), `group: Group!`
  (non-null is safe only because `Game.sourceSeries`/`Game.group` null out for non-members — that
  invariant is load-bearing, state it in the schema description).
- `type GameSeriesOccurrence` (**not** Node — virtual, no ID; precedent: `StandingRow`,
  `ViewerFollowingUsers`): `series: GameSeries!`, `localOccurrenceDate: Date!`,
  `startInstant: DateTime!`, `isSkipped: Boolean!`, `materializedGame: Game`.
- `GameSeriesConnection` (Relay, no totalCount); enum `GameSeriesStatus{ACTIVE,ENDED}`.
- `extend type Group` (extend-precedent: three files extend League): `gameSeries(status:
  GameSeriesStatus, first, after, last, before): GameSeriesConnection!`, `games(status:
  GameStatus, first, after, last, before, sort: GameSort = SCHEDULED_AT_ASC): GameConnection!`
  (deferred here from PR 8) — full four cursor args + sort default, matching `Group.members` and
  `Season.games` (should-fix; the two-arg form in requirements §4.1 was under-specified).
- `extend type Game { group: Group, sourceSeries: GameSeries, sourceOccurrence:
  GameSeriesOccurrence }` in a **new `graphql/group/game-context.graphqls`** (not inside
  `game-series.graphqls` — mirrors competition-owned `league/game-context.graphqls`, whose stale
  "`Game.group` is deferred to PR 8" header comment gets corrected in passing). All nullable,
  `@BatchMapping`, **no status filter** — ENDED series still resolve (Gap 11) — via new
  `league/casual/controller/GameContextGroupContributor`. `sourceOccurrence` is the PM-review
  fix for Gap 11 having removed the scalar FKs: it resolves from the DTO's
  `sourceSeriesId`/`sourceOccurrenceDate` via the occurrence-time component
  (`materializedGame` = the game itself; `isSkipped` computed), making the frozen who's-coming
  list reachable from the game screen (PR 10 puts `rsvps` on the occurrence type). Per-row
  member filtering identical to the other two fields.
- Mutations + per-mutation result unions: `createGameSeries`, `updateGameSeries`,
  `endGameSeries`, `addGameSeriesSkipDate`, `removeGameSeriesSkipDate`,
  `createGameFromSeriesOccurrence` (response carries `game: Game!` + `created: Boolean!`). Unions
  list exactly the producible errors — there is no shared `ValidationError` convention; keep them
  minimal. Register every union in `ResultUnionTypeResolverConfiguration` (group block ~151-163);
  the resolver strips a `GraphQLDto` suffix, so response DTOs are `<TypeName>GraphQLDto` and error
  records exactly `<TypeName>`.
- Error DTOs: `GameSeriesNotFoundError`, `RRuleInvalidError`, `OccurrenceSkippedError`,
  `InvalidOccurrenceDateError` (new + new `InvalidOccurrenceDateException`),
  `OccurrenceOutsideMaterializationWindowError` (new + exception — §3.3 window),
  `GameSeriesEndedError` (new + exception — materializing/updating an ENDED series),
  `GroupArchivedError` (new DTO; exception exists — §4.1; PR 8 dropped it as speculative, PR 9
  gives it a producer), defaults errors per §2.1; reuse `GroupNotFoundError`,
  `InsufficientGroupRoleError`, `StaleWriteError` (reuse pattern verified — shared via
  `league-common.graphqls`). **No `OccurrenceAlreadyMaterializedError`** (idempotent return
  instead).
- Controllers: `GameSeriesController` (series mutations/resolvers incl. `Group.gameSeries`,
  `upcomingOccurrences`, `GameSeriesOccurrence.materializedGame` if not service-populated) and
  `GameFromSeriesController` (`createGameFromSeriesOccurrence`); `Group.games` mirrors
  `Season.games`' placement (a `@SchemaMapping` on the aggregate's controller). **All field
  resolvers take the principal via `@ContextValue(required = false)` + anonymous fallback —
  never `@AuthenticationPrincipal`** (virtual-thread rule; verified convention in
  `GroupController`/`SeasonController`). Converters follow the `*InputGraphQLDtoTo*Request` /
  `*To*GraphQLDto` pattern.

---

## 3. Critical correctness rules

### 3.1 Authorization on every mutation (PR-7 lesson — no unguarded writes)
Every service method Cerbos-checks **before any write**, resource `game_series` carrying `groupId`.
Series CRUD + skip dates → `group_admin`. `createGameFromSeriesOccurrence` → **any active group
member** (`group_member` OR `group_admin`) — PM decision: materializing one occurrence is an
operational, idempotent, low-blast-radius action; the #12 upcoming nudge goes to all members with
an implicit "open this game" ask; and with no auto-materialize fallback in v1, admin-only would be
a single point of failure.
**Ordering (should-fix — the spec's original flow leaked existence):** load the series with an
**unlocked** `findById` (Cerbos needs the row's `groupId`), run the Cerbos check, and only then
take `findByIdForUpdate` and re-read state. Denial for a **non-member** maps to
`GameSeriesNotFoundError` (mirror `GroupServiceImpl.resolveByIdOrSlug`, which 404s non-members —
no series-ID enumeration, and no pessimistic lock held across the Cerbos round-trip); a **member**
lacking admin on admin-gated mutations gets `InsufficientGroupRoleError` (members may know the
series exists). Controllers map accordingly on every union.

### 3.2 Reads are member-only (PR 8 rule carried forward)
`GameSeries` is reachable only via `Group.gameSeries` / `Game.sourceSeries` / occurrence fields —
no top-level series query (requirements §4.1). `Group` resolution already returns null for
non-members (live Cerbos read gate), but **do not rely on nesting alone**: `upcomingOccurrences`
and `findForGroup` re-check `read` on the `game_series` resource (mirror
`SeasonService.findGamesForSeason`'s live-gate style — verified to be a real per-request
`permissionContext.isAllowed` call, not the known permissive-filter gotcha), and
`Game.sourceSeries`/`Game.group` batch resolvers filter per-row via the same read check — **a
deliberate divergence from `GameContextLeagueContributor`, which does no auth filtering; do not
"fix" the new contributor toward that file.** Since `group_member`/`group_admin` derive from
`groupId` alone, **dedupe to one Cerbos check per distinct `groupId` in the batch**, not one per
game. Use HashMap, not `Collectors.toMap`, for nullable batch values per CLAUDE.md.

### 3.3 Occurrence validity (new — design §5.5 gap)
Materialization rejects dates that are not genuine occurrences: run the expander for `[date,
date]` (correct only under §2.2's dtstart-anchoring invariant — COUNT/UNTIL bound from dtstart,
never from the window) → miss ⇒ `InvalidOccurrenceDateException` → `InvalidOccurrenceDateError`.
Skip-dated ⇒ `OccurrenceSkippedException → OccurrenceSkippedError`. ENDED series ⇒
`GameSeriesEndedException → GameSeriesEndedError` (requirements §3.9: archived groups' series
"stop materializing"). **Materializable window (PM decision):** `date` must lie in
`[today − 7d, today + 7d]` computed in the group's timezone; outside ⇒
`OccurrenceOutsideMaterializationWindowException → OccurrenceOutsideMaterializationWindowError`.
One global constant (`MATERIALIZATION_WINDOW_DAYS = 7`), no per-group config. Rationale: RSVPs
freeze at materialize (`resolvedToGameId` set, rows read-only), so far-future opens would
prematurely freeze accrual — and any member can trigger it; past-7d allows recording a game that
already happened (harmless: the reminder job never matches past `start_date`).

### 3.4 Idempotency via lock, not constraint-catch
After the §3.1 auth check, `findByIdForUpdate(seriesId)` — concurrent materializers serialize on
the series row; the second finds the existing game via
`findBySourceSeriesIdAndSourceOccurrenceDate` and returns it with `created=false`. **Do not write
a `DataIntegrityViolationException` catch** — unreachable while all writers take the lock
(CLAUDE.md: no handling for impossible paths; verified: materialization is the only writer of
`game.source_series_id`). `game_series_occurrence_uidx` stays as the DB backstop. The plan's
acceptance criterion is amended accordingly.

### 3.5 Time computation (wall-clock anchor)
`startInstant(date) = ZonedDateTime.of(date, dtstart-wall-clock-time-in-group-tz,
Group.timezone).toInstant()`; `endInstant = start + durationMinutes`. DST: the wall-clock time is
preserved across transitions (spring-forward gap/fall-back overlap follow `ZonedDateTime` rules —
unit-tested both directions). The expander works in group-timezone LocalDates end to end. UNTIL
handling per §2.2. Computation lives in an injectable component (§2.2 — PR 12 reuses it).

### 3.6 Promotion is participation-type-gated (blocker fix; user decision)
Core rejects `IndividualParticipant` writes for TEAM-participation formats (§1.4), and every
`GameDefaults` sport/format resolves to a `ParticipationType` (e.g. `BasketballFormat` — both
formats TEAM; tennis/pickleball SINGLES are the INDIVIDUAL ones). At §4.3 step 7, derive the
participation type from `series.gameDefaults`' format (exhaustive sealed switch):
- **INDIVIDUAL** → promote YES RSVPs via `createIndividualParticipant` and guests via
  `createGuestParticipant`.
- **TEAM** → **no participant writes; the game materializes participant-less.** Teams form
  game-day via core mutations (`createTeamInstances`, `addUsersToTeamInstance`, and §2.4's new
  `addGuestToTeamInstance` for guests), by the owner or a group admin (§2.4's `game.yaml` +
  `team_instance.yaml` riders). Who's-coming stays on the frozen occurrence RSVPs — reachable
  from the game via `Game.sourceOccurrence` (§2.7), with `rsvps` exposed by PR 10; the #13
  reminder audience is RSVP-keyed, so nothing is lost there.
RSVP freezing (`markResolvedToGame`) is **unconditional** — it marks occurrence→game resolution
regardless of promotion. Rationale + rejected alternatives (pool TeamInstance = structural lie;
rejecting TEAM sports kills the flagship pickup case; relaxing core = "Option R", evaluated and
rejected by the PM behavior review — see review block). Amends requirements §4.9 item 2.
Validated by the PM review as the correct product behavior given `Game.sourceOccurrence` +
the guest and admin fixes.

---

## 4. Flows

### 4.1 `createGameSeries` (admin)
Cerbos `create` (resource carries `groupId`; group must exist → else `GroupNotFoundError`) →
group `status == ACTIVE` check → else `GroupArchivedError` (**new guard** — requirements §3.9
makes archive terminal; without it a fresh series would resurrect materialization in an archived
group; `updateGameSeries` and the skip-date mutations get the same guard; `endGameSeries` needs
none — archive already cascaded ENDED and end is idempotent) → `RruleValidator` → defaults
sport-match validation → save `GameSeries(status=ACTIVE, skipDates=[])`. No event (dropped).

### 4.2 `updateGameSeries` / `endGameSeries` / skip dates (admin)
Update: `@Version` expectedVersion → `StaleWriteError` on mismatch; re-validate RRULE/defaults if
changed; ENDED series reject with `GameSeriesEndedError`; archived group → `GroupArchivedError`.
End: idempotent early-return when already ENDED. Skip dates: **`findByIdForUpdate(seriesId)`
first** (lock-order uniformity for PR 10's tombstone hooks, §2.5), then array add/remove only.

### 4.3 `createGameFromSeriesOccurrence(seriesId, date, principal)` — `@Transactional`
1. Unlocked `findById(seriesId)` → else `GameSeriesNotFoundError`.
2. Cerbos `materialize` check (member-or-admin) — **before any state is revealed through error
   branches or any lock is taken**; denial → `GameSeriesNotFoundError` (§3.1).
3. `findByIdForUpdate(seriesId)`; use the locked row's state from here on.
4. Status ACTIVE check → else `GameSeriesEndedError`.
5. Window check (§3.3) → `OccurrenceOutsideMaterializationWindowError`; skip-date check →
   `OccurrenceSkippedError`; validity check (§3.3) → `InvalidOccurrenceDateError`.
6. Idempotency pre-check `findBySourceSeriesIdAndSourceOccurrenceDate` → present ⇒ return
   `(existing, created=false)`, **no side effects**.
7. Load `Group` (timezone, id); build `CreateGameRequest`: startDate/endDate per §3.5,
   `sportType=series.sportType`, `groupId`, `sourceSeriesId`, `sourceOccurrenceDate`,
   `visibility=PRIVATE` (member reads guaranteed by §2.4's `game.yaml` change — the "verify
   PRIVATE semantics" open item is resolved as a design change, not a verification),
   **`location=null`** (blocker fix: the series has no address, core `Location` requires one, and
   empty-address synthesis collapses distinct venues onto one shared row — clients read
   `locationName`/`locationCoordinates` via `Game.sourceSeries`; matches requirements deferring
   `locationId` to §12), `metadata` from `series.gameDefaults` (convert exactly like
   `LeagueScheduleServiceImpl.toGameMetadataRequest`). → `gameService.createGame`. (`Game` has no
   participant-cap column — `maxParticipants` is an RSVP/waitlist concept, nothing to copy.)
8. Promote per §3.6 (INDIVIDUAL only): fetch YES + not-tombstoned rows via the existing §1.2
   finder; `createIndividualParticipant` per userId; for each non-null `guestName` →
   `createGuestParticipant(gameId, guestName, principal)`. (Authorized: the materializer became
   game owner at step 7; `individual_participant.yaml` grants owner `create`.)
9. `occurrenceRsvpRepository.markResolvedToGame(seriesId, date, gameId)` — unconditional (§3.6).
10. Return `(game, created=true)`. **No event** (dropped, §2.6).
No reminder scheduling, no core event — PR 12's job scans `start_date`/`game_reminder_sent`.

---

## 5. Sub-commit sequence (bottom-up; each commit compiles + `./gradlew test` green)

| Step | Deliverable |
|---|---|
| **docs** | This spec (post-PM, post-design-review) + implementation-plan amendments committed. |
| **A** | `ResourceKinds.GAME_SERIES` + `PlaygroundResourceAction.{MATERIALIZE, ADD_SKIP_DATE, REMOVE_SKIP_DATE}` + `game_series.yaml`. Additive. |
| **B** | `league/casual/rrule/` — `RruleSubset`, `WeeklyRruleExpander`, `RruleValidator` + exhaustive unit tests (DST both directions, INTERVAL=2+BYDAY, bounds, **dtstart-anchoring: COUNT with late window → empty; `[date,date]` past COUNT/UNTIL → no occurrence**, UNTIL timezone edge). Pure logic, no wiring. |
| **C** | `GameDefaults` relocation/rename (+ round-trip test move & GameSeries case) + `game_series.game_defaults JSONB NOT NULL` (V1) + entity mapping (`SqlTypes.JSON` + `columnDefinition`) + shared error rename + `GameSeriesService` CRUD/skip-dates (auth-gated, archived-group guard, skip-date locking) + `GameSeriesServiceImplTest`. |
| **D** | Core additions: `CreateGameRequest.endDate` (+ end≥start guard); guest write paths (`createGuestParticipant`, INDIVIDUAL-gated; `addGuestToTeamInstance`) + guest read resolution (`Map<…, Object>` widening + `TeamInstance.guests` fix); `GameGraphQLDto.sourceSeriesId`/`sourceOccurrenceDate` + converter; `GameRepository` source-series finders; **group-aware `game.yaml` + `team_instance.yaml` + `gameReadContext`/`GameVisibilityAttributeMaps` `groupId` attr**. Unit tests. |
| **E** | `GameFromSeriesService` materialization (§4.3) + `upcomingOccurrences` + occurrence-time component + windowed game finders. `GameFromSeriesServiceImplTest` (+ occurrence tests in `GameSeriesServiceImplTest`); query-plan filtering verified with the new `groupId` rule. |
| **F** | `game-series.graphqls` + `group/game-context.graphqls` (incl. `Game.sourceOccurrence`) + controllers + converters + DTOs + `Group.gameSeries`/`Group.games` (+ shared `toGameSort` hoist) + `GameContextGroupContributor` + result-union registration in `ResultUnionTypeResolverConfiguration`. GraphQL controller tests. |
| **G** | `GameSeriesIntegrationTest` (+ inherited archive-cascade IT) + finalize this doc + PR description draft. |

Verification gate per commit (non-negotiable): `./gradlew spotlessApply && ./gradlew test`; no `*`
imports; `@Autowired` constructors; Edit/Write tools only for file changes.

---

## 6. Testing

- **Unit:** expander — weekly, INTERVAL=2, BYDAY multi-day, across America/New_York
  spring-forward AND fall-back, window edges, cap 100, COUNT/UNTIL bounds, **dtstart-anchoring
  invariant (§2.2: late-window COUNT exhaustion → empty; single-day probe past COUNT/UNTIL →
  invalid)**, UNTIL-at-boundary west-of-UTC; validator — rejects `FREQ=DAILY`, `INTERVAL=3`,
  `UNTIL`+`COUNT` together, `UNTIL > 5y`, `COUNT > 260`, garbage; series CRUD — auth-first
  (non-member → NotFound, member-non-admin → role error), stale-write, ENDED rejections,
  **archived-group rejections**; materialization — skip/invalid-date/ENDED rejections, **window
  rejections at both bounds incl. a group-timezone edge case (date valid in group tz but not
  UTC)**, non-member denied **as NotFound before any state leak or lock**, idempotent second call
  has **no side effects**, **INDIVIDUAL series: YES promotion + guest creation; TEAM series: zero
  participant writes but `markResolvedToGame` still fires (§3.6)**, correct
  `CreateGameRequest` contents (timezone math asserted at DST boundaries; `location` null;
  `endDate` set); `addGuestToTeamInstance` — guest row lands in `team_instance_guests`,
  authorization branches (owner / group admin / denied member).
- **GraphQL controller:** every union branch per mutation incl. non-admin →
  `InsufficientGroupRoleError` and archived → `GroupArchivedError`; `upcomingOccurrences` cap +
  `from > to` rejection; guest union resolution (`IndividualParticipantWho` both branches;
  `TeamInstance.guests`).
- **Integration** (GraphQL-mutations-only rule): admin creates series → `upcomingOccurrences`
  window correct; non-admin `createGameSeries` → role error; materialize → Game exists with
  source columns + `Group.games`/`Game.sourceSeries`/`Game.sourceOccurrence` resolve; **a member
  who did not materialize (and has no RSVP) reads the game directly — the §2.4 `game.yaml`
  change under test; a non-member is denied; a group admin who did not materialize creates a
  team instance and rosters a member + guest — the `team_instance.yaml` change under test**;
  double materialize (serial) → `created=false`, same game id;
  **archive-cascade** (PR 8 inheritance): group + ACTIVE series → `archiveGroup` → series ENDED;
  non-member reads stay null.
- **Deferred to PR 10** (RSVP mutations don't exist yet; ITs are GraphQL-only): materialize
  promotes YES RSVPs + guests (IT — recorded as a PR 10 acceptance criterion in the plan so the
  design-§15.5 requirement isn't silently lost), skip-date tombstones RSVPs (IT + the behavior
  itself). PR 9 covers promotion at unit level.

---

## 7. Deferred / out of scope

- RSVP services, waitlist, tombstone hooks on skip-date mutations, `GameSeries.myStandingRsvp`,
  `GameSeriesOccurrence.rsvps`/`myRsvp` (PR 10). PR 10 note: `markResolvedToGame` is a native
  bulk update without `clearAutomatically` — rows already loaded in the persistence context go
  stale after it; harmless in PR 9's flow order, mind it when PR 10 touches the same transaction.
- `expandAllSeriesInWindow` (no consumer until PR 13 — plan amended to add it there; PR 8
  precedent).
- `GameSeriesCreatedEvent`/`UpdatedEvent`/`EndedEvent`/`OccurrenceMaterializedEvent` — all
  dropped (no v1 consumer; revisit if PR 11/12 need them).
- **`withdrawFromOccurrence`** (post-materialization dropout: flip the caller's frozen YES to NO,
  promote the oldest WAITLIST entry → #14, which corrects the #13 reminder audience) — **required
  PR 10 scope** per the PM review, recorded in the plan. Frozen-plus-withdrawal is the confirmed
  model; a live post-materialization RSVP list was considered and rejected.
- Auto-materialization job — none in v1 (materialization is human-triggered).
- Pre-game reminder wiring (PR 12 job; audience is RSVP-keyed per requirements §8 #13, so
  participant-less TEAM games are unaffected).
- `OccurrenceAlreadyMaterializedException` stays unused (documented seed).
- **First-class attendance concept** (if the product ever wants one): "Option R" — overloading
  `IndividualParticipant` as an unassigned TEAM-game attendee — was evaluated and **rejected** by
  the PM behavior review (stat-gate leak, rows invisible through `Game.participants`, duplicate
  "in" signal vs ACCEPTED invitations, ambiguous no-show record). Any future attendance feature
  should be modeled as its own concept, not a participant-row overload.
- **League PRIVATE-game read gap**: same latent hole §2.4 fixes for groups; leagues survive via
  scheduler-chosen visibility. Fix later with the same mechanism (`leagueId` attr +
  `league_member` on the read rule).

## 8. Open items before implementation

None — design review complete, PM + design decisions final (memo: scratchpad
`pm-materialize-decision.md`; §3.1/§3.3/§3.6/§2.4). Next action: step **docs** commit, then A–G.

---

## 9. Implementation notes — deviations from the spec

1. **Group-aware game auth mechanism (§2.4).** Core's Cerbos principal carries no `groupRoles`
   (`SecurityUtil` builds id + roles only), so importing `league_roles` into `game.yaml` would never
   match — and `string(R.attr.groupId) in P.attr.groupRoles` is not translatable by the query-plan
   adapters. Same behavior, different mechanism: `derived_roles_game.yaml` gains
   `game_group_member` / `game_group_admin` (`R.attr.game_group_id in P.attr.groupMemberIds /
   groupAdminIds`, guarded by `has()` + `size() > 0`). Core's `GamePermissionPrincipals` attaches
   the principal attrs via `core.service.GameGroupAccessLookup`, implemented by the leagues module
   (`LeaguePrincipalAttributeContributor`) — no core → league dependency. Plans become a plain
   `group_id IN (...)` in both the JPA and SQL attribute maps. Opted-in call sites: game
   read/list/update/start/end/finalize, team-instance create/add_user/remove_user, guest writes.
2. **Guest writes authorize as `update` on the game** (not `individual-participant.create` /
   `team-instance.add_user`): those rules include PUBLIC-game self-join branches that don't bind
   the added identity to the caller, so "mirroring" them would let anyone add named guests to
   PUBLIC games. Guests don't count toward `maxTeamSize`. Only `addGuestToTeamInstance` is
   exposed in GraphQL; `createGuestParticipant` is service-only (materializer).
3. **`GameDefaults.requireMatching` also rejects a null format** (`GameMetadataInput` reuses the
   update input, whose format is optional; every created game needs one). Applies to
   `createLeague` too. `toGameMetadataRequest()` / `participationType()` live on `GameDefaults`.
4. **Skip-date locking:** unlocked `findById` → Cerbos → `findByIdForUpdate` — the row lock is
   still the first lock taken, satisfying both §2.5 and §3.1.
5. **Member vs non-member denial** is decided by a second Cerbos `read` check on `game_series`
   (only on the denial path), keeping the policy the single source of truth.
6. **League may depend on `core :: factory`** so group game DTOs (`Group.games`, occurrences,
   the materialize response) carry `participationType` via `GameGraphQLDtoFactory`.
   (`Season.games` still converts without it — pre-existing, out of scope.)
7. **`GameSeriesNotFoundError.seriesId` is `ID!`**; V1 gains CHECKs for positive
   `duration_minutes` / `max_participants` (service-side `IllegalArgumentException` → BAD_REQUEST).
8. **INTERVAL=2 week parity follows RFC 5545 `WKST=MO`** (overturns §2.2's "anchors on dtstart's
   week and weekday"): with DTSTART-weekday blocks, `INTERVAL=2;BYDAY=MO,FR` from a Wednesday put
   Monday in the "off" calendar week, disagreeing with every standard RRULE client preview. The
   anchoring invariant (iterate from DTSTART; COUNT/UNTIL absolute) is unchanged; single-day
   rules are unaffected. Found in final review.
9. **Gradle caveat:** `cerbos/policies` is not a test-task input, so a policy-only change can be
   skipped as UP-TO-DATE — run `./gradlew test --rerun` after editing policies.