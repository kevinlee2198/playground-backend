# 0109 Log a played game — database review of the design

Reviewer seat: `database-reviewer` (PostgreSQL 18, Hibernate 7, Spring `@Transactional`, READ COMMITTED, `lock_timeout` 10 s, Flyway V1 edited in place).
Design: `.claudedoc/0109-log-played-game/design.md` (Draft). Code: backend `main` @ `3ca93075`. Paths: `J:` = `src/main/java/com/wilton/playground/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`.
Scope: §4 data model, the queries implied by §3, §6 transactions and locks, and the schema side of §10. Read-only review: no database, Gradle or EXPLAIN was run, so every plan statement below is reasoned from the SQL and the indexes and is marked as such where it matters.

Severity: **Critical** (data loss, a security hole, or a query that cannot work), **Important** (an integrity gap, a deadlock, or a query that will not perform as the design claims; fix before the PR that introduces it), **Minor** (cheap hardening or wording; take it or leave it).

---

## What I checked and found sound

| Area | Result | Evidence |
|---|---|---|
| V1-in-place rule | Confirmed: "always add changes to the V1 flyway", nothing deployed. The design follows it (§4 line 165) | `CLAUDE.md:99` |
| Existing rows after a reset | Every new `game` column is nullable or defaulted, so the test fixtures that insert `game` rows natively (`GameRepositoryTest.java:177, 204, 236`, `ArchiveRaceSupport.java:53`) satisfy all four new CHECKs (`origin` defaults to `PLANNED`; the recording columns are all NULL). There is no seed SQL. No existing `guest_participant` row is inserted by SQL in tests | grep of `src/test` |
| Types | `TIMESTAMPTZ`, `DATE`, `UUID`, `BIGINT`, `TEXT` + CHECK: all correct for their use | §4 lines 169-173 |
| `game_recording_atomic` | Correct. It allows `(recorded_at, request_id)` with `recorded_by` NULL, which is exactly the post-`SET NULL` state | §4 lines 176-178 |
| `game_logged_is_recorded`, `game_start_day_recorded` | Correct, and they hold for every write path: only `logGame`, `recordGameResult` and the new `updateGame(start)` set either column; `startGame`/`endGame` cannot run on `COMPLETE`; the league reschedule only touches league games, which can never be recorded | `J:common/shared/GameStatus.java`; `J:league/competition/service/impl/LeagueScheduleServiceImpl.java:228` |
| Uniqueness and NULLs in `game_record_request_uidx` | Correct. NULLs are distinct, so every planned game's `(NULL, NULL)` and a deleted recorder's `(NULL, uuid)` never conflict | §4 line 187 |
| Idempotency of `logGame` | Enforced by the unique index, not only by the read. A concurrent second insert waits on the first transaction's index entry (bounded by `lock_timeout`), then fails with a unique violation; if the first rolls back, the second succeeds. See DB-M1 for the handling details | §3 D-L11 line 158 |
| Idempotency of `recordGameResult` | Enforced by the game row lock plus the replay check on the locked row; a second call with another request id is refused by the FSM (`COMPLETE`). Sound | §6 line 489 |
| `start_day` and time zones | `LocalDate` ↔ `DATE` crosses JDBC without a zone shift; `date.atStartOfDay(zone)` handles DST gaps; the zone is needed only to validate and to derive the instant, so not storing it is right. Keyset cursors on `start_date` keep their meaning: date-only games share an instant per day and zone, and the `id` tie-breaker keeps the order total (`J:core/service/impl/GameServiceImpl.java:351-356`). No calendar feed includes standalone games (`J:league/ical/service/impl/IcalFeedServiceImpl.java:156, 191` are league/group only) | §3 D-L2 |
| Discover exclusion | No index needed, as the design says: `origin = 'PLANNED'` is an unselective heap filter on a plan already driven by status/date/Cerbos | §3 D-L4 line 92; `J:core/service/impl/GameQueryBuilder.java:39-122` |
| `awaitingResult` with keyset pagination | No bad interaction. The cutoff moves between page requests, but for Upcoming (`start_date ASC`) the games that cross the 3-hour line sit before the cursor; nothing is duplicated and no later row is skipped. With `gameStatus: SCHEDULED` the predicate is an equality plus a range on `game_status_start_date_idx` (`V1:121`). See DB-M2 for how to write it | §3 D-L8 line 137 |
| `game_tag`, `game_self_removal` | Keys, FKs and ON DELETE are right: both cascade with the game and with the user; `tagged_by_id` sets NULL. Both FKs to users are indexed. The partial `game_tag_tagged_by_idx` serves the RI `SET NULL` lookup (a strict `=` implies `IS NOT NULL`). Recorded is terminal (`COMPLETE` with finalize refused), so neither table ever needs cleaning on a status change | §4 lines 197-216 |
| Guests: model, XOR, claim path | `guest_participant` is already an identity attached by id. No uniqueness by name is the right call: two different people may share a name, and a name-unique constraint would force a merge-by-name that O3 forbids. Singles use `individual_participant.guest_participant_id` with the existing XOR CHECK (`V1:410-413`) and `individual_participant_game_guest_uq` (`V1:423-425`). A later claim can swap an attachment for the account per game (team: delete `team_instance_guests` row, insert `team_instance_members`; singles: set `user_id`, clear `guest_participant_id`, still XOR-valid) with no guessing. Deleting a game or a team removes only the attachment (`V1:395, 416` cascade the join rows, never the guest), which is what reuse needs | §3 D-L6 |
| Block check | `blockedAmong` as one query is served by `user_block_blocker_blocked_ux` and `user_block_blocked_id_idx` (`V1:325-326`) via a BitmapOr | §4 line 231 |
| Derived names | `deleteByGame_IdAndUser_IdIn` is right: `AbstractStatistic.game` and `.user` are relations (`J:statistic/domain/AbstractStatistic.java:23-31`). `findById_GameIdAndId_UserId` on an `@EmbeddedId id(gameId, userId)` of plain fields is right (`CLAUDE.md:69`: an embedded id is a step) | §3 D-L7 line 124; §4 line 236 |
| Privacy guard (B1) | `games(userId)` is a Java-side guard before the query, so no plan changes. The feed side needs `LEFT JOIN user_preferences` with `COALESCE(show_game_history, true)`: a user can have no row, and the column defaults TRUE (`V1:337`); `user_preferences_user_uq` (`V1:344`) serves it | §3 D-L10 |
| Invitation withdrawal statement | `UPDATE game_invitation … WHERE game_id = ? AND status = 'PENDING'` is served by `game_invitation_game_status_idx` (`V1:165`); `CANCELLED` exists in `J:core/domain/GameInvitationStatus.java` | §6 line 489 |
| Lock order of `recordGameResult` and `cancelGame` | parent → game → team_instance → members/guests → stats → tag/self-removal → invitations. It matches the documented order (`J:core/repository/GameRepository.java:43-44`) and the cancel paths, which lock games (singly or in id order) before touching invitations (`J:core/service/impl/GameLifecycleServiceImpl.java:196, 228`) | §6 |
| `logGame` transaction | Takes no row locks; the inserts take only `FOR KEY SHARE` on referenced users and guests, which no writer blocks. The Cerbos call inside it holds nothing that others wait on | §6 line 487 |

---

## Critical

None.

## Important

### DB-I1 — The feed expression index cannot serve the feed query as written; the query needs a rewrite, and B1 and B4 both edit it.

- **Design:** §3 D-L9 line 144; §4 lines 189-191 and 227; §12 R2 (line 615); §10 B1 and B4 rows (lines 584, 589).
- **Evidence:** `J:core/service/impl/FollowingActivityFeedServiceImpl.java:38-77`.
  - The only correlation to `g` sits inside `LEFT JOIN … ON` clauses (`ti.game_id = g.id`, `ip.game_id = g.id`, lines 45-46). PostgreSQL turns an `EXISTS` into a semi-join only when the outer reference is in the subquery's `WHERE`; one inside the join tree keeps it a correlated SubPlan, run once per `game` row *(reasoned from the planner's pull-up rule; to be confirmed by EXPLAIN)*.
  - Each SubPlan run starts from `playground_user u` under `u.id = :userId OR EXISTS (follow …)`. The `OR` with a sub-select cannot use the user PK, so each probe enumerates users and their memberships. The cost is roughly games × users today, whatever the ordering index.
  - The keyset condition is OR-expanded (`J:common/repository/keyset/KeysetConditionBuilder.java:210-286`: `a < :a OR (a = :a AND id < :id)`). An ordered index scan can only filter it, not start from it.
  - `SELECT DISTINCT` is redundant: the outer `FROM` is `game g` alone and every filter is an `EXISTS`, so rows are already unique. `GameQueryBuilder` dropped it for the same reason (`J:core/service/impl/GameQueryBuilder.java:124-128`).
- **Why it matters:** the index would at best let a dense feed stop early. A sparse feed (a viewer who follows nobody active) still walks every game and runs the expensive SubPlan on each. R2's "ship it only if EXPLAIN uses it" cannot pass or fail meaningfully on the current text. B1 adds the `show_game_history` condition to the same subquery, so whichever PR lands first fixes its shape.
- **Change:**
  1. In **B1** (it edits this subquery first), rewrite the participation test to be game-driven, with `g` correlated in `WHERE`:
     ```sql
     WHERE (
       EXISTS (SELECT 1 FROM team_instance ti
               JOIN team_instance_members tim ON tim.team_instance_id = ti.id
               WHERE ti.game_id = g.id AND tim.user_id IN (SELECT :userId UNION ALL <followed_visible>))
       OR EXISTS (SELECT 1 FROM individual_participant ip
                  WHERE ip.game_id = g.id AND ip.user_id IN (SELECT :userId UNION ALL <followed_visible>))
     ) AND (<the PRIVATE check, unchanged>)
     -- <followed_visible> = SELECT f.following_id FROM follow f
     --   LEFT JOIN user_preferences up ON up.user_id = f.following_id
     --   WHERE f.follower_id = :userId AND COALESCE(up.show_game_history, true)
     ```
     Each probe is then a few index lookups: `team_instance_game_name_id_idx` (`V1:372`), the `team_instance_members` PK (`V1:379`), `individual_participant_game_id_idx` (`V1:419`), `follow_follower_following_ux` (`V1:293`) and `user_preferences_user_uq`. Drop `DISTINCT`.
  2. In **B4**, order by `COALESCE(g.result_recorded_at, g.start_date) DESC, g.id DESC`, with the same expression and argument order as the index. Make the keyset a row comparison, `(COALESCE(g.result_recorded_at, g.start_date), g.id) < (:feedAt, :id)`, so it becomes an index condition. That is either one hand-written condition for this query, or a row-comparison mode in `KeysetConditionBuilder` for same-direction, non-null columns. Declare the column non-nullable in `KeysetConfig` so no `OR … IS NULL` branch is added. An ascending index `(COALESCE(result_recorded_at, start_date), id)` serves the same scan backwards; either direction is fine.
  3. **EXPLAIN evidence the B4 PR must attach** (`EXPLAIN (ANALYZE, BUFFERS)`, seeded with at least ~10k games, ~1k users and a realistic follow graph):
     - (a) first page, dense viewer: `Limit` over `Index Scan [Backward] using game_feed_order_idx` with the two EXISTS as semi-join or SubPlan filters, and buffers proportional to the page, not to the table;
     - (b) the same with a cursor: the row comparison appears as `Index Cond`, not `Filter`;
     - (c) sparse viewer (follows one inactive user): the plan, with its time stated. A seq scan + sort is acceptable here if the planner picks it;
     - (d) the B1 query before and after the rewrite on the same data.

     If (a) or (b) do not use the index, drop it as R2 says.

### DB-I2 — The in-transaction stats delete does not close the race with a concurrent stats save; a removed player can be left with stats.

- **Design:** §3 D-L7 line 124-125 ("in-transaction hook, not an event: a failed async delete would leave stats that no one can edit"), line 131 (locking).
- **Evidence:** the stats save reads participation and existing rows without any game lock. It takes only the parent share lock (`J:statistic/service/impl/AbstractStatisticService.java:176-206`); `GameRepository.java:31-33` lists the statistic writers as a known exception to the game lock.
- **Scenario (READ COMMITTED):**
  1. S (a tagged player saving their own stats) checks `areUsersInGame`: still on the team.
  2. R (their self-removal, or the organizer's) holds the game lock, deletes the membership and runs the hook. The hook's `DELETE` sees no stats row, because S has not inserted yet. R commits.
  3. S inserts its stats row and commits.

  The removed player now has stats on a game they are not on, which nobody can edit (saving requires participation, F13). That is the exact state the design chose the in-transaction hook to avoid. No deadlock is possible: S never waits on R's locks (its FK `KEY SHARE` on `game` is compatible with `FOR NO KEY UPDATE`).
- **Change:** in `convertSaveRequestsToEntities`, after `lockParentsOf` and **before** `getGamesAndValidateType` loads any `Game`, lock the batch's games in id order:
  - add a `FOR SHARE` variant, `@Lock(PESSIMISTIC_READ) findWithShareLockByIdInOrderByIdAsc`. It conflicts with the roster writers' `FOR NO KEY UPDATE` but not with other stats saves.
  - Then R and S serialize on the game row and S's participation check sees R's commit.
  - Order: parent → game → stats rows, the same as R's. Add the statistic writers to the lock-order note in `GameRepository.java:24-44` and remove them from its exceptions list.
  - If the owner wants the smallest blast radius, apply it only when a game is recorded; the lock still has to come before the load.

### DB-I3 — B2b's game-row lock on every roster path creates a deadlock with group RSVP paths.

- **Design:** §3 D-L7 line 131 ("Every add/remove path locks the game row (`findWithLockById`, after the parent lock, before the team row)"); §10 B2b.
- **Evidence:**
  - The RSVP write paths lock `game_series`, then the `occurrence_rsvp` rows (`J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java:160-162, 185-186, 213-220`). Under those locks they call the core roster writers: `deleteIndividualParticipant`, `createIndividualParticipant`, `createGuestParticipant` and `removeFromTeams` (`:440-478`). Today none of these lock the game (`J:core/service/impl/GameParticipantServiceImpl.java:186-211, 699-732, 985-1008`). After B2b they would, so the order becomes rsvp rows → game.
  - `deleteGame` locks the game, then deletes it (`J:core/service/impl/GameServiceImpl.java:465-486`). The FK actions then update `occurrence_rsvp` rows: `resolved_to_game_id … ON DELETE SET NULL` (`V1:1553`), and `promoted_guest_participant_id … ON DELETE SET NULL` (`V1:1559`) as the JPA cascade removes the individual participants. So that order is game → rsvp rows.
  - The two orders are opposite. Deleting a materialized group game while a member withdraws or is promoted is a deadlock, which PostgreSQL resolves by aborting one of them.
- **Why only now:** the lock exists to serialize self-removal against re-add on *recorded* games, and recorded games are always standalone (`NOT_STANDALONE`, §6 line 489). Group and league games gain nothing from it.
- **Change:** in B2b, take the game lock on the roster paths only when the game is standalone. `findParentsByIdIn` (`J:core/repository/GameRepository.java:68-69`) is already read for the parent lock, and `league_id`/`group_id` are written only at insert. Say so in D-L7 line 131 and in the `GameRepository` lock note. If the owner prefers the universal lock, `deleteGame` must lock the game's `occurrence_rsvp` rows first, and that is a larger change.

### DB-I4 — "Pending invitations withdrawn" is not enforced against a concurrent send or accept; a recorded or cancelled game can keep a live invitation.

- **Design:** §6 lines 489, 491; §5 `recordGameResult` doc (line 449); §12 R3 (line 616), which accepts only the accept-side overwrite.
- **Evidence:**
  - `sendInvitation`/`sendInvitations` read `game_status` from an **unlocked** `findById` (`J:core/service/impl/GameInvitationServiceImpl.java:92-114, 119-140`), then insert or re-open the invitation row (`:183-207`).
  - The withdrawal is one `UPDATE … WHERE status = 'PENDING'`. Under READ COMMITTED it cannot see a row inserted by a transaction that commits after the statement starts.
  - `acceptInvitation` checks `PENDING` on an unlocked read and writes back the full row (`:215-224, 243`). `GameInvitation` has no `@Version` and no `@DynamicUpdate`.
- **Scenarios:**
  - (1) A send reads `SCHEDULED`, `recordGameResult` withdraws and commits, then the send inserts `PENDING`. A `COMPLETE` recorded game now has a pending invitation, which can be accepted, and accepting grants PRIVATE read access and a My Games entry (`GameQueryBuilder.java:96-99`).
  - (2) R3's accept overwrite.
  - Both also apply to the new cancel withdrawal (line 491).
- **Change (both small, no schema):**
  - (a) `sendInvitation(s)`: take `gameRepository.findWithLockById(gameId)` right after `lockParentsOf`, in place of the plain `findById`. The order is parent → game → invitation, the same as record and cancel, so there is no deadlock.
  - (b) `acceptInvitation`: make the write conditional. Either add a `@Modifying` `update GameInvitation i set i.status = ACCEPTED, i.acceptedDate = :now where i.id = :id and i.status = PENDING` and treat 0 rows as not found, or add `@Version` to `GameInvitation` (`version BIGINT NOT NULL DEFAULT 0` in V1).
  - Then R3's second residual can be removed instead of accepted.

### DB-I5 — The guest-name CHECK (≤ 50) breaks group materialization, which creates guests from RSVP names of up to 100 characters.

- **Design:** §3 D-L6 line 102 ("1–50 characters (DB CHECK)"); §4 line 194; §10 B2a.
- **Evidence:**
  - `MAX_GUEST_NAME_LENGTH = 100` and `normalizeGuestName` accept 1-100 (`J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java:69, 527-541`).
  - Those names become `guest_participant` rows at materialization (`J:league/casual/service/impl/GameFromSeriesServiceImpl.java:181`, inside its `@Transactional`) and at waitlist promotion (`OccurrenceRsvpServiceImpl.java:475`).
- **Why it matters:** after B2a, one RSVP with a 51-100 character guest name makes `guest_participant_display_name_len` fail, and the whole occurrence's materialization or the withdrawal that promotes rolls back.
- **Second effect of the redefinition at line 102** ("`added_by_user_id` is the owner of the guest list entry"): these RSVP guests are owned by the RSVPing member and are created fresh per occurrence. A weekly regular who brings a friend accumulates one "Sam" per week in `me.guests`, each with `gameCount` 1. That contradicts line 104's "per-owner row counts are small" and P6's reuse intent.
- **Change:**
  - In B2a, either lower `MAX_GUEST_NAME_LENGTH` to 50 and add the same CHECK to `occurrence_rsvp.guest_name` (`V1:1552`), so the two can never drift, or set the guest CHECK to the larger bound and keep 50 as the API `@Size` for the new inputs. Prefer the first.
  - Decide, and write in D-L6, whether RSVP-created guests appear in suggestions. If not, the smallest change is to filter suggestions to guests with at least one attachment on a standalone game, since no new column is needed: `EXISTS` over the two attachment tables joined to `game` with `group_id IS NULL`.

### DB-I6 — A reusable guest can be attached to both sides of a team game; neither the schema nor the admission step stops it.

- **Design:** §3 D-L7 step 2 (line 114: "One person, one side … refused if already on another side", written for accounts); §5 `GamePlayerInput` and `GuestInput` (lines 257-264, 409); §10 B2c.
- **Evidence:**
  - `team_instance_guests` is keyed `(team_instance_id, guest_participant_id)` (`V1:391`), which is unique per team, not per game.
  - Today `addGuestToTeamInstance` always creates a new guest row (`J:core/service/impl/GameParticipantServiceImpl.java:268`), so the gap is unreachable. Reuse by `guestId` makes it reachable.
  - That path locks only the team row (`:259-262`), so two concurrent adds of the same `guestId` to the two teams of one game both pass any read check. B2c depends only on B2a, so it can ship before B2b's game lock.
  - Singles are already safe (`individual_participant_game_guest_uq`, `V1:423-425`).
- **Change:**
  - Extend `DUPLICATE_PLAYER` to guest ids: in `logGame`/`recordGameResult` input validation (the same `guestId` twice across sides), and in B2c's `addGuestToTeamInstance(guest: {guestId})` with a read of the game's other teams' guests.
  - Run that read under the game lock. Either make B2c take the standalone game lock itself (DB-I3), or make B2c depend on B2b.
  - A DB guarantee would need `game_id` on `team_instance_guests` with a composite FK to `team_instance(id, game_id)`. That is a heavier change than this case justifies, and accounts rely on the same service-plus-lock rule anyway.

## Minor

### DB-M1 — Idempotency handling: narrow the catch, decide the race at the first statement, replay before the rate limit.

- **Design:** §3 D-L11 line 158; §6 line 487 (order "rate limit → idempotency lookup").
- **Change:**
  1. Catch only a violation of `game_record_request_uidx`: check `ConstraintViolationException.getConstraintName()` on the cause. Rethrow everything else (for example `individual_participant_game_user_uq` from a duplicate that slipped validation), and rethrow when the re-read finds nothing.
  2. For `recordGameResult`, return the re-read game only if its id is the input `gameId`. The unique index also fires when a client reuses one request id for two games; without the check it would answer with the other game. Otherwise return `InvalidInputError`.
  3. `saveAndFlush` the `game` row right after the replay lookup, so a concurrent duplicate waits or fails before `applySides` does any work. With the pooled `game_seq` (`J:core/domain/Game.java:46-47`) the insert is otherwise deferred to the next auto-flush or to commit.
  4. Run the replay lookup **before** the rate limit. The existing limiter refuses at `count >= max` (`LinkSubmissionRateLimiterImpl.checkRateLimit`). A lost response on the 20th game would otherwise replay as `RateLimitedError` instead of returning the saved game.
  5. The rate-limit count is unlocked, so concurrent calls can exceed it by a few. That is fine for an engineering default; say so.

### DB-M2 — Write the `awaitingResult` predicate with the column bare and one cutoff per request.

- **Design:** §3 D-L8 line 135 (`start_date + 3 h ≤ now()`), §4 line 226.
- **Problem:** `start_date + interval '3 hours' <= now()` puts an expression on the column, so `game_status_start_date_idx` cannot range-scan it. The §4 table's `start_date > :cutoff` form is the right one. Computing the label (`Game.awaitingResult`) and the filter from two clocks can disagree at the boundary.
- **Change:**
  - State the SQL: `true` → `g.game_status = 'SCHEDULED' AND g.start_date <= :awaitingCutoff`; `false` → `(g.game_status <> 'SCHEDULED' OR g.start_date > :awaitingCutoff)`.
  - Compute `:awaitingCutoff = now − 3 h` once in Java per request, and pass the same instant to the field resolver.
  - The test at 2h59/3h01 then pins both.

### DB-M3 — Add the invariant CHECKs the design already relies on, and bind `start_date` to `start_day`.

- **Design:** §4 lines 174-182; D-L1 line 60 ("a recorded game can never be finalized"); D-L3 line 83; D-L5 line 96; D-L2 line 75.
- **Change (B2a, all hold for every valid row today):**
  ```sql
  CONSTRAINT game_recorded_is_complete   CHECK (result_recorded_at IS NULL OR game_status = 'COMPLETE'),
  CONSTRAINT game_recorded_self_report   CHECK (result_recorded_at IS NULL OR stat_entry_mode = 'SELF_REPORT'),
  CONSTRAINT game_logged_shape           CHECK (origin = 'PLANNED' OR (visibility IN ('PUBLIC','PRIVATE')
                                            AND league_id IS NULL AND group_id IS NULL AND source_series_id IS NULL)),
  -- start_date is the start of start_day in some zone (UTC-12 .. UTC+14)
  CONSTRAINT game_start_day_matches_date CHECK (start_day IS NULL OR start_date BETWEEN
        (start_day::timestamp AT TIME ZONE 'UTC') - interval '14 hours'
    AND (start_day::timestamp AT TIME ZONE 'UTC') + interval '12 hours')
  ```
  - `league_id`/`group_id` are added by `ALTER TABLE` at `V1:1713-1716`, so the third CHECK goes after them.
  - The first CHECK turns "never finalized" into a guarantee that league finalization code or a future path cannot break silently. The last one catches an edit that changes the time without clearing `start_day`.
  - JPA: initialize `private GameOrigin origin = GameOrigin.PLANNED;` in `Game`. Hibernate inserts every mapped column, so the DB default never applies to entity inserts; `statEntryMode` follows the same pattern (`J:core/domain/Game.java:76-79`).

### DB-M4 — `game_record_request_uidx` can be partial; the design's reason for not making it partial is wrong.

- **Design:** §4 lines 184-187 ("Not partial: the FK's SET NULL lookup … must be able to use it").
- **Problem:** the RI action query is `… WHERE $1 = result_recorded_by_id`. A strict `=` implies `result_recorded_by_id IS NOT NULL`, so the planner can use a partial index with that predicate, just as the design relies on for `game_tag_tagged_by_idx` (line 207).
- **Change:** `CREATE UNIQUE INDEX game_record_request_uidx ON game (result_recorded_by_id, record_request_id) WHERE result_recorded_by_id IS NOT NULL;` keeps every planned game out of the index, and still serves the replay lookup, the rate-limit count and the FK. Correct the comment either way. (The app has no user-deletion path today, so the FK action is theoretical.)

### DB-M5 — Specify the guest-suggestions query: one aggregate per page, bounded, with prefix matching that needs no escaping.

- **Design:** §3 D-L6 line 104; §4 lines 228-229; §5 `CurrentUser.guests` (line 369).
- **Change:**
  - `first` capped (e.g. ≤ 50, default 10).
  - Prefix test `starts_with(lower(gp.display_name), lower(:search))`: it is available since PG 11 and needs no `%`/`_` escaping, unlike `LIKE :prefix`.
  - Keyset `(lower(gp.display_name), gp.id) > (:name, :id)`.
  - `gameCount` from one grouped query over the page's ids, never one query per edge:
    ```sql
    SELECT guest_id, count(DISTINCT game_id) FROM (
      SELECT tig.guest_participant_id AS guest_id, ti.game_id FROM team_instance_guests tig
        JOIN team_instance ti ON ti.id = tig.team_instance_id WHERE tig.guest_participant_id IN (:ids)
      UNION ALL
      SELECT ip.guest_participant_id, ip.game_id FROM individual_participant ip WHERE ip.guest_participant_id IN (:ids)
    ) x GROUP BY guest_id
    ```
    It is served by `V1:397` and `V1:428-429`. Given DB-I5's RSVP rows, replace `guest_participant_added_by_idx` (`V1:80`) with `(added_by_user_id, lower(display_name), id)`. That serves the FK, the order and the keyset without a sort.

### DB-M6 — Build the feed cursor from the projection, not from the reloaded entity.

- **Design:** §3 D-L9 line 144 ("`Game` gets a derived `getFeedAt()`").
- **Evidence:** the cursor is extracted from the `Game` reloaded by a second query (`J:core/service/impl/FollowingActivityFeedServiceImpl.java:149-167`).
- **Problem:** `recordGameResult` moves a game's key from `start_date` (in the past) to now. If it commits between the two queries, the cursor no longer matches the row's position, and the next page skips or repeats rows.
- **Change:** add `feedAt` to `FeedGameResult`, extract the cursor from the projection by id, and drop `getFeedAt()` and `FEED_KEYSET_GAME`.

### DB-M7 — Batch the admission reads and say how the stats delete runs.

- **Design:** §3 D-L7 steps 2-3 (lines 114-115), line 124; §4 line 230.
- **Change:**
  - The one-side and self-removal checks are one query each per add batch (`… WHERE game_id = :g AND user_id IN (:ids)`; `TeamInstanceRepository.findUserIdsInGame`, `J:core/repository/TeamInstanceRepository.java:37-44`, already exists for accounts), not one per account. A 2 × 50 log is otherwise up to 100 round trips.
  - A derived `deleteBy…` loads and removes rows one by one across up to ten stats tables. That is acceptable at ≤ 100 players, but state it, or use one `@Modifying` JPQL delete per table.

### DB-M8 — C1's "remove guests" has no write path, and the path must delete only the attachment.

- **Design:** §10 B2c (line 587), §5 lines 407-415 (only adds); requirements C1.
- **Evidence:** no mutation removes a guest from a team today: the roster replacement takes `userIds` only (`J:core/service/impl/GameParticipantServiceImpl.java:582-591`), and there is no `removeGuest` anywhere in `src/main`.
- **Change:** add `removeGuestFromTeamInstance` (singles already have `deleteIndividualParticipant`), deleting the `team_instance_guests` row under the game lock. Never delete `guest_participant`, which is now shared across games and is the future claim target.

---

## Flagged, pre-existing (no action in this feature)

- A user delete would cascade the user's guests (`V1:77-78`) out of every game they were attached to, including singles sides and their scores. `tennis_set_score`/`pickleball_game_score` reference the individual metadata without `ON DELETE` (`V1:860, 924`), so such a delete would fail outright. There is no user-deletion path today; reuse widens the blast radius when one is built.
- `games` keyset uses `start_date` in the chosen direction and `id` always ascending (`J:core/service/impl/GameServiceImpl.java:341-356`), so a `start_date DESC` list cannot be served by one index scan. Unchanged by this design.
- Date-only games sort at the start of their day *in the logger's zone*. A profile viewed in another zone can show a "Nov 28" date-only game below a "Nov 27, 8 pm" timed one. The design accepts this (D-L2 line 77, A2); noted so the client copy does not promise strict day order.

## §10 schema split, as reviewed

- **B0, B1, B3:** no schema change. B1 should carry DB-I1's feed rewrite. B3 carries DB-I4(a) only if it was not taken earlier; it is needed as soon as withdrawal exists (B3 for record, and for cancel).
- **B2a:** the `game` columns, `game_record_request_uidx`, the guest CHECK aligned per DB-I5, and DB-M3's CHECKs. It is independently mergeable after a dev DB reset.
- **B2b:** the two tables; the standalone-only game lock (DB-I3); the stats-save lock (DB-I2).
- **B2c:** must not attach reused team guests without the game lock (DB-I6).
- **B4:** the index plus the ordering, the row-comparison keyset and the EXPLAIN evidence (DB-I1).

## Verdict

**Approve with changes.** The model is sound: origin plus the recording columns, `start_day`, the reusable guests and the two record tables. The schema needs only alignment and a few cheap CHECKs. Fix the six Important items in the design before the PR that each one belongs to:
- the feed query shape (DB-I1);
- the stats-save race (DB-I2);
- the lock-graph change for group games (DB-I3);
- the invitation send/accept races (DB-I4);
- the RSVP guest-name length (DB-I5);
- guests on both sides (DB-I6).

---

## Re-review of the revision (2026-11-29)

Scope: design revision 2 (same path), §3, §4, §6, §10 and §15, read against V1, the entities and the code paths they depend on. As before, read-only: nothing was run.

### First-round findings

| Id | Status | Where, and what I checked |
|---|---|---|
| DB-I1 | **Fixed** | D-L10 (b): game-driven EXISTS with `g` correlated in `WHERE`, `DISTINCT` dropped. D-L9: row-comparison keyset, cursor from the projection. §10: plans (a)–(c) in B4, (d) in B1. One caveat on the evidence: DB-N6 |
| DB-I2 | **Fixed** | D-L7 "Stats save versus removal": `FOR SHARE` in id order, after `lockParentsOf`, before `getGamesAndValidateType`. No caller outside the statistic module invokes the save (grep), and the save never writes `game`, so no transaction can hold the share lock and then ask for an update lock on the same game. Share locks are compatible with each other and with FK `KEY SHARE`. The paths that take `FOR NO KEY UPDATE` and then touch stats rows (the removal branch, `deleteGame` through the FK cascade) all go game → stats, the same as the save. A multi-game batch takes every share lock before touching any stats row, so it cannot hold stats rows that a removal on one of its games is waiting for |
| DB-I3 | **Fixed** | D-L7 step 0 and the lock-order list: the roster game lock applies to standalone games only, so the RSVP paths never take it. One ordering detail needs stating: DB-N5 |
| DB-I4 | **Fixed** | §6 Invitations: send takes `findWithLockById` (parent → game → invitation, the same order as record and cancel); accept is a conditional `@Modifying` update; `WITHDRAWN` added. Accept and decline lock only the invitation row, so they cannot close a cycle |
| DB-I5 | **Fixed, by another mechanism; I agree with the choice** | See "`guest_participant.source`" below. Two implementation traps: DB-N2 |
| DB-I6 | **Fixed** | D-L6 and D-L7 step 2 cover guest ids under the lock; B2c's guest add, singles add and remove run under the standalone game lock |
| DB-M1 to DB-M8 | **All fixed** | D-L11 (all five points: replay before the rate limit, `saveAndFlush`, catch by constraint name, `REQUEST_ID_REUSED`, the unlocked count stated); D-L8 SQL and one cutoff; §4 CHECKs and the JPA `origin` default; the partial `game_record_request_uidx`; D-L6 suggestions (cap, `starts_with`, keyset, one grouped count, the index swap); D-L9 projection cursor; D-L7 batched admission and `@Modifying` deletes; `removeGuestFromTeamInstance` deletes the attachment only |

### The schema the revision added

**`game.score_recorded BOOLEAN NOT NULL DEFAULT TRUE`.**
- Existing rows, fixtures and every planned, live, league and group game get TRUE. Their stored score stays meaningful: 0–0 until changed, as today.
- `game_unscored_is_recorded` allows FALSE only on recorded games. It needs no subquery.
- For set-based sports, FALSE over `sets_won`/`games_won` 0 with no set rows is unambiguous.
- Reads stay correct: `Game.outcome` derives `NOT_REPORTED` when no winner can be derived (`J:league/competition/domain/GameOutcomes.java:16-27`), so an unscored game never reads as a decided result.
- The flip to TRUE has two problems: DB-N1.

**`individual_participant.vacated_at` and the three-way identity CHECK.**
- The CHECK as written (§4 lines 292-295) is exact: user, guest or vacated, each with the other two NULL. It needs no subquery, and every existing writer sets exactly one id with `vacated_at` NULL. The vacate is one full-row UPDATE (`IndividualParticipant` has no `@DynamicUpdate`), so the row is never checked half-changed.
- Both unique indexes are partial on their id being non-null (`V1:420-425`), so any number of vacated rows coexist without conflict. `individual_participant_user_id_idx` and `individual_participant_guest_id_idx` are partial too.
- Readers that assumed one of the two ids is present all tolerate both being NULL:
  - `findUserIdsByGameId` filters `userId IS NOT NULL` (`J:core/repository/IndividualParticipantRepository.java:27-31`). `GameParticipantUserIdResolver` and `NotificationRecipients` use it.
  - `GameNotificationListener` filters non-null ids (`:95-97`).
  - `findUserIdsInGame` is an `IN` and drops NULLs.
  - The `participant` batch mapping skips a row with neither id (`J:core/controller/GameParticipantController.java:519-528`), so it resolves to null. The schema must therefore make the field nullable, which §5 line 468 does.
  - The delete path guards its livestream call with `userId != null` (`GameParticipantServiceImpl.java:725`), and the enricher gets a null target, so only manager rules match.
  - The feed's `ip.user_id IN (…)` never matches NULL.
- Metadata cascade: vacating does not delete the row, so the individual metadata and the set or game score rows stay, as D-L7 intends. Deleting a vacated side later goes through today's JPA delete, unchanged.
- One gap remains, in how a vacated side can be re-entered: DB-N4.

**`guest_participant.source`.** The choice is sound, and better than my EXISTS suggestion:
- it is a fact about how the row was made, so it survives the deletion of the guest's only game;
- a later claim can read it;
- it is a plain filter with a CHECK, and nothing joins to `game`.

Storage at 1–100 covers RSVP names: `normalizeGuestName` strips and caps at 100 UTF-16 units, and that is never more than 100 code points for `char_length`. `@Size(max = 50)` on the new inputs, and `@Size(max = 100)` on the old `displayName`, keep the CHECK from ever surfacing as an untyped error. Implementation traps and the index: DB-N2, DB-N3.

**`WITHDRAWN`.**
- `game_invitation.status` is `TEXT` with no CHECK (`V1:152`) and is mapped `@Enumerated(EnumType.STRING)` (`J:core/domain/GameInvitation.java:52`). The only change is the Java enum value, and no DDL is needed.
- `game_invitation_game_invitee_uq (game_id, invitee_id)` is a full unique constraint, not a pending-only partial one. A withdrawn row therefore blocks a second row for the same invitee. That is harmless: the only path that would re-open it, the re-send branch (`GameInvitationServiceImpl.java:183-195`), is refused on COMPLETE, CANCELLED and FORFEITED.
- Every reader that grants access or lists games filters to `PENDING`/`ACCEPTED`, so `WITHDRAWN` grants nothing:
  - `GameInviteeResolver`;
  - Cerbos invitee attributes;
  - `GameVisibilityAttributeMaps.java:88`;
  - My Games subquery D (`GameQueryBuilder.java:96-99`);
  - the feed's PRIVATE check;
  - `viewerInvitation` (`:296`), which gains the value on purpose.
- The league `invitation` table and its partial uniques (`V1:1614-1617`) are unrelated.

**The CHECKs.** Each one reads only its own row, so none needs a subquery or a trigger. Every existing write path and fixture satisfies them:
- `game_origin_chk`, `game_recording_atomic`, `game_logged_is_recorded`, `game_start_day_recorded`, `game_recorded_is_complete`, `game_recorded_self_report`, `game_unscored_is_recorded` and `game_start_day_matches_date` all hold vacuously while the recording columns are NULL and `score_recorded` is TRUE. That covers `createGame`, the league scheduler, group materialization and the native test inserts (`GameRepositoryTest.java:177, 204, 236`, `ArchiveRaceSupport.java:53`).
- `game_logged_shape` binds only `LOGGED` rows, and it sits after the `ALTER`s that add its columns (`V1:1713-1722`).
- The guest length and source CHECKs hold for every guest writer: RSVP names are at most 100 characters, and `newGuest` refuses blanks.
- The identity CHECK and `game_tag_not_self` are discussed above.
- The new writers produce valid rows in one statement:
  - `logGame` inserts `COMPLETE`, `SELF_REPORT` and the recording together, and the `saveAndFlush` must carry all of them;
  - `recordGameResult` sets status, recording and mode in one `@DynamicUpdate` UPDATE;
  - `start_day` and `start_date` always change together.

**Audit columns on `game_tag` and `game_self_removal`.** They match `AbstractAuditingEntity` and `AbstractTimestampEntity` (`created_by`, `last_modified_by`, `created_date`, `last_modified_date`). `viewerTag.addedAt` maps onto `created_date`, which auditing always sets. One persistence detail: DB-N7.

**`game_record_request_uidx WHERE result_recorded_by_id IS NOT NULL`.** Correct: it serves the replay lookup, the rate-limit count and the FK `SET NULL` lookup, and planned games stay out of it.

### Locks

- **Stats `FOR SHARE`:** sound (DB-I2 above). The only cost is that each share lock writes lock bits into the `game` tuple, and with concurrent sharers that means a MultiXact. That is negligible at stats-save volume.
- **Send lock and conditional accept:** sound (DB-I4 above). For the conditional update itself: a JPQL bulk update bypasses the auditing listener and the persistence context. Set `lastModifiedDate` in the statement, and re-read the row (or use `clearAutomatically`) before returning it, because `findPendingInvitationForInvitee` has already loaded a now-stale instance.
- **Roster lock on standalone games only:** sound for the RSVP inversion. Two new lock-order points follow, both on recorded standalone games: DB-N1 (score writes) and DB-N5 (removal paths).

### Feed (B1 rewrite, B4 keyset)

- The rewrite can be served by indexes:
  - the participation `EXISTS` now has its correlation in `WHERE`, so the planner may pull it up as a semi-join;
  - each `IN (SELECT :userId UNION ALL <followed_visible>)` is uncorrelated, so it becomes a hashed SubPlan computed once, or a semi-join;
  - the owner-block `NOT EXISTS` is an anti-join on `game_member_game_user_uq` (`V1:137`);
  - the `result_recorded_by_id` block clause is a row filter.

  None of the added filters forces a per-row subquery over users.
- The four plans are the right evidence, with two additions in DB-N6.

### Link-token option (D-L13 option B)

The data model is sound. Notes:
- **Generation:** 128 bits from `SecureRandom`, base64url without padding (22 characters), generated in `logGame` before the `saveAndFlush`. A recorded *planned* game gets no token, which is consistent with its staying listed.
- **Uniqueness and index:** reads go by `id` plus a constant-time compare, so no index is needed for lookup. The UNIQUE constraint is only insurance against collisions, which 128 bits already makes negligible. Use a partial unique index `WHERE share_token IS NOT NULL`, so that every planned game is not entered in the index with a NULL key. Add a format CHECK, `share_token ~ '^[A-Za-z0-9_-]{22}$'`. Keep the unique index if a token-only route (`/g/<token>`) may come later.
- **Keeping it in the `game` row is safe:** the codebase put `user_ical_token` in its own table "so saving the user row can never resurrect a rotated-away token" (`V1:1739-1745`). `Game` is `@DynamicUpdate` (`J:core/domain/Game.java:37`), so a stale `Game` save sends only the columns that changed and can never write an old token back.
- **Rotation or revocation:** a single `UPDATE game SET share_token = :new WHERE id = :id` under the game lock. Nothing else stores the token: notifications carry only `{gameId, actorId}`, and links are built from `Game.shareToken` when read. So rotation kills every old link with no further cleanup.
- **A deleted game:** the token leaves with the row. Ids come from a sequence and are never reused, so a stale link resolves to not found, and no tombstone is needed.
- **One property to state in the design:** `Game.shareToken` is returned to anyone who can read the game, including someone who arrived by the link. Anyone holding the link can therefore re-share it. That is inherent to the option.

### New findings

#### DB-N1 — Important — Setting `score_recorded` to TRUE from the singles score path inverts the lock order, and the flip triggers are underspecified.

- **Design:** D-L12 line 218 ("The first score write on the game (any participant metadata write, or `recordGameResult` with scores) sets it true"); §6 lines 608, 633.
- **Evidence:**
  - `updateIndividualParticipant(s)` takes no game lock. They load the game through `findWithGameById`/`findWithGameByIdIn`, then write the individual metadata (`J:core/service/impl/GameParticipantServiceImpl.java:595-695`).
  - Flipping `game.scoreRecorded` there adds an `UPDATE game` at flush, after the metadata row is locked, so this path takes metadata → game.
  - On the same recorded standalone game, the manager paths now take game → children. Deleting the singles side (`deleteIndividualParticipant` under the step-0 lock) cascades to that same metadata row, and B2c edits run under the same lock.
- **Scenario:** two managers on one unscored recorded singles game. One adds the score while the other deletes or edits the side. That is a deadlock; PostgreSQL aborts one of them. It is rare but new.
- **Underspecification:** "any participant metadata write" includes the metadata *creation* that every new side does (`createTeamMetadata`/`createIndividualMetadata`, `:343, 381, 247`). Read literally:
  - `logGame` with "Skip, no score" would flip to TRUE as soon as it builds its sides;
  - a side added in B2c would flip an unscored game.

  Separately, `recordGameResult` with no scores leaves the default TRUE, so a recorded planned game would show "Final 0–0" instead of "No score recorded".
- **Smallest change:**
  - (a) Flip only on score *updates*: `updateTeamMetadata`/`updateIndividualMetadata` with a score. Never on creation.
  - (b) On the individual score paths, when the game is standalone (from the scalar `findParentsByIdIn` read that `lockParentsOf` already does), take the step-0 game lock first, before loading the participant. Alternatively, issue `UPDATE game SET score_recorded = TRUE WHERE id = :id AND NOT score_recorded` as the first statement. Either way the order is game → metadata. The team paths already lock the game first (`:398-400, 453`).
  - (c) `recordGameResult` sets `score_recorded` to whether its input carries scores, under the same both-or-neither rule as `logGame`.

#### DB-N2 — Minor — Do not infer `source` from which `createGuestParticipant` overload was called, and initialise the entity field.

- **Design:** D-L6 line 104 and §6 line 611 ("the 4-argument `createGuestParticipant` … now mark `source = 'RSVP'` (the method sets it)").
- **Evidence:** the 3-argument overload delegates to the 4-argument one (`GameParticipantServiceImpl.java:213-218`). B2c's new `addGuestParticipant` (singles) is the obvious caller of the 3-argument overload, the one D-L6 calls "a singles-guest service method exists", so organizer singles guests would be stored as `RSVP` and never offered for reuse. Separately, Hibernate inserts every mapped column, so if `GuestParticipant.source` is left null the insert writes NULL and the DB default never applies (the same issue DB-M3 raised for `origin`).
- **Change:** pass the source explicitly, as `createGuestParticipant(gameId, name, owner, GuestSource source, principal)`. The two RSVP callers (`GameFromSeriesServiceImpl.java:181`, `OccurrenceRsvpServiceImpl.java:475`) pass `RSVP` and everything else passes `ORGANIZER`. Initialise the field to `ORGANIZER`.

#### DB-N3 — Minor — Put `source` in the suggestion index.

- **Design:** §4 line 287.
- **Problem:** RSVP rows accumulate one per occurrence per member with a +1, and with `(added_by_user_id, lower(display_name), id)` the suggestion scan reads past all of an owner's RSVP rows as a filter.
- **Change:** `(added_by_user_id, source, lower(display_name), id)`. `source` becomes an equality key, the order and keyset are served without a filter, and `added_by_user_id` stays the leading column for the FK.

#### DB-N4 — Minor — A vacated singles side cannot be re-entered, and nothing stops a third side.

- **Design:** D-L7 line 134 ("cannot put a person into it in this release") and step 3 ("A manager re-adding *themselves* is allowed and deletes their row").
- **Evidence:** the vacated row keeps no trace of who left it, because `user_id` is cleared and `game_self_removal` records the game and user but not the side. Nothing in V1 limits the number of `individual_participant` rows per game.
- **Problem:** a manager who left a singles game and re-adds themselves gets a new third row beside the vacated one.
- **Change:** in `UserRosterCommands`, refuse a new individual participant on a recorded singles game that already has two rows, vacated ones included (`SIDE_SIZE`). The manager deletes the vacated side first. Do not add a column for refilling in this release.

#### DB-N5 — Minor — State that the removal paths take the standalone game lock before the team or participant row.

- **Design:** D-L7 line 126 ("checks `game.isRecorded()` … under the step-0 lock").
- **Evidence:**
  - `lockTeamInstanceForRosterAction` locks the team row and only then reaches the game (`GameParticipantServiceImpl.java:985-995`).
  - `deleteIndividualParticipant(s)` load the game through `findWithGameById` with no lock (`:702, 739-741`).
  - If the recorded check reads that loaded game and only then locks it, the order becomes team → game, against `updateTeamInstance`'s game → team (`:398-402`). Worse, `findWithLockById` would return the already-managed, pre-lock instance (`OwnerArchiveGate.java:121-122`).
- **Change:** one sentence in D-L7. The removal paths decide "standalone" from the scalar parent read, take `findWithLockById` before any team or participant load, then read `isRecorded()` from the locked game.

#### DB-N6 — Minor — Two refinements to the feed EXPLAIN evidence.

- **Design:** §10 B1 and B4 rows; §4 line 326.
- **Change:**
  - In B4, if plan (b) shows the row comparison as `Filter` rather than `Index Cond` with the `(expr DESC, id DESC)` index, rebuild the index ascending, `((COALESCE(result_recorded_at, start_date)), id)`, which a backward scan serves for `DESC`, and re-run before dropping the index. A row comparison against an ascending index scanned backward is the well-trodden form.
  - In B1, plan (d) should use a viewer with a non-empty block set and a realistic follow count (hundreds), and should show that the participation test runs as a semi-join or a hashed SubPlan, not as a per-row subquery over users.

#### DB-N7 — Minor — `GameTag` and `GameSelfRemoval` are the codebase's first `@EmbeddedId` entities; `save` will merge.

- **Evidence:** there is no `@EmbeddedId` anywhere in `src/main` (grep), and `AbstractTimestampEntity` does not implement `Persistable`.
- **Problem:** with an assigned, non-null id, Spring Data's `save` treats the entity as existing and calls `merge`, which issues a SELECT and then the INSERT. A second insert for the same key becomes a silent update instead of a PK violation. For `game_self_removal` that is harmless. For `game_tag` it would overwrite `tagged_by_id` and leave `created_date` as it was.
- **Change:** implement `Persistable` with an `isNew` flag, or insert through `EntityManager.persist`, so a duplicate fails loudly and no SELECT is issued.

### Verdict

**Ready to plan PR by PR**, with DB-N1 written into D-L12 first, because it changes B2a-1's score paths and B3's `recordGameResult`. The Minor items can go into the PR plans that own them:
- DB-N2 and DB-N3: B2a-1 and B2b;
- DB-N4 and DB-N5: B2a-2;
- DB-N6: B1 and B4;
- DB-N7: B2a-2.

All six first-round Important findings are fixed in the text, and the added schema holds against V1, the entities and every existing writer.
