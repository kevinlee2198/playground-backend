# Blocked users, backend B1a-3: blocks take effect at once, follows and media, one name for a hidden person, groups and leagues. Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Revision 3.** Revised after both reviewers' re-review of revision 2 (`plan-B1a-3-review.md` R1–R8, `plan-B1a-3-db-review.md` R2-I1–R2-M5) and the coordinator's five rulings; see "Changes after re-review" at the end. **Revision 2.** Revised after the adversarial review (`plan-B1a-3-review.md`: 1 Critical, 10 Important, 15 Minor) and the database review (`plan-B1a-3-db-review.md`: 5 Important, 11 Minor), and the coordinator's ten rulings on them. Every finding was checked in the code before it was taken; "Changes after review" at the end says for each one whether it was taken, changed or rejected, and why. Revision 1 was written from `design.md` (this folder) and the code at `2c880027` (B1a-2, not yet merged), read on 2026-12-15. Line numbers are hints; locate code by class and member.

**Owner's standing rule.** The app is in development, with no users and no deadline. Choose what is most correct for the long term. Change the API and `V1__initial_schema.sql` in place: no data migration, no compatibility shim, no deprecated field. A gap the design "accepted" for convenience is no longer accepted. Nothing is postponed because of effort; where something is left out, the product or correctness reason is given.

**Goal.** After this series:
- a block or an unblock applies to the very next event of every open subscription, on any server instance;
- no follow or follow request can exist across a block, whatever the timing, and no two writers on one request can collide (approve, decline, cancel, bulk approve);
- follower, following and mutual-follow lists page correctly and never list a person the viewer is in a block with (3b-1), and their counts match what the viewer can open (3b-4, once Q-B is answered);
- `endLivestream` ends livestreams only;
- every field that can return a `User`, and every field that carries an account's name or authored text, has a decided treatment or a named owning PR, and a new unclassified one fails the build;
- after the owner's answers: unfollow, game media, and group, league and organization screens treat a person in a block the way a game roster does.

## Pull requests, in order

| # | PR | Tasks | Waits for | SDL | Client first? | Size |
|---|---|---|---|---|---|---|
| 1 | **B1a-3a-1** "Blocks apply to the next subscription event" | 1 | B1a-2 merged | none | no | ~650 |
| 2 | **B1a-3a-2** "One lock per pair of accounts" | 2 | 3a-1 | none | no | ~1,450 |
| 3 | **B1a-3b-1** "Follow lists, livestream-only end, field guard" | 4, 5a, 6 | 3a-2 | additive (`EndLivestreamResult` gains `InvalidInputError`; `mutualFollows` description) | schema sync only | ~1,250 |
| 4 | **B1a-3p** "One name for a hidden person, and attributions" | P1, P3 | 3b-1 | `union GameUser` renamed `Person`; two descriptions | schema sync only | ~450 |
| 5 | B1b-1 (its own plan) | — | 3p | — | — | — |
| 6 | **B1a-3b-4** "Follower counts match the list you can open" | 4c | **Q-B**, 3b-1 | two descriptions | schema sync only | ~300 |
| 7 | **B1a-3b-2** "Unfollow across a block" | 3 | **Q-F**, 3a-2 | `UnfollowUserResponse.user` nullable | **yes** | ~300 |
| 8 | **B1a-3b-3** "Organizers see and moderate media from someone in a block" | 5b | **Q-E**, 3b-1 | `addedBy` nullable on media | **yes** | ~750 |
| 9 | **B1a-3c-1/2/3** "Groups, leagues, organizations, invitations" | P2, 7–10 (task level; `plan-B1a-3c.md` first) | **Q-A** (all three), **Q-C** and **Q-F** (3c-3), 3p | breaking | yes, per PR | ~3,500 over three |

- **Owner dependence, rechecked per PR (ruling 5).** 3a-1, 3a-2, 3b-1 and 3p depend on no owner answer and can be built the day B1a-2 merges, in that order:
  - 3a-2's "approve, decline or cancel after a block answers like an unknown request" is right whichever way Q-F goes (an unknown-request answer says nothing about blocks).
  - 3b-1's list filter keeps today's rule (lists already leave out people in a block); only the counts depended on Q-B, and they moved to 3b-4. Task 6 classifies fields and names their owning PR; it decides no treatment that waits on an answer.
  - 3p's `Person` is used by game fields whatever Q-A says; its attributions (`GameResult.reportedBy`/`confirmedBy`) are decided by the design (`design.md:288`).
  - 3b-4 waits for Q-B; 3b-2 for Q-F; 3b-3 for Q-E; 3c for Q-A (all), Q-C and Q-F (3c-3's refusals and their wording). B1b-3 (its own plan) waits for Q-D.
- 3p comes before B1b-1 (adversarial I9): the union's final name and the attribution resolver must exist before B1b-1 adds game fields and B1b-2 changes league notification actors through `BatchUserResolver`. The scope parameter moved to 3c-1, where its first non-game kind appears (adversarial R5).
- The four PRs that wait for answers block nothing else.
- Two separate PRs are queued outside this series: row-value keyset predicates app-wide (database I5), and private profiles' follow lists (see "Found, not fixed").

**Architecture.**
- **Per-event block state (Task 1).** `SubscriptionEventPrincipalInstrumentation.beginSubscribedFieldEvent` already clears the principal's memo per event. It also puts a fresh, not yet loaded `BlockedUserContext` into the subscription's `GraphQLContext` and clears every DataLoader cache in the subscription's registry. The set loads on the event's first use, with one query returning ids only, served index-only.
- **Per-pair lock (Task 2).** `UserPairLock` takes `pg_advisory_xact_lock(hashtextextended('user-pair:' || low || ':' || high, 0))` for an unordered pair, inside a mandatory transaction. Every writer of `follow`, `follow_request` and `user_block` between two accounts takes it before reading what it decides on. Requests are claimed by a delete that reports its row count. Bulk approval runs in chunks of at most 100 pairs, one transaction per chunk, each chunk's locks taken in one statement ordered by the 64-bit hash, then the target's visibility read `FOR SHARE`; the loop stops unless it is PUBLIC. A failed bulk approval is resubmitted through Modulith's event publication registry.
- **SQL-side follow filter (Task 4).** A JPA Specification with two correlated `NOT EXISTS` against `user_block`, scrolled by keyset through `JpaSpecificationExecutor.findBy(…).scroll(…)` (precedent `GameMediaServiceImpl:324-328`). Counts (3b-4, after Q-B) subtract the follows between the viewer's counterparts and the account.
- **Guard (Task 6).** `SchemaConventionsTest` keeps classifying every field that can return a `User` and adds the String fields that carry an account's name or authored text. The last B1b PR deletes `SHOWN` from the enum, so any field left unassigned stops compiling.

**Tech stack.** Java 25, Spring Boot 4.2.0, Spring GraphQL 2.1.0, graphql-java 26.1 (java-dataloader 6.0.0), Spring Modulith 2.0.3, Spring Data JPA 4.2.0 / Hibernate 7.4.x, PostgreSQL 18 at READ COMMITTED (`lock_timeout = '10s'`, `application.yaml:12`), Cerbos, JUnit 5, Mockito, AssertJ, Testcontainers.

**Path prefixes** (inside the backend worktree unless marked `C:`):

| Prefix | Path |
|---|---|
| `J:` | `src/main/java/com/wilton/playground/` |
| `T:` | `src/test/java/com/wilton/playground/` |
| `G:` | `src/main/resources/graphql/` |
| `P:` | `cerbos/policies/` |
| `V1` | `src/main/resources/db/migration/V1__initial_schema.sql` |
| `L:` | `/home/kevinlee/workspace/playground/playground-backend-blocked/.superpowers/sdd/blocked/` (logs, EXPLAIN output; never committed) |
| `C:` | `/home/kevinlee/workspace/playground/playground-web-client` (read only) |

## Global Constraints

- **Worktree and branches.** Worktree `/home/kevinlee/workspace/playground/playground-backend-blocked`. Each PR starts, after its predecessor merges, with `git status --porcelain` empty under `src/`, then `git fetch origin && git switch -c <branch> origin/main && git rev-parse HEAD > L:base-<pr>.txt`. Branches: `fix/blocks-apply-per-event` (3a-1), `fix/one-lock-per-account-pair` (3a-2), `fix/follow-lists-and-user-field-guard` (3b-1), `refactor/person-union-and-scoped-handles` (3p), `fix/unfollow-across-a-block` (3b-2), `feat/organizers-moderate-media-across-a-block` (3b-3).
- **Working directory.** Every command starts with `cd /home/kevinlee/workspace/playground/playground-backend-blocked &&` and uses absolute paths for logs.
- **One heavy test run at a time.** Every Gradle test command is `flock /tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock ./gradlew test --tests '…'`; the full suite is the same without `--tests`. Below, `…/gradle-test.lock` abbreviates that path; if a dispatch names another lock, use it. Compile and `spotlessApply` / `spotlessCheck` take no lock. Pipe every run to `2>&1 | tee L:<name>.log` and read the log; never re-run just to grep. Testcontainers `initializationError`: `docker.exe desktop start`, re-run once.
- **TDD.**
  - Each task writes its failing tests first and records the RED run in `L:t<N>-red.log`.
  - A test that passes before its change is a **guard**, marked `guard` here (never in code); its passing run is in the RED log.
  - Every non-guard test names the production break it catches (`catches:`), checked against today's code.
  - Every race claimed has a concurrency test in `T:integration/` built on `GameRowLockGate` (package-private there, `GameRowLockGate.java:24`, `holding` `:109`), with the production bean taking the lock inside the gate's transaction. Repository slice tests (`AbstractDataJpaTest`, one rolled-back transaction) hold only SQL-shape and `MANDATORY` assertions.
  - Each task names **required mutations**. The reviewer applies each by hand with the Edit tool, runs the named test under the lock, sees it fail, and reverts with the Edit tool.
- **EXPLAIN for every new query.** Both forms:
  - a committed plan-shape test in the repository test (precedent `T:core/repository/GuestParticipantRepositoryTest:194-195`, `PREPARE` then `EXPLAIN (COSTS OFF) EXECUTE`) with `SET LOCAL enable_seqscan = off` **and** `SET LOCAL enable_bitmapscan = off` (database I4: without the second, an unanalyzed test table plans `Sort → Bitmap Heap Scan`);
  - a seeded `EXPLAIN (ANALYZE, BUFFERS)` in a scratch container (`postgis/postgis:18-3.6`, `V1` applied; the database review's seed, `/tmp/claude-1000/s/469229652006/scratchpad/b1a3-db/seed.sql`, copied to `L:explain/`), output in `L:explain/<name>.log` and pasted into the PR description.
- **Full suite before every commit** (`L:t<N>-all.log`), fully green.
- **Checkpoint review (user rule).** After each task's GREEN and before its commit: code-simplifier, then comment-sicko (`.claude/agents/comment-sicko.md`), then code-reviewer, then fix rounds; all on Opus; the simplifier is never skipped. Whole-branch simplifier and review before each PR.
- **Editing.** Edit and Write tools only for source. Never `git stash`, `git checkout` or `git restore` over work. Stage explicit paths.
- **Rules from the brief, verbatim:** "no id, name, handle or token in logs, errors or test output; a refusal must not reveal a block; `_` at every relation step in derived query names; module dependency league -> core; no comments in code."
  - Every log line in a method these tasks change loses its ids (adversarial M9): `followUser` (`FollowServiceImpl:127`), `blockUser` (`:314`), `unfollowUser` (`:150`), `FollowRequestService.create`, `approve` (`:109-113`), `decline`, `cancel`, `bulkApprove` (`:162`). Untouched methods' lines are queued (see "Found, not fixed").
  - The pair-lock key is only a bind parameter: never logged, never in an exception.
  - Assertions comparing ids use `.as("…")` and `isTrue()` / `isFalse()`, as B1a's tests do.
  - Output-capture tests raise `com.wilton.playground.user` to DEBUG and `org.hibernate.orm.jdbc.bind` to TRACE for the capture (adversarial M6), otherwise they check nothing.
- **Database.** Every schema change goes into `V1` in place.
- **Commits.** Logically grouped, normally one per task. Messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. PR bodies end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)` and never link `.claudedoc` files.

## Review Focus

1. **A block made during a live subscription applies to the next event, and an unblock does too** (3a-1). Tests: `WebSocketSubscriptionIntegrationTest.GameEvents#blockMidSubscription_nextRosterEventHidesThePerson_unblockShowsThemAgain`, `#blockMidSubscription_guestAddedByNullOnTheNextEvent`; `LeagueNotificationIntegrationTest#blockMidSubscription_disputeNoteWithheldOnTheNextEvent`.
2. **No per-subscription state about blocks survives an event**: fresh context, every DataLoader cache cleared, caching confirmed on (3a-1). Tests: `SubscriptionEventPrincipalInstrumentationTest#*`, `#subscriptionDataLoaders_cacheByDefault`.
3. **No follow or request across a block, in any commit order, and no collision between two writers on one request** (3a-2). Tests: `FollowBlockRaceIntegrationTest#*`.
4. **Bulk approval finishes for any backlog and never stops on one request** (3a-2). Tests: `FollowRequestBulkApprovalIntegrationTest#*`.
5. **Lists skip people in a block, with right paging** (3b-1); **counts agree with the lists** (3b-4). Tests: `FollowIntegrationTest.FollowListsAcrossABlock#*`, `.MutualFollowsPaging#*`, `.FollowCountsAcrossABlock#*`.
6. **Refusals reveal no block** (3a-2): approving or declining a request that a block removed answers like an unknown request.
7. **Every user field and every name or authored-text field is classified** (3b-1). Tests: `SchemaConventionsTest.BlockedUsers#*`.
8. **Nothing new logs an id, a name, a handle or the pair-lock key** (3a-2). Tests: `FollowBlockRaceIntegrationTest#outputNamesNoIdOrKey`.

## Findings (what the code does today, checked now)

**Block state and its caches.**
- **K1.** `BlockedUserContextImpl` (`J:user/service/BlockedUserContextImpl.java`, 69 lines) holds a `volatile Set<Long>` loaded once under `synchronized (this)` (`:27-38`); `loadBlockedUserIds` (`:45-68`) pages `findByBlocker_IdOrBlocked_Id(…, Limit.of(100), Sort.by("id"))` (`:51-52`) as `UserBlock` entities with EAGER `blocker`/`blocked`. The load borrows a connection while holding the monitor (database M7).
- **K2.** `AuthenticationGraphQlInterceptor` (133 lines) puts one context per operation under the private key `"blockedUserContext"` (`:32`) in `putPrincipalInContext` (`:92-98`, `create(principal.id())` at `:95`). An anonymous WebSocket operation gets `SecurityUtil.getAnonymousUser()` (`:76`, id `-1`, `SecurityConstants:12`) and so a database-backed context. Anonymous HTTP gets none.
- **K3.** `SubscriptionEventPrincipalInstrumentation` (`:14-25`) clears `PlaygroundPrincipal.attributes()` per event; that memo holds no block state.
- **K4.** Cerbos reads `blocked_user_ids` only in `P:game_media.yaml` (read) and `P:resource_metadata.yaml`, from a principal built per call. No second-level or query cache.
- **K5. DataLoaders persist per subscription.** One `DataLoaderRegistry` per `ExecutionInput`. java-dataloader 6.0.0 defaults `cachingEnabled` to true and Spring's `DefaultBatchLoaderRegistry` keeps it (adversarial I1, bytecode). Record keys with value equality keep an earlier event's answer: `GuestParticipantGraphQLDto(id, displayName, addedByUserId, gameCount)`, `GameRecordingGraphQLDto(gameId, recordedById, recordedAt)`, `GameMemberGraphQLDto`, `ChatRoomMemberGraphQLDto`.
- **K6.** `KEEP_SUBSCRIPTION_EVENTS_ORDERED` orders delivery only; event N+1 starts while N may still resolve, and both share one `GraphQLContext` and registry.
- **K7.** `GameEventPublisherImpl.publish` emits in `afterCommit` (`:52-57`) under `synchronized (sink)`; annotated controller methods run on `applicationTaskExecutor` (virtual threads), so per-event loads happen off the publishing thread (database M7).

**Follows, requests, blocks.**
- **K8.** `followUser` (`FollowServiceImpl:76-129`): block check by `userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id` directly (`:86-90`); private path (`:97-111`) reads preferences without a lock and calls `FollowRequestService.create`, which re-reads preferences and has an instant-follow branch (`:59-83`); public path saves (`:116`) then re-checks (`:118-123`).
- **K9.** Under READ COMMITTED the re-checks cannot see an uncommitted block, and with SEQUENCE ids (allocation 50) the insert is deferred to flush. `blockUser` (`:289-316`) deletes follows and requests and then inserts the block; a follow committed after its delete survives.
- **K10.** `approve` (`FollowRequestService:85-115`) saves, deletes, re-checks, and throws `AccessDeniedException("Cannot approve: one of the users has blocked the other")`, which `FollowRequestController.approve` (`:97-108`) returns as `FollowRequestNotFoundError(e.getMessage(), …)`. `decline` (`:117-127`) and `cancel` (`:129-141`) delete with no lock. `bulkApprove` (`:143-163`) has no block check, takes every pending request in one transaction and deletes them with `deleteAll`. Its only caller is `BulkFollowEventListener` (`@ApplicationModuleListener`, `:18-21`), published by `UserPreferencesService.updatePreferences` on PRIVATE → PUBLIC (`:70-72`). `FollowRequestService` depends on `UserBlockRepository` only for that re-check (constructor `:45-57`).
- **K11. Private-to-public race** (database M9). `followUser` decides the path from an unlocked read (`FollowServiceImpl:97`, `UserPreferencesService.getByUserId:47-52`, `@Transactional(readOnly = true)`). A follow request created after the bulk approval read the pending requests stays pending on a now public profile. The incoming-requests list sorts by `createdDate desc, id desc` (`FollowRequestController:53-54`), which `follow_request_target_id_idx (target_id)` (`V1:322`) cannot order (top-N sort over the whole backlog, database R2-M4). `updatePreferences` changes a managed entity, so its `UPDATE` reaches the database only at flush (`UserPreferencesService:54-79`).
- **K12.** `unfollowUser`: the service (`:131-152`) calls `getUserStrict`, finds no follow, returns empty; the controller (`FollowController:170-188`) then returns the full `User` (`:174-177`). The client reads `result.user.viewerFollowsUser` (`C:src/components/profile/follow-button.tsx:97`).
- **K13. Lists.** `followers` / `following` (`FollowController:83-113`, sort `createdDate desc, id desc` at `:66-67`) filter blocked rows in memory after paging (`FollowServiceImpl:190-204`) and keep the unfiltered `hasNext`. A fully filtered page is empty, and Spring GraphQL returns `EMPTY_CONNECTION` with `hasNextPage false`, ending the list. `getMutualFollows` (`:206-229`) has the same fault: it pages the viewer's following, keeps the mutual subset, and keeps the unfiltered `hasNext`; it sorts by `id` (`FollowController:121`), which no index orders within a follower.
- **K14. Counts.** `User.followerCount` / `followingCount` (`FollowController:256-263`) count every row with no viewer (`FollowRepository:30-35`); `CurrentUser` counts (`:266-273`) are the viewer's own, where a block already deleted the rows.
- **K15. Schema.** `follow.created_date` is nullable (`V1:297-311`), with `follow_follower_following_ux (follower_id, following_id)` and `follow_following_id_idx (following_id)`; `user_block` has `user_block_blocker_blocked_ux (blocker_id, blocked_id)` and `user_block_blocked_id_idx (blocked_id)` (`V1:341-342`). `T:user/repository/FollowRepositoryTest.insertFollow` (`:287-292`) inserts no `created_date` (database I3).
- **K16. Every writer** (grep over `J:`; database review's table): `followUser` public (`:116`), `create` (`:66`, `:78`), `approve` (`:96-97`), `bulkApprove` (`:151`, `:158`), `blockUser` (`:298-315`), `unblockUser` (`:325`), `unfollowUser` (`:148`), `removeFollower` (`:168`), `decline` (`:125`), `cancel` (`:137`). No seed data, no other native insert.

**Media.**
- **K17.** `endLivestream` (`GameMediaServiceImpl:234-249`) authorizes first (`:237`), returns VIDEO unchanged, and turns any other type, IMAGE and LINK included, into VIDEO (`:243`).
- **K18.** `P:game_media.yaml`: `read` for `user` hides items whose creator is in `blocked_user_ids`, for everyone, owners and editors included; `create` is allowed to `game_owner`, `game_editor`, `game_participant`; `delete` and `end` to `game_owner`, `game_editor` and the creator. Parent admins (`game_group_admin`, `game_league_admin`, the latter including organization admins, `LeaguePrincipalAttributeContributor.loadAdminLeagueIds:95-107`) are **not** in the media moderator set, though they may remove a player (`P:team_instance.yaml:30-34`) and B1a-2 counts them as organizers (`GameParentAdmins`). `Game.viewerCan.moderateMedia` is a Cerbos `delete` check on a synthetic media resource built with owner, editors and participants only (`GameCapabilityServiceImpl:260-266`, `:378`).
- **K19.** The media list (`GameMediaServiceImpl.getGameMedia:300-329`) plans `read` with `SecurityUtil.buildPrincipalWithBlockedIds` (no admin attributes) and maps only `game_media_creator_id` (`:67-69`). Per-item checks use `gameMediaContext` (owner, editors, participants, creator; `ResourceAttributeEnrichers:354-375`).
- **K20.** Client: `canDeleteMedia` reads `mediaNode.addedBy.id` (`C:src/components/game/game-media-gallery.tsx:263`); the livestream card shows `media.addedBy.username` (`C:src/components/game/live-stream-section.tsx:40`); `addedBy` is non-null in `C:src/lib/types/game-media.ts:26`. The client never calls `endLivestream`.

**Names and authored text the `User` guard cannot see** (adversarial C1, M14). `LeaguePlayer.displayName: String!` (`G:league/league-player.graphqls:12`) is copied from the joining account (`InvitationServiceImpl:301-304`); `GroupPlayer.displayName: String!` (`G:group/group.graphqls:132`) likewise for real-user rows. `GameIssueReportedNotification.note` (`G:league/notification.graphqls:235`) and `GameResultVoidedNotification.reason` (`:278`) are shown across a block while `GameResultDisputedNotification.note` is withheld (`LeagueNotificationController:458-470`). `TextChatMessage.content` and `MediaChatMessage.caption` belong with chat (Q-D).

**Hidden ordering.** `HiddenUsers.playersOnGame` (`J:user/controller/dto/HiddenUsers.java:62-78`) moves hidden entries to the end; fine for a roster, wrong for RSVP and waitlist order (adversarial I10).

## Design and brief corrections

- **DC1 (E5).** An anonymous WebSocket operation gets a database-backed context for id -1, not `empty()` (K2).
- **DC2 (E5, F6).** DataLoader caches persist per subscription too (K5); reloading the set alone leaves `recordedBy` and guest `addedBy` stale.
- **DC3 (F6).** The design's "expire it after a short time" leaves the TTL as a window where a block does not apply; rejected (PD1).
- **DC4 (brief item 3).** The public-path re-check does not close the race (K9); approve's has the same flaw and names the block (K10); `bulkApprove` and the private path have no check; the block side has the mirror race; `decline`/`cancel` collide with approve; and the private-to-public switch leaves requests behind (K11).
- **DC5 (brief item 5).** A unit test fails without the filter for followers (`FollowServiceImplTest:503-518`); none covers following; the integration test passes without it (`FollowIntegrationTest:421-466`). The paging fault is worse than short pages (K13), and `mutualFollows` shares it.
- **DC6 (brief item 4).** `endLivestream` authorizes first (K17). The real gap is that an organizer cannot see, end or delete media from someone in a block with them at all (K18); Q-E.
- **DC7 (design Q5).** Its premise that league screens show people in full goes with 3c.
- **DC8 (design D8 / F10).** `GameMedia.addedBy` is reachable across a block only through `endLivestream` (B1a's guard already records this).

## Decisions (this plan's)

- **PD1. F6: a fresh lazy context per event, plus a DataLoader reset (chosen).**

| Option | Query cost per event per subscriber | Several instances | Races | Verdict |
|---|---|---|---|---|
| **(a) Fresh lazy context per event** | 0 if the event touches no block-aware field, else 1 index-only query (Task 1, PD2). S subscribers on a game: S queries per event, each on its own executor thread (K7) | Correct anywhere: the database is the source of truth | A block committed before the event's first read applies to that event. Because event N+1 can start while N still resolves (K6), N+1's reset can swap the context and clear the caches under N, so one event can mix the set from before and after a block that commits during it. No new leak: the viewer sees before and after across consecutive events anyway (adversarial M1) | **Chosen** |
| (b) Drop the set on a block event | 0 until a block | Needs a user→contexts registry on every instance and a bus; sinks are in-memory per instance | Stale window between commit and delivery; lost invalidations | Rejected |
| (c) Close the subscription | 0 | Same as (b) | Tells the blocked person they were just blocked | Rejected |
| (d) TTL (design) | 1 per TTL | Correct after the TTL | Stale for the TTL | Rejected (DC3) |

  Two conditions (database M7): the instrumentation creates the context but never loads it (it runs on the publishing thread inside another transaction's `afterCommit`); and the context loads outside its monitor and publishes the result with a compare-and-set, so no thread holds a monitor while borrowing a connection.

- **PD2. The set is ids from one index-only query.** `UserBlockRepository.findCounterpartIdsOf(Long userId)`: native `select blocked_id from user_block where blocker_id = :userId union all select blocker_id from user_block where blocked_id = :userId`, `Set.copyOf` dropping the duplicate a mutual block gives. `V1` replaces `user_block_blocked_id_idx (blocked_id)` with `user_block_blocked_blocker_idx (blocked_id, blocker_id)`, so both arms are index-only (database M6: 1.3 ms / 26 buffers at 5,000 blocks against 2.6 ms / 35). The new index still serves `fk_user_block_blocked`, `findPairsBetween` and the reverse probe.

- **PD3. Anonymous principals get `BlockedUserContext.empty()`** in the interceptor and the per-event reset.

- **PD4. One advisory lock per unordered pair.** Rows to lock may not exist yet, so row locks cannot cover inserts. Key `'user-pair:' || low || ':' || high`, hashed with `hashtextextended(…, 0)` (precedent `ResourceMetadataRepository.lockOwnerSlot:52-54`, `MANDATORY`). Multi-pair locking happens in one statement ordered by the hash itself, so a key-string collision cannot invert the order (adversarial M7, database M3): `select count(pg_advisory_xact_lock(k)) from (select distinct hashtextextended(x, 0) as k from unnest(cast(:keys as text[])) x order by k) s`. The database review measured the lock table running out between 14,000 and 16,000 advisory locks in one transaction; chunks of at most 100 keep every transaction far below that.

- **PD5. Who takes the lock, and the claim.**
  - `blockUser`: first statement.
  - `followUser`: after both accounts are confirmed to exist, before the block check. The after-save re-check (`:118-123`) is deleted: under the lock it is dead, and keeping it hides mutation 1 from the integration test (database M1).
  - **The visibility read that decides the path** (adversarial R2, database R2-M3). The unlocked `userPreferencesService.getByUserId(targetUserId)` at `FollowServiceImpl:97` is **replaced**, for every target, by `UserPreferencesRepository.findProfileVisibilityForShare(Long userId)`: native scalar `select profile_visibility from user_preferences where playground_user_id = :userId for share`, returning `ProfileVisibility` (fallback if Spring Data does not convert the scalar: `String` and `ProfileVisibility.valueOf`), annotated `@Transactional(propagation = MANDATORY)` and never read-only (`FOR SHARE` fails in a read-only transaction, measured). It is the only preferences read in `followUser`, taken after the pair lock. A scalar is used because an entity query would hand back an instance Hibernate already manages (open-in-view defaults to on; `application.yaml` does not set it) without its committed state, which would keep K11 open. `create` loses its own re-read and instant-follow branch and becomes `MANDATORY`. Closes K11 in both orders (measured, database re-review §3). No lock cycle: the visibility change holds only the row and takes no pair lock; `followUser` and a bulk chunk both take pair locks first, then the row in share mode.
  - `approve`, `decline`, `cancel`: read the request's two account ids only (`findPairById`, a JPQL projection, so no request entity stays managed after the counted delete; fix round 2) → not found or not the caller's → the unknown-id answer; lock the pair; claim with a counted delete, `@Modifying @Query("delete from FollowRequest r where r.id = :id and r.target.id = :targetId")` returning `int` (`cancel`: `r.requester.id = :requesterId`); 0 means the unknown-id answer. `approve` then inserts with `insertIgnoreDuplicate` and reads back the follow for its response. The after-save block re-check and its message go, and `UserBlockRepository` leaves `FollowRequestService` (adversarial M3).
  - **Bulk approval** (ruling 1 of both rounds; database I1, R2-I1, R2-M2, R2-M4; adversarial I3, R1, R6).
    - `BulkFollowEventListener` becomes `@ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)` (attribute present in Modulith 2.0.3) and calls `PendingFollowRequestApprover.approveAll(targetId)`, the one loop, shared with the job: `while (followRequestService.approveNextChunk(targetId, 100))`, a `@Transactional` method.
    - Each chunk, in this order:
      1. reads the target's 100 oldest pending requests: native `select id, requester_id from follow_request where target_id = :t order by created_date, id limit 100`, served by `follow_request_target_created_idx (target_id, created_date DESC, id DESC)` scanned backward. **No cursor (fix round 2):** every row a chunk reads is claimed or already gone, and no request can be created while the account is public, so reading the oldest remaining rows again is equivalent;
      2. locks their pairs in one statement (PD4);
      3. reads the target's visibility with `findProfileVisibilityForShare` and, **unless it is PUBLIC, claims nothing and returns "stop"** (same lock order as `followUser`: pairs, then the row);
      4. claims with `delete from follow_request where target_id = :t and id = any(:ids) returning requester_id`;
      5. inserts follows for exactly the claimed requesters (`insertIgnoreDuplicate`) and publishes one `BulkFollowRequestApprovedEvent` for them;
      6. returns whether there may be more: a full chunk read and the account still public.
    - The loop ends when a chunk reads fewer than 100 rows or the account is no longer public. Every row read leaves the table (claimed, or already deleted by a cancel or a block), approved or not, so a request that cannot be approved (a duplicate follow, a block) never stops the loop.
    - Arrays are bound as arrays: repository parameters are `String[] keys` and `Long[] ids`, never a `Collection`, which Hibernate would expand to `(?, ?, …)` inside `cast(… as text[])` and `any(…)` (database R2-M2).
    - **A request that arrives while the loop runs.** While the account is PUBLIC none can: `followUser` reads PUBLIC under `FOR SHARE` and follows directly. Every request in the backlog committed before the switch did (the switch's `UPDATE` waited for it), so every chunk sees all of them whatever their `created_date` or id order (ids are not in commit order: `follow_request_seq` increments by 50, `V1:13`). If the owner switches back to PRIVATE mid-loop, the next chunk reads PRIVATE and stops; requests made under PRIVATE commit only after that switch, so no chunk approves them (R1, R2-I1), and the remaining backlog stays pending, as it does today. If the owner then switches to PUBLIC again, that switch publishes its own event and its loop starts from the oldest request, so a request made in the private window is approved by the second loop.
    - **Recovery is driven by the data, not by the event registry** (adversarial R6; ruling 2, replaced in fix round 2 after the database review's M2). A Quartz job `PublicAccountFollowRequestApprovalJob` in `J:user/job/`, registered in `QuartzConfiguration` every 5 minutes, calls `PendingFollowRequestApprover.approveAllOnPublicAccounts()`: `FollowRequestRepository.findPublicTargetsWithPendingRequests()` (public accounts that still have pending requests), then `approveAll` for each. That covers a failed run, a crashed run and leftovers from any other cause (such as M1 below), with no staleness step, no registry and no event deserializing. One account that fails is logged by exception class only, with no id, and the next one still runs. No Modulith dependency or `spring.modulith.*` key is added.
      - Safe to repeat, also concurrently with the listener or on two instances (Quartz is not clustered): a chunk's claim is a counted delete, its insert ignores duplicates, and the visibility check stops a run on an account that went private.
      - The finder scans `follow_request` once with a hash join on public preferences: about 40-60 ms for 200,000 pending requests on 16,666 private accounts (`L:explain/finder.log`), linear in pending requests.
  - **`updatePreferences` reads its row with `PESSIMISTIC_WRITE`** (`findLockedByPlaygroundUser_Id`, `for no key update`; database M1, fix round 2). Two saves at once lost each other's fields, and could leave the account PUBLIC with a request that nothing approves. The save takes no pair lock, so no cycle: `followUser` and the chunks take pairs, then the row in share mode; the save takes only the row, earlier than its `UPDATE` did.
  - `unblockUser`, `unfollowUser`, `removeFollower` **take the pair lock too** (coordinator ruling, fix round 1), before the row is read: every write to `follow`, `follow_request` or `user_block` for a pair holds the pair lock. Without it two concurrent unfollows, removes or unblocks of one row end with the second entity delete affecting 0 rows (an untyped error), and an unfollow could slip between an approve's insert and its read.
  - Not taken: an entity listener that fails a write whose pair is unlocked (database M11). Every writer in K16 is covered by a task here, and the race tests fail if any loses its lock. Revisit when a new writer appears.

- **PD6. Unfollow (Task 3, waits for Q-F).** Default (ruling 3): unfollow is idempotent. Across a block it deletes any follow row that exists in that direction and answers `UnfollowUserResponse { user: null, wasMutualFollow: false }`. SDL `user: User` (nullable), `NULL_WHEN_HIDDEN`, pinned. Consistent with E9 (a block is not secret: `followUser` answers `UserBlockedError`, `Query.user` answers null). **If the owner wants blocks kept secret (Q-F "yes")**, Task 3 instead answers exactly as for an unknown account (`UserNotFoundError`), and the same PR must also make `Query.user` answer `NOT_FOUND` for an account in a block (today `null`, `UserController:62-64`), `followUser` answer `UserNotFoundError` instead of `UserBlockedError`, and the game-invitation, direct-message and roster-add refusals answer not-found; the client's follow button then shows "account not found" instead of flipping to "not following". That is about +600 backend lines and a client copy change, and it supersedes design E9.

- **PD7. Follow lists and mutual follows in SQL (Task 4, 3b-1); counts (Task 4c, 3b-4, waits for Q-B).**
  - `FollowRepository extends JpaSpecificationExecutor<Follow>`; a small `FollowSpecifications` with `followersOf(userId)`, `followingOf(userId)` and `notInABlockWith(viewerId, side)` (two correlated `NOT EXISTS` on `UserBlock`: `blocker = viewer and blocked = row.side`, `blocker = row.side and blocked = viewer`). Scrolled with `findBy(spec, q -> q.sortBy(sort).limit(n).scroll(position))`. No viewer (anonymous or no context) → no filter. `getFollowers` / `getFollowing` take the viewer id, not the set. Measured by the database review: 0.48–1.8 ms per execution at 5,000 blocks against 8.7–19.1 ms for a prepared `NOT IN`, no 65,535-parameter ceiling, one SQL string for every viewer, and the filter decided in the list's own snapshot.
  - `V1`: `follow.created_date` `NOT NULL` (no default, like `follow_request.created_date`); `follow_following_id_idx` replaced by `follow_following_id_created_idx (following_id, created_date DESC, id DESC)`; new `follow_follower_id_created_idx (follower_id, created_date DESC, id DESC)`. `(created_date, id)` is a total order and a unique cursor (`id` is the key); bulk approvals write equal `created_date`s and page correctly (database I3, measured). `FollowRepositoryTest.insertFollow` binds increasing timestamps.
  - **Counts (3b-4, waits for Q-B; Q-B default): what the viewer can open.** `User.followerCount` / `followingCount` take the viewer: total (existing batched query) minus a batched native count of follows between the viewer's counterparts and the batch's accounts: `select f.following_id, count(*) from follow f where f.following_id in (:userIds) and f.follower_id in (select blocked_id from user_block where blocker_id = :viewer union all select blocker_id from user_block where blocked_id = :viewer) group by f.following_id` (the mirror for following). Cost (database R2-I3, measured): the counterpart list index-only (PD2); PostgreSQL reads the batch's follow rows through `follow_following_id_created_idx` and hash-joins the viewer's counterparts, so the cost follows the batch's follower total, not blocks × accounts. On a 20-account batch holding a 20,500-follower account: about 5–8 ms on top of the total's 5–7 ms, for 300 and 5,000 blocks; 0.1 ms with no blocks (empty hash, outer side skipped). Forcing probes of `follow_follower_following_ux` is worse at 5,000 blocks (30.7 ms), so the query is left to the planner and the plan-shape test asserts the hash plan's indexes. A mutual block subtracts once (`IN` is a semi-join). Two statements (total, then subtraction) can be off by one in a single response when a follow commits between them; one statement (database R2-M5) is not taken (ruling 3): the skew is harmless and the list itself is a third statement anyway. `CurrentUser` counts are unchanged (K14). Anonymous: totals, matching the unfiltered list.
  - **`mutualFollows`** (ruling 2, adversarial M13): `followingOf(viewer)` and an `EXISTS` reverse-follow probe on `follow_follower_following_ux`, keyset-scrolled over `createdDate desc, id desc` (served by `follow_follower_id_created_idx`); the SDL description says "most recently followed first". A block deletes follows both ways, so no block filter is needed.
  - Deep pages cost in proportion to their depth, because Spring Data renders the keyset as `(a < :a) or (a = :a and b < :b)`, a filter rather than an index condition (database I5, measured 3.8 ms at depth 15,000, linear). Recorded in the PR; fixed app-wide by the queued row-value keyset PR, not here, because it concerns every keyset list.

- **PD8. `endLivestream` ends livestreams only (Task 5a, no answer needed).** LIVESTREAM → VIDEO; VIDEO → success with no write (retries and a race with the heartbeat auto-transition must not fail; telling an ended stream from an uploaded video would need new state for no product gain); IMAGE or LINK → `InvalidInputError(message "Only a livestream can be ended.", field null, code "NOT_A_LIVESTREAM")` (`field` null: the rule is about the target, `G:errors.graphqls:27`, adversarial M10), checked after authorization. `EndLivestreamResponse.gameMedia` stays `VideoMedia!`.

- **PD9. Media across a block (Task 5b, waits for Q-E).** Default (ruling 4): the game's owner, editors **and parent admins** see every item, including one from someone in a block with them, with `addedBy: null`, and may end or delete it; everyone else in a block still has the item omitted.
  - Parent admins belong in the set: they already remove players (`P:team_instance.yaml:30-34`) and count as organizers for B1a-2's self-join refusal; a league admin responsible for a game should be able to take down a stream there. Today they cannot moderate media at all, so this widens moderation for them independent of blocks; the owner's Q-E answer covers both.
  - Policy: `read` gains a rule for derived roles `game_owner`, `game_editor`, `game_group_admin`, `game_league_admin` with no block condition; `delete` and `end` gain `game_group_admin`, `game_league_admin`.
  - Code: the media list and per-item checks build the principal with `GamePermissionPrincipals.build(principal, blockedIds)` (admin attributes); `GAME_MEDIA_ATTR_MAP` gains `game_owner_id`, `game_editor_ids`, `game_group_id`, `game_league_id` from `GameVisibilityAttributeMaps` over `root.get("game")`; `gameMediaContext` and the synthetic capability resource (`GameCapabilityServiceImpl:260-266`) carry the league and group ids, so `viewerCan.moderateMedia` follows the policy.
  - SDL: `addedBy: User` (nullable) on `GameMedia` and its four types, `NULL_WHEN_HIDDEN` through `HiddenUsers.shown` in `resolveAddedBy` with the block context.
  - Client PR first: `addedBy` nullable in `game-media.ts`; `canDeleteMedia` uses `mediaNode.addedBy?.id`; the livestream card omits "Added by" when null; the `moderateMedia` description changes.

- **PD10. 3p: one name and attributions (adversarial I9, ruling 7; scope moved to 3c-1 per adversarial R5).** `union GameUser` → `Person`; `BatchUserResolver` gains an attribution operation (a `User` or null when hidden), first used by `GameResult.reportedBy` / `confirmedBy` (already nullable, `G:league/game-result.graphqls:3,5`; the client does not select them), which move here from B1b-1 so the new operation ships with its caller, with the descriptions the design gives (`design.md:288`, adversarial R7). The scope parameter (`HiddenScope`, game handles byte-for-byte unchanged) and the in-place operation (I10) move to 3c-1 with their first callers: nothing needs a non-game scope until Q-A is answered.

- **PD11. Guard (Task 6, ruling 8).** Keep the existing "every field that can return a `User` is classified" test (`SchemaConventionsTest:340-355`), which is what fails the build for a new field. Add treatments `SHOWN_ON_PURPOSE` (pinned) and `INTERFACE` (a label for `Edge.node`, `HasUser.user`, `GameMedia.addedBy`; their implementers are already required by the same test). Add `TEXT_FIELDS`: every field of an object or interface type (not inputs, not `Error` implementers) named `displayName`, `username`, `firstName`, `lastName`, `biography`, `note`, `reason`, `content` or `caption` must be classified, with the same "every field classified" test. Dropped from revision 1: owner-PR strings in test code, the `@Disabled` test, and an implementer cross-check (adversarial M11). The last B1b PR deletes `SHOWN` from the enum.

- **PD12 (3c, Q-A). Group, league and organization members in a block, admins included, see each other hidden in place.** Rows stay; `user` is a `Person` with a handle scoped to (viewer, group | league | organization, account); the name a row copies from the account (`LeaguePlayer.displayName`, `GroupPlayer.displayName`) becomes nullable and null when hidden (placeholders keep theirs); attributions are null; `InvitePreview.displayAdmins` leaves them out; order is kept where it stands (I10). Admins act on hidden rows by handle. Plain cost: **a member can make themselves anonymous to a league's admins by blocking them** (the block set is direction-blind), and the admins then manage that member only by handle on the league's screens. The alternative, exempting admins, lets an admin name a hidden game player by comparing the league roster with the game roster, which undoes B1a for exactly the people it is about.

## Privacy

- New error text: "Only a livestream can be ended." (fixed). Approve, decline and cancel after a block or a collision answer with the unknown-request message verbatim; the "blocked the other" text is deleted.
- The pair-lock key never leaves the bind parameter. Postgres' deadlock detail shows only the two hash halves.
- Rewritten methods' debug lines lose their ids.

## Owner questions

Plain product language; the plan builds each default.

- **Q-A. Should group, league and organization members who are in a block see each other, and should admins?** Default: everyone sees "Hidden player" in that person's place, admins too, and admins manage them through that entry. Cost: anyone can make themselves anonymous to a league's admins by blocking them; the alternative (admins see everyone by name) lets an admin work out who a hidden player on a league game is. Blocks 3c.
- **Q-B. Should follower and following counts on someone's profile leave out people you are in a block with?** Default: yes, the count matches the list you can open. Cost: a few milliseconds per profile for viewers with many blocks; the alternative (totals) shows "12 followers" over a list of 11, which reads as a bug and tells you the gap anyway. Built in 3b-4, which waits for this answer; with "totals", 3b-4 is replaced by a description change.
- **Q-C. Should a block stop league, group and organization invitations between the two people, and cancel pending ones?** Default: a block cancels pending invitations between the inviter and the invitee (as it already cancels follow requests); inviting, accepting or joining by link is refused when the joiner is in a block with any current admin of that league or group, matching how a game refuses a self-join across a block with its organizers. Cost: one admin's block keeps that person out of every league or group the admin runs, and another admin's invitation then fails for a reason the inviting admin cannot see. The refusal's wording follows Q-F. Blocks 3c-3.
- **Q-D. In a shared chat room, what do two people in a block see of each other?** Default: "Hidden player" in their place, with their messages' text withheld. Cost: the conversation has visible gaps. Blocks B1b-3.
- **Q-E. Can a game's organizers see and remove media posted by someone they are in a block with?** Default: yes: the owner, editors and league or group admins see the item without the poster's name and can end or delete it; everyone else in a block still does not see it. This also lets league and group admins moderate media on their games, which they cannot do today. Cost: the organizer knows a hidden person posted something. Today the organizer cannot see, end or delete it at all. Blocks 3b-3.
- **Q-F. Should blocks stay secret?** Default: no, as the design decided: following someone in a block says so, and unfollowing them simply succeeds. Cost of "yes": every refusal across a block (follow, unfollow, invitations, direct messages, roster adds) and looking the person up must look like the account does not exist, about 600 more lines and new error copy in the app. Blocks 3b-2.

---

## File map (B1a-3a-1)

| File | Change |
|---|---|
| `J:configuration/graphql/SubscriptionEventPrincipalInstrumentation.java` | fresh context and DataLoader reset per event |
| `J:configuration/graphql/AuthenticationGraphQlInterceptor.java` | `BLOCKED_CONTEXT_KEY` package-private; anonymous → `empty()` |
| `J:user/service/BlockedUserContextImpl.java` | load outside the monitor, compare-and-set; `findCounterpartIdsOf` |
| `J:user/repository/UserBlockRepository.java` | `findCounterpartIdsOf` |
| `V1` | `user_block_blocked_blocker_idx (blocked_id, blocker_id)` replaces `user_block_blocked_id_idx` |
| `T:configuration/graphql/SubscriptionEventPrincipalInstrumentationTest.java` | new cases |
| `T:user/service/BlockedUserContextTest.java` | new cases |
| `T:user/repository/UserBlockRepositoryTest.java` | counterpart ids and plan shape |
| `T:integration/WebSocketSubscriptionIntegrationTest.java` | mid-subscription cases, caching assertion |
| `T:integration/LeagueNotificationIntegrationTest.java` | mid-subscription dispute note |

## Task 1: A block applies to the next subscription event (about 650 lines)

- [ ] **Step 0: Branch** `fix/blocks-apply-per-event` after B1a-2 merges.
- [ ] **Step 1: Failing tests.**

```java
// SubscriptionEventPrincipalInstrumentationTest
@Test void eachEvent_replacesTheBlockedUserContext_withoutLoadingIt() { }
  // key holds context A; after beginSubscribedFieldEvent it holds the factory's B for the principal's id; B's repository mock untouched.
  // catches: context kept (F6); a load on the publishing thread (PD1)
@Test void eachEvent_anonymousPrincipal_emptyContext_factoryNotCalled() { }   // catches: DC1
@Test void eachEvent_noContextUnderTheKey_noneAdded() { }                     // guard
@Test void eachEvent_clearsEveryDataLoaderCache() { }
  // two DataLoaders primed with one key each; after the call, load(key) calls each batch function again. catches: K5

// BlockedUserContextTest
@Test void firstUse_loadsWithOneCounterpartQuery_secondUseDoesNot() { }  // times(1). catches: paged entity load kept
@Test void concurrentFirstUse_noMonitorHeldWhileLoading() { }
  // two threads call getBlockedUserIds. The repository stub's first call waits on a latch until the stub is called a second
  // time (await timeout 5 s); both threads finish and each gets the set. A synchronized load never makes the second call, so
  // the latch times out. catches: synchronized load (database M7; wording per adversarial R8, database R2-M1)
@Test void neverUsed_neverLoaded() { }                                     // guard

// UserBlockRepositoryTest (slice)
@Test void findCounterpartIdsOf_bothDirections_mutualOnce() { }           // A→B, C→A, A↔D → {B, C, D}
@Test void findCounterpartIdsOf_bothArmsIndexOnly() { }
  // EXPLAIN (COSTS OFF), enable_seqscan and enable_bitmapscan off: "Index Only Scan using user_block_blocker_blocked_ux" and
  // "Index Only Scan using user_block_blocked_blocker_idx". catches: index not changed in V1

// WebSocketSubscriptionIntegrationTest.GameEvents
@Test void subscriptionDataLoaders_cacheByDefault() { }
  // guard. A test-only Instrumentation bean records the registry seen in beginSubscribedFieldEvent during a gameEvents
  // subscription; every DataLoader in it reports getOptions().cachingEnabled() == true.
  // Protects against a configuration change that makes the reset look unnecessary (adversarial I1)
@Test void blockMidSubscription_nextRosterEventHidesThePerson_unblockShowsThemAgain() { }
  // public team game: owner and member M on a team. V subscribes (roster selection as in rosterUpdated_blockedJoiner_isHiddenUser_bystanderSeesUser).
  // Event 1: owner adds guest G1 (addGuestToTeamInstance) → M is a User. M blocks V over HTTP.
  // Event 2: owner removes G1 → M is a HiddenUser. M unblocks V. Event 3: owner adds guest G2 → M is a User. catches: F6
@Test void blockMidSubscription_guestAddedByNullOnTheNextEvent() { }
  // guest G exists before V subscribes. Selection: teamInstance { guests { id displayName gameCount addedBy { id } } }.
  // Event 1: owner adds guest G2 (TeamRosterUpdatedEvent). Owner blocks V. Event 2: owner removes G2.
  // Asserts G's id, displayName and gameCount are equal in both events (same DataLoader key), addedBy is the owner then null.
  // catches: K5 (RED even with the context fix alone)

// LeagueNotificationIntegrationTest
@Test void blockMidSubscription_disputeNoteWithheldOnTheNextEvent() { }
  // both results and both games set up before any block (adversarial M8: a later setup can hit B1a-2's self-join refusal).
  // V subscribes to notificationEvents; disputer D disputes result 1 → note shown; D blocks V; D disputes result 2 → note null.
```

- [ ] **Step 2: RED** (`L:t1-red.log`): compile failure on `findCounterpartIdsOf`; after adding only the repository method, `L:t1-red2.log` shows the instrumentation tests, `concurrentFirstUse_…` and the three `blockMidSubscription_*` tests failing. `subscriptionDataLoaders_cacheByDefault` is a guard.
- [ ] **Step 3: Implement** PD1–PD3. `clearAll` stays in all cases (adversarial I1).
- [ ] **Step 4: GREEN** (`L:t1-green.log`), full suite (`L:t1-all.log`). **EXPLAIN** seeded (`L:explain/counterparts.log`) for 0, 300 and 5,000 blocks: both arms `Index Only Scan`, `Heap Fetches: 0`.
- [ ] **Step 5:** checkpoint review; commit `fix(user): apply a block or unblock to the next event of an open subscription`; ready gate (`spotlessCheck`, full suite, `git diff --quiet $(cat L:base-3a-1.txt) -- src/main/resources/graphql`), whole-branch review, PR.

**Required mutations.** (1) Remove the `put(BLOCKED_CONTEXT_KEY, …)` → the roster test fails. (2) Remove `clearAll` → `blockMidSubscription_guestAddedByNullOnTheNextEvent` and `eachEvent_clearsEveryDataLoaderCache` fail. (3) `union all` arm 2 removed → `findCounterpartIdsOf_bothDirections_mutualOnce` fails. (4) Call `getBlockedUserIds()` in the instrumentation → `…_withoutLoadingIt` fails.

## File map (B1a-3a-2)

| File | Change |
|---|---|
| `J:user/repository/UserBlockRepository.java` | `lockPairs(String[] keys)` (`MANDATORY`, one statement, hash-ordered) |
| `J:user/service/UserPairLock.java` | new: `lock(a, b)`, `lockAll(self, others)` building keys |
| `J:user/service/impl/FollowServiceImpl.java` | lock in `followUser`, `blockUser`; `FOR SHARE` preferences read; delete the after-save re-check; ids out of logs |
| `J:user/service/FollowRequestService.java` | `create` `MANDATORY`, no own re-read; `approve`/`decline`/`cancel` lock and claim; `approveNextChunk`; `UserBlockRepository` removed |
| `J:user/repository/FollowRequestRepository.java` | `deleteForTarget`, `deleteForRequester` (counted); `findPairById` (two ids); native `findChunk` (oldest 100, no cursor); `claimChunk(Long targetId, Long[] ids) … returning requester_id`; native `findPublicTargetsWithPendingRequests`; unused `findByTarget_Id(Long)` removed |
| `V1` | `follow_request_target_created_idx (target_id, created_date DESC, id DESC)` replaces `follow_request_target_id_idx` |
| `J:user/repository/UserPreferencesRepository.java` | native scalar `findProfileVisibilityForShare` (`MANDATORY`, not read-only); `findLockedByPlaygroundUser_Id` (`PESSIMISTIC_WRITE`) |
| `J:user/service/UserPreferencesService.java` | `updatePreferences` reads with the write lock |
| `J:user/service/impl/FollowServiceImpl.java` (again) | the read at `:97` replaced by the scalar, for every target |
| `J:user/service/PendingFollowRequestApprover.java` | the one chunk loop (`approveAll`) and the job's per-account sweep |
| `J:user/service/impl/BulkFollowEventListener.java` | `propagation = NOT_SUPPORTED`; calls `approveAll` |
| `J:user/job/PublicAccountFollowRequestApprovalJob.java`, `J:configuration/QuartzConfiguration.java` | new job and its trigger (no Modulith registry, no new dependency, no `application.yaml` change) |
| `J:user/controller/FollowRequestController.java` | approve: drop the `AccessDeniedException` branch |
| tests | `UserBlockRepositoryTest`, `FollowRequestRepositoryTest`, `UserPreferencesRepositoryTest`, `UserPairLockTest`, `FollowServiceImplTest`, `FollowRequestServiceTest`, `T:integration/FollowBlockRaceIntegrationTest` (new), `T:integration/FollowRequestBulkApprovalIntegrationTest` (new), `FollowRequestIntegrationTest` |

## Task 2: One lock per pair of accounts (about 1,450 lines)

- [ ] **Step 1: Failing tests.**

```java
// UserBlockRepositoryTest (slice: SQL only)
@Test void lockPairs_outsideATransaction_throws() { }      // NOT_SUPPORTED TransactionTemplate, as ResourceMetadataRepositoryTest:195-201
@Test void lockPairs_takesOneAdvisoryLockPerDistinctHash() { }  // pg_locks count for 3 keys, one duplicated → 2. catches: a Collection
                                                                 // parameter expanded to (?, ?, …) inside cast(… as text[]) (database R2-M2)
// FollowRequestRepositoryTest (slice)
@Test void claimChunk_bindsTheIdsAsOneArray_returnsTheClaimedRequesters() { }   // database R2-M2
@Test void findChunk_oldestFirst_tiesById_onlyTheTargets() { }
@Test void findChunk_planIsIndexScanBackward_noSort() { }
@Test void findPublicTargetsWithPendingRequests_onlyPublicAccountsWithARequest() { }
@Test void incomingList_planIsIndexScan_noSort() { }   // the list FollowRequestController:53-54 sorts by; database R2-M4
// UserPreferencesRepositoryTest (slice)
@Test void findProfileVisibilityForShare_outsideATransaction_throws() { }       // MANDATORY
@Test void findProfileVisibilityForShare_takesARowShareLock() { }               // pg_locks shows RowShareLock on user_preferences

// UserPairLockTest (unit)
@Test void lock_normalizesTheOrder() { }                    // lock(b, a) sends the same key as lock(a, b)
@Test void lockAll_sendsEveryDistinctKeyInOneCall() { }     // catches: one round trip per lock (database M3)

// FollowServiceImplTest
@Test void followUser_locksBeforeTheBlockCheck() { }        // InOrder over userPairLock and userBlockRepository.exists…(…) (adversarial M4)
@Test void followUser_readsVisibilityForShareAfterTheLock_noOtherPreferencesRead() { }
  // InOrder: userPairLock.lock, findProfileVisibilityForShare; verify(userPreferencesService, never()).getByUserId(any()).
  // Both a public and a private target. catches: the unlocked read at :97 kept beside the locked one (adversarial R2)
@Test void blockUser_locksBeforeTheDeletes() { }

// FollowRequestServiceTest
@Test void approve_locksThenClaims_zeroIsNotFound() { }
@Test void decline_and_cancel_lockThenClaim() { }
@Test void approveNextChunk_fullChunk_readsLocksChecksVisibilityClaimsInsertsInOrder_mayHaveMore() { }
@Test void approveNextChunk_notPublic_claimsNothing_returnsStop() { }

// FollowBlockRaceIntegrationTest (new; GameRowLockGate.holding around the first writer's service call)
@Test void pairLock_samePairWaits_otherPairDoesNot() { }    // moved here from the slice (adversarial I2, database M5)
@Test void blockHolds_publicFollowWaits_refused_noFollow() { }
@Test void publicFollowHolds_blockWaits_followDeleted() { }
@Test void blockHolds_privateFollowWaits_refused_noRequest() { }
@Test void privateRequestHolds_blockWaits_requestDeleted() { }
@Test void blockHolds_approveWaits_notFound_noFollow() { }
@Test void approveHolds_blockWaits_followDeleted() { }      // adversarial M5
@Test void approveHolds_declineWaits_notFound() { }         // adversarial I4. guard: the counted delete passes with or without the lock
@Test void declineHolds_approveWaits_notFound_noFollow() { }
@Test void cancelHolds_approveWaits_notFound_noFollow() { }
@Test void visibilityChangeHolds_privateFollowWaits_followsDirectly() { }
  // the gate step is updatePreferences(PRIVATE→PUBLIC) followed by userPreferencesRepository.flush(): the UPDATE must reach the
  // database inside the gate, otherwise no row lock exists until commit (adversarial R3, database R2-I2). followUser waits on the
  // row (awaitWaiters(1)); release → an instant follow, no request. catches: K11 (today: a request that stays pending)
@Test void privateFollowHolds_visibilityChangeWaits_bulkApprovesTheRequest() { }
@Test void outputNamesNoIdOrKey() { }                       // DEBUG/TRACE raised; no "user-pair:", no username, no id

// FollowRequestBulkApprovalIntegrationTest (new)
@Test void moreThanOneChunk_allApproved_noneLeft() { }      // 250 requests, chunk 100 → three transactions (count commits), 250 follows
@Test void blockHolds_bulkWaits_othersFollowed_blockedOneNot() { }
  // R1 blocks T inside the gate; bulk on a thread waits; release; R2 follows, R1 does not, no request left.
  // catches (today): deleteAll meets the block's row lock, StaleStateException rolls back R2 too (adversarial M5)
@Test void bulkHolds_blockWaits_followDeleted() { }         // adversarial M5
@Test void bulkHolds_cancelWaits_cancelNotFound_requesterFollows() { }
@Test void requestThatCannotBeApproved_loopStillEnds() { }
  // a requester already follows T (duplicate) and another request is cancelled between read and claim; every request is gone,
  // the loop returns. catches: a loop that waits for "approved == 0"
@Test void requestGoneBetweenReadAndClaim_fullChunkReadGoesOn_othersApproved_noneLeft() { }
  // 150 requests; a gate holds one pair of chunk 1, which waits in its lock statement; another chunk-1 request is deleted;
  // release. 149 follows, nothing pending, no job run. catches: a loop that goes on only when "claimed == size"
@Test void ownerGoesPrivateMidBulk_newRequestAndRemainingBacklogStayPending() { }
  // 250 requests, chunk 100. A gate holds the pair lock of T and the requester of the 150th-oldest request
  // (GameRowLockGate.holding(…, () -> userPairLock.lock(t, r150))), so chunk 2 reads its 100 ids and waits in its lock statement
  // (awaitWaiters(1)). The owner's switch to PRIVATE commits (it takes no pair lock); U follows T and gets a request; release.
  // Chunk 2 reads PRIVATE after its locks and stops: 100 follows, U's request and the other 150 still pending.
  // catches: the loop approves requests made after a switch back to private (adversarial R1, database R2-I1; today's single read
  // never does)
@Test void privateThenPublicAgainMidBulk_requestFromThePrivateWindowApproved_noneLeft() { }
  // same gate; switch to PRIVATE, U requests, switch to PUBLIC again, then release. The first loop reads PUBLIC and goes on; the
  // second switch's loop starts from the oldest request. Await both listeners: every request approved, nothing pending, one follow
  // per requester. Pins "a request that arrives while the loop runs"
@Test void followWhileBulkRunsOnAPublicAccount_followsDirectly_noRequest() { }
  // same gate on chunk 2; another account follows T: an instant follow, no new request row

// PublicAccountFollowRequestApprovalJobIntegrationTest (new, fix round 2)
@Test void failedRun_pickedUpByTheJob_allApproved_oneNotificationEach() { }
@Test void pendingRequestOnAPublicAccountWithoutAnyEvent_approvedByTheJob() { }
@Test void privateAccount_untouched() { }
@Test void oneAccountFails_theNextIsStillApproved() { }

// FollowBlockRaceIntegrationTest, fix round 2
@Test void lockAll_takesTheKeysInHashOrder_whateverTheOrderGiven() { }   // 100 pairs; two keys do not kill a missing "order by k"
@Test void approveOfARequesterWhoAlreadyFollows_succeeds_oneFollow_noApprovalNotification() { }
@Test void visibilitySaveHolds_otherPreferenceSaveWaits_bothKept() { }
@Test void preferenceSaveHolds_switchToPrivateWaits_noRequestLeftOnAPublicAccount() { }   // database M1

// FollowRequestIntegrationTest.ApproveFollowRequest
@Test void requestRemovedByABlock_sameBodyAsUnknownId() { } // guard (adversarial M2: a committed block already makes findById fail)
```

- [ ] **Step 2: RED** (`L:t2-red.log`). Race tests fail in `awaitWaiters(1)` (no wait today) or on their final assertion; the collision tests fail with a top-level `StaleStateException` error.
- [ ] **Step 3: Implement** PD4, PD5.
- [ ] **Step 4: GREEN** (`L:t2-green.log`), full suite (`L:t2-all.log`). **EXPLAIN** seeded (`L:explain/bulk.log`): `findChunkAfter` with and without a cursor, the incoming list page 1 and deep, the claim, and the visibility read, for a target with 15,000 pending requests; 150 chunks, total time logged. `follow_request_target_created_idx` replaces `follow_request_target_id_idx (target_id)` (`V1:322`) and still serves the FK, `findByTarget_Id`, the counted claims and the block's pair delete (database re-review §4).
- [ ] **Step 5:** checkpoint review; commit `fix(user): take one lock per pair of accounts for every follow, request and block write`; ready gate (no SDL change); PR.

**Required mutations.** (1) Lock after the block check in `followUser` → `blockHolds_publicFollowWaits_refused_noFollow` fails (the deleted re-check no longer hides it). (2) No lock in `blockUser` → `publicFollowHolds_blockWaits_followDeleted` fails. (3) `decline` without the lock → `decline_and_cancel_lockThenClaim` fails (measured: `approveHolds_declineWaits_notFound` survives, because the counted delete already waits on the row approve deleted). (4) Claim by `existsById` instead of the counted delete → `approve_locksThenClaims_*` fail (measured: `cancelHolds_approveWaits_notFound_noFollow` survives, because any fresh read after the pair lock is already correct). (5) One transaction for the whole bulk → `moreThanOneChunk_allApproved_noneLeft` fails on the commit count. (6) Loop until "approved == 0" → `requestThatCannotBeApproved_loopStillEnds` times out. (7) Visibility read without `FOR SHARE` → `visibilityChangeHolds_privateFollowWaits_followsDirectly` fails. (8) Keep the unlocked read at `:97` and add the locked one only in the private branch → `followUser_readsVisibilityForShareAfterTheLock_noOtherPreferencesRead` fails. (9) Drop the visibility check in the chunk → `ownerGoesPrivateMidBulk_newRequestAndRemainingBacklogStayPending` fails (adversarial R1, database R2-I1). (10) Fix round 2, all killed: the finder without its PUBLIC condition → `findPublicTargetsWithPendingRequests_onlyPublicAccountsWithARequest`, `privateAccount_untouched`; the job without its per-account catch → `oneAccountFails_theNextIsStillApproved`; `updatePreferences` without the lock → both preference-save race tests; `approve` publishing when the follow already existed → `approve_requesterAlreadyFollows_returnsTheFollow_noEvent` and the integration test; the same in the chunk → `approveNextChunk_fullChunk_*`; `lockPairs` without `order by k` → `lockAll_takesTheKeysInHashOrder_whateverTheOrderGiven`. (11) The chunk answers "more" by `claimed.size() == size` instead of `chunk.size() == size` → `requestGoneBetweenReadAndClaim_fullChunkReadGoesOn_othersApproved_noneLeft` fails.

---

## File map (B1a-3b-1)

| File | Change | Task |
|---|---|---|
| `J:user/repository/FollowRepository.java` | `JpaSpecificationExecutor<Follow>` | 4 |
| `J:user/repository/FollowSpecifications.java` | new | 4 |
| `J:user/service/impl/FollowServiceImpl.java` | lists by viewer id; mutual follows; delete `filterBlockedFromWindow` | 4 |
| `J:user/controller/FollowController.java` | pass the viewer; mutual sort | 4 |
| `V1` | `follow.created_date NOT NULL`; two keyset indexes | 4 |
| `G:schema.graphqls` | `mutualFollows` description | 4 |
| `J:core/service/impl/GameMediaServiceImpl.java`, `J:core/controller/GameMediaController.java` | livestream-only end; `NotALivestreamException` | 5a |
| `G:game-media.graphqls` | `EndLivestreamResult` gains `InvalidInputError` | 5a |
| `T:configuration/graphql/SchemaConventionsTest.java` | treatments, `TEXT_FIELDS` | 6 |
| tests | `FollowRepositoryTest` (fixture timestamps), `FollowServiceImplTest`, `FollowIntegrationTest`, `GameMediaServiceImplTest`, `GameMediaControllerGraphQlTest`, `GameMediaIntegrationTest` | 4, 5a |

## Task 4: Follow lists and mutual follows (about 650 lines)

- [ ] **Step 0: Branch** `fix/follow-lists-and-user-field-guard` after 3a-2 merges.
- [ ] **Step 1: Failing tests.**

```java
// FollowIntegrationTest.FollowListsAcrossABlock (V in a block with X; U a third account)
@Test void viewerReadsUsersFollowers_personInABlockNotListed() { }
@Test void viewerReadsUsersFollowing_personInABlockNotListed() { }    // catches: the following gap (K13/DC5)
@Test void firstOne_newestFollowerInABlock_returnsTheNext_hasNextPageRight() { }   // catches: EMPTY_CONNECTION ends the list
@Test void pageOfTwo_middleRowInABlock_pageIsFull() { }
@Test void lastOne_backward_skipsThePersonInABlock() { }
@Test void cursorsWalkTheWholeList_eachFollowerOnce() { }             // 7 followers, 2 in a block, page 2 → 5 distinct, in order
@Test void noBlocks_sameAsBefore() { }                                // guard
// FollowIntegrationTest.MutualFollowsPaging
@Test void pageWithNoMutualFollow_doesNotEndTheList() { }             // newest 2 followed are not mutual, first:2 → the next 2 mutuals. catches: M13
@Test void mutualFollows_newestFirst_cursorsWalkAll() { }

// FollowRepositoryTest (slice)
@Test void followersSpec_planIsAntiJoinOnTheKeysetIndex_noSort() { }
  // seqscan and bitmapscan off: "Index Scan using follow_following_id_created_idx", "Anti Join", "user_block_blocker_blocked_ux", no "Sort"
@Test void followersSpec_backward_indexScanBackward_noSort() { }      // database I4
@Test void followingSpec_planUsesFollowerIndex_noSort() { }
@Test void createdDate_notNull() { }                                   // explicit NULL insert fails
```

- [ ] **Step 2: RED** (`L:t4-red.log`). Update `FollowRepositoryTest.insertFollow` to bind increasing timestamps first and point the ordering tests at `createdDate desc, id desc` (database I3); those stay green.
- [ ] **Step 3: Implement** PD7.
- [ ] **Step 4: GREEN**, full suite. **EXPLAIN** seeded (`L:explain/follow-lists.log`): followers of the 20,500-follower account for viewers with 0, 300 and 5,000 blocks, page 1, a cursor inside the 500-row tie group, depth 15,000, and backward. Expected per the database review; the PR states that cost grows with depth (I5).
- [ ] **Step 5:** checkpoint review; commit `fix(user): filter follow lists in SQL so paging skips people in a block`.

**Required mutations.** (1) Restore the in-memory filter → `firstOne_newestFollowerInABlock_…` fails. (2) Filter followers only → `viewerReadsUsersFollowing_…` fails. (3) Drop the new indexes → the plan-shape tests fail. (4) Restore the mutual window filter → `pageWithNoMutualFollow_doesNotEndTheList` fails.

## Task 5a: `endLivestream` ends livestreams only (about 200 lines)

```java
// GameMediaServiceImplTest
@Test void image_refused_unchanged() { }  @Test void link_refused_unchanged() { }
@Test void video_successNoWrite() { }     // guard
@Test void deniedCallerOnAnImage_sameAccessDeniedAsToday() { }   // type checked after authorization
// GameMediaControllerGraphQlTest
@Test void notALivestream_invalidInputError_fieldNull_fixedCode() { }
// GameMediaIntegrationTest.LivestreamLifecycle
@Test void endingAnImageOrLink_invalidInput_itemUnchanged() { }  // catches: K17
```
- [ ] RED, implement PD8, GREEN, full suite, checkpoint review, commit `fix(media): end only livestreams`. **Mutations:** remove the type check → `endingAnImageOrLink_…` fails; move it before authorization → `deniedCallerOnAnImage_…` fails.

## Task 6: The guard covers user fields, names and authored text (about 250 lines)

- [ ] **Step 1: Failing tests** in `SchemaConventionsTest.BlockedUsers`: `everyNameOrAuthoredTextField_isClassified` (RED: `TEXT_FIELDS` missing), `everyPinnedTreatment_namesAnExistingTest` (extended to `SHOWN_ON_PURPOSE`).
- [ ] **Step 2: Implement** PD11 and the classification below. `TEXT_FIELDS` today: `User.*` and `CurrentUser.*` own fields → `ACCOUNT_OWN` (a `User` exists only where the person is shown); `GuestParticipant.displayName` → `NOT_AN_ACCOUNT`; `GameResultDisputedNotification.note` → `NULL_WHEN_HIDDEN` (pinned, `LeagueNotificationController:458-470`); `SHOWN` backlog: `LeaguePlayer.displayName`, `GroupPlayer.displayName` (3c), `GameIssueReportedNotification.note`, `GameResultVoidedNotification.reason` (B1b-2), `TextChatMessage.content`, `MediaChatMessage.caption` (B1b-3). The test enumerates the schema, so the implementer adds any other match it finds.
- [ ] **Step 3:** GREEN, full suite, checkpoint review, commit `test(schema): classify follow and interface user fields, and name and authored-text fields`; ready gate (SDL diff below), whole-branch review, PR; client schema sync after merge.

**Mutation.** Remove `UserEdge.node` from `USER_FIELDS` → the existing classification test fails; remove `TextChatMessage.content` from `TEXT_FIELDS` → the new one fails.

**Limit, stated.** A future field that carries a name under another field name escapes the pattern; the reviewer checklist for any PR adding a String field that holds an account's name or words names `TEXT_FIELDS`.

## SDL diff (B1a-3b-1)

```diff
 union EndLivestreamResult =
     EndLivestreamResponse
   | GameMediaNotFoundError
+  | InvalidInputError
```
plus the `mutualFollows` description "most recently followed first".

## Behaviour changes (3a-1, 3a-2, 3b-1)

- Open subscriptions apply blocks and unblocks from the next event.
- Approve, decline or cancel of a request that a block or another writer removed answers like an unknown request; no top-level error.
- Bulk approval finishes for any backlog, stops if the owner goes back to private, and is finished by the job within 5 minutes if it fails; a follow request raced with a switch to public becomes a follow.
- The incoming-requests list is served by an index instead of sorting the whole backlog.
- Follow lists skip people in a block without short or ending pages; mutual follows page correctly, newest first. Counts are unchanged until 3b-4.
- Ending an image or a link is refused.

## B1a-3b-4: follower counts match the list you can open (Task 4c, waits for Q-B; about 300 lines)

Branch `fix/follow-counts-match-the-list` after 3b-1 merges and Q-B is answered "yes". If the answer is "totals", this PR is not built and the descriptions of `User.followerCount` / `followingCount` say instead that the list may be shorter than the count.

- **Change** (PD7 "Counts"): `User.followerCount` / `followingCount` take the viewer (`@ContextValue` principal); total (existing batched query) minus a batched native count of follows between the viewer's counterparts and the batch's accounts. A viewer with no blocks skips the second query's work (empty hash, measured 0.12 ms). `CurrentUser` counts unchanged.
- **Tests.**
```java
// FollowIntegrationTest.FollowCountsAcrossABlock
@Test void counts_matchTheListTheViewerCanOpen() { }      // followerCount 5 over 5 listed; following likewise. catches: totals
@Test void anonymous_totals_matchTheUnfilteredList() { }  // guard
@Test void mutualBlock_subtractedOnce() { }               // V and X block each other: count drops by 1
@Test void currentUserCounts_unchanged() { }              // guard
// FollowRepositoryTest (slice)
@Test void counterpartFollowCount_indexOnlyCounterparts_keysetIndexForFollows_noSeqScan() { }
  // seqscan and bitmapscan off: "Index Only Scan using user_block_blocker_blocked_ux", "Index Only Scan using
  // user_block_blocked_blocker_idx", "follow_following_id_created_idx", no "Seq Scan" (database R2-I3: the planner hash-joins,
  // it never probes follow_follower_following_ux)
@Test void counterpartFollowingCount_mirror_usesFollowerKeysetIndex() { }
```
- **SDL:** `followerCount` "Number of users who follow this user. Followers you are in a block with are not counted, so the number matches the list you can open." and the mirror for `followingCount`.
- **EXPLAIN** seeded (`L:explain/counts.log`), 20-account batch holding the 20,500-follower account, viewers with 0, 300 and 5,000 blocks.
- **Mutation:** drop the subtraction → `counts_matchTheListTheViewerCanOpen` fails.
- Not taken (ruling 3): computing total and subtraction in one statement (database R2-M5). Two statements can be off by one for one response when a follow commits between them; harmless.

---

## B1a-3p: one name for a hidden person, and attributions (about 450 lines)

Branch `refactor/person-union-and-attributions` after 3b-1 merges. No owner answer needed. The scope parameter (revision 2's P2) moved to 3c-1 with its first non-game kind (adversarial R5): until Q-A is answered nothing needs it, and B1b-1 keeps passing `gameId`. Client: schema sync only (the client's TypeScript names its own `GameUser` type; the SDL union name is not selected anywhere).

- **Task P1: `union GameUser` → `Person`** (`G:user.graphqls:100`, `G:game.graphqls:274`, the guard's `GAME_USER` → `PERSON`). Tests: `SchemaConventionsTest.BlockedUsers#hiddenUser_hasExactlyTheIdField` unchanged; a new `personUnion_isUserOrHiddenUser`. Mutation: add a member → fails.
- **Task P3: attributions through `BatchUserResolver`.** `attributions(ids, principal, BlockedUserContext)` returns a `User` or null when hidden (`HiddenUsers.shown`). First caller: `GameResult.reportedBy` / `confirmedBy` (`GameResultSchemaContributor:272,279`), moved here from B1b-1, `NULL_WHEN_HIDDEN`, pinned by `LeagueGameResultIntegrationTest#reporterInABlockWithTheViewer_reportedByNull` and `#confirmerInABlockWithTheViewer_confirmedByNull`. The guard entries move from the B1b-1 backlog. Mutation: call `resolveBatch` → the pinned tests fail.
- **SDL diff (3p)** (adversarial R7; the design's wording, `design.md:288`, with the existing reason for `confirmedBy` written out: `reported_by_id` is `NOT NULL` and `confirmed_by_id` is null until confirmation, `V1:1665`, `:1667`):
```diff
-union GameUser = User | HiddenUser
+union Person = User | HiddenUser
-  roster: [GameUser!]!
+  roster: [Person!]!
 type GameResult implements Node {
   id: ID!
+  """Who reported this result. Null when you and that account are in a block (either of you blocked the other)."""
   reportedBy: User
   reportedAt: DateTime!
+  """Who confirmed this result. Null until it is confirmed, or when you and that account are in a block (either of you blocked the other)."""
   confirmedBy: User
```
  plus every other place the union is named (`IndividualParticipant.participant`'s type; the implementer greps `G:` for `GameUser`).
- Ready gate, PR. B1b-1's plan then uses `Person` and, for any attribution, `attributions`. Handoff note for B1b-1 and B1b-3 (adversarial M13): `HasUser.user` is one interface resolver (`UserController:130`); an implementer whose treatment changes needs its own mapping, as D9 does for `GameMember`.

## B1a-3b-2: Unfollow across a block (Task 3, waits for Q-F; about 300 lines)

Default PD6. Client PR first: `C:src/app/[locale]/user/[username]/actions.ts:77-105` and `follow-button.tsx:97` treat `user: null` as "not following".

```java
// FollowServiceImplTest
@Test void unfollow_inABlock_deletesAnyRow_returnsHiddenResult() { }
@Test void unfollow_unknownAccount_stillNotFound() { }              // guard
// FollowIntegrationTest.Blocking
@Test void unfollowAcrossABlock_success_userNull_eitherDirection() { }   // catches: K12 full account
@Test void unfollowAcrossABlock_followRowStillPresent_isDeleted() { }    // row inserted natively to simulate a writer that missed the lock
@Test void unfollow_noFollowNoBlock_returnsTheUser() { }                 // guard
```
SDL: `UnfollowUserResponse.user: User` with the description "Null when you and this person are in a block."; guard `NULL_WHEN_HIDDEN`, pinned. **Mutation:** return the account in a block → `unfollowAcrossABlock_success_userNull_eitherDirection` fails. If Q-F is "yes", this task is replaced as PD6 says.

## B1a-3b-3: Organizers see and moderate media from someone in a block (Task 5b, waits for Q-E; about 750 lines)

Default PD9. Client PR first (PD9, K20).

```java
// GameMediaIntegrationTest.ModerationAcrossABlock
@Test void owner_seesItemFromSomeoneInABlock_addedByNull() { }      // catches: today's omission for organizers
@Test void editor_and_leagueAdmin_and_groupAdmin_same() { }
@Test void organizationAdminOfTheLeague_same() { }
@Test void plainViewerInABlock_itemStillOmitted() { }               // guard
@Test void owner_endsAndDeletes_itemFromSomeoneInABlock() { }
@Test void leagueAdmin_endsAndDeletes_anyItemOnTheLeaguesGame() { } // new capability
@Test void viewerCanModerateMedia_trueForParentAdmins() { }
@Test void endLivestream_byOwnerInABlock_returnsTheItem_addedByNull() { }
// GameMediaControllerGraphQlTest
@Test void addedBy_nullWhenHidden_onAllFourTypes() { }
// Cerbos policy test (P:game_media test file, as game_test.yaml)
// read/end/delete matrix: owner, editor, group admin, league admin, participant, stranger × creator in a block or not
```
Guard: `ImageMedia`/`LivestreamMedia`/`LinkMedia`/`VideoMedia.addedBy` → `NULL_WHEN_HIDDEN`, pinned. **Mutations:** drop the new `read` rule → `owner_seesItemFromSomeoneInABlock_addedByNull` fails; drop admins from `delete` → `leagueAdmin_endsAndDeletes_…` fails; return the account → `addedBy_nullWhenHidden_onAllFourTypes` fails.

## B1a-3c: groups, leagues, organizations, invitations (task level; `plan-B1a-3c.md` first)

Waits for Q-A (all three), Q-C and Q-F (3c-3's refusals and their wording), after 3p.
- **Task 7 (3c-1): scopes and in-place hiding.** First the scope parameter, moved from 3p (adversarial R5): `record HiddenScope(Kind kind, Long id)`; every `HiddenUsers` method takes it instead of `gameId`; the MAC input for `GAME` stays `"hidden-user|" + viewerId + "|" + gameId + "|" + userId`, pinned by `HiddenUsersTest.Handle#gameScope_sameBytesAsBefore` with a fixed key and a fixed expected handle (mutation: a prefix for `GAME` → fails); every existing `HiddenUsersTest` case passes with `HiddenScope.game(id)`. Then `HiddenScope.Kind` gains `GROUP`, `LEAGUE`, `ORGANIZATION`, each with its own prefix in the MAC input, and `HiddenUsersTest.Handle#sameIdDifferentKinds_differentHandles`. `HiddenUsers.inPlace(users, scope, viewer, ctx)` replaces each hidden entry where it stands (adversarial I10). `BatchUserResolver.people(…)` returns `Person` in place. Wrapper types whose `user` becomes a union leave `HasUser`.
- **Task 8 (3c-1): groups.** `GroupMembership.user`, `GroupPlayer.user`, `OccurrenceRsvp.user`, `StandingRsvp.user` → `Person`; `GroupPlayer.displayName` nullable, null when hidden for real-user rows (adversarial C1); attributions null; admin targets (`GroupMemberTargetInput`) accept a handle, by an `@oneOf` input as `QueryUserInput` already does (`G:user.graphqls:312`), authorized as the id version and matched under the same lock with a fixed not-found message; tests from a group-series game page (`Game.sourceOccurrence.rsvps`, `Game.group` members) and the waitlist order with a hidden entry in the middle.
- **Task 9 (3c-2): leagues and organizations.** `LeagueMembership.user`, `LeaguePlayer.user`, `LeagueTeam.captain`, `OrganizationAdmin.user` → `Person`; `LeaguePlayer.displayName` as C1; attributions null; handle targets for the league member target, `removeOrganizationAdmin`, `setLeagueTeamCaptain`. League module only (league → core).
- **Task 10 (3c-3): invitations and Q-C.** Invitation fields as in the sweep; `InvitePreview.displayAdmins` leaves people out; Q-C's default: `blockUser` revokes pending targeted invitations between the two under the pair lock (database M10), so create, accept and redeem join the pair lock, and `sendInvitations` to many invitees locks in chunks of at most 100, hash-ordered, as PD4; accept and redeem are refused across a block with any current admin, answered per Q-F.
- Sizes: 3c-1 ~1,500 (with the scope from 3p), 3c-2 ~1,100, 3c-3 ~900.

## The sweep: every field that can return a `User` (83), with its owner

**Decided by B1a (13).** `TeamInstance.roster`, `IndividualParticipant.participant` (GAME_USER → PERSON in 3p); `GameRecording.recordedBy`, `GuestParticipant.addedBy` (NULL_WHEN_HIDDEN); `Game.selfRemovedUsers` (LEFT_OUT); `Query.user`, `FollowRequest.requester`, `.target`, `FollowUserResponse.user`, `ViewerFollowingUsers.nodes`, `ImageMedia`/`LivestreamMedia`/`LinkMedia.addedBy` (NOT_REACHABLE; the three media fields become NULL_WHEN_HIDDEN in 3b-3).

**3b-1 (6).** `UserEdge.node` → SHOWN_ON_PURPOSE (`blockedUsers` lists your own blocks, `FollowController:130`; `searchUsers` excludes in SQL, `PlaygroundUserServiceImpl:144-151`; `mutualFollows` cannot hold a block). `Follow.follower` / `Follow.following` → SHOWN_ON_PURPOSE: on `User.followers`/`following` one side is the parent account and the other is filtered in SQL after Task 4; on `ApproveFollowRequestResponse.follow` (`G:follow-request.graphqls:30`) the follower is the requester, safe because 3a-2's lock refuses an approve across a block (adversarial M12); pinned by `FollowIntegrationTest.FollowListsAcrossABlock#viewerReadsUsersFollowers_personInABlockNotListed` and `FollowBlockRaceIntegrationTest#blockHolds_approveWaits_notFound_noFollow`. `Edge.node`, `HasUser.user`, `GameMedia.addedBy` → INTERFACE.

**3p (2).** `GameResult.reportedBy`, `.confirmedBy` → NULL_WHEN_HIDDEN.

**3b-2 (1), after Q-F.** `UnfollowUserResponse.user` → NULL_WHEN_HIDDEN.

**3b-3 (1), after Q-E.** `VideoMedia.addedBy` → NULL_WHEN_HIDDEN (with the three above).

**B1b-1 (13).** Ten `*Stats.user` (`statistic/controller/*StatsController`, `:92`–`:95`) → PERSON; `GameInvitation.inviter` (`GameInvitationController:240`), `.invitee` (`:249`); `GameMember.user` (`UserController:130` interface resolver).

**B1b-2 (19) → NULL_WHEN_HIDDEN.** `NewFollowerNotification.follower` (`NotificationController:106`), `AddedToGameNotification.addedBy` (`:164`), `GameInvitationReceivedNotification.inviter` (`:213`), `FollowRequestReceivedNotification.requester` (`:270`), `FollowRequestApprovedNotification.approver` (`:301`); through `LeagueNotificationController.users()` (`:487`): `GameIssueReportedNotification.reporter`, `GameResultConfirmedNotification.confirmedBy`, `GameResultDisputedNotification.disputedBy` (`:451`), `GameResultReportedNotification.reporter`, `GameResultVoidedNotification.voidedBy` (`:480`), `GroupMemberAddedNotification.addedBy`, `GroupMemberRemovedNotification.removedBy`, `InvitationAcceptedNotification.acceptedBy` (`:129`), `InvitationDeclinedNotification.declinedBy`, `InvitationReceivedNotification.inviter`, `InviteLinkRedeemedNotification.redeemedBy`, `LeagueArchivedNotification.archivedBy`, `LeagueMemberAddedNotification.addedBy`, `LeagueMemberRemovedNotification.removedBy`. With them the text fields `GameIssueReportedNotification.note` and `GameResultVoidedNotification.reason` (adversarial M14).

**B1b-3 (6), after Q-D.** `ChatRoomMember.user`, `UserChatMessage.user`, `TextChatMessage.user`, `MediaChatMessage.user`, `MemberJoinedChatMessage.member` (`SystemChatMessageController:36`), `MemberLeftChatMessage.member` (`:78`); text `TextChatMessage.content`, `MediaChatMessage.caption`; a mid-subscription chat test (no chat field reads the block set today).

**3c (22), after Q-A.** In place: `GroupMembership.user` (`GroupMembershipController:177`), `GroupPlayer.user` (`GroupPlayerController:173`), `OccurrenceRsvp.user` (`OccurrenceRsvpController:163`), `StandingRsvp.user` (`StandingRsvpController:100`), `LeagueMembership.user` (`LeagueController:482`), `LeaguePlayer.user` (`LeaguePlayerController:257`), `LeagueTeam.captain` (`LeagueTeamController:259`), `OrganizationAdmin.user` (`OrganizationController:264`), `Invitation.invitee` (`InvitationFieldController:95`). Null: `Group.createdBy` (`GroupController:231`), `GroupMembership.invitedBy` (`:184`), `League.createdBy` (`LeagueController:444`), `LeagueMembership.invitedBy` (`:491`), `Organization.createdBy` (`OrganizationController:251`), `OrganizationAdmin.invitedBy` (`:273`), `Invitation.invitedBy` (`:101`), `.acceptedBy` (`:107`), `InviteLink.createdBy` (`:113`), `.revokedBy` (`:119`), `InvitePreview.invitedByUser` (`InvitationController:102`), `WithdrawFromOccurrenceResponse.promotedUser` (`OccurrenceRsvpController:186`). Left out: `InvitePreview.displayAdmins` (`:109`). Text: `LeaguePlayer.displayName`, `GroupPlayer.displayName`.

Total: 13 + 6 + 2 + 1 + 1 + 13 + 19 + 6 + 22 = 83.

## Not in these pull requests

- **Queued as its own app-wide PR:** row-value keyset predicates (`(a, b) < (:a, :b)`, an index condition) for lists that grow large: followers, following, notifications, chat (database I5).
- **Found, not fixed (bug queue):**
  - **Private profiles' follow lists are readable by anyone** (adversarial M15; verified). `User.followers` and `User.following` (`FollowController:83-97`, `:99-113`) check nothing about the profile, while `User.firstName` / `lastName` are withheld from non-followers of a private profile (`G:user.graphqls:7-10`, `UserPreferencesController:144-145`). `Query.user` needs no sign-in (`UserController:55-66`, no `@PreAuthorize`; anonymous HTTP is allowed, `AuthenticationGraphQlInterceptor:86`). Failing request, sent with no `Authorization` header (read, not run):
    ```graphql
    query { user(input: { username: "<a private account>" }) {
      profileVisibility
      followers(first: 50) { edges { node { follower { username displayName } } } }
      following(first: 50) { edges { node { following { username displayName } } } }
    } }
    ```
    Expected: `profileVisibility: PRIVATE` with both lists empty (or an error) for anyone but the account and its followers; actual: both lists in full. Fix in its own PR: the same rule as `firstName`, and the counts with it.
  - `GameInvitationServiceImpl`'s block refusal message includes the invitee id (`:176`, `:319-323`).
  - `LeaguePermissionContext`'s WARN log carries the principal and resource ids.
  - Debug lines with account ids in methods this series does not touch (`FollowServiceImpl:170` `removeFollower`, `:326` `unblockUser`, and others found by grep).
  - `blockedUsers` sorts by `id` alone (`FollowController:134`), which no index orders within a blocker.

## Size

| PR | Production | Tests | Total |
|---|---|---|---|
| 3a-1 | ~150 | ~500 | ~650 |
| 3a-2 | ~400 | ~1,050 | ~1,450 |
| 3b-1 | ~350 | ~900 | ~1,250 |
| 3p | ~150 | ~300 | ~450 |
| 3b-4 | ~80 | ~220 | ~300 |
| 3b-2 | ~80 | ~220 | ~300 |
| 3b-3 | ~250 | ~500 | ~750 |
| 3c-1 / 3c-2 / 3c-3 | ~1,150 | ~2,350 | ~3,500 |

## Risks

- **Per-event query load (PD1).** One index-only counterpart query per subscriber per event that reads the set, on executor threads; under heavy fan-out it queues behind the pool (10), never deadlocks (database M7). Measure before adding anything.
- **Mixed sets within one event** while a block commits mid-event (PD1 table); no new leak.
- **Bulk approval takes connections in sequence**, one chunk at a time; a 15,000-request backlog is 150 short transactions. Each chunk holds the owner's preferences row in share mode, so a visibility change waits for at most one chunk (or one `followUser`); a steady stream of follows to one account can keep the `UPDATE` waiting, bounded by `lock_timeout` (10 s, `application.yaml:12`), after which the change fails and the owner retries.
- **Recovery (PD5)** is the 5-minute job over public accounts with pending requests. It can run beside a listener's loop on the same account; that is safe (claims are counted deletes and inserts ignore duplicates; the two loops share the pair locks), only duplicated work. Its finder scans `follow_request` once per run, about 40-60 ms at 200,000 pending requests; if that grows, the options are a per-account "bulk approval due" row written by the switch (an index lookup, but it no longer catches leftovers from other causes) or a longer interval.
- **Deep keyset pages** cost in proportion to depth until the queued row-value PR (PD7).
- **3b-3 widens media moderation to parent admins** (PD9); part of Q-E.
- **3c's breaking SDL** needs a client PR before each sub-PR.

## Could not be determined from the code

- Whether Hibernate 7.4 maps a native `delete … returning` through a non-`@Modifying` `@Query` to a `List<Long>` (Task 2 Step 2 decides; fallback: select the chunk's ids `FOR UPDATE` after the locks, then a counted delete by those ids).

## Self-review notes

- Each brief item has a home: subscriptions → 3a-1; unfollow → 3b-2; relation races → 3a-2 (plus Q-C for invitations); media → 3b-1 (5a) and 3b-3; follow-list filter and paging → 3b-1; F5 one step from a game → 3c; schema sweep → the sweep and Task 6.
- Every race claimed has a gate test with the production lock; every new query has a plan-shape test and a seeded EXPLAIN.
- Nothing in 3a-1, 3a-2, 3b-1 or 3p depends on an owner answer (rechecked per PR in "Pull requests, in order"): the counts went to 3b-4 (Q-B) and the scope to 3c-1 (Q-A).
- Every revision-2 re-review finding is handled below; the one not taken (database R2-M5) is ruled out by the coordinator's ruling 3.

## Changes after review

**Adversarial review.**

| # | Handling | Where |
|---|---|---|
| C1 | Taken. Names and authored text join the guard (`TEXT_FIELDS`); the two `displayName`s become null when hidden in 3c. | PD11, PD12, Task 6, Tasks 8–9 |
| I1 | Taken. The "drop `clearAll`" rule is deleted; the test is pinned to equal keys; a caching-on assertion added. | Task 1 |
| I2 | Taken. The pair-lock race test moves to `FollowBlockRaceIntegrationTest`. | Task 2 |
| I3 | Taken, with the database review's design (ruling 1). | PD4, PD5, Task 2 |
| I4 | Taken. `decline` and `cancel` lock and claim; two gate tests plus one for cancel. | PD5, Task 2 |
| I5 | Taken as ruled: idempotent unfollow, `user: null`, waits for Q-F; the "secret blocks" alternative is spelled out. | PD6, 3b-2 |
| I6 | Taken. Q-B's reason corrected; per-viewer counts built in Task 4 (revision 3: moved to 3b-4, after Q-B). | PD7, Q-B |
| I7 | Taken as ruled: organizers (and, recommended, parent admins) see and moderate with `addedBy: null`; waits for Q-E. `EndLivestreamResponse.gameMedia` stays non-null. | PD8, PD9, 3b-3 |
| I8 | Taken. Q-C names whose block counts and depends on Q-F; Q-A states the "block an admin to be anonymous" cost. | Q-A, Q-C, PD12 |
| I9 | Taken. New PR 3p before B1b-1. | PD10, 3p |
| I10 | Taken. `inPlace` in 3c-1, waitlist test. | Task 7–8 |
| M1 | Taken. PD1 text corrected. | PD1 |
| M2 | Taken (marked guard). | Task 2 |
| M3 | Taken. `UserBlockRepository` leaves `FollowRequestService`. | PD5 |
| M4 | Taken. | Task 2 |
| M5 | Taken. Two orders added; the bulk test's `catches:` corrected. | Task 2 |
| M6 | Taken. DEBUG/TRACE raised for output capture. | Global Constraints |
| M7 | Taken (one statement ordered by the hash). | PD4 |
| M8 | Taken. | Task 1 |
| M9 | Taken for every method this series changes; the rest queued. | Global Constraints |
| M10 | Taken. | PD8 |
| M11 | Taken (ruling 8). | PD11 |
| M12 | Taken. | Sweep (3b-1) |
| M13 | Mutual follows taken in Task 4 (ruling 2). The `HasUser` resolver point is a handoff to B1b-1/B1b-3, where the treatments change; the guard does not need a cross-check because implementers are already classified one by one. | PD7, 3p handoff |
| M14 | Taken: assigned to B1b-2, guarded by `TEXT_FIELDS`. | Sweep, Task 6 |
| M15 | Taken into "Found, not fixed" with the failing request (ruling). | Not in these PRs |
| Line numbers | Disagree on two citations, not on substance: the review cites `BlockedUserContextImpl:94-106` and `:113-136` and `AuthenticationGraphQlInterceptor:102`, `:121`; the files have 69 and 133 lines, and the code is at `:27-38`, `:45-68`, `:76`, `:95` (read at `2c880027`). | K1, K2 |

**Database review.**

| # | Handling | Where |
|---|---|---|
| I1 | Taken (ruling 1). | PD4, PD5, Task 2 |
| I2 | Taken (ruling 2): `NOT EXISTS` through a Specification with keyset scrolling. | PD7, Task 4 |
| I3 | Taken. | PD7, Task 4 Step 2 |
| I4 | Taken for every plan-shape test, backward case added. | Global Constraints, Tasks 1, 4 |
| I5 | Recorded; queued as its own app-wide PR (ruling 2). | PD7, Not in these PRs |
| M1 | Taken. | PD5 |
| M2 | Taken (counted delete; `insertIgnoreDuplicate`; `decline`/`cancel` locked). | PD5 |
| M3 | Taken. | PD4 |
| M4 | Taken (`MANDATORY` on the repository method, tested with `NOT_SUPPORTED`). | Task 2 |
| M5 | Taken (same as adversarial I2). | Task 2 |
| M6 | Taken, in Task 1 rather than Task 4: it changes the index the counterpart query (Task 1) reads; Task 4's `NOT EXISTS` probes use only the unique index. | PD2, Task 1 |
| M7 | Taken: both conditions written into PD1 and tested. | PD1, Task 1 |
| M8 | Taken: tech stack corrected; the empty-list branch is gone with I2. | Tech stack |
| M9 | Taken into 3a-2 rather than listed: it is a correctness gap in the code Task 2 rewrites, and the fix (one `FOR SHARE` read) is small. The visibility change needs no explicit lock: its own `UPDATE` holds the row. | PD5, Task 2 |
| M10 | Taken into Q-C with a default. | Q-C, Task 10 |
| M11 | Not taken (ruling 9): every writer in K16 takes the lock in this plan, and each has a race test that fails without it. | PD5 |

## Changes after re-review (revision 3)

**Adversarial re-review.**

| # | Handling | Where |
|---|---|---|
| R1 | Taken. Each chunk reads its ids, locks their pairs, then reads the owner's visibility `FOR SHARE` (the same native scalar as R2) and claims nothing and stops unless it is PUBLIC. Lock order matches `followUser` (pair locks, then the row). Tests `approveNextChunk_notPublic_claimsNothing_returnsStop`, `ownerGoesPrivateMidBulk_newRequestAndRemainingBacklogStayPending`, `privateThenPublicAgainMidBulk_requestFromThePrivateWindowApproved_noneLeft`; mutation (9). | PD5, Task 2 |
| R2 | Taken. `findProfileVisibilityForShare` (native scalar, `MANDATORY`, not read-only) replaces the unlocked read at `FollowServiceImpl:97` for every target; `getByUserId` is no longer called by `followUser` (verified by test). Mutation (8). | K11, PD5, Task 2 |
| R3 | Taken. The gate step runs `updatePreferences` and flushes inside the gate, so the `UPDATE` holds the row while the follow waits. | Task 2 |
| R4 | Taken. Counts moved to their own PR 3b-4, which waits for Q-B; 3b-1 depends on no owner answer. | PR table, PD7, 3b-4, Q-B |
| R5 | Taken. `HiddenScope` moved to 3c-1 with its first non-game kind; game handles stay byte-for-byte, pinned there. 3p keeps the rename and the attribution resolver; B1b-1 keeps passing `gameId`. | PD10, 3p, Task 7 |
| R6 | Taken. Fix round 2 replaced registry resubmission with the data-driven job (database review M2: the registry path read and deserialized every listener's failed publications and broke on any unreadable one); the rest of this row describes the first choice. Chosen over a bounded retry inside the loop, which does not survive a crash or restart and still gives up for good after its last attempt; and over a claim on the public follow path, which cleans only the pairs whose requester tries again and leaves the rest pending, with the pending requests still shown to the owner. Resubmission re-runs the same loop from the oldest request, which is idempotent (counted claims, `insertIgnoreDuplicate`) and self-limiting (the chunk's visibility stop). The filter keeps non-idempotent listeners out. Tests `failedBulk_resubmittedByTheJob_allApproved`, `resubmitJob_resubmitsOnlyBulkApprovalPublications`; mutation (10). | PD5, Task 2, Risks |
| R7 | Taken. `reportedBy` / `confirmedBy` descriptions in the 3p SDL diff, with the design's wording and `confirmedBy`'s existing "null until confirmed". A test for `confirmedBy` added. | 3p |
| R8 | Taken (same as database R2-M1). | Task 1 |

**Database re-review.**

| # | Handling | Where |
|---|---|---|
| R2-I1 | Taken (same as adversarial R1). | PD5, Task 2 |
| R2-I2 | Taken (same as adversarial R3). | Task 2 |
| R2-I3 | Taken, in 3b-4: the cost text is the measured hash plan; the plan-shape test is `counterpartFollowCount_indexOnlyCounterparts_keysetIndexForFollows_noSeqScan` plus the following-side mirror. | PD7, 3b-4 |
| R2-M1 | Taken: the stub's first call waits until it is called a second time. | Task 1 |
| R2-M2 | Taken: `String[] keys`, `Long[] ids` in the signatures; the slice test notes the collection-expansion failure it catches. | PD5, File map 3a-2, Task 2 |
| R2-M3 | Taken (with R2): `MANDATORY`, not read-only; `findProfileVisibilityForShare_outsideATransaction_throws`. | PD5, Task 2 |
| R2-M4 | Taken: one index `follow_request_target_created_idx (target_id, created_date DESC, id DESC)` replaces `follow_request_target_id_idx`; the chunk reads the oldest remaining requests (`Index Scan Backward`; the row-value cursor was dropped in fix round 2), and the incoming list is served without a sort. A request that arrives while the loop runs: none can while the account is public (`followUser` reads PUBLIC under the lock and follows directly); after a switch back to private, the next chunk stops; a request made in that window is approved by the next public switch's own loop, which starts from the oldest request, so clock skew in `created_date` cannot skip it. Tested by the three R1 tests and `followWhileBulkRunsOnAPublicAccount_followsDirectly_noRequest`. | K11, PD5, V1, Task 2 |
| R2-M5 | Not taken (ruling 3): an off-by-one in a single response is harmless. | PD7 |
