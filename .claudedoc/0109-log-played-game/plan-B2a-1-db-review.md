# B2a-1 plan: database review (plan-B2a-1.md, B2a-1a Tasks 1–9 and B2a-1b Tasks 10–15)

Reviewer seat: `.claude/agents/database-reviewer.md` (postgres-patterns, jpa-patterns). Worktree `playground-backend-b2a1` @ `57e35600`.
Read-only review. **Nothing was run**: no database, Gradle, Cerbos or EXPLAIN. Every planner, lock and Hibernate statement
below is reasoned from the code at `57e35600`, the PostgreSQL 18 and Hibernate 7.4 rules named in each item, and (for one
item) the `hibernate-core-7.4.15.Final` bytecode in the Gradle cache. Items that need a database to confirm say so.
Paths: `J:` = `src/main/java/com/wilton/playground/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`.

## Verdict

**Ready with changes.** The schema is right, the split point is safe at the database (1a's `game_logged_shape` really
does pin logged games to PRIVATE), the lock order holds, and the Cerbos plan mappings can neither leak a logged game
nor drop a planned one. One High item breaks the idempotency guarantee D8 is built for, and its planned test cannot see
it. Four Medium items are inputs the plan accepts that reach a new CHECK as an untyped error, a split-point fixture
break, and one invariant the plan cites as "by CHECK" that no CHECK enforces. Each has a small, local fix.

| Severity | Count |
|---|---|
| Critical | 0 |
| High | 1 |
| Medium | 4 |
| Low | 7 |

---

## Critical

None.

## High

### H1. A concurrent duplicate `logGame` with a new location fails on `location_address_uq`, not on `game_record_request_uidx`, so D8's catch rethrows it

- **Plan:** D5 step 5 ("location (`locationService.saveLocation`) … `gameRepository.saveAndFlush`"), D8, Task 4
  (`concurrentDuplicate_secondCallWaits_thenReturnsTheFirstGame`), Risk K4.
- **Evidence:**
  - `LocationServiceImpl.saveLocation` (`J:common/service/geo/impl/LocationServiceImpl.java:34-40`) is find-or-insert:
    `findByAddress(...)` and, if absent, `locationRepository.save(location)`. `Location` uses a pooled sequence
    (`Location.java:20-21`), so the INSERT is deferred to the next flush.
  - `location_address_uq` is a unique index on the address (`V1:97`).
  - D5 step 5 calls `saveLocation` before `saveAndFlush(game)`. That flush inserts the location first (persist order, and
    the game references it), then the game.
- **Failure scenario (READ COMMITTED, the double tap D8 exists for):** two `logGame` calls, same `requestId`, same new
  address. Both pass the replay lookup, both find no location, both persist one. The winner's flush inserts location and
  game. The loser's flush inserts its location first, which **waits on the winner's uncommitted index entry in
  `location_address_uq`**, never reaching the game insert. When the winner commits, the loser gets SQLSTATE 23505 on
  `location_address_uq`. D8's catch matches only `game_record_request_uidx`, so it rethrows: the second request gets a
  top-level INTERNAL error although the game was saved. Every log with a location the system has not seen before is
  exposed; logs without a location, or at a known address, behave as D8 says.
- **Why the plan does not catch it:** Task 4's holder inserts only a `game` row through `JdbcTemplate`, and the HTTP call
  carries no location, so the loser always blocks on the game index.
- **Change to the plan:**
  1. D5 step 5: `saveAndFlush` the game **without** a location, then `game.setLocation(locationService.saveLocation(...))`
     on the managed entity (a later `@DynamicUpdate` UPDATE of `location_id` only). The loser then blocks on
     `game_record_request_uidx` before it touches `location`, and D8 holds. Say in D5 why the order matters.
  2. Task 4: give both the holder and the HTTP call the same new location (the holder inserts the `location` row too,
     in the held transaction), so `concurrentDuplicate_secondCallWaits_thenReturnsTheFirstGame` fails on today's order.
     Required mutation for Task 4 (second one): move `saveLocation` back before `saveAndFlush` → that test fails.
  3. "Not in this pull request": the same find-or-insert race between two *different* users creating or logging games at
     the same new address at the same moment (pre-existing in `createGame`) still ends in a 23505; the cure is
     `INSERT … ON CONFLICT DO NOTHING` then a re-select in `LocationServiceImpl`, a separate PR.

## Medium

### M1. Fixed-offset time zones beyond UTC−12 / UTC+14 pass D4 and then violate `game_start_day_matches_date`

- **Plan:** D4 (`ZoneId.of(timeZone)` throws → `INVALID_TIME_ZONE`, otherwise accepted), D3
  `game_start_day_matches_date`, Task 2 tests.
- **Evidence:** `ZoneId.of` accepts any `ZoneOffset` form up to ±18:00: `"+18:00"`, `"-13:00"`, `"UTC+15"`,
  `"GMT-12:30"`. For a date-only log, `startDate = date.atStartOfDay(zone)` is `start_day 00:00Z − offset`; the CHECK
  allows `[−14 h, +12 h]`. Region IDs (`ZoneId.getAvailableZoneIds()`) stay inside that window for any date in the last two
  years (`Pacific/Kiritimati` +14, `Etc/GMT+12` −12); fixed offsets do not.
- **Failure scenario:** `start: { date: today, timeZone: "-13:00" }` → `start_date` is 13 h after UTC midnight →
  23514 at `saveAndFlush` → not the request index → rethrown → INTERNAL error. With `"+18:00"`, D4's "today in that zone"
  is also a day ahead of every real zone, so a date that is still tomorrow everywhere is accepted by D4 and only the
  CHECK stops it, with the same untyped error.
- **Change to the plan:** D4's first rule becomes "`timeZone` is not in `ZoneId.getAvailableZoneIds()`, or `ZoneId.of`
  throws → `INVALID_TIME_ZONE`" (browsers send IANA names, so nothing legitimate is lost). Task 2 gains
  `fixedOffsetZone_isInvalidTimeZone` (`"-13:00"`, `"+18:00"`) with the catch "an offset outside the CHECK window reaches
  the database". Alternatively keep fixed offsets and refuse when `zone.getRules().getOffset(startDate)` is outside
  `[-12:00, +14:00]`; either way the CHECK becomes unreachable from input.

### M2. A guest name of only non-ASCII whitespace passes the DTO rules, strips to empty and violates `guest_participant_display_name_len`

- **Plan:** D5 shape rules (`newGuestName` `@Size(max = 50) @Pattern(regexp = "(?s).*\\S.*")`), D6 ("`new GuestParticipant`
  with `displayName.strip()`"), D3 `guest_participant_display_name_len`.
- **Evidence:** without `UNICODE_CHARACTER_CLASS`, Java's `\s` is `[ \t\n\x0B\f\r]` only, so `\S` matches U+3000
  (ideographic space), U+2003, U+1680 and the separators U+001C–U+001F. `String.strip()` removes every
  `Character.isWhitespace` character, which includes all of those. D6 writes the guest directly, not through
  `GameParticipantServiceImpl.newGuest` (`:306-314`), whose `isBlank()` check is what protects the legacy path.
- **Failure scenario:** `newGuestName: "　"` → passes `@Size` and `@Pattern` → stored as `""` →
  `char_length('') = 0` → 23514 at flush → INTERNAL error instead of a typed refusal. A side `name` of `"　"` passes
  the same way; it has no CHECK, so it is stored blank (or unstripped, D5 does not say), which the client shows as a
  nameless team.
- **Change to the plan:** in D6 (and for side names in D5 step 8), strip first and refuse an empty result as
  `InvalidInputError` at `sides[i].players[j].newGuestName` / `sides[i].name` (a new code such as `NAME_BLANK`, or reuse
  `SIDE_EMPTY` for the side name), so the CHECK can only fire on a bug. Changing the regex to `(?sU)` is not enough on its
  own: U+001C–U+001F are `Character.isWhitespace` but not Unicode `White_Space`. Task 3 gains
  `guestNameOfIdeographicSpaces_isRefused_nothingSaved`.

### M3. 1b's `game_share_token_iff_logged` breaks every hand-inserted LOGGED row that 1a's tests create, and CHECK order changes which constraint they report

- **Plan:** Task 10 (adds the equivalence CHECK; its file list names only `GameRecordingSchemaTest`'s new cases), Task 1
  (`GameRecordingSchemaTest.insertGame` helper), Task 4 (`GameRecordingConcurrencyIntegrationTest` holder insert),
  Task 8 (`seed-b2a1.sql`), "Self-review notes … T10–T13 change reads only".
- **Evidence:**
  - Every LOGGED row written under 1a's schema has `share_token` NULL, which `(origin = 'LOGGED') = (share_token IS NOT
    NULL)` refuses.
  - PostgreSQL tests a row's CHECK constraints **in alphabetical order by name** (CREATE TABLE documentation, since 9.5)
    and reports the first failure. `game_share_token_iff_logged` sorts before `game_source_series_atomic`,
    `game_start_day_matches_date`, `game_start_day_recorded` and `game_unscored_is_recorded`.
- **Failure scenario:** after Task 10's V1 edit, Task 1's `startDay_14hBeforeAnd12hAfter_bothAccepted` fails (its LOGGED
  rows now violate the token CHECK), `startDay_15hBeforeUtcMidnight_violates_game_start_day_matches_date` reports
  `game_share_token_iff_logged` instead (if its helper writes LOGGED rows), and Task 4's holder insert fails, so
  `concurrentDuplicate_…` never blocks. The full suite catches it, but Task 10 is planned as schema-only and its RED/GREEN
  runs name none of these classes.
- **Dev and test data:** no 1a-era row can survive into 1b: V1 is edited in place, so Flyway's checksum validation
  (`validate-on-migrate` defaults to true; `application.yaml` sets only `baseline-on-migrate`) refuses to start the app
  until the database is recreated, and the integration tests load V1 from scratch. The plan states the reset in Task 9's
  PR text and inherits it in Task 15's ("as Task 9"); that is sufficient.
- **Change to the plan:** Task 10 Files gains `GameRecordingConcurrencyIntegrationTest` and the `insertGame` helper (LOGGED
  rows get a valid 22-character token, e.g. `ShareTokens.newToken()` or a fixed `'AAAAAAAAAAAAAAAAAAAAAA'`); Task 10 Step 4
  runs `GameRecordingSchemaTest` and `GameRecordingConcurrencyIntegrationTest`; Task 12's seed gives every logged row a
  token (it already says so). Add one sentence to D3: "constraints fire in name order; schema tests that expect one
  constraint must satisfy every constraint that sorts before it."

### M4. "A recorded game is standalone by CHECK" is not true: only LOGGED games are pinned, yet D13 and D14 rely on it for every recorded game

- **Plan:** DC7 ("A recorded game is standalone by CHECK"), D13 (owner or editor only, no admin lookup), D14 ("locked on
  every path where the flag can be false, because `false` implies recorded implies standalone"); design D-L12 line 227.
- **Evidence:** `game_logged_shape` binds `origin = 'LOGGED'` only. `game_unscored_is_recorded` gives
  `score_recorded = false ⇒ recorded`, but nothing gives `recorded ⇒ standalone`: a PLANNED row with a recording and a
  `group_id` passes every planned CHECK. Today only `logGame` writes a recording, so no row can break it in B2a-1; B3's
  `recordGameResult` refuses non-standalone games in Java only.
- **Failure scenario (B3 onwards):** any path that records a group or league game (a bug, or a later admin tool) produces
  a recorded game whose singles score update takes no game lock (D14 keys the lock on "standalone"), so the flag flip is
  back to metadata → game against `deleteGame`'s game → metadata, the deadlock DB-N1 closed; and D13 shuts out the group
  or league admins Cerbos lets update it.
- **Change to the plan:** D3 (1a) adds, after `game_league_or_group_not_both` (the columns exist only after the ALTERs):
  ```sql
  ALTER TABLE game ADD CONSTRAINT game_recorded_standalone CHECK (result_recorded_at IS NULL OR (
      league_id IS NULL AND group_id IS NULL AND source_series_id IS NULL));
  ```
  Every existing writer satisfies it (recording columns are NULL on every row today; `league_id` / `group_id` only ever
  become NULL through `ON DELETE SET NULL`, and `source_series_id` is `ON DELETE RESTRICT`). Task 1 gains
  `recordedPlannedGroupGame_violates_game_recorded_standalone`. DC7's wording then becomes true, and B3 inherits a DB
  guarantee instead of a Java one.

## Low

### L1. The rate-limit count reads every recorded game of the caller from the heap

- **Plan:** D9; §4 "Served by `game_record_request_uidx`"; Task 8 Step 5's expected plan.
- **Evidence:** the index is `(result_recorded_by_id, record_request_id)`, so `origin` and `result_recorded_at` are heap
  filters. Each `logGame` visits every logged row the caller has ever written (a heavy logger with 2,000 logs reads
  ~2,000 heap tuples, a few ms; the plan's expectation "rows proportional to user 1's recorded games" says exactly this).
- **Change (optional):** either state the linear growth in D9 and accept it, or make the index
  `… (result_recorded_by_id, record_request_id) INCLUDE (result_recorded_at, origin) WHERE result_recorded_by_id IS NOT NULL`
  (index-only scan, no heap), or add `CREATE INDEX game_recorded_by_at_idx ON game (result_recorded_by_id,
  result_recorded_at) WHERE result_recorded_by_id IS NOT NULL` (range scan, ≤ 20 entries). Keep any partial predicate on
  `result_recorded_by_id IS NOT NULL`, never on `origin = 'LOGGED'`: the derived query binds `origin` as a parameter, and a
  generic plan cannot prove `origin = $1` implies a literal predicate.

### L2. Task 8's feed EXPLAIN cannot show that the D15 clause does anything, and its pass rule compares across sessions

- **Plan:** Task 8 Step 5.
- **Evidence:** B1's dense viewer is user 1 with blocks `{900..904}` (`plan-B1-db-review.md`, Results table), and the seed
  makes **user 1** the recorder of the 30 logged games. The `result_recorded_by_id NOT IN (:blockedUserIds)` term then
  never removes a row for the measured viewer. "Within 10% of B1's measurement" compares against a number taken weeks
  ago in another container, which noise alone can break.
- **Change:** seed some logged games in viewer 1's feed (viewer on a side, owner unblocked) with recorders in
  `{900..904}`; run the feed page 1 **before and after** D15 in the same session and assert that the full-result
  difference is exactly those games; judge shape and JIT as B1's I2 rule does (cost under `jit_above_cost` or
  `Inlining false, Optimization false`), with time within 10% of the same-session "before". Add one
  `SET plan_cache_mode = force_generic_plan; PREPARE …` run each for the replay, the rate limit and (Task 12) the token
  lookup, since the app binds parameters and the partial indexes must still be chosen. *(Reasoned: a strict `=` or a
  non-empty `IN (…)` implies `IS NOT NULL` for a parameter too; one run settles it.)*

### L3. Two expected violations inside one `@DataJpaTest` method: the second statement fails with 25P02, not the constraint

- **Plan:** Task 1 `startDay_15hBeforeUtcMidnight_violates_game_start_day_matches_date() // and 13 h after: also
  violates`; Task 10 `token21Chars_or_withPlus_violates_game_share_token_format`.
- **Evidence:** `AbstractDataJpaTest` is `@DataJpaTest`, so each test is one transaction. After the first violation
  PostgreSQL aborts it; the second insert fails with "current transaction is aborted" (25P02), whose message does not
  name the constraint.
- **Change:** one violation per test method (split the two cases), or wrap each insert in a savepoint
  (`TransactionTemplate` with `PROPAGATION_NESTED`).

### L4. `isLinkScoped` should exclude the anonymous principal explicitly

- **Plan:** D22 `QueryGameRequest.isLinkScoped() = viewerUserId != null && userId != null`; D19 grants `link_access` to
  the `anonymous` role too.
- **Evidence:** `GameServiceImpl.getGames(QueryGameRequest, …)` sets `viewerUserId` from any non-null principal
  (`:289-293`). Over HTTP an anonymous `@AuthenticationPrincipal` is null, so today the anonymous case stays unscoped.
  But the anonymous principal is a real object with id `-1` (`SecurityUtil.getAnonymousUser`, `SecurityConstants.
  ANONYMOUS_USER_ID`), WebSocket anonymous operations carry it in the GraphQL context
  (`AuthenticationGraphQlInterceptor.java:74-77`), and `GameController.game` already normalises null to it (`:124-126`).
  Any path that hands it to `getGames` makes `isLinkScoped` true and maps `link_access` to `TRUE` for an anonymous
  caller, against D-L13 path 2 and `userIdList_anonymous_noLoggedGame` (which runs over HTTP). I found no such path today.
- **Change:** define link scope as `principal != null && !ANONYMOUS_USER_ID.equals(principal.id()) && userId != null`,
  computed once from the principal and used by both steps (as `GamePermissionPrincipals.java:56` and
  `UserPreferencesService.java:98` do), rather than from a field the service mutates on the request; and the same test for
  D22's `personScoped`.

### L5. `findMemberGameIds` needs an explicit empty-set guard

- **Plan:** D23 (native `… IN (:ids)` three times).
- **Evidence:** the id set is "DTOs with `origin = LOGGED`" minus the marked ones; it is empty on most pages (no logged
  game, or all marked). PostgreSQL rejects `IN ()`; do not rely on Hibernate's rendering of an empty list in a native
  query. `findViewerFollowingUsersForGames` guards the same case (`FollowingActivityFeedServiceImpl.java:173-175`).
- **Change:** D23: "no query when the candidate id set is empty" (as D24 already says for tokens), and a controller test
  `shareToken_noLoggedDtos_runsNoMembershipQuery`.

### L6. The D8 catch depends on Hibernate parsing the constraint name out of an English server message

- **Plan:** D8 (`getConstraintName()` equals `game_record_request_uidx`).
- **Evidence:** Hibernate 7.4.15's `PostgreSQLDialect` extracts the name from the message text with the template
  `constraint "…"` (bytecode, `hibernate-core-7.4.15.Final.jar`), not from the server's structured constraint field. A
  server with non-English `lc_messages` yields `null`, so every duplicate is rethrown. The Testcontainers and compose
  images default to English, so the tests pass. *(Could not verify the localised case without a database.)*
- **Change (optional):** in the predicate, fall back to `PSQLException.getServerErrorMessage().getConstraint()` from the
  cause chain, which is locale-independent; or state the English-locale assumption in D8.

### L7. A replay returns the game to its recorder even after they have lost access to it

- **Plan:** D5 step 2 ("present → return it, nothing else runs").
- **Evidence:** the replay row is found by `(recorder, requestId)` without a read check; the response DTO is then trusted
  by every nested field (R18). After an ownership transfer and removal as editor (both possible today, design R12), the
  former recorder can still read the PRIVATE game by replaying its request id.
- **Change (cheap):** run `isReadable(game, principal)` on the replayed game and answer as `game(id)` would if it fails;
  one test. Or accept it in "Not in this pull request" (the request id lives only in the recorder's client).

---

## Checked and found sound

- **DDL syntax and types (PostgreSQL 18).** All columns and CHECKs in D3 are valid inside `CREATE TABLE game` (add a comma
  after `fk_game_location`); `game_logged_shape` sits after the ALTERs that add its columns (`V1:1713-1722`);
  `playground_user` is created before `game`, so the new FK resolves. `start_day::timestamp AT TIME ZONE 'UTC'` does not
  depend on the session time zone. `TEXT`/`DATE`/`TIMESTAMPTZ`/`UUID`/`BOOLEAN` map to `@Enumerated(STRING)`, `LocalDate`,
  `Instant`, `UUID`, `boolean` under `ddl-auto: validate` as the existing columns do.
- **Every existing writer satisfies every new CHECK.** Recording columns are NULL and `score_recorded` TRUE on every
  existing path; the native test inserts all name their columns (`GameRepositoryTest`, `ArchiveRaceSupport`, and the
  other repository tests). Status writers from `COMPLETE` are finalize (D12), confirm-result and forfeit (league-only
  callers); visibility and stat mode are written only by `createGame` and `updateGame` (D12); start date by `startGame`
  (FSM refuses from `COMPLETE`), `updateGame` (D12) and the league reschedule. No JPQL or native bulk `UPDATE game` exists.
  Guest writers all strip and cap at 100 UTF-16 units (`newGuest`, `normalizeGuestName` `:488-503`), never more code
  points than `char_length` counts. A violation on any of them is a rollback, never silent corruption.
- **"PRIVATE only" in 1a is enforced at the database** (`game_logged_shape`), backed by D5/D12 in Java, so no
  intermediate `main` lets a stranger read a logged game; there are no pre-existing rows to conflict (schema reset).
- **`game_record_request_uidx`.** NULLs: `game_recording_atomic` makes `record_request_id` non-null whenever
  `result_recorded_by_id` is, so the index never holds a NULL request id; a deleted recorder's row leaves the partial
  index. It serves the replay, the rate limit and the `ON DELETE SET NULL` RI lookup (strict `=` implies the predicate).
- **Concurrent duplicates without a new location** (and after H1's reorder, with one): the loser waits on the index entry
  (bounded by `lock_timeout` 10 s), gets 23505 at `saveAndFlush`, the exception leaves the service so its transaction
  rolls back (no aborted-transaction reuse), and `findLoggedGame` runs in a new read-committed transaction that sees the
  winner's commit; if the winner rolled back the loser's insert proceeds. Every refusal is a `RuntimeException`
  (`InvalidInputException`, `RateLimitExceededException`, …) so a refusal after step 5 rolls everything back; the new
  `InvalidSportConfigException` must extend `RuntimeException` too.
- **Singles game lock (D14).** `updateIndividualParticipant(s)` already know the game ids before loading anything
  (`findGameIdsByIdIn`, `GameParticipantServiceImpl.java:582-583, 627`), and `lockParentsOf` loads no `Game`, so the lock
  is the first load and the managed instance is current. Lock order becomes parent → game → individual metadata, the same
  as the team paths (`:390-393, 443-446`), `deleteGame` and `updateGame`. Participant deletes never wait on `game`; stats
  saves take only FK `KEY SHARE`, compatible with `FOR NO KEY UPDATE`. No deadlock pair found with invitations, roster
  writes, score writes or archive (standalone games have no parent). The lock is now held across the Cerbos check, as the
  team paths already do.
- **`score_recorded` flip.** Monotonic (false only at insert, then only to true), so even a stale managed instance can
  only write `true`; `@DynamicUpdate` sends that column (plus auditing) only when it changes. No other score writer
  reaches a standalone game (`updateTeamAggregateScore` is league-only, `GameResultServiceImpl.java:213`).
- **Hibernate.** `origin` and `share_token` `updatable = false` plus `@DynamicUpdate` stop stale write-backs; no
  `Persistable` or assigned ids are involved (all sequences); `saveAndFlush` is placed where D-L11 wants it.
- **Derived query names** (`findByResultRecordedByIdAndRecordRequestId`, `countByResultRecordedByIdAndOriginAndResultRecordedAtAfter`)
  name plain `Game` properties, so no `_` is right; `RepositoryQueryNamingConventionsTest` checks "one property per piece".
- **Feed D15.** Appended with its parameter only for a non-empty set, used twice (Hibernate expands both); the
  `IS NULL OR NOT IN` form is a plain row filter, no subplan, no new JIT cost; the keyset is still appended after a
  top-level `WHERE`.
- **Cerbos plan-to-SQL (1b).** The only `game` read checks and plans are `GameServiceImpl.isReadable`,
  `GameCapabilityServiceImpl.buildChecks`, the `games` SQL map, `GameServiceImpl`'s JPA map and
  `AbstractStatisticService.executeWithGameVisibility` (grep of `planResources` and `gameReadContext`); the plan updates
  all five, and no other policy references `game_visibility` for `read`. Resulting predicates:
  `visibility <> 'PRIVATE' AND (origin <> 'LOGGED' OR FALSE)` everywhere except a signed-in `userId` list (`OR TRUE`, then
  restricted by the participation clause and the B1 history guard) and the explicit id grants. PostgreSQL folds the
  constant. `origin` and `visibility` are `NOT NULL`, so `<>` has no NULL gap. Planned rows are never dropped; members
  still pass through the unchanged derived-role branch. The unknown-attribute throw and the eq/TRUE-only mappings fail
  closed.
- **Token.** 16 random bytes → 22 base64url characters match the format CHECK (`-` last in the bracket is literal; `$` is
  end of string in a non-newline-sensitive ARE); `MessageDigest.isEqual` over US-ASCII cannot false-match (a non-ASCII
  character becomes `?`, which no stored token contains). The equivalence CHECK keeps tokens off planned games.
- **1b lookups.** `share_token IN (:tokens)` uses `game_share_token_uidx`; `findMemberGameIds` uses
  `game_member_game_user_uq`, `team_instance_game_name_id_idx` + `team_instance_members_pkey` and
  `individual_participant_game_user_uq` (names verified in V1); `findShareTokenRowsByIdIn` uses the primary key. No N+1
  in the new batch resolvers.
- **Split point.** 1b cannot meet a 1a-era row: Flyway refuses the edited V1 against an old dev database, and tests load
  V1 fresh (M3 covers the fixtures).
