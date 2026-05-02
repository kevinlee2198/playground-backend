# PR 7 — Remaining Work

**Branch:** `0102-leagues/pr-07-schedule-results` (20 commits ahead of `main`)
**Issue:** [#105](https://github.com/kevinlee2198/playground-backend/issues/105)
**Last commit:** `1e4e774` (review feedback — blockers + type design + simplifications)

Resume by reading `.claudedoc/0102-leagues/pr-07-progress.md` for the full sub-commit sequence, then pick up where step **I** left off below.

**Test-count note:** baseline was 1434. Step I has produced 8 new test files (uncommitted as of pause), totalling **~165 new tests** (all green individually — full-suite run not yet executed). New pending production fix: `ResultUnionTypeResolverConfiguration.java` gained two missing union registrations (`CreateScheduledGamesBatchResult`, `ReportGameResultWithScoreResult`) — would have caused runtime `UnresolvedTypeException` for `createScheduledGames` and `reportGameResultWithScore`.

---

## Done (steps A → G + review fixes)

| Step | Commit | What it landed |
|---|---|---|
| docs | `9ac1942` | scoping doc + D1–D6 sign-off |
| A | `04b8058` | 8 events + `cerbos/policies/game_result.yaml` |
| B | `9cbbcb7` | `GameOutcomeService` real impl, all 6 implemented sports (SOFTBALL/SWIM degrade to "no winner") |
| C | `7a89c59` | `CreateGameRequest` extension + `CANCELLED` GameStatus / `CANCEL` GameLifecycleEvent |
| D1 | `aad4f42` | `LeagueScheduleService.createScheduledGame` + `CreateTeamInstanceRequest` extension |
| D2 | `9e87c49` | `rescheduleGame` + `cancelGame` |
| D3 | `5228bac` | `forfeitGame` + `refreshTeamInstanceFromTeam` + GraphQL `FORFEITED` enum |
| (fix) | `ac73033` | `core::dto` allowed-deps fix |
| E | `219b2af` | `GameResultService` report/confirm/dispute |
| F | `4b8649c` | `StandingsService.standingsForSeason` |
| G1 | `f19b88e` | `LeagueScheduleController` + `schedule.graphqls` (16 files) |
| G2 | `424e712` | `GameResultController` + `GameResultSchemaContributor` + `game-result.graphqls` (20 files) |
| G3 | `be1f947` | `Season.standings` resolver + `StandingRow.team` batch mapping |
| (fix) | `24a32bb` | `core :: controller.dto.error` allowed-deps fix |
| (fix) | `966a6dc` | report-vs-confirm race — `findWithLockById` + double-fetch collapse |
| H1 | `d8fc8d8` | `Game.viewerGameRole` retyped to league-aware `GameViewerRole {ADMIN, CAPTAIN, PARTICIPANT, SPECTATOR}`; resolver moved to `GameResultSchemaContributor`; orphaned `getMembersByGameIds` chain removed |
| H2 | `4786f6d` | `Game.sportAllowsDraws` (static false for all sports per D4) + `Game.outcome` (6-state enum derived from gameStatus + GameResult + GameOutcomeService) |
| H3a | `748a223` | `LeagueScheduleService.createScheduledGames` batch mutation (cap 50, per-row `REQUIRES_NEW`, `CreateScheduledGameRowResult` union; `BatchCapExceededError` is whole-call only and carries `submittedCount` + `maxCount`) |
| H3b | `2bf7782` | `reportGameResultWithScore` atomic mutation — sealed `ReportWithScoreInput` + `@oneOf SportScoreInput`, writes per-sport `*TeamMetadata` then calls `GameResultService.report`; new `ScoreValidationError` / `TeamScoreError` + `ScoreErrorCode` |

---

## Remaining (finishing step I → J)

### I — Tests batch — **partially done, uncommitted**

**Done (uncommitted, 8 files):**
- ✅ `GameResultServiceImplTest` — 26 tests across `Report`, `ReportWithScore`, `Confirm`, `Dispute`. Includes B4 pessimistic-lock regression and R5 dispute reorder regression (`InOrder` verification).
- ✅ `LeagueScheduleServiceImplTest` — 33 tests across the six methods. Includes B1 forfeit-upsert regression (`isSameAs(existingResult)`), FSM rejections for FORFEITED/CANCELLED/FINALIZED, sealed `Item` Success/Failure split.
- ✅ `StandingsServiceImplTest` — 9 tests covering forfeit + confirmed-score paths, mixed sources, sort tie-break (winPct desc → teamId asc), defensive skips.
- ✅ `GameOutcomeServiceImplTest` — 16 tests, all 8 sports (incl. SOFTBALL/SWIM degrade-to-empty), tied-scores → empty, single-TI → empty.
- ✅ `GameResultSchemaContributorTest` — 24 tests as a plain unit test (skipped `@GraphQlTest` complexity). Includes T6 regression (CONFIRMED_WIN unconditional post-confirm), S3 regression (sportAllowsDraws=false for all 8 sports), viewerGameRole 4-role resolution.
- ✅ `LeagueScheduleControllerGraphQlTest` — 26 tests, every union branch including the new `InvalidScheduleInputError` and `TeamInstanceNotFoundError` reachability for `forfeitGame`.
- ✅ `GameResultControllerGraphQlTest` — 24 tests, every union branch including T8 regression (`gameId` on `ScoreValidationError` and `TeamScoreError`).
- ✅ `GameResultRepositoryTest` extension — 7 new tests in `@Nested class FindStandingsRawRows` covering forfeit-only, confirmed, unconfirmed-excluded, no-result-row-excluded, mixed.

**Side fix uncovered during step I (uncommitted):**
- `ResultUnionTypeResolverConfiguration.java` — registered `CreateScheduledGamesBatchResult` and `ReportGameResultWithScoreResult` (would have caused runtime `UnresolvedTypeException`).

**Still pending for step I:**
- **Full-suite test run** — `./gradlew test` to confirm the 165 new tests + the existing 1434 + the merged ResultUnionTypeResolver fix all play together (sub-agents only ran their own classes individually).
- **Integration test extensions** in `LeagueCompetitionIntegrationTest` (or a new `LeagueGameResultIntegrationTest` if the existing file gets too long):
  - Forfeit bypasses `GameOutcomeService` — `forfeitGame` writes FORFEITED + GameResult; standings reflect winner without scores
  - Dispute hard-deletes — re-report works after dispute
  - Self-confirm blocked for non-admin captain; admin override succeeds
  - End-to-end Rick journey: schedule → enter score via `updateTeamMetadata` → report → confirm → standings reflect correctly
  - **Race regression test for `966a6dc`**: concurrent `report` and `confirm` on the same gameId — one wins, the other throws `GameResultAlreadyConfirmedException` (not silent wipe)
- **Commit step I as one big commit** mirroring PR 6 `43fefd8` style, after integration tests land and the suite is green.

### J — Cleanup + finalize

- Delete `src/main/java/com/wilton/playground/statistic/listener/BasketballGameListener.java` and any tests pinned to it (design risk §7.1 — deprecated score-from-stats writer, replaced by direct `*TeamMetadata` reads via `GameOutcomeService`)
- Update `pr-07-progress.md` — move scoping sections into "done", document deferred follow-ups
- Draft PR description from this doc + the progress doc

---

## Deferred follow-ups (NOT in PR 7 scope, but documented for the next round)

These were intentionally not addressed during PR 7. Most either match PR 6's existing accepted state or require touching code outside PR 7's scope:

| # | Item | Why deferred |
|---|---|---|
| 1 | Services throw raw `AccessDeniedException` instead of typed `InsufficientLeagueRoleException` on Cerbos denial | PR 6 has the same gap. Mirror PR 5's `SeasonServiceImpl.assertLeagueAllowed` wrapper across `LeagueScheduleServiceImpl`, `GameResultServiceImpl`, and PR 6's services in one pass. |
| 2 | `Season.games` returns empty Window stub | Needs keyset pagination plumbing on `GameRepository` (`findBySeasonId` window with status filter and sort). Out of scope for the initial PR 7 cut. Clients can filter the unscoped `games` query client-side until landed. |
| 3 | `gameResultResource(...)` duplicated between `GameResultServiceImpl` and `GameResultSchemaContributor` | ~25 LOC of duplicated `PermissionResource` builder. Best extracted to a static helper on `LeaguePermissionContext` *with* a fix for the `visibility` vs `leagueVisibility` attr-name drift (item 5 below) so the two land together. |
| 4 | `toRateLimitError` duplicated in `GameResultController` + `InvitationController` | Promote to static factory on `RateLimitError` itself, update all three callers (Invitation, InviteLink, GameResult). Touches PR 4 code so deferred. |
| 5 | Cerbos attr-name drift: `LeagueServiceImpl` emits `"visibility"`, PR 5 `SeasonServiceImpl` + PR 6 impls + PR 7 emit `"leagueVisibility"`. Cerbos policies read both. | Same follow-up bucket as PR 6. Unify across all services in one pass. |
| 6 | `LEAGUE_TEAM_RESOURCE_KIND` / `GAME_RESULT_RESOURCE_KIND` string literals duplicated across services | Same follow-up bucket as PR 6 — extract to `ResourceKinds` constants class. |
| 7 | No `@Version` on `core.Game` entity (no optimistic locking on schedule mutations) | Adding requires a Flyway change. Plan calls it out but it's not currently a real-world contention concern. Surface if scheduling concurrency becomes real. |
| 8 | `LeagueScheduleServiceImpl.requireTeam` does 4 queries for 2 teams (LeagueTeam + Season per team) | Performance, not clarity. Could batch-load with `findAllById` if profiling shows it matters. |
| 9 | `GameResultSchemaContributor` `viewerCanReportResult` / `viewerCanConfirmResult` are 1+N Cerbos calls per batch | Acknowledged in code comment. Future optimisation when the SDK exposes a multi-resource Cerbos call. |

---

## Decisions resolved up front (D1–D6 from progress doc)

For reference when resuming:

- **D1** ✅ `GameOutcomeService` real impl shipped in `core` (not stub)
- **D2** ✅ `CreateGameRequest` extension chosen over bypassing `GameService.createGame`
- **D3** ✅ `Game.viewerCanRaiseFlag` dropped — `GameCorrectionFlag` doesn't exist in the codebase, plan was wrong
- **D4** ✅ No current sport is draw-capable; `Game.sportAllowsDraws = false` for all
- **D5** ✅ Delete `BasketballGameListener` in step J
- **D6** ✅ New `GameViewerRole` enum + retype `Game.viewerGameRole` field + delete core resolver — shipped in H1 (`d8fc8d8`)

---

## Resume context

Pick up by:

1. Reading this file + `.claudedoc/0102-leagues/pr-07-progress.md` — full design rationale
2. Checking out the branch: `git checkout 0102-leagues/pr-07-schedule-results`
3. Verifying clean state: `./gradlew test` (should be 1434 green)
4. Starting with step I (tests). All of H is done — H3a landed in `748a223`, H3b in `2bf7782`. Only step I (tests batch) and step J (cleanup) remain.

Pattern references already in the codebase:

- **Tests pattern:** PR 6's Batch E commit `43fefd8` — service unit, GraphQL controller, integration in one go
- **Per-row batch tx pattern (for tests covering H3a):** `LeagueScheduleService.createScheduledGames` (`748a223`) — `REQUIRES_NEW` propagation + `CreateScheduledGameRowResult` union with `BatchCapExceededError { rowIndex }`
- **`@oneOf` sport-specific input pattern (for tests covering H3b):** `SportScoreInput` in `game-result.graphqls` (`2bf7782`); also `ParticipantMetadataInput` / `GameMetadataInput` in `game.graphqls`
