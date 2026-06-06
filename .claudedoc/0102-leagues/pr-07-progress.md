# PR 7 Progress — Competition: Schedule + Forfeit + GameResult + Standings

**Branch:** `0102-leagues/pr-07-schedule-results` (based on `origin/main` @ `eb5960c`)
**Issue:** [#105](https://github.com/kevinlee2198/playground-backend/issues/105) (epic — PR 7 sub-scope)
**Depends on:** PR 6 (#120, merged). **Cross-team:** `core.GameOutcomeService` (does not exist yet — see §Risks).
**Status:** **Pre-implementation scoping.** Sub-commit sequence drafted; unknowns enumerated below for resolution before coding starts.

---

## Pre-flight reality check

What's already on `main` from earlier PRs:

- ✅ `GameStatus.FORFEITED` Java enum value (PR 1, `common/shared/GameStatus.java`) — **GraphQL schema does NOT yet expose it; that add lives in step D, see C1 below.**
- ✅ `core.Game` columns: `leagueId`, `seasonId`, `groupId`, `sourceSeriesId`, `sourceOccurrenceDate` (PR 1)
- ✅ `core.TeamInstance.sourceTeamId`, `color` (PR 1)
- ✅ `league.competition.domain.GameResult` entity with `reportedBy/At`, `confirmedBy/At`, `disputedBy/At`, `disputeNote`, `forfeitWinnerTeamInstanceId` (PR 1)
- ✅ `league/exception/` already contains `ScoreNotEnteredException`, `SelfConfirmBlockedException`, `GameResultAlreadyConfirmedException`, `GameResultNotReportedException` (all from PR 1) — **no new exception classes needed in step E**, just wire them up.
- ✅ `GameContextLeagueContributor` with `Game.league` + `Game.season` `@BatchMapping` (PR 5)
- ✅ Sport-specific score columns live on `*TeamMetadata` (`BasketballTeamMetadata.score: int`, `TennisTeamMetadata.setsWon: int`, etc.) — plan §PR 7 reads from `*TeamMetadata` and is consistent with reality
- ⚠️ `Game.viewerGameRole` is **already** resolved by `core/controller/GameMemberController.java:51` as a `@BatchMapping` returning the existing `GameRole` enum (`{OWNER, EDITOR}`). PR 7's plan to add `CAPTAIN`/`PARTICIPANT`/`SPECTATOR` precedence (Gap 2) collides with this resolver — see new **D6**.

What does **not** exist yet (PR 7 must add or stub):

- ❌ `core.GameOutcomeService` — interface and impl. The plan calls `getGameWinner(gameId)` and batched `getGameWinners(nonForfeitGameIds)`. **Decision needed:** stub-it-here vs. coordinate a real impl with the core team (§Risks 1).
- ❌ `core.service.dto.CreateGameRequest` has no `leagueId`/`seasonId`/`groupId`/`sourceSeriesId`/`sourceOccurrenceDate` fields. Step C extends the request **and** updates `GameServiceImpl.createGame` to propagate the new fields onto the `Game` entity in the same commit. Existing core tests that build `CreateGameRequest` without these fields stay valid (defaults null).
- ❌ `GameLifecycleService.createScheduledGame(...)` / `createGameFromSeries(...)` referenced in the plan — neither method exists. We extend `CreateGameRequest` and keep using `GameService.createGame`, then publish a new `GameScheduledEvent` from the league side.
- ❌ GraphQL `enum GameStatus` in `game.graphqls` does not include `FORFEITED` (only `SCHEDULED | IN_PROGRESS | COMPLETE | FINALIZED`). **The schema add must ship in step D**, the same commit that first writes `Game.status = FORFEITED` rows. Otherwise queries that select `gameStatus` on a forfeited game fail GraphQL coercion at runtime.
- ❌ `GameStatus` Java enum has no `CANCELLED` terminal value; `GameLifecycleEvent` has no `CANCEL` event (`{START, FINISH, FINALIZE, UNFINALIZE}` only). Step C must add both Java values + the `SCHEDULED → CANCELLED` FSM transition + the GraphQL enum value before step D's `cancelGame` mutation has a valid target.
- ❌ `league/game-context.graphqls` placeholder defers `Game.result`, `Game.viewerCan*`, `Game.viewerGameRole` to PR 7 (header comment in the file says "PR 6" — that's a stale label from PR 5). Step G fills in `Game.result` and `Game.viewerCan*ReportResult` / `viewerCanConfirmResult` in a new `GameResultSchemaContributor`. `Game.viewerGameRole` is governed by **D6**.
- ❌ `GameCorrectionFlag` / raise-flag infrastructure: implementation-plan §PR 7 line 361 says the resolver "uses raise-flag semantics from existing core `GameCorrectionFlag` — kept." Reality: `grep -rn "GameCorrectionFlag" src/` returns zero hits across `src/main/java/` and `src/main/resources/`. **Plan-vs-code conflict.** Recommendation in D3 to drop the field stands; the conflict is the plan being wrong, not the recommendation.
- ⚠️ `statistic.listener.BasketballGameListener` still exists — design risk §7.1 says this must be deleted in the same release cycle as PR 7. Schedule a coordinated commit before merge.

---

## Sub-commit sequence (mirroring PR 5/6 bottom-up pattern)

Order chosen so each commit compiles and `./gradlew test` stays green. **A → J.**

### A. Events + Cerbos policies (1 commit)

- 8 new events in `league/competition/event/`: `GameScheduledEvent`, `GameRescheduledEvent`, `GameCancelledEvent`, `GameForfeitedEvent`, `TeamInstanceRefreshedFromTemplateEvent`, `GameResultReportedEvent`, `GameResultConfirmedEvent`, `GameResultDisputedEvent`.
- 1 new Cerbos policy: `cerbos/policies/game_result.yaml` — `read`/`report`/`confirm`/`dispute` actions. Reuses `derived_roles_league.yaml` (already on main from PR 4); adds `team_captain_for_game` derived role to it (this derived role's principal-attr key `captainOfLeagueTeamIds` was scaffolded in PR 4's `LeaguePrincipalAttributeContributor` — check).

### B. `GameOutcomeService` stub in `core` (1 commit)

- `core/service/GameOutcomeService.java` — interface with `Optional<Long> getGameWinner(Long gameId)` and `Map<Long, Optional<Long>> getGameWinners(Collection<Long> gameIds)` returning `TeamInstance.id` of the winner, empty for draw/unscored.
- `core/service/impl/GameOutcomeServiceImpl.java` — read sport from `Game.sportType`, dispatch to a per-sport `BiFunction<TeamMetadata, TeamMetadata, Optional<Long>>`. Need an adapter per `SportType` enum value covering all six current sports.
- Land the real impl here so PR 7 doesn't carry a stub forward. The `BasketballGameListener` deletion follows in step J.

### C. `core.CreateGameRequest` extension + `CANCELLED` lifecycle wiring (1 commit)

- Add `leagueId`, `seasonId`, `groupId`, `sourceSeriesId`, `sourceOccurrenceDate` setters/getters on `CreateGameRequest`.
- **Same commit:** `GameServiceImpl.createGame` propagates the five new fields onto the `Game` entity. Existing core tests pass through (omitted fields default null).
- Add `CANCELLED` to `common/shared/GameStatus.java` (terminal, no outbound transitions). Add `CANCEL` to `common/shared/GameLifecycleEvent.java`. Wire `SCHEDULED.next(CANCEL) → CANCELLED` in the FSM.
- Add `CANCELLED` to GraphQL `enum GameStatus` in `game.graphqls` (in this commit, before step D's `cancelGame` mutation lands).
- Add `GameLifecycleService.cancelScheduledGame(gameId, principal)` invoking the new transition. Step D's `LeagueScheduleService.cancelGame` delegates here.

### D. `LeagueScheduleService` (2 commits)

- `LeagueScheduleService.java` interface + `LeagueScheduleServiceImpl.java`.
- Methods: `createScheduledGame(@oneOf leagueScope | groupScope)`, `rescheduleGame(@Version)`, `cancelGame(@Version)`, `forfeitGame(gameId, winnerTeamInstanceId)`, `refreshTeamInstanceFromTeam(teamInstanceId)`.
- Stamps `TeamInstance.sourceTeamId` + `color` from `LeagueTeam` at create time.
- **Forfeit writes the `GameResult` row directly via `GameResultRepository`, NOT through `GameResultService` (which doesn't exist until step E).** Forfeit is admin-forced and bypasses the report/confirm two-step by design — the two code paths are intentionally distinct. Atomic in one `@Transactional`: `Game.status = FORFEITED` + `GameResult(reportedById = adminUserId, confirmedById = adminUserId, confirmedAt = now, forfeitWinnerTeamInstanceId)`.
- **Same commit (forfeit sub-commit) adds `FORFEITED` to GraphQL `enum GameStatus` in `game.graphqls`** so any query selecting `gameStatus` on a forfeited game can coerce. C1 fix.
- Cerbos: `league.update` for schedule mutations; uses derived role `league_admin`.
- `cancelGame` delegates to `GameLifecycleService.cancelScheduledGame` from step C.

Split point: commit 1 = service skeleton + create/cancel/reschedule. Commit 2 = forfeit + refresh + GraphQL `FORFEITED` enum add.

### E. `GameResultService` (1 commit)

- `report(gameId)`: calls `GameOutcomeService.getGameWinner(gameId)`. Throws `ScoreNotEnteredException` (already on main from PR 1) when the winner is empty — applies to all six current sports per D4 (none are draw-capable).
- `confirm(gameId)`: enforces `confirmedById != reportedById` unless caller is `league_admin`. Throws `SelfConfirmBlockedException` (already on main).
- `dispute(gameId, note?)`: hard-deletes the `GameResult` row. Wrap in `@Transactional` + `findByIdForUpdate` to serialize against concurrent `confirm` (R4). Rate-limited 1/24h per `(gameId, userId)` via the existing `LeagueRateLimiter` from PR 4 (add the bucket key here).
- All exception classes (`ScoreNotEnteredException`, `SelfConfirmBlockedException`, `GameResultAlreadyConfirmedException`, `GameResultNotReportedException`) already exist on main from PR 1 — step E only wires them up, does not declare new types.

### F. `StandingsService` (1 commit)

- `standingsForSeason(seasonId)`. Pulls confirmed `GameResult` rows + FORFEITED `Game` rows for the season; batch-calls `GameOutcomeService.getGameWinners(nonForfeitGameIds)`; aggregates wins/losses/draws per `LeagueTeam` (joined via `TeamInstance.sourceTeamId`); sorts by `winPct DESC, team.name ASC`.
- New `GameResultRepository.findStandingsRawRows(seasonId)` `@Query` — joins `game_result × game × team_instance`, filters `game.status IN ('COMPLETE','FINALIZED','FORFEITED')` + `game_result.confirmed_at IS NOT NULL OR game.status = 'FORFEITED'`. (PR 1 may already have a stub — check.)

### G. GraphQL schemas + controllers (3 commits)

- `src/main/resources/graphql/league/schedule.graphqls` — scheduled-game types, mutations (`createScheduledGame`, `rescheduleGame`, `cancelGame`, `forfeitGame`, `refreshTeamInstanceFromTeam`), `Season.games` Window backed by the schedule service (replaces the empty-Window stub on `SeasonController`).
- `src/main/resources/graphql/league/game-result.graphqls` — `GameResult` type, `Game.result`, `Game.viewerCanReportResult`/`viewerCanConfirmResult`, mutations (`reportGameResult`, `confirmGameResult`, `disputeGameResult`), `StandingRow`, `Season.standings: [StandingRow!]!`, all errors. (`viewerGameRole` handling depends on D6 outcome.)
- `LeagueScheduleController` + converters/DTOs in `league/competition/controller/` + `controller/converter/` + `controller/dto/`.
- `GameResultController` + converters/DTOs.
- `GameResultSchemaContributor` — `@BatchMapping` on `Game.result`, `Game.viewerCanReportResult`, `Game.viewerCanConfirmResult`. Lives next to `GameContextLeagueContributor` (existing pattern). `Game.viewerGameRole` resolver location and field type follow D6.
- `Season.standings` resolver folded into `SeasonController` (replaces the stub message there).
- `game-context.graphqls` placeholder comment cleanup (the misleading "deferred to PR 6" line).
- (Note: `enum GameStatus` `FORFEITED` add already shipped in step D; `CANCELLED` already shipped in step C. No remaining schema-enum changes here.)

Split point: commit 1 = schemas + scheduled-game controller. Commit 2 = `GameResultController` + `GameResultSchemaContributor`. Commit 3 = standings resolver + `Season.games` backing.

### H. Frontend-contract gaps (2–3 commits)

Each Gap is a focused commit so the diff stays reviewable.

- **Gap 1 — `Game.sportAllowsDraws: Boolean!`** — static `SportType → boolean` mapping; resolver in `GameResultSchemaContributor`.
- **Gap 2 — `viewerGameRole` precedence `ADMIN > CAPTAIN > PARTICIPANT > SPECTATOR`.** Implementation gated on D6 (the existing `GameRole` enum is `{OWNER, EDITOR}` only and is already resolved by `core/controller/GameMemberController.java:51`; we cannot add a competing batch mapping). Whatever D6 picks, captain check still uses `LeagueTeamRepository.findIdsWhereCaptain(userId)` (already on main from PR 6).
- **Gap 3 — `createScheduledGames` batch mutation** (cap 50, per-row tx, `BatchCapExceededError`, `rowIndex: Int!` on errors). Adds `CreateScheduledGamesBatchInput`, `CreateScheduledGameRowResult` union to `schedule.graphqls`. New service method `LeagueScheduleService.createScheduledGames(List<CreateScheduledGameRequest>)`.
- **Gap 9 — `reportGameResultWithScore` atomic mutation** with `@oneOf SportScoreInput`. Sealed-interface `ReportWithScoreInput` permitted by one record per sport. Service writes per-sport `*TeamMetadata` score fields then calls the standard report path. New errors: `ScoreValidationError`, `TeamScoreError`, `ScoreErrorCode`.
- **Gap 10 — `Game.outcome: GameOutcome!`** — 6-value enum (`NOT_REPORTED`, `SCORE_ENTERED`, `REPORTED_AWAITING_CONFIRM`, `CONFIRMED_WIN`, `CONFIRMED_DRAW`, `FORFEITED`). `@BatchMapping` resolver derives state from `GameResult` row + `*TeamMetadata` score presence + `Game.status` + `sportAllowsDraws`.

Split: commit 1 = Gaps 1, 2, 10 (schema/static-mapping additions). Commit 2 = Gap 3 (batch mutation). Commit 3 = Gap 9 (score atomic mutation, biggest of the three).

### I. Tests (Batch E equivalent — 1–2 commits)

Following PR 6's split: unit + GraphQL + integration in one commit; large enough integration may justify a second.

- **Unit:** `GameResultServiceImplTest`, `StandingsServiceImplTest`, `LeagueScheduleServiceImplTest`, `GameOutcomeServiceImplTest` (per-sport winner derivation), `GameResultSchemaContributorTest`.
- **GraphQL controller:** `LeagueScheduleControllerGraphQlTest`, `GameResultControllerGraphQlTest` (every union branch, including self-confirm and admin override).
- **Integration:** extends `LeagueCompetitionIntegrationTest` (PR 6's file) with: forfeit bypasses `GameOutcomeService`; dispute hard-deletes; admin self-confirm override; end-to-end Rick-style `schedule → enter score → report → confirm → standings`.
- **Repository:** `GameResultRepository.findStandingsRawRows` correctness with mixed FORFEITED/confirmed/unconfirmed games.

### J. Cleanup + progress doc finalize (1 commit)

- Delete `statistic/listener/BasketballGameListener.java` (design risk §7.1) and any tests pinned to it.
- Finalize this doc: move "scoping" sections into "done", document deferred follow-ups.
- PR description draft.

---

## Key design decisions to lock in (need user input before A starts)

- **D1 — `GameOutcomeService` ownership.** Plan reads as if the core team owns it. We're shipping it from this PR (step B) since core is dormant on this work. File lives under `core/service/`/`core/service/impl/` per the plan; cross-module write is acceptable (precedent: PR 1 added `Game` columns to core). **Confirm OK to land in this PR.**
- **D2 — `CreateGameRequest` extension vs. league-direct write.** Recommend extending `CreateGameRequest` (step C) over bypassing `GameService.createGame`. Bypassing would skip core's existing event publication and audit. **Confirm direction.**
- **D3 — `Game.viewerCanRaiseFlag` field.** Plan §PR 7 line 361 says "raise-flag semantics from existing core `GameCorrectionFlag` — kept." Reality: zero hits for `GameCorrectionFlag` anywhere in `src/`. The plan is wrong. Recommend dropping the field from PR 7 schema and re-adding in a future "moderation" PR if/when the flag system materializes. **Confirm drop, or point me at where the flag system actually lives if the grep missed it.**
- **D4 — Draw-capable sport set. RESOLVED.** Design §11 describes basketball/football/baseball as score-comparison wins, tennis/volleyball as set-comparison, the racquet game format as game-comparison. None of the six current `SportType` values are described as draw-capable. `Game.sportAllowsDraws` returns `false` for all six. `GameResultService.report` throws `ScoreNotEnteredException` whenever `GameOutcomeService.getGameWinner` returns empty.
- **D5 — `BasketballGameListener` removal.** Coordinate with the active core branch state — no current core branches touch it (verified `git branch`). Land deletion in step J. **Confirm.**
- **D6 — `Game.viewerGameRole` typing and resolver ownership.** Today: `game.graphqls:323` declares `viewerGameRole: GameRole` and `core/controller/GameMemberController.java:51` resolves it via `@BatchMapping`. The existing `GameRole` enum is `{OWNER, EDITOR}` (used by `core.GameMember` for game-management roles, NOT viewer roles). Adding `CAPTAIN`/`PARTICIPANT`/`SPECTATOR` to the shared enum is cross-cutting — every `switch` over `GameRole` would need updating, and the semantic meaning of `GameMember.role` would shift. Two options: (a) introduce a new `GameViewerRole { ADMIN, CAPTAIN, PARTICIPANT, SPECTATOR }` enum + retype `Game.viewerGameRole: GameViewerRole` (breaking schema change, but the field is currently consumer-less per CLAUDE.md "design dynamically — no consumers yet") + delete the existing `GameMemberController.viewerGameRole` resolver + add a new league-aware resolver in `GameResultSchemaContributor`; (b) keep `GameRole` shared but expand it in place, accepting cross-cutting churn in core's switches. **Recommend (a).** Confirm.

---

## Out of scope (per impl-plan §PR 7)

- `GameSeries` materialization (PR 9).
- Chat sync on membership changes (PR 11).
- Notification fan-out on `GameResultReportedEvent` / `GameResultConfirmedEvent` / `GameForfeitedEvent` — events emitted but listeners land in PR 11.
- `Game.group` resolver (PR 8 — needs Group type).
- `Game.sourceSeries` resolver (PR 9).

---

## Risks (carried from impl-plan §7)

- **R1 — `core.GameOutcomeService` not ready.** Plan §7.1 mitigation was a stub returning empty. We're upgrading to "land the real impl in step B" — riskier (more code, more tests) but avoids carrying a stub. Fallback: keep step B as a stub, file a follow-up.
- **R2 — `BasketballGameListener` divergence.** The listener writes scores from stats today. Step J deletes it. If a teammate has an in-flight branch touching it, surface in PR description.
- **R3 — `*TeamMetadata` score field naming drift across sports.** Basketball uses `score`; tennis uses `setsWon`. Per-sport adapters in `GameOutcomeServiceImpl` must enumerate. Add a unit test per sport.
- **R4 — `dispute` hard-delete races with `confirm`.** Plan §PR 7 says hard-delete. Wrap in `@Transactional` + repository-level `findByIdForUpdate` to serialize.
- **R5 — `viewerGameRole` `@BatchMapping` cost.** With CAPTAIN precedence, each batch needs both `participant_ids` and `captain_team_ids` lookups. Plan to amortize via `LeaguePrincipalAttributeContributor` already-cached `captainOfLeagueTeamIds` (PR 4).

---

## Verification gates per commit

Same as PR 5/6:

```bash
./gradlew spotlessApply && ./gradlew test
```

- [ ] Spotless clean diff.
- [ ] All tests green.
- [ ] Modulith verify passes.
- [ ] Cerbos policies validate.
- [ ] No new `*` imports; `@Autowired` on constructors.

---

## Resume context for a new session

1. Read this file + `.claudedoc/0102-leagues/implementation-plan.md` §PR 7 + design.md §4.3 (standings) + §11 (sport rules).
2. Step A is purely additive (events + Cerbos) and unblocks all later steps — start there once D1–D5 are confirmed.
3. PR 6's `LeagueCompetitionIntegrationTest` is the integration-test extension point for this PR.
4. Existing patterns to mirror: `LeagueTeamServiceImpl` (PR 6) for Cerbos check + service layout; `GameContextLeagueContributor` (PR 5) for batch mappings on the core-owned `Game` type.
