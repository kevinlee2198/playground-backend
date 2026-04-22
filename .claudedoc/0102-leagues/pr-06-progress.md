# PR 6 Progress — Competition: LeagueTeam + LeaguePlayer + copyTeamsFromPreviousSeason

**Branch:** `0102-leagues/pr-06-teams-players` (based on `origin/main`, 10 commits + Batch E ahead)
**Issue:** [#105](https://github.com/kevinlee2198/playground-backend/issues/105) (epic — PR 6 sub-scope)
**Depends on:** PR 5 (competition root — merged in #119)
**Status:** **Ready for PR.** Services + GraphQL layer + 2 critical review fixes + Batch E tests + simplifier cleanups all complete. Full test suite green (1438 tests — 65 new in this PR).
**Resume with:** `git checkout 0102-leagues/pr-06-teams-players`

---

## Sub-breakdown (status through 2026-04-22)

Bottom-up, mirroring PR 5's order: events → Cerbos → repo/service → GraphQL/controllers → tests → docs.

### Done (all commits)

1. ✅ **Events (7 new)** + **Cerbos policies (2 new)** — `a03cdda`
2. ✅ **V1 Flyway index + `countBySourceTeamId` + `core :: repository` dep** — `7ff499d`
3. ✅ **`LeagueTeamService` + impl** with `copyTeamsFromPreviousSeason(dryRun)` — `7060536`
4. ✅ **`LeaguePlayerService` + impl + facade takeover** — `44a909b`
5. ✅ **Simplifier cleanup** (`Collections.emptyList()` → `List.of()`, hoisted `save`/event publish in `createOrReactivatePlayer`) — `edb2d69`
6. ✅ **Correctness fixes from review** (self-swap guard, already-archived idempotence, auth-before-cross-league reorder, `@Transactional` on facade bridge, `SwapLeagueTeamPlayerResult` named record) — `ca328da`
7. ✅ **GraphQL schemas** (`league-team.graphqls`, `league-player.graphqls`) + 6 shared errors + union resolver wiring — `e894b61`
8. ✅ **`LeagueTeamController`** + 14 DTOs + 5 converters + WebConfig wiring — `76481cc`
9. ✅ **`LeaguePlayerController`** + 14 DTOs + 3 converters + WebConfig wiring — `9177fbb`
10. ✅ **Fix `InvitationServiceImpl` null displayName** — caught by `InvitationIntegrationTest` regression after facade takeover; now resolves from `PlaygroundUser.displayName` — `a6515db`

### Batch E + post-review (uncommitted, this session)

11. ✅ **Unit tests:** `LeagueTeamServiceImplTest` (17) + `LeaguePlayerServiceImplTest` (23) — covers createTeam/update/setCaptain/delete/copy variants, placeholder CRUD guards, cross-league rejection, swap/remove events, reactivation paths.
12. ✅ **GraphQL controller tests:** `LeagueTeamControllerGraphQlTest` (9) + `LeagueTeamControllerCrossLeagueTest` (3) + `LeaguePlayerControllerGraphQlTest` (9) — covers every mutation's union branches incl. typed errors, plus direct-instantiation tests for the `League.teams(seasonId)` cross-league guard that can't be tested end-to-end under `@GraphQlTest` scoped to a single controller.
13. ✅ **Integration tests:** `LeagueCompetitionIntegrationTest` (4) — copyTeamsFromPreviousSeason dryRun doesn't persist; accept-invitation auto-creates LeaguePlayer via facade; re-invite after removeLeaguePlayer flips the SAME row (no duplicate); `League.teams(seasonId)` cross-league returns empty end-to-end.
14. ✅ **Critical review fix #1 — cross-league `seasonId` leak** (`LeagueTeamController.leagueTeams`): the resolver now validates `season.leagueId == source.getId()` and returns an empty window on mismatch, making cross-league probes indistinguishable from legitimate empty queries. Guarded by dedicated direct-instantiation tests + the new integration scenario.
15. ✅ **Critical review fix #2 — archived-team roster guard** (`LeaguePlayerServiceImpl.addPlayerToTeam` / `removePlayerFromTeam` / `swapTeamPlayer`): new `ArchivedLeagueTeamException` + `ArchivedLeagueTeamError` GraphQL type, wired into all three roster mutation result unions. Guards inserted after the Cerbos permission check so unauthorized callers still see `AccessDenied` first.
16. ✅ **Simplifier cleanups** (per code-simplifier report): `attrsFor` `HashMap.put` chain → `Map.of(...)` in both service impls; inlined `sourceTeams` filter in copy; collapsed `DeleteLeagueTeamResult.Archived` branches; merged `playerResource`/`teamResource` into a parameterized `resource(kind, id, attrs)` helper; dropped redundant `Set<Long>` in four `@BatchMapping` resolvers (use `map.keySet()`). ~35 LOC removed, zero behavior change.

### Verification

Full `./gradlew test`: **1438 tests green, 0 failures** (up from 1373 pre-Batch E — 65 new tests this session).

### Batch E test scope detail (for PR description)

The following test scenarios from the original Batch E plan are now covered:

- **Unit — `LeagueTeamServiceImplTest`:
    - `LeagueTeamServiceImplTest`:
      - `createTeam` happy path + season-not-found
      - `updateTeam` with `expectedVersion` mismatch → `StaleWriteException`
      - `setCaptain` rejects non-rostered / placeholder-only / cross-league user → `CaptainNotRosteredException`
      - `setCaptain(..., null)` unsets captain
      - `deleteTeam` — zero `sourceTeamId` refs → hard delete; with refs → archive; **repeat-delete on already-archived is idempotent (no duplicate event)**
      - `copyTeamsFromPreviousSeason(dryRun=true)` returns previews without writes (verify `teamRepository.save` is never called)
      - `copyTeamsFromPreviousSeason(dryRun=false, carryCaptains=true)` copies teams + roster + captain where the source captain is already rostered; captain NOT carried when source captain isn't rostered on the copy
      - `copyTeamsFromPreviousSeason` with source/target in different leagues → `CrossLeaguePlayerException` **after** Cerbos auth passes (so unauthorized callers always see `AccessDenied`, not the cross-league error)
      - Cerbos denial maps to `AccessDeniedException` (which today is the plain Spring one, not yet a typed `InsufficientLeagueRoleException` — the PR-5 SeasonService wraps it but PR-6 `LeagueTeamServiceImpl` does not; see follow-up note below)
    - `LeaguePlayerServiceImpl`:
      - `createPlaceholder` sets `userId=null`, status `ACTIVE`, event published
      - `updatePlaceholder` on real-user player throws `IllegalArgumentException`
      - `deletePlaceholder` on real-user player throws `IllegalArgumentException`
      - `deletePlaceholder` with active roster refs throws `PlaceholderHasReferencesException` (carries `playerId` + `referenceCount`)
      - `addPlayerToTeam` cross-league → `CrossLeaguePlayerException`
      - `addPlayerToTeam` idempotent when existing active roster entry
      - `swapTeamPlayer(from=to)` → `IllegalArgumentException` before any writes
      - `swapTeamPlayer` happy path publishes both `LeagueTeamRosterChangedEvent` (added+removed) and `LeaguePlayerSwappedEvent`, and the returned `SwapLeagueTeamPlayerResult` carries `removedEntry.removedAt != null` + `addedEntry.removedAt == null`
      - `removePlayer` cascade: flips status AND soft-removes every active roster entry; one `LeagueTeamRosterChangedEvent` per team touched; exactly one `LeaguePlayerRemovedEvent`
      - `createOrReactivatePlayer` three paths: ACTIVE exists → returns existing, no event; REMOVED exists → flips to ACTIVE + event; not exists → inserts + event
      - `createOrReactivatePlayer` preserves existing `displayName` when passed null on reactivation
- **GraphQL controller tests** (`@GraphQlTest` extending `AbstractGraphQlTest`):
    - `LeagueTeamControllerGraphQlTest`: createLeagueTeam happy + SeasonNotFoundError; updateLeagueTeam StaleWriteError; setLeagueTeamCaptain CaptainNotRosteredError; deleteLeagueTeam HardDeleted vs Archived discrimination; copyTeamsFromPreviousSeason Planned + Applied + CrossLeaguePlayerError.
    - `LeagueTeamControllerCrossLeagueTest`: direct-instantiation coverage for the `League.teams(seasonId)` cross-league guard — tests that seasonId from another league returns an empty window without consulting the service, and that a missing season is treated identically.
    - `LeaguePlayerControllerGraphQlTest`: placeholder CRUD happy + `PlaceholderHasReferencesError` referenceCount int-boxing; `addLeaguePlayerToTeam` CrossLeaguePlayerError + ArchivedLeagueTeamError; `removeLeaguePlayerFromTeam` ArchivedLeagueTeamError; `swapLeagueTeamPlayer` happy; `removeLeaguePlayer` happy; `updateLeaguePlaceholderPlayer` happy.
- **Integration tests** (`LeagueCompetitionIntegrationTest`): (a) copyTeamsFromPreviousSeason dryRun doesn't persist — followup raw-SQL count asserts 0 teams in target; (b) accept invitation → LeaguePlayer auto-created with populated displayName (facade takeover validated); (c) re-invite after removeLeaguePlayer flips SAME row back to ACTIVE (firstPlayerId == secondPlayerId); (d) `League.teams(seasonId)` cross-league guard returns empty via end-to-end GraphQL query.
- **Progress doc finalized** (this document). PR description draft to follow in the PR body.

---

## Key design decisions to lock in (from requirements §3.6–§3.8, §4.7)

- **Teams are season-scoped.** Cross-season continuity is an explicit copy operation only.
- **`captainUserId` is display-only.** No Cerbos derived role; auth stays `league_admin`-gated.
- **Delete vs. archive for LeagueTeam:** hard delete iff `countBySourceTeamId(teamId) == 0`; else set `archivedAt`. Service decides transparently (no caller flag).
- **LeaguePlayer delete guard:** blocks if any non-removed `LeagueTeamRoster` references the placeholder. Real users (non-null `userId`) use `removeLeaguePlayer` path instead — placeholders use `deleteLeaguePlaceholderPlayer`.
- **Cross-league protection:** `team.season.leagueId == player.leagueId` enforced in `addLeaguePlayerToTeam`. `CrossLeaguePlayerError` returned as union branch.
- **`copyTeamsFromPreviousSeason`:** `dryRun=true` returns `PlannedCopyResponse` (preview DTO, no writes); `dryRun=false` inserts new `LeagueTeam` rows + roster entries pointing at the **same** `LeaguePlayer.id` (players are league-scoped, not season-scoped), and optionally carries captain per `carryCaptains`.
- **`LeaguePlayerFacade` takeover:** impl in `LeaguePlayerServiceImpl` or a dedicated `@Component` bean — same pattern PR 5 used for `LeagueMembershipFacade`. PR 4's no-op default is replaced at wire-up.

---

## Open questions / risks (resolve before or during implementation)

- **`Season.teams` and `League.players` stubs from PR 5?** PR 5 shipped `Season.games` as an empty-Window stub but did not declare `Season.teams` or `League.teams(seasonId)` in any schema. Need to add these in step 6 (new queries, not replacements). Confirm no PR-5 controller is already resolving them.
- **`LeagueTeam.roster` shape:** return `Window<LeagueTeamRoster>` or flatten to `Window<LeaguePlayer>` with the roster entry as a field? Requirements don't say. Default: `LeagueTeamRoster` edge with `player: LeaguePlayer!` resolved via batch mapping — preserves `addedAt` / `removedAt` context.
- **Captain validation predicate:** `setLeagueTeamCaptain` requires the user to be rostered as a non-removed **real-user** `LeaguePlayer` (i.e. `userId IS NOT NULL`). Enforce via `LeagueTeamRosterRepository.existsByTeamIdAndPlayer_UserIdAndRemovedAtIsNull(teamId, captainUserId)` — the join on `player.userId = :captainUserId` implicitly filters placeholders (NULL never matches). Add a one-line test asserting the captain's `player.leagueId == team.season.leagueId` in case a player ever moves leagues.
- **`swapLeagueTeamPlayer` concurrency:** two writes against `league_team_roster` with a partial unique index on `(team_id, player_id) WHERE removed_at IS NULL`. If a concurrent tx interleaves between the soft-remove and the insert, the unique index trips. Resolve by either (a) `SELECT ... FOR UPDATE` on the `LeagueTeam` row at method entry, or (b) ordering writes as soft-remove-first then insert. Pick one deliberately — don't leave it to chance.
- **`copyTeamsFromPreviousSeason` transactional scope:** requirements say "one transaction". For large leagues (>50 teams with deep rosters), may need chunked inserts or explicit `flush` hints. Decide after a first straightforward impl — benchmark before optimizing.
- **Cross-module change to `core.TeamInstanceRepository`:** adds one derived method. Per CLAUDE.md repository rule: prefer derived methods over `@Query`. Add `long countBySourceTeamId(Long sourceTeamId)`. Partial index landed with step 3 to back this.
- **Modulith `allowedDependencies`:** PR 5 added `core :: controller.dto` to `league/package-info.java`. PR 6 touches `core :: repository` (calls `TeamInstanceRepository.countBySourceTeamId`). Add `core :: repository` to `allowedDependencies`. `core/repository/package-info.java` already carries `@NamedInterface` — no change needed there.
- **`InvitationServiceImpl` wiring already exists (PR 4):** the facade is already injected into `InvitationServiceImpl` and the accept flow logs-and-skips on PR 4's no-op default. The integration test in step 11 ("accept-invitation → `LeaguePlayer` auto-created") only starts passing once the real bean from step 5 is registered **and** its facade override method actually calls `createOrReactivatePlayer`. Watch for `long leagueId, long userId` (primitive) in the facade signature vs. `Long` in the typed service method — override must bridge boxing.

---

## Out of scope (confirmed by impl-plan §PR 6)

- **Schedule / Forfeit / GameResult / Standings:** PR 7.
- **`TeamInstance.sourceTeamId` stamping on game creation:** PR 7 wires this into `GameService.createGame` via a contributor pattern similar to PR 5's `GameContextLeagueContributor`.
- **`Game.group` batch resolver** (Gap 11 completion): PR 8 (needs `Group` type).

---

## Post-review follow-ups surfaced during PR-6 reviews (not fixed in this PR)

Flag in PR description. All are non-blocking but worth the next round.

**Resolved in this PR (moved from follow-ups):**
- ~~Cross-league `seasonId` leak in `League.teams(seasonId)`~~ → fixed in step 14 above.
- ~~Archived team accepts new roster entries via `addPlayerToTeam` / `swapTeamPlayer` / `removePlayerFromTeam`~~ → fixed in step 15 above with the new `ArchivedLeagueTeamException` + `ArchivedLeagueTeamError` union branch.

**Still open:**

- **`LeagueTeamServiceImpl` / `LeaguePlayerServiceImpl` throw raw `AccessDeniedException` on Cerbos denial.** PR 5's `SeasonServiceImpl` fix wraps and rethrows as `InsufficientLeagueRoleException` so the controller can populate `InsufficientLeagueRoleError.leagueId: ID!`. PR 6's controllers currently catch the typed exception (`InsufficientLeagueRoleException`) but the services don't yet throw it — today the raw `AccessDeniedException` propagates to Spring's `@PreAuthorize` fallback handler and surfaces as a generic GraphQL error. Fix: mirror the `assertLeagueAllowed(...)` wrapper pattern from `SeasonServiceImpl` in both PR-6 impls.
- **`Season.teams(first, after)` ignores season-leagueId → league-visibility guard.** PR 5's Gap 14 filter (`LeagueServiceImpl.isVisibleTo`) only runs on `league(idOrSlug)`. `Season.teams` is reachable via `league { seasons { teams } }` on an UNLISTED league to an anonymous caller, same leak shape as the `Organization.leagues` issue flagged in PR 5's follow-ups. (Note: the critical-#1 fix in this PR covers `League.teams(seasonId)` specifically, but `Season.teams` without the league-pivot intermediate still isn't visibility-gated.) Fix in a dedicated visibility pass across all League-children schema mappings (teams, seasons, players, rosters).
- **`LeagueTeam.roster` field resolver bypasses Cerbos** — same family of visibility gap; raised by code review as more sensitive than `Season.teams` because it reveals individual player identities. Fix alongside the above visibility pass.
- **`LEAGUE_TEAM_RESOURCE_KIND = "league_team"` duplicated** in both `LeagueTeamServiceImpl` and `LeaguePlayerServiceImpl` — a typo in either would silently send the wrong kind to Cerbos. Extract to a single constant class (e.g., `league/competition/service/ResourceKinds.java`) when touched next.
- **`copyTeamsFromPreviousSeason` is O(teams × roster_size) queries.** For the expected scale (~50 teams × 15 players) this is 50+ queries. Acceptable for v1 per the pr-06 progress doc's "benchmark before optimizing" stance, but the single-page import path is a natural future optimization — batch-load source rosters in one `IN (...)` query.
- **`createOrReactivatePlayer` passes `userId` as the `addedById` in `LeaguePlayerAddedEvent`** — intentional (system-role auto-add flow has no admin principal), but the event reader has to know this convention. If PR 11 notifications fan out on this event, document the semantics so "you were added to the league" templates don't attribute the add to the user themselves.
- **`swapLeagueTeamPlayer(from=to)` currently throws raw `IllegalArgumentException`.** Controller catches nothing and Spring surfaces a generic GraphQL error. Consider promoting to a typed `SameFromToPlayerError` in the `SwapLeagueTeamPlayerResult` union if clients need to distinguish it from other 4xx shapes.
- **`deleteLeaguePlaceholderPlayer` + `updatePlaceholder` throw `IllegalArgumentException`** when targeting a real-user player. Same consideration — consider a `NotAPlaceholderError` union branch if the GraphQL API exposes a single mutation path from the UI.
- **Pre-existing cross-PR drift:** `LeagueServiceImpl.attrsFor` emits Cerbos attr key `"visibility"`; PR-5 `SeasonServiceImpl` + PR-6 impls use `"leagueVisibility"`. The Cerbos policy files read both variants. Unify the attr name across services (PR 5 + PR 6) in a follow-up cleanup.

---

## Test plan reference

From impl-plan §PR 6 acceptance criteria:

- Integration test: invitation-accept → `LeaguePlayer` created → re-invite after `REMOVED` reactivates the same row (no duplicate).
- Integration test: `copyTeamsFromPreviousSeason` with 10 teams in one transaction; `dryRun=true` returns preview without persistence.
- GraphQL test: captain assignment to non-rostered user returns typed error in union.

---

## Related PRs

- **PR 1** shipped the entities (`LeagueTeam`, `LeagueTeamRoster`, `LeaguePlayer`) and columns (`team_instance.source_team_id`).
- **PR 4** shipped `LeaguePlayerFacade` interface with no-op default that logs a warning during invitation-accept.
- **PR 5** shipped Organization / League / Season services + Cerbos + GraphQL. Established the converter/DTO/error-union patterns this PR mirrors.
- **PR 7** consumes `LeagueTeam` (for `TeamInstance.sourceTeamId` stamping) and `GameResult` flows.
