# PR 7 — Remaining Work

**Branch:** `0102-leagues/pr-07-schedule-results` (22 commits ahead of `main`)
**Issue:** [#105](https://github.com/kevinlee2198/playground-backend/issues/105)
**Last commit:** `7b9e613` (H4 commit 1/5 — League.gameDefaults storage layer)

Resume by reading **`.claudedoc/0102-leagues/pr-07-h4-plan.md`** (rev 4) for the H4 implementation plan, then `.claudedoc/0102-leagues/pr-07-progress.md` for the older sub-commit context. Pick up at **H4 commit 2/5** below.

**Test-count note:** baseline was 1434 (pre-PR-7) → 1599 after step I unit/controller tests landed (`8f382a9`) → **1618** after H4 commit 1/5 added the JSONB smoke test. Currently 5 failures, all in `LeagueGameResultIntegrationTest` (uncommitted, blocked on H4 completion — see Step H4 below).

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
| I (partial) | `8f382a9` | Step I unit + GraphQL controller tests (~165 tests across 8 new files) + ResultUnionTypeResolver missing-registration fix + test JVM heap bump 1g→2g |
| H4 1/5 | `7b9e613` | `League.gameDefaults` storage layer — sealed `LeagueGameDefaults` (6 variants) + `@JdbcTypeCode(SqlTypes.JSON)` JSONB column + `Season.gameDefaultsOverride` future hook + module-boundary exposures (`core::dto.sport`, `core::domain.sport`) + JSONB round-trip smoke test (5 cases incl. forward-compat). Decision gate: Jackson record polymorphism over a sealed interface stored as JSONB works in this codebase. |
| H4 2/5 | _this commit_ | `CreateLeagueRequest.gameDefaults` field + four exception classes (`LeagueGameDefaultsRequired/NotSupported/SportMismatchException`, `LeagueSportNotSchedulableException`, each carrying typed context for the error responses). Converter + 4 `LeagueServiceImplTest` callers pass `null` (real wiring lands 3/5). **Resolver finding:** no `ResultUnionTypeResolverConfiguration` change needed — `CreateLeagueResult` and `CreateScheduledGameResult` are already registered, and the resolver is union-keyed (dispatches by error simple-name → type), so the new errors resolve automatically once 3/5 adds them to the schema unions. All inert; suite green. |

---

## Remaining (finishing H4 → step I integration tests → step J)

### H4 — League.gameDefaults (in progress, 1/5 commits done)

**Why H4 exists:** `LeagueScheduleServiceImpl.createScheduledGame` builds a `CreateGameRequest` without `metadata`, NPEing in `GameMetadataServiceImpl.createGameMetadata` for every league-scheduled game. Uncovered by `LeagueGameResultIntegrationTest` (uncommitted). H4 fixes by moving sport-format config onto `League` and snapshotting it onto each scheduled game.

**Plan doc:** `.claudedoc/0102-leagues/pr-07-h4-plan.md` (rev 4 — five rounds of design review baked in, including DB and GraphQL specialist passes).

**Done:**
- ✅ **H4 1/5** (`7b9e613`) — storage layer: sealed `LeagueGameDefaults`, JPA fields on `League`/`Season`, V1 column edits, module boundaries, smoke test (5/5 green).
- ✅ **H4 2/5** — `CreateLeagueRequest.gameDefaults` + four exception classes (no throw sites yet); converter + 4 test callers pass `null`. Resolver needed no edits (both unions already registered; union-keyed dispatch). Suite green.

**Pending:**
- **H4 3/5** — biggest commit. New schema file `src/main/resources/graphql/league/game-defaults.graphqls` (extends `League` and `CreateLeagueInput` with `gameDefaults`, reuses existing `GameMetadata`/`GameMetadataInput` — see plan §5). Per-sport league-side input DTOs + converter. `GameMetadataResponseFactory` in `core.controller.dto` (~50 LOC, 6 factory methods returning `Object` so league never imports per-sport DTOs). `LeagueController.gameDefaults` resolver. `LeagueServiceImpl.createLeague` validates required/not-supported/mismatched. `LeagueScheduleServiceImpl.createScheduledGame` reads gameDefaults via inline `toGameMetadataRequest` switch and throws `LeagueSportNotSchedulableException` for null. `defaultGameDefaultsGqlFor(SportType)` test helper. ALL existing `createLeague(input:` test callers updated via the helper IN THE SAME COMMIT (suite stays green). After 3/5, the previously-failing `LeagueGameResultIntegrationTest` passes.
- **H4 4/5** — new service unit tests for the validation paths + GraphQL controller tests for the new union variants.
- **H4 5/5** — final full-suite verification.

**One open question carried into impl:** sport-default values in the test helper (`FIVE_ON_FIVE`, 4 periods, etc.) are guesses. Confirm by reading existing `Create*GameMetadataInput` test fixtures.

### I (integration tests) — uncommitted, blocked on H4 completion

The 5 integration scenarios from `LeagueGameResultIntegrationTest` are written and committed locally as an untracked file (`src/test/java/com/wilton/playground/integration/LeagueGameResultIntegrationTest.java`). They all currently fail with the H4 NPE. After H4 3/5 ships they should all pass.

Scenarios:
- Forfeit bypasses `GameOutcomeService` — writes FORFEITED + GameResult; standings reflect winner without scores
- Dispute hard-deletes — re-report works after dispute
- Self-confirm blocked for non-admin captain; admin override succeeds
- Rick journey end-to-end: schedule → `reportGameResultWithScore` → opposing captain confirms → standings reflect win
- Post-confirm guard regression for `966a6dc` — captain re-report after opposing captain's confirm returns `GameResultAlreadyConfirmedError` (not silent wipe)

Commit these alongside H4 5/5, or as a separate commit after H4 lands.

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
