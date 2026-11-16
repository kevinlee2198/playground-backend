# 0107 Backend A2b-1 + Client W-A2b-1: An Archived League's Competition Can't Be Changed — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Once a league is archived, nothing about its competition can be changed.
- Results can't be reported, confirmed, disputed or voided. Games can't be scheduled, rescheduled or forfeited.
- Seasons, teams, rosters and players can't be created or edited.
- Reporting an issue with a game still works. Members can still leave, and admins can still remove members.
- The game page stops offering the buttons for those actions on an archived league's games.
- An archived league's season no longer completes itself later and notifies every member.
- An archived group's placeholder players can't be created or edited either.
- Nothing new happens at the moment of archive (that is A2b-2). W-A2b-1 syncs the schema.

**Architecture:**
- One gate class. A2a's `OwnerJoinGate` is first renamed `OwnerArchiveGate` with no behaviour change (Task 0). It then gains a "lock and remember" method for game-targeted writes (D2). It share-locks the owner row through the existing `lockArchivedForShare` and decides from the locked row.
- League-scoped writes (seasons, teams, players, `createScheduledGame`, refresh) and the group player writes call `requireNotArchived` after authorization and before their first write, as A2a's joins do.
- Game-targeted writes (the five result writes, reschedule, forfeit) take the league lock **before** the game lock. The order is an unlocked scalar read of `game.league_id`, then the share lock, then `findWithLockById` as today, then a check that the locked game still belongs to the locked league. They remember the answer and raise it after the role check (D3, D4). One lock order everywhere: **league → game → game_result → team_instance**.
- Every refusal is the existing `LeagueArchivedError` (group players: `GroupArchivedError`); 27 unions gain a member (D5).
- Each task that introduces a lock also brings its race tests, which run RED first through the real services (D3).

**Tech Stack:** Java 25, Spring Boot 4.1.1, Spring GraphQL, Spring Modulith 2.0.3, Spring Data JPA / Hibernate 7, PostgreSQL 18, Cerbos 0.50, JUnit 5 + Mockito + AssertJ. Client: Next.js 16, Vitest, Playwright.

**Spec and sources:**
- `a2-product-recommendations.md` decision 4 ("After archive") and "Other things noticed"; the product owner's calls of 2026-11-14 (recorded in `.superpowers/sdd/plan-A2b1/progress.md`).
- The controller's rulings R1–R9 in `.superpowers/sdd/plan-A2b1/planner-brief.md`; code map `.superpowers/sdd/plan-A2b1/inventory.md` (a guide only: every line this plan relies on is re-verified below).
- Patterns: plan-A2a D2/D4 (share-locked gate, answer order, race harness), plan-A1 D2/D3 (archived beats stale and no-op).
- Folded reviews: `a2b1-plan-db-review.md` (DB-*) and `a2b1-plan-design-review.md` (DS-*), ruled in `.superpowers/sdd/plan-A2b1/review-rulings.md` (binding where it and a review differ); see "Rulings on review findings".
- Line numbers: backend `ba2b95a2`, client `96b3870`. If a range has moved, locate the code by name.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, `W:` = client repo root.

## Global Constraints

- **Branches.** Backend: worktree `/home/kevinlee/workspace/playground/playground-backend-a2b1`, branch `feature/0107-a2b1-competition-freeze` from `main` @ `ba2b95a2`. Client: `0107-archived-write-freeze/w-a2b1` from `main` @ `96b3870`.
- **Logs** go under `.superpowers/sdd/plan-A2b1/`. Any implementer-rules file the controller issues for this plan binds every backend task.
- **TDD.** Write the failing test first and watch it fail; the report states the RED result. A test that passes on `main` is a *guard*, and its run is recorded. Task 0 is a pure rename with no new test: the suite passes before and after. **RED compiles only with the constructor change:** every service test builds its service with `new …ServiceImpl(…)`, so in RED the production constructor already gains the (still unused) `OwnerArchiveGate` parameter (DS-M6).
- **Editing.** Use Edit/Write for source; no `sed -i`, heredocs, scripts or redirection into source. Never `git stash`.
- **Logging.** No new log line. The archived answer is not logged. Denials stay logged where `assertAllowed`/`requireReadable` decide them.
- **No migration, no Cerbos edit, no new notification (D8).** `git diff main -- cerbos/policies src/main/resources/db` stays empty, no `NotificationTemplate` constant is added, and the PR says **"No DB change"**.
- **Module edges unchanged.** Main changes are in `J:league/`, `G:`, and one read-only finder in `J:core/repository/GameRepository.java` (league already depends on `core :: repository`). `J:league/package-info.java` and `J:core/package-info.java` are untouched.
- **Locks.** No new lock statement: every lock goes through the existing `LeagueRepository.lockArchivedForShare` / `GroupRepository.lockArchivedForShare` (`for share`, `MANDATORY`). The lock strength stays exactly A2a's `FOR SHARE`, since one archive `saveAndFlush` must exclude joins and competition writes alike. The only new query is the unlocked scalar `GameRepository.findLeagueIdById`. No new `@Lock`, `FOR UPDATE`, `isolation =`, `@Modifying` or native write. `OwnerArchiveGate` carries no `@Transactional`: the repository's `MANDATORY` makes a call outside a transaction fail loudly.
- **The gate is on mutation entry points only** (R2). Never in `LeagueGameReadGate` (it runs after the game lock), `LeaguePlayerFacade.createOrReactivate`, `LeagueMembershipServiceImpl.clearCaptaincy`, or any other shared helper.
- **Git.** Stage explicit paths; never `.claudedoc/`. One commit per task: `git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"` (use the attribution line the session gives, if it differs). PR bodies never link `.claudedoc` and end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. "Deployed" means merged to `main` and pulled.
- **Backend `CLAUDE.md`.** `@Autowired` constructors; no wildcard imports or inline FQNs. Unit tests use `MockitoAnnotations.openMocks(this)`, `@Nested` and AssertJ. Controller tests extend `AbstractGraphQlTest`. Integration tests extend `AbstractIntegrationTest` with real Cerbos. `@Query` only where a derived query cannot express it (the scalar finder; precedent `GameSeriesRepository.findGroupIdById`).
- **Client.** Vitest and the existing helpers only. Capture test output to a file. Run bare `npx playwright test` once before ready.
- **Merge order: not lockstep.** A2b-1 merges, `../playground-backend` is pulled to `main`, then W-A2b-1 runs.

## Decisions

**D1: What is refused, and what stays open (R1, R2, R7).**
- **Refused on an archived league** with `LeagueArchivedError`: the 26 mutations in the table below (results 5, schedule 5 counting the batch, seasons 4, teams 5, players 7). **Refused on an archived group** with `GroupArchivedError`: the 4 group placeholder-player mutations.
- **Open:** `reportGameIssue` (PO), `leaveLeague` and `removeLeagueMember` (PM decision 2), every read, `archiveLeague` itself (idempotent), and the invite/link joins' internal `LeaguePlayerFacade.createOrReactivate` (already refused upstream by A2a's gate).
- **Exits are untouched by construction (F5).** Leave and remove write the membership row and clear captaincies through `LeagueMembershipServiceImpl.clearCaptaincy`, which calls `leagueTeamRepository.saveAll` directly, not `LeagueTeamService.setCaptain`. Neither touches `league_player`. So guarding the mutation entry points cannot reach them. Task 5 pins both on an archived league.
- **`copyTeamsFromPreviousSeason` with `dryRun: true` is refused too.** It previews a copy that can no longer be applied, and the gate sits before the dry-run branch.
- **Cost if wrong:** one union member, one catch and one gate call per mutation to remove.

**D2: One gate, `OwnerArchiveGate`: `OwnerJoinGate` renamed first, then extended (DS-I2).**
- **Why one class.** `OwnerJoinGate.requireNotArchived(OwnerType.LEAGUE, id)` already makes the league decision: the same repository call, a missing row passes, the same exception. A second class with the same operation is how the next writer picks the wrong one or adds a third. A2b-3's core SPI (Later 2) also needs one league-module home that can answer for league **and** group games.
- **Task 0: pure rename.** Rename `OwnerJoinGate` → `OwnerArchiveGate` (same package `J:league/shared/security`), the field `ownerJoinGate` → `ownerArchiveGate`, and `OwnerJoinGateTest` → `OwnerArchiveGateTest`. That is 14 files: 6 main and 8 test (F19), plus comments that name the class. The class Javadoc's first sentence becomes `Refuses joins and competition writes on an archived League or Group.` Nothing else changes. It is its own commit, so the locking PR's reviewers read a rename diff apart from the behaviour.
- **No duplicated locking SQL.** The SQL stays in `LeagueRepository` / `GroupRepository.lockArchivedForShare`; the gate gains no new repository call for the lock.
- **Shape after Task 1** (`J:league/shared/security/OwnerArchiveGate.java`; constructor `(LeagueRepository, GroupRepository, GameRepository)`):
  - `Set<Long> archivedIds(OwnerType, Collection<Long>)`: unchanged.
  - `boolean lockArchived(OwnerType ownerType, Long ownerId)` (new): share-locks the row until commit. It returns true when ARCHIVED and false when ACTIVE or missing. `requireNotArchived` now delegates to it.
  - `void requireNotArchived(OwnerType, Long)`: unchanged behaviour.
  - `GameLeagueLock lockLeagueOfGame(Long gameId)` (new): `gameRepository.findLeagueIdById(gameId)`. Empty → `GameLeagueLock.NONE` and **no lock**. Otherwise `new GameLeagueLock(leagueId, lockArchived(OwnerType.LEAGUE, leagueId))`.
  - `public record GameLeagueLock(Long leagueId, boolean archived)` (nested): `static final GameLeagueLock NONE = new GameLeagueLock(null, false)`. `void requireLockedFor(Game game)` throws `IllegalStateException("Game " + game.getId() + " is not in the league locked for it")` unless `Objects.equals(game.getLeagueId(), leagueId)` (DB-M1).
- **Every call site** passes the owner type: `ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId())`, `(OwnerType.GROUP, group.getId())`.
- **Cost if wrong:** one rename commit to revert, and the two new methods to move.

**D3: Lock order league → game → game_result → team_instance, and why it is safe (R3).**
- **Why a lock at all.** None of these writes touches the `league` row. Child inserts take only `FOR KEY SHARE` on it (FK), which does not conflict with the archive's `FOR NO KEY UPDATE`; versioned children (`Season`, `LeagueTeam`) version-check their own row, not the league's. So A1's "checked, not locked" leaves an open window for every one of them, including `createScheduledGame`'s existing unlocked check (F4).
- **Game-targeted writes.** The steps run in this order:
  1. `GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId)`: a scalar JPQL read of `league_id`, then the league share lock.
  2. `Game locked = gameRepository.findWithLockById(gameId).orElseThrow(...)`, exactly as today, then `leagueLock.requireLockedFor(locked)`.
  3. The read gate, the league load and the role check.
  4. `if (leagueLock.archived()) throw new LeagueArchivedException(league.getId())`.
  5. The state checks, the `game_result` lock and the writes.
- **Why the pre-read is scalar, not the entity.** The services rely on `findWithLockById` being the first load of the `Game` in the persistence context: `GameResultServiceImpl.java:130` says "the gate's read then returns this same managed instance". A locked query that finds an already-managed entity returns that instance without refreshing it, so an unlocked `findById` first would let every later check run on pre-lock state. `GameSeriesRepository.findGroupIdById` (`:39-45`) is the precedent for exactly this pre-lock scalar read.
- **`game.league_id` never changes after insert (F1)**, so the league locked in step 1 is the game's league in steps 2–5. `requireLockedFor` makes that explicit instead of assumed (DB-M1). It cannot fire under F1, so a failure means F1 was broken: a loud `IllegalStateException`, a top-level error, and the transaction rolls back with nothing written. It is never a decision on the wrong league. `updatable = false` is the declarative half (Later).
- **Interleavings** (W = a competition write, A = archive; READ COMMITTED):
  1. **A flushes first.** W's `for share` waits for A's commit, reads ARCHIVED, and W answers archived after its role check. While it waits W holds **no game lock**, so A2b-2's archive (league, then games) cannot deadlock with it. The probe tests in Tasks 1–3 pin this.
  2. **W first.** A's `saveAndFlush` waits for W's commit; W's change lands while the league is ACTIVE; then A archives.
  3. **Two Ws on one league** never wait for each other at the league (share/share); they still serialize on the game row as today.
  4. **W2 arrives while A is queued behind W1:** W2 passes the queued updater (A2a D4 interleaving 4). Unfair, not unsafe. See O-A2b1-1 for who can now do this.
- **No cycle exists** (DB review, "Checked, fine" 1). After this change no path takes a game lock and then a league lock: core paths take no league lock, and every league path takes the league first. Paths holding the league lock exclusively (archive, `updateLeague`) take no game lock in A2b-1. Existing race tests that hold a raw game row (`GameLockConcurrencyIntegrationTest`) are expected to be unchanged: the new share lock never conflicts with a raw game-row holder (DB-M5).
- **`GameRepository`'s Javadoc** (DB-M4). Line `:37` becomes `Lock order: league (share, league-side writes) → game → game_result → team_instance.` The known-exceptions sentence at `:29-32` stays and gains two items: `deleteSeason: league → season → games (FK action)` and `refreshTeamInstanceFromTeam: league → team_instance, without the game lock`.
- **Race tests prove the wait site, in both orders, through the real services, in the task that introduces each lock** (DS-I3). The archive-in-flight rows block on `for share` (`awaitWaiterOn`). The write-in-flight rows make the archive block on `update league set`. The probe rows prove that a game-targeted waiter blocked at the league holds no game lock: `awaitWaiterOn` alone matches the same statement in either order, so the probe is required (DB review 8). Every race test runs RED first: on `main` the waiter never blocks and `awaitWaiterOn` fails. The harness lives in a shared `ArchiveRaceSupport` (Task 1).
- **Rejected.** Locking the league inside `LeagueGameReadGate`: it runs after the game lock. One combined `... join game ... for share of l` statement: new locking SQL. `FOR UPDATE` on the league: competition writes would serialize. An advisory lock: two mechanisms for one invariant, with no status read under the lock. Locking games before the league in A2b-2's archive: it would invert A2a's owner-first order.
- **Cost if wrong:** a deadlock with A2b-2's archive. The probe tests' stop gates catch it.

**D4: Order of answers (R4): not found → role → archived → state.**
- An authorized caller on an archived league gets the archived answer whatever the game's or entity's state: archived precedes "not reportable", "already confirmed", "not reported", stale version, invalid status transition, the team's own `ArchivedLeagueTeamError`, "captain not rostered", "has references", and every idempotent no-op (A1 D2, D3).
- **The archived answer precedes the dispute rate limiter**, so a refused dispute burns no quota (A2a D2 order).
- **Who is authorized is Cerbos's, not the label's (F18).** `report` is granted to `league_member` as well as `league_admin` and `team_captain_for_game`. `league_member` means any role on the league, or org admin. The `CAPTAIN_OR_ADMIN` string at `GameResultServiceImpl.java:74` is only the `requiredRole` put on the error. So a plain member is authorized to report and learns of the archive through report. That matches A1/A2a, because the member is authorized for the action, and a member can already read `League.status`. `confirm` and `dispute` are captain or admin only, `void` is admin only, and every league-scoped write is admin only (`league_admin`, which includes org admins).
- **Unchanged (O-A2b1-2):** input checks that run before authorization today stay first: `createScheduledGame`'s home ≠ away (`:139-141`), `createSeason`'s date range (`:96`), `refreshTeamInstanceFromTeam`'s "no source team / not a league game" (`:302-309`), `swapTeamPlayer`'s self-swap (`:216-218`). This matches A1's `createLeague` precedent.
- **Kept:** `LeagueScheduleServiceImplTest.createScheduledGame_archived_nonAdmin_throwsInsufficientRole_notArchived`.
- **Cost if wrong:** moving one `if` per method.

**D5: Wire answers and SDL.**
- **Unions:** each union in the table gains `| LeagueArchivedError` (group: `| GroupArchivedError`), placed after the not-found member. `CreateScheduledGameResult` and `CreateSeasonResult` already have it.
- **Catches:** `catch (LeagueArchivedException e) { return new LeagueArchivedError(e.getMessage(), e.getLeagueId()); }`; group: `new GroupArchivedError(e.getMessage(), e.getGroupId())`. Use the exception's id, never an input id: most inputs carry a game, season, team or player id. The caller passed the league's role check, as `InsufficientLeagueRoleError.leagueId` already assumes (A2a resend precedent). `createScheduledGame`'s existing mapping is unchanged.
- **Docs.** Each changed mutation's description gains `Returns LeagueArchivedError once the League is archived.` (`GroupArchivedError` / Group for the four group mutations), and a description is added where none exists. `archiveLeague` (Task 6) appends (DS-M1): `Afterwards league competition writes return LeagueArchivedError: result reports, confirmations, disputes and voids, scheduling, rescheduling, forfeits, team-instance refreshes, and every season, team and player write. Game-level edits (scores, updateGame, deleteGame, start/end, finalize/unfinalize, cancel, rosters) are not yet refused. reportGameIssue, leaveLeague and removeLeagueMember stay open.` `archiveGroup` (Task 8) appends: `Group placeholder-player writes then return GroupArchivedError.` The `GameViewerCan` flags get D6's sentence.
- **Cost if wrong:** a union member and a catch per mutation.

**D6: The league `GameViewerCan` flags are all false on an archived league's game (R5).** In `computeLeagueGameCapabilities`, an archived league is treated like an unreadable one in the filter at `GameResultServiceImpl.java:503-510`: its games get `LeagueGameCapabilities.NONE`, and no Cerbos request is built for them. The status comes from the unlocked `findAllById` at `:500`: display only, and the mutation decides under the lock. Each of the six flag docs gains `False once the League is archived.`, and the `# League module's contribution` comment (`G:league/game-result.graphqls:38`) becomes `All false when Game.league is null for the viewer or the League is archived.` **Cost if wrong:** one condition.

**D7: `SeasonAutoTransitionJob` skips archived leagues (R6).** `findSeasonIdsDueForCompletion` drops seasons whose league is ARCHIVED (unlocked, in its existing league loop at `SeasonServiceImpl.java:176-186`), so archived leagues cost no hourly transaction. `autoCompleteSeason` decides under the lock: after loading the league (`:204`), `if (ownerArchiveGate.lockArchived(OwnerType.LEAGUE, league.getId())) return false;`, before the end-date check. `findSeasonIdsDueForCompletion` is `readOnly` and correctly takes no lock (`FOR SHARE` would fail there). An archive that commits between the two reads is therefore still seen. The season is left as it is (PO-A2b1-9). **Cost if wrong:** two conditions.

**D8: No V1, Cerbos or notification change.** No Cerbos policy reads a league's status (F13), and the decision is the service's. No column is needed: the freeze reads `league.status` under the existing share lock. No notification is sent by any refused path. **Cost if wrong:** none; nothing was found that would need one.

**D9: W-A2b-1 is a schema sync only.** No client code calls any of the 30 mutations, and no component reads the six league `GameViewerCan` flags, which the client only selects (F14).

**Every mutation in scope** (union line numbers in `G:`; S = league `for share` via the gate; FNKU = `findWithLockById`; PW = `GameResultRepository.findWithLockById`):

| GraphQL field | Service method (`path:line`) | Union (`file:line`) | Archived member today? | Locks after this change, in order |
|---|---|---|---|---|
| `reportGameResult` | `GameResultServiceImpl.report` `:129` | `ReportGameResultResult` `league/game-result:293` | no | S → game FNKU → game_result PW |
| `reportGameResultWithScore` | `reportWithScore` `:147` | `ReportGameResultWithScoreResult` `:301` | no | S → game → game_result → team-score writes |
| `confirmGameResult` (incl. admin for a captain) | `confirm` `:238` | `ConfirmGameResultResult` `:311` | no | S → game → game_result → game (finalize) |
| `disputeGameResult` | `dispute` `:290` | `DisputeGameResultResult` `:321` | no | S → game → game_result (delete) |
| `voidGameResult` | `voidResult` `:342` | `VoidGameResultResult` `:330` | no | S → game → game_result (delete) → game (unfinalize) |
| `createScheduledGame` | `LeagueScheduleServiceImpl.createScheduledGame` `:138` (`REQUIRES_NEW`) | `CreateScheduledGameResult` `league/schedule:143` | **yes**, unlocked check `:147-149` → gate | S → game insert → team_instance inserts |
| `createScheduledGames` | `createScheduledGames` `:201` (per row) | per-row `CreateScheduledGameResult` | yes, per row | per row, as above |
| `rescheduleGame` | `rescheduleGame` `:222` | `RescheduleGameResult` `:157` | no | S → game FNKU |
| `forfeitGame` | `forfeitGame` `:246` | `ForfeitGameResult` `:164` | no | S → game → game_result PW |
| `refreshTeamInstanceFromTeam` | `refreshTeamInstanceFromTeam` `:298` | `RefreshTeamInstanceResult` `:172` | no | S → team_instance (+ roster rows) at flush |
| `createSeason` | `SeasonServiceImpl.createSeason` `:94` | `CreateSeasonResult` `league/season:178` | declared, never produced | S → season insert |
| `updateSeason` | `updateSeason` `:113` | `UpdateSeasonResult` `:185` | no | S → season (versioned, at commit) |
| `setSeasonStatus` | `setSeasonStatus` `:144` | `SetSeasonStatusResult` `:193` | no | S → season |
| `deleteSeason` | `deleteSeason` `:223` | `DeleteSeasonResult` `:199` | no | S → season delete → `game.season_id` SET NULL |
| `createLeagueTeam` | `LeagueTeamServiceImpl.createTeam` `:93` | `CreateLeagueTeamResult` `league/league-team:172` | no | S → league_team insert |
| `updateLeagueTeam` | `updateTeam` `:112` | `UpdateLeagueTeamResult` `:177` | no | S → league_team |
| `setLeagueTeamCaptain` | `setCaptain` `:138` | `SetLeagueTeamCaptainResult` `:183` | no | S → league_team |
| `deleteLeagueTeam` | `deleteTeam` `:163` | `DeleteLeagueTeamResult` `:189` | no | S → league_team (delete or `archivedAt`) |
| `copyTeamsFromPreviousSeason` | `copyTeamsFromPreviousSeason` `:190` | `CopyTeamsFromPreviousSeasonResult` `:195` | no | S → league_team, roster inserts |
| `createLeaguePlaceholderPlayer` | `LeaguePlayerServiceImpl.createPlaceholder` `:89` | `CreateLeaguePlaceholderPlayerResult` `league/league-player:115` | no | S → league_player insert |
| `updateLeaguePlaceholderPlayer` | `updatePlaceholder` `:108` | `UpdateLeaguePlaceholderPlayerResult` `:120` | no | S → league_player |
| `deleteLeaguePlaceholderPlayer` | `deletePlaceholder` `:130` | `DeleteLeaguePlaceholderPlayerResult` `:125` | no | S → league_player delete |
| `addLeaguePlayerToTeam` | `addPlayerToTeam` `:152` | `AddLeaguePlayerToTeamResult` `:131` | no (team's own `ArchivedLeagueTeamError` only) | S → roster insert |
| `removeLeaguePlayerFromTeam` | `removePlayerFromTeam` `:187` | `RemoveLeaguePlayerFromTeamResult` `:139` | no (same) | S → roster |
| `swapLeagueTeamPlayer` | `swapTeamPlayer` `:211` | `SwapLeagueTeamPlayerResult` `:145` | no (same) | S → roster |
| `removeLeaguePlayer` | `removePlayer` `:260` | `RemoveLeaguePlayerResult` `:153` | no | S → roster → league_player |
| `createGroupPlaceholderPlayer` | `GroupPlayerServiceImpl.createPlaceholderPlayer` `:53` | `CreateGroupPlaceholderPlayerResult` `group/group:349` | no `GroupArchivedError` | group S → group_player insert |
| `updateGroupPlaceholderPlayer` | `updatePlaceholderPlayer` `:71` | `UpdateGroupPlaceholderPlayerResult` `:354` | no | group S → group_player |
| `deleteGroupPlaceholderPlayer` | `deletePlaceholderPlayer` `:94` | `DeleteGroupPlaceholderPlayerResult` `:359` | no | group S → group_player delete |
| `removeGroupPlayer` | `removeGroupPlayer` `:112` | `RemoveGroupPlayerResult` `:364` | no | group S → group_player |
| (job) | `SeasonServiceImpl.autoCompleteSeason` `:199` | — | — | S → season |

Unions gaining a member: 23 league + 4 group = **27**.

**Who gets what on an archived league** (before → after; PUBLIC game; every row checked against the policies in F18):

| Path | Stranger, UNLISTED league | Stranger, PUBLIC league | Member (no role) | Captain of a team in the game | League or org admin |
|---|---|---|---|---|---|
| report / reportWithScore | `GameNotFoundError` → same | `InsufficientLeagueRoleError` → same | **success or state error → `LeagueArchivedError`** (members may report) | **same change** | **same change** |
| confirm / dispute | `GameNotFoundError` → same | role error → same | role error → same | **→ `LeagueArchivedError`** | **→ `LeagueArchivedError`** |
| void | `GameNotFoundError` → same | role error → same | role error → same | role error → same | **→ `LeagueArchivedError`** |
| reschedule, forfeit | `GameNotFoundError` → same | role error → same | role error → same | role error → same | **→ `LeagueArchivedError`** |
| refresh, schedule, seasons, teams, players | role error → same (no read step: Later) | role error → same | role error → same | role error → same | **→ `LeagueArchivedError`** (`createScheduledGame`: same answer, now locked) |
| `reportGameIssue`, leave, remove member | unchanged | unchanged | unchanged | unchanged | unchanged |
| league `GameViewerCan` flags | all false → same | all false → same | **`reportResult` may be true → all false** | **may be true → all false** | **may be true → all false** |

Only a caller already authorized for the action learns the league is archived, and every such caller can already read `League.status`.

**Client-visible changes (for the PR):**

| Change | Breaking? |
|---|---|
| The 26 league mutations above on an archived league → `LeagueArchivedError` for an authorized caller, plain members reporting a result included (before: succeeded or a state error) | **Yes** for a caller writing to archived leagues; no client calls them (F14) |
| The 4 group placeholder-player mutations on an archived group → `GroupArchivedError` | Same |
| The six league `GameViewerCan` flags are false on an archived league's games | No: the client selects but does not read them |
| An archived league's ACTIVE season no longer auto-completes (and no one is notified) | Behaviour |
| 27 union members, docs | No: additive |
| **Not changed yet:** score edits, `updateGame`, `deleteGame`, start/end, finalize/unfinalize, cancel and roster changes on an archived league's games (A2b-3) | — |

## Product-owner decisions

Defaults from the PM recommendations and the controller's rulings; the PR lists them for the product owner to override.

| # | Decision | Default (source) | What each answer costs | Where |
|---|---|---|---|---|
| PO-A2b1-1 | After archive: report, confirm or dispute a result, forfeit, reschedule and schedule are refused; seasons, teams, rosters and players can't be created or edited | **Refuse** (PM 4, accepted 2026-11-14) | 26 guarded mutations | D1, T1–T6 |
| PO-A2b1-2 | Voiding a confirmed result is refused too | **Refuse** (controller ruling, PO may override): it changes final standings | **Allow:** drop one gate call and union member. Until A2b-3 the game's owner can still unfinalize the game, which clears the confirmation: a void in effect (DS-M1) | T2 |
| PO-A2b1-3 | Deleting a season is refused | **Refuse** (ruling, PO may override): it removes every game of the season from the standings | **Allow:** same | T4 |
| PO-A2b1-4 | Renaming or deleting a team, and changing a captain, are refused | **Refuse** (ruling, PO may override): renames change the standings display; captains decide who may act | **Allow:** same, per mutation | T5 |
| PO-A2b1-5 | Refreshing a game's team line-up from the team is refused | **Refuse** (ruling, PO may override): it rewrites who played | **Allow:** same | T3 |
| PO-A2b1-6 | Reporting an issue with a game stays allowed | **Allow** (PM 4) | — | D1 |
| PO-A2b1-7 | Leaving, and an admin removing a member, keep working (and still clear that person's captaincies) | **Allow** (PM 2) | — | D1, T5 |
| PO-A2b1-8 | The game page stops offering result and schedule buttons on an archived league | **Hide** (ruling R5) | — | D6, T7 |
| PO-A2b1-9 | An archived league's active season stays "active"; it no longer completes itself and notifies everyone | **Leave as is**; whether archiving should complete it is an A2b-2 question (R6) | **Complete at archive:** an A2b-2 step and its notification choice | D7, T4 |
| PO-A2b1-10 | **NEW:** nobody can take anyone off an archived league's public player list, whether a member who left or a placeholder added without their consent | **Accept** until the operator takedown (Q1; PM §6) | **Allow removal (never adding):** one gate call and one union member fewer on `removeLeaguePlayer` and `deleteLeaguePlaceholderPlayer` | T6 |
| PO-A2b1-11 | An archived group's placeholder players can't be created, renamed, deleted or removed | **Refuse** (ruling R7; DS-M4) | **Allow:** drop Task 8 | T8 |

**Open questions for the product owner** (found while verifying; each has a default the plan already follows):
- **Q1. Taking someone off an archived league's player list** (DS-M2). A league's player list is public on a PUBLIC league. Leaving a league takes a person off its member list but not off its player list, on any league: today an admin removes the player by hand. Once the league is archived this plan refuses that removal, and refuses deleting a placeholder player too. So nobody can take anyone off the list: not a member who left, and not a placeholder (a real person the admin added without their consent) who asks to be removed. *Recommendation:* accept it until the operator takedown that PM §6 calls for. That leaves the PM's open §6 question (should an admin be able to remove a placeholder's name from an archived league for privacy?) where the PM left it, with the lean towards the operator path. If "leaving takes you off the player list" is wanted, decide it with A2c (exits), where it applies to every league.
- **Q2. Unfinished seasons after archive.** With the automatic completion stopped, a season that was running when its league was archived shows as active forever, and the league page keeps showing it as the current season (`League.currentSeason` is the newest ACTIVE season). *Recommendation:* in A2b-2, archiving completes active seasons quietly, with no separate "season completed" notification next to the one "league archived" notification. Until A2b-2 ships the label stays "active".
- **Q3. Who may report a result (observation, not a blocker).** Today any member of a league can report a game's result, not only the two teams' captains (F18). This plan does not change that. Is it intended? *Recommendation:* no change in A2b-1. If it should be captains and admins only, that is a policy change for its own PR.

## Verified facts (backend `ba2b95a2`, client `96b3870`)

| # | Claim | Evidence |
|---|---|---|
| F1 | **`game.league_id` is written only at insert.** The only entity writer is `GameServiceImpl.createGame` on a new `Game`. No `@Modifying` or native write touches `game`. The only DB-side change is `ON DELETE SET NULL`, and no path deletes a league. `Game` is `@DynamicUpdate`, so no UPDATE ever sends `league_id` unless the field changes. The column is not `updatable = false` | `J:core/service/impl/GameServiceImpl.java:366-374`; `J:core/domain/Game.java:33-37`; `grep -rn "setLeagueId("` (other hits are DTOs and other entities); `grep -rn "@Modifying"` (none on `Game`); `V1:1713`; `grep -rn "leagueRepository.delete"` → none; `J:core/domain/Game.java:81-82` |
| F2 | **The seven game-targeted writes lock the game first**, then run `LeagueGameReadGate` (league loaded unlocked). The gate has exactly these seven callers | `J:league/competition/service/impl/GameResultServiceImpl.java:131, 149, 240, 292, 344`; `LeagueScheduleServiceImpl.java:223, 248`; `LeagueGameReadGate.java:56-72` |
| F3 | **The share-lock primitive exists**: native, scalar, `MANDATORY`, missing row → empty. `OwnerJoinGate` (renamed `OwnerArchiveGate` in Task 0) wraps it for joins. A pre-lock scalar read has a precedent and a stated reason (no managed entity before the locked load) | `J:league/competition/repository/LeagueRepository.java:57-66`; `J:league/shared/security/OwnerJoinGate.java:15-69`; `J:league/casual/repository/GameSeriesRepository.java:39-45`; `GameResultServiceImpl.java:130` |
| F4 | **No league-side competition write locks the league row.** `createScheduledGame` checks `league.getStatus()` unlocked after `UPDATE`, in `REQUIRES_NEW`; FK inserts take `FOR KEY SHARE` only | `LeagueScheduleServiceImpl.java:136-149`; `J:core/repository/GameRepository.java:22-37` |
| F5 | **Exits.** `removeMember` and `leaveLeague` write the membership, run `clearCaptaincy` (direct `leagueTeamRepository.saveAll` + `LeagueTeamCaptainChangedEvent`) and publish `LeagueMembershipChangedEvent`; no `league_player` write. `LeaguePlayerFacade` is used only by the invitation and link joins. `GroupPlayerService` is used only by `GroupPlayerController` | `J:league/competition/service/impl/LeagueMembershipServiceImpl.java:150-186, 317-336`; `grep -rn "LeaguePlayerFacade\|GroupPlayerService"` |
| F6 | **Answer order today** (role check → first state check): report `:135-141` → `requireReportable` `:141`/`:402-416`; confirm `:244-249` → result lock `:254`; dispute `:296-301` → rate limit `:305` → result lock `:307`; void `:348-353` → `:355`; reschedule `:228` → `:230`; forfeit `:253` → result lock `:257` → FSM `:260-263`; refresh: input checks `:302-309` before role `:313`; `createSeason`: dates `:96` before role `:97` | `GameResultServiceImpl.java`, `LeagueScheduleServiceImpl.java`, `SeasonServiceImpl.java` |
| F7 | **Idempotent no-ops after the role check** that the gate must precede: `setSeasonStatus` same status `:150-152`; `setCaptain` same captain `:151-153`; `deleteTeam` already archived `:179`; `removePlayer` already REMOVED `:269-271`; `addPlayerToTeam` already rostered `:172-174`; `removeGroupPlayer` already REMOVED `:121` | the four services |
| F8 | **Union members** are as in the D-table: only `CreateScheduledGameResult` and `CreateSeasonResult` carry `LeagueArchivedError`; no group placeholder-player union carries `GroupArchivedError`. `ReportGameIssueResult` is `Response \| GameNotFound \| RateLimit` | `G:league/{game-result,schedule,season,league-team,league-player}.graphqls`, `G:group/group.graphqls:349-367`, `G:league/game-issue.graphqls` |
| F9 | **Wire plumbing.** Controllers return `Object` (`createScheduledGame`: a marker interface `LeagueArchivedError` already implements). `LeagueArchivedError(String message, Long leagueId)`, `GroupArchivedError(String message, Long groupId)`; `LeagueArchivedException.getLeagueId()`, `GroupArchivedException.getGroupId()`. **17** `new *ArchivedError` producers today. `createSeason`'s controller catches no archived exception | `J:league/competition/controller/dto/error/LeagueArchivedError.java`; `J:league/casual/controller/dto/error/GroupArchivedError.java`; `J:league/exception/LeagueArchivedException.java:12`; `SeasonController.java:93-106`; `grep -rn "new .*ArchivedError" src/main \| wc -l` |
| F10 | **Capability flags ignore league status.** Leagues loaded unlocked `:500`, filtered by readability `:503-510`, six flags `:562-586`. One consumer: `GameResultSchemaContributor.java:274` | `GameResultServiceImpl.java:479-589`; `G:league/game-result.graphqls:38-52` |
| F11 | **Season job.** One transaction per season; `findSeasonIdsDueForCompletion` loads leagues unlocked; `autoCompleteSeason` re-checks ACTIVE and end date; neither reads league status | `J:league/job/SeasonAutoTransitionJob.java:35-50`; `SeasonServiceImpl.java:165-214` |
| F12 | **No in-transaction listener** of these writes takes another lock: the only `@EventListener` is in `user`; league listeners are `@ApplicationModuleListener` (after commit) | `grep -rn "@EventListener\|@TransactionalEventListener" J:` |
| F13 | **Cerbos never reads league or group status**: `status` appears only as `game_status` in the stats policies and in comments | `grep -rni "archiv\|status" P:` |
| F14 | **Client.** No call to any of the 30 mutations in `W:src`, `W:__tests__` or `W:tests`. The six league flags are selected (`W:src/lib/graphql-fragments.ts:596-601`, typed in `W:src/lib/types/game.ts:293-298`, listed in `W:__tests__/lib/graphql-fragments.test.ts:44-45`) and read by no component | `grep -rnE "\.(reportResult\|confirmResult\|…\|forfeit)\b" W:src` → none |
| F15 | **Test seams.** `GameRowLockGate` (package-private, `final`): `holding(...)` `:122-125`, package-private game-row constructor `:71-81`, `hold()` fails after 5 s if it cannot lock `:131-159`, `awaitWaiterOn` `:174`, `close()` → `release()` waits up to 5 s for its holder `:204-241`. `ArchiveJoinRaceIntegrationTest`: owner-row constants `:54-61` (`LEAGUE_SHARE_LOCK = "from league where id = $1 for share"`, `LEAGUE_UPDATE = "update league set"`, group and organization pairs), `WAITER_SECONDS`/`NO_WAIT_SECONDS` `:64-67`, private helpers `waiterBehind` `:545-556` (hold → submit → `awaitWaiterOn` → release, no hook), `withoutWaiting`, `typename`, `principal`, `Caller` and `provisioned` `:583-727`. `provisioned` needs `AbstractIntegrationTest`'s instance methods. `LeagueTestFixtures.scheduleGame` always starts a game 3 days ahead (`:79-96`). `GroupTestFixtures` builders. `GameRepositoryTest` inserts league and series games with SQL. `createGame` has no past-start check | `T:integration/GameRowLockGate.java`; `T:integration/ArchiveJoinRaceIntegrationTest.java`; `T:integration/LeagueTestFixtures.java:19-266`; `T:integration/GroupTestFixtures.java:19-57`; `T:core/repository/GameRepositoryTest.java:39-58`; `GameServiceImpl.java:355-364` |
| F16 | **Tests.** One breaks on purpose: `LeagueScheduleServiceImplTest.leagueArchived_throwsLeagueArchived` (`:332`, stubs the entity's status). The gate is a mock in every service test, and `lockLeagueOfGame` returns a record: **Mockito's default is `null`**, so `GameResultServiceImplTest` and `LeagueScheduleServiceImplTest` must stub `ownerArchiveGate.lockLeagueOfGame(any())` → `new GameLeagueLock(LEAGUE_ID, false)` in `setUp`, or every existing game-targeted test NPEs. Six lock-order `InOrder` tests keep passing and are **extended** to verify the gate first: `GameResultServiceImplTest` `:272` (Report, `locksGameBeforeTheReadGate` `:265`), `:450` (ReportWithScore), `:662` (Confirm), `:973` (Dispute, `followsLockFirstReadGatePermissionRateLimitRowLockOrder`); `LeagueScheduleServiceImplTest` `:571` (`reschedule_locksGameThenReadsBeforeLeagueRoleCheck`, which already asserts `gameRepository.findById` is never called), `:648` (Forfeit). `GameResultServiceImplTest` has no void tests (void is covered by `GameResultDisputeVoidIntegrationTest`) | the two test files |
| F17 | **Name clash.** `LeaguePlayerServiceImpl` already has a private `requireNotArchived(LeagueTeam)` meaning the team's own `archivedAt`. Task 6 renames it `requireTeamNotArchived` (DS-M6) | `LeaguePlayerServiceImpl.java:346-350` |
| F18 | **Who Cerbos authorizes** (DS-I1 = DB-I2). `game_result`: `report` → `league_member`, `league_admin`, `team_captain_for_game`; `confirm` → `league_admin`, `team_captain_for_game`; `dispute` → `team_captain_for_game`, `league_admin`; `void` → `league_admin`. `league_member` = any role on the league **or** org admin; `league_admin` = league ADMIN or org admin; `team_captain_for_game` = captain of any team in the game (no league check). `league` `update` (reschedule, forfeit, refresh, schedule) → `league_admin`. `season`, `league_team`, `league_player` writes → `league_admin`; `group_player` writes → `group_admin`. `CAPTAIN_OR_ADMIN` is only the error's `requiredRole` label. A PUBLIC league's results are readable by anyone, so a stranger passes the read gate there and fails at the role check | `P:game_result.yaml:16-78`; `P:derived_roles_league.yaml:22-88`; `P:league.yaml` (update/archive); `P:season.yaml:43-50`; `P:league_team.yaml:44-51`; `P:league_player.yaml:43-50`; `P:group_player.yaml:27-34`; `GameResultServiceImpl.java:74, 140`; `T:integration/LeagueGameViewerCanIntegrationTest.java:189` (a member is made to fail only through a private game) |
| F19 | **Rename reach.** `OwnerJoinGate` / `ownerJoinGate` appear in 14 files. Main (6): `OwnerJoinGate`, `LeagueMembershipServiceImpl`, `GroupMembershipServiceImpl`, `InvitationServiceImpl`, `InviteLinkServiceImpl`, `InvitationFieldController`. Test (8): `OwnerJoinGateTest`, `LeagueMembershipServiceImplTest`, `GroupMembershipServiceImplTest`, `InvitationServiceImplTest`, `InviteLinkServiceImplTest`, `InvitationFieldControllerTest`, `ArchivedJoinPathsIntegrationTest`, `ArchiveJoinRaceIntegrationTest`. The gate may depend on `core :: repository` (`J:league/package-info.java` allows it) | `grep -rln "OwnerJoinGate\|ownerJoinGate" src` |

## Review Focus

1. **The game-targeted lock order.** The waiter must block on the league's `for share` while holding **no** game lock. `awaitWaiterOn` alone cannot show the second half. Three probe tests take the game row from a third transaction while the waiter is blocked: Task 1 `archiveInFlight_reportWithScore_waitsOnTheLeagueWithoutHoldingTheGame`, Task 2 `archiveInFlight_confirm_waitsOnTheLeagueWithoutHoldingTheGame`, Task 3 `archiveInFlight_forfeit_waitsOnTheLeagueWithoutHoldingTheGame`. Unit `InOrder` tests pin gate → `findWithLockById` → read gate in all seven methods.
2. **The pre-read is scalar and checked after the lock** (D3). `findLeagueIdById` is used, never `findById`, and `requireLockedFor` runs right after `findWithLockById`. Task 1 `OwnerArchiveGateTest.lockLeagueOfGame_readsTheLeagueIdOnly_neverLoadsTheGame`, `gameLeagueLock_requireLockedFor_otherLeague_throwsIllegalState`, and `GameResultServiceImplTest.Report.lockedGameInAnotherLeague_throwsIllegalState_nothingWritten`.
3. **Lock before authorization (O-A2b1-1).** It is accepted for A2b-1, and the pre-filter is decided in A2b-3. Is the corrected residual text accurate?
4. **Archived beats every state answer and no-op for an authorized caller, members reporting included, and nothing changes for anyone else.** Task 1: `report_member_archived_returnsLeagueArchivedError_noResultRow`, `report_archived_finalizedGame_admin_returnsLeagueArchivedError_notAlreadyConfirmed`, `report_stranger_publicLeague_sameAnswerForArchivedAndActive`. Task 2: `confirm_member_sameAnswerForArchivedAndActiveLeague`, `dispute_archived_captain_throwsLeagueArchived_rateLimiterNeverCalled`. Task 4: `setSeasonStatus_archived_sameStatus_throwsLeagueArchived_notNoOp`. Task 6: `addPlayerToTeam_archivedLeagueAndTeam_returnsLeagueArchivedError_notArchivedTeamError`.
5. **Exits stay open on an archived league** (R2): Task 5 `archivedLeague_captainLeaves_succeeds_andCaptaincyIsCleared`, `archivedLeague_adminRemovesMember_succeeds`; Task 6 `createOrReactivatePlayer_takesNoArchiveLock`.

## Rulings on review findings

The controller's rulings (`.superpowers/sdd/plan-A2b1/review-rulings.md`) on `a2b1-plan-db-review.md` (DB-*) and `a2b1-plan-design-review.md` (DS-*):
- **DS-I1 = DB-I2 (any member may report):** accepted. The who-gets-what table now has two stranger columns and corrected member cells, plus a flags row. D4 gains the authorization line, and F18 records the policy. Every row was re-checked against the policies; the others held. In Task 1, `report_member_sameAnswerForArchivedAndActiveLeague` is replaced by `report_member_archived_returnsLeagueArchivedError_noResultRow` plus its ACTIVE guard, and `report_stranger_publicLeague_sameAnswerForArchivedAndActive` is added. Task 2 adds `confirm_member_sameAnswerForArchivedAndActiveLeague` (confirm excludes `league_member`; so does dispute). Task 7 adds `archivedLeague_member_reportFalse`. Q3 asks the PO whether any member reporting is intended.
- **DS-I2 (two gates):** accepted as recommended. Task 0 renames `OwnerJoinGate` → `OwnerArchiveGate`; Task 1 adds `lockArchived` and `lockLeagueOfGame`. There is no `LeagueArchiveGate`, and group player writes use the same class (D2).
- **DS-I3 (race tests last, never RED):** accepted. Each race row moved into the task that introduces its lock and runs RED there. The separate race task is dropped, and so is its stop gate's list. The result task is split in two (Tasks 1–2) to stay one checkpoint each, and the tasks are renumbered. One `ArchiveRaceSupport` holds the harness from Task 1 (DS-M6).
- **DB-M1:** accepted. `GameLeagueLock.requireLockedFor` runs after the game lock and throws `IllegalStateException` (D2, D3); F1 cites `@DynamicUpdate`.
- **DB-M2 / DS-M3:** accepted. `waiterBehindThenProbe` and the probe are spelled out (Task 1), and the games these tests use start a day in the past. A forfeit probe test is added (Task 3).
- **DB-M4:** `GameRepository` Javadoc keeps `:29-32` and gains two exceptions (D3). **DB-M5:** a stop-gate sentence in Task 1 and D3. **DS-M1:** the `archiveLeague` doc and PO-A2b1-2's cost cell. **DS-M6:** RED compiles with the constructor change (Global Constraints), the `GameRepositoryTest` case is a guard, exact Task 7 tests, `ArchiveRaceSupport`, and `requireTeamNotArchived`.
- **DS-M2:** Q1 is reworded, and PO-A2b1-10 is filled.
- **DB-M3, DS-M4, DS-M7, the A2b-2 half of DS-M3:** into Later, under the PR each belongs to.
- **DB-I1 = DS-M5 (lock before authorization):** accepted as a residual with corrected text. The role pre-filter and the cheaper cached-attribute alternative are recorded as options, to be decided in A2b-3's plan (O-A2b1-1, Later 2).
- **Declined:** none.

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **O-A2b1-0: nothing needs a V1, Cerbos or notification change** (D8). If a task finds otherwise, it stops and reports BLOCKED.
- **O-A2b1-1: the league lock now precedes the read and role checks on game-targeted writes** (R3 + R4; DB-I1, DS-M5). This is **new**: unauthorized callers can now delay writers of the league row.
  - **Who can take it.** Any signed-in caller who names a league game id; ids are sequential, and no request-level rate limit runs before authorization. A2a's share lock was taken only after authorization.
  - **How long it is held.** For the whole transaction: the pre-read, any wait on a busy game row (up to `lock_timeout`, 10 s), two or three Cerbos round trips and a few primary-key reads. Typically 5–15 ms; at worst about 10 s plus that.
  - **What it blocks.** Only writers of the `league` row: `archiveLeague` and `updateLeague`. Under continuous overlap for 10 s (about two clients back to back, or about ten queued on one busy game), one of them times out. The admin gets a top-level `INTERNAL_ERROR`, nothing is changed, and a retry works.
  - **Default: accept for A2b-1.** Nothing is deployed, no data changes, and the load needed is near pool saturation, where the whole API is degraded anyway.
  - **Options, to be decided in A2b-3's plan.** A2b-3 would put the same pre-authorization league lock on every core game write, including high-frequency score edits. (a) **Role pre-filter:** before the lock, read the memoised principal attributes (`ATTR_LEAGUE_ROLES`, `ATTR_ORG_ADMIN_IDS`; read today at `GameResultServiceImpl.java:614-622`). If the caller has no role on the game's league and is not an admin of its org, skip the lock. Fail closed: if authorization then passes on a path that skipped the lock, throw `IllegalStateException`. That cuts the holders to members. (b) The design reviewer's variant: the same, also counting a captaincy on the game's teams. It is cheaper than authorizing twice, but couples a lock decision to the Cerbos derived roles. Rejected: authorizing unlocked and re-running every check after the locks, which doubles the Cerbos calls.
- **O-A2b1-2: pre-authorization input checks still come first** (D4). An admin of an archived league whose `createSeason` dates are inverted gets `InvalidDateRangeError`, and gets `LeagueArchivedError` only once they fix the dates. The same holds for `createScheduledGame` home = away, refresh's input checks and the swap self-swap. Strangers see the same answers on archived and active leagues, so nothing leaks. Default: keep (A1 `createLeague` precedent); Later with Rule 0.
- **O-A2b1-3: brief vs code, R2.** The brief expects leave and remove to touch `league_player` internally; they do not (F5). What they do touch on an archived league is `league_team.captain_user_id`, through `clearCaptaincy`. That is part of the exit and stays allowed, so captaincies on an archived league still change when the captain leaves. Default: allowed (PO-A2b1-7).
- **O-A2b1-4: brief vs harness, R8.** `awaitWaiterOn` proves where a waiter blocks, not which locks it already holds. The probe tests in Tasks 1–3 add the third-transaction game-row check (Review Focus 1).
- **O-A2b1-7: ruling vs code, DB-M2/DS-M3 "fixture games have a past start date".** `LeagueTestFixtures.scheduleGame` hard-codes now + 3 days (F15), so Task 1 adds an overload that takes the start instant. A past SCHEDULED game is accepted by `createGame` (no past check), report, reschedule and forfeit (F15, F6). This is a fixture change, not a conflict. `rescheduleInFlight_archiveWaits_…` also moves its game to another past instant, so A2b-2's archive will not cancel it after the release.
- **O-A2b1-5: refresh writes `team_instance` without the game lock** (`LeagueScheduleServiceImpl.java:298-336`): a pre-existing exception to game → team_instance. After this change it is league → team_instance, which creates no new cycle. Flagged, not fixed.
- **O-A2b1-6: race losers and lock timeouts still get a top-level `INTERNAL_ERROR`** (A2a O-A2a-4).

## File map

- **Rename (main, 1; Task 0):** `J:league/shared/security/OwnerJoinGate.java` → `OwnerArchiveGate.java` (extended in Task 1). No main file is created.
- **Modify (main, 18 Java):** Task 0's 5 callers: `J:league/competition/service/impl/LeagueMembershipServiceImpl`, `J:league/casual/service/impl/GroupMembershipServiceImpl`, `J:league/shared/service/impl/{InvitationServiceImpl,InviteLinkServiceImpl}`, `J:league/shared/controller/InvitationFieldController`. Then `J:core/repository/GameRepository.java` (finder + Javadoc). Services: `J:league/competition/service/impl/{GameResultServiceImpl,LeagueScheduleServiceImpl,SeasonServiceImpl,LeagueTeamServiceImpl,LeaguePlayerServiceImpl}`, `J:league/casual/service/impl/GroupPlayerServiceImpl`. Controllers: `J:league/competition/controller/{GameResultController,LeagueScheduleController,SeasonController,LeagueTeamController,LeaguePlayerController}`, `J:league/casual/controller/GroupPlayerController`.
- **Modify (SDL, 7):** `G:league/{game-result,schedule,season,league-team,league-player,league}.graphqls`, `G:group/group.graphqls`.
- **Rename (test, 1; Task 0):** `T:league/shared/security/OwnerJoinGateTest.java` → `OwnerArchiveGateTest.java`.
- **Create (test, 3):** `T:integration/ArchiveRaceSupport.java` (package-private, Task 1), `T:integration/ArchivedCompetitionFreezeIntegrationTest.java`, `T:integration/ArchiveCompetitionRaceIntegrationTest.java`.
- **Modify (test):** Task 0's 7 other test files (F19); `T:integration/{ArchiveJoinRaceIntegrationTest,LeagueTestFixtures}` (Task 1: helpers moved to `ArchiveRaceSupport`; `scheduleGame` start overload); `T:core/repository/GameRepositoryTest`; the six service tests (`GameResult`, `LeagueSchedule`, `Season`, `LeagueTeam`, `LeaguePlayer`, `GroupPlayer` `…ServiceImplTest`); the five controller tests (`GameResult`, `LeagueSchedule`, `LeagueTeam`, `LeaguePlayer`, `GroupPlayer` `…ControllerGraphQlTest`); `T:configuration/graphql/SchemaConventionsTest`; `T:integration/{LeagueScheduledJobsIntegrationTest,LeagueGameViewerCanIntegrationTest}`.

**Shared test fixtures (Task 1 creates them; later tasks reuse them):**
- **`ArchivedCompetitionFreezeIntegrationTest`** provisions `admin` (league creator), `homeCaptain`, `awayCaptain`, `member` and `stranger`. Its helper `Competition competition(String visibility)` uses `LeagueTestFixtures` to build a league with one season and teams Home and Away. Each captain is added, rostered and set as captain (`addMember`, `leaguePlayerId`, `rosterAndCaptain`), `member` is added with no role, and there is one PUBLIC game, SCHEDULED, **starting one day in the past** (DS-M3: A2b-2's future-game sweep leaves it alone). It returns a record of the ids (league, season, teams, game, both team instances). `archive(leagueId)` calls `archiveLeague` through GraphQL. Parity guards build two competitions, archive one, and compare answers. SQL checks use `JdbcTemplate`.
- **`LeagueTestFixtures.scheduleGame(leagueId, seasonId, homeTeamId, awayTeamId, visibility, Instant startDate)`**: a new overload; the existing five-argument method delegates with now + 3 days.
- **`ArchiveRaceSupport`** (package-private `final` class in `T:integration`, static members; DS-M6) holds what moves out of `ArchiveJoinRaceIntegrationTest`:
  - its six owner-row constants and `WAITER_SECONDS`, `NO_WAIT_SECONDS`;
  - `record Caller(HttpGraphQlTester tester, Long id, String sub)` and `principal(Caller)`;
  - `typename(Caller, String call)`, `withoutWaiting(Future<String>, String what)`;
  - `waiterBehind(PlatformTransactionManager, JdbcTemplate, String label, Runnable holderStep, String waitSite, Callable<String> waiter)`;
  - **`waiterBehindThenProbe(…same…, Runnable probe)`**, which runs `probe` after `awaitWaiterOn(waitSite)` and before `release()` (DB-M2);
  - **`assertGameRowFree(PlatformTransactionManager, GameRepository, JdbcTemplate, Long gameId)`**, the probe: `try (GameRowLockGate g = new GameRowLockGate(tm, gameRepository, jdbc, gameId)) { assertThatCode(g::hold).as("the waiter holds the game row while waiting on the league").doesNotThrowAnyException(); }`, closed before the holder is released. If the waiter does hold the game, `hold()` throws after 5 s and `close()` may then time out as well. Both mean the same failure.

  `provisioned(String sub)` stays in each test class, because it needs `AbstractIntegrationTest`'s instance methods. `ArchiveJoinRaceIntegrationTest` switches to the support class's members, deletes its copies and changes nothing else.

---

### Task 0: Rename `OwnerJoinGate` → `OwnerArchiveGate` (D2; no behaviour change)

**Seat:** `design`. **Tier:** cheap.

**Files:** the 14 files of F19.
- `git mv` the class and its test.
- Rename the field and constructor parameter `ownerJoinGate` → `ownerArchiveGate` everywhere, and the test variables likewise.
- Update every comment or Javadoc that names the class: the `ArchiveJoinRaceIntegrationTest` constant comment `:54-55`, for one.
- The class Javadoc's first sentence becomes `Refuses joins and competition writes on an archived League or Group.` Change nothing else: no signature, order or test assertion.

**Interfaces:** produces `OwnerArchiveGate` (field name `ownerArchiveGate`), with `archivedIds` and `requireNotArchived(OwnerType, Long)` unchanged.

- [ ] **Step 1: Before.** `./gradlew test --tests "*.OwnerJoinGateTest" --tests "*.ArchivedJoinPathsIntegrationTest" --tests "*.ArchiveJoinRaceIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2b1/t0-before.log` → pass.
- [ ] **Step 2: Rename** with Edit/Write and `git mv` only.
- [ ] **Step 3: Verify.** `grep -rn "OwnerJoinGate\|ownerJoinGate" src` → none. `git diff --cached -M --stat` (after `git add` of the 14 paths) → two renames and twelve modified files. `git diff --cached -M` shows only identifier and Javadoc changes. Run Step 1's command with `*.OwnerArchiveGateTest`, then the full suite → pass.
- [ ] **Step 4: Commit** `refactor(leagues): rename OwnerJoinGate to OwnerArchiveGate`.

### Task 1: The gate's game lock, the race harness, and report / reportWithScore refuse an archived league (D2, D3, D4, D5)

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `jpa-patterns`, `postgres-patterns`, `springboot-test-driven-development`, `graphql-best-practice`.

**Files:**
- `OwnerArchiveGate`: the D2 shape. The constructor gains `GameRepository`; add `lockArchived(OwnerType, Long)`, `lockLeagueOfGame(Long)` and the nested `GameLeagueLock`. `requireNotArchived` delegates to `lockArchived`. The Javadoc states D3's order. `OwnerArchiveGateTest`'s constructor call gains the mock.
- `GameRepository`: `@Query("select g.leagueId from Game g where g.id = :id") Optional<Long> findLeagueIdById(@Param("id") Long id);` with Javadoc `The game's league id, read without a lock and without loading the entity, so a caller can take the league lock before findWithLockById. Empty for a missing or non-league game. league_id is written only at insert.` Plus the D3 Javadoc changes (DB-M4).
- `GameResultServiceImpl`: inject `OwnerArchiveGate ownerArchiveGate` (last constructor parameter). In `report` `:129` and `reportWithScore` `:147`, apply the D3 shape. `GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);` is the first statement. Bind `Game locked = gameRepository.findWithLockById(...)` and call `leagueLock.requireLockedFor(locked);`. Right after `assertGameResultAllowed(...)`, add `if (leagueLock.archived()) { throw new LeagueArchivedException(league.getId()); }`. Both "Lock order is …" comments start `league ->`.
- `GameResultController` `:65-106`: two catches (D5).
- SDL `G:league/game-result.graphqls`: two unions, two mutation docs.
- Tests: `OwnerArchiveGateTest`, `GameRepositoryTest`, `GameResultServiceImplTest` (constructor gains the mock; `setUp` stubs `ownerArchiveGate.lockLeagueOfGame(any())` → `new GameLeagueLock(LEAGUE_ID, false)`, F16), `GameResultControllerGraphQlTest`, `SchemaConventionsTest`.
- Create: `ArchiveRaceSupport`, with `ArchiveJoinRaceIntegrationTest` moved onto it, and the `LeagueTestFixtures.scheduleGame` overload (File map). Also create `ArchivedCompetitionFreezeIntegrationTest` with its fixture, and `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:**
- Produces `OwnerArchiveGate.lockArchived(OwnerType, Long): boolean`, `lockLeagueOfGame(Long): GameLeagueLock`, `record GameLeagueLock(Long leagueId, boolean archived)` with `NONE` and `requireLockedFor(Game)`, and `GameRepository.findLeagueIdById(Long): Optional<Long>`.
- Produces `SchemaConventionsTest.ArchivedFreeze.competitionWriteUnions_carryLeagueArchivedError` with a `List<String> unions`; later tasks append to it.
- Produces the three shared fixtures and `ArchiveCompetitionRaceIntegrationTest`, whose setup holds `admin`, `homeCaptain`, an autowired `GameResultService`, `LeagueScheduleService`, `SeasonService`, `LeagueTeamService`, `LeaguePlayerService`, `LeagueService`, `GameRepository`, `PlatformTransactionManager` and `JdbcTemplate`, and a `competition()` builder like the freeze test's (UNLISTED, game one day in the past).

- [ ] **Step 1: Failing tests**
```java
// OwnerArchiveGateTest (existing tests keep passing; mocks: LeagueRepository, GroupRepository, GameRepository)
@Test void lockArchived_returnsTheLockedRowsAnswer() { /* LEAGUE and GROUP: Optional.of(true) → true; of(false) / empty → false */ }
@Test void lockLeagueOfGame_leagueGame_locksItsLeague() { /* findLeagueIdById(5L) → 10L; verify lockArchivedForShare(10L); result (10L, flag) */ }
@Test void lockLeagueOfGame_casualOrMissingGame_takesNoLock_returnsNone() { /* empty → NONE; verify(leagueRepository, never()).lockArchivedForShare(any()) */ }
@Test void lockLeagueOfGame_readsTheLeagueIdOnly_neverLoadsTheGame() { /* verify(gameRepository, never()).findById(any()); never findWithLockById */ }
@Test void gameLeagueLock_requireLockedFor_otherLeague_throwsIllegalState() { /* (10L,false) vs game.leagueId 11L; NONE vs a casual game passes */ }
// GameRepositoryTest @Nested LeagueIdLookup — a guard once the finder is declared (DS-M6)
@Test void findLeagueIdById_leagueGame_returnsItsLeague_seriesAndMissingGame_empty() { /* insertLeagueGame → leagueId; insertSeriesGame → empty; 999_999L → empty */ }
// GameResultServiceImplTest.Report
// rename locksGameBeforeTheReadGate (:265) → locksLeagueThenGameThenReadGate:
//   InOrder(ownerArchiveGate, gameRepository, leagueGameReadGate, gameResultRepository):
//   lockLeagueOfGame(GAME_ID) → findWithLockById(GAME_ID) → requireReadableLeagueGame → gameResultRepository.findWithLockById
@Test void archived_captain_throwsLeagueArchived_resultRowNeverLocked() { /* lock (LEAGUE_ID, true); getLeagueId()==LEAGUE_ID; gameResultRepository.findWithLockById never; save never */ }
@Test void archived_cancelledGame_throwsLeagueArchived_notNotReportable() { }
@Test void archived_roleDenied_throwsInsufficientRole_notArchived() { }
@Test void archived_unreadableGame_throwsGameNotFound_notArchived() { /* readGate throws GameNotFoundException */ }
@Test void lockedGameInAnotherLeague_throwsIllegalState_nothingWritten() { /* lock (OTHER_LEAGUE_ID, false), game in LEAGUE_ID (DB-M1) */ }
// .ReportWithScore (extend the InOrder at :450 with the gate first)
@Test void archived_throwsLeagueArchived_noScoreWritten() { /* participantMetadataService never; a 3-team input still gets LeagueArchived */ }
// GameResultControllerGraphQlTest
@Test void reportGameResult_leagueArchived_returnsLeagueArchivedError() { /* service throws new LeagueArchivedException(7L): __typename, leagueId "7", message "League 7 is archived" */ }
@Test void reportGameResultWithScore_leagueArchived_returnsLeagueArchivedError() { }
// SchemaConventionsTest.ArchivedFreeze
@Test void competitionWriteUnions_carryLeagueArchivedError() { /* List.of("ReportGameResultResult", "ReportGameResultWithScoreResult") → each contains "LeagueArchivedError" */ }
@Test void reportGameIssueResult_staysOpen() { /* types contain neither LeagueArchivedError nor GroupArchivedError */ }
// ArchivedCompetitionFreezeIntegrationTest
@Test void report_archived_homeCaptain_returnsLeagueArchivedError_noResultRow() { }
@Test void report_member_archived_returnsLeagueArchivedError_noResultRow() { /* members may report (F18) */ }
@Test void report_member_activeLeague_reachesTheStateChecks() { /* guard: ScoreNotEnteredError (no scores yet) */ }
@Test void reportWithScore_archived_admin_returnsLeagueArchivedError_noResultRow() { }
@Test void report_archived_finalizedGame_admin_returnsLeagueArchivedError_notAlreadyConfirmed() { /* reported + confirmed before the archive */ }
@Test void report_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() { /* guard: GameNotFoundError both */ }
@Test void report_stranger_publicLeague_sameAnswerForArchivedAndActive() { /* guard: InsufficientLeagueRoleError both */ }
@Test void reportGameIssue_archivedLeague_member_stillSucceeds() { /* guard: ReportGameIssueResponse */ }
// ArchiveCompetitionRaceIntegrationTest (games start one day in the past, DS-M3)
@Test void archiveInFlight_reportWithScore_waitsOnTheLeagueWithoutHoldingTheGame() {
  // waiterBehindThenProbe(holder: leagueService.archiveLeague(leagueId, principal(admin)),
  //   waitSite: LEAGUE_SHARE_LOCK, waiter: admin reportGameResultWithScore via GraphQL,
  //   probe: assertGameRowFree(…, gameId)) → "LeagueArchivedError"; no game_result row
}
@Test void reportInFlight_archiveWaits_resultLands_thenArchived() {
  // waiterBehind(holder: gameResultService.reportWithScore(gameId, scores, principal(homeCaptain)),
  //   waitSite: LEAGUE_UPDATE, waiter: admin archiveLeague) → "ArchiveLeagueResponse"; reported_at set; league ARCHIVED
}
@Test void reportInFlight_reportOnAnotherGameDoesNotWait() {
  // holder: reportWithScore on game 1; captain's reportGameResultWithScore on game 2 of the same league completes
  // withoutWaiting(…) with ReportGameResultResponse while the holder is open
}
```
- [ ] **Step 2: RED.** Add the gate methods with stub bodies (`lockArchived` → false, `lockLeagueOfGame` → `NONE`, `requireLockedFor` does nothing). Add the constructor parameter and the finder so the code compiles. Then run `./gradlew test --tests "*.OwnerArchiveGateTest" --tests "*.GameRepositoryTest" --tests "*.GameResultServiceImplTest" --tests "*.GameResultControllerGraphQlTest" --tests "*.SchemaConventionsTest" --tests "*.ArchivedCompetitionFreezeIntegrationTest" --tests "*.ArchiveCompetitionRaceIntegrationTest" --tests "*.ArchiveJoinRaceIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2b1/t1-red.log`. Expected:
  - The new gate tests and the `InOrder` test fail, and `lockedGameInAnotherLeague_…` fails (no check yet).
  - Archived service tests get no exception or a state error; controller tests get a top-level error; the union test fails on both.
  - Integration archived tests get success types, `ScoreNotEnteredError` or `GameResultAlreadyConfirmedError`.
  - Both `archiveInFlight_…` and `reportInFlight_archiveWaits_…` fail at `awaitWaiterOn`, because nothing locks the league.
  - `GameRepositoryTest`, the five guards, `reportInFlight_reportOnAnotherGameDoesNotWait` and every `ArchiveJoinRaceIntegrationTest` case pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 command, plus `--tests "*.GameLockConcurrencyIntegrationTest" --tests "*.LeagueRuleZeroIntegrationTest" --tests "*.LeagueGameResultIntegrationTest" --tests "*.GameResultReadGateIntegrationTest"`, then the full suite. **Stop gate:** commit nothing and report BLOCKED with the log if any of these happens:
  - `awaitWaiterOn` times out on the branch.
  - The probe fails: "row lock was not acquired", or `close()` times out. Either means the waiter holds the game.
  - An `archiveInFlight_*` waiter answers a success type or leaves a row.
  - `reportInFlight_archiveWaits_*` deadlocks (`40P01`) or its holder fails to commit.
  - The no-wait test waits.
  - Any existing `GameLockConcurrencyIntegrationTest` case changes. It is expected unchanged: the new share lock never conflicts with a raw game-row holder (DB-M5).
- [ ] **Step 5: Commit** `feat(leagues): reporting a result on an archived league is refused under a league share lock taken before the game`.

### Task 2: confirm, dispute and void refuse an archived league (D3, D4)

**Seat:** `database-reviewer`. **Tier:** standard.

**Files:**
- `GameResultServiceImpl`: apply Task 1's shape to `confirm` `:238`, `dispute` `:290` and `voidResult` `:342`. In `dispute` the archived throw comes before `rateLimiter` (`:305`). Their three "Lock order is …" comments start `league ->`.
- `GameResultController` `:111-180`: three catches.
- SDL: three unions and three docs in `G:league/game-result.graphqls`.
- Tests: `GameResultServiceImplTest`, `GameResultControllerGraphQlTest`, `SchemaConventionsTest` (append `ConfirmGameResultResult`, `DisputeGameResultResult`, `VoidGameResultResult`), `ArchivedCompetitionFreezeIntegrationTest`, `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:** consumes Task 1's gate, fixtures and `ArchiveRaceSupport`.

- [ ] **Step 1: Failing tests**
```java
// GameResultServiceImplTest
// .Confirm (extend the InOrder at :662 with lockLeagueOfGame first)
@Test void archived_adminConfirmingForCaptain_throwsLeagueArchived_resultRowNeverLocked() { }
@Test void archived_noResultRow_throwsLeagueArchived_notNotReported() { }
// .Dispute (extend followsLockFirstReadGatePermissionRateLimitRowLockOrder :973 with lockLeagueOfGame first)
@Test void dispute_archived_captain_throwsLeagueArchived_rateLimiterNeverCalled() { }
// new @Nested VoidResult
@Test void archived_admin_throwsLeagueArchived_nothingDeletedNothingUnfinalized() { /* delete never; unfinalizeForVoidedResult never */ }
@Test void archived_roleDenied_throwsInsufficientRole_notArchived() { }
@Test void locksLeagueBeforeGame() { /* InOrder lockLeagueOfGame → findWithLockById → requireReadableLeagueGame */ }
// GameResultControllerGraphQlTest: confirmGameResult_, disputeGameResult_, voidGameResult_leagueArchived_returnsLeagueArchivedError
// ArchivedCompetitionFreezeIntegrationTest
@Test void confirm_archived_awayCaptain_returnsLeagueArchivedError_resultStaysUnconfirmed() { /* home captain reported before the archive */ }
@Test void confirm_archived_adminForCaptain_returnsLeagueArchivedError() { }
@Test void dispute_archived_awayCaptain_returnsLeagueArchivedError_reportKept() { }
@Test void void_archived_admin_returnsLeagueArchivedError_resultStaysConfirmed_gameStaysFinalized() { }
@Test void confirm_member_sameAnswerForArchivedAndActiveLeague() { /* guard: InsufficientLeagueRoleError both (confirm excludes league_member, F18) */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_confirm_waitsOnTheLeagueWithoutHoldingTheGame() {
  // game reported by the home captain beforehand, start one day in the past (A2b-2's sweep leaves it alone; DB-M2)
  // waiterBehindThenProbe(holder: archiveLeague, waitSite: LEAGUE_SHARE_LOCK, waiter: admin confirmGameResult,
  //   probe: assertGameRowFree) → "LeagueArchivedError"; confirmed_at null; game not FINALIZED
}
```
- [ ] **Step 2: RED** (`t2-red.log`, same command shape with this task's classes). Expected: the archived tests succeed or get a state error, and the `InOrder` tests fail. The race test fails at `awaitWaiterOn`, and the union test fails on three. The member guard passes.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.GameResultDisputeVoidIntegrationTest" --tests "*.ConfirmFinalizesIntegrationTest" --tests "*.GameResultUnfinalizeIntegrationTest" --tests "*.GameLockConcurrencyIntegrationTest"`, then the full suite. **Stop gate:** Task 1's, for the confirm race.
- [ ] **Step 5: Commit** `feat(leagues): confirming, disputing or voiding a result on an archived league is refused`.

### Task 3: Scheduling writes refuse an archived league; `createScheduledGame` moves to the lock (D3, D4)

**Seat:** `database-reviewer`. **Tier:** standard.

**Files:**
- `LeagueScheduleServiceImpl`: inject `OwnerArchiveGate ownerArchiveGate`.
  - `createScheduledGame` `:146-149`: replace the unlocked `if (league.getStatus() == LeagueStatus.ARCHIVED)` with `ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());`, and drop the `LeagueStatus` import if it becomes unused.
  - `rescheduleGame` `:222` and `forfeitGame` `:246`: Task 1's game-targeted shape, with the throw right after `assertLeagueAllowed(...)`, before `canReschedule` and before the result lock. The forfeit comment `:247` starts `league ->`.
  - `refreshTeamInstanceFromTeam` `:298`: `ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, leagueId);` right after `assertLeagueAllowed` `:313`.
- `LeagueScheduleController` `:128-180`: catches for reschedule, forfeit and refresh. The `createScheduledGame(s)` mapping is unchanged.
- SDL `G:league/schedule.graphqls`: three unions, and the D5 sentence on all five schedule mutations (none mentions archive today, `createScheduledGame(s)` included).
- Tests: `LeagueScheduleServiceImplTest` (constructor gains the mock; `setUp` stubs `lockLeagueOfGame(any())` → `new GameLeagueLock(LEAGUE_ID, false)`), `LeagueScheduleControllerGraphQlTest`, `SchemaConventionsTest` (append `RescheduleGameResult`, `ForfeitGameResult`, `RefreshTeamInstanceResult`, `CreateScheduledGameResult`), `ArchivedCompetitionFreezeIntegrationTest`, `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:** consumes Task 1's gate, fixtures and `ArchiveRaceSupport`. Service signatures are unchanged.

- [ ] **Step 1: Failing tests**
```java
// LeagueScheduleServiceImplTest.CreateScheduledGame
// rewrite leagueArchived_throwsLeagueArchived (:332): league entity ACTIVE;
//   doThrow(new LeagueArchivedException(LEAGUE_ID)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, LEAGUE_ID);
//   → LeagueArchived; InOrder permissionContext.assertAllowed → ownerArchiveGate.requireNotArchived → seasonRepository.findById; gameService.createGame never
@Test void archivedEntity_gatePasses_schedules() { /* entity ARCHIVED, gate passes → createGame called: the decision is the locked row's */ }
// createScheduledGame_archived_nonAdmin_throwsInsufficientRole_notArchived (:341) gains verify(ownerArchiveGate, never()).requireNotArchived(any(), any())
// .RescheduleGame
@Test void archived_admin_throwsLeagueArchived_beforeStatusCheck() { /* game CANCELLED: still LeagueArchived; save never; event never */ }
@Test void archived_roleDenied_throwsInsufficientRole_notArchived() { }
// reschedule_locksGameThenReadsBeforeLeagueRoleCheck (:562-575) gains lockLeagueOfGame(GAME_ID) as the first InOrder step
// .ForfeitGame: the existing InOrder (:648) gains ownerArchiveGate.lockLeagueOfGame first
@Test void archived_admin_throwsLeagueArchived_resultRowNeverLocked() { /* FINALIZED game: LeagueArchived, not InvalidGameStatusTransition */ }
// .RefreshTeamInstance
@Test void archived_admin_throwsLeagueArchived_teamInstanceUnchanged() { /* teamRepository.findById never; teamInstanceRepository.save never */ }
@Test void archived_roleDenied_throwsInsufficientRole_gateNeverCalled() { }
// LeagueScheduleControllerGraphQlTest
@Test void rescheduleGame_leagueArchived_returnsLeagueArchivedError() { }  // + forfeitGame_, refreshTeamInstanceFromTeam_
// ArchivedCompetitionFreezeIntegrationTest
@Test void createScheduledGame_archived_admin_returnsLeagueArchivedError_noNewGameRow() { /* guard (the unlocked check exists on main) */ }
@Test void rescheduleGame_archived_admin_returnsLeagueArchivedError_startUnchanged() { }
@Test void forfeitGame_archived_admin_returnsLeagueArchivedError_gameStaysScheduled_noResultRow() { }
@Test void refreshTeamInstance_archived_admin_returnsLeagueArchivedError() { }
@Test void forfeitGame_member_sameAnswerForArchivedAndActiveLeague() { /* guard: InsufficientLeagueRoleError both (league update is admin-only, F18) */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_createScheduledGame_waitsThenGetsLeagueArchived_noGameRow() {
  // waiterBehind(holder: archiveLeague, waitSite: LEAGUE_SHARE_LOCK, waiter: admin createScheduledGame) → "LeagueArchivedError";
  // the league's game count unchanged. createScheduledGame is REQUIRES_NEW, so it can only be a waiter, never a holder.
}
@Test void rescheduleInFlight_archiveWaits_newStartLands_thenArchived() {
  // waiterBehind(holder: leagueScheduleService.rescheduleGame(gameId, t, principal(admin)) with t two days in the past,
  //   waitSite: LEAGUE_UPDATE, waiter: admin archiveLeague) → "ArchiveLeagueResponse"; start_date = t; league ARCHIVED
}
@Test void archiveInFlight_forfeit_waitsOnTheLeagueWithoutHoldingTheGame() {
  // waiterBehindThenProbe(holder: archiveLeague, waitSite: LEAGUE_SHARE_LOCK, waiter: admin forfeitGame,
  //   probe: assertGameRowFree) → "LeagueArchivedError"; game still SCHEDULED; no game_result row (DB-M2)
}
```
- [ ] **Step 2: RED** (`t3-red.log`, same command shape with this task's classes). Expected:
  - The rewritten `createScheduledGame` test fails: the gate is not called, and the entity says ACTIVE.
  - `archivedEntity_gatePasses_schedules` fails: the old check throws.
  - The reschedule, forfeit and refresh archived tests succeed or get a state error, and the `InOrder` tests fail.
  - The three race tests fail at `awaitWaiterOn`. On `main`, `createScheduledGame` reads ACTIVE unlocked and inserts under `FOR KEY SHARE`.
  - The union test fails on three. The two guards pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.ArchivedWriteFreezeIntegrationTest" --tests "*.LeagueScheduleReadFirstIntegrationTest" --tests "*.LeagueAdminGameAccessIntegrationTest" --tests "*.GameLockConcurrencyIntegrationTest"`, then the full suite. **Stop gate:** Task 1's.
- [ ] **Step 5: Commit** `feat(leagues): scheduling, rescheduling, forfeits and team-instance refreshes refuse an archived league under a league share lock`.

### Task 4: Season writes refuse an archived league; the season job skips archived leagues (D4, D7)

**Seat:** `design`. **Tier:** standard.

**Files:**
- `SeasonServiceImpl`: inject `OwnerArchiveGate` into both constructors (tests use the package-private one with the `Clock`).
  - `ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId())` goes right after `assertLeagueAllowed` in `createSeason` `:97` (the dates check `:96` stays before it, O-A2b1-2), `updateSeason` `:116` (before `expectedVersion`), `setSeasonStatus` `:147` (before the same-status no-op) and `deleteSeason` `:226`.
  - `findSeasonIdsDueForCompletion`: in the league loop `:176-186`, skip a league whose `getStatus() == LeagueStatus.ARCHIVED`. With no zone, its seasons are not due.
  - `autoCompleteSeason`: after `requireLeague` `:204`, `if (ownerArchiveGate.lockArchived(OwnerType.LEAGUE, league.getId())) { return false; }`.
- `SeasonController` `:93-155`: catches in all four (`createSeason` gains its first).
- SDL `G:league/season.graphqls`: `UpdateSeasonResult`, `SetSeasonStatusResult`, `DeleteSeasonResult`; four docs.
- Tests: `SeasonServiceImplTest`, `SchemaConventionsTest` (append the four season unions), `ArchivedCompetitionFreezeIntegrationTest`, `LeagueScheduledJobsIntegrationTest`, `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:** consumes `OwnerArchiveGate.requireNotArchived` and `lockArchived`.

- [ ] **Step 1: Failing tests**
```java
// SeasonServiceImplTest (new @Nested ArchivedLeague; gate mock)
@Test void createSeason_archived_admin_throwsLeagueArchived_nothingSaved() { /* InOrder assertAllowed(CREATE) → requireNotArchived; save never; event never */ }
@Test void createSeason_archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() { }
@Test void createSeason_archived_invalidDates_throwsInvalidDateRange() { /* O-A2b1-2: pre-auth validation unchanged */ }
@Test void updateSeason_archived_staleVersion_throwsLeagueArchived_notStale() { }
@Test void setSeasonStatus_archived_sameStatus_throwsLeagueArchived_notNoOp() { }
@Test void deleteSeason_archived_admin_throwsLeagueArchived_nothingDeleted() { }
// .FindSeasonIdsDueForCompletion
@Test void skipsSeasonsOfArchivedLeagues() { }
// .AutoCompleteSeason
@Test void archivedLeague_returnsFalse_noSaveNoEvent() { /* lockArchived → true */ }
@Test void decidesUnderTheLock_activeEntityButArchivedRow_returnsFalse() { }
// ArchivedCompetitionFreezeIntegrationTest
@Test void createSeason_archived_admin_returnsLeagueArchivedError_noSeasonRow() { }
@Test void updateSeason_archived_admin_returnsLeagueArchivedError_nameUnchanged() { }
@Test void setSeasonStatus_archived_admin_returnsLeagueArchivedError_statusUnchanged() { }
@Test void deleteSeason_archived_admin_returnsLeagueArchivedError_gamesKeepTheirSeason() { }
@Test void createSeason_member_sameAnswerForArchivedAndActiveLeague() { /* guard */ }
// LeagueScheduledJobsIntegrationTest.SeasonAutoTransition
@Test void pastEndDate_archivedLeague_staysActive_andNobodyIsNotified() { /* archive after createSeason; job.execute twice; ACTIVE; no SeasonStatusChangedNotification for admin or member */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_createSeason_waitsThenGetsLeagueArchived_noSeasonRow() { /* waiterBehind(archiveLeague, LEAGUE_SHARE_LOCK, admin createSeason) → "LeagueArchivedError"; season count unchanged */ }
```
- [ ] **Step 2: RED** (`t4-red.log`). Expected: the archived writes succeed; the job completes the season and notifies both users; the `InOrder` tests fail; the race test fails at `awaitWaiterOn`. `createSeason_archived_invalidDates_…` and the member guard pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.SeasonAutoTransitionJobTest" --tests "*.LeagueCompetitionIntegrationTest" --tests "*.SeasonRepositoryTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): season writes refuse an archived league, and its seasons no longer auto-complete`.

### Task 5: Team writes refuse an archived league; leaving and removing members still work (D1, D4)

**Seat:** `design`. **Tier:** standard.

**Files:**
- `LeagueTeamServiceImpl`: inject `OwnerArchiveGate`; `ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId())` right after `assertLeagueAllowed` in `createTeam` `:96-97`, `updateTeam` `:116-117` (before `expectedVersion`), `setCaptain` `:142-143` (before the roster check and the no-op), `deleteTeam` `:167-168` (before the reference count), `copyTeamsFromPreviousSeason` `:195-196` (before the source lookup and the dry-run branch).
- `LeagueTeamController` `:93-185`: five catches.
- SDL `G:league/league-team.graphqls`: five unions, five docs.
- Tests: `LeagueTeamServiceImplTest`, `LeagueTeamControllerGraphQlTest`, `SchemaConventionsTest` (append the five), `ArchivedCompetitionFreezeIntegrationTest`, `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:** consumes `OwnerArchiveGate.requireNotArchived`.

- [ ] **Step 1: Failing tests**
```java
// LeagueTeamServiceImplTest (one archived test per method; gate mock throws)
@Test void createTeam_archived_admin_throwsLeagueArchived_nothingSaved() { /* InOrder assertAllowed → gate → save never */ }
@Test void createTeam_archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() { }
@Test void updateTeam_archived_staleVersion_throwsLeagueArchived_notStale() { }
@Test void setCaptain_archived_sameCaptain_throwsLeagueArchived_notNoOp() { /* rosterRepository never */ }
@Test void deleteTeam_archived_alreadyArchivedTeam_throwsLeagueArchived() { /* countBySourceTeamId never */ }
@Test void copyTeams_archived_dryRun_throwsLeagueArchived() { /* source season never loaded */ }
// LeagueTeamControllerGraphQlTest: createLeagueTeam_, updateLeagueTeam_, setLeagueTeamCaptain_, deleteLeagueTeam_,
//   copyTeamsFromPreviousSeason_leagueArchived_returnsLeagueArchivedError
// ArchivedCompetitionFreezeIntegrationTest
@Test void createLeagueTeam_archived_admin_returnsLeagueArchivedError_noTeamRow() { }
@Test void updateLeagueTeam_archived_admin_returnsLeagueArchivedError_nameUnchanged() { }
@Test void setLeagueTeamCaptain_archived_admin_returnsLeagueArchivedError_captainUnchanged() { }
@Test void deleteLeagueTeam_archived_admin_returnsLeagueArchivedError_teamStays() { }
@Test void copyTeams_archived_admin_returnsLeagueArchivedError_noTeamRow() { }
@Test void createLeagueTeam_member_sameAnswerForArchivedAndActiveLeague() { /* guard */ }
@Test void archivedLeague_captainLeaves_succeeds_andCaptaincyIsCleared() { /* guard (R2): LeaveLeagueResponse; Home.captainUserId null; league_player row still ACTIVE */ }
@Test void archivedLeague_adminRemovesMember_succeeds() { /* guard (R2): RemoveLeagueMemberResponse; membership departed */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_createLeagueTeam_waitsThenGetsLeagueArchived_noTeamRow() { /* waiterBehind(archiveLeague, LEAGUE_SHARE_LOCK, admin createLeagueTeam) */ }
```
- [ ] **Step 2: RED** (`t5-red.log`). Expected: the archived writes succeed; the `InOrder` tests fail; the race test fails at `awaitWaiterOn`; the union test fails on five. The three guards pass, and must still pass at GREEN.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.LeagueTeamControllerCrossLeagueTest" --tests "*.LeagueCompetitionIntegrationTest" --tests "*.LeagueMembersAccessIntegrationTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): team writes refuse an archived league; leaving and removing members still work`.

### Task 6: League player writes refuse an archived league (D1, D4)

**Seat:** `design`. **Tier:** cheap.

**Files:**
- `LeaguePlayerServiceImpl`: inject `OwnerArchiveGate`. Rename the private `requireNotArchived(LeagueTeam)` to `requireTeamNotArchived` (F17, DS-M6). Put `ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId())` right after `assertLeagueAllowed` in `createPlaceholder` `:91-92`, `updatePlaceholder` `:111-115`, `deletePlaceholder` `:133-137`, `addPlayerToTeam` `:156-160`, `removePlayerFromTeam` `:191-195`, `swapTeamPlayer` `:223-227` (each before the team-archived check), and `removePlayer` `:263-267` (before the no-op). `createOrReactivatePlayer` / `createOrReactivate` are **not** touched.
- `LeaguePlayerController` `:91-220`: seven catches.
- SDL `G:league/league-player.graphqls`: seven unions, seven docs. `G:league/league.graphqls`: the `archiveLeague` doc (D5, worded per DS-M1).
- Tests: `LeaguePlayerServiceImplTest`, `LeaguePlayerControllerGraphQlTest`, `SchemaConventionsTest` (append the seven), `ArchivedCompetitionFreezeIntegrationTest`, `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:** consumes `OwnerArchiveGate.requireNotArchived`.

- [ ] **Step 1: Failing tests**
```java
// LeaguePlayerServiceImplTest (one archived test per mutation method)
@Test void createPlaceholder_archived_admin_throwsLeagueArchived_nothingSaved() { }
@Test void updatePlaceholder_archived_realUserPlayer_throwsLeagueArchived_notIllegalArgument() { }
@Test void deletePlaceholder_archived_referencedPlaceholder_throwsLeagueArchived_notHasReferences() { }
@Test void addPlayerToTeam_archived_archivedTeam_throwsLeagueArchived_notArchivedTeam() { }
@Test void removePlayerFromTeam_archived_throwsLeagueArchived() { }
@Test void swapTeamPlayer_archived_throwsLeagueArchived_noRosterWrite() { }
@Test void removePlayer_archived_alreadyRemoved_throwsLeagueArchived_notNoOp() { }
@Test void archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() { /* createPlaceholder */ }
@Test void createOrReactivatePlayer_takesNoArchiveLock() { /* guard (R2): verifyNoInteractions(ownerArchiveGate) */ }
// LeaguePlayerControllerGraphQlTest: the seven <mutation>_leagueArchived_returnsLeagueArchivedError
// ArchivedCompetitionFreezeIntegrationTest
@Test void createLeaguePlaceholderPlayer_archived_admin_returnsLeagueArchivedError_noPlayerRow() { }
@Test void addPlayerToTeam_archivedLeagueAndTeam_returnsLeagueArchivedError_notArchivedTeamError() { /* team soft-deleted (has a game) before the archive */ }
@Test void swapLeagueTeamPlayer_archived_admin_returnsLeagueArchivedError_rosterUnchanged() { }
@Test void removeLeaguePlayer_archived_admin_returnsLeagueArchivedError_playerStaysActive() { }
@Test void createLeaguePlaceholderPlayer_member_sameAnswerForArchivedAndActiveLeague() { /* guard */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_addLeaguePlayerToTeam_waitsThenGetsLeagueArchived_rosterUnchanged() { /* waiterBehind(archiveLeague, LEAGUE_SHARE_LOCK, admin addLeaguePlayerToTeam) */ }
```
- [ ] **Step 2: RED** (`t6-red.log`). Expected: the archived writes succeed or answer `ArchivedLeagueTeamError` / `PlaceholderHasReferences`; the race test fails at `awaitWaiterOn`; the union test fails on seven; the two guards pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.LeagueCompetitionIntegrationTest" --tests "*.ArchivedJoinPathsIntegrationTest" --tests "*.InvitationIntegrationTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): league player writes refuse an archived league`.

### Task 7: An archived league's games offer no result or schedule actions (D6)

**Seat:** `design`. **Tier:** cheap.

**Files:** `GameResultServiceImpl.computeLeagueGameCapabilities` (filter at `:503-510`: `leaguesById.containsKey(...)` and the league is not ARCHIVED, else `NONE`); SDL `G:league/game-result.graphqls:38-52` (D6 docs). Tests: `GameResultServiceImplTest.LeagueGameCapabilityLookup`, `LeagueGameViewerCanIntegrationTest`.

**Interfaces:** none new.

- [ ] **Step 1: Failing tests**
```java
// GameResultServiceImplTest.LeagueGameCapabilityLookup (DS-M6: exact)
@Test void allArchivedBatch_allFlagsFalse_isAllowedManyNeverCalled() { /* the early return at :511-513 */ }
@Test void mixedBatch_noCerbosResourceForTheArchivedGame_activeGameKeepsItsFlags() { /* ArgumentCaptor on isAllowedMany: no resource id of the archived game; active game's flags as before */ }
// LeagueGameViewerCanIntegrationTest
@Test void archivedLeague_leagueAdmin_allSixFlagsFalse_onAScheduledGame() { }
@Test void archivedLeague_homeCaptain_reportFalse() { }
@Test void archivedLeague_member_reportFalse() { /* a plain member's reportResult is true on the active league (F18) */ }
@Test void parity_archivedLeague_reportResultFalse_andReportReturnsLeagueArchivedError() { }
```
- [ ] **Step 2: RED** (`t7-red.log`). Expected: `isAllowedMany` is called; the admin sees `reschedule` and `forfeit` true; the captain and the member see `reportResult` true.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.GameViewerCanSubscriptionIntegrationTest" --tests "*.GameResultSchemaContributorTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(leagues): an archived league's games offer no result or schedule actions`.

### Task 8: Group placeholder-player writes refuse an archived group (R7; droppable)

**Seat:** `design`. **Tier:** cheap.

**Files:**
- `GroupPlayerServiceImpl`: inject `OwnerArchiveGate` (constructor gains it in RED). Call `ownerArchiveGate.requireNotArchived(OwnerType.GROUP, group.getId())` right after `assertGroupAllowed` in all four methods: `:53`, `:71` (before the real-user check), `:94`, and `:112` (before the no-op `:121`).
- `GroupPlayerController` `:77-135`: four catches (`new GroupArchivedError(e.getMessage(), e.getGroupId())`).
- SDL `G:group/group.graphqls`: four unions, four docs, and the `archiveGroup` doc (D5).
- Tests: `GroupPlayerServiceImplTest`, `GroupPlayerControllerGraphQlTest`, `SchemaConventionsTest`, `ArchivedCompetitionFreezeIntegrationTest` (group section via `GroupTestFixtures`), `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:** consumes `OwnerArchiveGate.requireNotArchived(OwnerType, Long)`.

- [ ] **Step 1: Failing tests**
```java
// GroupPlayerServiceImplTest: one archived test per method
@Test void create_archived_admin_throwsGroupArchived_nothingSaved() { /* InOrder assertAllowed → gate */ }
@Test void update_archived_realUserPlayer_throwsGroupArchived_notIllegalArgument() { }
@Test void delete_archived_throwsGroupArchived_nothingDeleted() { }
@Test void remove_archived_alreadyRemoved_throwsGroupArchived_notNoOp() { }
@Test void archived_nonAdmin_throwsInsufficientGroupRole_gateNeverCalled() { }
// GroupPlayerControllerGraphQlTest: the four <mutation>_groupArchived_returnsGroupArchivedError (groupId from the exception)
// SchemaConventionsTest.ArchivedFreeze
@Test void groupPlayerWriteUnions_carryGroupArchivedError() { /* the four group player unions */ }
// ArchivedCompetitionFreezeIntegrationTest
@Test void createGroupPlaceholderPlayer_archivedGroup_admin_returnsGroupArchivedError_noRow() { }
@Test void removeGroupPlayer_archivedGroup_admin_returnsGroupArchivedError_playerStaysActive() { }
@Test void createGroupPlaceholderPlayer_member_sameAnswerForArchivedAndActiveGroup() { /* guard */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveGroupInFlight_createGroupPlaceholderPlayer_waitsThenGetsGroupArchived_noRow() { /* waiterBehind(groupService.archiveGroup, GROUP_SHARE_LOCK, admin createGroupPlaceholderPlayer) */ }
```
- [ ] **Step 2: RED** (`t8-red.log`). Expected: the archived writes succeed; the union test fails; the race waiter does not block, so `awaitWaiterOn` fails. The guard passes.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.OwnerArchiveGateTest" --tests "*.ArchiveJoinRaceIntegrationTest"`, then the full suite.
- [ ] **Step 5: Commit** `feat(groups): group placeholder-player writes refuse an archived group`.

### Task 9: A2b-1 ready gate (tier: cheap)

- [ ] **Step 1:** `./gradlew clean assemble -x test` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code` → exit 0.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee .superpowers/sdd/plan-A2b1/all.log` → all pass, including `ModularityTests` and `SchemaConventionsTest`. Record the totals.
- [ ] **Step 4: Scope checks** (`…` = `git diff main -- src/main`):
  - `git diff main --name-only -- src/main | grep -vE '^src/main/(java/com/wilton/playground/league/|resources/graphql/)'` → exactly `src/main/java/com/wilton/playground/core/repository/GameRepository.java`. `git diff main --stat -- cerbos/policies src/main/resources/db src/main/java/com/wilton/playground/league/package-info.java src/main/java/com/wilton/playground/core/package-info.java build.gradle.kts` → empty. `git diff main -- src/main/java/com/wilton/playground/notification` → empty.
  - `git diff main -M --name-status -- src/main`:
    - exactly one `R` line (`OwnerJoinGate.java` → `OwnerArchiveGate.java`) and no `A` line;
    - `M` lines: the File map's 25 (18 Java + 7 SDL). Without Task 8: 22 (16 Java + 6 SDL).
  - `… | grep -nE "^\+.*(@Lock|FOR UPDATE|for update|for share|FOR SHARE|isolation\s*=|@Modifying|createNativeQuery|jdbcTemplate\.update|nativeQuery = true)"` → none (Javadoc says "share lock", never the SQL). `… | grep -nE "^\+.*@Query"` → 1 (`findLeagueIdById`). `… | grep -nE "^\+.*@Transactional"` → none.
  - `… | grep -nE "^\+.*log\.(trace|debug|info|warn|error)"` → none.
  - `grep -rn "new LeagueArchivedError\|new GroupArchivedError\|new OrganizationArchivedError" src/main | wc -l` → **45** (17 existing + 24 league + 4 group; 41 without Task 8).
  - Gate call counts in `src/main`:
    - `grep -rn "OwnerJoinGate\|ownerJoinGate\|LeagueArchiveGate" src` → none.
    - `ownerArchiveGate.lockLeagueOfGame(` → **7**, `.requireLockedFor(` → **7**, `leagueLock.archived()` → **7**.
    - `ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE` → **19**: A2a's `LeagueMembershipServiceImpl:101`, plus the 18 new ones (createScheduledGame, refresh, 4 season, 5 team, 7 player). A2a's six other calls pass a variable owner type, and `GroupMembershipServiceImpl:84` passes `GROUP`.
    - `ownerArchiveGate.requireNotArchived(` → **30** (8 + 18 + 4 group; 26 without Task 8).
    - `ownerArchiveGate.lockArchived(` → **1** (`autoCompleteSeason`).
    - `\.lockArchivedForShare(` → **4**, unchanged (gate 2, org 2).
  - `grep -n "LeagueStatus.ARCHIVED" src/main/java/com/wilton/playground/league/competition/service/impl/LeagueScheduleServiceImpl.java` → none. `git diff main --stat -- src/main/java/com/wilton/playground/league/competition/service/impl/LeagueGameReadGate.java` → empty. `git diff main -- src/main/java/com/wilton/playground/league/competition/service/impl/LeagueMembershipServiceImpl.java | grep -E '^[+-][^+-]' | grep -vE 'OwnerJoinGate|ownerJoinGate|OwnerArchiveGate|ownerArchiveGate'` → empty: the exits changed only by Task 0's rename.
- [ ] **Step 5: Phase 4 greps** (`springboot-verification`): no new `System\.out\.print`, `password\s*=\s*"`, `sk-`, `api_key`.
- [ ] **Step 6: Phase 5 diff review.** Task 0's commit is a pure rename (`git show -M --stat`). Every game-targeted method follows D3/D4: gate → game lock → `requireLockedFor` → read gate → role → archived → state. Every league-scoped method calls the gate right after its role check and before any state check, no-op or write. No shared helper or facade gained a gate. Catches echo `e.getLeagueId()` / `e.getGroupId()`. The docs match D5 and D6.
- [ ] **Step 7: PR description.** The VERIFICATION REPORT and **"No DB change"**. The client-visible table, stating that no client code calls these mutations or reads the flags. D1–D8, one line each. The PO-A2b1-1…11 defaults, with the controller rulings and NEW ones marked, and Q1–Q3. **Accepted residuals:** O-A2b1-1 (*"New: any signed-in user acting on a league's game — even one who can't see the league — briefly holds a lock on that league, for the length of the request and any wait on a busy game. Sustained concurrent calls can make an archive or league edit time out after 10 s with a generic error. Nothing is changed, and retrying works. A pre-check that skips the lock for non-members is to be decided with A2b-3."*), O-A2b1-2, O-A2b1-6. **Flagged, not fixed:** the Later items, O-A2b1-5, and that score edits and other core game writes stay open until A2b-3. No `.claudedoc` links. Mark ready only when the report says READY.

---

## W-A2b-1: Client PR

**Goal:** Commit the A2b-1 schema. No client code calls the changed mutations or reads the flags (F14), so this is a schema sync with no new test (D9).

**Merge order (not lockstep):** A2b-1 READY and merged → pull `../playground-backend` to `main` → W-A2b-1.

| Backend change | Breaks the unmodified client? | Evidence | Action |
|---|---|---|---|
| Archived refusals on the 30 mutations | No: never called | F14 | none |
| 27 union members, docs | No: no client selection on these unions | F14 | W1 |
| League `GameViewerCan` flags false on archived leagues | No: selected, typed and contract-tested by field name, read by no component | `W:src/lib/graphql-fragments.ts:596-601`; `W:__tests__/lib/graphql-fragments.test.ts:44-45` | W1 |

### Task W1: Sync the schema (tier: cheap)

- [ ] **Step 1:** `git -C ../playground-backend status --porcelain -- src/main/resources/graphql` is empty, and `HEAD` equals `origin/main` after the merge.
- [ ] **Step 2:** `npm run schema:sync`.
- [ ] **Step 3: Verify.** For each `U` in `ReportGameResultResult ReportGameResultWithScoreResult ConfirmGameResultResult DisputeGameResultResult VoidGameResultResult RescheduleGameResult ForfeitGameResult RefreshTeamInstanceResult UpdateSeasonResult SetSeasonStatusResult DeleteSeasonResult CreateLeagueTeamResult UpdateLeagueTeamResult SetLeagueTeamCaptainResult DeleteLeagueTeamResult CopyTeamsFromPreviousSeasonResult CreateLeaguePlaceholderPlayerResult UpdateLeaguePlaceholderPlayerResult DeleteLeaguePlaceholderPlayerResult AddLeaguePlayerToTeamResult RemoveLeaguePlayerFromTeamResult SwapLeagueTeamPlayerResult RemoveLeaguePlayerResult`: `grep -A12 "^union $U =" schema.graphqls | sed '/^$/q' | grep -c LeagueArchivedError` = 1. The same check with `GroupArchivedError` for `CreateGroupPlaceholderPlayerResult UpdateGroupPlaceholderPlayerResult DeleteGroupPlaceholderPlayerResult RemoveGroupPlayerResult`. For `ReportGameIssueResult` the count is 0. `git diff --stat` shows only `schema.graphqls`.
- [ ] **Step 4: Commit** `chore(schema): sync schema.graphqls with backend after A2b-1`. Commit before Step 5, because the contract tests read `HEAD:schema.graphqls`.
- [ ] **Step 5:** `npm test 2>&1 | tee /tmp/wa2b1-unit.txt` and `npx tsc --noEmit 2>&1 | tee /tmp/wa2b1-tsc.txt` → pass.

### Task W2: W-A2b-1 ready gate (tier: cheap)

- [ ] `npm run lint` and `npm run build` pass. `npx playwright test 2>&1 | tee /tmp/wa2b1-pw.txt` (bare, three browsers) passes. `git diff main --stat` shows only `schema.graphqls`.
- [ ] **PR description:** The schema is generated from backend `main` after A2b-1. The client-visible changes, with "no client code calls them or reads the flags". No `.claudedoc` links; end with the Claude Code line.

---

## Later

Each with its reason for not being here (R9):
1. **A2b-2: archiving closes the books.** Cancel future league games, send one "league archived" notification per member, add the pre-archive summary, and decide whether archive completes active seasons (PO-A2b1-9, Q2). Future group games: the PO leans towards cancelling them, not final. *Reason:* the cancel sweep is only sound once this freeze stops new league games from appearing behind it. What A2b-2 must keep for D3 to stay deadlock-free (DB-M3, DS-M3):
   - **Cancel in id order:** lock the games to cancel with `findWithLockByIdInOrderByIdAsc` (or `select … order by id for no key update`) after the league flush. Never use a bulk UPDATE in index order: it deadlocks against core batch score edits, which lock in id order. *Open:* per-game through `GameLifecycleService` (events, hooks) or one bulk statement. Not decided here.
   - **No `REQUIRES_NEW` or gated league method from the archive transaction.** A `REQUIRES_NEW` share lock would wait on its own suspended outer transaction until `lock_timeout`.
   - **Load seasons after the league flush** if archive completes them.
   - **The sweep and the season completion call internal, ungated methods**, never the `setSeasonStatus` / `cancelGame` entry points. A gate there would read ARCHIVED and refuse the archive's own sweep.
   - A2b-1's race fixtures use past games so the sweep leaves them alone; revisit `archiveInFlight_confirm_…` if the sweep's scope changes.
2. **A2b-3: core game writes** on a game of an archived league or group: score edits, `updateGame`, `deleteGame`, start/end, finalize/unfinalize, cancel, roster. Core cannot see league status, its unions cannot carry league errors, and its hooks run after the game lock, so it needs a core SPI taken before `findWithLockById` and a core archived error. *Reason:* a different module boundary and its own design. Constraints carried into its plan:
   - **The SPI is implemented in `league` by `OwnerArchiveGate`.** `findLeagueIdById` becomes a two-column owner projection (`leagueId`, `groupId`), and the gate gains the group branch (DS-I2).
   - **Decide the pre-authorization lock filter once** for league and core game writes: the role pre-filter or the cached-attribute variant (O-A2b1-1, DB-I1). The exposure grows there, since score edits are high-frequency and any game participant may call them.
   - **Decide the core archived error** (for example `GameOwnerArchivedError{ownerType}`), and whether league game writes switch to it or keep `LeagueArchivedError`. The client maps both to the same copy (DS-M7).
   - **Gate core entry points only** (R2), so A2b-2's internal cancel is not refused.
   - The core `GameViewerCan` flags (cancel and the rest) go with it.
3. **Top-level errors for race losers and lock timeouts** (O-A2b1-6). *Reason:* one `GraphQLExceptionAdvice` decision for all archive paths.
4. **League admins' manager rights over archived leagues' games** (`LeaguePrincipalAttributeContributor` does not filter archived leagues). *Reason:* it is A2b-3's authorization half.
5. **League Rule 0 and Group Rule 0 read steps** on season, team, player, schedule and group-player writes, and moving the pre-authorization input checks after authorization (O-A2b1-2). *Reason:* it changes strangers' answers on active owners, beyond the freeze.
6. **Hardening:** `@Column(name = "league_id", updatable = false)` on `Game.leagueId` (D3 relies on F1). *Reason:* behaviour-neutral, core module.
7. **`refreshTeamInstanceFromTeam` writes `team_instance` without the game lock** (O-A2b1-5). *Reason:* pre-existing, unrelated to archive.
8. **Leaving takes you off the player list**, and the operator takedown for placeholder names (Q1; PM §6), with A2c (exits and roles) and the operator path. *Reason:* product calls that apply to active leagues too.
9. **`withdrawFromOccurrence` on an archived group's games** (`OccurrenceRsvpServiceImpl.java:204-221` checks membership and SCHEDULED, not the series' ENDED state, and still promotes and notifies waitlisted users): decide with A2b-2's group-games question (DS-M4). *Reason:* the group-games question is open.
10. **`League.viewerCan` (I2 phase 2) must be false for writes on ARCHIVED.** Until then a client gates admin UI on `League.status`, because `viewerIsAdmin` stays true (DS-M4). *Reason:* that field does not exist yet.
11. **Whether only captains may report** (Q3). *Reason:* a policy change, outside this PR's "no Cerbos edit".
12. Carried from plan-A2a Later: series lock order in `archiveGroup`, the revoke-reason column, the email branches that throw `UnsupportedOperationException`, and the client invite UI.

## Self-review notes

- **Spec coverage.**
  - PM 4's "After archive" table: report, confirm and dispute → T1–T2; forfeit, reschedule and schedule → T3; seasons, teams, rosters and players → T4–T6.
  - Score edits → Later 2 (A2b-3, by the split). Game issues stay open → T1 guard and `reportGameIssueResult_staysOpen`.
  - Brief rulings: R1 → D1 and the table. R2 → F5, D1, and the T5–T6 guards. R3 → D2, D3, F1–F4. R4 → D4, F18 and the per-task "notX" and parity tests. R5 → D6, T7. R6 → D7, T4. R7 → T8. R8 → the race rows in T1–T6 and T8, plus O-A2b1-4. R9 → Later.
  - Brief extras: the mutation table, the `SchemaConventionsTest` rows (T1–T6, T8), Q1–Q3, Review Focus.
  - Every review finding is in "Rulings on review findings".
- **Interfaces between tasks.**
  - T0 produces `OwnerArchiveGate` (field `ownerArchiveGate`).
  - T1 adds `lockArchived(OwnerType, Long)`, `lockLeagueOfGame(Long)`, `GameLeagueLock` (`NONE`, `requireLockedFor`) and `GameRepository.findLeagueIdById`. It also produces the `competitionWriteUnions_carryLeagueArchivedError` list, `ArchiveRaceSupport` (`waiterBehind`, `waiterBehindThenProbe`, `assertGameRowFree`), the freeze and race test classes with their `competition(...)` builders, and the `scheduleGame` start overload.
  - T2 and T3 consume `lockLeagueOfGame`. T3–T6 and T8 consume `requireNotArchived(OwnerType, Long)`, and T4 also consumes `lockArchived`.
  - Every task that adds a race row consumes `ArchiveRaceSupport`.
- **Order and dependencies.** T0 → T1 → T2 → T3 → T4 → T5 → T6. T7 needs T1. T8 needs T1 (the test classes and support) and can be dropped cleanly. T9 runs last. No task's race test depends on a later task.
- **Gate counts.**
  - Main files: 1 rename, 0 created, 25 modified (18 Java + 7 SDL).
  - Calls: 7 each of `lockLeagueOfGame(`, `requireLockedFor(` and `leagueLock.archived()`; 30 `requireNotArchived(` (19 with `OwnerType.LEAGUE`); 1 `lockArchived(`; 4 `.lockArchivedForShare(`.
  - Producers: 45 `new *ArchivedError`. Unions: 27 gain a member. Queries: 1 new `@Query`, 0 new lock statements.
- **Authorization facts.** Every "who gets what" cell and every role-denial guard was re-derived from F18. The member guards sit on confirm (T2) and on admin-only writes (T3–T6). The member report tests expect `LeagueArchivedError` on an archived league and a state error on an active one.
- **Review Focus.** Every listed test is in a task's Step 1.
- **Commit greenness.**
  - T0 is green by construction (a rename). Each later task lands its union members with their producers and catches, and its race rows with the lock they pin.
  - T1–T3 stub `lockLeagueOfGame` in `setUp` (F16) and extend the `InOrder` tests they touch. T3 rewrites `leagueArchived_throwsLeagueArchived`.
  - T1 moves the A2a race helpers and keeps `ArchiveJoinRaceIntegrationTest` green.
  - W1 commits the schema before the contract tests read it.
