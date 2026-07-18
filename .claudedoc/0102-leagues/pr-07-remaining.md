# PR 7 — Remaining Work

**Branch:** `0102-leagues/pr-07-schedule-results` (25 commits ahead of `main`, plus the pivot + step J commits)
**Issue:** [#108](https://github.com/kevinlee2198/playground-backend/issues/108) — PR 7: Competition — Schedule + Forfeit + GameResult + Standings
**Last committed:** `9a43912` (H4 commit 3/5 — wire `League.gameDefaults` end-to-end)

**Test-count note:** baseline 1434 (pre-PR-7) → 1599 after step I unit/controller tests (`8f382a9`) → 1618 after H4 1/5 JSONB smoke test. H4 is fully landed and `LeagueGameResultIntegrationTest` is committed and green.

## Design pivot — SOFTBALL/SWIM special-casing removed

After H4 landed, the SOFTBALL/SWIM special-casing was pulled out. The original design let those two sports create a league with `null` gameDefaults and rejected them at schedule time via two dedicated error types. Both are deleted:

- **Removed:** `LeagueGameDefaultsNotSupportedError` / `…Exception`, `LeagueSportNotSchedulableError` / `…Exception`, `LeagueGameDefaults.UNSCHEDULABLE_SPORTS`, and their union members in `game-defaults.graphqls` / `league.graphqls` / `schedule.graphqls`.
- **Now:** `createLeague` requires `gameDefaults` for **every** league. `GameMetadataInput @oneOf` has no SOFTBALL/SWIM branch, so those sports cannot supply defaults → they are simply not creatable as leagues (surfaced via the existing `LeagueGameDefaultsRequiredError`, whose `supportedSports` lists the six). The schedule-time null check is now a defensive `IllegalStateException` (invariant: a created league always has defaults).
- **Tests:** `LeagueServiceImplTest` (required + mismatch), `LeagueScheduleServiceImplTest` (defensive null → IllegalState), new `LeagueControllerGraphQlTest` (the two surviving union variants). Full suite green; spotless clean.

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

## Remaining

### H4 — League.gameDefaults ✅ DONE

**Why H4 existed:** `LeagueScheduleServiceImpl.createScheduledGame` built a `CreateGameRequest` without `metadata`, NPEing in `GameMetadataServiceImpl.createGameMetadata` for every league-scheduled game. H4 fixed it by moving sport-format config onto `League` and snapshotting it onto each scheduled game.

- ✅ **H4 1/5** (`7b9e613`) — storage layer: sealed `LeagueGameDefaults`, JPA fields on `League`/`Season`, V1 column edits, module boundaries, JSONB smoke test.
- ✅ **H4 2/5** (`efea076`) — `CreateLeagueRequest.gameDefaults` + exception classes; converter + test callers pass `null`.
- ✅ **H4 3/5** (`9a43912`) — schema (`gameDefaults` on `CreateLeagueInput`/`League` reusing `GameMetadata`/`GameMetadataInput`), `LeagueGameDefaultsInputGraphQLDto` + converter, `GameMetadataResponseFactory` in `core.controller.dto`, `LeagueController.gameDefaults` resolver, `createLeague` validation, schedule-time snapshot wiring. `LeagueGameResultIntegrationTest` green from here.
- ✅ **Pivot** — SOFTBALL/SWIM special-casing removed (see "Design pivot" above). `createLeague` now requires defaults for every league; the dedicated not-supported / not-schedulable error types are deleted.
- ✅ **Tests** — `LeagueServiceImplTest` + `LeagueScheduleServiceImplTest` extended, new `LeagueControllerGraphQlTest`.

### I (integration tests) ✅ DONE

`LeagueGameResultIntegrationTest` is committed (landed with H4 3/5, `9a43912`) and green. Covers: forfeit bypasses `GameOutcomeService`; dispute hard-delete + re-report; self-confirm blocked for non-admin captain / admin override; full schedule→report→confirm→standings journey; post-confirm guard regression for `966a6dc`.

### J — Cleanup + finalize

- ✅ Deleted `statistic/listener/BasketballGameListener.java` (deprecated score-from-stats writer; both handlers were already `@EventListener`-disabled, no test refs).
- ⬜ Update `pr-07-progress.md` — move scoping sections into "done", document deferred follow-ups.
- ⬜ PR description — draft saved at `.claudedoc/0102-leagues/pr-07-pr-description.md`.
- ⬜ Open the PR against `main` (no PR exists yet).

---

## Deferred follow-ups (NOT in PR 7 scope, but documented for the next round)

**Status:** Items 1–6 resolved on branch `0102-leagues/pr-07-followups` (commits `6b5b33b` refactors 3–6, `510ffd0` item 1, `f1a42bb` item 2). The `addLeagueMember` authorization gap (see "New observation" below) is also resolved on this branch. Item 8 (`requireTeam` redundant season fetches) is resolved too. Items 7 and 9 remain deferred — the reasons below still hold. Item 5's premise was corrected during the work: each Cerbos policy read exactly the attr name its service emitted (not "both"), so it was a naming inconsistency rather than a functional bug; unified to `leagueVisibility` per the user's call.

| # | Item | Status / why deferred |
|---|---|---|
| 1 | Services throw raw `AccessDeniedException` instead of typed `InsufficientLeagueRoleException` on Cerbos denial | ✅ Done. `LeagueTeamServiceImpl` + `LeaguePlayerServiceImpl` now wrap denials into `InsufficientLeagueRoleException` (their controllers already caught the typed type, so the union error was previously unreachable). League/Org/Membership intentionally left as-is — their controllers catch `AccessDeniedException` directly and already map to the typed union error. |
| 2 | `Season.games` returns empty Window stub | ✅ Done. `GameRepository.findBySeasonId` / `findBySeasonIdAndGameStatus` window queries + `GameSort` enum; `SeasonService.findGamesForSeason` visibility-gated via the season read Cerbos policy. |
| 3 | `gameResultResource(...)` duplicated between `GameResultServiceImpl` and `GameResultSchemaContributor` | ✅ Done. Extracted to `LeaguePermissionContext.gameResultResource`; both call sites delegate. |
| 4 | `toRateLimitError` duplicated in `GameResultController` + `InvitationController` | ✅ Done. Promoted to static `RateLimitError.from(RateLimitException)`; all three callers updated. |
| 5 | Cerbos attr-name drift: `LeagueServiceImpl` emits `"visibility"`, PR 5 `SeasonServiceImpl` + PR 6 impls + PR 7 emit `"leagueVisibility"` | ✅ Done. Unified to `leagueVisibility` (LeagueServiceImpl + LeagueScheduleServiceImpl emissions + `league.yaml` read). |
| 6 | `LEAGUE_TEAM_RESOURCE_KIND` / `GAME_RESULT_RESOURCE_KIND` string literals duplicated across services | ✅ Done. Centralized in `ResourceKinds`; every service/contributor references it. |
| 7 | No `@Version` on `core.Game` entity (no optimistic locking on schedule mutations) | ⬜ Deferred. Adding requires a Flyway change. Plan calls it out but it's not currently a real-world contention concern. Surface if scheduling concurrency becomes real. |
| 8 | `LeagueScheduleServiceImpl.requireTeam` did 4 queries for 2 teams (LeagueTeam + Season per team) | ✅ Done. (Was mislabeled "N+1" — N is fixed at 2 teams per game, so it was redundant fetches, not a scaling N+1.) The 2 season lookups were the waste: when the request pins a season it's already loaded + league-checked, so `requireTeam` now reuses it (no query); when it doesn't, home/away teams sharing a season fetch it once via a shared `computeIfAbsent` cache. Worst case 4 → 2 queries; common case (season pinned) 4 → 2 with zero season fetches. |
| 9 | `GameResultSchemaContributor` `viewerCanReportResult` / `viewerCanConfirmResult` are 1+N Cerbos calls per batch | ⬜ Deferred. Acknowledged in code comment. Future optimisation when the SDK exposes a multi-resource Cerbos call. |

### New observation surfaced during followup work — ✅ RESOLVED

- **`addLeagueMember` / `LeagueMembershipService.createOrReactivate` performed no Cerbos authorization.** The `addLeagueMember` mutation was `@PreAuthorize("isAuthenticated()")` only, and `createOrReactivate` (also the invitation-accept facade path) inserted the membership without a `permissionContext.assertAllowed` check — so any authenticated user could add members to any league directly. The controller even had a then-dead `catch (AccessDeniedException)` that implied an auth check was intended.
  - **Fix:** new `LeagueMembershipService.addMember(leagueId, userId, role, principal)` — authorizes the caller as a league admin (Cerbos `add` on `league_membership`, which already gated on the `league_admin` derived role) before delegating to `createOrReactivate`. `createOrReactivate` is kept auth-free so the invitation-accept flow (self-join via token, invitee is not an admin) keeps bypassing the admin check. `LeagueController.addLeagueMember` now calls `addMember`, making its `catch (AccessDeniedException) → InsufficientLeagueRoleError` mapping live.
  - **Resource:** `addMembershipResource(...)` carries `leagueId` + `organizationId` + `userId` (no membership id — no row exists yet) so the `league_admin` derived role resolves.
  - **Tests:** `LeagueMembershipServiceImplTest` (non-admin denied before any write / no event; admin creates active membership after authorization) + `LeagueControllerGraphQlTest.addLeagueMember_nonAdmin_returnsInsufficientLeagueRoleError` (denial maps to the typed union error end-to-end).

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
