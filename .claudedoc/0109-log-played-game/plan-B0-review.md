# Review of plan-B0 (roster self-binding and direct-add blocking)

Reviewed against the worktree `playground-backend-b0` at `3ca93075` and the web client at `61a882d`. Read only: nothing was run.

**Counts:** Critical 0 · Major 2 · Minor 19.

**Verdict:** ready to execute once M1 and M2 are fixed. Both are one-line or one-row edits to the plan. m1 to m4 should be fixed in the same pass, because each one makes an implementer stop or rework a step.

---

## Major

### M1. Every command depends on the shell's working directory, and the Cerbos one fails silently from the wrong directory

- **Plan:** Global Constraints line 24; Task 1 Step 2 (line 284); Task 6 Steps 1–3 (lines 541–543). Every `./gradlew`, `tee .superpowers/...` and `docker run -v ./cerbos/policies:/policies ...` command is relative.
- **Evidence:** subagents' working directory is reset to the primary directory, which is the web client, between Bash calls. The web client has no `cerbos/` directory.
- **Scenario:** an implementer runs `docker run --rm -v ./cerbos/policies:/policies ghcr.io/cerbos/cerbos:0.50.0 compile /policies` without `cd` first.
  - Docker creates an empty `cerbos/policies` directory inside the web-client repo and mounts it.
  - `cerbos compile` has nothing to compile and no suites to run, so the GREEN check in Task 1 Step 4 and the ready gate in Task 6 Step 2 pass without testing anything.
  - The gradle commands fail loudly (the client has no `gradlew`), but the docker command gives a false green and leaves a stray directory in the other repo.
- **Fix:**
  - Use the absolute bind `-v /home/kevinlee/workspace/playground/playground-backend-b0/cerbos/policies:/policies`.
  - Prefix every gradle, `tee` and git command with `cd /home/kevinlee/workspace/playground/playground-backend-b0 &&`.
  - In Task 1 Step 2, require the log to show two test suites and a non-zero test count.

### M2. `updateTeamInstances` with `userIds` and no matching team turns today's empty success into BAD_REQUEST

- **Plan:** the Task 3 table, row `updateTeamInstances` (line 367): "roster rows for all ids (missing ids skipped …) … one resource per found team … one call". D9 (line 116) and the `assertAllPermitted` contract (line 174) say "Empty → `IllegalArgumentException`".
- **Today:**
  - `updateTeamInstances` with only unknown ids calls `assertBatchPermitted` with an empty list.
  - `PermissionServiceImpl.java:73-75` returns an empty map, so nothing is denied (`SecurityUtil.java:316-324`).
  - The service returns `[]`, and the client gets `UpdateGameParticipantsResponse { participants: [] }`.
- **As planned:** no team is found, so `assertAllPermitted(…, List.of(), …)` throws `IllegalArgumentException`.
  - `updateGameParticipants` has no IAE catch (`GameParticipantController.java:314-318`).
  - `GraphQLExceptionAdvice.java:95-98` maps the IAE to a top-level BAD_REQUEST.
- **Realistic trigger:** a scoreboard save that carries `userIds` for a team deleted a moment earlier, alone in its batch.
- **Fix:** in that row, write "no found team → delegate untouched", and add the unit test `updateTeamInstances_withUserIds_noTeamFound_delegatesWithoutCheck`.

---

## Minor

1. **The duplicate-ids batch is not red today, and D6 describes current behaviour as a change.** (D6 line 99; Review Focus 1; Task 3 Step 2 line 428 "the duplicate batch gets an error"; behaviour bullet line 616.)
   - `AddIndividualParticipantsInputGraphQLDto` is `record (… @NotEmpty Set<Long> userIds)`. Spring GraphQL binds the list into a `LinkedHashSet`, so duplicates are dropped and input order is kept before the controller loop runs (`GameParticipantController.java:217`).
   - `owner_batchListsTheSameUserTwice_addsThemOnce` therefore passes on today's code.
   - The planned signature `addIndividualParticipants(Long, List<Long>, …)` does not match the DTO's `Set<Long>`.
   - **Fix:** take `Collection<Long>` or `Set<Long>`, label that test a guard, and remove "listing the same person twice adds them once" from the PR text. Atomicity is the real change.
2. **D7's `Set.of(callerId, ownerId)` throws when the caller is the owner, which is the common case.** (Line 106.)
   - `Set.of` rejects duplicate elements with an `IllegalArgumentException`. `addGameParticipant(s)` would turn that into `InvalidParticipantTypeError` (`GameParticipantController.java:183, 234`).
   - It also throws an NPE if `ownerId` is null. That case is pre-existing, since `toUserIdAttribute(null)` already fails.
   - The plan's own unit test (caller == owner, "set of one") would catch it.
   - **Fix:** write the construction in the plan as a null-safe, de-duplicating set.
3. **The controller-test re-point list is incomplete.** (Line 400.)
   - `GameParticipantControllerGraphQlTest.java:557` and `:569`, the `updateGameParticipant(s)_readOnly_*` tests, also stub `gameParticipantService.updateTeamInstance(s)`.
   - Once routed, the `userRosterCommands` mock returns null, so the GameReadOnlyError is never thrown and the controller hits a null pointer.
   - `:528` `verifyNoInteractions(gameParticipantService)` becomes vacuous. Add `verifyNoInteractions(userRosterCommands)`.
4. **The order of `GameAuthScope`'s fields invites a silent swap, and the group-admin admission path is not tested before Task 6.**
   - The fields are `GameAuthScope(gameId, status, visibility, groupId, leagueId)`, while `GameAuthRow` returns `(id, status, visibility, leagueId, groupId)`. Both parents are `Long`, so a swapped mapping compiles.
   - The group-admin path through admission is exercised only by `GameSeriesIntegrationTest` (`:291, :368, :481`), and Task 3 and Task 4 Step 4 do not run it.
   - **Fix:**
     - Add a unit test for both `GameAuthScope.of(...)` factories.
     - Add `GameSeriesIntegrationTest`, `GameInvitationIntegrationTest` (invitee self-join, `:589-604`), `GameViewerCanIntegrationTest` and `OccurrenceRsvpIntegrationTest` to the Step 4 runs of Tasks 3 and 4. All routed paths change in Task 3.
5. **D9's per-target mapping is left to each caller.**
   - Four places must turn "targets, empty → one resource without a target" into a list of enrichers: the service's `lockTeamInstanceForRosterAction` and three admission methods.
   - `assertAllPermitted` takes one `Long resourceId`, so the ids for `updateTeamInstances` (several teams, line 367) are unspecified: team ids or `new#i`?
   - **Fix:** put the mapping in `RosterResources` (for example `teamInstancePerTarget(scope, ownership, invitees, roster, Collection<Long> targets)`), and state the ids for the multi-team call.
6. **The Cerbos suite table leaves cells out, and its RED expectation is too broad.** (Lines 205–217, 284.)
   - Some principal × action cells are missing: on `pubOther6`, stranger and system `remove_user`; on `pubSelf9` and `pubSelf5`, the other principals.
   - Several DENY rows pass today: `pubNoTarget` stranger `remove_user`, individual `pubOther6` stranger `delete`, and `pubFinalSelf9`.
   - **Fix:**
     - Write one test per (resource, action) that lists every principal of its input, and mark which rows are guards.
     - Before writing the suites, the Task 1 implementer must:
       - run the compile once and confirm the log lists two suites;
       - flip one expectation temporarily, confirm the command exits non-zero, then restore it with Edit.
7. **Two Task 1 unit tests are guards, not RED.** `emptyInput_checksOneResourceWithoutTarget_thenThrowsIllegalArgument` and `CreateTeamInstance.authorizationCheck_carriesNoTarget` pass today, because no target exists anywhere yet. Label them as guards.
8. **Task 4's RED reason for the controller tests is wrong.** (Line 500.) A document that names `PlayerNotAddableError` before the SDL change fails schema validation; it does not return INTERNAL_ERROR. It is red either way.
9. **R10 and D4 overstate message parity.** The client always sees the fixed message "You do not have permission to access this resource." (`GraphQLExceptionAdvice.java:42-50`). The `User cannot …` strings appear only in the WARN log. Nothing breaks, but say so, so nobody spends effort matching strings the client never sees.
10. **`blockedAmong` loads whole entities** (database-reviewer, N+1).
    - The derived query returns `List<UserBlock>`, and `blocker` and `blocked` are `FetchType.EAGER` (`UserBlock.java:26-33`). No batch-fetch size is configured, so each distinct user in the result costs up to one extra select.
    - **Fix:** use a scalar `@Query("select b.blocker.id as blockerId, b.blocked.id as blockedId from UserBlock b where (b.blocker.id in :a and b.blocked.id in :b) or (b.blocker.id in :b and b.blocked.id in :a)")`.
    - The index side is sound: the composite `user_block_blocker_blocked_ux (blocker_id, blocked_id)` serves both OR branches as a BitmapOr of equality-list scans. The empty-input guard prevents an `IN ()` query.
11. **The atomic singles batch holds the parent lock longer.**
    - Each of the N delegated `createIndividualParticipant` calls takes the parent share lock and makes a Cerbos round trip inside one transaction, so a group or league share lock is held across N+1 Cerbos calls.
    - This is acceptable, but say so (archive waits longer), and correct K8: an N-account batch makes N+1 Cerbos calls, not 2.
12. **The base class of `PlayerNotAddableException` is unspecified.** State `extends RuntimeException`, like `AlreadyParticipantException.java:3`, so no `IllegalArgumentException` catch can ever swallow it.
13. **The capability service bypasses `RosterResources`.** K2 covers only the mutations, so the `join` and `leave` attributes can drift from them. Optionally, build `GameCapabilityServiceImpl.java:233, 257` through `RosterResources.teamInstance(GameAuthScope.of(game), …)`.
14. **K3 (no `Game` load in admission) is enforced only by mock verifications.**
    - Admission's ownership read creates an uninitialized `Game` proxy (`GameMember.game` is LAZY, `GameMember.java:37-39`). This is harmless: the later `findWithLockById` initializes it from the locked row. Note it so that a reviewer does not "fix" it.
    - No integration test runs a routed `userIds` update under the game lock; `GameLockConcurrencyIntegrationTest` covers score-only edits. Accept this or add one test.
15. **The lock tests should close the raw connection** (try-with-resources), not only roll it back. Otherwise every run leaks a pooled connection.
16. **Some references are stale.**
    - `GameOwnershipResolver.java:207-222` and `GameInviteeResolver.java:245-252` (D1): those files have 40 and 30 lines.
    - The branch named on line 20 is not the worktree's `fix/0109-b0-roster-self-binding`.
    - The flock "placeholder" on line 24 is already the real path of this session's lock. Say so.
17. **"Ascending order" is ambiguous for `ID` strings.** In the SDL doc, write "ascending by numeric id", because `"100"` sorts before `"31"` as a string.
18. **`createTeamInstance` admission must null-guard `getUserIds()`.** Use `SetUtils.emptyIfNull`, as `GameParticipantServiceImpl.java:553` does.
19. **Task 3 Step 2 should say the controller stays unrouted until Step 3.** If it is routed to a transactional skeleton, the R6 test (`stranger_batchAddsSelfAndAnother_…`) passes at RED.

---

## The nine questions: what I checked and found sound

**1. Paths that add or remove accounts.**
- Every writer of `team_instance_roster` or `individual_participant` was traced. The controller mutations are at `:157-460`.
- Outside the controller:
  - `LeagueScheduleServiceImpl:386` (`createTeamInstance` as the scheduler, who is the owner) and `:340` (refreshing a team instance from its league team; listed in the plan as out of scope);
  - `GameFromSeriesServiceImpl:175` (the materializer, who is the owner);
  - `OccurrenceRsvpServiceImpl` `:441-443` and `:492` (self-removal, at `:225` with the caller's own row, or the system user at `:315`) and `:471` (promotion, as the system user).
- Accepting an invitation adds nothing (`GameInvitationServiceImpl.java:217-222`). `createGame` takes no participants. Guests are game managers' writes (`game:update`).
- After B0, every user-initiated add of an account goes through `UserRosterCommands`: both arms of `addGameParticipant(s)`, the team arm of `updateGameParticipant(s)` whenever `userIds` is present, and `addUser(s)ToTeamInstance`.
- Every remove is target-bound through Task 1, or is manager-only (`team-instance:delete`) or already bound (`individual-participant:delete`).
- No path is missed.

**2. Cerbos.**
- The `has()`-guarded expressions fail closed. The other allow rules for `add_user`, `remove_user` and `create` are owner, editor, group admin, league admin and system only, and the derived roles are unchanged.
- The attribute is sent at every check: service `:885, :909, :938, :957`; capability `:233, :257`; individual `create` already sends it (`:205`, `:280`).
- These kinds are never planned (no `planResources` call for them).
- Test files named `*_test.yaml` beside the policies are run by `cerbos compile` (the tests directory defaults to the policy directory) and are ignored by the disk store. The skill says so too.
- The integration container mounts the same directory read-only (`AbstractIntegrationTest.java:71-80`). So correctly named suites cannot break server start, but a misnamed YAML file in that directory would.
- The attribute types match: string ids, and `leagueAdminIds` as a list of strings (`GamePermissionPrincipals.java:61-77`).

**3. Authorize first (N1).**
- Admission takes no row lock. Its reads (scalar projections, the resolvers, the principal build) are plain SELECTs.
- An unauthorized caller gets FORBIDDEN before the block step, so the answer cannot depend on block state. The two lock-held tests and the mutation check do test this.
- The changes listed in D4 are complete:
  - an unknown user or the wrong game format now answers FORBIDDEN;
  - an empty `addUsersToTeamInstance` now answers FORBIDDEN;
  - also covered: adding an unknown user to a team, and adding someone else on an archived game, are now FORBIDDEN.
- All of these disclose less than before.
- The two authorizations use the same attributes and principal and differ only in lock state. A status change in between can only turn an admission allow into a delegate deny.

**4. Blocks.**
- Each added account is checked, in either direction, against the caller and the owner. The caller and the current roster are excluded.
- The owner of a league or group game is always a person: the scheduler or the materializer.
- Only an authorized organizer sees the listed refused ids, as the design accepts.
- System-path isolation is real:
  - league's `allowedDependencies` list `core :: service` and `core :: repository`, never `service.impl`;
  - `ModularityTests.verifyModularity` enforces it;
  - no shared method gains the block check.

**5. Transactions and events.**
- Delegated calls join the admission transaction (REQUIRED), so any exception rolls back the whole request.
- `publishAfterCommit` publishes synchronously, but no listener consumes participant events, and it pushes in `afterCommit` (`GameEventPublisherImpl.java:45-58`). So each event is pushed once, after commit, and never on rollback.
- The admission class takes no lock, so the lock order is unchanged.

**6. GraphQL.**
- The union lines (`game.graphqls:1174-1177, 1180-1181`) and the error's shape are correct.
- The web client reads these unions through `errorFragment` (`... on Error`) and `extractMutationResult`, which already handle an unknown member. No client test enumerates these unions.

**7. Tests.**
- The Task 5 guards would fail if the block check moved into `createTeamInstance` or `createIndividualParticipant`: the scheduler and the materializer are the owner, and promotion's owner is the admin.
- Except for m1, m3 and m7, the RED claims hold, including the 10-second lock waits under `lock_timeout = '10s'` (`application.yaml:12`).
- No existing integration test has a non-manager add or remove someone else. I checked the stats, series, freeze, race, volleyball and viewer-can tests.

**8. Executability.**
- The plan's line numbers match, except the stale references in m16.
- The file paths exist or are created: `AbstractDataJpaTest`, `LeagueTestFixtures.teamInstanceId`, and the `blockUser` recipe at `LeagueNotificationIntegrationTest:678`.
- Only `GameParticipantControllerGraphQlTest` loads `GameParticipantController`, so one `@MockitoBean` is enough.
- `@Query` methods are exempt from `RepositoryQueryNamingConventionsTest`.

**9. Scope.**
- These deferrals are reasoned: guests, the read step, the removal-path lock order, and ending livestreams only for accounts actually removed.
- Nothing in the plan belongs to a later pull request.
