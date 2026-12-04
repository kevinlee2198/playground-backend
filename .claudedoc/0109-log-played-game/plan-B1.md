# 0109 Backend B1: Lists Privacy and Blocking — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Another person's game list (`games(userId: X)`) is empty unless X's profile is visible to the viewer and X's "Show game history" is on, and `User.gameHistoryVisible` says which; the following feed is rewritten game-driven, stops reaching followers through someone whose history is hidden, and never shows a game whose owner has blocked, or been blocked by, the viewer; the "people you follow on this game" list honours the same setting; and a game the viewer plays in stays in every `games` list whatever the block state with its owner.

**Product assumptions (built as the design recommends; design §12):**
- **Q1 = yes.** With "Show game history" off, a person's games also stop reaching their followers' Activity Feeds *through them* (and their name leaves "people you follow on this game"). *Cost of reversing:* drop the `user_preferences` join from one SQL fragment (used by the feed and the list); the profile list stays hidden but each game reappears in followers' feeds because that person played.
- **Q6 = yes.** Games you play in stay in your own lists after you block, or are blocked by, their owner. This changes today's blocking for every game. **Built wider than the question as it was put to the owner** ("My Games, your profile"): design D-L10 (c) applies it to every `games` list the viewer reads, so such a game also shows to that viewer in Discover and in another person's profile list. The PR says so in those words. *Cost of reversing:* delete the two participant `NOT EXISTS` from clause 10 (one clause); a tagged player who blocks the logger can then reach the game only through the old notification.

**Architecture:**
- **One visibility rule (Task 1).** `UserPreferencesService.filterGameHistoryVisible(userIds, viewer)` decides, in at most two queries per batch and without throwing on a missing preferences row, which users' game lists the viewer may see. `User.gameHistoryVisible` resolves from it.
- **The guard (Task 2)** calls the same rule at the top of `GameServiceImpl.getGames` and returns an empty window before any Cerbos plan or SQL.
- **SQL (Tasks 3–5).** `GameQueryBuilder` clause 10 gains the participant exception as a nested anti-join; the feed query and the "people you follow" query share one `followed-with-history-shown` fragment; the feed gets the owner-block anti-join from the `BlockedUserContext` that `FeedController` now passes.
- **Evidence (Task 6).** EXPLAIN (ANALYZE, BUFFERS) of the feed before and after on seeded data (DB-N6), pasted into the PR description.
- **No schema change.** Every table, column and index B1 reads already exists (verified below); `V1__initial_schema.sql` is untouched.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring GraphQL, Spring Modulith, Spring Data JPA / Hibernate 7 (native queries through `KeysetQueryBuilder`), PostgreSQL 18 + PostGIS, Cerbos 0.50 (unchanged), JUnit 5 + Mockito + AssertJ, Testcontainers.

**Spec:**
- `/home/kevinlee/workspace/playground/playground-backend-b1/.claudedoc/0109-log-played-game/design.md`: §2 (F19, F21, F22), **D-L10** (all of it), §5 "privacy (B1)", §9 B1, §10 B1 row and ordering notes, §12 R9, R11, product questions 1 and 6, §15 rows M6, M7, m9, m11, DB-I1, A-N5, DB-N6.
- `design-db-review.md` (same folder): DB-I1, the re-review "Feed" section, DB-N6. `design-adversarial-review.md`: M6, M7, N5, m9, m11.
- `plan-B0.md` (same folder) for conventions.
- Line numbers were taken at `20482f73` (B0 merged as #186) and client `main` @ `61a882d`. The base is now `9701f5df` (#189, comments stripped from five files, none of them in this plan's file map; client `main` @ `4be2aeb`). Locate code by name if a range has moved.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, all inside the worktree. `W:` = `/home/kevinlee/workspace/playground/playground-web-client/`.

## Global Constraints

- **Worktree and branch.** `/home/kevinlee/workspace/playground/playground-backend-b1`, branch `feat/0109-b1-lists-privacy-blocking`, base `9701f5df`. Logs go in `/home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/` (create it once with `mkdir -p`). Diffs against the base use the commit `9701f5df` (in this worktree `origin/main` does not resolve as a single revision).
- **Working directory.** Every command starts with `cd /home/kevinlee/workspace/playground/playground-backend-b1 &&` and uses absolute paths for logs. A subagent's shell starts in another repository and resets between calls.
- **Merge gate: met.** W1a (client: the profile list fetched with auth) had to merge **before** B1 (design D-L10 "Order", adversary m11), or a user with history off would see their own list empty, because the server would see an anonymous viewer. It merged on 2026-12-02 (client `main` @ `4be2aeb`). The PR says the client must be at or after that commit.
- **TDD.** Each task writes its failing tests first and records the RED run. A test that passes before the change is a *guard*, labelled `// guard`, and its passing run is recorded.
- **Mutation note.** Every new non-guard test names the production mutation it must catch (the `catches:` comment in each sketch). The reviewer checks one of them per task by applying the mutation locally and seeing the test fail; the mutation is never committed.
- **Editing.** Source edits use the Edit and Write tools only. No `sed -i`, heredocs, scripts or shell redirection into source files (redirection into the log folder and the EXPLAIN scratch folder is fine). Never `git stash`.
- **Git.** Before each commit run `./gradlew spotlessApply` (no lock) and include its changes to the task's own files. Stage explicit paths, never `.claudedoc/` or `.superpowers/`. One commit per task, with `cd /home/kevinlee/workspace/playground/playground-backend-b1 && git add <paths> && git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`. A denied `git add` or `git commit` is reported, not worked around.
- **One backend test run at a time.** Every test command is `flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test …`, after the `cd` prefix. That is the real lock shared by this session's agents. Compile (`./gradlew compileJava compileTestJava`) and `spotlessApply` / `spotlessCheck` need no lock. Pipe test output to `| tee /home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/<name>.log` and read the log; never re-run to grep. If Testcontainers fails with `initializationError`, Docker Desktop is down: `docker.exe desktop start`, then re-run once.
- **No schema change.** `V1:` is untouched; no Flyway file. Checked: `user_preferences.show_game_history` and `user_preferences_user_uq (user_id)` (`V1:328-345`), `follow_follower_following_ux` (`V1:293`), `team_instance_game_name_id_idx` (`V1:372`), `team_instance_members_pkey` (`V1:379`), `individual_participant_game_id_idx` (`V1:419`), `game_member_game_user_uq (game_id, user_id)` (`V1:137`) and `game_member_user_id_idx` (`V1:142`) serve every new predicate. The PR says "No DB change".
- **Repository names.** B1 adds no repository method. It calls the existing derived queries `UserPreferencesRepository.findByPlaygroundUser_IdIn` and `FollowRepository.findByFollower_IdAndFollowing_IdIn`, which already follow the `_`-at-every-relation-step rule that `RepositoryQueryNamingConventionsTest` enforces. If a task finds it needs a new derived query, its name puts `_` at every step into a related object and nowhere else, and the task's test run includes `RepositoryQueryNamingConventionsTest`.
- **Module edges unchanged.** `J:core/package-info.java` already allows `user :: service`; `UserPreferencesService` is in `user.service` (a named interface). No `package-info.java` changes; `ModularityTests` runs in the gate.
- **Privacy and logging.**
  - B1 adds no log line. Never log tokens, the ids in a block set, or anything read from a user's block list.
  - The guard answers a hidden list with the same empty connection as "no games" (no error, no `pageInfo` difference).
  - Neither the guard nor `gameHistoryVisible` reads the block set (D3), so neither can tell a caller anything about blocks.
- **Comments.** Add none, unless one is on the keep-list in `.claude/agents/comment-sicko.md` (GraphQL descriptions are; the SDL lines below are part of the schema). Keep existing comments true (for example `// 10. Blocked users filter` stays and stays accurate).
- **Backend `CLAUDE.md`.** `@Autowired` constructors; no wildcard imports or inline fully qualified names; unit tests use `MockitoAnnotations.openMocks(this)` with manual constructor injection, `@Nested` and AssertJ; controller tests extend `AbstractGraphQlTest`; integration tests extend `AbstractIntegrationTest`, create data through mutations, and use an autowired `JdbcTemplate` only where a state cannot be reached through the API (the missing preferences row), as `CoreCancelGameIntegrationTest:47-54` does.
- **PR description** never links `.claudedoc` files and ends with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Nothing is deployed: "deployed" means merged to `main` and pulled locally.

## Review Focus

1. **`games(userId: X)` for an id that matches no user.** Expected: an empty connection, no error, the same as a user with no games (the missing preferences row counts as visible, and the query then finds nothing). Test: `unknownUserId_returnsEmpty_noError` (Task 2).
2. **A second page requested with a cursor after X turned history off.** Expected: empty, no error; the guard runs before the keyset is read. Test: `cursorFromAVisiblePage_afterHistoryTurnedOff_returnsEmpty` (Task 2).
3. **A followed user with no preferences row.** Expected: their games reach the feed and they appear in "people you follow" (`COALESCE(..., TRUE)`). Tests: `followedUserWithoutPreferencesRow_gamesStillInFeed` (Task 4) and `followedUserWithoutPreferencesRow_isListed` (Task 5).
4. **A viewer with a non-empty block set and nothing to show.** Expected: an empty feed, and no SQL built with an empty `IN ()`. Test: `blocksButNothingToShow_returnsEmpty` (Task 4); the builder side by the existing `emptyBlockedUsers_noExtraWhere` guard (Task 3).
5. **A viewer who is only an editor or invitee (not a player) on a game whose owner is in a block with them.** Expected: hidden from their lists, because the exception is for players only (design D-L10 (c), "a game the viewer plays in"). Test: `editorButNotPlayer_onBlockedOwnersGame_hiddenFromMyGames` (Task 3).

---

## Findings (what the code does today)

| # | Path | Today | Evidence |
|---|---|---|---|
| R1 | `games` first step | `GameServiceImpl.getGames` sets `viewerUserId` only for `organizedByMe` / `invitedToMe` / `myGames`, then plans Cerbos `read` and builds SQL. It runs no privacy check for `userId`. | `J:core/service/impl/GameServiceImpl.java:273-321`; `J:core/service/impl/GameQueryBuilder.java:67-75` |
| R2 | `games` second step | `GameController.games` reloads the ids under the Cerbos plan and drops the ones that come back missing. Game `read` rules do not read `blocked_user_ids`, so the second step never undoes clause 10's exception. | `J:core/controller/GameController.java:131-182`; `GameServiceImpl.java:236-271`; `cerbos/policies/game.yaml` (no block term) |
| R3 | `viewerUserId` binding | Bound only when a flag clause uses it ("hoist … to avoid silent parameter collision"). | `GameQueryBuilder.java:30-37` |
| R4 | Clause 10 | `NOT EXISTS (owner ∈ blocked)`, a top-level conjunct, appended only when the set is non-empty. | `GameQueryBuilder.java:117-122` |
| R5 | Block set | Bidirectional, loaded lazily per request into the GraphQL context, for authenticated HTTP requests and for every WebSocket operation. Blocking deletes follows both ways and pending follow requests. | `J:user/service/BlockedUserContextImpl.java:45-67`; `J:configuration/graphql/AuthenticationGraphQlInterceptor.java:79-98`; `J:user/service/impl/FollowServiceImpl.java:295-310` |
| R6 | Feed | `SELECT DISTINCT`, participation through `playground_user u LEFT JOIN … ON ti.game_id = g.id` (correlated inside the join tree), no block filter, no history filter. The keyset is appended with ` AND ` when the SQL contains `WHERE`. | `J:core/service/impl/FollowingActivityFeedServiceImpl.java:38-77, 131-169`; `J:common/repository/keyset/KeysetQueryBuilder.java:293-317` |
| R7 | "People you follow on this game" | `@BatchMapping(typeName = "Game", field = "viewerFollowingUsers")` resolves on every `Game`, not only feed cards. Its query left-joins **all** of a followed user's team memberships and **all** their singles participations, then keys on `COALESCE(ti.game_id, ip.game_id)`: a user with any team membership never matches their singles games, and no `game_id` predicate reaches an index. | `GameController.java:273-297`; `FollowingActivityFeedServiceImpl.java:103-119` |
| R8 | Preferences | `getByUserId` throws `ResourceNotFoundException` without a row. `isProfileVisibleTo(prefs, principal, id)`: not PRIVATE → true; no principal → false; self → true; else `existsByFollower_IdAndFollowing_Id`. The two-argument `isProfileVisibleTo(Long, principal)` has no caller. | `J:user/service/UserPreferencesService.java:39-44, 75-91` |
| R9 | Missing row elsewhere | `User.profileVisibility` and `applyBatchMasking` treat a missing row as PUBLIC; `user(input)` calls `getByUserId` and therefore **errors** for a user with no row. Rows are created synchronously on provisioning. | `J:user/controller/UserPreferencesController.java:82-94`; `UserPreferencesService.java:93-122`; `J:user/controller/UserController.java:62-79`; `J:user/listener/UserPreferencesAutoCreationListener.java:27-33` |
| R10 | What a viewer can already read | `User.profileVisibility` (anyone), `viewerFollowsUser` (the viewer), and `user(input)` returns null when either side has blocked the other. So profile visibility to the viewer is already computable by any client, and each party to a block can already tell it exists. | `UserPreferencesController.java:71-74`; `J:user/controller/FollowController.java:233-259`; `UserController.java:69-71` |
| R11 | Anonymous | HTTP anonymous: `@AuthenticationPrincipal` and the `principal` context value are null, no block context. WebSocket anonymous: the context principal is `SecurityUtil.getAnonymousUser()` (id `-1`). | `AuthenticationGraphQlInterceptor.java:74-87`; `J:common/security/SecurityConstants.java:12` |
| R12 | Client | Profile page fetches the list with the viewer's token when there is one (W1a, client `main` @ `4be2aeb`) and hides private profiles itself; no other caller sends `games(userId)`. `viewerFollowingUsers` is selected by the feed, by Discover and by `loadMoreGames` (My Games and Discover paging). | `W:src/app/[locale]/user/[username]/page.tsx:123-132`; `W:src/app/[locale]/feed/actions.ts:63`; `W:src/app/[locale]/games/page.tsx:182`; `W:src/app/[locale]/game/actions.ts:541` |
| R13 | Existing tests | No integration test covers `games(userId)`, clause 10, feed blocking, feed pagination or `viewerFollowingUsers`. Feed coverage is `FeedIntegrationTest` (2 tests) and `FollowIntegrationTest:716-768` (2). No unit test for `FollowingActivityFeedServiceImpl`. | test scan of `T:` |

## Design corrections

The code wins; each item says what the design says, what the code shows, and the ruling this plan builds.

- **DC1. Clause 10's shape.** D-L10 (c) (`design.md:201-208`) writes the exception as `NOT EXISTS (owner blocked) OR EXISTS (viewer on a team) OR EXISTS (viewer individual)`. Today's clause is a top-level `NOT EXISTS` (`GameQueryBuilder.java:117-122`), which PostgreSQL turns into an anti-join; sublinks under an `OR` are not pulled up, so the design's form becomes `AlternativeSubPlan`s whose per-row alternative is what the planner costs, which pushes the plan past the JIT thresholds *(measured in the plan review: a full My Games result at 10,000 games took 328 ms in the OR form, 322 ms of it JIT, against 31 ms for the nested form; Discover at 100,000 games 148 ms against 21 ms; both forms return the same games)*. **Ruling:** the equivalent nested form, one anti-join, whose inner participation tests run only for games with a blocked owner (D1). It also uses the builder's existing `:viewerUserId` name, not the design's `:viewerId` (R3).
- **DC2. The exception needs the viewer id, which today exists only under three flags** (R1, R3). **Ruling:** `getGames` sets `viewerUserId` whenever a principal exists (the half of D-L4 that B2a-1 would otherwise add); the builder binds it only when a clause uses it (D2).
- **DC3. The feed's expected plan.** The DB re-review expects the participation `EXISTS` to be pulled up as a semi-join (`design-db-review.md:333-335`). The design's query puts the two `EXISTS` under one `OR` (`design.md:184-190`), so they cannot be pulled up. Measured in the plan review: they run as hashed SubPlans (`loops=1`), but are costed per row, and the resulting JIT compilation makes every page take 0.5–0.9 s. **Ruling:** the same predicates as uncorrelated `g.id IN (…)` (D6), 23–75 ms with no JIT; Task 6's pass criterion includes the JIT condition (D7).
- **DC4. `viewerFollowingUsers` has two correctness bugs the design does not mention** (R7): a followed user with any team membership is never listed on their singles games, and a followed user with *m* singles games is listed *m* times on each of their team games, using up the cap of 10 (plan review, seeded: 166 rows for 34 distinct pairs). **Ruling:** Task 5 rewrites the query game-driven (it must add the history join anyway, Q1), with a test that fails on today's query.
- **DC5. "A user with no preferences row lists normally" (§9 B1).** True for the guard and for `gameHistoryVisible` after B1, but `user(input)` itself errors for such a user (R9), so the profile page cannot open for them at all. **Ruling:** B1's tests read `gameHistoryVisible` for that user through `searchUsers`, and `user(input)` is left as is (listed in "Not in this pull request"). Rows are always created on provisioning, so the case is defensive (N5).
- **DC6. `viewerFollowingUsers` is not only "the cards' query".** It resolves on every `Game` (R7), so the history join also applies on game pages and lists. The client selects it on feed, Discover and My Games cards (R12), so all three change: fewer names where a followed player has history off, and followed singles players appear where DC4 hid them. The roster still shows the name. No design change; stated in the schema doc and the PR.
- **DC7. The design suggests going through `isProfileVisibleTo`** (D-L10 (a)). That method queries follows once per user and its `Long` overload throws (R8). **Ruling:** a new batch rule with the same truth table plus the history setting (D3). `isProfileVisibleTo` is unchanged; its unused overload is mentioned, not deleted.
- **Line drift:** no citation the design uses for B1 has moved by more than a few lines (`GameServiceImpl.getGames` is now `:273-321`, `GameController` second step `:159-162`); the rest match.

## Decisions

**D1. Clause 10, exact text** (one line in the builder, shown wrapped):
```sql
NOT EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds)
  AND NOT EXISTS (SELECT 1 FROM team_instance ti JOIN team_instance_members tim ON tim.team_instance_id = ti.id
                  WHERE ti.game_id = gm.game_id AND tim.user_id = :viewerUserId)
  AND NOT EXISTS (SELECT 1 FROM individual_participant ip WHERE ip.game_id = gm.game_id AND ip.user_id = :viewerUserId))
```
- The participation tests correlate to `gm.game_id`, so the outer `NOT EXISTS` stays an anti-join.
- Players only (team member or individual participant). An owner, editor or invitee who does not play gets no exception (Review Focus 5).
- With a non-empty block set and a **null** `viewerUserId` (not reachable from the service, but the builder is public), today's clause is emitted unchanged.
- It applies to every `games` call, Discover included: a viewer sees a blocked owner's public game in Discover if they play in it (D-L10 (c), Q6).

**D2. Viewer id.** `getGames` calls `request.setViewerUserId(principal.id())` for every non-null principal, before the anonymous substitution (the `needsViewerUserId` local goes). In the builder, `needsViewer` becomes "a flag clause or clause 10 will be appended, and `viewerUserId != null`", so `:viewerUserId` is bound exactly when some clause uses it.

**D3. The game-history rule** (`UserPreferencesService.filterGameHistoryVisible`). For each target id, in this order:
1. viewer is a real user (non-null, id not `SecurityConstants.ANONYMOUS_USER_ID`) and the id is the viewer's → visible, decided without a query;
2. no preferences row → visible (matches `User.profileVisibility`, `applyBatchMasking`, and the feed's `COALESCE`);
3. `showGameHistory` false → hidden;
4. `profileVisibility` PUBLIC → visible;
5. PRIVATE: anonymous → hidden; otherwise visible iff the viewer follows the target.
- **Repository calls:** none for an empty input or self only; otherwise one `findByPlaygroundUser_IdIn`, plus one `followRepository.findByFollower_IdAndFollowing_IdIn(viewerId, ids)` (it takes a `Set<Long>`) over only the ids that reach step 5 with a real viewer. These are calls, not SQL statements: the EAGER associations on `UserPreferences` and `Follow` add secondary selects per row, exactly as `User.profileVisibility` and `viewerFollowsUser` already pay. B1 accepts that parity and adds no repository method; the EAGER mappings are listed under "Not in this pull request".
- It uses `FollowRepository` directly, as `UserPreferencesService` already does: `FollowServiceImpl` depends on `UserPreferencesService` (`FollowServiceImpl.java:98`), so calling `FollowService` would make a cycle.
- **It never reads the block set.** What it reveals is: profile visibility to the viewer, already computable from `profileVisibility` and `viewerFollowsUser` (R10); and, newly, **whether X's "Show game history" is on, to anyone whose view of X's profile is not private-gated**. That is the purpose of the field (T7: the profile says why the list is empty). Nothing about blocks, follows other than the viewer's own, or follow requests.

**D4. The guard.** First statement of `getGames(QueryGameRequest, …)`: if `request.getUserId() != null` and `filterGameHistoryVisible(Set.of(userId), principal)` (the **raw** principal, null for HTTP anonymous) does not contain it, return `KeysetWindows.empty()`.
- It runs before the Cerbos plan, the SQL and the keyset, so a cursor is ignored, and the answer is the same empty connection as "no games".
- It applies with every other filter, `myGames` and `nearLocation` included.
- **Blocks are not part of the guard.** Across a block, `games(userId: X)` keeps today's behaviour: X's games except those whose owner is in the block set (clause 10), now with the D1 exception. Only the two parties can observe that, and both can already tell a block exists (R10). An empty list across a block is a product question, not B1 (Questions).

**D5. `User.gameHistoryVisible: Boolean!`** is a `@BatchMapping` in `UserPreferencesController` (which already resolves `User.profileVisibility`, `:71-74`), taking `@ContextValue(required = false) PlaygroundPrincipal principal` like `FollowController.viewerFollowsUser` (`:233-237`). One `filterGameHistoryVisible` call per batch. Not added to `CurrentUser` (always true for yourself).

**D6. Feed query, exact text.** One shared fragment, a `private static final String FOLLOWED_WITH_HISTORY_SHOWN` in `FollowingActivityFeedServiceImpl`:
```sql
SELECT f.following_id FROM follow f
LEFT JOIN user_preferences up ON up.user_id = f.following_id
WHERE f.follower_id = :userId AND COALESCE(up.show_game_history, TRUE)
```
`FEED_QUERY` becomes (the form measured in the plan review as D6′; **no `EXISTS` under an `OR` anywhere**):
```sql
SELECT g.id, g.start_date AS startDate
FROM game g
WHERE (
  g.id IN (SELECT ti.game_id FROM team_instance ti
           JOIN team_instance_members tim ON tim.team_instance_id = ti.id
           WHERE tim.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL <FOLLOWED_WITH_HISTORY_SHOWN>))
  OR g.id IN (SELECT ip.game_id FROM individual_participant ip
              WHERE ip.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL <FOLLOWED_WITH_HISTORY_SHOWN>))
)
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
- **Why uncorrelated `IN`, not `EXISTS`** (plan review, measured on PostgreSQL 18 at 10,000 and 100,000 games): a correlated `EXISTS` under an `OR` is planned as an `AlternativeSubPlan`. The executor runs the hashed alternative, but the planner costs the per-row one, which puts the plan cost at 1.2 M–56 M, past the JIT thresholds, and every page pays about 0.4 s of LLVM compilation (0.5 s per page at 10,000 games, 0.87 s at 100,000). The uncorrelated form is costed as the hashed SubPlan it is: 23 ms and 75 ms, no JIT. Today's PRIVATE check has the same pattern, so it is rewritten too (same predicates: every selected `game_id` is NOT NULL, so `IN` and `EXISTS` agree). Both forms returned the same ids in the same order over the whole result on both seeds.
and, only when the viewer's block set is non-empty, the service appends
```sql
AND NOT EXISTS (SELECT 1 FROM game_member gm
                WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds))
```
binding `blockedUserIds`; otherwise neither the clause nor the parameter exists.
- `DISTINCT` is gone: the outer `FROM` is `game g` alone and every filter is a membership test.
- **Every top-level conjunct is parenthesized**, because `KeysetQueryBuilder` appends the keyset with a bare ` AND ` (R6). An unparenthesized `OR` would bind the keyset to the second disjunct only.
- **No participant exception in the feed:** a game owned by a blocked or blocking account is gone from the feed even when the viewer plays in it (D-L10 (b), ruling 8).
- The viewer's own participation is always in the set, whatever their own history setting.
- Ordering, keyset and cursor are unchanged (`FEED_KEYSET`, `FEED_KEYSET_GAME`); B4 changes them.

**D7. Feed plan evidence (DB-N6, Task 6).** The shape was chosen on evidence before any code (plan review: D6 as first drafted with `EXISTS`, this people-driven alternative, and D6′ were each run at 10,000 and 100,000 games, dense and sparse viewers, page 1 and a deep page); Task 6 re-runs the committed query text to confirm it. Pass, all four: (a) no `playground_user` in the plan; (b) every node that scans `follow` or `user_preferences` reports `loops=1`; (c) the top-level plan cost is below `jit_above_cost` (100,000), **or** the `JIT:` block shows `Inlining false, Optimization false` and execution time is within 2× of the same query under `SET jit = off`; (d) the query text has no `EXISTS` under an `OR`. **Alternative, not expected to be needed** (people-driven; at 100,000 games its cost sat at 495,940, just under the JIT threshold, and with a B4-like ordered index it did not walk the index, so B4 should keep D6's filter shape):
```sql
WHERE g.id IN (SELECT ti.game_id FROM team_instance ti JOIN team_instance_members tim ON tim.team_instance_id = ti.id
               WHERE tim.user_id IN (<participant set>)
               UNION
               SELECT ip.game_id FROM individual_participant ip WHERE ip.user_id IN (<participant set>))
AND (<PRIVATE check>) [AND <owner-block clause>]
```
If Task 6 fails D6 and this is taken, its PRIVATE check uses the uncorrelated form above; re-run Task 4's tests and the EXPLAIN, commit, and say so in the PR.

**D8. "People you follow on this game", exact text** (`VIEWER_FOLLOWING_USERS_QUERY`):
```sql
SELECT user_id, game_id
FROM (
    SELECT p.user_id, p.game_id,
           ROW_NUMBER() OVER (PARTITION BY p.game_id ORDER BY p.user_id) AS rn
    FROM (
        SELECT tim.user_id, ti.game_id
        FROM team_instance ti
        JOIN team_instance_members tim ON tim.team_instance_id = ti.id
        WHERE ti.game_id IN (:gameIds)
        UNION
        SELECT ip.user_id, ip.game_id
        FROM individual_participant ip
        WHERE ip.game_id IN (:gameIds) AND ip.user_id IS NOT NULL
    ) p
    WHERE p.user_id IN (<FOLLOWED_WITH_HISTORY_SHOWN>)
) sub
WHERE rn <= 10
ORDER BY game_id, rn
```
- Game-driven (index on `game_id` in both branches), so a followed user with team memberships is found on their singles games.
- `UNION` removes the same user on two sides of one game.
- The outer `ORDER BY` makes the nodes come back ascending by user id. The service already keeps row order (`LinkedHashMap`).
- `findViewerFollowingUsersForGames`' signature, the cap of 10 and the anonymous short-circuit in the controller are unchanged.

**D9. Feed service signature.** `Window<Game> getFollowingActivityFeed(Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext)`. The implementation reads `BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds()`. `FeedController.followingActivityFeed` gains `@ContextValue(required = false) BlockedUserContext blockedUserContext`, as `GameController.games` has (`:137`).

## Conflict table

| Pair / task | Shared file or interface | Producer → consumer | Agreement |
|---|---|---|---|
| T1 → T2 | `UserPreferencesService.filterGameHistoryVisible(Collection<Long>, PlaygroundPrincipal): Set<Long>` | T1 defines; T2 calls it from `GameServiceImpl` | T2's unit tests mock exactly this signature |
| T1 → T2 | `T:integration/GameHistoryPrivacyIntegrationTest.java` | T1 creates it with `@Nested GameHistoryVisibleField` and the setup helpers; T2 adds `@Nested ProfileGameList` | T2 reuses T1's helpers, does not rename them |
| T2 → T3 | `GameServiceImpl.getGames`, its constructor, `GameServiceImplTest` setUp | T2 adds the 13th constructor argument and the guard; T3 replaces the viewer-id block | T3 keeps T2's guard as the first statement |
| T4 → T5 | `FOLLOWED_WITH_HISTORY_SHOWN` in `FollowingActivityFeedServiceImpl`; `FeedIntegrationTest` helpers | T4 creates both; T5 uses the fragment in `VIEWER_FOLLOWING_USERS_QUERY` and adds `@Nested ViewerFollowingUsers` | T5 does not change the fragment's text |
| T4 → T6 | the final `FEED_QUERY` text | T6 pastes it into the EXPLAIN script | T6's fallback, if taken, edits only `FEED_QUERY` |
| T3 → T6 | the clause 10 text (D1) | T6 step 5 explains it | none in code |
| T1, T2, T4, T5 | `G:` docs | each task adds its own lines of §"GraphQL schema diff" | lines as given there |

## File map

**Modify (main):**
- `J:user/service/UserPreferencesService.java` (T1)
- `J:user/controller/UserPreferencesController.java` (T1)
- `J:core/service/impl/GameServiceImpl.java` (T2, T3)
- `J:core/service/impl/GameQueryBuilder.java` (T3)
- `J:core/service/FollowingActivityFeedService.java`, `J:core/service/impl/FollowingActivityFeedServiceImpl.java` (T4, T5; T6 only on fallback)
- `J:core/controller/FeedController.java` (T4)
- `G:user.graphqls`, `G:user-preferences.graphqls` (T1); `G:game.graphqls` (T2, T5); `G:schema.graphqls` (T3, T4)

**Create (test):**
- `T:integration/GameHistoryPrivacyIntegrationTest.java` (T1, T2)
- `T:integration/GameListBlockingIntegrationTest.java` (T3)

**Modify (test):**
- `T:user/service/UserPreferencesServiceTest.java` (T1)
- `T:user/controller/UserPreferencesControllerGraphQlTest.java` (T1)
- `T:core/service/impl/GameServiceImplTest.java` (T2, T3)
- `T:core/service/impl/GameQueryBuilderTest.java` (T3)
- `T:core/controller/FeedControllerGraphQlTest.java` (T4)
- `T:integration/FeedIntegrationTest.java` (T4, T5)

**Not committed:** `/home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/` (logs, EXPLAIN scripts and output).

---

### Task 1: The game-history rule and `User.gameHistoryVisible`

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`.

**Files:**
- Modify `J:user/service/UserPreferencesService.java`: add `filterGameHistoryVisible` (D3), `@Transactional(readOnly = true)`.
- Modify `J:user/controller/UserPreferencesController.java`: add the `User.gameHistoryVisible` batch mapping (D5).
- Modify `G:user.graphqls` (after `profileVisibility`, `:12-13`) and `G:user-preferences.graphqls` (`showGameHistory`, `:24`): §"GraphQL schema diff" lines marked T1.
- Test: `T:user/service/UserPreferencesServiceTest.java`, `T:user/controller/UserPreferencesControllerGraphQlTest.java`, `T:integration/GameHistoryPrivacyIntegrationTest.java` (create).

**Interfaces:**
- Produces `public Set<Long> filterGameHistoryVisible(Collection<Long> userIds, PlaygroundPrincipal viewer)` on `UserPreferencesService`: returns the subset of `userIds` whose game list `viewer` may see (D3); `viewer` may be null or the anonymous principal; never throws for a missing row.
- Produces `@BatchMapping(typeName = "User", field = "gameHistoryVisible") public Map<UserGraphQLDto, Boolean> gameHistoryVisible(List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal)`.
- Produces, in `GameHistoryPrivacyIntegrationTest`, helpers T2 reuses: `record Account(HttpGraphQlTester tester, Long id, String username)`; `Account account(String sub)`; `void setPrivate(Account)`; `void setShowGameHistory(Account, boolean)`; `void deletePreferencesRow(Account)` (autowired `JdbcTemplate`, `DELETE FROM user_preferences WHERE user_id = ?`); `String tennisGameWith(Account player)` (creates a PUBLIC tennis singles game owned by `player` and adds `player` as the participant); `String basketballGameWith(Account player)` (PUBLIC 5v5, one team, `player` on it); `Boolean gameHistoryVisible(HttpGraphQlTester viewer, String username)` (via `user(input: { username })`) and `Boolean gameHistoryVisibleViaSearch(HttpGraphQlTester viewer, String username)` (via `searchUsers`).

- [ ] **Step 1: Write the failing tests.**

```java
// UserPreferencesServiceTest, @Nested FilterGameHistoryVisible (VIEWER = 1L; prefs built like the IsProfileVisibleTo nest)
@Test void emptyInput_returnsEmpty_runsNoQuery() { }                        // catches: a query for an empty batch
@Test void self_isVisible_evenPrivateWithHistoryOff_runsNoQuery() {
  // input {VIEWER}; verifyNoInteractions(userPreferencesRepository, followRepository)   catches: self decided by the row
}
@Test void missingRow_isVisible_toAViewerAndToAnonymous() { }               // catches: getByUserId (throws) or missing → hidden
@Test void historyOff_publicProfile_isHidden_fromOthersAndAnonymous() { }   // catches: history setting ignored
@Test void historyOff_privateProfile_isHidden_fromAFollower() {
  // verify(followRepository, never()).findByFollower_IdAndFollowing_IdIn(any(), any())  catches: follow consulted before history
}
@Test void publicHistoryOn_isVisible_toNullViewer_andToAnonymousPrincipal() { /* SecurityUtil.getAnonymousUser() */ }
@Test void privateHistoryOn_visibleToFollower_hiddenFromNonFollower() { }   // catches: PRIVATE treated as PUBLIC
@Test void privateHistoryOn_anonymous_isHidden_runsNoFollowQuery() { }      // catches: follow lookup with id -1
@Test void mixedBatch_oneFollowQuery_overOnlyThePrivateHistoryOnIds() {
  // ids {self, public-on, public-off, private-on, private-off, no-row}:
  // result {self, public-on, private-on (followed), no-row}; findByFollower_IdAndFollowing_IdIn(VIEWER, Set.of(privateOn)) once
}

// UserPreferencesControllerGraphQlTest (recipe: profileVisibility_defaultsToPublicWhenNoPreferences, :339)
@Test void gameHistoryVisible_resolvesFromTheService() {
  // filterGameHistoryVisible(anyCollection(), any()) returns {}: user(...) { gameHistoryVisible } == false; returns {id}: true
}
@Test void gameHistoryVisible_anonymous_passesNoViewer() {
  // no setAuthentication; verify(userPreferencesService).filterGameHistoryVisible(anyCollection(), isNull())
}
```

```java
// GameHistoryPrivacyIntegrationTest (create), @Nested GameHistoryVisibleField.
// X = the profile owner, V = signed-in viewer, F = follower of X (follows while X is PUBLIC, then X goes PRIVATE:
// UserPreferencesIntegrationTest:153-180 recipe), anon = graphQlTester.
@Test void self_alwaysTrue_evenPrivateWithHistoryOff() { }                          // catches: self decided by the row
@Test void publicHistoryOn_trueForViewerAndAnonymous() { }                          // catches: anonymous treated as hidden
@Test void private_trueForFollower_falseForNonFollowerAndAnonymous() { }
@Test void private_pendingFollowRequest_isFalse() {
  // X is PRIVATE, V has sent a follow request X has not accepted → false   catches: a request counted as a follow
}
@Test void historyOff_falseForViewerFollowerAndAnonymous_onPublicAndPrivate() { }   // catches: history ignored
@Test void noPreferencesRow_trueForViewerAndAnonymous_viaSearchUsers() { }          // catches: missing row → error or false
@Test void acrossABlock_readThroughARoster_sameAsWithoutTheBlock() {
  // X (public, history on) and V are on O's game; V blocks X. V reads X's gameHistoryVisible through the game's
  // participants (user(input) returns null across a block): true before and after; then X turns history off: false.
  // catches: the block set leaking into the rule (W1b relies on "independent of blocks")
}
```
None of these is a guard: the field does not exist yet, so all fail at RED for that reason; after Step 3 each pins the branch its `catches:` names.

- [ ] **Step 2: Verify RED.** Add the SDL field and a stub `filterGameHistoryVisible` returning `Set.of()` so everything compiles. Then:
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.user.service.UserPreferencesServiceTest" --tests "com.wilton.playground.user.controller.UserPreferencesControllerGraphQlTest" --tests "com.wilton.playground.integration.GameHistoryPrivacyIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/b1-t1-red.log
  ```
  Expected: the "visible"/"true" cases fail against the stub; the controller tests fail (no resolver); `emptyInput_…` and the "hidden" unit cases pass with the stub (record them as passing for that reason, not as guards).
- [ ] **Step 3: Implement** D3 and D5 and the T1 schema lines.
- [ ] **Step 4: Verify GREEN** with the Step 2 command (log `b1-t1-green.log`), adding `--tests "com.wilton.playground.integration.UserPreferencesIntegrationTest" --tests "com.wilton.playground.user.controller.UserControllerGraphQlTest"` to the same run. All pass.
- [ ] **Step 5: Commit** `feat(user): User.gameHistoryVisible, from profile visibility and Show game history` (the two main files, the two `.graphqls` files, the three test files).

### Task 2: `games(userId: X)` lists nothing unless X's history is visible

**Seat:** design. Load `springboot-test-driven-development`.

**Files:**
- Modify `J:core/service/impl/GameServiceImpl.java`: constructor gains `UserPreferencesService userPreferencesService` as the last parameter (field, `@Autowired` constructor as today); the D4 guard is the first statement of `getGames(QueryGameRequest, …)` (`:275`).
- Modify `G:game.graphqls` (`GameFilterInput.userId`, `:444-447`): T2 line.
- Test: `T:core/service/impl/GameServiceImplTest.java` (setUp passes a `@Mock UserPreferencesService`; existing `GetGames` tests stub nothing for it because their requests have no `userId`), `T:integration/GameHistoryPrivacyIntegrationTest.java`.

**Interfaces:**
- Consumes `filterGameHistoryVisible` (Task 1) and Task 1's integration helpers.
- Produces `GameServiceImpl(…, GameWriteGate gameWriteGate, UserPreferencesService userPreferencesService)`.

- [ ] **Step 1: Write the failing tests.**

```java
// GameServiceImplTest, @Nested GetGames
@Test void userIdFilter_hidden_returnsEmpty_withoutPlanningOrQuerying() {
  // filterGameHistoryVisible(Set.of(7L), principal(1L)) → Set.of(); result empty;
  // verifyNoInteractions(permissionService, entityManager)          catches: guard after the plan, or missing
}
@Test void userIdFilter_visible_proceedsToThePlan() { /* returns {7L}; verify(permissionService).planResources(...) */ }
@Test void userIdFilter_anonymous_passesTheNullPrincipal() {
  // getGames(request with userId 7, …, null, null); verify(userPreferencesService).filterGameHistoryVisible(Set.of(7L), null)
  // catches: the guard running after the anonymous substitution (it would pass id -1, harmless today but not the contract)
}
@Test void noUserIdFilter_neverReadsPreferences() { /* verifyNoInteractions(userPreferencesService) */ }   // guard
```

```java
// GameHistoryPrivacyIntegrationTest, @Nested ProfileGameList. X owns and plays in a tennis game and a basketball game.
// "lists N" = games(input: { userId: X }, first: 10) returns exactly those N ids; "empty" = edges [] and no errors.
@Test void self_listsBoth_evenPrivateWithHistoryOff() { }                              // guard
@Test void publicHistoryOn_listsBoth_toViewerAndAnonymous() { }                         // guard
@Test void private_listsBothToFollower_emptyToNonFollowerAndAnonymous() { }             // catches: no guard / profile ignored
@Test void historyOff_public_emptyToViewerFollowerAndAnonymous() { }                    // catches: history ignored
@Test void historyOff_private_emptyToFollower() { }
@Test void noPreferencesRow_listsBoth_toViewerAndAnonymous() { }                        // guard; catches (after the change): getByUserId in the guard
@Test void private_pendingFollowRequest_emptyToTheRequester() { }                       // catches: a request counted as a follow
@Test void combinedWithSportType_private_emptyToNonFollower_oneToFollower() {
  // input { userId: X, sportType: TENNIS }                                              catches: guard only when userId is alone
}
@Test void combinedWithMyGames_historyOff_emptyEvenForACoPlayer() {
  // V also plays in X's tennis game; input { userId: X, myGames: true } by V → empty   catches: myGames bypassing the guard
}
@Test void unknownUserId_returnsEmpty_noError() { }                                     // Review Focus 1 (guard)
@Test void cursorFromAVisiblePage_afterHistoryTurnedOff_returnsEmpty() {
  // first: 1 → endCursor; X turns history off; first: 1, after: cursor → empty, no errors   Review Focus 2
}
@Test void hiddenAndNoGames_lookTheSame() {
  // X hidden, Y visible with no games: both responses have edges [], pageInfo.hasNextPage false, no errors
}
```

- [ ] **Step 2: Verify RED.** Add the constructor parameter first (the unit tests do not compile without it).
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.core.service.impl.GameServiceImplTest" --tests "com.wilton.playground.integration.GameHistoryPrivacyIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/b1-t2-red.log
  ```
  Expected: every "empty" expectation fails (today the list is returned), `userIdFilter_hidden_…` and `…anonymous…` fail; guards pass.
- [ ] **Step 3: Implement** D4 and the T2 schema line.
- [ ] **Step 4: Verify GREEN** with the Step 2 command (log `b1-t2-green.log`) plus `--tests "com.wilton.playground.integration.GameInvitationIntegrationTest" --tests "com.wilton.playground.integration.GameLocationSearchIntegrationTest" --tests "com.wilton.playground.core.controller.GameControllerGraphQlTest"` in the same run. All pass.
- [ ] **Step 5: Commit** `feat(game): games(userId) lists nothing unless that user's game history is visible to the viewer`.

### Task 3: Clause 10 exempts games the viewer plays in

**Seat:** database-reviewer. Load `postgres-patterns`, `springboot-test-driven-development`.

**Files:**
- Modify `J:core/service/impl/GameQueryBuilder.java:30-37, 117-122`: D2's `needsViewer`; clause 10 as D1 when `viewerUserId != null`, today's text otherwise.
- Modify `J:core/service/impl/GameServiceImpl.java:283-288`: D2 (set the viewer id for every non-null principal). The comment above that block (`:282`) describes the three-flag rule that D2 removes: delete it with the block it describes.
- Modify `G:schema.graphqls` (`games` doc, `:150-154`): T3 line.
- Test: `T:core/service/impl/GameQueryBuilderTest.java` (`@Nested BlockedUsers`), `T:core/service/impl/GameServiceImplTest.java`, `T:integration/GameListBlockingIntegrationTest.java` (create; block via the `blockUser` mutation, `DirectAddAdmissionIntegrationTest:466-474` recipe; team setup via the `RosterTargetBindingIntegrationTest:333-395` recipe).

**Interfaces:**
- `GameQueryBuilder.build(QueryGameRequest, SqlQueryPlanResult, Set<Long>)` unchanged.
- Produces: `QueryGameRequest.viewerUserId` is non-null for every signed-in `games` call. B2a-1's `personScoped` relies on this.

- [ ] **Step 1: Write the failing tests.**

```java
// GameQueryBuilderTest, @Nested BlockedUsers
@Test void blockedUsers_withViewer_exemptsGamesTheViewerPlaysIn() {
  // viewerUserId 5, blocked {10, 20}: sql contains D1's text exactly (one line); params viewerUserId == 5, blockedUserIds
  // catches: exception dropped, OR form, correlation to g.id instead of gm.game_id, :viewerId name
}
@Test void blockedUsers_withViewer_andMyGames_bindsTheViewerOnce() { /* params.get("viewerUserId") == 5 */ }
@Test void viewerWithoutFlagsOrBlocks_bindsNoViewerParameter() {
  // viewerUserId 5, no flags, blocked Set.of(): parameters has no "viewerUserId"   catches: unconditional binding
}
// existing blockedUsers_addsNotExistsSubquery (no viewer) stays as the guard for the null-viewer branch

// GameServiceImplTest, @Nested GetGames
@Test void viewerUserId_isSetForAnyPrincipal_withoutFlags() { }               // catches: D2 not applied
// existing viewerUserId_isNotSetForNullPrincipal stays (guard)
```

```java
// GameListBlockingIntegrationTest (create). O = owner, V = viewer, W = unrelated third party.
// Setup before any block (B0 refuses an owner's add across a block): O creates PUBLIC games
//   T (basketball, V on O's team), S (tennis singles, V a participant), N (tennis, V not on it), E (tennis, V added as editor).
// "lists" checks games(input: { myGames: true }), games(input: { userId: V }) and games(input: {}) as V.
@Test void viewerBlocksOwner_teamGameTheViewerPlaysIn_staysInEveryList() { }        // catches: exception missing (team)
@Test void ownerBlocksViewer_teamGameTheViewerPlaysIn_staysInEveryList() { }
@Test void viewerBlocksOwner_singlesGameTheViewerPlaysIn_staysInEveryList() { }     // catches: exception missing (individual)
@Test void ownerBlocksViewer_singlesGameTheViewerPlaysIn_staysInEveryList() { }
@Test void blockedOwnersGameTheViewerDoesNotPlayIn_hiddenFromDiscover_whileViewerPlaysInAnother() {
  // N absent while T is present                         catches: exception correlated to any game the viewer plays in
}
@Test void editorButNotPlayer_onBlockedOwnersGame_hiddenFromMyGames() { }          // Review Focus 5; catches: widening to game_member
@Test void thirdParty_seesTheViewersProfileListUnchanged() { /* W: games(userId: V) has T and S */ }   // guard
```

- [ ] **Step 2: Verify RED.**
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.core.service.impl.GameQueryBuilderTest" --tests "com.wilton.playground.core.service.impl.GameServiceImplTest" --tests "com.wilton.playground.integration.GameListBlockingIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/b1-t3-red.log
  ```
  Expected: the four "staysInEveryList" tests fail (T or S missing), the exact-SQL and `viewerUserId_isSetForAnyPrincipal` tests fail; the Discover-hidden, editor and third-party tests pass today (record `blockedOwnersGame…` and `editorButNotPlayer…` as guards whose mutation targets only exist after Step 3).
- [ ] **Step 3: Implement** D1, D2 and the T3 schema line.
- [ ] **Step 4: Verify GREEN** with the Step 2 command (log `b1-t3-green.log`) plus `--tests "com.wilton.playground.integration.GameHistoryPrivacyIntegrationTest" --tests "com.wilton.playground.integration.GameInvitationIntegrationTest" --tests "com.wilton.playground.integration.GameLocationSearchIntegrationTest" --tests "com.wilton.playground.integration.LeagueAdminGameAccessIntegrationTest" --tests "com.wilton.playground.integration.GameSeriesIntegrationTest"` in the same run. All pass.
- [ ] **Step 5: Commit** `feat(game): games you play in stay in your lists across a block with their owner`.

### Task 4: The feed, game-driven, with history and owner blocks

**Seat:** database-reviewer. Load `postgres-patterns`, `springboot-test-driven-development`.

**Files:**
- Modify `J:core/service/FollowingActivityFeedService.java` and `J:core/service/impl/FollowingActivityFeedServiceImpl.java:38-77, 131-145`: D6 and D9. `FOLLOWED_WITH_HISTORY_SHOWN` is a `private static final String`. The block clause and its parameter are added in `getFollowingActivityFeed` only for a non-empty set.
- Modify `J:core/controller/FeedController.java:34-42`: D9.
- Modify `G:schema.graphqls` (`followingActivityFeed` doc, `:135-139`): T4 lines.
- Test: `T:core/controller/FeedControllerGraphQlTest.java`, `T:integration/FeedIntegrationTest.java`.

**Interfaces:**
- Produces `getFollowingActivityFeed(Scrollable, PlaygroundPrincipal, BlockedUserContext)` (D9) and `FOLLOWED_WITH_HISTORY_SHOWN` (D6), which Task 5 uses.
- Produces, in `FeedIntegrationTest`, helpers Task 5 reuses: `record Account(HttpGraphQlTester tester, Long id)`; `Account account(String sub)`; `String tennisGameAt(Account owner, String startIso, Account... players)`; `String basketballGameWith(Account owner, Account... teamMembers)` (one team); `void setShowGameHistory(Account, boolean)`; `void block(Account blocker, Account blocked)`; `void deletePreferencesRow(Account)` (autowired `JdbcTemplate`); `List<String> feedIds(Account viewer, int first, String after)`; `String feedEndCursor(Account viewer, int first, String after)`.

- [ ] **Step 1: Write the failing tests.** First change the interface to the three-argument signature (the implementation ignores the new argument) so the tests compile.

```java
// FeedControllerGraphQlTest: existing stub becomes getFollowingActivityFeed(any(), any(), any())
@Test void followingActivityFeed_passesTheBlockContext() {
  // stubBlockedUser(1L, 99L); verify(feedService).getFollowingActivityFeed(any(), any(), argThat(c -> c.isBlocked(99L)))
  // catches: the controller passing null or an empty context
}
```

```java
// FeedIntegrationTest, @Nested HistoryAndBlocks. V = viewer; F, F2 = followed by V; O = an owner V does not follow; B = blocked.
@Test void followedUserWithHistoryOff_contributesNothing() { /* F plays alone in G → G absent */ }   // catches: join dropped (Q1)
@Test void followedUserWithHistoryOff_gameStillComesThroughAnotherFollowedPlayer() { /* F and F2 on G → G present */ }
@Test void viewersOwnGames_appear_evenWithTheViewersHistoryOff() { }
  // V plays ALONE in the game (no followed user on it), V's own history off
  // guard; catches (after the change): CAST(:userId AS bigint) dropped from the participant set, or the join applied to the viewer
@Test void privateTeamGameOfAFollowedUser_absent_untilTheViewerIsInvited() {
  // O owns a PRIVATE basketball game, F on a team; V follows F: absent. O invites V: present.
  // guard; catches (after the change): the PRIVATE check lost in the rewrite, or (team game) the participation OR left
  // unparenthesized so the team branch escapes the conjuncts after it. Nothing else gates the feed: no Cerbos runs on it.
}
@Test void privateGame_presentOnlyThroughAnAcceptedInvitation() {
  // as above, V accepts the invitation and is not added to a side → present   guard; catches: status list narrowed to PENDING
}
@Test void privateGame_presentOnlyThroughGameMembership() {
  // O adds V as an editor (addGameEditor), V not on a side and not invited → present
  // guard; catches: the game_member branch lost when the PRIVATE check is rewritten as IN
}
@Test void followedUserWithoutPreferencesRow_gamesStillInFeed() { }                 // Review Focus 3; catches: COALESCE(…, TRUE) dropped
@Test void viewerBlocksOwner_gameAbsent_evenThoughAFollowedUserPlays() { }           // catches: no block clause
@Test void ownerBlocksViewer_gameAbsent_evenThoughAFollowedUserPlays() { }           // catches: one-directional block set
@Test void viewerPlaysInABlockedOwnersGame_gameAbsentFromTheFeed() { }               // catches: clause 10's exception copied into the feed
@Test void blockedNonOwnerParticipant_doesNotHideTheGame() { /* O owns, F and B play, V blocks B → present */ }
  // guard; catches (after the change): the block clause tested on participants instead of the owner
@Test void blocksButNothingToShow_returnsEmpty() { }                                // Review Focus 4 (guard after the change)
@Test void severalFollowedUsersOnOneGame_appearsOnce() {
  // F, F2 and V on the same basketball team → exactly one edge   guard; catches: participation rewritten as a join without DISTINCT
}
@Test void pagination_walksEveryGameOnce_inOrder() {
  // F plays in 5 games: basketball TEAM games starting 2026-04-05, -04, -04 (two at the same instant) and -02, and one tennis
  // singles game on -03; first: 2 with after → 5 ids, no repeats, ordered (startDate DESC, id DESC)
  // guard; catches: an unparenthesized OR. The keyset is appended with a bare AND, so it binds to the LAST disjunct
  // (singles) and team games escape it: the data must contain team games, with the tied pair among them.
}
```

- [ ] **Step 2: Verify RED.**
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.core.controller.FeedControllerGraphQlTest" --tests "com.wilton.playground.integration.FeedIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/b1-t4-red.log
  ```
  Expected: `passesTheBlockContext`, `historyOff_contributesNothing`, and the three "gameAbsent" tests fail. The rest pass today and are recorded as guards (their mutation targets exist only after Step 3).
- [ ] **Step 3: Implement** D6, D9 and the T4 schema lines.
- [ ] **Step 4: Verify GREEN** with the Step 2 command (log `b1-t4-green.log`) plus `--tests "com.wilton.playground.integration.FollowIntegrationTest"`. All pass. Then apply one mutation by hand (drop the parentheses around the participation `OR`), run only `FeedIntegrationTest` under the lock (log `b1-t4-mutation.log`), confirm `pagination_walksEveryGameOnce_inOrder` and `privateTeamGameOfAFollowedUser_absent_untilTheViewerIsInvited` fail, and revert.
- [ ] **Step 5: Commit** `feat(feed): game-driven following feed that honours Show game history and leaves out blocked owners' games`.

### Task 5: "People you follow on this game" honours the setting, and finds singles players

**Seat:** database-reviewer. Load `postgres-patterns`.

**Files:**
- Modify `J:core/service/impl/FollowingActivityFeedServiceImpl.java:103-119`: D8.
- Modify `J:core/service/FollowingActivityFeedService.java:14-19`: the Javadoc on `findViewerFollowingUsersForGames` goes stale with D8. Delete the sentences that are no longer true; add none (the SDL carries the contract).
- Modify `G:game.graphqls` (`viewerFollowingUsers` doc, `:314-318`): T5 lines.
- Test: `T:integration/FeedIntegrationTest.java` (`@Nested ViewerFollowingUsers`; reads `game(id: …) { viewerFollowingUsers { nodes { id } } }` as V).

**Interfaces:** consumes `FOLLOWED_WITH_HISTORY_SHOWN` and Task 4's test helpers; `findViewerFollowingUsersForGames(List<Long>, PlaygroundPrincipal)` unchanged.

- [ ] **Step 1: Write the failing tests.**

```java
// FeedIntegrationTest, @Nested ViewerFollowingUsers
@Test void followedPlayerWithATeamGame_isListedOnTheirSinglesGame() {
  // F is on a basketball team (G1) and a singles player in G2 → G2's nodes == [F]   catches: today's COALESCE masking (DC4)
}
@Test void followedPlayerWithTwoSinglesGames_isListedOnceOnTheirTeamGame() {
  // F is on team game G1 and plays singles games G2 and G3 → G1's nodes == [F]   catches: today's cross-product grouping
}
@Test void followedPlayerWithHistoryOff_isNotListed_onAGameThatAppearsThroughAnother() {
  // F (history off) and F2 on G → nodes == [F2]; G is in V's feed                    catches: join missing here (Q1)
}
@Test void followedUserWithoutPreferencesRow_isListed() { }                         // Review Focus 3
@Test void notFollowed_isNotListed() { }                                              // guard
@Test void capsAtTen_ascendingByUserId() {
  // basketball 5v5 (no team-size cap, BasketballFormat.java:6), one team of 12 followed users → 10 nodes, ascending ids
  // guard; catches: rn <= 10 or ORDER BY dropped
}
@Test void anonymous_getsAnEmptyList() { }                                            // guard (controller short-circuit)
```

- [ ] **Step 2: Verify RED.**
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.integration.FeedIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/b1-t5-red.log
  ```
  Expected: the first three fail; the rest pass (guards; the ordering half of `capsAtTen…` may fail today, record which).
- [ ] **Step 3: Implement** D8 and the T5 schema lines.
- [ ] **Step 4: Verify GREEN** with the Step 2 command plus `--tests "com.wilton.playground.core.controller.GameControllerGraphQlTest"` (log `b1-t5-green.log`). All pass.
- [ ] **Step 5: Commit** `fix(feed): people you follow on a game honours Show game history and finds singles players`.

### Task 6: Query-plan evidence (DB-N6)

**Seat:** database-reviewer. Load `postgres-patterns`, `docker-patterns`.

**Files:** scratch only, in `/home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/explain/`: `seed.sql`, `feed-before.sql`, `feed-after.sql`, `clause10.sql`, and their `.log` outputs. Production code changes only if D7's fallback is taken.

**Interfaces:** consumes the final `FEED_QUERY` (Task 4) and D1's clause (Task 3).

- [ ] **Step 1: Database.** A throwaway container, never the Testcontainers or Compose ones:
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && docker run -d --name b1-explain-pg -e POSTGRES_PASSWORD=secret -e POSTGRES_DB=explain postgis/postgis:18-3.6
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && docker exec b1-explain-pg pg_isready -h 127.0.0.1 -U postgres -d explain -t 90
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && docker exec -i b1-explain-pg psql -U postgres -d explain -v ON_ERROR_STOP=1 < src/main/resources/db/migration/V1__initial_schema.sql > .superpowers/sdd/plan-B1/explain/schema.log 2>&1; echo "exit=$?" >> .superpowers/sdd/plan-B1/explain/schema.log
  ```
  (`-h 127.0.0.1` makes `pg_isready` wait for the final server, not the init-time one.) `schema.log` ends `exit=0`.
- [ ] **Step 2: Seed.** The plan review already wrote and ran the scripts; reuse them as they are from the `explain/` folder: `load.sh <db> [-v nusers=… -v ngames=…]` recreates a database in the container, adds `postgis` (the image installs it only in its default database), loads V1 unchanged and runs `seed.sql`. Load two databases: `explain` (1,010 users, 10,000 games) and `explain10x` (`-v nusers=10000 -v ngames=100000`). The seed has a dense viewer (follows 300, 5 two-way blocks, plays in blocked-owner games), a sparse viewer (follows 3, plays in 2), guests, owner-less games, games with two owners, start-date ties and invitations; shapes are in `seed-explain.log` / `seed-explain10x.log`. With uniform participation, 82% of games involve someone the dense viewer follows at 10,000 games and 20% at 100,000, so judge on the larger database.
- [ ] **Step 3: Plans.** Each script sets `\set userId 1` and `\set blockedUserIds '<the five ids>'`, starts with `SET statement_timeout = '120s';`, and runs `EXPLAIN (ANALYZE, BUFFERS)` on the page-1 query as the service sends it: the query text, then ` ORDER BY g.start_date DESC, g.id DESC LIMIT 21`. psql substitutes `:userId` and `:blockedUserIds` itself, so the SQL is pasted unchanged.
  - `feed-before.sql`: `FEED_QUERY` from `git show 9701f5df:src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java` (no block clause; it has none). If it hits the timeout, record that and add a plain `EXPLAIN` of it.
  - `feed-after.sql`: the committed `FEED_QUERY` (copied from the source file after Task 4, not from this plan) with the block clause appended, and again without it (a viewer with an empty block set).
  
  Run each on both databases, for the dense and the sparse viewer, for page 1 and a deep page (the keyset text the service appends is ` AND (g.start_date < :keyset_start_date OR (g.start_date = :keyset_start_date AND g.id < :keyset_id))`, cursor values from page 1), and once more for the dense viewer's page 1 under `SET jit = off` and under `SET plan_cache_mode = force_generic_plan` with `PREPARE`. `run.py`, `extra.py` and `variants.py` in the folder do these runs for the plan's query texts; point them at the committed text or run the scripts by hand with `docker exec -i b1-explain-pg psql -U postgres -d <db> -v ON_ERROR_STOP=1 < <script> > <script>.log 2>&1`, from the `cd` prefix.
- [ ] **Step 4: Judge the after-plans by D7** (a)–(d). Record execution time, JIT total and shared buffers for each run in one table. Expected from the plan review: about 23 ms (10,000 games) and 75 ms (100,000), no JIT block. On fail, take D7's alternative in `FollowingActivityFeedServiceImpl`, re-run Task 4's Step 4 test command (log `b1-t6-fallback-green.log`), re-run Step 3, and judge again.
- [ ] **Step 5: Clause 10** (`clause10.sql`). For today's clause, D1 (as committed in `GameQueryBuilder`) and the design's OR form, run `SELECT count(*)` over (i) the dense viewer's My Games and (ii) the unfiltered Discover list, on the larger database. A `LIMIT 21` query cannot tell the forms apart (0.1–0.2 ms each). Expected: D1 plans as nested anti-joins on `game_member` at about today's time; the OR form pays JIT. If D1 is slower than today by more than a few milliseconds, stop and report.
- [ ] **Step 6: Clean up.** `docker rm -f b1-explain-pg`.
- [ ] **Step 7: Commit.** Only if the fallback was taken: `perf(feed): drive the following feed from the participant set` (the service file). Otherwise nothing to commit; record "no code change" in the task report.

### Task 7: B1 ready gate

- [ ] **Step 1: Format.** `cd /home/kevinlee/workspace/playground/playground-backend-b1 && ./gradlew spotlessCheck` → BUILD SUCCESSFUL. If it fails, a task skipped its pre-commit `spotlessApply`: run `./gradlew spotlessApply`, commit the result as `style: apply spotless` naming the task in the body, and re-run `spotlessCheck`.
- [ ] **Step 2: Full suite.**
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b1 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b1/.superpowers/sdd/plan-B1/b1-all.log
  ```
  All pass, including `ModularityTests`, `SchemaConventionsTest` and `RepositoryQueryNamingConventionsTest`. Record total and passed counts. Run it once; a failure goes back to the owning task, then one more full run. A burst of Cerbos `Connection refused` right after a Docker restart is environmental: re-run once.
- [ ] **Step 3: Scope checks.** Each command starts with `cd /home/kevinlee/workspace/playground/playground-backend-b1 &&`, and each must hold:
  - `git diff 9701f5df --stat -- src/main/resources/db cerbos build.gradle.kts '*package-info.java'` is empty;
  - `git diff 9701f5df --name-only -- src/main` lists exactly the File map's main files;
  - `git diff 9701f5df -- '*Repository.java'` is empty;
  - `git diff 9701f5df -- src/main | grep -nE "^\+.*(log\.(trace|debug|info|warn|error)|System\.out)"` → no hits;
  - `git diff 9701f5df -- src/main | grep -nE "^\+\s*(//|/\*|\*)"` → no hits (no new comments);
  - `grep -rn "filterGameHistoryVisible" src/main/java` → `UserPreferencesService`, `UserPreferencesController`, `GameServiceImpl` only;
  - `grep -n "DISTINCT" src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java` → no hits.
- [ ] **Step 4: Diff review.**
  - The guard is the first statement of `getGames` and receives the raw principal.
  - Clause 10 is D1's exact text; `:viewerUserId` is bound iff used.
  - Every top-level conjunct of `FEED_QUERY` is parenthesized; the block clause and its parameter exist only for a non-empty set.
  - Both feed queries use `FOLLOWED_WITH_HISTORY_SHOWN`.
  - The SDL matches §"GraphQL schema diff" exactly.
- [ ] **Step 5: PR description:**
  - the merge gate (the client change that fetches the profile list with the viewer's sign-in is already merged) at the top;
  - the verification report (counts);
  - **"No DB change"**;
  - the two product assumptions (Q1, Q6) with their reversal cost;
  - the behaviour changes below, in plain language;
  - the exact SDL diff;
  - D1–D9, one line each;
  - **Query plans:** `feed-before.log`, `feed-after.log` and `clause10.log` each in a `<details>` block, with Task 6 Step 4's verdict in one sentence above them and the seed shape in one line;
  - **Not in this pull request** (below).
  
  No `.claudedoc` links. End with the Claude Code line.

---

## GraphQL schema diff (exact; the web client syncs this)

`G:user.graphqls`, `User`, after `profileVisibility` (`:12-13`) [T1]:
```graphql
    """
    Whether you may see this user's game list: their profile is visible to you (public, or private and you follow them)
    and their Show game history setting is on. Always true for yourself. When false, games filtered by this user's id
    return no games. Blocks are not considered: games filtered by this user's id still leave out games whose owner is
    in a block with you, except games you play in.
    """
    gameHistoryVisible: Boolean!
```

`G:user-preferences.graphqls`, `UserPreferences.showGameHistory` (`:24`) [T1]:
```graphql
    """
    When false, other people see no game list on your profile, your games stop reaching your followers' Activity
    Feeds through you, and you are not listed among the people they follow on a game. You always see your own.
    """
    showGameHistory: Boolean!
```

`G:game.graphqls`, `GameFilterInput.userId` (`:444-447`) [T2]:
```graphql
  """
  Equals - user is a participant in the game.
  Returns no games unless that user's game list is visible to the viewer (User.gameHistoryVisible); your own id always lists.
  """
  userId: ID
```

`G:schema.graphqls`, `games` doc (`:150-154`) [T3]; the new line is the last:
```graphql
  """
  Query and filter games
  Filters are AND-ed together
  Sort entries are sorted in-order of the list
  Leaves out games whose owner has blocked you or whom you have blocked, except games you play in.
  """
```

`G:schema.graphqls`, `followingActivityFeed` doc (`:135-139`) [T4]:
```graphql
  """
  Activity feed: games the current user plays in, and games played by people they follow whose Show game history is on.
  Leaves out every game whose owner has blocked, or been blocked by, the current user, including games they play in.
  Ordered by start date DESC (most recent first).
  User must be authenticated.
  """
```

`G:game.graphqls`, `Game.viewerFollowingUsers` doc (`:314-318`) [T5]:
```graphql
  """
  The current user's followed users who are participants in this game and whose Show game history is on.
  Returns an empty wrapper if the viewer is unauthenticated or has no such users in the game.
  Nodes are server-capped at 10 users, ascending by id.
  """
```

`G:game.graphqls`, `ViewerFollowingUsers.nodes` doc (`:353`) [final review]:
```graphql
  """Up to 10 of the viewer's followed users who play in this game and whose Show game history is on, ascending by id."""
```

No other type, field, input or union changes.

## W1b: web client follow-up (after B1 is merged and pulled)

W1a (profile list fetched with auth) must already be on `main` (merge gate). W1b then needs, and may rely on:
- **Schema sync** (`npm run schema:sync`): the new field and the doc lines above. Commit the sync before `npm test` (the contract tests read `HEAD:schema.graphqls`).
- **Field semantics, fixed here:** `User.gameHistoryVisible` is viewer-relative; true for your own profile; false exactly when `games(input: { userId })` returns nothing because of privacy; independent of blocks; computed for signed-out viewers too.
- **"Game history hidden" empty state** in `W:src/app/[locale]/user/[username]/page.tsx`: select `gameHistoryVisible` in the `user` query. When it is false and the profile is not private-gated (`isPrivateProfile` false), show the new empty state instead of `GameHistorySection` (skip the games fetch). A private-gated profile keeps `PrivateProfileNotice`.
- **Settings copy** for Show game history may mention the Activity Feed (design §11.18).
- No feed change is required. Cards may list fewer "people you follow", and singles players now appear where they were missing.

## Behaviour changes a user could notice (for the PR description)

- **Profile game lists follow privacy settings.**
  - Someone else's games are listed only if their profile is visible to you and their "Show game history" is on.
  - Signed-out visitors see a public profile's games only if that setting is on.
  - Your own list always shows.
- **Activity Feed:**
  - A person with "Show game history" off no longer brings their games into your feed. The game still appears if someone else you follow, or you, played in it.
  - Games owned by someone you blocked, or who blocked you, no longer appear in your feed, even games you played in.
- **"People you follow on this game"**, on every game card that shows it (Activity Feed, Discover, My Games), leaves out people with "Show game history" off. It now also shows followed singles players it used to miss when they also played team games.
- **Lists keep games you play in after a block.** Every game list you read (My Games, your profile, Discover, and another person's profile list) keeps showing a game you play in after you block, or are blocked by, its owner. Games you do not play in stay hidden, as before.
- **New field** `User.gameHistoryVisible`, so the profile can say why the list is empty.
- **No DB change.**

## Not in this pull request

- **Logged and recorded games:** `result_recorded_by_id` and its feed clause, `origin`, the Discover exclusion and `personScoped` (B2a-1). B1 sets the viewer id for every signed-in call, which `personScoped` will reuse.
- **Feed placement:** ordering by recording time, the row-comparison keyset, the projection cursor, `game_feed_order_idx` and their EXPLAINs (B4).
- **Stats-by-user and "Show statistics"** (design R9): unapplied today, unchanged.
- **The `games` keyset's always-ascending `id`** (design R11): pre-existing, unchanged.
- **`user(input)` errors for a user with no preferences row** (R9, DC5): pre-existing; unreachable while rows are created on provisioning.
- **An empty `games(userId: X)` across a block between viewer and X** (D4): not designed. Only the two parties can see today's behaviour, and both can already tell the block exists.
- **Game pages and rosters:** the setting hides a list, not a name on a game someone can open (D-L10 "Not covered"; D-L13 decides who can open a logged game). So for PUBLIC planned games, Discover plus each game's roster can still rebuild a hidden history.
- **Ownership transfer evades the feed's owner-block clause:** `transferGameOwnership` needs no consent and checks no block (design R12), so an owner in a block with a viewer can hand the game to someone else and it returns to that viewer's feed. Before B1 the feed had no block filter at all; closed when transfer needs the target's acceptance.
- **A participant blocked by the owner can still act on the game** (media, livestreams) where the policy lets a participant; B1 changes lists only (requirements T9).
- **The unused `UserPreferencesService.isProfileVisibleTo(Long, PlaygroundPrincipal)`**, which throws without a row (R8): noted, not deleted.
- **EAGER associations on `UserPreferences` and `Follow`** add a secondary select per row to every batch read of them (`profileVisibility`, `viewerFollowsUser`, and now `gameHistoryVisible`): pre-existing; a follow-up could read scalars or make them lazy.
- **The My Games clause in `GameQueryBuilder`** (four `EXISTS` under an `OR`) pays the same JIT cost the feed did: 180 ms of 211 ms on a full result at 100,000 games (plan review). Same rewrite would fix it; not B1.
- **`jit = off` for the application's connections** would remove that class of cost everywhere. A separate decision for the owner; B1 does not depend on it.

## Risks and how the tests cover them

- **K1. A hidden list is distinguishable from an empty one.** `hiddenAndNoGames_lookTheSame` and the guard's place before any keyset work (D4).
- **K2. The exception leaks games the viewer does not play in.** The exact-SQL builder test and `blockedOwnersGameTheViewerDoesNotPlayIn_hiddenFromDiscover_whileViewerPlaysInAnother`, which fails on a mis-correlated exception.
- **K3. An unbound or unused named parameter breaks a native query.** `viewerWithoutFlagsOrBlocks_bindsNoViewerParameter`; on the feed side, `blocksButNothingToShow_returnsEmpty` and every no-block feed test run the two SQL variants.
- **K4. The feed keyset binds to one side of an `OR`.** `pagination_walksEveryGameOnce_inOrder` and its recorded mutation run (Task 4 Step 4).
- **K5. The feed rewrite is slower than expected.** Task 6, with D7's pass rule and fallback; B4 measures again with its index.
- **K6. A missing preferences row errors.** Three `noPreferencesRow` / `withoutPreferencesRow` tests (Tasks 1, 2, 4, 5).
- **K7. W1a lands after B1** and own histories look empty for users with history off. Merge gate in Global Constraints and the PR.

## Review response

Two reviews of this plan ran before any code (`plan-B1-db-review.md`, `plan-B1-adversarial-review.md`, same folder). Both said ready with changes; every finding is accepted and built into the text above.

| Finding | Disposition |
|---|---|
| DB I1: the feed as first drafted pays JIT on every page | D6 rewritten with uncorrelated `IN` (the review's D6′); PRIVATE check rewritten the same way |
| DB I2: the pass rule and the clause-10 query could not detect I1 | D7 (a)–(d); Task 6 step 5 counts full results |
| DB I3: "people you follow" also lists a person several times | DC4 widened; `followedPlayerWithTwoSinglesGames_isListedOnceOnTheirTeamGame` |
| DB I4: "two queries" is two repository calls | D3 reworded; parity with existing fields accepted; EAGER mappings listed as not in this PR |
| DB M1: seed shape and scale | Task 6 reuses the review's seed at 10,000 and 100,000 games, dense and sparse viewers |
| DB M2: `Set<Long>` argument | D3 |
| DB M4: My Games clause has the same JIT cost | Not in this PR |
| Adversary MAJ-1: pagination test used only singles games | Team games, tied pair among them |
| Adversary MAJ-2: the feed's PRIVATE check had no test | Three PRIVATE tests in Task 4 (invited, accepted, member) |
| Adversary MIN-1: `viewerFollowingUsers` is also on Discover and My Games cards | R12, DC6, behaviour changes |
| Adversary MIN-2: two comments go stale | Deleted in Tasks 3 and 5 |
| Adversary MIN-3: Q6 built wider than the question asked | Stated in the assumption and the PR |
| Adversary MIN-4: weak tests | V plays alone; pending-follow-request cases; block-independence test |
| Adversary MIN-5: guard labels | Relabelled |
| Adversary MIN-6: merge gate already met | Global Constraints |
| Adversary MIN-7: block context on WebSocket | R5 |
| Adversary PRE-1, PRE-2, PRE-3 | Not in this PR |

## Self-review notes

- **Spec coverage:**
  - D-L10 (a) → Tasks 1–2 (D3, D4), including N5's null-safe read;
  - `User.gameHistoryVisible` → Task 1;
  - D-L10 (b) → Tasks 4–5 (D6, D8, D9), Q1;
  - D-L10 (c) → Task 3 (D1, D2), Q6;
  - DB-I1 and DB-N6 → D6, Task 6;
  - M6 → Task 3; M7 → Task 4; m9 → Task 5; m11 → merge gate;
  - §9 B1 → the test lists of Tasks 1–5 and Task 6.
- **Types:**
  - `filterGameHistoryVisible(Collection<Long>, PlaygroundPrincipal): Set<Long>` is used the same way in T1 and T2;
  - `getFollowingActivityFeed(Scrollable, PlaygroundPrincipal, BlockedUserContext)` in T4 matches `FeedController` and the controller test;
  - `FOLLOWED_WITH_HISTORY_SHOWN` is defined in T4 and used in T5 and T6;
  - `:viewerUserId` is the only viewer parameter name.
- **Green after each task:**
  - T1 is additive;
  - T2 changes only `userId` lists;
  - T3 changes only block-set callers;
  - T4–T5 are the feed;
  - T6 changes code only on fallback.
