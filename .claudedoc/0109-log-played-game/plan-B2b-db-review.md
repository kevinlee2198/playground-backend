# 0109 B2b plan: database review

Reviewer seat: database-reviewer (`.claude/agents/database-reviewer.md`).

**What I reviewed.** All of `plan-B2b.md`. Design §3 D-L6 and §4 (index swap, `gameCount` row). The B2a-2 plan's Global Constraints and D3, D15, D19, D22, D25, and its database review. I read these against the worktree at `391a076b`:
- `V1__initial_schema.sql` (`:56-70`, `:404-467`);
- `GuestParticipant`, `GuestParticipantRepository`, `GameTag`, `GameTagRepository`, `AbstractAuditingEntity` / `AbstractTimestampEntity`;
- `GameRecordingServiceImpl` (`logGame`, `saveSide`), `GameParticipantServiceImpl` (guest writers), `RecordedGamePlayers`, `UserRosterCommands`;
- the lock-order Javadoc on `GameRepository.findWithLockById`, `BlockedUserContextImpl`, `application.yaml`;
- the Spring Data JPA 4.2.0 and Hibernate 7.4.15 jars (tuple alias handling).

**How I checked.** I ran throwaway `postgis/postgis:18-3.6` containers (PostgreSQL 18.3, the image the tests use, database collation `en_US.utf8`). I loaded the plan's DDL and the relevant V1 tables, in two sizes:
- **Tiny:** six guests, the size of a repository test.
- **Realistic:** 20,000 users and 405,480 guests, 4,000 of them orphaned under one heavy owner. 900,000 games and team instances, 362,982 team-guest rows, 1.26 M individual rows, 300,000 tags. A second heavy owner has 1,000 guests on 50 games each.

I ran the plan's SQL verbatim as prepared statements with `varchar` text parameters, which is how pgjdbc binds a `String`. Both the custom plan and the generic plan were examined. No Gradle run. Both containers were removed (`docker ps -a` shows none). The scripts are in `/tmp/claude-1000/s/469229652006/scratchpad/b2bdb/`.

**Result: 0 Critical, 2 Important, 5 Minor.**

---

## Critical

None.

---

## Important

### 1. The Task 1 EXPLAIN test cannot pass as written, and it pins a plan production will not always run.

**Plan section.** D3 "Plan expectation" (`plan-B2b.md:256-262`), Task 1 `ownedGuests_plan_usesTheOwnerNameIndex_noSort` (`:584-587`), R1.

**Evidence (a): there is always a `Sort` line.** `count(DISTINCT x.game_id)` makes PostgreSQL 16 and later put an explicit `Sort` under the per-row `Aggregate`. This is the plan's own SQL on the tiny database, in a transaction with `enable_seqscan = off` and `enable_bitmapscan = off`, exactly as the test specifies:

```
 Limit
   ->  Nested Loop
         ->  Index Scan using guest_participant_owner_name_idx on guest_participant g
               Index Cond: ((added_by_user_id = '1'::bigint) AND (source = 'ORGANIZER'::text) AND (ROW(lower(display_name), id) > ROW('sam'::text, '1'::bigint)))
               Filter: starts_with(lower(display_name), 's'::text)
         ->  Aggregate
               Filter: (count(DISTINCT ti.game_id) > 0)
               ->  Sort
                     Sort Key: ti.game_id
                     ->  Append ...
```

The page order does come from the index: there is no `Sort` above the `Nested Loop`. Even so, "no `Sort` line" fails on every run. The implementer then either stops or loosens the assertion on their own.

**Evidence (b): the test checks the custom plan; production soon runs the generic one.** The test EXPLAINs with literals, which gives the custom plan. Production behaves differently:
- pgjdbc turns a statement into a named server-side statement after 5 executions on a connection (`prepareThreshold`, counted per SQL string in its statement cache).
- After 5 more custom plans, PostgreSQL's plan cache switches to a generic plan when that looks no dearer.
- I measured this on the realistic database. After 8 executions of the first-page query, `pg_prepared_statements` showed `generic_plans = 3, custom_plans = 5`.

The generic plan for the first page (the per-keystroke query) is a bitmap scan of all of the owner's guests, then the count for each one, then a `Sort`:

```
 Limit
   ->  Sort
         Sort Key: (lower(g.display_name)), g.id
         ->  Nested Loop
               ->  Bitmap Heap Scan on guest_participant g
                     Recheck Cond: ((added_by_user_id = $1) AND (source = 'ORGANIZER'::text))
                     Filter: starts_with(lower(display_name), lower(($2)::text))
               ->  Aggregate ...
```

The shape depends on the data. With a different set of statistics, the generic plan of the after-cursor query picked the ordered index walk instead. A literal EXPLAIN pins neither shape.

**Scenario.**
- Task 1 Step 4 goes RED on `doesNotContain("Sort")` against a correct implementation.
- If the assertion is weakened to make it pass, the test still proves nothing about the plan that runs after a connection's tenth keystroke. That is the plan Finding 2 is about.

**Smallest change to the plan.**
- Build the EXPLAIN text from the repository's own `OWNED_GUESTS` constant, so the test and the query cannot drift. Replace `:ownerId`, `:search`, `:afterName`, `:afterId` and `:limit` with `$1`–`$5`.
- Run it as `EXPLAIN (GENERIC_PLAN, COSTS OFF)` (PostgreSQL 16+). Keep `SET LOCAL enable_seqscan = off; SET LOCAL enable_bitmapscan = off`. `JdbcTemplate` shares the `@DataJpaTest` transaction's connection, so `SET LOCAL` applies.
- Assert:
  - `Index Scan using guest_participant_owner_name_idx`;
  - an `Index Cond` line containing `ROW(lower(display_name), id) >` (second query);
  - no line containing `Sort Key: (lower(g.display_name))`.

  Do not assert "no `Sort`".
- I ran exactly this on the tiny database. It is stable and shows the `ROW(...)` Index Cond with `$3, $4`, and no page-order sort.
- Keep the D3 stop rule: the row comparison must be an Index Cond. It holds in every plan I produced, custom and generic, as an `Index Scan` and as a `Bitmap Index Scan`.

### 2. In the generic plan, the page query counts every game of every matching guest of the owner before `LIMIT`. D13's "stops after `first + 1` rows" and DC1's "two index probes per row" do not hold for it.

**Plan section.** D3 query shape, DC1 (`:170`), D13 (`:471`, `:476`), R8.

**Evidence.**
- `c.game_count > 0` is in the same query level as `ORDER BY … LIMIT`. So whenever the planner does not walk the index in order, it must compute the full `LATERAL` count for every candidate row before sorting.
- For a guest with games, the count is not two probes. It reads one `team_instance_guests` row and one `team_instance` PK probe per game.
- Measured, generic plan, first-page query, search `"regular"`, `first + 1 = 11`. The owner has 1,000 guests, each on 50 games:

```
 Limit (actual rows=11.00 loops=1)
   Buffers: shared hit=256031
   ->  Sort ...  ->  Nested Loop (actual rows=1000.00 loops=1)
         ->  Bitmap Heap Scan on guest_participant g (actual rows=1000.00 loops=1)
         ->  Aggregate (actual rows=1.00 loops=1000)
               ->  Index Scan using team_instance_pkey on team_instance ti (actual rows=1.00 loops=50000)
 Execution Time: 74.446 ms
```

- The heavy owner with 4,000 orphans and 1,000 played guests, search `""`: 44,104 buffers and 21 ms, generic, every page.
- With the custom plan (the ordered walk), the 1,000×50 owner costs 0.9 ms.

**Scenario.** A logger who has reused a few hundred guests many times types into the guest field. Each debounced keystroke runs the first-page query. Once the connection's statement has gone generic, each keystroke reads every game of every matching guest: tens to hundreds of milliseconds, growing with the logger's history. No test sees it, because the Task 1 EXPLAIN pins the custom plan (Finding 1).

**Smallest change to the plan.** Filter by existence below the `LIMIT`, and count only the page rows above it. One shape serves both methods; the second adds the row comparison inside the subquery.

```sql
SELECT p.id AS "id", p.display_name AS "displayName", p.added_by_user_id AS "addedByUserId",
       p.sort_name AS "sortName", c.game_count AS "gameCount"
FROM (
    SELECT g.id, g.display_name, g.added_by_user_id, lower(g.display_name) AS sort_name
    FROM guest_participant g
    CROSS JOIN LATERAL (
        SELECT 1 FROM team_instance_guests tig WHERE tig.guest_participant_id = g.id
        UNION ALL
        SELECT 1 FROM individual_participant ip WHERE ip.guest_participant_id = g.id
        LIMIT 1
    ) on_a_game
    WHERE g.added_by_user_id = :ownerId
      AND g.source = 'ORGANIZER'
      AND starts_with(lower(g.display_name), lower(:search))
      -- findOwnedGuestsAfter only: AND (lower(g.display_name), g.id) > (:afterName, :afterId)
    ORDER BY lower(g.display_name), g.id
    LIMIT :limit
) p
CROSS JOIN LATERAL (
    SELECT count(DISTINCT x.game_id) AS game_count
    FROM (
        SELECT ti.game_id FROM team_instance_guests tig JOIN team_instance ti ON ti.id = tig.team_instance_id
        WHERE tig.guest_participant_id = p.id
        UNION ALL
        SELECT ip.game_id FROM individual_participant ip WHERE ip.guest_participant_id = p.id
    ) x
) c
ORDER BY p.sort_name, p.id
```

- **Why `LATERAL … LIMIT 1` and not `EXISTS … OR EXISTS`.** A lateral is always a per-row nested loop. `EXISTS` can be turned into a hashed subplan that scans the whole child table.
- **What the existence probe costs.** One index-only probe that stops at the first row. A team attachment proves a game, because `team_instance.game_id` is NOT NULL.
- **Measured** (same owners, generic plan):
  - the 1,000×50 owner: 6,842 buffers and 3.9 ms (was 256,031 and 74 ms);
  - the 4,000-orphan owner: 35,263 buffers and 14 ms (was 44,104 and 21 ms).
- **Same results as the original.** Same rows and counts, including tied names across a cursor. Guest 4001, attached to both teams of 1,000 games, counts 1,002 distinct games in both forms.
- **Plan in its ordered shape:** `Nested Loop → Limit → Nested Loop(Index Scan on guest_participant_owner_name_idx, Limit→Append of two Index Only Scans)`, then the count for 11 rows. There is no sort above it.
- **Update D13 and DC1.** Each owner row scanned costs one index-only existence probe. Only the ≤ `first + 1` page rows are counted, and each costs one row per game. The worst case is bounded by the owner's guest count times one probe. Today it is the owner's total guest participations.
- **Tests.** Task 1's tests all still apply. `findOwnedGuests_guestOnNoGame_excluded` now catches a dropped existence lateral. The required mutation "`count(x.game_id)`" still bites.

---

## Minor

### 3. `ownerNameIndex_replacesTheOwnerIndex` expects an index definition PostgreSQL does not print.

**Plan section.** Task 1, `GameRecordingSchemaTest` (`:564-566`): "indexdef names `(added_by_user_id, source, lower((display_name)::text), id)`".

**Evidence.** `display_name` is `TEXT` (`V1:58`), so there is no cast:

```
CREATE INDEX guest_participant_owner_name_idx ON public.guest_participant USING btree (added_by_user_id, source, lower(display_name), id)
```

The `::text` form appears only for `varchar` columns.

**Scenario.** The test fails against a correct V1.

**Change.** Expect `(added_by_user_id, source, lower(display_name), id)`. Better still, add `guest_participant` to the pattern of `LeagueGameIndexCoverageTest.everyForeignKeyColumn_isLeadingColumnOfAnIndex` (`pg_index.indkey[0] = conkey[1]`). That asserts what actually matters: the FK cascade from `playground_user` keeps a leading index.

### 4. `Game.viewerTag`'s batch is not "served by the PK" in practice, and in a generic plan it reads every tag the viewer has.

**Plan section.** D8 (`:355`, "served by the PK"), D13 (`:469`).

**Evidence.** Hibernate renders `findById_UserIdAndId_GameIdIn` as `user_id = ? AND game_id IN (?, …)`. The planner prefers `game_tag_user_idx (user_id)` and filters `game_id`. In the generic plan it always does: the estimate is the average tags per user. The run below is a viewer with 10,000 tags and a page of 20 games:

```
-- generic
 Bitmap Heap Scan on game_tag gt (actual rows=20.00 loops=1)
   Filter: (game_id = ANY (ARRAY[$2, …, $21]))
   Rows Removed by Filter: 9995
   ->  Bitmap Index Scan on game_tag_user_idx (actual rows=10015.00 loops=1)
 Execution Time: 3.463 ms
-- custom
 Index Scan using game_tag_pkey on game_tag gt (actual rows=20.00 loops=1)
   Index Cond: ((game_id = ANY ('{300001,…}'::bigint[])) AND (user_id = '7'::bigint))
 Execution Time: 0.040 ms
```

**Scenario.** A very active player opens their game list with `viewerTag` selected. Each page reads all of their tags. The client follow-up says to select `viewerTag` only on the game page (one game), which limits the damage. The API does not enforce that.

**Change (optional, a one-line DDL in B2b-2).** Replace `game_tag_user_idx ON game_tag (user_id)` (`V1:466`) with `game_tag_user_game_idx ON game_tag (user_id, game_id)`.
- It still leads with `user_id` for `fk_game_tag_user`'s cascade.
- Both plan shapes then get `user_id = $1 AND game_id = ANY(…)` as an Index Cond.

If the plan keeps the current index, change D8's comment to "served by `game_tag_user_idx`; reads all of the viewer's tags".

### 5. A NUL character in `search` or in a forged cursor's `name` becomes a top-level INTERNAL error, not BAD_REQUEST.

**Plan section.** D5 argument checks (`:297-301`), D4 cursor checks (`:280-282`).

**Evidence.**
- JSON allows `"\u0000"`, so the GraphQL layer delivers a Java `String` containing `\0`.
- pgjdbc refuses to bind such a string ("Zero bytes may not occur in string parameters"; PostgreSQL `text` cannot hold `\0`).
- That surfaces as a `DataAccessException`, which `GraphQLExceptionAdvice` does not map to BAD_REQUEST. Hibernate also logs it at WARN.
- This is pgjdbc's documented behaviour. I did not run it here, because psql cannot send a zero byte.

**Scenario.** A client sends `guests(search: "a\u0000")`. The response is an INTERNAL error and a WARN line, where every other bad argument gets a fixed BAD_REQUEST.

**Change.**
- The controller check that rejects `search` over 100 characters also rejects one containing `'\0'`, with the same style of fixed message.
- The service's cursor check treats a `name` containing `'\0'` as "Invalid cursor.".
- Add one controller test.

### 6. D12 should say what a dismiss racing a re-add does, and the race test should cover it.

**Plan section.** D12 (`:460-461`), Review Focus 6, Task 6 `dismissRacingRemoval_…`.

**Evidence.**
- **Racing a removal.** I held a `DELETE` of the tag in session A and ran the plan's `UPDATE … AND dismissed_at IS NULL` in session B. B waited about 2 s, then returned `UPDATE 0`, and no tag was left. That is exactly D12.
- **Racing a re-add.** Session A held an uncommitted `INSERT` of a new tag (a re-add). B's update returned `UPDATE 0` in 1 ms without waiting. The new tag stayed undismissed after A committed.
- **Why.** Under READ COMMITTED, an `UPDATE` never waits on an uncommitted insert.

**Scenario.** A friend taps Dismiss while an organizer is putting them back on the game. The dismiss "succeeds", and the re-added note shows undismissed. This is consistent with Q2, since it is a new note. D12, however, describes only the opposite order ("a dismiss that lands after a re-add dismisses the new note").

**Change.** Add one line to D12: "a dismiss that runs while a re-add is uncommitted updates nothing and does not wait; the new note shows." No code change.

### 7. Two claims in D13 and in "Could not be determined" can be closed now.

**Plan section.** "Could not be determined" (`:1019-1020`), R1, R4, D3 alias note (`:250`).

**Evidence.**
- **Row comparison as an Index Cond.** It is one, as shown in Findings 1 and 2, in both custom and generic plans, as `Index Scan` and `Bitmap Index Scan`. The `varchar` parameter is cast in place (`ROW(($3)::text, $4)`) and does not block it.
- **Native interface projection with quoted camelCase aliases.**
  - The mapping works.
  - Hibernate 7.4.15's `NativeQueryTupleTransformer$NativeTupleImpl` lowercases aliases when it stores them and when it looks them up (`String.toLowerCase(Locale)` in both `get(String)` paths). So the lookup is case-insensitive, and quoting is harmless but not needed.
  - The repository already relies on this with unquoted aliases: `GameResultRepository.findStandingsRawRows` (`as gameId`, …), asserted through the getters in `GameResultRepositoryTest:160-164`.

**Change.** Move both items from "Could not be determined" to Findings. Keep `findOwnedGuests_projectionReadsEveryField`. D3's sentence on quoting can say "quoted for readability; Hibernate matches aliases ignoring case".

---

## What to measure before merge

Run against a copy of V1 with the realistic shape above. The scripts in the scratchpad folder load it in under a minute.
- Both page queries (or Finding 2's shape) with `EXPLAIN (ANALYZE, BUFFERS)`, under `plan_cache_mode = force_custom_plan` and `force_generic_plan`, for:
  - a typical owner (20 guests);
  - an owner with 4,000 orphans whose names sort first;
  - an owner with 1,000 guests × 50 games;
  - search `""`, a 2-letter prefix, and a prefix that matches nothing.
- Target: under 5 ms and under 10k buffers per page in every cell. The plan as written fails the 1,000×50 generic cell (74 ms, 256k buffers). Finding 2's shape passes it (3.9 ms, 6.8k buffers).
- The `viewerTag` batch for a viewer with 10,000 tags, in both plan modes (Finding 4).

---

## Checked and found sound

**SQL and DDL validity.**
- D2's DDL is valid. Its name follows `<table>_<what>_idx` (`team_instance_game_name_id_idx`).
- D3's SQL is valid PostgreSQL 18 as a Spring Data native query:
  - `starts_with`, `CROSS JOIN LATERAL`, `count(DISTINCT …)` and the row comparison all parse;
  - every table and column exists (`V1:56-70`, `:375-448`);
  - JSqlParser is not on the classpath, so Spring Data does not rewrite or reject the native SQL;
  - `:limit` (int) binds to `LIMIT`, `:afterId` (Long) to `bigint`, and the `String` parameters to `varchar`, which is cast to `text` without loss of index use.
- Tied names: `"Sam"`, `"sam"` and `"SAM"`, after `('sam', 1)`, return ids 51 and 101. `%` and `_` in the search are literal under `starts_with`.

**The index swap.**
- Nothing in Java queries `guest_participant` by `added_by_user_id`. The only user of the old index is `fk_guest_participant_added_by`'s cascade from `playground_user`, and there is no account-deletion path today.
- The new index leads with `added_by_user_id`. The RI cascade query `DELETE FROM ONLY guest_participant WHERE $1 = added_by_user_id` uses it (`Bitmap Index Scan on guest_participant_owner_name_idx`).
- Roster paths look guests up by PK (`findAllById`, `findWithGuestsByIdIn` through `team_instance_guests`). They are untouched.
- Size: 27 MB against 3 MB for the old deduplicated single-column index at 405k rows. Rows are insert-only, so there is no write amplification worth noting.
- The `ORDER BY` and the row comparison use exactly the index expression `lower(display_name)` with the default collation, so the order comes from the index.
- The prefix stays a Filter, as the plan says. Under `en_US.utf8` a `btree` cannot range-scan a prefix.
  - A `COLLATE "C"` index does turn `starts_with` into `>= 'sa' AND < 'sb'`, but only for literals, so never in a generic plan.
  - It would also re-sort the list into byte order ("émile" after "zoe").
  - Not worth it. Q4's recommendation stands.

**`gameCount`.**
- `count(DISTINCT game_id)` counts a guest on both teams of a game once, as verified (guest 4001: 1,002).
- Two singles rows for one guest in one game are impossible (`individual_participant_game_guest_uq`).
- Both probes use `team_instance_guests_guest_id_idx` and the partial `individual_participant_guest_id_idx`. The strict `=` implies the partial predicate.
- **Privacy.** Not a problem today. An `ORGANIZER` guest is attached only by its owner: `logGame`, and `addGuestToTeamInstance`, which always creates a new guest owned by the principal (`GameParticipantServiceImpl:280-281`). So the count can only show that games the owner put the guest on still exist.
- **For B2c.** Once another manager can detach a guest (`removeGuestFromTeamInstance`), the owner's count would reveal an edit to a game they may no longer open. Decide that in B2c. It is a count only.

**Guest reuse in `logGame`.**
- One query: `findByIdInAndAddedByUserIdAndSource` becomes `Index Scan using guest_participant_pkey`, with `Index Cond: id = ANY(…)` and `Filter: added_by_user_id = $4 AND source = $5`. Missing, foreign and RSVP ids fail the same predicate in the same statement.
- No lock is needed:
  - owner and source are never updated, and rows are never deleted (no account-deletion path);
  - the attachment inserts take `FOR KEY SHARE` on the guest row at flush, compatible with any number of concurrent reuses;
  - deleting the guest's only game cascades the attachment rows, not the guest, so there is no conflict;
  - `logGame` holds no other game's lock.
- No unique constraint is reachable on an expected path:
  - the duplicate check runs before any read, so `individual_participant_game_guest_uq` and `team_instance_guests_pkey` cannot be hit;
  - the managed instance from the one query is the only Java instance of that row in the persistence context, so the identity `Set` holds it once;
  - so B2a-2's "no expected path reaches a constraint" (Hibernate's WARN-with-DETAIL) still holds.

**`viewerTag` and `addedBy`.**
- `viewerTag`:
  - one query per request, gated to recorded games and to signed-in viewers;
  - tags are written only on recorded games (`RecordedGamePlayers.added` is called from `logGame` and from `UserRosterCommands` on recorded games), and recording is never undone;
  - `addedAt` = `created_date` is never null, because tags are inserted through the entity, whose `AbstractTimestampEntity` initialiser and auditing listener set it.
- `addedBy`:
  - one `getUsers` PK lookup;
  - the block set comes from the request's `BlockedUserContextImpl`, loaded once by `blocker_id = ? OR blocked_id = ?`, both indexed (`user_block_blocker_blocked_ux`, `user_block_blocked_id_idx`).

**`dismissGameTag`.**
- **The statement.** The bulk JPQL is valid against the mapped names: `dismissedAt`, `lastModifiedDate` and `lastModifiedBy` come from `AbstractTimestampEntity` / `AbstractAuditingEntity`. `t.id.gameId` is the same path `deleteForGameAndUsers` uses.
- **Plan.** `Index Scan using game_tag_pkey`, `Index Cond: game_id = $3 AND user_id = $2`, `Filter: dismissed_at IS NULL`. It locks one row, the caller's own, `FOR NO KEY UPDATE`. No FK columns change, so no RI checks run.
- **Locking.**
  - The dismiss takes no other lock, and the update is its last statement. It can therefore wait on a removal (which holds the game lock, then deletes the tag), but never the other way round, so there is no cycle. This is consistent with the documented order game → … → `game_tag`.
  - `deleteGame`'s cascade waits on a dismiss that updated first, and the dismiss commits at once.
- **Persistence context.**
  - Auditing columns are set in the statement, and `created_*` is untouched, which is correct.
  - Leaving out `clearAutomatically` is right: clearing would detach the `Game` the mutation returns.
  - Nothing loads the tag before the update in that transaction, so no stale managed `GameTag` exists.
  - The response's `viewerTag` is a fresh select after commit.
- **No row.** It returns 0, and the plan ignores the count (DC7).
- **Racing `deleteGame`.** If the dismiss waits on `deleteGame`, it returns the `Game` it loaded before the delete. Nested resolvers then find no children. This is the same as every mutation that returns a game, and harmless.

**Transactions and isolation.**
- `me.guests` is one statement in a read-only transaction, so each page is a consistent snapshot. Counts may move between pages, which is harmless.
- The `guestAddedBy`, `viewerTag` and `getUsers` batches run in their own repository read transactions after the main fetch. A tag added or removed in between only changes what the next read shows.
- `logGame` and `dismissGameTag` are single transactions. Under READ COMMITTED the dismiss `UPDATE` re-checks its predicate on the latest row version, as demonstrated above.

**Schema conventions.** The only DDL is the index swap. It needs no new table, column, CHECK, NOT NULL or audit column.
