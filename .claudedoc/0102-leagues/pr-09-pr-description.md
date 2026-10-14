# PR 9 — Casual: GameSeries + RRULE + materialization

Closes #109.

Adds recurring game series to casual Groups and lets any member turn an occurrence into a real
Game. Spec: `.claudedoc/0102-leagues/pr-09-progress.md` (§9 lists the deviations taken during
implementation).

## What this adds

**GameSeries** (`GameSeriesService`, admin-managed)
- `createGameSeries` / `updateGameSeries` (optimistic `expectedVersion`) / `endGameSeries`
  (idempotent) / `addGameSeriesSkipDate` / `removeGameSeriesSkipDate`.
- Every write is Cerbos-checked on `game_series` before touching state. Non-members see the
  series (or group) as not found; members without admin get `InsufficientGroupRoleError`.
  Archived groups reject series writes (`GroupArchivedError`).
- `game_series.game_defaults JSONB NOT NULL` — the sealed defaults hierarchy is now the shared
  `GameDefaults` (was `LeagueGameDefaults`); defaults errors are shared
  `GameDefaultsRequiredError` / `GameDefaultsSportMismatchError`. SOFTBALL / SWIM series are
  impossible (no per-sport metadata).

**RRULE subset + occurrence math**
- `FREQ=WEEKLY`, `INTERVAL` 1|2, optional `BYDAY`, `UNTIL` xor `COUNT`; COUNT/UNTIL anchor at
  DTSTART so single-date validity probes are exact. `INTERVAL=2` parity uses Monday-start weeks
  (RFC 5545 `WKST=MO`), so schedules match standard RRULE client previews.
- `SeriesOccurrenceCalculator` (injectable, principal-free for PR 12) keeps DTSTART's wall-clock
  time in the group timezone across DST.
- `GameSeries.upcomingOccurrences(from, to)` — capped at 100, with skip flags and the
  materialized game.

**Materialization** (`createGameFromSeriesOccurrence`, any group member)
- Auth on an unlocked read, then the series row lock serializes concurrent materializers;
  repeat calls return the existing game with `created: false` and no side effects.
- Rejects ENDED series, dates outside today ± 7 days (group timezone), skip dates and
  non-occurrences.
- Creates a PRIVATE group Game (start/end from the series, metadata from its defaults).
  Singles formats promote YES RSVPs + their guests; team formats start participant-less and
  teams form game-day. RSVPs freeze either way.

**Core changes**
- `CreateGameRequest.endDate`; `GameGraphQLDto.sourceSeriesId` / `sourceOccurrenceDate`;
  source-series and by-group `GameRepository` finders.
- Guests: `createGuestParticipant` (individual games) and new `addGuestToTeamInstance`
  mutation, both manager-only (`update` on the game). `IndividualParticipant.participant` now
  resolves the `GuestParticipant` branch, and `TeamInstance.guests` / `GuestParticipant.addedBy`
  have resolvers (the schema field previously always errored).
- **Group-aware game authorization:** new `game_group_member` / `game_group_admin` derived roles
  match the game's `game_group_id` against principal attributes supplied by core's
  `GamePermissionPrincipals` (via `GameGroupAccessLookup`, implemented by the leagues module).
  Members read their group's PRIVATE games (point checks, both list query-plan paths, and
  their stats); admins are the operational backstop — game update/start/end/finalize,
  team-instance create/update/delete/add_user/remove_user, individual-participant
  create/delete — so games don't depend on the materializer being around.

**GraphQL**
- `group/game-series.graphqls`: `GameSeries`, `GameSeriesOccurrence`, `Group.gameSeries`,
  `Group.games`, six mutations with result unions and new error types.
- `group/game-context.graphqls`: `Game.group` / `Game.sourceSeries` / `Game.sourceOccurrence`,
  filtered per row by a live member read check.

## Breaking changes (nothing consumes the API yet)
- `LeagueGameDefaultsRequiredError` / `LeagueGameDefaultsSportMismatchError` →
  `GameDefaultsRequiredError` / `GameDefaultsSportMismatchError`.
- `createLeague` / `createGameSeries` reject `gameDefaults` without a format.
- V1 migration edited (dev DBs must be recreated).

## Deferred
- RSVP mutations, waitlist, `withdrawFromOccurrence`, skip-date tombstones (PR 10) — the
  YES-promotion integration test lands there; promotion is unit-tested here.
- `expandAllSeriesInWindow` (PR 13), reminder/upcoming jobs (PR 12).

## Testing
- Unit: RRULE validator/expander, occurrence calculator (DST both directions, group-timezone
  date edge), series service (auth ordering, archived/ended guards, stale writes, skip-date
  locking), materializer (window bounds incl. timezone edge, idempotency, INDIVIDUAL vs TEAM),
  guest service paths, group-aware principal factory.
- GraphQL controller tests for every union branch, occurrences, Group.games, Game context
  fields, guest resolution.
- `GameSeriesIntegrationTest` (real Cerbos, 7 scenarios): lifecycle, idempotent
  materialization, a non-materializing member reading the game directly / via `Group.games` /
  via game search while a stranger cannot, a non-materializing admin building teams with a
  member + guest, renaming/deleting teams and adding/removing singles players, a non-participant
  member reading game stats (and the JPA query-plan path), archive cascade. Verified the
  member-read test fails if `game.yaml`'s group roles are removed.
- `./gradlew test --rerun` green (1904 tests). Note: `cerbos/policies` isn't a Gradle test input,
  so policy-only edits need `--rerun`.

## Known follow-ups (from final review, deferred)
- A concurrent series write between the unlocked auth read and the row lock surfaces as an
  optimistic-lock error rather than serializing.
- Skip-dating an already-materialized occurrence leaves the game in place.
- `GameDefaultsRequiredError` is unreachable from `createGameSeries`; SOFTBALL/SWIM get a
  sport-mismatch error instead.
- `Game.sourceOccurrence` loads the group per game (N+1) and recomputes `startInstant` from the
  current rule.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
