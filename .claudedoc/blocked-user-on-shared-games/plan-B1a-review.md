# Adversarial review of plan-B1a

Scope: `plan-B1a.md` (862 lines) against the worktree at `main` `7fa12d13`, the design and its review, the investigation notes and test, PR #214's diff (`7fa12d13..4e1b8a0b` in the b2b worktree), and the client's `schema:sync` recipe and contract helper. Read-only; nothing was built or run. Paths below are relative to the backend worktree unless marked `client:`.

Counts: 0 Blocker, 3 Major, 13 Minor.

## Findings

### Major

**M1. Task 1's full suite is red before anything is written: the untracked investigation test is in `src/test`.**
- Plan: Global Constraints (line 41), Task 1 Step 4 (line 340), DC10 (line 147), Self-review "each ends green with the full suite" (line 859).
- Evidence: `src/test/java/com/wilton/playground/integration/BlockedUserRedactionIntegrationTest.java` is untracked but sits in the test source set; `build.gradle.kts` has no test exclusion and `.github/workflows/ci.yaml` runs plain `./gradlew test`. Its tests select `id username displayName profilePicture` on hidden members (line 15) and fail today with `NullValueInNonNullableField` (that is the bug). Task 1 changes nothing they touch, and the file is only renamed in Task 2 Step 1.
- Failure: Task 1 Step 4's full suite (`L:t1-all.log`) fails with the investigation's red tests. The plan says nothing about expected failures there, so an implementer either stops and reports, or learns to ignore red tests in the full suite, which defeats the gate for every later task.
- Fix: Task 1 Step 0: move the file out of the source set (to `L:investigation/BlockedUserRedactionIntegrationTest.java.txt`), and in Task 2 Step 1 read it from there instead of from `T:`. Then drop the `rm` of the untracked file from Global Constraints (line 61).

**M2. Task 2 commits three tests that fail until Task 3.**
- Plan: Task 2 Step 1–2 (lines 354, 373: "The three recording-related tests stay unchanged in this task"), Step 5 full suite, Step 6 commit.
- Evidence: in the investigation test, `viewerBlocksOwner_teamGuestAddedByOwner_viewerReadsGuestsAddedBy_gameReturnedWithoutError` (:217, selects `addedBy { id username displayName … }`), `leaverBlocksOwner_ownerReadsSelfRemovedUsers_gameReturnedWithoutError` (:238) and `viewerBlocksRecorder_viewerReadsRecordedBy_noError` (:270) fail today for the same reason as the roster tests (`BlockedUserRedaction` builds an id-only `User`, and `username`/`displayName` are non-null). Task 2 fixes only `roster` and `participant`; `guestAddedBy`, `selfRemovedUsers` and `recordedBy` still go through `BlockedUserRedaction` until Task 3 (plan line 400 says so).
- Failure: Task 2's full suite and its commit include three failing tests; the "green before every commit" rule (DC10's own reason) breaks, and B1a-1's bisectability with it.
- Fix: in Task 2 Step 1 write the renamed class without those three tests (keep them in the `L:` copy), and add them in Task 3 Step 1 as its RED. `viewerBlocksRecorder_recordedByIsNullable_gameAndRecordingStillReturned` (:253) passes today and can stay in Task 2.

**M3. The Task 7 C1 gate cannot fail: the contract helper reads the committed schema, and the recipe ignores the given `BK`.**
- Plan: Task 7 Step 2, third bullet (line 630).
- Evidence: `client:__tests__/helpers/schema-contract.ts:6` builds the schema from `git show HEAD:schema.graphqls`, so a freshly synced but uncommitted `schema.graphqls` is never read; the tests validate against `origin/main`'s schema, which is pre-B1a. `client:package.json:14` is `"schema:sync": "BK=../playground-backend; git -C $BK …"`: the script assigns `BK` itself, so `BK=… npm run schema:sync` is overridden, and `../playground-backend` relative to a worktree under the scratchpad does not exist (`git -C` fails, the loop writes an empty file).
- Failure: the gate passes whatever B1a's SDL is, and the plan then merges a breaking change (`roster: [User!]!` → `[GameUser!]!`, `participant` gains `HiddenUser`) on the strength of it. If C1 missed one `roster` selection, the client breaks at runtime with no warning.
- Fix (smallest, and it never touches the user's checkout, index, branches or stashes): in the throwaway detached worktree (`git -C client worktree add --detach <scratch>/c1-gate origin/main`), run the recipe's body by hand with `BK` set to this worktree, then `git -C <scratch>/c1-gate -c user.name=gate -c user.email=gate@invalid commit -am "gate"` on the detached HEAD (no branch, never pushed; the client has no hooks), `npm ci`, run the contract tests, then `git worktree remove --force` and `git worktree prune`. Also state "pass" means the run includes `__tests__/lib/graphql-fragments.test.ts` and the five action tests and that a deliberate check fails: before committing, confirm `git show HEAD:schema.graphqls | grep -c "union GameUser"` is 1.

### Minor

**m1. Two of Task 2's required mutations name tests that cannot catch them.**
- Plan: Task 2 Required mutations (lines 404–405).
- Evidence: `GameParticipantControllerGraphQlTest` mocks `ConversionService` and its stubs call `setGameId` (plan line 385), so "converter stops setting `gameId`" cannot reach `roster_blockedMember…`. That mutation is caught instead by every integration test with a hidden entry (`onGame` requires a non-null `gameId`, PD3). "Pass the team id instead of the game id" survives `handle_stableOnOneGame_differsOnAnotherGameAndForAnotherViewer`: the person is on one team, so the handle is still stable on two reads and in `game` vs `games`, and still differs on another game (another team) and for another viewer. The parenthetical "two teams of one game get two handles" needs one account on two teams, which the test does not set up. In one PR it is caught by Task 5's `owner_memberBlockedOwner_removed` (read side and `accountFor` would disagree); in B1a-1 alone nothing catches it.
- Fix: name the integration test for the converter mutation; add `roster_handleIsComputedFromTheGameId_notTheTeamId` to the controller test (stub `teamId ≠ gameId`, expect `hiddenUsers.onGame(user, GAME_ID, …)`'s handle) and name it for the second mutation.

**m2. The `recordedBy` pinning test does not pin nulling.**
- Plan: Task 3 Step 1 (line 421), Task 4 (line 490), Task 3 Required mutations (none for `recordedBy`).
- Evidence: Task 4 pins `GameRecording.recordedBy` as `NULL_WHEN_HIDDEN` with `viewerBlocksRecorder_viewerReadsRecordedBy_noError`, whose existing body only asserts no errors (investigation test :270). A `recordedBy` that returned the full user would pass it. `recording_recordedBy_blockedUser_isNull` (slice) and `recorderBlocksViewer_recordedByIsNull` do assert null but are not the pinned name, and no required mutation exercises `recordedBy`.
- Fix: pin `recorderBlocksViewer_recordedByIsNull` (or make the `// + recordedBy null` assertion explicit in the named test) and add the mutation "in `recordedBy`, skip `shown` → `recording_recordedBy_blockedUser_isNull` and `viewerBlocksRecorder_viewerReadsRecordedBy_noError` fail".

**m3. Nothing guards that `HiddenUser` stays an id and nothing more.**
- Plan: Task 2 `hiddenEntry_hasOnlyTypenameAndId` (line 378).
- Evidence: a GraphQL response carries only selected fields, so a test that selects `__typename` and `id` and checks the keys are exactly those passes whatever fields `HiddenUser` gains.
- Failure: a later PR adds `displayName` "for convenience" to `HiddenUser`; no test notices.
- Fix: replace it (or add) in Task 4's `BlockedUsers` class: `hiddenUser_hasExactlyTheIdField` (schema introspection: field set equals `{id}`, and `GameUser` members equal `{User, HiddenUser}`).

**m4. The privacy-sameness tests should use the attacker's own handle and say what "same body" compares.**
- Plan: Task 5 `plainMemberWithAValidHandle_sameBodyAsRemovingSomeoneElseById_memberStays` (line 541), `stranger_…`; Task 6 `refusal_sameBodyAsAPolicyRefusal_noIdOrName` (line 602); Review Focus 4.
- Evidence: the harm case is a plain member who is in a block with a teammate and so holds a real handle for them (their own view of the roster). A handle taken from the organizer's view does not match for the member (handles are per viewer), so the test would exercise a no-match, not a handle that would remove someone. Two different mutations also differ in `path` and `locations`.
- Fix: in Task 5, block the member and a teammate, read the member's own roster, use that handle; compare `message` and `extensions.classification` (and the absence of `data` for the field), not `path`/`locations`. Same comparison rule in Task 6.

**m5. Missing test: an unblock between the read and the removal still removes.**
- Plan: Task 5 tests.
- Evidence: PD3's `accountFor` matches over every locked roster member regardless of block state; that is the right behaviour (the organizer clicked a row they saw), but no test pins it, and a "simplification" to "match only among currently hidden ids" would pass every listed test.
- Fix: add `unblockedBetweenReadAndRemoval_handleStillRemoves` to `RemoveHiddenUserFromTeamInstanceIntegrationTest`.

**m6. PD6 does not say the new service method is `@Transactional`.**
- Plan: PD6 (lines 175–176).
- Evidence: `removeUserFromTeamInstance` is `@Transactional` (`GameParticipantServiceImpl.java:1023`); `lockTeamInstanceForRosterAction` (:1091–1121) takes `SELECT … FOR UPDATE` locks that need a transaction, and a self-invocation of the annotated method does not start one.
- Fix: add "`@Transactional`, as `removeUserFromTeamInstance`" to PD6, and have `removeLocked` be private and called only from transactional methods.

**m7. `NotificationIntegrationTest` has no logged-game setup.**
- Plan: Task 3 (line 441), file map (line 276).
- Evidence: `NotificationIntegrationTest` extends `AbstractIntegrationTest` directly and has no helper for LOGGED games; the added-to-game notification tests live in `AccountHoldersOnLoggedGamesIntegrationTest` (~:682–696), which has the logging helpers.
- Fix: put `addedToGame_gameRoster_hidesAMemberInABlock` in `AccountHoldersOnLoggedGamesIntegrationTest` (or in `BlockedUsersOnSharedGamesIntegrationTest`) and update the file map.

**m8. The rewritten `UserRosterCommandsTest` expectation does not match its fixture.**
- Plan: Task 6 (lines 581–582).
- Evidence: `UserRosterCommandsTest.java:225` resolves `GAME_ID` to `new GameOwnership(OWNER_ID, List.of())`, no editor; `selfAdd_runsNoBlockQuery` (:600–610) makes four self-adds in D22's scope plus `createTeamInstance`.
- Failure: `verify(followService).blockedAmong(Set.of(CALLER_ID), Set.of(OWNER_ID, EDITOR_ID))` fails twice over (argument and `times(1)`).
- Fix: either stub an editor for the game in this test or expect `Set.of(OWNER_ID)`, and `times(4)` (or split into one test per path); say `gameParentAdmins` is a mock returning an empty set and that `createTeamInstance` still runs no block query.

**m9. The group-game test is determinable; make it deterministic.**
- Plan: Task 6 `groupGame_selfJoin_refusedForItsExistingReason_orForTheAdminBlock` (line 599), "Could not be determined" (line 849).
- Evidence: `GameServiceImpl` update (:521–528) sets visibility with no group restriction, so a group game can be made PUBLIC by its owner.
- Fix: rename to `groupGame_madePublic_joinerInABlockWithAGroupAdmin_refused`: create the series game, `updateGame` it to PUBLIC as the owner, then self-join as a member in a block with a group admin. Drop the entry from "Could not be determined".

**m10. D22 also refuses an existing member's idempotent self re-add.**
- Plan: PD5 (line 170).
- Evidence: `newcomers` is the requested ids, not filtered by the current roster (unlike `addedBySomeoneElse` in `UserRosterCommands`, which removes roster members and the caller). A member who joined before a block and then re-sends a self-add (double tap, retry) now gets FORBIDDEN where today the add is a no-op or an already-participant result.
- Fix: decide and say which: either filter `newcomers` by the current roster before the check (the member is not joining), or keep the refusal and add a test `memberInABlockWithTheOwner_reAddsSelf_refused_staysOnTheRoster`. Either way, list it under "Behaviour changes".

**m11. Task 7's key scope check cannot match the YAML file.**
- Plan: Task 7 Step 4 (line 637).
- Evidence: PD2 writes the local key nested (`hidden-user:` / `handle-hmac-key:` on separate lines, as the iCal block at `application-local.yaml:38–40`); `git grep "hidden-user.handle-hmac-key"` does not match nested keys.
- Fix: check `application-local.yaml` with `git grep -n "handle-hmac-key"` and the Java files with the dotted name.

**m12. Two plan statements about the code are wrong (harmless, but they mislead).**
- Line 238: #214's `GuestReuseIntegrationTest` does select `addedBy { id }` on `CurrentUser.guests` (:23) and asserts it (:192). After Task 3 `addedBy` is a nullable `User`; the selection stays valid and own guests are never hidden, so the test stays green. Fix: correct the sentence and add `GuestReuseIntegrationTest` to Task 3's GREEN run.
- DC6's reason "Every error type lives in `errors.graphqls`" is false: `game.graphqls:1447–1463` defines five error types (`AlreadyInvitedError` … `GameCompleteError`) and other files define more. The placement in `errors.graphqls` beside `TeamInstanceNotFoundError` is still fine; fix the reason ("beside the related `TeamInstanceNotFoundError`").

**m13. Record two found-not-fixed items; make the `Mac` per call.**
- `FollowController.unfollowUser` (:170–188) returns the full `UserGraphQLDto` of any user id when there is no follow, through `getUserStrict`; that bypasses `user(input)` returning null in a block (`UserControllerGraphQlTest#user_returnsNull_whenBlocked` :144). It also settles "Could not be determined" item 4: `UnfollowUserResponse.user` is reachable in a block, so DC9's SHOWN is the honest classification. Add it to "Not in this pull request" as a follow-up.
- `deploy-dev.yml` (manual dispatch) runs the dev profile, which will need the key set like the iCal key before any dev deploy; add to "Not in this pull request".
- PD3 says `HiddenUsers` keeps a `SecretKeySpec`; say `Mac.getInstance` is called per handle (as `IcalFeedTokenCodec` does), never a shared `Mac` field (not thread-safe).

## The six departures

1. **DC1, organizer exemption from D22: agree.** Literal D22 would lock an owner out of their own game when an editor is in a block with them; the exemption cannot be gained by a griefer (organizer status is granted by the owner or the parent, not by joining), and the owner can still remove an editor by id in B1a because `GameMember.user` stays SHOWN. Needs the m10 decision.
2. **DC2, port takes `(leagueId, groupId)`: agree.** `GameAuthScope` is package-private (`core/service/impl`), so `league` cannot name it; the two ids are all the implementation needs, and `league → core :: service` is already an allowed edge.
3. **DC3, key validated in the `HiddenUsers` constructor with a fixed message: agree.** Conservative: it keeps the value out of any bind-failure report whatever Spring Boot prints, and `shortKey_noBindExceptionInTheChain_noMessageContainsTheKey` pins it. Not verified against `BindFailureAnalyzer` source (not unpacked), which DC3 makes moot.
4. **DC4, client-visible refusal text is the advice's fixed text: agree.** `GraphQLExceptionAdvice` maps `AccessDeniedException` to FORBIDDEN with the fixed message and logs the internal one at WARN; the deny strings reuse the paths' own `"User cannot … on …"` text, so the WARN line is the same as a policy refusal. Tests must compare message and classification, not path (m4).
5. **DC5, `guestAddedBy` gains an empty guard: agree.** Today `guestAddedBy` (`GameParticipantController.java:684–704`) has none, unlike `selfRemovedUsers` and `recordedBy`; with every adder hidden it would call `getUsers` with an empty set. The guard and its test are right.
6. **DC6–DC11, smaller points: agree on substance, one reason is wrong.** Error placement fine but the "every error lives there" reason is false (m12); 4-space indentation in `user.graphqls` matches the file (game.graphqls is 2-space); 83 fields confirmed by counting with graphql-js over the current SDL (classification sums 2+2+1+12+66 = 83); `UnfollowUserResponse.user` SHOWN is correct and reachable (m13); the failing-first run only logged is sound in principle, but the plan mishandles it (M1, M2).

## The two-PR cut after Task 4

The cut is clean once these move:
- **To Task 5:** `HiddenUsers.accountFor`, its `AccountFor` nested tests (lines 319–326), its Task 1 required mutation (line 343), and the unit half of Review Focus 2. B1a-1 then ships no code nothing calls.
- **To Task 5:** the sentence "Pass it to removeHiddenUserFromTeamInstance." in the `HiddenUser.id` description (SDL diff); B1a-1 would otherwise document a mutation that does not exist.
- **To B1a-2's description:** DC1, the owner questions about removal and refusal, the D22 behaviour change and the `DirectAddAdmissionIntegrationTest` flip.
- **Tests:** B1a-1 must catch the team-id/game-id mutation without Task 5 (m1); with M2's fix Task 2 and Task 3 are each green on their own.
- **Gates:** the C1 gate (with M3's fix) belongs to B1a-1, which carries the breaking SDL change. B1a-2 is additive SDL (new mutation, input, response, union, error); its gate is B1a-1 merged and the branch rebased, Task 7 Steps 1 and 3–5, with no client gate; C2a follows it.
- **Size:** B1a-1 at ~1,890 lines is still over the 1,500-line convention; with `accountFor` moved it drops by ~60. Splitting further (Tasks 1–2 vs 3–4) would leave attributions crashing in between, so not recommended.
- **Risk the plan already names:** between the two merges, an organizer cannot remove a member hidden from them (the seat-holding hole). Nothing is deployed, so the window is only on `main`.

## Database

No new or changed query, index, lock or migration. PD4 uses existing derived queries (`LeagueMembershipRepository.findByLeagueIdAndRoleAndDepartedAtIsNull` :31, `OrganizationAdminRepository.findByOrganizationIdAndDepartedAtIsNull` :17, `GroupMembershipRepository.findByGroupIdAndRoleAndDepartedAtIsNull` :31, `LeagueRepository.findById`); D22 uses `FollowService.blockedAmong` (existing pair query); removal by handle uses the existing roster lock path and native delete. No database review needed.

## Checked and found sound

- **Task 2's nine mechanical files are complete.** A search of every `roster` selection in `src/test` finds exactly the nine listed (at the listed lines) plus the investigation test; there are no `.graphql` documents or `documentName` uses. `RosterRemovalNonReaderIntegrationTest`'s expected JSON at :126 is unaffected. `GameSeriesIntegrationTest` :300 also selects `addedBy { id }`, still valid after Task 3.
- **Other block tests** (feed, game list, invitation, media, account holders, league notification, game history, user search) need no change beyond those the plan lists; only `DirectAddAdmissionIntegrationTest` :351 flips for D22. `RecordedGameGuardsIntegrationTest.stranger_selfJoin_isForbidden` :163 is unchanged (policy refuses first).
- **Only the two converters build the participant DTOs** in `main`; every other path (`GameSubscriptionController`, `LeagueScheduleController`, `GameResultSchemaContributor`) goes through `ConversionService` with loaded entities, so setting `gameId` in the converters covers every path Task 3 lists.
- **Handle construction:** domain-separated, `|`-delimited decimal ids (injective), HMAC-SHA256 truncated to 128 bits, base64url without padding, constant-time compare, authorization before any comparison; a caller without permission runs the same queries whatever handle they send.
- **Key sourcing:** every test context gets a key (slices through `AbstractGraphQlTest`, the only `@SpringBootTest` base is `AbstractIntegrationTest`, CI runs `./gradlew test`); no other application context starts in tests. The key values are obviously fake.
- **No logging of documents or variables;** the WARN line from the advice carries the path and the fixed internal text only; MDC carries the caller's own id.
- **Removal-by-handle oracles:** missing team gives `TeamInstanceNotFoundError` before authorization, the same as removal by id today; no-match gives one fixed message for left, foreign, other-viewer and malformed handles.
- **Organizer exemption cannot be bypassed:** organizers come from ownership and parent admin rows the joiner cannot write.
- **Modulith:** `core → user :: dto` and `league → core :: service` are allowed; no `package-info.java` change; `ModularityTests` runs in each suite. `TypeResolution` will resolve `HiddenUser` and `HiddenUserNotFoundError` by class name; `MutationAuthentication` covers the new mutation.
- **Concurrency:** removal by handle takes the identical lock order as removal by id (parents, standalone game, team row), so no new deadlock; the handle does not depend on block state, so a block or unblock between read and click still matches (pin it, m5); concurrent leave, replace or delete gives `HiddenUserNotFoundError` or `TeamInstanceNotFoundError`, or last writer as today. D22's check is unlocked, like the existing block check; a block at the same moment as a join is the design's accepted race (T9), and the organizer can remove by handle afterwards.
- **Task 4 guard:** the 83-field list and the pin-by-test-name check (`everyHidingRuleNamesAnExistingTest`) make a new `User` field fail loudly with a clear instruction; maintainable.
- **Order with #214:** Task 1 Step 0 waits for it; the only textual overlap is the `GuestParticipant` description, which the SDL diff handles; #214's new repository method and test helpers do not touch B1a's files otherwise.
- **Constructor changes:** `GameParticipantServiceImpl` (test site :176) and `UserRosterCommands` (test site :160) each have one test construction site, as the plan says; `LeaguePrincipalAttributeContributorTest` constructs at :51.

## Re-check after revision

Scope: `plan-B1a.md` revision 2 (1,086 lines) against this review, `design.md` where needed, and the code at `7fa12d13` (worktree on `fix/blocked-user-redaction-nulls-game`, investigation test still untracked in `src/test`, 433 lines). The client checkout was read only (`c4cdb32`, `origin/main` = `c4cdb32`, 4 stashes, no hooks, no `prepare`/`postinstall` script, no `commit.gpgsign`). Nothing was built or run.

### Verdict

**Ready after changes.** B1a-1 (Tasks 1–4, gate 4G) is ready to build: each commit compiles and is green by reading, the split is clean, and the gate can fail. B1a-2 needs one change before Task 6 is built: DC12 as written reopens the loop D22 closes (N1).

Counts: 0 Blocker, 1 Major, 3 Minor.

### Earlier findings

| Finding | Status | Where in the revised plan |
|---|---|---|
| M1 investigation test in the source set | closed | Global Constraints (`:54`), Task 1 Step 0 (`:319-324`, `mv` to `L:investigation/…java.txt`, status before/after, 433-line check); `L:` is gitignored (`.superpowers/sdd/.gitignore` is `*`). |
| M2 three tests red until Task 3 | closed | Task 2 Step 1 (`:378`) keeps only the roster tests and `viewerBlocksRecorder_recordedByIsNullable_…`, which asserts `recordedBy == null` without asserting no errors and so passes at Tasks 1, 2 and 3; the four others land in Task 3 Step 1 (`:433-440`). |
| M3 gate cannot fail | closed (one gap, N3) | Task 4G Step 2 (`:546-585`): recipe body run by hand against `$B`, commit on a detached HEAD, `git show HEAD:` check, a negative run at `c4cdb32`. The negative run fails for the stated reason: `userRefFragment` (`C:src/lib/graphql-fragments.ts:6`) selects `id displayName username` directly, which is invalid on `GameUser` and names it. |
| m1 mutations that could not bite | closed | Task 2 mutations (`:422-424`) and `roster_handleIsComputedFromTheGameId_notTheTeamId` (`:408`); Task 3 `participant_handleIsComputedFromTheGameId` (`:452`). |
| m2 `recordedBy` pin | closed | Task 3 (`:440`, `:447`), Task 4 map (`:522`), Task 3 mutation (`:474`). |
| m3 `HiddenUser` stays an id | closed | Task 4 `hiddenUser_hasExactlyTheIdField` (`:498`) and mutation (`:537`). |
| m4 own handle; what "same" compares | closed | Task 5 (`:816`, `:821-824`), Task 6 (`:885`), Review Focus 3, 4, 6. |
| m5 unblock between read and removal | closed | Task 5 (`:826`, mutation `:843`). |
| m6 `@Transactional` | closed | PD6 (`:206-207`), `isTransactional` (`:805`), mutation (`:848`). |
| m7 notification fixtures | closed | Task 4 (`:516-517`), K29, CT17, file map (`:310`). |
| m8 `UserRosterCommandsTest` fixture | closed | Task 6 (`:866-871`): `Set.of(OWNER_ID)`, `times(4)`, `gameParentAdmins` mocked empty, `createTeamInstance` guard. Matches `refuseMissingOrBlocked`, which never queries for a self-add (`addedBySomeoneElse` drops the caller). |
| m9 group game made PUBLIC | closed | K27, Task 6 (`:890`); removed from "Could not be determined". |
| m10 idempotent self re-add | closed as a decision, but the fix chosen opens a race | DC12, CT18, PD5 step 4, K23, Task 6 tests. See N1. |
| m11 YAML grep | closed | Task 4G Step 4 (`:591`). |
| m12 two wrong statements | closed | K22, "Order with other work" (`:274`), Task 3 GREEN (`:470`), DC6 (`:167`). |
| m13 found-not-fixed; `Mac` per call | closed | "Not in this pull request (B1a-1)" (`:716-717`), DC9/K28, PD3 (`:190`), `concurrentCalls_sameHandles` (`:347`). |
| Cut items (`accountFor`, removal sentence, DC1/D22 text to B1a-2, gate with B1a-1) | closed | PD3 (`:191`), SDL diffs (`:619`, `:936-944`), B1a-1 outline (`:737-738`), B1a-2 outline (`:1017-1019`), Task 4G Step 4 grep (`:592`). |

### New findings

#### Major

**N1. DC12's membership check runs before the lock, so a removed member can get back on the game by sending self-adds while the organizer removes them.**
- Plan: DC12 (`:173`), PD5 steps 3–5 and the paragraph "Steps 3 and 4 run unlocked … No lock is needed" (`:199-204`), Task 6 Step 5 diff review (`:929`).
- Evidence: PD5 puts the whole D22 check, including step 4's `findRosterRowsByGameId` / `findUserIdsByGameId`, after `assertMayAddUsers` and **before** `lockedTeamAdd` / `lockedGame`. In `UserRosterCommands.addUserToTeamInstance` (`:278-287`) the locks come later: `lockedGame` takes `gameRepository.findWithLockById` on a standalone game (`:353-359`), then `GameParticipantServiceImpl.addUserToTeamInstance` takes `lockTeamInstanceForRosterAction` (`:970-992`, `:1091-1121`), and its policy re-check passes (`team_instance.yaml:43-55`: PUBLIC, target is the caller, not recorded; nothing about blocks or membership). Removal by handle (PD6) holds the same locks until it commits (K9).
- Failure: X self-joined O's PUBLIC planned game and blocked O. X runs a script that re-sends `addUserToTeamInstance(team, X)` every few milliseconds. Today, and under DC12, each re-send succeeds with no change (K23). O removes X by handle. Any re-send whose step-4 read happens before O's removal commits sees X on the roster and is exempt. It then waits on the game or team lock, gets it after the commit, and inserts X again. While the script runs, every removal is undone. That is the "join, block the owner, removed, rejoin" loop that D22 and Task 6 exist to close. The singles path has the same gap: removing the participant row, then an in-flight self-add, `createIndividualParticipant`. On a league or group game the commands layer takes no lock at all (`lockedGame` returns at once for a non-standalone scope), but the service lock still lets the race through. Under literal D22 (no DC12) the race cannot happen: X is refused whether or not they are on the game. So the revision introduces this gap. Its own note covers only a member racing their own leave, not an organizer's removal. No listed test can catch it: every integration test is sequential, and `callerAlreadyOnTheGame_notRefused_proceedsAsToday` only checks the answer, not when the membership read happens.
- Smallest fix (pick one):
  - (a) **Drop DC12**, which is m10's other option: keep refusing a caller in a block with an organizer even when they are already on the game. Add `memberInABlockWithTheOwner_reAddsSelf_refused_staysOnTheRoster`, list the change under "Behaviour changes (B1a-2)", and delete PD5 step 4, the two re-add integration tests, `callerAlreadyOnTheGame_…` and its mutation. No membership query, no race.
  - (b) If the exemption stays, **narrow it to a re-add that cannot write, and decide it under the lock removal holds**. Exempt only when the caller is already on the *target* (team path: on that team; singles: already has a row). Read that in the service after `lockTeamInstanceForRosterAction`, which uses the same team-row lock as removal, or for singles under `findWithLockById` on the game. If the caller is no longer there, throw the D22 `AccessDeniedException`. Add a unit test asserting, in order, that the membership read comes after the lock, plus a mutation that moves it back before the lock. Rewrite PD5's last paragraph and Task 6 Step 5 to say so. A "move to the other team" is then refused like any join, which is the conservative reading of D22.

#### Minor

**N2. Task 2 Step 3 (and Task 3 Step 2) RED cannot show what it promises: the controller tests stop the whole test source set from compiling.**
- Plan: Task 2 Step 2–3 (`:379`, `:418`), Task 3 Step 2 (`:468`).
- Evidence: Step 3 runs the integration tests and expects `NullValueInNonNullableField`, "not a validation error". In the same step it says the controller tests that call `setGameId` do not compile, and Gradle compiles `src/test` as one unit, so no test runs. Separately, `viewerBlocksRosterMember_hiddenEntryCarriesNoAccountId` has its own inline selection (investigation `:151-155`, not the shared constant) with `... on HiddenUser { id }`, which is a validation error before the SDL change. The `rosterSelectingOnlyIds` original it replaces passes today. Task 3 has the same compile problem with `IndividualParticipantGraphQLDto.setGameId` (`participant_handleIsComputedFromTheGameId`).
- Fix: in Tasks 2 and 3, take the integration RED log before writing the controller tests (or before their `setGameId` calls), then record the compile failure as the controller tests' RED. In Task 2, write the rewritten ids-only test without the `HiddenUser` arm for the RED run, as the constant is.

**N3. The client gate has no "before" record, and its "nothing changes" claim is slightly wrong.**
- Plan: Task 4G Step 2 (`:546`, `:554`, `:579`).
- Evidence: the last command compares `git -C "$C" status --porcelain` with "before the gate", but nothing records the state before. Stashes and worktrees are never listed. `git -C "$C" fetch origin` does change the user's checkout: it updates `refs/remotes/origin/*` and `FETCH_HEAD`, though not the remote or any branch.
- Fix: before `fetch`, record `git -C "$C" status --porcelain`, `git -C "$C" stash list`, `git -C "$C" worktree list` and `git -C "$C" rev-parse HEAD` to `"$L/c1-gate-client-before.log"`. Record the same after the prune and `diff` the two. Change the sentence to "only `origin/*` tracking refs and `FETCH_HEAD` move". The prune is safe: the other worktree, `playground-web-client-w2a`, exists on disk.

**N4. K23 overstates what DC12 covers, and the singles re-add answer is now known.**
- Plan: K23 (`:149`), DC12, "Could not be determined" item 3 (`:1050`).
- Evidence: a non-organizer's self-add to a **recorded** game is refused by policy before D22 runs (`team_instance.yaml:55` and `individual_participant.yaml:43` both require `game_recorded == false`). Organizers are exempt under DC1. So K23's two recorded-game answers never reach step 4, and DC12 only matters on planned games. The `individual_participant` self rule (`individual_participant.yaml:31-43`) has no membership condition. So a planned singles re-add passes policy and reaches the unique index, and `GraphQLExceptionAdvice.handleDataIntegrityViolationException` (`:73-85`) answers BAD_REQUEST "Bad request". That handler logs at ERROR with the exception, so the log line carries PostgreSQL's `Key (game_id, user_id)=(…)` detail. It is an existing line (only the caller's own id and the game they named), but `singlesSideInABlockWithTheOwner_reAddsSelf_…` drives it on purpose, and Review Focus 7 says "no log line … contains an id read from data (both PRs)".
- Fix: add "(organizers only; non-organizers are refused by policy)" to K23's recorded rows. Replace "Could not be determined" item 3 with the answer above. Add the ERROR log line to "Not in this pull request (B1a-2)" as found, not fixed. With N1 option (a), the singles re-add test and this note go away.

### Checked and found sound

- **Commit-by-commit, B1a-1.**
  - Task 1 adds code with its own tests. Every application context gets the key: `AbstractIntegrationTest` is the only `@SpringBootTest`, and all `@GraphQlTest` classes extend `AbstractGraphQlTest`. `AbstractStatisticControllerTest` is a Mockito test, not a slice.
  - Task 2 changes `roster` and its `@BatchMapping` together. `HiddenUser` resolves through `ClassNameTypeResolver` (`HiddenUserGraphQLDto` minus the suffix), and `IndividualParticipantWho` has no explicit resolver. The nine mechanical files are the only `roster` selections in `src/test` (re-grepped, slices included).
  - **Between Task 2 and Task 3:** the singles `participant`, `recordedBy`, `guestAddedBy` and `selfRemovedUsers` still go through `BlockedUserRedaction`, so they return today's id-only `User`. A selection of `username`/`displayName` still errors (today's bug). No test in the tree at that commit fails:
    - `selfRemovedUsers_blockedUser_isRedacted` (slice `:1507`, selects `id firstName`), `recording_recordedBy_blockedUser_isRedactedToId` (`:419`), `GameHistoryPrivacyIntegrationTest` and `OccurrenceRsvpIntegrationTest.BlocksDoNotStopSystemAdds` are unchanged and pass as today.
    - The kept recording test asserts only `recordedBy == null`.
    - The roster tests use only team games, and their accounts are fresh, so the shared constant's singles arm never meets a block.
  - Task 3 switches all four remaining call sites, then `git rm`s `BlockedUserRedaction`; it has no other user.
  - Task 4 adds only tests. The seven mutations it pins exist (`refreshTeamInstanceFromTeam` is in `league/schedule.graphqls:45`).
- **Split.** B1a-1 alone leaves nothing half-built that anyone can reach. `HiddenUser.id` documents no mutation. A hidden singles side can still be removed by participant id, as today, and the organizer's lack of a team removal is no worse than today, where the whole game was null. B1a-2's base needs only what B1a-1 adds (`getGameId`, `HiddenUsers`, `HiddenUsersTest`, `BlockedUsersOnSharedGamesIntegrationTest`, the `SchemaConventionsTest` lists). Task 4G Step 4's `accountFor|removeHiddenUser` and `handle-hmac-key` greps return nothing on `main` today, so they can only match B1a's own lines.
- **DC12, apart from N1.** The other K23 claims match the code:
  - planned team re-add: `ON CONFLICT DO NOTHING`; `existsByIdAndRoster_Id` avoids the "full" exception; the event is still published;
  - singles: the unique index is at V1 `:439-441`;
  - `addGameParticipant` catches no `DataIntegrityViolationException`.

  The exemption gives no block oracle: someone already on the game gets the same answer with or without a block, and the refusal for someone not on the game is the accepted §8 disclosure.
- **Gate commands.** They run as written: the recipe body matches `C:package.json:14`; the client has no hooks, `prepare` or `postinstall` script and no commit signing; `[locale]` paths survive unquoted expansion because no single-letter directory exists. The positive "pass" list matches the eight files `grep -rln schema-contract __tests__` returns today, plus C1's new one. No command touches `refs/stash`.
- **Rules.**
  - No new log line, comment or repository method.
  - No V1, Cerbos or YAML change in B1a-2.
  - Every test command takes the lock.
  - Fixed messages for `HiddenUserNotFoundException`, the key checks and the D22 refusal; the key is checked in the bean, not while binding.

### Could not determine by reading

- Whether Vitest 4 treats the bracketed `__tests__/[locale]/…` arguments as literal path filters. If it does not, those five action tests silently drop out of the positive run. The "pass" check, which requires every listed file in `c1-gate.log`, would catch that.
- Whether `#214` has merged: the local `origin/main` ref is `7fa12d13` and may be stale. Task 1 Step 0 checks it.

## Last look at Task 6

Scope: the coordinator's N1 ruling as written into `plan-B1a.md`: DC12 (`:174`), PD5 (`:197-206`), CT18 (`:267`), Task 6 (`:868-963`), 6G Step 5 (`:974`). I checked it against `GameParticipantServiceImpl`, `UserRosterCommands`, `TeamInstanceRepository`, `FollowServiceImpl`, the Cerbos policies and `GameRowLockGate`. Nothing was run.

**Verdict for B1a-2: ready after changes.** 0 Blocker, 1 Major, 1 Minor.

### Major

**L1. The "locked roster" is read before the wait, so a self-add that waited on a removal still sees the removed member, and N1 is not closed for teams.**
- Plan: PD5 Teams (`:202`: "the locked `locked.getRoster()` … The membership read costs no query (the roster is already loaded)"), DC12 (`:174`), `lockThenLockedRosterThenBlockCheck_inOrder` (`:907-909`), 6G Step 5 (`:974`: "reads membership only from the locked roster").
- Evidence:
  - `findWithLockAndRosterById` is `@Lock(PESSIMISTIC_WRITE) @EntityGraph(attributePaths = "roster")` (`TeamInstanceRepository.java:67-69`). Hibernate sends that as **one** statement: the team row joined to `team_instance_members`, with `FOR UPDATE` on the team row.
  - Under PostgreSQL READ COMMITTED, a statement that waits on a row lock keeps the snapshot it took when it started. When the lock is released and the locked row itself was not updated, the statement returns the row as it first found it, with the joined rows from that old snapshot.
  - Removal never updates `team_instance`. It deletes from `team_instance_members` (native `DELETE`, `:112-116`). The loaded `TeamInstance` is not dirtied, `TeamInstance` has no `@Version`, and so the commit flushes no `UPDATE` to the team row.
- Failure (exactly the plan's own race test, `:933-936`):
  1. The holder runs `removeHiddenUserFromTeamInstance` and keeps its transaction open with X's membership row deleted but not committed.
  2. X's self-add runs `findWithLockAndRosterById`; its snapshot still holds X's membership row, and it blocks on the team row.
  3. On release the removal commits. X's statement returns the team with a roster that still lists X.
  4. `refuseSelfJoinOntoTeam` sees X "already on this team" and skips the block check. The insert (`addUserToTeamInstance` or `…Uncapped`, `ON CONFLICT DO NOTHING`) puts X back.

  So `selfAddWaitingOnARemovalByHandle_refusedAfterTheRemovalCommits_staysOff` fails at Task 6 GREEN, and the race N1 described remains. The test itself is right: it holds the removal's own team-row lock in the holder transaction, on a league game where only that lock orders the two writers. `GameRowLockGate.holding` (`:107-110`) runs the step inside a `TransactionTemplate` that stays open until `release`, and `awaitWaiters(1)` sees X blocked on the team row. The in-order unit test cannot see this: with mocks there is no snapshot.
- Smallest fix: after `lockTeamInstanceForRosterAction` returns, decide "already on this team?" with a **new statement**: `teamInstanceRepository.existsByIdAndRoster_Id(teamInstanceId, principal.id())`.
  - The method already exists and the same method already calls it (`GameParticipantServiceImpl.java:981`); its name already follows the `_` convention.
  - In READ COMMITTED a new statement takes a new snapshot after the lock is granted, so it sees the committed removal. X now holds the team row lock, so no removal can land between this read and the insert.
  - Run it only when `userIds` contains the caller.
  - Then:
    - change PD5's "costs no query" sentence and 6G Step 5's "reads membership only from the locked roster" to say this;
    - add `existsByIdAndRoster_Id` after `findWithLockAndRosterById` in `lockThenLockedRosterThenBlockCheck_inOrder`;
    - add the mutation "decide from `locked.getRoster()` instead" → `selfAddWaitingOnARemovalByHandle_refusedAfterTheRemovalCommits_staysOff` fails.

### Minor

**L2. Task 6's GREEN run and file map leave out B1a-1 and Task 5 tests that may set up a self-join after a block with an organizer.**
- Plan: Task 6 Step 4 (`:951`), File map (B1a-2) Task 6 rows (`:778-789`).
- Evidence: several earlier tests need someone in a block with the viewer to be on a game:
  - Task 4's `rosterUpdated_blockedJoiner_isHiddenUser_bystanderSeesUser` (`:520`);
  - Task 5's `owner_memberBlockedOwner_removed`, `editorInABlockWithTheMember_removed`, `unblockedBetweenReadAndRemoval_handleStillRemoves` and `strangerWithTheirOwnHandle_…`.

  The owner cannot add an account in a block with them: `refuseMissingOrBlocked` refuses it. So the natural fixture is "block, then self-join". The plan does not say which order these use. If the viewer is an organizer, that fixture is refused from Task 6 on. The full suite would catch it, but in files Task 6 does not list.
- Fix: add `BlockedUsersOnSharedGamesIntegrationTest`, `RemoveHiddenUserFromTeamInstanceIntegrationTest` and `WebSocketSubscriptionIntegrationTest` to Task 6 Step 4's targeted run. State the fixture rule in Tasks 4 and 5: a person in a block with an organizer joins **before** the block, or the viewer in the block is not an organizer. Then no Task 6 edit is needed. Otherwise list those files in the Task 6 file map.

### Checked and found sound

- **Q1, every way onto a team:**
  - `addUserToTeamInstance` and `addUsersToTeamInstance` are the only callers of the service's add methods (`UserRosterCommands.java:286`, `:298`); both are covered.
  - Team creation (`createTeamInstance(s)`) and replace-style updates (`updateTeamInstance(s)`, which `updateGameParticipant(s)` reaches) need `create`/`update`, which `team_instance.yaml:16-27` grants only to owner, editor, group admin and league admin, all exempt under DC1.
  - `acceptGameInvitation` only sets the invitation's status (`GameInvitationServiceImpl.java:216-224`). The accepted invitee still joins through `add_user`, which is covered.
  - There is no invite-link game join in the schema.
  - League refresh (`LeagueScheduleServiceImpl:335`, `:376`) is an admin or system path, and RSVP materialization adds singles as the system user (`OccurrenceRsvpServiceImpl:433`). Both are kept by design D18 item 8 (F7). No path is missed.
- **Q2, order:**
  - On the team path the plan's order is: `assertMayAddUsers`, `lockParentsOf` (share), then `findWithLockAndRosterById` (team row `FOR UPDATE`) with the policy re-check, then membership, then the block check.
  - The in-order test pins lock → re-check → `refuse`. With L1's fix it also pins the fresh membership read.
  - The race test holds the right lock (see L1).
- **Q3, singles without an exemption:**
  - The refusal is the advice's fixed FORBIDDEN, identical to a policy refusal. It runs after authorization, so a game not found and a policy denial still answer first. The checks it now precedes (wrong game kind, duplicate side) would only have told the caller about their own input. A FORBIDDEN on a PUBLIC game discloses what design §8 already accepts.
  - The organizer set matches Cerbos: `game_group_admin` = group `ADMIN` (`LeaguePrincipalAttributeContributor:82-89`); `game_league_admin` = league `ADMIN` plus organization admins (`:93-104`). So no organizer is refused.
  - Nothing that works today stops working: a singles side re-adding itself gets BAD_REQUEST today; recorded singles self-adds are refused by policy (`individual_participant.yaml:43`).
- **Q4, locks:** `blockedAmong` is a plain `SELECT` (`FollowServiceImpl.java:336-350`, `readOnly` joining the caller's transaction, as `refuseMissingOrBlocked` already does). `blockUser` and `unblockUser` (`:290-327`) touch only follow, request and block rows, never a team or game row. The ownership and parent-admin reads are plain `SELECT`s. No lock is taken in a new order.
- **Q5, other things that could leave the suite red:** the constructor changes are both listed: `GameParticipantServiceImplTest` (`:176`) and `UserRosterCommandsTest` (`:160`); same package as the package-private bean. The existing service tests use lenient mocks with no `verifyNoMoreInteractions` on `gameOwnershipResolver`. The one `existsByIdAndRoster_Id` stub (`GameParticipantServiceImplTest.java:2580`) is for a non-self add, so L1's extra read does not disturb it. Apart from L2, nothing else turns red.
