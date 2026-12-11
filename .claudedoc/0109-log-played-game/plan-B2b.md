# 0109 Backend B2b: Guest reuse and the "added you" note — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Revision 2.** Revised after the adversarial review and the database review (`plan-B2b-adversarial-review.md`, `plan-B2b-db-review.md`, same folder) and the coordinator's rulings on them. See "Review response" at the end.

**Goal:** A logger can reuse their own guests, and a person someone else added to a logged game sees a note saying so, which they can dismiss for good.
- `me.guests` lists the caller's guests for reuse, filtered by the start of the name, paged by name, each with the number of games it is on. RSVP +1s are never offered.
- The index on `guest_participant (added_by_user_id)` is replaced by `(added_by_user_id, source, lower(display_name), id)`, which serves the page in order.
- `GamePlayerInput.guestId`: `logGame` attaches an existing guest of the caller. Any other id, including the caller's own RSVP +1s, is `GUEST_NOT_FOUND`, the same answer as for an id that does not exist. A `guestId` named twice in one call is `DUPLICATE_PLAYER` (the item B2a-2 handed over).
- `Game.viewerTag` is the "added you" note, visible only to the person who was added.
- `dismissGameTag` hides the note on every device. Under the coordinator's ruling, the dismissal holds **per person per game, for good**, the same rule as the "added you" notification (B2a-2 D22). It is stored on the existing `game_add_notice` row, so an organizer removing and re-adding the person does not bring a dismissed note back.

**Split ruling (D1): three pull requests, in this order.** With the review fixes, the earlier B2b-1 grew to about 1,580 lines, past the 1,500-line limit, so it is cut in two. Each PR leaves `main` working.
- **B2b-1 "Guest suggestions"** (Tasks 1–3), about 1,040 lines, on the existing branch `feat/0109-b2b-guest-reuse-and-note` (cut from `main` at `391a076b`): the index swap and `me.guests`.
- **B2b-2 "Reuse a guest when logging"** (Tasks 4–5), about 550 lines, on `feat/0109-b2b2-guest-reuse-logging`: `guestId` in `logGame`, with its own owner-scoped lookup.
- **B2b-3 "The 'added you' note"** (Tasks 6–8), about 1,300 lines, on `feat/0109-b2b3-added-you-note`: `note_dismissed_at`, the `game_tag` index change, `Game.viewerTag`, `GameTag.addedBy` and `dismissGameTag`.
- **Why sequential.** No PR needs code from another; B2b-2 adds the repository method it uses. All three edit `game.graphqls`, and B2b-1 and B2b-3 both edit `GameRecordingSchemaTest`, so each is cut from `main` after the previous one merges. That keeps the schema the client syncs conflict-free.
- **Client.** W2b's suggestion UI needs both B2b-1 and B2b-2 (see "Client follow-up").

**Architecture:**
- **Guest suggestions (Tasks 1–2).**
  - Two native queries share one structure. An inner select walks the caller's `ORGANIZER` guests in index order (`lower(display_name), id`). It keeps a row only if its lowercased name starts with the lowercased search and a one-row existence probe in a `LATERAL` finds it on a game. It stops at `LIMIT`.
  - An outer `LATERAL` counts distinct games for the page rows only.
  - The second query adds the cursor's row comparison inside the inner select. The index serves that comparison as an Index Cond.
  - `GuestService` (core) turns the rows into a `Window`. `GuestController` (core) serves `CurrentUser.guests` and `OwnedGuestEdge.gameCount`.
- **Reuse (Task 4).** After its rate limit, `logGame` loads every named `guestId` in one owner- and source-scoped query, refuses the first missing one, and attaches the loaded instances. The duplicate check runs before any database read, and now covers `guestId` as well as `userId`.
- **The note (Tasks 6–7).**
  - `game_add_notice` gains `note_dismissed_at`.
  - `GameTagController` resolves `Game.viewerTag` with one query per batch dispatch: the viewer's `game_tag` rows for the recorded games on the page, left-joined to their `game_add_notice` rows.
  - `GameTag.addedBy` resolves the tagger, and is null when either of the two has blocked the other.
  - `dismissGameTag` makes the same read check as `cancelGame`, then runs one conditional `UPDATE` of the caller's own `game_add_notice` row. It takes no game lock.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring GraphQL, Spring Modulith, Spring Data JPA / Hibernate 7.4.15, PostgreSQL 18, Cerbos 0.50 (unchanged), JUnit 5 + Mockito + AssertJ + Awaitility, Testcontainers.

**Spec:**
- `.claudedoc/0109-log-played-game/design.md` (this folder):
  - §3 "Model", "Suggestions (P6, B2b)", and "The 'added you' note (§7.2, T2, B2b)";
  - §4 the `gameCount` row of the query table, and the index swap (DB-N3);
  - §5 `GamePlayerInput`, `Game.viewerTag`, `GameTag`, "guests (B2b)", "tag note (B2b)", `dismissGameTag`, `DismissGameTagResult`, and the `GUEST_NOT_FOUND` code;
  - §9 B2b test line; §10 B2b row.
- `plan-B2a-2.md`:
  - the DC1 deferral ("B2b checks a `guestId` repeated within one `logGame`");
  - D22 (one `ADDED_TO_GAME` per person per game; tags written on every join);
  - Q3 (still open: "once per game, ever");
  - "Not in this pull request" (`addGuestToTeamInstance` has no cap on logged games);
  - K9.
- Requirements: `W:.claudedoc/0109-log-played-game/requirements.md` P4, P6, P9 (client only), P14, T2, T3, T9, and the note copy "{loggerName} added you to this game."
- Every location below was read at `391a076b` (`main` after #211). Locate code by class and member name; line numbers are hints.

**Path prefixes:** all in the worktree unless marked `W:`.

| Prefix | Path |
|---|---|
| `J:` | `src/main/java/com/wilton/playground/` |
| `T:` | `src/test/java/com/wilton/playground/` |
| `G:` | `src/main/resources/graphql/` |
| `V1:` | `src/main/resources/db/migration/V1__initial_schema.sql` |
| `W:` | `/home/kevinlee/workspace/playground/playground-web-client/` |

## Global Constraints

- **Worktree and branches.**
  - Worktree: `/home/kevinlee/workspace/playground/playground-backend-b2b`.
  - B2b-1 is on `feat/0109-b2b-guest-reuse-and-note`, cut from `main` at `391a076b`.
  - B2b-2 and B2b-3 are cut in the same worktree after the previous PR merges: `git switch main && git pull && git switch -c <branch>`.
  - Logs go in `/home/kevinlee/workspace/playground/playground-backend-b2b/.superpowers/sdd/plan-B2b/`. Task 1 Step 0 creates the folder. It is never committed.
  - Diff bases: the merge-base recorded in Task 1 Step 0 (`base-1.txt`), Task 4 Step 0 (`base-2.txt`) and Task 6 Step 0 (`base-3.txt`).
- **Working directory.** Every command starts with `cd /home/kevinlee/workspace/playground/playground-backend-b2b &&` and uses absolute paths for logs. A subagent's shell starts in another repository and resets between calls.
- **One backend test run at a time.**
  - Every Gradle test command is written `flock /tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock ./gradlew test --tests '…'` (several `--tests` are allowed).
  - If the controller names a different lock in a dispatch (it changes when the machine restarts), use that one. Never run Gradle tests without a lock.
  - Compiling (`./gradlew compileJava compileTestJava`) and `spotlessApply` / `spotlessCheck` take no lock.
  - Pipe every run to `2>&1 | tee /home/kevinlee/workspace/playground/playground-backend-b2b/.superpowers/sdd/plan-B2b/<name>.log` and read the log. Never re-run just to grep.
  - A Testcontainers `initializationError` means Docker Desktop is down: run `docker.exe desktop start`, then re-run once.
  - A burst of Cerbos `Connection refused` right after a restart is environmental: re-run once.
- **TDD.**
  - Each task writes its failing tests first and records the RED run.
  - A test that passes before the change is a *guard*. It is marked `// guard` in the plan (not in code), and its passing run is recorded.
  - A test that cannot even compile or resolve before its task (a new field, a new record component) is RED, not a guard, and names what it catches.
- **Mutation check.**
  - Every non-guard test names the production break it must catch (`catches:`).
  - Each task names its **required mutations**. The reviewer applies each by hand, runs the named test under the lock, sees it fail, and reverts. Mutations are never committed.
- **Full suite before every commit** (a rule of this repository).
  - Command: `flock /tmp/claude-1000/s/469229652006/scratchpad/gradle-test.lock ./gradlew test`, logged as `<task>-all.log`, run after the task's targeted GREEN run.
  - A failure goes back to the task, followed by one more full run.
- **Checkpoint review (user rule).** After each task's GREEN and before its commit, in this order: a code-simplifier pass, the comment-sicko pass (`.claude/agents/comment-sicko.md`), a code-reviewer pass, then fix rounds. All subagents run on Opus.
- **Editing.** Source edits use the Edit and Write tools only. No `sed -i`, heredocs, scripts, or shell redirection into source files (redirection into the log folder is fine). Never `git stash`.
- **Git.**
  - Run `./gradlew spotlessApply` before each commit.
  - Stage explicit paths. Never stage `.claudedoc/` or `.superpowers/`.
  - One commit per task: `git add <paths> && git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`.
  - A denied `git add` or `git commit` is reported, not worked around.
- **Schema.** Edit `V1:` in place; no new Flyway file (no deployed database). The integration tests load V1 from scratch.
- **Repository names.**
  - Derived query names put `_` at every step into a related or embedded object, and nowhere else. `RepositoryQueryNamingConventionsTest` enforces this, and it treats an `@EmbeddedId` as a step.
  - The one new derived query, `findByIdInAndAddedByUserIdAndSource`, has no `_`: `addedByUserId` and `source` are plain columns.
  - `@Query` methods are not derived queries.
  - Run `RepositoryQueryNamingConventionsTest` in every GREEN run that adds a repository method.
- **Module edges unchanged.**
  - Everything new lives in core: `core.domain`, `core.repository`, `core.service`, `core.service.dto`, `core.service.impl`, `core.controller`, `core.controller.dto`, `core.controller.converter`.
  - The `CurrentUser.guests` resolver takes no source parameter, so core does not reference the user module's `CurrentUserGraphQLDto`.
  - No `package-info.java` change. `ModularityTests` runs in each full suite.
  - No Cerbos policy change.
- **Errors (graphql-best-practice).**
  - Rule failures a user can cause by input are `InvalidInputError { field, code }` (`GUEST_NOT_FOUND`, `DUPLICATE_PLAYER`) or a typed error (`GameNotFoundError`).
  - Shape and range errors on a query argument (`first`, `search`, a malformed `after`) are top-level BAD_REQUEST, through `IllegalArgumentException` (F16).
  - A signed-out caller gets the top-level error that `@PreAuthorize("isAuthenticated()")` gives today.
- **Privacy and logging.**
  - **B2b adds no application log line.** That includes `dismissGameTag`, which does not copy `cancelGame`'s `logDenied`.
  - No exception message or error extension names a guest name, a search string, a cursor, or an id read from stored data.
  - The new messages are fixed strings:
    - `GUEST_NOT_FOUND`: "This isn't one of your guests."
    - `first` out of range: "first must be between 1 and 50."
    - `search` too long: "search must be at most 100 characters."
    - `search` with a NUL character: "search must not contain a NUL character."
    - a bad `after`: "Invalid cursor."
  - `GameNotFoundError` carries only the id the caller sent ("Game {id} not found", as `cancelGame` does).
  - The guest suggestion queries do not use `KeysetWindows` / `KeysetQueryBuilder`. Those TRACE-log parameter and cursor values (F9), which here would be guest names and search text.
- **Comments.**
  - None, unless on the keep-list in `.claude/agents/comment-sicko.md` (GraphQL descriptions; Javadoc on an API another module calls).
  - No new Javadoc: nothing in B2b is called from another module.
- **Backend `CLAUDE.md`.**
  - `@Autowired` constructors; no wildcard imports or inline fully qualified names.
  - Unit tests use `MockitoAnnotations.openMocks(this)`, manual constructor injection, `@Nested` and AssertJ.
  - Controller tests extend `AbstractGraphQlTest`.
  - Integration tests extend `AbstractIntegrationTest` (recording tests extend `AbstractGameRecordingIntegrationTest`) and create data through mutations.
  - `JdbcTemplate` is used only for a state the API cannot reach: a hand-built bad row, an RSVP-source guest in a repository test, a held transaction, or a read-back of a column no API returns.
- **PR descriptions** never link `.claudedoc` files and end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. Nothing is deployed: "deployed" means merged to `main` and pulled locally.

## Review Focus

1. **A typo guest disappears once its game is deleted.**
   - Expected: the logger logs with a new guest "Sma", then deletes that game. `me.guests(search: "sm")` no longer offers "Sma": the row still exists but is on no game (Q1).
   - Tests: `findOwnedGuests_guestOnNoGame_excluded` (Task 1), `guests_typoGuestOnADeletedGame_disappears` (Task 2).
2. **Tied names across a page boundary.**
   - Expected: "Sam", "sam" and "SAM" (all `sam`) with `first: 2` give two edges, then one. No repeat, no skip.
   - Tests: `findOwnedGuestsAfter_tiedNames_nextPageStartsAfterTheId` (Task 1), `guests_tiedNamesAcrossThePageBoundary_noRepeatNoSkip` (Task 2).
3. **A guest id copied from someone else's public game.**
   - Expected: `logGame` with it answers exactly as for an id that never existed: `InvalidInputError GUEST_NOT_FOUND` at the same field, with the same message. Nothing is saved.
   - Test: `logGame_anotherOwnersGuestId_sameAnswerAsAMissingId_nothingSaved` (Task 4), which compares the two response bodies for equality.
4. **The same reused guest on both teams of one doubles game.**
   - Expected: `DUPLICATE_PLAYER` at `sides[1].players[0].guestId`, and nothing saved. Without the check, nothing in the schema stops it: `team_instance_guests` is keyed per team.
   - Test: `logGame_sameGuestOnBothTeams_duplicate_nothingSaved` (Task 4).
5. **An organizer removes a friend and adds them back** (or moves them between sides in two calls).
   - Expected, if the friend had dismissed the note: still dismissed after the re-add, and no second notification.
   - Expected, if they had never dismissed it: a fresh note naming the organizer who added them back, with the new `addedAt`.
   - A friend who removed themselves cannot be added back by anyone else (`PlayerLeftGameError`, B2a-2), so no note question arises for them.
   - Tests: `organizerRemovesAndReAdds_neverDismissed_freshNoteNamingTheNewAdder_oneNotification` (Task 6) and `organizerRemovesAndReAdds_dismissed_staysDismissed` (Task 7).
6. **A dismiss racing a removal, a re-add, and a game deletion.**
   - Expected: no deadlock and no error in any order.
     - Removal and re-add touch only `game_tag`, so the dismiss neither waits on them nor is lost, as long as the caller can still read the game (a removed editor can; a removed non-manager gets `GameNotFoundError` and nothing is written, D9).
     - A game deletion's cascade and the dismiss serialize on the one `game_add_notice` row.
   - Tests: the three `dismissRacing…` tests (Task 7).
7. **The friend blocks the logger (requirement T9).**
   - Expected: the friend stays on the game and still sees the note, with `addedBy` null (Q3), so nothing about the logger is shown. The friend can still dismiss the note and remove themselves.
   - Tests: `addedBy_blockedEitherWay_null` (Task 6), `friendBlocksTheLogger_noteStays_addedByNull_canDismiss` (Task 7).

---

## Findings (what the code does today)

| # | Area | Today | Evidence (`391a076b`) |
|---|---|---|---|
| F1 | Guest table | `guest_participant(id, display_name TEXT, added_by_user_id, source TEXT NOT NULL DEFAULT 'ORGANIZER', audit columns)`. FK to `playground_user` with ON DELETE CASCADE; a `source` CHECK; a name-length CHECK (1–100); `CREATE INDEX guest_participant_added_by_idx ON guest_participant (added_by_user_id)`. | `V1:56-70` |
| F2 | Guest links | Teams: `team_instance_guests` (PK `(team_instance_id, guest_participant_id)`, `team_instance_guests_guest_id_idx`). Singles: `individual_participant.guest_participant_id`, with the partial unique `individual_participant_game_guest_uq (game_id, guest_participant_id)` and the partial `individual_participant_guest_id_idx`. `team_instance.game_id` is NOT NULL. **Nothing stops one guest on two teams of the same game.** | `V1:375-448` |
| F3 | Guest rows are never deleted, and creation is not capped | Guests are written only by `GameParticipantServiceImpl.createGuestParticipant` (RSVP callers pass `RSVP`), `addGuestToTeamInstance` (owner = principal, `ORGANIZER`, **no rate limit**), and `GameRecordingServiceImpl.saveGuest` (`ORGANIZER`, behind `logGame`'s 20 per hour, up to 100 guests per call). Nothing deletes a guest except the owner's account cascade, and there is no account-deletion path. `deleteGame` cascades only the attachments. | `GameParticipantServiceImpl` (`:239`, `:265-287`), `GameRecordingServiceImpl.saveGuest` (`:396-402`), `GameServiceImpl.deleteGame` (`:556-577`), `LogGameSideInputGraphQLDto.java:11`; plan-B2a-2 "Not in this pull request" |
| F4 | Guest repository and entity | `GuestParticipantRepository extends JpaRepository<GuestParticipant, Long>` is empty. `GuestParticipant` initialises `source = GuestSource.ORGANIZER` and has no `equals`/`hashCode`, so `TeamInstance.guests` (a `Set<GuestParticipant>`, `@ManyToMany` through `team_instance_guests`) is an identity set. | `GuestParticipant.java`, `TeamInstance.java:57-62` |
| F5 | `logGame` order | 1 `canUserPerformActionStrict` CREATE; 2 replay `findLoggedGame`; 3 `GameStartResolver.resolve`; 4 visibility; 5 `requireEachAccountAtMostOnce` (userId only; `sides[i].players[j].userId`; `DUPLICATE_PLAYER`); 6 `others.remove(caller)`; 7 `stripNames` (rebuilds a player only when `newGuestName` is set); 8 `requireFormat` per side (counts every player); 9 `scoredOnBothSidesOrNeither`; 10 `requireScoresForTheSport`; 11 `requireUnderTheHourlyLimit` (counts saved logged games, 20 per hour); 12 `requireAddable`; 13 `saveAndFlush`, location, owner, metadata; 14 `saveSide`; 15 scores; 16 `recordedGamePlayers.added(game.getId(), others, caller)` (`:187`); 17 flush and the existing `log.info`. | `GameRecordingServiceImpl.logGame` (`:147-193`), `:206-263`, `saveSide` (`:366-394`) |
| F6 | Player input | `GamePlayerInputGraphQLDto(Long userId, @Size(max = 50) String newGuestName)` and `GamePlayerRequest(Long userId, String newGuestName)`. There are 8 constructor calls: the converter (`:90`), `stripNames` (`:256`), `GameRecordingControllerGraphQlTest` (`:120`, `:121`, `:329`), and `GameRecordingServiceImplTest` (`:708`, `:916`, `:920`). `AbstractGameRecordingIntegrationTest` builds GraphQL text through `record LogPlayer` (`:27`), not the request. | `J:core/service/dto/GamePlayerRequest.java`, `LogGameInputGraphQLDtoToLogGameRequest.player()` |
| F7 | `logGame` errors | The controller maps `InvalidInputException` → `InvalidInputError.from`, `ResourceNotFoundException` "user" → `UserNotFoundError`, `PlayerNotAddableException`, `RateLimitExceededException`, and the replay `DataIntegrityViolationException`. `InvalidInputError.messageFor` has no `GUEST_NOT_FOUND`. `GamePlayerInput` is `@oneOf`. | `GameRecordingController` (`:69-98`, `:167-196`), `G:game.graphqls:1046-1052` |
| F8 | Tags and notices | `game_tag(game_id, user_id)` PK, `tagged_by_id` (FK ON DELETE SET NULL), `dismissed_at`, audit columns, `game_tag_not_self`, `game_tag_user_idx (user_id)`. `game_add_notice(game_id, user_id)` PK, audit columns only, FKs ON DELETE CASCADE to game and user, `game_add_notice_user_idx`. `RecordedGamePlayers.added` saves a tag for every joined account except the actor, then a notice for each of those without one, then publishes the event, all in one call. **No other code writes `game_tag` or `game_add_notice`.** `left` deletes tags only; notices are never deleted by code. | `V1:450-495`; `RecordedGamePlayers` (`left` `:67-78`, `added` `:91-110`); `GameAddNotice.java`, `GameAddNoticeRepository.java` |
| F9 | Keyset helpers | `KeysetWindows` / `KeysetQueryBuilder` build OR-expanded keyset conditions and TRACE-log parameter and cursor values (`:56-60`, `:125`). | `KeysetWindows.java`, `KeysetConditionBuilder:70-120` |
| F10 | Edge-field precedent | `@SchemaMapping(typeName = "GameEdge", field = "distance")` reads `env.getSource()` as an `Edge` and returns a value carried on the node DTO. | `GameController.edgeDistance` (`:202-209`) |
| F11 | `CurrentUser` precedent | `UserPreferencesController.preferences`: `@PreAuthorize("isAuthenticated()") @SchemaMapping(typeName = "CurrentUser", field = "preferences")`. `me` itself is `@PreAuthorize("isAuthenticated()")`, so a signed-out caller is refused at `me` before any `CurrentUser` field runs. | `UserPreferencesController:99-105`, `UserController.me` (`:69-74`) |
| F12 | Read-check precedent | `cancelGame` answers a missing game and an unreadable one with the same `GameNotFoundException(gameId)`. `gameService.isReadable(game, principal)` passes `linkAccess = false`. | `GameLifecycleServiceImpl:198-205`, `GameServiceImpl:225-227` |
| F13 | Viewer-only batch precedent | `Game.selfRemovedUsers` and `GameRecording.recordedBy` are `@BatchMapping`s taking `@ContextValue(required = false) PlaygroundPrincipal` and `@ContextValue(required = false) BlockedUserContext`. They are gated on `getRecording() != null`, with no query for anonymous viewers. Blocked users are redacted to an id-only `UserGraphQLDto`, whose non-null `username`/`displayName` then error when selected. | `GameParticipantController` (`:619-663`), `GameRecordingController` (`:113-138`), `BlockedUserRedaction.java:10-17` |
| F14 | Guest DTO | The `GuestParticipantGraphQLDto(Long id, String displayName, Long addedByUserId)` record. Its converter is registered at `WebConfiguration:219`. The `guestAddedBy` batch is keyed by the record. | `GameParticipantController` (`:684-704`), `G:game.graphqls:228-235` |
| F15 | Schema conventions | Every `*Result` union has an Error member; every `@MutationMapping` has `@PreAuthorize`; `openGameWriteUnions_stayWithoutGameReadOnlyError` lists the write unions that need no `GameReadOnlyError`. | `T:configuration/graphql/SchemaConventionsTest.java` (`:880-905`) |
| F16 | Page size and argument errors | No connection has a page-size cap; `GraphQLScrollUtil.defaultKeysetPosition` defaults to 20. `GraphQLExceptionAdvice` maps `IllegalArgumentException` → BAD_REQUEST with its message, and `ConstraintViolationException` → BAD_REQUEST. User search validates neither `first` nor its text. | `GraphQLExceptionAdvice:88-97`, `:111-127`; `UserController` (`:115-128`) |
| F17 | Native projections | Hibernate 7.4.15's `NativeQueryTupleTransformer$NativeTupleImpl` lowercases aliases when it stores and when it looks them up, so interface projections match aliases ignoring case. The repository already relies on this (`GameResultRepository.findStandingsRawRows`, unquoted camelCase aliases, asserted in `GameResultRepositoryTest:160-164`). | db review Minor 7 (jar read) |
| F18 | Row comparison in the index | On PostgreSQL 18.3 (`postgis/postgis:18-3.6`), `(lower(display_name), id) > ($3, $4)` is an Index Cond on the new index in both custom and generic plans, as an `Index Scan` and as a `Bitmap Index Scan`. The `varchar` parameter cast does not block it. `count(DISTINCT …)` always adds a `Sort` under its per-row aggregate (presorted aggregates, PostgreSQL 16+). `pg_get_indexdef` prints `lower(display_name)` with no cast (the column is `TEXT`). | db review Important 1, Minor 3, Minor 7 (measured) |
| F19 | Lock-wait test helper | `GameRowLockGate.holding(transactionManager, jdbcTemplate, label, step)` runs a step in a held transaction; `awaitWaiterOn(sqlFragment)` waits until a session blocked behind the holder runs SQL containing the fragment. | `T:integration/GameRowLockGate.java` (`:64-66`, `:158-175`) |
| F20 | `game_tag_user_idx` | Referenced only by V1 and by planning documents. No code or test depends on its name or shape. | `grep -rn game_tag_user_idx src/` → `V1:466` only |

## Design corrections

| # | Design says | This plan does | Why |
|---|---|---|---|
| DC1 | `gameCount` comes from "one grouped query over the page's ids" (§4), as a second statement. | One statement. A `LATERAL` existence probe filters below the `LIMIT`; a second `LATERAL` counts distinct games for the page rows only, above it. The count is carried on the node DTO and read by the edge resolver (F10). | The existence test must come before `LIMIT` (DC2), but counting every candidate row costs one row per game in generic plans (db review Important 2: 256k buffers and 74 ms, against 6.8k and 3.9 ms in this shape). |
| DC2 | Suggestions are every `ORGANIZER` guest of the owner. | Only guests on at least one game. | F3: guests are never deleted, so a typo guest from a deleted game would be offered forever with "0 games". **Q1.** The scan cost this leaves is ruled in D6. |
| DC3 | `GameTag.addedBy`: "Null if that account was deleted." | Also null when either the viewer or the tagger has blocked the other. | Requirement T9 keeps the friend on the game after a block. Showing the blocked person's name would break the block, and the id-only redaction (F13) would make the client's `displayName` selection error. **Q3.** |
| DC4 | One M pull request. | Three pull requests (D1). | About 2,890 lines with tests. |
| DC5 | Keyset paging, implied to use the user-search helpers. | Dedicated native row-comparison queries. | F9 (the helpers TRACE-log names); an OR-expansion is not an Index Cond on this index (F18). |
| DC6 | `first ≤ 50, default 10`; nothing said above 50. | `first` outside 1..50 is a top-level BAD_REQUEST. `search` is stripped; empty means no filter; over 100 characters or containing NUL is BAD_REQUEST. | A silent clamp hides client bugs. 100 is the stored name limit (F1). PostgreSQL text cannot hold NUL, and pgjdbc refuses to bind it, which would be an INTERNAL error (db review Minor 5). |
| DC7 | A dismiss with no note is not specified. | Succeeds and changes nothing; so does a second dismiss. | Idempotent: a double tap or a retry never errors. |
| DC8 | The dismissal is `game_tag.dismissed_at` (design §4 DDL; B2a-2 created the column). | **The dismissal is `game_add_notice.note_dismissed_at`**: per person per game, for good (coordinator ruling on adversary Major 1). `game_tag.dismissed_at` stays in V1, unused. | Tags are deleted on every leave (F8). A dismissal kept on the tag returns when an organizer removes and re-adds the person, which is the case the friend did nothing to cause. The notice row exists for every tagged person and is never deleted by code (D9). **Q2.** |
| DC9 | §9: the note is "gone after removal". | Already true since B2a-2 (`left` deletes the tag, and the note is read from the tag). Pinned by a test with its own mutation (Task 6). | F8 |
| DC10 | No service or controller is named. | New `GuestService` / `GuestServiceImpl` / `GuestController` and `GameTagService` / `GameTagServiceImpl` / `GameTagController`. | Neither feature belongs in the 700-plus-line `GameParticipantController` or in `GameRecordingServiceImpl`. |
| DC11 | `game_tag_user_idx ON game_tag (user_id)`. | `game_tag_user_game_idx ON game_tag (user_id, game_id)`, edited in place. | The viewer's tags for a page are `user_id = ? AND game_id IN (…)`. With the one-column index, a generic plan reads every tag the viewer has (db review Minor 4). Nothing depends on the old shape (F20); the FK cascade keeps a leading `user_id`. |

## Decisions

### D1. Pull-request split

See "Split ruling" above. B2b-1 = Tasks 1–3, B2b-2 = Tasks 4–5, B2b-3 = Tasks 6–8. Each ends with a ready gate.

### D2. The guest index swap (Task 1)

`V1:70` is replaced in place:

```sql
CREATE INDEX guest_participant_owner_name_idx ON guest_participant (added_by_user_id, source, lower(display_name), id);
```

- `added_by_user_id` stays the leading column, so the FK cascade from `playground_user` keeps an index. A test asserts this (Task 1), in the form of `LeagueGameIndexCoverageTest` (`pg_index.indkey[0] = conkey[1]`), for `guest_participant`.
- `source` is an equality key, so the scan never reads through the owner's RSVP rows.
- `lower(display_name), id` is the page order and the cursor.
- `pg_get_indexdef` prints `(added_by_user_id, source, lower(display_name), id)` (F18).
- Nothing in Java queries `guest_participant` by `added_by_user_id` today (db review). Roster paths look guests up by primary key.

### D3. The owned-guest queries (Task 1)

`GuestParticipantRepository` holds the shared pieces as constants and composes the two page queries from them. The EXPLAIN test (Task 1) builds its SQL from the same composed constants.

```java
String OWNED_GUESTS_HEAD = """
        SELECT p.id AS "id", p.display_name AS "displayName", p.added_by_user_id AS "addedByUserId",
               p.sort_name AS "sortName", c.game_count AS "gameCount"
        FROM (
            SELECT g.id, g.display_name, g.added_by_user_id, lower(g.display_name) AS sort_name
            FROM guest_participant g
            CROSS JOIN LATERAL (
                SELECT 1 FROM team_instance_guests tig WHERE tig.guest_participant_id = g.id
                UNION ALL
                SELECT 1 FROM individual_participant ip WHERE ip.guest_participant_id = g.id
                LIMIT 1
            ) on_a_game
            WHERE g.added_by_user_id = :ownerId
              AND g.source = 'ORGANIZER'
              AND starts_with(lower(g.display_name), lower(:search))
        """;

String OWNED_GUESTS_AFTER_CURSOR = """
              AND (lower(g.display_name), g.id) > (:afterName, :afterId)
        """;

String OWNED_GUESTS_TAIL = """
            ORDER BY lower(g.display_name), g.id
            LIMIT :limit
        ) p
        CROSS JOIN LATERAL (
            SELECT count(DISTINCT x.game_id) AS game_count
            FROM (
                SELECT ti.game_id
                FROM team_instance_guests tig
                JOIN team_instance ti ON ti.id = tig.team_instance_id
                WHERE tig.guest_participant_id = p.id
                UNION ALL
                SELECT ip.game_id
                FROM individual_participant ip
                WHERE ip.guest_participant_id = p.id
            ) x
        ) c
        ORDER BY p.sort_name, p.id
        """;

String OWNED_GUESTS_FIRST_PAGE = OWNED_GUESTS_HEAD + OWNED_GUESTS_TAIL;
String OWNED_GUESTS_NEXT_PAGE = OWNED_GUESTS_HEAD + OWNED_GUESTS_AFTER_CURSOR + OWNED_GUESTS_TAIL;

@Query(value = OWNED_GUESTS_FIRST_PAGE, nativeQuery = true)
List<OwnedGuestRow> findOwnedGuests(
        @Param("ownerId") Long ownerId, @Param("search") String search, @Param("limit") int limit);

@Query(value = OWNED_GUESTS_NEXT_PAGE, nativeQuery = true)
List<OwnedGuestRow> findOwnedGuestsAfter(
        @Param("ownerId") Long ownerId,
        @Param("search") String search,
        @Param("afterName") String afterName,
        @Param("afterId") Long afterId,
        @Param("limit") int limit);
```

- **`OwnedGuestRow`** (create, `core.repository`) is an interface projection: `Long getId()`, `String getDisplayName()`, `Long getAddedByUserId()`, `String getSortName()`, `Long getGameCount()`. The aliases are quoted for readability; Hibernate matches them ignoring case (F17).
- **The existence probe.**
  - It is a `LATERAL … LIMIT 1`, not `EXISTS … OR EXISTS`. A lateral is always a per-row nested loop, while `EXISTS` can become a hashed subplan that scans the whole child table (db review).
  - It is one index-only probe that stops at the first row.
  - A team attachment proves a game, because `team_instance.game_id` is NOT NULL (F2).
- **Search semantics.**
  - `starts_with` is not `LIKE`, so `%` and `_` in the search are literal.
  - An empty search matches everything, so the service passes `""` and there is one query shape.
- **Counting.** `count(DISTINCT x.game_id)` counts a game once even when the guest is on two teams of it (F2 allows that). It runs for the page rows only.
- **Ordering.** `sortName` is selected so the cursor holds exactly the value PostgreSQL compares. Java's lowercasing can differ from `lower()` under the database collation.
- **Plan expectation** (pinned by Task 1's EXPLAIN test, with sequential and bitmap scans off):
  - an `Index Scan using guest_participant_owner_name_idx`;
  - for the next-page query, an `Index Cond` line containing `ROW(lower(display_name), id) >`;
  - no `Sort Key:` line mentioning `lower(` or `sort_name`, because the page order comes from the index.
  - A `Sort` on `game_id` under the per-row count aggregate is expected and is not a failure (F18).
  - `starts_with` is a Filter: under `en_US.utf8`, a prefix is not an index range.
- **Stop rule.** If no `Index Cond` line contains the `ROW(…) >` comparison, the implementer stops and reports. Do not fall back to an OR-expansion. A Sort under the count aggregate never triggers the stop.

### D4. `GuestService` and the paging contract (Task 2)

```java
public interface GuestService {
    Window<OwnedGuest> getOwnedGuests(String search, ScrollPosition position, int limit, PlaygroundPrincipal principal);
}

public record OwnedGuest(Long id, String displayName, Long addedByUserId, int gameCount) {}   // core.service.dto
```

- **Owner.** The owner is always `principal.id()`. There is no owner argument.
- **Search.** `null` becomes `""`; any other value is `strip()`ped.
- **Fetch.** The service fetches `limit + 1` rows. `hasNext` is true when `limit + 1` came back, and the extra row is dropped.
- **Positions.** The returned window is `Window.from(rows, i -> ScrollPosition.forward(Map.of("name", sortName(i), "id", id(i))), hasNext)`.
- **Choosing the query, and checking the cursor.**
  - An initial (empty) `KeysetScrollPosition` uses `findOwnedGuests`.
  - A forward `KeysetScrollPosition` whose keys are exactly `name` and `id` uses `findOwnedGuestsAfter`. `name` must be a `String` without `'\0'`; `id` must be a `Number`, normalised with `longValue()`.
  - **Anything else** throws `IllegalArgumentException("Invalid cursor.")`. That covers an `OffsetScrollPosition` (Spring decodes `O_` cursors too), a backward position, missing or extra keys, wrong types, and a NUL in `name`.
- The service is `@Transactional(readOnly = true)`.

### D5. `GuestController` and its validation (Task 2)

```java
@PreAuthorize("isAuthenticated()")
@SchemaMapping(typeName = "CurrentUser", field = "guests")
public Window<GuestParticipantGraphQLDto> guests(
        @Argument String search, ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal)

@SchemaMapping(typeName = "OwnedGuestEdge", field = "gameCount")
public Integer edgeGameCount(DataFetchingEnvironment env)      // as GameController.edgeDistance (F10)
```

- **Argument checks.** They run before the service is called, and each maps to BAD_REQUEST (F16). Each check is written in code, not with `@Size`, so the message is fixed and never echoes the value.
  - `first` (`subrange.count()`) defaults to 10; outside 1..50 it throws `IllegalArgumentException("first must be between 1 and 50.")`.
  - `search` longer than 100 characters throws `IllegalArgumentException("search must be at most 100 characters.")`.
  - `search` containing `'\0'` throws `IllegalArgumentException("search must not contain a NUL character.")`.
- **Position.** No `after` means `ScrollPosition.keyset()`.
- **Conversion.** The `Window<OwnedGuest>` is mapped through the conversion service to `GuestParticipantGraphQLDto`. Spring's connection adapter builds the edges and cursors.
- **The DTO.** `GuestParticipantGraphQLDto` gains a fourth component, `Integer gameCount`.
  - It is null on every existing path: the existing converter passes `null`, and the one test constructor call is updated.
  - A new `OwnedGuestToGuestParticipantGraphQLDto` is registered in `WebConfiguration` next to the existing guest converter.
- **`addedBy`.** `GuestParticipant.addedBy` on these nodes resolves through the existing `guestAddedBy` batch (F14), as one query for the owner.
- **Sign-out.** A signed-out caller is refused at `me` first (F11). The `@PreAuthorize` on `guests` is defense in depth, so no test can make it fail alone.

### D6. Ruling: the `me.guests` scan cost (coordinator ruling on adversary Major 2)

- **What holds.**
  - Guest creation is not capped: `addGuestToTeamInstance` makes caller-owned `ORGANIZER` guests with no rate limit (F3), and guests on no game are never deleted.
  - One `me.guests` page reads the owner's `ORGANIZER` index entries from the cursor forward until it has found `first + 1` rows that match the prefix and are on a game.
    - Each row read costs one heap fetch.
    - Each row matching the prefix also costs one existence probe: up to two index-only probes, and two for an orphan.
    - Only the page rows are counted.
- **True worst case.** One index probe per orphan guest of that owner, per request.
  - Measured: 4,000 orphans sorting first, generic plan: 35,263 buffers and 14 ms (db review).
  - It grows linearly with the owner's orphans, so an account that scripts many orphans makes **its own** `me.guests` slow.
  - The load lands on the shared database, but only through that account's own requests. No other user's query reads those rows.
- **Ruling.**
  - Accept this for B2b.
  - **Rate-limit guest creation through the add-guest mutations in B2c**, which already reroutes them through admission. Ideally this is one per-owner cap shared with `logGame`'s new guests ("Not in this pull request").
  - No scan cap is added: a cap would change paging semantics (short pages with `hasNext`, a cursor on the last scanned key).
- **Cost if this is wrong.** Until B2c, an account can make its own `me.guests` slow, and spend database time on each of its keystrokes, by creating and orphaning guests.

### D7. `logGame` check order (Task 4)

Changed steps are in bold.

1. `canUserPerformActionStrict` CREATE.
2. Replay: `findLoggedGame` returns the saved game. A replay skips every check below, including the guest checks.
3. `GameStartResolver.resolve`.
4. Visibility.
5. **`requireEachPlayerAtMostOnce`**, which replaces `requireEachAccountAtMostOnce`.
   - One pass in input order over two sets: one for `userId`s, one for `guestId`s. Account 7 and guest 7 are therefore not duplicates.
   - The second occurrence of either throws `InvalidInputException("sides[i].players[j].userId" | ".guestId", "DUPLICATE_PLAYER")`.
   - It reads no database.
6. `others.remove(caller)`.
7. `stripNames`, unchanged in shape. It rebuilds only players with a `newGuestName`, now as `new GamePlayerRequest(player.userId(), player.guestId(), stripped)` (both ids are null there, by `@oneOf`).
8. `requireFormat` per side, unchanged: a reused guest counts toward a singles or doubles side like any player.
9. `scoredOnBothSidesOrNeither`.
10. `requireScoresForTheSport`.
11. `requireUnderTheHourlyLimit`.
12. **`requireOwnGuests`.**
    - Collect the `guestId`s in input order. If there are none, return an empty map without a query.
    - Otherwise make one `findByIdInAndAddedByUserIdAndSource(ids, callerId, GuestSource.ORGANIZER)` call and return a `Map<Long, GuestParticipant>`.
    - The first id, in input order, missing from the result throws `InvalidInputException("sides[i].players[j].guestId", "GUEST_NOT_FOUND")`.
    - This query is served by `guest_participant_pkey` (`id = ANY(…)`), filtered on owner and source. Missing, foreign and RSVP ids all fail the same predicate in the same statement.
13. `requireAddable`, unchanged.
14. `saveAndFlush` the game, then location, owner, metadata.
15. **`saveSide`** receives the guest map.
    - Team: `team.getGuests().add(guests.get(player.guestId()))`. This is the managed instance, the only Java instance of that row in the context, so the identity set (F4) holds it once.
    - Singles: `participant.setGuestParticipantId(player.guestId())`.
    - New names still go through `saveGuest`.
16. Scores; `recordedGamePlayers.added` with `others` (accounts only; guest ids never enter it); flush; the existing `log.info`.

A refused call saves nothing, so it never counts toward the limit, which counts saved games. The database is read only for calls that passed every cheap check.

`GuestParticipantRepository` gains, in Task 4:

```java
List<GuestParticipant> findByIdInAndAddedByUserIdAndSource(Collection<Long> ids, Long addedByUserId, GuestSource source);
```

### D8. Errors, and who can receive each

| Error | Where | Who can receive it |
|---|---|---|
| top-level (from `me`'s `@PreAuthorize`; and on `dismissGameTag`'s own) | `me.guests`, `dismissGameTag` | a signed-out caller |
| BAD_REQUEST "first must be between 1 and 50." | `me.guests` | a signed-in caller sending `first` < 1 or > 50 |
| BAD_REQUEST "search must be at most 100 characters." / "search must not contain a NUL character." | `me.guests` | a signed-in caller |
| BAD_REQUEST "Invalid cursor." | `me.guests` | a signed-in caller sending an `after` that decodes to anything but a forward `{name, id}` keyset |
| Spring's own error for an `after` that does not decode at all | `me.guests` | a signed-in caller sending garbage; classification pinned by Task 2 ("Could not be determined") |
| `InvalidInputError DUPLICATE_PLAYER` at `….guestId` | `logGame` | a logger naming one guest twice |
| `InvalidInputError GUEST_NOT_FOUND` "This isn't one of your guests." | `logGame` | a logger naming an id that does not exist, belongs to another owner, or is one of their own RSVP +1s, all alike |
| `GameNotFoundError` "Game {id} not found" | `dismissGameTag` | a caller naming a game that does not exist, that they cannot read, or that they can open only through its link, all alike (F12) |
| none (null) | `Game.viewerTag`, `GameTag.addedBy` | these resolvers never error |

`LogGameResult` and the other existing unions are unchanged: `InvalidInputError` is already a member.

### D9. Where the dismissal lives (coordinator ruling on adversary Major 1; Task 6)

- **Schema.**

  ```sql
  -- V1, game_add_notice: new column after user_id
      note_dismissed_at  TIMESTAMPTZ,
  -- V1:466 replaced
  CREATE INDEX game_tag_user_game_idx ON game_tag (user_id, game_id);
  ```

- **Entity.** `GameAddNotice` gains `@Column(name = "note_dismissed_at") private Instant noteDismissedAt;` with a getter. Nothing sets it through the entity. `game_tag.dismissed_at` and `GameTag.getDismissedAt()` stay but are unused (removing them is a separate schema cleanup; "Not in this pull request").
- **The invariant: every tag has a notice row.** Verified in the code (F8):
  - `RecordedGamePlayers.added` is the only writer of `game_tag` and of `game_add_notice`. It is called from `logGame` (`GameRecordingServiceImpl:187`) and `UserRosterCommands` (`:326`).
  - In one call and one transaction, `added` saves a tag for each of `others`, then a notice for each of `others` that has none.
  - No code deletes a notice. The cascades that delete a notice (game, user) delete that person's tag for that game too.
  - So a tag never exists without its notice.
  - A test pins this after every scenario in `AddedYouNoteIntegrationTest`: `select count(*) from game_tag t left join game_add_notice n using (game_id, user_id) where n.game_id is null` is 0.
- **If a notice row were ever missing** (unreachable today):
  - `viewerTag` shows the tag with `dismissed: false` (left join);
  - `dismissGameTag` updates 0 rows and succeeds, so the note would stay visible.
  - That fails safe: a note shown, never a note hidden by mistake.
- **A dismissal needs no current tag, but it needs read access** (D12 step 2, `isReadable` with `linkAccess = false`; tagged games are LOGGED and standalone, so only owner, editor, participant and invitee roles can read them).
  - A removed manager keeps read access as an editor, so they can still dismiss, and the dismissal holds for a later re-add.
  - A removed non-manager gets `GameNotFoundError`, and nothing is written. No bypass is added for callers with a notice row.
  - **Cost if this is wrong:** a removed non-manager who is later added back sees the note again, because they could not dismiss it while they were off the game. They saw no note while removed (the client refreshes on `GameNotFoundError`), so the case needs a stale page.

### D10. `Game.viewerTag` (Task 6)

```java
// GameTagRepository (the derived finder of revision 1 is not added)
@Query("select new com.wilton.playground.core.repository.ViewerTagRow("
        + "t.id.gameId, t.taggedById, t.createdDate, n.noteDismissedAt) "
        + "from GameTag t left join GameAddNotice n on n.id.gameId = t.id.gameId and n.id.userId = t.id.userId "
        + "where t.id.userId = :userId and t.id.gameId in :gameIds")
List<ViewerTagRow> findViewerTags(@Param("userId") Long userId, @Param("gameIds") Collection<Long> gameIds);

public record ViewerTagRow(Long gameId, Long taggedById, Instant addedAt, Instant noteDismissedAt) {}   // core.repository

// GameTagService (core.service); GameTagServiceImpl (core.service.impl)
Map<Long, ViewerTagRow> getViewerTags(Collection<Long> gameIds, PlaygroundPrincipal principal);
Game dismissGameTag(Long gameId, PlaygroundPrincipal principal);                          // Task 7

// GameTagController (core.controller)
@BatchMapping(typeName = "Game", field = "viewerTag")
public Map<GameGraphQLDto, GameTagGraphQLDto> viewerTag(
        List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal)

public record GameTagGraphQLDto(Long addedById, Instant addedAt, boolean dismissed) {}   // core.controller.dto
```

- **The service.** It returns `Map.of()` without a query when the principal is null or anonymous (`SecurityConstants.ANONYMOUS_USER_ID`), or when `gameIds` is empty.
- **The batch mapping.**
  - It passes only games with `getRecording() != null`. Tags exist only on recorded games, so a page of planned games costs no query.
  - It fills a `HashMap`, so a game with no tag is absent and resolves to null.
- **The query's plan.** It is served by `game_tag_user_game_idx` (`user_id = ? AND game_id = ANY(…)` as Index Cond in both plan modes, DC11), plus one `game_add_notice_pkey` probe per tag found.
- **The DTO.**
  - `addedById` = `tagged_by_id`: the most recent adder, because a re-add writes a new tag.
  - `addedAt` = the tag's `created_date`: the time of the most recent add. It is never null, because tags are inserted through the entity.
  - `dismissed` = `note_dismissed_at != null`.

| Viewer | `viewerTag` |
|---|---|
| The person someone else added (by `logGame` or an organizer's add), while on the game | their note: `addedBy` = whoever added them most recently |
| The person who added them (logger, owner, editor) | null (no `game_tag` row for oneself: `game_tag_not_self`) |
| Another player, a link viewer, anyone signed in without a tag | null |
| Signed out | null, no query |
| A tagged person who removed themselves | null (tag deleted). Nobody else can add them back (`PlayerLeftGameError`) |
| A tagged manager who removed themselves and added themselves back | null: `added` drops the actor, so no tag is written |
| Removed by an organizer, then added back | a new tag (new `addedBy`, new `addedAt`). `dismissed` is whatever the notice row says: **still true if they had dismissed it**. No second notification (B2a-2 D22) |
| Moved between teams in one organizer batch | the same tag (not a leave or a join) |
| Moved between sides in two organizer calls | as "removed, then added back" |
| A tagged person and the tagger in a block, either direction | their note, with `addedBy` null (D11) |
| A tagged person whose tagger deleted their account | their note, with `addedBy` null (`ON DELETE SET NULL`) |

### D11. `GameTag.addedBy` (Task 6)

```java
@BatchMapping(typeName = "GameTag", field = "addedBy")
public List<UserGraphQLDto> addedBy(
        List<GameTagGraphQLDto> tags,
        @ContextValue(required = false) PlaygroundPrincipal principal,
        @ContextValue(required = false) BlockedUserContext blockedUserContext)
```

- **Return shape.** It returns a list in source order, not a map: two tags from different games can be equal records.
- **Steps.**
  1. Collect the non-null `addedById`s.
  2. Drop those for which `blockedUserContext.isBlocked(id)`. The context covers both directions. A null context means no block filter; it is null only for anonymous callers, who never reach a tag.
  3. Load the rest with one `playgroundUserService.getUsers(ids, Scrollable.ofSize(n), principal)` call, converted as `GameRecordingController.recordedBy` does.
  4. A null, blocked or deleted tagger resolves to null.
- **Departure.** This departs from the id-only redaction used by `recordedBy` and `selfRemovedUsers` (F13, DC3, Q3).

### D12. `dismissGameTag` (Task 7)

```java
// GameAddNoticeRepository
@Modifying
@Query("update GameAddNotice n set n.noteDismissedAt = :now, n.lastModifiedDate = :now, n.lastModifiedBy = :userId "
        + "where n.id.gameId = :gameId and n.id.userId = :userId and n.noteDismissedAt is null")
int dismissNote(@Param("gameId") Long gameId, @Param("userId") Long userId, @Param("now") Instant now);
```

- **Order in `GameTagServiceImpl.dismissGameTag`** (`@Transactional`):
  1. `gameRepository.findById(gameId)`, unlocked. A missing game throws `GameNotFoundException(gameId)`.
  2. If `!gameService.isReadable(game, principal)`, throw the same `GameNotFoundException(gameId)` (F12). Link-only access is not read access here. There is no log line.
  3. `gameAddNoticeRepository.dismissNote(gameId, principal.id(), Instant.now(clock))`. The row count is ignored.
  4. Return the game.
- **Constructors.** `GameTagServiceImpl` has an `@Autowired` public constructor using `Clock.systemUTC()` and a package-private one taking a `Clock`, as `GameRecordingServiceImpl` does.
- **Why a bulk update.**
  - It writes only the caller's own row, never inserts, and is idempotent in the database.
  - It needs no entity setter.
  - The audit columns are set in the statement, because a bulk update skips entity listeners.
  - No `clearAutomatically`: clearing would detach the `Game` the mutation returns, and nothing in this transaction loads the notice.
- **The mutation.**

  ```java
  @PreAuthorize("isAuthenticated()")
  @MutationMapping
  public Object dismissGameTag(
          @Argument DismissGameTagInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal)
  ```

  - It returns `DismissGameTagResponseGraphQLDto(GameGraphQLDto game)`, converted as other mutations convert a `Game`.
  - It catches `GameNotFoundException` and returns `new GameNotFoundError(e.getMessage(), gameId)`.
- **After the commit.** The response's `game.viewerTag` resolves after the mutation commits (data fetchers run in their own transactions), so it shows `dismissed: true` when the caller has a note.
- **Not added.** No Cerbos check beyond `isReadable`: the only row it can write is the caller's own. No rate limit: a repeat writes nothing. No event, no notification.
- **Archived games are moot.** Tags exist only on recorded games, recorded games are standalone, and an archive freeze reaches only games with a league or group. So `DismissGameTagResult` joins `openGameWriteUnions_stayWithoutGameReadOnlyError` (F15).

### D13. Dismissal lifecycle

| Event | `game_tag` row | `game_add_notice` row | Note |
|---|---|---|---|
| First added by someone else (`added`) | inserted | inserted, `note_dismissed_at` NULL | shown |
| `dismissGameTag` | unchanged | `note_dismissed_at` = now (first call only) | hidden |
| `dismissGameTag` again | unchanged | unchanged (0 rows) | hidden |
| `dismissGameTag` by someone never added to this game | none | none (0 rows) | none |
| `dismissGameTag` after being removed by an organizer, as an editor | none | `note_dismissed_at` = now | hidden after a re-add |
| `dismissGameTag` after being removed by an organizer, as a non-manager | none | unchanged (`GameNotFoundError`, D9) | shown again after a re-add |
| Removes themselves (`left`) | deleted | kept | gone (no tag) |
| Removed by an organizer (`left`) | deleted | kept | gone (no tag) |
| Added back by an organizer | new row (new tagger, new `created_date`) | kept as it was | hidden if dismissed before; shown, naming the new adder, if not |
| A manager adds themselves back after removing themselves | none (`added` drops the actor) | kept | none |
| Moved between teams in one batch | unchanged | unchanged | unchanged |
| Game deleted | cascaded | cascaded | gone |
| Tagger deletes their account | `tagged_by_id` NULL | unchanged | as before, `addedBy` null |
| The tagged person deletes their account | cascaded | cascaded | n/a |
| Either of them blocks the other | unchanged | unchanged | as before, `addedBy` null |

### D14. Locking

- **`me.guests`.** Read-only, no lock. Each page is one statement, so each page is a consistent snapshot. A concurrent `logGame` may change a count between pages, which is harmless.
- **`logGame` with `guestId`.** No lock on guest rows.
  - Guests are never deleted (F3), except by the owner's own account deletion, and there is no such path.
  - Owner and source are never updated.
  - The FK inserts into `team_instance_guests` / `individual_participant` take `FOR KEY SHARE` on the guest row at flush, which any number of concurrent reuses can hold together.
  - Deleting a guest's game cascades the attachments, not the guest.
- **`dismissGameTag`.** No game lock. Its only row lock is `FOR NO KEY UPDATE` on the caller's own `game_add_notice` row, taken by its last statement. Nothing waits on it except a cascade delete of that row, and it waits on nothing else, so it cannot be part of a cycle.
  - **Racing a removal** (`left` deletes `game_tag` rows under the game lock): different tables, so neither waits on the other. After both, there is no tag and the notice is dismissed; a later re-add shows a dismissed note.
  - **Racing a re-add** (`added` inserts a `game_tag` row and finds the existing notice by a plain select). This holds only for a caller who can still read the game in the committed state, that is, a removed editor (D9):
    - Neither waits on the other.
    - If the dismiss runs while the re-add is uncommitted, it updates the existing notice row without waiting, and the re-added note shows as dismissed.
    - In the other order, the result is the same.
    - A removed non-manager is not a participant until the re-add commits, so their dismiss gets `GameNotFoundError`, writes nothing, and the re-added note shows undismissed.
  - **Racing the very first add** (the notice insert is uncommitted): the caller is not yet a participant in the committed state, so the dismiss gets `GameNotFoundError` (an editor's dismiss would update 0 rows and succeed). This is unreachable from a real page: the person could not have seen that note yet.
  - **Racing a game deletion.** The cascade deletes the notice row.
    - If the dismiss updated first, the cascade waits until the dismiss commits, which is immediate.
    - If the cascade deleted first, the dismiss (which read the game before the delete committed) waits on the row lock. It then re-checks, updates 0 rows, and returns the `Game` it loaded; nested resolvers find no children. That is the same as every mutation that returns a game.
- **`viewerTag` / `addedBy`.** Reads, no lock.

### D15. Hot-path costs (one query per batch, never per row)

A `@BatchMapping` runs once per batch dispatch (per level of the query), never once per row.

| Path | Added cost |
|---|---|
| Any game list, feed or profile page not selecting `viewerTag` | none |
| A page selecting `viewerTag` | one `game_tag` query per batch dispatch for the page's recorded games, as an Index Cond on `game_tag_user_game_idx`, plus a notice PK probe per tag found; none for signed-out viewers or pages without recorded games |
| `GameTag.addedBy` | one `getUsers` query per batch dispatch over the taggers; the block set is the request's `BlockedUserContext` |
| `me.guests`, one page | one statement: an index range scan of the owner's `ORGANIZER` guests from the cursor, a heap fetch per row read, an existence probe (≤ 2 index-only probes) per prefix match, stopping after `first + 1` rows on a game; then a distinct-game count for those ≤ 51 rows only. Selecting `addedBy` on the nodes adds one `getUsers` query, for the owner. Worst case: D6 |
| `logGame` with no `guestId` | none |
| `logGame` with `guestId`s | one PK query (`id = ANY(…)`, ≤ 100 ids) |
| `dismissGameTag` | `findById`, `isReadable` (as `cancelGame`), one single-row update by PK, then the response's own resolvers |

### D16. Schema-convention checks (Tasks 2 and 7)

- **Task 2**, a new test, `ownedGuestFields_stayOffSharedTypes`:
  - `GuestParticipant` has no `gameCount` field;
  - `User` has no `guests` field;
  - `CurrentUser.guests` returns `OwnedGuestConnection!`.
- **Task 7:** `DismissGameTagResult` is added to the `openGameWriteUnions_stayWithoutGameReadOnlyError` list. The existing checks (Error member, `@PreAuthorize`, type resolution by `<Type>GraphQLDto` name) cover the rest.

## Privacy and abuse

- **A foreign or wrong `guestId` is indistinguishable from a missing one.**
  - A missing id, another owner's id, and the caller's own RSVP +1 all fail the same single query (D7 step 12), at the same step, with the same code, field and fixed message.
  - The error carries no id: `field` holds only indices.
  - The timing difference between a foreign id and a missing one is one heap fetch, which is not measurable over the network (adversary review).
  - Task 4's integration test compares the two full response bodies for equality.
- **Reusing a guest links games together.**
  - Before B2b, each logged game had its own guest row. After reuse, anyone who can view two games that share a reused guest sees the same guest id on both, so they learn that the same guest (not just the same name) played both.
  - **Accepted:** linking is what reuse is for (design O3, requirement P6 "the guest's game count goes up"), the guest has no account to protect, and the viewer must already be able to read both games.
  - Guest ids alone grant nothing: reuse needs ownership, and suggestions are owner-only.
- **`gameCount` can tell a former editor that a game still exists.**
  - An editor who added a guest to someone else's game owns that guest. After losing access to the game, their `me.guests` still counts it, and the count drops (or the guest disappears, DC2) when the game is deleted.
  - **Accepted for B2b:**
    - it is a count, shown only to the guest's owner, about a game they once edited;
    - an `ORGANIZER` guest is attached only by its owner today (db review), so the count changes only by the game's deletion.
  - **How it would be closed:** count only games the owner can still read, at the cost of a read check per game. That is out of scope here; it is revisited in B2c, where another manager can detach a guest ("Not in this pull request").
- **`me.guests` shows only the caller's guests.** There is no owner argument (D4). The owner-only fields stay off shared types (D16).
- **Cursors.** A cursor holds the lowercased name and id of a guest the caller owns. It is returned only to that owner and never logged (DC5). A forged one only moves the start point within the caller's own list. A malformed one is BAD_REQUEST.
- **Search text** is never logged, echoed in an error, or stored.
- **Notes.**
  - `viewerTag` is visible only to the tagged person.
  - `addedBy` is hidden in a block in either direction (DC3).
  - A dismissal is stored on the person's own notice row, which no other user can read.
- **Dismiss.** It can write only the caller's own notice row. An unreadable game is answered like a missing one. With no note, it is the same success as with one.
- **Abuse bounds.**
  - `first` ≤ 50; `search` ≤ 100 characters; repeated dismisses write nothing.
  - Notifications are unchanged: one `ADDED_TO_GAME` per person per game (B2a-2 D22).
  - **Guest creation is not bounded today** (F3); its cost to `me.guests` is ruled in D6, and the cap goes to B2c.

## Questions for the owner

| # | Question | Recommendation | Cost of the alternative |
|---|---|---|---|
| Q1 | Should a guest on no games (its only game was deleted) be left out of suggestions? | **Yes** (DC2). There is no guest-management screen, so this is the only way a typo guest ever goes away. | Drop the existence `LATERAL` (about 10 lines and one test). Typo guests then stay in suggestions forever, labelled "0 games", until a delete-guest feature exists. Cost to `me.guests` falls by one probe per row. |
| Q2 | Once someone dismisses the "added you" note on a game, should it stay dismissed for good, even if an organizer removes them and adds them back (including a move between sides done in two steps)? **Answer this together with B2a-2's open Q3** ("added you" notification once per game, ever): both apply the same rule. | **Yes, stays dismissed** (DC8, coordinator ruling). The person did nothing to cause the re-add, and the notification is already once per game. | "The note returns when an organizer removes and re-adds you": keep the dismissal on `game_tag.dismissed_at` instead (the existing column, which the tag delete clears). That is about 40 lines fewer than this plan (no new column, no join) and two tests change. If Q3 is answered "notify again after a gap", the note should follow the same gap: `added` would clear `note_dismissed_at` when it resends, about 10 more lines. |
| Q3 | When the friend and the person who added them have blocked each other (either way), should the note show no name? | **Yes** (DC3). The client shows "You were added to this game." | Show the name: a few lines, but it puts a blocked person's identity in the other's view. Use the id-only redaction instead: free, but the client's `displayName` selection fails with a non-null error (F13). |
| Q4 | Should `search` match only the start of a guest's name, ignoring case, as the design says? | **Yes.** It matches how people type a name, and the index keeps the page in order. | Matching anywhere in the name ("am" finds "Sam") needs the `pg_trgm` extension and a trigram index, and loses the ordered keyset scan: about 200 lines plus a database extension. A `COLLATE "C"` index does not help either: it serves prefixes only for literals, and it re-sorts names into byte order (db review). |

## Conflict table

| Source | Says | Code / this plan | Ruling |
|---|---|---|---|
| design §4 | `gameCount` by a second grouped query over the page's ids | Existence probe below `LIMIT`, count above it, one statement | DC1 |
| design §3 / §5 | Every `ORGANIZER` guest is suggested | Only those on ≥ 1 game | DC2, Q1 |
| design §5 `GameTag.addedBy` | Null only for a deleted account | Also null in a block | DC3, Q3 |
| design §10 | B2b is one M PR | Three PRs | DC4, D1 |
| user search (#211) | `KeysetWindows` | Native row comparison | DC5 |
| design §3 | `first ≤ 50` | BAD_REQUEST outside 1..50; `search` ≤ 100, no NUL | DC6 |
| design §5 | (a dismiss with no note is unstated) | Success, no change | DC7 |
| design §4 / B2a-2 V1 | The dismissal is `game_tag.dismissed_at` | `game_add_notice.note_dismissed_at`, for good | DC8, D9, Q2 |
| requirements T2 | The note is shown "until they dismiss it or remove themselves" | Matches; a dismissal also survives an organizer's re-add | DC8 |
| plan-B2a-2 Q3 (open) | One notification per person per game, ever | The note follows the same rule | Q2 (answer together) |
| design §4 | `game_tag_user_idx (user_id)` | `game_tag_user_game_idx (user_id, game_id)` | DC11 |
| design §9 | "gone after removal" is to be built | Already built in B2a-2 | DC9 |
| plan-B2a-2 DC1 | "B2b checks a `guestId` repeated within one `logGame`" | D7 step 5 | Done here |
| requirements P6 | "the guest's game count goes up" | `gameCount` counts distinct games; each reuse adds one | Matches |
| requirements T9 | A tagged player who blocks the logger keeps Remove Me | The note stays; `addedBy` is null | Matches, with Q3 |
| design §5 B3 `RecordGameSideInput.players` | Reuses `GamePlayerInput` for "the side's final roster" | `GUEST_NOT_FOUND` documented for `logGame` only | "Not in this pull request" (B3 accepts guests already on the game) |
| `GameController.game` | Unreadable game is FORBIDDEN, missing is not found | `dismissGameTag` answers both as `GameNotFoundError` | the `cancelGame` precedent (F12); `game(id)` in "Found, not fixed" |
| plan-B2a-2 "Not in this pull request" | `addGuestToTeamInstance` has no cap on logged games | `me.guests` cost depends on it | D6 ruling; cap in B2c |

## File map

**B2b-1**
- Modify: `V1:` (`:70`), `J:core/repository/GuestParticipantRepository.java`, `J:core/controller/dto/GuestParticipantGraphQLDto.java`, `J:core/controller/converter/GuestParticipantToGuestParticipantGraphQLDto.java`, `J:configuration/WebConfiguration.java`, `G:game.graphqls`.
- Create: `J:core/repository/OwnedGuestRow.java`, `J:core/service/GuestService.java`, `J:core/service/dto/OwnedGuest.java`, `J:core/service/impl/GuestServiceImpl.java`, `J:core/controller/GuestController.java`, `J:core/controller/converter/OwnedGuestToGuestParticipantGraphQLDto.java`.
- Tests: `GuestParticipantRepositoryTest` (create), `GameRecordingSchemaTest`, `GuestServiceImplTest` (create), `GuestControllerGraphQlTest` (create), `GameParticipantControllerGraphQlTest` (constructor call), `SchemaConventionsTest`, `GuestReuseIntegrationTest` (create).

**B2b-2**
- Modify: `J:core/repository/GuestParticipantRepository.java`, `J:core/controller/dto/GamePlayerInputGraphQLDto.java`, `J:core/service/dto/GamePlayerRequest.java`, `J:core/controller/converter/LogGameInputGraphQLDtoToLogGameRequest.java`, `J:core/service/impl/GameRecordingServiceImpl.java`, `J:common/controller/dto/error/InvalidInputError.java`, `G:game.graphqls` (`GamePlayerInput.guestId`, plus the reuse sentences added to the `GuestParticipant` and `CurrentUser.guests` descriptions).
- Tests: `GuestParticipantRepositoryTest`, `GameRecordingServiceImplTest`, `GameRecordingControllerGraphQlTest`, `InvalidInputErrorTest`, `AbstractGameRecordingIntegrationTest`, `GuestReuseIntegrationTest`.

**B2b-3**
- Modify: `V1:` (`game_add_notice`, `:466`), `J:core/domain/GameAddNotice.java`, `J:core/repository/GameTagRepository.java`, `J:core/repository/GameAddNoticeRepository.java`, `G:game.graphqls`, `G:schema.graphqls`.
- Create: `J:core/repository/ViewerTagRow.java`, `J:core/service/GameTagService.java`, `J:core/service/impl/GameTagServiceImpl.java`, `J:core/controller/GameTagController.java`, `J:core/controller/dto/GameTagGraphQLDto.java`, `J:core/controller/dto/DismissGameTagInputGraphQLDto.java`, `J:core/controller/dto/DismissGameTagResponseGraphQLDto.java`.
- Tests: `GameRecordingSchemaTest`, `GameTagRepositoryTest`, `GameAddNoticeRepositoryTest`, `GameTagServiceImplTest` (create), `GameTagControllerGraphQlTest` (create), `SchemaConventionsTest`, `AddedYouNoteIntegrationTest` (create; it may move the helpers it needs, such as `promote`, `editor` and `noticeCount`, from `AccountHoldersOnLoggedGamesIntegrationTest` into `AbstractGameRecordingIntegrationTest` as `protected`).

---

## B2b-1 — Guest suggestions

### Task 1: The owner-name index and the owned-guest page queries (about 360 lines)

**Seat:** design. Load `springboot-test-driven-development`, `jpa-patterns`, `postgres-patterns`.

**Files:**
- `V1:` (D2); `GuestParticipantRepository` (D3); `OwnedGuestRow` (create).
- Tests:
  - `GuestParticipantRepositoryTest` (create, `AbstractDataJpaTest`). Build users, games, teams and singles rows the way `GameRecordingSchemaTest` does. Use `JdbcTemplate` for the RSVP-source guest and for one guest on two teams of one game.
  - `GameRecordingSchemaTest`.

**Fixture rule.**
- Every guest in these tests is attached to at least one game (a `team_instance_guests` row or an `individual_participant` row), unless the test is about having no game. That includes the RSVP guest and the other owner's guests.
- Each filter-exclusion test also has one guest that passes every filter, so that an empty result cannot pass by accident.

**Interfaces:** Produces `findOwnedGuests`, `findOwnedGuestsAfter`, the composed constants, and `OwnedGuestRow`.

- [ ] **Step 0:** `mkdir -p /home/kevinlee/workspace/playground/playground-backend-b2b/.superpowers/sdd/plan-B2b && git merge-base HEAD main > /home/kevinlee/workspace/playground/playground-backend-b2b/.superpowers/sdd/plan-B2b/base-1.txt`. Confirm that `git status` is clean apart from `.claudedoc/`, and that HEAD descends from `391a076b`.
- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingSchemaTest
@Test void ownerNameIndex_replacesTheOwnerIndex() { }
  // pg_indexes: guest_participant_owner_name_idx's indexdef contains "(added_by_user_id, source, lower(display_name), id)";
  // guest_participant_added_by_idx absent.  catches: index not swapped
@Test void guestParticipantForeignKey_hasALeadingIndex() { }
  // the LeagueGameIndexCoverageTest query restricted to 'guest_participant'::regclass → empty.  catches: index without a leading owner column

// GuestParticipantRepositoryTest   (fixture rule above applies to every test)
@Test void findOwnedGuests_onlyTheOwnersGuests_sortedByLowerNameThenId() { }
  // owner A: "bob", "Alice", "alice" (ids ascending), all on games; owner B: "Al", on a game → [Alice, alice, bob]
  // catches: owner filter dropped (B's "Al" appears)
@Test void findOwnedGuests_rsvpGuestExcluded() { }
  // A's RSVP guest "Ann" on a singles game + A's organizer guest "Anna" on a game → only "Anna".  catches: source filter dropped
@Test void findOwnedGuests_guestOnNoGame_excluded() { }
  // A's "Sma" with no attachment + "Sam" on a game → only "Sam".  catches: existence LATERAL dropped (Review Focus 1)
@Test void findOwnedGuests_searchIsAPrefix_ignoringCase() { }
  // "Sam", "SALLY", "Isa", all on games; search "sa" → Sam, SALLY.  catches: prefix filter dropped (Isa appears)
@Test void findOwnedGuests_searchWithPercentOrUnderscore_isLiteral() { }   // "50%" → "50% Steve"; not "500 Club"
@Test void findOwnedGuests_emptySearch_matchesAll() { }
@Test void findOwnedGuests_countsTeamAndSinglesGames_eachGameOnce() { }
  // guest on a team game, a singles game, and both teams of a third game (hand-built) → gameCount 3.
  // catches: count without DISTINCT (4)
@Test void findOwnedGuests_onlyPageRowsAreCounted_limitHonoured() { }       // limit 2 of 3 → 2 rows, each with its count
@Test void findOwnedGuests_projectionReadsEveryField() { }                // id, displayName (original case), addedByUserId, sortName, gameCount
@Test void findOwnedGuestsAfter_tiedNames_nextPageStartsAfterTheId() { }
  // "Sam", "sam", "SAM" → after ("sam", id1) → [id2, id3].  catches: name-only comparison (returns [])
@Test void findOwnedGuestsAfter_continuesFromTheCursor_noRepeatNoSkip() { }
@Test void ownedGuests_genericPlan_walksTheOwnerNameIndex() { }
  // In the test transaction (JdbcTemplate shares the @DataJpaTest connection):
  //   SET LOCAL enable_seqscan = off; SET LOCAL enable_bitmapscan = off;
  // For OWNED_GUESTS_FIRST_PAGE and OWNED_GUESTS_NEXT_PAGE, replace :ownerId, :search, :afterName, :afterId, :limit with
  // $1.. in that order, and run EXPLAIN (GENERIC_PLAN, COSTS OFF).
  // Assert for both: a line "Index Scan using guest_participant_owner_name_idx"; no "Sort Key:" line containing "lower(" or "sort_name".
  // Assert for the next-page query: an "Index Cond" line containing "ROW(lower(display_name), id) >".
  // A "Sort Key: … game_id" line under the count aggregate is expected (F18).
```

- [ ] **Step 2: RED** (`t1-red.log`) with `--tests 'com.wilton.playground.core.repository.GameRecordingSchemaTest' --tests 'com.wilton.playground.core.repository.GuestParticipantRepositoryTest'`.
- [ ] **Step 3: Implement** D2 and D3.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest'` (`t1-green.log`). If no `Index Cond` line holds the `ROW(…) >` comparison, stop and report (D3 stop rule). Then run the full suite (`t1-all.log`).
- [ ] **Required mutations, one per filter.** Each must make its named test fail:
  - Drop `g.source = 'ORGANIZER'` → `findOwnedGuests_rsvpGuestExcluded`.
  - Drop `g.added_by_user_id = :ownerId` (replace it with `true`) → `findOwnedGuests_onlyTheOwnersGuests_sortedByLowerNameThenId`.
  - Drop the `starts_with` predicate → `findOwnedGuests_searchIsAPrefix_ignoringCase`.
  - Drop the existence `LATERAL` → `findOwnedGuests_guestOnNoGame_excluded`.
  - Replace the row comparison with `lower(g.display_name) > :afterName` → `findOwnedGuestsAfter_tiedNames_nextPageStartsAfterTheId`.
  - Count without `DISTINCT` → `findOwnedGuests_countsTeamAndSinglesGames_eachGameOnce`.
- [ ] **Step 5: Commit** `feat(game): index guests by owner and name, and page an owner's guests with their game counts`.

### Task 2: `me.guests` (about 680 lines)

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`, `springboot-security`.

**Files:**
- Create: `OwnedGuest`, `GuestService`, `GuestServiceImpl`, `GuestController`, `OwnedGuestToGuestParticipantGraphQLDto`.
- Modify:
  - `GuestParticipantGraphQLDto` (+ `gameCount`);
  - `GuestParticipantToGuestParticipantGraphQLDto` (passes `null`);
  - `WebConfiguration` (register the new converter);
  - `G:game.graphqls` (the `GuestParticipant` description, `OwnedGuestEdge`, `OwnedGuestConnection`, `extend type CurrentUser`).
- Tests:
  - `GuestServiceImplTest`;
  - `GuestControllerGraphQlTest` (`@GraphQlTest({UserController.class, GuestController.class})`, with `me` set up as `UserControllerGraphQlTest` does);
  - `GameParticipantControllerGraphQlTest` (constructor call);
  - `SchemaConventionsTest`;
  - `GuestReuseIntegrationTest` (create, extends `AbstractGameRecordingIntegrationTest`).

**Interfaces:** Consumes Task 1. Produces `GuestService.getOwnedGuests`, `OwnedGuest`, and `GuestParticipantGraphQLDto.gameCount`.

- [ ] **Step 1: Write the failing tests.**

```java
// GuestServiceImplTest
@Test void firstPage_fetchesLimitPlusOne_ownerIsThePrincipal() { }       // verify(findOwnedGuests)(principal.id(), "", 11)
@Test void moreThanLimit_hasNextTrue_extraRowDropped() { }
@Test void exactlyLimit_hasNextFalse() { }
@Test void positions_areSortNameAndId() { }                               // positionAt(i) keys {"name": sortName, "id": id}
@Test void afterCursor_usesTheAfterQuery_integerIdNormalisedToLong() { }  // {"name": "sam", "id": 7 (Integer)} → afterId 7L
@Test void cursorWithoutNameOrId_invalidCursor_noQuery() { }              // IllegalArgumentException "Invalid cursor."
@Test void cursorWithExtraKeyOrWrongTypes_invalidCursor_noQuery() { }
@Test void cursorNameWithANul_invalidCursor_noQuery() { }                 // catches: NUL reaches pgjdbc (INTERNAL)
@Test void offsetPosition_invalidCursor_noQuery() { }                     // ScrollPosition.offset(5). catches: ClassCastException → INTERNAL
@Test void backwardPosition_invalidCursor_noQuery() { }
@Test void search_nullBecomesEmpty_otherwiseStripped() { }                // "  Sa " → "Sa"

// GuestControllerGraphQlTest
@Test void guests_defaultFirstIsTen() { }
@Test void guests_firstZeroOrFiftyOne_badRequest_fixedMessage_noServiceCall() { }   // catches: no cap
@Test void guests_searchOverOneHundred_badRequest_messageDoesNotEchoIt() { }
@Test void guests_searchWithANul_badRequest_noServiceCall() { }           // "a\u0000". catches: NUL reaches pgjdbc
@Test void guests_afterNotBase64_classificationPinned() { }               // expected BAD_REQUEST; see "Could not be determined"
@Test void guests_offsetCursor_badRequest() { }                           // after = base64("O_5")
@Test void guests_edgesCarryGameCount_cursor_andNode() { }
@Test void guests_hasNextPage_fromTheWindow() { }
@Test void guests_signedOut_refusedAtMe_noServiceCall() { }
  // RED (field missing). Enforced by me's @PreAuthorize (F11); no mutation of guests' own annotation can fail it.

// SchemaConventionsTest
@Test void ownedGuestFields_stayOffSharedTypes() { }                       // D16. catches: gameCount put on GuestParticipant

// GuestReuseIntegrationTest
@Test void guests_afterLoggingWithANewGuest_listsItWithOneGame() { }
@Test void guests_otherOwnersGuests_neverListed() { }
@Test void guests_tiedNamesAcrossThePageBoundary_noRepeatNoSkip() { }      // Review Focus 2: first 2, then after
@Test void guests_searchIsCaseInsensitivePrefix() { }
@Test void guests_typoGuestOnADeletedGame_disappears() { }                 // Review Focus 1; deleteGame through the API
@Test void guests_addedWithAddGuestToTeamInstanceOnAPlannedGame_listed() { }
  // RED (field missing). catches: suggestions limited to guests made by logGame (e.g. a filter on games with origin LOGGED)
@Test void guests_addedByIsTheOwner() { }                                  // RED. catches: the converter maps addedByUserId wrongly
@Test void guests_rsvpPlusOneFromAGroupGame_notListed() { }
  // Only if an existing integration helper materialises an RSVP +1 through the API (GameFromSeriesServiceImpl /
  // OccurrenceRsvpServiceImpl paths; see LeagueScheduledJobsIntegrationTest). Otherwise omit it and say so in the task
  // report: Task 1's repository test covers the filter.
```

- [ ] **Step 2: RED** (`t2-red.log`) with `--tests 'com.wilton.playground.core.service.impl.GuestServiceImplTest' --tests 'com.wilton.playground.core.controller.GuestControllerGraphQlTest' --tests 'com.wilton.playground.configuration.graphql.SchemaConventionsTest' --tests 'com.wilton.playground.integration.GuestReuseIntegrationTest'`.
- [ ] **Step 3: Implement** D4, D5, D16 (Task 2 part) and the Task 2 schema lines.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.core.controller.GameParticipantControllerGraphQlTest' --tests 'com.wilton.playground.ModularityTests'` (`t2-green.log`). Then run the full suite (`t2-all.log`).
- [ ] **Required mutations:**
  - Remove the `first` range check → `guests_firstZeroOrFiftyOne_badRequest_fixedMessage_noServiceCall` fails.
  - Cast the position straight to `KeysetScrollPosition` without the type check → `offsetPosition_invalidCursor_noQuery` fails.
- [ ] **Step 5: Commit** `feat(user): list your guests for reuse, by name, with how many games each is on`.

### Task 3: B2b-1 ready gate (about 0 lines)

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure, run `spotlessApply` and commit `style: apply spotless`.
- [ ] **Step 2:** Run the full suite once (`b2b1-all.log`) and record the totals.
- [ ] **Step 3: Scope checks** (base = `base-1.txt`):
  - `git diff $(cat …/base-1.txt) --name-only -- src/main` equals the B2b-1 file map;
  - no added `log.` line; no added comment except SDL `"""` lines;
  - no new use of `KeysetWindows` / `KeysetQueryBuilder`;
  - `grep -n "guest_participant_added_by_idx" src/main/resources/db/migration/V1__initial_schema.sql` returns nothing.
- [ ] **Step 4: Measure (optional, read-only).** If `/tmp/claude-1000/s/469229652006/scratchpad/b2bdb/` still exists, load `schema.sql` and `big.sql` into a throwaway `postgis/postgis:18-3.6` container. Run the shipped page queries under `plan_cache_mode = force_custom_plan` and `force_generic_plan`, for a typical owner, the 4,000-orphan owner and the 1,000×50 owner, with search `""`, a two-letter prefix, and a prefix matching nothing. Target: under 5 ms and under 10k buffers per page, except the orphan owner (D6). Remove the container afterwards. If the folder is gone, say so in the PR description.
- [ ] **Step 5: Diff review:**
  - one statement per page, with existence below the `LIMIT` and the count above it;
  - the `first`, `search` and cursor checks run before any query;
  - SDL equals §"GraphQL schema diff" B2b-1.
- [ ] **Step 6: PR description:**
  - goal; verification counts; behaviour changes (B2b-1); exact SDL diff (B2b-1);
  - DC1, DC2, DC5, DC6 and D6 one line each; Q1 and Q4; "Not in this pull request".
  - No `.claudedoc` links; the Claude Code line last.

---

## B2b-2 — Reuse a guest when logging

### Task 4: Reuse a guest in `logGame` (about 550 lines)

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`.

**Files:**
- `GuestParticipantRepository` (+ `findByIdInAndAddedByUserIdAndSource`).
- `GamePlayerInputGraphQLDto` (+ `Long guestId`).
- `GamePlayerRequest` (+ `Long guestId` as the middle component; update the 8 calls, F6).
- `LogGameInputGraphQLDtoToLogGameRequest.player`.
- `GameRecordingServiceImpl` (D7).
- `InvalidInputError` (`GUEST_NOT_FOUND`).
- `G:game.graphqls` (`GamePlayerInput.guestId`; the description edits to `GuestParticipant` and `CurrentUser.guests` in §"GraphQL schema diff" B2b-2).
- Tests:
  - `GuestParticipantRepositoryTest`;
  - `GameRecordingServiceImplTest`;
  - `GameRecordingControllerGraphQlTest`;
  - `InvalidInputErrorTest`;
  - `AbstractGameRecordingIntegrationTest` (`record LogPlayer(boolean me, String guestName, Long userId, Long guestId)`; existing helpers pass `null`; `static LogSide guestId(Long id)`; `side()` renders `{ guestId: "<id>" }`);
  - `GuestReuseIntegrationTest`.

**Interfaces:** Produces `findByIdInAndAddedByUserIdAndSource`. Nothing later uses it.

- [ ] **Step 0:** After B2b-1 merges: `git switch main && git pull && git switch -c feat/0109-b2b2-guest-reuse-logging && git merge-base HEAD main > /home/kevinlee/workspace/playground/playground-backend-b2b/.superpowers/sdd/plan-B2b/base-2.txt`.
- [ ] **Step 1: Write the failing tests.**

```java
// GuestParticipantRepositoryTest
@Test void findByIdInAndAddedByUserIdAndSource_onlyOwnersOrganizerRows() { }
  // ids of: A's organizer guest, A's RSVP guest, B's guest, a missing id → only the first.  catches: source or owner filter dropped

// GameRecordingServiceImplTest
@Test void sameGuestTwice_duplicateAtTheSecondPlace_beforeAnyLookup() { }   // field "sides[1].players[0].guestId"; only the replay lookup ran
@Test void sameGuestTwiceInOneSide_duplicate() { }
@Test void accountAndGuestWithTheSameNumber_notADuplicate() { }             // userId 7, guestId 7. catches: one shared set
@Test void ownGuest_team_loadedInstanceAttached_noNewGuestSaved() { }       // team.getGuests() contains the loaded instance; saveGuest never
@Test void ownGuest_singles_setsTheGuestParticipantId() { }
@Test void missingOrForeignGuest_guestNotFound_firstMissingInInputOrder_nothingSaved() { }
  // repository returns only guest 2 of [3, 2, 5] → field of 3; no saveAndFlush
@Test void guestCheck_afterTheRateLimit_beforeTheAccountChecks_andTheInsert() { }
  // InOrder(count…After, findByIdInAndAddedByUserIdAndSource, findIdsByIdIn, blockedAmong, saveAndFlush)
@Test void guestQuery_scopedToTheCallerAndOrganizer() { }                   // verify(…)(ids, callerId, ORGANIZER)
@Test void noGuestIds_noGuestQuery() { }
@Test void replay_skipsTheGuestCheck() { }
@Test void reusedGuest_neverPassedToAdded() { }
  // verify(recordedGamePlayers).added(gameId, {friend}, caller) with no guest id.  catches: guest ids added to `others`

// GameRecordingControllerGraphQlTest
@Test void logGame_guestId_reachesTheRequest() { }
@Test void logGame_guestNotFound_invalidInputError_fixedMessage() { }
@Test void logGame_guestIdAndNewGuestNameTogether_oneOfRefused() { }
  // RED (unknown field before). Asserts the @oneOf-specific validation message, not just "an error".
  // catches: @oneOf removed from GamePlayerInput

// InvalidInputErrorTest
@Test void guestNotFound_message() { }                                      // "This isn't one of your guests."

// GuestReuseIntegrationTest
@Test void logGame_reusesAGuest_sameIdOnTheGame_gameCountTwo_oneGuestRow() { }   // requirement P6
@Test void logGame_reusedGuestInSingles_isTheSide() { }
@Test void logGame_anotherOwnersGuestId_sameAnswerAsAMissingId_nothingSaved() { }
  // Review Focus 3: B logs a PUBLIC game with guest "Kim"; A reads its id from the game page; A's logGame with it and
  // A's logGame with (max id + 1000) → equal JSON bodies; A's logged game count unchanged.  catches: owner filter dropped
@Test void logGame_ownRsvpGuest_guestNotFound() { }                         // the RSVP row is hand-built with JdbcTemplate. catches: source filter dropped
@Test void logGame_sameGuestOnBothTeams_duplicate_nothingSaved() { }        // Review Focus 4. catches: guest duplicate check dropped
@Test void logGame_reusedGuestsInDoubles_countTowardTheSideSize() { }
  // RED (unknown field before). Two reused guests plus the caller on one doubles side → SIDE_SIZE.
  // catches: requireFormat counts only userId / newGuestName players
@Test void logGame_reusedGuest_nobodyNotified() { }
  // RED. A friend and a reused guest: only the friend is notified; no game_tag row for any guest id.
  // catches: guest ids passed to recordedGamePlayers.added
```

- [ ] **Step 2: RED** (`t4-red.log`) with `--tests 'com.wilton.playground.core.repository.GuestParticipantRepositoryTest' --tests 'com.wilton.playground.core.service.impl.GameRecordingServiceImplTest' --tests 'com.wilton.playground.core.controller.GameRecordingControllerGraphQlTest' --tests 'com.wilton.playground.common.controller.dto.error.InvalidInputErrorTest' --tests 'com.wilton.playground.integration.GuestReuseIntegrationTest'`.
- [ ] **Step 3: Implement** D7 and the B2b-2 schema lines (`GamePlayerInput.guestId` and the two description edits).
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.integration.GameRecordingIntegrationTest' --tests 'com.wilton.playground.integration.AccountHoldersOnLoggedGamesIntegrationTest' --tests 'com.wilton.playground.integration.GameRecordingConcurrencyIntegrationTest' --tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest'` (`t4-green.log`). Then run the full suite (`t4-all.log`).
- [ ] **Required mutations:**
  - Load guests with `findAllById` (no owner or source filter) → `logGame_anotherOwnersGuestId_sameAnswerAsAMissingId_nothingSaved` and `logGame_ownRsvpGuest_guestNotFound` fail.
  - Skip `guestId`s in `requireEachPlayerAtMostOnce` → `logGame_sameGuestOnBothTeams_duplicate_nothingSaved` fails.
  - In `requireFormat`, count only players with a `userId` or `newGuestName` → `logGame_reusedGuestsInDoubles_countTowardTheSideSize` fails.
  - Add each reused `guestId` to `others` before `added` → `logGame_reusedGuest_nobodyNotified` and `reusedGuest_neverPassedToAdded` fail.
- [ ] **Step 5: Commit** `feat(game): reuse one of your guests when logging a game`.

### Task 5: B2b-2 ready gate (about 0 lines)

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure, run `spotlessApply` and commit `style: apply spotless`.
- [ ] **Step 2:** Run the full suite once (`b2b2-all.log`) and record the totals.
- [ ] **Step 3: Scope checks** (base = `base-2.txt`):
  - the `src/main` diff equals the B2b-2 file map;
  - no added `log.` line; no added comment except SDL `"""` lines.
- [ ] **Step 4: Diff review:**
  - D7 order: duplicates before any read; guests after the rate limit and before accounts;
  - the guest query is scoped to owner and `ORGANIZER`;
  - one answer for missing, foreign and RSVP ids;
  - SDL equals §"GraphQL schema diff" B2b-2.
- [ ] **Step 5: PR description:**
  - goal; verification counts; behaviour changes (B2b-2); exact SDL diff (B2b-2);
  - D7 one line; the privacy note on reuse linking games; "Not in this pull request" (including the B3 line).
  - No `.claudedoc` links; the Claude Code line last.

---

## B2b-3 — The "added you" note

### Task 6: `note_dismissed_at`, `Game.viewerTag` and `GameTag.addedBy` (about 740 lines)

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`, `jpa-patterns`, `postgres-patterns`.

**Files:**
- `V1:` (D9: `game_add_notice.note_dismissed_at`, `game_tag_user_game_idx`).
- `GameAddNotice` (+ `noteDismissedAt` and its getter).
- `GameTagRepository` (+ `findViewerTags`).
- Create: `ViewerTagRow`, `GameTagService` (`getViewerTags` only), `GameTagServiceImpl`, `GameTagGraphQLDto`, and `GameTagController` (the two batch mappings).
- `G:game.graphqls` (`Game.viewerTag`, `type GameTag`).
- Tests:
  - `GameRecordingSchemaTest`, `GameTagRepositoryTest`, `GameTagServiceImplTest` (create);
  - `GameTagControllerGraphQlTest` (create; `@GraphQlTest({GameTagController.class, GameController.class})`);
  - `AddedYouNoteIntegrationTest` (create).

**Interfaces:** Produces `GameTagService.getViewerTags`, `ViewerTagRow`, `GameTagGraphQLDto`, `GameTagServiceImpl` (Task 7 adds the dismiss), and `GameAddNotice.noteDismissedAt`.

- [ ] **Step 0:** After B2b-2 merges: `git switch main && git pull && git switch -c feat/0109-b2b3-added-you-note && git merge-base HEAD main > /home/kevinlee/workspace/playground/playground-backend-b2b/.superpowers/sdd/plan-B2b/base-3.txt`.
- [ ] **Step 1: Write the failing tests.**

```java
// GameRecordingSchemaTest
@Test void addNotice_noteDismissedAt_nullableTimestamptz() { }             // information_schema.columns
@Test void gameTagUserGameIndex_replacesTheUserIndex() { }                 // indexdef "(user_id, game_id)"; game_tag_user_idx absent
@Test void gameTagAndAddNoticeForeignKeys_haveALeadingIndex() { }          // coverage query for game_tag, game_add_notice

// GameTagRepositoryTest
@Test void findViewerTags_onlyThatUsersTagsOnThoseGames() { }             // catches: user predicate dropped
@Test void findViewerTags_carriesTaggerAddedAtAndTheNoticesDismissal() { } // notice with note_dismissed_at set by JdbcTemplate
@Test void findViewerTags_tagWithoutANotice_stillReturned_notDismissed() { }   // hand-built tag only (D9 fail-safe)

// GameTagServiceImplTest
@Test void getViewerTags_nullOrAnonymous_emptyWithoutAQuery() { }
@Test void getViewerTags_emptyGameIds_noQuery() { }
@Test void getViewerTags_keyedByGameId_forTheViewer() { }                   // verify(findViewerTags)(principal.id(), ids)

// GameTagControllerGraphQlTest
@Test void viewerTag_plannedGame_nullWithoutAServiceCall() { }
@Test void viewerTag_mapsAddedAtAndDismissed() { }
@Test void viewerTag_aPageOfGames_oneServiceCall() { }                      // games list of 3 recorded games → times(1)
@Test void viewerTag_noTag_null() { }
@Test void addedBy_resolvesTheTagger_oneUserLookup() { }
@Test void addedBy_blockedEitherWay_null() { }                              // catches: block check dropped
@Test void addedBy_nullBlockContext_noFilter() { }
@Test void addedBy_deletedTagger_null() { }

// AddedYouNoteIntegrationTest extends AbstractGameRecordingIntegrationTest
// Requirement lines: T2, T9; design §9 B2b "note shown … gone after removal". Each test ends with assertEveryTagHasANotice().
@Test void loggedWithAFriend_friendSeesTheNote_addedByTheLogger_notDismissed() { }
@Test void organizerAddsAFriend_friendSeesTheNote_addedByTheOrganizer() { }
@Test void noteVisibleOnlyToTheTaggedPerson() { }
  // logger, another tagged player (their own tag only), a link viewer, signed out → null for this tag.  catches: viewer filter dropped
@Test void friendRemovesThemselves_noteGone() { }
  // RED (field missing). catches: viewerTag read from game_add_notice alone (the notice outlives the tag)
@Test void organizerRemovesAndReAdds_neverDismissed_freshNoteNamingTheNewAdder_oneNotification() { }
  // owner adds F; owner removes F; editor E adds F back → addedBy E, addedAt later than the first; notifications for F = 1
@Test void managerTaggedThenRemovesAndReAddsThemselves_noNote() { }
  // owner adds F; owner promotes F to editor; F removes themselves; F adds themselves back → viewerTag null (actor never tagged)
@Test void movedBetweenTeamsInOneBatch_noteKept() { }
  // RED (field missing). Pins B2a-2's "a move in one batch is not a leave" through the new field; B2a-2's
  // rosterBatch_movingAPlayerBetweenTeams… mutation covers the rule, so no mutation of its own.
@Test void friendBlocksTheLogger_noteStays_addedByNull() { }                // Review Focus 7, T9
@Test void loggerBlocksTheFriend_noteStays_addedByNull() { }
```

- [ ] **Step 2: RED** (`t6-red.log`) with `--tests 'com.wilton.playground.core.repository.GameRecordingSchemaTest' --tests 'com.wilton.playground.core.repository.GameTagRepositoryTest' --tests 'com.wilton.playground.core.service.impl.GameTagServiceImplTest' --tests 'com.wilton.playground.core.controller.GameTagControllerGraphQlTest' --tests 'com.wilton.playground.integration.AddedYouNoteIntegrationTest'`.
- [ ] **Step 3: Implement** D9, D10, D11 and the Task 6 schema lines.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.core.repository.GameAddNoticeRepositoryTest' --tests 'com.wilton.playground.configuration.graphql.SchemaConventionsTest' --tests 'com.wilton.playground.integration.AccountHoldersOnLoggedGamesIntegrationTest' --tests 'com.wilton.playground.RepositoryQueryNamingConventionsTest' --tests 'com.wilton.playground.ModularityTests'` (`t6-green.log`). Then run the full suite (`t6-all.log`).
- [ ] **Required mutations:**
  - Query tags by game ids only (drop the user) → `findViewerTags_onlyThatUsersTagsOnThoseGames` and `noteVisibleOnlyToTheTaggedPerson` fail.
  - Skip the block filter in `addedBy` → `addedBy_blockedEitherWay_null` and `friendBlocksTheLogger_noteStays_addedByNull` fail.
  - Read the note from `game_add_notice` alone (select the notice rows for the viewer, without `game_tag`) → `friendRemovesThemselves_noteGone` fails.
- [ ] **Step 5: Commit** `feat(game): show people the "added you" note on games someone else put them on`.

### Task 7: `dismissGameTag` (about 560 lines)

**Seat:** design. Load `springboot-test-driven-development`, `graphql-best-practice`, `jpa-patterns`.

**Files:**
- `GameAddNoticeRepository` (+ `dismissNote`).
- `GameTagService` / `GameTagServiceImpl` (+ `dismissGameTag`; the two constructors with `Clock`, `GameRepository`, `GameService`, `GameAddNoticeRepository`).
- Create: `DismissGameTagInputGraphQLDto`, `DismissGameTagResponseGraphQLDto`.
- `GameTagController` (the mutation).
- `G:game.graphqls` (input, response, union); `G:schema.graphqls` (the mutation).
- `SchemaConventionsTest` (open-write list).
- Tests: `GameAddNoticeRepositoryTest`, `GameTagServiceImplTest`, `GameTagControllerGraphQlTest`, `SchemaConventionsTest`, `AddedYouNoteIntegrationTest`.

**Interfaces:** Consumes Task 6. Produces the mutation.

- [ ] **Step 1: Write the failing tests.**

```java
// GameAddNoticeRepositoryTest   (read back with JdbcTemplate: the @Modifying update leaves loaded entities stale)
@Test void dismissNote_setsNoteDismissedAtAndAudit_thenZeroRowsOnTheSecondCall() { }
  // first call → 1; note_dismissed_at, last_modified_by, last_modified_date read back by JdbcTemplate;
  // second call (later clock) → 0 and note_dismissed_at unchanged.  catches: "noteDismissedAt is null" dropped
@Test void dismissNote_otherUsersNoticeOnTheSameGame_untouched() { }
@Test void dismissNote_noNotice_zeroRows() { }

// GameTagServiceImplTest
@Test void dismiss_missingGame_gameNotFound_noUpdate() { }
@Test void dismiss_unreadableGame_sameGameNotFound_noUpdate() { }           // catches: isReadable dropped
@Test void dismiss_readable_updatesWithTheClockNow_returnsTheGame() { }
@Test void dismiss_noNotice_succeeds() { }                                    // repository returns 0

// GameTagControllerGraphQlTest
@Test void dismissGameTag_returnsTheGame() { }
@Test void dismissGameTag_gameNotFound_errorWithTheSentId() { }
@Test void dismissGameTag_signedOut_topLevelError_noServiceCall() { }

// SchemaConventionsTest: DismissGameTagResult in openGameWriteUnions_stayWithoutGameReadOnlyError (guard after the edit)

// AddedYouNoteIntegrationTest   (each ends with assertEveryTagHasANotice())
@Test void friendDismisses_responseAndNextReadShowDismissed() { }
@Test void dismissTwice_secondSucceeds_dismissedAtUnchanged() { }             // note_dismissed_at by JdbcTemplate before and after
@Test void loggerDismissesOnTheirOwnGame_succeeds_nothingWritten() { }        // no notice row for the logger
@Test void dismissOnAnUnreadablePrivateGame_sameAsAMissingGame() { }          // equal bodies apart from gameId
@Test void dismissOnAPublicGameOpenedOnlyByLink_gameNotFound() { }            // matches the SDL text
@Test void organizerRemovesAndReAdds_dismissed_staysDismissed() { }
  // Review Focus 5; Q2. owner adds F; F dismisses; owner removes F; owner adds F back → viewerTag non-null, dismissed true;
  // notifications for F = 1.  catches: dismissal stored on game_tag (cleared by the re-add)
@Test void movedBetweenSidesInTwoCalls_dismissed_staysDismissed() { }
@Test void dismissAfterBeingRemoved_thenReAdded_staysDismissed() { }
  // owner adds F; owner promotes F to editor (promote helper); owner removes F from the roster; F dismisses from a stale
  // page (F still reads the game as an editor) → DismissGameTagResponse; owner adds F back → viewerTag dismissed true (D9)
@Test void dismissAfterBeingRemoved_notAManager_gameNotFound_reAddShowsTheNote() { }
  // owner adds F (not an editor); owner removes F; F dismisses → GameNotFoundError, note_dismissed_at still NULL
  // (JdbcTemplate); owner adds F back → viewerTag dismissed false.  catches: isReadable bypassed for callers with a notice row
@Test void friendBlocksTheLogger_noteStays_addedByNull_canDismiss() { }       // Review Focus 7
@Test void dismissRacingRemoval_neitherWaits_noteDismissed_noTag() { }
  // GameRowLockGate.holding(…, "remove", step = JdbcTemplate DELETE FROM game_tag WHERE game_id = ? AND user_id = ?);
  // while held, the friend's dismiss completes within 2 s (it must not wait); release; no tag; note_dismissed_at set.
@Test void dismissRacingReAdd_doesNotWait_reAddedNoteShowsDismissed() { }
  // friend added, promoted to editor, removed from the roster (still reads the game as an editor), never dismissed;
  // gate holds an uncommitted INSERT INTO game_tag (the re-add's insert);
  // the friend's dismiss completes within 2 s while held; release (commit); viewerTag dismissed true.
@Test void dismissRacingGameDeletion_waitsThenSucceeds_noDeadlock() { }
  // gate holds DELETE FROM game_add_notice WHERE game_id = ? AND user_id = ? (what the cascade does to this row);
  // the friend's dismiss runs on another thread; gate.awaitWaiterOn("update game_add_notice") before commit;
  // commit; the dismiss returns DismissGameTagResponse within the gate's timeout; no notice row.
```

- [ ] **Step 2: RED** (`t7-red.log`) with `--tests 'com.wilton.playground.core.repository.GameAddNoticeRepositoryTest' --tests 'com.wilton.playground.core.service.impl.GameTagServiceImplTest' --tests 'com.wilton.playground.core.controller.GameTagControllerGraphQlTest' --tests 'com.wilton.playground.configuration.graphql.SchemaConventionsTest' --tests 'com.wilton.playground.integration.AddedYouNoteIntegrationTest'`.
- [ ] **Step 3: Implement** D12, D16 (Task 7 part) and the Task 7 schema lines. Confirm that the Hibernate log shows the bulk update rendered as `update game_add_notice …`, the fragment the race test waits on.
- [ ] **Step 4: GREEN** with the Step 2 command plus `--tests 'com.wilton.playground.ModularityTests'` (`t7-green.log`). Then run the full suite (`t7-all.log`).
- [ ] **Required mutations:**
  - Drop the `isReadable` check → `dismiss_unreadableGame_sameGameNotFound_noUpdate` and `dismissOnAnUnreadablePrivateGame_sameAsAMissingGame` fail.
  - Drop `and n.noteDismissedAt is null` → `dismissNote_setsNoteDismissedAtAndAudit_thenZeroRowsOnTheSecondCall` and `dismissTwice_secondSucceeds_dismissedAtUnchanged` fail.
  - Write the dismissal to `game_tag.dismissed_at` and read it from there → `organizerRemovesAndReAdds_dismissed_staysDismissed` fails.
- [ ] **Step 5: Commit** `feat(game): dismiss the "added you" note for good`.

### Task 8: B2b-3 ready gate (about 0 lines)

- [ ] **Step 1:** `./gradlew spotlessCheck`; on failure, run `spotlessApply` and commit `style: apply spotless`.
- [ ] **Step 2:** Run the full suite once (`b2b3-all.log`) and record the totals.
- [ ] **Step 3: Scope checks** (base = `base-3.txt`):
  - the `src/main` diff equals the B2b-3 file map;
  - no added `log.` line (in particular no `logDenied` in `GameTagServiceImpl`); no added comment except SDL `"""` lines;
  - no `cerbos/` change;
  - `grep -n "DismissGameTagResult" src/main/resources/graphql/game.graphqls` shows `DismissGameTagResponse | GameNotFoundError`;
  - `grep -rn "getDismissedAt\|dismissedAt" src/main/java` shows no new use of `game_tag.dismissed_at`.
- [ ] **Step 4: Diff review:**
  - `viewerTag` is batched and recorded-only, with no query for signed-out viewers;
  - `addedBy` is null in a block either way;
  - dismiss order is find, readable, conditional update of the notice row, with no game lock;
  - SDL equals §"GraphQL schema diff" B2b-3.
- [ ] **Step 5: PR description:**
  - goal; verification counts; behaviour changes (B2b-3); exact SDL diff (B2b-3);
  - DC3, DC7, DC8, DC9, DC11, D9, D12 and D14 one line each;
  - Q2 (with B2a-2 Q3) and Q3; "Not in this pull request".
  - No `.claudedoc` links; the Claude Code line last.

---

## GraphQL schema diff (exact; the web client syncs this)

### B2b-1

`G:game.graphqls`, `GuestParticipant` (description only):

```graphql
"""
A guest: a person without an account, named on a game. addedBy is the account that added the guest.
"""
type GuestParticipant implements Node {
  id: ID!
  displayName: String!
  addedBy: User!
}
```

`G:game.graphqls`, after `GuestParticipant` (new):

```graphql
type OwnedGuestEdge implements Edge {
  cursor: String!
  node: GuestParticipant!
  """The number of games this guest is on, each game counted once. Always at least 1."""
  gameCount: Int!
}

type OwnedGuestConnection implements Connection {
  edges: [OwnedGuestEdge!]!
  pageInfo: PageInfo!
}

extend type CurrentUser {
  """
  Your guests, sorted by name ignoring case. Only guests on at least one game; +1s brought to group games are not
  included. search matches the start of the name, ignoring case and spaces around the search; at most 100 characters.
  first: 1 to 50, default 10.
  """
  guests(search: String, first: Int, after: String): OwnedGuestConnection!
}
```

### B2b-2

`G:game.graphqls`, `GuestParticipant` (description edit: the second sentence is added):

```graphql
"""
A guest: a person without an account, named on a game. addedBy is the account that added the guest.
Only that account can reuse it in logGame (CurrentUser.guests); +1s from group sign-ups cannot be reused.
"""
```

`G:game.graphqls`, `extend type CurrentUser` (description edit of `guests`: "to reuse in logGame with GamePlayerInput.guestId" is added):

```graphql
  """
  Your guests, to reuse in logGame with GamePlayerInput.guestId, sorted by name ignoring case. Only guests on at least
  one game; +1s brought to group games are not included. search matches the start of the name, ignoring case and spaces
  around the search; at most 100 characters. first: 1 to 50, default 10.
  """
```

`G:game.graphqls`, `GamePlayerInput` (the `guestId` field is new; the other two are unchanged):

```graphql
"""One person on a side. Exactly one field."""
input GamePlayerInput @oneOf {
  """An account: you or someone else. Each account at most once in the whole game (InvalidInputError DUPLICATE_PLAYER); an unknown id returns UserNotFoundError; an account you cannot add returns PlayerNotAddableError. Accounts other than you are told they were added."""
  userId: ID
  """An existing guest, by id. Each guest at most once in the whole game (InvalidInputError DUPLICATE_PLAYER). In logGame it must be one of your guests (CurrentUser.guests); any other id returns InvalidInputError GUEST_NOT_FOUND."""
  guestId: ID
  """A new guest, by name: at most 50 characters, stored trimmed; a name of only spaces returns InvalidInputError NAME_BLANK. Anyone who can see the game sees it."""
  newGuestName: String
}
```

### B2b-3

`G:game.graphqls`, in `type Game`, after `selfRemovedUsers`:

```graphql
  """
  The "added you" note: set only for a viewer someone else added to this game, while they are on it. Null for everyone
  else. Show it unless dismissed is true.
  """
  viewerTag: GameTag
```

`G:game.graphqls`, new types after `GameRecording`:

```graphql
"""Someone else added you to this game."""
type GameTag {
  """Who added you most recently. Null if that account was deleted, or if either of you has blocked the other."""
  addedBy: User
  """When you were most recently added."""
  addedAt: DateTime!
  """You dismissed the note with dismissGameTag. It stays dismissed for this game on every device, also if you are removed and added back."""
  dismissed: Boolean!
}

input DismissGameTagInput {
  gameId: ID!
}

type DismissGameTagResponse {
  """The game, with viewerTag.dismissed true if you have a note on it."""
  game: Game!
}
```

`G:game.graphqls`, with the other result unions:

```graphql
union DismissGameTagResult = DismissGameTagResponse | GameNotFoundError
```

`G:schema.graphqls`, after `logGame`:

```graphql
  """
  Dismiss the "added you" note on a game (Game.viewerTag) for good: it stays dismissed on every device, also if you are
  removed from the game and added back. You stay on the game; use the participant removal to leave it.
  Succeeds without a change when you were never added to this game by someone else, or the note is already dismissed.
  GameNotFoundError when the game does not exist, you cannot see it, or you can open it only through its link.
  """
  dismissGameTag(input: DismissGameTagInput!): DismissGameTagResult!
```

## Client follow-up

- **After B2b-1:** sync the schema only. Nothing can use `me.guests` until B2b-2 adds `guestId`.
- **After B2b-2 (W2b, part 1):**
  - Sync the schema.
  - In the log-a-game flow, query `me { guests(search, first) { edges { gameCount node { id displayName } } pageInfo { hasNextPage endCursor } } }` as the logger types a guest name (debounced), and offer the matches first as "{name} · Guest · {n} games".
  - Picking one sends `{ guestId }`; typing a new name still sends `{ newGuestName }`.
  - Show `GUEST_NOT_FOUND` next to the player ("This guest isn't available anymore. Add them by name.").
  - Do not offer a guest who is already on the form (this avoids `DUPLICATE_PLAYER`).
  - Keep `search` to 100 characters.
  - The P9 hint stays client-only.
- **After B2b-3 (W2b, part 2):**
  - Sync the schema.
  - The game page selects `viewerTag { addedBy { id displayName } addedAt dismissed }`. Do not select it on lists.
  - When `viewerTag` is non-null and not dismissed, show "{addedBy.displayName} added you to this game.", or "You were added to this game." when `addedBy` is null.
  - Give the note **Remove Me** (the existing self-removal with the T3 confirmation) and **Dismiss** (`dismissGameTag`, optimistic; on `GameNotFoundError`, refresh the page).

## Behaviour changes a user could notice

**B2b-1**
- None until the client uses it. `CurrentUser.guests` is new and owner-only.
- A guest whose only game was deleted is no longer offered (Q1).

**B2b-2**
- When logging a game, earlier guests are offered by name, with how many games each is on. This includes guests added to planned games with "add guest", which belong to the organizer who added them.
- Reusing a guest puts the same guest on the new game, so its game count goes up instead of a second "Sam" appearing. Anyone who can see both games sees that it is the same guest.

**B2b-3**
- Someone added to a logged game by another person sees "{name} added you to this game." on the game page until they dismiss it or remove themselves. A dismissal holds on every device.
- A dismissal holds for that game for good, also after an organizer removes them and adds them back (Q2). If they never dismissed it, a re-add shows the note naming whoever added them back. No second notification is sent either way.
- While removed, a person who is not an organizer of the game cannot dismiss its note (`GameNotFoundError`, D9). If they are added back without having dismissed it before, the note shows again.
- In a block, either way, the note shows no name (Q3).

## Not in this pull request

- **B2c:**
  - `GuestInput { guestId, name }` on `addGuestToTeamInstance` and the new singles `addGuestParticipant`, plus `removeGuestFromTeamInstance`, with the duplicate rule on existing games.
  - **A rate limit on guest creation through the add-guest mutations** (D6 ruling), ideally one per-owner cap shared with `logGame`'s new guests. Until then, an account can make its own `me.guests` slow by creating and orphaning guests.
  - Revisit `gameCount` privacy once another manager can detach a guest (an owner's count would reveal edits to a game they may no longer open).
- **B3:** `recordGameResult` reuses `GamePlayerInput` for the final roster. It must accept a `guestId` that is already on the game being recorded, including guests an editor added, which that owner does not own. `GUEST_NOT_FOUND` is documented for `logGame` only for this reason.
- Renaming, merging or deleting a guest; a guest-management screen.
- Matching anywhere in a name, fuzzy matching, or ordering suggestions by recency or frequency (Q4).
- Reusing RSVP +1s.
- Counting only games the owner can still read in `gameCount`.
- Dropping the unused `game_tag.dismissed_at` column (a schema cleanup).
- The P9 claim hint (client only).
- **Found, not fixed** (for a later PR):
  - `BlockedUserRedaction` returns id-only users whose non-null `username`/`displayName` error when selected (F13). This affects `selfRemovedUsers`, `recordedBy` and other redacted fields today.
  - `KeysetWindows` / `KeysetQueryBuilder` TRACE-log parameter and cursor values, including user-search text (F9).
  - No global page-size cap on other connections, and user search validates neither `first` nor its text (F16).
  - `game(id)` answers FORBIDDEN for an unreadable game and not-found for a missing one, so it tells them apart.
  - `NotificationController.resolveUsersForNotifications` does not redact blocked users.
  - A NUL character in other free-text inputs (for example `newGuestName`, user search) likely reaches pgjdbc and becomes an INTERNAL error with a Hibernate WARN (db review Minor 5, by pgjdbc's documented behaviour; not run).

## Risks and how the tests cover them

| # | Risk | Covered by |
|---|---|---|
| R1 | Production's generic plan stops walking the index (bitmap scan + sort over all the owner's guests) | `ownedGuests_genericPlan_walksTheOwnerNameIndex` (generic plan, seq and bitmap scans off); Task 3 Step 4 measurement. Even when the planner picks a bitmap scan, the count runs only for page rows (DC1). |
| R2 | Tied names skip or repeat across pages | `findOwnedGuestsAfter_tiedNames_nextPageStartsAfterTheId`, `guests_tiedNamesAcrossThePageBoundary_noRepeatNoSkip` |
| R3 | A foreign or RSVP guest id is accepted, or answered differently from a missing one | `logGame_anotherOwnersGuestId_sameAnswerAsAMissingId_nothingSaved`, `logGame_ownRsvpGuest_guestNotFound`, `findByIdInAndAddedByUserIdAndSource_onlyOwnersOrganizerRows` |
| R4 | A filter is lost silently because another filter hides it | The Task 1 fixture rule and one mutation per filter |
| R5 | A bad cursor (offset, wrong keys, NUL) is an INTERNAL error | `GuestServiceImplTest` cursor tests, `guests_offsetCursor_badRequest`, `guests_afterNotBase64_classificationPinned` |
| R6 | Spring's connection adapter does not accept the explicit `OwnedGuestConnection` with a custom edge field | `guests_edgesCarryGameCount_cursor_andNode`; integration paging tests |
| R7 | `viewerTag` or `addedBy` costs a query per game | `viewerTag_aPageOfGames_oneServiceCall`, `addedBy_resolvesTheTagger_oneUserLookup`; DC11 index |
| R8 | An owner with many orphaned guests makes `me.guests` slow | **Accepted until B2c** (D6 ruling): bounded by that owner's own orphans, one probe each per request. The cap on guest creation is in B2c's scope. Not load-tested beyond the db review's 4,000-orphan measurement. |
| R9 | A dismiss deadlocks with, or is lost to, a removal, re-add or game deletion | The three `dismissRacing…` tests (the re-add race with a removed editor, who keeps read access); D14 |
| R9a | A dismiss after removal is expected to hold, but a removed non-manager has no read access | D9 (needs read access; cost recorded); `dismissAfterBeingRemoved_notAManager_gameNotFound_reAddShowsTheNote` |
| R10 | A dismissed note returns after an organizer's re-add | `organizerRemovesAndReAdds_dismissed_staysDismissed`, `movedBetweenSidesInTwoCalls_dismissed_staysDismissed`; the third Task 7 mutation |
| R11 | A tag exists without its notice row, so its note cannot be dismissed | D9 invariant; `assertEveryTagHasANotice()` after every `AddedYouNoteIntegrationTest` scenario; `findViewerTags_tagWithoutANotice_stillReturned_notDismissed` (fails safe) |
| R12 | Adding `gameCount` to `GuestParticipantGraphQLDto` breaks the `guestAddedBy` map key | The existing `GameParticipantControllerGraphQlTest` guest tests (the component is null on those paths) |
| R13 | A blocked tagger's name reaches the note | `addedBy_blockedEitherWay_null`, `friendBlocksTheLogger_noteStays_addedByNull`, `loggerBlocksTheFriend_noteStays_addedByNull` |
| R14 | The same guest attached twice to one game | `logGame_sameGuestOnBothTeams_duplicate_nothingSaved`, `sameGuestTwiceInOneSide_duplicate` |

## Could not be determined from the code (verify in the named task)

- Whether Spring GraphQL's `Window` connection adapter fills an explicitly declared `OwnedGuestConnection` whose edge has an extra field and whose node type is `GuestParticipant`. `GameEdge.distance` suggests it does (Task 2, R6).
- How Spring GraphQL decodes a cursor's numeric key (`Integer` or `Long`), and which exception its cursor strategy throws for an `after` that is not valid base64 or JSON.
  - The service accepts any `Number`.
  - The controller test pins the classification. If it is not BAD_REQUEST (for example an `IllegalStateException`), record it under "Found, not fixed" and in the PR description rather than working around Spring's resolver (Task 2).
- Whether `ScrollSubrange` rejects `first: 0` or a negative `first` before the controller runs. Either way, the test expects BAD_REQUEST (Task 2).
- Whether Hibernate 7.4.15 accepts the JPQL entity join `left join GameAddNotice n on n.id.gameId = t.id.gameId and n.id.userId = t.id.userId` inside a constructor expression. Ad hoc entity joins are supported since Hibernate 6. If not, stay in JPQL: first try `left join GameAddNotice n on n.id = t.id` (both ids are `GameUserId`); failing that, select `noteDismissedAt` with a scalar subquery in the constructor, `(select n.noteDismissedAt from GameAddNotice n where n.id = t.id)`. No native fallback: no repository here maps a native `timestamptz` to an `Instant`, so a native query of the same shape could fail at constructor resolution (Task 6).
- Answered since revision 1 and moved to Findings:
  - the row comparison as an Index Cond (F18);
  - native projections with camelCase aliases (F17).

## Review response

Both reviews (`plan-B2b-adversarial-review.md`, `plan-B2b-db-review.md`) were checked against the code before anything was taken, and every finding is accepted. Where the fix differs from the reviewer's, the row says how and why: three adversary fixes were replaced by the coordinator's rulings. Overlapping findings are settled once (marked "same as").

| Finding | Disposition | Where now |
|---|---|---|
| Adv 1 (Major): "leaves and is added back" cannot happen | Accepted (verified `UserRosterCommands.refuseSelfRemoved` `:467-477`: `selfRemoved(gameId, others)` with the caller removed; `RecordedGamePlayers.added` drops the actor `:91-96`). Fixed per the coordinator's ruling, not the reviewer's (who kept "note returns" and priced the alternative): **the dismissal is per person per game, for good**, on `game_add_notice.note_dismissed_at`. Invariant verified (every tag has a notice: F8, D9). The two impossible tests are deleted. They are replaced by the organizer remove-and-re-add cases (dismissed / never dismissed), the two-call move, the self-removal (nobody else can re-add), and the manager re-adding themselves (no tag). | DC8, D9, D10 table, D13, D14, Q2 (with B2a-2 Q3), Review Focus 5, Task 6 and 7 tests, third Task 7 mutation, SDL `GameTag.dismissed` / `dismissGameTag`, Behaviour changes B2b-3 |
| Adv 2 (Major): the `me.guests` cost bound is false | Accepted (verified `GameParticipantServiceImpl:265-287`: no limiter; F3). Resolved by the coordinator's ruling instead of the proposed Q5: the query is reshaped (db Important 2); the true worst case is stated; the guest-creation cap goes to B2c; no scan cap. | D6 (ruling, with its cost if wrong), DC1, D15, R8, "Privacy and abuse" (abuse bounds), "Not in this pull request" (B2c) |
| Adv 3 (Major): the EXPLAIN and indexdef assertions fail against a correct implementation | Accepted (consistent with F18 from the db measurements). Taken in the db review's form (same as db 1): SQL built from the repository constants, `EXPLAIN (GENERIC_PLAN, COSTS OFF)`, no `Sort Key` on the name key, `ROW(` in the Index Cond, `lower(display_name)` in the indexdef. `count(DISTINCT …)` is kept. The stop rule now ignores the aggregate's Sort. | D2, D3 (plan expectation, stop rule), Task 1 `ownerNameIndex_…`, `ownedGuests_genericPlan_walksTheOwnerNameIndex`, Task 1 Step 4 |
| Adv 4 (Major): the `game_count > 0` filter masks the source-filter mutation | Accepted. Every fixture guest is on a game unless the test is about having none; each filter (source, owner, prefix, on-a-game) has its own test and required mutation. The optional RSVP integration guard is included, conditional on an existing helper. | Task 1 fixture rule and mutations; `guests_rsvpPlusOneFromAGroupGame_notListed`; R4 |
| Adv 5: guards that cannot pass before their task | Accepted. Relabelled RED with `catches:`; mutations added for the doubles cap and for "reused guests are never notified". The `@oneOf` test asserts the oneOf message. The signed-out case is noted as enforced by `me` (verified `UserController.me` `:69-74`). `stripNames_keepsTheGuestId` is dropped: `stripNames` rebuilds only `newGuestName` players, where `guestId` is null by `@oneOf`, so it guarded nothing. | TDD constraint; Tasks 2, 4, 6 test lists; Task 4 mutations 3–4 |
| Adv 6: an offset or undecodable cursor | Accepted: anything but a forward keyset with exactly `{name, id}` is "Invalid cursor."; offset, non-base64 and NUL tests added | D4, D8, Task 2 tests and second mutation, R5, "Could not be determined" |
| Adv 7: unspecified test mechanics | Accepted: race tests use `GameRowLockGate.holding` and, where the dismiss must wait, `awaitWaiterOn("update game_add_notice")`; the render is confirmed in Task 7 Step 3. Repository read-back is by `JdbcTemplate`. | F19, Task 7 tests and Step 3 |
| Adv 8: SDL text on shared types | Accepted: `GUEST_NOT_FOUND` is documented for `logGame`; RSVP +1s cannot be reused; the B3 line is added | SDL B2b-1 / B2b-2, "Not in this pull request" (B3), conflict table |
| Adv 9: two privacy claims overstate | Accepted: both are restated as what holds, each with why it is accepted and how it would be closed | "Privacy and abuse", "Not in this pull request" |
| Adv 10: `addedBy` signature, null context, "per request" | Accepted | D10, D11, D15 |
| Adv 11: the `dismissGameTag` text is untrue for link viewers | Accepted (verified `GameServiceImpl:225-227`, `linkAccess = false`) | SDL `dismissGameTag`, D8, D12, test `dismissOnAPublicGameOpenedOnlyByLink_gameNotFound` |
| Adv 12: citation nits | Accepted (verified the 8 call sites and `UserController:115-128`) | F6, F16, Global Constraints (Errors) |
| Db 1 (Important): the EXPLAIN test cannot pass and pins the custom plan | Same as adv 3 | as adv 3 |
| Db 2 (Important): the generic plan counts every game before `LIMIT` | Accepted: the existence probe goes below the `LIMIT` and the count above it, verbatim from the review's SQL, split into constants. Measured by the reviewer: 6.8k buffers / 3.9 ms instead of 256k / 74 ms. | DC1, D3, D6, D15, R1 |
| Db 3: indexdef cast; FK coverage | Accepted, both parts: no cast; a leading-index coverage test for `guest_participant`, and in Task 6 for `game_tag` and `game_add_notice` | D2, Task 1 and Task 6 schema tests |
| Db 4: `viewerTag` reads all of the viewer's tags in a generic plan | Accepted as ruled: `game_tag_user_game_idx (user_id, game_id)`. Nothing depends on the old shape (F20). | DC11, D9 schema, D10, Task 6 schema test |
| Db 5: NUL in `search` or a cursor name is INTERNAL | Accepted: fixed-message BAD_REQUEST and "Invalid cursor."; tests added. Other free-text inputs are listed as found, not fixed. | DC6, D4, D5, Task 2 tests, "Not in this pull request" |
| Db 6: a dismiss racing an uncommitted re-add | Accepted and restated for the new storage. Corrected after adv N1: for a caller who can still read the game (a removed editor), a re-add (a `game_tag` insert) and a dismiss never wait on each other, and the re-added note shows dismissed in either order. A removed non-manager gets `GameNotFoundError` until the re-add commits, and the note then shows undismissed. In the first-add case the caller gets `GameNotFoundError`, which no real page reaches. | D9, D14, `dismissRacingReAdd_doesNotWait_reAddedNoteShowsDismissed` (friend promoted to editor first) |
| **Re-check of the revision** | | |
| Adv N1 (Major): a removed non-manager cannot pass the read check, so the "stale page" claim and two tests are false | Accepted (verified `GameServiceImpl:225-227`, `linkAccess = false`; tagged games are LOGGED, so read needs owner, editor, participant or invitee). D12's read check is kept as is, with no bypass. Dismissing needs read access: a removed editor can dismiss, while a removed non-manager gets `GameNotFoundError` and nothing is written. The cost if this is wrong is recorded. | D9, D13 (two rows), D14 ("Racing a re-add", "Racing the very first add"), Review Focus 6, Behaviour changes B2b-3, R9 / R9a; Task 7: `dismissAfterBeingRemoved_thenReAdded_staysDismissed` and `dismissRacingReAdd_…` promote the friend to editor first, and the new `dismissAfterBeingRemoved_notAManager_gameNotFound_reAddShowsTheNote` |
| Adv N2: B2b-1's SDL names `guestId` and `logGame` reuse before B2b-2 | Accepted. The reuse sentences were dropped from B2b-1's `GuestParticipant` and `CurrentUser.guests` descriptions and added to B2b-2's diff as description edits. The deleted-game behaviour bullet moved to B2b-1. Task 3's and Task 5's "SDL equals" steps still read correctly against their own diffs. | SDL B2b-1 / B2b-2, Task 4 files and Step 3, B2b-2 file map, Behaviour changes |
| Adv N3: the native fallback for `findViewerTags` is underspecified | Accepted: JPQL fallbacks named (`on n.id = t.id`, then a scalar subquery); no native fallback | "Could not be determined from the code" |
| Db 7: two unknowns are answered | Accepted: moved to Findings with evidence | F17, F18, "Could not be determined" |

## Self-review notes

- **Design §10 B2b row:** `me.guests` (Tasks 1–2), the index swap (Task 1), `guestId` (Task 4), `viewerTag` (Task 6), `dismissGameTag` (Task 7). All covered.
- **Design §9 B2b line:**
  - suggestions exclude RSVP guests (Task 1, with the masking fixed);
  - count games (Tasks 1–2);
  - page by name (Tasks 1–2);
  - another owner's id is `GUEST_NOT_FOUND` (Task 4);
  - note shown (Task 6), dismissed (Task 7), gone after removal (Task 6, with a mutation).
- **B2a-2 handover:** a `guestId` repeated in one `logGame` (Task 4, D7 step 5).
- **The coordinator's rulings:**
  1. Dismissal for good on `game_add_notice` (DC8, D9, D13, D14, Q2, Tasks 6–7).
  2. The cost-bound ruling and the B2c cap (D6, R8, "Not in this pull request").
  3. The generic-plan EXPLAIN test (D3, Task 1).
  4. One mutation per filter (Task 1).
  5. `game_tag (user_id, game_id)`, NUL validation, the uncommitted re-add, and the closed unknowns (DC11, D4, D5, D14, F17, F18).
  6. Adversary Minors 5–12 (Review response).
- **Conflict table** re-run after the changes. New rows: DC8 / Q2 with B2a-2 Q3, DC11, B3 `GamePlayerInput`, the guest-creation cap.
- **Estimates:**
  - B2b-1 = 360 + 680 ≈ 1,040;
  - B2b-2 ≈ 550;
  - B2b-3 = 740 + 560 ≈ 1,300;
  - total ≈ 2,890.
  - No PR is past about 1,500 lines. Revision 1's B2b-1 (≈ 1,580 with the fixes) was re-cut into B2b-1 and B2b-2.
- **Task headings** keep the form `### Task N: <title> (about <n> lines)`. The ready gates read "(about 0 lines)" because they add no code.
