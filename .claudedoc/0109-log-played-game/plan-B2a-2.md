# 0109 Backend B2a-2: Account holders on logged games, with every protection — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Other account holders can be put on a logged game (by `logGame` and by the organizers' add mutations), and every protection ships with them:
- the "added you" notification (at most once per person per game) and the tag;
- the refusal to re-add someone who removed themselves, and the record of that removal;
- stats deleted when an account leaves;
- the singles side kept as "Former player";
- one person per side, no third singles side, no doubles side over two;
- the stats save serialized against removals;
- every roster writer authorizing before it locks, and locking the game before it loads.

**Split ruling (D1): three pull requests, in this order.** Revised after the two plan reviews: the review fixes pushed the earlier first PR to about 3,350 lines.
- **B2a-2a "Roster and stats writes check, then lock the game, then load"** (Tasks 1–4). It adds no feature and changes no SDL:
  - removal paths authorize on scalar rows before taking any lock (D23);
  - on standalone games, admission and every removal path lock the game before loading a team or participant (D4, D5);
  - the block check reads the roster under that lock;
  - the second permission check on removals reads current roles (a scalar role query);
  - a roster batch takes parents, then every game in id order, before admission reads;
  - the stats save takes a `FOR SHARE` game lock (D6).
- **B2a-2b "Leaving a recorded game: stats, records and the singles side"** (Tasks 5–8):
  - schema: `game_tag`, `game_self_removal`, `vacated_at`;
  - the statistic removal hook;
  - the removal branch on recorded games: stats deleted, tags deleted, the self-removal record, the singles vacate.
  - Other accounts are still refused on recorded games (B2a-1's interim rule stays).
- **B2a-2c "Other account holders on logged games"** (Tasks 9–13):
  - admission steps 5 and 6 (`DUPLICATE_PLAYER`, `SIDE_SIZE` for singles and doubles, `PlayerLeftGameError`), and a roster batch naming each team once;
  - tags and `ADDED_TO_GAME` (at most one per person per game), in the same commit that lifts the interim refusal;
  - `logGame` accepts accounts;
  - `Game.selfRemovedUsers`.
- **Sizes** (estimates per task below): 2a about 1,450 changed lines with tests, 2b about 2,090, 2c about 2,830; total about 6,370.
- **Starting points:** 2a needs nothing from the open score-FK PR and can be cut from `main` today. 2b is the first branch that needs those cascades (Task 7 deletes scored singles sides), so Task 5 Step 0 checks for them.
- **Why the boundaries are safe:**
  - After 2a and after 2b, no account but the caller can be put on a logged game: the interim `PlayerNotAddableError` stays in `UserRosterCommands`, and `ACCOUNTS_NOT_SUPPORTED` stays in `logGame` (Task 4 and Task 8 grep both).
  - In 2c, the commit that makes accounts reachable (Task 10) is the one that adds the tag and the bounded notification. Task 9 has already added the re-add refusal and the side rules, and 2a's locks, 2b's removal protections and B1's history filter are already merged.
  - No intermediate commit of any branch lets another account onto a logged game without every protection.

**Architecture:**
- **Authorize, lock, load (Tasks 1–2).**
  - Removal paths read scalar rows, ask Cerbos, then take locks, then load, then check again on the locked state (D23).
  - On a standalone game (no league, no group) every roster writer locks the `game` row before it loads any team instance or participant: admission in `UserRosterCommands` right after authorization, and the delete and remove paths in `GameParticipantServiceImpl`.
  - Admission's block check and recorded-game rules read rosters and `isRecorded()` from that locked state.
- **Stats (Task 3).** The stats save locks its games `FOR SHARE` in id order right after the parent lock. A save and a removal serialize on the game row, while saves still run together.
- **Leaving (Tasks 5–7).** A package-private component `RecordedGamePlayers` runs under the game lock. For the accounts that were on a recorded game before the write and are not after it, it runs:
  - the `GameParticipantRemovalHook`s (the statistic module deletes those accounts' stats rows for that game);
  - the `game_tag` delete;
  - a `game_self_removal` row when the caller's own account left.
  - A singles player removing themselves from a recorded game vacates the row (`user_id` NULL, `vacated_at` set) instead of deleting it.
- **Joining (Tasks 9–12).**
  - After authorization and the lock, `UserRosterCommands` checks, in order: blocks; one person per side and the side sizes; self-removals.
  - After the write, the accounts that **joined** (on the game after, not before) and were added by someone else each get one `game_tag`. Those never told before about this game get one `AddedToGameNotificationEvent` per game, delivered after commit.
  - `logGame` validates accounts (duplicates, existence, blocks) before its insert and uses the same tag-and-notify call.
  - `Game.selfRemovedUsers` lets organizers see who left.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring GraphQL, Spring Modulith (`@ApplicationModuleListener`), Spring Data JPA / Hibernate 7.4.15, PostgreSQL 18, Cerbos 0.50, JUnit 5 + Mockito + AssertJ + Awaitility, Testcontainers.

**Spec:**
- `.claudedoc/0109-log-played-game/design.md` (this folder):
  - §3 D-L7 (all of it), D-L5, D-L13 (the four owner defaults, unchanged);
  - §4 blocks marked B2a-2 and the JPA paragraph;
  - §5 lines marked B2a-2 and the union note under "mutations and result unions";
  - §6 module table, Events, "Recorded-game guards" (the `UserRosterCommands` row), "Logging";
  - §7.1 rows "Add a self-removed account back", "Remove oneself", "See `selfRemovedUsers`";
  - §9 B2a-2, §10 B2a-2 row, §12 R4, R5, R8, R12, §15.
- `design-db-review.md` (DB-I2, DB-I3, DB-N4, DB-N5, DB-N7) and `design-adversarial-review.md` (C1, N1, N4).
- `plan-B0.md` (D2, D5, D12, K6, §9 B0) and `plan-B2a-1.md` (DC6, DC8, DC9, DC13, D10, D14, "Not in this pull request", Q2), for the deferrals this plan collects.
- `plan-B2a-1-db-review.md` and `plan-B2a-1-adversarial-review.md`, for what reviewers attack; `plan-B2a-2-adversarial-review.md` and `plan-B2a-2-db-review.md`, the reviews of this plan (see "Review response").
- Requirements: `W:.claudedoc/0109-log-played-game/requirements.md` (P11–P14, T1–T9, C3, §5.1, §14).
- Every location below was read at `4d32d62c` (main, B2a-1a and B2a-1b merged). Locate code by class and member name; line numbers are hints.
- **Base requirement:** B2a-2b is cut from a `main` that contains the separate score-FK fix PR (DC12); Task 5 Step 0 checks it. B2a-2a does not need it: no 2a test enters a tennis or pickleball set or game score and then deletes that side or game (D5 test note).

**Path prefixes:** all in the worktree unless marked `W:`.

| Prefix | Path |
|---|---|
| `J:` | `src/main/java/com/wilton/playground/` |
| `T:` | `src/test/java/com/wilton/playground/` |
| `G:` | `src/main/resources/graphql/` |
| `P:` | `cerbos/policies/` |
| `V1:` | `src/main/resources/db/migration/V1__initial_schema.sql` |
| `W:` | `/home/kevinlee/workspace/playground/playground-web-client/` |

## Global Constraints

- **Worktree and branches.**
  - Worktree: `/home/kevinlee/workspace/playground/playground-backend-b2a2`.
  - B2a-2a is on `feat/0109-b2a2-account-holders`, from `main` as it is now. It does not wait for the score-FK PR.
  - B2a-2b is on `feat/0109-b2a2b-leaving`, cut from `main` after B2a-2a merges. B2a-2c is on `feat/0109-b2a2c-account-holders`, cut from `main` after B2a-2b merges. Both are cut in the same worktree: `git switch main && git pull && git switch -c <branch>`.
  - Logs go in `/home/kevinlee/workspace/playground/playground-backend-b2a2/.superpowers/sdd/plan-B2a-2/`. Task 1 Step 0 creates it; it is never committed.
  - Diff bases: the merge-base recorded in Task 1 Step 0 (`base-2a.txt`), Task 5 Step 0 (`base-2b.txt`) and Task 9 Step 0 (`base-2c.txt`).
  - **The score-FK PR (DC12) must be merged before B2a-2b is cut.** Task 5 Step 0 stops if V1 lacks the four cascades.
- **Working directory.** Every command starts with `cd /home/kevinlee/workspace/playground/playground-backend-b2a2 &&` and uses absolute paths for logs. A subagent's shell starts in another repository and resets between calls.
- **One backend test run at a time.**
  - Every Gradle test command is written `flock /tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock ./gradlew test --tests '…'` (several `--tests` allowed).
  - If the controller names a different lock in a dispatch (it changes when the machine restarts), use that one. Never run Gradle tests without a lock.
  - Compile (`./gradlew compileJava compileTestJava`) and `spotlessApply` / `spotlessCheck` take no lock.
  - Pipe every run to `2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b2a2/.superpowers/sdd/plan-B2a-2/<name>.log` and read the log. Never re-run to grep.
  - Testcontainers `initializationError` means Docker Desktop is down: run `docker.exe desktop start`, then re-run once.
  - A burst of Cerbos `Connection refused` right after a restart is environmental: re-run once.
- **TDD.** Each task writes its failing tests first and records the RED run. A test that passes before the change is a *guard*. It is labelled `// guard` in the plan (not in code), and its passing run is recorded.
- **Mutation check.**
  - Every non-guard test names the production break it must catch (`catches:`).
  - Each task names one or two **required mutations**. The reviewer applies each by hand, runs the named test under the lock, sees it fail, and reverts. Mutations are never committed.
- **Full suite before every commit** (rule of this repository).
  - Command: `flock /tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock ./gradlew test`, log `<task>-all.log`, run after the task's targeted GREEN run.
  - A failure goes back to the task; then one more full run.
- **Checkpoint review (user rule).** After each task's GREEN and before its commit, in order: a code-simplifier pass, the comment-sicko pass (`.claude/agents/comment-sicko.md`), a code-reviewer pass, then fix rounds. All subagents run on Opus.
- **Editing.** Source edits use the Edit and Write tools only. No `sed -i`, heredocs, scripts or shell redirection into source files (redirection into the log folder is fine). Never `git stash`.
- **Git.**
  - Run `./gradlew spotlessApply` before each commit.
  - Stage explicit paths, never `.claudedoc/` or `.superpowers/`.
  - One commit per task: `git add <paths> && git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`.
  - A denied `git add` or `git commit` is reported, not worked around.
- **Schema.** Edit `V1:` in place; no new Flyway file (no deployed database). The integration tests load V1 from scratch.
- **Cerbos validation** (Task 7, guards only):
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b2a2 && docker run --rm -v /home/kevinlee/workspace/playground/playground-backend-b2a2/cerbos/policies:/policies ghcr.io/cerbos/cerbos:0.50.0 compile /policies > <LOG> 2>&1; echo "exit=$?" >> <LOG>
  ```
  A run counts only if the log names every suite, reports a non-zero number of tests, and ends `exit=0`.
- **Repository names.**
  - Derived query names put `_` at every step into a related or embedded object and nowhere else. `RepositoryQueryNamingConventionsTest` enforces this and treats an `@EmbeddedId` as a step: `findById_GameIdIn`.
  - `@Query` methods are not derived queries.
  - Run `RepositoryQueryNamingConventionsTest` in every GREEN run that adds a repository method.
- **Module edges unchanged.**
  - core: new types go in `core.domain`, `core.repository`, `core.service`, `core.service.impl`, `core.service.dto.event`, `core.exception`, `core.controller(.dto.error)`.
  - statistic implements `core.service.GameParticipantRemovalHook` and calls `GameWriteGate` (`core :: service`, allowed).
  - notification reads `core :: service.dto.event`, `core :: service` and `core :: factory` (allowed, `J:notification/package-info.java`).
  - No `package-info.java` change; `ModularityTests` runs in each full suite.
- **Errors (graphql-best-practice).**
  - Legacy mutations keep their unions, except where §"GraphQL schema diff" adds a member.
  - State rules are `InvalidInputError { field, code }` or a typed error.
  - Authorization failures on these legacy mutations stay top-level FORBIDDEN.
  - A malformed batch (the same team twice, D24) is a top-level BAD_REQUEST, as `createTeamInstances`' mixed-game refusal is today.
- **Privacy and logging.**
  - **B2a-2 adds no application log line.**
  - No exception message or error extension names a guest name, a caption, a time zone, a location, a URL, a header value, a request id, a share token, or an id read from stored data.
  - The new messages are fixed strings:
    - `PlayerLeftGameError`: "These accounts removed themselves from this game."
    - `logGame`'s `UserNotFoundError`: "This account doesn't exist."
    - D24: "A batch may name each team instance once."
    - D23 reuses today's denial strings, which name only the action and the resource kind.
  - A not-found raised after admission's lock names only the id the caller sent (D4).
  - The `userIds` / `userId` typed fields carry only ids the caller sent.
  - A wrong share token is still answered exactly like a missing one (B2a-1b, untouched).
  - **Framework logging.** Hibernate logs every converted JDBC exception at WARN with PostgreSQL's DETAIL (B2a-1 Global Constraints; design Q4 is deferred to its own PR). So no expected path in B2a-2 reaches a constraint:
    - a tag is inserted only for an account that joined in this write, under the game lock (D15, D25);
    - a self-removal row and an add notice are inserted only after an existence check under the lock (D9, D22);
    - the identity CHECK is satisfied by construction (D10);
    - deleting a scored side relies on the cascades of DC12.
    - A violation of any of these is a bug and fails a test.
- **Comments.**
  - None unless on the keep-list in `.claude/agents/comment-sicko.md` (GraphQL descriptions; Javadoc on API another module calls).
  - New Javadoc in this plan:
    - `GameParticipantRemovalHook` (statistic implements it);
    - `GameWriteGate.shareLockGames` (statistic calls it);
    - `GameRepository.findWithShareLockByIdInOrderByIdAsc`, and the rewritten lock-order paragraph on `findWithLockById` (`core :: repository` is a named interface statistic uses).
  - Nothing else.
- **Backend `CLAUDE.md`.**
  - `@Autowired` constructors; no wildcard imports or inline fully qualified names.
  - Unit tests use `MockitoAnnotations.openMocks(this)`, manual constructor injection, `@Nested` and AssertJ.
  - Controller tests extend `AbstractGraphQlTest`.
  - Integration tests extend `AbstractIntegrationTest` (recording tests extend `AbstractGameRecordingIntegrationTest`) and create data through mutations. `JdbcTemplate` is used only for a state the API cannot reach (a hand-built bad row, a held transaction).
- **PR descriptions** never link `.claudedoc` files and end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Nothing is deployed: "deployed" means merged to `main` and pulled locally.

## Review Focus

1. **A singles game where the player left, and the organizer then tries to put someone on that side.**
   - Expected: while the "Former player" row exists, adding anyone is `SIDE_SIZE` (the person who left, another account, the organizer themselves). After the organizer deletes that side (its score goes with it, DC12), adding another account works, and adding the person who left is `PlayerLeftGameError`.
   - Tests: `recordedSingles_vacatedRow_ownerAddsThemselves_sideSize` (Task 9); `owner_deletesTheFormerPlayerSide_removesItAndItsScore` (Task 7); `formerPlayerSide_deletedByTheOwner_thenAnotherAccountAdded_theLeaverRefused` (Task 10).
2. **An organizer moves a player from team 1 to team 2 in one `updateGameParticipants` batch on a logged game.**
   - Expected: not a leave and not a join. Stats are kept; no self-removal row, no new tag, no notification, no `DUPLICATE_PLAYER`.
   - Tests: `updateTeamInstances_recorded_moveBetweenTeams_isNotALeave` (Task 7); `rosterBatch_movingAPlayerBetweenTeams_notifiesNobody_keepsTheirStats` (Task 10).
   - In two separate calls, the move is a leave and a join (Task 7 `ownerMovesThemselvesInTwoCalls_statsGone_recordClearedOnReturn`).
3. **One add that names a blocked account and a self-removed account.**
   - Expected: `PlayerNotAddableError` with only the blocked id (the block check is step 4, before step 6); nothing saved.
   - Test: `batchAdd_blockedAndSelfRemoved_blockRefusalWins_nothingSaved` (Task 10).
4. **Two organizers add the same friend to the two teams of one logged game at the same moment.**
   - Expected: one succeeds. The other waits on the game lock and gets `DUPLICATE_PLAYER`. Exactly one tag and one notification.
   - Test: `concurrentAdds_sameAccountToBothTeams_oneDuplicate_oneNotification` (Task 10).
5. **A `logGame` naming the same friend twice, once per side.**
   - Expected: `InvalidInputError DUPLICATE_PLAYER` at `sides[1].players[0].userId`; nothing saved, nobody notified. With the friend named once, the friend is notified exactly once and the logger never.
   - Tests: `logGame_sameAccountOnBothSides_duplicateAtTheSecondPlace_nothingSaved`, `logGame_withAFriend_friendNotifiedOnce_loggerNever` (Task 11).
6. **An organizer adds a friend, removes them, and adds them again, several times.**
   - Expected: each add writes a tag. The friend gets one "added you" notification in total.
   - Test: `ownerRemovesTheFriend_thenAddsThemBack_tagAgain_noSecondNotification` (Task 10).
7. **An add to a full logged doubles side, and a roster replacement with three people.**
   - Expected: `SIDE_SIZE` (guests count), with no tag and no notification. A full side replaced by two other people is allowed.
   - Tests: `addUsers_overTheDoublesCap_sideSize_noTagNoNotification` (Tasks 9 and 10); `recordedDoubles_fullSideReplacedByTwoOthers_isDelegated` (Task 10).

---

## Findings (what the code does today)

| # | Path | Today | Evidence (class.member, `4d32d62c`) |
|---|---|---|---|
| F1 | Admission | `UserRosterCommands` reads a scalar `GameAuthRow` → `GameAuthScope(gameId, status, visibility, leagueId, groupId, recorded)` → Cerbos → `admitIndividuals` / `admitToTeams` → delegate. There is no lock anywhere in it. On recorded games, `refuseOnRecordedSingles` / `refuseOnRecordedTeams` refuse every other account (`refuseOtherAccounts`, before the block query), and also the caller on a second side or as a third singles row, all with `PlayerNotAddableException`. | `J:core/service/impl/UserRosterCommands.java` (`admitIndividuals`, `admitToTeams`, `refuseOnRecorded*`, `refuseBlocked`, `addedBySomeoneElse`) |
| F2 | Rosters read for admission | `teamAccess` / `existingTeams` read `findRosterRowsByIdIn` before authorization, unlocked. Admission uses that roster for the block check and the interim refusal (`TeamAdd.roster`). | `UserRosterCommands.teamAccess`, `existingTeams`, `admitToTeams` |
| F3 | Team add/remove lock | `lockTeamInstanceForRosterAction`: `findGameIdById` → `lockParentsOf` → `findWithLockAndRosterById` (**team row first**; the game is never locked) → per-target Cerbos → `requireWritable`. It serves `addUser(s)ToTeamInstance` and `removeUser(s)FromTeamInstance`. **Authorization comes after the team lock.** | `GameParticipantServiceImpl` (`:988-1017`) |
| F4 | Deletes | `deleteIndividualParticipant(s)`: `lockParentsOf(findGameIdsByIdIn)` → `findWithGameById(In)` (game loaded unlocked) → Cerbos (`canUserPerformActionStrict` / `assertBatchPermitted`) → `delete`. `deleteTeamInstance(s)`: `findWithRosterById` / `findWithGameAndRosterByIdIn`, unlocked, then Cerbos. Both enrichers are built from `GameAuthScope.of(game)` through `RosterResources`. | `:698-853`, `:1038-1065` |
| F5 | Roster replacement | `updateTeamInstance`: `findGameIdById` → `lockParentsOf` → `findWithLockById` (game first) → team. `updateTeamInstances`: `lockParentsOf(all)` → `findWithLockByIdInOrderByIdAsc(all games)`, for **every** game in the batch (league and group too), before loading teams. Requests apply in order, so for a team named twice the last roster wins. `updateTeamInstanceFields` replaces the roster set and ignores `maxTeamSize` (design R5). | `:385-520`, `:445-449`, `:486-514`, `:551-585` |
| F6 | Singles score lock | B2a-1 Task 7: singles score paths lock standalone games first, through `GameParentLock.standaloneGameIds().forEach(gameRepository::findWithLockById)`. | `GameWriteGate.GameParentLock.standaloneGameIds`; `updateIndividualParticipant(s)` (`:593`) |
| F7 | Stats save | `AbstractStatisticService.convertSaveRequestsToEntities`: `lockParentsOf(gameIds)` → `getGamesAndValidateType` (plan-filtered `getGames`) → `requireCovers` → existing rows → `areUsersInGame` (IAE "User X is not in Game Y") → Cerbos → `requireWritable(STATS)`. No game row lock. `AbstractStatisticService` holds `gameWriteGate`, not `GameRepository`; ten subclasses pass constructor arguments. The statistic module never writes `game`. | `J:statistic/service/impl/AbstractStatisticService.java` (`:165-243`) |
| F8 | Stats tables | Ten, each `UNIQUE (user_id, game_id)`, with FKs cascading from `game`; no table references a stats row. `basketball_stats` requires only `game_id` and `user_id`. Entities: `BasketballStats`, `PickleballStats`, `TennisStats`, `VolleyballStats`, `Football{Offensive,Defensive,SpecialTeams}Stats`, `Baseball{Batting,Pitching,Fielding}Stats`. `SportType` also has `SOFTBALL` and `SWIM` (no stats tables). | `J:statistic/domain/**`; `V1:` |
| F9 | Removal side effects today | Removal deletes the row or membership, ends the livestream, and publishes `GameParticipantRemovedEvent` / `TeamRosterUpdatedEvent`. Stats rows and media stay. Nothing records who removed whom. | `GameParticipantServiceImpl` removal methods |
| F10 | Identity | `individual_participant_user_xor_guest` CHECK; partial unique indexes on `(game_id, user_id)` and `(game_id, guest_participant_id)`; `fk_individual_participant_user ON DELETE CASCADE`. | `V1:416-446` |
| F11 | Vacated row in Cerbos | `individualParticipantContext` omits `participant_user_id` when it is null. The user self rules for `update`/`delete` compare it without `has()`, so a missing attribute denies. Owner and editor `delete` are unconditional. | `J:common/security/ResourceAttributeEnrichers.java`; `P:individual_participant.yaml` (`:60-95`) |
| F12 | `participant` resolver | The `IndividualParticipant.participant` batch mapping skips rows with neither id. The SDL field is `IndividualParticipantWho!`, so a vacated row would be a non-null error today. | `GameParticipantController.participant`; `G:game.graphqls` (`:252-258`) |
| F13 | Persistable precedent | `league.competition.domain.GameResult implements Persistable<Long>`: `@Transient isNew = true`, and `@PostPersist @PostLoad` mark it not new. `GameResultRepositoryTest.PersistableContract.saveOfNewEntityIssuesSingleInsertNoSelect` pins one insert and no load with Hibernate Statistics. | `J:league/competition/domain/GameResult.java`; `T:league/competition/repository/GameResultRepositoryTest.java` (`:44-62`) |
| F14 | Auditing base | `AbstractAuditingEntity<T> extends AbstractTimestampEntity<T>`: `created_by`, `last_modified_by`, `created_date`, `last_modified_date` (dates initialised to `Instant.now()`); `abstract T getId()`. | `J:common/domain/` |
| F15 | Notifications | `CoreEventNotificationListener` (`@ApplicationModuleListener`, after commit, async) turns core events into `CreateNotificationRequest`s. Also: the `NotificationTemplate` enum; a converter switch per template (`longOrNull`); `NotificationController` batch mappings (`game` through `gameService.getGames(ids, …)`, where an unreadable game gets no entry and resolves null; users through `resolveUsersForNotifications`); a type-resolver switch in `GraphQLConfig`. Users cannot delete notifications. | `J:notification/**`; `J:configuration/graphql/GraphQLConfig.java` (`:280-…`) |
| F16 | `logGame` accounts | `requireTheCallerAtMostOnce` throws `ACCOUNTS_NOT_SUPPORTED` for any other `userId`, and `DUPLICATE_PLAYER` for the caller twice. `requireFormat` counts accounts and guests against `maxTeamSize`. `saveSide` writes rosters with `getReferenceById` (no existence check). There is no block check. | `GameRecordingServiceImpl` (`:134-173`, `:195-214`, `:245-255`, `:337-365`) |
| F17 | Error types | `PlayerNotAddableException(Collection<Long>)` sorts ids and has a fixed message. `PlayerNotAddableError(message, userIds)`. `InvalidInputException(field, code)` → `InvalidInputError.from`. `UserNotFoundError(message, userId)`. `ResourceNotFoundException` messages contain the id. | `J:core/exception/`, `J:core/controller/dto/error/`, `J:common/controller/dto/error/` |
| F18 | Add-mutation catches | The six add mutations catch `ResourceNotFoundException`, `GameReadOnlyException`, `PlayerNotAddableException`, and (adds only) `IllegalArgumentException` → `InvalidParticipantTypeError`. `InvalidInputException` is not an IAE. `updateGameParticipants` catches no IAE, so an IAE there reaches `GraphQLExceptionAdvice.handleIllegalArgumentException` → BAD_REQUEST. | `GameParticipantController`; `J:common/controller/GraphQLExceptionAdvice.java` |
| F19 | `deleteGame` | `lockParentsOf` → `findWithLockById` → cascade delete: parent → game → children, the same order the restructured removal paths take. | `GameServiceImpl.deleteGame` (`:556-575`) |
| F20 | RSVP withdraw | `OccurrenceRsvpServiceImpl` calls `deleteIndividualParticipant` (`:404-406`) and `removeUserFromTeamInstance` (`:455`), on group games only. | `J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java` |
| F21 | Lock test kit | `GameRowLockGate`: `holding(transactionManager, jdbc, label, step)`, `holdingThenRollingBack`, `hold`, `awaitWaiterOn(sqlFragment)` / `awaitWaitersOn(fragment, n)` (lower-case substring match on waiting queries), `withoutWaiting`, `release`. `GameRowLockSemanticsIntegrationTest.SINGLE_GAME_LOCK = "id=$1 for no key update"` matches only `findWithLockById`. `ArchiveRaceSupport.GAMES_IN_ID_ORDER_LOCK = "id for no key update"` matches the ordered finder, and its Javadoc says the single finder never matches it. `GameRepositoryLockSqlTest` asserts the rendered clauses `for no key update( of \S+)?$` and `order by \S+\.id( asc)? for no key update( of \S+)?$`. | `T:integration/`, `T:core/repository/` |
| F22 | Recording test kit | `AbstractGameRecordingIntegrationTest`: `Account(tester, id)`, `account(sub)`, `LogPlayer(boolean me, String guestName)`, `me()`, `guest(name)`, `named(team, …)`, `logTennisSingles`, `logBasketball`, `loggedPublic`, `saveOwnStats`, `mutation`, `mutationTypename`. `AbstractIntegrationTest.awaitNotificationCount(tester, n)`. | `T:integration/` |
| F23 | `GameMember` | `game_member(game_id, user_id, role)`, `GameRole { OWNER, EDITOR }`; `GameMemberRepository.findByGame_IdInAndUser_Id(Collection<Long>, Long)`. | `J:core/domain/GameMember.java`, `J:core/repository/GameMemberRepository.java` |
| F24 | Score FKs | `fk_tennis_set_score_individual`, `fk_tennis_set_score_team`, `fk_pickleball_game_score_individual`, `fk_pickleball_game_score_team` have no `ON DELETE` action at `4d32d62c`. So deleting a scored tennis or pickleball side, or such a game, fails on the FK. The separate FK-fix PR adds `ON DELETE CASCADE` (DC12). | `V1:868-869`, `V1:931-932` |
| F25 | Capped team adds | Only `TennisFormat.DOUBLES` and `PickleballFormat.DOUBLES` have a `maxTeamSize` (2); basketball, volleyball and football formats return null. On a capped team, `addUsersToTeamInstance` runs an all-or-nothing `INSERT … WHERE count + new <= :maxTeamSize`. When it writes fewer rows than asked, it only logs at DEBUG and returns success. `addUserToTeamInstance` throws `IllegalStateException` on a full team. | `TeamInstanceRepository` (`:75-88`); `GameParticipantServiceImpl` (`:880-927`) |
| F26 | A team named twice in one batch | `UpdateTeamInstancesInputGraphQLDto` has no duplicate check. `existingTeams` keeps one entry per team (`putIfAbsent`), but admission builds one `TeamAdd` per request and checks the **union** of all their ids against blocks. The delegate writes the last request's roster, a subset of that union, so the block check cannot be bypassed today. | `UpdateTeamInstancesInputGraphQLDto`; `UserRosterCommands.updateTeamInstances`, `admitToTeams` |
| F27 | Hibernate lock rendering | Hibernate 7.4.15 renders `PESSIMISTIC_WRITE` as `for no key update` and `PESSIMISTIC_READ` as `for share` on PostgreSQL (db review, read in bytecode). Two texts exist for each statement: the `org.hibernate.SQL` log line has JDBC `?` placeholders (`where g1_0.id=? for no key update of g1_0`), and `pg_stat_activity`, which `GameRowLockGate` waiters read, has pgjdbc's `$1`. | `plan-B2a-2-db-review.md` "Verified" and finding 9 |
| F28 | `userIds` has three states | `UpdateTeamInstanceInput.userIds: [ID!]` may be omitted, null, or a list. `UserRosterCommands` tests `getUserIds().isPresent()` (so an explicit null skips admission; since 2a it is still authorized there before the service is called, and only an omitted `userIds` skips the check). The service writes with `callIfNotOmitted(…, Set.of())`, so **an explicit null clears the roster**, and `kindsOf` counts it as a roster write (`!isOmitted()`). | `UserRosterCommands` (`:146, :162, :177`); `GameParticipantServiceImpl.updateTeamInstanceFields`, `kindsOf` (`:560-585`); `ArgumentValueUtil.callIfNotOmitted` (`:26-31`) |
| F29 | Roles in permission checks | `GameOwnershipResolver.resolve` loads `GameMember` entities (`findWithUserByGame_Id`, sorted by id). A second call in the same persistence context returns the already-managed instances, with their old roles. `transferGameOwnership` changes roles in place. | `J:core/service/GameOwnershipResolver.java`; `GameMemberServiceImpl.transferGameOwnership` (`:117-133`) |
| F30 | Locks on league and group roster paths | `updateTeamInstance` locks parents, then the game, on **every** game, and loads the team unlocked. `lockTeamInstanceForRosterAction` locks parents, then the team row. RSVP withdraw takes series → rsvp → parent → team row and never the game row on group games. The batch `updateTeamInstances` locks parents and games and loads teams unlocked. `deleteTeamInstances` deletes team rows through `deleteAllById` over a `HashSet` (hash order) and, on league and group games, takes no game lock. `LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam` replaces a league team's roster after a plain `findById`, with no lock. `TeamInstance` has no `@Version`, so a roster-only change writes only `team_instance_members` rows: the insert takes `FOR KEY SHARE` on the team row, and the delete takes nothing on it. Neither conflicts with a `FOR NO KEY UPDATE` team-row lock. | `GameParticipantServiceImpl` (`:385-400`, `:436-455`, `:576-585`, `:988-1017`, `deleteTeamInstances`); `OccurrenceRsvpServiceImpl` (`:404-455`); `LeagueScheduleServiceImpl` (`:307-336`); `J:core/domain/TeamInstance.java` |

## Design corrections

The code wins. Each item gives what the design says, what the code shows, and the ruling built here.

- **DC1. Guest duplicates** (§5, §9, §10).
  - *Design:* "Duplicates incl. guests"; `AddGuestToTeamInstanceResult` gains `InvalidInputError`; a test "the same guest id on both sides refused".
  - *Code:* in B2a-2 no input can name an existing guest. `addGuestToTeamInstance` takes a `displayName` and always creates a new row. `logGame` takes `newGuestName` only. `guestId` arrives in B2b (`GamePlayerInput.guestId`) and B2c (`GuestInput`). A new guest can never be a duplicate.
  - *Ruling:* the guest half of the duplicate rule, the routing of `addGuestToTeamInstance` through `UserRosterCommands` (plan-B0 D5) and the union member move to the PRs that add guest ids.
    - B2b checks a `guestId` repeated within one `logGame`.
    - B2c routes `addGuestToTeamInstance` / `addGuestParticipant` through admission under the game lock, with the guest duplicate rule, and adds `InvalidInputError` to their unions.
    - A union member nothing can return is not added (same reasoning as B2a-1 DC8).
  - Guests **do** count toward the doubles cap in step 5 (D12), because that rule reads the side's stored guests.
- **DC2. `applySides` "writes … through `UserRosterCommands`"** (§6).
  - *Code:* the logger owns the game it is creating, so per-row Cerbos checks cannot refuse, and they would cost one call per player (B2a-1 DC6).
  - *Ruling:* `logGame` keeps writing sides with repositories, and calls the same pieces admission uses: the block query, and `RecordedGamePlayers.added` for tags, notices and the event (D16). The self-removal and side rules have nothing to check on a game being created.
- **DC3. `GameParticipantRemovalHook.onAccountsRemoved(gameId, userIds)`** (D-L7).
  - *Code:* the caller holds the locked `Game`; the hook would have to load it again to know the sport.
  - *Ruling:* `onAccountsRemoved(Long gameId, SportType sportType, Set<Long> userIds)` (D7), so the statistic side deletes from that sport's tables only, with no read.
- **DC4. "`AbstractStatisticService.convertSaveRequestsToEntities` locks … (`GameRepository.findWithShareLockByIdInOrderByIdAsc`)"** (D-L7).
  - *Code:* `AbstractStatisticService` has no `GameRepository`; adding it means ten subclass constructors and ten test setups (F7).
  - *Ruling:* the repository method is added as designed and called through `GameWriteGate.shareLockGames(Collection<Long>)`, which the service already holds (D6). Same statement, same place in the save.
- **DC5. Step 1 "`lockParentsOf` takes the parent share lock"** inside admission (D-L7).
  - *Code:* single-game admission locks only standalone games, which have no parent.
  - *Ruling:* single-game admission takes no parent lock; on league and group games the delegated service method takes it exactly as today. The **roster batch** is the exception: it takes `lockParentsOf` for all its games, then all its games in id order, because the delegate takes exactly that sequence and admission must not get ahead of it (D4, adversarial review 5).
- **DC6. Step 5 "accounts … already on another side"** does not say which games.
  - *Design:* steps 6 and 8 are explicitly "recorded games"; R6 keeps direct adds on planned games "as the server has it".
  - *Ruling:* one-person-one-side and the side sizes apply to recorded games only (D11). Planned games keep today's behaviour.
- **DC7. B2a-1's interim codes.** B2a-1 refused the caller's own second side or third singles row with `PlayerNotAddableError` (B2a-1 D10, DC13), as an interim.
  - *Ruling:* Task 9 replaces those with the design's codes (`DUPLICATE_PLAYER`, `SIDE_SIZE`), for the caller and everyone else. B2a-1's integration tests for them change expectation.
- **DC8. DDL constraint names.**
  - *Design:* §4 writes the FKs as inline `REFERENCES`. *Code:* `V1` names every constraint.
  - *Ruling:* the same columns and actions, with named constraints (D2, D22).
- **DC9. "Every path that takes an account off a game … checks `game.isRecorded()`."**
  - *Code:* roster replacement can also *move* an account between teams in one batch (F5).
  - *Ruling:* "left" is computed per game as the accounts on the game before the write minus those on it after (D8), and "joined" as after minus before (D25). A move is neither a leave nor a join.
- **DC10. §9 "singles score refused for a non-manager on a recorded game".** This shipped in B2a-1 (Task 6, D13).
  - *Ruling:* guard only, in Task 7's GREEN run (`RecordedGameGuardsIntegrationTest`).
- **DC11. Stale citations.** The design's `GameParticipantServiceImpl.java:699-741, 985-995` are now `:698-853` and `:988-1017`. `GameRepository.java:41-42` (lock order) is the `findWithLockById` Javadoc (`:30-50`).
- **DC12. Design F14 is wrong: set and game score rows do not cascade from a side** (F24; `design-db-review.md:230` already noted that such a delete fails).
  - *Effects at `4d32d62c`:* deleting a scored tennis or pickleball singles side fails, and so do a scored doubles team and `deleteGame` on such a game. The Former-player remedy (D10, Review Focus 1) depends on these deletes.
  - *Ruling:* the four constraints gain `ON DELETE CASCADE` in a **separate small PR, merged before B2a-2b is cut**. That PR carries its own schema tests. B2a-2a does not need it (D5 "Test data") and starts from `main` now.
    - Task 5 Step 0 checks that V1 at the base has all four, and stops if not.
    - The two tests that depend on it stay: Task 7 `owner_deletesTheFormerPlayerSide_removesItAndItsScore` and Task 10 `formerPlayerSide_deletedByTheOwner_thenAnotherAccountAdded_theLeaverRefused`.
- **DC13. Design R4 "tag spam … bounded by blocking, the per-side cap and the hourly limit"** does not hold on the legacy add paths.
  - *Code:* the hourly limit covers `logGame` only, and sides are uncapped except doubles. So add → remove → add on `addUserToTeamInstance` / `updateGameParticipant` sends one notification per loop, without limit.
  - *Ruling:* at most one `ADDED_TO_GAME` per recipient per game, ever, enforced under the game lock by a `game_add_notice` row (D22). This departs from R4. Tags are still written on every join (B2b's dismissible note needs the current tag).
- **DC14. Design R5 "roster replacement ignores `maxTeamSize`"** was accepted while only the caller could join a logged game.
  - *Ruling:* from Task 9, on recorded games, step 5 refuses any write that would leave a capped side (doubles) above its cap, counting accounts and stored guests, with `SIDE_SIZE` (D12). This matches `logGame`'s own count (F16) and requirements §5.1 ("Doubles: up to two people"). Planned games keep R5.

## Decisions

**D1. The split.** As stated at the top. 2b depends on 2a, and 2c on 2b. Each commit of all three branches keeps every account but the caller off logged games until Task 10, which adds tags, the bounded notification and reachability together.

**D2. DDL, exact (Task 5).** In `CREATE TABLE individual_participant`, after `guest_participant_id BIGINT,` add `vacated_at TIMESTAMPTZ,`, and replace `individual_participant_user_xor_guest` with:
```sql
    CONSTRAINT individual_participant_identity CHECK (
        (user_id IS NOT NULL AND guest_participant_id IS NULL     AND vacated_at IS NULL)
     OR (user_id IS NULL     AND guest_participant_id IS NOT NULL AND vacated_at IS NULL)
     OR (user_id IS NULL     AND guest_participant_id IS NULL     AND vacated_at IS NOT NULL)
    ),
```
After `individual_participant_guest_id_idx` (before `CREATE TABLE notification`):
```sql
CREATE TABLE game_tag
(
    game_id            BIGINT NOT NULL,
    user_id            BIGINT NOT NULL,
    tagged_by_id       BIGINT,
    dismissed_at       TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    PRIMARY KEY (game_id, user_id),
    CONSTRAINT game_tag_not_self CHECK (tagged_by_id IS NULL OR tagged_by_id <> user_id),
    CONSTRAINT fk_game_tag_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_tag_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_tag_tagged_by FOREIGN KEY (tagged_by_id) REFERENCES playground_user (id) ON DELETE SET NULL
);
CREATE INDEX game_tag_user_idx ON game_tag (user_id);
CREATE INDEX game_tag_tagged_by_idx ON game_tag (tagged_by_id) WHERE tagged_by_id IS NOT NULL;

CREATE TABLE game_self_removal
(
    game_id            BIGINT NOT NULL,
    user_id            BIGINT NOT NULL,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    PRIMARY KEY (game_id, user_id),
    CONSTRAINT fk_game_self_removal_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_self_removal_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);
CREATE INDEX game_self_removal_user_idx ON game_self_removal (user_id);
```
Query coverage:
- admission's self-removal lookup and the tag delete use the primary keys (`game_id = ? AND user_id IN (…)`);
- the `user_id` FK cascades use the `user_id` indexes;
- `tagged_by_id`'s SET NULL uses the partial index.

**D3. Entities and repositories (Task 5).**
- `IndividualParticipant` gains `@Column(name = "vacated_at") private Instant vacatedAt;` with a getter and setter.
- `J:core/domain/GameUserId`: one `@Embeddable` key shared by `GameTag`, `GameSelfRemoval` and, from Task 10, `GameAddNotice`.
  - It `implements Serializable`, with fields `@Column(name = "game_id") Long gameId` and `@Column(name = "user_id") Long userId`.
  - `equals`/`hashCode` use both fields. It has a no-arg constructor for JPA and `(Long gameId, Long userId)`.
- `J:core/domain/GameTag extends AbstractAuditingEntity<GameUserId> implements Persistable<GameUserId>`:
  - `@EmbeddedId GameUserId id`;
  - `@Column(name = "tagged_by_id") Long taggedById`;
  - `@Column(name = "dismissed_at") Instant dismissedAt`;
  - `@Transient boolean isNew = true`, with `@PostPersist @PostLoad void markNotNew()`, as `GameResult` (F13);
  - constructor `GameTag(Long gameId, Long userId, Long taggedById)`; protected no-arg constructor.
- `J:core/domain/GameSelfRemoval extends AbstractAuditingEntity<GameUserId> implements Persistable<GameUserId>`: same pattern; constructor `GameSelfRemoval(Long gameId, Long userId)`.
- `J:core/repository/GameTagRepository extends JpaRepository<GameTag, GameUserId>`:
  - `@Modifying(flushAutomatically = true) @Query("delete from GameTag t where t.id.gameId = :gameId and t.id.userId in :userIds") int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);`
- `J:core/repository/GameSelfRemovalRepository extends JpaRepository<GameSelfRemoval, GameUserId>`:
  - `@Query("select r.id.userId from GameSelfRemoval r where r.id.gameId = :gameId and r.id.userId in :userIds") Set<Long> findUserIdsInGame(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);`
  - `List<GameSelfRemoval> findById_GameIdIn(Collection<Long> gameIds);` (derived; `_` at the embedded-id step)
  - `@Modifying(flushAutomatically = true) @Query("delete from GameSelfRemoval r where r.id.gameId = :gameId and r.id.userId = :userId") int deleteForGameAndUser(@Param("gameId") Long gameId, @Param("userId") Long userId);`
- No `clearAutomatically`: the calling transaction holds the locked `Game`, which must stay managed.

**D4. Admission under the game lock (Task 2).**
- `GameAuthScope` gains `boolean standalone()` (`leagueId == null && groupId == null`).
- **Single-game paths.** These are `addIndividualParticipant(s)`, `createTeamInstance(s)`, `updateTeamInstance` with `userIds` present, and `addUser(s)ToTeamInstance`. (An explicit `userIds: null` adds nobody: it is authorized here on scalar rows, as the list form is, and then delegated without admission to the service, which locks parents and the game on every game, F28, F30. As first built it went straight to the service, which locked before it authorized; the 2a whole-branch review changed that.) Right after the authorization call and before any admission read:
  - `Optional<Game> locked = scope.standalone() ? gameRepository.findWithLockById(gameId) : Optional.empty()`.
  - This is the first load of `Game` in the transaction, so the delegate's `findById` / `findWithLockById` return the locked, current instance.
  - A standalone game that is gone at the lock answers the not-found the caller would have got from the scalar read, naming only the id the caller sent: `ResourceNotFoundException(TEAM_INSTANCE, "id", teamInstanceId)` on team paths, and `("game", "id", gameId)` on individual paths.
- **Roster batch** (`updateTeamInstances` with user ids). Right after authorization:
  - `gameWriteGate.lockParentsOf(allGameIds)`, then `gameRepository.findWithLockByIdInOrderByIdAsc(allGameIds)`, over every game of `foundTeams` (standalone, league and group alike).
  - This is the delegate's exact sequence (F5), moved earlier in the same transaction; the delegate repeats it, which in the same transaction is a no-op wait.
  - So there is one order: parents (share) → every game of the batch in ascending id → team rows.
  - It adds no lock the transaction would not take anyway, so DB-I3 is no worse.
  - `UserRosterCommands` gains `GameWriteGate`.
- **Recorded is read from the locked game.** Every recorded-game branch of admission (the interim refusal; from 2b, `rejoined`; from 2c, steps 5, 6 and 8) gates on `locked.map(Game::isRecorded).orElse(false)`, or, for the batch, on the returned list.
  - A non-standalone game is never recorded (`game_recorded_standalone`, `V1:1679-1680`), so "no lock" safely means "not recorded".
  - "Standalone" stays on the scalar row: parent columns are written only at insert.
- **The block check reads rosters under the lock.** On standalone games, the rosters that decide "added by someone else" (the block check and the interim refusal) are re-read after the lock with one `teamInstanceRepository.findRosterRowsByIdIn(targetTeamIds)` over the target teams of standalone games. From this task on, every roster writer on a standalone game holds the game lock, so the re-read is stable. The pre-lock `teamAccess` / `existingTeams` rosters remain only as Cerbos attributes. The delegate re-checks Cerbos on the locked state, as today.
- **What stays open: league and group games** (adversarial review 18 checked; not closed).
  - *Window:* a concurrent removal of account X commits between admission's roster read and the service's write. If the request lists X, X skips the block check and is written.
  - *The reviewer's premise holds:* admission could take the service's own sequence early (parents → team row for adds; parents → game for `updateTeamInstance`) without a new lock order.
  - *Why that does not close it (F30):* no single lock is held by every writer that can take an account off a league or group team.
    - `removeUser(s)FromTeamInstance` and RSVP withdraw take the team row.
    - `updateTeamInstance` (including `userIds: null`) and `updateTeamInstances` take the game. They change only `team_instance_members` rows, which do not conflict with a team-row lock.
    - `refreshTeamInstanceFromTeam` takes no lock at all.
    - Whatever admission locks, one of these removers runs outside it, so a re-read under it is not stable.
  - *What closing it would take:* every remover on these games would need one common lock.
    - Team rows: a new team-row lock in `updateTeamInstance`, `updateTeamInstances` and `refreshTeamInstanceFromTeam`. For batches this means ordered multi-row locks, which `deleteTeamInstances` (hash-order deletes, no game lock there) would also have to adopt.
    - Or the game: RSVP withdraw would have to take the game row, against DB-I3.
    - Either is a locking change across four service paths, not "the service's own sequence moved earlier", so it is out of scope here.
  - *Exposure:* these games are never recorded (`game_recorded_standalone`), so no tag or notification follows. It needs a concurrent removal of that exact blocked account within milliseconds.
  - The earlier reason given here ("would invert the RSVP order") was not the true one for team adds. It is replaced by this one.
  - Listed under "Not in this pull request".
- An unauthorized caller takes no lock (A-N1).

**D5. Lock before load on removal paths (Task 2).**
- `GameParticipantServiceImpl` gains `private void lockStandaloneGames(GameParentLock parentLock)`. With `ids = parentLock.standaloneGameIds()`:
  - empty → nothing;
  - one id → `gameRepository.findWithLockById(id)` (F6's form; renders `GameLockSql.SINGLE_GAME`);
  - several → `findWithLockByIdInOrderByIdAsc(ids)` (renders `GameLockSql.GAMES_IN_ID_ORDER`).
- It is called right after `lockParentsOf` and before the first entity load in:
  - `lockTeamInstanceForRosterAction`, which serves `addUser(s)ToTeamInstance` and `removeUser(s)FromTeamInstance`, and through them RSVP withdraw (on group games, unchanged there). Order: … `lockParentsOf` → `lockStandaloneGames` → `findWithLockAndRosterById`.
  - `deleteIndividualParticipant(s)` and `deleteTeamInstance(s)`: … `lockParentsOf` → `lockStandaloneGames` → the existing load.
- `updateTeamInstance(s)` already lock the game first (F5); unchanged.
- Order on standalone games: parent (none) → game → team_instance / participant, as in `deleteGame` (F19). League and group games keep today's order.
- **Test data.** Until the score-FK PR merges (DC12), no 2a test may enter a tennis or pickleball set or game score and then delete that side or game. The lock tests use basketball, or tennis without a score.
- **Test constants** (pinned, not guessed). `T:core/repository/GameLockSql` (public final class, test source) holds:
  - `SINGLE_GAME = "id=$1 for no key update"`;
  - `GAMES_IN_ID_ORDER = "id for no key update"`;
  - `GAMES_SHARE_IN_ID_ORDER = "id for share"`.
  - The waiters read `pg_stat_activity` (`$1`); `GameRepositoryLockSqlTest` reads the Hibernate log (`?`, F27). So the render test asserts the single finder's log line contains `SINGLE_GAME.replace("$1", "?")` and does not contain `GAMES_IN_ID_ORDER`, and the ordered finder's line contains `GAMES_IN_ID_ORDER` and does not contain `SINGLE_GAME.replace("$1", "?")`. The share finder's line contains `GAMES_SHARE_IN_ID_ORDER` (no placeholder). The two exclusive fragments are pinned as distinct, so neither the constants nor the render can drift (Tasks 2 and 3).
  - `GameRowLockSemanticsIntegrationTest.SINGLE_GAME_LOCK` becomes `= GameLockSql.SINGLE_GAME`. `ArchiveRaceSupport` is unchanged.

**D6. The stats save's share lock (Task 3).**
- `GameRepository`: `@Lock(LockModeType.PESSIMISTIC_READ) List<Game> findWithShareLockByIdInOrderByIdAsc(Collection<Long> ids);`
  - Javadoc: "Locks several games `FOR SHARE` in ascending id order, for writers that must not run while a roster write holds the game lock but may run together. Pass a non-empty collection."
- `GameWriteGate`: `public void shareLockGames(Collection<Long> gameIds)`. Empty → nothing; otherwise the repository call.
  - Javadoc: "Takes a share lock on these games in id order. Call right after {@link #lockParentsOf} and before loading any of them; statistic writers use it so a save and a roster removal on the same game run one after the other. A transaction holding this lock must not write the game row or take findWithLockById on it; two concurrent savers would deadlock on the upgrade."
- `AbstractStatisticService.convertSaveRequestsToEntities`: `gameWriteGate.shareLockGames(gameIds);` immediately after `lockParentsOf(gameIds)` and before `getGamesAndValidateType`. This covers every game and every sport (design: no path holds a lock a stats save waits on while it waits on the save).
- **Accepted:** a caller who cannot read a game share-locks it until the read check refuses: milliseconds. A share lock makes every taker of the game lock wait while it is held: roster writes, score updates, `updateGame`, start/end/finalize, `deleteGame` and league result writes. Recorded in Risks (K8).

**D7. The removal hook (Task 6).**
- `J:core/service/GameParticipantRemovalHook` (interface): `void onAccountsRemoved(Long gameId, SportType sportType, Set<Long> userIds);`
  - Javadoc: "Called synchronously inside the transaction that takes accounts off a recorded game, after the game row is locked. Implementations delete what those accounts recorded on that game; they must not load or lock the game."
- `J:statistic/service/impl/StatisticParticipantRemovalHook implements GameParticipantRemovalHook` (`@Component`), injecting the ten stats repositories.
  - Exhaustive `switch (sportType)`: `BASKETBALL` → basketball; `PICKLEBALL` → pickleball; `TENNIS` → tennis; `VOLLEYBALL` → volleyball; `FOOTBALL` → offensive, defensive, special teams; `BASEBALL` → batting, pitching, fielding; `SOFTBALL`, `SWIM` → nothing.
  - Empty `userIds` → nothing.
- Each of the ten repositories gains: `@Modifying(flushAutomatically = true) @Query("delete from <Entity> s where s.game.id = :gameId and s.user.id in :userIds") int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);` (`<Entity>` per F8).
  - Each table's `(user_id, game_id)` unique index serves it.
  - Hibernate validates every `@Query` at startup, so a typo in any of the ten fails context start in every integration test.

**D8. "Left" = before minus after (Task 7).** For each recorded game a removal path touches, under the game lock:
- `before` = `recordedGamePlayers.accountsOn(gameId)`: `teamInstanceRepository.findUserIdsByGameId` ∪ `individualParticipantRepository.findUserIdsByGameId`.
  - When: right after `requireWritable` and **before the first write**. In `updateTeamInstances` that means for every recorded game of the batch at once, before the first `updateTeamInstanceFields`. Otherwise Hibernate's AUTO flush of an earlier request in the same game would leak into a later "before".
- Then the write, then `teamInstanceRepository.flush()`.
- `after` = `accountsOn(gameId)` again. `left = before − after`; when non-empty, `recordedGamePlayers.left(game, left, principal.id())`.
- **Skipped** for planned games, for an `updateTeamInstance` whose `userIds` is **omitted**, and in `updateTeamInstances` for a game where every request omits `userIds`. The gate is the service's own `!getUserIds().isOmitted()` (as `kindsOf`), never `isPresent()`: an explicit `userIds: null` clears the roster (F28), so everyone on that team leaves. Score-only writes pay nothing.
- A move between teams is not a leave (DC9). Cost: two small indexed reads before and two after, on recorded roster writes only.

**D9. What a self-removal is (Task 7).**
- A `game_self_removal` row is written when **the caller's own account** is in `left`, whatever the path: Remove Me (team or singles), an organizer deleting their own team, or leaving themselves out of a roster replacement.
- An organizer removing someone else writes none.
- The row is written only if absent (`existsById` under the game lock), so it never hits the primary key.
- Q1 asks the owner to confirm the organizer cases.

**D10. Singles vacate (Task 7).**
- In `deleteIndividualParticipant(s)`, a participant row on a recorded game whose `userId` equals `principal.id()` is vacated, not deleted: `setUserId(null)`, `setVacatedAt(Instant.now())`, `save`. Metadata and set scores stay (they hang off the row).
- The livestream end runs as today. The event is `GameParticipantRemovedEvent(gameId, now, participantId)`, as today: the person is gone, and subscribed clients re-read the game and see the side as "Former player".
- The method returns the vacated row, so `RemoveGameParticipant(s)Response` carries the side's id, which still exists.
- Rows of other accounts, guests and vacated rows are deleted as today. An organizer may delete a "Former player" side, and its score goes with it through DC12's cascades.

**D11. Step 5 scope (Task 9).** Recorded games only (DC6, DC14). Planned games are unchanged.

**D12. Step 5 rules, exact (Task 9).** Under the lock, for a recorded game:
- **Reads:**
  - `teamInstanceRepository.findRosterRowsByGameId(gameId)`: new `@Query` `select ti.id as teamInstanceId, ti.game.id as gameId, u.id as userId from TeamInstance ti left join ti.roster u where ti.game.id = :gameId`, returning `List<TeamRosterRow>`.
  - `individualParticipantRepository.findUserIdsByGameId(gameId)`.
  - For individual adds, `countByGame_Id(gameId)`.
  - For team games whose `gameMetadataService.getGameMetadata(lockedGame).getMaxTeamSize()` is non-null, `teamInstanceRepository.findGuestCountsByGameId(gameId)`: new `@Query` `select ti.id as teamInstanceId, count(g) as guestCount from TeamInstance ti join ti.guests g where ti.game.id = :gameId group by ti.id`, returning `List<TeamGuestCount>`. `TeamGuestCount` is a new projection in `core.repository` (`Long getTeamInstanceId()`, `Long getGuestCount()`); a team absent from the result has 0 guests.
- **Teams.** Build `final` rosters:
  - each existing team starts from its current roster;
  - an add puts its ids on that team; a roster replacement sets that team to its new set (each team appears at most once, D24); a created team is a new entry.
  - In a batch, **every request whose `userIds` is not omitted** sets its team's final roster: an explicit null sets it to empty (F28), as the service writes it. This applies even though such a request adds nobody and admission's shortcut tests `isPresent()`. Without it, `[{A, userIds: null}, {B, [X]}]` with X on A would be refused as a duplicate.
  - For every account in a team's final roster that was not on that team before: if it is in another team's final roster, or on an individual row → `InvalidInputException(field, "DUPLICATE_PLAYER")`.
  - An account already on the same team is not new: an idempotent re-add stays a no-op, as today.
- **Doubles cap (DC14).** When `maxTeamSize` is non-null, any team this request writes or creates whose final roster size plus guest count is above `maxTeamSize` → `InvalidInputException(field, "SIDE_SIZE")`. It runs after the duplicate rule.
- **Individuals.**
  - An account already on an individual row → `DUPLICATE_PLAYER`.
  - Then, on a singles game, if `countByGame_Id + (number of requested accounts) > 2` → `InvalidInputException(field, "SIDE_SIZE")`. Vacated rows count (DB-N4). Every recorded individual-participation game is singles (tennis/pickleball SINGLES; B2a-1 R15).
- **`field`:** `"userId"` for `addIndividualParticipant` and `addUserToTeamInstance`; `"userIds"` for every batch and roster path.
- **Messages** come from `InvalidInputError.messageFor` (existing): "This person is already in this game." and "This side has too many players."
- **The prediction only refuses.** These sets decide the refusals of steps 5 and 6 only. Tags, notifications and `rejoined` follow what was written (D25).

**D13. Step 6, exact (Task 9).**
- `others` = accounts newly on the game (D12 "new") minus the caller. If `gameSelfRemovalRepository.findUserIdsInGame(gameId, others)` is non-empty → `PlayerLeftGameException(thoseIds)`.
- `J:core/exception/PlayerLeftGameException extends RuntimeException`: constructor `(Collection<Long> userIds)` sorting ascending; `getUserIds(): List<Long>`; message "These accounts removed themselves from this game."
- `J:core/controller/dto/error/PlayerLeftGameError(String message, List<Long> userIds)`.
- **Who can reach it:** only a caller who passed step 2 for an add of other accounts. On a recorded game that means the owner or an editor, because the Cerbos self-join rules carry `game_recorded == false`. P14 already shows those managers these people through `selfRemovedUsers` (Task 12).
- This is the design's disposition (§15 A-N1). It does not conflict with D13 of B2a-1 or with the history-privacy filter: the people named removed themselves from this very game.
- The caller adding themselves back is allowed; Task 7's `rejoined` clears their row once the write shows they joined.

**D14. Admission order, final (Tasks 9–10).**
1. Batch shape: each team at most once (D24; `updateTeamInstances` only, every game).
2. Authorize (unlocked, scalar).
3. Lock: standalone games; for a roster batch, parents then every game (D4).
4. Block (accounts added by someone else, from rosters read under the lock).
5. Duplicates and side sizes (recorded).
6. Self-removed (recorded).
7. `before` (recorded, D25).
8. Delegate.
9. `after`, then `joined` (recorded).
10. Clear the caller's own self-removal if the caller joined (recorded, Task 7).
11. Tags, notices and the event for `joined` minus the caller (recorded).

**Interim in Task 9 only:** steps 5 and 6, then B2a-1's `refuseOtherAccounts` for accounts added by someone else on recorded games, then the block query. This keeps B2a-1's "interim refusal before the block query", so the refused id list never reveals a block (B2a-1 K5). Task 10 deletes the interim refusal and moves the block query to position 4.

**D15. Tags and the event (Task 10).** `RecordedGamePlayers.added(Long gameId, Set<Long> joined, Long actorId)`:
- `joined` is D25's set (written, not requested), minus the actor.
- Empty → nothing.
- Otherwise:
  - `gameTagRepository.saveAll(new GameTag(gameId, id, actorId) for each)`. Each is safe: the account joined in this write under the lock, so it was on no side, and `left` deleted any earlier tag.
  - `recipients` = joined minus `gameAddNoticeRepository.findUserIdsInGame(gameId, joined)`.
  - When `recipients` is non-empty: `gameAddNoticeRepository.saveAll(new GameAddNotice(gameId, id) for each)`, then `applicationEventPublisher.publishEvent(new AddedToGameNotificationEvent(gameId, actorId, sortedRecipients))`.
- One call per game per transaction; batches across games call it once per game.
- A person removed by an organizer and added back later gets a new tag and **no** second notification (D22). A moved player gets neither.

**D16. `logGame` with accounts (Task 11).**
- **Order:** authorize → replay → start → visibility → **each account at most once** → names → format → scores → rate limit → **accounts exist** → **blocks** → insert and sides as today → `recordedGamePlayers.added(game.getId(), others, callerId)`.
- **Each account at most once** replaces `requireTheCallerAtMostOnce`: the second occurrence of any `userId`, caller included, is `DUPLICATE_PLAYER` at `sides[i].players[j].userId`.
- **Accounts exist:** `playgroundUserRepository.findIdsByIdIn(ids)`, a new `@Query("select u.id from PlaygroundUser u where u.id in :ids") Set<Long> findIdsByIdIn(@Param("ids") Collection<Long> ids)`. The first missing id in input order → `ResourceNotFoundException("user", "id", id)`, which the controller maps to `UserNotFoundError("This account doesn't exist.", id)`.
- **Blocks:** if `followService.blockedAmong(others, Set.of(callerId))` is non-empty → `PlayerNotAddableException`.
- `others` = distinct account ids other than the caller. On a new game, everyone in `others` joined, and no notice exists yet.
- `ACCOUNTS_NOT_SUPPORTED` is deleted (code, message, SDL text).
- A replay returns the saved game and notifies nobody again.

**D17. `Game.selfRemovedUsers` (Task 12).**
- `GameParticipantService.getSelfRemovedUserIds(Collection<Long> gameIds, PlaygroundPrincipal principal): Map<Long, List<Long>>`. The impl delegates to `RecordedGamePlayers.selfRemovedVisibleTo(gameIds, viewerId)`:
  - null or anonymous principal → empty map;
  - otherwise, the games where `gameMemberRepository.findByGame_IdInAndUser_Id(gameIds, viewerId)` has role OWNER or EDITOR → `gameSelfRemovalRepository.findById_GameIdIn(those)`, grouped by game, user ids ascending.
- `GameParticipantController` `@BatchMapping(typeName = "Game", field = "selfRemovedUsers")`:
  - only DTOs with `getRecording() != null` are queried;
  - users come through `playgroundUserService.getUsers` (as built: one window sized to the id set, as `guestAddedBy` does; nothing under `getUsers` clamps it), are converted, and pass through `BlockedUserRedaction.redactIfBlocked`;
  - every DTO gets a list (empty by default).

**D18. The notification (Task 10).**
- `NotificationTemplate.ADDED_TO_GAME`.
- `J:core/service/dto/event/AddedToGameNotificationEvent(Long gameId, Long actorId, List<Long> recipientIds)`.
- `CoreEventNotificationListener.onAddedToGameNotification` (`@ApplicationModuleListener`, **no log line**) publishes one `CreateNotificationRequest` per recipient, with `tokenMap(Map.of("gameId", gameId, "actorId", actorId))`.
- Converter case `ADDED_TO_GAME` → `AddedToGameNotificationGraphQLDto` (`gameId`, `actorId` via `longOrNull`).
- `GraphQLConfig` type-resolver case → `"AddedToGameNotification"`.
- `NotificationController` batch mappings:
  - `AddedToGameNotification.game`, as `GameStartedNotification.game` (`gameService.getGames`), so a game the recipient can no longer read resolves null;
  - `AddedToGameNotification.addedBy`, as `GameInvitationReceivedNotification.inviter` (`resolveUsersForNotifications`), so a deleted account resolves null.
- Subscribers get it live through the existing `NotificationEvent` push.

**D19. `RecordedGamePlayers` (Tasks 7, 9, 10, 12).** A package-private `@Component` in `J:core/service/impl/`. Each dependency arrives with its first use:
- Task 7 constructor: `TeamInstanceRepository`, `IndividualParticipantRepository`, `GameTagRepository`, `GameSelfRemovalRepository`, `List<GameParticipantRemovalHook>`.
- Task 10 adds `GameAddNoticeRepository` and `ApplicationEventPublisher`; Task 12 adds `GameMemberRepository`.

Methods, each added by the task that first needs it:
- **Task 7:**
  - `Set<Long> accountsOn(Long gameId)` (D8, D25).
  - `void left(Game game, Set<Long> userIds, Long actorId)`: empty → nothing. Otherwise every hook's `onAccountsRemoved(game.getId(), game.getSportType(), userIds)`, then `gameTagRepository.deleteForGameAndUsers`, then, if `userIds.contains(actorId)` and no row exists, save `new GameSelfRemoval(gameId, actorId)`.
  - `void rejoined(Long gameId, Long userId)`: `deleteForGameAndUser`.
- **Task 9:** `Set<Long> selfRemoved(Long gameId, Set<Long> userIds)`: empty → empty set; otherwise the repository read.
- **Task 10:** `void added(Long gameId, Set<Long> joined, Long actorId)` (D15).
- **Task 12:** `Map<Long, List<Long>> selfRemovedVisibleTo(Collection<Long> gameIds, Long viewerId)` (D17).

Callers:
- `GameParticipantServiceImpl`: `accountsOn`, `left`, `getSelfRemovedUserIds` → `selfRemovedVisibleTo`;
- `UserRosterCommands`: `accountsOn`, `rejoined`, `selfRemoved`, `added`;
- `GameRecordingServiceImpl`: `added`.

Dependency direction: core → the `GameParticipantRemovalHook` interface; statistic → core. No cycle: the statistic hook needs only its repositories.

**D20. Cerbos.** No policy change. Task 7 adds guard cases for a vacated row (no `participant_user_id`) to `P:individual_participant_test.yaml`: user `delete` and `update` → DENY; owner `delete` → ALLOW.

**D21. The caller clears their own record (Task 7).** In `UserRosterCommands`, after the delegated write on a recorded game: `if (joined.contains(callerId)) recordedGamePlayers.rejoined(gameId, callerId)` (D25). In B2a-2b only a manager can reach it on a recorded game, because the self-join rules refuse everyone else.

**D22. At most one "added you" per person per game (Task 10; DC13).**
- **DDL** in V1, after `game_self_removal`:
  ```sql
  CREATE TABLE game_add_notice
  (
      game_id            BIGINT NOT NULL,
      user_id            BIGINT NOT NULL,
      created_by         BIGINT,
      last_modified_by   BIGINT,
      created_date       TIMESTAMPTZ,
      last_modified_date TIMESTAMPTZ,
      PRIMARY KEY (game_id, user_id),
      CONSTRAINT fk_game_add_notice_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
      CONSTRAINT fk_game_add_notice_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
  );
  CREATE INDEX game_add_notice_user_idx ON game_add_notice (user_id);
  ```
- **Entity and repository:**
  - `J:core/domain/GameAddNotice extends AbstractAuditingEntity<GameUserId> implements Persistable<GameUserId>`: D3's pattern; constructor `(Long gameId, Long userId)`.
  - `J:core/repository/GameAddNoticeRepository extends JpaRepository<GameAddNotice, GameUserId>`: `@Query("select n.id.userId from GameAddNotice n where n.id.gameId = :gameId and n.id.userId in :userIds") Set<Long> findUserIdsInGame(…)`.
- **Behaviour:**
  - The row is never deleted while the game and account exist: a removal deletes the tag, not the notice.
  - The read and the insert both run under the game lock (every recorded-game add path holds it; `logGame` inserts a new game), so the insert never reaches the key.
  - No log line, no new error.
- **Cost:** one PK-indexed read per recorded add, and one small insert per first-time recipient.
- **Why a table and not the `notification` rows:** notifications have no game column (the game id is inside `token_map` JSON, F15), and reading JSON under the add path would need a new expression index.

**D23. Removal paths authorize before they lock (Task 1; plan-B0 D12).** Each removal path reads scalar rows, authorizes, then locks, loads and checks again on the locked state:
- **`removeUser(s)FromTeamInstance`** (non-empty `userIds`).
  - Before `lockTeamInstanceForRosterAction`, a new `private void authorizeRosterActionUnlocked(Long teamInstanceId, PlaygroundResourceAction action, Collection<Long> targetUserIds, PlaygroundPrincipal principal)`:
    1. `teamInstanceRepository.findRosterRowsByIdIn(List.of(teamInstanceId))`; empty → `ResourceNotFoundException(TEAM_INSTANCE_RESOURCE_NAME, "id", teamInstanceId)`, as today's `findGameIdById` miss.
    2. `gameRepository.findAuthRowsByIdIn(List.of(gameId))` → `GameAuthScope.of(row)`, plus the ownership and invitee resolvers.
    3. `RosterResources.assertAllPermitted(…, TEAM_INSTANCE_RESOURCE_NAME, action, RosterResources.teamInstancePerTarget(teamInstanceId, scope, ownership, invitees, roster, targetUserIds), rosterActionDenied(action))`.
  - The add paths through the same helper are not pre-authorized again here: `UserRosterCommands` already authorizes them before any lock.
- **`deleteIndividualParticipant(s)`.**
  - A new projection `J:core/repository/ParticipantAuthRow` (`Long getId()`, `Long getGameId()`, `Long getUserId()`) and `IndividualParticipantRepository.findAuthRowsByIdIn`: `@Query("select ip.id as id, ip.game.id as gameId, ip.userId as userId from IndividualParticipant ip where ip.id in :ids") List<ParticipantAuthRow> findAuthRowsByIdIn(@Param("ids") Collection<Long> ids)`.
  - Rows → auth rows of their games → one `RosterCheck(participantId, RosterResources.individualParticipant(scope, ownership, invitees, participantUserId))` per row → `assertAllPermitted` with action DELETE.
  - The deny messages are today's: single `"User cannot " + DELETE + " on " + INDIVIDUAL_PARTICIPANT_RESOURCE_NAME` (as `canUserPerformActionStrict`); batch the existing "User cannot delete all requested individual participants. …".
  - No row for the single path → `Optional.empty()` with no lock, as today. The batch checks the rows found, as today.
- **`deleteTeamInstance(s)`.** `findRosterRowsByIdIn(ids)` → auth rows → `RosterResources.teamInstance(scope, ownership, invitees, null, null)` per team (today's `teamInstanceEnricher`), with today's messages.
- **Afterwards:** the existing `lockParentsOf` → (Task 2: `lockStandaloneGames`) → load → `requireCovers` → the existing Cerbos check on the loaded state → `requireWritable` run unchanged. The second check is the re-check on locked state.
- **Roles are read again, not reused** (db review 10, F29). `GameOwnershipResolver.resolve` stops loading `GameMember` entities and reads a scalar projection instead:
  - `GameMemberRepository`: `@Query("select m.user.id as userId, m.role as role from GameMember m where m.game.id = :gameId order by m.id") List<GameMemberRoleRow> findRoleRowsByGameId(@Param("gameId") Long gameId)`;
  - `J:core/repository/GameMemberRoleRow` (projection: `Long getUserId()`, `GameRole getRole()`).
  - Each call is a fresh query, so the second check, which runs after the lock, sees every role change committed before it (READ COMMITTED).
  - Same `GameOwnership(ownerId, editorIds)`, with editors in id order as today. Every caller of `resolve` gets the same answer, never a stale one. `findWithUserByGame_Id` keeps its other callers.
- **Answers are identical:** the same FORBIDDEN text, the same not-found, the same success. An unauthorized caller now takes no lock and loads no entity.
- **Cost:** one extra Cerbos call, one ownership and one invitee resolution per removal (the batch resolves once per game). Role reads become scalar queries on every path, with no entity hydration.

**D24. A roster batch names each team once (Task 9).**
- At the top of `UserRosterCommands.updateTeamInstances`, before the score-only shortcut and before authorization, on every game: if two requests share an `id` → `throw new IllegalArgumentException("A batch may name each team instance once")`.
- This is the batch idiom `createTeamInstances` already uses. `updateGameParticipants` catches no IAE, so the answer is top-level BAD_REQUEST and no union changes (F18).
- **Why:** D12's final roster needs one roster per team, and D25's `joined` relies on it. A batch like `[{T1, [X]}, {T1, [P]}]` would otherwise check X and write P.
- **Today's block check is not bypassable this way** (F26: admission checks the union, and the delegate writes a subset). So this is a new refusal, not a fix to a hole, and it ships in 2c with the rules that need it.

**D25. What was written, not what was asked (Tasks 7 and 10).**
- On a recorded game, under the lock, `UserRosterCommands` reads `before = recordedGamePlayers.accountsOn(gameId)` just before the delegate. After it, it runs `teamInstanceRepository.flush()` and reads `after`, so `joined = after − before`.
- `rejoined` (Task 7, D21) and `added` (Task 10, D15) both use `joined`.
- A batch over several recorded games does this per game.
- **Absent versus null.** Admission (and so D25) runs only when some request's `userIds` is present. A request with only an explicit `userIds: null` is authorized in `UserRosterCommands` and then delegated without admission (the skip-everything shortcut tests `isOmitted()`; only admission tests `isPresent()`): it can add nobody, so nobody joins, and the service's D8 (gated on "not omitted") records who left. In a mixed batch, the null request still sets its team's final roster in D12.
- So an all-or-nothing capped insert that writes nothing (F25), an idempotent re-add or a move produce no tag, no notification and no cleared record. In 2c, step 5's doubles cap refuses capped overfills before the delegate anyway.

## Questions for the owner

Built as recommended; each is a small change if answered otherwise.

- **Q1. Organizers taking themselves off.** When an organizer removes their own account from a logged game (Remove Me, deleting their own team, or leaving themselves out when editing a roster), should that count as "removed themselves"? Then a co-organizer cannot put them back, though they can still add themselves back.
  - *Recommended: yes* (D9): it is the same act as a player's Remove Me, and the rule stays one sentence.
  - Cost of "no": only the Remove Me mutations write the record; about 20 lines and three tests change.
- **Q2. No way back after leaving by mistake.** A player who removed themselves from a logged game cannot be added back by anyone, and cannot join it themselves (nobody joins a logged game). Should there be a way back in this release (for example, the player asks and an organizer's add then works)?
  - *Recommended: no for now* (requirements T5 as written); the error tells the organizer why.
  - Cost of "yes": a consent step (a request the player accepts) or a "let them add me back" switch for the player; about an S backend change plus client UI.

- **Q3. "Added you" once per game, ever.** Requirement C3 says "Adding an account holder while editing sends them the 'added you' notification." As built (D22), a person who is added, removed by an organizer, and added back to the same logged game gets the notification the first time only; later re-adds send nothing. This **narrows C3** (and departs from design R4, DC13). It bounds spam without the person having to act.
  - *Recommended: keep "once per game, ever".*
  - Cost of the alternative ("notify again on a re-add after a gap", for example a day): `added` compares the notice's `created_date` with now and refreshes it when it resends. That is about 15 lines and two tests, no schema change (the audit column exists). The bound becomes one per person, per game, per gap.
  - Listed in the 2c behaviour changes and PR description.

**Owner defaults not reopened (D-L13 and B2a-1 Q1–Q4), and where B2a-2 touches them:**
- *Link viewers see changes on reload:* a removal, a "Former player" side and a newly added player all appear to link viewers on reload; no subscription change.
- *Everyone who can open the game can copy the link:* a newly added account is a player, so it can copy the link while the game is PUBLIC (`Game.shareToken`'s member rule from B2a-1b; no change).
- *Going private replaces the link:* unchanged. **A player who removed themselves keeps a link they copied, and it keeps working until the game goes private** (B2a-1 Q2 note). With it they see the game, their former side as "Former player", and no stats of theirs.
- *Database error detail in logs is a separate PR:* B2a-2 keeps every new constraint off expected paths (Global Constraints), so nothing here depends on it.

## Conflict table

| Pair / task | Shared file or interface | Producer → consumer | Agreement |
|---|---|---|---|
| T1 → T2 | removal paths in `GameParticipantServiceImpl` | T1 adds the unlocked pre-check before `lockParentsOf` | T2 inserts `lockStandaloneGames` after `lockParentsOf`, never before T1's pre-check |
| T2 → T3 | `GameLockSql`, `GameRepositoryLockSqlTest` | T2 creates the class with `SINGLE_GAME`, `GAMES_IN_ID_ORDER` | T3 adds `GAMES_SHARE_IN_ID_ORDER` |
| T2 ↔ T3 | `findWithLockById` Javadoc | T2 writes the paragraph (D4, D5 order, exceptions) | T3 adds the statistic sentence and removes "the statistic … writers" from the exceptions |
| T2 → T7, T9, T10 | the lock in `UserRosterCommands` (D4): the locked `Game`, the rosters re-read under it | T2 | later tasks put their reads after it and gate on the locked `isRecorded()` |
| T5 → T7, T9, T10, T12 | `GameUserId`, `GameTag`, `GameSelfRemoval`, their repositories (D3); `IndividualParticipant.vacatedAt` | T5 | later tasks add no column and no method to these; T10 adds `GameAddNotice` with the same id |
| T6 → T7 | `GameParticipantRemovalHook`, `StatisticParticipantRemovalHook` | T6 | T7 calls hooks only through `RecordedGamePlayers.left` |
| T7 → T9, T10, T11, T12 | `RecordedGamePlayers` (D19), `accountsOn` | T7 creates it with `accountsOn`, `left`, `rejoined` | T9, T10, T12 add one method each and never change T7's |
| T7 → T10 | `UserRosterCommands` before/after and `joined` (D25), `rejoined` call (D21) | T7 | T10 passes the same `joined` to `added`, after `rejoined` |
| T9 → T10 | `UserRosterCommands` admission (D12–D14, D24) | T9 | T10 deletes only the interim refusal and moves the block query |
| T9 → T10, T11 | `GameParticipantController` catches for `InvalidInputException`, `PlayerLeftGameException`; SDL unions | T9 | T11 adds `logGame`'s two members separately |
| T10 → T11 | `RecordedGamePlayers.added`, `AddedToGameNotificationEvent`, notification type, `game_add_notice` | T10 | T11 calls `added`; never publishes the event itself |
| T10, T11 | `AbstractGameRecordingIntegrationTest.player(Account)` helper | T10 adds it | T11 reuses it |
| every task | `G:` docs | each adds its lines of §"GraphQL schema diff" | lines as given there |

## File map

**B2a-2a.**
- *Create (main):* `J:core/repository/{ParticipantAuthRow,GameMemberRoleRow}.java`.
- *Modify (main):* `J:core/repository/{GameRepository,IndividualParticipantRepository,GameMemberRepository}.java`; `J:core/service/{GameWriteGate,GameOwnershipResolver}.java`; `J:core/service/impl/{GameAuthScope,UserRosterCommands,GameParticipantServiceImpl}.java`; `J:statistic/service/impl/AbstractStatisticService.java`.
- *Tests:* create `T:core/repository/GameLockSql.java` and `T:core/service/GameOwnershipResolverTest.java` (`AbstractDataJpaTest` with `@Import(GameOwnershipResolver.class)`). Modify `GameRepositoryLockSqlTest`, `IndividualParticipantRepositoryTest`, `GameAuthScopeTest`, `UserRosterCommandsTest`, `GameParticipantServiceImplTest`, `GameWriteGateTest` (the class holding B2a-1's `standaloneGameIds` test), `GameRowLockSemanticsIntegrationTest`.

**B2a-2b.**
- *Create (main):* `J:core/domain/{GameUserId,GameTag,GameSelfRemoval}.java`; `J:core/repository/{GameTagRepository,GameSelfRemovalRepository}.java`; `J:core/service/GameParticipantRemovalHook.java`; `J:core/service/impl/RecordedGamePlayers.java`; `J:statistic/service/impl/StatisticParticipantRemovalHook.java`.
- *Modify (main):* `V1:`; `J:core/domain/IndividualParticipant.java`; `J:core/service/impl/{UserRosterCommands,GameParticipantServiceImpl}.java`; `J:statistic/repository/*StatsRepository.java` (ten); `G:{game,schema}.graphqls`.
- *Tests:* create `T:core/repository/{GameTagRepositoryTest,GameSelfRemovalRepositoryTest}.java` (`AbstractDataJpaTest`), `T:core/service/impl/RecordedGamePlayersTest.java`, `T:statistic/service/impl/StatisticParticipantRemovalHookTest.java`, `T:integration/RecordedGameRemovalIntegrationTest.java`. Modify `GameRecordingSchemaTest`, `IndividualParticipantRepositoryTest`, `BasketballStatsRepositoryTest`, `UserRosterCommandsTest`, `GameParticipantServiceImplTest`, `GameRowLockSemanticsIntegrationTest`, `P:individual_participant_test.yaml`.

**B2a-2c.**
- *Create (main):* `J:core/domain/GameAddNotice.java`; `J:core/repository/{GameAddNoticeRepository,TeamGuestCount}.java`; `J:core/exception/PlayerLeftGameException.java`; `J:core/controller/dto/error/PlayerLeftGameError.java`; `J:core/service/dto/event/AddedToGameNotificationEvent.java`; `J:notification/controller/dto/AddedToGameNotificationGraphQLDto.java`.
- *Modify (main):*
  - `V1:` (`game_add_notice`);
  - `J:core/repository/TeamInstanceRepository.java` (`findRosterRowsByGameId`, `findGuestCountsByGameId`);
  - `J:user/repository/PlaygroundUserRepository.java` (`findIdsByIdIn`);
  - `J:core/service/GameParticipantService.java`;
  - `J:core/service/impl/{UserRosterCommands,RecordedGamePlayers,GameParticipantServiceImpl,GameRecordingServiceImpl}.java`;
  - `J:core/controller/{GameParticipantController,GameRecordingController}.java`;
  - `J:common/controller/dto/error/InvalidInputError.java` (drop `ACCOUNTS_NOT_SUPPORTED`);
  - `J:notification/domain/NotificationTemplate.java`;
  - `J:notification/service/impl/CoreEventNotificationListener.java`;
  - `J:notification/controller/converter/NotificationToNotificationGraphQLDto.java`;
  - `J:notification/controller/NotificationController.java`;
  - `J:configuration/graphql/GraphQLConfig.java`;
  - `G:{game,schema,errors,user}.graphqls`.
- *Tests:* create `T:integration/AccountHoldersOnLoggedGamesIntegrationTest.java` and `T:core/repository/GameAddNoticeRepositoryTest.java`. Modify `UserRosterCommandsTest`, `RecordedGamePlayersTest`, `TeamInstanceRepositoryTest`, `GameRecordingSchemaTest`, `GameRecordingServiceImplTest`, `GameRecordingIntegrationTest`, `GameRecordingControllerGraphQlTest`, `GameParticipantControllerGraphQlTest`, `GameParticipantServiceImplTest`, `RecordedGameGuardsIntegrationTest`, `AbstractGameRecordingIntegrationTest`, `InvalidInputErrorTest`, `CoreEventNotificationListenerTest`, `NotificationToNotificationGraphQLDtoTest`, `NotificationControllerGraphQlTest`, `DirectAddAdmissionIntegrationTest` (guard run only).

**Not committed:** `/home/kevinlee/workspace/playground/playground-backend-b2a2/.superpowers/sdd/plan-B2a-2/`.

---

## B2a-2a — Roster and stats writes check, then lock the game, then load

No SDL change and no feature. After it, no account but the caller can reach a logged game (B2a-1's rules are untouched).

### Task 1: Removal paths authorize before they lock, and re-check on current roles (about 460 lines)

**Seat:** design. Load `springboot-security`, `cerbos-patterns`, `springboot-test-driven-development`, `jpa-patterns`.

**Files:**
- `ParticipantAuthRow` (create);
- `IndividualParticipantRepository.findAuthRowsByIdIn`;
- `GameParticipantServiceImpl` (D23: `authorizeRosterActionUnlocked`, called in `removeUser(s)FromTeamInstance`; the unlocked pre-check in `deleteIndividualParticipant(s)` and `deleteTeamInstance(s)`);
- `GameMemberRoleRow` (create), `GameMemberRepository.findRoleRowsByGameId`, `GameOwnershipResolver.resolve` (D23 "Roles are read again").
- Tests: `IndividualParticipantRepositoryTest`, `GameOwnershipResolverTest` (create), `GameParticipantServiceImplTest`, `GameRowLockSemanticsIntegrationTest`.

**Interfaces:** Consumes `RosterResources`, `GameAuthScope.of(GameAuthRow)`, `gameRepository.findAuthRowsByIdIn` (all existing). Produces `List<ParticipantAuthRow> IndividualParticipantRepository.findAuthRowsByIdIn(Collection<Long>)`, `List<GameMemberRoleRow> GameMemberRepository.findRoleRowsByGameId(Long)`, and the guarantee "every removal path authorizes on scalar rows before its first lock or entity load, and re-checks on roles read after it".

- [ ] **Step 0:**
  - `git fetch && git merge origin/main`. 2a needs nothing from the open score-FK PR (D5 "Test data"); its check is in Task 5 Step 0.
  - `mkdir -p /home/kevinlee/workspace/playground/playground-backend-b2a2/.superpowers/sdd/plan-B2a-2`.
  - Record `git merge-base HEAD origin/main` there as `base-2a.txt`.
- [ ] **Step 1: Write the failing tests.**

```java
// IndividualParticipantRepositoryTest
@Test void findAuthRowsByIdIn_returnsIdGameAndUser_guestRowHasANullUser() { }

// GameOwnershipResolverTest (AbstractDataJpaTest, @Import(GameOwnershipResolver.class))
@Test void resolve_afterRolesChangeInTheDatabase_returnsTheCurrentOwner() { }
  // persist owner A and editor B; flush; resolve (members now managed); swap roles with a JdbcTemplate UPDATE;
  // resolve again → ownerId B, editorIds [A]   catches: managed GameMember entities reused (db review 10)
@Test void resolve_ownerAndEditorsInIdOrder_asToday() { }                                  // guard

// GameParticipantServiceImplTest (@Nested AuthorizeBeforeLock)
@Test void removeUserFromTeamInstance_checksTheScalarRowsBeforeAnyLock_thenAgainAfter() { }
  // InOrder(teamInstanceRepository.findRosterRowsByIdIn, permissionService.hasPermission, gameWriteGate.lockParentsOf,
  //   teamInstanceRepository.findWithLockAndRosterById, permissionService.hasPermission)
  // catches: authorization still after the lock (plan-B0 D12)
@Test void removeUserFromTeamInstance_unauthorized_sameMessage_noLockNoLoad() { }
  // AccessDeniedException "User cannot REMOVE_USER on team-instance"; never lockParentsOf, never findWithLockAndRosterById
@Test void removeUsersFromTeamInstance_oneTargetUnauthorized_refusedBeforeAnyLock() { }
@Test void removeUserFromTeamInstance_missingTeam_notFound_noCerbos() { }                  // guard: same RNF as today
@Test void deleteIndividualParticipant_unauthorized_sameMessage_noParentLockNoLoad() { }
@Test void deleteIndividualParticipant_missingId_emptyWithoutCerbosOrLock() { }            // guard
@Test void deleteIndividualParticipants_oneUnauthorized_batchMessage_noLock() { }
@Test void deleteTeamInstance_unauthorized_sameMessage_noLock() { }
@Test void deleteTeamInstances_oneUnauthorized_batchMessage_noLock() { }
@Test void addUserToTeamInstance_inTheService_isNotPreAuthorizedAgain() { }               // guard: one Cerbos call in the service, as today

// GameRowLockSemanticsIntegrationTest
@Test void removeUserFromTeamInstance_unauthorized_forbiddenWithoutWaitingOnAHeldTeamRow() { }
  // gate = GameRowLockGate.holding(transactionManager, jdbc, "team",
  //   () -> jdbc.queryForObject("SELECT id FROM team_instance WHERE id = ? FOR UPDATE", Long.class, teamId));
  // gate.hold(); a stranger's removeUserFromTeamInstance answers FORBIDDEN inside withoutWaiting; release
  // catches: the team row locked before authorization (today's order)
@Test void removeGameParticipant_unauthorized_forbiddenAsToday() { }                      // guard: same top-level error
@Test void removeGameParticipant_missingId_answersAsToday() { }                           // guard
```

- [ ] **Step 2: RED** (`t1-red.log`) with `--tests 'com.wilton.playground.core.repository.IndividualParticipantRepositoryTest' --tests 'com.wilton.playground.core.service.GameOwnershipResolverTest' --tests 'com.wilton.playground.core.service.impl.GameParticipantServiceImplTest' --tests 'com.wilton.playground.integration.GameRowLockSemanticsIntegrationTest'`.
- [ ] **Step 3: Implement** D23.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest' --tests 'com.wilton.playground.integration.GameMemberIntegrationTest' --tests 'com.wilton.playground.integration.RosterTargetBindingIntegrationTest' --tests 'com.wilton.playground.integration.OccurrenceRsvpIntegrationTest' --tests 'com.wilton.playground.integration.ArchivedGameWriteFreezeIntegrationTest' --tests 'com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest'` (`t1-green.log`). Then the full suite (`t1-all.log`).
- [ ] **Required mutations (two):**
  - In `removeUserFromTeamInstance`, call `authorizeRosterActionUnlocked` after `lockTeamInstanceForRosterAction` → `removeUserFromTeamInstance_unauthorized_forbiddenWithoutWaitingOnAHeldTeamRow` fails.
  - Point `resolve` back at `findWithUserByGame_Id` → `resolve_afterRolesChangeInTheDatabase_returnsTheCurrentOwner` fails.
- [ ] **Step 5: Commit** `fix(game): removing a player or a side checks permission before taking any lock`.

### Task 2: The game lock first: admission and every removal path (about 760 lines)

**Seat:** database-reviewer. Load `postgres-patterns`, `jpa-patterns`, `springboot-test-driven-development`.

**Files:**
- `GameAuthScope` (`standalone()`);
- `UserRosterCommands` (D4: the locks, the locked `Game`, the batch sequence, the rosters re-read under the lock; the constructor gains `GameWriteGate`);
- `GameParticipantServiceImpl` (`lockStandaloneGames`, D5, in `lockTeamInstanceForRosterAction`, `deleteIndividualParticipant(s)`, `deleteTeamInstance(s)`);
- the `GameRepository.findWithLockById` Javadoc (paragraph below).
- Tests: `GameLockSql` (create), `GameRepositoryLockSqlTest`, `GameAuthScopeTest`, `UserRosterCommandsTest`, `GameParticipantServiceImplTest`, `GameRowLockSemanticsIntegrationTest`.

**Interfaces:** Consumes `GameParentLock.standaloneGameIds()` (B2a-1) and T1's pre-check. Produces:
- `boolean GameAuthScope.standalone()`;
- `GameLockSql.{SINGLE_GAME, GAMES_IN_ID_ORDER}`;
- inside `UserRosterCommands`, the locked `Game` (or list) and the locked rosters;
- the guarantee "on a standalone game, `UserRosterCommands` and every removal path hold the game lock before their first entity load; a roster batch holds parents, then all its games in id order, before admission reads".

**Javadoc on `findWithLockById`.**
- Replace the sentence that starts "Individual-participant score updates on a game with no league or group take this lock first. Known exceptions: …", up to "… without this lock,", with:
  > "On a game with no league or group, roster writers (adds through `UserRosterCommands`, member removal, roster replacement, team and individual deletes) and singles score writers take this lock before loading any team instance or participant; removals authorize on scalar rows before taking it. A roster batch with user ids takes the parent locks of all its games and then all its games in ascending id order before any admission read; the service repeats both in the same transaction. Known exceptions: on league and group games single roster writes read `game_status` without this lock, and so do the statistic writers, `addGuestToTeamInstance` and `createGuestParticipant`;"
- Keep the rest of that sentence, about season, league and group deletes.
- Replace the last paragraph ("Lock order: …") with:
  > "Lock order: parent (league or group, share) → game_series (group side) → game (ascending id when several) → game_result → team_instance → team members and guests → individual_participant → stats rows → game_tag / game_self_removal / game_add_notice → game_invitation."
- **As built (2a whole-branch review).** Where the two quoted texts above were false about the code, the Javadoc was corrected and the file is the authority:
  - the removal sentence names member removal, deletes and roster replacement (including `userIds: null`) as authorizing on scalar rows before the lock;
  - the league and group exceptions name every roster write other than roster replacement, and singles score writes;
  - the statistic sentence says "Statistic saves" and that `deleteStats` takes neither lock;
  - the lock-order sentence ends "… stats rows → game_invitation", because the three tables do not exist in 2a. **Task 5 inserts `game_tag / game_self_removal` between `stats rows` and `game_invitation`, and Task 10 adds `game_add_notice` after them**, each in the commit that creates the table.

- [ ] **Step 1: Write the failing tests.**

```java
// GameRepositoryLockSqlTest (uses the class's existing capture of the Hibernate log line, which shows "?" not "$1", F27)
@Test void findWithLockById_rendersTheSingleGameFragment(CapturedOutput output) { }
  // line contains GameLockSql.SINGLE_GAME.replace("$1", "?") and doesNotContain(GameLockSql.GAMES_IN_ID_ORDER)
@Test void findWithLockByIdInOrderByIdAsc_rendersTheOrderedFragment(CapturedOutput output) { }
  // line contains GameLockSql.GAMES_IN_ID_ORDER and doesNotContain(GameLockSql.SINGLE_GAME.replace("$1", "?"))
  // both guards once GameLockSql exists: they pin the strings every waiter below uses, and pin them as distinct
  // (catches: a constant loosened to "for no key update", which would match both finders; db review 9)

// GameAuthScopeTest
@Test void standalone_trueOnlyWithoutLeagueAndGroup() { }

// UserRosterCommandsTest (@Nested StandaloneLock)
@Test void addUserToTeamInstance_standalone_locksAfterAuthorizationBeforeTheBlockQuery() { }
  // InOrder(permissionService, gameRepository, followService): check…, findWithLockById(gameId), blockedAmong(…)
  // catches: lock before authorization (A-N1), or no lock (concurrent self-adds, B2a-1 "Not in this PR")
@Test void addIndividualParticipant_standalone_locksTheGame() { }
@Test void createTeamInstance_standalone_locksTheGame() { }
@Test void updateTeamInstance_withUserIds_standalone_locksTheGame() { }
@Test void addUserToTeamInstance_gameGoneAtTheLock_teamNotFound_withTheTeamIdOnly() { }
@Test void updateTeamInstances_locksParentsThenAllGamesInIdOrder() { }
  // teams on games 7 (standalone), 3 (standalone), 5 (group): InOrder(permissionService, gameWriteGate.lockParentsOf({3,5,7}),
  //   gameRepository.findWithLockByIdInOrderByIdAsc({3,5,7}), blockedAmong, gameParticipantService.updateTeamInstances)
  // catches: standalone-only lock ahead of the delegate's parent lock (adversarial 5, db 2)
@Test void blockCheck_rosterChangedBeforeTheLock_usesTheLockedRoster() { }
  // pre-lock findRosterRowsByIdIn → team T has X; second call (after findWithLockById) → T without X; request lists X;
  // blockedAmong receives {X} → PlayerNotAddableException([X])   catches: pre-lock roster (adversarial 6, db 5)
@Test void recordedBranch_readsIsRecordedFromTheLockedGame() { }
  // auth row says not recorded, the locked Game says recorded; caller adds another account → interim PlayerNotAddable
  // catches: scope.recorded() from the unlocked row (adversarial 8, db 6)
@Test void unauthorizedCaller_takesNoGameLock() { }                                   // guard: verify never findWithLockById / lockParentsOf
@Test void groupGame_singleAdd_takesNoGameLock() { }                                  // guard (DB-I3)
@Test void updateTeamInstance_scoreOnly_isDelegatedWithoutAdmissionOrLock() { }      // guard
@Test void updateTeamInstance_userIdsExplicitNull_isDelegatedWithoutAdmission() { }   // guard: adds nobody (F28); the service locks

// GameParticipantServiceImplTest (@Nested LockBeforeLoad)
@Test void removeUserFromTeamInstance_standalone_locksTheGameBeforeTheTeam() { }
  // InOrder(gameRepository.findWithLockById, teamInstanceRepository.findWithLockAndRosterById)
@Test void addUserToTeamInstance_standalone_locksTheGameBeforeTheTeam() { }
@Test void removeUserFromTeamInstance_groupGame_locksOnlyTheTeam() { }               // guard: never findWithLockById
@Test void deleteIndividualParticipant_standalone_locksTheGameBeforeLoadingTheParticipant() { }
@Test void deleteIndividualParticipants_twoStandaloneGames_locksThemInIdOrder_beforeLoading() { }   // findWithLockByIdInOrderByIdAsc
@Test void deleteIndividualParticipants_oneStandaloneGame_usesTheSingleFinder() { }                 // D5 one-id rule
@Test void deleteTeamInstance_standalone_locksTheGameBeforeLoadingTheTeam() { }
@Test void deleteTeamInstances_locksStandaloneGamesInIdOrder_beforeLoading() { }

// GameRowLockSemanticsIntegrationTest (gate holds the game: new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId))
@Test void removeUserFromTeamInstance_onAStandaloneGame_waitsOnTheGame_withoutHoldingTheTeam() { }
  // while the HTTP removal waits (awaitWaiterOn(GameLockSql.SINGLE_GAME)), another transaction runs
  // "SELECT id FROM team_instance WHERE id = ? FOR UPDATE NOWAIT" and succeeds; release; the removal returns its Response
  // catches: team locked first (DB-N5)
@Test void deleteIndividualParticipant_onAStandaloneGame_waitsOnTheGameLock() { }    // awaitWaiterOn(SINGLE_GAME)
@Test void deleteTeamInstance_onAStandaloneGame_waitsOnTheGameLock() { }             // awaitWaiterOn(SINGLE_GAME)
@Test void addUserToTeamInstance_onAStandaloneGame_waitsOnTheGameLock() { }          // awaitWaiterOn(SINGLE_GAME); the admission lock
@Test void unauthorizedRemoval_doesNotWaitOnAHeldGame() { }                          // guard after T1: FORBIDDEN inside withoutWaiting
@Test void removeGameParticipant_onAGroupGame_doesNotWaitOnTheGameLock() { }        // guard: RSVP-path order unchanged (withoutWaiting)
@Test void deleteGame_andAMemberRemoval_onOneStandaloneGame_bothFinish() { }
  // gate holds the game; start the removal and deleteGame (two threads); awaitWaitersOn(GameLockSql.SINGLE_GAME, 2)
  // (both use findWithLockById); release; both return within WAITER_SECONDS (one may answer not-found);
  // no PessimisticLockingFailureException
```

- [ ] **Step 2: RED** (`t2-red.log`) with `--tests 'com.wilton.playground.core.repository.GameRepositoryLockSqlTest' --tests 'com.wilton.playground.core.service.impl.GameAuthScopeTest' --tests 'com.wilton.playground.core.service.impl.UserRosterCommandsTest' --tests 'com.wilton.playground.core.service.impl.GameParticipantServiceImplTest' --tests 'com.wilton.playground.integration.GameRowLockSemanticsIntegrationTest'`.
- [ ] **Step 3: Implement** D4, D5, `GameLockSql` and the Javadoc. Point `SINGLE_GAME_LOCK` at `GameLockSql.SINGLE_GAME`.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.integration.GameLockConcurrencyIntegrationTest' --tests 'com.wilton.playground.integration.OccurrenceRsvpIntegrationTest' --tests 'com.wilton.playground.integration.DirectAddAdmissionIntegrationTest' --tests 'com.wilton.playground.integration.RosterTargetBindingIntegrationTest' --tests 'com.wilton.playground.integration.ArchivedGameWriteFreezeIntegrationTest' --tests 'com.wilton.playground.integration.RecordedGameGuardsIntegrationTest'` (`t2-green.log`). Then the full suite (`t2-all.log`).
- [ ] **Required mutations (two):**
  - In `lockTeamInstanceForRosterAction`, call `lockStandaloneGames` after `findWithLockAndRosterById` → `removeUserFromTeamInstance_onAStandaloneGame_waitsOnTheGame_withoutHoldingTheTeam` fails (the `NOWAIT` probe is refused).
  - Feed the block check the pre-lock roster → `blockCheck_rosterChangedBeforeTheLock_usesTheLockedRoster` fails.
- [ ] **Step 5: Commit** `fix(game): roster writes on standalone games lock the game before the team or participant`.

### Task 3: Stats saves wait for roster writes (about 230 lines)

**Seat:** database-reviewer. Load `postgres-patterns`, `jpa-patterns`.

**Files:**
- `GameRepository.findWithShareLockByIdInOrderByIdAsc` (D6);
- `GameWriteGate.shareLockGames` (D6, with the upgrade sentence);
- `AbstractStatisticService.convertSaveRequestsToEntities` (one line);
- `findWithLockById` Javadoc: after the lock-order sentence add "Statistic writers: parent (share) → game (`FOR SHARE`, ascending id, {@link #findWithShareLockByIdInOrderByIdAsc}) → stats rows.", and delete "and so do the statistic writers," from the exceptions.
- Tests: `GameLockSql` (`GAMES_SHARE_IN_ID_ORDER`), `GameRepositoryLockSqlTest`, `GameWriteGateTest`, `GameRowLockSemanticsIntegrationTest`.

**Interfaces:** Consumes T2's `GameLockSql` and Javadoc text. Produces `GameWriteGate.shareLockGames(Collection<Long>)`.

- [ ] **Step 1: Write the failing tests.**

```java
// GameRepositoryLockSqlTest
@Test void findWithShareLockByIdInOrderByIdAsc_rendersOrderByIdThenForShare(CapturedOutput output) { }
  // containsPattern("order by \\S+\\.id( asc)? for share( of \\S+)?$") and contains GameLockSql.GAMES_SHARE_IN_ID_ORDER
  // (no placeholder, so the log line and pg_stat_activity both match it)
  // catches: PESSIMISTIC_WRITE, or no ORDER BY

// GameWriteGateTest
@Test void shareLockGames_empty_runsNoQuery() { }
@Test void shareLockGames_locksThroughTheShareQuery() { }

// GameRowLockSemanticsIntegrationTest
@Test void statsSave_waitsOnAHeldGameLock() { }
  // logger logs basketball (me vs guest); gate holds the game (FOR NO KEY UPDATE); saveOwnStats over HTTP blocks:
  // awaitWaiterOn(GameLockSql.GAMES_SHARE_IN_ID_ORDER); release; the save returns BasketballStats…Response
  // catches: no share lock (DB-I2)
@Test void statsSave_afterAConcurrentRosterRemovalCommits_isRefused_noRow() { }
  // logged basketball, L on team A; gate = GameRowLockGate.holding(transactionManager, jdbc, "removal", () -> {
  //   gameRepository.findWithLockById(g);
  //   jdbc.update("DELETE FROM team_instance_members WHERE team_instance_id = ? AND user_id = ?", teamA, L); });
  // gate.hold(); L's saveOwnStats over HTTP → awaitWaiterOn(GAMES_SHARE_IN_ID_ORDER); release (commit);
  // the save's typename is not the Response; basketball_stats for (L, g) = 0
  // catches: share lock missing or taken after the participation read (the save would insert for a removed player)
@Test void twoStatsSaves_onOneGame_doNotWaitOnEachOther() { }                       // guard
  // gate = GameRowLockGate.holding(transactionManager, jdbc, "share",
  //   () -> jdbc.queryForObject("SELECT id FROM game WHERE id = ? FOR SHARE", Long.class, gameId));
  // gate.hold(); saveOwnStats returns inside withoutWaiting
```

- [ ] **Step 2: RED** (`t3-red.log`) with `--tests 'com.wilton.playground.core.repository.GameRepositoryLockSqlTest' --tests 'com.wilton.playground.core.service.GameWriteGateTest' --tests 'com.wilton.playground.integration.GameRowLockSemanticsIntegrationTest'`. Adjust the `GameWriteGateTest` package to where B2a-1 put it: `grep -rln "standaloneGameIds" src/test/java`.
- [ ] **Step 3: Implement** D6 and the Javadoc lines.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.integration.*StatsIntegrationTest' --tests 'com.wilton.playground.integration.StatisticGameVisibilityIntegrationTest' --tests 'com.wilton.playground.integration.AdminStatEntryIntegrationTest'` (`t3-green.log`). Then the full suite (`t3-all.log`).
- [ ] **Required mutation:** delete the `shareLockGames` call in `AbstractStatisticService` → `statsSave_waitsOnAHeldGameLock` and `statsSave_afterAConcurrentRosterRemovalCommits_isRefused_noRow` fail.
- [ ] **Step 5: Commit** `fix(stats): a stats save waits for a roster write on its game`.

### Task 4: B2a-2a ready gate

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure, `spotlessApply` and commit `style: apply spotless`.
- [ ] **Step 2:** full suite once (`2a-all.log`); record totals.
- [ ] **Step 3: Scope checks** (base = `base-2a.txt`):
  - `git diff $(cat …/base-2a.txt) --name-only -- src/main cerbos` equals the 2a file map (no `cerbos/`, no `graphql/`, no `V1`);
  - `git diff … -- src/main | grep -nE "^\+.*log\.(trace|debug|info|warn|error)"` → nothing;
  - `git diff … -- src/main | grep -nE "^\+\s*(//|/\*|\*|#)"` → only the Javadoc lines named in Global Constraints;
  - `grep -n "refuseOtherAccounts" src/main/java/com/wilton/playground/core/service/impl/UserRosterCommands.java` → still present;
  - `grep -rn "ACCOUNTS_NOT_SUPPORTED" src/main/java` → still present.
- [ ] **Step 4: Diff review:**
  - D23: each removal path authorizes on scalar rows before `lockParentsOf`.
  - D4: lock after authorization in every public method; the batch sequence; the locked rosters and `isRecorded()`.
  - D5: lock before the first load in all six paths, with the one-id rule.
  - D6: share lock right after the parent lock.
- [ ] **Step 5: PR description:**
  - goal, and that 2b and 2c follow;
  - that nothing user-visible changes except the waits;
  - **fix to an existing hole:** the block check could miss an account removed and re-listed in the same moment, because it read the roster before any lock. It is closed on standalone games; the league/group remainder is stated with its reason;
  - removals re-check permission on roles read after the lock (`GameOwnershipResolver` now reads roles with a scalar query);
  - verification counts; behaviour changes (2a); D4–D6 and D23 one line each; "Not in this pull request" (2a lines).
  - No SDL change. No `.claudedoc` links; the Claude Code line last.

---

## B2a-2b — Leaving a recorded game: stats, records and the singles side

Starts after B2a-2a is merged and pulled. Other accounts stay refused on logged games.

### Task 5: Schema, entities and repositories (about 580 lines)

**Seat:** database-reviewer. Load `postgres-patterns`, `jpa-patterns`, `springboot-test-driven-development`.

**Files:** `V1:` (D2); `IndividualParticipant`; new `GameUserId`, `GameTag`, `GameSelfRemoval`, `GameTagRepository`, `GameSelfRemovalRepository` (D3); `GameRepository` (Javadoc only: in the lock-order sentence on `findWithLockById`, "stats rows → game_invitation" becomes "stats rows → game_tag / game_self_removal → game_invitation"). Tests: `GameRecordingSchemaTest`, `IndividualParticipantRepositoryTest`, `GameTagRepositoryTest` (create), `GameSelfRemovalRepositoryTest` (create).

**Interfaces:** Consumes nothing new. Produces D3 exactly (names, signatures, constructors).

- [ ] **Step 0:**
  - `git switch main && git pull && git switch -c feat/0109-b2a2b-leaving`; record `git merge-base HEAD origin/main` as `base-2b.txt`.
  - **Base check (DC12):** `grep -cE "CONSTRAINT fk_(tennis_set_score|pickleball_game_score)_(individual|team) .*ON DELETE CASCADE" src/main/resources/db/migration/V1__initial_schema.sql` must print `4`. If it does not, **stop and report**: the score-FK fix PR must merge first. Task 7's `owner_deletesTheFormerPlayerSide_removesItAndItsScore` and Task 10's `formerPlayerSide_deletedByTheOwner_…` delete scored singles sides.
- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingSchemaTest (existing helpers insert a valid logged game; one violating insert per test, as B2a-1 D3).
// Each violating test asserts a DataIntegrityViolationException whose message names the constraint.
@Test void participant_userAndVacated_violates_individual_participant_identity() { }
@Test void participant_guestAndVacated_violates_individual_participant_identity() { }
@Test void participant_noneAndNotVacated_violates_individual_participant_identity() { }
@Test void participant_vacatedOnly_accepted() { }                         // catches: CHECK missing the third arm
@Test void tag_selfTagged_violates_game_tag_not_self() { }
@Test void tag_taggerDeleted_setsTaggedByNull_tagStays() { }              // FK action SET NULL
@Test void tag_taggedAccountDeleted_tagGone() { }                         // FK cascade
@Test void selfRemoval_gameDeleted_rowGone() { }

// GameTagRepositoryTest (AbstractDataJpaTest)
@Test void save_newTag_insertsWithAuditColumns() { }
@Test void save_newTag_issuesOneInsertAndNoSelect() { }
  // Hibernate Statistics as GameResultRepositoryTest.PersistableContract: insert count 1, load count 0 (DB-N7)
@Test void save_sameKeyTwice_failsOnThePrimaryKey() { }
  // repo.saveAndFlush(new GameTag(g, u, t1)); entityManager.clear();
  // assertThatThrownBy(() -> repo.saveAndFlush(new GameTag(g, u, t2))).isInstanceOf(DataIntegrityViolationException.class)
  //   .hasMessageContaining("game_tag_pkey")   (no read afterwards: the transaction is aborted)
  // catches: Persistable missing (merge would SELECT and UPDATE tagged_by_id silently)
@Test void deleteForGameAndUsers_deletesOnlyThoseUsersOnThatGame() { }
@Test void loadedTag_isNotNew() { }                                       // @PostLoad

// GameSelfRemovalRepositoryTest (AbstractDataJpaTest)
@Test void save_newRow_issuesOneInsertAndNoSelect() { }
@Test void save_sameKeyTwice_failsOnThePrimaryKey() { }                   // same shape, "game_self_removal_pkey"
@Test void findUserIdsInGame_returnsOnlyThatGamesRowsAmongTheIds() { }
@Test void findById_GameIdIn_returnsRowsOfThoseGames() { }
@Test void deleteForGameAndUser_deletesOneRow() { }

// IndividualParticipantRepositoryTest
@Test void vacatedRow_countsInCountByGame_Id_notInFindUserIdsByGameId() { }
```

- [ ] **Step 2: Verify RED** (empty entity and repository stubs so the tests compile):
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b2a2 && flock /tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock ./gradlew test --tests 'com.wilton.playground.core.repository.GameRecordingSchemaTest' --tests 'com.wilton.playground.core.repository.GameTagRepositoryTest' --tests 'com.wilton.playground.core.repository.GameSelfRemovalRepositoryTest' --tests 'com.wilton.playground.core.repository.IndividualParticipantRepositoryTest' 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b2a2/.superpowers/sdd/plan-B2a-2/t5-red.log
  ```
  Expected: the constraint tests fail (no column, no table), and the repository tests fail (no table).
- [ ] **Step 3: Implement** D2 and D3.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest'` (`t5-green.log`). Then the full suite (`t5-all.log`).
- [ ] **Required mutation:** remove `implements Persistable` from `GameTag` → `save_sameKeyTwice_failsOnThePrimaryKey` and `save_newTag_issuesOneInsertAndNoSelect` fail.
- [ ] **Step 5: Commit** `feat(game): tables for who tagged whom and who left a recorded game; a singles side can be vacated`.

### Task 6: The statistic removal hook (about 300 lines)

**Seat:** database-reviewer. Load `jpa-patterns`, `springboot-test-driven-development`.

**Files:** `GameParticipantRemovalHook` (create, D7); `StatisticParticipantRemovalHook` (create, D7); the ten `*StatsRepository` (`deleteForGameAndUsers`). Tests: `StatisticParticipantRemovalHookTest` (create), `BasketballStatsRepositoryTest`.

**Interfaces:** Produces `GameParticipantRemovalHook.onAccountsRemoved(Long, SportType, Set<Long>)`, a `@Component` implementing it, and `<X>StatsRepository.deleteForGameAndUsers(Long, Collection<Long>): int`.

- [ ] **Step 1: Write the failing tests.**

```java
// StatisticParticipantRemovalHookTest (mocks of the ten repositories)
@ParameterizedTest @EnumSource(SportType.class)
void onAccountsRemoved_deletesFromExactlyThatSportsTables(SportType sport) { }
  // expected map: BASKETBALL→[basketball], PICKLEBALL→[pickleball], TENNIS→[tennis], VOLLEYBALL→[volleyball],
  // FOOTBALL→[offensive, defensive, specialTeams], BASEBALL→[batting, pitching, fielding], SOFTBALL→[], SWIM→[];
  // each listed repo: deleteForGameAndUsers(42L, Set.of(7L, 9L)); verifyNoMoreInteractions on the rest
  // catches: a sport wired to the wrong table, a missing football/baseball table
@Test void onAccountsRemoved_emptyUsers_touchesNoRepository() { }

// BasketballStatsRepositoryTest
@Test void deleteForGameAndUsers_deletesThoseUsersRowsOnThatGameOnly() { }   // rows: (u7,g1) gone; (u8,g1), (u7,g2) stay
```

- [ ] **Step 2: RED** (`t6-red.log`) with `--tests 'com.wilton.playground.statistic.service.impl.StatisticParticipantRemovalHookTest' --tests 'com.wilton.playground.statistic.repository.BasketballStatsRepositoryTest'`.
- [ ] **Step 3: Implement** D7.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest' --tests 'com.wilton.playground.ModularityTests'` (`t6-green.log`). Then the full suite (`t6-all.log`); it starts the context, which validates all ten `@Query` deletes.
- [ ] **Required mutation:** map `FOOTBALL` to the offensive table only → `onAccountsRemoved_deletesFromExactlyThatSportsTables[FOOTBALL]` fails.
- [ ] **Step 5: Commit** `feat(stats): stats can be deleted per account and game when an account leaves a recorded game`.

### Task 7: Leaving a recorded game (about 1,210 lines)

**Seat:** design. Load `springboot-test-driven-development`, `jpa-patterns`, `graphql-best-practice`, `cerbos-patterns`.

**Files:**
- `RecordedGamePlayers` (create; D19 Task-7 methods);
- `GameParticipantServiceImpl`: D8 in `removeUser(s)FromTeamInstance`, `updateTeamInstance(s)`, `deleteTeamInstance(s)`, `deleteIndividualParticipant(s)`; the D10 vacate; the constructor gains `RecordedGamePlayers`;
- `UserRosterCommands`: D21 and D25 (before/after and `joined` on recorded games); the constructor gains `RecordedGamePlayers`;
- `G:game.graphqls` (`IndividualParticipant.participant`), `G:schema.graphqls` (four remove docs);
- `P:individual_participant_test.yaml` (D20).
- Tests: `RecordedGamePlayersTest` (create), `GameParticipantServiceImplTest`, `UserRosterCommandsTest`, `RecordedGameRemovalIntegrationTest` (create), `GameRowLockSemanticsIntegrationTest`.

**Interfaces:** Consumes T5's repositories and `vacatedAt`, T2's lock-first paths and locked `Game`, and T6's hook. Produces `RecordedGamePlayers.accountsOn(Long)`, `left(Game, Set<Long>, Long)`, `rejoined(Long, Long)`, and the per-game `joined` set inside `UserRosterCommands`.

- [ ] **Step 1: Write the failing tests.**

```java
// RecordedGamePlayersTest
@Test void accountsOn_unionOfTeamAndIndividualAccounts() { }
@Test void left_runsEveryHookWithTheSport_deletesTags_recordsTheActorOnly() { }   // userIds {5, 9}, actor 9 → one GameSelfRemoval(g, 9)
@Test void left_actorNotAmongThem_recordsNothing() { }
@Test void left_actorAlreadyRecorded_insertsNothing() { }                          // existsById true → no save
@Test void left_empty_doesNothing() { }
@Test void rejoined_deletesThatRow() { }

// GameParticipantServiceImplTest (@Nested RecordedRemoval; Game mocks with isRecorded() true unless stated)
@Test void removeUserFromTeamInstance_self_callsLeftWithTheCaller() { }            // before {9}, after {} → left(game, {9}, 9)
@Test void removeUserFromTeamInstance_ownerRemovesAnother_leftWithoutTheCaller() { }
@Test void removeUserFromTeamInstance_notOnTheTeam_leftNotCalled() { }
@Test void removeUserFromTeamInstance_plannedGame_neitherReadNorLeft() { }        // guard; verify no accountsOn
@Test void updateTeamInstance_rosterReplacement_droppedAccountsLeave() { }
@Test void updateTeamInstance_scoreOnly_onARecordedGame_readsNothing() { }        // catches: D8 without the userIds gate (db 7)
@Test void updateTeamInstance_userIdsExplicitNull_onARecordedGame_everyoneLeaves() { }
  // roster {5, 9}, caller 9, request userIds = ArgumentValue.ofNullable(null): left(game, {5, 9}, 9)
  // catches: the gate written as isPresent() (adversarial 17)
@Test void updateTeamInstances_oneRequestExplicitNull_otherOmitted_readsThatGameOnly() { }
@Test void updateTeamInstances_recorded_moveBetweenTeams_isNotALeave() { }         // Review Focus 2; catches: per-team diff (DC9)
@Test void updateTeamInstances_removeThenAddSameAccountInOneBatch_leftNotCalled() { }
  // two requests on one recorded game: team A drops X, team B gains X; accountsOn read before the first
  // updateTeamInstanceFields (InOrder); left never called   catches: "before" read lazily inside the loop (db 7)
@Test void deleteTeamInstance_wholeRosterLeaves() { }
@Test void deleteIndividualParticipant_recordedSingles_self_vacates_keepsTheRowAndItsId() { }
  // participant.getUserId() null, getVacatedAt() non-null, save called, delete never; returned Optional holds the row
  // catches: side deleted on self-removal (ruling 10)
@Test void deleteIndividualParticipant_recordedSingles_ownerRemovesAnother_deletesTheRow() { }
@Test void deleteIndividualParticipant_vacatedRow_byTheOwner_deletesIt_leftNotCalled() { }
@Test void deleteIndividualParticipants_recorded_selfAndAnother_vacatesOneDeletesOne() { }
@Test void deleteIndividualParticipant_plannedSingles_self_deletesAsToday() { }   // guard
@Test void left_runsAfterTheGameLock() { }                                          // InOrder(gameRepository lock, recordedGamePlayers.left)

// UserRosterCommandsTest (@Nested Joined)
@Test void recordedGame_callerJoined_rejoinedAfterTheWrite() { }
  // accountsOn before {}, after {caller}: InOrder(accountsOn, delegate, flush, accountsOn, rejoined(gameId, callerId))
@Test void recordedGame_callerRequestedButNotWritten_rejoinedNotCalled() { }
  // after == before   catches: rejoined from the requested ids (adversarial 3, db 1)
@Test void plannedGame_selfAdd_neitherReadsNorRejoins() { }

// individual_participant_test.yaml: resource vacatedSide (no participant_user_id, game_recorded true, COMPLETE):
//   user 9 delete → DENY; user 9 update → DENY; owner delete → ALLOW   (guards; F11)

// RecordedGameRemovalIntegrationTest extends AbstractGameRecordingIntegrationTest. Requirement lines: T3, T4, T5 (record), T6, C3.
@Test void loggerLeavesTheirTeam_statsGone_recordWritten_sideAndGuestsStay() { }
  // logBasketball(L, named("A", me(), guest("Cy")), named("B", guest("Di")), true); L saves own basketball stats;
  // removeUserFromTeamInstance(L self) → Response; team A exists with guest Cy and its score; basketball_stats rows for (L, g) = 0;
  // game_self_removal (g, L) = 1; game_tag rows = 0; game_media unchanged
@Test void singlesLogger_removesThemselves_sideAndScoreStay_participantIsNull_statsGone() { }
  // logTennisSingles(L, me(), guest("Cy"), true); L saves tennis stats; removeGameParticipant(individual: L's row) → id = that row;
  // individual_participant rows for g = 2; L's row user_id NULL, vacated_at NOT NULL; tennis set scores for that row unchanged;
  // GraphQL game.participants: one node with participant null, one GuestParticipant; tennis_stats for (L, g) = 0
@Test void owner_deletesTheFormerPlayerSide_removesItAndItsScore() { }            // needs DC12's cascades
@Test void editorRemovesTheOwnerFromTheTeam_ownersStatsGone_noRecord() { }        // manager removal: T6 "nobody notified", no row
@Test void removeUsersFromTeamInstance_ownerRemovesThemselvesAndTheEditor_bothStatsGone_onlyTheOwnerRecorded() { }
  // the editor added themselves to team A first (managers may); both saved stats
@Test void deleteTeamInstances_ownerDeletesBothTeams_everyonesStatsGone_ownerRecorded() { }
@Test void owner_leavesThemselvesOutOfARosterReplacement_recorded() { }           // Q1
@Test void owner_deletesTheirOwnTeam_recorded() { }                               // Q1
@Test void owner_clearsTheirTeamWithUserIdsNull_statsGone_tagsGone_recorded() { }
  // updateGameParticipant({id: A, userIds: null}) on a logged basketball game with the owner and the editor on A:
  // basketball_stats for both = 0, game_tag rows for g = 0, game_self_removal (g, owner) = 1   (adversarial 17)
@Test void ownerLeft_thenAddsThemselvesBack_recordCleared() { }
@Test void ownerMovesThemselvesInTwoCalls_statsGone_recordClearedOnReturn() { }
  // updateGameParticipant(team A without the owner) then addUserToTeamInstance(team B, owner): basketball_stats (owner, g) = 0,
  // game_self_removal (g, owner) = 0   (pins the two-call contract, adversarial 11; one batch keeps the stats, Review Focus 2)
@Test void plannedGame_selfLeave_statsKept_noRecord() { }                           // guard: the branch is recorded-only
@Test void leaver_cannotSaveStatsAnymore() { }                                      // guard: the participation check already refuses

// GameRowLockSemanticsIntegrationTest
@Test void removal_waitsForAStatsSaveHoldingTheShareLock_thenDeletesTheRowItInserted() { }
  // logged basketball, L on team A, no stats yet; gate = GameRowLockGate.holding(transactionManager, jdbc, "save", () -> {
  //   jdbc.queryForObject("SELECT id FROM game WHERE id = ? FOR SHARE", Long.class, g);
  //   jdbc.update("INSERT INTO basketball_stats (game_id, user_id) VALUES (?, ?)", g, L); });
  // gate.hold(); L's removeUserFromTeamInstance over HTTP → awaitWaiterOn(GameLockSql.SINGLE_GAME); release (commit);
  // removal Response; basketball_stats for (L, g) = 0
  // catches: no hook on removal, or a removal that does not wait for the save's transaction
```

- [ ] **Step 2: RED:**
  - Cerbos compile (`t7-cerbos.log`; guards, so expect `exit=0`).
  - Java (`t7-red.log`) with `--tests 'com.wilton.playground.core.service.impl.RecordedGamePlayersTest' --tests 'com.wilton.playground.core.service.impl.GameParticipantServiceImplTest' --tests 'com.wilton.playground.core.service.impl.UserRosterCommandsTest' --tests 'com.wilton.playground.integration.RecordedGameRemovalIntegrationTest' --tests 'com.wilton.playground.integration.GameRowLockSemanticsIntegrationTest'`.
- [ ] **Step 3: Implement** D8, D9, D10, D19 (Task-7 methods), D21, D25 (before/after and `joined`, used by `rejoined`), and the schema lines marked T7.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.integration.RecordedGameGuardsIntegrationTest' --tests 'com.wilton.playground.integration.OccurrenceRsvpIntegrationTest' --tests 'com.wilton.playground.integration.GameRecordingIntegrationTest' --tests 'com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest'` (`t7-green.log`; `RecordedGameGuardsIntegrationTest` carries DC10's guard). Then the full suite (`t7-all.log`).
- [ ] **Required mutations (four):**
  - Gate D8 on `getUserIds().isPresent()` instead of `!isOmitted()` → `updateTeamInstance_userIdsExplicitNull_onARecordedGame_everyoneLeaves` and `owner_clearsTheirTeamWithUserIdsNull_…` fail.
  - Compute `left` per team instead of per game in `updateTeamInstances` → `updateTeamInstances_recorded_moveBetweenTeams_isNotALeave` fails.
  - Delete instead of vacate on a self-removal → `singlesLogger_removesThemselves_sideAndScoreStay_participantIsNull_statsGone` fails.
  - Read `before` inside the request loop → `updateTeamInstances_removeThenAddSameAccountInOneBatch_leftNotCalled` fails.
- [ ] **Step 5: Commit** `feat(game): leaving a recorded game deletes your stats and is remembered; a singles side stays as a former player`.

### Task 8: B2a-2b ready gate

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure, `spotlessApply` and commit `style: apply spotless`.
- [ ] **Step 2:** full suite once (`2b-all.log`); record totals. Cerbos compile `exit=0`, naming all three suites.
- [ ] **Step 3: Scope checks** (base = `base-2b.txt`):
  - `git diff … --name-only -- src/main cerbos` equals the 2b file map (no `cerbos/policies/*.yaml` other than the test suite);
  - no added `log.` line; no added comment except the named Javadoc and SDL `"""` lines;
  - `refuseOtherAccounts` and `ACCOUNTS_NOT_SUPPORTED` are still present (interim; 2c removes them).
- [ ] **Step 4: Diff review:**
  - D8: before/after reads only on recorded roster writes (gate `!isOmitted()`, explicit null included), `before` ahead of the first write;
  - D10: vacate only for the caller's own row;
  - D25: `rejoined` only from `joined`;
  - SDL equals §"GraphQL schema diff" 2b.
- [ ] **Step 5: PR description:**
  - goal, and that 2c follows and no other account can reach a logged game yet;
  - "DB change: V1 edited (dev DB reset)"; verification counts;
  - behaviour changes (2b), including the "Former player" residual and the two-call move;
  - exact SDL diff (2b);
  - D2, D3, D7–D10, D19–D21, D25 one line each; "Not in this pull request".
  - No `.claudedoc` links; the Claude Code line last.

---

## B2a-2c — Other account holders on logged games

Starts after B2a-2b is merged and pulled. Until Task 10, other accounts stay refused on logged games.

### Task 9: One person, one side; side sizes; one entry per team; no re-adding who left (about 1,120 lines)

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`, `springboot-security`.

**Files:**
- `TeamInstanceRepository.findRosterRowsByGameId`, `findGuestCountsByGameId`, and `TeamGuestCount` (create) (D12);
- `UserRosterCommands`: D12, D13, D14 interim, D24. `refuseOnRecordedSingles` / `refuseOnRecordedTeams` are replaced. The constructor gains `GameMetadataService`; self-removals come only through `RecordedGamePlayers.selfRemoved`;
- `RecordedGamePlayers.selfRemoved`;
- `PlayerLeftGameException`, `PlayerLeftGameError` (create);
- `GameParticipantController`: the six add mutations, `updateGameParticipant` and `updateGameParticipants` catch `InvalidInputException` → `InvalidInputError.from(e)` and `PlayerLeftGameException` → `new PlayerLeftGameError(e.getMessage(), e.getUserIds())`, both before the `IllegalArgumentException` catch where there is one;
- `G:errors.graphqls`, `G:game.graphqls` (six unions), `G:schema.graphqls` (six add docs and the `updateGameParticipants` doc).
- Tests: `TeamInstanceRepositoryTest`, `UserRosterCommandsTest`, `RecordedGamePlayersTest`, `GameParticipantControllerGraphQlTest`, `RecordedGameGuardsIntegrationTest`.

**Interfaces:** Consumes T2's lock and locked `Game`, T7's `rejoined`, `accountsOn` and `joined`. Produces:
- `List<TeamRosterRow> TeamInstanceRepository.findRosterRowsByGameId(Long)`;
- `List<TeamGuestCount> findGuestCountsByGameId(Long)`;
- `Set<Long> RecordedGamePlayers.selfRemoved(Long, Set<Long>)`.

- [ ] **Step 0:** `git switch main && git pull && git switch -c feat/0109-b2a2c-account-holders`; record `git merge-base HEAD origin/main` as `base-2c.txt`.
- [ ] **Step 1: Write the failing tests.**

```java
// TeamInstanceRepositoryTest
@Test void findRosterRowsByGameId_everyTeamOfTheGame_emptyTeamsWithANullUser() { }
@Test void findGuestCountsByGameId_countsPerTeam_teamsWithoutGuestsAbsent() { }

// RecordedGamePlayersTest
@Test void selfRemoved_empty_runsNoQuery() { }

// UserRosterCommandsTest (@Nested BatchShape)
@Test void updateTeamInstances_sameTeamTwice_illegalArgument_beforeAuthorization() { }
  // fixed message "A batch may name each team instance once"; verifyNoInteractions(permissionService, gameRepository)
  // catches: last-wins rosters reaching step 5/6 (adversarial 4)
@Test void updateTeamInstances_sameTeamTwice_scoreOnly_refusedToo() { }              // every batch, D24

// UserRosterCommandsTest (@Nested RecordedAdmission). Existing B2a-1 tests change expectation as noted.
@Test void ownerOnTeam1_addsThemselvesToTeam2_duplicatePlayer_userId() { }         // was PlayerNotAddable (DC7)
@Test void ownerOnASide_createsATeamWithThemselves_duplicatePlayer() { }
@Test void recordedSingles_ownerWithARow_addsThemselvesAgain_duplicatePlayer() { }
@Test void recordedSingles_twoRows_ownerAddsThemselves_sideSize() { }               // was PlayerNotAddable
@Test void recordedSingles_vacatedRow_ownerAddsThemselves_sideSize() { }            // DB-N4; Review Focus 1
@Test void recordedSingles_oneRowAfterADelete_ownerAddsThemselves_isDelegated() { } // guard
@Test void addUserToTeamInstance_alreadyOnThatTeam_isNotADuplicate() { }             // guard: idempotent re-add stays a no-op
@Test void updateTeamInstances_swapTwoPlayersBetweenTeams_noInvalidInput() { }
  // guard here (the interim refusal answers PlayerNotAddable for the other account); catches a per-team step-5 rule;
  // Task 10 asserts delegation
@Test void updateTeamInstances_sameAccountIntoBothTeams_duplicatePlayer_userIds() { }
@Test void createTeamInstances_sameAccountInTwoNewTeams_duplicatePlayer() { }
@Test void updateTeamInstances_callerMovesWithANullOnTheOldTeam_isNotADuplicate() { }
  // recorded game, caller on A: [{A, userIds: null}, {B, [caller]}] → delegated (final A = {}, B = {caller})
  // catches: D12 ignoring a request whose userIds is null (B2a-1's interim refuses this move today with PlayerNotAddable)
@Test void addUsers_overTheDoublesCap_sideSize_noTagNoNotification() { }
  // recorded tennis doubles, team A = {owner}, guest count 0; addUsersToTeamInstance(A, {F1, F2}) → SIDE_SIZE field "userIds";
  // delegate never called   catches: the silent all-or-nothing no-op reached (adversarial 3/9, db 1)
@Test void recordedDoubles_oneAccountAndOneGuest_addAnother_sideSize() { }         // guests count
@Test void recordedDoubles_rosterReplacementWithThree_sideSize() { }
@Test void recordedDoubles_fullSideReplacedByTwoOthers_noSideSize() { }
  // final size 2 is within the cap; guard here (the interim refusal answers PlayerNotAddable for the other accounts);
  // Task 10 asserts delegation
@Test void recordedBasketball_noCap_rosterOfSix_isDelegated() { }                   // guard: uncapped formats untouched
@Test void editorAddsTheSelfRemovedOwner_playerLeftGame_withThatId() { }
@Test void updateTeamInstance_rosterWithASelfRemovedAccount_playerLeftGame() { }
@Test void createTeamInstances_withASelfRemovedAccount_playerLeftGame() { }
@Test void playerLeftGame_listsEverySelfRemovedId_ascending() { }                    // m6
@Test void selfRemovedCaller_addsThemselves_isDelegated_thenRejoined() { }           // a manager re-adding themselves is allowed
@Test void unauthorizedCaller_targetingASelfRemovedAccount_forbidden_noLock_noLookup() { }
  // plan-B0 §9 / design §9 B0: same FORBIDDEN as for any account; verify no findWithLockById, no selfRemoved(), no blockedAmong
@Test void recordedRules_readUnderTheLock() { }
  // InOrder(findWithLockById, findRosterRowsByGameId, findGuestCountsByGameId, selfRemoved)
@Test void plannedGame_teamDuplicate_isDelegatedAsToday() { }                         // guard (D11)
@Test void interim_otherAccountNotSelfRemoved_playerNotAddable_beforeTheBlockQuery() { }   // B2a-1 K5 kept until Task 10

// GameParticipantControllerGraphQlTest
@Test void addUsersToTeamInstance_invalidInput_mapsToInvalidInputError() { }
@Test void addGameParticipant_playerLeftGame_mapsWithIdsAndFixedMessage() { }
@Test void updateGameParticipants_playerLeftGame_maps() { }                          // one per union family: add, update, add-user
@Test void updateGameParticipants_sameTeamTwice_badRequest() { }                     // top-level BAD_REQUEST, fixed message

// RecordedGameGuardsIntegrationTest (existing tests renamed and re-pointed; requirement lines P13, §5.1, T5)
@Test void ownerOnTeam1_addsThemselvesToTeam2_duplicatePlayer() { }                  // was …_playerNotAddable
@Test void owner_addsThemselvesAsAThirdSinglesSide_sideSize() { }                    // was …_playerNotAddable
@Test void editor_addsThemselvesToALoggedGameAlreadyOnASide_duplicatePlayer() { }
@Test void ownerLeftTheirTeam_editorAddsThemBack_playerLeftGame() { }
@Test void ownerLeftTheirTeam_editorRosterReplacementWithThem_playerLeftGame() { }
@Test void ownerLeftSingles_addsThemselvesBack_sideSize_whileTheFormerPlayerSideExists() { }
@Test void loggedDoublesFull_editorAddsThemselves_sideSize_nothingSaved() { }
@Test void updateGameParticipants_sameTeamTwice_badRequest_nothingSaved() { }
```

- [ ] **Step 2: RED** (`t9-red.log`) with `--tests 'com.wilton.playground.core.repository.TeamInstanceRepositoryTest' --tests 'com.wilton.playground.core.service.impl.RecordedGamePlayersTest' --tests 'com.wilton.playground.core.service.impl.UserRosterCommandsTest' --tests 'com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest' --tests 'com.wilton.playground.integration.RecordedGameGuardsIntegrationTest'`.
- [ ] **Step 3: Implement** D12, D13, D14 (interim order), D24, and the T9 schema lines.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.integration.DirectAddAdmissionIntegrationTest' --tests 'com.wilton.playground.integration.RosterTargetBindingIntegrationTest' --tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest' --tests 'com.wilton.playground.configuration.graphql.SchemaConventionsTest'` (`t9-green.log`). Then the full suite (`t9-all.log`).
- [ ] **Required mutations (two):**
  - Count only non-vacated rows for `SIDE_SIZE` (`findUserIdsByGameId().size()` instead of `countByGame_Id`) → `recordedSingles_vacatedRow_ownerAddsThemselves_sideSize` fails.
  - Drop the guest count from the doubles cap → `recordedDoubles_oneAccountAndOneGuest_addAnother_sideSize` fails.
- [ ] **Step 5: Commit** `feat(game): on recorded games one person per side, sides within their size, and people who left cannot be added back`.
- **As built (Task 9 and its review).**
  - `UserRosterCommands` carries `TargetGame(id, recorded, locked)` and `TeamAdd(game, teamInstanceId, replacesRoster, userIds, roster)`. An explicit `userIds: null` in a batch becomes an empty replacement roster, so D12 counts that team as emptied.
  - The doubles cap reads the sport from the locked `Game`. A recorded game is always standalone (CHECK `game_recorded_standalone`), so it is always locked on these paths.
  - `updateGameParticipant(s)` rethrow `NULL_NOT_ALLOWED` from the new `InvalidInputException` catch, as `updateGame` does, so a team's `name: null` stays a top-level BAD_REQUEST. Only `DUPLICATE_PLAYER` and `SIDE_SIZE` become union members.
  - Three tests beyond the list above: a batch across two recorded games is checked game by game; duplicates answer before side size, on singles and on doubles.

### Task 10: Tags, the "added you" notification, and other accounts on recorded games (about 990 lines)

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`, `websocket-best-practice`, `jpa-patterns`.

**Files:**
- `V1:` (`game_add_notice`, D22); `GameAddNotice`, `GameAddNoticeRepository` (create);
- `GameRepository` (Javadoc only: in the lock-order sentence on `findWithLockById`, "game_tag / game_self_removal" becomes "game_tag / game_self_removal / game_add_notice");
- `AddedToGameNotificationEvent` (create); `RecordedGamePlayers.added` (D15);
- `UserRosterCommands`: delete the interim refusal and `refuseOtherAccounts`; move the block query to step 4; call `added` with `joined` after `rejoined` (D14, D25);
- `NotificationTemplate`, `CoreEventNotificationListener`, `NotificationToNotificationGraphQLDto`, `AddedToGameNotificationGraphQLDto` (create), `NotificationController` (two batch mappings), `GraphQLConfig` (D18);
- `G:user.graphqls`, `G:schema.graphqls` (T10 doc lines).
- Test helper: `AbstractGameRecordingIntegrationTest` gains `record LogPlayer(boolean me, String guestName, Long userId)` (existing `me()`/`guest()` pass `null`) and `static LogSide player(Account account)`; `side()` renders `{ userId: "<id>" }` for it.
- Tests: `GameRecordingSchemaTest`, `GameAddNoticeRepositoryTest` (create), `RecordedGamePlayersTest`, `UserRosterCommandsTest`, `CoreEventNotificationListenerTest`, `NotificationToNotificationGraphQLDtoTest`, `NotificationControllerGraphQlTest`, `AccountHoldersOnLoggedGamesIntegrationTest` (create), `RecordedGameGuardsIntegrationTest`.

**Interfaces:** Consumes T7's `joined` and T9's admission. Produces `RecordedGamePlayers.added(Long, Set<Long>, Long)`, `AddedToGameNotificationEvent(Long gameId, Long actorId, List<Long> recipientIds)`, `NotificationTemplate.ADDED_TO_GAME`, the `AddedToGameNotification` type, and `LogSide player(Account)`.

- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingSchemaTest
@Test void addNotice_gameDeleted_rowGone() { }
// GameAddNoticeRepositoryTest (AbstractDataJpaTest)
@Test void save_sameKeyTwice_failsOnThePrimaryKey() { }                               // saveAndFlush, clear, "game_add_notice_pkey"
@Test void findUserIdsInGame_returnsOnlyThatGamesRows() { }

// RecordedGamePlayersTest
@Test void added_savesOneTagPerAccount_noticesNewRecipients_publishesOneEvent_idsAscending() { }
@Test void added_recipientAlreadyNoticed_tagOnly_noNoticeNoEvent() { }             // catches: notice bound missing (DC13)
@Test void added_actorAmongThem_isNeverTaggedOrNoticed() { }
@Test void added_empty_savesAndPublishesNothing() { }

// UserRosterCommandsTest
@Test void recordedGame_ownerAddsAnotherAccount_isDelegated_thenAddedWithJoined() { }  // B2a-1's refusal test replaced
@Test void recordedGame_order_blockBeforeDuplicateBeforeSelfRemoved() { }            // InOrder(blockedAmong, findRosterRowsByGameId, selfRemoved)
@Test void recordedGame_callerAddsOnlyThemselves_addedGetsNothing() { }
@Test void recordedGame_moveBetweenTeams_addedGetsNothing() { }
@Test void updateTeamInstances_swapTwoPlayersBetweenTeams_isDelegated() { }          // completes Task 9's guard
@Test void recordedDoubles_fullSideReplacedByTwoOthers_isDelegated() { }             // completes Task 9's guard; Review Focus 7
@Test void recordedGame_requestedButNotWritten_notAdded() { }                       // after == before → added never called with that id
@Test void plannedGame_addAnotherAccount_noTagNoEvent() { }                           // guard: notifications are recorded-only
@Test void recordedGame_refusal_noTagNoEvent() { }                                    // any refusal → added never called

// CoreEventNotificationListenerTest
@Test void onAddedToGameNotification_oneRequestPerRecipient_tokenMapGameAndActor() { }
// NotificationToNotificationGraphQLDtoTest
@Test void addedToGame_mapsGameIdAndActorId() { }
// NotificationControllerGraphQlTest
@Test void addedToGame_gameAndAddedBy_resolve() { }
@Test void addedToGame_unreadableGame_isNull() { }                                    // getGames returns nothing → null, no error

// AccountHoldersOnLoggedGamesIntegrationTest extends AbstractGameRecordingIntegrationTest
// Requirement lines: P11, P12, P13, P14 (via PlayerLeftGameError), S4, T1, T2 (tag row), E10, C3.
@Test void ownerAddsAFriendToTheirTeam_friendNotifiedOnce_tagWritten_loggerNotNotified() { }
  // awaitNotificationCount(friend, 1); notification __typename AddedToGameNotification, game.id = g, addedBy.id = owner;
  // game_tag (g, friend, tagged_by owner) = 1; game_add_notice (g, friend) = 1; awaitNotificationCount(owner, 0)
@Test void editorAddsAFriend_addedByIsTheEditor_taggedByTheEditor() { }
@Test void taggedFriend_canLeave_saveOwnStats_cannotJoinAnotherTeam_cannotBeReAdded() { }
  // design §9 B2a-2 first line: viewerCan.leave true in COMPLETE; own stats saved; self add_user → FORBIDDEN;
  // leaves; owner re-adds → PlayerLeftGameError [friend]
@Test void friendLeaves_tagGone_statsGone_nobodyNotified() { }                        // T6
@Test void ownerRemovesTheFriend_thenAddsThemBack_tagAgain_noSecondNotification() { }  // Review Focus 6
  // add, remove, add, remove, add: game_tag (g, friend) = 1 at the end; notifications for the friend stay 1
@Test void ownerReAddsAFriendAlreadyOnThatTeam_noErrorNoSecondTag() { }
  // catches: added fed the requested ids (a second GameTag persist on the same key → game_tag_pkey)
@Test void addUsers_overTheDoublesCap_sideSize_noTagNoNotification() { }             // Review Focus 7; game_tag = 0, awaitNotificationCount(friend, 0)
@Test void rosterBatch_movingAPlayerBetweenTeams_notifiesNobody_keepsTheirStats() { }   // Review Focus 2
@Test void batchAdd_blockedAndSelfRemoved_blockRefusalWins_nothingSaved() { }           // Review Focus 3
@Test void concurrentAdds_sameAccountToBothTeams_oneDuplicate_oneNotification() { }
  // gate holds the game; two editors' addUserToTeamInstance (team 1, team 2) from two threads;
  // awaitWaitersOn(GameLockSql.SINGLE_GAME, 2); release; typenames are {AddUserToTeamInstanceResponse, InvalidInputError};
  // game_tag rows for the friend = 1; awaitNotificationCount(friend, 1)   (Review Focus 4)
@Test void formerPlayerSide_deletedByTheOwner_thenAnotherAccountAdded_theLeaverRefused() { }  // Review Focus 1; needs DC12
@Test void blockedAccount_refused_onALoggedGame() { }                                   // B0 rule reaches recorded games now

// RecordedGameGuardsIntegrationTest: owner_addUserToTeamInstance_otherAccount_*, owner_addGameParticipant_otherAccount_*,
// owner_updateGameParticipant_rosterWithAnotherAccount_*, owner_createTeamWithAnotherAccount_* move to the new class as
// "…_isAdded_andNotified" (deleted here).
```

- [ ] **Step 2: RED** (`t10-red.log`) with `--tests 'com.wilton.playground.core.repository.GameRecordingSchemaTest' --tests 'com.wilton.playground.core.repository.GameAddNoticeRepositoryTest' --tests 'com.wilton.playground.core.service.impl.RecordedGamePlayersTest' --tests 'com.wilton.playground.core.service.impl.UserRosterCommandsTest' --tests 'com.wilton.playground.notification.service.impl.CoreEventNotificationListenerTest' --tests 'com.wilton.playground.notification.controller.converter.NotificationToNotificationGraphQLDtoTest' --tests 'com.wilton.playground.notification.controller.NotificationControllerGraphQlTest' --tests 'com.wilton.playground.integration.AccountHoldersOnLoggedGamesIntegrationTest'`.
- [ ] **Step 3: Implement** D14 (final), D15, D18, D22, and the T10 schema lines.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.integration.RecordedGameGuardsIntegrationTest' --tests 'com.wilton.playground.integration.NotificationIntegrationTest' --tests 'com.wilton.playground.integration.DirectAddAdmissionIntegrationTest' --tests 'com.wilton.playground.ModularityTests' --tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest'` (`t10-green.log`). Then the full suite (`t10-all.log`).
- [ ] **Required mutations (two):**
  - Pass `added` the requested ids instead of `joined` → `ownerReAddsAFriendAlreadyOnThatTeam_noErrorNoSecondTag` and `rosterBatch_movingAPlayerBetweenTeams_notifiesNobody_keepsTheirStats` fail.
  - Skip the notice filter → `ownerRemovesTheFriend_thenAddsThemBack_tagAgain_noSecondNotification` fails.
- [ ] **Step 5: Commit** `feat(game): organizers can add other players to a recorded game; each is tagged and told once`.
- **As built (Task 10 and its review).**
  - The `player(Account)` test helper was not added here (nothing in Task 10 calls it); Task 11 adds it.
  - `GameStartedNotification.game` and `AddedToGameNotification.game` share one private paged resolver in `NotificationController`; `GameStartedNotification` behaves as before.
  - `AbstractIntegrationTest.awaitEventPublicationsDrained` is protected: a test must drain before asserting that someone got no notification.
  - The first required mutation can only be applied as "everyone on the game after the write" (`joining` never sees the requested ids). It equals the requested ids in both named tests.
  - The second required mutation fails on `game_add_notice_pkey`, not on the notification count. "The event goes to everyone added" fails on the count (reviewer mutation).

### Task 11: `logGame` with other account holders (about 460 lines)

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`.

**Files:**
- `PlaygroundUserRepository.findIdsByIdIn` (D16);
- `GameRecordingServiceImpl` (D16; the constructor gains `FollowService` and `RecordedGamePlayers`);
- `GameRecordingController`: catch `ResourceNotFoundException` with resource `"user"` → `new UserNotFoundError("This account doesn't exist.", (Long) e.getFieldValue())`, other resources rethrow; `PlayerNotAddableException` → `PlayerNotAddableError`;
- `InvalidInputError` (drop `ACCOUNTS_NOT_SUPPORTED`);
- `G:game.graphqls` (`LogGameResult`, `GamePlayerInput.userId`), `G:schema.graphqls` (`logGame` doc).
- Tests: `GameRecordingServiceImplTest`, `GameRecordingControllerGraphQlTest`, `InvalidInputErrorTest`, `GameRecordingIntegrationTest`, `AccountHoldersOnLoggedGamesIntegrationTest`.

**Interfaces:** Consumes `RecordedGamePlayers.added` (T10) and `LogSide player(Account)` (T10). Produces nothing later tasks use.

- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingServiceImplTest
@Test void otherAccount_existsAndUnblocked_isSaved_thenAddedOnce() { }               // verify(recordedGamePlayers).added(gameId, {friend}, caller)
@Test void sameAccountTwice_duplicateAtTheSecondPlace_beforeAnyLookup() { }          // field "sides[1].players[0].userId"; no repository call but replay
@Test void callerTwice_stillDuplicate() { }
@Test void missingAccount_userNotFound_firstMissingInInputOrder_nothingSaved() { }
@Test void blockedAccount_playerNotAddable_nothingSaved() { }
@Test void accountChecks_runAfterTheRateLimit_andBeforeTheInsert() { }               // InOrder(count…After, findIdsByIdIn, blockedAmong, saveAndFlush)
@Test void callerOnly_addedNotCalled() { }
@Test void replay_addedNotCalledAgain() { }

// GameRecordingControllerGraphQlTest
@Test void logGame_userNotFound_fixedMessage_withTheId() { }                         // message equals "This account doesn't exist."
@Test void logGame_playerNotAddable_maps() { }
// InvalidInputErrorTest
@Test void accountsNotSupported_isGone() { }                                          // messageFor falls to its default

// GameRecordingIntegrationTest: the B2a-1 test "otherUserId_isAccountsNotSupported…" is replaced by
@Test void logGame_withAFriend_friendNotifiedOnce_loggerNever() { }                  // Review Focus 5
@Test void logGame_withTwoFriends_oneTagEach_taggedByTheLogger() { }                 // game_tag rows 2, tagged_by_id = logger
@Test void logGame_sameAccountOnBothSides_duplicateAtTheSecondPlace_nothingSaved() { }   // Review Focus 5
@Test void logGame_unknownAccount_userNotFound_nothingSaved() { }
@Test void logGame_blockedAccount_playerNotAddable_nothingSaved() { }
@Test void logGame_doublesWithTwoFriendsOnOneSide_sideSize() { }                     // guard: requireFormat already counts accounts
@Test void logGame_singlesWithAFriend_friendCanLeave_sideBecomesFormerPlayer() { }
```

- [ ] **Step 2: RED** (`t11-red.log`) with `--tests 'com.wilton.playground.core.service.impl.GameRecordingServiceImplTest' --tests 'com.wilton.playground.core.controller.GameRecordingControllerGraphQlTest' --tests 'com.wilton.playground.common.controller.dto.error.InvalidInputErrorTest' --tests 'com.wilton.playground.integration.GameRecordingIntegrationTest'`.
- [ ] **Step 3: Implement** D16 and the T11 schema lines.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.integration.GameRecordingConcurrencyIntegrationTest' --tests 'com.wilton.playground.integration.AccountHoldersOnLoggedGamesIntegrationTest' --tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest'` (`t11-green.log`). Then the full suite (`t11-all.log`).
- [ ] **Required mutation:** skip the block check in `logGame` → `logGame_blockedAccount_playerNotAddable_nothingSaved` fails.
- [ ] **Step 5: Commit** `feat(game): log a game with friends; each is told they were added`.
- **As built (Task 11 and its review).**
  - The seven `logGame` integration tests are in `AccountHoldersOnLoggedGamesIntegrationTest`, which has the helpers they need, not in `GameRecordingIntegrationTest`.
  - `SchemaConventionsTest.DirectAddBlocking` now expects `PlayerNotAddableError` in the six add unions and `LogGameResult`, and nowhere else.
  - A refused `logGame` (unknown or blocked account) does not count against the hourly limit: the checks run after the limit is read and before the insert.
  - The controller's rethrow of a non-user `ResourceNotFoundException` is pinned by a test added in Task 12.

### Task 12: Organizers see who left (`Game.selfRemovedUsers`) (about 260 lines)

**Seat:** design. Load `graphql-best-practice`, `springboot-test-driven-development`.

**Files:**
- `GameParticipantService` (+ `getSelfRemovedUserIds`), `GameParticipantServiceImpl` (delegates);
- `RecordedGamePlayers.selfRemovedVisibleTo` (D17; its constructor gains `GameMemberRepository`, D19);
- `GameParticipantController` (batch mapping); `G:game.graphqls` (`Game.selfRemovedUsers`).
- Tests: `RecordedGamePlayersTest`, `GameParticipantControllerGraphQlTest`, `AccountHoldersOnLoggedGamesIntegrationTest`.

**Interfaces:** Consumes T5's `findById_GameIdIn`. Produces `Map<Long, List<Long>> GameParticipantService.getSelfRemovedUserIds(Collection<Long>, PlaygroundPrincipal)`.

- [ ] **Step 1: Write the failing tests.**

```java
// RecordedGamePlayersTest
@Test void selfRemovedVisibleTo_ownerAndEditorGames_only_idsAscending() { }
@Test void selfRemovedVisibleTo_nullOrAnonymousViewer_empty_noQuery() { }
// GameParticipantControllerGraphQlTest
@Test void selfRemovedUsers_plannedGame_emptyWithoutAServiceCall() { }
@Test void selfRemovedUsers_blockedUser_isRedacted() { }
// AccountHoldersOnLoggedGamesIntegrationTest
@Test void selfRemovedUsers_ownerAndEditorSeeTheLeaver_playerAndLinkViewerSeeNothing() { }   // P14; catches: visible to everyone
@Test void selfRemovedUsers_afterTheLeaverIsBackAsManager_isEmpty() { }                        // T7 rejoined
```

- [ ] **Step 2: RED** (`t12-red.log`).
- [ ] **Step 3: Implement** D17 and the T12 schema line.
- [ ] **Step 4: GREEN** plus `--tests 'com.wilton.playground.configuration.graphql.SchemaConventionsTest'` (`t12-green.log`). Then the full suite (`t12-all.log`).
- [ ] **Required mutation:** drop the OWNER/EDITOR filter → `selfRemovedUsers_ownerAndEditorSeeTheLeaver_playerAndLinkViewerSeeNothing` fails.
- [ ] **Step 5: Commit** `feat(game): organizers can see who removed themselves from a recorded game`.
- **As built (whole-branch review).** On a recorded game, a roster replacement or a team creation naming an account id that does not exist is refused as `PlayerNotAddableError`, in admission, before the write (`UserRosterCommands.refuseMissingOrBlocked`: one refusal lists missing and blocked ids together, ascending, so the answer does not tell which is which). The add-user paths and `logGame` are as they were; planned games are unchanged.
- **As built (Task 12 and its review).** "Owner or editor" is read as "has a `game_member` row for the game": `GameRole` has only `OWNER` and `EDITOR`, and every writer of `game_member` sets one of them. A third role would have to revisit `RecordedGamePlayers.selfRemovedVisibleTo` (see "Found, not fixed").

### Task 13: B2a-2c ready gate

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure, `spotlessApply` and commit `style: apply spotless`.
- [ ] **Step 2:** full suite once (`2c-all.log`); record totals.
- [ ] **Step 3: Scope checks** (base = `base-2c.txt`):
  - `git diff … --name-only -- src/main` equals the 2c file map;
  - no added `log.` line; no added comment except SDL `"""` lines;
  - `grep -rn "ACCOUNTS_NOT_SUPPORTED\|refuseOtherAccounts" src/main` → nothing;
  - `grep -rn "PlayerLeftGameError\|InvalidInputError" src/main/resources/graphql/game.graphqls | grep union` lists the six add unions with both members, and `LogGameResult` with `UserNotFoundError | PlayerNotAddableError`.
- [ ] **Step 4: Diff review:**
  - D14 final order: shape, authorize, lock, block, duplicates/sizes, self-removed, before, write, after, rejoined, added;
  - `added` gets only `joined`; notices are filtered; the listener logs nothing;
  - `logGame` account checks run before the insert;
  - SDL equals §"GraphQL schema diff" 2c.
- [ ] **Step 5: PR description:**
  - goal, and that this is where other account holders become possible, with every protection;
  - verification counts; behaviour changes (2c); exact SDL diff (2c);
  - D11–D18, D22, D24, D25 one line each; the three owner questions (Q3 marks the change to requirement C3); "Not in this pull request".
  - No `.claudedoc` links; the Claude Code line last.

---

## GraphQL schema diff (exact; the web client syncs this)

### B2a-2a

None.

### B2a-2b

`G:game.graphqls`, `IndividualParticipant` (T7):
```diff
   """
-  The participant — either a registered user or a named guest.
+  The participant — either a registered user or a named guest. Null for a former player: someone who removed themselves
+  from this recorded singles game; their side and its score stay (show "Former player").
   Use __typename to distinguish; IDs are not globally unique across User and GuestParticipant.
   """
-  participant: IndividualParticipantWho!
+  participant: IndividualParticipantWho
```

`G:schema.graphqls`, after the first line of each of `removeGameParticipant`, `removeGameParticipants`, `removeUserFromTeamInstance`, `removeUsersFromTeamInstance` (T7):
```diff
+  On a game whose result was entered after it was played, an account taken off it loses its stats for that game; one that
+  takes itself off cannot be added back by others. In singles, removing yourself keeps your side and score as a former
+  player, and the id returned is that side's.
```

Added by the 2b whole-branch review:

`G:schema.graphqls`, after the first line of each of `updateGameParticipant`, `updateGameParticipants` (a roster replacement takes the dropped accounts off):
```diff
+  On a game whose result was entered after it was played, an account taken off it loses its stats for that game; one that
+  takes itself off cannot be added back by others.
```

`G:game.graphqls`, `GameParticipantRemovedEvent.participantId`:
```diff
-  """The ID of the removed participant."""
+  """
+  The ID of the removed participant. When a singles player removes themselves from a game whose result was entered
+  after it was played, their side stays as a former player and this is that side's ID: re-read the game rather than
+  dropping the side.
+  """
```

### B2a-2c

`G:errors.graphqls`, after `PlayerNotAddableError` (T9):
```diff
+"""
+These accounts removed themselves from this game and cannot be added back. userIds lists every such account in the
+request, ascending by numeric id; nothing in the request was saved. Only a caller who may make the add receives it.
+"""
+type PlayerLeftGameError implements Error {
+  message: String!
+  userIds: [ID!]!
+}
```

`G:game.graphqls` unions (T9; T11 for `LogGameResult`):
```diff
-union LogGameResult = LogGameResponse | InvalidInputError | InvalidSportConfigError | RateLimitedError
+union LogGameResult = LogGameResponse | InvalidInputError | InvalidSportConfigError | UserNotFoundError | PlayerNotAddableError | RateLimitedError
-union AddGameParticipantResult = AddGameParticipantResponse | GameNotFoundError | UserNotFoundError | InvalidParticipantTypeError | GameReadOnlyError | PlayerNotAddableError
+union AddGameParticipantResult = AddGameParticipantResponse | GameNotFoundError | UserNotFoundError | InvalidParticipantTypeError | GameReadOnlyError | PlayerNotAddableError | PlayerLeftGameError | InvalidInputError
-union AddGameParticipantsResult = AddGameParticipantsResponse | GameNotFoundError | UserNotFoundError | InvalidParticipantTypeError | GameReadOnlyError | PlayerNotAddableError
+union AddGameParticipantsResult = AddGameParticipantsResponse | GameNotFoundError | UserNotFoundError | InvalidParticipantTypeError | GameReadOnlyError | PlayerNotAddableError | PlayerLeftGameError | InvalidInputError
-union UpdateGameParticipantResult = UpdateGameParticipantResponse | GameNotFoundError | ParticipantNotFoundError | GameReadOnlyError | PlayerNotAddableError
+union UpdateGameParticipantResult = UpdateGameParticipantResponse | GameNotFoundError | ParticipantNotFoundError | GameReadOnlyError | PlayerNotAddableError | PlayerLeftGameError | InvalidInputError
-union UpdateGameParticipantsResult = UpdateGameParticipantsResponse | GameNotFoundError | ParticipantNotFoundError | GameReadOnlyError | PlayerNotAddableError
+union UpdateGameParticipantsResult = UpdateGameParticipantsResponse | GameNotFoundError | ParticipantNotFoundError | GameReadOnlyError | PlayerNotAddableError | PlayerLeftGameError | InvalidInputError
-union AddUserToTeamInstanceResult = AddUserToTeamInstanceResponse | TeamInstanceNotFoundError | UserNotFoundError | GameReadOnlyError | PlayerNotAddableError
+union AddUserToTeamInstanceResult = AddUserToTeamInstanceResponse | TeamInstanceNotFoundError | UserNotFoundError | GameReadOnlyError | PlayerNotAddableError | PlayerLeftGameError | InvalidInputError
-union AddUsersToTeamInstanceResult = AddUsersToTeamInstanceResponse | TeamInstanceNotFoundError | UserNotFoundError | GameReadOnlyError | PlayerNotAddableError
+union AddUsersToTeamInstanceResult = AddUsersToTeamInstanceResponse | TeamInstanceNotFoundError | UserNotFoundError | GameReadOnlyError | PlayerNotAddableError | PlayerLeftGameError | InvalidInputError
```

`G:game.graphqls`, `GamePlayerInput` (T11):
```diff
-  """An account. For now only your own id; any other returns InvalidInputError ACCOUNTS_NOT_SUPPORTED."""
+  """An account: you or someone else. Each account at most once in the whole game (InvalidInputError DUPLICATE_PLAYER); an unknown id returns UserNotFoundError; an account you cannot add returns PlayerNotAddableError. Accounts other than you are told they were added."""
   userId: ID
```

`G:game.graphqls`, `type Game`, after `scoreRecorded: Boolean!` (T12):
```diff
+  """Accounts that removed themselves from this recorded game, who cannot be added back. Empty unless the viewer is the owner or an editor."""
+  selfRemovedUsers: [User!]!
```

`G:schema.graphqls`, `logGame` (T11):
```diff
   Save a game that was already played, in one step. It is never listed in Discover.
-  It is final at once (COMPLETE), never upcoming or live,
-  nobody can join it, stats are self-reported, and nobody is notified. All or nothing: on any error nothing is saved.
+  It is final at once (COMPLETE), never upcoming or live, nobody can join it, and stats are self-reported.
+  Each account on it other than you is told with an AddedToGameNotification. All or nothing: on any error nothing is saved.
   At most 20 per hour (RateLimitedError).
```

`G:schema.graphqls`, each of `addGameParticipant`, `addGameParticipants`, `updateGameParticipant`, `updateGameParticipants`, `addUserToTeamInstance`, `addUsersToTeamInstance`, after its `PlayerNotAddableError` line (T9; the last sentence T10):
```diff
+  On a game whose result was entered after it was played: an account already on another side returns InvalidInputError
+  DUPLICATE_PLAYER, a third singles side or a doubles side over two (guests included) returns InvalidInputError
+  SIDE_SIZE, and accounts that removed themselves return PlayerLeftGameError. Each account added by someone else is
+  told with an AddedToGameNotification the first time it is added to that game.
```

`G:schema.graphqls`, `updateGameParticipants`, after its first line (T9):
```diff
+  Name each team at most once; a batch naming a team twice is refused as a bad request and nothing is saved.
```

`G:user.graphqls`, after `GameStartedNotification` (T10):
```diff
+"""Someone added you to a game that has already been played. Sent at most once per game."""
+type AddedToGameNotification implements Notification & Node {
+    id: ID!
+    isRead: Boolean!
+    createdDate: DateTime!
+    """Null if the game was deleted or you can no longer view it."""
+    game: Game
+    """Null if that account was deleted."""
+    addedBy: User
+}
```

## Client follow-up

W2a (design §10) starts after B2a-2c is merged and pulled. It may rely on:
- **Schema sync** after each PR that changes SDL (2b, 2c): `npm run schema:sync`, committed before `npm test`. 2a needs none.
- **After B2a-2b:**
  - `IndividualParticipant.participant` can be null. Today's client reads `node.participant.__typename` unguarded (`W:src/components/game/live/game-detail-client.tsx` `isParticipant`; `individual-participant-list.tsx`). So the sync PR must guard every reader and render "Former player". That render is W2a's, but the null guard is not optional once 2b is merged: a logger who removes themselves from a logged singles game produces the null.
  - `RemoveGameParticipant(s)Response.id(s)` on a singles self-removal is the side that stays.
  - **Moving a player between sides must be one `updateGameParticipants` batch, once 2c is merged.** Until then a one-batch move on a logged game is refused, as on `main`, so the client cannot offer it between 2b and 2c. Two separate saves take the player off first, which deletes their stats (and, if it is the caller, records a self-removal that their own re-add clears). The removal confirmation when the person has stats (requirements C3, W2a) is what warns the organizer on the two-call path.
- **After B2a-2c:**
  - `logGame` accepts `userId` of any account. `DUPLICATE_PLAYER` has a `field` path to the second place. `UserNotFoundError.userId` and `PlayerNotAddableError.userIds` name the people, for the copy "You can't add {name} to this game."
  - On the legacy add mutations, `InvalidInputError.field` is `userId` or `userIds` (no index): the client knows whom it was adding and who is already on the game, so it names them.
  - `SIDE_SIZE` now also means "doubles side full" (guests count).
  - `PlayerLeftGameError.userIds` → "{name} removed themselves from this game." per id; `selfRemovedUsers` labels them in the add-players search (P14).
  - `updateGameParticipants` must not name a team twice (BAD_REQUEST).
  - `AddedToGameNotification` arrives through the existing notification subscription, once per person per game; `game` may be null.
  - Tags exist server-side; the dismissible note (`viewerTag`) is B2b/W2b.

## Behaviour changes a user could notice (for the PR descriptions)

**B2a-2a**
- Removing a player or a side, or emptying a team with `userIds: null`, is checked for permission before anything waits. Someone without permission is answered at once, as before but without holding the game.
- Roster changes and stat saves on the same game now wait for each other for a moment instead of racing. A stats save for someone removed at the same moment is refused.
- **Fix to an existing hole:** a blocked account removed and re-listed in the same moment could skip the block check. On games with no league or group, it now reads the roster under the game lock. League and group games keep the window (see "Not in this pull request").

**B2a-2b**
- Removing yourself from a logged game deletes your stats for it, and the game remembers that you left (used by 2c).
- In singles, removing yourself keeps your side and its score as "Former player"; the organizer can still delete that side, score included.
- **Every viewer can tell, in singles, that the player removed themselves** (a "Former player" side), while an organizer's removal deletes the side. Requirement T4 and design ruling 10 chose this; nothing else in leaving shows the difference to non-managers.
- An organizer removing someone from a logged game deletes that person's stats for it.
- Moving a player between sides in two separate saves deletes their stats (the first save takes them off). In 2b that is the only move that works: a move in one batch is still refused on a logged game, as on `main` (`refuseOnRecordedTeams`: another account is refused outright, and the caller is still on the other team when the check runs). The rule that a one-batch move is not a leave is built and tested at the service, and becomes reachable in 2c, where one batch keeps the stats. The client's confirmation before removing someone with stats warns.

**B2a-2c**
- Organizers can put other people on a logged game, and `logGame` accepts friends. Each person added by someone else gets an "added you" notification **the first time** they are added to that game. The logger and people adding themselves get none. This narrows requirement C3, which says every add while editing notifies (owner question Q3).
- On a logged game, nobody can be on both sides, a singles game never gets a third side, no account add puts a doubles side over two people (guests count; adding a guest is capped in B2c), and someone who removed themselves can't be put back by anyone else (organizers see who left).
- The error for an organizer adding themselves to a second side or a third singles side changes from "can't be added" to "already in this game" / "too many players".
- A `updateGameParticipants` batch that names the same team twice is refused on every game; before, the last entry won.
- An organizer can add any account that has not blocked them and that they have not blocked, strangers and private accounts included, as on planned games. `logGame` answers "This account doesn't exist." for an unknown account and "can't be added" for a blocked one, and saves nothing.
- Moving a player between sides of a logged game in one `updateGameParticipants` batch now works: it keeps their stats and notifies nobody.
- The game's owner and editors see who removed themselves (`Game.selfRemovedUsers`); everyone else gets an empty list.
- Being added to a PUBLIC logged game puts it in the added person's game list and in their followers' activity feed, subject to their game-history setting, as being added to a planned game does. The person did not choose it; they can remove themselves.
- On a logged game, a roster or a new team that names an account id that does not exist answers "can't be added", as it did before other accounts were allowed.

## Not in this pull request

- **The score-FK cascades** (DC12): the separate small PR, merged before B2a-2b is cut.
- **Guest duplicates and guest admission** (DC1):
  - B2b checks a `guestId` repeated in one `logGame`.
  - B2c routes `addGuestToTeamInstance` / `addGuestParticipant` through admission under the game lock, with the guest duplicate rule, the singles third-side and doubles-cap refusals for guests, and `InvalidInputError` in their unions. **The guest add must take the standalone game lock (`lockStandaloneGames`) before the team lock, and count toward D12's cap.** Today it takes the parent and the team only (`GameParticipantServiceImpl.addGuestToTeamInstance`), so a guest add can race an account add past D12's cap read (db review 11). That adds no new hole, because guest adds on recorded doubles are uncapped until B2c anyway.
- **The "added you" note** (`Game.viewerTag`, `dismissGameTag`): B2b. Tags are written from 2c Task 10.
- **A third team side on a logged game** created by a manager on no side (B2a-1 "Not in this PR"): B2c's side editing.
- **A doubles side beyond its cap through `addGuestToTeamInstance`** (B2a-1 "Not in this PR"): B2c.
- **`recordGameResult`'s applySides, `GAME_RESULT_RECORDED`, invitations `WITHDRAWN`**: B3. It reuses `RecordedGamePlayers.left` and `added`, and admission already reads `isRecorded()` from the locked game (D4).
- **Feed placement by recording time**: B4.
- **Duplicates and side sizes on planned games** (D11, DC14): unchanged; a later change if wanted (design R5, R6).
- **Found, not fixed:**
  - On **planned** capped (doubles) games, `addUsersToTeamInstance` past the cap still writes nothing and answers success (F25). No tag or notification follows on planned games. The fix (a typed refusal) needs a union and client copy, so it is not done here.
  - On **league and group** games, admission's block check still reads a roster that a concurrent removal can change before the write (D4 "What stays open"). No single lock is shared by every remover there: the team row (member removal, RSVP), the game (roster replacement, which writes only join rows), and nothing (`refreshTeamInstanceFromTeam`) (F30). Closing it is a locking change across four service paths. These games are never recorded.
  - `game_result.forfeit_winner_team_instance_id` has no `ON DELETE` action (`V1:1620`), so deleting a forfeit winner's team, or a forfeited fixture, fails on that FK. It is league-only and needs a product decision (may a forfeit lose its winner?), so it belongs to neither this plan nor the score-FK PR (db review 12).
  - Found by the 2b whole-branch review:
    - `deleteStats` (`AbstractStatisticService.deleteStatistics`) takes no game lock. Deleting several stats rows of one game at the same moment as the removal hook can lock those rows in different orders, and PostgreSQL ends one with a deadlock error. Taking the game's share lock there belongs with the 2a lock follow-ups.
    - A vacated row still holds the leaver's id in `created_by` and `last_modified_by`. No API exposes them; an account-erasure feature should clear them.
    - `GameParticipantRemovedEvent.participantId` on a singles self-removal names a side that still exists; its description says to re-read the game.
  - Found by the 2c reviews:
    - `addGuestToTeamInstance` has no cap on logged games (B2c, above). Once guests put a doubles side over its cap, any roster write that leaves it over answers `SIDE_SIZE`, a swap included, although the side does not grow.
    - `selfRemovedUsers` treats any `game_member` row as an organizer. `game_member.role` has no CHECK and `GameOwnershipResolver`'s switch would ignore a new value without a compile error, so a new role must revisit both.
    - Probing `logGame` for whether an account exists or has blocked the caller costs no rate limit. `followUser` and `blockUser` already give the same answers for free, so nothing new is exposed.
    - One `logGame` call can notify at most 99 other accounts (50 players a side). Later roster adds on a team sport are not bounded, each person being told once per game (DC13 accepts this).
    - On a **planned** game, an account id that does not exist still fails late: a roster replacement answers an internal error, and a team creation reaches the `team_instance_members` user foreign key and answers a bad request. Logged games refuse it in admission (whole-branch review M1); planned games are unchanged here (D11).
    - `addUsersToTeamInstance` with an account id that does not exist answers an internal error on every game, as on `main`: the not-found error carries the whole id set and `GameParticipantController.mapTeamOrUserNotFound` casts it to one id. The single `addUserToTeamInstance` answers `UserNotFoundError` correctly.
  - Found by the 2a reviews, each a separate change:
    - A stats save over several games takes its game share locks in ascending id order, while `deleteSeason` reaches the same game rows in scan order through the FK action, so the two can deadlock (PostgreSQL ends one of them).
    - The `game_id` mappings on `TeamInstance` and `IndividualParticipant` lack `updatable = false`; the batch paths rely on a row's game never changing, which holds because nothing writes it.
    - The locked reads rely on each transaction having its own persistence context. That holds because GraphQL controllers run on `applicationTaskExecutor`; `spring.jpa.open-in-view: false` would make it explicit.
- **A way back for a player who left by mistake** (Q2).
- **Account deletion:** no account-deletion path exists in the application (db review, verified). The `playground_user` FK actions are reached only by hand-run SQL. With DC12's cascades, such a delete of a singles player removes their side and its score through `fk_individual_participant_user`. Whether a future deletion feature should vacate instead is that feature's decision.
- **`addGameEditor` / `transferGameOwnership` without consent or block check** (design R12): unchanged.
- **Database error detail in framework logs** (B2a-1 Q4): its own PR.
- **Live updates for link viewers** (B2a-1 Q1): unchanged.

## Risks and how the tests cover them

- **K1. Another account reaches a logged game before its protections** (C1).
  - 2a and 2b keep the interim refusal (Task 4 and Task 8 greps).
  - 2c makes accounts reachable only in Task 10, with tags and bounded notifications in the same commit, after Task 9's re-add refusal and side rules.
  - Tests: `ownerAddsAFriendToTheirTeam_…`, `taggedFriend_…_cannotBeReAdded`.
- **K2. Deadlock from the new lock orders.**
  - Standalone games are game-first everywhere (Task 2 InOrder tests, the `NOWAIT` probe).
  - A roster batch takes parents, then every game in id order, the delegate's own sequence (`updateTeamInstances_locksParentsThenAllGamesInIdOrder`), so a mixed-parent batch cannot cross a score-only batch or a stats save.
  - Group and league single paths are unchanged (`…groupGame_singleAdd_takesNoGameLock`, `removeGameParticipant_onAGroupGame_doesNotWaitOnTheGameLock`).
  - `deleteGame` plus a removal: `deleteGame_andAMemberRemoval_…_bothFinish`.
  - Stats saves take only a share lock (`twoStatsSaves_…_doNotWaitOnEachOther`) and never upgrade it (D6 Javadoc).
  - Waits stay bounded by `lock_timeout` 10 s.
- **K3. Stats survive a removal** (DB-I2).
  - The save after a removal: `statsSave_afterAConcurrentRosterRemovalCommits_isRefused_noRow` (T3).
  - The removal after a save that inserted under the share lock: `removal_waitsForAStatsSaveHoldingTheShareLock_thenDeletesTheRowItInserted` (T7).
  - The hook's per-sport map (T6); end-to-end deletions for basketball and tennis (T7).
- **K4. A move, an idempotent re-add, a capped no-op, an explicit-null roster or a malformed batch double-counts** (tags on the PK, wrong notifications).
  - D8 and D25 work on the game's state before and after the write; D8 is gated on "not omitted", so `userIds: null` is a leave; D12 treats a null request as an empty final roster; D12 only refuses; D24 refuses a team named twice.
  - Tests: `…moveBetweenTeams…` at unit and integration level; `ownerReAddsAFriendAlreadyOnThatTeam_noErrorNoSecondTag`; `recordedGame_callerRequestedButNotWritten_rejoinedNotCalled`; `addUsers_overTheDoublesCap_…`; Task 10's required mutation.
- **K5. A repeated tag, self-removal or notice reaches the database** (an ERROR path with DETAIL in the logs).
  - Persistable makes it fail loudly. The repository tests reach the database, flushing and clearing between saves, and assert the constraint name, plus one insert and no select.
  - The code never attempts it: D9 and D22 check existence under the lock, and D15 tags only accounts that joined.
- **K6. Oracles and the block check.**
  - An unauthorized caller learns nothing about blocks or self-removals and takes no lock: `unauthorizedCaller_targetingASelfRemovedAccount_forbidden_noLock_noLookup`, and on removals `…_unauthorized_…_noLock…` (T1).
  - `PlayerLeftGameError` reaches managers only, who see `selfRemovedUsers` anyway (`selfRemovedUsers_…_playerAndLinkViewerSeeNothing`).
  - The interim refusal stays before the block query until Task 10.
  - The block check uses rosters read under the lock on standalone games (`blockCheck_rosterChangedBeforeTheLock_usesTheLockedRoster`). The league/group remainder is stated in D4, with its true reason (F30).
  - Removals re-check permission on roles read after the lock (`resolve_afterRolesChangeInTheDatabase_returnsTheCurrentOwner`).
- **K7. A vacated row breaks a reader.**
  - The SDL field is nullable (Task 7).
  - Cerbos self rules deny on a vacated row (D20 guards).
  - The stats participation check ignores it (`leaver_cannotSaveStatsAnymore`, guard).
  - `countByGame_Id` counts it for `SIDE_SIZE` (Task 9 mutation).
  - The web client must guard the null (Client follow-up).
- **K8. The share lock reaches games the caller cannot read** (D6, accepted): it is held only until the read check refuses in the same transaction, and while held it makes every taker of that game's lock wait (roster writes, score updates, `updateGame`, lifecycle changes, `deleteGame`, league result writes), briefly. The other direction is new too: a stats save on a standalone game now waits for those writers and can hit the 10 s lock timeout, answered as a generic internal error like every other game-lock waiter (Task 3 review, findings 4 and 5).
- **K9. Notification spam on logged games** (DC13). At most one `ADDED_TO_GAME` per person per game (D22; `ownerRemovesTheFriend_thenAddsThemBack_tagAgain_noSecondNotification`); the person never has to act. `logGame` keeps its hourly limit. Tag rows have no notification, so re-tagging is invisible until B2b's note, which shows one note per game.

## Review response

Two reviews of this plan ran before any code (`plan-B2a-2-adversarial-review.md`, `plan-B2a-2-db-review.md`, same folder), then a re-check of the revision by both (adv 17–19, db 9–12). Each finding was checked against the code before it was taken. Every finding is accepted except adv 18, whose fix was checked and does not close the gap; it is kept open with the true reason. Where the fix differs from the reviewer's, the row says how and why. Overlapping findings are settled once (marked "same as").

| Finding | Disposition | Where now |
|---|---|---|
| Adv 1 (Blocker): scored singles/doubles sides cannot be deleted; score FKs have no ON DELETE | Accepted (verified `V1:868-869, 931-932`). **Fixed in a separate PR, not in Task 1**, as the coordinator ruled: it is a pre-existing schema bug that also breaks `deleteGame` on scored tennis and pickleball games. The reviewer's schema tests belong to that PR. | DC12, F24; Spec "Base requirement"; Task 5 Step 0 check (moved from Task 1 in round two: 2a needs no cascade); T7 `owner_deletesTheFormerPlayerSide_…` and T10 `formerPlayerSide_…` kept; "Not in this PR" (FK PR; corrected account-deletion line) |
| Adv 2: lock-wait tests wait for a fragment the ordered finder never emits | Accepted (verified F21). Form (a) plus pinning: one game → `findWithLockById`, several → ordered; fragments are constants asserted against the rendered SQL | D5 (one-id rule, `GameLockSql`); T2 `GameRepositoryLockSqlTest` tests; every waiter names its constant |
| Adv 3: tags, notifications and `rejoined` come from the request, not the write | Accepted (verified F25) | D25; D15, D21; D12 doubles cap; T7 `…callerRequestedButNotWritten…`; T9 `addUsers_overTheDoublesCap_…`, `recordedDoubles_…`; T10 `ownerReAddsAFriendAlreadyOnThatTeam_…`, `recordedGame_requestedButNotWritten_notAdded`; "Not in this PR" (planned-game silent no-op) |
| Adv 4: the same team twice in one batch | Accepted. Refused as a top-level BAD_REQUEST (`IllegalArgumentException`, fixed message, the `createTeamInstances` batch idiom), at the top of `updateTeamInstances` before the score-only shortcut, on every game. The reviewer said "before authorization", which this matches. **No bypass of B0's block check today** (F26: the union of every request is checked, and the delegate writes a subset), so it ships in 2c with D12, not in 2a. | D24; T9 `updateTeamInstances_sameTeamTwice_…` (unit, controller, integration); Behaviour changes 2c; SDL `updateGameParticipants` doc |
| Adv 5: mixed-parent roster batches can deadlock | Accepted (verified F5, `GameWriteGate` Javadoc). Taken in db 2's form, but **unconditionally** (one code path; for an all-standalone batch `lockParentsOf` locks nothing). The result is one global order. | D4 roster batch; DC5; T2 `updateTeamInstances_locksParentsThenAllGamesInIdOrder`; `findWithLockById` Javadoc; K2 |
| Adv 6: the block check uses the pre-lock roster | Accepted (verified F2). On standalone games, one re-read of the target teams under the lock (planned and recorded alike). What stays open on league and group games is stated with the reason. | D4; T2 `blockCheck_rosterChangedBeforeTheLock_usesTheLockedRoster` and its mutation; "Not in this PR" (found, not fixed); 2a PR text (fix to a hole); K6 |
| Adv 7: removal paths lock before authorizing (plan-B0 D12) | Accepted and **built**, not recorded as a risk: scalar read → authorize → lock → load → re-check. Cost recorded. | D23; Task 1 (new); deferrals table (plan-B0 D12); K6 |
| Adv 8: "recorded" decided before the lock | Accepted | D4 "Recorded is read from the locked game"; T2 `recordedBranch_readsIsRecordedFromTheLockedGame` |
| Adv 9: doubles sides can exceed two in 2c | Accepted: step 5 `SIDE_SIZE` on recorded capped sides, guests included | D12, DC14; T9 doubles tests; Review Focus 7; SDL add docs |
| Adv 10: notification spam not bounded on legacy paths | Accepted, second form: at most one per (game, account), kept after the tag is deleted. **R4 does not cover it** (its hourly limit is `logGame` only). | DC13, D22 (`game_add_notice`), D15; T10 tests and second mutation; Review Focus 6; K9 |
| Adv 11: a move in two calls deletes stats | Accepted as behaviour (kept, as ruled): stated, with the client contract, and pinned by a test | Behaviour changes 2b; Client follow-up; T7 `ownerMovesThemselvesInTwoCalls_…`; Review Focus 2 |
| Adv 12: two race tests prove less than their names | Accepted. The removal-side test now inserts inside the held share-locked transaction. The hand-written-DELETE test moves to Task 3, where it is a real RED, renamed. | T3 `statsSave_afterAConcurrentRosterRemovalCommits_isRefused_noRow`; T7 `removal_waitsForAStatsSaveHoldingTheShareLock_thenDeletesTheRowItInserted`; K3 |
| Adv 13: a Task 6 test the interim refusal makes impossible | Accepted, first form; the same split is applied to the new full-doubles replacement test | T9 `…swapTwoPlayersBetweenTeams_noInvalidInput`, `recordedDoubles_fullSideReplacedByTwoOthers_noSideSize` (guards); T10 `…_isDelegated` for both |
| Adv 14: unlabelled guards; redundant tag test | Accepted: every listed test is labelled `// guard`; `repeatedTagInsert_failsOnTheKey` is deleted | T2, T3, T7, T9 test lists; T10 |
| Adv 15: behaviours with no test | Accepted, all six: (1) batch removals; (2) Q1 organizer cases; (3) `PlayerLeftGameError` through update(s)/create(s); (4) `logGame` tags with `tagged_by`; (5) `addedBy` = editor; (6) unauthorized removal unchanged | (1)(2) T7 `removeUsersFromTeamInstance_…`, `deleteTeamInstances_…`, `owner_leavesThemselvesOut…`, `owner_deletesTheirOwnTeam_recorded`; (3) T9 `updateTeamInstance_rosterWithASelfRemovedAccount_…`, `createTeamInstances_withASelfRemovedAccount_…`, `…editorRosterReplacementWithThem_…`; (4) T11 `logGame_withTwoFriends_oneTagEach_…`; (5) T10 `editorAddsAFriend_…`; (6) T1 guards and `…_unauthorized_…` tests |
| Adv 16: "Former player" shows every viewer a self-removal | Accepted | Behaviour changes 2b; Task 8 PR description |
| Db 1 (Major): tags/notification/`rejoined` from the request | Same as adv 3. Its list of capped formats is wrong (only the two DOUBLES formats have a `maxTeamSize`, F25), but the finding holds. Its test becomes a `SIDE_SIZE` assertion, because step 5 now refuses before the delegate. Its required mutation ("pass `added` the requested ids") is adopted and caught by the re-add and move tests. | as adv 3; T10 required mutation |
| Db 2: admission's standalone-only batch lock inverts the order | Same as adv 5 (taken unconditionally) | as adv 5 |
| Db 3: removal waiters use the wrong fragment | Same as adv 2. Removal single-id paths use the single finder, so `SINGLE_GAME` stays right; batches use the ordered fragment; `deleteGame` + removal wait on two `SINGLE_GAME` waiters | as adv 2 |
| Db 4: Persistable tests pass for the wrong reason | Accepted: `saveAndFlush` + `clear` + constraint name; the read is dropped; insert-count tests added | T5 `save_sameKeyTwice_…`, `save_new…_issuesOneInsertAndNoSelect`; T10 `GameAddNoticeRepositoryTest`; K5 |
| Db 5: block check from the pre-lock roster | Same as adv 6. One `findRosterRowsByIdIn` re-read for every standalone game, rather than D12's per-game read on recorded games: one query shape, available from 2a | as adv 6 |
| Db 6: "recorded" from the unlocked row | Same as adv 8 | as adv 8 |
| Db 7: placement of D8's `before`; cost on score-only writes | Accepted | D8; T7 `updateTeamInstances_removeThenAddSameAccountInOneBatch_leftNotCalled`, `updateTeamInstance_scoreOnly_onARecordedGame_readsNothing`, third required mutation |
| Db 8: nothing may upgrade a share-locked game | Accepted: the sentence is in the `shareLockGames` Javadoc. The optional unit guard is not added, because `AbstractStatisticService` has no `GameRepository` to observe (F7); a lock upgrade would need a new dependency, which review of that change would see. | D6; K2 |
| **Second round (re-check of the revision)** | | |
| Adv 17 (Major): `userIds: null` empties a team but skips the leave branch | Accepted (verified F28: the service clears on null, `kindsOf` uses `!isOmitted()`). D8 is gated on "not omitted". Checking the other absent-vs-null places found one more slip: **D12 ignored a null request in a batch**, so a move with `[{A, null}, {B, [X]}]` would be refused as a duplicate. Fixed. The score-only shortcut, D24 and D25 are correct on `isPresent()` (a null adds nobody) and now say so. | D8, D12, D25 "Absent versus null", D4 single paths; T2 guard `updateTeamInstance_userIdsExplicitNull_isDelegatedWithoutAdmission`; T7 `updateTeamInstance_userIdsExplicitNull_…`, `updateTeamInstances_oneRequestExplicitNull_…`, `owner_clearsTheirTeamWithUserIdsNull_…`, first required mutation; T9 `updateTeamInstances_callerMovesWithANullOnTheOldTeam_isNotADuplicate`; K4 |
| Adv 18: the league/group block-check gap can be closed | **Kept open, with the true reason.** The reviewer's premise holds: admission could take the service's own sequence early without a new order. But that does not make the re-read stable, because the removers on these games share no lock (F30, verified): member removal and RSVP take the team row; roster replacement (`updateTeamInstance(s)`, including `userIds: null`) takes the game and writes only `team_instance_members` rows, which do not conflict with a team-row lock (`TeamInstance` has no `@Version`); `refreshTeamInstanceFromTeam` takes nothing. Closing it means new locks in four service paths (or RSVP taking the game, against DB-I3), not the service's sequence moved earlier. The old "inverts the RSVP order" reason is replaced. | D4 "What stays open"; F30; "Not in this PR" (found, not fixed); K6; 2a behaviour changes and PR text |
| Adv 19: "once per game, ever" narrows C3 | Accepted | Q3; Behaviour changes 2c; Task 13 PR description |
| Db 9 (Major): the single-fragment render test can never pass | Accepted (verified F27: the log has `?`, `pg_stat_activity` has `$1`). The test asserts the logged form, with `doesNotContain` both ways. | D5 "Test constants"; T2 `GameRepositoryLockSqlTest` tests |
| Db 10: the second permission check reuses roles loaded before the lock | Accepted in the stronger form, as ruled: `GameOwnershipResolver.resolve` reads a scalar role projection, so the second check is on current data | D23 "Roles are read again"; F29; T1 `GameOwnershipResolverTest` and second required mutation; file map |
| Db 11: the doubles cap is not serialized against guest adds | Accepted | "Not in this PR", B2c guest line |
| Db 12: `game_result.forfeit_winner_team_instance_id` has no ON DELETE | Accepted as found-not-fixed: league-only, needs a product decision, and is outside both this plan and the score-FK PR | "Not in this PR" (found, not fixed) |

## Self-review notes

**Design §10 B2a-2 row → where.**

| Design item | Task / decision |
|---|---|
| V1 `game_tag`, `game_self_removal` | T5, D2 |
| `individual_participant.vacated_at` + identity CHECK | T5, D2 |
| `UserRosterCommands` step 5: duplicates (accounts) | T9, D12 |
| step 5: duplicates (guests) | DC1 → B2b / B2c |
| step 5: singles third-side refusal (`SIDE_SIZE`) | T9, D12 |
| step 5: doubles cap (not in the design; R5 departure) | T9, D12, DC14 |
| step 6: self-removal refusal (`PlayerLeftGameError`) | T9, D13 |
| step 8: tags and `ADDED_TO_GAME` | T10, D15, D18, D22 (once per game), D25 (from the write) |
| steps after authorization | T2 (D4), T9 tests `unauthorizedCaller_…`, `recordedRules_readUnderTheLock` |
| standalone game lock | T2, D4 |
| removal paths lock before load (DB-N5) | T2, D5 |
| removal paths authorize before lock (plan-B0 D12) | T1, D23 |
| statistic hook on removal | T6 (D7), T7 (D19 `left`) |
| `FOR SHARE` stats lock and lock-order note | T3, D6; Javadoc in T2 and T3 |
| `GameTag` / `GameSelfRemoval` as `Persistable` inserts (DB-N7) | T5, D3 |
| singles vacate, `participant` nullable | T7, D10 |
| `selfRemovedUsers` | T12, D17 |
| `PlayerLeftGameError` | T9, D13 |
| `AddedToGameNotification` | T10, D18 |
| `logGame` accepts other accounts | T11, D16; DC2 |
| §6 "events … `AddedToGameNotificationEvent(gameId, actorId, recipientIds)`" | T10 |
| §6 module rows (core, statistic, notification) | file map |
| §7.1 "Add a self-removed account back", "Remove oneself", "See `selfRemovedUsers`" | T9, T7, T12 |

**Design §9 B2a-2 tests → where:**
- tagged person notified once, logger never: T10 `ownerAddsAFriend…`, T11 `logGame_withAFriend…`;
- tagged player can leave in COMPLETE, save own stats, cannot join, cannot be re-added, with all ids: T10 `taggedFriend_…`, T9 `playerLeftGame_listsEverySelfRemovedId_ascending`;
- manager re-adds themselves: T9, T7;
- stats gone after self and manager removal: T7;
- stats save racing a removal, both directions: T3 and T7;
- singles self-removal keeps side and score, `participant: null`: T7;
- doubles/team removal keeps the side: T7 `loggerLeavesTheirTeam_…`;
- manager re-adding themselves to singles with a vacated side → `SIDE_SIZE`: T9;
- repeated `game_tag` insert fails on the key: T5 (reaching the database);
- removal paths lock the game first: T2;
- same guest id on both sides: DC1 → B2b/B2c;
- singles score refused for a non-manager: DC10, guard in T7 GREEN;
- group/league roster paths take no game lock, `deleteGame` and RSVP withdraw: T2.

**Deferrals collected from earlier plans → disposition.**

| From | Item | Disposition |
|---|---|---|
| B2a-1 DC6 / D6 | logGame account adds through admission | D16 / DC2: shared pieces (`added`, block query), not the per-row path |
| B2a-1 DC8 | `LogGameResult` + `UserNotFoundError \| PlayerNotAddableError` | T11 |
| B2a-1 DC9 / D10 | interim refusals on recorded games | caller: T9 (DC7); others: T10; `logGame`: T11 |
| B2a-1 D10 note | concurrent self-adds unlocked | T2 (D4) |
| B2a-1 "Not in this PR" | accounts, tags, notification, self-removal records, stats deletion, Former player, `FOR SHARE` | T3, T5–T12 |
| B2a-1 "Not in this PR" | third team side; doubles cap via guest add | passed to B2c (both need B2c's side and guest editing); the doubles cap for **accounts** is T9 |
| B2a-1 Q2 | a self-removed player keeps a working link | noted under "Owner defaults not reopened"; no change |
| plan-B0 D2 | `lockStandalone` between authorize and admit; steps 5, 6, 8; parent lock placement | T2 (D4), T9, T10; parent lock: DC5 |
| plan-B0 D5 | guests through admission for `DUPLICATE_PLAYER` | B2c (DC1): no guest-id input exists before |
| plan-B0 D12 | removal paths restructured, and authorizing before their locks | T1 (D23), T2 (D5) |
| plan-B0 K6 | roster diff read unlocked | T2: the block check reads under the lock on standalone games; T9 (steps 5 and 6) reads under the lock. League and group games remain, with the true reason in D4 (F30) |
| plan-B0 §9 | unauthorized caller targeting a self-removed account → same FORBIDDEN | T9 |
| design-db-review DB-I2, DB-N4, DB-N5, DB-N7 | stats race; vacated rows count; lock before load; Persistable | T3/T7; T9; T2; T5 |
| design-adversarial C1, N1, N4 | protections before accounts; authorize first; no third side | D1 split; T1/T2/T9 order tests; T9 |
| design §12 R4, R5 | tag spam bound; roster replacement ignores the cap | DC13/D22; DC14/D12 (recorded only) |

**Task order (no forward dependencies).**
- T1 uses existing projections only.
- T2 uses B2a-1's `standaloneGameIds` and runs after T1's pre-check.
- T3 uses T2's `GameLockSql` and Javadoc.
- T5 needs nothing new. T6 needs nothing but core's `SportType`. T7 uses T2, T5, T6.
- T9 uses T2 and T7. T10 uses T7 (`joined`) and T9. T11 uses T10 (`added`, the `player` helper). T12 uses T5 and T7's component.
- No task calls a method a later task defines.

**Schema diff matches the tasks:**
- 2a: none.
- 2b: `participant` nullable and four remove docs (T7).
- 2c: `PlayerLeftGameError`, six unions, the add docs' first sentence and the `updateGameParticipants` batch line (T9); `AddedToGameNotification` and the add docs' last sentence (T10); `LogGameResult`, `GamePlayerInput.userId`, `logGame` doc (T11); `selfRemovedUsers` (T12).
- `game_add_notice` is DDL only (T10).

**Sizes (changed lines with tests, estimates):**

| PR | Tasks | Total |
|---|---|---|
| 2a | T1 460, T2 760, T3 230 | ≈ 1,450 |
| 2b | T5 580, T6 300, T7 1,210 | ≈ 2,090 |
| 2c | T9 1,120, T10 990, T11 460, T12 260 | ≈ 2,830 |

Total ≈ 6,370. 2c sits about 30 lines over the 2,800 line. Moving T12 (`selfRemovedUsers`) out would leave `PlayerLeftGameError` without the organizer view P14 pairs it with, so it stays. 2a can start from `main` now; 2b waits for the score-FK PR.

**Unverified in the code:**
- that the score-FK fix PR has merged before 2b (Task 5 Step 0 checks; the plan stops otherwise);
- that the existing 2a lock tests' fixtures enter no tennis or pickleball score before deleting a side (D5 "Test data"; an implementer who finds one switches it to basketball);
- that a roster-only change of a `TeamInstance` issues no `UPDATE team_instance` (expected: no `@Version`, and a collection change does not dirty the owner); it is part of D4's reason for leaving league and group games open;
- the exact class holding B2a-1's `standaloneGameIds` test (Task 3 Step 2 says how to find it);
- the web client's reducer behaviour on `GameParticipantRemovedEvent` after a vacate (it resyncs on any event as far as read; W2a confirms).

**Rulings:** DC1–DC14, D1–D25. **Questions for the owner:** Q1–Q3.
