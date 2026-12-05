# 0109 Backend B2a-1: Log a Game You Played (the logger and guests) — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A signed-in user saves a game that already happened in one call (`logGame`): final at once, dated the day it was played (time optional), with the logger and guests on two sides, a score or "no score", self-reported stats, closed to joining and to other account holders, guarded against every existing mutation that would break those rules; and "Anyone with the link" means an unguessable link (design D-L13 option B, decided 2026-12-04).

**Split ruling (D1): two pull requests, in this order.**
- **B2a-1a "Log a game you played: private logs with the logger and guests"** (Tasks 1–9). Everything in the design's B2a-1 row except option B and the Discover exclusion. A logged game can only be PRIVATE, so only its owner and editors can open it, by id or anywhere else.
- **B2a-1b "Logged games: out of Discover, and Anyone with the link"** (Tasks 10–15). The share token, the read rule on every read path, `game(id, token)`, the list and feed grants, stats by token, the Discover exclusion, and only then PUBLIC logged games.
- Reason: measured against the file map after the plan reviews, 1a is about 2,600 changed lines with tests and 1b about 2,050; one PR would be about 4,650. 1a cannot shrink further: the guards on existing mutations (Tasks 5–7) must ship with the first PR that creates recorded games (design ruling 1), and the feed clause (Task 8) is about 150 lines. The split point is a task boundary (Task 9 is 1a's ready gate). No intermediate `main` lets a stranger open a logged game by guessing its id (1a has no PUBLIC logged game, enforced by a CHECK), and none lets anyone put another account holder on one (both PRs refuse every account but the caller's; that is B2a-2). Both reviews checked these two claims and found them to hold.

**Architecture:**
- **Representation (Task 1).** A logged game is a `game` row inserted in `COMPLETE` with `origin = 'LOGGED'` and a recording (`result_recorded_at`, `result_recorded_by_id`, `record_request_id`); "recorded" means `result_recorded_at IS NOT NULL`. CHECKs pin the invariants (complete, self-report, standalone, PRIVATE in 1a).
- **Logging (Tasks 2–4).** `GameRecordingServiceImpl.logGame` in one transaction: authorize `game:create` → replay → validate → rate limit → `saveAndFlush` the game → owner, metadata, sides, guests, scores. It writes the sides with repositories directly: the caller is the owner of the game it just created, so no per-row Cerbos check could refuse.
- **Guards (Tasks 5–8).** Cerbos self-join rules gain `game_recorded == false` and `viewerCan.join` is false on recorded games; `UserRosterCommands` refuses every account other than the caller on recorded games, and a caller adding themselves to a second side or a third singles side; finalize, `updateGame` and singles score writes get recorded-game rules; a score update flips `score_recorded` under the game lock; the feed drops games recorded by someone in a block with the viewer.
- **The link (Tasks 10–14).** `game.share_token` (128 bits). The `game` read rules for `user` and `anonymous` gain `game_origin != "LOGGED" || link_access == true`. `link_access` is a resource attribute only the server sets: true after a constant-time token compare in `game(id, token)`, a granted id set in stats-by-token and in the second step of a person's game list, `FALSE` everywhere else. The feed runs no Cerbos plan; its own SQL already decides. Switching a logged game from PUBLIC to PRIVATE replaces its token, so links already handed out stop working for good (D27, Q3).

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring GraphQL, Spring Modulith, Spring Data JPA / Hibernate 7, PostgreSQL 18 + PostGIS, Cerbos 0.50, JUnit 5 + Mockito + AssertJ, Testcontainers.

**Spec:**
- `.claudedoc/0109-log-played-game/design.md` (this folder): §1, §2 F1–F28, D-L1–D-L7 (the parts marked B2a-1), D-L11, D-L12, D-L13 option B, §4 blocks marked B2a-1 and option B, §5 lines marked B2a-1 and option B, §6 "logGame", "Recorded-game guards", "Until B2a-2…", "Logging", §7.2, §9 B2a-1 and option B, §10 B2a-1 row, §15.
- `design-db-review.md`, `design-adversarial-review.md` (same folder); `plan-B1.md` and `plan-B0.md` for conventions; `plan-B1-db-review.md` and `plan-B1-adversarial-review.md` for what reviewers attack.
- Requirements: `W:.claudedoc/0109-log-played-game/requirements.md` (§2, §4, §5, §6, §14, §16, §20 Q7).
- Every location below was read at `57e35600` (comment sweep #191–#194 merged). The second sweep (`.graphqls` `#` lines, Cerbos and SQL comments) merges before Task 1: merge `main` into the branch first, then locate code by class and member name; line numbers may shift by the removed comment lines.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, all in the worktree. `W:` = `/home/kevinlee/workspace/playground/playground-web-client/`.

## Global Constraints

- **Worktree and branch.** `/home/kevinlee/workspace/playground/playground-backend-b2a1`, branch `feat/0109-b2a1-log-game`. B2a-1b continues on a second branch cut from `main` after B2a-1a merges (`feat/0109-b2a1b-share-link`, same worktree after `git switch -c`). Logs go in `/home/kevinlee/workspace/playground/playground-backend-b2a1/.superpowers/sdd/plan-B2a-1/` (the folder exists). Diff bases: the merge-base with `main` recorded in Task 1 Step 0 (1a) and in Task 10 Step 0 (1b).
- **Working directory.** Every command starts with `cd /home/kevinlee/workspace/playground/playground-backend-b2a1 &&` and uses absolute paths for logs. A subagent's shell starts in another repository and resets between calls.
- **TDD.** Each task writes its failing tests first and records the RED run. A test that passes before the change is a *guard*, labelled `// guard`, and its passing run is recorded.
- **Mutation check.** Every non-guard test names the production break it must catch (`catches:`). Each task names one **required mutation**: the reviewer applies it by hand, runs the named test under the lock, sees it fail, and reverts. Never committed.
- **Editing.** Source edits use the Edit and Write tools only. No `sed -i`, heredocs, scripts or shell redirection into source files (redirection into the log folder and the EXPLAIN scratch folder is fine). Never `git stash`.
- **One backend test run at a time.** Every Gradle test command runs under `flock <LOCK>`, where `<LOCK>` is **the shared lock the controller names in each dispatch** (it changes when the machine restarts; never guess it). Compile (`./gradlew compileJava compileTestJava`) and `spotlessApply` / `spotlessCheck` take no lock. Pipe output to `| tee /home/kevinlee/workspace/playground/playground-backend-b2a1/.superpowers/sdd/plan-B2a-1/<name>.log` and read the log; never re-run to grep. Testcontainers `initializationError` means Docker Desktop is down: `docker.exe desktop start`, then re-run once. A burst of Cerbos `Connection refused` right after a restart is environmental: re-run once.
- **Full suite before every commit** (about 4,580 tests, rule of this repository): `flock <LOCK> ./gradlew test` with the log `<task>-all.log`, after the task's targeted GREEN run. A failure goes back to the task; then one more full run.
- **Git.** `./gradlew spotlessApply` before each commit, including its changes to the task's own files. Stage explicit paths, never `.claudedoc/` or `.superpowers/`. One commit per task: `git add <paths> && git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`. A denied `git add` or `git commit` is reported, not worked around.
- **Schema.** Edit `V1:` in place; no new Flyway file (no deployed database). The integration tests load V1 from scratch.
- **Cerbos validation** (Tasks 5 and 11):
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b2a1 && docker run --rm -v /home/kevinlee/workspace/playground/playground-backend-b2a1/cerbos/policies:/policies ghcr.io/cerbos/cerbos:0.50.0 compile /policies > <LOG> 2>&1; echo "exit=$?" >> <LOG>
  ```
  A run counts only if the log names every suite the step lists, reports a non-zero number of tests, and ends `exit=0` (GREEN) or `exit=4` with the step's named failing cases (RED).
- **Repository names.** Derived query names put `_` at every step into a related object and nowhere else (`RepositoryQueryNamingConventionsTest`, in every run that adds a repository method). The derived queries on `Game` this plan adds read only plain columns (`resultRecordedById`, `recordRequestId`, `origin`, `resultRecordedAt`), so they have no `_`; `IndividualParticipantRepository.countByGame_Id` steps into the `game` relation, so it has one. `@Query` methods are not derived queries.
- **Module edges unchanged.** Everything new in core lives in `core.domain`, `core.repository`, `core.service`, `core.service.impl`, `core.controller`; statistic already may use `core :: service`, `core :: security`, `core :: controller.dto` (`J:statistic/package-info.java`). No `package-info.java` change; `ModularityTests` runs in each full suite.
- **Errors (graphql-best-practice).** New mutations return result unions. Shape rules (lengths, counts, UUID format) are Bean Validation on the input DTOs with `@Valid` on the controller argument (top-level BAD_REQUEST). Rules that need state or the clock are `InvalidInputError { field, code }` with a zero-based path such as `sides[1].players[0].userId`. Legacy mutations keep their unions except where §"GraphQL schema diff" adds a member.
- **Privacy and logging.** One new application log line in the whole of B2a-1: `log.info("Game {} logged", game.getId())`, as `createGame` logs `"Game {} created"`. No application log line, error message or error extension names a share token, a request id, a guest name, a caption, a time zone, a URL, a header value or an id read from input. A wrong token is answered exactly like a missing one. The rate-limit refusal logs nothing. **Framework logging is outside this rule, and the plan keeps user input away from it:** Hibernate 7.4.15 logs every JDBC exception it converts at WARN through `SQLExceptionLogging.ERROR_LOG` (`SqlExceptionHelper.logExceptions`: error code, SQL state, then `SQLException.getMessage()`, verified in the jar), and pgjdbc's message carries the server's DETAIL (the key values, or "Failing row contains (…)") because `logServerErrorDetail` is on by default; `GraphQLExceptionAdvice.handleDataIntegrityViolationException` also logs the exception at ERROR. So every input rule that a CHECK also enforces is checked in Java first (D4, D5), making a CHECK violation from input a bug, not a path. The one expected violation is D8's duplicate request: its WARN line shows the recorder id and the request id (both the caller's own). Turning the DETAIL off for the whole application is Q4.
- **Comments.** Add none unless on the keep-list in `.claude/agents/comment-sicko.md` (GraphQL descriptions; Javadoc that states a contract other modules call). Keep existing ones true: the lock-order Javadoc on `GameRepository.findWithLockById` changes in Task 7 because its "known exceptions" list changes.
- **Backend `CLAUDE.md`.** `@Autowired` constructors (with a package-private constructor taking `Clock` where time matters, as `UserIcalTokenServiceImpl` does); no wildcard imports or inline fully qualified names; unit tests use `MockitoAnnotations.openMocks(this)`, manual constructor injection, `@Nested`, AssertJ; controller tests extend `AbstractGraphQlTest`; integration tests extend `AbstractIntegrationTest` and create data through mutations, with `JdbcTemplate` only for a state the API cannot reach (a hand-built bad row, a held transaction, a missing preferences row).
- **PR descriptions** never link `.claudedoc` files and end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Nothing is deployed: "deployed" means merged to `main` and pulled locally.

## Review Focus

1. **A date-only log for "today" sent just after local midnight from a zone far ahead of UTC** (`Pacific/Kiritimati`, UTC+14, at 00:30 local, which is 10:30 the previous day in UTC). Expected: accepted; `startDay` is the local date; `start_date` is local midnight, 14 h before UTC midnight, inside the CHECK's window. Tests: `dateOnly_todayInKiritimati_justAfterLocalMidnight_isAccepted` (Task 2) and `logGame_dateOnly_kiritimati_rowPassesTheCheck` (Task 3).
2. **A timed log whose `at` is a few seconds ahead of the server clock** (phone clock skew). Expected: accepted up to 60 s ahead; `TIME_IN_FUTURE` at 61 s. Tests: `at_60sAheadOfServer_isAccepted`, `at_61sAheadOfServer_isTimeInFuture` (Task 2).
3. **A retry of a lost response after the caller has since reached the hourly limit.** Expected: the retry returns the saved game, never `RateLimitedError`. Test: `replay_afterTheHourlyLimitIsReached_returnsTheSavedGame` (Task 4).
4. **A singles log where the logger "didn't play" and both sides are guests.** Expected: saved; the logger owns it but is on no side; it is in their `organizedByMe` list and not in their `games(userId: me)` list; stats cannot target guests; `viewerCan.join` is false for them, and adding themselves as a third singles side is refused (requirements S5, §5.1). Tests: `logGame_singles_twoGuests_loggerNotOnASide` (Task 3), `viewerCanJoin_isFalse_forAnOwnerAndAnEditorNotOnASide` and `owner_addsThemselvesAsAThirdSinglesSide_playerNotAddable` (Task 5).
5. **An owner or player who opens a logged game with a stale or mistyped token in the link.** Expected: they still see the game (membership reads it, the token is simply unused); a stranger with the same link gets the PRIVATE-game answer. Test: `member_withAWrongToken_stillReadsTheGame` (Task 11).

---

## Findings (what the code does today)

| # | Path | Today | Evidence (class.member, `57e35600`) |
|---|---|---|---|
| R1 | `game` table | No `origin`, recording, `start_day`, `score_recorded` or `share_token`; no CHECK on `game_status`, `visibility` or `stat_entry_mode` (all `TEXT`). `league_id`, `group_id`, `source_series_id` are added later by `ALTER TABLE` | `V1:` `CREATE TABLE game` (`:102-119`) and the "Alterations" block (`:1713-1722`) |
| R2 | `Game` entity | `@DynamicUpdate`; defaults initialised in fields (`gameStatus = SCHEDULED`, `visibility = PUBLIC`, `statEntryMode = OPEN`) because Hibernate inserts every column | `J:core/domain/Game.java` (`:36-79`) |
| R3 | `createGame` | `game:create` check, save, OWNER `game_member`, metadata; logs `"Game {} created"`. IAE from metadata → `InvalidSportConfigError` in the controller, which maps **every** IAE that way | `GameServiceImpl.createGame` (`:360-401`); `GameController.createGame` (`:193-203`) |
| R4 | FSM | `COMPLETE` accepts `FINALIZE`, `CONFIRM_RESULT`, `FORFEIT`; `START`, `FINISH`, `CANCEL`, `UNFINALIZE` throw `InvalidGameStatusTransitionException` | `J:common/shared/GameStatus.java` |
| R5 | Finalize | `finalizeGameResults` locks the game, checks `update`, applies `FINALIZE`; nothing about how the game began. `viewerCan.finalizeResults` = `update` ∧ `COMPLETE` | `GameLifecycleServiceImpl.finalizeGameResults` (`:130-145`); `GameCapabilityServiceImpl.toCapabilities` (`:350`) |
| R6 | `updateGame` | Locks, reads, checks `update`, then applies `startDate`, location, metadata, `visibility`, `statEntryMode`, `description` unconditionally. `UpdateGameInput` has no `endDate`; `description` has no length limit. Controller maps IAE → `InvalidSportConfigError`, `IllegalStateException` → `InvalidDateRangeError` | `GameServiceImpl.updateGame` (`:403-453`); `GameController.updateGame` (`:205-221`); `G:game.graphqls` `UpdateGameInput` (`:1061-1082`) |
| R7 | Score writes | Team paths lock the game first (`updateTeamInstance`: `findWithLockById`, `:391-393`; `updateTeamInstances`: `findWithLockByIdInOrderByIdAsc`, `:446`). Singles paths (`updateIndividualParticipant(s)`, `:580-680`) read the game unlocked through `findWithGameById(In)`. `validateStatEntryModeForScoreUpdate` (`:1019-1029`) refuses only in `MANAGER_ONLY`, and only owner/editors count as managers | `GameParticipantServiceImpl` |
| R8 | Lock note | `findWithLockById` Javadoc lists the individual-participant writers among the "known exceptions" that read `game_status` without the lock | `J:core/repository/GameRepository.java` |
| R9 | Parents | `GameWriteGate.lockParentsOf` reads `GameParentRow`s and returns `GameParentLock(parentsByGameId, readOnlyGameIds)`; a standalone game is a key whose `GameParent` has both ids null. No accessor for that today | `J:core/service/GameWriteGate.java` |
| R10 | Self-join rules | `add_user` (PUBLIC; accepted invitee on PROTECTED/PRIVATE) and individual `create` (same two) check status ≠ FINALIZED, visibility, and (B0) the target with `has()`. Suites `TeamInstanceRosterTargetSuite`, `IndividualParticipantRosterTargetSuite` exist | `P:team_instance.yaml`, `P:individual_participant.yaml`, `P:*_test.yaml` |
| R11 | Attributes | `RosterResources.teamInstance` / `individualParticipant` build the resources from `GameAuthScope(gameId, status, visibility, leagueId, groupId)`, made from a `Game` or the scalar `GameAuthRow` | `J:core/service/impl/RosterResources.java`, `GameAuthScope.java`; `J:core/repository/GameAuthRow.java`; `GameRepository.findAuthRowsByIdIn` |
| R12 | Admission | `UserRosterCommands`: resolve rows → authorize → `admit(userIds, roster, principal)` (block check on accounts added by someone else) → delegate. Guest adds and score-only updates go direct | `J:core/service/impl/UserRosterCommands.java` |
| R13 | Guests | `guest_participant(display_name, added_by_user_id)`, no `source`, no length CHECK. `newGuest` strips and refuses blank. `addGuestToTeamInstance` takes the parent lock, locks the team, checks `game:update`; its DTO has no limit and its controller argument has no `@Valid`. The 3-argument `createGuestParticipant` only delegates; the 4-argument one is called by `GameFromSeriesServiceImpl.promoteYesRsvps` (`:161`) and `OccurrenceRsvpServiceImpl.addPromotedParty` (`:436`) with names checked to 1–100 code units (`MAX_GUEST_NAME_LENGTH`, `:69`, `:495-497`) | `V1:69-80`; `GameParticipantServiceImpl` (`:214-314`); `AddGuestToTeamInstanceInputGraphQLDto` |
| R14 | Score inputs | `ParticipantMetadataInputGraphQLDto` (`@oneOf`), score fields `@NotNull`, no range rules. `updateTeamMetadata` / `updateIndividualMetadata` throw IAE when the arm does not match the sport — the only "score rule" today | `ParticipantMetadataServiceImpl.updateTeamMetadata` (`:256-371`) and `updateIndividualMetadata` |
| R15 | Formats | Participation type and `maxTeamSize` come from the format enum: tennis/pickleball SINGLES → INDIVIDUAL; DOUBLES → TEAM, 2; basketball, football, volleyball, baseball → TEAM, no cap | `J:core/domain/sport/*Format.java`, `BaseballGameMetadata` |
| R16 | Feed | Owner-block clause `OWNER_NOT_IN_A_BLOCK`, appended with its parameter only for a non-empty block set; runs no Cerbos plan (raw SQL, then `findAllById`) | `FollowingActivityFeedServiceImpl` (`:65-68`, `:127-166`) |
| R17 | `game(id)` | `getGameStrict` → `getGame` → `isReadable` (one Cerbos `read` with `gameReadContext`). Missing → `ResourceNotFoundException` (top-level NOT_FOUND); unreadable → `AccessDeniedException` (top-level FORBIDDEN, fixed message). Signed out, the client redirects home for either | `GameServiceImpl.getGame`, `isReadable` (`:190-226`); `GraphQLExceptionAdvice`; `W:src/app/[locale]/game/[id]/page.tsx:131-145` |
| R18 | Other game reads | Nested `Game` fields of other types (`GameInvitation.game`, notifications, `XStats.game`, `GameEvent.game`, league notifications, `IndividualParticipant.participant`'s sport lookup) all go through `getGames(Set<Long> ids, …)` under the JPA `read` plan. Fields **of** `Game` (`participants`, `media`, `members`, `metadata`, `viewer*`) trust the parent DTO and run no game read check. There is no top-level media query | `GameServiceImpl.getGames` (`:234-271`) callers; `GameMediaServiceImpl.getGameMedia` (`:301-…`); `GameParticipantController.participants` |
| R19 | Stats reads | `AbstractStatisticService.getStatistics` → `executeWithGameVisibility` joins the game `read` plan through `GameVisibilityAttributeMaps.forJpa(root -> root.get("game"))`; ten `*StatsService.getStats(gameIds, userIds, scrollable, principal, ctx)`, eleven call sites in main (one is `BasketballStatsSavedEvent`), 36 in tests | `J:statistic/service/impl/AbstractStatisticService.java` (`:91-142`) |
| R20 | Subscriptions | `gameEvents(gameId)` requires `getGame` (no token). `GameEvent.game: Game!` resolves through `getGames(ids)` | `GameSubscriptionController` |
| R21 | Secrets test | `SchemaConventionsTest.Secrets.noObjectTypeExposesATokenOrSecretField` fails on any object field whose name contains "token" or "secret" (any case) that is not in `TOKEN_OR_SECRET_FIELD_ALLOWLIST` | `T:configuration/graphql/SchemaConventionsTest.java` (`:106-109`, `:248-268`) |
| R22 | Plan adapters | SQL: `ColumnMapping` or `SqlFragmentMapping (op, val, prefix)`; a bare variable works only with `ColumnMapping`. JPA: `PathMapping` (enum paths compared with strings, as `visibility` is) or `PredicateMapping (cb, root, op, val)`; a bare variable works only with `PathMapping`. An unknown attribute throws | `J:common/security/queryplan/SqlQueryPlanAdapter.java`, `JpaQueryPlanAdapter.java` |
| R23 | Token precedents | `UserIcalTokenServiceImpl` (`SecureRandom`, `Clock`), `IcalFeedTokenCodec.verify` (`MessageDigest.isEqual`) | |
| R24 | Rate limit precedent | `LinkSubmissionRateLimiterImpl` counts rows since `now − 1 h`, throws `RateLimitExceededException(message, retryAfterSeconds)`; controllers map it to `RateLimitedError` | `J:core/service/impl/LinkSubmissionRateLimiterImpl.java`; `J:core/service/exception/RateLimitExceededException.java` |
| R25 | Locations | `saveLocation` is find-or-insert (`findByAddress`, else `save`); `Location` uses a pooled sequence, so the insert waits for the next flush; `location_address_uq` is unique on the address | `J:common/service/geo/impl/LocationServiceImpl.java` (`:34-40`); `V1:97` |
| R26 | `viewerCan.join` | `joinAllowed` is `team-instance:add_user` or `individual-participant:create`, which owners and editors always have; `join` adds only `!terminal && status != FINALIZED && !viewerParticipates`, and `COMPLETE` is not terminal. So a manager who is not on a side sees Join on any `COMPLETE` game | `GameCapabilityServiceImpl.toCapabilities` (`:326-328`, `:364-368`); `P:team_instance.yaml` / `P:individual_participant.yaml` owner and editor rules |
| R27 | Stats query inputs | No statistics query mapping has `@Valid` on its `input` argument (grep of `J:statistic/controller`), so a size rule on a stats filter DTO is inert | `BasketballStatsController.basketballStats` (`:66-67`) and the nine others |
| R28 | Driver scope | `org.postgresql:postgresql` is `runtimeOnly`, so main code cannot use `PSQLException` | `build.gradle.kts:67` |
| R29 | Rollback with an open-in-view `EntityManager` | `spring.jpa.open-in-view` is not set, so Spring Boot's default (on) applies to `/graphql` over HTTP. `JpaTransactionManager.doRollback` clears a pre-bound `EntityManager` after rolling back (spring-orm 7.1.0, verified in the jar), so a later read in the same request starts from an empty persistence context | `application.yaml`; `JpaTransactionManager` |
| R30 | Anonymous principal | HTTP anonymous: no `SecurityContext`, `@AuthenticationPrincipal` is null. WebSocket anonymous: the interceptor sets no `SecurityContext` but puts `SecurityUtil.getAnonymousUser()` (id −1) in the GraphQL context, so `@ContextValue` resolvers get the anonymous object while `@AuthenticationPrincipal` resolvers get null; `GameController.game` itself turns null into the anonymous object | `AuthenticationGraphQlInterceptor.intercept` (`:58-86`); `SecurityConstants.ANONYMOUS_USER_ID`; `GameController.game` (`:122-129`) |

### Audit items from the comment sweep (each verified; none blocks B2a-1)

| Item | Verified | Effect on B2a-1 |
|---|---|---|
| (a) 4-argument `createGuestParticipant` takes neither the parent lock nor the archive gate | True (`GameParticipantServiceImpl.java:221-232`), and deliberate: `GameParticipantServiceImplTest…createGuestParticipant_neverCallsTheGate`. Both callers run it right after `createIndividualParticipant` in the same transaction, which already took the parent share lock and passed `requireWritable` | None. Task 1 only adds the `source` parameter. `logGame` does not call it (D6). Listed under "Not in this pull request" for the bug queue |
| (b) `GAME_STATUS` sort ignored | True: `GameServiceImpl.buildKeysetConfig` (`:328-358`) handles `DISTANCE` and `START_DATE` only; `GameSortFieldInputGraphQLDto.GAME_STATUS` silently sorts by id | None (no sort added) |
| (c) `KeysetQueryBuilder.buildSql` finds a WHERE by substring | True (`:202-212`, `upperSql.contains("WHERE")`) | None. After 1b every `games` query has a top-level WHERE (the Discover exclusion or a person clause), and the feed always had one |
| (d) `KeysetCondition.empty()` means both "first page" and "nothing after" | True (`KeysetConditionBuilder.buildCondition`, `:111-114`) | None (no keyset changes; B4 owns the feed keyset) |

## Design corrections

The code wins. Each item: what the design says, what the code shows, the ruling built here.

- **DC1. "Refused as not found … the same answer as a PRIVATE game or a missing id"** (D-L13). Those are two different answers today (R17): a missing id is top-level NOT_FOUND, a PRIVATE game is top-level FORBIDDEN. **Ruling:** a logged PUBLIC game read without a valid token gets exactly the PRIVATE answer, because it is the same Cerbos denial through the same `getGame`. Making "unreadable" and "missing" identical would change every PRIVATE game; it is listed under "Not in this pull request" (it only reveals that an id exists, and ids are sequential).
- **DC2. "Stats and media reads join the game plan"** (D-L13). Stats do (R19); media do not: `Game.media` plans only `game_media:read` and trusts the parent `Game`, and there is no top-level media query (R18). **Ruling:** no media change; the parent `Game` authorization is the media gate, and Task 11's tests read `media` through a token-opened game.
- **DC3. Nested `Game` fields outside `Game` are not in the design's option B list**: `XStats.game: Game!` and `GameEvent.game: Game!` resolve through `getGames(ids)` under the plan (R18, R20). A stats row read by token would make `XStats.game` null and break the non-null field. **Ruling:** stats rows read through a token carry a grant that `XStats.game` uses (D24); subscriptions take no token (D25, Q1).
- **DC4. "`Game.shareToken` resolves … for marked DTOs"** (D-L13). If `GameGraphQLDto` had a `shareToken` property, Spring GraphQL's default property fetcher could serve it to anyone whenever a resolver was missing. **Ruling:** the token never sits on a DTO; a batch resolver reads it (D23). Also, `Game.shareToken` fails `SchemaConventionsTest`'s secrets rule (R21) unless allowlisted, which the design does not mention; Task 12 adds it with the reason.
- **DC5. "For a person-scoped call that passed D-L10 (a), the controller passes a flag"** (D-L13). Only `userId` lists are path 2; `myGames`, `organizedByMe` and `invitedToMe` select games the viewer is a member or invitee of, which membership already reads. **Ruling:** the grant applies exactly when `userId` is set and the viewer is signed in (D22).
- **DC6. `applySides` "writes … through `UserRosterCommands`"** (§6). In B2a-1 only the caller and new guests can be on a log, so admission has nothing to check, and routing each side through the legacy service methods would cost one Cerbos call per row (up to 100 guests). **Ruling:** D6.
- **DC7. Recorded score rule "owner, editor, group admin or league admin"** (D-L5). Nothing today makes a recorded game standalone: `game_logged_shape` binds LOGGED games only, and a PLANNED row with a recording and a `group_id` would pass every CHECK. **Ruling:** a new CHECK `game_recorded_standalone` (D3) makes every recorded game standalone at the database, so B3's `recordGameResult` inherits it; then admins cannot exist on a recorded game, and the rule is owner or editor (D13), with no principal-attribute lookup. D14's "false ⇒ recorded ⇒ standalone" rests on the same CHECK.
- **DC8. `LogGameResult` lists `UserNotFoundError | PlayerNotAddableError`** (§5). Both are unreachable while every account but the caller is refused. **Ruling:** B2a-2 adds them with the code that returns them.
- **DC9. "Until B2a-2 … the user-initiated add paths on recorded games" refuse with `ACCOUNTS_NOT_SUPPORTED`** (§6). That code would need `InvalidInputError` in six legacy unions that B2a-2 rewrites anyway. **Ruling:** those paths answer with the `PlayerNotAddableError` already in all six unions (D10).
- **DC10. `@Size(max = 100)` on `addGuestToTeamInstance`** (D-L6) does nothing without `@Valid` on the controller argument (R13). **Ruling:** Task 1 adds both.
- **DC11. `game_logged_shape` allows PUBLIC** (§4). Under the split, 1a allows PRIVATE only; 1b widens it (D3).
- **DC12. Stale citations.** Every `file:line` in the design is from `3ca93075`. Moved ones this plan relies on: the RSVP guest callers are `GameFromSeriesServiceImpl.java:161` and `OccurrenceRsvpServiceImpl.java:436` (design `:181`, `:475`); `GameServiceImpl.getGames` second form `:273-326`, `updateGame` `:403-453`; `validateStatEntryModeForScoreUpdate` `:1019-1029`; singles score paths `:578-680`. The viewer id is already set for every signed-in `games` call since B1 (`GameServiceImpl.java:289-293`), so D-L4's "today only for three flags" no longer holds.
- **DC13. The third singles side and the second side are deferred to B2a-2** (D-L7 step 5), but "the logger did not play" (P2) already exists in B2a-1, and owners and editors may add themselves on any game (R26). A manager who logged without playing could add themselves as a third singles row, or join a second team while on the first (P13). **Ruling:** D10 refuses both now for the caller's own add, and `viewerCan.join` is false on recorded games (design §5 already says so; R26 shows the code does not follow by itself).
- **DC14. "No rotation UI in v1"** (D-L13) leaves a shared link unrevocable: switching the game to PRIVATE and back to PUBLIC re-enables every link already handed out. **Ruling:** D27 replaces the token when a logged game goes from PUBLIC to PRIVATE (Q3).

## Decisions

**D1. The split.** As stated at the top. 1a's SDL says logged games are PRIVATE-only; 1b relaxes it. B2a-2 depends on both.

**D2. Representation.**
- `Game.isRecorded()` ⇔ `resultRecordedAt != null`. `GameOrigin { PLANNED, LOGGED }` and `GuestSource { ORGANIZER, RSVP }` are new enums in `J:core/domain/`.
- `Game` gains `origin` (`@Enumerated(STRING)`, `@NotNull`, initialised `GameOrigin.PLANNED` in the field, `updatable = false`), `startDay` (`LocalDate`), `resultRecordedAt` (`Instant`), `resultRecordedById` (plain `Long`), `recordRequestId` (`UUID`), `scoreRecorded` (`boolean`, initialised `true`). 1b adds `shareToken` (`String`, `@Column(name = "share_token", updatable = false)`, so no stale entity can write a token back and rotation will be an explicit `UPDATE`).
- `GuestParticipant` gains `source` (`@Enumerated(STRING)`, initialised `GuestSource.ORGANIZER`).

**D3. DDL, exact.** Inside `CREATE TABLE game`, after `stat_entry_mode`:
```sql
    origin                TEXT        NOT NULL DEFAULT 'PLANNED',
    start_day             DATE,
    result_recorded_at    TIMESTAMPTZ,
    result_recorded_by_id BIGINT,
    record_request_id     UUID,
    score_recorded        BOOLEAN     NOT NULL DEFAULT TRUE,
```
and after `CONSTRAINT fk_game_location …`:
```sql
    CONSTRAINT game_origin_chk CHECK (origin IN ('PLANNED', 'LOGGED')),
    CONSTRAINT game_recording_atomic CHECK (
        (result_recorded_at IS NULL AND record_request_id IS NULL AND result_recorded_by_id IS NULL)
     OR (result_recorded_at IS NOT NULL AND record_request_id IS NOT NULL)),
    CONSTRAINT game_logged_is_recorded CHECK (origin = 'PLANNED' OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_start_day_recorded CHECK (start_day IS NULL OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_recorded_is_complete CHECK (result_recorded_at IS NULL OR game_status = 'COMPLETE'),
    CONSTRAINT game_recorded_self_report CHECK (result_recorded_at IS NULL OR stat_entry_mode = 'SELF_REPORT'),
    CONSTRAINT game_unscored_is_recorded CHECK (score_recorded OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_start_day_matches_date CHECK (start_day IS NULL OR start_date BETWEEN
          (start_day::timestamp AT TIME ZONE 'UTC') - interval '14 hours'
      AND (start_day::timestamp AT TIME ZONE 'UTC') + interval '12 hours'),
    CONSTRAINT fk_game_result_recorded_by FOREIGN KEY (result_recorded_by_id)
        REFERENCES playground_user (id) ON DELETE SET NULL
```
After `game_location_idx`:
```sql
CREATE UNIQUE INDEX game_record_request_uidx ON game (result_recorded_by_id, record_request_id)
    INCLUDE (result_recorded_at, origin)
    WHERE result_recorded_by_id IS NOT NULL;
```
The `INCLUDE` columns let the rate-limit count (D9) read only the index instead of every recorded row of the caller in the heap. The partial predicate stays on `result_recorded_by_id IS NOT NULL`, never on `origin`: the derived queries bind `origin` as a parameter, and a generic plan cannot prove that `origin = $1` implies a literal; a strict `=` on `result_recorded_by_id` implies `IS NOT NULL` for a parameter too.

After `game_league_or_group_not_both` (1a; 1b replaces `visibility = 'PRIVATE'` with `visibility IN ('PUBLIC', 'PRIVATE')`):
```sql
ALTER TABLE game ADD CONSTRAINT game_logged_shape CHECK (origin = 'PLANNED' OR (
    visibility = 'PRIVATE' AND league_id IS NULL AND group_id IS NULL AND source_series_id IS NULL));
ALTER TABLE game ADD CONSTRAINT game_recorded_standalone CHECK (result_recorded_at IS NULL OR (
    league_id IS NULL AND group_id IS NULL AND source_series_id IS NULL));
```
Every existing writer satisfies `game_recorded_standalone`: recording columns are NULL on every row they write, `league_id` and `group_id` only ever become NULL afterwards (`ON DELETE SET NULL`), and `source_series_id` is `ON DELETE RESTRICT`.

**CHECK order in tests.** PostgreSQL tests a row's CHECK constraints in name order and reports the first failure, so a schema test that expects one constraint builds a row that satisfies every constraint whose name sorts before it. The schema helper (`GameRecordingSchemaTest.insertGame`) therefore starts from a valid logged row and changes one thing per test, and from Task 10 on gives every LOGGED row a valid token.
`guest_participant`, after `added_by_user_id`:
```sql
    source             TEXT        NOT NULL DEFAULT 'ORGANIZER',
```
and after its FK: `CONSTRAINT guest_participant_source_chk CHECK (source IN ('ORGANIZER', 'RSVP')),` and `CONSTRAINT guest_participant_display_name_len CHECK (char_length(display_name) BETWEEN 1 AND 100)` (the index swap is B2b). Every guest writer counts UTF-16 code units (Java `length()`, `@Size`), which are never fewer than code points, so a name Java accepts always passes `char_length`.

1b adds to `CREATE TABLE game` the column `share_token TEXT,` and the constraints
```sql
    CONSTRAINT game_share_token_iff_logged CHECK ((origin = 'LOGGED') = (share_token IS NOT NULL)),
    CONSTRAINT game_share_token_format CHECK (share_token IS NULL OR share_token ~ '^[A-Za-z0-9_-]{22}$'),
```
and `CREATE UNIQUE INDEX game_share_token_uidx ON game (share_token) WHERE share_token IS NOT NULL;`. The design's one-way `game_logged_has_token` becomes an equivalence, so a recorded planned game (B3) can never carry a token. This CHECK refuses every LOGGED row written without a token, so Task 10 updates every place 1a's tests build one by hand: the schema helper, the concurrency holder insert (Task 4) and the EXPLAIN seed (Task 8). No 1a-era row survives into 1b otherwise: V1 is edited in place, Flyway's checksum validation (on by default) refuses an old dev database until it is recreated, and the tests load V1 from scratch.

**D4. When it was played (`GameStart`).** Input record `GameStart(LocalDate date, Instant at, String timeZone)` in `J:core/service/dto/`; resolver `GameStartResolver` (package-private, `J:core/service/impl/`) with `ResolvedStart resolve(GameStart start, Clock clock)` returning `record ResolvedStart(Instant startDate, LocalDate startDay)`. Rules, in this order (first failure wins; field paths relative to the input root, here `start.…`):

| Check | Code | Field |
|---|---|---|
| `timeZone` is not one of `ZoneId.getAvailableZoneIds()` (a region id such as `America/Chicago`; fixed offsets such as `+18:00`, `UTC-13` or `GMT+15` are refused) | `INVALID_TIME_ZONE` | `start.timeZone` |
| `date` after today in that zone | `DATE_IN_FUTURE` | `start.date` |
| `date` before `today.minusYears(2)` (equal is allowed) | `DATE_TOO_OLD` | `start.date` |
| `at` given and `at.atZone(zone).toLocalDate() ≠ date` | `TIME_NOT_ON_DATE` | `start.at` |
| `at` given and `at` after `clock.instant() + 60 s` | `TIME_IN_FUTURE` | `start.at` |

Storage: `at` given → `startDate = at`, `startDay = null`; else `startDay = date`, `startDate = date.atStartOfDay(zone).toInstant()` (the first valid instant of a day whose midnight falls in a DST gap). The zone is not stored. Shape: `timeZone` is `@NotBlank @Size(max = 64)`.

Why region ids only: `ZoneId.of` accepts any offset up to ±18:00, and with one beyond UTC−12…UTC+14 a date-only start falls outside `game_start_day_matches_date`, and "today in that zone" can be a day no real zone has reached. Every region id stays inside the window for every date of the last two years (`Pacific/Kiritimati` +14, `Etc/GMT+12` −12); `GameStartResolverTest.everyRegionZone_dateOnlyStart_isInsideTheCheckWindow` proves it over the whole list, so the CHECK cannot be reached from input. Browsers send region ids, so nothing legitimate is lost.

**D5. `logGame`, step by step** (`GameRecordingServiceImpl.logGame(LogGameRequest, PlaygroundPrincipal): Game`, one `@Transactional`):
1. `canUserPerformActionStrict(permissionService, principal, "game", null, CREATE, Map::of)` (as `createGame`).
2. Replay: `gameRepository.findByResultRecordedByIdAndRecordRequestId(principal.id(), requestId)`; present → `isReadable(game, principal)` (two-argument form) and return it, or throw `AccessDeniedException` (top-level FORBIDDEN) when the caller can no longer read it (ownership transferred, then removed as editor: design R12). Nothing else runs. This lookup is the one `gameRepository` call allowed before step 3.
3. Input rules that need no row, in this order:
   - `GameStartResolver.resolve` (D4);
   - visibility (1a: `PRIVATE` only, 1b: `PUBLIC` or `PRIVATE`; else `VISIBILITY_NOT_ALLOWED` at `visibility`);
   - each `userId` equal to the caller (else `ACCOUNTS_NOT_SUPPORTED` at `sides[i].players[j].userId`), the caller at most once across both sides (`DUPLICATE_PLAYER` at the second occurrence);
   - names: each `newGuestName` and each side `name` is stripped (`String.strip()`, which removes every `Character.isWhitespace` character, ideographic space and U+001C–U+001F included); an empty result is `NAME_BLANK` at `sides[i].players[j].newGuestName` or `sides[i].name`; the stripped value is what is stored;
   - format rules, from the sport input's format (`ParticipationRule.of(GameMetadataRequest)`: the format enum's `getParticipationType()` / `getMaxTeamSize()`, baseball TEAM with no cap), per side `i`:

     | Participation | Players | Name | Refusal |
     |---|---|---|---|
     | INDIVIDUAL | exactly 1 | must be absent | 0 → `SIDE_EMPTY`, more → `SIDE_SIZE` at `sides[i]`; a name → `NAME_NOT_ALLOWED` at `sides[i].name` |
     | TEAM, cap `m` (doubles, `m = 2`) | 1 to `m`, guests counted | optional | 0 → `SIDE_EMPTY`, more than `m` → `SIDE_SIZE` |
     | TEAM, no cap | 0 to 50 | optional; name or ≥ 1 player | neither → `SIDE_EMPTY` |
   - score on both sides or neither (`SCORE_INCOMPLETE` at `sides[1].score` or `sides[0].score`, whichever is missing).
4. Rate limit (D9).
5. Build the `Game`: `COMPLETE`, `LOGGED`, `SELF_REPORT`, `startDate`/`startDay`, `endDate` null, `description`, **no location yet**, visibility, `resultRecordedAt = clock.instant()`, `resultRecordedById = principal.id()`, `recordRequestId`, `scoreRecorded = (scores given)`, (1b) `shareToken`. `gameRepository.saveAndFlush`. Then, when a location is given, `game.setLocation(locationService.saveLocation(location))` on the managed entity (written at the next flush as an `UPDATE` of `location_id`). **Why this order:** `saveLocation` is find-or-insert (R25); if it ran first, a concurrent duplicate of the same request with a new address would wait on `location_address_uq` and fail there instead of on `game_record_request_uidx`, and D8's catch would rethrow it. With the game flushed first, the loser always blocks on the request index.
6. OWNER `GameMember` for the caller (as `createGame`).
7. `gameMetadataService.createGameMetadata(game, metadata)`; an `IllegalArgumentException` from it becomes `InvalidSportConfigException(message)` (new, `J:core/service/exception/`, extends `RuntimeException`). The returned entity's participation type and cap must equal step 3's `ParticipationRule` (an `IllegalStateException` otherwise: it would be a bug, pinned by a unit test over every format).
8. Sides (D6), then scores: `participantMetadataService.updateTeamMetadata` / `updateIndividualMetadata(sideId, sport, score)`; an IAE there becomes `InvalidInputException("sides[i].score", "INVALID_SCORE")`.
9. `log.info("Game {} logged", id)`. No event is published: nobody else is on the game, and no `GAME_STARTED` path is reached.

Every refusal is a `RuntimeException`, so a refusal after step 5 (only `InvalidSportConfigException` and `INVALID_SCORE` can come that late) rolls the whole transaction back and spends one sequence value; every other refusal happens before any write, so refused requests cost no insert even though the hourly limit does not count them. Shape rules on the DTOs: `requestId` `@NotNull @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")`; `sides` `@NotNull @Size(min = 2, max = 2)`; `players` `@NotNull @Size(max = 50)`; `newGuestName` and side `name` `@Size(max = 50)` (null passes, as `@oneOf` needs; blank is step 3's `NAME_BLANK`, not a pattern, because Java's `\S` is ASCII-only); `description` `@Size(max = 1000)`; nested inputs `@Valid`. A CHECK can therefore only fire on a bug.

**D6. Sides are written with repositories, not through the legacy service methods.** `GameRecordingServiceImpl` (in `core.service.impl`) saves `TeamInstance`s (name, roster = `{caller}` when listed, guests) and `IndividualParticipant`s (caller's `userId` or a new guest's id), and calls `participantMetadataService.createTeamMetadata` / `createIndividualMetadata` for each. Guests: `new GuestParticipant` with the name step 3 stripped and checked, `addedByUserId = caller`, `source = ORGANIZER`. No per-row Cerbos check (the caller owns the new game) and no roster events (nobody can subscribe to a game that does not exist yet). B2a-2 routes account adds through `UserRosterCommands`' admission.

**D7. Controller mapping** (`GameRecordingController.logGame`, `@PreAuthorize("isAuthenticated()")`): `InvalidInputException` → `InvalidInputError.from(e)`; `InvalidSportConfigException` → `InvalidSportConfigError`; `RateLimitExceededException` → `RateLimitedError`; the replay catch of D8; anything else propagates (an IAE is a top-level BAD_REQUEST, never mislabelled as a sport error). New `InvalidInputError.messageFor` cases:

| Code | Message |
|---|---|
| `INVALID_TIME_ZONE` | "Unknown time zone." |
| `DATE_IN_FUTURE` | "Pick a date that has already happened." |
| `DATE_TOO_OLD` | "Pick a date within the last 2 years." |
| `TIME_NOT_ON_DATE` | "The time must fall on the chosen date." |
| `TIME_IN_FUTURE` | "Pick a time that has already passed." |
| `SIDE_EMPTY` | "Give each side a name or add a player." |
| `SIDE_SIZE` | "This side has too many players." |
| `NAME_NOT_ALLOWED` | "Singles sides don't have names." |
| `NAME_BLANK` | "Enter a name." |
| `DUPLICATE_PLAYER` | "This person is already in this game." |
| `ACCOUNTS_NOT_SUPPORTED` | "Only you and guests can be added for now." |
| `SCORE_INCOMPLETE` | "Enter a score for both sides, or skip the score." |
| `INVALID_SCORE` | "This score doesn't match the game's sport." |
| `VISIBILITY_NOT_ALLOWED` | "This visibility isn't available for this game." |
| `START_NOT_EDITABLE` | "The date of this game can't be changed here." |
| `STAT_ENTRY_MODE_FIXED` | "Stat entry can't be changed on this game." |
| `DESCRIPTION_TOO_LONG` | "Use at most 1,000 characters." |

**D8. Idempotency.** The client keeps one `requestId` per form.
- Replay (D5 step 2) runs before validation and the rate limit, so a retry never fails where the first call succeeded.
- Concurrent first calls: the loser blocks on `game_record_request_uidx` at `saveAndFlush` (before it touches any other table, D5 step 5) until the winner commits, then fails. The controller catches `DataIntegrityViolationException` only when its cause chain holds an `org.hibernate.exception.ConstraintViolationException` whose `getConstraintName()` equals `game_record_request_uidx`; it then calls `GameRecordingService.findLoggedGame(Long recorderId, UUID requestId, PlaygroundPrincipal principal): Optional<Game>` (`@Transactional(readOnly = true)`, a new transaction through the service proxy), which applies the same `isReadable` check as D5 step 2 (`AccessDeniedException` if it fails), and answers `LogGameResponse` with that game. Any other violation, or an empty re-read, is rethrown.
- The re-read starts clean even with open-in-view: the failed transaction's rollback clears the request's pre-bound `EntityManager` (R29), so the loser's unflushed `Game` is gone and the query returns the winner's committed row.
- Hibernate takes the constraint name from the English server message (`constraint "…"`). The structured, locale-independent field sits on pgjdbc's `PSQLException`, which main code cannot reference (R28). **Assumption, stated:** the database runs with English `lc_messages`, as the Testcontainers, Compose and local images do; under another locale every concurrent duplicate is rethrown (a 500 for the second tap, the game still saved once).
- If the winner rolled back (a refusal after step 5), the loser's insert succeeds and it proceeds normally.

**D9. Rate limit.** `gameRepository.countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(principal.id(), LOGGED, clock.instant().minus(1 h)) >= 20` → `RateLimitExceededException("You have logged too many games in the last hour. Please try again later.", 3600)`. Unlocked; concurrent calls may exceed it by a few (design D-L11 accepts). No log line. It reads `game_record_request_uidx` alone (its `INCLUDE` columns, D3), one entry per game the caller ever recorded; with heap fetches only for rows not yet all-visible.

**D10. Accounts on recorded games, until B2a-2** (requirements P11–P13, S5, §5.1).
- `logGame`: `ACCOUNTS_NOT_SUPPORTED` (D5 step 3), before any block or existence check, so the answer says nothing about the account.
- Legacy user-initiated adds (`UserRosterCommands`), on a recorded game, after authorization and before the block check:
  - **another account:** if the request adds any account other than the caller (`addedBySomeoneElse`, the set the block check uses) → `PlayerNotAddableException(thoseIds)` → the existing `PlayerNotAddableError`. Every such id is refused alike, so no block is revealed;
  - **the caller on a second side** (P13): the caller is added to a team (`addUserToTeamInstance(s)`, `updateTeamInstance(s)` roster, `createTeamInstance(s)`) while already on another team of the game (`teamInstanceRepository.findUserIdsInGame(gameId, {caller})` minus the target team's roster), or to a singles game where they already have a row (`individualParticipantRepository.findUserIdsInGame`) → `PlayerNotAddableException({caller})`;
  - **a third singles side** (§5.1): an individual add of the caller to a recorded singles game that already has two rows (`individualParticipantRepository.countByGame_Id(gameId) >= 2`) → `PlayerNotAddableException({caller})`.
  - These reads are unlocked, as all of B0's admission is; two concurrent self-adds by the same manager could still both pass until B2a-2 takes the standalone game lock in admission. A manager adding themselves to one side of a two-sided game stays allowed.
- `GameAuthRow` gains `getResultRecordedAt()` (Instant) and `GameAuthScope` gains `boolean recorded` (last component; `of(Game)` uses `isRecorded()`, `of(GameAuthRow)` uses `getResultRecordedAt() != null`).
- Not covered: `addGameEditor` and `transferGameOwnership` make someone a manager, not a player (pre-existing, design R12); a third **team** side created by a manager (`createTeamInstance` with no account or with only the caller, who is on no side) is not a P13 case and stays possible until B2c's side editing.

**D11. Joining closed.** `teamInstanceContext` and `individualParticipantContext` gain a trailing `boolean gameRecorded`, written as `game_recorded` (`PermissionAttribute.boolValue`). The four self rules (team `add_user` PUBLIC and accepted-invitee; individual `create` PUBLIC and accepted-invitee) gain `- expr: has(request.resource.attr.game_recorded) && request.resource.attr.game_recorded == false`, so a missing attribute fails closed as B0's target rule does. Managers' rules are unchanged, so the Cerbos change alone does not hide Join from an owner or editor who is not on a side (R26): **`toCapabilities`' `join` gains `&& !game.isRecorded()`** (design §5: join is false on a recorded game; requirement S5: no Join button for anyone). `RosterResources` passes `scope.recorded()`.

**D12. Recorded-game guards on existing mutations.**
- `updateGame`, on a recorded game, after `requireWritable` and before any field is applied, in this order: `startDate` present → `START_NOT_EDITABLE` (`startDate`); `statEntryMode` present and not `SELF_REPORT` → `STAT_ENTRY_MODE_FIXED` (`statEntryMode`; `SELF_REPORT` is a no-op); on a `LOGGED` game `visibility` present and not allowed (D5 step 3's set) → `VISIBILITY_NOT_ALLOWED` (`visibility`); `description` present and longer than 1,000 → `DESCRIPTION_TOO_LONG` (`description`). `GameController.updateGame` catches `InvalidInputException` → `InvalidInputError`; `UpdateGameResult` gains `InvalidInputError`. Planned games are untouched by every rule.
- `finalizeGameResults`: after `assertCanPerform` and `requireWritable`, a recorded game throws `new InvalidGameStatusTransitionException(game.getGameStatus())` → the existing `InvalidGameStatusTransitionError`. `toCapabilities`' `finalizeResults` gains `&& !game.isRecorded()`.
- Already refused by today's code, pinned by guards in Task 6: `startGame`, `endGame`, `cancelGame` (FSM from `COMPLETE`), `unfinalizeGameResults` (FSM), `sendGameInvitation(s)` (`GameCompleteError`).

**D13. Score on a recorded game.** `validateStatEntryModeForScoreUpdate` gains: if `game.isRecorded()` and the principal is neither owner nor editor → `AccessDeniedException("Only the game's organizers can change the score of a recorded game")` (top-level FORBIDDEN, as `MANAGER_ONLY` today). It matters for singles (players may update their own row, `P:individual_participant.yaml` self `update`); team updates are already manager-only.

**D14. `score_recorded` and the singles game lock** (design D-L12).
- `GameParentLock` gains `public Set<Long> standaloneGameIds()`: the keys whose `GameParent` has both ids null.
- `updateIndividualParticipant`: after `lockParentsOf`, for a standalone game, `gameRepository.findWithLockById(gameId)` **before** `findWithGameById`. `updateIndividualParticipants`: after `lockParentsOf`, `findWithLockByIdInOrderByIdAsc(standaloneGameIds())` when non-empty, before `findWithGameByIdIn`. League and group games keep today's unlocked read.
- After a successful metadata update on any of the four score paths: `if (!game.isScoreRecorded()) game.setScoreRecorded(true);` on the managed game (locked on every path where the flag can be false, because `false` implies recorded implies standalone). `@DynamicUpdate` sends that column alone; games already `true` are never written.
- Never set by creating a side; never set back to `false` outside `logGame` (B3 adds `recordGameResult`).
- **Lock order** on the singles score path becomes parent (none) → game → individual metadata, matching the team paths. Deadlock check: the only other writers of those metadata rows are participant deletes (no game lock in 1a; they take `team_instance`/`individual_participant` locks only, never wait on `game`) and the score paths themselves (both game-first). The `findWithLockById` Javadoc's exception list changes from "the individual-participant … writers read `game_status` without this lock" to say that individual-participant score updates on games with no league or group take this lock first; the rest of the list is unchanged.

**D15. Feed.** `OWNER_NOT_IN_A_BLOCK` becomes (one constant, appended only with a non-empty block set, as today):
```sql
AND NOT EXISTS (SELECT 1 FROM game_member gm
                WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds))
AND (g.result_recorded_by_id IS NULL OR g.result_recorded_by_id NOT IN (:blockedUserIds))
```
A row filter on `game`, no index; the feed's plan shape is unchanged (Task 8 shows it).

**D16. Guests.** `createGuestParticipant(Long gameId, String displayName, Long addedByUserId, GuestSource source, PlaygroundPrincipal principal)` replaces both overloads; the two RSVP callers pass `GuestSource.RSVP`; `newGuest(displayName, addedByUserId, source)`; `addGuestToTeamInstance` passes `ORGANIZER`. `AddGuestToTeamInstanceInputGraphQLDto.displayName` gets `@Size(max = 100)` and the controller argument `@Valid`.

**D17. GraphQL read fields (1a).** `GameGraphQLDto` gains `origin`, `startDay`, `scoreRecorded`, `recording` (`GameRecordingGraphQLDto(Long gameId, Long recordedById, Instant recordedAt)`, null when not recorded), filled by `GameToGameGraphQLDto`. `@BatchMapping(typeName = "GameRecording", field = "recordedBy")` in `GameRecordingController` loads users with `PlaygroundUserService.getUsers` and redacts blocked ones as `GameParticipantController.guestAddedBy` does (move `redactIfBlocked` to a package-private static in `J:core/controller/BlockedUserRedaction.java` and call it from both).

**D18. The share token (1b).** 16 bytes from one `SecureRandom` per service instance, `Base64.getUrlEncoder().withoutPadding()` → 22 characters, set in `logGame` step 5 (`ShareTokens.newToken()`, package-private). Compare: `MessageDigest.isEqual(stored.getBytes(US_ASCII), presented.getBytes(US_ASCII))`, false when either is null.

**D19. The read rule (1b).** `P:game.yaml`, the `user` and the `anonymous` read rules become:
```yaml
      condition:
        match:
          all:
            of:
              - expr: request.resource.attr.game_visibility != "PRIVATE"
              - expr: request.resource.attr.game_origin != "LOGGED" || request.resource.attr.link_access == true
```
No `has()` here: these are resource attributes that appear as variables in query plans, and a missing one makes the expression an error, which Cerbos treats as false (fail closed; pinned by a policy test). The derived-role read rule (owner, editor, participant, invitees, group, league) is unchanged, so members read logged games of either visibility. New suite `P:game_test.yaml` (`GameReadLinkSuite`).

**D20. Attributes and plan mappings (1b).**
- `ResourceAttributeEnrichers.gameReadContext` gains `GameOrigin origin, boolean linkAccess` → `game_origin` (string), `link_access` (bool). Callers: `GameServiceImpl.isReadable(game, principal, linkAccess)` (the two-argument form passes `false`) and `GameCapabilityServiceImpl.buildChecks` (always `false`: `viewerCan` stays all-false for a non-member).
- SQL map (first step of `games`): `game_origin` → `ColumnMapping("g.origin")`; `link_access` → `SqlFragmentMapping` that accepts only operator `eq` with `Boolean.TRUE` (anything else throws `IllegalArgumentException`) and yields `TRUE` when the call is link-scoped (D22), else `FALSE`. Two maps are built once (`GAME_SQL_ATTR_MAP`, `GAME_SQL_ATTR_MAP_LINKED`).
- JPA map: `GameVisibilityAttributeMaps.forJpa(Function<Root<T>, Path<?>> gamePath, Set<Long> linkGrantedGameIds)`; `game_origin` → `PathMapping(origin)` (as `visibility`); `link_access` → `PredicateMapping` that accepts only `eq`/`TRUE` and yields `cb.disjunction()` for an empty set, else `gamePath.get("id").in(ids)`. `getGames(Set<Long> ids, Scrollable, principal, ctx)` keeps its signature and delegates to a new `getGames(ids, scrollable, principal, ctx, Set<Long> linkGrantedGameIds)` with `Set.of()`.
- **How Cerbos 0.50 plans `link_access == true` is not known from the code** (no plan of a resource boolean exists today: `invite_link.yaml` and `invitation.yaml` use `== true` only in checks), and Cerbos is a Go binary with no source in the Gradle cache. Task 11 Step 1 establishes it with a probe test before anything is built on it. Outcome `eq(variable, true)`: the mappings above as written. Outcome a bare variable: both adapters' `VARIABLE` case (today `ColumnMapping` / `PathMapping` only, R22) call a `SqlFragmentMapping` / `PredicateMapping` with operator `eq` and value `true`, with one adapter test each. Any other shape: stop and report.

**D21. `game(id, token)` (1b).** `GameController.game(@Argument Long id, @Argument String token, …)` → `gameService.getGameStrict(id, principal, token)`: load; `linkAccess = game.getShareToken() != null && ShareTokens.matches(game.getShareToken(), token)`; `isReadable(game, principal, linkAccess)`; unreadable → the same `AccessDeniedException` as today (DC1). The DTO is marked (`linkAuthorized = linkAccess`). A token on a planned game, or on a PRIVATE logged game for a non-member, opens nothing (the rule still requires non-PRIVATE).

**D22. Lists and the feed (1b).**
- **A real viewer only.** "Signed in" means a principal that is non-null and not the anonymous principal (`SecurityConstants.ANONYMOUS_USER_ID`, id −1), because the anonymous object reaches resolvers through the GraphQL context on WebSocket and `GameController.game` creates it itself (R30). `GameServiceImpl.getGames(QueryGameRequest, …)` sets `viewerUserId` only for such a principal (today any non-null one, `:289-293`; this also tightens B1's clause 10 exception, which then never binds −1).
- **Discover exclusion** (design D-L4): `GameQueryBuilder.build` computes `personScoped = viewerUserId != null && (organizedByMe || userId != null || invitedToMe || myGames)` (flags `TRUE`) and, unless `personScoped`, appends `g.origin = 'PLANNED'`.
- **Link scope:** one rule, `boolean GameService.isLinkScoped(QueryGameRequest request, PlaygroundPrincipal principal)`: true when the principal is a real viewer and `request.getUserId() != null`; it reads only those two values. `getGames(QueryGameRequest, …)` plans with `GAME_SQL_ATTR_MAP_LINKED` when it is true (the B1 guard has already passed by then). `GameController.games` asks the same rule with the same principal and filter, and the second step passes `linkGrantedGameIds` = the first step's ids when it is true, else `Set.of()`; it marks those DTOs. Neither step reads a field the other mutated.
- **Feed:** `FeedController` marks every DTO it returns (its SQL selected them: path 1).
- The mark is `GameGraphQLDto.linkAuthorized` (boolean, no schema field of that name). It exists only on DTOs the three paths built; nothing copies it. `GameGraphQLDto` must keep identity equality (no `equals`/`hashCode`): every `@BatchMapping` keys its DataLoader by the DTO, and value equality would let a marked and an unmarked DTO of the same game share one `shareToken` result. Task 12 pins it with a test.

**D23. `Game.shareToken` (1b).** `@BatchMapping(typeName = "Game", field = "shareToken")` in `GameController`: for DTOs with `origin = LOGGED`, eligible = marked ∪ (signed-in, non-anonymous viewer is owner, editor or player, from one query); tokens from one query; everyone else `null`. New `GameRepository` queries:
```sql
-- findMemberGameIds(Collection<Long> ids, Long userId): native
SELECT gm.game_id FROM game_member gm WHERE gm.game_id IN (:ids) AND gm.user_id = :userId
UNION
SELECT ti.game_id FROM team_instance ti JOIN team_instance_members tim ON tim.team_instance_id = ti.id
 WHERE ti.game_id IN (:ids) AND tim.user_id = :userId
UNION
SELECT ip.game_id FROM individual_participant ip WHERE ip.game_id IN (:ids) AND ip.user_id = :userId
```
and `@Query("select g.id as id, g.shareToken as shareToken from Game g where g.id in :ids and g.shareToken is not null") List<GameShareTokenRow> findShareTokenRowsByIdIn(Collection<Long> ids)`. `SchemaConventionsTest.TOKEN_OR_SECRET_FIELD_ALLOWLIST` gains `"Game.shareToken"` (reason in the test's set: "shown only to the game's members and to viewers who reached the game through its link").
- **No query on an empty set:** the membership query runs only when the candidate set (LOGGED, PUBLIC, unmarked DTOs, real viewer) is non-empty, and the token query only when the eligible set is; PostgreSQL rejects `IN ()` and a native query's empty-list rendering is not relied on (as `findViewerFollowingUsersForGames` guards it).
- **Null while PRIVATE:** the resolver returns the token only while the game is PUBLIC. A PRIVATE logged game's token opens nothing for anyone else (D19 still requires non-PRIVATE), so handing it out would hand out dead links; and after D27 it is a fresh, never-shared token that should stay unshared until the game is public again.

**D24. Stats by token (1b).** Each of the ten `*StatsFilterInput` gains `shareTokens: [String!]` (`@Size(max = 20) Set<@Size(max = 22) String> shareTokens` on the record component), and **each of the ten `*Stats` query mappings gains `@Valid` on its `input` argument** (none has it today, R27, so without it the limits are inert). `AbstractStatisticController.linkGrants(Collection<String> tokens): Set<Long>` calls `GameService.findLinkedGameIds(Collection<String> tokens)` (`@Query("select g.id from Game g where g.shareToken in :tokens and g.origin = …LOGGED")`, via `game_share_token_uidx`; empty input → no query). Each `*StatsService` gains `getStats(gameIds, userIds, scrollable, principal, ctx, Set<Long> linkGrantedGameIds)`; the existing five-argument method becomes a `default` delegating with `Set.of()`, so service tests and the saved-event resolver are unchanged. `AbstractStatisticService.getStatistics` passes the grant to `forJpa`. Rows whose `gameId` is granted get `AbstractStatisticGraphQLDto.linkGranted = true`; `batchMapGame` passes those rows' game ids as the grant to `getGames` and marks the resulting DTOs. The token lookup is an SQL equality on an indexed 128-bit value, not constant-time; it reveals nothing a guess could exploit.

**D25. Subscriptions (1b).** `gameEvents(gameId)` takes no token: a non-member who opened a logged game by its link cannot subscribe (the existing denial). Q1 asks the owner; cost of "yes": a `token` argument plus a per-subscriber mark for `GameEvent.game` (about S).

**D26. Logging and errors for the link (1b).** No log line names a token; the existing `GraphQLExceptionAdvice` denial log logs the path and the internal message, which never contains the token. The `game(token)` argument has no length rule: any value that does not match is "no token", compared in Java, never sent to the database. Tokens reach SQL only as `shareTokens` (bounded by D24) and in the rotation `UPDATE` (D27), neither of which can fail on a CHECK from input.

**D27. A logged game going PRIVATE gets a new token (1b).** In `updateGame`, when a LOGGED game's visibility changes from PUBLIC to PRIVATE, after the D12 rules and under the game lock `updateGame` already holds (`findWithLockById`), run `gameRepository.rotateShareToken(Long id, String token)` with `ShareTokens.newToken()`: `@Modifying @Query(value = "UPDATE game SET share_token = :token WHERE id = :id", nativeQuery = true)`, without `clearAutomatically` (the managed `Game` stays attached; its stale token is never written back because the column is `updatable = false`). Every link handed out while it was public then fails for good; making it public again shows members the new token, which must be shared afresh. PRIVATE → PUBLIC and any other change leave the token alone. Lock order unchanged (game row only). Cost if the owner answers Q3 "no": delete the rotation call (the docs then say switching back re-enables old links). This is the explicit `UPDATE` the design reserves for rotation; v1 still has no "new link" button.

## Questions for the owner

Built as recommended; each is a small change if answered otherwise.

- **Q1. Live updates for link viewers.** Someone viewing a logged game through its link (not on the game) — should score and roster corrections appear live, or on reload? *Recommended: on reload* (D25). Cost of "live": about S backend plus the client subscribing with the token.
- **Q2. Who can copy the link.** Everyone on the game (owner, editors, players) and everyone who reached it through the feed or a player's game list — or the logger and editors only? *Recommended: everyone who can open it* (D23), because anyone shown the game can already pass the address on (design D-L13 limits). Cost of "organizers only": `Game.shareToken` returns the token to owner and editors only, and players lose Copy Link; a link viewer already holds the token in their address. What either answer means: whoever gets the link keeps it until the owner makes the game private (Q3); a removed editor, and from B2a-2 a player who removed themselves, keeps a working link the same way.
- **Q3. Withdrawing a shared link.** When the owner switches a logged game from "Anyone with the link" to "Only people in this game", should every link already handed out stop working for good? *Recommended: yes* (D27). For someone who shared the link: with "yes", their copy stops working the moment the game goes private and stays dead if it is made public again, and they must share the new link; with "no", their copy is dead only while the game is private and works again as soon as it is public, so switching to private is not a way to withdraw a link (only deleting the game is). Cost of "no": none in code (remove the rotation), and the `Game.shareToken` and visibility docs say "switching back re-enables links already shared".
- **Q4. Database error details in the logs (application-wide).** Hibernate logs every database error at WARN with PostgreSQL's DETAIL, which can contain row values (a duplicate key, "Failing row contains (…)"); for `logGame` that is at most the recorder's own id and request id on a double submit. Should the server stop sending that detail (`logServerErrorDetail=false` on the JDBC URL), for every query? *Recommended: yes, in its own small PR after B2a-1*; this plan does not depend on it. Cost of "yes": database errors in logs lose the key values that help debugging.

## Conflict table

| Pair / task | Shared file or interface | Producer → consumer | Agreement |
|---|---|---|---|
| T1 → T3, T5–T8 | `Game` fields, `Game.isRecorded()`, `GameOrigin`, `GuestSource` | T1 defines | later tasks never add a column |
| T1 → T3 | `GuestParticipant.source`; `createGuestParticipant(Long, String, Long, GuestSource, PlaygroundPrincipal)` | T1 | T3 does not call it (D6) |
| T2 → T3 | `GameStart`, `GameStartResolver.resolve(GameStart, Clock): ResolvedStart` | T2 | T3 maps `start.*` field paths unchanged |
| T3 → T4 | `GameRecordingService` (+Impl), `GameRecordingController`, `LogGameRequest`, `GameRecordingIntegrationTest` helpers | T3 builds (D5 step 5 already in its final order); T4 adds replay, rate limit and the catch, and pins step 5's order with the concurrency test | T4 inserts steps 2 and 4 of D5 without reordering T3's; the replay lookup is the one `gameRepository` call allowed before step 3, which T3's `otherUserId_…` test already permits (it forbids account and block lookups and any `saveAndFlush`, not every repository call) |
| T5 → T14 | `UserRosterCommands` recorded rules (D10), `toCapabilities` join (D11) | T5 | T14 re-runs them on PUBLIC logged games |
| T12 → T14 | `GameRepository.rotateShareToken`, `Game.shareToken` resolver (null while PRIVATE) | T14 adds rotation; T12 the resolver | T14's tests read the token through T12's resolver |
| T3 → T5–T8 | `GameRecordingIntegrationTest` helpers `logGame(...)` | T3 | later tasks create recorded games only through them |
| T5 → T6 | `GameAuthScope.recorded`, `GameAuthRow.getResultRecordedAt` | T5 | T6 reads `Game.isRecorded()` directly |
| T6 ↔ T7 | `GameParticipantServiceImpl` score paths | T6 edits `validateStatEntryModeForScoreUpdate`; T7 edits the four score paths | T7 keeps T6's call site and order |
| T3, T6 | `InvalidInputError.messageFor` | T3 adds its codes; T6 adds `START_NOT_EDITABLE`, `STAT_ENTRY_MODE_FIXED`, `DESCRIPTION_TOO_LONG` | messages exactly D7's table |
| T10 → T11–T14 | `Game.shareToken`, `ShareTokens` | T10 | read-only after insert |
| T11 → T12, T13 | `gameReadContext(…, GameOrigin, boolean)`, `forJpa(gamePath, Set<Long>)`, `getGames(…, Set<Long>)`, `isReadable(game, principal, boolean)`, `GameGraphQLDto.linkAuthorized` | T11 | T12/T13 never call the plan maps directly |
| T12 → T13, T14 | `findMemberGameIds`, `findShareTokenRowsByIdIn`, `LinkReadIntegrationTest` helpers | T12 | T14's matrix reuses them |
| every task | `G:` docs | each adds its lines of §"GraphQL schema diff" | lines as given there |

## File map

**B2a-1a — create (main):** `J:core/domain/{GameOrigin,GuestSource}.java`; `J:core/service/dto/{GameStart,LogGameRequest,LogGameSideRequest,GamePlayerRequest}.java`; `J:core/service/GameRecordingService.java`; `J:core/service/impl/{GameRecordingServiceImpl,GameStartResolver,ParticipationRule}.java`; `J:core/service/exception/InvalidSportConfigException.java`; `J:core/controller/GameRecordingController.java`; `J:core/controller/BlockedUserRedaction.java`; `J:core/controller/converter/LogGameInputGraphQLDtoToLogGameRequest.java`; `J:core/controller/dto/{LogGameInputGraphQLDto,LogGameSportInputGraphQLDto,LogGameSideInputGraphQLDto,GamePlayerInputGraphQLDto,GameStartInputGraphQLDto,LogGameResponseGraphQLDto,GameRecordingGraphQLDto}.java`.

**B2a-1a — modify (main):** `V1:`; `J:core/domain/{Game,GuestParticipant}.java`; `J:core/repository/{GameRepository,GameAuthRow,IndividualParticipantRepository}.java`; `J:core/service/{GameParticipantService,GameWriteGate}.java`; `J:core/service/impl/{GameParticipantServiceImpl,GameServiceImpl,GameLifecycleServiceImpl,GameCapabilityServiceImpl,GameAuthScope,RosterResources,UserRosterCommands,FollowingActivityFeedServiceImpl}.java`; `J:common/security/ResourceAttributeEnrichers.java`; `J:common/controller/dto/error/InvalidInputError.java`; `J:core/controller/{GameController,GameParticipantController}.java`; `J:core/controller/dto/{GameGraphQLDto,AddGuestToTeamInstanceInputGraphQLDto}.java`; `J:core/controller/converter/GameToGameGraphQLDto.java`; `J:configuration/WebConfiguration.java` (register the new converter, as the others are); `J:league/casual/service/impl/{GameFromSeriesServiceImpl,OccurrenceRsvpServiceImpl}.java` (one argument each); `P:{team_instance,individual_participant}.yaml` and their `_test.yaml`; `G:{game,schema}.graphqls`.

**B2a-1a — tests:** create `T:core/service/impl/{GameStartResolverTest,GameRecordingServiceImplTest,ParticipationRuleTest}.java`, `T:core/controller/GameRecordingControllerGraphQlTest.java`, `T:core/repository/GameRecordingSchemaTest.java` (`AbstractDataJpaTest`), `T:integration/{GameRecordingIntegrationTest,GameRecordingConcurrencyIntegrationTest,RecordedGameGuardsIntegrationTest}.java`; modify `GameParticipantServiceImplTest`, `GameServiceImplTest`, `GameLifecycleServiceImplTest`, `GameCapabilityServiceImplTest`, `UserRosterCommandsTest`, `GameAuthScopeTest`, `ResourceAttributeEnrichersTest`, `GameControllerGraphQlTest`, `GameParticipantControllerGraphQlTest`, `InvalidInputErrorTest`, `GameToGameGraphQLDtoTest`, `GameRepositoryTest`, `IndividualParticipantRepositoryTest` (create if absent; `AbstractDataJpaTest`, as `TeamInstanceRepositoryTest`), `FeedIntegrationTest`, `GameFromSeriesServiceImplTest`, `OccurrenceRsvpServiceImplTest`, `GameRowLockSemanticsIntegrationTest`.

**B2a-1b — create (main):** `J:core/service/impl/ShareTokens.java`; `J:core/repository/GameShareTokenRow.java`; `P:game_test.yaml`.

**B2a-1b — modify (main):** `V1:`; `J:core/domain/Game.java`; `J:core/repository/GameRepository.java`; `J:core/service/GameService.java`; `J:core/service/dto/QueryGameRequest.java`; `J:core/service/impl/{GameServiceImpl,GameQueryBuilder,GameCapabilityServiceImpl,GameRecordingServiceImpl}.java`; `J:core/security/GameVisibilityAttributeMaps.java`; `J:common/security/ResourceAttributeEnrichers.java`; `J:core/controller/{GameController,FeedController}.java`; `J:core/controller/dto/GameGraphQLDto.java`; `J:statistic/controller/{AbstractStatisticController,*StatsController}.java` (ten); `J:statistic/controller/dto/{AbstractStatisticGraphQLDto,*StatsFilterInputGraphQLDto}.java` (ten); `J:statistic/service/*StatsService.java` and `J:statistic/service/impl/{AbstractStatisticService,*StatsServiceImpl}.java` (ten each); `P:game.yaml`; `G:{game,schema,statistics}.graphqls`.

**B2a-1b — tests:** create `T:integration/{LinkReadIntegrationTest,GameReadPlanProbeIntegrationTest}.java`, `T:statistic/controller/StatsShareTokensValidationGraphQlTest.java` (one parameterized test over the ten queries), `T:core/service/impl/ShareTokensTest.java`; modify `GameRecordingSchemaTest`, `GameRecordingConcurrencyIntegrationTest` (Task 10, D3), `RecordedGameGuardsIntegrationTest`; modify `GameServiceImplTest`, `GameQueryBuilderTest`, `GameVisibilityAttributeMapsTest`, `SqlQueryPlanAdapterTest` (only if a mapping case needs it), `GameControllerGraphQlTest`, `FeedControllerGraphQlTest`, the ten `*StatsControllerGraphQlTest` stubs that call `getStats` (`grep -rln "getStats(" src/test/java`), `StatisticGameVisibilityIntegrationTest`, `SchemaConventionsTest`, `GameRecordingIntegrationTest`.

**Not committed:** `/home/kevinlee/workspace/playground/playground-backend-b2a1/.superpowers/sdd/plan-B2a-1/` (logs, EXPLAIN scripts and output).

---

## B2a-1a — Log a game you played: private logs with the logger and guests

### Task 1: Schema, entities and the guest source

**Seat:** database-reviewer. Load `postgres-patterns`, `jpa-patterns`, `springboot-test-driven-development`.

**Files:** `V1:` (D3 1a blocks); `Game`, `GuestParticipant`, new `GameOrigin`, `GuestSource` (D2); `GameParticipantService(Impl)` (D16); the two RSVP callers; `AddGuestToTeamInstanceInputGraphQLDto` and `GameParticipantController.addGuestToTeamInstance` (`@Valid`); `G:game.graphqls` (`AddGuestToTeamInstanceInput.displayName` doc). Tests: `GameRecordingSchemaTest` (create), `GameParticipantServiceImplTest`, `GameParticipantControllerGraphQlTest`, `GameFromSeriesServiceImplTest`, `OccurrenceRsvpServiceImplTest`.

**Interfaces:** Produces D2's fields and getters/setters, `boolean Game.isRecorded()`, `GuestParticipant.getSource()/setSource(GuestSource)`, D16's signature.

- [ ] **Step 0:** `git fetch && git merge origin/main` (brings the second comment sweep); record `git merge-base HEAD origin/main` in the log folder as `base-1a.txt`.
- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingSchemaTest (AbstractDataJpaTest + JdbcTemplate). Helpers plannedRow() and loggedRow() return the
// columns of a row that passes every CHECK; insertGame(Map<String,Object> cols) inserts one with ONE change per test
// (D3 "CHECK order in tests"). Each violating test makes exactly one insert, because the first violation aborts the
// test's transaction and a second statement would fail with 25P02 instead of naming its constraint. Each asserts a
// DataIntegrityViolationException whose message names the constraint.
@Test void loggedGame_notRecorded_violates_game_logged_is_recorded() { }
@Test void recordedAt_withoutRequestId_violates_game_recording_atomic() { }
@Test void recordedBy_withoutRecordedAt_violates_game_recording_atomic() { }
@Test void recorded_inProgress_violates_game_recorded_is_complete() { }
@Test void recorded_openStats_violates_game_recorded_self_report() { }
@Test void unscored_planned_violates_game_unscored_is_recorded() { }
@Test void startDay_onPlannedGame_violates_game_start_day_recorded() { }
@Test void startDay_15hBeforeUtcMidnight_violates_game_start_day_matches_date() { }
@Test void startDay_13hAfterUtcMidnight_violates_game_start_day_matches_date() { }
@Test void startDay_14hBefore_accepted() { }                                          // the window's two edges, one each
@Test void startDay_12hAfter_accepted() { }
@Test void loggedPublic_violates_game_logged_shape() { }                              // 1a: PRIVATE only
@Test void loggedWithGroup_violates_game_logged_shape() { }
@Test void recordedPlannedGroupGame_violates_game_recorded_standalone() { }           // catches: "recorded ⇒ standalone" left to Java (DC7)
@Test void recordedPlannedLeagueGame_violates_game_recorded_standalone() { }
@Test void origin_other_violates_game_origin_chk() { }
@Test void duplicateRecorderAndRequestId_violates_game_record_request_uidx() { }
@Test void sameRequestId_twoRecorders_accepted() { }                                  // guard after the change
@Test void guestName_101CodePoints_violates_guest_participant_display_name_len() { }
@Test void guestSource_other_violates_guest_participant_source_chk() { }
@Test void plannedGameInsertedByTheEntity_getsPlannedOriginAndScoreRecordedTrue() { }   // catches: field defaults dropped

// GameParticipantServiceImplTest
@Test void createGuestParticipant_storesTheGivenSource_rsvp() { }                    // catches: source inferred or defaulted
@Test void addGuestToTeamInstance_storesOrganizerSource() { }
// existing createGuestParticipant tests move to the five-argument form; createGuestParticipant_neverCallsTheGate stays

// GameFromSeriesServiceImplTest / OccurrenceRsvpServiceImplTest: the existing verify(...) lines pass GuestSource.RSVP
// catches: an RSVP caller passing ORGANIZER

// GameParticipantControllerGraphQlTest
@Test void addGuestToTeamInstance_101Characters_isBadRequest_serviceNotCalled() { }   // catches: @Valid missing
@Test void addGuestToTeamInstance_100Characters_reachesTheService() { }              // guard
```

- [ ] **Step 2: Verify RED** (stub enums and fields so the tests compile):
  ```
  cd /home/kevinlee/workspace/playground/playground-backend-b2a1 && flock <LOCK> ./gradlew test --tests "com.wilton.playground.core.repository.GameRecordingSchemaTest" --tests "com.wilton.playground.core.service.impl.GameParticipantServiceImplTest" --tests "com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest" --tests "com.wilton.playground.league.casual.service.impl.*" 2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b2a1/.superpowers/sdd/plan-B2a-1/t1-red.log
  ```
  Expected: every constraint test fails (no such column or no violation); the source and size tests fail.
- [ ] **Step 3: Implement** D2, D3 (1a), D16.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests "com.wilton.playground.integration.GameSeriesIntegrationTest" --tests "com.wilton.playground.integration.OccurrenceRsvp*"` (log `t1-green.log`). Then the full suite (`t1-all.log`).
- [ ] **Required mutation:** drop `source` from `OccurrenceRsvpServiceImpl.addPromotedParty`'s call (pass `ORGANIZER`) → `OccurrenceRsvpServiceImplTest` fails.
- [ ] **Step 5: Commit** `feat(game): recorded-game columns and CHECKs; guests record how they were added`.

### Task 2: When it was played (`GameStart`)

**Seat:** design. Load `springboot-test-driven-development`, `java-best-practice`.

**Files:** create `GameStart`, `GameStartResolver` (D4); test `GameStartResolverTest`.

**Interfaces:** Produces `record GameStart(LocalDate date, Instant at, String timeZone)`; `final class GameStartResolver { static ResolvedStart resolve(GameStart start, Clock clock) }`; `record ResolvedStart(Instant startDate, LocalDate startDay)`; throws `InvalidInputException(field, code)` with D4's fields.

- [ ] **Step 1: Write the failing tests** (fixed `Clock`s; `assertInvalid(code, field, () -> …)` helper).

```java
@Test void dateOnly_today_inChicago_startsAtLocalMidnight() { }          // startDay = date, startDate = 05:00Z or 06:00Z
@Test void dateOnly_todayInKiritimati_justAfterLocalMidnight_isAccepted() { }  // Review Focus 1: clock 10:30Z = 00:30 local
@Test void dateOnly_inPagoPago_minus11_startDateIsWithinTheCheckWindow() { }
@Test void dateOnly_dstGapAtMidnight_usesTheFirstValidInstant() { }      // America/Santiago spring-forward day
@Test void tomorrowInTheZone_isDateInFuture_evenIfTodayInUtc() { }       // catches: today taken in UTC
@Test void exactlyTwoYearsAgo_isAccepted() { }
@Test void twoYearsAndOneDayAgo_isDateTooOld() { }                       // catches: off-by-one at the bound
@Test void timed_startDateIsAt_startDayNull() { }
@Test void at_onTheNextDayInTheZone_isTimeNotOnDate() { }               // date Nov 21, at = Nov 22 00:30 Chicago
@Test void at_lateEveningInTheZone_isOnThatLocalDate_accepted() { }      // date Nov 21, at = Nov 21 23:30 Chicago (Nov 22 UTC)
@Test void at_60sAheadOfServer_isAccepted() { }                          // Review Focus 2
@Test void at_61sAheadOfServer_isTimeInFuture() { }
@Test void unknownZone_isInvalidTimeZone_beforeAnyDateRule() { }         // "Mars/Base" with a future date → INVALID_TIME_ZONE
@Test void fixedOffsetPlus18_isInvalidTimeZone() { }                     // catches: ZoneId.of accepted as the rule; the offset reaches the CHECK
@Test void utcMinus13_andGmtPlus15_areInvalidTimeZone() { }
@Test void everyRegionZone_dateOnlyStart_isInsideTheCheckWindow() { }
  // for each id in ZoneId.getAvailableZoneIds(), for today and today − 2 years in that zone: resolve(...).startDate()
  // lies within [startDay 00:00Z − 14 h, startDay 00:00Z + 12 h]   (proves the CHECK unreachable from input)
```

- [ ] **Step 2: RED** (`--tests "com.wilton.playground.core.service.impl.GameStartResolverTest"`, log `t2-red.log`).
- [ ] **Step 3: Implement** D4.
- [ ] **Step 4: GREEN** (`t2-green.log`), full suite (`t2-all.log`).
- [ ] **Required mutation:** compute "today" with `LocalDate.now(clock)` (UTC) → `tomorrowInTheZone_isDateInFuture_evenIfTodayInUtc` and the Kiritimati test fail. Second: replace the region-id rule with "`ZoneId.of` does not throw" → `fixedOffsetPlus18_isInvalidTimeZone` fails.
- [ ] **Step 5: Commit** `feat(game): resolve when a logged game was played, date-only or timed`.

### Task 3: `logGame`: the mutation, sides, guests, scores and the read fields

**Seat:** design. Load `graphql-best-practice`, `jpa-patterns`, `springboot-test-driven-development`, `springboot-security`.

**Files:** create `GameRecordingService`, `GameRecordingServiceImpl` (D5 steps 1, 3, 5–9, step 5 already with the location after the flush; D6), `ParticipationRule` (D5 step 3: `static ParticipationRule of(GameMetadataRequest)` → `record ParticipationRule(ParticipationType type, Integer maxTeamSize)`), `InvalidSportConfigException`, `GameRecordingController` (D7, D17's `recordedBy`), `BlockedUserRedaction` (move from `GameParticipantController`), the DTOs and converter of the file map, `LogGameRequest`/`LogGameSideRequest`/`GamePlayerRequest` (service-side records mirroring the inputs: `GamePlayerRequest(Long userId, String newGuestName)`); modify `GameGraphQLDto`, `GameToGameGraphQLDto`, `InvalidInputError` (D7 codes except the three of Task 6), `WebConfiguration`; `G:` lines marked T3. Tests: `GameRecordingServiceImplTest`, `ParticipationRuleTest`, `GameRecordingControllerGraphQlTest`, `GameRecordingIntegrationTest` (create), `GameToGameGraphQLDtoTest`, `InvalidInputErrorTest`.

**Interfaces:**
- Produces `Game GameRecordingService.logGame(LogGameRequest request, PlaygroundPrincipal principal)`; `Optional<Game> findLoggedGame(Long recorderId, UUID requestId, PlaygroundPrincipal principal)` (declared here, built in Task 4).
- `LogGameRequest(UUID requestId, SportType sportType, GameMetadataRequest metadata, GameStart start, List<LogGameSideRequest> sides, String description, Location location, GameVisibility visibility)`; `LogGameSideRequest(String name, List<GamePlayerRequest> players, ParticipantMetadataInputGraphQLDto score)`.
- Produces in `GameRecordingIntegrationTest` (reused by Tasks 4–8, 10–14): `record Account(HttpGraphQlTester tester, Long id)`; `Account account(String sub)`; `String logTennisSingles(Account logger, LogSide one, LogSide two, boolean withScore)`; `String logBasketball(Account logger, LogSide one, LogSide two, boolean withScore)`; `LogSide me()`, `LogSide guest(String name)`, `LogSide named(String teamName, LogSide... players)`; `Map<String,Object> logGameRaw(Account, String inputJson)` returning the payload's `__typename`, `code`, `field`, `game.id`.

- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingServiceImplTest (mocks; fixed Clock)
@Test void anonymousOrDeniedCreate_throwsAccessDenied_savesNothing() { }               // catches: authorization after writes
@Test void saves_complete_logged_selfReport_withRecording() { }                         // status, origin, mode, recordedAt = clock, recordedById, requestId
@Test void withoutScores_scoreRecordedFalse_andNoMetadataUpdate() { }
@Test void withScores_scoreRecordedTrue_updatesBothSides() { }
@Test void scoreOnOneSideOnly_isScoreIncomplete_atTheMissingSide() { }                  // catches: one-sided score accepted
@Test void otherUserId_isAccountsNotSupported_beforeAnyAccountOrBlockLookup() { }
  // verifyNoInteractions(playgroundUserRepository, locationService); verify(gameRepository, never()).saveAndFlush(any());
  // the service has no FollowService in B2a-1, so no block lookup can run
  // (the replay lookup Task 4 adds is the one gameRepository call allowed before step 3)
@Test void callerTwice_isDuplicatePlayer_atTheSecondOccurrence() { }
@Test void visibilityPublicOrProtected_isVisibilityNotAllowed() { }                     // 1a
@Test void singlesSideWithTwoPlayers_isSideSize() { }
@Test void singlesSideWithAName_isNameNotAllowed() { }
@Test void doublesSideWithThreeGuests_isSideSize() { }                                  // guests count toward the doubles cap
@Test void teamSideWithoutNameOrPlayers_isSideEmpty() { }
@Test void teamSideNamedWithNoPlayers_isAccepted() { }
@Test void basketballSideWith50Guests_isAccepted() { }                                  // guests do not count where there is no cap
@Test void metadataIllegalArgument_becomesInvalidSportConfigException() { }
@Test void scoreArmForAnotherSport_isInvalidScore_atThatSide() { }
@Test void guests_areOrganizerGuests_ownedByTheCaller_nameStripped() { }               // catches: RSVP source, owner = null
@Test void guestNameOfIdeographicSpaces_isNameBlank_nothingSaved() { }                  // "　　" and "\u001C": catches: ASCII-only blank check
@Test void sideNameOfIdeographicSpaces_isNameBlank() { }
@Test void sideName_isStoredStripped() { }
@Test void formatRefusal_happensBeforeAnyInsert() { }                                    // singles side with a name: verify(gameRepository, never()).saveAndFlush(any())
@Test void location_isSavedAfterTheGameIsFlushed() { }                                   // InOrder(gameRepository.saveAndFlush, locationService.saveLocation)
@Test void loggerNotListed_ownsTheGame_butIsOnNoSide() { }
@Test void neverPublishesAGameStartedEvent() { }                                        // verifyNoInteractions(gameEventPublisher)

// ParticipationRuleTest
@Test void everyFormatOfEverySport_matchesItsMetadataEntity() { }                       // tennis/pickleball SINGLES, DOUBLES; basketball, football, volleyball formats; baseball
  // catches: the pre-insert rule drifting from what createGameMetadata stores

// GameRecordingControllerGraphQlTest
@Test void logGame_returnsLogGameResponse() { }
@Test void logGame_invalidInput_mapsToInvalidInputErrorWithFieldAndCode() { }
@Test void logGame_invalidSportConfig_mapsToInvalidSportConfigError() { }
@Test void logGame_unrelatedIllegalArgument_isTopLevelBadRequest_notASportError() { }  // catches: createGame's catch-all copied
@Test void logGame_requestIdNotAUuid_isBadRequest_serviceNotCalled() { }
@Test void logGame_threeSides_isBadRequest() { }
@Test void logGame_guestName51_isBadRequest() { }
@Test void logGame_guestNameOnlySpaces_reachesTheService() { }                          // blank is NAME_BLANK (service), not a shape rule
@Test void logGame_caption1001_isBadRequest() { }
@Test void logGame_anonymous_isUnauthorized() { }
@Test void recording_recordedBy_blockedUser_isRedactedToId() { }

// GameRecordingIntegrationTest (real DB, Cerbos)
@Test void logGame_basketball_meAndGuests_withScore_readsBack() { }
  // game { gameStatus COMPLETE origin LOGGED startDay startDate scoreRecorded recording { recordedBy { id } recordedAt }
  //        statEntryMode SELF_REPORT visibility PRIVATE participants { … roster guests metadata } viewerCan { join invite start end } }
@Test void logGame_singles_meVsGuest_noScore_scoreRecordedFalse_setScoresStayZero() { }
@Test void logGame_singles_twoGuests_loggerNotOnASide() { }                              // Review Focus 4
@Test void logGame_dateOnly_kiritimati_rowPassesTheCheck() { }                           // Review Focus 1 end to end (Clock is real: send today in that zone)
@Test void logGame_timed_startDayNull_startDateEqualsAt() { }
@Test void logGame_futureDate_isDateInFuture_nothingSaved() { }                          // count of game rows unchanged
@Test void logGame_otherAccount_isAccountsNotSupported_nothingSaved() { }
@Test void logGame_guestNameOfIdeographicSpaces_isNameBlank_notABadRequest() { }        // end to end: typed error, no row, no 500
@Test void logGame_withANewLocation_savesIt() { }
@Test void logGame_inOrganizedByMeAndMyGames_inOwnUserIdListOnlyIfTheLoggerPlayed() { }
@Test void logGame_strangerCannotReadIt_sameAnswerAsAPrivateGame() { }                   // 1a: PRIVATE only
@Test void logGame_loggerCanSaveOwnStats_selfReport() { }                                // basketball, saveBasketballStats for self
```

- [ ] **Step 2: RED** (`--tests "com.wilton.playground.core.service.impl.GameRecordingServiceImplTest" --tests "com.wilton.playground.core.controller.GameRecordingControllerGraphQlTest" --tests "com.wilton.playground.integration.GameRecordingIntegrationTest" --tests "com.wilton.playground.core.controller.converter.GameToGameGraphQLDtoTest" --tests "com.wilton.playground.common.controller.dto.error.InvalidInputErrorTest"`, log `t3-red.log`) after adding the SDL and empty stubs.
- [ ] **Step 3: Implement** D5 (without steps 2 and 4), D6, D7, D17 and the T3 schema lines. Add `ParticipationRuleTest` and `--tests "com.wilton.playground.core.service.impl.ParticipationRuleTest"` to the Step 2 and Step 4 commands.
- [ ] **Step 4: GREEN** (`t3-green.log`) plus `--tests "com.wilton.playground.configuration.graphql.SchemaConventionsTest" --tests "com.wilton.playground.ModularityTests" --tests "com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest"`. Full suite (`t3-all.log`).
- [ ] **Required mutation:** in D5 step 3 let a doubles side hold `maxTeamSize + 1` players → `doublesSideWithThreeGuests_isSideSize` fails.
- [ ] **Step 5: Commit** `feat(game): logGame saves a played game with the logger and guests`.

### Task 4: `logGame`: replay, concurrent duplicates and the hourly limit

**Seat:** database-reviewer. Load `postgres-patterns`, `jpa-patterns`, `springboot-test-driven-development`.

**Files:** `GameRepository` (`findByResultRecordedByIdAndRecordRequestId(Long, UUID): Optional<Game>`, `countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(Long, GameOrigin, Instant): long`); `GameRecordingServiceImpl` (D5 steps 2 and 4 with the replay read check, D9, `findLoggedGame` with the same check); `GameRecordingController` (D8 catch). Tests: `GameRecordingServiceImplTest`, `GameRecordingControllerGraphQlTest`, `GameRepositoryTest`, `GameRecordingIntegrationTest`, `GameRecordingConcurrencyIntegrationTest` (create).

- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingServiceImplTest
@Test void replay_returnsTheSavedGame_beforeValidationAndRateLimit() { }
  // existing game for (caller, requestId); request has a future date → returns it; verify(gameRepository, never()).count…
  // catches: replay after validation
@Test void replay_lookupIsByTheCaller_notTheRequestIdAlone() { }                          // another recorder's id never matches
@Test void replay_unreadableGame_isAccessDenied() { }                                     // gameService.isReadable → false; catches: replay without a read check
@Test void findLoggedGame_unreadableGame_isAccessDenied() { }                             // the D8 re-read path
@Test void twentiethInTheHour_isAllowed_twentyFirstIsRateLimited_retryAfter3600() { }     // count 19 → ok, 20 → refused
@Test void rateLimit_countsFromClockMinusOneHour_loggedOnly() { }                         // argument captor

// GameRecordingControllerGraphQlTest
@Test void uniqueViolationOnRecordRequestIndex_returnsTheReReadGame() { }
@Test void uniqueViolationOnAnotherConstraint_isRethrown() { }                            // catches: catching every DataIntegrityViolationException
@Test void uniqueViolation_reReadEmpty_isRethrown() { }

// GameRepositoryTest
@Test void findByResultRecordedByIdAndRecordRequestId_findsOnlyThatRecorder() { }
@Test void countBy…_excludesPlannedGamesAndOlderThanTheBound() { }

// GameRecordingIntegrationTest
@Test void replay_sameRequestId_returnsTheSameGameId_oneRow() { }
@Test void replay_afterTheHourlyLimitIsReached_returnsTheSavedGame() { }                  // Review Focus 3: log 20, retry the 20th → its id; a 21st new → RateLimitedError
@Test void replay_ofARefusedRequest_createsTheGameOnceFixed() { }                         // first call DATE_IN_FUTURE, same id with a valid date → saved
@Test void replay_afterTheRecorderLostReadAccess_isRefused() { }
  // Dev logs (did not play), transfers ownership to Fay, Fay removes Dev as editor; Dev replays R → top-level FORBIDDEN,
  // no game data in the response

// GameRecordingConcurrencyIntegrationTest (GameRowLockGate recipe: holder transaction + pg_blocking_pids)
@Test void concurrentDuplicate_withANewLocation_secondCallWaits_thenReturnsTheFirstGame() { }
  // holder: one TransactionTemplate inserts a location row for address A and the logged game row for (caller, requestId)
  // referencing it, through JdbcTemplate, and holds. HTTP logGame with the same requestId AND location A blocks
  // (seen in pg_blocking_pids, waiting on game_record_request_uidx); the holder commits → the response is the holder's
  // game id; one game row for (caller, requestId), one location row for A.
  // catches: saveLocation before saveAndFlush (the loser then fails on location_address_uq and is rethrown)
@Test void concurrentDuplicate_holderRollsBack_secondCallSavesItsOwnGame() { }
```

- [ ] **Step 2: RED** (the five classes, log `t4-red.log`).
- [ ] **Step 3: Implement** D5 steps 2 and 4, D8, D9.
- [ ] **Step 4: GREEN** (`t4-green.log`) plus `--tests "com.wilton.playground.RepositoryQueryNamingConventionsTest"`. Full suite (`t4-all.log`).
- [ ] **Required mutations:** in the controller catch, drop the constraint-name test → `uniqueViolationOnAnotherConstraint_isRethrown` fails; move `saveLocation` back before `saveAndFlush` → `concurrentDuplicate_withANewLocation_…` fails (an error instead of the first game).
- [ ] **Step 5: Commit** `feat(game): logGame is idempotent per request id and limited to 20 an hour`.

### Task 5: Recorded games are closed to joining and to other accounts

**Seat:** design. Load `cerbos-patterns`, `springboot-security`, `springboot-test-driven-development`.

**Files:** `P:team_instance.yaml`, `P:individual_participant.yaml` (D11) and both `_test.yaml` suites (every existing resource fixture gains `game_recorded: false`; new fixtures `pubSelf9Recorded`, `privSelf7Recorded`); `ResourceAttributeEnrichers` (D11); `GameAuthScope`, `GameAuthRow`, `GameRepository.findAuthRowsByIdIn` (select `g.resultRecordedAt as resultRecordedAt`), `RosterResources` (D10, D11); `UserRosterCommands` (D10, its constructor gains `IndividualParticipantRepository`); `IndividualParticipantRepository` (`countByGame_Id`); `GameCapabilityServiceImpl.toCapabilities` (`join`, D11). Tests: the two suites, `ResourceAttributeEnrichersTest`, `GameAuthScopeTest`, `UserRosterCommandsTest`, `GameCapabilityServiceImplTest`, `IndividualParticipantRepositoryTest`, `RecordedGameGuardsIntegrationTest` (create).

- [ ] **Step 1: Write the failing tests.**

```yaml
# team_instance_test.yaml: pubSelf9Recorded (as pubSelf9, game_recorded: true): stranger 9 add_user → DENY; owner add_user → ALLOW
# privSelf7Recorded (accepted invitee 7, PRIVATE, recorded): invitee add_user → DENY
# pubSelf9NoRecordedAttr (game_recorded missing): stranger 9 add_user → DENY          # has() fails closed
# individual_participant_test.yaml: the same three for create
```

```java
// ResourceAttributeEnrichersTest
@Test void teamInstanceContext_writesGameRecorded() { }
@Test void individualParticipantContext_writesGameRecorded() { }
// GameAuthScopeTest
@Test void ofGame_andOfRow_agreeOnRecorded() { }                                          // row with resultRecordedAt set → true
// UserRosterCommandsTest
@Test void recordedGame_ownerAddsAnotherAccount_playerNotAddable_withTheseIds_beforeTheBlockQuery() { }
  // verify(followService, never()).blockedAmong(any(), any())   catches: refusal after the block check (block oracle)
@Test void recordedGame_ownerNotOnASide_addsThemselvesToOneTeam_isDelegated() { }
@Test void recordedGame_ownerOnTeam1_addsThemselvesToTeam2_playerNotAddable() { }      // P13; catches: caller exempt from every recorded rule
@Test void recordedGame_ownerOnASide_createsATeamWithThemselves_playerNotAddable() { }
@Test void recordedSingles_ownerWithARow_addsThemselvesAgain_playerNotAddable() { }     // a typed refusal, not a unique-index 500
@Test void recordedSingles_twoRows_ownerAddsThemselves_playerNotAddable() { }           // §5.1: no third singles side
@Test void recordedGame_selfAddRules_runAfterAuthorization() { }                          // a stranger gets FORBIDDEN, not PlayerNotAddable
@Test void recordedGame_unauthorizedCaller_getsForbidden_notPlayerNotAddable() { }       // order: authorize first
@Test void plannedGame_unchanged_addIsDelegated() { }                                     // guard: a planned singles game may get a third row as today
@Test void updateTeamInstances_mixedPlannedAndRecorded_refusesOnlyTheRecordedAdds() { }
// IndividualParticipantRepositoryTest
@Test void countByGame_Id_countsEveryRowOfThatGame() { }
// GameCapabilityServiceImplTest
@Test void join_falseOnARecordedGame_forAManagerNotOnASide_teamAndSingles() { }         // catches: join left to Cerbos (R26)
@Test void join_unchangedOnAPlannedCompleteGame_forAManagerNotOnASide() { }              // guard: today's behaviour kept on planned games

// RecordedGameGuardsIntegrationTest. Fixtures: a logged basketball game with the logger alone on team 1; a guests-only
// logged basketball game; a logged tennis singles game logger vs guest; a "didn't play" tennis singles game (two guests).
// Requirement lines covered: S5 (nobody can join; no Join for anyone), P11–P12 until B2a-2 (no other account),
// P13 (nobody on both sides), §5.1 (singles: one person per side).
@Test void owner_addUserToTeamInstance_otherAccount_playerNotAddable() { }                // P11 interim
@Test void owner_addGameParticipant_otherAccount_playerNotAddable() { }
@Test void owner_updateGameParticipant_rosterWithAnotherAccount_playerNotAddable() { }
@Test void owner_createTeamWithAnotherAccount_playerNotAddable() { }
@Test void ownerOnTeam1_addsThemselvesToTeam2_playerNotAddable() { }                      // P13
@Test void ownerNotOnASide_guestsOnlyBasketball_addsThemselvesToTeam2_succeeds() { }
@Test void owner_addsThemselvesAsAThirdSinglesSide_playerNotAddable() { }                // §5.1, Review Focus 4
@Test void editor_addsThemselvesToALoggedGameAlreadyOnASide_playerNotAddable() { }       // P13 for editors
@Test void owner_addGuestToTeamInstance_succeeds_guestIsOrganizer() { }
@Test void stranger_selfJoin_isForbidden() { }                                            // PRIVATE in 1a; Task 14 repeats on PUBLIC
@Test void viewerCanJoin_isFalse_forAnOwnerAndAnEditorNotOnASide() { }                    // S5; on the "didn't play" singles game and the guests-only basketball game
```

- [ ] **Step 2: RED** — Cerbos compile (log `t5-cerbos-red.log`, both suites named, `exit=4` with the recorded cases), then the Java tests (`t5-red.log`).
- [ ] **Step 3: Implement** D10, D11 (including `toCapabilities`' `join` conjunct and `IndividualParticipantRepository.countByGame_Id(Long gameId): long`).
- [ ] **Step 4: GREEN** — Cerbos compile `exit=0` (`t5-cerbos-green.log`); the Java tests plus `--tests "com.wilton.playground.integration.RosterTargetBindingIntegrationTest" --tests "com.wilton.playground.integration.DirectAddAdmissionIntegrationTest" --tests "com.wilton.playground.core.service.impl.GameCapabilityServiceImplTest" --tests "com.wilton.playground.integration.GameViewerCanIntegrationTest" --tests "com.wilton.playground.RepositoryQueryNamingConventionsTest"` (`t5-green.log`). Full suite (`t5-all.log`).
- [ ] **Required mutations (three, one per layer):** drop the `game_recorded` line from the PUBLIC `add_user` rule → the suite's `pubSelf9Recorded` case fails (`exit=4`); skip D10's recorded refusal in `UserRosterCommands` → `owner_addUserToTeamInstance_otherAccount_playerNotAddable` fails; drop `&& !game.isRecorded()` from `join` → `viewerCanJoin_isFalse_forAnOwnerAndAnEditorNotOnASide` fails.
- [ ] **Step 5: Commit** `feat(game): nobody joins a recorded game, and only the caller can be put on one for now`.

### Task 6: Recorded-game guards on finalize, `updateGame` and the score

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`.

**Files:** `GameLifecycleServiceImpl.finalizeGameResults`, `GameCapabilityServiceImpl.toCapabilities` (D12); `GameServiceImpl.updateGame`, `GameController.updateGame` (D12); `GameParticipantServiceImpl.validateStatEntryModeForScoreUpdate` (D13); `InvalidInputError` (three codes); `G:` lines marked T6. Tests: `GameLifecycleServiceImplTest`, `GameCapabilityServiceImplTest`, `GameServiceImplTest`, `GameControllerGraphQlTest`, `GameParticipantServiceImplTest`, `RecordedGameGuardsIntegrationTest`.

- [ ] **Step 1: Write the failing tests.**

```java
// GameLifecycleServiceImplTest
@Test void finalize_recordedGame_invalidTransition_nothingSaved() { }
@Test void finalize_plannedCompleteGame_unchanged() { }                                    // guard
// GameCapabilityServiceImplTest
@Test void finalizeResults_falseOnARecordedGame_trueOnAPlannedCompleteOne() { }
// GameServiceImplTest, @Nested UpdateGame
@Test void recorded_startDate_isStartNotEditable_nothingApplied() { }
@Test void recorded_statEntryModeOpen_isFixed() { }
@Test void recorded_statEntryModeSelfReport_isANoOp_withOtherFields() { }                  // Review-style edge: location also applied
@Test void logged_visibilityPublicOrProtected_isNotAllowed_1a() { }
@Test void recorded_description1001_isTooLong_1000Accepted() { }
@Test void planned_noneOfTheseRulesApply() { }                                             // guard: PROTECTED, OPEN, 5000-char description
@Test void recorded_rulesRunAfterAuthorization() { }                                       // non-manager gets AccessDenied, not InvalidInput
// GameControllerGraphQlTest
@Test void updateGame_invalidInput_mapsToInvalidInputError() { }
// GameParticipantServiceImplTest
@Test void recordedSingles_playerUpdatesOwnScore_isForbidden() { }
@Test void recordedSingles_ownerOrEditorUpdatesScore_isAllowed() { }
@Test void plannedSelfReportSingles_playerUpdatesOwnScore_stillAllowed() { }              // guard (Q2 of the design open)

// RecordedGameGuardsIntegrationTest
@Test void finalizeGameResults_onALoggedGame_invalidGameStatusTransitionError() { }
@Test void startEndCancelUnfinalize_onALoggedGame_allRefused() { }                         // guards
@Test void sendGameInvitation_onALoggedGame_gameCompleteError() { }                        // guard
@Test void updateGame_onALoggedGame_eachRuleReturnsItsCode() { }
```

- [ ] **Step 2: RED** (`t6-red.log`). **Step 3: Implement** D12, D13 and the T6 schema lines. **Step 4: GREEN** (`t6-green.log`) plus `--tests "com.wilton.playground.integration.GameIntegrationTest" --tests "com.wilton.playground.integration.GameViewerCanIntegrationTest"`; full suite (`t6-all.log`).
- [ ] **Required mutation:** run the `updateGame` rules after the field setters → `recorded_startDate_isStartNotEditable_nothingApplied` fails (the start date was already changed on the managed entity).
- [ ] **Step 5: Commit** `feat(game): recorded games cannot be finalized, re-dated, opened to other stat modes, or re-scored by players`.

### Task 7: The score flag and the singles game lock

**Seat:** database-reviewer. Load `postgres-patterns`, `jpa-patterns`.

**Files:** `GameWriteGate.GameParentLock.standaloneGameIds()`; `GameParticipantServiceImpl` four score paths (D14); `GameRepository.findWithLockById` Javadoc (D14). Tests: `GameParticipantServiceImplTest`, `GameRecordingIntegrationTest`, `GameRowLockSemanticsIntegrationTest` (extend).

- [ ] **Step 1: Write the failing tests.**

```java
// GameParticipantServiceImplTest
@Test void updateIndividualParticipant_standalone_locksTheGameBeforeLoadingTheParticipant() { }   // InOrder(gameRepository.findWithLockById, individualParticipantRepository.findWithGameById)
@Test void updateIndividualParticipant_groupGame_takesNoGameLock() { }                             // catches: universal lock (design DB-I3)
@Test void updateIndividualParticipants_locksStandaloneGamesInIdOrder_only() { }
@Test void scoreUpdate_onAnUnscoredRecordedGame_setsScoreRecorded() { }                            // team and singles
@Test void scoreUpdate_onAScoredGame_neverTouchesTheFlag() { }                                     // Game mock: verify(game, never()).setScoreRecorded(anyBoolean())
@Test void nameOnlyTeamUpdate_leavesTheFlagFalse() { }                                              // metadata omitted
@Test void wrongSportArm_flagStaysFalse() { }                                                       // IAE before the flag
// GameWriteGate test
@Test void standaloneGameIds_excludesLeagueAndGroupGames() { }

// GameRecordingIntegrationTest
@Test void unscoredLog_ownerAddsScore_scoreRecordedTrue() { }
@Test void unscoredLog_addingATeamSide_staysFalse() { }
// GameRowLockSemanticsIntegrationTest
@Test void singlesScoreUpdate_onAStandaloneGame_waitsOnTheGameLock() { }                           // holder locks the game; the HTTP update blocks
@Test void singlesScoreUpdate_onAGroupGame_doesNotWaitOnTheGameLock() { }                          // guard
```

- [ ] **Step 2: RED** (`t7-red.log`). **Step 3: Implement** D14. **Step 4: GREEN** (`t7-green.log`) plus `--tests "com.wilton.playground.integration.GameLockConcurrencyIntegrationTest" --tests "com.wilton.playground.integration.ArchivedGameWriteFreezeIntegrationTest"`; full suite (`t7-all.log`).
- [ ] **Required mutation:** take the singles game lock after `findWithGameById` → `updateIndividualParticipant_standalone_locksTheGameBeforeLoadingTheParticipant` fails.
- [ ] **Step 5: Commit** `feat(game): a score update marks an unscored recorded game as scored, under the game lock`.

### Task 8: The feed's recorder block, and query plans

**Seat:** database-reviewer. Load `postgres-patterns`, `docker-patterns`.

**Files:** `FollowingActivityFeedServiceImpl.OWNER_NOT_IN_A_BLOCK` (D15); `G:schema.graphqls` (`followingActivityFeed` doc, T8 line). Tests: `FeedIntegrationTest` (`@Nested RecordedGames`). Scratch: `.superpowers/sdd/plan-B2a-1/explain/`.

- [ ] **Step 1: Write the failing test.**

```java
@Test void gameRecordedByABlockedUser_ownedBySomeoneElse_absentFromTheViewersFeed() {
  // R logs a PRIVATE basketball game (R on team 1, team 2 named "B"); R makes V an editor; V adds themselves to team 2
  // (a manager adding themselves is allowed, D10); R transfers ownership to F (R stays editor); V blocks R.
  // V plays, so the game reaches V's own feed and passes the PRIVATE check; its owner F is not in a block with V.
  // Expected: absent.   catches: D15's recorder line missing (the owner-block clause alone lets it through)
}
@Test void loggedGameTheViewerPlaysIn_noBlock_present() { }                                     // guard
```
- [ ] **Step 2: RED** (`t8-red.log`). **Step 3: Implement** D15 and the T8 line. **Step 4: GREEN** with `FeedIntegrationTest` (`t8-green.log`); full suite (`t8-all.log`).
- [ ] **Step 5: Query plans.** Recipe of B1 Task 6 with its scripts (`/home/kevinlee/workspace/playground/playground-backend/.superpowers/sdd/archive/b1/explain/load.sh`, `seed.sql`): container `b2a1-explain-pg` from `postgis/postgis:18-3.6`, V1 of this branch, the 10× seed, then `seed-b2a1.sql` (new, scratch) turning 5% of standalone games into logged ones that satisfy the CHECKs (COMPLETE, SELF_REPORT, PRIVATE, recording set), with user 1 the recorder of 30 of them, and **20 more logged games on which the dense viewer (user 1) plays on a side, owned by an unblocked user and recorded by users in viewer 1's block set `{900..904}`**; `VACUUM ANALYZE` (so the visibility map is set for index-only scans). `EXPLAIN (ANALYZE, BUFFERS)` of:
  - replay: `SELECT * FROM game WHERE result_recorded_by_id = 1 AND record_request_id = '<uuid>'` → **expected** `Index Scan using game_record_request_uidx`, both columns in `Index Cond`;
  - rate limit: `SELECT count(*) FROM game WHERE result_recorded_by_id = 1 AND origin = 'LOGGED' AND result_recorded_at > now() - interval '1 hour'` → **expected** `Index Only Scan using game_record_request_uidx`, `Index Cond (result_recorded_by_id = 1)`, the rest as `Filter`, `Heap Fetches: 0`;
  - the two above again as generic plans (`SET plan_cache_mode = force_generic_plan; PREPARE … ; EXPLAIN (ANALYZE, BUFFERS) EXECUTE …`), since the application binds parameters → **expected** the same partial index chosen;
  - the feed page 1 for the dense viewer, **before and after D15 in this same session** (the committed `FEED_QUERY` with today's `OWNER_NOT_IN_A_BLOCK`, then with D15's second line) → **expected** the same node types (no JIT: top-level cost under `jit_above_cost`, or `Inlining false, Optimization false`; hashed SubPlans), one more `Filter` term, time within 10% of the same-session "before"; and the full result (no `LIMIT`) of "after" equals "before" minus exactly the 20 seeded games recorded by blocked users.
  Pass: all as expected. Otherwise stop and report. `docker rm -f b2a1-explain-pg`.
- [ ] **Required mutation:** drop the second line of D15 → `gameRecordedByABlockedUser_ownedBySomeoneElse_absentFromTheViewersFeed` fails.
- [ ] **Step 6: Commit** `feat(feed): leave out games recorded by someone in a block with the viewer`.

### Task 9: B2a-1a ready gate

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure `spotlessApply`, commit `style: apply spotless`.
- [ ] **Step 2:** full suite once (`1a-all.log`); record totals. Cerbos compile `exit=0` naming both suites.
- [ ] **Step 3: Scope checks** (from the `cd` prefix, base = `base-1a.txt`):
  - `git diff $(cat …/base-1a.txt) --name-only -- src/main` equals the 1a file map;
  - `git diff … -- src/main | grep -nE "^\+.*log\.(trace|debug|info|warn|error)"` → exactly the one `"Game {} logged"` line;
  - `git diff … -- src/main | grep -nE "^\+\s*(//|/\*|\*|#)"` → only the `findWithLockById` Javadoc lines and SDL `"""` lines (no `#`);
  - `grep -rn "createGuestParticipant(" src/main/java` → five-argument calls only;
  - `grep -n "share_token\|link_access" src/main/resources/db/migration/V1__initial_schema.sql cerbos/policies/*.yaml` → nothing (1b).
- [ ] **Step 4: Diff review:** D5 order in `logGame` (replay with its read check; every input rule, names and format included, before the first insert; the game flushed before the location); D10 refusals after authorization and before the block query; `join` false on recorded games; D12 rules before any setter; D14 lock before load; SDL equals §"GraphQL schema diff" 1a.
- [ ] **Step 5: PR description:** goal; the split and that 1b follows; "DB change: V1 edited (dev DB reset; Flyway refuses an old dev database until it is recreated)"; verification counts; behaviour changes (1a); exact SDL diff (1a); D1–D17 one line each; the D8 English-locale assumption; the Task 8 plans in `<details>`; "Not in this pull request". No `.claudedoc` links; the Claude Code line last.

---

## B2a-1b — Logged games: out of Discover, and Anyone with the link

Starts after B2a-1a is merged and pulled. Until Task 14, `logGame` and `updateGame` accept only PRIVATE for a logged game (Task 10 widens the CHECK so tests can build PUBLIC rows by hand, but no API path can), so each commit of this branch is safe on its own.

### Task 10: The share token

**Seat:** database-reviewer. Load `postgres-patterns`, `springboot-security`.

**Files:** `V1:` (D3 1b token blocks, and `game_logged_shape` widened to `PUBLIC`/`PRIVATE` now: the API keeps refusing PUBLIC until Task 14, and Tasks 11–13 need hand-built PUBLIC rows); `Game.shareToken` (D2); create `ShareTokens` (D18: `static String newToken()`, `static boolean matches(String stored, String presented)`); `GameRecordingServiceImpl` step 5 sets it. Tests: `GameRecordingSchemaTest` (its `loggedRow()` helper gains a valid token, `ShareTokens.newToken()`, unique per row so tests that insert two logged rows do not trip `game_share_token_uidx`; 1a's `loggedPublic_violates_game_logged_shape` is replaced as below), `GameRecordingConcurrencyIntegrationTest` (the holder's hand-built logged row gains a token, or it fails on `game_share_token_iff_logged` and never blocks), `ShareTokensTest` (create), `GameRecordingServiceImplTest`, `GameRecordingIntegrationTest`. These are every place 1a builds a LOGGED row by hand (D3); the EXPLAIN seed of Task 8 is scratch and is regenerated with tokens in Task 12.

- [ ] **Step 0:** `git switch main && git pull && git switch -c feat/0109-b2a1b-share-link`; record the base in `base-1b.txt`.
- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingSchemaTest
@Test void loggedWithoutToken_violates_game_share_token_iff_logged() { }
@Test void plannedWithToken_violates_game_share_token_iff_logged() { }       // catches: one-way CHECK
@Test void token21Chars_violates_game_share_token_format() { }               // one violation per test (D3, 25P02)
@Test void tokenWithAPlus_violates_game_share_token_format() { }
@Test void duplicateToken_violates_game_share_token_uidx() { }
@Test void loggedPublic_isAccepted_loggedProtected_violatesShape() { }        // replaces 1a's loggedPublic_violates_…
// ShareTokensTest
@Test void newToken_is22UrlSafeCharacters_andDiffersEachCall() { }          // 1,000 calls, no repeat, all match the format regex
@Test void matches_equalOnly_nullOrDifferentLengthIsFalse() { }
// GameRecordingServiceImplTest
@Test void logGame_setsAShareToken() { }
// GameRecordingIntegrationTest
@Test void staleEntitySave_neverChangesTheToken() { }                         // load, updateGame(location), token unchanged in DB
```

- [ ] **Step 2: RED** (`t10-red.log`). **Step 3: Implement.** **Step 4: GREEN** with `GameRecordingSchemaTest`, `GameRecordingConcurrencyIntegrationTest`, `ShareTokensTest`, `GameRecordingServiceImplTest`, `GameRecordingIntegrationTest`, `RecordedGameGuardsIntegrationTest` named in the run (`t10-green.log`); full suite (`t10-all.log`).
- [ ] **Required mutation:** `Base64.getUrlEncoder()` without `withoutPadding()` → `newToken_is22UrlSafeCharacters…` and every logGame integration test (format CHECK) fail.
- [ ] **Step 5: Commit** `feat(game): logged games get a 128-bit share token`.

### Task 11: The read rule, `game(id, token)` and single reads

**Seat:** design. Load `cerbos-patterns`, `springboot-security`, `springboot-test-driven-development`.

**Files:** `P:game.yaml` (D19), create `P:game_test.yaml`; `ResourceAttributeEnrichers.gameReadContext` (D20); `GameVisibilityAttributeMaps.forJpa` (D20); `GameServiceImpl` (`isReadable` overload, `getGameStrict(id, principal, token)`, both maps, `getGames(…, Set<Long>)`), `GameService`; `GameCapabilityServiceImpl` (D20); `GameController.game` (D21); `GameGraphQLDto.linkAuthorized`; `AbstractStatisticService.executeWithGameVisibility` passes `Set.of()` for now; `G:schema.graphqls` (`game` doc and argument, T11). Tests: `game_test.yaml`, `GameReadPlanProbeIntegrationTest` (create, Step 1), `ResourceAttributeEnrichersTest`, `GameVisibilityAttributeMapsTest`, `GameServiceImplTest`, `GameControllerGraphQlTest`, `LinkReadIntegrationTest` (create).

**Interfaces:** Produces `boolean isReadable(Game, PlaygroundPrincipal, boolean linkAccess)`; `Game getGameStrict(Long id, PlaygroundPrincipal principal, String token)`; `Window<Game> getGames(Set<Long>, Scrollable, PlaygroundPrincipal, BlockedUserContext, Set<Long> linkGrantedGameIds)`; `GameVisibilityAttributeMaps.forJpa(Function<Root<T>, Path<?>>, Set<Long>)`; `GameGraphQLDto.isLinkAuthorized()/setLinkAuthorized(boolean)`. In `LinkReadIntegrationTest`: `String logged(Account logger, GameVisibility v)` (Task 14 adds PUBLIC; until then it writes PUBLIC through `JdbcTemplate`, the one state the API cannot reach yet, and drops that path in Task 14), `String tokenOf(Account member, String gameId)`, `ResponseSpec readGame(HttpGraphQlTester who, String id, String tokenOrNull)`.

- [ ] **Step 1: Establish how Cerbos plans the new condition, before building on it.** With only the policy change in place, add `GameReadPlanProbeIntegrationTest` (real Cerbos through `AbstractIntegrationTest`): `permissionService.planResources(<a signed-in principal>, "game", "read")` and assert the condition's operand tree contains `request.resource.attr.game_origin` under `ne` with value `"LOGGED"` and `request.resource.attr.link_access` under `eq` with value `true`. Log `t11-probe.log`. Outcome `eq`: keep D20's mappings as written, and keep the probe as a regression test. Outcome a bare variable: extend both adapters' `VARIABLE` case to call a `SqlFragmentMapping` / `PredicateMapping` with operator `eq` and value `true`, with one `SqlQueryPlanAdapterTest` and one `JpaQueryPlanAdapter` test, assert the bare form in the probe, and say so in the PR. Any other shape: stop and report.
- [ ] **Step 1b: Write the failing tests.**

```yaml
# game_test.yaml, GameReadLinkSuite. Resources: plannedPublic, loggedPublic(link_access false), loggedPublicLinked(true),
# loggedPrivateLinked(true), loggedPublicNoAttrs (no game_origin, no link_access).
# stranger and anonymous read: plannedPublic ALLOW; loggedPublic DENY; loggedPublicLinked ALLOW; loggedPrivateLinked DENY;
# loggedPublicNoAttrs DENY (fail closed); owner (game_owner_id) read loggedPublic ALLOW; participant read loggedPrivate ALLOW.
```

```java
// GameVisibilityAttributeMapsTest
@Test void linkAccess_emptyGrant_isFalse_nonEmpty_isIdIn() { }
@Test void linkAccess_anyOperatorButEqTrue_throws() { }                       // catches: a mapping that silently allows
@Test void gameOrigin_mapsToTheOriginPath() { }
// GameServiceImplTest
@Test void getGameStrict_validToken_readsWithLinkAccessTrue_marksNothingInTheService() { }
@Test void getGameStrict_wrongOrNullToken_linkAccessFalse() { }
@Test void twoArgumentIsReadable_alwaysPassesLinkAccessFalse() { }            // subscriptions, media guards, cancel
@Test void sqlMap_linkScoped_mapsLinkAccessToTrue_otherwiseFalse() { }
// GameControllerGraphQlTest
@Test void game_withToken_passesItToTheService_marksTheDto() { }
@Test void game_tokenNeverAppearsInAnErrorMessage() { }                       // denial → fixed FORBIDDEN text

// LinkReadIntegrationTest
@Test void stranger_noToken_getsThePrivateGameAnswer() { }                    // FORBIDDEN, same classification/message as a PRIVATE planned game
@Test void stranger_wrongToken_getsThePrivateGameAnswer() { }
@Test void anonymous_noToken_getsThePrivateGameAnswer() { }
@Test void stranger_validToken_readsTheGame_withParticipantsMediaAndMetadata() { }
@Test void anonymous_validToken_readsTheGame() { }
@Test void tokenOfAnotherLoggedGame_opensNothing() { }                        // catches: token looked up globally instead of per id
@Test void member_withAWrongToken_stillReadsTheGame() { }                     // Review Focus 5
@Test void privateLoggedGame_validToken_strangerStillRefused() { }
@Test void plannedPublicGame_unchanged_noTokenNeeded() { }                    // guard
@Test void stranger_validToken_viewerCanAllFalse() { }
@Test void stranger_subscribeGameEvents_refused() { }                         // D25 (WebSocket, recipe WebSocketSubscriptionIntegrationTest)
```

- [ ] **Step 2: RED** — Cerbos compile (`t11-cerbos-red.log`: `GameReadLinkSuite` named, failing cases listed) and Java (`t11-red.log`).
- [ ] **Step 3: Implement** D19, D20, D21 and the T11 lines.
- [ ] **Step 4: GREEN** — Cerbos `exit=0`; Java plus `--tests "com.wilton.playground.integration.GameViewerCanIntegrationTest" --tests "com.wilton.playground.integration.StatisticGameVisibilityIntegrationTest" --tests "com.wilton.playground.integration.GameMediaIntegrationTest" --tests "com.wilton.playground.integration.LeagueAdminGameAccessIntegrationTest"` (`t11-green.log`). Full suite (`t11-all.log`).
- [ ] **Required mutation:** set `linkAccess = token != null` (any token opens) → `stranger_wrongToken_getsThePrivateGameAnswer` fails.
- [ ] **Step 5: Commit** `feat(game): a logged game is open to non-members only through its link`.

### Task 12: Lists, the feed and `Game.shareToken`

**Seat:** database-reviewer. Load `postgres-patterns`, `graphql-best-practice`.

**Files:** `GameQueryBuilder` (D22 Discover exclusion); `GameService.isLinkScoped(QueryGameRequest, PlaygroundPrincipal)`; `GameServiceImpl.getGames(QueryGameRequest, …)` (viewer id only for a real viewer, map choice); `GameController.games` (second-step grant, marks) and the `shareToken` batch mapping (D23); `FeedController` (marks); `GameRepository` (`findMemberGameIds`, `findShareTokenRowsByIdIn`), create `GameShareTokenRow`; `SchemaConventionsTest` allowlist; `G:` T12 lines (`games` doc, `GameFilterInput` doc, `Game.shareToken`, `GameOrigin.LOGGED` doc). Tests: `GameQueryBuilderTest`, `GameServiceImplTest`, `GameControllerGraphQlTest`, `FeedControllerGraphQlTest`, `GameRepositoryTest`, `LinkReadIntegrationTest`, `SchemaConventionsTest`.

- [ ] **Step 1: Write the failing tests.**

```java
// GameQueryBuilderTest
@Test void noPersonClause_appendsOriginPlanned() { }
@Test void viewerWithUserIdMyGamesOrganizedOrInvited_noOriginFilter() { }     // each of the four, flag TRUE
@Test void myGamesFalse_stillExcludesLogged() { }                             // catches: flag presence instead of TRUE
@Test void personFlagsWithoutViewer_stillExcludesLogged() { }                 // anonymous userId list
// GameServiceImplTest
@Test void userIdListForASignedInViewer_isLinkScoped_usesTheLinkedMap() { }
@Test void anonymousUserIdList_nullPrincipal_isNotLinkScoped() { }
@Test void anonymousPrincipalObject_isNotLinkScoped_andSetsNoViewerId() { }  // SecurityUtil.getAnonymousUser(), id −1: catches: "non-null" used as "signed in"
@Test void fourArgumentGetGames_grantsNoLink() { }       // nested Game of invitations, notifications, events: catches: a default grant
// GameControllerGraphQlTest
@Test void games_userIdList_secondStepGrantsTheFirstStepIds_andMarksThem() { }
@Test void games_myGames_secondStepGrantsNothing() { }
@Test void shareToken_markedDto_returnsToken_unmarkedNonMember_null_plannedGame_null() { }
@Test void shareToken_privateLoggedGame_nullEvenForAMember() { }              // D23: no dead links
@Test void shareToken_anonymousUnmarked_null_runsNoMembershipQuery() { }
@Test void shareToken_noLoggedDtos_runsNoQuery() { }                          // catches: an empty IN ()
@Test void sameGameMarkedAndUnmarkedInOneRequest_tokenOnlyOnTheMarkedNode() { }  // games(userId) + Discover alias in one query; catches: value equality on GameGraphQLDto
// FeedControllerGraphQlTest
@Test void feedDtos_areMarked() { }
// GameRepositoryTest
@Test void findMemberGameIds_ownerEditorTeamMemberAndSinglesPlayer_onlyThoseIds() { }
// SchemaConventionsTest: allowlist entry present, test green

// LinkReadIntegrationTest (until Task 14 the PUBLIC logged rows come from the Task 11 helper)
@Test void discover_neverListsLoggedGames_signedInOrAnonymous_anyFilter() { }  // {}, sportType, gameStatus COMPLETE, nearLocation, and anonymous myGames: true (design §9)
@Test void discover_ownLoggedGame_notListed_evenForTheLogger() { }             // S7
@Test void myGames_organizedByMe_listTheLoggersOwnLoggedGame() { }
@Test void userIdList_visibleHistory_listsTheLoggedGame_withItsToken() { }     // path 2
@Test void userIdList_hiddenHistory_empty() { }                                // B1 guard still first
@Test void userIdList_anonymous_noLoggedGame() { }
@Test void userIdList_privateLoggedGame_strangerNotListed() { }
@Test void feed_followerOfAPlayerWithVisibleHistory_seesItWithItsToken() { }   // path 1
@Test void feed_followerOfAPlayerWithHiddenHistory_doesNotSeeIt() { }
@Test void member_seesTheToken_strangerReadingAHiddenHistoryListGetsNothing() { }  // stranger reads games(userId: X) with X's history hidden: empty
```

- [ ] **Step 2: RED** (`t12-red.log`). **Step 3: Implement** D22, D23 and the T12 lines. **Step 4: GREEN** (`t12-green.log`) plus `--tests "com.wilton.playground.integration.GameHistoryPrivacyIntegrationTest" --tests "com.wilton.playground.integration.GameListBlockingIntegrationTest" --tests "com.wilton.playground.integration.FeedIntegrationTest" --tests "com.wilton.playground.integration.GameLocationSearchIntegrationTest" --tests "com.wilton.playground.RepositoryQueryNamingConventionsTest"`; full suite (`t12-all.log`).
- [ ] **Step 5: Query plans** (Task 8's container; the seed regenerated against 1b's V1, every logged row with a token):
  - `findMemberGameIds` with 20 ids for the dense viewer → **expected** three index-driven branches (`game_member_game_user_uq`, `team_instance_game_name_id_idx` + `team_instance_members_pkey`, `individual_participant_game_user_uq`) under `HashAggregate`/`Unique`, under 2 ms;
  - `select id from game where share_token in (…20 tokens…) and origin = 'LOGGED'` → **expected** `Index Scan using game_share_token_uidx`, also as a generic plan (`force_generic_plan`, `PREPARE`);
  - Discover (`games` page 1 without a person clause, Cerbos SQL as the service builds it for a signed-in user) before and after, in the same session → **expected** the same node types with `origin = 'PLANNED'` in a `Filter`, time within 10% of the same-session "before".
  Pass or stop and report; logs in `explain/`.
- [ ] **Required mutation:** in the second step pass `Set.of()` as the grant for `userId` lists → `userIdList_visibleHistory_listsTheLoggedGame_withItsToken` fails (the first step found it, the second drops it).
- [ ] **Step 6: Commit** `feat(game): logged games stay out of Discover and reach strangers only through feeds, player lists and links`.

### Task 13: Stats by token

**Seat:** design. Load `graphql-best-practice`, `springboot-test-driven-development`.

**Files:** ten `*StatsFilterInputGraphQLDto` (+ `@Size(max = 20) Set<@Size(max = 22) String> shareTokens`), ten SDL inputs; ten `*StatsController` query mappings gain `@Valid` on `input` (R27); `GameService.findLinkedGameIds` and its `GameRepository` query; `AbstractStatisticController` (`linkGrants`, marking, `batchMapGame` grant); `AbstractStatisticGraphQLDto.linkGranted`; ten `*StatsService` (six-argument method, five-argument `default`), ten impls, `AbstractStatisticService.getStatistics/executeWithGameVisibility` (D24); ten controllers. Tests: the stats controller tests whose stubs call `getStats`, `StatsShareTokensValidationGraphQlTest` (create), `StatisticGameVisibilityIntegrationTest`, `LinkReadIntegrationTest`.

- [ ] **Step 1: Write the failing tests.**

```java
// StatisticGameVisibilityIntegrationTest, @Nested LoggedGames (basketball, logger with stats saved for self)
@Test void stranger_byGameId_noToken_noRows() { }
@Test void stranger_byGameId_withToken_rows_andGameResolves() { }             // basketballStats { edges { node { game { id } } } }
@Test void stranger_byUserId_loggedGameRowsExcluded_plannedRowsKept() { }      // stats-by-user scraping closed
@Test void stranger_byUserId_withToken_includesOnlyThatGame() { }
@Test void wrongToken_noRows_noError() { }
@Test void stranger_privateLoggedGameToken_noRows() { }                        // only D19's non-PRIVATE conjunct protects this case
@Test void member_noToken_rows() { }                                           // guard
// BasketballStatsControllerGraphQlTest (pattern for the ten)
@Test void basketballStats_passesTheResolvedGrant_andMarksGrantedRows() { }
// StatsShareTokensValidationGraphQlTest: @ParameterizedTest over the ten query names
@ParameterizedTest void twentyOneTokens_isBadRequest_serviceNotCalled(String query) { }   // catches: @Valid missing on any one of the ten
@ParameterizedTest void aTwentyThreeCharacterToken_isBadRequest(String query) { }
@ParameterizedTest void twentyTokensOf22_reachTheService(String query) { }                 // guard
```
  And one `byGameId_withToken` test for each other sport in its existing integration test class (nine), since each controller is wired separately.

- [ ] **Step 2: RED** (`t13-red.log`). **Step 3: Implement** D24 and the SDL lines. **Step 4: GREEN** with every `*StatsIntegrationTest`, `*StatsControllerGraphQlTest`, `StatisticGameVisibilityIntegrationTest`, `AdminStatEntryIntegrationTest` (`t13-green.log`); full suite (`t13-all.log`).
- [ ] **Required mutations:** make `batchMapGame` pass `Set.of()` as its grant → `stranger_byGameId_withToken_rows_andGameResolves` fails with a non-null violation on `game`; remove `@Valid` from one stats query (say `volleyballStats`) → that row of `twentyOneTokens_isBadRequest_serviceNotCalled` fails.
- [ ] **Step 5: Commit** `feat(stats): stats of a logged game are readable with its link token`.

### Task 14: PUBLIC logged games, withdrawing a link, and the read-path matrix

**Seat:** design. Load `springboot-security`, `springboot-test-driven-development`.

**Files:** D5 step 3 and D12 allowed set = `{PUBLIC, PRIVATE}`; D27 (`GameRepository.rotateShareToken`, its call in `GameServiceImpl.updateGame`); `G:` T14 lines (`LogGameInput.visibility`, `UpdateGameInput.visibility`, `Game.shareToken`, `logGame` doc); `LinkReadIntegrationTest` (its PUBLIC rows now come from `logGame`; the `JdbcTemplate` path is deleted). Tests: `GameRecordingServiceImplTest`, `GameServiceImplTest`, `GameRepositoryTest`, `RecordedGameGuardsIntegrationTest`, `LinkReadIntegrationTest`.

- [ ] **Step 1: Write the failing tests.**

```java
@Test void logGame_public_isAccepted_protected_isVisibilityNotAllowed() { }     // service
@Test void updateGame_logged_privateToPublic_accepted_toProtected_refused() { }
@Test void updateGame_loggedPublicToPrivate_rotatesTheToken_underTheGameLock() { }   // InOrder(findWithLockById, rotateShareToken)
@Test void updateGame_loggedPrivateToPublic_orOtherFields_keepTheToken() { }
@Test void updateGame_plannedGameToPrivate_rotatesNothing() { }                  // guard
@Test void plannedGame_protected_stillAccepted() { }                            // guard
// GameRepositoryTest
@Test void rotateShareToken_changesOnlyThatRow_andPassesTheFormatCheck() { }
// LinkReadIntegrationTest
@Test void sharedLink_stopsWorking_afterPrivateAndPublicAgain_newLinkWorks() { }  // Q3/D27: old token → PRIVATE-game answer; members see the new token
  // catches: rotation missing (the old link works again)
// RecordedGameGuardsIntegrationTest
@Test void stranger_selfJoin_onAPublicLoggedGame_isForbidden() { }              // Cerbos game_recorded, now on PUBLIC
@Test void stranger_withToken_cannotJoin_cannotAddMedia_cannotSaveStats() { }
// LinkReadIntegrationTest: every test of Tasks 11–13 now runs on a game created by logGame(visibility: PUBLIC)
```

- [ ] **Step 2: RED** (`t14-red.log`). **Step 3: Implement.** **Step 4: GREEN** with `LinkReadIntegrationTest`, `GameRecordingIntegrationTest`, `RecordedGameGuardsIntegrationTest`, `StatisticGameVisibilityIntegrationTest` (`t14-green.log`); full suite (`t14-all.log`).
- [ ] **Required mutations:** remove the `link_access` term from the `anonymous` read rule only → `anonymous_noToken_getsThePrivateGameAnswer` fails; drop the `rotateShareToken` call → `sharedLink_stopsWorking_afterPrivateAndPublicAgain_newLinkWorks` fails.
- [ ] **Step 5: Commit** `feat(game): "Anyone with the link" logged games; making one private withdraws its link`.

### Task 15: B2a-1b ready gate

- [ ] **Step 1:** `spotlessCheck` (as Task 9).
- [ ] **Step 2:** full suite once (`1b-all.log`); Cerbos compile `exit=0` naming `GameReadLinkSuite` and the two roster suites.
- [ ] **Step 3: Scope checks** (base `base-1b.txt`): main files equal the 1b file map; no new log line (`grep` as Task 9 → no hits); no new comments outside SDL `"""`; `grep -rn "shareToken" src/main/java/com/wilton/playground/core/controller/dto` → only `linkAuthorized` exists, no token property on any DTO; `grep -rn "link_access" src/main/java` → `ResourceAttributeEnrichers`, `GameVisibilityAttributeMaps`, `GameServiceImpl` only; `grep -rn "@Argument [A-Za-z]*StatsFilterInputGraphQLDto" src/main/java` → every line has `@Valid`; `grep -n "equals\|hashCode" src/main/java/com/wilton/playground/core/controller/dto/GameGraphQLDto.java` → nothing.
- [ ] **Step 4: Diff review** against the read-path table below, row by row; SDL equals §"GraphQL schema diff" 1b.
- [ ] **Step 5: PR description:** as Task 9, plus the read-path table, the limits of option B in plain words (design D-L13 "What B does not protect against"), Q1–Q3 with their recorded answers (Q3: what making a game private does to links already shared), Task 12's plans.

---

## Read paths of a game under option B (1b)

"Stranger" = signed in or not, not owner, editor or player. Members read every logged game through the derived-role rule, which this PR does not touch.

| Path | How option B applies | Stranger without the token | Test (task) |
|---|---|---|---|
| `game(id)` | single Cerbos `read`; `link_access` only from a matching token | PRIVATE-game answer (FORBIDDEN) | `stranger_noToken_…`, `anonymous_noToken_…`, `stranger_wrongToken_…` (11) |
| `game(id, token)` | `link_access = matches(token)`; DTO marked | reads it; nested fields trust the DTO | `stranger_validToken_readsTheGame_withParticipantsMediaAndMetadata`, `anonymous_validToken_…` (11) |
| `games` step 1 (SQL plan) | `game_origin` → `g.origin`; `link_access` TRUE only for a signed-in viewer's `userId` list; Discover exclusion unless person-scoped | never in Discover; in X's list only if X's history is visible | `discover_neverListsLoggedGames_…`, `userIdList_…` (12) |
| `games` step 2 (JPA plan) | grant = step-1 ids for `userId` lists, else none | as step 1 | `userIdList_visibleHistory_…` and its mutation (12) |
| Following feed | its own SQL (participation, PRIVATE check, blocks, history); DTOs marked | only through a followed player with visible history | `feed_followerOfAPlayerWithVisibleHistory_…`, `…HiddenHistory_…` (12) |
| Fields **of** `Game` (`participants`, `media`, `metadata`, `members`, `viewer*`) | trust the parent DTO | unreachable without the parent | covered by the `validToken` read (11) |
| `viewerCan` | `link_access = false` | all false | `stranger_validToken_viewerCanAllFalse` (11) |
| Stats by `gameIds` | game plan with grant = ids of matching `shareTokens` | no rows | `stranger_byGameId_noToken_noRows` (13) |
| Stats by `userIds` | same; no tokens → no logged rows | logged rows excluded | `stranger_byUserId_loggedGameRowsExcluded_plannedRowsKept` (13) |
| `XStats.game` | grant = granted rows' game ids | unreachable (no row) | `stranger_byGameId_withToken_rows_andGameResolves` (13) |
| Nested `Game` elsewhere (`GameInvitation.game`, notifications, league notifications, `GameEvent.game`) | `getGames(ids)` with no grant | null | `fourArgumentGetGames_grantsNoLink` (12, unit) |
| `gameEvents(gameId)` subscription | two-argument `isReadable` (no link) | refused | `stranger_subscribeGameEvents_refused` (11) |
| Media writes, `resolveUrl`, cancel, uploads (`isReadable` callers) | no link; members only anyway | "not found" / FORBIDDEN as today | `stranger_withToken_cannotJoin_cannotAddMedia_cannotSaveStats` (14) |
| League/group reads, iCal, season/group game lists | logged games have no league, group or series (`game_logged_shape`) | unreachable | `loggedWithGroup_violates_game_logged_shape` (1) |
| `Game.shareToken` | PUBLIC and (marked DTO or member), else null | null (and the DTO itself is unreachable) | `shareToken_markedDto_…`, `shareToken_privateLoggedGame_nullEvenForAMember`, `member_seesTheToken_…` (12) |
| Replay of `logGame` (D5 step 2) and the D8 re-read | two-argument `isReadable` on the found game | only the recorder can reach it at all; a recorder who lost access gets FORBIDDEN | `replay_afterTheRecorderLostReadAccess_isRefused`, `findLoggedGame_unreadableGame_isAccessDenied` (4) |
| A link handed out before the game was made PRIVATE | the token was replaced (D27) | PRIVATE-game answer, also after the game is PUBLIC again | `sharedLink_stopsWorking_afterPrivateAndPublicAgain_newLinkWorks` (14) |
| Mutation payloads with `game: Game!` | produced only after the mutation's own authorization; members only on a logged game | unreachable | (existing authorization tests) |

## GraphQL schema diff (exact; the web client syncs this)

### B2a-1a

`G:game.graphqls`, after `enum StatEntryMode` [T3]:
```graphql
"""How a game began."""
enum GameOrigin {
  """Created with createGame: planned, then possibly started and ended."""
  PLANNED
  """Created with logGame after it was played."""
  LOGGED
}

"""That a game's result was entered after it was played, and by whom."""
type GameRecording {
  """Null if that account was deleted."""
  recordedBy: User
  recordedAt: DateTime!
}
```

`Game`, after `statEntryMode` [T3]:
```graphql
  """How this game began."""
  origin: GameOrigin!
  """
  The calendar day the game was played, when it was saved without a time; null when the time is known.
  When non-null, show this date as it is in every time zone and never the time part of startDate,
  which then holds the start of this day in the time zone of the person who saved it, for ordering only.
  """
  startDay: Date
  """Null unless the result was entered after the game was played (logGame)."""
  recording: GameRecording
  """False only on a game saved without a score and not scored since. Show "No score recorded" then."""
  scoreRecorded: Boolean!
```

New inputs and payload, after the create-game section [T3]:
```graphql
"""When a game was played, read in timeZone."""
input GameStartInput {
  """The calendar day it was played in timeZone: today back to 2 years ago."""
  date: Date!
  """The exact start, when known. Must fall on date in timeZone and be in the past. Omit for a date-only game."""
  at: DateTime
  """IANA time zone of the person entering the date, for example "America/Chicago". At most 64 characters."""
  timeZone: String!
}

"""One person on a side. Exactly one field."""
input GamePlayerInput @oneOf {
  """An account. For now only your own id; any other returns InvalidInputError ACCOUNTS_NOT_SUPPORTED."""
  userId: ID
  """A new guest, by name: at most 50 characters, stored trimmed; a name of only spaces returns InvalidInputError NAME_BLANK. Anyone who can see the game sees it."""
  newGuestName: String
}

"""The sport and its format: the same options as createGame's metadata."""
input LogGameSportInput @oneOf {
  baseball: CreateBaseballGameMetadataInput
  basketball: CreateBasketballGameMetadataInput
  football: CreateFootballGameMetadataInput
  tennis: CreateTennisGameMetadataInput
  pickleball: CreatePickleballGameMetadataInput
  volleyball: CreateVolleyballGameMetadataInput
}

"""One side of a logged game."""
input LogGameSideInput {
  """
  Team formats only: at most 50 characters, stored trimmed; only spaces returns InvalidInputError NAME_BLANK. A team side needs a name or at least one player.
  A singles side takes no name (InvalidInputError NAME_NOT_ALLOWED).
  """
  name: String
  """Singles: exactly 1. Doubles: 1 or 2, guests included. Other team sports: 0 to 50."""
  players: [GamePlayerInput!]!
  """This side's final score, in the sport's usual fields. Give it for both sides or for neither ("Skip, no score")."""
  score: ParticipantMetadataInput
}

input LogGameInput {
  """A UUID the client generates and keeps for the life of the form. A retry with the same value returns the game the first call saved."""
  requestId: ID!
  sport: LogGameSportInput!
  start: GameStartInput!
  """Exactly 2."""
  sides: [LogGameSideInput!]!
  """Caption, at most 1,000 characters."""
  description: String
  location: LocationInput
  """PRIVATE ("Only people in this game"). Any other value returns InvalidInputError VISIBILITY_NOT_ALLOWED."""
  visibility: GameVisibility!
}

type LogGameResponse {
  game: Game!
}
```

Unions [T3, T6]:
```graphql
union LogGameResult = LogGameResponse | InvalidInputError | InvalidSportConfigError | RateLimitedError
union UpdateGameResult = UpdateGameResponse | GameNotFoundError | InvalidSportConfigError | InvalidDateRangeError | GameReadOnlyError | InvalidInputError
```

`UpdateGameInput` docs [T6] (replacing each field's description):
```graphql
  """On a game whose result was entered after it was played, at most 1,000 characters (InvalidInputError DESCRIPTION_TOO_LONG)."""
  description: String
  """
  Omit to leave the start date unchanged. An explicit null is rejected with a BAD_REQUEST error.
  Not accepted on a game whose result was entered after it was played (InvalidInputError START_NOT_EDITABLE).
  """
  startDate: DateTime
  """If null will not be updated. A LOGGED game accepts only PRIVATE (InvalidInputError VISIBILITY_NOT_ALLOWED)."""
  visibility: GameVisibility
  """If null will not be updated. Fixed at SELF_REPORT on a game whose result was entered after it was played (InvalidInputError STAT_ENTRY_MODE_FIXED)."""
  statEntryMode: StatEntryMode
```

`GameViewerCan.join` [T5]:
```graphql
  """individual_participant:create / team_instance:add_user for the viewer themself; not FINALIZED, CANCELLED or FORFEITED; false on a game whose result was entered after it was played (for everyone, organizers included); false when already a participant, and on team games false unless some team still has room. False when the Game's League or Group is archived."""
```

`GameViewerCan.finalizeResults` [T6]:
```graphql
  """game:update AND gameStatus = COMPLETE AND the result was not entered after the game was played. False when the Game's League or Group is archived."""
```

`AddGuestToTeamInstanceInput.displayName` [T1]:
```graphql
  """1 to 100 characters, not only spaces."""
  displayName: String!
```

`G:schema.graphqls`, `Mutation`, after `createGame` [T3]:
```graphql
  """
  Save a game that was already played, in one step. It is final at once (COMPLETE), never upcoming or live,
  nobody can join it, stats are self-reported, and nobody is notified. All or nothing: on any error nothing is saved.
  At most 20 per hour (RateLimitedError).
  """
  logGame(input: LogGameInput!): LogGameResult!
```

`finalizeGameResults` doc gains the line [T6]:
```graphql
  Returns InvalidGameStatusTransitionError for a game whose result was entered after it was played; such a game is never finalized.
```

`followingActivityFeed` doc, second line becomes [T8]:
```graphql
  Leaves out every game whose owner, or whoever entered its result after it was played, has blocked or been blocked by the current user, including games they play in.
```

### B2a-1b

`G:schema.graphqls` [T11]:
```graphql
  """
  Get a game by ID. A LOGGED game that is PUBLIC opens for someone not in it only with its token (Game.shareToken);
  without it, or with a wrong one, the answer is the same as for a PRIVATE game.
  """
  game(id: ID!, token: String): Game
```
`games` doc gains the line [T12]: `Games created with logGame are returned only to a signed-in viewer, and only when userId, myGames, organizedByMe or invitedToMe is applied.`
`gameEvents` doc gains the line [T11]: `Someone not in a LOGGED game cannot subscribe to it, even with its token.`

`G:game.graphqls`, `Game`, after `scoreRecorded` [T12]:
```graphql
  """
  The secret part of this LOGGED game's link: pass it to game(id, token). Returned while the game is PUBLIC to its owner,
  editors and players, and to viewers who reached it through its link, the Activity Feed or a player's game list; null
  otherwise, while the game is PRIVATE, and on every other game. Anyone who has it can view the game while it is PUBLIC.
  Making the game PRIVATE replaces it: links shared before stop working, also after the game is PUBLIC again.
  """
  shareToken: String
```
(The last sentence lands with D27 in Task 14; Task 12 commits the first three.)
`GameOrigin.LOGGED` [T12]: `"""Created with logGame after it was played. Never listed in Discover; while PUBLIC, someone not in it opens it only with its link."""`
`GameFilterInput` description gains [T12]: `Games created with logGame are returned only to a signed-in viewer, and only when userId, myGames, organizedByMe or invitedToMe is applied.`
`LogGameInput.visibility` [T14]: `"""PUBLIC ("Anyone with the link") or PRIVATE ("Only people in this game"). PROTECTED returns InvalidInputError VISIBILITY_NOT_ALLOWED."""`
`UpdateGameInput.visibility` [T14]: `"""If null will not be updated. A LOGGED game accepts only PUBLIC or PRIVATE (InvalidInputError VISIBILITY_NOT_ALLOWED); changing a LOGGED game from PUBLIC to PRIVATE replaces its link (Game.shareToken), so links shared before stop working."""`
`logGame` doc, first line [T12]: `Save a game that was already played, in one step. It is never listed in Discover.` (the rest unchanged).

`G:statistics.graphqls`, each of the ten `*StatsFilterInput` (`Basketball`, `FootballOffensive`, `FootballDefensive`, `FootballSpecialTeams`, `Pickleball`, `Tennis`, `BaseballBatting`, `BaseballPitching`, `BaseballFielding`, `Volleyball`) [T13]:
```graphql
    """Tokens (Game.shareToken) of LOGGED games to include for a viewer who is not in them. At most 20."""
    shareTokens: [String!]
```

No other type, field, input or union changes.

## Client follow-up

No client change is required by either PR (design §10: W2a waits for B2a-2). W2a may rely on:
- **Schema sync** after each PR (`npm run schema:sync`, committed before `npm test`).
- `logGame` as above: one `requestId` per form; every `InvalidInputError` has a zero-based `field` path into `LogGameInput` and a stable `code` (D7's table) to map to the copy in requirements §14/§16; refusals save nothing.
- `startDay` non-null ⇒ show that date as is, never the time of `startDate`; `recording.recordedBy` may be null; `scoreRecorded: false` ⇒ "No score recorded" and, with `viewerCan.update`, "Add Score".
- The game route accepts `?t=<token>` and passes it to `game(id, token)` and, as `shareTokens: [token]`, to the stats queries; "Copy Link" builds `/game/{id}?t={shareToken}`; links from the feed and from player lists carry the token they return; a page opened by token whose viewer is not on the game (no `viewerGameRole`, not a player) does not subscribe to `gameEvents` (D25).
- `PlayerNotAddableError` from the legacy add mutations on a logged game means "only you and guests for now, and you only once and only on one side" until B2a-2.
- **Today's client subscribes to `gameEvents` on every game page** (`W:src/components/game/live/game-detail-client.tsx:153-155`, `enabled: true`), so the rule above must land in W2a together with `?t=` links, or each link-opened page logs a refused subscription.
- `shareToken` is null while the game is PRIVATE: hide Copy Link then. Making a logged game private replaces its link (D27): the visibility control should say so ("Links you've already shared will stop working").

## Behaviour changes a user could notice (for the PR descriptions)

**B2a-1a**
- New `logGame`: save a played game in one step, private to the people in it, with you and guests, a score or none, dated by day or with a time.
- A game saved this way can't be finalized, re-dated, joined (no Join for anyone, organizers included), or given other players than you and guests yet; an organizer can put themselves on one side only, never on both and never as a third singles player; only its organizers can change a singles score; stats are self-reported.
- Guests added to a team must have names of at most 100 characters (they had no limit).
- The Activity Feed also leaves out games whose result was entered by someone in a block with you.
- Until B2a-1b, a logged (private) game still shows in Discover to its own organizers, as any private game they are in does; B2a-1b removes it (requirement S7). No client offers logging before then.

**B2a-1b**
- "Anyone with the link": a logged game can be public, and someone not in it opens it only with its link, through a player's game list (when that player's history is visible to them), or through their Activity Feed. Without the link it looks like a private game.
- Logged games never appear in Discover, not even to their own players; they appear in My Games and on profiles.
- Stats of a logged game are no longer readable by strangers, by game or by person, without its link.
- Making a logged game private withdraws its link for good: links shared before stop working, also after it is made public again; members see a new link then.
- The statistics queries now validate their input (they did not before): more than 20 share tokens, or a token longer than 22 characters, is a bad request.

## Not in this pull request

- **Other account holders on logged games**, tags, the "added you" notification, self-removal records, stats deletion on removal, the singles "Former player", the stats-save `FOR SHARE` lock (B2a-2).
- **Guest reuse and suggestions** (`guestId`, `me.guests`, the index swap) and the dismissible note (B2b); editing a logged game's start and guests (B2c); `recordGameResult`, `awaitingResult`, `WITHDRAWN` (B3; B3 must also refuse a `logGame` replay of a request id that belongs to a recorded planned game); feed placement by recording time (B4).
- **A "new link" button** (rotation on demand): v1 rotates only when a logged game goes private (D27). A removed editor, and from B2a-2 a player who removed themselves, keeps a working link until then.
- **A third team side on a logged game** created by a manager who is on no side (D10): not a P13 case; B2c's side editing decides.
- **A doubles side beyond its cap through `addGuestToTeamInstance`**: the legacy guest add counts no cap (guests do not count on team games today); `logGame` counts guests toward the doubles cap. B2c's guest editing applies the cap on recorded doubles games.
- **Two concurrent self-adds by the same manager** can both pass D10's unlocked reads; B2a-2 takes the standalone game lock in admission.
- **The find-or-insert race in `LocationServiceImpl.saveLocation`** between two different users creating or logging games at the same new address at the same moment (pre-existing in `createGame`): the second fails with a unique violation. Cure: `INSERT … ON CONFLICT DO NOTHING` and a re-select; its own PR. D5's order already keeps the same-request duplicate away from it.
- **Database error details in framework logs** (Global Constraints, Q4): unchanged here.
- **Hibernate's constraint name under a non-English database locale** (D8): assumed English.
- **"Unreadable" versus "missing"** answers from `game(id)` (DC1): pre-existing for PRIVATE games; ids are sequential.
- **Audit items (a)–(d)** above: (a) is deliberate and harmless today; (b) `GAME_STATUS` sort ignored, (c) WHERE found by substring, (d) one empty condition for two meanings — for the bug queue, one PR each.
- **`addGameEditor` / `transferGameOwnership` without consent or block check** (design R12): can still make someone a manager of a logged game.
- **Stats-by-user and "Show statistics"** (design R9) for planned games: unchanged.
- **The design's R5** (roster replacement and team creation ignore `maxTeamSize`): `logGame` validates its own sides; the legacy paths are unchanged.

## Risks and how the tests cover them

- **K1. A logged game readable by a stranger before the link rule exists.** 1a: `game_logged_shape` (PRIVATE only) and `logGame_strangerCannotReadIt_sameAnswerAsAPrivateGame`; 1b: the CHECK widens in Task 10 but `logGame` and `updateGame` refuse PUBLIC until Task 14, after the read rule (Task 11), and the matrix then runs on `logGame`-made PUBLIC games.
- **K2. Another account reaches a logged game.** `ACCOUNTS_NOT_SUPPORTED` before any lookup; the four `PlayerNotAddable` integration tests; the self-join suites with `game_recorded`; `stranger_selfJoin_onAPublicLoggedGame_isForbidden`.
- **K2b. A logged game loses its shape through the caller's own add** (S5, P13, §5.1). `join` false for everyone (`viewerCanJoin_isFalse_forAnOwnerAndAnEditorNotOnASide`), second side and third singles side refused (`ownerOnTeam1_addsThemselvesToTeam2_…`, `owner_addsThemselvesAsAThirdSinglesSide_…`), with the `join` mutation in Task 5.
- **K3. A refusal leaves half a game, or reaches a CHECK as an untyped 400 and an ERROR log.** Every refusal is an exception inside one transaction; each `…nothingSaved` test counts rows. Every input a CHECK also guards is refused in Java first: region-only zones (`everyRegionZone_dateOnlyStart_isInsideTheCheckWindow`, `fixedOffsetPlus18_…`), Unicode-blank names (`guestNameOfIdeographicSpaces_…`), format rules before the insert (`formatRefusal_happensBeforeAnyInsert`).
- **K4. Duplicate games from retries or double submits.** Replay tests, the two concurrency tests (one with a new location, D5 step 5), the narrow catch and its two mutations; the re-read is clean after rollback (R29).
- **K4b. A replay or re-read discloses a game the caller can no longer read.** D5 step 2 and D8's read check; `replay_afterTheRecorderLostReadAccess_isRefused`.
- **K4c. A recorded group or league game appears later (B3, a bug)** and escapes D13/D14's standalone assumption. `game_recorded_standalone` (D3) and its schema tests.
- **K4d. Hand-built logged rows break at 1b.** Task 10 updates every one (D3), and its GREEN run names the classes.
- **K5. The block oracle returns through the recorded refusal.** D10 runs after authorization and before the block query; `recordedGame_ownerAddsAnotherAccount_…_beforeTheBlockQuery`.
- **K6. A link grant leaks to another fetch.** Grants are explicit sets passed per call; four-argument `getGames` grants nothing (`fourArgumentGetGames_grantsNoLink`); the mapping throws on any form it does not expect; the anonymous principal object is never "signed in" (`anonymousPrincipalObject_isNotLinkScoped_andSetsNoViewerId`); `GameGraphQLDto` keeps identity equality (`sameGameMarkedAndUnmarkedInOneRequest_…`, Task 15 grep).
- **K7. The token leaks, or cannot be withdrawn.** Not on any DTO (Task 15 grep), not in logs or errors (`game_tokenNeverAppearsInAnErrorMessage`), allowlisted in the secrets test with its reason, constant-time compare on the single read, null while PRIVATE, replaced when the game goes private (`sharedLink_stopsWorking_…`).
- **K7b. Unbounded token input on the stats queries.** `@Valid` on all ten and element sizes (`StatsShareTokensValidationGraphQlTest` over the ten).
- **K7c. The plan shape of `link_access` differs from what the mappings expect.** Task 11 Step 1's probe decides before anything is built on it.
- **K8. Deadlock from the new singles lock.** Game-first everywhere the flag can be false; group/league paths unchanged (`…groupGame_takesNoGameLock`); lock semantics tests in Task 7.
- **K9. Time-zone edge days.** Task 2's zone tests and the CHECK's edge tests in Task 1.
- **K10. Query cost.** Task 8 and Task 12 plans with expected shapes and stop rules.

## Review response

Two reviews of this plan ran before any code (`plan-B2a-1-db-review.md`, `plan-B2a-1-adversarial-review.md`, same folder). Both said ready with changes and confirmed the split's two safety claims. Each finding was checked against the code before it was taken. All High and Medium findings are accepted; every Low is accepted, one (db L6) in its second offered form. Overlapping findings are settled once (marked "same as").

| Finding | Disposition | Where now |
|---|---|---|
| DB H1: a concurrent duplicate with a new location fails on `location_address_uq` | Accepted (verified: `LocationServiceImpl.saveLocation` find-or-insert, R25) | D5 step 5 (game flushed before the location), D8; Task 3 `location_isSavedAfterTheGameIsFlushed`; Task 4 `concurrentDuplicate_withANewLocation_…` and its mutation; "Not in this PR" (cross-user race) |
| DB M1 / Adv M2: fixed-offset zones pass and break the date-only CHECK (and log the row) | Accepted, settled once: region ids only | D4 first rule and its "why"; Task 2 `fixedOffsetPlus18_…`, `utcMinus13_…`, `everyRegionZone_…` and the second mutation; Global Constraints (framework logging) |
| DB M2 / Adv L2: names of only Unicode spaces pass `\S` and reach the guest CHECK | Accepted, settled once: strip in the service, `NAME_BLANK`; the DTO pattern is dropped | D5 step 3 and shape rules, D6, D7 (`NAME_BLANK`); schema diff (two docs); Task 3 tests |
| DB M3 / Adv L4: 1b's token CHECK breaks 1a's hand-built logged rows; CHECKs fire in name order | Accepted, settled once | D3 ("CHECK order in tests", the token paragraph); Task 1 helper; Task 10 Files and GREEN run; risk K4d |
| DB M4: "recorded ⇒ standalone" is not enforced | Accepted | D3 `game_recorded_standalone`; DC7; D14; Task 1 two tests; risk K4c |
| DB L1: the rate-limit count reads the heap | Accepted: `INCLUDE (result_recorded_at, origin)` on the request index | D3, D9; Task 8 expects `Index Only Scan` |
| DB L2: Task 8's feed EXPLAIN cannot see D15 and compares across sessions | Accepted | Task 8 Step 5 (seeded blocked recorders, same-session before/after, result difference, generic plans); Task 12 Step 5 (same session, generic plan for the token lookup) |
| DB L3: two violations in one `@DataJpaTest` method | Accepted | Task 1 and Task 10 tests split, one insert each |
| DB L4 / Adv L7: link and person scope keyed on "viewer id set" | Accepted, settled once: a real viewer is non-null and not the anonymous principal; one rule read by both steps | D22; Task 12 `anonymousPrincipalObject_…`; risk K6 |
| DB L5: `findMemberGameIds` needs an empty-set guard | Accepted | D23; Task 12 `shareToken_noLoggedDtos_runsNoQuery` |
| DB L6: the D8 catch depends on an English server message | Accepted in its second form (state the assumption). The locale-independent field is on pgjdbc's `PSQLException`, and the driver is `runtimeOnly` (R28), so using it means a dependency-scope change for a locale no environment uses | D8; Task 9 PR text; "Not in this PR" |
| DB L7 / Adv M1: replay and the re-read skip the read check | Accepted, settled once: two-argument `isReadable`, FORBIDDEN | D5 step 2, D8; Task 4 three tests; read-path table; risk K4b |
| Adv H1: `viewerCan.join` true for a manager not on a side; a self-add makes a third singles side or a second side | Accepted, option (a) (verified R26) | DC13, D10, D11; Task 5 tests (requirement lines S5, P13, §5.1 stated there) and third mutation; schema diff `GameViewerCan.join`; Review Focus 4; risk K2b; "Not in this PR" (third team side, concurrent self-adds) |
| Adv M3: `shareTokens` limit is inert (no `@Valid` on stats queries) | Accepted (verified R27) | D24; Task 13 Files, the parameterized test over the ten, second mutation; Task 15 grep; risk K7b |
| Adv M4: Task 3's "before any repository call" test contradicts Task 4's replay lookup | Accepted | Task 3 `otherUserId_…_beforeAnyAccountOrBlockLookup`; D5 step 2; conflict table T3 → T4 |
| Adv M5: a shared link can never be withdrawn | Accepted: rotate when a logged game goes PUBLIC → PRIVATE | DC14, D27, D23 (null while PRIVATE); Q3; Task 14 tests and mutation; schema diff (`Game.shareToken`, `UpdateGameInput.visibility`); client follow-up; read-path table |
| Adv L1: framework logging carries request ids and row values | Accepted: the rule is corrected to "application log lines", inputs a CHECK guards are refused in Java first, and the global switch is put to the owner | Global Constraints (privacy and logging); Q4; "Not in this PR" |
| Adv L3: refused requests bypass the hourly limit at insert cost | Accepted: format rules move before the insert | D5 step 3, step 7's consistency check; Task 3 `formatRefusal_happensBeforeAnyInsert`, `ParticipationRuleTest` |
| Adv L5: weak or vacuous tests | Accepted, all four | Task 2 (split `at_…` test), Task 12 (`member_seesTheToken_strangerReadingAHiddenHistoryListGetsNothing`, anonymous `myGames` in `discover_…`), Task 13 (`stranger_privateLoggedGameToken_noRows`) |
| Adv L6: doubles cap bypassed through `addGuestToTeamInstance` | Accepted in its "note for B2c" form | "Not in this PR" |
| Adv Q2 note: members handed a PRIVATE game's dead token | Accepted | D23 (null while PRIVATE); client follow-up |

**The four items the adversarial review could not verify:**
- **Hibernate's log output for constraint violations:** verified in `hibernate-core-7.4.15.Final.jar` (`SqlExceptionHelper.logExceptions`): WARN through `SQLExceptionLogging.ERROR_LOG`, with the error code, SQL state and `getMessage()`, which pgjdbc fills with the server DETAIL by default. Built into Global Constraints and Q4.
- **Whether an anonymous WebSocket caller's principal is null:** verified in `AuthenticationGraphQlInterceptor.intercept`: no `SecurityContext` is set on the anonymous branch, so `@AuthenticationPrincipal` resolvers get null while `@ContextValue` resolvers get the anonymous object (id −1) (R30). Made moot for B2a-1 by D22's "real viewer" rule, pinned with the anonymous object in Task 12.
- **How Cerbos 0.50 emits `link_access == true` in a plan:** cannot be read from the code (no planned resource boolean exists; Cerbos has no Java source). Turned into Task 11 Step 1, a probe test with the action for each outcome (D20).
- **How the D8 re-read behaves with open-in-view:** verified in `spring-orm-7.1.0.jar` (`JpaTransactionManager.doRollback` clears a pre-bound `EntityManager`) and `application.yaml` (open-in-view left at Spring Boot's default, on) (R29). The re-read also runs through the service proxy in a new transaction; Task 4's concurrency tests exercise it for real.

**Sizing after the reviews:** 1a about 2,600 changed lines with tests (was 2,200), 1b about 2,050 (was 1,700). The split stands (D1): 1a cannot lose the guards, and the new work in 1b is the rotation and the stats validation, both link-only.

## Self-review notes

- **Spec coverage.** Design §10 B2a-1 row: V1 columns, CHECKs, uidx (T1); guest source and length CHECK (T1); `GameOrigin`, `GameStartInput`, `logGame` caller-and-guests (T2–T4); `score_recorded` false on log, true on score update, singles lock (T3, T7); Discover exclusion (T12, moved by D1); `game_recorded` (T5); finalize refused (T6); recorded score rule (T6); every §6 guard (T5, T6); `UpdateGameResult` + `InvalidInputError` (T6); feed recorder clause (T8); rate limit and replay (T4); option B (T10–T14). §9 B2a-1 list: each item maps to a named test above, the 51–100-character RSVP case by `OccurrenceRsvpServiceImplTest` and `GameSeriesIntegrationTest` in T1's GREEN run.
- **Types.** `GameStart`/`ResolvedStart` (T2) used in T3; `GameAuthScope.recorded` (T5) only in roster attributes; `isReadable(…, boolean)`, `getGames(…, Set<Long>)`, `forJpa(…, Set<Long>)` (T11) used in T12–T13; `findLinkedGameIds` (T13); `linkAuthorized` on `GameGraphQLDto`, `linkGranted` on `AbstractStatisticGraphQLDto`.
- **Green after each task.** T1 additive (defaults); T2 unused code; T3 a new mutation; T4–T8 touch only recorded games, the new flag or the feed's block case; T10–T13 change reads only for LOGGED rows, all PRIVATE until T14.
- **Requirement lines pinned by the review fixes:** S5 and P13 and §5.1 (Task 5), S7 (Task 12), S6 and Q7 of the requirements (Tasks 11–14), L2/A6 time zones (Task 2).
- **Rulings:** D1–D27 (27). **Questions for the owner:** Q1–Q4.
