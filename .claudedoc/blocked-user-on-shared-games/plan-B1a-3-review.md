# Adversarial review: plan-B1a-3 (revision 1)

Reviewed 2026-12-15 against the worktree at `2c880027` (plus the other agent's uncommitted edits, which touch none of the files below), the client at `main`, and the library bytecode in the Gradle cache (graphql-java 26.1, java-dataloader 6.0.0, spring-graphql 2.1.0). Read only; nothing built or run. Database questions (locks, indexes, plans) are left to the other reviewer, except where one breaks behaviour.

## Verdicts

| Part | Verdict |
|---|---|
| **3a** (Tasks 1-2) | **Build after fixes.** The mechanism is right: a fresh lazy context plus `clearAll` per event, and one advisory lock per pair. Fix I1-I4 and the Minor test items first. |
| **3b** (Tasks 3-6) | **Build after fixes, with Task 3 held.** Tasks 4 and 6 are sound. Task 3 contradicts E9, makes the client worse and hides nothing, so it needs Q-F answered and a new shape (I5). Task 5 should wait for Q-E, because the likely better answer changes its SDL (I7). |
| **3c** (direction) | **Right direction, with a hole and the wrong order.** Hiding in place with scoped handles is coherent with B1a. But `LeaguePlayer.displayName` names the people PD9 hides (C1). The scope-free part of Task 7 has to come before B1b-1, not after it (I9). |

## Critical

### C1. 3c hides `LeaguePlayer.user` but leaves the same person's name in `LeaguePlayer.displayName` (3c, Confidence 90%)

**Evidence.** `LeaguePlayer.displayName: String!` (`G:league/league-player.graphqls:12`). For a real-user player it is copied from the joining account: `InvitationServiceImpl:301-304` passes `JoiningPlayerDisplayName.of(playgroundUserService, principal)` to `leaguePlayerFacade.createOrReactivate`, and `LeaguePlayerServiceImpl:294-315` stores it. A game page reaches it through `Game.league` → `League` → seasons → `Season.teams` → `LeagueTeam.roster` → `LeagueTeamRoster.player` (`G:league/league-team.graphqls:36-41`) → `displayName`. `GroupPlayer.displayName` (`G:group/group.graphqls:132`) has the same shape for real-user rows. The sweep and the guard (`SchemaConventionsTest.everyFieldThatCanReturnAUserIsClassified`, `:340-355`) look only at fields whose type is `User` (or a union or interface containing it), so no String field is ever classified.

**Failure.** After 3c-2, viewer V opens a league game. V sees a `HiddenUser` on team X, and the league roster of team X shows a `LeaguePlayer` whose `user` is hidden and whose `displayName` is "Morty Smith". That is the naming step PD9 exists to stop.

**Change.** Task 9 (and Task 8 for group players) must also withhold `displayName` for a real-user player hidden from the viewer: make it nullable and null when hidden, or have it come from the `Person` union. Extend the guard with a short list of String fields that carry an account's name or authored text, each with a treatment. The authored-text half is M14.

## Important

### I1. Task 1 Step 2 can drop the DataLoader fix on a test that passes by accident (3a, Confidence 85%)

**Evidence.** The rule reads: "If `blockMidSubscription_guestAddedByNullOnTheNextEvent` passes after the context replacement alone ... drop the `clearAll` half." But caching is on by default. In java-dataloader 6.0.0, `DataLoaderOptions` defaults `cachingEnabled` to true. Spring's `DefaultBatchLoaderRegistry` only `transform`s the options to set the context provider. The key `GuestParticipantGraphQLDto(Long id, String displayName, Long addedByUserId, Integer gameCount)` (`core/controller/dto/GuestParticipantGraphQLDto.java:3`) is a record, so it has value equality. The test's second event is loosely specified ("owner edits the score **or** the roster"). A `GameScoreUpdatedEvent` resolves `participant`, not `teamInstance`, so a selection on `teamInstance { guests … }` never runs. And any event that changes a record component (`gameCount`) makes a new cache key.

**Failure.** The implementer picks a second event that misses the cache. The test passes without `clearAll`, and the rule then removes the fix. `GuestParticipant.addedBy` and `GameRecording.recordedBy` (the latter keyed by the record `GameRecordingGraphQLDto(gameId, recordedById, recordedAt)`) keep naming a person on every later event after a mid-subscription block.

**Change.** Delete the "drop" rule and keep `clearAll` in all cases. Pin the test:
- V subscribes after guest G exists.
- Event 1: the owner adds guest G2 (`TeamRosterUpdatedEvent`).
- The owner blocks V.
- Event 2: the owner removes G2.
- Selection: `teamInstance { guests { id gameCount addedBy { id } } }`.
- Assert that G's `id`, `displayName` and `gameCount` are equal in both events, so a pass can only mean the cache was cleared.

Add one assertion, in a slice or integration test, that a `DataLoader` in the operation's registry reports `cachingEnabled() == true`, so a later configuration change cannot silently make the reset look unnecessary.

### I2. The pair-lock concurrency test is placed where it cannot run (3a, Confidence 95%)

**Evidence.** `lockPair_secondTransactionOnTheSamePairWaits_otherPairDoesNot` is put in `T:user/repository/UserBlockRepositoryTest`, which `extends AbstractDataJpaTest`. That is a JPA slice: each test runs in one rolled-back transaction, and the `@Component UserPairLock` is not in the slice. The test uses `GameRowLockGate.holding(...)`, but `GameRowLockGate` is a package-private `final class` in `com.wilton.playground.integration` (`GameRowLockGate.java:24`, `holding` at `:109`). Every current user is in that package.

**Failure.** The test does not compile from `user.repository`. Even if the gate were made public, the slice transaction would hold the lock on the test thread.

**Change.** Move it to `T:integration/FollowBlockRaceIntegrationTest` (or a new `UserPairLockIntegrationTest` in `integration`), with `userPairLock.lock(a, b)` inside `GameRowLockGate.holding`. Keep only the plan-shape and SQL-text assertions in the repository test.

### I3. `bulkApprove` takes one advisory lock per requester in one transaction, so it stops working for an account with a large backlog (3a, Confidence 75%)

**Evidence.**
- PD5 and Task 2 lock every pair in one transaction.
- Advisory transaction locks live in the shared lock table, sized `max_locks_per_transaction × (max_connections + max_prepared_transactions)`: 64 × 100 = 6,400 slots by default, shared by every session. Advisory locks never use fast-path slots.
- `bulkApprove` runs from `BulkFollowEventListener.onAcceptAllFollowRequests` (`@ApplicationModuleListener`, `:18-21`) when a private account turns public.

**Failure.** An account with a few thousand pending requests turns public. `bulkApprove` fails with "out of shared memory" (or makes other sessions fail while it holds the slots). The event publication stays incomplete and fails again on every resubmission, so the requests are never approved. Today it works. This is a behaviour break, not a performance question.

**Change.** Approve in chunks: keyset over the target's requests, a fixed number of requesters (for example 50) per transaction, each chunk run through a `TransactionTemplate` or a `@Transactional` method on another bean. Lock, re-read and insert within the chunk as PD5 says. Test with chunk size + 1 requests (make the chunk size a constructor argument so the test can set it to 2).

### I4. The approve, decline and cancel race is postponed although Task 2 already holds the fix (3a, Confidence 85%)

**Evidence.** "Not in these pull requests" lists "Concurrent approve, decline and cancel of one follow request can end in Hibernate `StaleStateException`". `decline` (`FollowRequestService:117-127`) and `cancel` (`:129-141`) delete the request without the pair lock.

**Failure.** After Task 2, approve locks, re-reads (the request still exists), saves the follow and deletes the request. The DELETE waits on decline's row lock, finds 0 rows after decline commits, and Hibernate throws. The client gets a top-level error instead of `FollowRequestNotFoundError`.

**Change.** The product rule forbids postponing this. Under 3a, `decline` and `cancel` take `userPairLock.lock(requester, target)` after the read and re-read with `existsById`, as approve does. That is about 10 production lines and two gate tests (`approveHolds_declineWaits_notFound`, `declineHolds_approveWaits_notFound`).

### I5. Task 3 contradicts E9, hides nothing and makes the client worse; it is built before Q-F (3b, Confidence 90%)

**Evidence.**
- Design E9 (`design.md:38`): "the existence of a block is not secret". Following answers `UserBlockedError` (`FollowController.followUser`, the `AccessDeniedException` → `UserBlockedError` catch).
- `Query.user` already tells "blocked" from "unknown". A blocked account returns `null` with no error (`UserController.user`, the `isBlocked` branch). An unknown id throws `ResourceNotFoundException`, which `GraphQLExceptionAdvice:30-38` turns into a `NOT_FOUND` error.
- So one extra query (or one `followUser`) tells the caller what Task 3's "exactly like an unknown account" claims to hide.
- Client: `follow-button.tsx` `handleUnfollow` reverts to `previousState` and shows an error toast on any non-success. `actions.ts:77-105` treats `UserNotFoundError` as a failure.

**Failure.** B was blocked by A while B's profile page of A was open, still showing "Following". B taps Unfollow, gets an error toast, and the button flips back to "Following". It can never be cleared from that page. Nothing is hidden, because `followUser(A)` answers `UserBlockedError` and `user(id: A)` answers null without an error.

**On brief item 3 (a follow row that still exists).** After 3a, every path that creates a follow takes the pair lock: `FollowServiceImpl:113-116`, `FollowRequestService.create:63-66`, `approve:93-96`, `bulkApprove:151`. `blockUser` deletes follows in both directions under the same lock. I found no other writer, so no row survives a block. But the plan's design throws before the follow lookup. If a row ever did exist (a future writer that forgets the lock), the follower could not remove it at all. `removeFollower` serves only the followed side.

**Change.**
- Get Q-F answered before Task 3.
- Recommended product: unfollow is idempotent. "You do not follow them" is the requested end state, and today a no-follow unfollow already succeeds.
  - In a block: delete any follow row if present, return `UnfollowUserResponse` with `user: null` and `wasMutualFollow: false`.
  - SDL: `user: User` (nullable), classified `NULL_WHEN_HIDDEN` and pinned.
  - A client PR before 3b: null `user` sets "not following".
  - This is consistent with E9 and leaks no account data.
- If the owner instead wants block refusals to be secret (Q-F "yes"), Task 3 is pointless unless the same PR also makes `Query.user` answer `NOT_FOUND` and `followUser` answer not-found. Say that in Q-F.
- Either way, Task 3 as written is undone by the answer.

### I6. Q-B's stated reason is backwards; the best product counts what the viewer can list (3b, Confidence 80%)

**Evidence.** Q-B: "a per-viewer count tells the viewer exactly how many of the account's followers they are in a block with". With totals it is the other way round: total minus the rows V can scroll gives exactly that number inside one screen. With per-viewer counts, V learns it only by comparing with another view. That view is easy to get: anonymous operations have no block context (`AuthenticationGraphQlInterceptor`, HTTP branch), and `FollowController.followers` / `following` apply `orEmpty`, so a signed-out view lists everyone. The counts come from `followerCount` / `followingCount` (`FollowController`, `resolveCount` over `batchCountFollowers`), with no block context.

**Failure.** The owner decides Q-B on a premise that is false. With totals, every viewer with any block sees "12 followers" over an 11-row list that ends early, which also reads as a bug.

**Change.** Correct the rationale. Recommend per-viewer counts for the third-party `User.followerCount` / `followingCount`: count with the same `NOT IN` set, batched. `CurrentUser` counts need no change, because a block deletes your own follows. If the owner keeps totals, the PR description should tell the client that the list may be shorter than the count. Nothing built in 3b depends on the answer.

### I7. Q-E's recommendation ("keep") leaves organizers unable to moderate media from someone they are in a block with, and the answer changes Task 5's SDL (3b, Confidence 80%)

**Evidence.**
- `game_media.yaml` `read` for role `user` hides items whose creator is in `blocked_user_ids`, for everyone including the owner and editors (`:10-20`).
- `create` is allowed to `game_participant` (`:30-35`). Blocking does not remove participants (E18), and B1a-2 refuses only new self-joins.
- Task 5 / K17 call ending such a stream "moderation, correct", but the organizer can only find the item's id by guessing. `Game.media` omits it, and the client never calls `endLivestream` (K19).

**Failure.** S (in a block with organizer O) streams or posts into O's game. Every other viewer sees it; O cannot see it, end it or delete it from the app.

**Change.** Put this consequence in Q-E. The better product is likely: owners and editors see such items with `addedBy: null` (`NULL_WHEN_HIDDEN` on the four media types) so they can moderate, while other users keep today's omission. Under that answer, `endLivestream` returns the item to the organizer, and the plan's nullable `EndLivestreamResponse.gameMedia` is unnecessary. Ask Q-E before Task 5 rather than building Task 5 on the side that would be undone.

### I8. 3c-3's Q-C refusals depend on Q-F, and Q-A omits a consequence the owner must see (3c, Confidence 75%)

- Q-C says refusals answer "exactly like an unknown invitee". Under E9 the game-invitation refusal is a `UserBlockedError` (`GameInvitationServiceImpl` `checkBlocked`). Q-C's shape is therefore Q-F's answer, and Q-C should name which accounts the check covers for `acceptInvitation` and `redeemInviteLink`. Is it only the inviter or link creator, or every parent admin, as B1a-2's `SelfJoinAcrossABlock` does with `GameParentAdmins`? A league invitation comes from the league, so refusing it because of one admin's block needs saying out loud.
- Q-A: `BlockedUserContext` is direction-blind. "Hidden for admins too" therefore also means any member can make themselves anonymous to a league's admins by blocking them. Admins then manage that member only by handle on the league's own screens. This is consistent with B1a on games, but it is the strongest argument for the alternative, and the owner should decide with it in view.

### I9. 3c's order: the scope-free part of Task 7 is needed by B1b-1, which the plan lets start first (3c, Confidence 80%)

**Evidence.** B1b-1 starts after 3b and takes `GameResult.reportedBy` / `confirmedBy`. These resolve through `league/competition/controller/BatchUserResolver.resolveBatch` (`GameResultSchemaContributor:272-283`). B1b-2's 14 league notification actors do too (`LeagueNotificationController.users`, `:487`). Task 7 is where `BatchUserResolver` splits into in-place and attribution resolvers, and where `GameUser` is renamed `Person`. B1b-1 also adds more `GAME_USER` fields (the ten `*Stats.user`, `GameMember.user`, `GameInvitation.invitee`).

**Failure.** B1b-1 either writes its own null-when-hidden path through `BatchUserResolver`, which 3c-1 then rewrites, or it adds `GameUser` selections that 3c-1 renames, costing the client two schema churns.

**Change.** Pull the scope-free pieces (the union's final name, the attribution and in-place resolver split, and `HiddenUsers` gaining a scope parameter with `GAME` the only value) into a small PR before B1b-1, or into B1b-1 itself. 3c then adds the group, league and organization scopes and fields. None of this depends on Q-A.

### I10. 3c needs in-place hiding, but `playersOnGame` moves hidden people to the end (3c, Confidence 85%)

**Evidence.** `HiddenUsers.playersOnGame` adds hidden entries after all shown users. PD9 promises "Counts, teams, roles, captaincy and RSVP order stay right". RSVP and waitlist order is meaningful (`WithdrawFromOccurrenceResponse.promotedUser`).

**Change.** Task 7 must name a new order-keeping operation (hide each entry where it stands) for group, league and RSVP lists, and Task 8 must test the waitlist order with a hidden entry in the middle.

## Minor

**3a**

- **M1. PD1's "exactly like an HTTP query" is false.** An HTTP operation loads its set once (`BlockedUserContextImpl:94-106`). In a subscription, graphql-java's ordered publisher starts each event's execution in `onNext` and only orders delivery (`CompletionStageMappingOrderedPublisher` / `CompletionStageOrderedSubscriber`; the plan's K7 is right). Event N+1's `beginSubscribedFieldEvent` swaps the context in the shared `GraphQLContext` while event N is still resolving, so one event can mix two sets. This is not a new leak, since the viewer sees before and after across events anyway. Correct the text and the Risks entry.
- **M2. `requestRemovedByABlock_sameBodyAsUnknownId` passes today.** A block committed before the approve makes `findById` fail (`FollowRequestService:87-89`) with the same exception as an unknown id. The "blocked the other" text only appears inside a race that 3a's lock removes. Mark it `guard`. The race test and the review of the deleted re-check carry the change.
- **M3. `approve_noBlockReCheckAfterSave` verifies the wrong collaborator.** It verifies `followService`, which `FollowRequestService` does not depend on (constructor `:45-57`). It should verify the `userBlockRepository.existsBy…` mock was never called. Better, remove `UserBlockRepository` from `FollowRequestService` entirely once the re-check goes.
- **M4. `followUser_locksThePairBeforeTheBlockCheck` names the wrong call.** `followUser` calls `userBlockRepository.existsByBlocker_IdAndBlocked_IdOrBlocker_IdAndBlocked_Id` directly (`:86-87`), so the `InOrder` must be over that mock, not `isEitherUserBlocked`.
- **M5. The race tests are RED for other reasons than stated, and two orders are missing.**
  - Today `blockHolds_bulkApproveWaits` does wait: `deleteAll(requests)` hits the block's row lock on R1's request. It then fails with `StaleStateException` and rolls back R2's approval too. It is RED on "R2 follows T", not on "no check". Fix the `catches:` text.
  - Add `approveHolds_blockWaits_followDeleted` and `bulkApproveHolds_blockWaits_followDeleted`. They are K10's block side for those two writers, and nothing else pins that `blockUser`'s lock covers them.
- **M6. `outputNamesNoIdOrKey` can pass without checking anything.** The service lines are `debug`, and the default level is INFO. Raise `com.wilton.playground.user` to DEBUG and `org.hibernate.orm.jdbc.bind` to TRACE for the capture.
- **M7. `lockAll` sorts by key string but locks by 64-bit hash.** A collision between two multi-lock transactions could invert the order and end in a deadlock error. Sort by the hash value the lock uses. Rare, and cheap to fix.
- **M8. Test setup gaps.**
  - `blockMidSubscription_disputeNoteWithheldOnTheNextEvent`: the second result must be set up before the block. A `disputeScenario` built after it may hit B1a-2's self-join refusal, and later Q-C.
  - `…unblockShowsThemAgain`: name the mutation that makes event 3.
- **M9. The ids in log lines of the methods Task 2 rewrites are postponed.** `approve`'s debug line (`:109-113`) and `bulkApprove`'s (`:162`) carry account ids, against the verbatim rule. Drop the ids while those methods are being rewritten; queue only the untouched ones.

**3b**

- **M10. Task 5's error uses the wrong `field`.** `InvalidInputError.field` is documented "Null when the rule is about the target" (`G:errors.graphqls:27`). "Not a livestream" is about the target, so send `field: null`.
- **M11. Task 6 is overbuilt.** PR names as strings in test code (`everyShownField_hasAnOwningPullRequest`) plus a `@Disabled` test are process bookkeeping in code. Keep the owner table in the plan. Have the last B1b PR delete `SHOWN` from the enum, so any entry left over is a compile error.
- **M12. The `SHOWN_ON_PURPOSE` reason for `Follow.follower` / `following` misses one path.** On `ApproveFollowRequestResponse.follow` (`G:follow-request.graphqls:30`), `follower` is the requester, not a parent echo. It is safe only because 3a's lock refuses an approve across a block. Name it in the reason and the pinning test.
- **M13. Two gaps found on the way.**
  - `PER_IMPLEMENTER` on `HasUser.user`: one interface `@BatchMapping` (`UserController`, `HasUser.user`) serves every implementer, so per-implementer treatments also need per-type resolvers (D9 already does this for `GameMember`). The guard could fail while the interface mapping still serves an implementer whose treatment is not `SHOWN`.
  - `mutualFollows` has the same window-filter fault Task 4 fixes. `getMutualFollows` (`FollowServiceImpl:206-229`) builds a window from the mutual subset with the unfiltered `hasNext`, so a page with no mutual follows is empty and the connection ends. It is not about blocks, but it is the same code and the same fault class: fix it in Task 4 or list it.
- **M14. Authored text the sweep misses (assign to B1b-2).** `GameIssueReportedNotification.note` (`G:league/notification.graphqls:235`) and `GameResultVoidedNotification.reason: String!` (`:278`) are shown across a block. `GameResultDisputedNotification.note` is withheld (`LeagueNotificationController:458-470`), so this is inconsistent, and the guard does not track authored text. `TextChatMessage.content` belongs under Q-D.
- **M15. Private profiles' follower lists are open to anyone.** `FollowController.followers` / `following` have no visibility gate. Not a block bug, but it is how anyone can diff the filtered list (I6). Add it to the bug queue.

## Answers to the brief's questions

1. **Subscriptions.**
   - **Coverage.** Every block-aware resolver reads the context from the operation's `GraphQLContext` at call time: `@ContextValue`, and for `@BatchMapping` the batch-loader context provider (`DefaultBatchLoaderRegistry` sets one in `registerDataLoaders`). Nothing stores a `BlockedUserContext` elsewhere (grep: no field holds one). So replacing it per event reaches every field, and `clearAll` covers the value-keyed DataLoaders (I1).
   - **The three subscriptions.**
     - `gameEvents` (any field of `Game` through `GameEvent.game`) changes behaviour.
     - `notificationEvents`: the dispute note changes behaviour.
     - `chatEvents` has no field whose answer depends on a block today. `replyTo` passes the set to `chat_message.yaml`, which never reads it. So chat needs its own mid-subscription test in B1b-3.
   - **Anonymous connections.** They get the anonymous principal (`AuthenticationGraphQlInterceptor:102`), and PD3 gives them `empty()`. `chatEvents` and `notificationEvents` require sign-in.
   - **Overlap.** Two events of one subscription can overlap and swap or clear under each other: M1, harmless. Separate subscriptions on one connection have separate contexts and registries.
   - **Blocked between the event and its fetch.** The set is lazy, so a block committed before the event's first read applies to that event. The game stays readable, since `game.yaml` does not read blocks, so `GameEvent.game: Game!` does not error.
2. **Tells.** E9 already makes a block visible: `UserBlockedError` on follow, and `user` null against a `NOT_FOUND` error for an unknown id. Count against list is I6. Page size and "list ends early" are fixed by Task 4. The approve message is fixed by Task 2. Unknown against blocked on unfollow is I5. `gameMedia: null` from `endLivestream` tells the organizer the creator is in a block with them, which E9 allows. Timing: nothing meaningful.
3. **A follow row across a block.** None can exist after 3a (I5 lists the writers). Under the plan's design such a row could not be removed by the follower; the idempotent design removes it.
4. **`endLivestream`.** It publishes no event and creates no notification. `GameMediaServiceImpl:234-248` publishes nothing, and the only other writer, `endLivestreamsByGame`, runs from `GameNotificationListener:123`. The response is the one place an inconsistency could appear, and Task 5's read check makes it agree with `Game.media` for that caller. The real gap is I7.
5. **Guard and sweep.** I enumerated every SDL field returning `User`, a union with `User`, or an interface `User` implements. It matches the 83 entries (13 pinned + 70 `SHOWN`, `SchemaConventionsTest:102-225`). The misses are of other kinds: names in Strings (C1) and authored text (M14). Checked classifications are below.
6. **Tests.** The Task 2 gate tests can produce the bad order deterministically: the holder keeps its transaction open and the second writer cannot finish before release. I checked each against today's code (M5 corrects two claims). The subscription tests are sequential and deterministic once I1 pins the events. M2 and M6 are guards or vacuous as written. Overlapping events (M1) are untested, which is acceptable.
7. **Owner questions.**
   - Q-A: a product call, and the recommendation is coherent. I8 adds a consequence.
   - Q-B: a product call on a wrong premise (I6).
   - Q-C: depends on Q-F (I8).
   - Q-D: fine.
   - Q-E: the recommendation misses the moderation hole, and its answer changes Task 5 (I7).
   - Q-F: must be answered before Task 3 (I5).
   - Nothing in 3a depends on any of them.

## The planner's claims I checked and found true

- **K1:** `UserBlock.blocker` / `blocked` are `FetchType.EAGER` (`UserBlock.java:26,31`), and the load is a paged entity scroll (`BlockedUserContextImpl:113-136`).
- **K2:** the WebSocket anonymous branch calls `create(-1)` through `putPrincipalInContext` (`:102`, `:121`); anonymous HTTP gets no context.
- **K3:** memo-only clear.
- **K6:** the four DTOs are records; `TeamInstance`, `IndividualParticipant`, `Game` and `GameMedia` DTOs are classes without `equals`.
- **K7:** the interceptor sets `KEEP_SUBSCRIPTION_EVENTS_ORDERED`.
- **K10:** `@SequenceGenerator(allocationSize = 50)` on `Follow`, `FollowRequest` and `UserBlock`.
- **K11:** the approve re-check message, its mapping to `FollowRequestNotFoundError` in the controller, and that `bulkApprove` has no check.
- **K12:** confirmed.
- **K13:** the in-memory filter keeps the unfiltered `hasNext`, and `EMPTY_CONNECTION` is in `ConnectionFieldTypeVisitor`'s bytecode.
- **K14:** both tests as described.
- **K15:** `follow.created_date` is nullable, with the indexes as stated.
- **K16, K17, K18, K19:** confirmed.
- **Library APIs:** `DataLoader.clearAll` and `DataLoaderRegistry.getDataLoaders` exist in java-dataloader 6.0.0, and `beginSubscribedFieldEvent` receives the subscription's own `ExecutionContext`, whose `GraphQLContext` and registry every event shares.
- **The lock precedent:** `ResourceMetadataRepository.lockOwnerSlot` (`:52-54`) uses the same shape.

**Classifications verified in the code (18):**
- `UserEdge.node`: `blockedUsers` lists only your own blocks; `searchUsers` excludes the set in SQL (`PlaygroundUserServiceImpl:144-151`); `mutualFollows` cannot contain a block after 3a.
- `Follow.follower` / `following`: holds, with M12.
- `VideoMedia.addedBy`: the only path in a block is `endLivestream`. Start, update and heartbeat are creator-only, and add, link and confirm return your own item.
- `ImageMedia`, `LivestreamMedia`, `LinkMedia.addedBy` are not reachable in a block, for the same reasons.
- `GameMedia.addedBy` is an interface field.
- `UnfollowUserResponse.user` is reachable today.
- `FollowUserResponse.user`: the block check runs before the existing-follow lookup.
- `FollowRequest.requester` / `target`: requests are deleted by a block, and the lock makes that hold.
- `Query.user` returns null in a block.
- `GuestParticipant.addedBy` and `GameRecording.recordedBy` go through `HiddenUsers.shown`, behind a value-keyed DataLoader.
- `GameResult.reportedBy` / `confirmedBy` are `SHOWN` (`GameResultSchemaContributor:272,279`).
- `GameInvitation.inviter` / `invitee` are `SHOWN`, with no block parameter (`GameInvitationController:240,249`).
- `GameResultDisputedNotification.disputedBy` is `SHOWN`, while its `note` is withheld.
- `LeagueTeam.captain` (`LeagueTeamController:259`), `OrganizationAdmin.user` (`OrganizationController:264`) and `InvitePreview.displayAdmins` (`InvitationController:109`).
- `MemberJoinedChatMessage.member` (`SystemChatMessageController:36`).
- `OccurrenceRsvp.user` and `WithdrawFromOccurrenceResponse.promotedUser` (`OccurrenceRsvpController:163,186`), and `StandingRsvp.user` (`StandingRsvpController:100`).
- `NewFollowerNotification.follower` (`NotificationController:106`).
- `HasUser.user`: a single interface resolver in `UserController`.

## Summary

| # | Issue | Severity | Part |
|---|---|---|---|
| C1 | `LeaguePlayer.displayName` / `GroupPlayer.displayName` name the hidden person | Critical | 3c |
| I1 | Step 2 can drop `clearAll` on a test that passes by accident | Important | 3a |
| I2 | Pair-lock race test cannot run in a `@DataJpaTest` with a package-private gate | Important | 3a |
| I3 | `bulkApprove` lock count fails for large backlogs | Important | 3a |
| I4 | approve/decline/cancel race postponed though the fix is in hand | Important | 3a |
| I5 | Task 3 contradicts E9, worsens the client, hides nothing; needs Q-F first | Important | 3b |
| I6 | Q-B rationale backwards; per-viewer counts recommended | Important | 3b |
| I7 | Q-E leaves organizers unable to moderate; the answer changes Task 5 | Important | 3b |
| I8 | Q-C depends on Q-F; Q-A omits "block an admin to be anonymous" | Important | 3c |
| I9 | Scope-free Task 7 pieces must precede B1b-1 | Important | 3c |
| I10 | In-place order needed; `playersOnGame` reorders | Important | 3c |
| M1-M15 | Corrections, test labels, missing orders, overbuild, found-not-fixed | Minor | 3a/3b |

---

## Re-review of revision 2

Scoped re-review, read only, at worktree head `bb3dd2b9`. Citations are `file:line` from single-file reads.

### Verdict per PR

| PR | Can an implementer take it as written? | Hidden owner dependence |
|---|---|---|
| **B1a-3a-1** (Task 1) | **Yes.** One wording fix (R8) does not block it. | None |
| **B1a-3a-2** (Task 2) | **Not yet.** Three changes first, each a few lines of plan: R1 (the loop approves requests made after a switch back to private, which today's code does not do), R2 (the `FOR SHARE` read must be the read that decides the path) and R3 (the K11 race test cannot go GREEN without a flush). After those: yes. | None |
| **B1a-3b-1** (Tasks 4, 5a, 6) | **Yes for lists, mutual follows, 5a and 6. Not for counts** unless Q-B is answered first (R4). | **Q-B.** Line 29 says 3b-1 depends on no owner answer, but Q-B (line 197) says "Built in 3b-1". |
| **B1a-3p** (P1-P3) | **Yes for P1 and P3. Not for P2** (R5). | **Q-A**, through P2 |

### 1. Status of the revision-1 findings

**My line numbers were wrong. The planner is right.** In revision 1 I listed several files in one `cat -n`, so the numbering ran on across files. The real locations are:
- `BlockedUserContextImpl` (69 lines): `getBlockedUserIds` at `:27-38`, with the `synchronized` block at `:32`; `loadBlockedUserIds` at `:45-68`.
- `AuthenticationGraphQlInterceptor` (133 lines): anonymous WebSocket branch at `:75-76`, anonymous HTTP at `:86`, `create(principal.id())` at `:95`.

These replace `:94-106`, `:113-136`, `:102` and `:121` in M1, in the answer on anonymous connections and in the K1 check. The substance of those points does not change. My other citations came from single-file reads.

| # | Status | Note |
|---|---|---|
| C1 | **Resolved** (plan level) | `TEXT_FIELDS` in Task 6 (PD11). Both `displayName`s become null when hidden, in Tasks 8-9. |
| I1 | **Resolved** | The drop rule is gone, the test uses equal keys, and `subscriptionDataLoaders_cacheByDefault` guards the cache default. |
| I2 | **Resolved** | The test moved to `FollowBlockRaceIntegrationTest#pairLock_samePairWaits_otherPairDoesNot`. |
| I3 | **Resolved**, but the new loop has R1 and R6 | Chunks of 100, one transaction each. |
| I4 | **Resolved** | `decline` and `cancel` lock and claim; `approveHolds_declineWaits_notFound` and the two tests after it cover this. |
| I5 | **Resolved** | Unfollow is idempotent with `user: null` and waits for Q-F; the secret-blocks alternative and its cost are written out (PD6). |
| I6 | **Resolved**, but it opens R4 | |
| I7 | **Resolved** | 3b-3 waits for Q-E; `gameMedia` stays `VideoMedia!`; parent admins are named in Q-E's cost. |
| I8 | **Resolved** | Q-A states the "block an admin to be anonymous" cost; Q-C's wording follows Q-F. |
| I9 | **Resolved**, but it goes too far (R5) | I asked for the scope-free parts before B1b-1. 3p also brings forward the scope itself, which only 3c needs. |
| I10 | **Resolved** | `inPlace` in 3c-1, with the waitlist test. |
| M1 | Resolved | PD1 now says one event can mix two sets. |
| M2 | Resolved | |
| M3 | Resolved | `UserBlockRepository` leaves `FollowRequestService`. |
| M4 | Resolved | `followUser_locksBeforeTheBlockCheck` uses `InOrder` over `userBlockRepository.exists…`. |
| M5 | Resolved | `approveHolds_blockWaits_followDeleted` and `bulkHolds_blockWaits_followDeleted` added; the `catches:` text is corrected. |
| M6 | Resolved | Global Constraints line 76. |
| M7 | Resolved | One statement, ordered by the hash itself (PD4). |
| M8 | Resolved | Setup before any block; event 3 named. |
| M9 | Resolved | Every method this series changes, line 73. |
| M10 | Resolved | `field` null, PD8. |
| M11 | Resolved | No PR strings or `@Disabled` test; the last B1b PR deletes `SHOWN`. |
| M12 | Resolved | Sweep line 509 names `ApproveFollowRequestResponse.follow` and pins it. |
| M13 | Resolved for this series | Mutual follows are fixed in Task 4. The `HasUser` point is a handoff note. That is right, because no `HasUser` implementer's treatment changes before B1b. |
| M14 | Resolved | Assigned to B1b-2 and guarded by `TEXT_FIELDS`. |
| M15 | Resolved | In the bug queue with the failing request. |

### 2. What is new

**Bulk approval loop (PD5).**
- **Loops forever?** No. The cursor moves to the last id read, ids are unique, rows are finite, and a chunk that reads 0 ends the loop.
- **Approves a cancelled request?** No. `cancel` takes the pair lock and does a counted delete. A chunk inserts follows only for the `requester_id`s its own `delete … returning` gave back. If cancel commits first, the chunk's delete misses the row. If the chunk holds the lock first, cancel deletes 0 and answers not-found, which `bulkHolds_cancelWaits_cancelNotFound_requesterFollows` pins. Blocks work the same way, because `blockUser` deletes the pair's requests under the same lock.
- **Skips a request?** Not for a single switch to public. Every request made before the switch committed before it, because `followUser` holds `FOR SHARE` and the switch's `UPDATE` waits. The listener starts after commit, so it sees all of them. This holds even though ids are not in commit order (`follow_request_seq` has `INCREMENT BY 50`, `V1:13`; `allocationSize = 50`, `FollowRequest.java:22`).
- **But:** the loop runs for many transactions, and it never checks that the account is still public. See R1.

**The `FOR SHARE` read (PD5).**
- **Both orders, as designed.** If the switch's `UPDATE` holds the row first, `followUser`'s `FOR SHARE` waits, then reads the committed PUBLIC and follows directly. If `followUser` holds the row first, the switch's `UPDATE` waits, the request commits first, and the event after commit finds it.
- **Lock order is safe.** `updatePreferences` holds only the row and takes no pair lock (`UserPreferencesService:54-79`). `followUser` takes the pair lock, then the row in share mode. A chunk takes only pair locks. No cycle. R1's fix keeps this: the chunk takes pair locks, then the row in share mode, the same order as `followUser`.
- **But:** as worded ("the private path reads FOR SHARE"), the race stays open in one implementation the plan allows (R2). The test for it also cannot hold the row the way it is described (R3).

**B1a-3p.**
- **P1 is safe.** No client GraphQL document names `GameUser`. The client's TypeScript `GameUser` (`src/lib/types/game.ts:53`) is its own type. The SDL union is at `user.graphqls:100` and `game.graphqls:274`, as cited.
- **P3 is right and ships with its caller.** `GameResult.reportedBy` and `confirmedBy` today go through `BatchUserResolver.resolveBatch` with no block handling (`GameResultSchemaContributor:272-284`). Both are nullable, the client does not select them, and the design already decides them as game attributions (`design.md:75`, `:634`), so no owner answer is needed. One small gap: R7.
- **P2 is the problem.** See R5.

### 3. Open findings

#### R1. The chunk loop approves follow requests made after the owner switches back to private (3a-2, Important, Confidence 85%)

- **Evidence.** PD5 (plan line 158): each `approveNextChunk` reads pending requests with `id > afterRequestId` until a chunk reads 0, and nothing re-reads the visibility. Today `bulkApprove` reads the pending list once, in one transaction (`FollowRequestService:144-163`, one `findByTarget_Id` at `:145`), so a request made after that read is never touched. The plan's claim that "new requests cannot appear behind the cursor" is about requests made while the account is public. It does not cover a switch back to private.
- **Failure.** T has 15,000 pending requests and switches to public; the loop starts (150 chunks). Mid-loop, T switches back to private. U follows T. `followUser` reads PRIVATE under `FOR SHARE` and creates a request. Its id comes from the sequence, so it is often above the cursor. The next chunk approves it: U follows a private account T never approved. Whether that happens depends on which id U's request got, so it cannot be predicted. Today's code never does this, so 3a-2 as written is worse than today in this case.
- **Change.** In `approveNextChunk`: read the ids, lock their pairs, then read T's visibility `FOR SHARE` (the same native scalar as R2). If it is PRIVATE, claim nothing and return a stop signal; the listener ends.
  - Why this is enough: if the switch to private holds the row, the chunk waits and sees PRIVATE. If the chunk holds it, the switch waits, and no request made under PRIVATE exists until the chunk commits.
  - Lock order: pair locks then row, as in `followUser`. The switch holds no pair lock, so there is no cycle.
  - Requests from before the switch back stay pending, which matches the owner's current choice.
  - Test: `FollowRequestBulkApprovalIntegrationTest#switchBackToPrivateDuringBulk_newRequestStaysPending`. Gate the chunk after its first commit, switch to private, create a request, release; the request is still pending.
  - Mutation: drop the visibility check, and the test fails.

#### R2. The `FOR SHARE` read only closes K11 if it is the read that decides the path (3a-2, Important, Confidence 80%)

- **Evidence.**
  - PD5 says "`followUser`'s private path reads the target's preferences `FOR SHARE`", and line 307 says `followUser_privateTarget_readsPreferencesForShareAfterTheLock`.
  - Today the path is chosen by the unlocked `userPreferencesService.getByUserId(targetUserId)` at `FollowServiceImpl:97`. That runs in `followUser`'s transaction (`:77`), and `getByUserId` is `@Transactional(readOnly = true)` (`UserPreferencesService:47-52`), so it joins that transaction.
  - An implementer who keeps `:97` and adds the locked query inside the private branch gets the same managed `UserPreferences` back from the locked query. Hibernate takes the database lock, but it does not overwrite the state of an instance it already manages.
- **Failure.** The switch's `UPDATE` is pending. `:97` reads PRIVATE, and the private branch's `FOR SHARE` waits. The switch commits. The locked query returns the stale managed instance, still PRIVATE, so a request is created on a public account: K11 is still open. Mutation 7's test would go RED, but the plan text points the implementer at this mistake.
- **Change.**
  - In PD5 and the file map, write: "replace the read at `FollowServiceImpl:97` with the locked read for every target; it is the only preferences read in `followUser`".
  - Make the read a native scalar, `select profile_visibility from user_preferences where playground_user_id = :id for share`, returning `ProfileVisibility`. A scalar cannot be masked by a managed instance, which also covers anything loaded earlier in the request: `spring.jpa.open-in-view` is not set, so it defaults to true.
  - Rename the unit test `followUser_readsVisibilityForShareAfterTheLock_noOtherPreferencesRead`. It should verify `getByUserId` is never called.

#### R3. `visibilityChangeHolds_privateFollowWaits_followsDirectly` cannot hold the row as described (3a-2, Important, Confidence 80%)

- **Evidence.**
  - `GameRowLockGate.hold` runs the step inside `transactionTemplate.executeWithoutResult`, then runs `select pg_backend_pid()` through `JdbcTemplate` and waits (`GameRowLockGate:119-134`).
  - `updatePreferences` changes a managed entity and calls `save` (`UserPreferencesService:56-79`), so Hibernate sends the `UPDATE` only at flush, which here means at commit. A `JdbcTemplate` query does not trigger Hibernate's auto-flush.
- **Failure.** While the gate holds, no `UPDATE` has run, so no row lock exists. `followUser` does not wait, reads the committed PRIVATE and creates a request. Even with a correct implementation, the test times out in `awaitWaiters(1)`, and an implementer chasing it may "fix" correct code.
- **Change.** Make the gate step `updatePreferences(…)` followed by `userPreferencesRepository.flush()`. Say this in the test comment.

#### R4. Per-viewer counts depend on Q-B, which has no answer (3b-1, Important, Confidence 90%)

- **Evidence.** Line 29: "3a-1, 3a-2 and 3b-1 depend on no owner answer". But Q-B (line 197) says "Built in 3b-1", and PD7 builds the counterpart count, `counts_matchTheListTheViewerCanOpen`, a plan-shape test and two SDL description changes.
- **Failure.** If the owner answers "totals", the merged query, tests and descriptions are reverted. That is the rework the brief's rule exists to prevent.
- **Change.** Either get Q-B answered before 3b-1 starts (it is yes or no, and I still recommend yes), or move the counts into a small PR of their own (about 200 lines) that waits for Q-B. Lists, mutual follows, 5a and 6 stay in 3b-1. Then correct line 29.

#### R5. P2's `HiddenScope` exists only for 3c, which waits for Q-A (3p, Important, Confidence 80%)

- **Evidence.** P2 adds `record HiddenScope(Kind kind, Long id)` with `Kind.GAME` only, and keeps the MAC input byte for byte (line 456). The only reason for the type is 3c-1's `GROUP`, `LEAGUE` and `ORGANIZATION` (line 499). 3c waits for Q-A (line 496), and Q-A's alternative, "admins see everyone by name", plus a possible "members see each other", can remove the need for those kinds.
- **Failure.** If Q-A goes the other way, the code keeps a one-kind abstraction that every `HiddenUsers` caller in B1b-1 and B1b-2 passes for nothing. That is overbuilt, and it was decided before the answer.
- **Change.** Move P2 into 3c-1 together with its first non-`GAME` kind, the way the plan already moved `inPlace` (I10). B1b-1 keeps `gameId`, and 3c-1 changes the signatures mechanically. 3p keeps P1 and P3 (about 450 lines). This narrows my own I9 request: the union's final name and the attribution operation must come before B1b-1; the scope need not.

#### R6. A failed chunk is not retried, so requests stay pending on a public account (3a-2, Minor, Confidence 70%)

- **Evidence.** `connection-init-sql: "SET lock_timeout = '10s'"` (`application.yaml:12`). There is no `republish-outstanding-events-on-restart` or incomplete-publication resubmission anywhere under `src/main`. On a public account, `followUser` takes the public path, which never looks at or deletes an existing request (`FollowServiceImpl:91-127`).
- **Failure.** One chunk times out on a pair lock, and the listener throws. The publication stays incomplete, and the remaining requests stay pending on a public profile for good. If one of those requesters later follows, they follow and their old request stays in T's list.
- **Change.** Pick one:
  - Retry the failed chunk a few times in the loop. Chunks are safe to repeat, because the claim is a counted delete and the insert ignores duplicates.
  - Have the public path of `followUser` delete the pair's pending request under the pair lock it already holds.
  
  The second option also cleans up rows left by any earlier failure. Add one test for whichever is chosen.

#### R7. P3 leaves out the SDL descriptions the design gives (3p, Minor, Confidence 85%)

`design.md:288` gives `reportedBy` and `confirmedBy` the description "Null if … or if you and that account are in a block". 3p's SDL lists only the union rename. Add both descriptions to 3p's SDL diff.

#### R8. `concurrentFirstUse_noMonitorHeldWhileLoading` names something a test cannot observe (3a-1, Minor, Confidence 75%)

"Blocks the first until the second has entered `getBlockedUserIds`": a test cannot see a thread enter the method. Write "the stub's first call waits until the repository is called a second time (timeout 5 s)". A `synchronized` load never makes the second call, so it fails on the timeout. The compare-and-set version makes it, and both threads finish.

### 4. Split and order

- **3a-1 then 3a-2.** Both are right as separate PRs. They touch different code and could be built in parallel, but backend test runs are serialized anyway, so building them in order costs nothing.
- **3a-2 is the only PR that leaves the app worse until a later one lands, and only through R1.** The chunk loop turns a single read into a long walk that ignores a switch back to private. Fix it in 3a-2 itself, not later.
- **3b-1.** With R4 handled, it changes nothing that waits on an owner. It also bundles 5a (media), which is unrelated but small and harmless.
- **3p before B1b-1** is right for P1 and P3. P2 moves to 3c-1 (R5).
- **3b-2 and 3b-3** waiting for Q-F and Q-E keeps today's behaviour in the meantime: unfollow across a block still returns the full `User`, and organizers still cannot moderate that media. Neither gets worse because of the series.
- **3c** after Q-A and Q-C, plan first: right.

### 5. Summary of open findings

| # | Finding | Severity | PR |
|---|---|---|---|
| R1 | The chunk loop approves requests made after a switch back to private (worse than today) | Important | 3a-2 |
| R2 | The `FOR SHARE` read must replace `FollowServiceImpl:97`; use a native scalar | Important | 3a-2 |
| R3 | The K11 gate test needs a flush to hold the row | Important | 3a-2 |
| R4 | Per-viewer counts depend on unanswered Q-B | Important | 3b-1 |
| R5 | `HiddenScope` depends on Q-A; move P2 to 3c-1 | Important | 3p |
| R6 | A failed chunk leaves requests pending on a public account | Minor | 3a-2 |
| R7 | `reportedBy`/`confirmedBy` descriptions missing | Minor | 3p |
| R8 | `concurrentFirstUse` wording | Minor | 3a-1 |
