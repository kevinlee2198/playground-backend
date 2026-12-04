# B1 plan: database review (plan-B1.md D1, D6, D7, D8, Task 6 run early)

Reviewer seat: `.claude/agents/database-reviewer.md` (postgres-patterns). Worktree `playground-backend-b1` @ `20482f73`.
Everything below was **run** on PostgreSQL 18.3 + PostGIS 3.6.2 (`postgis/postgis:18-3.6`, server defaults: `jit=on`,
`work_mem=4MB`, `shared_buffers=128MB`, all reads warm, one warm-up execution before each `EXPLAIN (ANALYZE, BUFFERS)`)
unless a line says *reasoned*. Scripts and logs: `.superpowers/sdd/plan-B1/explain/` (index at the end).

## Verdict

**Ready with changes.** No result is wrong: every feed form and every clause-10 form returns the same set as an
independent set-logic reference on both seeds, and D1 is exactly the design's rule. But the feed shape D6 passes the
plan's own pass rule and still costs **0.47–0.54 s per page at 1× and 0.38–0.87 s at 10×**, of which 90–95% is JIT
compilation. A small rewrite of D6 (uncorrelated `IN` under the `OR`, including the PRIVATE check) is equivalent row for
row and costs **10–24 ms at 1× and 12–79 ms at 10×**, needs no index, and is the shape B4's ordered index serves best.
Task 6's pass rule and its clause-10 query must change so they can see this.

---

## Critical

None.

## Important

### I1. D6 as written costs ~0.5 s per page, almost all of it JIT; replace it with D6′ (uncorrelated `IN` under `OR`)

**Evidence.**
- D6, dense viewer with blocks, page 1, 1× (`x1/feed-d6-dense_blocks-page1.log`):
  ```
  Limit  (cost=1202779.60..1202779.65 rows=21 width=16) (actual time=498.905..498.922 rows=21.00 loops=1)
    Buffers: shared hit=15047
    ->  Sort ... (actual time=104.399..104.414 rows=21.00 loops=1)
  ...
                 Filter: (((visibility <> 'PRIVATE'::text) OR (ANY (id = (hashed SubPlan 6).col1)) OR ... AND ((ANY (id = (hashed SubPlan 2).col1)) OR (ANY (id = (hashed SubPlan 4).col1))))
  ...
  JIT:
    Functions: 150
    Options: Inlining true, Optimization true, Expressions true, Deforming true
    Timing: Generation 3.527 ms (Deform 1.255 ms), Inlining 17.338 ms, Optimization 253.910 ms, Emission 195.995 ms, Total 470.770 ms
  Execution Time: 501.850 ms
  ```
  The real work finishes at 104 ms (the Sort) — 33 ms with `jit=off` (`x1/extra/jitoff-d6-dense-page1.log`) — and JIT adds 471 ms.
- Same at 10×: 870 ms (`x10/feed-d6-dense_blocks-page1.log`, plan cost 56,101,849); sparse viewer 405 ms for an 11-game feed (`x10/feed-d6-sparse_blocks-page1.log`, JIT 391 ms). Generic plans (what pgjdbc runs after 5 executions) are the same: 515–560 ms (`*/feed-generic-d6-*.log`).
- **Why.** PostgreSQL turns a correlated `EXISTS` that cannot be pulled up (here, because it is under `OR`) into an
  `AlternativeSubPlan`: a per-row plan and a hashed plan, chosen later in `setrefs.c`. The executor does pick the
  hashed one (every `follow` / `user_preferences` node shows `loops=1`), but `cost_qual_eval` costs the
  *first* alternative, the per-row plan. The top-level cost therefore comes out as rows × per-row-subplan cost
  (1.2 M at 1×, 56 M at 10×), above `jit_inline_above_cost` and `jit_optimize_above_cost` (both 500,000), so every call
  pays full LLVM inlining and optimisation. The PRIVATE check (`FollowingActivityFeedServiceImpl.java:57-75`) has the same
  pattern, which is why even D7 gets JIT (343 k at 1×; 495,940 at 10×, **just under** the 500 k optimisation threshold).
- An **uncorrelated** `g.id IN (SELECT …)` under `OR` is planned directly as a hashed SubPlan and costed as one. Changing
  both the participation test and the PRIVATE check that way ("D6′", `*/variants/noidx-d6in_privin-*.log`):
  ```
  Limit  (cost=3619.05..3619.10 rows=21 width=16) (actual time=23.324..23.347 rows=21.00 loops=1)   -- 1x, dense, page 1
  Execution Time: 23.457 ms        (no JIT)
  Limit  (cost=22140.35..22140.40 rows=21 width=16) (actual time=74.827..75.192 rows=21.00 loops=1) -- 10x, dense, page 1
    ->  Seq Scan on game g ... Filter: (((ANY (id = (hashed SubPlan 1).col1)) OR (ANY (id = (hashed SubPlan 2).col1))) AND ((visibility <> 'PRIVATE'::text) OR (ANY (id = (hashed SubPlan 3).col1)) ...
  Execution Time: 75.376 ms        (no JIT)
  ```
  Rewriting only the participation test is not enough: `d6in` (PRIVATE check unchanged) still costs 343 k / 3.9 M and
  runs 71 ms / 819 ms with JIT (`*/variants/noidx-d6in-*.log`).
- **Equivalence.** D6′ returns the same ids **in the same order** as D6 over the whole result (no LIMIT) for the dense
  viewer (6,839 rows at 1×, 15,001 at 10×) and the sparse viewer (11) (`*/variants/variants-summary.tsv`, "equivalence" lines).
- **Why D6′ and not D7.** Without an ordered index D7 is close (1×: 67–80 ms with JIT, 27 ms without; 10×: 129–137 ms),
  and the sparse viewer is cheapest with D7 at 10× (0.3–0.5 ms vs 12 ms). But:
  - D7's cost already sits at 495,940 at 10×; a little more data adds the full ~300–400 ms JIT optimisation.
  - With a B4-like ordered index (a temporary `game (start_date, id)` and the row-comparison keyset), D7 does not walk the
    index well: at 1× `Nested Loop … Join Filter: (g.id = ti.game_id) Rows Removed by Join Filter: 121579`
    (33 ms, `x1/extra/idx-jitoff-d7-dense-page1.log`), and with the PRIVATE check rewritten it ignores the index and
    sorts (81 ms at 10×, `x10/variants/idx-d7_privin-dense-page1.log`). D6 and D6′ become
    `Limit → Nested Loop Anti Join → Index Scan Backward using tmp_game_start_id_idx` with hashed-SubPlan filters:
    19–23 ms at 1×, 51–53 ms at 10× dense, and stop after 21 qualifying rows.

**Change in the plan.**
1. D6: replace the participation `EXISTS … OR EXISTS …` with
   ```sql
   WHERE (
     g.id IN (SELECT ti.game_id FROM team_instance ti
              JOIN team_instance_members tim ON tim.team_instance_id = ti.id
              WHERE tim.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL <FOLLOWED_WITH_HISTORY_SHOWN>))
     OR g.id IN (SELECT ip.game_id FROM individual_participant ip
                 WHERE ip.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL <FOLLOWED_WITH_HISTORY_SHOWN>))
   )
   ```
2. Drop "the PRIVATE check, byte-for-byte" and use the equivalent uncorrelated form:
   ```sql
   AND (
     g.visibility != 'PRIVATE'
     OR g.id IN (SELECT gm.game_id FROM game_member gm WHERE gm.user_id = :userId)
     OR g.id IN (SELECT ti2.game_id FROM team_instance ti2
                 JOIN team_instance_members tim2 ON tim2.team_instance_id = ti2.id WHERE tim2.user_id = :userId)
     OR g.id IN (SELECT ip2.game_id FROM individual_participant ip2 WHERE ip2.user_id = :userId)
     OR g.id IN (SELECT gi.game_id FROM game_invitation gi
                 WHERE gi.invitee_id = :userId AND gi.status IN ('PENDING', 'ACCEPTED'))
   )
   ```
   (`g.id` and every selected `game_id` are NOT NULL, so `IN` and `EXISTS` agree.) Add a guard test in Task 4 for a
   PRIVATE game that reaches the feed only through an `ACCEPTED` invitation and one only through `game_member`; today's
   feed tests do not cover the PRIVATE paths (R13).
3. The owner-block `NOT EXISTS` stays as written: it is a top-level conjunct and becomes an anti-join (`Hash Anti Join`
   / `Nested Loop Anti Join` on `game_member_game_user_uq`), costed correctly.
4. D7: keep it only as the documented alternative, and if it is ever taken, with the PRIVATE check in the form above.
   Say in the PR that B4 should keep the D6′ filter shape over its index (evidence above).
5. Optional, separate decision for the owner: `jit = off` for the application's connections (for example
   `options=-c jit=off` in the JDBC URL) would remove this class of cost everywhere, including the pre-existing case in
   M4. B1 should not depend on it.

### I2. Task 6's pass rule and its clause-10 query cannot detect I1 or the OR form's cost

**Evidence.**
- D7's pass rule ("no `playground_user`, every `follow` / `user_preferences` scan at `loops=1`") **passes D6**:
  `Index Only Scan using follow_follower_following_ux on follow f … (actual time=0.033..0.053 rows=300.00 loops=1)`
  and `Seq Scan on user_preferences up … loops=1` (`x1/feed-d6-dense_blocks-page1.log`), at 502 ms.
- DC1 and DC3 predict per-row SubPlans for `EXISTS` under `OR`. On PG 18 they are hashed (`loops=1`) for the feed and for
  the design's clause-10 OR form alike; the cost is the JIT that their inflated estimate triggers (I1).
- Task 6 step 5's query (`game_status = 'SCHEDULED' … LIMIT 21`) gives 0.11 / 0.15 / 0.24 ms for today / D1 / OR form at
  1× (`x1/clause10-step5-*.log`): it stops after 21 rows and cannot tell the forms apart. Unselective full results do:

  | clause 10, full result (count) | today | D1 | OR form |
  |---|---|---|---|
  | myGames, 1× | 24.1 ms (JIT 18.8), 385 buf | 30.6 ms (JIT 24.6), 440 buf | **328.4 ms (JIT 321.5)**, 440 buf |
  | myGames, 10× | 211.3 ms (JIT 180.3), 1,119 buf | 252.3 ms (JIT 226.5), 1,031 buf | 319.1 ms (JIT 292.2), 1,031 buf |
  | Discover (no filter), 10× | 21.8 ms, 338 buf | 21.4 ms, 676 buf | **148.3 ms (JIT 129.3)**, 676 buf |
  | SCHEDULED, 10× | 6.7 ms, 1,337 buf | 7.3 ms, 1,675 buf | **158.4 ms (JIT 150.6)**, 10,445 buf |

  D1's plan is what DC1 wants: `Merge Anti Join (g.id = gm.game_id)` whose inner side is
  `Merge Anti Join (gm.game_id = ip.game_id)` over `Hash Right Anti Join (ti.game_id = gm.game_id)`, each computed once
  over the 178–184 blocked-owner rows (`x10/clause10-Discover-D1-full.log`). The OR form becomes
  `Index Only Scan using game_pkey … Filter: (… (NOT (ANY (id = (hashed SubPlan 10).col1))) OR (ANY …)` with cost 809,637
  and full JIT (`x1/clause10-myGames-OR-full.log`).

**Change in the plan.**
- D7's pass rule becomes: (a) no `playground_user`; (b) every `follow` / `user_preferences` node `loops=1`; (c) the
  top-level plan cost is below `jit_above_cost` (100,000) **or** the `JIT:` block shows `Inlining false, Optimization false`
  and execution time is within 2× of the same query under `SET jit = off`; (d) no `EXISTS` under an `OR` (grep the query
  text). Record execution time, JIT total and shared buffers for page 1 and a deep page, dense and sparse viewers.
- Task 6 step 5 runs each clause-10 form as `SELECT count(*)` over (i) `myGames` for the viewer and (ii) the unfiltered
  Discover list, besides the LIMIT 21 query, and judges by execution time and JIT.
- DC1 and DC3: replace "per-row SubPlans" with "an `AlternativeSubPlan` whose per-row alternative is what the planner
  costs, which pushes the plan past the JIT thresholds"; the rulings stand (D1 for clause 10; D6′ for the feed).

### I3. DC4 is worse than stated: today's "people you follow" also lists the same person several times

**Evidence** (`x1/d8.log`, `x10/d8.log`; batch = the dense viewer's 20 feed games):
- Today's query returns **166 rows but only 34 distinct (user, game) pairs** at 1× (116 / 19 at 10×). Example:
  `('69','15')` repeated. The `GROUP BY u.id, COALESCE(...), ti.game_id, ip.game_id` keeps one group per
  (team game, singles game) pair of the cross product, so a followed user with *m* singles rows appears *m* times on each
  of their team games, and the duplicates eat the cap of 10. The service appends every row
  (`FollowingActivityFeedServiceImpl.java:196-201`), so the card shows the name repeatedly.
- DC4 itself is confirmed with a seeded example: sparse viewer 1005 follows F1 = 1001, who is on team game 101 and plays
  singles games 107 and 108. Today: `[['1001','101'], ['1001','101'], ['1002','102']]` (F1 twice on 101, never on 107/108).
  D8: `[['1001','101'], ['1002','102'], ['1001','107'], ['1001','108'], ['1002','117']]`.
- Over the 20-game batch, D8-without-the-history-join returns 18 pairs today misses and none that today returns and it
  does not.
- D8 behaves as claimed: `UNION` removes duplicate pairs, `WHERE p.user_id IN (…)` is applied before the window
  (`Run Condition: (row_number() OVER w1 <= 10)`, `Window: … PARTITION BY ti.game_id ORDER BY tim.user_id`), the outer
  `ORDER BY game_id, rn` returns each game's nodes ascending by user id, and both branches use
  `team_instance_game_name_id_idx` / `individual_participant_game_id_idx` with `game_id = ANY (…)`.
  **0.57 ms / 151 buffers vs 35.9 ms / 602 at 1×; 1.66 ms / 318 vs 66.0 ms / 24,001 at 10×.**

**Change in the plan.** Add the duplication to R7 / DC4 and one test to Task 5:
`followedPlayerWithTwoSinglesGames_isListedOnceOnTheirTeamGame` (F on team game G1 and singles games G2, G3 →
G1's nodes == [F]; *catches: today's cross-product grouping*). The `capsAtTen…` guard does not catch it.

### I4. D3's "at most two queries per batch" is two repository calls, not two SQL statements *(reasoned from the mappings, not run)*

**Evidence.** `UserPreferences.playgroundUser` is `@OneToOne` (EAGER by default) and `preferredSports` is
`@ElementCollection(fetch = EAGER)` (`UserPreferences.java:33-35, 68-72`); `Follow.follower` / `Follow.following` are
`@ManyToOne(fetch = EAGER)` (`Follow.java:26-33`). No `hibernate.default_batch_fetch_size` is set
(`application.yaml:18-20`). A derived query does not join-fetch these, so Hibernate loads them with secondary selects:
`findByPlaygroundUser_IdIn(n ids)` ≈ 1 + n (users) + n (preferred sports) statements; `findByFollower_IdAndFollowing_IdIn`
≈ 1 + 1 + k. `User.gameHistoryVisible` resolves on every `User` in a list (search results, followers), and the
existing `User.profileVisibility` batch loads the same rows again in the same request.

**Change in the plan.** Either (a) state the real cost and accept parity with `profileVisibility` /
`viewerFollowsUser` (which already pay it), or (b) relax "B1 adds no repository method" for two scalar reads, e.g.
`@Query("SELECT p.playgroundUser.id, p.profileVisibility, p.showGameHistory FROM UserPreferences p WHERE p.playgroundUser.id IN :userIds")`
and `@Query("SELECT f.following.id FROM Follow f WHERE f.follower.id = :followerId AND f.following.id IN :followingIds")`
(names under the `_` convention, `RepositoryQueryNamingConventionsTest` in the run). Either way, pin it in Task 1 with
`mixedBatch_…` asserting the statement count through Hibernate `Statistics`, or drop the "two queries" wording.

## Minor

### M1. The Task 6 seed does not have the shape it describes, and 1× hides the scaling
- "About a third of games involve someone the viewer follows" is arithmetically wrong for 300 of 1,000 users followed and
  7.6 uniform participants per game: measured **8,243 of 10,000 (82%)**; the dense feed is 6,839 games, 68% of the table
  (`seed-explain.log`). At 10× (10,000 users, 100,000 games, same 300 follows) it is 20,359 (20%) and 15,001 in the feed
  (`seed-explain10x.log`), closer to the stated intent.
- Plans keep their top-level shape at 10×, but without an ordered index every page is a full scan + top-N sort, so time is
  linear in the table: D6′ 23 → 75 ms, D7 67 → 136 ms, D6 0.5 → 0.87 s, today 56 s → **statement timeout at 120 s**
  (`x10/feed-before-dense-page1-10x.log`). D7's cost reaching 495,940 (vs the 500,000 JIT threshold) only shows at 10×.
  At 10× the planner also switches the participant-set lookup to `Parallel Seq Scan on team_instance_members` (700k
  rows) with a hash semi-join; at larger sizes it should switch back to `team_instance_members_user_id_idx` probes.
- Still unrealistic in both: uniform participation (no heavy players), every page warm in shared buffers (`hit` only),
  no Cerbos clause.
- **Change:** in Task 6 step 2 use 10,000 users and 100,000 games (or keep 1× and add 10×), correct the "about a third"
  sentence, add the sparse viewer (follows 3 low-activity users, plays in 2 games) and a viewer with an empty block set,
  and include one generic-plan run (`SET plan_cache_mode = force_generic_plan; PREPARE …`). `explain/seed.sql` and
  `explain/load.sh` do all of this and can be reused as they are.

### M2. `findByFollower_IdAndFollowing_IdIn` takes a `Set<Long>`, not a `Collection`
Both repository methods exist with exactly the names the plan uses and both are index-served
(`follow_follower_following_ux (follower_id, following_id)`, `V1:293`; `user_preferences_user_uq (user_id)`, `V1:344`).
`FollowRepository.java:45` declares `findByFollower_IdAndFollowing_IdIn(Long followerId, Set<Long> followingIds)`, so
D3's "ids that reach step 5" must be collected into a `Set`. **Change:** say so in D3.

### M3. Indexes: none missing for B1's predicates; the ordering is not index-served (B4's job)
Every new predicate is served at the seeded scales: `follow_follower_following_ux` (Index Only Scan, `loops=1`),
`game_member_game_user_uq` / `game_member_user_id_idx` (owner block and D1), `team_instance_members_user_id_idx`,
`individual_participant_user_id_idx` (partial, `WHERE user_id IS NOT NULL`, implied by `ip.user_id = :x`),
`team_instance_game_name_id_idx` and `individual_participant_game_id_idx` (D8). `user_preferences` is hash-joined from a
seq scan (10k rows), the planner's choice, not a missing index. No index serves `ORDER BY g.start_date DESC, g.id DESC`
(`game_status_start_date_idx` leads with status), so every feed page scans the whole of `game`. That is what B4's index
fixes. **B1 should not add an index**; "No schema change" holds.

### M4. Pre-existing, outside B1: the `games` builder's `myGames` clause has the same JIT cost
`myGames` (clause 7, four `EXISTS` under `OR`) with today's clause 10, full result at 10×: 211 ms, of which JIT 180 ms
(`x10/clause10-myGames-today-full.log`). With `LIMIT 21` ordered by `id` it is 0.6 ms (merge anti-join stops early), so it
matters for start-date ordering and for small result sets. **Change:** list it under "Not in this pull request" as a
follow-up (same rewrite as I1, or `jit = off`).

---

## Answers to the seven questions

1. **D1 vs OR form vs today.** Plans: today and D1 are anti-joins (`Merge Anti Join` / `Hash Anti Join`); D1's two
   participation tests are pulled up into the inner side as nested anti-joins computed once over the blocked owners' rows.
   The OR form becomes a filter on `game_pkey` with five hashed SubPlans and an inflated cost that triggers full JIT
   (I2's table). **Logically equivalent:** D1 = `NOT EXISTS(blocked owner ∧ ¬plays)` = `¬EXISTS(blocked owner) ∨ plays`,
   because "plays" does not depend on which owner row matched. Checked on seeded edge cases (`*/equivalence-clause10.log`):
   D1 and the OR form return identical sets on all three queries at both scales; D1 minus today is exactly the
   viewer's blocked-owner games where they play (1×: 1687, 5690, 6887, 7534, 8574, 9614): 8574 has **two blocked OWNER rows**
   (901, 903), 9614 has **one blocked and one unblocked owner** (900, 500). The 3 games with **no OWNER row** are in all
   three results. The viewer's editor-only blocked games 5454 and 6494 stay hidden in all three. 150 guest rows with
   **`individual_participant.user_id` NULL** change nothing (`ip.user_id = :viewerUserId` is never true for them). A
   bound NULL viewer would make D1 equal today's clause; the plan emits today's text anyway.
2. **D6 against the pass rule:** it passes as written, wrongly (I2). The `EXISTS` under `OR` are hashed (`loops=1`), not
   per-row; their cost is JIT: D6 page 1 / deep 502 / 539 ms dense and 503 / 486 ms sparse at 1×, 870 / 798 ms and
   405 / 412 ms at 10×, versus D7 67 / 72, 8.6 / 8.4 ms (1×) and 136 / 134, 0.46 / 0.32 ms (10×). **Recommended shape:
   D6′** (I1): 23.5 / 23.9 ms dense, 10.0 / 9.8 ms sparse at 1×; 75.4 / 79.2 ms and 12.4 / 11.8 ms at 10×; with a
   B4-like ordered index 19.5–22.6 ms (1×) and 51–53 ms dense (10×) as `Limit → Index Scan Backward` with hashed filters.
3. **Indexes:** see M3. Nothing to add in B1.
4. **D8:** correct, and much better (I3): fixes DC4 and the duplicates, 60× / 40× faster. `ROW_NUMBER() … ORDER BY
   p.user_id` over the `UNION` behaves as claimed. DC4 is true; seeded example in I3.
5. **Parameter binding:** no way found to produce an unbound, unused or empty-list parameter.
   - Feed: `:userId` is used by every form; `:blockedUserIds` is added together with its clause only for a non-empty set,
     and the keyset is appended with ` AND ` after it (`KeysetQueryBuilder.java:302-303`).
   - Builder: D1 is emitted only when `viewerUserId != null`, and D2 binds `viewerUserId` exactly when a flag clause or D1
     is appended. Cerbos parameters are `cerbos_pN` (`SqlQueryPlanAdapter.java:178`), so they cannot collide.
   - WebSocket anonymous (`id -1`) gets `viewerUserId = -1`, but no block context, so nothing new is bound.
   - Lists are bound as `Set`/`List` values and expanded by Hibernate, as today (`GameQueryBuilder.java:117-122`;
     `findViewerFollowingUsersForGames` guards `gameIds.isEmpty()`). D8 uses `:gameIds` twice, which Hibernate expands
     at both places.
   - *Reasoned, not run:* Hibernate 7 rejects `setParameter` for a name the SQL does not contain and fails on an unbound
     one, so the guarded binding the plan prescribes is required. K3's tests cover both builder variants.
6. **Repository calls:** both exist with exactly those names and both are index-served (M2). The SQL-statement count
   is higher than D3 says (I4).
7. **Seed realism:** see M1. The shapes hold at 10×, the costs scale with the table, and D7 lands on the JIT threshold.

## Results table

Execution time (ms) / shared buffers (all `hit`) / top of plan. Feed pages: `page1` = no keyset; `page2` = after the
20th row; `deep` = after the middle row (1×: row 3,420 of 6,839; 10×: row 7,501 of 15,001); sparse `page2` = after row 5
of 11. Dense viewer = user 1 (300 follows, 60 with history off, 20 without a preferences row, 5 in the block set);
sparse = 1005 / 10005. "+ blocks" appends the owner-block clause with the dense viewer's five ids.

### Feed, 1× (1,010 users, 10,000 games), `x1/`

| form | viewer | page | ms | buffers | top of plan |
|---|---|---|---|---|---|
| today | dense | page1 | 55,736 | 86,159,151 | Limit → Unique → Sort → Seq Scan game, `EXISTS(SubPlan 3)` per row (`loops=10000`, inner `Index Scan … tim … loops=1298758`) |
| today | dense | page2 | 55,879 | 85,924,817 | same |
| today | dense | deep | 27,580 | 42,916,679 | same |
| today | sparse | page1 | 954 | 263,097 | same |
| today | sparse | page2 | 697 | 214,220 | same |
| D6 | dense + blocks | page1 | 502 (JIT 471) | 15,047 | Limit → Sort → Nested Loop Anti Join → Seq Scan game, hashed SubPlans |
| D6 | dense + blocks | page2 | 518 | 15,004 | same |
| D6 | dense + blocks | deep | 539 | 8,045 | same |
| D6 | dense, no blocks | page1 / page2 / deep | 465 / 473 / 526 | 934 / 934 / 983 | Limit → Sort → Seq Scan game |
| D6 | sparse + blocks | page1 / page2 | 503 / 486 | 810 / 877 | as dense |
| D6 | sparse, no blocks | page1 / page2 | 466 / 479 | 768 / 835 | as dense |
| D7 fallback | dense + blocks | page1 / page2 / deep | 66.9 / 69.9 / 72.5 | 976 / 976 / 1,025 | Limit → Sort → Hash Join (g.id = ti.game_id) → Hash Anti Join |
| D7 fallback | dense, no blocks | page1 / page2 / deep | 68.3 / 79.3 / 74.9 | 934 / 934 / 983 | same, no anti join |
| D7 fallback | sparse + blocks | page1 / page2 | 8.6 / 8.4 | 606 / 606 | same |
| D7 fallback | sparse, no blocks | page1 / page2 | 8.4 / 9.3 | 564 / 564 | same |
| **D6′** | dense + blocks | page1 / deep | **23.5 / 23.9** | 1,053 / 1,053 | Limit → Sort → Hash Anti Join → Seq Scan game, hashed SubPlans, no JIT |
| **D6′** | sparse + blocks | page1 / page2 | **10.0 / 9.8** | 694 / 694 | same |
| D6 (`jit=off`) | dense + blocks | page1 / deep | 32.7 / 29.0 | 15,047 / 8,045 | as D6 |
| D6 (`jit=off`) | sparse + blocks | page1 / page2 | 11.4 / 11.7 | 810 / 877 | as D6 |
| D7 (`jit=off`) | dense + blocks | page1 / deep | 27.1 / 26.0 | 976 / 1,025 | as D7 |
| D7 (`jit=off`) | sparse + blocks | page1 / page2 | 9.0 / 9.2 | 606 / 606 | as D7 |
| D6 generic plan | dense + blocks | page1 / deep | 560 / 70 | 976 / 1,025 | Hash Anti Join → Seq Scan / Bitmap Heap Scan game |
| D7 generic plan | dense + blocks | page1 / deep | 39.9 / 34.2 | 31,022 / 27,367 | Nested Loop over HashAggregate (estimate 1,211 vs 7,724 rows) |
| D6′ generic plan | dense + blocks | page1* / deep | 35.3 / 33.4 | 51,031 / 51,012 | no JIT (*keyset `'infinity'`) |

### Feed, 10× (10,010 users, 100,000 games), `x10/`

| form | viewer | page | ms | buffers | top of plan |
|---|---|---|---|---|---|
| today | dense | page1 | **timeout (120 s)** | — | plain EXPLAIN cost 3,989,170: Limit → Unique → Sort → Seq Scan, `EXISTS(SubPlan 3)` |
| D6 | dense + blocks | page1 / page2 / deep | 870 / 838 / 798 | 105,145 / 105,105 / 90,273 | as 1×, full JIT (cost 56 M) |
| D6 | dense, no blocks | page1 / page2 / deep | 775 / 766 / 763 | 74,843 / 74,843 / 75,138 | same |
| D6 | sparse + blocks | page1 / page2 | 405 / 412 | 1,323 / 1,574 | same |
| D6 | sparse, no blocks | page1 / page2 | 377 / 388 | 1,301 / 1,562 | same |
| D7 fallback | dense + blocks | page1 / page2 / deep | 136 / 137 / 134 | 147,897 / 147,852 / 135,755 | Limit → Sort → Hash Anti Join → Nested Loop (Unique → Merge Append), cost 495,940, JIT 43 ms |
| D7 fallback | dense, no blocks | page1 / page2 / deep | 133 / 129 / 130 | 147,835 / 147,790 / 135,693 | same |
| D7 fallback | sparse + blocks | page1 / page2 | 0.46 / 0.32 | 173 / 123 | no JIT |
| D7 fallback | sparse, no blocks | page1 / page2 | 0.35 / 0.32 | 111 / 111 | no JIT |
| **D6′** | dense + blocks | page1 / deep | **75.4 / 79.2** | 74,905 / 75,200 | Limit → Sort → Hash Anti Join → Seq Scan game, no JIT (cost 22,140) |
| **D6′** | sparse + blocks | page1 / page2 | **12.4 / 11.8** | 1,449 / 1,729 | Limit → Gather Merge, no JIT |
| D6 generic plan | dense + blocks | page1 / deep | 515 / 515 | 121,458 / 106,586 | full JIT |
| D7 generic plan | dense + blocks | page1 / deep | 118 / 124 | 160,869 / 165,469 | |
| D6′ generic plan | dense + blocks | page1* / deep | 88.2 / 75.4 | 91,775 / 91,513 | no JIT |

### Feed with a B4-like index `game (start_date, id)` and the row-comparison keyset (temporary, dropped)

| form | 1× dense p1 / deep | 1× sparse p1 / p2 | 10× dense p1 / deep | 10× sparse p1 / p2 | top of plan |
|---|---|---|---|---|---|
| D6 | 21.4 / 22.2 ms (888 / 894) | 14.4 / 13.8 (10,623 / 8,769) | 51.8 / 51.8 (73,810 / 73,783) | 46.9 / 20.9 (100,203 / 43,075) | Limit → Nested Loop Anti Join → Index Scan Backward |
| D6′ | 19.5 / 22.6 (965 / 971) | 13.0 / 12.0 (10,507 / 8,653) | 52.9 / 51.4 (73,810 / 73,783) | 43.4 / 20.5 (100,188 / 43,060) | same |
| D7 | 33.2 / 34.1 (898 / 906) | 23.3 / 20.9 | — | — | Limit → Nested Loop, `Join Filter: (g.id = ti.game_id)`, 121,579 rows removed |
| D7, PRIVATE check rewritten | 26.8 / 25.4 (1,053 / 1,074) | 10.6 / 10.7 | 81.2 / 79.5 (74,905 / 75,097) | 13.4 / 12.2 | Limit → Sort (index unused) |

### Clause 10 (dense viewer 1, blocks {900..904}), `*/clause10-*.log`

| query | form | 1× LIMIT 21 | 1× full count | 10× LIMIT 21 | 10× full count | top of plan |
|---|---|---|---|---|---|---|
| SCHEDULED by start_date (Task 6 step 5) | today | 0.11 (69) | 0.69 (171) | 0.14 (69) | 6.7 (1,337) | Incremental Sort / anti join |
| | D1 | 0.15 (69) | 2.2 (344) | 0.14 (69) | 7.3 (1,675) | same |
| | OR form | 0.24 (66) | 2.3 (1,203) | 0.23 (87) | **158 (10,445), JIT 151** | filter with hashed SubPlans |
| Discover, no filter, by id | today | 0.06 (7) | 2.1 (72) | 0.06 (6) | 21.8 (338) | Merge Anti Join |
| | D1 | 0.14 (26) | 3.6 (245) | 0.12 (18) | 21.4 (676) | Merge Anti Join (nested anti joins inside) |
| | OR form | 1.6 (218) | 20.0 (245) | 0.20 (65) | **148 (676), JIT 129** | Index (Only) Scan game_pkey + filter |
| myGames, by id | today | 1.8 (205) | 24.1 (385), JIT 18.8 | 0.61 (363) | 211 (1,119), JIT 180 | Merge Anti Join |
| | D1 | 1.9 (236) | 30.6 (440), JIT 24.6 | 0.55 (375) | 252 (1,031), JIT 226 | Merge Anti Join |
| | OR form | 2.0 (242) | **328 (440), JIT 322** | 0.79 (422) | 319 (1,031), JIT 292 | Index Scan game_pkey + filter |

Result sets (`*/equivalence-clause10.log`): 1× SCHEDULED today 977 / D1 978 / OR 978; Discover 9,827 / 9,833 / 9,833;
myGames 88 / 94 / 94. 10× SCHEDULED 9,974 / 9,975 / 9,975; Discover 99,817 / 99,822 / 99,822; myGames 89 / 94 / 94.
D1 = OR form everywhere.

### "People you follow on this game" (batch = dense viewer's 20 feed games)

| query | 1× | 10× | top of plan |
|---|---|---|---|
| today | 35.9 ms / 602, 166 rows (34 distinct) | 66.0 ms / 24,001, 116 rows (19 distinct) | Subquery Scan → WindowAgg over follow ⋈ user ⋈ all memberships |
| D8 | 0.57 ms / 151, 41 rows | 1.66 ms / 318, 20 rows | Incremental Sort → WindowAgg (Run Condition rn ≤ 10) → Hash Right Semi Join → HashAggregate over `game_id = ANY` index scans |

### Feed equivalence (`*/equivalence-feed.log`, whole result, no LIMIT)

| viewer | reference (set logic) | D6 | D7 | today + history + block | D6′ |
|---|---|---|---|---|---|
| dense + blocks | 1×: 6,839; 10×: 15,001 | same set, same order | same | same (1×; too slow at 10×) | same (`variants-summary.tsv`) |
| dense, no blocks | 6,982; 15,101 | same | same | same (1×) | — |
| sparse + blocks / no blocks | 11 / 11 | same | same | same (1×) | same |

No duplicates in any form; `DISTINCT` is not needed.

## What was run, and how

- Container `b1-explain-pg` from `postgis/postgis:18-3.6`. V1 loaded **unchanged** into the image's `explain` database
  (`schema.log`, `exit=0`; the image already has `postgis`; V1 creates `pg_trgm` itself). For the two databases actually
  measured, `load.sh` creates the database, runs `CREATE EXTENSION IF NOT EXISTS postgis` (the image installs it only in
  `POSTGRES_DB`) and loads V1 unchanged (`schema-explain.log`, `schema-explain10x.log`, both `exit=0`). The container was
  restarted once (machine restart) and is now removed.
- Seed: `seed.sql` (parameterised; `-v nusers=10000 -v ngames=100000` for 10×), then `ANALYZE`. Shape and counts in
  `seed-explain.log` / `seed-explain10x.log`. (`seed.log` and `seed-run.log` are from a first attempt with a guest-row bug,
  fixed before any measurement.) Edge cases seeded: viewer plays in 5 blocked-owner games (3 team, 2 singles) and is
  editor-only on 2; a game with two blocked owners; a game with a blocked and an unblocked owner; 3 games without an
  owner; 5% of singles games with a guest side; 20% of start dates at midnight (keyset ties); 467 / 5,052 invitations.
- Runners: `run.py` (equivalence, every form × viewer × page, generic plans, clause 10, D8; logs in `x1/`, `x10/`),
  `extra.py` (`jit=off`, temporary ordered index; `x1/extra/`), `variants.py` (D6′ and the other rewrites, with and
  without the temporary index; `*/variants/`). Query texts are copied from the code at `20482f73` and from plan-B1.md;
  psql variables stand in for the named parameters, so the SQL text is unchanged.
- Keyset text appended exactly as the service builds it:
  ` AND (g.start_date < :keyset_start_date OR (g.start_date = :keyset_start_date AND g.id < :keyset_id)) ORDER BY g.start_date DESC NULLS FIRST, g.id DESC NULLS FIRST LIMIT 21`
  (`KeysetConditionBuilder.java:227-286`, `KeysetColumn.java:227-234`).
- Not run: anything in Java (Hibernate parameter behaviour and the EAGER secondary selects in I4 are reasoned from the
  code); the Cerbos `read` plan's SQL clause; cold-cache reads.
