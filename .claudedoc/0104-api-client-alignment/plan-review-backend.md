# Adversarial Review: 0104 backend plans (B1–B3, B4–B6, B7–B8)

Reviewed: `plan-backend-B1-B3.md`, `plan-backend-B4-B6.md`, `plan-backend-B7-B8.md` against `design.md` and the backend working tree (branch `0102-leagues/league-read-cerbos` with the uncommitted P0 work). The N1 product-owner decision and the design §5 open questions were not re-argued. Every issue below was checked against code. Only issues at 70% confidence or higher are listed.

Path shorthands follow the design: `J:` = `src/main/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`.

---

## Critical Issues

### 1. The batched `PermissionService.hasPermission(List)` drops every principal attribute, so derived roles never match in batch calls (CRITICAL, Confidence: 92%)

**Plans/tasks:** B1-B3 B1.1 (`isAllowedMany`, `readableLeagueIds`, `administrableLeagueIds`), and every consumer: B1.3, B1.4, B2.1, B2.2, B2.4, B2.6, B3.5 (`InvitationOwnerReadGate`), B4-B6 B6.1 (`GameCapabilityService`), B6.3 (`leagueGameCapabilities`), B7-B8 Task 5 (listings), B8 Task 3.

**Problem:** `J:common/security/service/impl/PermissionServiceImpl.java:73-106`, the list overload, builds the Cerbos principal with `initPrincipal(permissionPrincipal)` (`:79`, `:126-129`). That call sets only the id and roles. It never copies `permissionPrincipal.getAttributes()`. The single-resource overload does copy them (`:45-48`). The batch request therefore reaches Cerbos with no `leagueRoles`, `orgAdminIds`, `groupRoles`, `captainOfLeagueTeamIds`, `groupAdminIds` or (after B5) `leagueAdminIds`. Every derived role that reads `request.principal.attr.*` fails closed: `league_admin`, `league_member`, `group_admin`, `team_captain_for_game` (`P:derived_roles_league.yaml`), and `game_group_admin` and `game_league_admin` (`P:derived_roles_game.yaml:47-65`). Rules that read only resource attributes keep working: PUBLIC read, `game_owner`, `chat_room_*`. That is why the bug is easy to miss.

The plans route all of the new batched authorization through this overload. The design's C3 note ("mixing principals makes derived roles silently fail") has the wrong cause. It is a latent production bug today too: the `assertBatchPermitted(…, gamePermissionPrincipals.build(principal), …)` calls in `GameParticipantServiceImpl.java:406,532,616,685` already deny group admins on batch participant removals.

**Impact:** The B1.1 unit tests pass, because they mock `LeaguePermissionContext`. Then the B1 integration tests fail:
- `orgAdminWithoutMembership_getsAdmin` on the UNLISTED league
- every `viewerIsAdmin` admin case

If a workaround gets these tests green, the result in production is:
- UNLISTED leagues unreadable to their members, so `Game.league`, `result`, `outcome` and `viewerLeagueRole` come back null
- `League.viewerIsAdmin` false for every admin
- empty `members` lists, invitation listings and calendar feeds for members and admins
- `viewerCan` flags false for every group/league admin and captain

**Fix:** Add a step to B1.1, before `isAllowedMany`: in the list overload, copy `permissionPrincipal.getAttributes()` onto the Cerbos `Principal`, exactly as the single overload does. Add an `AbstractIntegrationTest` case that fails without it. Example: `readableLeagueIds` returns an UNLISTED league to its member and to a non-member org admin through real Cerbos. Add a second case for `game_group_admin` through `assertBatchPermitted` (a group admin batch-removes participants). Correct the C3 rationale in the design.

---

## High Issues

### 2. Per-request principal memos go stale inside membership-changing mutations, so the response gates on pre-mutation roles (HIGH, Confidence: 82%)

**Plans/tasks:** B1-B3 B2.1 (memo), B2.4 (`leaveUnlistedLeague_membershipLeagueIsNull`, `leaveGroup_membershipGroupIsNull`). B7-B8 Task 4 (`unlistedLeague_inviteeSeesNullOwnerBeforeAccept_andLeagueAfter`). Design I5: "after accept or redeem the client routes via `…invitation.owner`, which is readable now."

**Problem:** On HTTP, `@AuthenticationPrincipal` in the mutation and `@ContextValue principal` in the response's field resolvers are the same `PlaygroundPrincipal` instance. `AuthenticationGraphQlInterceptor.java:79-85` puts the converter's per-request principal into the context, and `withEmptyAttributes()` runs only on WebSocket. The mutation's own authorization calls `LeaguePermissionContext.buildPrincipal`, which memoises `ATTR_LEAGUE_ROLES`, `ATTR_GROUP_ROLES`, `ATTR_ORG_ADMIN_IDS` and `ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS` before the write:
- `leaveLeague` at `LeagueMembershipServiceImpl.java:143`
- `acceptInvitation` at `InvitationServiceImpl.java:230`
- the group equivalents

The response selection then resolves `membership.league`, `membership.group` or `invitation.owner` through `readableLeagueIds` / `findReadableByIds` → `buildPrincipal`, which reuses the stale memo:
- a member who just left an UNLISTED league still matches `league_member`, so `league` is non-null
- an invitee who just accepted still has no role, so `owner` is null

B2.1's new `ATTR_READABLE_LEAGUES` memo makes this stickier.

**Impact:** The I3 security fix (no traversal after leaving) does not hold, and the I5 routing contract after accept or redeem breaks. The tests named above fail after implementation. They do not reveal the cause.

**Fix:** In B2.1, add `LeaguePrincipalAttributes.invalidate(PlaygroundPrincipal)`. It removes the league, group, org-admin, captain, readable-league, departed-visible and league-game-capability keys. Call it at the end of every service method that changes the caller's own league/group/org roles: leave league/group, accept invitation, redeem invite link, and any self-targeted remove or role change. Add a unit test for the invalidation and keep the B2.4/B7 integration cases as pins.

### 3. `updateGame` (and any unlocked full-row write) can overwrite `game_status` and undo confirm, cancel or void (HIGH, Confidence: 85%)

**Plans/tasks:** B4-B6 B4.2 (scope of the lock), B4.12 (concurrency tests), B5.3 (cancel). Design N1 "Locking".

**Problem:** `Game` has no `@Version` and no `@DynamicUpdate` (`J:core/domain/Game.java`), so Hibernate's UPDATE writes every updatable column, `game_status` included. `GameServiceImpl.updateGame` (`:382-427`) loads with `getGameStrict` → `findById` (no lock), edits description, dates or visibility, and saves. B4.2 puts the game-row lock only on lifecycle transitions and forfeit, and B4.12a adds it to reschedule. A concurrent `updateGame` that read the row before a confirm, cancel or void committed will write the old `game_status` back.

**Impact:** An owner editing the description while the opposing captain confirms can leave a confirmed result on a SCHEDULED or COMPLETE game. That is exactly the "confirmed result beside editable-by-anyone scores" state N1 rules out. A cancelled game can likewise reappear as SCHEDULED. The B4.12 tests exercise only lifecycle writers, so they stay green.

**Fix:** In B4.2:
- Annotate `Game` with `@DynamicUpdate`, so non-lifecycle writes never include `game_status`.
- Change `updateGame` to load through `gameRepository.findWithLockById` after its read check.
- Add a B4.12 case `updateGameVsConfirm_statusNotReverted`, using the same gate pattern.
- Grep for other `Game` mutations inside transactions (`gameMetadataService.updateGameMetadata` callers) and list them in the PR.

### 4. A result report pushes nothing on `gameEvents`, so the design's "confirmResult flips after a report" live update cannot happen (HIGH, Confidence: 85%)

**Plans/tasks:** B4-B6 B6.4 (`opposingCaptain_confirmResultFlipsFalseToTrue_afterReport…`, which expects a "GameScoreUpdatedEvent from reportWithScore"). Design I2 step 6.

**Problem:** `GameScoreUpdatedEvent` is published only from `GameParticipantServiceImpl` (`:385, :439, :509, :561`). `reportWithScore` writes scores through `ParticipantMetadataServiceImpl.updateTeamAggregateScore` (`:378`), which publishes nothing. `report()` only publishes the league `GameResultReportedEvent` ApplicationEvent (`GameResultServiceImpl.java:188`), which is not a `GameSubscriptionEvent`. No push follows a report.

**Impact:** The B6.4 test times out, and the plan says "fix the code, not the test" without naming the code to fix. On the client, an open game page never shows Confirm to the opposing captain until reload.

**Fix:** Add a B4 or B6 task in which core publishes a `gameEvents` event for reports. One option is a core method `GameEventPublisher`/`GameLifecycleService.publishResultChanged(gameId)` that emits a new `GameResultReportedEvent` `GameEvent`; it needs a `GameEvent` switch case, SDL and a converter case. The other is to have `reportWithScore` and `report` call a core method that emits `GameScoreUpdatedEvent` via `publishAfterCommit`. Do the same for dispute, whose pushed `confirmResult`/`disputeResult` should flip back. Then keep B6.4 as written.

### 5. Authorize-before-reveal is incomplete for `report`, `forfeitGame` and `rescheduleGame` (HIGH, Confidence: 80%)

**Plans/tasks:** B1-B3 B3.4 (reorders `reportWithScore` only; Open issue 10). B4-B6 B4.12a. Design C2 step 2.

**Problem:**
- **(a) `report` has no owner.** `GameResultServiceImpl.report` (`:94-100`) is not reordered by B3.4, B4.7–B4.9 or B4.12a. A stranger holding a game id in an UNLISTED league gets `InsufficientLeagueRoleError { leagueId }`. That reveals both that the game exists and the id of an unreadable league, which C2 says is only built for callers who can read the league.
- **(b) B4.12a checks the wrong resource.** It runs `requireReadable(leagueResource, …)`. C2 requires `game:read` (enriched principal) AND `game_result:read`. In a PUBLIC league, a PRIVATE game passes the league read check, so the stranger gets `InsufficientLeagueRoleError`, not `GameNotFoundError`.
- **(c) Non-league ids leak their type.** For forfeit and reschedule, `requireLeagueGame` throws `InvalidScheduleInputException("Game X is not a league-scoped game")` (`LeagueScheduleServiceImpl.java:339+`) before any read check. Any casual game id, including PRIVATE ones, is therefore distinguishable from a nonexistent id.

**Impact:** These are existence oracles on the exact mutations C2 names.

**Fix:**
- Make B3.4's helper callable from both services: move `requireReadableLeagueGame` into a package-level `LeagueGameReadGate` component in `league/competition/service/impl`.
- In that helper, treat a non-league game as `GameNotFoundException`, the same as B4.7 does.
- Use it in `report` (B3.4) and in `forfeitGame`/`rescheduleGame` (B4.12a) instead of `requireReadable(leagueResource)`.
- Add tests: `report_strangerOnUnlisted_getsGameNotFound`, `forfeit_privateGameInPublicLeague_stranger_getsGameNotFound`, `reschedule_casualGameId_getsGameNotFound`.

---

## Medium Issues

### 6. `game_result_audit.winner_team_instance_id` FK blocks deleting voided games (MEDIUM, Confidence: 80%)

**Plan/task:** B4-B6 B4.3 (DDL copied verbatim from design I11 step 5).

**Problem:** `winner_team_instance_id BIGINT REFERENCES team_instance(id)` has no ON DELETE action. `GameServiceImpl.deleteGame` (`:431-445`) calls `deleteById`. JPA `CascadeType.REMOVE` on `Game.teamInstances` (`Game.java:98`) issues the `team_instance` DELETEs before the `game` DELETE, so the audit rows (removed only by the DB cascade on `game_id`) still reference the team instances. The statement-level FK check fails. Removing a team participant from a voided (now COMPLETE) game fails the same way.

**Impact:** INTERNAL_ERROR when an owner deletes any game that was ever voided, or removes a team from one. The same latent bug already exists for `game_result.forfeit_winner_team_instance_id` (`V1:1651`).

**Fix:** Use `REFERENCES team_instance(id) ON DELETE SET NULL` in the audit DDL; the JSONB snapshot already keeps the id. Optionally fix the `forfeit_winner_team_instance_id` FK in the same V1 edit. Add `deleteGame_afterVoid_succeeds` to B4.9.

### 7. Anonymous viewers get no memo: every gated resolver costs a fresh Cerbos call plus four attribute queries (MEDIUM, Confidence: 80%)

**Plan/task:** B1-B3 B2.1 ("anonymous `null` principal is replaced by a fresh `SecurityUtil.getAnonymousUser()`, so its memo is per call"). Design I10 gate test ("at most one Cerbos call per distinct league").

**Problem:** On HTTP, anonymous viewers have `@ContextValue principal == null` (`AuthenticationGraphQlInterceptor.java:79-86` puts nothing in the context). Each of `Game.league`, `result`, `outcome`, `Owner`, `calendarFeed` and `members` therefore builds a new anonymous principal. `buildPrincipal` then runs `loadOrgAdminIds`/`loadLeagueRoles`/`loadGroupRoles`/`loadCaptainOfLeagueTeamIds` for user `-1` and makes another Cerbos batch call.

**Impact:** Anonymous traffic, the bulk on public league and game pages, pays roughly 4 DB queries plus 1 Cerbos call per resolver per batch. The design's per-request bound does not hold, and no planned test catches it, because none measures anonymous calls.

**Fix:** In B2.1, short-circuit anonymous principals in `readableLeagueIds`: return the ids of PUBLIC leagues from the already-loaded rows, with no Cerbos call. This mirrors the `league.yaml` read rule, as `LeagueServiceImpl.findByOrganization:274-289` already does. Pin it with a parity test against real Cerbos. Alternatively, have the interceptor put one anonymous principal into the HTTP GraphQL context so the memo works. Add the I10 gate test for an anonymous viewer.

### 8. Resend/revoke typed role errors echo an UNLISTED league's id to the invitee (MEDIUM, Confidence: 75%)

**Plan/task:** B1-B3 B3.5 ("Resend/revoke — load → `invitation:read` → SEND/REVOKE (typed role exception by owner type)"; test `revoke_byInviteeNonAdmin_returnsInsufficientLeagueRole`).

**Problem:** `P:invitation.yaml:17-27` lets the invitee read their own invitation. The invitee therefore passes the read step and receives `InsufficientLeagueRoleError { leagueId: ownerId }` for a league they cannot read. C2 states that `InsufficientLeagueRoleError.leagueId` "is only ever built for callers who can read the league". I5 deliberately hides the owner from invitees until they accept: after B7, `Invitation.owner` is null and `ownerId` is removed.

**Impact:** After B7, revoke and resend are the only way for an invitee to learn the owner id of an UNLISTED league before accepting.

**Fix:** In B3.5, after `invitation:read`, also require `InvitationOwnerReadGate.isReadable(ownerType, ownerId, principal)`. If it is false, return `InvitationNotFoundError`. Change the test to assert `InvitationNotFoundError` for an invitee of an UNLISTED league, and keep `InsufficientLeagueRoleError` for a member of a PUBLIC league.

---

## Low Issues

### 9. B4.7 makes `GameResultAlreadyConfirmedError` unreachable for confirm, and B4.8's dispute order disagrees with `GameResultStateRules.canDispute` (LOW, Confidence: 80%)

**Plan/tasks:** B4-B6 B4.7 and B4.8.

**Problem:** After B4, a confirmed non-forfeit row always sits on a FINALIZED game. B4.7 checks status ("not reportable (incl. FINALIZED)") before the row, so a second confirm returns `GameNotReportableError(FINALIZED)`, never AlreadyConfirmed.

B4.8 rejects only FORFEITED and CANCELLED. An unconfirmed report on an owner-finalized game (O5) can therefore be disputed, and the game then cannot be re-reported until unfinalized. Meanwhile `canDispute`, defined in the same PR, says false for that state. I2 step 4 wants one shared predicate.

**Fix:** In confirm, check the row (absent → NotReported, confirmed → AlreadyConfirmed) before the status. Make B4.8 call `GameResultStateRules.canDispute` directly in B4, not in B6.3.

### 10. Cross-plan path and naming inconsistencies (LOW, Confidence: 90%)

- **SchemaConventionsTest package.** B2.4 creates `T:integration/SchemaConventionsTest.java`. B7-B8 Tasks 1, 3, 4 and 5 and B8 Task 5 reference and run `com.wilton.playground.configuration.graphql.SchemaConventionsTest`. A `--tests` filter that matches nothing fails the Gradle run.
- **LeagueTeamRepositoryTest.** B7 Task 2 creates it as "(new)", but B1.2 already creates it.
- **Two league fixtures.** B1.3 `LeagueTestFixtures` (instance API, "used by every later integration task") and B5.2 `LeagueGameFixture` (static helpers moved out of `LeagueGameResultIntegrationTest`) overlap.
- **Consumed-from table in B4-B6.** It lists `requireReadable(principal, resource)` with two arguments; B3.4 ships three, which B4.12a uses correctly. It also says `isAllowedMany` returns "anonymous → every value false without a Cerbos call". B1.1 does call Cerbos for anonymous, and must, so that PUBLIC leagues are readable.

**Fix:** Use the B2.4 path in every plan. Change B7 Task 2 to "extend". Pick one fixture. Correct the B4-B6 table.

### 11. `readableLeagueIds_dedupesRepeatedIds` cannot fail (LOW, Confidence: 85%)

**Plan/task:** B1-B3 B1.1 (cited as the pin for Review Focus 2).

**Problem:** The parameter is a `Set<Long>`, so `Set` construction removes the duplicates before the method runs.

**Fix:** Pin the real risk: two games in the same league inside one `leagueGameCapabilities` batch (B6.3) produce exactly one `league` resource per league and no `Collectors.toMap` duplicate-key failure.

---

## Summary

| # | Issue | Plan / task | Severity | Confidence | Impact |
|---|---|---|---|---|---|
| 1 | Batch `hasPermission(List)` drops principal attributes; derived roles never match | B1.1 (+ all `isAllowedMany`/batch consumers in B1–B3, B6, B7, B8) | Critical | 92% | Members/admins lose league reads, `viewerIsAdmin`, listings, `viewerCan`; B1 tests fail |
| 2 | Stale principal memo after leave/accept/redeem | B2.1, B2.4, B7 T4 | High | 82% | I3 traversal fix and I5 post-accept routing broken |
| 3 | `updateGame` full-row write reverts `game_status` | B4.2, B4.12, B5.3 | High | 85% | Confirmed result on a non-FINALIZED game; cancelled game revived |
| 4 | Report pushes no `gameEvents` | B6.4 (needs a B4/B6 task) | High | 85% | Live `confirmResult` flip impossible; test hangs |
| 5 | C2 read-first missing for `report`; forfeit/reschedule check league read only; non-league id oracle | B3.4, B4.12a | High | 80% | Existence and leagueId oracles |
| 6 | Audit FK blocks deleting voided games | B4.3 | Medium | 80% | INTERNAL_ERROR on delete/remove team |
| 7 | No memo for anonymous viewers | B2.1 | Medium | 80% | ~4 queries + 1 Cerbos call per resolver on public pages |
| 8 | Revoke/resend leak UNLISTED leagueId to invitee | B3.5 | Medium | 75% | Owner id revealed before accept |
| 9 | Confirm/dispute state-check order | B4.7, B4.8 | Low | 80% | Wrong error type; flag/mutation divergence |
| 10 | Cross-plan path/naming mismatches | B2.4 vs B7/B8; B1.2 vs B7 T2; B1.3 vs B5.2; B4-B6 table | Low | 90% | Gradle filter failures, duplicate fixtures |
| 11 | Vacuous dedupe test | B1.1 | Low | 85% | False sense of coverage |

**Verdict per PR**
- **B1:** ready with fixes. #1 must land in B1.1, or the B1 integration tests cannot pass.
- **B2:** ready with fixes (#1, #2, #7).
- **B3:** ready with fixes (#5a, #8).
- **B5:** ready with fixes (#3 also covers cancel vs `updateGame`).
- **B4:** ready with fixes (#3, #5b/c, #6, #9).
- **B6:** ready with fixes (#1, #4).
- **B6a:** ready.
- **B6b:** ready.
- **B7:** ready with fixes (#1, #2, #10).
- **B8:** ready with fixes (#1 for the UNLISTED reader path; #10 test path).

## Recommended Fixes (Critical and High)

**#1, B1.1, new Step 0.** In `PermissionServiceImpl.hasPermission(PermissionPrincipal, List<PermissionActionsOnResource>)`, after `Principal principal = initPrincipal(permissionPrincipal);`, add:
```java
permissionPrincipal.getAttributes()
        .forEach((key, value) -> principal.withAttribute(key, value.getAttributeValue()));
```
Add a failing-first `AbstractIntegrationTest` case: `readableLeagueIds` returns an UNLISTED league to a member and to a non-member org admin. Add a second case in which a group admin batch-removes participants of a group game.

**#2, B2.1.** Add `void LeaguePrincipalAttributes.invalidate(PlaygroundPrincipal p)`. It removes `ATTR_LEAGUE_ROLES`, `ATTR_GROUP_ROLES`, `ATTR_ORG_ADMIN_IDS`, `ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS`, `ATTR_READABLE_LEAGUES`, `ATTR_DEPARTED_VISIBLE_LEAGUES` and `ATTR_LEAGUE_GAME_CAPABILITIES`. Call it last in:
- `leaveLeague` and `leaveGroup`
- `acceptInvitation` and `redeemInviteLink`
- `removeMember`, `promoteToAdmin` and `demoteFromAdmin` when `userId == principal.id()`

**#3, B4.2.** Annotate `Game` with `@DynamicUpdate`. In `GameServiceImpl.updateGame`, replace `getGameStrict` with `findWithLockById` followed by the existing read check. Add `updateGameVsConfirm_statusNotReverted` to B4.12.

**#4, new task in B4 (before B4.7) or B6.** Add a core method that publishes a `gameEvents` event for result changes; league code must not construct core events. Wire it into `report`, `reportWithScore` and `dispute`. Add SDL, a `GameEvent` switch case and a converter case if a new event type is used. B6.4 then works as written.

**#5, B3.4 and B4.12a.** Extract `requireReadableLeagueGame` into a shared league component that returns `GameNotFoundException` for a missing, non-league or unreadable game (`game:read` with the enriched principal AND `game_result:read`). Apply it in:
- `report` (B3.4)
- `forfeitGame` and `rescheduleGame` (B4.12a), replacing `requireReadable(leagueResource, …)`

---

## Re-review (round 2)

Scope: the tasks changed after round 1, checked against the code and across all three plans. Items fixed correctly are listed once; the new problems the fixes introduced follow, then gaps that still remain.

### Round-1 fixes confirmed

| # | Where | What was checked |
|---|---|---|
| 1 | Hotfix PR #150 (`playground-backend-batchperm`); precondition in all three plans | `initPrincipal` (`PermissionServiceImpl.java:122-129`) now copies attributes, and single, batch and plan calls all go through it. B6.2, B6.3 and B7 tests run the real batch path with derived-role-only fixtures. |
| 2 | B2.1 contract, B2.4 call sites | All listed methods exist (`LeagueMembershipServiceImpl:110,116,123,140`; `GroupMembershipServiceImpl:113,119,125,143`; `OrganizationServiceImpl:201`; `InviteLinkServiceImpl:135`). `attributes()` is a mutable `ConcurrentMap`. The service and the response resolvers share the same principal instance on HTTP and WebSocket. `clear()` runs before commit, which is harmless; resolvers reload in their own read-only transactions after commit. The `sameRequest` tests pin it. |
| 3 | B5.3 (`updateGame` lock + `@DynamicUpdate`) | `grep game.set*` / `gameRepository.save` confirms the plan's writer list is complete: `updateGame`, the lifecycle transitions, cancel, reschedule and forfeit. `Game` has no `@Version` or other column semantics that `@DynamicUpdate` would change; `sport_type updatable=false` is unaffected. Lock-then-`getGameStrict` returns the same managed instance. No side effect found. |
| 4 | B4.8a | `GameEventPublisher` is in `core.service`, which league may use. Event names match in B4.8a, B6.4 and O20. |
| 5 | `LeagueGameReadGate` (B3.4, B4.7–B4.9, B4.12a) | `report` is reordered. Non-league ids map to NotFound. "Lock, then gate" is safe. An `AccessDeniedException` thrown inside the read-only `getGame` marks the transaction rollback-only, but the outer method rethrows `GameNotFoundException`, so there is no `UnexpectedRollbackException`. |
| 6 | B4.3 | `ON DELETE SET NULL` is in place. |
| 8 | B3.5 | Revoke and resend now require owner-readable; test renamed. |
| 9 | B4.7, B4.8 | Confirm checks the row before the status; dispute calls `canDispute`. |
| 10 | All plans | `SchemaConventionsTest` is in `configuration/graphql` everywhere. `AbstractIntegrationTest` is public. `AuthenticationGraphQlInterceptorTest` exists. There is one fixture. The B4–B6 consumed table is corrected. |
| 11 | B1.1 | Replaced. |

**`id -1` safety.** No user row can have id `-1`, because sequences start at 1. `getAnonymousUser()` returns a fresh instance on every call, so the memo is never shared across requests.

**`enterOwnStats`.** Consistent across B6.1 and B6.2 (15 core flags). Delete-on-terminal is the acknowledged decision O19 and is not re-reported.

### R1. The anonymous `-1` context principal turns "Null when unauthenticated" fields into `false` (MEDIUM, Confidence: 90%)

**Plan/task:** B1-B3 B2.1 (interceptor change).

**Problem:** Several existing resolvers treat only `null` as anonymous:
- `FollowController.resolveFollowState:249`, behind `User.viewerFollowsUser` and `userFollowsViewer`, documented "Null when unauthenticated" (`G:user.graphqls:32-40`)
- `FollowRequestController:214`
- `GameController.viewerFollowingUsers:244`
- `GameInvitationController:198,216`
- `OrganizationController.viewerIsAdmin:235`

After B2.1, an anonymous HTTP caller has principal `-1` in the context. These resolvers then run queries for user `-1`, and the two follow booleans return `false` instead of `null`. No existing test pins the anonymous case.

**Impact:** The SDL contract changes silently. The client only partly guards this today: `user-search-result.tsx:23` checks `!== null`, and the AND with `isAuthenticated` masks most of it.

**Fix:** In B2.1, add `SecurityUtil.isAnonymous(PlaygroundPrincipal)` (null or `ANONYMOUS_USER_ID`) and use it in the resolvers above. Add a pin test: anonymous HTTP `user(username){ viewerFollowsUser }` is null.

B7-B8's Global Constraints should also restate the null-or-`-1` rule. B8 Task 3's "anonymous → all null" must test both values; the `publicLeague_anonymous_isNull` test catches a null-only check.

### R2. Root query resolvers still create their own anonymous principal, so the memo is split and B2.1's gate test fails (MEDIUM, Confidence: 80%)

**Plan/task:** B1-B3 B2.1 (`anonymousPage_eachDistinctLeagueCheckedOnce`).

**Problem:** These root resolvers take `@AuthenticationPrincipal`, which is still null for anonymous HTTP, and build a fresh `getAnonymousUser()` each time:
- `LeagueController.league` (`:117-118`)
- `GameController.game` (`:110-113`)
- `GroupController` (`:196, :210`)

Only field resolvers read the `-1` context principal. In the planned document, `l: league(idOrSlug: L1)` and `a: game(g1){ league }` therefore check L1 twice, so there are 3 `league` resource checks, not 2.

**Fix:** Pick one:
- Root resolvers that feed league or group reads take `@ContextValue(required = false) PlaygroundPrincipal` (or fall back to it).
- The B2.1 test document drops the root `league` field.

### R3. The memo-clear list misses some own-role writes (LOW, Confidence: 80%)

**Plan/task:** B1-B3 B2.1 / B2.4.

**Problem:** The callers' role memo is populated by `assertAllowed(CREATE)` before the write in:
- `createGroup` (`GroupServiceImpl:99`); the creator becomes group ADMIN
- `createOrganization` (`OrganizationServiceImpl:74`); the creator becomes org admin

Org-admin self-removal (`OrganizationServiceImpl:185`) is also missing. In the same response, `CreateGroupResponse.group.invitations` / `inviteLinks` (B7 listings) return empty for the new admin.

**Fix:** Add these methods to the B2.4 call-site list.

### R4. Forfeit changes the game status but pushes nothing on `gameEvents` (MEDIUM, Confidence: 85%)

**Plan/tasks:** B4-B6 B4.8a / B4.12a.

**Problem:** `forfeitGame` sets FORFEITED and writes a confirmed row, but publishes only the league `GameForfeitedEvent` (`LeagueScheduleServiceImpl.java:291`). B4.8a covers report, re-report and dispute only. Open game pages keep the old `gameStatus`, `outcome` and `viewerCan` (report, forfeit and reschedule buttons).

**Fix:** In B4.12a, have `forfeitGame` call `gameEventPublisher.publishResultChanged(gameId)`, or a status event. Add `subscriber_receivesEventOnForfeit` to the B4.8a test class.

### R5. Wrong line reference (LOW, Confidence: 95%)

B4-B6 Global Constraints and B4.8a's Files cite `GameEventPublisherImpl.java:249-258`. The file is 59 lines long; `publishAfterCommit` is at `:39-47`.

### Round-2 summary

| # | Issue | Plan / task | Severity | Confidence |
|---|---|---|---|---|
| R1 | `-1` context principal flips "null when unauthenticated" fields | B2.1 | Medium | 90% |
| R2 | Root resolvers bypass the anonymous memo; gate test counts 3 | B2.1 | Medium | 80% |
| R3 | Clear list misses createGroup/createOrganization/org-admin self-removal | B2.4 | Low | 80% |
| R4 | Forfeit pushes no `gameEvents` | B4.8a / B4.12a | Medium | 85% |
| R5 | Wrong `GameEventPublisherImpl` line reference | B4-B6 | Low | 95% |

**Verdict per PR (round 2)**
- **B1:** ready.
- **B2:** ready with fixes (R1, R2, R3).
- **B3:** ready.
- **B5:** ready.
- **B4:** ready with fixes (R4).
- **B6:** ready.
- **B6a:** ready.
- **B6b:** ready.
- **B7:** ready (R3 shows up in the create responses).
- **B8:** ready; make the anonymous check cover both null and `-1`.
