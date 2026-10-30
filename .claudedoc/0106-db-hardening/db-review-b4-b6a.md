# Post-merge DB review: B4 (#157, c6e22a5b) and B6a (#159, a04eaacf)

Reviewed at d3507e4d. Read-only; nothing run (no Gradle/Docker/EXPLAIN). Index findings are EXPLAIN-style reasoning from the V1 DDL.
Paths are under /home/kevinlee/workspace/playground/playground-backend. V1 line numbers: `src/main/resources/db/migration/V1__initial_schema.sql`.

Project policy note: V1 is edited in place (local only, no deploys), so no V2 migration is needed. Any DB created from the earlier V1 needs a rebuild because the Flyway checksum changes.

## Verdicts
- **B4: APPROVE WITH FOLLOW-UPS.** The lock protocol (game, then game_result, then team_instance) is applied consistently. The new audit table is sound. The gaps are one missing index (Medium), one unlocked write path that can race the new confirm/void flow (Medium), and several FK-index and constraint hardening items.
- **B6a: APPROVE.** `@DynamicUpdate` on the two subclasses is the right choice, and the bulk update is correct. Only Low hardening items remain.

Counts by severity: Critical 0, High 0, Medium 3, Low 8.

---

## B4

### B4-1 (Medium) Standings raw query has no usable index on `game.season_id`
- Query: `GameResultRepository.findStandingsRawRows` (`src/main/java/com/wilton/playground/league/competition/repository/GameResultRepository.java`, `where g.season_id = :seasonId`).
- This query predates B4, but B4 made it a hot path. Standings now run on every `Season.standings` call and also list 0-0 teams.
- The only index covering `season_id` is `game_league_season_idx ON game(league_id, season_id) WHERE league_id IS NOT NULL` (V1:1710). `season_id` is the second column and the query does not filter `league_id`.
  - Postgres cannot use this index efficiently without skip scan, so expect a Seq Scan on `game`.
- `game.season_id` is an FK with `ON DELETE SET NULL` (V1:1702). Deleting a season therefore also seq-scans `game` for the FK action.
- Fix, in V1 after line 1710:
  ```sql
  CREATE INDEX game_season_idx ON game(season_id) WHERE season_id IS NOT NULL;
  ```
  - Optional: make it `(season_id, game_status)` if the planner needs the FORFEITED filter.
  - Alternative: pass `league_id` into the query so the existing composite works. The index is simpler.

### B4-2 (Medium) Score-edit path takes no game-row lock, which breaks the B4 lock protocol
- Location: `core/service/impl/GameParticipantServiceImpl.java:369-408` (`updateTeamInstance`) and `:410+` (`updateTeamInstances`).
- Every other mutating path now takes `gameRepository.findWithLockById` first. This one does not.
- It decides whether to audit from an unlocked read of `game.getGameStatus()` (`isFinalizedLeagueGame`, line 387).
- **Audit gap race.**
  1. The edit reads the game as COMPLETE, so it skips the audit.
  2. A concurrent `confirm` commits and the game becomes FINALIZED with a confirmed result.
  3. The edit then commits a score change on a finalized, confirmed game with no SCORE_EDIT audit row.
- **Tie race.** `confirm` rejects tied scores while holding the game lock, but an unlocked edit can change the scores to a tie after that check. The result is a FINALIZED/CONFIRMED game with tied scores. Standings then drop it as `CONFIRMED_TIE`.
- **Latent deadlock.** The hook's own Javadoc says it holds the team metadata row lock, then the audit INSERT takes a FOR KEY SHARE lock on `game`. Any writer that holds `game FOR UPDATE` and then writes team metadata would deadlock against it. Today this is unreachable only because the lifecycle paths do not write scores. That is an invariant by accident.
- Fix: take the game lock before reading the status or writing metadata.
  ```java
  Game game = gameRepository.findWithLockById(teamInstance.getGame().getId())
          .orElseThrow(() -> new GameNotFoundException(...));
  ```
  - Do this before `updateTeamInstanceFields` and before `isFinalizedLeagueGame`.
  - In the batch variant, lock the distinct game ids with `ORDER BY id`, using a `findAllById ... PESSIMISTIC_WRITE` ordered query.
  - Only do this when `!request.getMetadata().isOmitted()` to keep roster-only edits cheap.
- Add a `GameLockConcurrencyIntegrationTest` case for score-edit vs confirm.

### B4-3 (Medium) Game lock is a full `FOR UPDATE`, which also blocks FK key-share inserts
- Location: `GameRepository.findWithLockById` (`core/repository/GameRepository.java:30`).
- `PESSIMISTIC_WRITE` becomes `FOR UPDATE`. That conflicts with the FOR KEY SHARE that Postgres takes for every child insert referencing `game`: team_instance, participants, audit rows, and so on.
- The lock is used to serialise state transitions, not key changes, so every lifecycle transition also blocks unrelated child inserts for the whole transaction. That includes the Cerbos calls and the hook work done inside these transactions.
- Fix: verify with SQL logging which clause Hibernate emits. If it is `for update`, switch to `FOR NO KEY UPDATE`.
  - Hibernate versions that support it: `@Lock(PESSIMISTIC_WRITE)` plus a dialect setting, or a `@Query(value = "select * from game where id = :id for no key update", nativeQuery = true)`.
  - Same lock semantics against other writers, but it does not block KEY SHARE.
- There is also no lock-wait bound anywhere (`grep lock.timeout` in resources returned nothing). A stuck holder queues every request on that game indefinitely.
  - Fix: set `options=-c lock_timeout=5000` on the JDBC URL, or `spring.datasource.hikari.connection-init-sql: SET lock_timeout='5s'`. A lock timeout then surfaces as a `PessimisticLockingFailureException`.

### B4-4 (Low) `game_result_audit.actor_id` FK is unindexed
- V1:1666 and 1677-1678.
- `actor_id NOT NULL REFERENCES playground_user(id)` has no index. Any user delete or merge sequentially scans the audit table. `game_result.reported_by_id`, `confirmed_by_id` and `forfeit_winner_team_instance_id` have the same gap (V1:1646-1650).
- `forfeit_winner_team_instance_id` matters more. Deleting a game removes its team_instance rows, and each deleted row triggers an FK check scanning `game_result`.
- Fix:
  ```sql
  CREATE INDEX game_result_audit_actor_idx ON game_result_audit (actor_id);
  CREATE INDEX game_result_forfeit_winner_idx ON game_result (forfeit_winner_team_instance_id)
      WHERE forfeit_winner_team_instance_id IS NOT NULL;
  ```
  - Optional: partial indexes on `reported_by_id` and `confirmed_by_id` if users are ever hard-deleted.

### B4-5 (Low) Audit table integrity is only convention, not enforced
- V1:1662-1676.
- "Append-only" is enforced by the repository exposing only `save`. A raw SQL UPDATE or DELETE is not blocked.
- `snapshot JSONB NOT NULL` accepts any JSON, such as a scalar or an array. The entity always writes an object.
- Fix:
  ```sql
  ALTER TABLE game_result_audit ADD CONSTRAINT game_result_audit_snapshot_chk
      CHECK (jsonb_typeof(snapshot) = 'object');
  ```
  - Optional trigger: `BEFORE UPDATE ON game_result_audit EXECUTE FUNCTION raise_exception()` for tamper resistance.
- Because `game_id ... ON DELETE CASCADE`, the audit history disappears when a game is hard-deleted. That is stated in the entity Javadoc and is acceptable. If the audit is meant to be a compliance record, use `ON DELETE SET NULL` and drop `NOT NULL`, or soft-delete games.

### B4-6 (Low) `game_result_audit_game_idx (game_id, created_date)` is fine, but lacks the action column for per-action reads
- If the API later reads the latest VOID/DISPUTE per game, `(game_id, action, created_date)` serves it. No reader exists yet, so no change is needed now.

### B4-7 (Low) `game_result_confirmed_idx ON game_result(id) WHERE confirmed_at IS NOT NULL` (V1:1656)
- It indexes the primary key with a predicate. Index-only scans on the PK already exist. The standings query joins by `gr.id = g.id` through the PK.
- Pre-existing and harmless, but it costs write amplification on every confirm/void for no read benefit. Consider dropping it unless a query needs "confirmed count" scans.

### B4-8 (Low) Standings are computed from several non-atomic reads
- Location: `StandingsServiceImpl` (raw rows, then `getGameWinners`, then `findBySeasonIdAndArchivedAtIsNull`, then `findByIdIn`).
- Under READ COMMITTED each statement sees a different snapshot. A confirm or void between the statements can mix state, for example a winner computed for a game that is no longer confirmed.
- Fix if this matters: make the method `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)`. Or accept it, since standings are display-only and self-heal on the next read.

### B4 things checked and found sound
- Lock order game, then game_result, then team_instance is documented on `findWithLockById`.
- Cancel/report/confirm/dispute/void/forfeit/reschedule all lock the game first.
- The game is locked before the league read gate, so the gate and the status check see committed state.
- `voidResult` deletes the result row, flushes, then unfinalizes. The hook then finds no row, so exactly one audit row is written, and the flush ordering is correct.
- `GameResultFinalizationHook` runs inside the unfinalize transaction, so the audit insert and the confirmation clear roll back together.
- `ON DELETE SET NULL` on `winner_team_instance_id` correctly handles the JPA delete order. The partial index on it supports that FK action.
- `game_result_audit_reason_chk` enforces a reason for VOID. The `action` CHECK matches the enum. Types are `BIGINT`, `TEXT`, `TIMESTAMPTZ` and `JSONB`.
- The dropped dispute columns removed their CHECK together with them.

---

## B6a

### B6a-1 (Low) Nothing in the schema ties `read_only_at` to aggregate rooms
- V1:218 (`read_only_at TIMESTAMPTZ`). The column is nullable, which is correct, and only the bulk update by id reads it.
- DM and plain group rooms could get a non-null value from any code path or manual SQL, even though `chat_room_owner_by_type` (V1:1735) already constrains owners by type.
- Fix, next to `chat_room_owner_by_type`:
  ```sql
  ALTER TABLE chat_room ADD CONSTRAINT chat_room_read_only_by_type
      CHECK (read_only_at IS NULL OR room_type IN ('LEAGUE', 'CASUAL_GROUP'));
  ```
- No index is needed. `read_only_at` is never a predicate outside `where id = :id`, which uses the PK.

### B6a-2 (Low) `@DynamicUpdate` is the right choice but is guarded only by a comment
- Location: `notification/domain/LeagueChatRoom.java` and `notification/domain/CasualGroupChatRoom.java`.
- Why not `@Version`:
  - Every message send, edit and delete saves the room to bump `lastModifiedDate`. A `@Version` column would turn each of those into an optimistic-lock conflict against a concurrent archive.
  - Worse, it would put a retry loop on the hottest chat write path.
- `@DynamicUpdate` writes only the changed columns (`last_modified_date`, `last_modified_by`). `read_only_at` is never in a stale UPDATE, so there is no lost update.
- What it does not cover:
  - A new aggregate subclass that forgets the annotation reintroduces the bug.
  - A save that explicitly calls `setReadOnlyAt(null)` is not guarded.
- Fix: add a test that fails when any concrete `ChatRoom` subclass that can be archived lacks `@DynamicUpdate`, or move `@DynamicUpdate` onto `ChatRoom`.
  - Hibernate reads it per entity class, so check which rooms matter. Putting it on the root is cheaper but affects DM and group rooms too, which is harmless.
- Rooms that are not marked read-only never receive the stale write problem. No action is needed for DM rooms.

### B6a-3 (Low) `markReadOnly` bulk update inside a larger transaction
- Location: `notification/repository/ChatRoomRepository.java:29`, `ChatRoomServiceImpl.markReadOnly` (line ~437).
- `flushAutomatically = true` flushes pending changes before the update, so nothing is lost.
- `clearAutomatically = true` then detaches every managed entity in the current persistence context.
  - Today the only caller is the `@ApplicationModuleListener` in `LeagueChatRoomSyncListener`. That listener runs in its own REQUIRES_NEW transaction with nothing else loaded, so this is safe.
  - If `markReadOnly` is ever called from inside a larger service transaction, any entity the caller holds becomes detached. Later modifications to those entities are silently not persisted, and lazy collections throw.
- `requireAggregateChatRoom` loads the full entity first only to type-check it, and the entity is then discarded by `clear`.
- Fix: keep `clearAutomatically`, but add to the `ChatRoomService.markReadOnly` Javadoc: "Detaches the persistence context; call only from its own transaction."
  - Cheaper alternative: replace the `findById` with `existsById`-style type check via a count query on `room_type`.
- The return value of `markReadOnly` is ignored. A result of 0 means either "already read-only" or "room deleted concurrently". The `log.debug` after it is misleading in the first case. This is cosmetic.

### B6a-4 (Low) Check-then-act window on send, and archive-to-read-only is eventually consistent
- Location: `notification/service/impl/ChatMessageServiceImpl.java` (the `getReadOnlyAt() != null` check).
- The send path reads `readOnlyAt` from an unlocked entity. A send that loaded the room before `markReadOnly` committed can still insert a message after the archive. This is a benign one-message window, the same as any permission check.
- Read-only is applied by an async listener on `LeagueArchivedEvent`/`GroupArchivedEvent`. Between the archive commit and the listener, the chat stays writable.
  - A failed listener is retried by the event publication registry. `markReadOnly` is idempotent (`where read_only_at is null`), so retries are safe.
- If strict is required, set `read_only_at` in the archive transaction itself instead of via the event. That needs a cross-module call, so it is not recommended unless the requirement is strict.

### B6a-5 (Low) No backfill and no unarchive path
- There is no code that unarchives a league or group (grep for unarchive/restore found nothing). If one is added, it must clear `read_only_at` with a matching bulk update.
- Leagues and groups archived before B6a have no `read_only_at`. Rooms in a freshly created DB are unaffected. If any long-lived local DB exists, add a one-time backfill to V1 or run it by hand:
  ```sql
  UPDATE chat_room c SET read_only_at = COALESCE(l.archived_at, NOW())
  FROM league l WHERE c.league_id = l.id AND l.archived_at IS NOT NULL AND c.read_only_at IS NULL;
  ```
  - Do the same for `casual_group` if it has an `archived_at` column. This was not confirmed: only the line-1425 table was matched, and it is not clear it is `casual_group`.

### B6a things checked and found sound
- The bulk update `update ChatRoom r set r.readOnlyAt = :at where r.id = :id and r.readOnlyAt is null` is atomic and idempotent, and it keeps the first timestamp.
- It deliberately bypasses `AuditingEntityListener`, so the room does not jump to the top of members' chat lists.
- The membership check runs before the read-only check, so a non-member learns nothing about the room's state.
- The ChatRoom root is abstract SINGLE_TABLE, so the HQL update targets the single `chat_room` table without a discriminator predicate.
- `markReadOnly` only throws for rooms that are not aggregate rooms.

---

## Follow-up PR suggestions
1. **B4 hardening PR** (V1 + one service change). B4-1 (`game_season_idx`), B4-4 (`game_result_audit_actor_idx`, `game_result_forfeit_winner_idx`), B4-5 (snapshot CHECK), B4-7 decision, and B4-2 (lock the game row in `updateTeamInstance` and `updateTeamInstances`, with a new concurrency test).
2. **Lock hygiene PR.** B4-3: confirm which lock clause Hibernate emits (`for update` vs `for no key update`), add a `lock_timeout`, and add a lock-wait test.
3. **B6a polish PR.** B6a-1 CHECK, B6a-2 guard test, B6a-3 Javadoc, and a V1 backfill if a persistent DB exists.
