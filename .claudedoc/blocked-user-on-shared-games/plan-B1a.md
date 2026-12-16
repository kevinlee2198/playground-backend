# Blocked users on shared games, backend B1a (two pull requests): hidden entries, removal by handle, self-join refusal. Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Revision 2.** Revised after the adversarial review (`plan-B1a-review.md`, this folder: 0 Blocker, 3 Major, 13 Minor) and the coordinator's rulings on it. See "Changes after review" at the end. Revision 1 was written from `design.md` (this folder, revised after `design-review.md` rounds 1 and 2) and the code at `main` `7fa12d13`, read on 2026-12-11; #214 merged since, and `main` is now `2cc8eae2` (checked against the plan on 2026-12-14, "Changes after review", row #214). Every departure from the design is in "Conflict table".

**Goal.** No response goes null because someone on a game is in a block with the viewer. Today five resolvers hand back an id-only `User`, whose non-null `username`/`displayName` then fail, which nulls the whole `game` or the whole `data` (investigation R1–R5). After B1a:
- a person's place on a game (a team's `roster` entry, a singles side's `participant`) is a `HiddenUser` that carries only a per-viewer, per-game handle;
- an attribution (`GameRecording.recordedBy`, `GuestParticipant.addedBy`) is null;
- `Game.selfRemovedUsers` leaves the person out;
- a `SchemaConventionsTest` guard classifies all 83 fields that can return a `User`;
- an organizer removes a hidden team member by handle (`removeHiddenUserFromTeamInstance`), authorized exactly like removal by account id;
- a self-join is refused when the joiner is in a block with one of the game's organizers (D22), except a re-add onto the team they are already on, decided under the team row lock (DC12).

**Two pull requests (coordinator ruling).**

| PR | Tasks | Branch | What it ships | Size |
|---|---|---|---|---|
| **B1a-1** "Hidden entries" | 1, 2, 3, 4, ready gate 4G | `fix/blocked-user-redaction-nulls-game` (this worktree), at `main` `2cc8eae2` (#214 merged) | `HiddenUsers` and the handle, the five crashing fields, the guard. Breaking SDL for `roster`; needs client C1 merged first. | ~2,210 |
| **B1a-2** "Remove hidden members; refuse rejoining" | 5, 6, ready gate 6G | `feat/blocked-user-remove-hidden-and-self-join`, cut from `main` after B1a-1 merges | `removeHiddenUserFromTeamInstance`, `HiddenUsers.accountFor`, the self-join refusal. Additive SDL. | ~1,465 |

- The design's D15 asked for one PR so that the hidden shape never ships without a way to remove a hidden member. **Nothing is deployed, so the time between the two merges exposes no one.**
- Both PRs are above plan-B2b's 1,500-line convention; about 85 % of the lines are tests. Splitting B1a-1 further would leave attributions crashing on `main` between the halves (review), so it is not split.

**Architecture.**
- **One bean.** `HiddenUsers` (`user.controller.dto`, the module's `dto` named interface, which `core` already imports) holds the rule "in a block means hidden" and computes the handle: base64url, no padding, of the first 16 bytes of HMAC-SHA256 under `playground.hidden-user.handle-hmac-key` of `"hidden-user|" + viewerId + "|" + gameId + "|" + userId` (22 characters). `BlockedUserRedaction` is deleted.
- **Game id on the participant DTOs.** `TeamInstanceGraphQLDto` and `IndividualParticipantGraphQLDto` gain `gameId`, filled by their two converters.
- **Removal by handle (B1a-2).** `GameParticipantServiceImpl.removeHiddenUserFromTeamInstance` authorizes with no target (only organizer rules pass), takes the same lock as removal by account id, matches the handle against the roster read by a new statement after the lock in constant time, then runs the same removal steps.
- **Self-join refusal (B1a-2).** A self-join is refused when the caller is not an organizer and is in a block with an organizer (`followService.blockedAmong`), through one package-private bean, `SelfJoinAcrossABlock`. Singles: checked in `UserRosterCommands` before the lock, with no exemption. Teams: checked in `GameParticipantServiceImpl` under the team row lock, and skipped only for a re-add onto the team the caller is already on (DC12). Organizers = owner, editors, and the parent's admins from a new port `core.service.GameParentAdmins`, implemented by `league.security.LeaguePrincipalAttributeContributor`.

**Tech stack.** Java 25, Spring Boot 4.2.0, Spring GraphQL 2.1, Spring Modulith, Spring Data JPA / Hibernate, PostgreSQL 18, Cerbos (no policy change), JUnit 5, Mockito, AssertJ, Testcontainers.

**Spec.**
- `.claudedoc/blocked-user-on-shared-games/design.md`: §0, E1–E20, D1–D9, D12, D14, D15, D16–D19, D22, §4 Q1–Q6, §7, §8.
- `.claudedoc/blocked-user-on-shared-games/design-review.md`: findings 1–13.
- `.claudedoc/blocked-user-on-shared-games/plan-B1a-review.md`: M1–M3, m1–m13.
- `.superpowers/sdd/blocked/investigation.md`: R1–R5 and the table of 16 tests.
- Line numbers below were read at `7fa12d13`. #214 (`2cc8eae2`) changed none of the `src/main` files Tasks 1–6 cite except `G:game.graphqls` (references updated) and moved one cited test (`GameRecordingControllerGraphQlTest`, updated). Locate code by class and member; numbers are hints.

**Path prefixes** (all inside the backend worktree unless marked `C:`):

| Prefix | Path |
|---|---|
| `J:` | `src/main/java/com/wilton/playground/` |
| `T:` | `src/test/java/com/wilton/playground/` |
| `G:` | `src/main/resources/graphql/` |
| `L:` | `/home/kevinlee/workspace/playground/playground-backend-blocked/.superpowers/sdd/blocked/` (logs and the ledger copy of the investigation test) |
| `C:` | `/home/kevinlee/workspace/playground/playground-web-client` (the user's client checkout: read only, never changed) |

## Global Constraints

- **Worktree and branches.**
  - Worktree: `/home/kevinlee/workspace/playground/playground-backend-blocked`. B1a-1 is on `fix/blocked-user-redaction-nulls-game`, today at `main` `2cc8eae2` (#214 merged) with no commits and one untracked file under `src/`, `T:integration/BlockedUserRedactionIntegrationTest.java` (the investigation test).
  - **That file leaves the test source set before anything else** (Task 1 Step 0): it fails today by design, and `./gradlew test` would compile and run it. It is kept at `L:investigation/BlockedUserRedactionIntegrationTest.java.txt`; Tasks 2 and 3 read it from there.
  - PR #214 (B2b-2) is merged and the branch is already at it. Task 1 Step 0 still runs `git merge --ff-only origin/main` in case `main` has moved since: the branch has no commits yet, so this is a fast-forward or a no-op.
  - B1a-2 is cut after B1a-1 merges (Task 5 Step 0): with a clean `git status`, `git fetch origin && git switch -c feat/blocked-user-remove-hidden-and-self-join origin/main`.
  - Diff bases: `L:base-1.txt` (Task 1 Step 0) and `L:base-2.txt` (Task 5 Step 0).
  - Logs go in `L:`. It already exists and is never committed.
- **Working directory.** Every command starts with `cd /home/kevinlee/workspace/playground/playground-backend-blocked &&` and uses absolute paths for logs. A subagent's shell starts in another repository and resets between calls. The client gate (Task 4G Step 2) is the one exception, and it is run by the coordinator.
- **One heavy test run at a time.**
  - Every Gradle test command is written `flock /tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock ./gradlew test --tests '…'` (several `--tests` are allowed). The full suite is `flock /tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock ./gradlew test`. Below, `…/gradle-test.lock` abbreviates that path.
  - If the controller names a different lock in a dispatch (it changes when the machine restarts), use that one. Never run Gradle tests without a lock.
  - Compiling (`./gradlew compileJava compileTestJava`) and `spotlessApply` / `spotlessCheck` take no lock.
  - Pipe every run to `2>&1 | tee L:<name>.log` (written out as the absolute path) and read the log. Never re-run just to grep.
  - A Testcontainers `initializationError` means Docker Desktop is down: run `docker.exe desktop start`, then re-run once. A burst of Cerbos `Connection refused` right after a restart is environmental: re-run once.
- **TDD.**
  - Each task writes its failing tests first and records the RED run.
  - **A test that passes before its change is a guard.** It is marked `guard` in this plan (not in code), and its passing run is recorded in the task's RED log. A test that cannot compile before its task (a new type, field or method) is RED, not a guard.
  - Every non-guard test names the production break it must catch (`catches:`).
  - Each task names **required mutations**. The reviewer applies each by hand, runs the named test under the lock, sees it fail, and reverts with the Edit tool. Mutations are never committed.
- **Full suite before every commit** (a rule of this repository): `…/gradle-test.lock ./gradlew test`, logged as `L:t<N>-all.log`, after the task's targeted GREEN run. It must be fully green: no task commits a failing test. A failure goes back to the task, then one more full run.
- **Checkpoint review (user rule).** After each task's GREEN and before its commit, in this order: a code-simplifier pass, the comment-sicko pass (`.claude/agents/comment-sicko.md`), a code-reviewer pass, then fix rounds. All subagents run on Opus.
- **Editing.**
  - Source edits use the Edit and Write tools only. No `sed -i`, heredocs, scripts, or shell redirection into source files (redirection into `L:` is fine).
  - **Never `git stash`, `git checkout` or `git restore` over work.**
  - Two file operations need the shell, because the tools cannot move or delete: the `mv` of the untracked investigation file in Task 1 Step 0 (with `git status` before and after), and `git rm J:core/controller/BlockedUserRedaction.java` in Task 3.
- **No comments in code.** GraphQL `"""` descriptions are the exception. Javadoc only on the new port interface, which another module implements (the keep-list in `.claude/agents/comment-sicko.md`, as on `GameGroupAccessLookup`).
- **No new log lines.** No decision in this plan asks for one. The existing `GraphQLExceptionAdvice` WARN for `AccessDeniedException` stays as is (PD8).
- **Database.** No change (design D16). If one were needed it would go into `V1__initial_schema.sql` in place; no new Flyway file.
- **Repository names.** Derived query names use `_` at every step into a related or embedded object and nowhere else (`RepositoryQueryNamingConventionsTest`). B1a adds **no** repository method; the port and the self-join check use existing ones (PD4, PD5).
- **Module edges unchanged.** `core` → `user :: dto` (already allowed), `league` → `core :: service` (already allowed). No `package-info.java` change. `ModularityTests` runs in each full suite.
- **Backend `CLAUDE.md`.** `@Autowired` constructors; no wildcard imports or inline fully qualified names; unit tests use `MockitoAnnotations.openMocks(this)`, manual constructor injection, `@Nested`, AssertJ; controller tests extend `AbstractGraphQlTest`; integration tests extend `AbstractIntegrationTest` (recording tests extend `AbstractGameRecordingIntegrationTest`) and create data through mutations; `JdbcTemplate` only to read back state the API does not return.
- **Privacy.** See "Privacy". In short: no exception message, error field, error extension or log line contains an id read from data, a name, a handle, or the key.
- **Git.**
  - `./gradlew spotlessApply` before each commit.
  - Stage explicit paths. Never stage `.claudedoc/` or `.superpowers/`.
  - One commit per task: `git add <paths> && git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`.
  - **If `git add` or `git commit` is denied, report the work as uncommitted with the exact paths and stop; do not retry or work around it.**
- **PR descriptions.** Never link a `.claudedoc` file. End with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Nothing is deployed: "deployed" means merged to `main` and pulled locally.

## Review Focus

Security and privacy items first; each names the test that proves it and its PR.

1. **The handle is not the account id, differs per game and per viewer, and cannot be turned back** (B1a-1).
   - Expected: for one (viewer, game, account) the handle is the same on every read; it changes when any one of the three changes; it is 22 base64url characters and does not contain the decimal account id; under another key the same triple gives another handle (keyed, not an encoding); it is computed from the game id, not the team id.
   - Tests: `HiddenUsersTest.Handle#stableForOneViewerGameAndAccount_differsWhenAnyOneChanges`, `#twentyTwoBase64urlCharacters_noAccountIdInIt`, `#anotherKey_anotherHandle` (Task 1); `GameParticipantControllerGraphQlTest#roster_handleIsComputedFromTheGameId_notTheTeamId`, `BlockedUsersOnSharedGamesIntegrationTest#handle_stableOnOneGame_differsOnAnotherGameAndForAnotherViewer`, `#viewerBlocksRosterMember_hiddenEntryCarriesNoAccountId` (Task 2).
2. **`HiddenUser` stays an id and nothing more** (B1a-1). Test: `SchemaConventionsTest.BlockedUsers#hiddenUser_hasExactlyTheIdField` (Task 4).
3. **A missing, malformed, foreign-game or other-viewer handle gets exactly the same answer: a fixed message, nothing from data** (B1a-2).
   - Expected: `HiddenUserNotFoundError` with `message` = "No one on this team matches that hidden player." and no other field, for: a member who already left, a handle from another game, one from another viewer on the same game, `""`, a non-base64url string, a 21-character string, and the member's decimal account id. The JSON bodies are equal.
   - Tests: `RemoveHiddenUserFromTeamInstanceIntegrationTest#leftForeignOtherViewerAndMalformedHandles_identicalBodies_nothingChanges`; `HiddenUsersTest.AccountFor#*` (Task 5).
4. **Authorization is decided before the handle is compared** (B1a-2).
   - Expected: a plain member holding a real handle (their own view of a teammate they are in a block with) gets the same error as when they remove that teammate by account id: equal `message` and `extensions.classification`, and no `data` for the field (`path` and `locations` differ by mutation name and are not compared). `HiddenUsers.accountFor` is never called.
   - Tests: `GameParticipantServiceImplTest.RemoveHiddenUserFromTeamInstance#denied_neverMatchesAHandle`; `RemoveHiddenUserFromTeamInstanceIntegrationTest#plainMemberWithTheirOwnHandleForABlockedTeammate_sameErrorAsRemovingThemById_teammateStays` (Task 5).
5. **Removal reads the roster under the same lock as removal by account id** (B1a-2).
   - Expected: policy check, then `lockTeamInstanceForRosterAction` (parent lock, standalone game lock, `findWithLockAndRosterById`, policy re-check), then the roster read by a new statement (`findRosterRowsByIdIn`, not the lock statement's own rows, review L1), then `accountFor` over it, then the native delete; both mutations share one private removal method, inside one `@Transactional` public method each.
   - Tests: `GameParticipantServiceImplTest.RemoveHiddenUserFromTeamInstance#matchesAgainstTheLockedRoster_inOrder`, `RemoveHiddenUserFromTeamInstanceIntegrationTest#memberLeftWhileTheRemovalWaited_hiddenUserNotFound` (Task 5).
6. **The self-join refusal looks like every other refusal and names nothing** (B1a-2).
   - Expected: equal `message` and `extensions.classification` to a stranger's refused self-join of a recorded game (`RecordedGameGuardsIntegrationTest.stranger_selfJoin_isForbidden`): FORBIDDEN, "You do not have permission to access this resource.", no `data` for the field.
   - Test: `SelfJoinAcrossABlockIntegrationTest#refusal_sameErrorAsAPolicyRefusal_noIdOrName` (Task 6).
7. **No log line, exception message or error extension contains an id read from data, a name, a handle or the key** (both PRs).
   - Expected: during a removal by handle (success and every not-found case) and a refused self-join, the captured output contains none of: the handle, the hidden member's username or display name, the key; the only `Access denied` line equals the fixed pattern with the internal deny text ("User cannot ADD_USER on team-instance" / "User cannot CREATE on individual-participant").
   - Tests: `RemoveHiddenUserFromTeamInstanceIntegrationTest#outputNamesNoHandleNameOrKey`, `GameParticipantServiceImplTest.RemoveHiddenUserFromTeamInstance#noMatch_hiddenUserNotFound_fixedMessage_nothingRemoved` (Task 5), `SelfJoinAcrossABlockIntegrationTest#refusal_logsOnlyTheFixedDenyText` (Task 6).
8. **The key is never logged, and startup fails without it** (B1a-1).
   - Expected: no key, an empty key and a 31-byte key each fail startup with the fixed message "playground.hidden-user.handle-hmac-key must be at least 32 bytes"; no cause in the chain is a `BindException` (so `BindFailureAnalyzer` cannot print the value, DC3); no message in the chain contains the key; `HiddenUserProperties.toString()` omits it.
   - Tests: `HiddenUserKeyStartupTest#*` (Task 1).
9. **No shut-out, no owner lock-out, no change for a re-add onto your own team, and no way back in by racing a removal** (B1a-2).
   - Expected: "already on this team?" is read by a new statement (`existsByIdAndRoster_Id`) after `lockTeamInstanceForRosterAction` grants the team row lock, the lock removal holds, so a self-add that waited on a removal sees the member gone and is refused. It is never read from the roster the lock statement loaded, which keeps the snapshot taken before the wait (review L1).
   - Tests: `SelfJoinAcrossABlockIntegrationTest#plainPlayerBlocksJoinerFirst_joinSucceeds_eachSeesTheOtherHidden`, `#ownerInABlockWithTheirEditor_addsThemself_succeeds`, `#memberInABlockWithTheOwner_reAddsSelfToTheirTeam_unchangedSuccess`, `#selfAddWaitingOnARemovalByHandle_refusedAfterTheRemovalCommits_staysOff`; `GameParticipantServiceImplTest.SelfJoinOntoATeam#lockThenFreshMembershipReadThenBlockCheck_inOrder` (Task 6).
10. **Anonymous readers and missing context hide no one** (D7, B1a-1). Tests: `BlockedUsersOnSharedGamesIntegrationTest#anonymousReader_publicTeamGame_everyoneIsAUser` (Task 2), `#anonymousReader_publicSinglesGame_everyoneIsAUser` (Task 3), `HiddenUsersTest.Hides#nullContext_hidesNoOne` (Task 1).

---

## Findings (what the code does today, checked now)

| # | Area | Today | Evidence (`7fa12d13`) |
|---|---|---|---|
| K1 | The five call sites | `BlockedUserRedaction.redactIfBlocked` builds an id-only `UserGraphQLDto`. Used only in `GameParticipantController` (`:614` participant, `:648` selfRemovedUsers, `:696` guestAddedBy, `:801` roster) and `GameRecordingController` (`:129` recordedBy). | `J:core/controller/BlockedUserRedaction.java:10-17` |
| K2 | `roster` | `@BatchMapping` → `getRosterInTeamInstances(ids, principal)`, converts, redacts when a context is present; returns `Map<TeamInstanceGraphQLDto, List<UserGraphQLDto>>`. | `GameParticipantController.java:778-805` |
| K3 | `participant` | Builds a guest map, pages users with `Scrollable.unbounded()`, then a `replaceAll` redaction. Returns `Map<IndividualParticipantGraphQLDto, Object>`. | `:558-617` |
| K4 | `selfRemovedUsers` | Gated on a recording and on owner/editor; `getUsers(userIds, Scrollable.ofSize(n), principal)` with an empty guard; `.filter(Objects::nonNull)`. | `:619-663` |
| K5 | `guestAddedBy` | **No empty guard**; `Scrollable.ofSize(userIds.size())`; `HashMap` result. | `:684-704` |
| K6 | `recordedBy` | Has an `isEmpty` guard; redacts at `:129`. | `GameRecordingController.java:113-138` |
| K7 | Participant DTOs | `TeamInstanceGraphQLDto` and `IndividualParticipantGraphQLDto` are classes with setters. Only creators in main code: `TeamInstanceToTeamGraphQLDto` and `IndividualParticipantToIndividualParticipantGraphQLDto` (`WebConfiguration:262`, `:222`); every other path goes through `ConversionService`. `TeamInstance.game` and `IndividualParticipant.game` are LAZY `@ManyToOne`, so `getGame().getId()` answers from the proxy. | `J:core/controller/dto/`, `J:core/controller/converter/`, `TeamInstance.java:34-36`, `IndividualParticipant.java:30-32` |
| K8 | Removal by account id | `@Transactional removeUserFromTeamInstance`: `authorizeRosterActionUnlocked(…, List.of(userId))`, `lockTeamInstanceForRosterAction`, `accountsBefore`, native delete, `recordLeaves`, `endLivestreamByUserAndGame`, `publishAfterCommit(TeamRosterUpdatedEvent)`, `getTeamInstanceStrict`. | `GameParticipantServiceImpl.java:1021-1038` |
| K9 | The lock | `lockTeamInstanceForRosterAction`: `findGameIdById`, `gameWriteGate.lockParentsOf`, `lockStandaloneGames`, `findWithLockAndRosterById` (`SELECT … FOR UPDATE`), policy re-check with the **locked** roster ids, `parentLock.requireWritable(ROSTER)`. | `:1091-1121` |
| K10 | No target | `RosterResources.teamInstancePerTarget` with an empty target list builds one check with `target_user_id = null`; `ResourceAttributeEnrichers.teamInstanceContext` omits the attribute. In `team_instance.yaml` only the `game_owner`, `game_editor`, `game_group_admin`, `game_league_admin` rules of `remove_user` pass without it. | `RosterResources.java:45-60`; `ResourceAttributeEnrichers.java:224-254`; `cerbos/policies/team_instance.yaml` |
| K11 | Deny text | `rosterActionDenied` / `UserRosterCommands.authorize` → `"User cannot " + action + " on " + kind`. `GraphQLExceptionAdvice.handleAccessDeniedException` answers FORBIDDEN with the **fixed** client message "You do not have permission to access this resource." and logs WARN `"Access denied at path {}: {}"` with the internal text. | `GameParticipantServiceImpl.java:1262-1268`; `UserRosterCommands.java:525-538`; `GraphQLExceptionAdvice.java:40-48` |
| K12 | Self-join paths | `addUserToTeamInstance`, `addUsersToTeamInstance` (`assertMayAddUsers` → `lockedTeamAdd` → `admitToTeams`) and `addIndividualParticipant(s)` (`assertMayAddIndividuals` → `lockedGame` → `admitIndividuals`). `refuseMissingOrBlocked` checks only newcomers other than the caller (`addedBySomeoneElse` removes the roster and the caller). `GameAccess(scope, ownership, invitees)` already holds `GameOwnership(ownerId, editorIds)` and `GameAuthScope(…, leagueId, groupId, …)`. Create and update paths are allowed by Cerbos for organizers only. | `UserRosterCommands.java:108`, `:123-161`, `:278-300`, `:479-499`, `:501-523` |
| K13 | `GameAuthScope` | A **package-private** record in `core.service.impl`. | `J:core/service/impl/GameAuthScope.java` |
| K14 | Port precedent | `GameGroupAccessLookup`, `GameLeagueAccessLookup` in `core.service` with Javadoc "Defined in core and implemented by the leagues module"; implemented by `LeaguePrincipalAttributeContributor` (`@Component`), which holds `OrganizationAdminRepository`, `LeagueMembershipRepository`, `GroupMembershipRepository`, `LeagueTeamRepository`, `LeagueRepository`. Its `loadAdminLeagueIds` = active league ADMIN members plus active admins of the league's organization. | `J:core/service/GameGroupAccessLookup.java`; `J:league/security/LeaguePrincipalAttributeContributor.java:25-106` |
| K15 | Admin queries that exist | `LeagueMembershipRepository.findByLeagueIdAndRoleAndDepartedAtIsNull(Long, LeagueRole)` (`:31`), `OrganizationAdminRepository.findByOrganizationIdAndDepartedAtIsNull(Long)` (`:17`), `GroupMembershipRepository.findByGroupIdAndRoleAndDepartedAtIsNull(Long, GroupRole)` (`:31`). `league.organization_id` is NOT NULL (V1 `:1381`); a game has a league or a group, never both (V1 `:1725`). | repositories named; `V1__initial_schema.sql` |
| K16 | Key precedent | `IcalProperties` validates "at least 32 bytes" in the record's compact constructor and overrides `toString`; `IcalFeedTokenCodec` calls `Mac.getInstance` per token and maps `GeneralSecurityException` to `IllegalStateException("HMAC computation failed")`. `IcalPropertiesTest` checks exception messages with `ApplicationContextRunner`, not the failure analyzer's output. | `J:league/ical/config/IcalProperties.java`; `IcalFeedTokenCodec.java`; `T:league/ical/config/IcalPropertiesTest.java:90-107` |
| K17 | Bind failures print the value | Spring Boot 4.2.0 `BindFailureAnalyzer` prints `Property: …` and `Value: "…"` from the `BindException`'s `ConfigurationProperty`; `Binder.handleBindError` attaches it for any exception thrown while binding, including a record constructor's. | `spring-boot-4.2.0.jar` bytecode (`javap`) |
| K18 | Keys in config | `application-local.yaml:38-40` holds the iCal key, nested; `AbstractIntegrationTest.java:76` sets it in `@DynamicPropertySource`; `application-dev.yaml` and `application-prod.yaml` set no key. `.github/workflows/deploy-dev.yml` (manual dispatch) deploys the dev profile to a dev host. Actuator exposes only `health`. | files named |
| K19 | Slices | `AbstractGraphQlTest` imports `GraphQLConfig`, `ResultUnionTypeResolverConfiguration`, `TestGraphQlConfiguration`, `GraphQLExceptionAdvice`; 42 `@GraphQlTest` classes extend it. `GameParticipantControllerGraphQlTest` and `GameRecordingControllerGraphQlTest` mock `ConversionService`, so they hand-build DTOs. | `T:common/graphql/AbstractGraphQlTest.java:31-36` |
| K20 | The User-typed fields | 83 fields are typed `User`, a union containing `User`, or `Node` (the one interface `User` implements): 82 plus `Edge.node`. There is no `Query.node`. B1a adds none. | graphql-js over the concatenated SDL (scratch `b1a-schema-now.graphqls`); confirmed by the review |
| K21 | Convention lists | `SchemaConventionsTest.ArchivedFreeze.gameWriteUnions_carryGameReadOnlyError` (`:821-868`) lists write unions by name; `MutationAuthentication.everyMutationMappingCarriesPreAuthorize` (`:478`); `TypeResolution` (`:968-1089`) scans main classes with `ClassPathScanningCandidateComponentProvider`, which skips non-static inner classes. | `T:configuration/graphql/SchemaConventionsTest.java` |
| K22 | PR #214 (B2b-2) | Branch head `4e1b8a0b`, 4 commits over `7fa12d13`, 13 files. Touches `G:game.graphqls` (adds a line to the `GuestParticipant` type description, rewrites `CurrentUser.guests`, adds `GamePlayerInput.guestId`), `GameRecordingControllerGraphQlTest` (hunks near `:117-120`, `:326-395`), `AbstractGameRecordingIntegrationTest` (`LogPlayer` gains `guestId`; factories unchanged in use). Its `GuestReuseIntegrationTest` selects `CurrentUser.guests … addedBy { id }` (`:23`) and asserts it is the owner (`:192`). | `git diff 7fa12d13..4e1b8a0b` in `playground-backend-b2b` |
| K23 | **A self-add by someone already on the game, today** | Team, planned game: the policy passes (self rule), `GameParticipantServiceImpl.addUserToTeamInstance` inserts with `ON CONFLICT DO NOTHING` and returns the team as a success; a `TeamRosterUpdatedEvent` is still published (`GameParticipantServiceImpl.java:970-992`; `TeamInstanceRepository.java:78-108`). Team, recorded game (**organizers only**; a non-organizer's self-add to a recorded game is refused by policy first, `team_instance.yaml:55`): `admitToRecordedTeams` counts only accounts not on that team before, so the re-add is a success with no change (`UserRosterCommands.java:415-460`). Singles, recorded game (**organizers only**; `individual_participant.yaml:43`): `admitIndividuals` → `InvalidInputError DUPLICATE_PLAYER` (`UserRosterCommands.java:383-387`). So for a non-organizer, which is all D22 concerns, only planned games matter. Singles, planned game: the `individual_participant` self rule has no membership condition (`individual_participant.yaml:31-43`), so the policy passes; `createIndividualParticipant` saves a second row, which the unique index `individual_participant_game_user_uq` (V1 `:439-441`) rejects; the `DataIntegrityViolationException` is not caught by `addGameParticipant` (`GameParticipantController.java:171-207`) and becomes the top-level BAD_REQUEST "Bad request" (`GraphQLExceptionAdvice.java:73-85`). That handler logs at ERROR with the exception, whose PostgreSQL detail carries `Key (game_id, user_id)=(…)` (found, not fixed: B1a-2 "Not in this pull request"). | files named |
| K24 | The client contract helper | Builds its schema from `git show HEAD:schema.graphqls`, so only a **committed** schema is read. | `C:__tests__/helpers/schema-contract.ts:5-10` |
| K25 | The client sync recipe | `"schema:sync": "BK=../playground-backend; git -C $BK ls-files src/main/resources/graphql | LC_ALL=C sort | while read f; do cat \"$BK/$f\"; done > schema.graphqls && npx -y prettier@3.5.3 --parser graphql --write schema.graphqls"`: it sets `BK` itself, relative to the checkout. The client has no git hooks (`.git/hooks` has samples only, no `core.hooksPath`, no `.husky`). | `C:package.json:14` |
| K26 | Contract tests that fail on today's `roster` selection against the new SDL | `C:__tests__/hooks/use-game-subscription.test.ts:114-120` validates the whole subscription document, which selects `roster: userRefFragment` (`C:src/hooks/use-game-subscription.ts:89`). Contract-test files today: `__tests__/lib/graphql-fragments.test.ts`, `__tests__/hooks/use-game-subscription.test.ts`, `__tests__/hooks/use-notification-subscription.test.ts`, and five action tests (`[locale]/settings`, `[locale]/upload`, `[locale]/chat`, `components/notification`, `[locale]/game/actions.test.ts`). | `grep -rln schema-contract __tests__` at `C:` `c4cdb32` |
| K27 | Group games can be made PUBLIC | `GameServiceImpl` update sets `visibility` with no group restriction. | `GameServiceImpl.java:521-528` |
| K28 | `unfollowUser` returns any user | With no follow, `FollowController.unfollowUser` loads the target through `getUserStrict` and returns the full `UserGraphQLDto`, also across a block; so `UnfollowUserResponse.user` is reachable in a block. | `J:user/controller/FollowController.java:170-188` |
| K29 | Logged-game notification fixtures | `NotificationIntegrationTest` extends `AbstractIntegrationTest` with no logging helpers; the added-to-game notification tests and helpers are in `AccountHoldersOnLoggedGamesIntegrationTest` (extends `AbstractGameRecordingIntegrationTest`, `assertAddedToGame` `:681`). | files named |
| K30 | `UserRosterCommandsTest` fixture | `GAME_ID` resolves to `new GameOwnership(OWNER_ID, List.of())`, no editor (`:225`); `selfAdd_runsNoBlockQuery` (`:600-610`) makes four self-adds in D22's scope plus a `createTeamInstance`. | `T:core/service/impl/UserRosterCommandsTest.java` |

## Design corrections

| # | Design says | This plan does | Why |
|---|---|---|---|
| DC1 | D22: refuse when "the caller is among the newcomers" and in a block with any organizer. | **Also exempt a caller who is an organizer** (owner, editor, parent admin). | Applied literally, an owner adding themselves while in a block with their own editor or a league/group admin is refused, so an editor or admin could shut the owner out of the owner's own game. The loop D22 closes ("join, block the owner, removed, rejoin") needs a non-organizer. Organizer status comes from rows the joiner cannot write. |
| DC2 | D22: port `GameParentAdmins.adminIds(GameAuthScope)`. | `Set<Long> adminIds(@Nullable Long leagueId, @Nullable Long groupId)`. | `GameAuthScope` is package-private in `core.service.impl` (K13). |
| DC3 | D6: `@Validated` record with `@NotBlank`, "validated at startup as `IcalProperties` does". | `HiddenUserProperties` is a plain record with no checks and a `toString` that omits the key; `HiddenUsers`' constructor rejects a missing or short key with a fixed `IllegalStateException`. | A check while binding (annotation or compact constructor) fails inside `Binder`, and `BindFailureAnalyzer` then prints the property **value** at startup (K17). The iCal key has the same exposure: listed under B1a-1 "Not in this pull request". |
| DC4 | D22, E15: the refusal is "a FORBIDDEN error with the fixed message `User cannot ADD_USER on team-instance`". | The client sees "You do not have permission to access this resource."; the internal text goes only to the existing WARN line. Singles self-joins use their own deny text, "User cannot CREATE on individual-participant". | K11. Either way the error is the same as every policy refusal, which is D22's intent. |
| DC5 | D6 resolver table: `guestAddedBy` keeps "the same empty guard". | Adds the guard. | There is none today (K5). |
| DC6 | D3 places `HiddenUserNotFoundError` with the mutation in `game.graphqls`. | In `G:errors.graphqls`, beside the related `TeamInstanceNotFoundError`. | Keeps the two errors of the team mutations together. (Error types are not all in `errors.graphqls`: `game.graphqls:1450-1466` defines five.) |
| DC7 | D3 writes `HiddenUser` with 2-space indentation. | 4 spaces. | `G:user.graphqls` uses 4. |
| DC8 | D8: "82 fields … plus `Edge.node` and any `Query.node`". | 83 entries; no `Query.node` exists. | K20. |
| DC9 | D8: `UnfollowUserResponse.user` is `NOT_REACHABLE_IN_A_BLOCK` ("follow refused in a block"). | `SHOWN`. | It is reachable in a block (K28). |
| DC10 | D18: commit the investigation tests failing first. | The RED run is recorded in `L:`; the investigation file is moved out of the test source set until its tests pass, and lands in Tasks 2 and 3 with the fixes. | This repository runs the full suite green before every commit. |
| DC11 | D18: `HiddenUserPropertiesTest`. | `HiddenUserKeyStartupTest` in `T:user/config/`. | The check moved to the bean (DC3). |
| DC12 | D22: refuse whenever the caller "is among the newcomers of their own request". | **Teams:** skip the refusal only for a re-add onto the team the caller is already on, decided under the team row lock of `lockTeamInstanceForRosterAction` (authorization, then the lock, then "already on this team?" by a new statement after the lock, `existsByIdAndRoster_Id`, never from the roster the lock statement loaded, PD5 and review L1, then the block check); that re-add gets today's answer (a success with no change, K23). A member of **another** team of the same game who self-adds to a second team is not on that team, so the block check applies: refused with the generic FORBIDDEN error, and they stay on their own team (without a block they get today's answer: a success that puts them on both teams of a planned game, by reading `admitToTeams` and `team_instance.yaml:43-55`). **Singles: no exemption**: a self-add by someone in a block with an organizer is refused whether or not they already have a side. | The requested ids are not filtered by the current roster (review m10), so a double tap or retry onto your own team would be refused for the first time. Deciding membership before the lock reopened the rejoin loop (re-check N1); under the lock removal holds, it cannot. Singles: a re-add is already an error today (BAD_REQUEST from the unique index, K23), so nothing that works stops working; the refusal tells them nothing a refused new joiner does not learn; and with no membership check there is no check-then-act gap, while singles add and removal on a league or group game share no exclusive lock to decide under. This is the **seventh departure** from D22's text (with DC1, DC2, DC4 and CT5). |

## Decisions (this plan's)

- **PD1. Branch bases.** #214 is merged and the branch is at `2cc8eae2`; Task 1 Step 0 confirms it and fast-forwards if `main` moved. B1a-1 resolves the one textual conflict (the `GuestParticipant` type description) by writing the text in "SDL diff (B1a-1)", which keeps #214's sentence. Task 5 Step 0 cuts B1a-2 from `main` after B1a-1 merges.
- **PD2. The key** (B1a-1).
  - `playground.hidden-user.handle-hmac-key`, read as UTF-8 bytes, at least 32 bytes.
  - `record HiddenUserProperties(String handleHmacKey)` in `J:user/config/`, `@ConfigurationProperties(prefix = "playground.hidden-user")`, `toString()` returns `"HiddenUserProperties[handleHmacKey=<redacted>]"`.
  - `@Configuration(proxyBeanMethods = false) @EnableConfigurationProperties(HiddenUserProperties.class) class HiddenUserConfiguration` in `J:user/config/`.
  - `HiddenUsers(HiddenUserProperties)` throws `IllegalStateException("playground.hidden-user.handle-hmac-key must be at least 32 bytes")` for null, empty or short. It keeps a `SecretKeySpec`, never the string.
  - Values (obviously fake, fixed test strings): local `local-only-throwaway-hidden-user-handle-key-0123456789` (`application-local.yaml`, nested `hidden-user:` / `handle-hmac-key:` beside the `ical:` block); integration `integration-test-hidden-user-handle-key-0123456789` (`AbstractIntegrationTest` `@DynamicPropertySource`); slices `graphql-slice-test-hidden-user-key-0123456789` (`AbstractGraphQlTest` `@TestPropertySource`). Dev and prod set none, like the iCal key.
- **PD3. `HiddenUsers` API** (D6, with DC3).
  - B1a-1 (Task 1):
    - `static boolean hides(Long userId, @Nullable BlockedUserContext context)`: `BlockedUserContext.orEmpty(context).isBlocked(userId)`.
    - `static Set<Long> shown(Collection<Long> userIds, @Nullable BlockedUserContext context)`: the ids `hides` keeps, as a new `LinkedHashSet`.
    - `Object onGame(UserGraphQLDto user, Long gameId, @Nullable PlaygroundPrincipal viewer, @Nullable BlockedUserContext context)`: the user, or `new HiddenUserGraphQLDto(handle(...))`. When hiding, `Objects.requireNonNull(gameId, "gameId")` and `requireNonNull(viewer, "viewer")`.
    - `List<Object> playersOnGame(List<UserGraphQLDto> users, Long gameId, …)`: kept users in order, then one hidden entry per dropped user, in input order (D4).
    - `handle` is private. **`Mac.getInstance("HmacSHA256")` and `init` on every call**, as `IcalFeedTokenCodec` does; never a shared `Mac` field (a `Mac` is not thread-safe). `GeneralSecurityException` → `IllegalStateException("HMAC computation failed")`.
  - B1a-2 (Task 5): `Optional<Long> accountFor(String hiddenUserId, Long gameId, Collection<Long> candidates, PlaygroundPrincipal viewer)`: skips the viewer's own id (you are never hidden from yourself); computes each candidate's handle and compares the ASCII bytes with `MessageDigest.isEqual`; returns the one match or empty. Empty or malformed input matches nothing; null cannot arrive (`hiddenUserId: ID!`). It matches every candidate, hidden from the viewer now or not.
- **PD4. Port for D22** (B1a-2). `core.service.GameParentAdmins` (Javadoc as K14's precedent): `Set<Long> adminIds(@Nullable Long leagueId, @Nullable Long groupId)`. `LeaguePrincipalAttributeContributor` implements it with existing queries only:
  - league: `findByLeagueIdAndRoleAndDepartedAtIsNull(leagueId, ADMIN)` user ids, plus `leagueRepository.findById(leagueId)` → `organizationId` → `findByOrganizationIdAndDepartedAtIsNull` user ids (the set Cerbos' `game_league_admin` grants from, K14);
  - group: `findByGroupIdAndRoleAndDepartedAtIsNull(groupId, ADMIN)` user ids;
  - neither: empty set, no query.
- **PD5. D22 placement** (B1a-2). One package-private `@Component SelfJoinAcrossABlock` in `core.service.impl` (dependencies `FollowService`, `GameParentAdmins`) with `void refuse(GameAuthScope scope, GameOwnership ownership, Long callerId, String denyMessage)`:
  1. organizers = non-null `ownerId` + `editorIds` + `gameParentAdmins.adminIds(scope.leagueId(), scope.groupId())`; return if the caller is among them (DC1);
  2. return if `followService.blockedAmong(Set.of(callerId), organizers)` is empty;
  3. throw `AccessDeniedException(denyMessage)` (DC4).
  - **Singles** (`UserRosterCommands.addIndividualParticipant`, `addIndividualParticipants`): right after `assertMayAddIndividuals` and before `lockedGame`, if the requested ids contain `principal.id()`, call `refuse(game.scope(), game.ownership(), principal.id(), "User cannot CREATE on individual-participant")`. No membership check (DC12).
  - **Teams** (`GameParticipantServiceImpl.addUserToTeamInstance`, `addUsersToTeamInstance`): right after `lockTeamInstanceForRosterAction` returns and before the insert, a private `refuseSelfJoinOntoTeam(TeamInstance locked, Collection<Long> userIds, PlaygroundPrincipal principal)` returns unless `userIds` contains `principal.id()`; then it reads membership with a **new statement**, `teamInstanceRepository.existsByIdAndRoster_Id(teamInstanceId, principal.id())` (existing; this method already calls it), and returns if that is true; only then it calls `refuse(GameAuthScope.of(game), gameOwnershipResolver.resolve(gameId), principal.id(), rosterActionDenied(ADD_USER))`. So the order is authorization (`assertMayAddUsers`, and the re-check inside the lock helper), the team row lock, "already on this team?" by the fresh read, the block check (DC12). **Never decide from `locked.getRoster()`** (review L1): `findWithLockAndRosterById` is one statement, the team row joined to its members with `FOR UPDATE`; under READ COMMITTED a statement that waited on the row lock returns the snapshot it took before waiting, and removal deletes only the membership row (it never updates `team_instance`), so a self-add that waited on a removal would still see the removed member. The new statement takes a new snapshot after the lock is granted, and the caller now holds the lock, so no removal lands between it and the insert. The membership read runs only for a self-add, and the ownership read and block query only for a self-join onto a team the caller is not on. The team row lock is held for that one indexed block query longer, as removal holds it for its own steps.
  - Not added to create/update paths: only organizers pass their policy (K12), and organizers are exempt.
  - A policy-denied call never reaches the block query (keeps `denied_neverQueriesBlocks`; on the team path the policy refuses before the lock is taken).
  - The block query itself is not locked against the `follow` table: a block made between the check and the insert is the T9 case. Membership of the team is decided under the lock removal takes, so a self-add that waited on a removal by handle sees the member gone and is refused (re-check N1).
  - `UserRosterCommands` and `GameParticipantServiceImpl` gain a `SelfJoinAcrossABlock` constructor parameter.
- **PD6. Removal by handle** (B1a-2).
  - `GameParticipantService.removeHiddenUserFromTeamInstance(Long teamInstanceId, String hiddenUserId, PlaygroundPrincipal principal)`, **`@Transactional`, as `removeUserFromTeamInstance`** (the lock takes `SELECT … FOR UPDATE`, K9).
  - Impl: `authorizeRosterActionUnlocked(teamInstanceId, REMOVE_USER, List.of(), principal)`; `lockTeamInstanceForRosterAction(teamInstanceId, principal, REMOVE_USER, List.of())`; roster ids by a new statement after the lock, `teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId))` (non-null user ids), never `locked.getRoster()`, whose rows come from the snapshot the lock statement took before it waited (review L1); `hiddenUsers.accountFor(hiddenUserId, gameId, rosterIds, principal)`; empty → `throw new HiddenUserNotFoundException()`; match → a private `removeLocked(TeamInstance locked, Long userId, PlaygroundPrincipal principal)` that `removeUserFromTeamInstance` also calls (accountsBefore, delete, recordLeaves, end livestream, event, `getTeamInstanceStrict`). `removeLocked` is called only from the two `@Transactional` public methods.
  - `HiddenUserNotFoundException` (`J:core/exception/`, beside `PlayerLeftGameException`): a `RuntimeException` with the fixed message "No one on this team matches that hidden player." and no fields. Not `ResourceNotFoundException`, whose message would echo the handle.
  - `GameParticipantServiceImpl` gains a `HiddenUsers` constructor parameter (core → `user :: dto`, allowed).
  - Controller: `@PreAuthorize("isAuthenticated()") @MutationMapping removeHiddenUserFromTeamInstance(@Argument RemoveHiddenUserFromTeamInstanceInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal)` maps the team to `RemoveHiddenUserFromTeamInstanceResponseGraphQLDto` (setting `sportType` as `removeUserFromTeamInstance` does), `ResourceNotFoundException` → `TeamInstanceNotFoundError` (via `mapTeamOrUserNotFound`; only the team can be missing here), `HiddenUserNotFoundException` → `new HiddenUserNotFoundError(e.getMessage())`, `GameReadOnlyException` → `GameReadOnlyError`.
  - DTOs: `record RemoveHiddenUserFromTeamInstanceInputGraphQLDto(Long teamInstanceId, String hiddenUserId)`, `record RemoveHiddenUserFromTeamInstanceResponseGraphQLDto(TeamInstanceGraphQLDto teamInstance)` in `J:core/controller/dto/`; `record HiddenUserNotFoundError(String message)` in `J:core/controller/dto/error/`.
- **PD7. Resolvers** (D6 table, with DC5; B1a-1). `roster` returns `Map<TeamInstanceGraphQLDto, List<Object>>` through `playersOnGame(…, team.getGameId(), …)` (Task 2); `participant` passes each `UserGraphQLDto` through `onGame(…, dto.getGameId(), …)` (Task 3); `selfRemovedUsers`, `guestAddedBy`, `recordedBy` load only `HiddenUsers.shown(ids, ctx)` and skip `getUsers` when that is empty (Task 3). `GameParticipantController` takes `HiddenUsers` in its constructor; `GameRecordingController` uses only the static `shown` and takes no new parameter.
- **PD8. Logging.** No new line. The advice's WARN for denied calls already carries only the path and the fixed internal text; Review Focus 7 pins it.
- **PD9. Two pull requests**, cut after Task 4 (coordinator ruling; see the table at the top).
- **PD10. The investigation test.** Moved to `L:investigation/BlockedUserRedactionIntegrationTest.java.txt` in Task 1 Step 0. Task 2 writes `T:integration/BlockedUsersOnSharedGamesIntegrationTest.java` from it with the roster tests and the one recording test that passes today; Task 3 adds the four tests that need the singles and attribution fixes. The selection constant becomes `roster { __typename ... on User { %1$s } ... on HiddenUser { id } }`; the singles selection gains `... on HiddenUser { id }` in Task 3 (it is invalid before Task 3's SDL).

## Privacy

- **What a hidden entry carries.** `__typename` and `id` (the handle). No `User` resolver can run for it (D2); `hiddenUser_hasExactlyTheIdField` keeps it that way.
- **The handle.** HMAC-SHA256 under the server key of (viewer, game, account), 16 bytes, base64url. Not the account id, not derivable from it without the key, different per game and per viewer, never stored, never logged.
- **Errors.** `HiddenUserNotFoundError.message` is one fixed string for every not-found case; the error has no other field. `TeamInstanceNotFoundError` carries only the team id the caller sent (as today). The self-join refusal is the generic FORBIDDEN error.
- **Exceptions.** `HiddenUserNotFoundException` has a fixed message; the key checks and the HMAC failure have fixed messages; `requireNonNull` messages name a parameter, not a value.
- **Logs.** No new line (PD8). The handle is never passed to a logger, an exception or an event.
- **The key.** Only in `application-local.yaml` (a throwaway local value), the test base classes (fake fixed strings), and the environment for any future deployment. `HiddenUserProperties.toString()` omits it; startup failures never print it (DC3).
- **What a refused self-join tells the joiner.** That they are in a block with one of the game's organizers (design §8, accepted). Not which one, not the direction.
- **Not protected** (design §8): the signed-out view of public games; guest ids repeating across games (F8); lookups by an account id already held (F4); fields elsewhere (F5); elimination.

## Owner questions (for the PR descriptions; the plan builds every default)

Within each PR, ordered by how much would have to be redone if the owner answers against the default (design §4 orders them by product weight instead).

**B1a-1:**
1. **Q6. Accept that a blocked person's `User` is no longer readable through a roster (reversing what #190 pinned)?** Default: accept. Otherwise: B1a-1 becomes "show everyone in full" (delete the redaction, return the loaded user); Tasks 1–3 and most of Task 4's map are thrown away, and B1a-2's removal by handle loses its reason.
2. **Q1. Show a "Hidden player" in the person's place, or nothing?** Default: a hidden entry for roster and singles, null for attributions, left out of the self-removed list. Otherwise: `GameUser` and the roster change go; Task 2 is redone to drop hidden members; B1a-2's Task 5 is redone as a team-level "remove every member hidden from me" mutation (design §5).
3. **Q5. Should an organizer see by name the people they themselves blocked?** Default: no. Otherwise: `HiddenUsers` needs the block's direction and the viewer's organizer status per game (about +150 lines in Tasks 1–3).
4. **Q3. Should the hidden entry look the same in both directions?** Default: yes. Otherwise: add `HiddenUser.blockedByYou: Boolean!` (about +20 lines in Tasks 1–2; Task 4's `hiddenUser_hasExactlyTheIdField` changes).

**B1a-2:**
1. **Q2. May an organizer remove a hidden member?** Default: yes, by handle. Otherwise: Task 5 is dropped, and Task 6 loses its reason, since nobody can be removed to rejoin.
2. **Q4. May someone in a block with a game's organizers self-join it?** Default: no (D22, organizers only, joins only). Otherwise: Task 6 is dropped and `DirectAddAdmissionIntegrationTest`'s flipped test is restored.

## Conflict table

Every place this plan departs from the design, or the design from the code.

| # | Where | Design | Code or plan | Resolution | Reason |
|---|---|---|---|---|---|
| CT1 | D22 | Refuse every self-join across a block with an organizer. | An organizer adding themselves would be refused. | Exempt organizers (DC1). | Changes what is built; prevents an editor or admin shutting the owner out. |
| CT2 | D22 | `adminIds(GameAuthScope)`. | `GameAuthScope` is package-private. | `adminIds(leagueId, groupId)` (DC2). | Cannot compile across modules. |
| CT3 | D6 | `@Validated @NotBlank` properties. | Bind failures print the value (K17). | Check in the bean (DC3). | Key would reach startup output. |
| CT4 | D22, E15 | Client sees "User cannot ADD_USER on team-instance". | Client sees the advice's fixed text (K11). | Tests compare `message` and classification (DC4). | Factual slip; no build change. |
| CT5 | D22 | One deny message. | Singles self-join is `CREATE` on `individual-participant`. | Each path keeps its own (PD5). | Same error for the client. |
| CT6 | D6 table | `guestAddedBy` "same empty guard". | No guard (K5). | Add it (DC5). | Needed for `getUsers` not called. |
| CT7 | D3 | Error type with the mutation. | — | `errors.graphqls` beside `TeamInstanceNotFoundError` (DC6). | Keeps related errors together. |
| CT8 | D3 | 2-space `HiddenUser`. | `user.graphqls` is 4-space. | DC7. | Convention. |
| CT9 | D8 | 82 + `Edge.node` + maybe `Query.node`. | 83, no `Query.node`. | DC8. | Counted. |
| CT10 | D8 | `UnfollowUserResponse.user` not reachable. | Reachable (K28). | `SHOWN` (DC9); the leak is a follow-up. | Honest classification. |
| CT11 | D18 | Failing-first commit. | Full suite green before every commit. | RED log only; investigation file kept outside the source set (DC10). | Repository rule. |
| CT12 | D18 | `HiddenUserPropertiesTest`. | Check lives in the bean. | `HiddenUserKeyStartupTest` (DC11). | Follows CT3. |
| CT13 | D6 | `accountFor` over "every current member". | — | Also skips the viewer's own id (PD3). | You are never hidden from yourself; costs nothing. |
| CT14 | D19 | Not-found answer unspecified as an exception. | `ResourceNotFoundException` echoes its id argument. | New `HiddenUserNotFoundException` with a fixed message (PD6). | No handle in any message. |
| CT15 | D15 | One PR, ~2,450 lines. | ~3,675 lines in two PRs. | Size sections; coordinator's two-PR ruling. | The investigation file is new to git (~430 lines), plus the port, startup test, service and command unit tests and the review's added tests. |
| CT16 | D14 / #214 | B2b-2 edits the `GuestParticipant` description that D3 rewrites. | #214 adds "Only that account can reuse it…" after "addedBy is the account that added the guest." | Keep #214's sentence, reworded to stand without the dropped one. | Textual conflict resolved by landing after #214. |
| CT17 | D18 | Notification path test reaches `AddedToGameNotification.game…roster`. | That notification needs a logged game; logging fixtures live in `AccountHoldersOnLoggedGamesIntegrationTest` (K29). | The test goes there (Task 4). | Fixtures exist there. |
| CT18 | D22 | Refuse when the caller is among the requested ids. | Requested ids include a caller already on the game (K23). | Teams: a re-add onto the caller's own team, decided under the team row lock, gets today's answer; a self-add to another team of the game is checked. Singles: no exemption (DC12). | Seventh departure from D22; a double tap or retry onto your own team must not start failing, and membership decided before the lock would reopen the rejoin loop (N1); a singles re-add is an error today. |
| CT19 | D15 | Hidden shape and removal in one PR, so the seat-holding hole never reaches `main`. | — | Two PRs (PD9). | Coordinator ruling; nothing is deployed, so the window exposes no one. |

## Order with other work

- **PR #214 (B2b-2) first: merged** (`main` `2cc8eae2`, the same tree as the branch head `4e1b8a0b` K22 read). B1a-1 starts from it. Files both touch:
  - `G:game.graphqls`: the `GuestParticipant` type description (textual conflict, CT16). #214's other hunks (`CurrentUser.guests`, `GamePlayerInput.guestId`) are not touched by B1a.
  - `T:core/controller/GameRecordingControllerGraphQlTest.java`: #214 near `:117-120`, `:326-395`; B1a-1 rewrites `recording_recordedBy_blockedUser_isRedactedToId`, now at `:483-508` (was `:418-443`). Separate hunks.
  - `T:integration/AbstractGameRecordingIntegrationTest.java`: #214 edits `LogPlayer`; B1a only uses `account`, `loggedPublic`, `named`, `me`, `guest`, `player`, `mutation`, `map`. No B1a edit.
  - #214's `GuestReuseIntegrationTest` selects `CurrentUser.guests … addedBy { id }` and asserts it (K22). After Task 3 `addedBy` is a nullable `User`; the selection stays valid and your own guests are never hidden, so it stays green. It is in Task 3's GREEN run.
- **Client C1a before B1a-1 merges.** Checked in Task 4G Step 2. (The client plan split C1 in two: C1a, rosters, singles sides and the stats filter, must merge before B1a-1; C1b, editors and invitations, before B1b. Wherever this plan says "C1" it means C1a.)
- **B1a-2 after B1a-1 merges.** No client gate (additive SDL). Client C2a follows B1a-2 (it needs the mutation).
- **After B1a:** B1b, B2b-3 (adds `GameTag.addedBy → NULL_WHEN_HIDDEN` to the guard), the W2a PR that selects `selfRemovedUsers`.

---

# Part 1. B1a-1: hidden entries and the guard

## File map (B1a-1)

| File | Task | Change |
|---|---|---|
| `J:user/controller/dto/HiddenUserGraphQLDto.java` | 1 | new `record HiddenUserGraphQLDto(String id)` |
| `J:user/controller/dto/HiddenUsers.java` | 1 | new bean (PD3, B1a-1 part) |
| `J:user/config/HiddenUserProperties.java` | 1 | new record (PD2) |
| `J:user/config/HiddenUserConfiguration.java` | 1 | new `@EnableConfigurationProperties` |
| `src/main/resources/application-local.yaml` | 1 | key beside the iCal block |
| `T:integration/AbstractIntegrationTest.java` | 1 | key in `@DynamicPropertySource` |
| `T:common/graphql/AbstractGraphQlTest.java` | 1 | `@Import` `HiddenUsers`, `HiddenUserConfiguration`; `@TestPropertySource` key |
| `T:user/controller/dto/HiddenUsersTest.java` | 1 | new |
| `T:user/config/HiddenUserKeyStartupTest.java` | 1 | new |
| `G:user.graphqls` | 2 | `HiddenUser`, `GameUser` |
| `G:game.graphqls` | 2, 3 | roster (2); participant, `IndividualParticipantWho`, recordedBy, `GuestParticipant`, selfRemovedUsers (3) |
| `J:core/controller/dto/TeamInstanceGraphQLDto.java`, `J:core/controller/converter/TeamInstanceToTeamGraphQLDto.java` | 2 | `gameId` |
| `J:core/controller/dto/IndividualParticipantGraphQLDto.java`, `J:core/controller/converter/IndividualParticipantToIndividualParticipantGraphQLDto.java` | 3 | `gameId` |
| `J:core/controller/GameParticipantController.java` | 2, 3 | roster (2); participant, selfRemovedUsers, guestAddedBy (3) |
| `J:core/controller/GameRecordingController.java` | 3 | recordedBy |
| `J:core/controller/BlockedUserRedaction.java` | 3 | deleted |
| `T:integration/BlockedUsersOnSharedGamesIntegrationTest.java` | 2, 3 | new, from the ledger copy of the investigation test |
| `T:core/controller/GameParticipantControllerGraphQlTest.java` | 2, 3 | |
| `T:core/controller/GameRecordingControllerGraphQlTest.java` | 3 | |
| Nine integration files (Task 2 list) | 2 | `... on User` |
| `T:integration/LeagueScheduleBlockIntegrationTest.java` | 2 | meaning change |
| `T:integration/OccurrenceRsvpIntegrationTest.java` | 2, 3 | mechanical `:554` (2); `BlocksDoNotStopSystemAdds` (3) |
| `T:integration/GameHistoryPrivacyIntegrationTest.java` | 3 | meaning change (reads the singles `participant`) |
| `T:integration/WebSocketSubscriptionIntegrationTest.java`, `T:integration/AccountHoldersOnLoggedGamesIntegrationTest.java` | 4 | path guards |
| `T:configuration/graphql/SchemaConventionsTest.java` | 4 | `BlockedUsers` |

## Task 1: `HiddenUsers`, the handle and its key (about 360 lines)

**Files:** `J:user/controller/dto/HiddenUserGraphQLDto.java`, `J:user/controller/dto/HiddenUsers.java`, `J:user/config/HiddenUserProperties.java`, `J:user/config/HiddenUserConfiguration.java`, `src/main/resources/application-local.yaml`, `T:integration/AbstractIntegrationTest.java`, `T:common/graphql/AbstractGraphQlTest.java`, `T:user/controller/dto/HiddenUsersTest.java`, `T:user/config/HiddenUserKeyStartupTest.java`.

**Interfaces.** Consumes `BlockedUserContext`, `PlaygroundPrincipal`, `UserGraphQLDto`. Produces `HiddenUsers.hides`, `shown`, `onGame`, `playersOnGame` (PD3), `HiddenUserGraphQLDto`, `HiddenUserProperties`, `HiddenUserConfiguration`; Tasks 2–3 use them. Nothing calls them yet, so behaviour is unchanged. (`accountFor` comes in Task 5.)

- [ ] **Step 0: Move the investigation test out of the source set, then base.**
  - `git status --porcelain --untracked-files=all 2>&1 | tee L:t1-status-before.log`: expect exactly `?? src/test/java/com/wilton/playground/integration/BlockedUserRedactionIntegrationTest.java` (plus nothing else under `src/`). If anything else is listed, stop and report.
  - `mkdir -p L:investigation && mv src/test/java/com/wilton/playground/integration/BlockedUserRedactionIntegrationTest.java L:investigation/BlockedUserRedactionIntegrationTest.java.txt` (absolute paths).
  - `git status --porcelain --untracked-files=all 2>&1 | tee L:t1-status-after.log`: the line is gone. `wc -l L:investigation/BlockedUserRedactionIntegrationTest.java.txt`: 433 lines. If the count differs or the file is missing, stop: the file is untracked and has no other copy.
  - Confirm #214 merged: `git fetch origin && git log origin/main --oneline -15 2>&1 | tee L:t1-base.log`, and look for B2b-2's merge (`#214`, `2cc8eae2`). If absent, stop and report. If `origin/main` is past `2cc8eae2`, run `git diff 2cc8eae2 origin/main --stat -- src/main` into `L:t1-main-moved.log` and stop and report if it touches a file in "File map (B1a-1)".
  - `git merge --ff-only origin/main && git rev-parse HEAD > L:base-1.txt`.
- [ ] **Step 1: Write the failing tests.**

```java
// HiddenUsersTest (T:user/controller/dto/), built with new HiddenUsers(new HiddenUserProperties(KEY_32)), fake fixed key
@Nested class Hides {
  @Test void blockedEitherWay_hidden() { }               // catches: hides() reads a one-direction set
  @Test void nullContext_hidesNoOne() { }                // catches: orEmpty dropped (NPE) or anonymous treated as blocked
  @Test void shown_keepsOrder_dropsHidden() { }          // catches: shown returns the hidden ids
}
@Nested class OnGame {
  @Test void notBlocked_returnsTheSameUser() { }         // catches: everyone wrapped
  @Test void blocked_returnsHiddenUserWithTheHandle_only() { }  // record has one component: id. catches: user leaked through
}
@Nested class PlayersOnGame {
  @Test void visibleInOrder_thenOneHiddenPerBlocked() { } // [A, X, B, Y] → A, B, hidden(X), hidden(Y). catches: hidden interleaved (D4)
  @Test void countIsKept() { }                            // catches: hidden members dropped
}
@Nested class Handle {   // read through onGame(...).id()
  @Test void stableForOneViewerGameAndAccount_differsWhenAnyOneChanges() { }  // catches: a field left out of the MAC input
  @Test void twentyTwoBase64urlCharacters_noAccountIdInIt() { }               // ^[A-Za-z0-9_-]{22}$; no decimal id. catches: padding, plain id
  @Test void anotherKey_anotherHandle() { }                                   // catches: unkeyed hash or encoding
  @Test void fieldSeparatorMatters_viewer1Game23_differsFromViewer12Game3() { } // catches: concatenation without "|"
  @Test void concurrentCalls_sameHandles() { }            // 8 threads × 500 calls agree. catches: a shared Mac field
}

// HiddenUserKeyStartupTest (T:user/config/), ApplicationContextRunner with HiddenUserConfiguration and HiddenUsers
@Test void validKey_starts() { }
@Test void missingKey_failsWithTheFixedMessage() { }
@Test void emptyKey_failsWithTheFixedMessage() { }
@Test void thirtyOneByteKey_fails_thirtyTwoByteKey_starts() { }   // multi-byte characters counted as bytes
@Test void shortKey_noBindExceptionInTheChain_noMessageContainsTheKey() { }
  // catches: the length check moved into the record (BindFailureAnalyzer would print the value, DC3)
@Test void toString_omitsTheKey() { }
```

- [ ] **Step 2: RED.** Compile fails (types missing): `./gradlew compileTestJava 2>&1 | tee L:t1-red.log`.
- [ ] **Step 3: Implement** PD2 and the B1a-1 part of PD3. Add the three keys (PD2): `application-local.yaml` under `playground:` beside `ical:` as `hidden-user:` / `handle-hmac-key: '<local value>'`; `registry.add("playground.hidden-user.handle-hmac-key", () -> "<integration value>")`; on `AbstractGraphQlTest` add `HiddenUsers.class` and `HiddenUserConfiguration.class` to `@Import` and `@TestPropertySource(properties = "playground.hidden-user.handle-hmac-key=<slice value>")`.
- [ ] **Step 4: GREEN.** `…/gradle-test.lock ./gradlew test --tests 'com.wilton.playground.user.controller.dto.HiddenUsersTest' --tests 'com.wilton.playground.user.config.HiddenUserKeyStartupTest' --tests 'com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest' --tests 'com.wilton.playground.ModularityTests' 2>&1 | tee L:t1-green.log` (the slice run proves the slice still starts with the import). Then the full suite (`L:t1-all.log`), fully green.
- [ ] **Required mutations:**
  - Drop `gameId` from the MAC input → `Handle#stableForOneViewerGameAndAccount_differsWhenAnyOneChanges` fails.
  - Move the length check into a compact constructor of `HiddenUserProperties` → `shortKey_noBindExceptionInTheChain_noMessageContainsTheKey` fails.
  - Return `user` unconditionally from `onGame` → `OnGame#blocked_returnsHiddenUserWithTheHandle_only` fails.
  - Interleave hidden entries in `playersOnGame` → `PlayersOnGame#visibleInOrder_thenOneHiddenPerBlocked` fails.
- [ ] **Step 5: Commit** `feat(user): add HiddenUsers, a per-viewer, per-game handle for someone in a block`.

## Task 2: Hidden entries on team rosters (about 780 lines)

**Files:** `G:user.graphqls`, `G:game.graphqls` (`TeamInstance.roster`), `TeamInstanceGraphQLDto` and its converter, `J:core/controller/GameParticipantController.java` (`roster`), `T:core/controller/GameParticipantControllerGraphQlTest.java`, `T:integration/BlockedUsersOnSharedGamesIntegrationTest.java` (new), the nine mechanical files, `LeagueScheduleBlockIntegrationTest`.

**Interfaces.** Consumes `HiddenUsers.playersOnGame`. Produces `TeamInstanceGraphQLDto.getGameId()` (used by Task 5's response mapping), the `HiddenUser` and `GameUser` types.

**Size note.** Above the ~700 target: the SDL change forces the nine mechanical files and the meaning change into the same commit to stay green, and the investigation file is new to git (~330 of its lines land here).

- [ ] **Step 1: Create the renamed test from the ledger copy.** Read `L:investigation/BlockedUserRedactionIntegrationTest.java.txt` and Write `T:integration/BlockedUsersOnSharedGamesIntegrationTest.java` with the class renamed, the helpers, and **only** these existing tests: the eleven roster tests below and `viewerBlocksRecorder_recordedByIsNullable_gameAndRecordingStillReturned` (a guard today). Leave out `viewerBlocksSinglesOpponent_…`, `viewerBlocksOwner_teamGuestAddedByOwner_…`, `leaverBlocksOwner_ownerReadsSelfRemovedUsers_…` and `viewerBlocksRecorder_viewerReadsRecordedBy_noError` (Task 3). The ledger copy stays where it is until Task 3.
- [ ] **Step 2: Write the failing tests.** Before the SDL change `... on HiddenUser` is invalid, so the shared constant **and** the inline selection of `viewerBlocksRosterMember_hiddenEntryCarriesNoAccountId` are written without the `HiddenUser` arm for the RED run and gain it in Step 4 (D18). The singles part of the constant (`participant { … }`) stays as today until Task 3. Write the integration tests and the meaning change first; write the controller tests only after Step 3a (N2).

```java
// BlockedUsersOnSharedGamesIntegrationTest: existing roster tests, per design D18
viewerBlocksRosterMember_viewerReadsGame_gameReturnedWithoutError           // + one HiddenUser, last, id ≠ account id
rosterMemberBlocksViewer_viewerReadsGame_gameReturnedWithoutError           // same
viewerBlocksRosterMember_myGames_listsTheGameWithoutError
viewerBlocksRosterMember_followingActivityFeed_listsTheGameWithoutError
rosterMemberBlocksViewer_discover_listsAPublicGameTheViewerIsNotInWithoutError
rosterMemberBlocksOwner_ownerReadsOwnGame_gameReturnedWithoutError
accountInABlockWithTheViewer_selfJoinsTheirPublicGame_viewersGameStaysReadable
selfJoin_ontoATeamWithSomeoneInABlockWithTheJoiner_joinResponseCarriesTheTeam // + the viewer is HiddenUser in the joiner's response
viewerBlocksRosterMember_bystanderWithNoBlock_readsGameWithoutError         // guard; + everyone is User
noBlock_viewerReadsGameWithTheClientsSelection_gameReturnedWithoutError     // guard; + everyone is User
viewerBlocksRosterMember_rosterSelectingOnlyIds_gameReturnedWithoutError
  → rewritten as viewerBlocksRosterMember_hiddenEntryCarriesNoAccountId      // ... on User { id } ... on HiddenUser { id }
  // catches: hidden entry still a User with the account id
viewerBlocksRecorder_recordedByIsNullable_gameAndRecordingStillReturned     // guard, unchanged

// New in the same class
@Test void viewerBlocksOneOfThree_rosterListsVisibleThenHidden() { }       // [A, X, B] → User, User, HiddenUser. catches: hidden not last (D4)
@Test void handle_stableOnOneGame_differsOnAnotherGameAndForAnotherViewer() { }
  // same id on two reads and in game vs games(myGames); differs on a second shared game; differs for a second viewer
  // in a block with X; 22 base64url chars; does not contain X's decimal id. catches: handle not scoped by game or viewer
@Test void anonymousReader_publicTeamGame_everyoneIsAUser() { }
  // a PUBLIC planned team game with two members in a block with each other. catches: D7 broken

// GameParticipantControllerGraphQlTest (ConversionService is mocked: stubs call setGameId)
@Test void roster_blockedMember_isHiddenUserLast_withTheExpectedHandle() { }  // expected handle from a HiddenUsers built with the slice key
@Test void roster_handleIsComputedFromTheGameId_notTheTeamId() { }
  // team DTO id 5, gameId 9: the entry's id equals onGame(user, 9, …).id() and differs from onGame(user, 5, …).id().
  // catches: team id passed where the game id belongs
@Test void roster_noContext_everyoneIsAUser() { }
```

  Meaning change (design D18): `LeagueScheduleBlockIntegrationTest.scheduleGame_succeeds_whenARosteredPlayerBlockedTheScheduler`: read the player's id through the **player's** read; add the scheduler's read showing one `HiddenUser`.

  Mechanical `roster { … }` → `roster { ... on User { … } }` (and the JSON paths that read it): `GameParticipantIntegrationTest` (`:173`, `:212`), `RosterTargetBindingIntegrationTest` (`:431`), `RosterRemovalNonReaderIntegrationTest` (`:160`), `ProfileNameVisibilityIntegrationTest` (`:211`), `OccurrenceRsvpIntegrationTest` (`:554`, read `:565`), `LeagueScheduleBlockIntegrationTest` (`:35`, `:39`), `LeaguePersonaJourneyIntegrationTest` (`:398`), `GameSeriesIntegrationTest` (`:300`), `GameRecordingIntegrationTest` (`:125`, read `:164`). They are valid on today's schema (design §7 item 4), so they are guards now and must stay green after Step 4.

- [ ] **Step 3: RED, in two runs** (Gradle compiles `src/test` as one unit, so a test that does not compile stops every test from running).
  - **3a. Integration RED** (`L:t2-red.log`), before any controller test is written: `--tests 'com.wilton.playground.integration.BlockedUsersOnSharedGamesIntegrationTest' --tests 'com.wilton.playground.integration.LeagueScheduleBlockIntegrationTest'`. Expected: the investigation's roster tests fail with `NullValueInNonNullableField` and no validation error (that proves they reach the bug, and that the client's tolerant `... on User` selection is valid on today's schema); `viewerBlocksRosterMember_hiddenEntryCarriesNoAccountId`, `viewerBlocksOneOfThree_rosterListsVisibleThenHidden` and `handle_stable…` fail on their assertions (the entry is a `User` with the account id); the bystander, no-block, recording-nullable and anonymous tests pass (guards).
  - **3b. Controller RED** (`L:t2-red-compile.log`): write the three controller tests, then `./gradlew compileTestJava`. Expected: a compile failure naming `setGameId` / `getGameId` on `TeamInstanceGraphQLDto` and nothing else. That is their RED.
- [ ] **Step 4: Implement** PD7 for `roster`; `TeamInstanceGraphQLDto.gameId` and its converter; the Task 2 SDL lines (`HiddenUser`, `GameUser`, `roster`; see "SDL diff (B1a-1)"). Add `... on HiddenUser { id }` to the roster part of the test constant. `BlockedUserRedaction` stays (still used by four resolvers).
- [ ] **Step 5: GREEN** (`L:t2-green.log`) with the Step 3 command plus the nine mechanical files and `com.wilton.playground.configuration.graphql.SchemaConventionsTest`. Then the full suite (`L:t2-all.log`), fully green.
- [ ] **Required mutations:**
  - In `roster`, call `playersOnGame` with a null context → `viewerBlocksRosterMember_viewerReadsGame_gameReturnedWithoutError` and `roster_blockedMember_isHiddenUserLast_withTheExpectedHandle` fail.
  - The converter stops setting `gameId` → `viewerBlocksRosterMember_viewerReadsGame_gameReturnedWithoutError` fails (`onGame` rejects a null game id, so the field errors).
  - Pass `team.getId()` instead of `team.getGameId()` → `roster_handleIsComputedFromTheGameId_notTheTeamId` fails.
- [ ] **Step 6: Commit** `fix(game): show someone in a block as a HiddenUser on team rosters`.

## Task 3: Singles sides, attributions and the self-removed list (about 520 lines)

**Files:** `G:game.graphqls` (`IndividualParticipant.participant`, `IndividualParticipantWho`, `GameRecording.recordedBy`, `GuestParticipant`, `Game.selfRemovedUsers`), `IndividualParticipantGraphQLDto` and its converter, `J:core/controller/GameParticipantController.java` (`participant`, `selfRemovedUsers`, `guestAddedBy`), `J:core/controller/GameRecordingController.java` (`recordedBy`), `J:core/controller/BlockedUserRedaction.java` (deleted), `T:core/controller/GameParticipantControllerGraphQlTest.java`, `T:core/controller/GameRecordingControllerGraphQlTest.java`, `T:integration/BlockedUsersOnSharedGamesIntegrationTest.java`, `OccurrenceRsvpIntegrationTest`, `GameHistoryPrivacyIntegrationTest`.

**Interfaces.** Consumes `HiddenUsers.onGame`, `shown`. Produces `IndividualParticipantGraphQLDto.getGameId()`. After this task no code builds an id-only `User`.

- [ ] **Step 1: Write the failing tests.** Copy the four left-out tests from `L:investigation/BlockedUserRedactionIntegrationTest.java.txt` into `BlockedUsersOnSharedGamesIntegrationTest`, then extend them as marked. After this step the ledger copy is no longer needed; leave it in `L:` (never committed).

```java
// BlockedUsersOnSharedGamesIntegrationTest: the four tests left out in Task 2
viewerBlocksSinglesOpponent_viewerReadsGame_opponentReturnedWithoutError    // + participant is HiddenUser with a non-null id
viewerBlocksOwner_teamGuestAddedByOwner_viewerReadsGuestsAddedBy_gameReturnedWithoutError  // + addedBy null
leaverBlocksOwner_ownerReadsSelfRemovedUsers_gameReturnedWithoutError                    // + list empty
viewerBlocksRecorder_viewerReadsRecordedBy_noError                                        // + recordedBy null (explicit)

// New in the same class
@Test void singlesOpponentBlocksViewer_participantIsHiddenUser() { }      // other direction. catches: one-direction check
@Test void anonymousReader_publicSinglesGame_everyoneIsAUser() { }
@Test void ownerBlocksViewer_guestAddedByIsNull() { }
@Test void ownerBlocksLeaver_leftOut_unblockedLeaverStillListed() { }    // catches: the whole list emptied
@Test void recorderBlocksViewer_recordedByIsNull() { }                    // catches: recordedBy loads every id
@Test void ownGuests_addedByNeverHidden() { }                             // guard; CurrentUser.guests → addedBy is the viewer

// GameParticipantControllerGraphQlTest
@Test void participant_blockedUser_isHiddenUser() { }
@Test void participant_handleIsComputedFromTheGameId() { }                // participant id 5, gameId 9, as Task 2
@Test void participant_guest_unchanged_whenTheViewerHasBlocks() { }       // guard
selfRemovedUsers_blockedUser_isRedacted → selfRemovedUsers_blockedUser_isLeftOut
  // ids containsExactly("7"); getUsers stubbed and verified with Set.of(7L) only; selects username displayName with no error
@Test void guestAddedBy_blockedAdder_isNull() { }
@Test void guestAddedBy_everyAdderHidden_getUsersNotCalled() { }          // catches: DC5 guard missing

// GameRecordingControllerGraphQlTest
recording_recordedBy_blockedUser_isRedactedToId → recording_recordedBy_blockedUser_isNull
  // recordedAt present, recordedBy valueIsNull(), no errors, verifyNoInteractions(playgroundUserService)
```

  Meaning changes (design D18; both read the singles `participant`):
  - `OccurrenceRsvpIntegrationTest.BlocksDoNotStopSystemAdds` (both tests): read `participantLabels` (`:576-603`) as one of the two members or a third member, not as the admin they blocked; teach the helper a `"hidden"` label for `HiddenUser`.
  - `GameHistoryPrivacyIntegrationTest.acrossABlock_readThroughARoster_sameAsWithoutTheBlock` → `acrossABlock_readThroughARoster_isAHiddenUser` (helper `gameHistoryVisibleOnRoster` `:441`, which selects `participant { ... on User { id gameHistoryVisible } }`): after the block the participant is a `HiddenUser` with no `gameHistoryVisible`; move the "Show game history off" half to a viewer with no block.

- [ ] **Step 2: RED, in two runs** (as Task 2 Step 3). Write everything in Step 1 except `participant_handleIsComputedFromTheGameId`, with the singles arm of the constant still without `... on HiddenUser`.
  - **2a. Run RED** (`L:t3-red.log`): `--tests 'com.wilton.playground.integration.BlockedUsersOnSharedGamesIntegrationTest' --tests 'com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest' --tests 'com.wilton.playground.core.controller.GameRecordingControllerGraphQlTest' --tests 'com.wilton.playground.integration.OccurrenceRsvpIntegrationTest' --tests 'com.wilton.playground.integration.GameHistoryPrivacyIntegrationTest'`. Expected: the four tests copied from the ledger fail with `NullValueInNonNullableField` (no validation error); the new integration and controller tests fail on their assertions (a `User` where a `HiddenUser` or null is expected, `getUsers` called); the two meaning changes fail on their assertions; `ownGuests_addedByNeverHidden` and `participant_guest_unchanged…` pass (guards).
  - **2b. Compile RED** (`L:t3-red-compile.log`): write `participant_handleIsComputedFromTheGameId`, then `./gradlew compileTestJava`. Expected: a compile failure naming `setGameId` on `IndividualParticipantGraphQLDto` and nothing else.
- [ ] **Step 3: Implement** PD7 for `participant`, `selfRemovedUsers`, `guestAddedBy`, `recordedBy`; `IndividualParticipantGraphQLDto.gameId` and its converter; the Task 3 SDL lines; add `... on HiddenUser { id }` to the singles part of the test constant; `git rm J:core/controller/BlockedUserRedaction.java`. `GuestParticipant.addedBy` becomes nullable `User`.
- [ ] **Step 4: GREEN** (`L:t3-green.log`) with the Step 2 command plus `--tests 'com.wilton.playground.integration.GameRecordingIntegrationTest' --tests 'com.wilton.playground.integration.GuestReuseIntegrationTest' --tests 'com.wilton.playground.integration.GameSeriesIntegrationTest' --tests 'com.wilton.playground.configuration.graphql.SchemaConventionsTest'`. Then the full suite (`L:t3-all.log`), fully green.
- [ ] **Required mutations:**
  - Skip `onGame` in `participant` → `viewerBlocksSinglesOpponent_…` and `singlesOpponentBlocksViewer_participantIsHiddenUser` fail.
  - In `guestAddedBy`, load all ids (skip `shown`) → `viewerBlocksOwner_teamGuestAddedByOwner_viewerReadsGuestsAddedBy_gameReturnedWithoutError` and `guestAddedBy_blockedAdder_isNull` fail (`addedBy` is a full user, not null).
  - In `recordedBy`, skip `shown` → `recording_recordedBy_blockedUser_isNull`, `viewerBlocksRecorder_viewerReadsRecordedBy_noError` and `recorderBlocksViewer_recordedByIsNull` fail.
  - In `selfRemovedUsers`, keep the hidden ids instead of the shown ones → `ownerBlocksLeaver_leftOut_unblockedLeaverStillListed` fails.
  - Remove the `isEmpty` guard in `guestAddedBy` → `guestAddedBy_everyAdderHidden_getUsersNotCalled` fails.
- [ ] **Step 5: Commit** `fix(game): hide singles sides, null attributions and leave out self-removed accounts across a block; remove BlockedUserRedaction`.

## Task 4: Guards: classify every field that can return a `User`, and every path to the roster (about 550 lines)

**Files:** `T:configuration/graphql/SchemaConventionsTest.java` (new nested class `BlockedUsers`), `T:integration/BlockedUsersOnSharedGamesIntegrationTest.java`, `T:integration/WebSocketSubscriptionIntegrationTest.java`, `T:integration/AccountHoldersOnLoggedGamesIntegrationTest.java`.

**Interfaces.** Consumes the schema, the pinning tests of Tasks 2–3 and existing tests. Produces `USER_FIELDS`, which B1b and B2b-3 extend.

**Fixture rule (review L2).** A fixture that needs someone in a block with a viewer to be on a game has them **join before the block**, or the viewer in the block is **not an organizer** (owner, editor, league or group admin). An organizer cannot add someone they are in a block with (`refuseMissingOrBlocked`), and from Task 6 a self-join after a block with an organizer is refused, so "block, then self-join" with an organizer would turn red there. This applies to `BlockedUsersOnSharedGamesIntegrationTest` and `WebSocketSubscriptionIntegrationTest` here (for example `rosterUpdated_blockedJoiner_isHiddenUser_bystanderSeesUser`).

- [ ] **Step 1: Write the tests.** All are guards on arrival (Tasks 2–3 made them true); the required mutations prove they bite.

```java
// SchemaConventionsTest.BlockedUsers (design D8 tests 1–7; test 8 dropped by the design)
enum BlockTreatment { GAME_USER, NULL_WHEN_HIDDEN, LEFT_OUT_WHEN_HIDDEN, NOT_REACHABLE_IN_A_BLOCK, SHOWN }
record UserFieldRule(BlockTreatment treatment, @Nullable String pinningTest) {}
static final Map<String, UserFieldRule> USER_FIELDS = Map.ofEntries(/* 83 entries, below */);

@Test void everyFieldThatCanReturnAUserIsClassified() { }   // GraphQLFieldsContainer over the merged schema; User, unions with User, Node
@Test void gameUserFieldsAreUnionsWithHiddenUser() { }
@Test void nullWhenHiddenFieldsAreNullable() { }
@Test void leftOutFieldsAreLists() { }
@Test void hiddenUserIsOnlyInGameUserUnions() { }           // exactly GameUser and IndividualParticipantWho
@Test void hiddenUser_hasExactlyTheIdField() { }            // HiddenUser fields == {id}; GameUser members == {User, HiddenUser}
@Test void hiddenFieldsDocumentTheBlock() { }               // description contains "in a block"
@Test void everyHidingRuleNamesAnExistingTest() { }
  // "Outer.Inner#method": load Outer by simple name under com.wilton.playground (test classes), walk getDeclaredClasses()
  // for nested names (the TypeResolution scanner skips non-static inner classes, K21), then find the method.

// BlockedUsersOnSharedGamesIntegrationTest: every mutation response that returns a roster
@Test void addUsersToTeamInstance_responseRosterHidesTheBlocked() { }
@Test void removeUserFromTeamInstance_viewerLeaves_responseKeepsTheHiddenMember() { }
@Test void removeUsersFromTeamInstance_responseRosterHidesTheBlocked() { }
@Test void addGuestToTeamInstance_responseRosterHidesTheBlocked() { }
@Test void updateGameParticipant_renameOnly_responseRosterHidesTheBlocked() { }
@Test void updateGameParticipants_scoreOnly_responseRosterHidesTheBlocked() { }
@Test void refreshTeamInstanceFromTeam_leagueAdminWithARosteredBlocker_responseHidesThem() { }

// WebSocketSubscriptionIntegrationTest.GameEvents (pattern at :68-109)
@Test void rosterUpdated_blockedJoiner_isHiddenUser_bystanderSeesUser() { }

// AccountHoldersOnLoggedGamesIntegrationTest (logging fixtures and assertAddedToGame :681, K29)
@Test void addedToGame_gameRoster_hidesAMemberInABlock() { }
```

  The map (83 entries; failure message of test 1 as in design D8):
  - `GAME_USER` (2): `TeamInstance.roster` → `BlockedUsersOnSharedGamesIntegrationTest#viewerBlocksOneOfThree_rosterListsVisibleThenHidden`; `IndividualParticipant.participant` → `BlockedUsersOnSharedGamesIntegrationTest#viewerBlocksSinglesOpponent_viewerReadsGame_opponentReturnedWithoutError`.
  - `NULL_WHEN_HIDDEN` (2): `GameRecording.recordedBy` → `BlockedUsersOnSharedGamesIntegrationTest#recorderBlocksViewer_recordedByIsNull`; `GuestParticipant.addedBy` → `BlockedUsersOnSharedGamesIntegrationTest#viewerBlocksOwner_teamGuestAddedByOwner_viewerReadsGuestsAddedBy_gameReturnedWithoutError`.
  - `LEFT_OUT_WHEN_HIDDEN` (1): `Game.selfRemovedUsers` → `BlockedUsersOnSharedGamesIntegrationTest#ownerBlocksLeaver_leftOut_unblockedLeaverStillListed`.
  - `NOT_REACHABLE_IN_A_BLOCK` (12, each confirmed against the named test before it is entered; any that is not becomes `SHOWN`):
    - `Query.user` → `UserControllerGraphQlTest#user_returnsNull_whenBlocked`;
    - `Follow.follower`, `Follow.following` → `FollowIntegrationTest.Blocking#blockedUser_absentFromFollowerAndFollowingLists`;
    - `ViewerFollowingUsers.nodes` → `FollowIntegrationTest.Blocking#block_removesFollowsInBothDirections`;
    - `FollowRequest.requester`, `FollowRequest.target` → `FollowRequestIntegrationTest.BlockWithPendingRequest#blockUserWithPendingRequest_deletesRequest`;
    - `FollowUserResponse.user` → `FollowIntegrationTest.Blocking#cannotFollowBlockedUser_returnsUserBlockedError`;
    - `GameMedia.addedBy` and its four implementers' `addedBy` (confirm the type names against the schema) → `GameMediaIntegrationTest.Authorization#blockedUserMedia_isExcludedFromGameMedia`.
  - `SHOWN` (66): everything else, including `UnfollowUserResponse.user` (DC9, K28), `UserEdge.node`, `Edge.node`, `HasUser.user`, the six chat fields, and the B1b fields (`*Stats.user` ×10, `GameMember.user`, `GameInvitation.inviter`/`invitee`, `GameResult.reportedBy`/`confirmedBy`).
- [ ] **Step 2: Guard run** (`L:t4-red.log`): `--tests 'com.wilton.playground.configuration.graphql.SchemaConventionsTest' --tests 'com.wilton.playground.integration.BlockedUsersOnSharedGamesIntegrationTest' --tests 'com.wilton.playground.integration.WebSocketSubscriptionIntegrationTest' --tests 'com.wilton.playground.integration.AccountHoldersOnLoggedGamesIntegrationTest'`. All pass; record them as guards.
- [ ] **Step 3: GREEN** is the same run; then the full suite (`L:t4-all.log`), fully green.
- [ ] **Required mutations:**
  - Add `extra: User` to any SDL type → `everyFieldThatCanReturnAUserIsClassified` fails.
  - Change `roster: [GameUser!]!` back to `[User!]!` → `gameUserFieldsAreUnionsWithHiddenUser` fails.
  - Add `displayName: String` to `HiddenUser` → `hiddenUser_hasExactlyTheIdField` fails.
  - Rename `recorderBlocksViewer_recordedByIsNull` → `everyHidingRuleNamesAnExistingTest` fails.
  - Remove "in a block" from the `recordedBy` description → `hiddenFieldsDocumentTheBlock` fails.
  - In `roster`, ignore the context (call `playersOnGame` with null) → each mutation-response test, `rosterUpdated_blockedJoiner_isHiddenUser_bystanderSeesUser` and `addedToGame_gameRoster_hidesAMemberInABlock` fail.
- [ ] **Step 4: Commit** `test(schema): classify every field that can return a User by how it treats a block; pin every path to the roster`.

## Task 4G: B1a-1 ready gate (about 0 lines)

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure run `spotlessApply` and commit `style: apply spotless`.
- [ ] **Step 2: Client C1 has merged and accepts B1a-1's schema. Run by the coordinator, not by an implementer.** `git fetch` moves only the client's `refs/remotes/origin/*` tracking refs and `FETCH_HEAD`. Nothing else in `C:` changes: no file in its working tree, its index, its branches, its stashes, its other worktrees or its remote configuration. The gate records `HEAD`, `git status --short`, `git stash list` and `git worktree list` before it starts and again after, and the two must be identical. A detached worktree only adds an entry under `C:.git/worktrees/`, which `git worktree prune` removes; the gate commits become unreachable objects in the client's object store and are never pushed. The client has no git hooks (K25).

```bash
C=/home/kevinlee/workspace/playground/playground-web-client
B=/home/kevinlee/workspace/playground/playground-backend-blocked
L=/home/kevinlee/workspace/playground/playground-backend-blocked/.superpowers/sdd/blocked
S=/tmp/claude-1000/s/469229652006/scratchpad

{ git -C "$C" rev-parse HEAD; git -C "$C" status --short; git -C "$C" stash list; git -C "$C" worktree list; } \
   > "$L/c1-gate-client-before.log"

git -C "$C" fetch origin                                                              # moves origin/* and FETCH_HEAD only
git -C "$C" log --oneline -10 origin/main | tee "$L/c1-gate-origin-main.log"      # C1 is in it

# Positive run: C1's main against B1a-1's SDL
git -C "$C" worktree add --detach "$S/c1-gate" origin/main
(cd "$S/c1-gate" && git -C "$B" ls-files src/main/resources/graphql | LC_ALL=C sort \
   | while read f; do cat "$B/$f"; done > schema.graphqls \
   && npx -y prettier@3.5.3 --parser graphql --write schema.graphqls)
grep -c "union GameUser" "$S/c1-gate/schema.graphqls"                                 # 1
git -C "$S/c1-gate" -c user.name=gate -c user.email=gate@invalid commit -am "gate: B1a-1 schema"   # detached HEAD only
git -C "$S/c1-gate" show HEAD:schema.graphqls | grep -c "union GameUser"              # 1: the helper reads HEAD (K24)
(cd "$S/c1-gate" && npm ci && grep -rln schema-contract __tests__ | tee "$L/c1-gate-files.log" \
   && npx vitest run $(grep -rln schema-contract __tests__)) 2>&1 | tee "$L/c1-gate.log"

# Negative run: the client before C1 (c4cdb32) must be rejected
git -C "$C" worktree add --detach "$S/c1-gate-neg" c4cdb32
(cd "$S/c1-gate-neg" && git -C "$B" ls-files src/main/resources/graphql | LC_ALL=C sort \
   | while read f; do cat "$B/$f"; done > schema.graphqls \
   && npx -y prettier@3.5.3 --parser graphql --write schema.graphqls)
git -C "$S/c1-gate-neg" -c user.name=gate -c user.email=gate@invalid commit -am "gate: B1a-1 schema, negative"
(cd "$S/c1-gate-neg" && npm ci && npx vitest run __tests__/hooks/use-game-subscription.test.ts) 2>&1 | tee "$L/c1-gate-negative.log"

git -C "$C" worktree remove --force "$S/c1-gate"
git -C "$C" worktree remove --force "$S/c1-gate-neg"
git -C "$C" worktree prune                                    # only the two gate entries go; other worktrees exist on disk
{ git -C "$C" rev-parse HEAD; git -C "$C" status --short; git -C "$C" stash list; git -C "$C" worktree list; } \
   > "$L/c1-gate-client-after.log"
diff "$L/c1-gate-client-before.log" "$L/c1-gate-client-after.log" | tee "$L/c1-gate-client-diff.log"   # must be empty
```

  - **Pass** means: `c1-gate-files.log` lists `__tests__/lib/graphql-fragments.test.ts`, `__tests__/hooks/use-game-subscription.test.ts`, `__tests__/hooks/use-notification-subscription.test.ts`, the five action tests of K26, and C1's contract test for `src/app/[locale]/game/participant-actions.ts` (design D13); every one passes in `c1-gate.log`.
  - **The negative run must fail**: `use-game-subscription.test.ts`'s "subscribes with the full viewerCan selection…" test fails with a validation error naming `GameUser` (today's `roster: userRefFragment` is selected directly on `[GameUser!]!`, K26). If it passes, the gate cannot fail: stop and report.
  - **The client checkout is unchanged**: `c1-gate-client-diff.log` is empty. If it is not, stop and report what differs; do not try to restore anything.
  - **Recorded:** the logs above (including the before, after and diff logs), the B1a-1 head commit the SDL came from (`git -C "$B" rev-parse HEAD`), and the client commit `origin/main` resolved to.
  - Run Step 2 after the last B1a-1 commit, so the SDL read from `$B` is the PR's. If C1 has not merged, open B1a-1 as a draft and say so; do not merge before it.
- [ ] **Step 3:** Run the full suite once (`L:b1a1-all.log`) and record the totals.
- [ ] **Step 4: Scope checks** (base = `L:base-1.txt`):
  - `git diff $(cat L:base-1.txt) --name-only -- src/main` equals the `J:`, `G:` and `application-local.yaml` rows of "File map (B1a-1)";
  - no added `log.` line; no added comment except SDL `"""`;
  - `git grep -n "BlockedUserRedaction" -- src` returns nothing;
  - `git grep -n "handle-hmac-key" -- src/main/resources` lists only `application-local.yaml`; `git grep -n "hidden-user.handle-hmac-key" -- src` lists exactly `HiddenUsers` (the message), `AbstractIntegrationTest`, `AbstractGraphQlTest` and `HiddenUserKeyStartupTest`;
  - `git grep -n "accountFor\|removeHiddenUser" -- src` returns nothing (they belong to B1a-2);
  - no change to `src/main/resources/db/` or `cerbos/`.
- [ ] **Step 5: Diff review:** the SDL equals "SDL diff (B1a-1)"; `onGame` and `playersOnGame` take the game id from the DTO.
- [ ] **Step 6: PR description** (outline below).

## SDL diff (B1a-1, after #214)

`G:user.graphqls`, after `type User { … }`:

```graphql
+"""
+Someone you are in a block with (you blocked them, or they blocked you), shown in their place on a game: on a team's
+roster or as a singles side. Says nothing about who they are and carries no account id. Show "Hidden player"; it links
+nowhere.
+"""
+type HiddenUser {
+    """
+    A handle for this person on this game, for you only. Not an account id: it differs on every other game and for
+    every other viewer, and cannot be turned into an account id. The same on every field of this game.
+    """
+    id: ID!
+}
+
+"""A person on a game: an account, or a HiddenUser in its place. Use __typename to tell them apart."""
+union GameUser = User | HiddenUser
```

(B1a-2 adds the removal sentence to `HiddenUser.id`; B1b adds "on a stat line, as an editor, or as an invitee" and `removeHiddenGameEditor`.)

`G:game.graphqls`:

```graphql
 """That a game's result was entered after it was played, and by whom."""
 type GameRecording {
-  """Null if that account was deleted."""
+  """Null if that account was deleted, or if you and that account are in a block (either of you blocked the other)."""
   recordedBy: User
   recordedAt: DateTime!
 }
```

```graphql
 """
-A guest: a person without an account, named on a game. addedBy is the account that added the guest.
-Only that account can reuse it in logGame (CurrentUser.guests); +1s from group sign-ups cannot be reused.
+A guest: a person without an account, named on a game. Only the account that added it can reuse it in logGame
+(CurrentUser.guests); +1s from group sign-ups cannot be reused.
 """
 type GuestParticipant implements Node {
   id: ID!
   displayName: String!
-  addedBy: User!
+  """
+  The account that added the guest. Null if you and that account are in a block (either of you blocked the other).
+  Never null on your own guests (CurrentUser.guests).
+  """
+  addedBy: User
 }
```

```graphql
 type TeamInstance implements Node & GameParticipant {
   id: ID!
   name: String
   description: String
-  roster: [User!]!
+  """
+  The accounts on this team. Someone you are in a block with (either of you blocked the other) is a HiddenUser, listed
+  after everyone you can see. Guests are in guests.
+  """
+  roster: [GameUser!]!
   guests: [GuestParticipant!]!
   metadata: ParticipantMetadata
 }

 type IndividualParticipant implements Node & GameParticipant {
   id: ID!
   """
-  The participant — either a registered user or a named guest. Null for a former player: someone who removed themselves
-  from this recorded singles game; their side and its score stay (show "Former player").
+  The participant: a registered user, a named guest, or a HiddenUser in place of someone you are in a block with
+  (either of you blocked the other). Null for a former player: someone who removed themselves from this recorded
+  singles game; their side and its score stay (show "Former player").
   Use __typename to distinguish; IDs are not globally unique across User and GuestParticipant.
   """
   participant: IndividualParticipantWho
   metadata: ParticipantMetadata
 }

 """
-The participant — either a registered user or a named guest.
+The participant: a registered user, a named guest, or a HiddenUser.
 Use __typename to distinguish; IDs are not globally unique across User and GuestParticipant.
 """
-union IndividualParticipantWho = User | GuestParticipant
+union IndividualParticipantWho = User | GuestParticipant | HiddenUser
```

```graphql
-  """Accounts that removed themselves from this recorded game, who cannot be added back. Empty unless the viewer is the owner or an editor."""
+  """
+  Accounts that removed themselves from this recorded game, who cannot be added back. Empty unless the viewer is the
+  owner or an editor. Leaves out accounts you are in a block with (either of you blocked the other).
+  """
   selfRemovedUsers: [User!]!
```

Breaking for selections: `TeamInstance.roster` (fields selected directly on it become invalid; C1 changes every client selection first, Task 4G Step 2 checks it). Not breaking: the new `IndividualParticipantWho` member; `GuestParticipant.addedBy` becoming nullable; the new types.

## Behaviour changes (B1a-1)

- A signed-in viewer in a block (either direction) with someone on a game sees them as `HiddenUser { id }` on a roster or singles side, listed after the visible members; no response goes null any more.
- `GameRecording.recordedBy` and `GuestParticipant.addedBy` are null for such a person; `Game.selfRemovedUsers` leaves them out.
- The id-only `User` is gone, so a blocked person's profile picture, follower counts and game-history flag no longer leak through these five fields (design E2). #190's pinned behaviour is reversed (Q6).
- Until B1a-2 merges, an organizer has no way to remove a member hidden from them (the hidden entry carries no account id). Nothing is deployed, so this exposes no one.
- Anonymous readers: unchanged.
- Startup now needs `playground.hidden-user.handle-hmac-key` (at least 32 bytes).

## Not in this pull request (B1a-1)

- B1a-2: removal by handle, `HiddenUsers.accountFor`, the self-join refusal.
- B1b: `*Stats.user`, `GameMember.user`, `GameInvitation.inviter`/`invitee`, `GameResult.reportedBy`/`confirmedBy`, `removeHiddenGameEditor`. These stay `SHOWN`: they leak a full user in a block, but do not crash.
- F2 (Discover and feed filters), F4 (lookups by account id), F5 (notification, chat, league, group, organization actors), F6 (subscription block set kept from first use), F7 (replace-style roster update), F8 (guest ids across games), F9 (stats entry for a hidden player).
- Found, not fixed:
  - **`unfollowUser` returns any user in full, across a block** (K28): with no follow, `FollowController.unfollowUser` (`:170-188`) loads the target through `getUserStrict` and returns its full `User`, which bypasses `user(input)` being null in a block. Follow-up: answer as `user(input)` does. `UnfollowUserResponse.user` is `SHOWN` until then.
  - **The dev deploy needs the new key.** `deploy-dev.yml` (manual dispatch) runs the dev profile, which sets neither this key nor the iCal key; both must be set in the dev host's environment before any dev deploy.
  - **The iCal key has DC3's exposure**: `IcalProperties` checks length in its compact constructor, so a short key fails inside `Binder` and `BindFailureAnalyzer` prints the value at startup. Follow-up: move the check out of the record, as here.
  - `GameParticipantController` has an unused `log` field (`:115`). Left alone.
  - `HiddenUsers` is a `@Component` in a `dto` package (design D6 places it there to reuse the existing named interface). A later move to its own named interface would be cleaner.
  - **A non-numeric value sent as an id answers INTERNAL_ERROR and is logged at ERROR with the value** (whole-branch review M3). It predates this change, but a `HiddenUser.id` sent as an account id (`user(id)`, `games(userId)`, `removeUserFromTeamInstance`) therefore lands in a log line. Follow-up: answer a malformed id as a bad request and log no value.
  - **One hop from the game, the same person is still shown** (whole-branch review, under F5): `Game.sourceOccurrence.rsvps.user` on group-series games, and the `Game.group` / `Game.league` member lists.
  - **`endLivestream` returns the starter's account across a block** (Task 4 review, design F10): `EndLivestreamResponse.gameMedia.addedBy` resolves with no block check, and the owner and editors may end a livestream someone else started. `GameMedia.addedBy` and `VideoMedia.addedBy` are `SHOWN` until it is fixed.
  - **`endLivestream` turns any media item into a video** (Task 4 review): called on a link, an image or a finished item, it switches the item to `VIDEO`.
  - **A follow request can survive a block made at the same moment** (Task 4 review, read not run): the private-profile path of `followUser` does not re-check the block after the save, as the public path does.
  - **Nothing tests the follow-list block filter** (`filterBlockedFromWindow`): with it disabled, every `FollowIntegrationTest` test passes.
  - **Rosters come back in a different order on each request** among visible members: a team's roster is a `HashSet` of an entity without `equals`/`hashCode`. Hidden entries are always last.
  - **A block made while a `gameEvents` subscription is open is not applied until the client subscribes again** (design F6); the subscription test here blocks before subscribing.

## Size (B1a-1)

| Task | Production | Tests | Total |
|---|---|---|---|
| 1 `HiddenUsers` and key | ~125 | ~235 | ~360 |
| 2 team rosters | ~60 | ~720 | ~780 |
| 3 singles, attributions, left out | ~75 | ~445 | ~520 |
| 4 guards | 0 | ~550 | ~550 |
| **B1a-1** | **~260** | **~1,950** | **~2,210** |

## PR description outline (B1a-1)

- What broke (a whole `game`, or a whole response, went null when someone on it was in a block with the viewer) and what this PR does, in plain words.
- Verification counts from Task 4G Step 3; the client gate result (positive and negative runs, the commits they used).
- Behaviour changes (B1a-1); exact SDL diff (B1a-1).
- DC3, DC5, DC9 one line each.
- Owner questions Q6, Q1, Q5, Q3, in that order, one sentence each with its default and what would be redone.
- "Not in this pull request" (B1a-1), including the four found-not-fixed items.
- No `.claudedoc` links; the Claude Code line last.

---

# Part 2. B1a-2: remove hidden members; refuse rejoining

## File map (B1a-2)

| File | Task | Change |
|---|---|---|
| `J:user/controller/dto/HiddenUsers.java` | 5 | `accountFor` |
| `T:user/controller/dto/HiddenUsersTest.java` | 5 | `AccountFor` nested class |
| `G:user.graphqls` | 5 | removal sentence on `HiddenUser.id` |
| `G:game.graphqls` | 5 | input, response, union |
| `G:errors.graphqls` | 5 | `HiddenUserNotFoundError` |
| `G:schema.graphqls` | 5 | `removeHiddenUserFromTeamInstance` |
| `J:core/controller/GameParticipantController.java` | 5 | mutation |
| `J:core/controller/dto/RemoveHiddenUserFromTeamInstanceInputGraphQLDto.java`, `…ResponseGraphQLDto.java` | 5 | new |
| `J:core/controller/dto/error/HiddenUserNotFoundError.java` | 5 | new |
| `J:core/exception/HiddenUserNotFoundException.java` | 5 | new |
| `J:core/service/GameParticipantService.java`, `J:core/service/impl/GameParticipantServiceImpl.java` | 5 | new method, shared removal steps, `HiddenUsers` dependency |
| `T:core/service/impl/GameParticipantServiceImplTest.java` | 5 | constructor (`:176`), new nested class |
| `T:core/controller/GameParticipantControllerGraphQlTest.java` | 5 | mutation tests |
| `T:integration/RemoveHiddenUserFromTeamInstanceIntegrationTest.java` | 5 | new |
| `T:integration/BlockedUsersOnSharedGamesIntegrationTest.java` | 5 | seat-holding test |
| `T:configuration/graphql/SchemaConventionsTest.java` | 5 | union list |
| `J:core/service/GameParentAdmins.java` | 6 | new port |
| `J:league/security/LeaguePrincipalAttributeContributor.java` | 6 | implements the port |
| `J:core/service/impl/SelfJoinAcrossABlock.java` | 6 | new (PD5) |
| `J:core/service/impl/UserRosterCommands.java` | 6 | singles D22 (DC1, DC12), `SelfJoinAcrossABlock` dependency |
| `J:core/service/impl/GameParticipantServiceImpl.java` | 6 | team D22 under the team row lock (DC12), `SelfJoinAcrossABlock` dependency |
| `T:core/service/impl/SelfJoinAcrossABlockTest.java` | 6 | new |
| `T:core/service/impl/UserRosterCommandsTest.java` | 6 | constructor (`:160`), `selfAdd_runsNoBlockQuery` split, new nested class (singles) |
| `T:core/service/impl/GameParticipantServiceImplTest.java` | 6 | constructor, new nested class `SelfJoinOntoATeam` |
| `T:league/security/LeaguePrincipalAttributeContributorTest.java` | 6 | port tests |
| `T:integration/SelfJoinAcrossABlockIntegrationTest.java` | 6 | new |
| `T:integration/DirectAddAdmissionIntegrationTest.java` | 6 | one test flips |

## Task 5: Remove a hidden team member by handle (about 800 lines)

**Files:** see "File map (B1a-2)", rows for Task 5.

**Interfaces.** Consumes `HiddenUsers.onGame` (for expected handles in tests), the K8/K9 private methods, `TeamInstanceRepository.findRosterRowsByIdIn`, `T:integration/GameRowLockGate` (existing), `TeamInstanceGraphQLDto.getGameId()`. Produces `HiddenUsers.accountFor`, `GameParticipantService.removeHiddenUserFromTeamInstance`, `HiddenUserNotFoundError` (B1b's `removeHiddenGameEditor` reuses both).

**Size note.** Slightly above the ~700 target because `accountFor` and its tests moved here from Task 1 (the clean cut), and the snapshot race test (review L1).

**Fixture rule (review L2).** As in Task 4: a member in a block with an organizer **joins before the block** (`owner_memberBlockedOwner_removed`, `editorInABlockWithTheMember_removed`, `unblockedBetweenReadAndRemoval_handleStillRemoves`, `seatHolding_selfJoinThenBlockTheOwner_ownerRemovesByHandle`), or the viewer in the block is not an organizer (`strangerWithTheirOwnHandle_sameErrorAsRemovingById`, `plainMemberWithTheirOwnHandle…`). Task 6 refuses a self-join after a block with an organizer.

**Roster read (review L1).** The roster `accountFor` matches against is read by a **new statement after the lock**, `teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId))` (existing; left join, so drop rows with a null user id), never `locked.getRoster()`. `findWithLockAndRosterById` is one statement that keeps the snapshot it took before waiting on the team row; on a league or group game (where the team row is the first exclusive lock) a removal that waited on a member's own leave would still match that member's handle, delete nothing and answer success, where a handle of someone who left must answer `HiddenUserNotFoundError` (D18 test 6).

- [ ] **Step 0: Branch.** After B1a-1 merges: `git status --porcelain` is empty under `src/`; `git fetch origin && git switch -c feat/blocked-user-remove-hidden-and-self-join origin/main && git rev-parse HEAD > L:base-2.txt`.
- [ ] **Step 1: Write the failing tests.**

```java
// HiddenUsersTest
@Nested class AccountFor {
  @Test void matchingHandle_returnsThatCandidate() { }
  @Test void handleFromAnotherGame_empty() { }
  @Test void handleOfAnotherViewer_empty() { }
  @Test void malformedEmptyNullOrDecimalId_empty() { }    // "", null, "not base64!", 21 chars, the decimal id
  @Test void personNotAmongCandidates_empty() { }
  @Test void viewersOwnId_neverMatched() { }              // handle(viewer, game, viewer) passed in → empty. catches: CT13 dropped
}

// GameParticipantServiceImplTest
@Nested class RemoveHiddenUserFromTeamInstance {
  @Test void denied_neverMatchesAHandle() { }                      // policy denies → AccessDeniedException; verifyNoInteractions(hiddenUsers). catches: lookup before authorization
  @Test void matchesAgainstTheLockedRoster_inOrder() { }
    // the locked instance's roster stubbed with a different set (the stale snapshot) than findRosterRowsByIdIn returns.
    // InOrder: permission check, gameWriteGate.lockParentsOf, findWithLockAndRosterById, findRosterRowsByIdIn(List.of(teamId)),
    // hiddenUsers.accountFor(handle, gameId, freshRosterIds, principal), removeUserFromTeamInstance(teamId, matchedId).
    // catches: roster read before the lock, or taken from locked.getRoster()
  @Test void noMatch_hiddenUserNotFound_fixedMessage_nothingRemoved() { }  // message equals the fixed text; does not contain the handle
  @Test void match_sameStepsAsRemovalById() { }                    // recordLeaves, endLivestreamByUserAndGame, TeamRosterUpdatedEvent
  @Test void authorizesWithNoTarget() { }                          // the check carries no target_user_id. catches: List.of(principal.id()) passed
  @Test void isTransactional() { }                                 // the method carries @Transactional. catches: annotation dropped
}

// GameParticipantControllerGraphQlTest
@Test void removeHiddenUser_success_returnsTheTeam() { }
@Test void removeHiddenUser_teamMissing_teamInstanceNotFoundError() { }
@Test void removeHiddenUser_noMatch_hiddenUserNotFoundError_onlyMessage() { }
@Test void removeHiddenUser_archived_gameReadOnlyError() { }
@Test void removeHiddenUser_signedOut_refused() { }

// RemoveHiddenUserFromTeamInstanceIntegrationTest (design D18, numbered as there)
// "same error" = equal message and extensions.classification, and no data for the field; path and locations are not compared.
@Test void owner_memberBlockedOwner_removed() { }                 // 1, and the owner-blocked-member direction
@Test void editorInABlockWithTheMember_removed() { }              // 2
@Test void leagueAdmin_rosteredBlocker_removed() { }              // 3
@Test void groupAdmin_groupGame_removed() { }                     // 3
@Test void plainMemberWithTheirOwnHandleForABlockedTeammate_sameErrorAsRemovingThemById_teammateStays() { }  // 4, 5
  // the member and a teammate are in a block; the member reads their own roster and passes that handle.
  // catches: lookup before authorization, self rule applied
@Test void strangerWithTheirOwnHandle_sameErrorAsRemovingById() { }   // 5: a reader of a PUBLIC game in a block with a member
@Test void leftForeignOtherViewerAndMalformedHandles_identicalBodies_nothingChanges() { }   // 6, 7, 8
@Test void unblockedBetweenReadAndRemoval_handleStillRemoves() { }  // catches: matching only currently hidden ids
@Test void memberLeftWhileTheRemovalWaited_hiddenUserNotFound() { }
  // review L1, PUBLIC planned league game (only the team row lock orders the two). The member, in a block with the owner,
  // leaves (removeUserFromTeamInstance on themselves) inside GameRowLockGate.holding(…); the owner's removal by that member's
  // handle starts on another thread; awaitWaiters(1); release. The owner gets HiddenUserNotFoundError, the same body as test 6's
  // left handle. catches: matching against locked.getRoster()
@Test void missingTeam_teamInstanceNotFound_archivedParent_gameReadOnly() { }               // 9
@Test void loggedGame_removed_recordedAsALeave() { }              // 10
@Test void errors_carryNoAccountIdHandleOrName() { }              // 11
@Test void outputNamesNoHandleNameOrKey() { }                     // OutputCaptureExtension over the success and not-found calls

// BlockedUsersOnSharedGamesIntegrationTest
@Test void seatHolding_selfJoinThenBlockTheOwner_ownerRemovesByHandle() { }
  // review finding 1: X self-joins O's PUBLIC planned game, blocks O; O sees HiddenUser; removes by its id; X is gone,
  // a TeamRosterUpdatedEvent is published, the response roster has no hidden entry
```

- [ ] **Step 2: RED** (`L:t5-red.log`): `--tests 'com.wilton.playground.user.controller.dto.HiddenUsersTest' --tests 'com.wilton.playground.core.service.impl.GameParticipantServiceImplTest' --tests 'com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest' --tests 'com.wilton.playground.integration.RemoveHiddenUserFromTeamInstanceIntegrationTest' --tests 'com.wilton.playground.integration.BlockedUsersOnSharedGamesIntegrationTest' --tests 'com.wilton.playground.configuration.graphql.SchemaConventionsTest'` (compile failure is the expected RED for the new types).
- [ ] **Step 3: Implement** `accountFor` (PD3), PD6, the SDL of this task ("SDL diff (B1a-2)"), and add `RemoveHiddenUserFromTeamInstanceResult` to `gameWriteUnions_carryGameReadOnlyError`. Extract `removeLocked` from `removeUserFromTeamInstance` without changing its behaviour.
- [ ] **Step 4: GREEN** (`L:t5-green.log`) with the Step 2 command plus `--tests 'com.wilton.playground.integration.RosterRemovalNonReaderIntegrationTest' --tests 'com.wilton.playground.integration.GameParticipantIntegrationTest'`. Then the full suite (`L:t5-all.log`), fully green.
- [ ] **Required mutations:**
  - Replace the `MessageDigest.isEqual` match with "first candidate" → `AccountFor#handleFromAnotherGame_empty` fails.
  - Match only ids that `hides` reports now → `unblockedBetweenReadAndRemoval_handleStillRemoves` fails.
  - Move `accountFor` before `authorizeRosterActionUnlocked` → `denied_neverMatchesAHandle` fails.
  - Match against `teamInstanceRepository.findById` (unlocked) → `matchesAgainstTheLockedRoster_inOrder` fails.
  - Match against `locked.getRoster()` instead of `findRosterRowsByIdIn` → `memberLeftWhileTheRemovalWaited_hiddenUserNotFound` and `matchesAgainstTheLockedRoster_inOrder` fail.
  - Throw `ResourceNotFoundException("hidden user", "id", hiddenUserId)` → `noMatch_hiddenUserNotFound_fixedMessage_nothingRemoved` and `errors_carryNoAccountIdHandleOrName` fail.
  - Authorize with `List.of(principal.id())` → `plainMemberWithTheirOwnHandleForABlockedTeammate_sameErrorAsRemovingThemById_teammateStays` fails.
  - Drop `@Transactional` from the new method → `isTransactional` fails (and the integration tests fail on the `FOR UPDATE` lock).
  - Skip `recordLeaves` → `loggedGame_removed_recordedAsALeave` fails.
- [ ] **Step 5: Commit** `feat(game): remove a hidden team member by handle`.

## Task 6: Refuse a self-join onto a game across a block with its organizers (about 665 lines)

**Files:** see "File map (B1a-2)", rows for Task 6.

**Interfaces.** Consumes `FollowService.blockedAmong`, `GameAccess`, `GameAuthScope.of(Game)`, `GameOwnershipResolver.resolve`, the roster locked by `lockTeamInstanceForRosterAction`, and `T:integration/GameRowLockGate` (existing). Produces `GameParentAdmins` and `SelfJoinAcrossABlock`; no later task uses them.

- [ ] **Step 1: Write the failing tests.**

```java
// LeaguePrincipalAttributeContributorTest
@Test void parentAdmins_league_adminMembersAndOrganizationAdmins() { }   // catches: org admins left out (Cerbos grants them)
@Test void parentAdmins_group_adminMembersOnly() { }                     // catches: plain members counted
@Test void parentAdmins_standalone_emptyWithNoQuery() { }

// SelfJoinAcrossABlockTest (followService and gameParentAdmins are mocks)
@Test void callerInABlockWithTheOwner_throwsTheGivenText() { }
@Test void callerInABlockWithAnEditor_throws() { }
@Test void leagueGame_callerInABlockWithALeagueAdmin_throws() { }  // gameParentAdmins stubbed
@Test void noBlock_returns_oneBlockQueryOverTheOrganizers() { }
@Test void callerIsAnOrganizer_neverQueriesBlocks() { }            // owner, editor and parent admin each. DC1. catches: exemption dropped
@Test void standaloneGameWithNoOwner_onlyEditorsCount() { }        // null ownerId left out

// UserRosterCommandsTest (built with a real SelfJoinAcrossABlock over the test's followService and gameParentAdmins mocks;
// gameParentAdmins returns an empty set; GAME_ID's ownership is OWNER_ID, no editor, K30)
selfAdd_runsNoBlockQuery → split:
  singlesSelfAdd_noBlock_oneBlockQueryOverTheOwnerPerPath
    // addIndividualParticipant and addIndividualParticipants: verify(followService, times(2)).blockedAmong(Set.of(CALLER_ID), Set.of(OWNER_ID)); each add proceeds
  teamSelfAdd_noBlockQueryInTheCommandsLayer                        // the team check lives in the service (PD5): verifyNoInteractions(followService) here
  createTeamInstance_selfAdd_runsNoBlockQuery                       // guard: verifyNoInteractions(followService)
@Nested class SelfJoinAcrossABlock {
  @Test void singles_callerInABlockWithTheOwner_refusedWithTheIndividualText_beforeTheLock() { }  // "User cannot CREATE on individual-participant"; no lock, no write
  @Test void singles_callerAlreadyHasASide_inABlock_stillRefused_noMembershipQuery() { }        // DC12: no findUserIdsByGameId. catches: a singles exemption
  @Test void organizerAddsSomeoneElse_noSelfJoinCheck() { }          // only refuseMissingOrBlocked runs, as today
  @Test void policyDenied_neverQueriesBlocks() { }                   // guard (denied_neverQueriesBlocks still green)
}
recordedGame_callerAddsOnlyThemselves_addedGetsNothing               // guard: the caller is the owner (exempt)

// GameParticipantServiceImplTest (selfJoinAcrossABlock is a mock)
@Nested class SelfJoinOntoATeam {
  @Test void lockThenFreshMembershipReadThenBlockCheck_inOrder() { }
    // addUserToTeamInstance(self); the locked instance's roster stubbed WITH the caller (the stale snapshot), existsByIdAndRoster_Id stubbed false:
    // InOrder(gameWriteGate, teamInstanceRepository, permissionService, selfJoinAcrossABlock):
    // lockParentsOf → findWithLockAndRosterById → the policy re-check → existsByIdAndRoster_Id(TEAM_ID, CALLER_ID) → refuse(…, "User cannot ADD_USER on team-instance").
    // catches: the membership read moved before the lock, or taken from locked.getRoster()
  @Test void refused_nothingInserted_noEvent() { }                    // refuse throws → no addUserToTeamInstance / …Uncapped, no publishAfterCommit
  @Test void reAddOntoOwnTeam_freshReadFindsTheCaller_noBlockCheck() { }  // existsByIdAndRoster_Id true; verifyNoInteractions(selfJoinAcrossABlock); ON CONFLICT path runs as today
  @Test void addUsers_callerAmongTheIds_notOnTheTeam_blockCheckRuns() { }    // addUsersToTeamInstance. catches: check in addUserToTeamInstance only
  @Test void addingSomeoneElse_noMembershipReadForTheCaller_noBlockCheck() { }
    // never existsByIdAndRoster_Id(TEAM_ID, CALLER_ID) (the cap path's own call for the added id is unchanged); verifyNoInteractions(selfJoinAcrossABlock)
  @Test void policyDenied_neverReachesTheBlockCheck() { }
}

// SelfJoinAcrossABlockIntegrationTest (design D18, numbered as there)
// "same error" = equal message and extensions.classification, and no data for the field.
@Test void loopClosed_joinBlockOwnerRemovedByHandle_rejoinRefused_nothingWritten() { }   // 1
@Test void loopClosed_ownerBlockedJoiner_rejoinRefused() { }                              // 1, other direction
@Test void joinerInABlockWithAnEditor_refused_bothDirections() { }                        // 2
@Test void leagueGame_joinerInABlockWithALeagueAdmin_refused() { }                        // 3 (PUBLIC scheduled league game)
@Test void groupGame_madePublic_joinerInABlockWithAGroupAdmin_refused() { }               // 3: series game, updateGame → PUBLIC by its owner (K27)
@Test void plainPlayerBlocksJoinerFirst_joinSucceeds_eachSeesTheOtherHidden() { }         // 4, both directions
@Test void plainRosterMemberBlock_neverRefuses_teamAndSingles() { }                       // 5
@Test void refusal_sameErrorAsAPolicyRefusal_noIdOrName() { }                             // 6, vs a stranger's self-join of a recorded game
@Test void refusal_logsOnlyTheFixedDenyText() { }                                         // Review Focus 7, OutputCaptureExtension
@Test void acceptedInviteeOfAProtectedGame_inABlockWithTheOwner_refused() { }             // 7
@Test void ownerInABlockWithTheirEditor_addsThemself_succeeds() { }                       // DC1
@Test void blockAfterJoining_playerStays_hiddenFromThatOrganizer() { }                    // 9
@Test void memberInABlockWithTheOwner_reAddsSelfToTheirTeam_unchangedSuccess() { }
  // DC12 / K23: planned PUBLIC team game; success, the roster holds them once. catches: refusal of a re-add onto their own team
@Test void selfAddWaitingOnARemovalByHandle_refusedAfterTheRemovalCommits_staysOff() { }
  // N1, PUBLIC planned league game (only the team row lock orders the two). The owner, in a block with X, runs
  // removeHiddenUserFromTeamInstance inside GameRowLockGate.holding(…); X's self-add starts on another thread;
  // awaitWaiters(1); release. X's call answers FORBIDDEN; X is not on the roster. catches: "already on this team?" read before the lock
@Test void memberOfOneTeamInABlockWithTheOwner_selfAddsToTheOtherTeam_refused_staysOnTheirTeamOnly() { }
  // DC12: on team A, self-add to team B of the same planned PUBLIC game → same error as a refusal; on A only. catches: exemption by "on any team of the game"
@Test void singlesSideInABlockWithTheOwner_reAddsSelf_refused() { }
  // DC12: planned singles game; FORBIDDEN with the same body as a new joiner's refusal; still one side. catches: a singles membership exemption
@Test void singlesSideWithNoBlock_reAddsSelf_badRequestAsToday() { }
  // guard, K23: top-level BAD_REQUEST "Bad request"; still one side

// DirectAddAdmissionIntegrationTest
accountThatBlockedTheOwner_selfJoinsThePublicGame_succeeds → accountThatBlockedTheOwner_selfJoinsThePublicGame_isRefused
// The organizer-add tests (:156-345) and LeagueScheduleBlockIntegrationTest / OccurrenceRsvpIntegrationTest's system adds stay green (8).
```

- [ ] **Step 2: RED** (`L:t6-red.log`): `--tests 'com.wilton.playground.league.security.LeaguePrincipalAttributeContributorTest' --tests 'com.wilton.playground.core.service.impl.SelfJoinAcrossABlockTest' --tests 'com.wilton.playground.core.service.impl.UserRosterCommandsTest' --tests 'com.wilton.playground.core.service.impl.GameParticipantServiceImplTest' --tests 'com.wilton.playground.integration.SelfJoinAcrossABlockIntegrationTest' --tests 'com.wilton.playground.integration.DirectAddAdmissionIntegrationTest'` (compile failure is the expected RED for the new types; then, with the types stubbed to do nothing, the behaviour tests fail). Guards today (record them): `plainPlayerBlocksJoinerFirst…`, `plainRosterMemberBlock…`, `blockAfterJoining…`, `ownerInABlockWithTheirEditor…`, `memberInABlockWithTheOwner_reAddsSelfToTheirTeam_unchangedSuccess`, `singlesSideWithNoBlock_reAddsSelf_badRequestAsToday`. `selfAddWaitingOnARemovalByHandle…` and `memberOfOneTeam…_refused…` fail today (X gets back on, or onto team B).
- [ ] **Step 3: Implement** PD4 and PD5: `SelfJoinAcrossABlock`, the singles call in `UserRosterCommands`, and `refuseSelfJoinOntoTeam` in `GameParticipantServiceImpl` after `lockTeamInstanceForRosterAction` in both add methods. "Already on this team?" is `teamInstanceRepository.existsByIdAndRoster_Id(teamInstanceId, principal.id())`, called after the lock and only when the requested ids contain the caller; never `locked.getRoster()` (PD5, review L1).
- [ ] **Step 4: GREEN** (`L:t6-green.log`) with the Step 2 command plus `--tests 'com.wilton.playground.integration.BlockedUsersOnSharedGamesIntegrationTest' --tests 'com.wilton.playground.integration.RemoveHiddenUserFromTeamInstanceIntegrationTest' --tests 'com.wilton.playground.integration.WebSocketSubscriptionIntegrationTest'` (their fixtures put a blocked person on a game, review L2) `--tests 'com.wilton.playground.integration.RecordedGameGuardsIntegrationTest' --tests 'com.wilton.playground.integration.LeagueScheduleBlockIntegrationTest' --tests 'com.wilton.playground.integration.OccurrenceRsvpIntegrationTest' --tests 'com.wilton.playground.ModularityTests'`. Then the full suite (`L:t6-all.log`), fully green.
- [ ] **Required mutations:**
  - Check `blockedAmong` against the whole roster instead of the organizers → `plainPlayerBlocksJoinerFirst_joinSucceeds_eachSeesTheOtherHidden` fails.
  - Drop the organizer exemption → `ownerInABlockWithTheirEditor_addsThemself_succeeds` and `callerIsAnOrganizer_neverQueriesBlocks` fail.
  - Drop the "already on this team?" check → `memberInABlockWithTheOwner_reAddsSelfToTheirTeam_unchangedSuccess` and `reAddOntoOwnTeam_freshReadFindsTheCaller_noBlockCheck` fail.
  - Decide "already on this team?" before the lock (an unlocked roster read in `UserRosterCommands`) → `selfAddWaitingOnARemovalByHandle_refusedAfterTheRemovalCommits_staysOff` and `lockThenFreshMembershipReadThenBlockCheck_inOrder` fail.
  - Decide "already on this team?" from `locked.getRoster()` instead of `existsByIdAndRoster_Id` → `selfAddWaitingOnARemovalByHandle_refusedAfterTheRemovalCommits_staysOff` fails (the lock statement returns the roster from before its wait, which still lists X; review L1), and so does `lockThenFreshMembershipReadThenBlockCheck_inOrder`.
  - Exempt anyone on any team of the game → `memberOfOneTeamInABlockWithTheOwner_selfAddsToTheOtherTeam_refused_staysOnTheirTeamOnly` fails.
  - Add a singles exemption for someone who already has a side → `singlesSideInABlockWithTheOwner_reAddsSelf_refused` and `singles_callerAlreadyHasASide_inABlock_stillRefused_noMembershipQuery` fail.
  - Leave the parent admins out → `leagueGame_joinerInABlockWithALeagueAdmin_refused`, `groupGame_madePublic_joinerInABlockWithAGroupAdmin_refused` and `leagueGame_callerInABlockWithALeagueAdmin_throws` fail.
  - Throw `AccessDeniedException("blocked by " + organizerId)` → `refusal_logsOnlyTheFixedDenyText` fails (the client error is fixed, so `refusal_sameErrorAsAPolicyRefusal_noIdOrName` alone would not catch it).
  - Run the team check only in `addUserToTeamInstance` → `addUsers_callerAmongTheIds_notOnTheTeam_blockCheckRuns` fails.
  - Drop the singles call → `singles_callerInABlockWithTheOwner_refusedWithTheIndividualText_beforeTheLock` fails.
- [ ] **Step 5: Commit** `feat(game): refuse a self-join onto a game across a block with its organizers`.

## Task 6G: B1a-2 ready gate (about 0 lines)

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure run `spotlessApply` and commit `style: apply spotless`.
- [ ] **Step 2:** B1a-1 is on `main` and this branch is based on it: `git merge-base --is-ancestor <B1a-1 merge commit> HEAD`. No client gate: the SDL is additive (new mutation, input, response, union, error, one description sentence).
- [ ] **Step 3:** Run the full suite once (`L:b1a2-all.log`) and record the totals.
- [ ] **Step 4: Scope checks** (base = `L:base-2.txt`):
  - `git diff $(cat L:base-2.txt) --name-only -- src/main` equals the `J:` and `G:` rows of "File map (B1a-2)";
  - no added `log.` line; no added comment except SDL `"""` and the port's Javadoc;
  - no change to `src/main/resources/db/`, `cerbos/` or `application*.yaml`.
- [ ] **Step 5: Diff review:** the SDL equals "SDL diff (B1a-2)"; `accountFor` runs after the lock, over roster ids read by a new statement after the lock (PD6), never `locked.getRoster()`; the singles refusal runs after the policy check and before any lock, with no membership read; the team refusal runs after `lockTeamInstanceForRosterAction` and before the insert, decides membership only by `existsByIdAndRoster_Id` called after the lock (never from `locked.getRoster()`), and resolves ownership and queries blocks only for a self-join onto a team the caller is not on.
- [ ] **Step 6: PR description** (outline below).

## SDL diff (B1a-2)

`G:user.graphqls`:

```graphql
     """
     A handle for this person on this game, for you only. Not an account id: it differs on every other game and for
-    every other viewer, and cannot be turned into an account id. The same on every field of this game.
+    every other viewer, and cannot be turned into an account id. The same on every field of this game. A team
+    member's is passed to removeHiddenUserFromTeamInstance; a hidden singles side is removed by its
+    IndividualParticipant.id with removeGameParticipant.
     """
     id: ID!
```

`G:game.graphqls`, after `RemoveUserFromTeamInstanceResponse`:

```graphql
+"""Remove a team member shown to you as a HiddenUser."""
+input RemoveHiddenUserFromTeamInstanceInput {
+  teamInstanceId: ID!
+  """HiddenUser.id as this team's game showed it to you."""
+  hiddenUserId: ID!
+}
+
+type RemoveHiddenUserFromTeamInstanceResponse {
+  teamInstance: TeamInstance!
+}
```

In the result unions, after `RemoveUsersFromTeamInstanceResult`:

```graphql
+union RemoveHiddenUserFromTeamInstanceResult = RemoveHiddenUserFromTeamInstanceResponse | TeamInstanceNotFoundError | HiddenUserNotFoundError | GameReadOnlyError
```

`G:errors.graphqls`, after `TeamInstanceNotFoundError`:

```graphql
+"""
+No one on this team matches that HiddenUser.id for you: they already left or are on another team, or the handle is
+from another game, another viewer, or malformed.
+"""
+type HiddenUserNotFoundError implements Error {
+  message: String!
+}
```

`G:schema.graphqls`, in `type Mutation`, after `removeUserFromTeamInstance`:

```graphql
+  """
+  Remove a team member shown to you as a HiddenUser. Only the Game's owner, an editor, or an admin of its League or
+  Group may remove one; anyone else gets a FORBIDDEN error.
+  On a game whose result was entered after it was played, an account taken off it loses its stats for that game.
+  Returns GameReadOnlyError once the Game's League or Group is archived.
+  """
+  removeHiddenUserFromTeamInstance(input: RemoveHiddenUserFromTeamInstanceInput!): RemoveHiddenUserFromTeamInstanceResult!
```

Nothing breaking.

## Behaviour changes (B1a-2)

- `removeHiddenUserFromTeamInstance` exists: the owner, an editor, or an admin of the game's league or group removes a member shown to them as `HiddenUser`, by its handle; everyone else gets the same error as when removing someone else by account id.
- **A self-join is refused** when the joiner is in a block with the owner, an editor, or a league or group admin of the game: the generic FORBIDDEN error, the same as any other refused join. Previously allowed; `DirectAddAdmissionIntegrationTest.accountThatBlockedTheOwner_selfJoinsThePublicGame_succeeds` becomes `…_isRefused`. This includes a member of one team who self-adds to another team of the same game (they stay on their own team), and a singles side that adds itself again (today a BAD_REQUEST, now the FORBIDDEN refusal).
- **An organizer adding themselves is never refused** by this rule (DC1), and **a member who re-sends a self-add onto the team they are already on** gets exactly today's answer (DC12, K23), decided under the team row lock, so a self-add that waited on their removal by handle is refused.
- A block with an ordinary player never refuses a join.
- An invitee of a PROTECTED or PRIVATE game who is in a block with its owner can no longer join through the accepted-invitee rule (design D18 test 7).

## Not in this pull request (B1a-2)

- B1b's `removeHiddenGameEditor`; F7's replace-style roster update (a replace still drops a member hidden from the caller, design F7).
- Moving a hidden member between teams by handle; entering stats for a hidden player (F9).
- Found, not fixed: **a planned singles side that adds itself again is logged at ERROR with ids from data** (K23). `GraphQLExceptionAdvice.handleDataIntegrityViolationException` (`:73-85`) logs the `DataIntegrityViolationException` with its cause, whose PostgreSQL detail is `Key (game_id, user_id)=(…)`: the caller's own id and the game they named. It is an existing line, but Review Focus 7's rule ("no log line contains an id read from data") does not hold for it. Follow-up: refuse a duplicate singles self-add before the insert (as `admitIndividuals` does for recorded games), or log that handler's exception without its cause.
- Found, not fixed: **singles add and removal on a league or group game share no exclusive lock.** `createIndividualParticipant` (`GameParticipantServiceImpl.java:205-231`) takes the parent share lock and an unlocked `findById`; `deleteIndividualParticipant` (`:722-770`) takes the parent share lock, locks the game row only for a standalone game (`lockStandaloneGames`), and reads the participant unlocked (`findWithGameById`); `UserRosterCommands.lockedGame` (`:353-359`) locks only a standalone game. So two concurrent singles writes on a league or group game are not serialized. This PR does not depend on it (DC12: the singles refusal reads no membership). Follow-up: lock the game row for every singles roster write, as `lockStandaloneGames` does for standalone games.
- Found, not fixed: **the policy re-check inside `lockTeamInstanceForRosterAction` uses the roster the lock statement loaded** (`GameParticipantServiceImpl.java:1091-1121`), which on a league or group game can be the snapshot from before the wait (review L1). The only rule that reads it is the self-removal rule (`team_instance.yaml:78-89`, `team_member_ids`): a member removed while their own leave waited still passes it, and the leave deletes nothing. Harmless today, and the same for every roster action; this PR's own decisions (PD5, PD6) read membership with a new statement instead. Follow-up: build the re-check from a fresh roster read.

## Size (B1a-2)

| Task | Production | Tests | Total |
|---|---|---|---|
| 5 removal by handle | ~170 | ~630 | ~800 |
| 6 self-join refusal | ~125 | ~540 | ~665 |
| **B1a-2** | **~295** | **~1,170** | **~1,465** |

## PR description outline (B1a-2)

- What this adds, in plain words: an organizer can remove a hidden team member, and someone removed that way cannot rejoin by themselves while in a block with an organizer.
- Verification counts from Task 6G Step 3.
- Behaviour changes (B1a-2), including the D22 refusal, the `DirectAddAdmission` test flip, and the two exemptions (organizers; a re-add onto the caller's own team, decided under the team row lock), and that singles has no re-add exemption.
- Exact SDL diff (B1a-2).
- DC1, DC2, DC4, DC12 one line each.
- Owner questions Q2, Q4, in that order, one sentence each with its default and what would be redone.
- "Not in this pull request" (B1a-2).
- No `.claudedoc` links; the Claude Code line last.

---

## Size, both pull requests

| | Production | Tests | Total |
|---|---|---|---|
| B1a-1 | ~260 | ~1,950 | ~2,210 |
| B1a-2 | ~295 | ~1,170 | ~1,465 |
| **B1a** | **~555** | **~3,120** | **~3,675** |

The design estimated about 2,450 (460 production, 1,990 tests). The difference: the investigation file is new to git and lands whole (~430 lines, counted by the design as ~150 changed); the startup test (~70); the port and its tests (~80); the service unit tests for removal (~130); the `UserRosterCommandsTest` changes (~120); the review's added tests (team-id/game-id, `hiddenUser_hasExactlyTheIdField`, the unblock race, the re-add tests, the concurrency check on the handle, ~200); fuller path guards (~100); the N1 ruling's team check under the lock, `SelfJoinAcrossABlock` and its tests, the removal-race and other-team tests (~80); the fresh roster reads after the lock and their race test (review L1, ~55).

## Risks

- **Size.** Both PRs are above the 1,500-line convention, three quarters to nine tenths tests. Mitigation: one commit per task, each green.
- **The slice import.** All 42 `@GraphQlTest` classes now load `HiddenUsers` and its properties. A failure shows in Task 1's GREEN run and the full suite.
- **Hand-built DTOs in slices.** Tests that stub `ConversionService` and then hit a block without setting `gameId` get a `NullPointerException("gameId")`. Only tests that stub a block are affected; the fix is a `setGameId` call.
- **The guard's pinning tests are names, not proofs** (design D8). The required mutations in Tasks 2–5 are what show the tests bite.
- **Timing.** One `Mac` per handle and per candidate in `accountFor` (a roster's size); negligible.
- **D22 and invitations.** An invitee in a block with the owner can no longer join through the accepted-invitee rule. Intended (design D18 test 7), but a visible change for invitations sent before a block.
- **The ledger copy.** Between Task 1 and Task 3 the only copy of the investigation test is in `L:` (untracked, uncommitted). Task 1 Step 0 checks the move; do not clean `L:` before Task 3's commit.

## Could not be determined from the code

- **That a record-constructor failure's `BindException` carries the property value.** Read from bytecode, not run. DC3 avoids the question; `HiddenUserKeyStartupTest` asserts no `BindException` is in the chain.
- **That `@Import` and `@TestPropertySource` on the abstract `AbstractGraphQlTest` apply to every subclass.** The existing `@Import` does, so very likely; Task 1's GREEN run confirms.
- **Exact line counts.** Estimates from the design and the files read.

## Self-review notes

- Every design decision has a task: D1–D7 (Tasks 1–3), D8 (Task 4), D9 (Tasks 2–3), D16 (no DB, Cerbos or log change: scope checks in Tasks 4G and 6G), D18 (Tasks 2–6), D19 (Task 5), D22 (Task 6, with DC1 and DC12).
- Each caller security item has a test (Review Focus 1–8), tagged with its PR.
- Every commit is green: the investigation file is outside the source set until its tests pass (Task 1 Step 0), and the four tests that need Task 3's fixes land in Task 3.
- Tasks 2 (~780) and 5 (~800) are above the ~700 target, with the reason given; the others are within it.
- The cut is clean: B1a-1 ships no `accountFor`, no removal sentence in its SDL, and no D22 text; B1a-1 catches the team-id/game-id mistake on its own (`roster_handleIsComputedFromTheGameId_notTheTeamId`).
- Guards on arrival are labelled: Task 2's bystander, no-block, recording-nullable and nine mechanical files; Task 3's `ownGuests_addedByNeverHidden` and `participant_guest_unchanged…`; Task 4 entirely; Task 6's plain-player, block-after-join, owner-exemption, own-team re-add and singles no-block re-add tests.
- "Same error" comparisons are defined once per test class (message, classification, no data), never `path`/`locations`.
- The client gate can fail (its negative run must fail); in the user's client checkout it moves only `origin/*` and `FETCH_HEAD`, and it proves that with before and after records.
- The SDL diffs start from `main` `2cc8eae2`, which includes #214 (B1a-1), and from `main` after B1a-1 (B1a-2).
- No names of people, no real keys: the three key values are fake fixed strings for local and test use.

## Changes after review

| Finding | Change |
|---|---|
| Ruling: two PRs | Part 1 (B1a-1: Tasks 1–4, gate 4G) and Part 2 (B1a-2: Tasks 5–6, gate 6G), each with its own file map, SDL diff, behaviour changes, "Not in this pull request", size and PR outline; task numbers unchanged. `accountFor`, its tests and its mutation moved to Task 5; the `HiddenUser.id` removal sentence moved to B1a-2's SDL; DC1, D22's behaviour change and the `DirectAddAdmission` flip moved to B1a-2's description; the client gate stays with B1a-1; CT19 and a one-line "nothing is deployed" note replace D15's one-PR argument. |
| M1 | Task 1 Step 0 moves the untracked investigation test to `L:investigation/…java.txt` with `git status` before and after and a line count; Tasks 2–3 read it from there; the `rm` is gone from Global Constraints. |
| M2 | The three failing recording-related tests and the singles test move to Task 3; Task 2 lands only tests that pass after Task 2. To keep sizes sane, the singles `participant` change moved with them from Task 2 to Task 3, and the path guards moved from Task 3 to Task 4 (all guards). |
| M3 | Task 4G Step 2 rewritten: detached throwaway worktrees of the client, the recipe's body run by hand against B1a-1's SDL, the schema committed on the detached HEAD only, contract tests run, a negative run against `c4cdb32` that must fail, worktrees removed and pruned, the client's status recorded unchanged; run by the coordinator. |
| m1 | Converter mutation now names the integration test; new `roster_handleIsComputedFromTheGameId_notTheTeamId` (and `participant_handleIsComputedFromTheGameId`) catches the team-id mutation within B1a-1. |
| m2 | `recordedBy` pinned by `recorderBlocksViewer_recordedByIsNull`; the investigation test's null assertion made explicit; new `recordedBy` mutation in Task 3. |
| m3 | `hiddenEntry_hasOnlyTypenameAndId` replaced by `SchemaConventionsTest.BlockedUsers#hiddenUser_hasExactlyTheIdField`, with a mutation. |
| m4 | Task 5 uses the member's own handle for a blocked teammate (and a stranger's own handle); "same error" defined as message, classification and no data, in Tasks 5 and 6 and Review Focus. |
| m5 | Added `unblockedBetweenReadAndRemoval_handleStillRemoves` with a mutation. |
| m6 | PD6 says `@Transactional` and that `removeLocked` is called only from transactional methods; `isTransactional` test and mutation. |
| m7 | The notification-path test moved to `AccountHoldersOnLoggedGamesIntegrationTest` (K29, CT17). |
| m8 | `selfAdd_runsNoBlockQuery` split to match the fixture: owner only, `times(4)` (`times(2)`, singles paths only, after the N1 ruling moved the team check into the service), `gameParentAdmins` mocked empty, `createTeamInstance` still runs no block query (K30). |
| m9 | `groupGame_madePublic_joinerInABlockWithAGroupAdmin_refused` (K27); removed from "Could not be determined". |
| m10 | DC12 and CT18 (seventh departure): refuse only a join onto the game; K23 records today's answers with file and line; PD5 step 4; two integration tests, one unit test, one mutation; listed in B1a-2's behaviour changes. |
| m11 | Task 4G scope check greps the YAML for `handle-hmac-key` and the Java for the dotted name. |
| m12 | K22 and "Order with other work" correct the `GuestReuseIntegrationTest` statement and add it to Task 3's GREEN run; DC6's reason fixed. |
| m13 | `unfollowUser` and the dev-deploy key added to B1a-1's "Not in this pull request" (K28, K18); DC9 now cites K28; PD3 says a new `Mac` per call, with `concurrentCalls_sameHandles`. |
| N1 (re-check) | **Applied in two steps.** First pass: option (b) (decide "already on this side?" under the lock removal takes) works for teams, where removal and the add path's service both take the team row `FOR UPDATE` in `lockTeamInstanceForRosterAction` (`GameParticipantServiceImpl.java:1091-1121`), but not for singles on a league or group game, whose add and removal share no exclusive lock (`createIndividualParticipant` `:205-231`, `deleteIndividualParticipant` `:722-770`: parent share lock only, unlocked reads). Coordinator's ruling: **teams** take (b): authorization, the team row lock, "already on this team?" from the locked roster, then the block check, in `GameParticipantServiceImpl`; **singles** get no exemption and no new lock. Changed: Architecture, Review Focus 9, DC12 (with the other-team answer), PD5 (new `SelfJoinAcrossABlock` bean; singles before the lock, teams after it), CT18, the file map, Task 6 (tests: `SelfJoinOntoATeam` in-order unit tests, the removal-race test with `GameRowLockGate`, the other-team test, the two singles re-add tests replacing the comparison test; Steps 2–3; mutations), 6G Step 5, Behaviour changes, the PR outline, sizes (Task 6 ~650, B1a-2 ~1,410, both ~3,620; CT15), and a found-not-fixed bullet on the singles locks in "Not in this pull request (B1a-2)". Task 6 is no longer open. |
| N2 (re-check) | Task 2 Step 3 and Task 3 Step 2 split into an integration RED run (controller tests not yet written; expected failures and guards named) and a compile RED (`compileTestJava`, expected to fail only on `setGameId`); the ids-only test's inline selection is written without the `HiddenUser` arm for RED. |
| N3 (re-check) | Task 4G Step 2 records `HEAD`, `git status --short`, `git stash list` and `git worktree list` of the client checkout before the fetch and after the prune and requires an empty diff; it says that `fetch` moves only `origin/*` and `FETCH_HEAD`. |
| N4 (re-check) | K23: the recorded-game rows are marked organizers only, and the planned singles re-add is stated as known (policy passes, unique index, BAD_REQUEST "Bad request"); removed from "Could not be determined"; the existing ERROR log line with the caller's and game's ids added to "Not in this pull request (B1a-2)" as found, not fixed. |
| L1 (last look) | Team "already on this team?" is decided by a new statement after the lock, `existsByIdAndRoster_Id(teamInstanceId, principal.id())`, never from `locked.getRoster()`, whose rows come from the snapshot the lock statement took before it waited (removal deletes only the membership row and never updates `team_instance`). Changed: Review Focus 9, DC12, PD5, Task 6 (Step 3; `lockThenFreshMembershipReadThenBlockCheck_inOrder` now stubs a stale roster and pins authorization, lock, the fresh read, then the block check; `reAddOntoOwnTeam_freshReadFindsTheCaller_noBlockCheck`; the "someone else" test also checks no membership read for the caller; new mutation "decide from `locked.getRoster()`" → `selfAddWaitingOnARemovalByHandle_refusedAfterTheRemovalCommits_staysOff` fails), 6G Step 5. **Task 5 had the same problem:** PD6 matched the handle against "roster ids from the locked instance", so on a league or group game a removal that waited on the member's own leave would match, delete nothing and answer success instead of `HiddenUserNotFoundError`. Fixed the same way: roster ids by `findRosterRowsByIdIn(List.of(teamInstanceId))` after the lock (Architecture, Review Focus 5, PD6, Task 5's roster-read note, `matchesAgainstTheLockedRoster_inOrder`, new `memberLeftWhileTheRemovalWaited_hiddenUserNotFound` with `GameRowLockGate`, new mutation). The existing policy re-check inside the lock helper reads the same snapshot; recorded as found, not fixed, in "Not in this pull request (B1a-2)". Sizes: Task 5 ~800, Task 6 ~665, B1a-2 ~1,465, both ~3,675 (CT15). |
| L2 (last look) | Task 6 Step 4 adds `BlockedUsersOnSharedGamesIntegrationTest`, `RemoveHiddenUserFromTeamInstanceIntegrationTest` and `WebSocketSubscriptionIntegrationTest` to the targeted GREEN run. Tasks 4 and 5 state the fixture rule: someone in a block with an organizer joins before the block, or the viewer in the block is not an organizer. |
| #214 merged | `main` is `2cc8eae2`, the same tree as the branch head K22 read (`git diff 4e1b8a0b 2cc8eae2` is empty); the worktree branch is at it with no commits. `git diff 7fa12d13 2cc8eae2 --stat -- src/main`: seven files (`InvalidInputError`, `LogGameInputGraphQLDtoToLogGameRequest`, `GamePlayerInputGraphQLDto`, `GuestParticipantRepository`, `GamePlayerRequest`, `GameRecordingServiceImpl`, `game.graphqls`). None of the Java files is cited by Tasks 1–4. `game.graphqls` gained three lines (one at `:230`, two at `:1072`): DC6's `:1447-1463` is now `:1450-1466`; the SDL edits are located by type name and the `GuestParticipant` conflict was already planned (CT16). In tests, `GameRecordingControllerGraphQlTest.recording_recordedBy_blockedUser_isRedactedToId` moved from `:418-443` to `:483-508` (updated in "Order with other work"). Updated the header, the branch row, Global Constraints, PD1, "Order with other work", Task 1 Step 0 (also stops if `main` moved past `2cc8eae2` into a B1a-1 file) and the self-review line. |
| Built (Task 4, B1a-1) | The `USER_FIELDS` map as built differs from Task 4's text in five entries, each because the named test did not show what the plan claimed: `Follow.follower` and `Follow.following` are `SHOWN` (reachable through a shown parent's follower lists; that end of the row is the parent itself); `GameMedia.addedBy` and `VideoMedia.addedBy` are `SHOWN` (the `endLivestream` path, design F10); `ViewerFollowingUsers.nodes` stays `NOT_REACHABLE_IN_A_BLOCK` but is pinned by a new direct test, `FeedIntegrationTest.ViewerFollowingUsers#viewerBlocksSomeoneTheyFollow_thatPersonIsNotInNodes`. Final counts: `GAME_USER` 2, `NULL_WHEN_HIDDEN` 2, `LEFT_OUT_WHEN_HIDDEN` 1, `NOT_REACHABLE_IN_A_BLOCK` 8, `SHOWN` 70 (83). `BlockedUsers` has ten tests, not eight: `fieldsReturningAUnionWithHiddenUserAreGameUser` and `fieldsDocumentingABlockHaveAHidingTreatment` stop a hiding field being relabelled, and `hiddenUserIsOnlyInGameUserUnions` also refuses a field that returns `HiddenUser` directly. Task 2's `viewerBlocksRecorder_recordedByIsNullable_gameAndRecordingStillReturned` was removed as a duplicate of Task 3's `…viewerReadsRecordedBy_noError`. Six found-not-fixed items added to "Not in this pull request (B1a-1)". |
