# 0109 Backend B0: Roster Writes Bind to the Caller, Direct Adds Refuse Blocked Accounts — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A plain user can add or remove only themselves on a team or as a singles player (self-join and self-remove bind to the caller); user-initiated adds of someone else refuse accounts that block, or are blocked by, the caller, with a typed `PlayerNotAddableError` (the game's owner was in this check as first written and came out at the whole-branch review; see D7); an unauthorized caller gets today's FORBIDDEN whatever the block state and takes no lock; league scheduling, group materialization and RSVP promotion are unchanged.

**Architecture:**
- **Policy + attribute (Task 1).** The three self rules gain a target check (`target_user_id` on team instances, `participant_user_id` on individual participants, both `has()`-guarded so a missing attribute fails closed). `GameParticipantServiceImpl` sends the target on every `add_user` / `remove_user` check, one Cerbos resource per target in the batch forms. `GameCapabilityServiceImpl` sends the viewer, so `join` and `leave` keep meaning "the viewer may join or leave". All three build their resources through one shared `RosterResources`.
- **Admission (Tasks 3–4).** A new `@Service UserRosterCommands` in `core.service.impl` is the only entry point for the user-initiated add mutations. It authorizes first on unlocked scalar rows (`GameAuthRow`, `TeamRosterRow`), then runs one block query per request, then delegates the write to the unchanged `GameParticipantService` methods, which authorize again under their own locks. System callers keep calling `GameParticipantService`; Spring Modulith keeps them from reaching `core.service.impl`.
- **No lock in the new class, no schema migration.** B0 takes no new lock (design step 3 moves to B2a-2, D2) and changes no table.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring GraphQL, Spring Modulith, Spring Data JPA / Hibernate 7, PostgreSQL 18, Cerbos 0.50, JUnit 5 + Mockito + AssertJ, Testcontainers.

**Spec:**
- `/home/kevinlee/workspace/playground/playground-backend-b0/.claudedoc/0109-log-played-game/design.md`: §10 B0 row; D-L7 "Where admission lives" and steps 1–4 and 7; §7.1 and §7.2 B0 lines; §5 `PlayerNotAddableError`; §9 B0; F7–F11, F26.
- `design-adversarial-review.md` (same folder): M1 and re-review N1.
- `/home/kevinlee/workspace/playground/playground-backend/.superpowers/sdd/archive/a2b3/review-t8.md` §C.
- `plan-B0-review.md` (same folder), answered at the end.
- Line numbers are the worktree at `3ca93075` and client `main` @ `61a882d`; locate code by name if a range has moved.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, all inside the worktree. `W:` = `/home/kevinlee/workspace/playground/playground-web-client/`.

## Global Constraints

- **Worktree and branch.** All work happens in `/home/kevinlee/workspace/playground/playground-backend-b0`, branch `fix/0109-b0-roster-self-binding`, base `3ca93075`. Logs go in `/home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/` (the folder exists).
- **Working directory.** Every command in this plan starts with `cd /home/kevinlee/workspace/playground/playground-backend-b0 &&` and uses absolute paths for bind mounts and logs. A subagent's shell starts in another repository (the web client) and resets between calls. An implementer must never run any command without that `cd` prefix, even one that "obviously" runs from the right place.
- **Cerbos validation** is exactly:
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b0 && docker run --rm -v /home/kevinlee/workspace/playground/playground-backend-b0/cerbos/policies:/policies ghcr.io/cerbos/cerbos:0.50.0 compile /policies > <LOG> 2>&1; echo "exit=$?" >> <LOG>
  ```
  `<LOG>` is the absolute log path the step names. Read the log afterwards. A run counts only if the log:
  - names both suites, `TeamInstanceRosterTargetSuite` and `IndividualParticipantRosterTargetSuite`;
  - reports a non-zero number of tests executed;
  - ends `exit=0` for GREEN, or `exit=4` with the step's named failing cases for RED.
  
  **A compile that reports zero tests, or does not name both suites, is a failed step**, whatever its exit code. Verified by the coordinator on a scratch copy with Cerbos 0.50.0: `compile` runs the `*_test.yaml` suites in the policy folder and exits 4 when one fails, and the policy server ignores the files (it logs "Found 33 executable policies").
- **TDD.** Each task writes its failing tests first and records the RED result. A test that passes before the change is a *guard*: it is labelled `// guard` here, and its passing run is recorded in the task report.
- **Editing.** Source edits use the Edit and Write tools only. No `sed -i`, heredocs, scripts or shell redirection into source files (redirection into the log folder is fine). Never `git stash`.
- **Git.** Stage explicit paths, never `.claudedoc/`. One commit per task (logically grouped, not per step), with `cd /home/kevinlee/workspace/playground/playground-backend-b0 && git add <paths> && git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`. A `git add` or `git commit` the harness denies is reported, not worked around.
- **One backend test run at a time.** Every test command is `flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test …`, run after the `cd` prefix. That path is the real lock shared by this session's agents, not a placeholder.
  - Never re-run a test command outside the lock. Compile, `spotlessApply` and dependency tasks need no lock.
  - Pipe output to `| tee /home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/<name>.log` and read the log; do not re-run to grep.
- **No schema change.** `V1__initial_schema.sql` is untouched; no Flyway file. The PR says "No DB change".
- **Module edges unchanged.** `J:core/package-info.java` already allows `user :: service`; no `package-info.java` changes. `UserRosterCommands` lives in `core.service.impl`, which is outside core's named interfaces, so `ModularityTests` fails the build if `league` ever calls it (F11).
- **Repository names.** Derived query names use `_` at every step into a related object and nowhere else (`RepositoryQueryNamingConventionsTest`). The `@Query` methods B0 adds (`findAuthRowsByIdIn`, `findRosterRowsByIdIn`, `findPairsBetween`) are not derived queries, and none of their names steps into a related object, so the rule asks for no `_` in them.
- **Errors (graphql-best-practice, `G:errors.graphqls:5-13`).**
  - The legacy core mutations keep the top-level FORBIDDEN for a caller who may not act.
  - `PlayerNotAddableError` is a typed union member, and its message gives no reason.
  - Its message, shape and ids are the same whichever way a block runs.
- **Logging.** Never log tokens, keys, URLs, header values, or the identity of blocked or blocking users. B0 adds no log line. The per-target Cerbos resources use synthetic ids without user ids (D9), so the existing debug denial log (`PermissionServiceImpl.java:105-114`) cannot carry them.
- **Backend `CLAUDE.md`.**
  - `@Autowired` constructors; no wildcard imports or inline fully qualified names.
  - Unit tests use `MockitoAnnotations.openMocks(this)` with manual constructor injection, `@Nested` and AssertJ.
  - Controller tests extend `AbstractGraphQlTest`; integration tests extend `AbstractIntegrationTest` (real Cerbos, data created through mutations).
- **PR description** never links `.claudedoc` files and ends with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Nothing is deployed: "deployed" means merged to `main` and pulled locally.

## Review Focus

1. **A singles batch where a later account fails** (an unknown user id). Expected: nothing saved; today the earlier players stay added (R6). Test: `owner_addGameParticipants_individuals_withAnUnknownUser_savesNothing` (Task 3).
2. **A non-manager batch that mixes themselves with someone else.** Expected: FORBIDDEN, and the caller is not added either. Tests: `stranger_batchAddsSelfAndAnother_individuals_isForbidden_selfNotAdded` (Task 3) and `stranger_addUsersSelfAndAnother_isForbidden_nothingAdded` (Task 1).
3. **A roster replacement that keeps someone already on the team who has since blocked the owner.** Expected: allowed, because only newly added accounts are checked (D7). Test: `owner_replacesRoster_keepingAMemberWhoLaterBlockedTheOwner_succeeds` (Task 4).
4. **Two added accounts who block each other, neither of them the caller or the owner.** Expected: allowed. Tests: `blockedAmong_ignoresABlockBetweenTwoUsers` (Task 2) and `owner_addsTwoAccountsWhoBlockEachOther_succeeds` (Task 4).
5. **An archived league game, where an admin adds a blocked account.** Expected: `PlayerNotAddableError`, because the block step runs before the delegated read-only gate (D8). An unblocked account gets `GameReadOnlyError`, as today. Test: `archivedParent_blockedAccount_refusedBeforeTheReadOnlyGate` (Task 4, unit).

---

## Findings (what the code does today)

| # | Path | Today | Evidence |
|---|---|---|---|
| R1 | `team-instance:add_user` self-join | Any `user` on a PUBLIC non-FINALIZED game; any accepted invitee on PROTECTED/PRIVATE. No rule reads the added account, and the resource carries none. | `P:team_instance.yaml:45-69`; `J:common/security/ResourceAttributeEnrichers.java:236-260`; `J:core/service/impl/GameParticipantServiceImpl.java:1025-1046` |
| R2 | `individual-participant:create` self-join | The same two rules. The service sends `participant_user_id` = the added user (`:205`), but the rules never compare it with the caller. | `P:individual_participant.yaml:33-57`; `GameParticipantServiceImpl.java:186-211` |
| R3 | `team-instance:remove_user` self rule | Any `user` in `team_member_ids` (the whole roster), status not FINALIZED. The removed account is never compared with the caller. | `P:team_instance.yaml:78-89`; `GameParticipantServiceImpl.java:936-966, 985-1008` |
| R4 | Livestream on remove | `endLivestreamByUserAndGame(userId, gameId)` runs after every authorized remove, even for an account that was not on the team. With R3, any team member can end any user's livestream on the game. | `GameParticipantServiceImpl.java:942, 962`; review-t8 §C |
| R5 | Batch forms | `addUsersToTeamInstance` and `removeUsersFromTeamInstance` run one check for the whole set. An empty `userIds` passes the PUBLIC self rule, then fails with `IllegalArgumentException` (BAD_REQUEST). | `GameParticipantServiceImpl.java:907-910, 974-977` |
| R6 | `addGameParticipants(individuals)` | The **controller** loops `createIndividualParticipant`, one transaction per user. A failure on a later user leaves the earlier ones committed. The DTO's `userIds` is a `Set<Long>` (`@NotEmpty`), so repeats are already dropped by binding. | `J:core/controller/GameParticipantController.java:214-228`; `J:core/controller/dto/AddIndividualParticipantsInputGraphQLDto.java` |
| R7 | Check order, individual add | Game exists → participation type → user exists → Cerbos → read-only. So a caller who may not add learns `InvalidParticipantTypeError` or `UserNotFoundError` first. | `GameParticipantServiceImpl.java:188-206` |
| R8 | Locks before authorization | `lockTeamInstanceForRosterAction` takes the parent share lock and `team_instance FOR NO KEY UPDATE`, then checks Cerbos. `updateTeamInstance(s)` lock the game first. An unauthorized caller therefore takes, and waits on, row locks today (`lock_timeout` 10 s, `src/main/resources/application.yaml:12`). | `GameParticipantServiceImpl.java:985-1006, 394-412, 450-454` |
| R9 | No read check | None of the add mutations runs `game:read`. A stranger on a PRIVATE game gets FORBIDDEN, not `GameNotFoundError`. | controller `:155-355`; service as above |
| R10 | Unauthorized answer | `AccessDeniedException` becomes a top-level error with `classification = FORBIDDEN` and the fixed client message "You do not have permission to access this resource.", and the data field is null. The exception's own text is logged at WARN only, never sent to the client: `"User cannot <ACTION> on <kind>"`, or for the batch team update `"User cannot update all requested team instances. Batch operations require authorization for every item."`. | `J:configuration/api/exception/GraphQLExceptionAdvice.java:41-50`; `J:common/security/SecurityUtil.java:244-256, 305-325`; `GameParticipantServiceImpl.java:464-475` |
| R11 | Blocks on direct add | None: no add path reads `user_block`. Invitations check only sender ↔ invitee (`UserBlockedError`). | F9; `J:core/service/impl/GameInvitationServiceImpl.java:177, 320-324` |
| R12 | Block storage | `user_block(blocker_id, blocked_id)`. `user_block_blocker_blocked_ux (blocker_id, blocked_id)` is unique; `user_block_blocked_id_idx (blocked_id)` also exists. `blocker` and `blocked` are `FetchType.EAGER` relations. `FollowService.isEitherUserBlocked` checks one pair. | V1 `:312-326`; `J:user/domain/UserBlock.java:25-33`; `J:user/repository/UserBlockRepository.java:11-25`; `J:user/service/impl/FollowServiceImpl.java:331-334` |
| R13 | System callers | None goes through the controller. | |
|  | ↳ league scheduler | Calls `createTeamInstance` as the scheduling admin, who owns the game. | `J:league/competition/service/impl/LeagueScheduleServiceImpl.java:378-386` |
|  | ↳ materialization | Calls `createIndividualParticipant` as the materializer, who has just become the owner. | `J:league/casual/service/impl/GameFromSeriesServiceImpl.java:166-184` |
|  | ↳ promotion | Calls it as `SecurityUtil.getSystemUser()`. | `J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java:461-477` |
|  | ↳ RSVP withdrawal | Calls `removeUserFromTeamInstance(team, row.userId, actor)` and `deleteIndividualParticipant`, always with the caller removing **themselves**. | `OccurrenceRsvpServiceImpl.java:430-495` |
| R14 | Capability flags | `join` (team) is `add_user` on a resource with an empty roster; `leave` (team) is `remove_user` on a resource whose roster is `[viewer]`. Neither carries a target, so after R1/R3 both would turn false for plain players unless the viewer is sent as the target. The individual resource already sends `participant_user_id = viewer`. | `J:core/service/impl/GameCapabilityServiceImpl.java:225-283, 377-382` |
| R15 | Cerbos tests | No `*_test.yaml` anywhere. CI runs `cerbos compile /policies` (0.50.0), which also runs any test suites. Integration tests mount `cerbos/policies` into a real Cerbos. | `.github/workflows/ci.yaml:28-33`; `T:integration/AbstractIntegrationTest.java:71-80` |
| R16 | Client | No client flow adds another account or lets a non-manager remove one. | `W:src/app/[locale]/game/participant-actions.ts` |
|  | ↳ join | Adds the viewer. | `W:src/components/game/team-card.tsx:85-88`; `individual-participant-list.tsx:63-66` |
|  | ↳ "Add team" | Sends no `userIds`. | `add-team-form.tsx:45-51` |
|  | ↳ `updateTeamParticipant` | Has no caller. | |
|  | ↳ remove a teammate | Offered only when `canManageParticipants`. | `team-card.tsx` (`isEditor={canManageParticipants}`) |
| R17 | Existing tests | No integration test has a non-manager add or remove someone else (all such calls are owner, editor, group admin or self). | test scan of `T:integration/` |
| R18 | Lazy proxy | `GameOwnershipResolver.resolve` loads `GameMember` with its user; `GameMember.game` is LAZY, so the read leaves an uninitialized `Game` proxy in the persistence context. A later `findWithLockById` initializes it from the locked row, so it is harmless (see K3). | `J:core/service/GameOwnershipResolver.java:25-38`; `J:core/domain/GameMember.java:37-39` |

**Where the design is wrong or incomplete for B0** (the code wins):
- **D-L7 step 2 "the read check".** No read check exists on these mutations (R9). B0 does not add one, because it would change today's FORBIDDEN into not-found on PRIVATE games, and "today's answer" is the contract. A read step for these mutations is Later.
- **D-L7 step 1 takes the parent share lock before authorizing.** B0's admission class takes no lock at all. The delegated methods take their own locks as today (D2).
- **§10 B0 lists "standalone lock".** Deferred to B2a-2, the first PR with a check that needs it (D2).
- **§7.2 adds `game_recorded` to `individualParticipantContext`.** That is B2a-1, not B0.
- **D-L7 lists guest mutations as callers.** Guests are not accounts and B0 has no check for them, so they stay direct until B2a-2 (D5).
- **D-L7 step 4 says "one `blockedAmong` query".** That holds per request, a batch update spanning several games included (D7).
- **Not in the design:** R6 (the non-atomic individual batch, which B0 makes all-or-nothing, D6), R4 (livestreams), R5 (an empty batch passing the self rule), and R7 (B0 moves authorization ahead of the type and user checks).

## Decisions

**D1. Admission authorizes on scalar rows and never loads a `Game` itself.**
- **Rows.** `GameRepository.findAuthRowsByIdIn` returns the projection `GameAuthRow(id, gameStatus, visibility, leagueId, groupId)`. `TeamInstanceRepository.findRosterRowsByIdIn` returns `TeamRosterRow(teamInstanceId, gameId, userId)` from a left join, so an empty team gives one row with a null user. Ownership and invitees come from the existing resolvers (`GameOwnershipResolver.java:25-38`, `GameInviteeResolver.java:23-29`).
- **Proxy.** The resolvers leave at most an uninitialized `Game` proxy (R18), which is harmless.
- **Why.** `updateTeamInstance(s)` take `findWithLockById` first so that the Cerbos status check reads a current, locked row (`GameParticipantServiceImpl.java:392-401, 447-454`).
  - If admission had already loaded the `Game` entity, that lock would return the stale managed instance, and the serialization against confirm would silently break.
  - B2a-2's standalone lock needs the same guarantee.
- **Shared attributes.** Admission, the service and the capability service build their team-instance and individual-participant resources through one package-private `RosterResources`. It works over `GameAuthScope(gameId, status, visibility, leagueId, groupId)`, made from a `Game` (Task 1) or a `GameAuthRow` (Task 3).
  - The scope's fields are in the same order as `GameAuthRow`'s, so the two mappings read identically.
  - A unit test pins both factories with different league and group values.
- **Rejected:**
  - Loading the `Game`: the stale-lock problem above.
  - A callback from inside `GameParticipantServiceImpl` after its own check (N1's second option). It would put admission into the method system callers use, so every system caller would pass a no-op callback, and M1's guarantee would become a convention instead of a module boundary.

**D2. No standalone game lock in B0.**
- **Why not.** B0's only new check is the block query, and a game-row lock cannot protect it: blocks are written without touching `game`. A lock now would make every self-join and add serialize on the game row, and it would change the add paths' lock order (game before team_instance) with no test needing it.
- **When.** B2a-2 introduces the lock together with the duplicate and self-removal checks it protects, and updates the lock-order note on `findWithLockById`.
- **Shape for later.** Every public method of `UserRosterCommands` is "resolve rows → authorize → `admit(…)` → delegate". B2a-2 inserts `lockStandalone(...)` between authorize and admit, and extends `admit` with steps 5, 6 and 8. B2a-2 also decides where the parent share lock goes; it may follow authorization.
- **Rejected:** taking the lock now, as the design's step 3 says. It costs contention and a lock-order change for nothing that B0 checks.

**D3. Batch refusals: one `PlayerNotAddableError` listing every refused id, ascending by numeric id; nothing is saved.** Each admission method is one transaction (`@Transactional`) that checks every account before delegating. *Rejected:* one error per account, or saving the addable ones. A union member carries one error, and a partial save is what made R6 a problem.

**D4. "Today's answer" for an unauthorized caller is R10's top-level FORBIDDEN.**
- Admission throws `AccessDeniedException` with the same internal text the delegated method would have thrown, so the WARN log reads as today. The client never sees that text, only the fixed FORBIDDEN message.
- The same-answer test therefore compares `classification`, the client message and the null data field between a blocked and an unblocked target.
- *Accepted changes for callers who may not make the add,* all of which disclose less than before:
  - adding someone else to a game of the wrong participation type, or adding an unknown user id (individual or team), now answers FORBIDDEN instead of `InvalidParticipantTypeError` / `UserNotFoundError` (R7);
  - `addUsersToTeamInstance` with an empty list now answers FORBIDDEN instead of BAD_REQUEST (R5).
- Managers' answers are unchanged.

**D5. What goes through `UserRosterCommands` in B0.**
- **Routed:** `addGameParticipant` (both arms), `addGameParticipants` (both arms), `updateGameParticipant` / `updateGameParticipants` (team arm), `addUserToTeamInstance`, `addUsersToTeamInstance`.
- **Team updates:** pre-authorized and block-checked only when some request in the batch carries `userIds` (`ArgumentValue.isPresent()`) **and** at least one of the batch's teams exists. Otherwise the update is delegated untouched, so today's answers hold: score saves cost no extra Cerbos call, and an update whose teams are all unknown still returns an empty response (M2).
- **Left direct:** individual updates (score only), guest adds and all removes.
- **Rejected:** routing guests now. No B0 check applies to them; B2a-2 adds `DUPLICATE_PLAYER` for guests and routes them then.

**D6. `addGameParticipants(individuals)` becomes atomic.**
- Admission runs the loop inside its own transaction, over the DTO's `Set<Long>` in its bound order. Repeats are already dropped by the binding (R6), so admission does no de-duplication of its own.
- **Lock cost:** each delegated `createIndividualParticipant` takes the parent share lock and makes one Cerbos call. On a league or group game, the share lock is therefore held across N + 1 Cerbos calls, so an archive of that parent waits longer. Accepted.
- **Rejected:** keeping the controller loop, which cannot be all-or-nothing.

**D7. Which accounts are checked, and against whom.**
- **Accounts added by someone else** are the requested ids minus the caller:
  - `create` (team or individual): as is;
  - `add_user`: minus the team's current roster (the add is idempotent; `J:core/service/GameParticipantService.java:143-155`);
  - roster replacement: the new set minus that team's current roster.
- **Checked against the caller only** (changed by the whole-branch review, C1). The first version also checked the game's owner. That let anyone read another person's block relationships: `transferGameOwnership` needs no consent and leaves the old owner as an editor, so a caller could create a game, hand it to a victim, and probe 100 ids per request. A caller can already learn their own blocks through invitations, so checking the caller alone discloses nothing new.
  - **Cost:** an editor or admin can add an account the owner has blocked. Putting the owner back is a small change once ownership transfer and editorship need the target's consent, which is a product decision.
- **One query per request.** There is one `followService.blockedAmong(accounts, {caller})` call over every newly added account in the request, and no call when there are none.
- **Every game.** League and group games are checked too, because these paths are user-initiated (design §7.1).
- **Source of the roster:** the unlocked `TeamRosterRow` read; see K6.

**D8. Step order inside a routed mutation.**
- The order is: resolve rows (not-found answers as today) → authorize (FORBIDDEN) → block (`PlayerNotAddableError`) → delegate. The delegate runs its own checks: type, user exists, Cerbos again on its locked state, the read-only gate, then the write.
- So an authorized caller adding a blocked account to a read-only game gets `PlayerNotAddableError` (Review Focus 5). Only callers who may make the add can see it.
- **Rejected:** duplicating the read-only gate in admission. That would need the parent lock before authorizing, which D2 and N1 avoid.

**D9. Per-target Cerbos resources live in one helper.**
- **`RosterResources.RosterCheck(Long entityId, ResourceAttributeEnricher enricher)`.** `teamInstancePerTarget(...)` and `individualPerUser(...)` turn a target collection into checks:
  - an empty or null team target collection gives one check **without** a target (fail closed: managers pass, self rules do not);
  - `individualPerUser` gives one check per user.
- **`assertAllPermitted(...)`** sends the checks:
  - exactly one check uses the single-resource overload, with `entityId` as the resource id (absent when null), as today;
  - more than one uses the batch overload, with synthetic ids `(entityId == null ? "new" : entityId) + "#" + index`, so no user id reaches a log line and the ids are unique;
  - an empty list is an `IllegalArgumentException` (callers never pass one; M2's case delegates first);
  - a false or missing batch entry is a denial.
- **Ids per caller:**
  - per-target team checks: the team id;
  - multi-team `updateTeamInstances` checks: each team's own id;
  - individual checks: null.
- **Chunking:** `PermissionServiceImpl` already chunks at 50 resources (`:32-33, 83-86`).
- **Rejected:** a `removed_user_ids` list attribute with "`principal.id` is its only member". CEL set equality is awkward, and the per-target form matches `statisticContext`'s existing `target_user_id` (`ResourceAttributeEnrichers.java:433-454`).

**D10. CEL uses `has()` before comparing.** For example `has(request.resource.attr.target_user_id) && request.resource.attr.target_user_id == request.principal.id`, and the same for `participant_user_id`. A missing attribute then fails closed by the expression itself, not only because Cerbos treats an evaluation error as false.

**D11. B0 adds Cerbos policy test suites** (`P:team_instance_test.yaml`, `P:individual_participant_test.yaml`). The CI's existing `cerbos compile` runs them, and the policy server ignores them (verified, see Global Constraints). Review-t8 §C asked for a "member removes teammate → deny" policy test.

**D12. Removal paths keep "lock, then authorize".** N1 is about adds, which is where a block (and, from B2a-2, a self-removal) could leak. Removes have no admission check. B2a-2 restructures every removal path anyway (lock before load, DB-N5). B0 changes only their target binding.

**D13. Names.**
- `public class PlayerNotAddableException extends RuntimeException`, in `J:core/exception/` next to `AlreadyParticipantException` (also a plain `RuntimeException`, so no `IllegalArgumentException` catch can swallow it).
  - Constructor `(Collection<Long> userIds)` stores the ids sorted ascending as an unmodifiable `List<Long>`.
  - `getUserIds()` returns that list.
  - The message is `"These accounts can't be added to this game."`.
- `public record PlayerNotAddableError(String message, List<Long> userIds) {}` in `J:core/controller/dto/error/`.

## Conflict table

| Pair / task | Shared file or interface | Producer → consumer | Agreement |
|---|---|---|---|
| T1 → T3 | `RosterResources` (with `RosterCheck`), `GameAuthScope` (`J:core/service/impl/`) | T1 creates both with `GameAuthScope.of(Game)`; T3 adds `GameAuthScope.of(GameAuthRow)` and calls `teamInstancePerTarget`, `teamInstance`, `individualPerUser`, `assertAllPermitted` | T3 must not change T1's signatures |
| T1 → T3 | `ResourceAttributeEnrichers.teamInstanceContext(..., Long targetUserId)` | T1 adds the trailing parameter; T3 reaches it only through `RosterResources` | none direct |
| T1 ↔ T3 ↔ T4 | `G:schema.graphqls` mutation docs | T1 adds the "only themselves" sentences; T3 adds "All or nothing" to `addGameParticipants`; T4 adds the `PlayerNotAddableError` sentences | each task appends its own sentences, in the order shown in §"GraphQL schema diff" |
| T2 → T4 | `FollowService.blockedAmong(Collection<Long>, Collection<Long>): Set<Long>` | T2 defines it; T4 injects `FollowService` into `UserRosterCommands` | T4's unit tests mock exactly this signature |
| T3 → T4 | `UserRosterCommands`, `UserRosterCommandsTest`, `DirectAddAdmissionIntegrationTest`, `GameParticipantController`, `GameParticipantControllerGraphQlTest` | T3 builds the class with the `admit` slot empty and routes the controller; T4 fills `admit`, adds the constructor parameter and the controller catches | T4 updates T3's test setUp for the new constructor argument |
| T4 → T5 | none in code | T5's guards assume T4's `admit` exists and lives only in `UserRosterCommands` | T6 scope grep pins it |
| T1 | policy YAML, policy test suites, enrichers, `RosterResources`, `GameAuthScope`, service, capability service, their tests, `RosterTargetBindingIntegrationTest` | — | every cell of the suites matches the YAML diff; the unit and integration tests expect exactly the targets the service and capability service send |
| T2 | `UserBlockRepository` (+ `UserBlockPairRow`), `FollowService(Impl)`, their tests | — | the repository test calls the `@Query` method with the same parameter names; the service test's mapping matches the "either direction" contract |
| T3 | admission class, two projections and queries, controller routing, their tests | — | the unit tests' internal denial texts equal R10's; the integration lock tests' RED matches R8 |
| T4 | exception, error record, SDL unions and errors, admission `admit`, controller catches, their tests | — | the controller tests assert the record's two fields; `SchemaConventionsTest` asserts the six unions exactly |
| T5 | two test files | — | guards pass at RED by construction (stated) |

## File map

**Create (main):**
- `J:core/service/impl/{UserRosterCommands,RosterResources,GameAuthScope}.java`
- `J:core/repository/{GameAuthRow,TeamRosterRow}.java`
- `J:user/repository/UserBlockPairRow.java`
- `J:core/exception/PlayerNotAddableException.java`
- `J:core/controller/dto/error/PlayerNotAddableError.java`
- `P:team_instance_test.yaml`, `P:individual_participant_test.yaml`

**Modify (main):**
- `P:team_instance.yaml`, `P:individual_participant.yaml`
- `J:common/security/ResourceAttributeEnrichers.java`
- `J:core/service/impl/{GameParticipantServiceImpl,GameCapabilityServiceImpl}.java`
- `J:core/repository/{GameRepository,TeamInstanceRepository}.java`
- `J:core/controller/GameParticipantController.java`
- `J:core/controller/dto/`: the eleven add, update and remove input DTOs that carry account ids or teams (`@Size` limits and `@Valid`; added by the task reviews)
- `J:user/repository/UserBlockRepository.java`, `J:user/service/FollowService.java`, `J:user/service/impl/FollowServiceImpl.java`
- `G:errors.graphqls`, `G:game.graphqls`, `G:schema.graphqls`

**Create (test):**
- `T:core/service/impl/{UserRosterCommandsTest,GameAuthScopeTest}.java`
- `T:user/repository/UserBlockRepositoryTest.java`
- `T:integration/{RosterTargetBindingIntegrationTest,DirectAddAdmissionIntegrationTest,LeagueScheduleBlockIntegrationTest}.java`

**Modify (test):**
- `T:common/security/ResourceAttributeEnrichersTest.java`
- `T:core/service/impl/{GameParticipantServiceImplTest,GameCapabilityServiceImplTest}.java`
- `T:core/controller/GameParticipantControllerGraphQlTest.java`
- `T:core/repository/{GameRepositoryTest,TeamInstanceRepositoryTest}.java`
- `T:user/service/impl/FollowServiceImplTest.java`
- `T:configuration/graphql/SchemaConventionsTest.java`
- `T:integration/OccurrenceRsvpIntegrationTest.java`

---

### Task 1: Self-join and self-remove bind to the caller

**Seat:** design. Load `cerbos-patterns`, `springboot-test-driven-development`, `graphql-best-practice`.

**Files:**
- **Policies.**
  - Modify `P:team_instance.yaml:45-56, 58-69, 78-89` and `P:individual_participant.yaml:33-44, 46-57`.
  - Create `P:team_instance_test.yaml` and `P:individual_participant_test.yaml`.
- **`J:common/security/ResourceAttributeEnrichers.java:222-260`.** `teamInstanceContext` gains a trailing `Long targetUserId`, put under `TARGET_USER_ID` only when non-null. Its Javadoc names it "the account being added or removed, or null".
- **Create `J:core/service/impl/GameAuthScope.java` and `J:core/service/impl/RosterResources.java`.**
- **`J:core/service/impl/GameParticipantServiceImpl.java`:**
  - `teamInstanceEnricher` (`:1025-1046`) and `individualParticipantEnricher` (`:1060-1076`) delegate to `RosterResources` with `GameAuthScope.of(game)`.
  - `teamInstanceEnricher` gains `Long targetUserId`, null at the create/update/delete call sites (`:338, 374, 412, 470-474, 799, 830-834`).
  - `lockTeamInstanceForRosterAction` (`:984-1008`) gains `Collection<Long> targetUserIds` and calls `RosterResources.assertAllPermitted(…, RosterResources.teamInstancePerTarget(…), "User cannot " + action + " on " + TEAM_INSTANCE_RESOURCE_NAME)`.
  - Its callers pass `List.of(userId)` (`:885, 938`), `SetUtils.emptyIfNull(userIds)` (`:909`) and `userIds` (`:957`).
- **`J:core/service/impl/GameCapabilityServiceImpl.java:225-283`.** Build the two team resources with `RosterResources.teamInstance(GameAuthScope.of(game), ownership, invitees, List.of(), viewerId)` and `(…, List.of(viewerId), viewerId)`, and the individual resource with `RosterResources.individualParticipant(GameAuthScope.of(game), ownership, invitees, viewerId)`. The synthetic resource ids are unchanged.
- **`G:schema.graphqls:343-401`:** the doc sentences marked T1 in §"GraphQL schema diff".
- **Test:** `ResourceAttributeEnrichersTest`, `GameAuthScopeTest` (create), `GameParticipantServiceImplTest`, `GameCapabilityServiceImplTest`, `T:integration/RosterTargetBindingIntegrationTest.java` (create).

**Interfaces:**
- Produces `record GameAuthScope(Long gameId, GameStatus status, GameVisibility visibility, Long leagueId, Long groupId)`, package-private, with `static GameAuthScope of(Game game)`. The field order matches `GameAuthRow`.
- Produces `final class RosterResources` (package-private, private constructor), with:
  - `record RosterCheck(Long entityId, ResourceAttributeEnricher enricher)` (nested, package-private);
  - `static ResourceAttributeEnricher teamInstance(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, List<Long> rosterUserIds, Long targetUserId)`, which is `withGameScope(teamInstanceContext(...), scope.groupId(), scope.leagueId())`;
  - `static List<RosterCheck> teamInstancePerTarget(Long teamInstanceId, GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, List<Long> rosterUserIds, Collection<Long> targetUserIds)`: null or empty targets give one check with a null target;
  - `static ResourceAttributeEnricher individualParticipant(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, Long participantUserId)`;
  - `static List<RosterCheck> individualPerUser(GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, Collection<Long> userIds)`: one check per id, with entityId null;
  - `static void assertAllPermitted(PermissionService permissionService, PermissionPrincipal principal, String kind, PlaygroundResourceAction action, List<RosterCheck> checks, String denyMessage)`: D9.
- `GameParticipantService` signatures are unchanged.

**Policy YAML (exact).**

In `P:team_instance.yaml`, the PUBLIC self-join rule and the accepted-invitee rule each gain a third `all.of` item:
```yaml
              - expr: has(request.resource.attr.target_user_id) && request.resource.attr.target_user_id == request.principal.id
```
- Their comments become `# Any user can add themselves to a team on a PUBLIC game when not finalized` and `# Accepted invitees can add themselves to a team on PROTECTED and PRIVATE games when not finalized`.
- The self-remove rule (`:78-89`) gains the same line after `principal.id in team_member_ids`, with the comment `# Team members can remove themselves (never a teammate) when not finalized`.

In `P:individual_participant.yaml`, both `create` self-join rules gain:
```yaml
              - expr: has(request.resource.attr.participant_user_id) && request.resource.attr.participant_user_id == request.principal.id
```
Their comments say "add themselves". No other rule changes.

**Policy test suites.**

*Format:*
- The suite names are `TeamInstanceRosterTargetSuite` and `IndividualParticipantRosterTargetSuite`.
- Principals and resources are suite-level fixtures. Write every resource's attributes out in full, with no YAML anchors.
- **One test per (resource, action).** Its input lists every principal of the suite's principal row below, and its `expected` lists every one of those principals with that action.

*Principals:*
- `owner` "1", `editor` "2", `member` "5", `invitee` "7", `stranger` "9", all roles `[user]`;
- `leagueAdmin` "3", roles `[user]`, `attr: { leagueAdminIds: ["40"] }`;
- `system` "0", roles `[system]`.

The individual suite uses every principal except `member`.

*Common resource attributes:* `game_owner_id: "1"`, `game_editor_ids: ["2"]`, `game_pending_invitee_ids: []`, `game_accepted_invitee_ids: ["7"]`, `game_status: SCHEDULED` unless stated. Team resources add `team_member_ids: ["5", "6"]`.

*Reading the tables:*
- A = `EFFECT_ALLOW`, D = `EFFECT_DENY`.
- **†** marks a cell whose effect differs from today's policy. These cells are the RED cases; every unmarked cell passes today and is a guard.
- A row whose cells are all unmarked is a guard row.
- **n/a** means the principal is not in that suite.

Team suite (`kind: team-instance`):

| Test (resource: visibility, target; action) | owner | editor | leagueAdmin | member | invitee | stranger | system |
|---|---|---|---|---|---|---|---|
| `pubSelf9`: PUBLIC, "9"; `add_user` | A | A | D† | D† | D† | A | A |
| `pubOther6`: PUBLIC, "6"; `add_user` | A | A | D† | D† | D† | D† | A |
| `pubNoTarget`: PUBLIC, none; `add_user` | A | A | D† | D† | D† | D† | A |
| `pubFinalSelf9`: PUBLIC, FINALIZED, "9"; `add_user` (guard row) | A | A | D | D | D | D | A |
| `privSelf7`: PRIVATE, "7"; `add_user` (guard row) | A | A | D | D | A | D | A |
| `privOther6`: PRIVATE, "6"; `add_user` | A | A | D | D | D† | D | A |
| `protOther6`: PROTECTED, "6"; `add_user` | A | A | D | D | D† | D | A |
| `leagueOther6`: PUBLIC, "6", `game_league_id: "40"`; `add_user` | A | A | A | D† | D† | D† | A |
| `pubOther6`; `remove_user` | A | A | D | D† | D | D | A |
| `pubNoTarget`; `remove_user` | A | A | D | D† | D | D | A |
| `pubSelf5`: PUBLIC, "5"; `remove_user` (guard row) | A | A | D | A | D | D | A |
| `leagueOther6`; `remove_user` | A | A | A | D† | D | D | A |

Not applicable in the team suite:
- `remove_user` on `pubSelf9`, `pubFinalSelf9`, `privSelf7`, `privOther6` and `protOther6`: the remove rules read neither visibility nor invitations, and the four `remove_user` rows already cover every branch (target equals caller, target is someone else, target missing, admin scope).
- `create`, `update`, `delete`: unchanged by B0.

Individual suite (`kind: individual-participant`):

| Test (resource: visibility, `participant_user_id`; action) | owner | editor | leagueAdmin | member | invitee | stranger | system |
|---|---|---|---|---|---|---|---|
| `pubSelf9`: PUBLIC, "9"; `create` | A | A | D† | n/a | D† | A | A |
| `pubOther6`: PUBLIC, "6"; `create` | A | A | D† | n/a | D† | D† | A |
| `pubNoUser`: PUBLIC, none; `create` | A | A | D† | n/a | D† | D† | A |
| `privSelf7`: PRIVATE, "7"; `create` (guard row) | A | A | D | n/a | A | D | A |
| `privOther6`: PRIVATE, "6"; `create` | A | A | D | n/a | D† | D | A |
| `protOther6`: PROTECTED, "6"; `create` | A | A | D | n/a | D† | D | A |
| `pubSelf9`; `delete` (guard row) | A | A | D | n/a | D | A | A |
| `pubOther6`; `delete` (guard row) | A | A | D | n/a | D | D | A |
| `pubNoUser`; `delete` (guard row) | A | A | D | n/a | D | D | A |

Not applicable in the individual suite:
- `delete` on the PRIVATE and PROTECTED resources: delete reads no visibility.
- `update`: unchanged.
- A league-scoped individual resource: the admin rule is unchanged, and the team suite's `leagueOther6` covers the derived role.

- [ ] **Step 1: Write the failing tests.**

```java
// ResourceAttributeEnrichersTest: existing calls at :164 and :181 pass null as the new last argument (sizes stay 7 and 6)
@Test void teamInstanceContext_includesTargetUserIdWhenGiven() { /* 8 keys; target_user_id == "42" */ }

// GameAuthScopeTest (create)
@Test void ofGame_mapsEveryFieldToItsOwnAccessor() { /* Game id 10, COMPLETE, PRIVATE, leagueId 40, groupId 50 → each accessor */ }

// GameParticipantServiceImplTest, @Nested AddUserToTeamInstance
@Test void authorizationCheck_carriesTheAddedUserAsTarget() {
  // extend :2203 authorizationCheck_passesAddUserAction: captured single resource has target_user_id "20" and team_member_ids = roster
}
// @Nested AddUsersToTeamInstance (switch :2290, :2302 to stubBatchPermissionAllowed / stubBatchPermissionDenied)
@Test void checksOneResourcePerTarget_withTheSameRoster() { /* batch of 2; targets {"20","21"}; ids "<team>#0","<team>#1" */ }
@Test void oneTargetDenied_throwsAccessDenied_insertsNothing() { /* never addUsersToTeamInstance(Uncapped) */ }
@Test void emptyInput_checksOneResourceWithoutTarget_thenThrowsIllegalArgument() {
  // guard (no target exists anywhere today); keeps :2314's order: locks → single check without target_user_id → IAE
}
// @Nested RemoveUserFromTeamInstance
@Test void authorizationCheck_carriesTheRemovedUserAsTarget() { }
@Test void denied_endsNoLivestream() { /* guard; verifyNoInteractions(gameMediaService); removeUserFromTeamInstance never */ }
// @Nested RemoveUsersFromTeamInstance (switch :2398, :2409 to batch stubs)
@Test void checksOneResourcePerTarget() { }
@Test void oneTargetDenied_removesNothing_endsNoLivestream() { }
// @Nested CreateTeamInstance
@Test void authorizationCheck_carriesNoTarget() { /* guard: the create check has no target_user_id */ }

// GameCapabilityServiceImplTest
// :441 join_teamGame_usesTeamInstanceAddUserWithEmptyRoster: also assert target_user_id == VIEWER_ID
// :733 Leave.leave_teamGame_…: also assert the ":self" resource's target_user_id == VIEWER_ID
```

```java
// RosterTargetBindingIntegrationTest (real Cerbos). Games are created through createGame with the visibility in the
// test name; PRIVATE/PROTECTED invitees via sendGameInvitation + acceptGameInvitation (GameInvitationIntegrationTest
// :589-604 recipe); editors via addGameEditor. "isForbidden" = errors[*].extensions.classification contains
// "FORBIDDEN" and the data field is null; every refusal also re-reads the roster / participants and asserts no change.
@Nested class TeamAdds {             // basketball 5v5, one empty team made by the owner
  @Test void stranger_addsSelf_publicGame_succeeds() { }                         // guard
  @Test void stranger_addsAnotherAccount_publicGame_isForbidden() { }
  @Test void stranger_addUsersSelfAndAnother_isForbidden_nothingAdded() { }
  @Test void stranger_addUsersWithEmptyList_isForbidden() { }                     // was BAD_REQUEST (R5)
  @Test void acceptedInvitee_addsSelf_privateGame_succeeds() { }                  // guard
  @Test void acceptedInvitee_addsAnotherAccount_privateGame_isForbidden() { }
  @Test void acceptedInvitee_addsAnotherAccount_protectedGame_isForbidden() { }
  @Test void owner_addsAnotherAccount_succeeds() { }                              // guard
  @Test void editor_addUsersTwoOthers_succeeds() { }                              // guard
}
@Nested class IndividualAdds {       // createTennisSinglesGameAndGetId
  @Test void stranger_addsSelf_publicGame_succeeds() { }                          // guard
  @Test void stranger_addsAnotherAccount_publicGame_isForbidden_noRow() { }
  @Test void stranger_addGameParticipantsAnother_isForbidden_noRow() { }
  @Test void acceptedInvitee_addsAnotherAccount_privateGame_isForbidden() { }
  @Test void acceptedInvitee_addsAnotherAccount_protectedGame_isForbidden() { }
  @Test void owner_and_editor_addAnotherAccount_succeed() { }                     // guard
}
@Nested class TeamRemovals {         // owner adds member and teammate to one team
  @Test void member_removesSelf_succeeds() { }                                    // guard
  @Test void member_removesTeammate_isForbidden_rosterUnchanged() { }
  @Test void member_removeUsersIncludingTeammate_isForbidden_nobodyRemoved() { }
  @Test void member_removeUsersOnlySelf_succeeds() { }                            // guard
  @Test void owner_and_editor_removeAnyone_succeed() { }                          // guard
  @Test void member_stillSeesViewerCanLeaveTrue_andJoinTrueForAStranger() { }     // guard: flags with the target
}
```

- [ ] **Step 2: Verify RED.**
  - **Policies.** Run the Global Constraints Cerbos command with `<LOG>` = `/home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/b0-t1-cerbos-red.log`. The log must:
    - name both suites;
    - report a non-zero number of tests executed;
    - end `exit=4`;
    - fail exactly the tests that contain a † cell: team `pubSelf9`, `pubOther6`, `pubNoTarget`, `privOther6`, `protOther6` and `leagueOther6` (`add_user`), and `pubOther6`, `pubNoTarget` and `leagueOther6` (`remove_user`); individual `pubSelf9`, `pubOther6`, `pubNoUser`, `privOther6` and `protOther6` (`create`).
    
    The guard rows pass. If the log shows zero tests or one suite, stop: the step failed.
  - **Java.** Once the `teamInstanceContext` signature change compiles (call sites pass `null`), run:
    ```
    cd /home/kevinlee/workspace/playground/playground-backend-b0 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.common.security.ResourceAttributeEnrichersTest" --tests "com.wilton.playground.core.service.impl.GameAuthScopeTest" --tests "com.wilton.playground.core.service.impl.GameParticipantServiceImplTest" --tests "com.wilton.playground.core.service.impl.GameCapabilityServiceImplTest" --tests "com.wilton.playground.integration.RosterTargetBindingIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/b0-t1-red.log
    ```
    Expected:
    - the new non-guard unit tests fail on the missing target or the single call;
    - `GameAuthScopeTest` does not compile until `GameAuthScope` exists, so create the record first and record the test as new code;
    - the integration "isForbidden" tests get a `…Response` (the hole), and `stranger_addUsersWithEmptyList` gets BAD_REQUEST;
    - guards pass.
- [ ] **Step 3: Implement** the Files list, Interfaces and YAML.
- [ ] **Step 4: Verify GREEN.**
  - **Cerbos.** The Cerbos command, with `<LOG>` = `…/plan-B0/b0-t1-cerbos-green.log`: both suites named, non-zero tests, every test passed, `exit=0`.
  - **Java.** The Step 2 Gradle command (log `b0-t1-green.log`) with these added to the same `flock` run, so they carry the self-join, leave and RSVP-withdrawal anchors (R13, R17): `--tests "com.wilton.playground.integration.GameViewerCanIntegrationTest" --tests "com.wilton.playground.integration.LeagueGameViewerCanIntegrationTest" --tests "com.wilton.playground.integration.GameViewerCanSubscriptionIntegrationTest" --tests "com.wilton.playground.integration.OccurrenceRsvpIntegrationTest" --tests "com.wilton.playground.integration.GameParticipantIntegrationTest" --tests "com.wilton.playground.integration.GameInvitationIntegrationTest" --tests "com.wilton.playground.integration.GameSeriesIntegrationTest" --tests "com.wilton.playground.integration.ArchivedGameWriteFreezeIntegrationTest"`. All pass.
- [ ] **Step 5: Commit** `fix(roster): self-join and self-remove bind the added or removed account to the caller`.

### Task 2: `blockedAmong`

**Seat:** database-reviewer. Load `jpa-patterns`.

**Files:**
- **Create `J:user/repository/UserBlockPairRow.java`:** an interface projection with `Long getBlockerId(); Long getBlockedId();`.
- **Modify `J:user/repository/UserBlockRepository.java`.** A scalar query, so the EAGER `blocker`/`blocked` relations (R12) are never loaded (no N+1):
  ```java
  /**
   * The blocks between any id in users and any id in others, in either direction, as id pairs (no entity loaded).
   * Both OR branches are equality lists on user_block_blocker_blocked_ux (blocker_id, blocked_id).
   * Callers pass non-empty collections.
   */
  @Query("select b.blocker.id as blockerId, b.blocked.id as blockedId from UserBlock b"
          + " where (b.blocker.id in :users and b.blocked.id in :others)"
          + " or (b.blocker.id in :others and b.blocked.id in :users)")
  List<UserBlockPairRow> findPairsBetween(
          @Param("users") Collection<Long> users, @Param("others") Collection<Long> others);
  ```
  - `b.blocker.id` reads the FK column with no join.
  - The existing composite unique index `user_block_blocker_blocked_ux (blocker_id, blocked_id)` (V1 `:325`) serves both branches, so no index is added.
  - As a `@Query` method it is outside `RepositoryQueryNamingConventionsTest`, and its name has no derived `By` clause.
- **Modify `J:user/service/FollowService.java` and `J:user/service/impl/FollowServiceImpl.java`.**
- **Test:** `T:user/repository/UserBlockRepositoryTest.java` (create; extends `AbstractDataJpaTest`, users persisted as `FollowRepositoryTest` does) and `T:user/service/impl/FollowServiceImplTest.java`.

**Interfaces:**
- **Contract.** `Set<Long> blockedAmong(Collection<Long> userIds, Collection<Long> otherUserIds)` on `FollowService`, `@Transactional(readOnly = true)` in the implementation, returns the ids in `userIds` that have blocked, or been blocked by, any id in `otherUserIds`. Empty input on either side → `Set.of()` with no query.
- **Implementation.** One `findPairsBetween(userIds, otherUserIds)` call. From each row it keeps `blockedId` when `blockerId ∈ others` and `blockedId ∈ users`, and `blockerId` when `blockerId ∈ users` and `blockedId ∈ others`. This filtering also discards any pair whose two ids are both in the same collection.

- [ ] **Step 1: Write the failing tests.**

```java
// UserBlockRepositoryTest
@Test void findPairsBetween_readsBothDirections() {
  // blocks: a→owner, owner→b, c→d. findPairsBetween({a,b,c}, {owner}) → exactly (a,owner) and (owner,b)
}
// FollowServiceImplTest, @Nested BlockedAmong
@Test void blockedAmong_returnsAUserWhoBlockedAnOther() { }
@Test void blockedAmong_returnsAUserAnOtherBlocked() { }
@Test void blockedAmong_ignoresABlockBetweenTwoUsers() { /* rows (c,d) with c,d ∈ users only → empty */ }
@Test void blockedAmong_emptyInput_runsNoQuery() { /* verifyNoInteractions(userBlockRepository) for either side empty */ }
```

- [ ] **Step 2: Verify RED.** First add the repository method and a `blockedAmong` stub returning `Set.of()`, so the tests compile. Then run:
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b0 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.user.repository.UserBlockRepositoryTest" --tests "com.wilton.playground.user.service.impl.FollowServiceImplTest" --tests "com.wilton.playground.RepositoryQueryNamingConventionsTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/b0-t2-red.log
  ```
  Expected:
  - the two "returns" tests fail;
  - the repository test and `ignoresABlockBetweenTwoUsers` pass with the stub (record both as guards);
  - the naming test passes.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Verify GREEN** with the Step 2 command (log `b0-t2-green.log`).
- [ ] **Step 5: Commit** `feat(user): blockedAmong finds accounts that block or are blocked by any of a set`.

### Task 3: User-initiated adds authorize first, through `UserRosterCommands`

**Seat:** design. Load `springboot-test-driven-development`, `jpa-patterns`.

**Files:**
- **Create `J:core/repository/GameAuthRow.java`:** an interface projection, `Long getId(); GameStatus getGameStatus(); GameVisibility getVisibility(); Long getLeagueId(); Long getGroupId();`, in the same order as `GameAuthScope`.
- **Create `J:core/repository/TeamRosterRow.java`:** `Long getTeamInstanceId(); Long getGameId(); Long getUserId();`.
- **Modify `J:core/repository/GameRepository.java`.** After `findParentsByIdIn` (`:68-69`):
  ```java
  /** Unlocked, scalar: what a permission check reads, without loading the entity (so a later findWithLockById is the first load). */
  @Query("select g.id as id, g.gameStatus as gameStatus, g.visibility as visibility, g.leagueId as leagueId,"
          + " g.groupId as groupId from Game g where g.id in :ids")
  List<GameAuthRow> findAuthRowsByIdIn(@Param("ids") Collection<Long> ids);
  ```
- **Modify `J:core/repository/TeamInstanceRepository.java`:**
  ```java
  /** Unlocked, scalar: each team's game id and roster user ids; a team with no members gives one row with a null user. */
  @Query("select ti.id as teamInstanceId, ti.game.id as gameId, u.id as userId"
          + " from TeamInstance ti left join ti.roster u where ti.id in :ids")
  List<TeamRosterRow> findRosterRowsByIdIn(@Param("ids") Collection<Long> ids);
  ```
- **Modify `GameAuthScope`:** add `static GameAuthScope of(GameAuthRow row)`.
- **Create `J:core/service/impl/UserRosterCommands.java`.**
- **Modify `J:core/controller/GameParticipantController.java` (Step 3 only, see Step 2):**
  - the constructor gains `UserRosterCommands`;
  - route the D5 mutations at `:165`, `:173`, `:207`, `:217-227` (the loop becomes one `userRosterCommands.addIndividualParticipants(gameId, input.individuals().userIds(), principal)` call), `:250`, `:285`, `:328` and `:346`;
  - the individual branches of the update mutations, the guest adds and all removes keep `gameParticipantService`.
- **Modify `G:schema.graphqls`:** the T3 sentence ("All or nothing" on `addGameParticipants`).
- **Test:** `T:core/service/impl/UserRosterCommandsTest.java` (create), `GameAuthScopeTest`, `T:core/controller/GameParticipantControllerGraphQlTest.java`, `T:core/repository/{GameRepositoryTest,TeamInstanceRepositoryTest}.java`, `T:integration/DirectAddAdmissionIntegrationTest.java` (create).

**Interfaces:**
- **`@Service public class UserRosterCommands`**, with an `@Autowired` constructor taking `GameParticipantService`, `GameRepository`, `TeamInstanceRepository`, `GameOwnershipResolver`, `GameInviteeResolver`, `GamePermissionPrincipals`, `PermissionService`.
- **Every public method is `@Transactional`.** The class Javadoc is only: "The only entry point for user-initiated roster adds. Authorizes on unlocked scalar rows before any lock, then admits, then delegates to GameParticipantService, which authorizes again on its locked state. League, group and system callers use GameParticipantService directly and never reach this class."
- **Internal texts.** "Denial text" in the table is the internal `AccessDeniedException` text (R10, WARN log only).

| Method | Resolve (not found as today) | Authorize (`RosterResources.assertAllPermitted`) | Delegate |
|---|---|---|---|
| `IndividualParticipant addIndividualParticipant(CreateIndividualParticipantRequest r, PlaygroundPrincipal p)` | auth row of `r.getGameId()` else `ResourceNotFoundException("game","id",id)` | `individualPerUser(scope, …, List.of(r.getUserId()))`, `individual-participant` CREATE, text `"User cannot CREATE on individual-participant"` | `createIndividualParticipant(r, p)` |
| `List<IndividualParticipant> addIndividualParticipants(Long gameId, Set<Long> userIds, PlaygroundPrincipal p)` | empty → `List.of()`; auth row | `individualPerUser(scope, …, userIds)`, same text | `createIndividualParticipant` per id, in the set's order |
| `TeamInstance createTeamInstance(CreateTeamInstanceRequest r, …)` | auth row; accounts from `SetUtils.emptyIfNull(r.getUserIds())` | one `RosterCheck(null, teamInstance(scope, …, null, null))`, `team-instance` CREATE, `"User cannot CREATE on team-instance"` | `createTeamInstance` |
| `List<TeamInstance> createTeamInstances(List<CreateTeamInstanceRequest> rs, …)` | empty → delegate; mixed games → the same `IllegalArgumentException` text as `GameParticipantServiceImpl.java:357-360`, before anything else; auth row; accounts per request with `emptyIfNull` | as above | `createTeamInstances` |
| `TeamInstance updateTeamInstance(UpdateTeamInstanceRequest r, …)` | `userIds` not present → delegate untouched; else roster rows (none → `ResourceNotFoundException("team-instance","id",id)`), auth row | one `RosterCheck(teamId, teamInstance(scope, …, null, null))`, `team-instance` UPDATE, `"User cannot UPDATE on team-instance"` | `updateTeamInstance` |
| `List<TeamInstance> updateTeamInstances(List<UpdateTeamInstanceRequest> rs, …)` | no request with `userIds` present → delegate untouched; else roster rows for all ids; **no team found → delegate untouched** (today's empty response, M2); missing ids skipped, as the service skips them; auth rows for the found teams' games | one `RosterCheck(teamId, teamInstance(its game's scope, …, null, null))` per found team, one call, R10's batch text | `updateTeamInstances` |
| `TeamInstance addUserToTeamInstance(Long teamId, Long userId, …)` | roster rows (none → team not found), auth row | `teamInstancePerTarget(teamId, scope, …, roster, List.of(userId))`, ADD_USER, `"User cannot ADD_USER on team-instance"` | `addUserToTeamInstance` |
| `TeamInstance addUsersToTeamInstance(Long teamId, Set<Long> userIds, …)` | as above | `teamInstancePerTarget(teamId, scope, …, roster, userIds)` (null or empty gives one check without a target) | `addUsersToTeamInstance` |

- **Roster from rows:** the non-null `userId`s of the team's `TeamRosterRow`s.
- **The `admit` slot.** Each method calls a private `admit(...)` between authorize and delegate. In Task 3 it does nothing; Task 4 fills it.
- **No locks, no `Game` loads.** Admission never calls `gameRepository.findById`, `findAllById` or `findWithLock*`, nor `teamInstanceRepository.findWithLock*`.
- **Controller catches.** The existing catches stay; they already map `ResourceNotFoundException`, `GameReadOnlyException` and `IllegalArgumentException` as today.

- [ ] **Step 1: Write the failing tests.**

```java
// UserRosterCommandsTest (mocks; single and batch permission stubs as GameParticipantServiceImplTest :2592-2624)
@Nested class AuthorizeFirst {
  @Test void denied_addUserToTeamInstance_throwsAccessDenied_andTouchesNoLockOrWriter() {
    // AccessDeniedException whose text is "User cannot ADD_USER on team-instance";
    // verifyNoInteractions(gameParticipantService); verify(gameRepository, never()).findWithLockById(any());
    // verify(teamInstanceRepository, never()).findWithLockAndRosterById(any()); never findById/findAllById on gameRepository
  }
  // the same assertion for each of the other seven methods, with its denial text
  @Test void addUsersToTeamInstance_oneResourcePerTarget_withTheCurrentRoster() { }
  @Test void addUsersToTeamInstance_empty_oneResourceWithoutTarget() { }
  @Test void addIndividualParticipants_oneResourcePerUser_thenDelegatesInTheSetsOrder() { }
  @Test void updateTeamInstance_withoutUserIds_delegatesWithoutAnyCheckOrRead() { /* verifyNoInteractions(permissionService, gameRepository) */ }
  @Test void updateTeamInstances_withUserIds_noTeamFound_delegatesWithoutCheck() {
    // findRosterRowsByIdIn → []; verifyNoInteractions(permissionService); updateTeamInstances delegated with the same list
  }
  @Test void updateTeamInstances_acrossTwoGames_eachResourceCarriesItsGamesOwner_andItsTeamId() { }
  @Test void unknownTeam_throwsTeamInstanceNotFound_unknownGame_throwsGameNotFound() { }
  @Test void createTeamInstances_mixedGames_throwsIllegalArgumentBeforeAnyRead() { }
  @Test void createTeamInstance_nullUserIds_isTreatedAsNone() { }
}

// GameAuthScopeTest
@Test void ofGameAuthRow_mapsEveryFieldToItsOwnAccessor() { /* row: 10, COMPLETE, PRIVATE, leagueId 40, groupId 50 */ }

// GameRepositoryTest / TeamInstanceRepositoryTest
@Test void findAuthRowsByIdIn_returnsStatusVisibilityAndParents() { /* a league game and a group game: each parent in its own field */ }
@Test void findRosterRowsByIdIn_oneRowPerMember_andOneNullUserRowForAnEmptyTeam() { }

// GameParticipantControllerGraphQlTest: add @MockitoBean UserRosterCommands userRosterCommands. Re-point these stubs from
// gameParticipantService to userRosterCommands (same arguments and answers):
//   createTeamInstance :254, :350, :583; createIndividualParticipant :311 (→ addIndividualParticipant);
//   createTeamInstances :410, :601; updateTeamInstance :481, :557; updateTeamInstances :537, the verify at :548, :569;
//   addUserToTeamInstance :634, :768, :1041; addUsersToTeamInstance :645.
// :530 keeps verifyNoInteractions(gameParticipantService) and adds verifyNoInteractions(userRosterCommands).
// Guest stubs (:656, :989, :1015) and remove stubs stay on gameParticipantService.
@Test void addUserToTeamInstance_accessDenied_isTopLevelForbidden() {
  // GameMediaControllerGraphQlTest:1338-1350 style: errorType FORBIDDEN
}
@Test void addGameParticipants_individuals_callsAddIndividualParticipantsOnce() { }

// DirectAddAdmissionIntegrationTest
@Nested class AuthorizeFirst {
  @Test void stranger_addUserToTeamInstance_forAnother_whileTheTeamRowIsLocked_isForbiddenAtOnce() {
    // try (Connection c = dataSource.getConnection()) { c.setAutoCommit(false);
    //   "select id from team_instance where id = ? for update"; run the mutation as a stranger for another account;
    //   assert FORBIDDEN and elapsed < 5 s (lock_timeout is 10 s); finally c.rollback(); }  // closed by try-with-resources
  }
  @Test void stranger_updateGameParticipant_withUserIds_whileTheGameRowIsLocked_isForbiddenAtOnce() {
    // the same, locking "select id from game where id = ? for update"
  }
  @Test void stranger_batchAddsSelfAndAnother_individuals_isForbidden_selfNotAdded() { }
  @Test void owner_addGameParticipants_individuals_withAnUnknownUser_savesNothing() {
    // userIds [known, 999999] → UserNotFoundError; participants of the game are unchanged
  }
  @Test void owner_addGameParticipants_individuals_threeOthers_allAdded() { }          // guard
  @Test void owner_batchListsTheSameUserTwice_addsThemOnce() { }                       // guard (the Set binding drops repeats today)
}
```

- [ ] **Step 2: Verify RED.**
  - **Set up first.** Create a compiling skeleton of `UserRosterCommands` whose methods only delegate, plus the two queries, the projections and `GameAuthScope.of(GameAuthRow)`. **Do not route the controller yet**: until Step 3 it keeps calling `gameParticipantService`. Routing it to a transactional skeleton would make the R6 tests pass at RED.
  - **Run:**
    ```
    cd /home/kevinlee/workspace/playground/playground-backend-b0 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.core.service.impl.UserRosterCommandsTest" --tests "com.wilton.playground.core.service.impl.GameAuthScopeTest" --tests "com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest" --tests "com.wilton.playground.core.repository.GameRepositoryTest" --tests "com.wilton.playground.core.repository.TeamInstanceRepositoryTest" --tests "com.wilton.playground.integration.DirectAddAdmissionIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/b0-t3-red.log
    ```
  - **Task 3's RED is:**
    - **Unit, against the delegating skeleton:**
      - each `AuthorizeFirst` denial test fails, because the delegate is called and no `AccessDeniedException` is thrown;
      - the per-target and per-user resource tests fail, because there is no Cerbos call;
      - `updateTeamInstances_acrossTwoGames_…` fails;
      - `updateTeamInstances_withUserIds_noTeamFound_…`, `updateTeamInstance_withoutUserIds_…` and `createTeamInstances_mixedGames_…` pass (record them as guards of the skeleton; they stay green after Step 3).
    - **Controller, still unrouted:** the re-pointed tests fail, because `userRosterCommands` is never called and the real service mock returns null.
    - **Integration, through today's unrouted controller:**
      - the two lock-held tests wait about 10 s and fail with a non-FORBIDDEN error (R8);
      - `stranger_batchAddsSelfAndAnother_…` finds the stranger added (R6);
      - `owner_…withAnUnknownUser_savesNothing` finds the first user added (R6).
    - **Pass:** the repository, factory and guard tests.
- [ ] **Step 3: Implement** the Files list and Interfaces, and route the controller.
- [ ] **Step 4: Verify GREEN.** The Step 2 command (log `b0-t3-green.log`), with these added to the same `flock` run, which covers every routed path, the group-admin path and invitee self-joins:
  ```
  --tests "com.wilton.playground.integration.RosterTargetBindingIntegrationTest" --tests "com.wilton.playground.integration.GameParticipantIntegrationTest" --tests "com.wilton.playground.integration.ArchivedGameWriteFreezeIntegrationTest" --tests "com.wilton.playground.integration.GameLockConcurrencyIntegrationTest" --tests "com.wilton.playground.integration.GameSeriesIntegrationTest" --tests "com.wilton.playground.integration.GameInvitationIntegrationTest" --tests "com.wilton.playground.integration.GameViewerCanIntegrationTest" --tests "com.wilton.playground.integration.OccurrenceRsvpIntegrationTest" --tests "com.wilton.playground.ModularityTests" --tests "com.wilton.playground.RepositoryQueryNamingConventionsTest"
  ```
- [ ] **Step 5: Commit** `fix(roster): user-initiated adds authorize on unlocked rows before any lock, and batch individual adds are all or nothing`.

### Task 4: Direct adds refuse accounts blocked by the caller or the game's owner

> **Superseded in part by D7 as changed at the whole-branch review.** The check is against the caller only, with one query per request. Wherever this task's steps and test sketches say "the owner", "`{caller, owner}`" or "per game", the code and its tests follow D7 instead: an account that has a block with the owner but not with the caller is added.

**Seat:** design. Load `graphql-best-practice`.

**Files:**
- **Create:** `J:core/exception/PlayerNotAddableException.java` (`extends RuntimeException`; D13) and `J:core/controller/dto/error/PlayerNotAddableError.java`.
- **Modify `UserRosterCommands`.** The constructor gains `FollowService`. `admit(...)` implements D7 (as changed by the whole-branch review: against the caller only, one query per request). It collects the refused ids and throws one `PlayerNotAddableException` before any delegate call. It never logs.
- **Modify `GameParticipantController`.** Each of the six routed mutations gains `catch (PlayerNotAddableException e) { return new PlayerNotAddableError(e.getMessage(), e.getUserIds()); }`, placed before its `IllegalArgumentException` catch where it has one.
- **Modify the SDL:**
  - `G:errors.graphqls`: the new type, after `InvalidParticipantTypeError` (`:72-74`);
  - `G:game.graphqls:1174-1177, 1180-1181`: the six unions;
  - `G:schema.graphqls`: the T4 sentences.
  
  Exact text in §"GraphQL schema diff".
- **Test:** `UserRosterCommandsTest`, `GameParticipantControllerGraphQlTest`, `SchemaConventionsTest`, `DirectAddAdmissionIntegrationTest`.

**Interfaces:**
- Consumes `FollowService.blockedAmong` (Task 2) and Task 3's methods.
- Produces `PlayerNotAddableException(Collection<Long> userIds)` and `PlayerNotAddableError(String, List<Long>)` (D13).

- [ ] **Step 1: Write the failing tests.**

```java
// UserRosterCommandsTest, @Nested Admission (setUp passes the FollowService mock)
@Test void ownerAddsAnAccountThatBlocksTheOwner_throwsPlayerNotAddable_withThatId_delegatesNothing() {
  // caller == owner: verify(followService).blockedAmong(Set.of(30L), Set.of(OWNER_ID)) (one element, no exception)
}
@Test void editorAdds_checksAgainstCallerAndOwner() { /* blockedAmong(Set.of(30L), Set.of(EDITOR_ID, OWNER_ID)) */ }
@Test void severalRefused_listsAllIdsAscending() { /* blockedAmong returns {33, 31} → getUserIds() == [31, 33] */ }
@Test void selfAdd_runsNoBlockQuery() { /* verifyNoInteractions(followService) */ }
@Test void addUser_excludesTheCurrentRoster() { }
@Test void updateTeamInstance_checksOnlyNewlyAddedAccounts_andNoneWhenTheRosterIsCleared() { }
@Test void updateTeamInstances_acrossTwoGames_oneQueryPerGame_withEachOwner() { }
@Test void denied_neverQueriesBlocks() { /* AccessDeniedException; verifyNoInteractions(followService) */ }
@Test void archivedParent_blockedAccount_refusedBeforeTheReadOnlyGate() {
  // blockedAmong non-empty → PlayerNotAddableException; gameParticipantService never called (it would throw GameReadOnly)
}

// GameParticipantControllerGraphQlTest: one test per routed mutation (six), e.g.
@Test void addUserToTeamInstance_playerNotAddable_returnsTheTypedError() {
  // __typename PlayerNotAddableError; message "These accounts can't be added to this game."; userIds ["31","33"]
}

// SchemaConventionsTest, @Nested DirectAddBlocking
@Test void theSixAddUnionsCarryPlayerNotAddableError_andNoOtherUnionDoes() {
  // AddGameParticipantResult, AddGameParticipantsResult, UpdateGameParticipantResult, UpdateGameParticipantsResult,
  // AddUserToTeamInstanceResult, AddUsersToTeamInstanceResult; PlayerNotAddableError implements Error, fields message, userIds: [ID!]!
}

// DirectAddAdmissionIntegrationTest, @Nested BlockedAccounts (blocks through the blockUser mutation,
// LeagueNotificationIntegrationTest:678 recipe; every refusal re-reads and asserts nothing was saved)
@Test void owner_addUser_accountThatBlockedTheOwner_returnsPlayerNotAddableError() { }
@Test void owner_addIndividual_accountTheOwnerBlocked_returnsTheSameErrorAndMessage() { }   // other direction, identical answer
@Test void editor_addUser_accountThatBlockedTheOwner_returnsPlayerNotAddableError() { }
@Test void editor_addUser_accountThatBlockedTheEditor_returnsPlayerNotAddableError() { }
@Test void owner_addUsers_twoBlockedOneFine_listsBothIds_nothingAdded() { }
@Test void owner_addGameParticipants_individuals_listsAllBlocked_nothingSaved() { }
@Test void owner_addGameParticipant_teamWithABlockedAccount_noTeamCreated() { }
@Test void owner_updateGameParticipant_rosterAddingABlockedAccount_rosterUnchanged() { }
@Test void owner_updateGameParticipants_rosterAddingABlockedAccount_rosterUnchanged() { }
@Test void owner_replacesRoster_keepingAMemberWhoLaterBlockedTheOwner_succeeds() { }      // guard
@Test void owner_addsTwoAccountsWhoBlockEachOther_succeeds() { }                         // guard
@Test void accountThatBlockedTheOwner_selfJoinsThePublicGame_succeeds() { }               // guard: self is not checked
@Test void stranger_targetingABlockedPair_getsTheSameForbiddenAsForAnUnblockedPair() {
  // guard (pins the order): team add_user and individual add, for X (X blocked the owner) and Y (no block):
  // classification, the client message and the null data are equal; neither gets PlayerNotAddableError
}
```

- [ ] **Step 2: Verify RED.** First create the exception and the record so the tests compile. Then run:
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b0 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.core.service.impl.UserRosterCommandsTest" --tests "com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest" --tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.integration.DirectAddAdmissionIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/b0-t4-red.log
  ```
  Expected:
  - the `Admission` refusal tests fail, because no exception is thrown;
  - the six controller tests fail: their documents name `PlayerNotAddableError`, which the schema does not yet contain, so each fails schema validation;
  - the schema test fails;
  - the integration refusals get `…Response`;
  - the guards pass, including the same-answer test.
  
  *Mutation check (not committed):* move the `admit` call above the authorize call, run only `stranger_targetingABlockedPair_…` and `denied_neverQueriesBlocks`, see both fail, then restore the order with Edit.
- [ ] **Step 3: Implement** the Files list.
- [ ] **Step 4: Verify GREEN.** The Step 2 command (log `b0-t4-green.log`), with these added to the same `flock` run:
  ```
  --tests "com.wilton.playground.integration.RosterTargetBindingIntegrationTest" --tests "com.wilton.playground.integration.GameParticipantIntegrationTest" --tests "com.wilton.playground.integration.GameSeriesIntegrationTest" --tests "com.wilton.playground.integration.GameInvitationIntegrationTest" --tests "com.wilton.playground.integration.GameViewerCanIntegrationTest" --tests "com.wilton.playground.integration.OccurrenceRsvpIntegrationTest" --tests "com.wilton.playground.ModularityTests"
  ```
- [ ] **Step 5: Commit** `feat(roster): user-initiated adds refuse accounts that block, or are blocked by, the caller or the game's owner`.

### Task 5: System paths ignore blocks (guards for M1)

**Seat:** design.

**Files:**
- **Create `T:integration/LeagueScheduleBlockIntegrationTest.java`,** using `LeagueTestFixtures` with the recipe of `GameViewerCanIntegrationTest.java:736-750`.
- **Modify `T:integration/OccurrenceRsvpIntegrationTest.java`.** Add `@Nested class BlocksDoNotStopSystemAdds`, built from the class's `createSeries`, `answer`, `materialize` and `participantLabels`, plus a local `block(tester, userId)` that runs the `blockUser` mutation.

- [ ] **Step 1: Write the tests (guards).**

```java
// LeagueScheduleBlockIntegrationTest
@Test void scheduleGame_succeeds_whenARosteredPlayerBlockedTheScheduler() {
  // player blocks leagueOwner before scheduleGame; scheduleGame returns a game; the Reds team instance roster
  // (fixtures.teamInstanceId(gameId, "Reds")) contains playerId
}
// OccurrenceRsvpIntegrationTest.BlocksDoNotStopSystemAdds (singles series, cap 1 for the promotion case)
@Test void materialization_addsAYesMemberWhoBlockedTheMaterializer() {
  // maya blocks admin; maya YES; admin materializes → participantLabels contains "user:" + mayaId
}
@Test void waitlistPromotion_addsAMemberWhoBlockedTheGameOwner() {
  // maya YES, dave YES → WAITLIST; dave blocks admin; admin materializes; maya withdraws → promotedUser == dave and
  // participantLabels contains "user:" + daveId
}
```

- [ ] **Step 2: Run.**
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b0 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test --tests "com.wilton.playground.integration.LeagueScheduleBlockIntegrationTest" --tests "com.wilton.playground.integration.OccurrenceRsvpIntegrationTest" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/b0-t5.log
  ```
  - **Expected:** all three pass. They are guards: they fail only if a later change puts the block step on a path that `GameParticipantService` serves (the scheduler and the materializer own their games, and promotion's game is owned by the admin).
  - **Stop gate:** if blocking itself stops an RSVP or a materialization through some unrelated existing rule, report BLOCKED with the log; do not change product code in this task.
- [ ] **Step 3: Commit** `test(roster): league scheduling, group materialization and waitlist promotion still add players across a block`.

### Task 6: B0 ready gate

- [ ] **Step 1: Format.** `cd /home/kevinlee/workspace/playground/playground-backend-b0 && ./gradlew spotlessApply && git diff --exit-code` → exit 0. If formatting changed files, commit the change into the task it belongs to, and record that.
- [ ] **Step 2: Cerbos.** The Global Constraints Cerbos command with `<LOG>` = `/home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/b0-cerbos.log`. The log names both suites, reports a non-zero number of tests executed, every test passes, and it ends `exit=0`.
- [ ] **Step 3: Full suite.**
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b0 && flock /tmp/claude-1000/-home-kevinlee-workspace-playground-playground-web-client/4b1c89f7-276c-4f65-a817-5ec3b6d7b0b3/scratchpad/gradle-test.lock ./gradlew test 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b0/.superpowers/sdd/plan-B0/b0-all.log
  ```
  All pass, including `ModularityTests`, `SchemaConventionsTest` and `RepositoryQueryNamingConventionsTest`. Record the total and passed counts. Run it once; a failure goes back to the owning task's fix, then one more full run.
- [ ] **Step 4: Scope checks.** Each command starts with `cd /home/kevinlee/workspace/playground/playground-backend-b0 &&`, and each must hold:
  - `git diff main --stat -- src/main/resources/db build.gradle.kts src/main/java/com/wilton/playground/core/package-info.java src/main/java/com/wilton/playground/user/package-info.java` is empty.
  - `git diff main --name-only -- src/main cerbos` lists exactly the File map's main files.
  - `grep -rn "blockedAmong" src/main/java` → `FollowService`, `FollowServiceImpl` and `UserRosterCommands` only.
  - `grep -rln "UserRosterCommands" src/main/java` → `UserRosterCommands.java` and `GameParticipantController.java` only.
  - `git diff main -- src/main | grep -nE "^\+.*log\.(trace|debug|info|warn|error)"` → no hits.
  - `git diff main -- src/main | grep -nE "^\+.*(@Lock|FOR UPDATE|findWithLock)"` → no hits in code (one Javadoc line in `GameRepository` names `findWithLockById`).
- [ ] **Step 5: Diff review.**
  - Every routed method runs resolve → authorize → admit → delegate, and the `updateTeamInstances` no-team case delegates untouched.
  - No admission method loads a `Game` or takes a lock.
  - The three policy rules carry the `has()` target check.
  - The capability service builds its resources through `RosterResources` and sends the viewer.
  - The unions and docs match §"GraphQL schema diff" exactly.
- [ ] **Step 6: PR description:**
  - the verification report (counts, Cerbos suites and tests executed);
  - **"No DB change"**;
  - the behaviour changes below, in plain language;
  - the exact SDL diff;
  - D1–D13, one line each;
  - **Not in this pull request** (below).
  
  No `.claudedoc` links. End with the Claude Code line.

---

## GraphQL schema diff (exact; the web client syncs this)

`G:errors.graphqls`, inserted after `InvalidParticipantTypeError` (`:72-74`):
```graphql
"""
The caller may not add these accounts to this Game. Deliberately gives no reason. userIds lists every refused account
in the request, ascending by numeric id; nothing in the request was saved. Only a caller who may make the add
receives it; any other caller gets the top-level FORBIDDEN error.
"""
type PlayerNotAddableError implements Error {
  message: String!
  userIds: [ID!]!
}
```

`G:game.graphqls:1174-1177, 1180-1181`:
```graphql
union AddGameParticipantResult = AddGameParticipantResponse | GameNotFoundError | UserNotFoundError | InvalidParticipantTypeError | GameReadOnlyError | PlayerNotAddableError
union AddGameParticipantsResult = AddGameParticipantsResponse | GameNotFoundError | UserNotFoundError | InvalidParticipantTypeError | GameReadOnlyError | PlayerNotAddableError
union UpdateGameParticipantResult = UpdateGameParticipantResponse | GameNotFoundError | ParticipantNotFoundError | GameReadOnlyError | PlayerNotAddableError
union UpdateGameParticipantsResult = UpdateGameParticipantsResponse | GameNotFoundError | ParticipantNotFoundError | GameReadOnlyError | PlayerNotAddableError
union AddUserToTeamInstanceResult = AddUserToTeamInstanceResponse | TeamInstanceNotFoundError | UserNotFoundError | GameReadOnlyError | PlayerNotAddableError
union AddUsersToTeamInstanceResult = AddUsersToTeamInstanceResponse | TeamInstanceNotFoundError | UserNotFoundError | GameReadOnlyError | PlayerNotAddableError
```

`G:schema.graphqls:343-401`. Each doc keeps its existing lines; insert the new sentences before the existing `Returns GameReadOnlyError …` line (the task that adds each is in brackets):
- **`addGameParticipant`:**
  - [T1] "individual: a caller who is not the Game's owner, an editor, or an admin of its League or Group may add only themselves, where the Game lets them join."
  - [T4] "Returns PlayerNotAddableError when an account cannot be added by this caller; nothing is saved."
- **`addGameParticipants`:**
  - [T3] "All or nothing: on any error nothing is saved."
  - [T1] "individuals: a caller who is not the Game's owner, an editor, or an admin of its League or Group may add only themselves."
  - [T4] "Returns PlayerNotAddableError listing every account this caller cannot add."
- **`updateGameParticipant`, `updateGameParticipants`:**
  - [T4] "Returns PlayerNotAddableError when userIds adds an account this caller cannot add; nothing is saved."
- **`addUserToTeamInstance`:**
  - [T1] "A caller who is not the Game's owner, an editor, or an admin of its League or Group may add only themselves, where the Game lets them join."
  - [T4] "Returns PlayerNotAddableError when the account cannot be added by this caller."
- **`addUsersToTeamInstance`:**
  - [T1] the same sentence as `addUserToTeamInstance`.
  - [T4] "Returns PlayerNotAddableError listing every account this caller cannot add; nothing is saved."
- **`removeUserFromTeamInstance`, `removeUsersFromTeamInstance`:**
  - [T1] "A caller who is not the Game's owner, an editor, or an admin of its League or Group may remove only themselves."

`G:game.graphqls`, input field docs for the size limits (added by the task reviews; docs only, no field or type changes):
- `"""At most 100 ids; more is rejected with a BAD_REQUEST error."""` on the six account-id lists of the add, update and remove inputs;
- `"""At most 20 entries; more is rejected with a BAD_REQUEST error."""` on `AddTeamInstancesInput.teamInstances`.

No other type, field, input or union changes.

## W0: web client follow-up (after B0 is merged and pulled)

- **Schema sync.** `npm run schema:sync` regenerates `W:schema.graphqls`. Its diff is the new type, the six union members and the doc sentences above. The contract tests read `HEAD:schema.graphqls`, so commit the sync before running `npm test`.
- **"You can't add {name} to this game."** No existing client flow can receive the error today (R16): join sends the viewer's own id, "Add team" sends no `userIds`, and `updateTeamParticipant` has no caller. If one ever did, the error would arrive through `errorFragment` (`W:src/lib/graphql-fragments.ts:555`) and show the server message in the toast, as other typed errors do.
  - W0 is therefore a schema sync only.
  - The per-name copy lands with the first flow that adds other accounts, W2a's add-players combobox. That flow maps `PlayerNotAddableError.userIds` to names in `W:src/app/[locale]/game/participant-actions.ts` (and in the log-game actions), with the copy in `W:messages/en.json`.
- **Removal UI:** no change. Removing a teammate is already shown only to `canManageParticipants` (`W:src/components/game/team-card.tsx`).

## Behaviour changes a user could notice (for the PR description)

- **You can no longer add someone else to a game unless you run it.**
  - Before: on a public game, a player who was not the organizer, an editor, or a league or group admin could put any account on a team or into a singles game.
  - Now they can add only themselves. The same holds for invited players on protected and private games.
  - Joining yourself works as before. The app never offered adding others to non-organizers, so no screen changes.
- **A team member can no longer remove a teammate.**
  - Leaving a team yourself still works. Organizers, editors and admins can still remove anyone.
  - Side effect: a player can no longer end a teammate's or opponent's livestream by "removing" them.
  - The app shows "remove" on teammates only to organizers and editors, so no screen changes.
- **Organizers can't add people across a block.**
  - The case: an organizer, editor or admin adds someone who has blocked them, or whom they have blocked. Only the person doing the add counts; the game owner's blocks are not checked (D7).
  - The add is refused with "These accounts can't be added to this game.". The message never says why or who blocked whom, and nothing is saved.
  - People can still join a public game themselves, block or not. The app does not offer adding others yet.
  - Two answers change for organizers as a result: re-adding a singles player who is already in the game and has a block with them now gives this refusal instead of the "already a participant" answer, and so does adding a blocked account with the wrong participant type (instead of the wrong-type answer).
- **Size limits on add and update requests.** At most 100 account ids per list and 20 teams per request; more is a BAD_REQUEST. The app sends far fewer.
- **Two inputs that were silently accepted are now BAD_REQUEST:** a team name that is blank or only spaces, and an empty list of singles players. The constraints were declared before but never evaluated. The web add-team form accepts a spaces-only name today, so it shows an error toast until the client trims it (W0).
- **Adding several singles players at once is all or nothing.** Before, an error on one player (for example an unknown account) left the players before it added. Now nothing is saved.
- **Clearer refusals for people who may not add.** Someone who may not make an add now gets "not allowed" before any detail about the game type or whether the user exists. An empty "add users" request from them is also "not allowed" now, rather than "bad request".
- **Unchanged:** league schedules, group game creation from RSVPs, and waitlist promotion add players exactly as before, blocks or not.

## Not in this pull request

- **Standalone game lock, duplicates, side count, self-removal, tags and notifications** (design steps 3, 5, 6 and 8): B2a-2. Nothing in B0 needs them (D2).
- **`game_recorded` in the self-join rules and `individualParticipantContext`:** B2a-1. No recorded games exist yet.
- **Guest adds through `UserRosterCommands`:** B2a-2 or B2c. Guests are not accounts, and no B0 check applies (D5).
- **Removal paths authorizing before their locks:** B2a-2 restructures them (D12). Their target binding is fixed here.
- **A read step on participant mutations.** A stranger on a PRIVATE game gets FORBIDDEN rather than not-found (R9). Changing that answer is outside a security fix. Later.
- **Ending a livestream only for accounts actually removed** (R4). After B0, only owners, editors and admins can target someone else, and moderating media is already theirs. A later tidy-up.
- **Block checks on `addGameEditor`, `transferGameOwnership`, and owner ↔ invitee on invitations** (R11). Pre-existing, and not roster adds. Flagged.
- **`refreshTeamInstanceFromTeam`** writes a league roster snapshot without a block check. It is a league-admin system path, in the same class as the scheduler (M1).
- **`createTeamInstance` does not check that `userIds` exist:** an FK violation becomes BAD_REQUEST. Pre-existing.
- **The owner's side of the block check.** An editor or admin can add an account the game's owner has blocked. Deferred until ownership transfer and editorship need the target's consent (D7; design R12).
- **A game with no owner** fails every permission check with an internal error (`ResourceAttributeEnrichers` uses the owner id without a null check). Pre-existing, and unreachable today because nothing deletes accounts. To fix before account deletion is built.
- **Review-t8 §C sibling paths:**
  - **Closed in B0 (Task 1):** `removeUsersFromTeamInstance`, `addUserToTeamInstance` / `addUsersToTeamInstance`, and `addGameParticipant(s)(individual)`.
  - **Unchanged:**
    - `removeGameParticipant(s)(individual)`, already bound;
    - `removeGameParticipant(s)(teamInstance)`, managers only;
    - `OccurrenceRsvpServiceImpl`, trusted and self-bound (guarded by `OccurrenceRsvpIntegrationTest`).
  - **Livestream ending:** closed for non-managers by the binding, and left open for managers, as described above.

## Risks and how the tests cover them

- **K1. Self-join or leave silently turns false because some path omits the target.**
  - The `has()` guards make any omission a denial, and so a visible failure.
  - Covered by the `RosterTargetBindingIntegrationTest` guards and Task 1 Step 4's suites (`GameViewerCan*`, `OccurrenceRsvp`, `GameInvitation`, `GameSeries`, `ArchivedGameWriteFreeze`), plus the `GameCapabilityServiceImplTest` target assertions.
  - The capability service builds through `RosterResources` too.
- **K2. Admission and the delegated check disagree.** Both build through `RosterResources`, with `GameAuthScope`'s factories pinned by `GameAuthScopeTest`. The integration matrix sends every allow case through both checks and every deny case through the first.
- **K3. Admission loads a `Game`,** breaking the lock-then-status guarantee of `updateTeamInstance(s)` (D1).
  - Covered by `UserRosterCommandsTest`'s `never()` verifications, the Task 6 grep and the diff review.
  - The lazy proxy the ownership read leaves behind (R18) is expected; do not "fix" it.
- **K4. A block leaks to an unauthorized caller, or such a caller waits on a lock.** Covered by `denied_neverQueriesBlocks`, the same-answer integration test with its mutation check, and the two lock-held integration tests.
- **K5. System paths start failing on blocks** (M1). Covered by the three Task 5 guards, the module boundary (`ModularityTests`) and the Task 6 grep.
- **K6. The roster diff is read unlocked.** A member removed concurrently and then re-added by a roster replacement skips the block check. That account was on the team at the read, so the replacement only keeps it in effect. Accepted; B2a-2's game lock removes the window on standalone games.
- **K7. Cerbos test files break policy loading.** The coordinator verified that the server ignores them, every integration test boots Cerbos on the same directory, and CI compiles it.
- **K8. More Cerbos calls on routed adds.**
  - A routed add makes one admission call (batched) plus the delegate's calls: 2 for a single add or a team add, and N + 1 for an N-account singles batch, during which a league or group parent's share lock is held (D6).
  - Accepted for N1. Score-only team updates skip admission (D5).
- **K9. Behaviour changes for existing callers** (atomic batch, earlier FORBIDDEN). No client flow depends on them (R16), and no existing test does (R17).

## Self-review notes

- **Spec coverage:**
  - §7.2 → Task 1 (YAML, attributes, capability);
  - steps 1–2 → Task 3 (D1, with step 1's lock dropped per D2);
  - step 4 → Tasks 2 and 4;
  - step 7 → Task 3's delegate;
  - §5 → Task 4;
  - §9 B0 → the Task 1, 4 and 5 tests;
  - M1 → Task 5 and K5; N1 → Task 3's lock tests and Task 4's order tests;
  - review-t8 §C → R3–R5, Task 1, the sibling list.
- **Types:**
  - `GameAuthScope(gameId, status, visibility, leagueId, groupId)` and `RosterResources` (with `RosterCheck`) are produced in T1 and consumed in T3;
  - `blockedAmong` (T2) is consumed in T4;
  - `PlayerNotAddableException` / `PlayerNotAddableError` (T4) are consumed in the controller;
  - `teamInstanceContext`'s new last parameter is `Long targetUserId` everywhere;
  - `addIndividualParticipants` takes `Set<Long>`, matching the DTO.
- **Green after each task:**
  - T1 lands the policy with its attribute;
  - T2 is additive;
  - T3 routes without changing managers' answers;
  - T4 lands the union members with their producer;
  - T5 adds tests only.

## Review response (`plan-B0-review.md`)

**Major:**
- **M1:** fixed in Global Constraints ("Working directory", "Cerbos validation", "One backend test run") and in every command of Tasks 1–6 (the `cd` prefix, absolute bind and log paths, pass and fail criteria naming both suites and a non-zero test count).
- **M2:** fixed in D5, the Task 3 table row `updateTeamInstances` ("no team found → delegate untouched"), and the unit test `updateTeamInstances_withUserIds_noTeamFound_delegatesWithoutCheck`.

**Minor:**
- **m1:** fixed. D6 is now atomicity only. `addIndividualParticipants` takes `Set<Long>`. The duplicate test is a guard. The PR line is gone. Review Focus 1 and Task 3's RED use `owner_…withAnUnknownUser_savesNothing`, which fails today because the controller loop commits the first user.
- **m2:** fixed in D7 (a null-safe `HashSet`) and Task 4's file list.
- **m3:** fixed in Task 3's controller-test list (adds `:557`, `:569`, and `verifyNoInteractions(userRosterCommands)` at `:530`).
- **m4:**
  - `GameAuthScope` now has `GameAuthRow`'s field order (D1, Task 1 Interfaces), and `GameAuthScopeTest` pins both factories.
  - The four integration classes the review names are in Task 3 and Task 4 Step 4, and in Task 1 Step 4 for `GameSeriesIntegrationTest`.
- **m5:** fixed. `RosterCheck`, `teamInstancePerTarget` and `individualPerUser` live in `RosterResources`; D9 states the ids for each caller, including multi-team updates.
- **m6:**
  - Fixed: one test per (resource, action), every principal listed, † marks the RED cells, and guard rows are labelled.
  - The non-applicable cells are named with reasons.
  - The temporary "flip one expectation" check is not added. Task 1's RED run already has to end `exit=4` with named failing tests, which proves failure detection on the real suites. The coordinator's scratch run verified the mechanism.
- **m7:** fixed. Both tests are labelled guards.
- **m8:** fixed. Task 4 Step 2 says the documents fail schema validation.
- **m9:** fixed in R10, D4 and the same-answer test (the client message is fixed; the internal text appears only in the WARN log).
- **m10:** fixed in Task 2: a scalar `@Query` returning id pairs, with the existing `user_block_blocker_blocked_ux` cited and no index added.
- **m11:** fixed in D6 and K8.
- **m12:** fixed in D13 and Task 4's file list.
- **m13:** taken. The capability service builds its resources through `RosterResources` (Task 1 files, K1).
- **m14:**
  - The proxy is noted in R18 and K3.
  - No integration test is added for a manager's routed `userIds` update under the game lock. Admission adds only plain reads in front of the unchanged `updateTeamInstance(s)` path, and the stranger variant of that lock scenario is tested in Task 3.
- **m15:** fixed. The lock tests use try-with-resources.
- **m16:** fixed. The resolver references (`GameOwnershipResolver.java:25-38`, `GameInviteeResolver.java:23-29`), the capability flags (`:377-382`), `GameParticipantService.java:143-155`, the branch, and the lock path wording are all corrected.
- **m17:** fixed in the SDL doc and D3 ("ascending by numeric id").
- **m18:** fixed in the Task 3 table (`SetUtils.emptyIfNull`) and the unit test `createTeamInstance_nullUserIds_isTreatedAsNone`.
- **m19:** fixed in Task 3 Step 2.

**Rejected:** none.

**Task list and schema diff:** unchanged in substance. The schema diff changes only the wording "ascending by numeric id" in the `PlayerNotAddableError` doc.
