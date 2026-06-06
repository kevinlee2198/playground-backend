# PR 7 — League scheduling, game results & standings

Closes #105.

Adds the schedule → report → confirm → standings flow for leagues, plus the
`League.gameDefaults` mechanism that makes league-scheduled games carry per-sport
metadata.

## What this adds

**Scheduling** (`LeagueScheduleService`)
- `createScheduledGame` / `createScheduledGames` (batch, cap 50, per-row `REQUIRES_NEW`
  so one bad row doesn't abort siblings; `BatchCapExceededError` is whole-call).
- `rescheduleGame`, `cancelGame`, `forfeitGame` (FSM-driven via `GameLifecycleEvent`),
  `refreshTeamInstanceFromTeam`.

**Results** (`GameResultService`)
- `reportGameResult` / `reportGameResultWithScore` (atomic: validates the per-sport
  `@oneOf SportScoreInput`, writes aggregate scores, then runs the shared report path),
  `confirmGameResult`, `disputeGameResult`.
- Pessimistic locking on confirm closes the report-vs-confirm race; dispute hard-deletes
  and authorizes via Cerbos before consuming the rate-limit bucket.

**Standings** (`StandingsService`)
- `standingsForSeason` + `Season.standings` resolver; forfeit and confirmed-score paths,
  tie-break winPct desc → teamId asc.

**Game GraphQL surface**
- `Game.viewerGameRole` retyped to league-aware `GameViewerRole {ADMIN, CAPTAIN,
  PARTICIPANT, SPECTATOR}`; `Game.viewerManagementRole` retained for per-game OWNER/EDITOR.
- `Game.outcome` (6-state, derived) and `Game.sportAllowsDraws` (false for all current sports).

**League game defaults** (`League.gameDefaults`)
- Sport-format config set at league-create time, snapshotted onto every scheduled Game's
  metadata row. Sealed `LeagueGameDefaults` (6 variants) persisted as JSONB; reuses the
  existing `GameMetadata` / `GameMetadataInput @oneOf` on the GraphQL surface.
- `createLeague` requires `gameDefaults` matching the league's sport. SOFTBALL / SWIM have
  no `*GameMetadata` and no `GameMetadataInput` branch, so they cannot back a league —
  surfaced via `LeagueGameDefaultsRequiredError` (`supportedSports` lists the six).

## Notable decisions
- `GameOutcomeService` derives winners from `*TeamMetadata` reads; the deprecated
  `BasketballGameListener` (score-from-stats writer) is removed.
- No sport is draw-capable, so `GameOutcome.CONFIRMED_DRAW` was dropped.
- `LeagueGameDefaults` lives in the league module (not reusing `core.service.dto.sport`)
  to keep Modulith boundaries clean; JSONB stores a single discriminated blob.

## Testing
- ~165 unit + GraphQL controller tests across service, schema-contributor, and controller
  layers; `LeagueGameResultIntegrationTest` (Testcontainers: PostGIS + Cerbos) covers the
  end-to-end journeys and the report-vs-confirm regression.
- Full suite green; Spotless clean.

## Deferred (tracked, not in this PR)
Typed `AccessDeniedException` wrapping, `Season.games` keyset pagination, Cerbos
attr-name unification, `ResourceKinds` constants, `@Version` on `core.Game`. See
`.claudedoc/0102-leagues/pr-07-remaining.md` for the full list.
