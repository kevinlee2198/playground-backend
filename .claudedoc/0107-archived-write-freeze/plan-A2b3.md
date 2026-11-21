# 0107 Backend A2b-3 + Client W-A2b-3: An Archived League's Games Can't Be Changed — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **No DB change.** Nothing here needs a V1 edit. Every new query reads `game`, `team_instance` or `individual_participant` by primary key or by an indexed foreign key, and every lock goes through the existing `LeagueRepository.lockArchivedForShare` / `GroupRepository.lockArchivedForShare`. No Cerbos policy changes: the "read-only" answer is decided in the service, as in A2b-1. The PR says **"No DB change"**. If a task finds it needs one, it stops and reports BLOCKED (O-A2b3-0).

**Goal:** Once a league is archived, its games can't be changed either.
- **Decided by the product owner (2026-11-18):** on a game of an archived league, nobody can change its time or place, delete it, start it, end it, cancel it, or change who is on it. Adding photos and video still works.
- **Our defaults, which the product owner may change** (Product-owner decisions):
  - Also refused: editing the game's other details, editing its score or players' stats, marking its results final or reopening them, and sending new invitations to it.
  - Still allowed: removing photos and video, reporting an issue with the game, answering an invitation you already had, an organizer withdrawing an invitation, and managing the game's co-organizers.
- The game page stops offering the buttons for refused actions, including "Leave team" and "Leave game", which today's app shows to every player (client task W2).
- A refused action answers "this game is read-only: its league or group is archived". It never says which league or group: someone who can see the game but not its league learns only that the game is frozen.
- **Groups, last (Task 9, droppable):** the same rule for a game of an archived group; and nobody can create a game series in an archived group or open a game from one of its series, which closes the gap found in #177. **Without Task 9 the PR changes nothing for groups:** a game of an archived group can still be edited, scored and re-rostered, and the #177 gap stays open.
- A game that was being played when its league was archived stays "in progress", because ending it is refused (Q1 recommends letting its organizers end it).
- W-A2b-3 syncs the schema and hides the two "Leave" buttons when leaving is refused.

**Architecture:**
- **A core gate behind a core SPI.** Core owns `GameParentArchiveLookup` (`J:core/service/`). It has two methods: lock and read the archived state of some leagues and groups, and read it without locks for display. A game's **parent** in this plan is its League or Group. ("Owner" is not used for it: in this API a game's owner is a person, `GameRole.OWNER`.) `OwnerArchiveGate` (league module) implements the SPI through its existing `lockArchived` / `archivedIds`. Core never names a league type, so `ModularityTests` stays green; the dependency still points league → core, as with `GameLeagueAccessLookup` (D2).
- **One core component does the locking:** `GameWriteGate` (`J:core/service/`, public, also used by `statistic`).
  - `lockParentsOf(gameIds)` reads each game's `league_id` / `group_id` with one unlocked scalar query.
  - It then share-locks the parents through the SPI: leagues, then groups, each in ascending id order.
  - It returns a `GameParentLock` that remembers each game's parent and which games are read-only.
  - It runs **first** in every gated entry point, before any game, team-instance or other row lock (D3).
- **One switch point for every default:** `GameWriteGate.REFUSED_WHEN_PARENT_ARCHIVED`, an `EnumSet<GameWriteKind>` (`EDIT, DELETE, START, END, CANCEL, FINALIZE, UNFINALIZE, SCORES, STATS, ROSTER, INVITE`). The gate refuses only the kinds in the set, and the viewer flags read the same set (D2, D6). One kind has no flag of its own: SCORES. D6's table says what the app checks for it.
- **Answer order, A2b-1's:** not found → permission → read-only → state. The read-only answer is raised after the permission check, from the lock taken first (D4).
- **One error type,** `GameReadOnlyError { message, gameId }`, modelled on `ChatRoomReadOnlyError`, owned by `common` so core and statistic can both return it. It joins 40 unions (20 core, 20 statistic). It names neither the league nor the group (D5).
- **Viewer flags at their one place:** `GameCapabilityServiceImpl.toCapabilities` turns off every refused flag on a read-only game, from an unlocked display read through the SPI. A new flag `GameViewerCan.leave` covers leaving. League admins keep their manager rights at the source (D6).
- **Groups last.** Until Task 9 the SPI's group half locks nothing and answers "not archived", so group games behave as today. Task 9 lights it up **together with** a reorder of the three group paths that call gated core methods while holding series locks (materialize, withdraw, a member's departure): they take the group share lock before any series lock. Shipping one without the other deadlocks against `archiveGroup` (D9).

**Tech Stack:** Java 25, Spring Boot 4.1.1, Spring GraphQL, Spring Modulith 2.0.3, Spring Data JPA / Hibernate 7, PostgreSQL 18, Cerbos 0.50, JUnit 5 + Mockito + AssertJ. Client: Next.js 16, Vitest, Playwright.

**Spec and sources:**
- The controller's brief `.superpowers/sdd/plan-A2b3/planner-brief.md` (rulings R1–R10, PD-1…PD-5, the product owner's calls of 2026-11-18).
- `plan-A2b2.md` "Later" 3 and 4 and open issue O-A2b2-2; `plan-A2b1.md` "Later" 2 and 4, O-A2b1-1, PO-A2b1-2; `a2-product-recommendations.md` decision 4 and "Other things noticed".
- Code map `.superpowers/sdd/plan-A2b3/inventory-a2b.md` (backend `ba2b95a2`; a guide only: every line this plan relies on is re-verified in "Verified facts").
- The two plan reviews of 2026-11-18, `a2b3-plan-db-review.md` (DB-*) and `a2b3-plan-design-review.md` (DS-*), every finding accepted under the controller's rulings (Self-review notes, "Plan reviews").
- **Line numbers: backend `6a258024`, client `e186bde`.** If a range has moved, locate the code by name.

**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, `W:` = client repo root.

## Global Constraints

- **Branches.** Backend: worktree `/home/kevinlee/workspace/playground/playground-backend-a2b3`, branch `feature/0107-a2b3-archived-game-writes` from `main` @ `6a258024`. Client: `0107-archived-write-freeze/w-a2b3` from client `main` (currently `e186bde`, which already carries W-A2b-1 and W-A2b-2).
- **PR #178** (`fix/0108-subscription-lost-push`, unmerged) changes `GameEventPublisherImpl`, `NotificationEventPublisherImpl`, `ChatEventPublisherImpl` and adds a GraphQL interceptor. **This plan touches none of those files.** If #178 merges first, rebase; no conflict is expected.
- **Logs** go under `.superpowers/sdd/plan-A2b3/`. Any implementer-rules file the controller issues for this plan binds every backend task.
- **TDD.** Write the failing test first and watch it fail; the report states the RED result. A test that passes before the change is a *guard*, and its run is recorded.
  - **RED compiles only with the signature changes.** A constructor gains `GameWriteGate` in `GameLifecycleServiceImpl`, `GameServiceImpl`, `GameParticipantServiceImpl`, `GameInvitationServiceImpl`, `GameCapabilityServiceImpl`, and `AbstractStatisticService` with its ten subclasses. There, the RED step adds the parameter unused, so the tests compile and fail on behaviour.
  - **Every unit test class that builds one of these services stubs the gate in `setUp`**, because Mockito answers `null` for a record (F28): `when(gameWriteGate.lockParentsOf(anyCollection())).thenAnswer(inv -> GameParentLocks.writable(inv.getArgument(0)))`. `GameParentLocks` is a **test support class** (`T:core/service/GameParentLocks.java`, public, created in Task 1; R5): `writable(Collection<Long>)` returns a lock with those games, no parent, none read-only. No production code calls it. It covers any game whose fixture has no league or group. A fixture game with a league stubs its own lock: `new GameParentLock(Map.of(id, new GameParent(leagueId, null)), Set.of())`.
  - **It also stubs every pre-read that the method under test now calls** to return the fixture's game id (DS-I3.4): `teamInstanceRepository.findGameIdById`, `teamInstanceRepository.findGameIdsByIdIn`, `individualParticipantRepository.findGameIdsByIdIn`. Unstubbed, they return empty, and `requireCovers` then throws on every existing test that loads a game.
- **Editing.** Use Edit/Write for source; no `sed -i`, heredocs, scripts or redirection into source. Never `git stash`.
- **Logging.** No new log statement. The read-only answer is not logged (A2b-1's rule).
- **No migration, no Cerbos edit, no notification** (D8). `git diff main -- cerbos/policies src/main/resources/db src/main/java/com/wilton/playground/notification` stays empty.
- **Module edges unchanged.**
  - `core` gains only core-owned types (`GameParentArchiveLookup`, `GameWriteGate`, `GameWriteKind`, `GameParentRow`, `GameParentLockMismatchException`).
  - `league` implements the SPI through `core :: service`, which `J:league/package-info.java` already allows.
  - `statistic` calls `GameWriteGate` through `core :: service`, which `J:statistic/package-info.java` already allows.
  - The new exception and error DTO live in `common`.
  - **No `package-info.java` is edited.** `ModularityTests` is the check.
- **Locks.** No new lock statement.
  - Parent rows are locked only through `OwnerArchiveGate.lockArchived` (→ the two existing `lockArchivedForShare`).
  - Games, team instances and series keep the locks they take today; nothing gains a game lock it does not already take. **[T9]** Three group paths take the group share lock *earlier*, through the same method.
  - No `@Lock`, `FOR UPDATE`/`for share` text, `isolation =`, `@Modifying` or `REQUIRES_NEW` is added **under `src/main`** (C12). Test helpers may hold raw locks, as the race harness always has: `assertTeamInstanceRowFree`, `assertSeriesRowFree`, `GROUP_ROW_LOCK` and Task 2's raw-update holder.
  - The two new `@Query` are unlocked JPQL scalar reads.
- **Gate entry points only (R2).** `GameWriteGate.lockParentsOf` is called only from D1's 26 entry-point methods, through 23 call sites.
  - Never from `cancelForOwnerArchive`, `finalizeForConfirmedResult`, `unfinalizeForVoidedResult`, `createGame`, `createGuestParticipant`, `GameMediaService`, `GameMemberService`, hooks or listeners.
  - An internal caller that reaches a gated method must already hold the parent lock, or hold no other row lock (D7, O-A2b3-3).
- **Nothing written in Tasks 1–8 names a group, a group lock or a plan task** (DS-M4, C5, C6). Every SDL sentence, Javadoc, comment and test name written in Tasks 1–8 speaks of the Game's **League** only:
  - **Javadoc in League-only form until Task 9:** `GameRepository.findWithLockById`'s lock-order line, `OwnerArchiveGate`'s class Javadoc, the SPI's `lockArchived`, `GameWriteGate`, and `ArchiveRaceSupport`'s class Javadoc.
  - **The SPI's group half** is described by its behaviour ("a game of a group is never refused"), with no reference to a task or a plan.
  - **The invariant's "before any series row lock" clause** arrives with Task 9, where it becomes true. Until then the invariant says "before any game or team-instance row lock".
  - **Guard names are neutral** (`…_stillStarts`, `…_flagsUnchanged`, `…_locksNoGroup`), and no code comment says a test will be replaced. Task 9 still replaces them.
  - **Task 9 widens each of these**, and its file list names every line it widens.
  - The error *message* is generic from Task 1 ("its league or group is archived"); it is true in both variants.
- **Git.** Stage explicit paths; never `.claudedoc/`. One commit per task: `git commit -m "<subject>" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"` (use the attribution line the session gives, if it differs). PR bodies never link `.claudedoc` and end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`. "Deployed" means merged to `main` and pulled. **The PR is squash-merged**: its intermediate commits never reach `main` (O-A2b3-11).
- **Backend `CLAUDE.md`.**
  - `@Autowired` constructors; no wildcard imports or inline FQNs.
  - Unit tests use `MockitoAnnotations.openMocks(this)`, `@Nested` and AssertJ.
  - Controller tests extend `AbstractGraphQlTest`. Integration tests extend `AbstractIntegrationTest` with real Cerbos. Repository tests extend `AbstractDataJpaTest`.
  - `@Query` only where a derived query cannot express it: here two scalar projections.
- **Client.** Follow `W:CLAUDE.md`: Vitest with the existing helpers only (`fireEvent`, no new packages); invoke `/vercel-react-best-practices` and `/web-design-guidelines` before writing UI code; capture test output to a file; run bare `npx playwright test` once before ready.
- **Merge order: not lockstep.** A2b-3 merges, `../playground-backend` is pulled to `main`, then W-A2b-3 runs. The unmodified client keeps working against the new backend (W-A2b-3 table).

## Decisions

**D1: Every write that targets a game, and its fate (R1).** Nothing is gated that is not in this table, and nothing in it is left without a fate. "Kind" is the `GameWriteKind` the gate checks (D2). S = parent share lock (`for share` through `OwnerArchiveGate.lockArchived`); FNKU = `FOR NO KEY UPDATE` (Hibernate's `PESSIMISTIC_WRITE` on PostgreSQL); PW = `GameResultRepository.findWithLockById`. Line numbers at `6a258024` (F1–F12).

| # | Entry point | Service method (`path:line`) | Locks today, in order | Who may call today (Cerbos, F13) | Fate | Kind | Source |
|---|---|---|---|---|---|---|---|
| C1 | `createGame` (`GameController.java:191-201`) | `GameServiceImpl.createGame` `:355-398` | none (insert) | any user | **n/a**: a new game has no parent (`CreateGameInput` carries no league or group, F11) | — | — |
| C2 | `updateGame` `:203-217` | `GameServiceImpl.updateGame` `:400-452` | game FNKU `:404-406` | `game:update`: owner, editor, group admin, league admin | **Refused** (whole mutation) | EDIT | PO (time, place); default for the other fields (PO-A2b3-10, Q2) |
| C3 | `deleteGame` `:219-229` | `deleteGame` `:454-475` | game FNKU `:459` → cascade | `game:delete`: owner only (no game-scope enricher, `:465-471`) | **Refused** | DELETE | PO |
| C4 | `startGame` `:304-313` | `GameLifecycleServiceImpl.startGame` `:72-90` | game FNKU | `game:start`: owner, editor, group/league admin | **Refused** | START | PO |
| C5 | `endGame` `:315-324` | `endGame` `:92-116` | game FNKU | `game:end`: same | **Refused** | END | PO (Q1 asks whether to allow it) |
| C6 | `finalizeGameResults` `:326-335` | `finalizeGameResults` `:118-130` | game FNKU | `game:update` | **Refused** | FINALIZE | PD-1 default (Q4) |
| C7 | `unfinalizeGameResults` `:337-346` | `unfinalizeGameResults` `:132-140` → `unfinalize` `:164-172` | game FNKU → `GameResultFinalizationHook`: game_result PW | `game:update` | **Refused** | UNFINALIZE | PD-1 default (a void in effect, PO-A2b1-2) |
| C8 | `cancelGame` `:348-362` | `cancelGame` `:174-198` | game FNKU | read, then `game:cancel`: owner, editor, group/league admin | **Refused** | CANCEL | PO |
| P1 | `addGameParticipant` (team) (`GameParticipantController.java:154`) | `GameParticipantServiceImpl.createTeamInstance` `:305-328` | none (unlocked game load, inserts) | `team-instance:create`: owner, editor, group/league admin | **Refused** | ROSTER | PO |
| P2 | `addGameParticipant` (individual) | `createIndividualParticipant` `:177-201` | none | `individual-participant:create`: owner, editor, admins; any user on a PUBLIC game not FINALIZED; an accepted invitee on PROTECTED/PRIVATE | **Refused** | ROSTER | PO |
| P3 | `addGameParticipants` (teams) `:185` | `createTeamInstances` `:330-365` | none | as P1 | **Refused** | ROSTER | PO |
| P4 | `addGameParticipants` (individuals) | `createIndividualParticipant`, one transaction per user (controller loop) | none | as P2 | **Refused** (the first refusal answers) | ROSTER | PO |
| P5 | `updateGameParticipant` (team) `:234` | `updateTeamInstance` `:367-415` | scalar TI → game `:372-374`, game FNKU `:375-377` | `team-instance:update`: owner, editor, admins | **Refused** | SCORES if `metadata` is given; ROSTER if `name`, `description` or `userIds` is | PD-1 default; PO |
| P6 | `updateGameParticipant` (individual) | `updateIndividualParticipant` `:533-570` | none | owner, editor; the participant self while not FINALIZED | **Refused** | SCORES | PD-1 default |
| P7 | `updateGameParticipants` (teams) `:265` | `updateTeamInstances` `:417-487` | scalar TIs → games `:424`, games FNKU in id order `:426` | as P5, for every item (input capped at 20, F30) | **Refused** (whole batch) | per item, as P5 | PD-1 default; PO |
| P8 | `updateGameParticipants` (individuals) | `updateIndividualParticipants` `:572-625` | none | as P6 (no input cap, F30) | **Refused** (whole batch) | SCORES | PD-1 default |
| P9 | `addUserToTeamInstance` `:312` | `addUserToTeamInstance` `:792-814` | team_instance FNKU (`lockTeamInstanceForRosterAction` `:895-912`) | `team-instance:add_user`: owner, editor, admins; **any user** on a PUBLIC game not FINALIZED; an accepted invitee | **Refused** | ROSTER | PO |
| P10 | `addUsersToTeamInstance` `:328` | `addUsersToTeamInstance` `:816-843` | same | same | **Refused** | ROSTER | PO |
| P11 | `addGuestToTeamInstance` `:344` | `addGuestToTeamInstance` `:243-257` | team_instance FNKU `:246-248` | `game:update` | **Refused** | ROSTER | PO |
| P12 | `removeUserFromTeamInstance` `:360` | `removeUserFromTeamInstance` `:845-857` | team_instance FNKU | `remove_user`: owner, editor, admins; a team member removing self while not FINALIZED | **Refused** | ROSTER | PO (Q3 confirms the self-leave case) |
| P13 | `removeUsersFromTeamInstance` `:376` | `removeUsersFromTeamInstance` `:859-877` | same (none for an empty input, `:863-865`) | same | **Refused** (an empty input stays a no-op) | ROSTER | PO |
| P14 | `removeGameParticipant` (individual) `:392` | `deleteIndividualParticipant` `:627-658` | none | owner, editor, admins; self while not FINALIZED | **Refused** | ROSTER | PO (Q3) |
| P15 | `removeGameParticipant` (team) | `deleteTeamInstance` `:699-727` | none | `team-instance:delete`: owner, editor, admins | **Refused** | ROSTER | PO |
| P16 | `removeGameParticipants` (individuals) `:416` | `deleteIndividualParticipants` `:660-697` | none | as P14 (no input cap, F30) | **Refused** | ROSTER | PO |
| P17 | `removeGameParticipants` (teams) | `deleteTeamInstances` `:729-764` | none | as P15 (no input cap, F30) | **Refused** | ROSTER | PO |
| I1 | `sendGameInvitation` (`GameInvitationController.java:98`) | `GameInvitationServiceImpl.sendInvitation` `:85-107` | none | `game:send_invitation`: owner, editor | **Refused** | INVITE | PD-5 default (it invites someone into the game) |
| I2 | `sendGameInvitations` `:122` | `sendInvitations` `:109-147` | none | same | **Refused** (before any item) | INVITE | PD-5 default |
| I3 | `acceptGameInvitation` `:148` | `acceptInvitation` `:202-211` | none | the invitee | **Allowed** | — | PD-5 default: answers an invitation already held; joining stays refused (P2, P9) |
| I4 | `declineGameInvitation` `:163` | `declineInvitation` `:213-219` | none | the invitee | **Allowed** | — | PD-5 default: shrinks |
| I5 | `cancelGameInvitation` `:178` | `cancelInvitation` `:237-262` | none | `game:cancel_invitation`: owner, editor | **Allowed** | — | PD-5 default: shrinks |
| E1–E3 | `addGameEditor` / `removeGameEditor` / `transferGameOwnership` (`GameMemberController.java:91, 103, 115`) | `GameMemberServiceImpl` `:48, 76, 103` | none | owner | **Allowed** | — | default (PO-A2b3-11): once the game is frozen, an editor can only add or remove media |
| M1–M7 | `addGameMediaLink`, `deleteGameMedia`, `startLivestream`, `endLivestream`, `updateLivestream`, `livestreamHeartbeat`, `confirmGameMediaUpload` (`GameMediaController.java:194-292`) | `GameMediaServiceImpl` `:127-279` | none | `game_media` rules | **Allowed** | — | PO (adding photos and video); PD-3 default for removing and editing |
| S1–S20 | `save<Sport>Stats` and `save<Sport>StatsBulk`, 10 sports (`J:statistic/controller/*`) | `AbstractStatisticService.convertSaveRequestsToEntities` `:154-226` | none (games read unlocked, `:311`) | per-sport `*_stats:create/update`: owner, editor, admins; participants by stat-entry mode | **Refused** | STATS | PD-1 default |
| L1 | `reportGameIssue` (league) | `GameIssueReportServiceImpl` | none | members | **Allowed** | — | earlier decision (A2b-1) |
| L2 | the nine A2b-1 league game writes: five result writes, `rescheduleGame`, `forfeitGame`, `refreshTeamInstanceFromTeam`, `createScheduledGame(s)` | `GameResultServiceImpl`, `LeagueScheduleServiceImpl` (`:142-198, 202-222, 310-351`) | league S → game → game_result (refresh: league S → team_instance) | league roles | **Already refused** (`LeagueArchivedError`), unchanged | — | A2b-1 |
| G1 [T9] | `createGameFromSeriesOccurrence` | `GameFromSeriesServiceImpl.createGameFromSeriesOccurrence` `:98-131` | series FNKU (`SeriesAccess.lockAsMember`) → game insert → participants (P2) | any group member | **Refused** with `GroupArchivedError` | — | PD-4 default (#177 gap) |
| G2 [T9] | `createGameSeries` | `GameSeriesServiceImpl.createGameSeries` `:262-298` | none (insert); unlocked `requireActive` `:272` | group admin | **Refused under the group share lock** (today unlocked) | — | PD-4 default (#177 gap) |
| G3 [T9] | `withdrawFromOccurrence` | `OccurrenceRsvpServiceImpl.withdrawFromOccurrence` `:203-222` | series FNKU → occurrence_rsvp FNKU → P14 / P12 / P2 | active member | **Refused** with `GroupArchivedError` | — | PD-5 default (roster); A2b-1 Later 9 |
| G4 | `upsert/removeOccurrenceRsvp`, `upsert/removeStandingRsvp` | `OccurrenceRsvpServiceImpl`, `StandingRsvpServiceImpl` | series FNKU | members | **Already refused** once the series is ENDED (decided under the series lock, `:359-361`; `StandingRsvpServiceImpl.java:112-113`), unchanged | — | PD-5: an intent on a series occurrence, not the game's roster |
| J1–J6 | jobs and listeners | see D7 | — | — | **Left alone** | — | D7 |
| X1 | `cancelForOwnerArchive` (both archives) | `GameLifecycleServiceImpl` `:200-219` | game FNKU in id order | internal | **Never gated** (R2) | — | R2 |
| X2 | `finalizeForConfirmedResult`, `unfinalizeForVoidedResult` (league confirm / void) | `:142-162` | game FNKU, already behind A2b-1's league S | internal | **Not gated** | — | R2 |
| X3 | `createScheduledGame` → `createGame` + P1 | `LeagueScheduleServiceImpl.java:142-198, 377-386` | league S (its gate, `:151`) → game insert → P1 | internal | P1's gate re-locks the league already held: a no-op that answers "writable" | — | D7 |
| X4 [T9] | materialize → P2, `createGuestParticipant` | as G1 | series lock first today | internal | **Reordered in Task 9**: group S before the series lock | — | D9 |
| X5 [T9] | withdraw → P14 / P12 / P2 | as G3 | series lock first today | internal | **Reordered in Task 9** | — | D9 |
| X6 | `deleteStatistics` (`AbstractStatisticService.java:228-284`) and the ten `deleteStats` | — | — | **no caller** | **n/a** (dead code; flagged, not removed) | — | — |
| X7 [T9] | `leaveGroup` / `removeGroupMember` → `OccurrenceRsvpServiceImpl.dropRsvpsForDepartedMember` → private `withdraw` → P14 / P12 / P2 (DB-C1) | `GroupMembershipServiceImpl.java:131-146, 150-165` → `OccurrenceRsvpServiceImpl.java:260-307, 420-450` | every ACTIVE series of the group FNKU in id order (`:261-262`) → occurrence_rsvp FNKU (`:302`) → core participant writes | the member, or a group admin | **Reordered in Task 9:** group S (lock only, **no refusal**) before the series locks. Leaving and being removed stay open on an archived group | — | earlier decision (PM decision 2, PO-A2b1-7) |

- **Counts.** 26 gated entry-point methods: `GameLifecycleServiceImpl` 5, `GameServiceImpl` 2, `GameParticipantServiceImpl` 16, `GameInvitationServiceImpl` 2, `AbstractStatisticService` 1 (it serves all 20 statistic mutations). Each takes the parent lock once, as its first lock, through 23 `gameWriteGate.lockParentsOf(` call sites: the four roster actions P9, P10, P12 and P13 share one, in `lockTeamInstanceForRosterAction`.
- **`updateGame` is refused whole**, description, visibility and stat-entry mode included. The product owner named time and place. Refusing only those fields would split one mutation by field for a game that is otherwise read-only. Q2 asks; the switch point is the EDIT kind.
- **`createGuestParticipant` is not gated.** No controller calls it (F8); its two callers are the group paths X4–X5, which Task 9 puts behind the group lock.
- **Cost if wrong:** one gate call and one catch per mutation, or one `GameWriteKind` in the set (D2).

**D2: The seam between modules: a core SPI, one core gate, one switch point (R2).**
- **Vocabulary (DS-I2).**
  - A game's **parent** is its League or Group.
  - A game is **read-only** when its parent is archived.
  - No new type, method or doc says "owner" for a League or Group. In this API a game's owner is a person (`GameRole.OWNER`, `transferGameOwnership`, Cerbos `game_owner`, `GameOwnershipResolver`).
  - The league module's existing `OwnerArchiveGate` / `OwnerType` keep their names: there, "owner" already means League or Group (the `Owner` interface).
- **How core calls out to the league module today (F14).** Through core-owned interfaces that the league module implements and Spring injects: `GameLeagueAccessLookup` and `GameGroupAccessLookup` (implemented by `LeaguePrincipalAttributeContributor`), and the hook lists `GameScoreEditHook`, `GameFinalizationHook`. The lookups are the shape reused here: one required bean, a narrow question, no league types in the signature. The hooks are not: they run after the game lock (R3).
- **The SPI** (`J:core/service/GameParentArchiveLookup.java`, new):
  ```java
  /**
   * Lets core refuse writes on a game whose League (its parent) is archived without depending on the module that
   * owns leagues. Implemented by the league module (OwnerArchiveGate).
   */
  public interface GameParentArchiveLookup {
      /**
       * Share-locks every League row in leagueIds, in ascending id order, until the caller's transaction ends, and
       * returns the archived ones, read from the locked rows. A missing row is not archived. A game of a group is
       * never refused: groupIds are not locked and none is reported archived. Call inside a transaction and before
       * the first game or team-instance row lock: an archive locks its league row first and its games after.
       * Re-locking a row this transaction already holds is a no-op.
       */
      ArchivedParents lockArchived(Set<Long> leagueIds, Set<Long> groupIds);

      /** The same answer read without locks: for display (GameViewerCan) only, never for a write decision. */
      ArchivedParents archived(Set<Long> leagueIds, Set<Long> groupIds);

      record ArchivedParents(Set<Long> leagueIds, Set<Long> groupIds) { /* Set.copyOf in the compact constructor */ }
  }
  ```
  This is the Task 1 text (League only, C5). **Task 9 rewrites both Javadocs:**
  - the interface's first sentence names "League or Group";
  - `lockArchived` reads "Share-locks every League row in leagueIds, then every Group row in groupIds, each in ascending id order, …";
  - the "a game of a group is never refused" sentence goes;
  - the invariant becomes "before the first game, team-instance or series row lock: an archive locks its parent row first, then its series (a group) and its games".
- **The implementation** is `OwnerArchiveGate` (`J:league/shared/security/OwnerArchiveGate.java`), which gains `implements GameParentArchiveLookup`:
  - `lockArchived`: for each league id in ascending order (`new TreeSet<>(leagueIds)`), `lockArchived(OwnerType.LEAGUE, id)` (`:59-64`, one `for share` per league). **[T9]** Then the same for groups. **Until Task 9 the group half locks nothing and returns no archived group.** Its Javadoc states that behaviour ("A game of a group is never refused: groupIds are neither locked nor reported archived."), with no reference to a task or a plan (C6).
  - `archived`: `archivedIds(OwnerType.LEAGUE, leagueIds)` (`:44-52`, one unlocked query). **[T9]** And `archivedIds(OwnerType.GROUP, groupIds)`.
  - A2b-1's `lockLeagueOfGame` / `GameLeagueLock` stay as they are. The nine league-side game writes (L2) keep `LeagueArchivedError`, which carries a `leagueId` their callers can already read. On A2b-1 Later 2's "switch or keep": **keep**.
- **The core gate** (`J:core/service/GameWriteGate.java`, new `@Component`, constructor `(GameRepository, GameParentArchiveLookup)`):
  - **The switch point** (DS-M2: FINALIZE and UNFINALIZE are separate):
    ```java
    public static final Set<GameWriteKind> REFUSED_WHEN_PARENT_ARCHIVED = Collections.unmodifiableSet(EnumSet.of(
            EDIT, DELETE, START, END, CANCEL, FINALIZE, UNFINALIZE, SCORES, STATS, ROSTER, INVITE));
    ```
    Write one line per constant naming its source: PO for EDIT (time, place), DELETE, START, END, CANCEL and ROSTER; PD-1 for FINALIZE, UNFINALIZE, SCORES and STATS; PD-5 for INVITE.
    - **This set is the single server-side switch point for every default.** Removing a kind lets that write through, and turns off the refusal of every viewer flag mapped to that kind (D6).
    - SCORES has no flag of its own: the app's score editor is gated on `update` (EDIT). So "allow scores" also needs a client change (D6, O-A2b3-12).
  - `public GameParentLock lockParentsOf(Collection<Long> gameIds)`:
    - Empty input → an empty lock, no query.
    - Otherwise one unlocked scalar read, `gameRepository.findParentsByIdIn(gameIds)`. This is new JPQL, `select g.id as id, g.leagueId as leagueId, g.groupId as groupId from Game g where g.id in :ids`, with the projection `J:core/repository/GameParentRow.java`.
    - Then `lookup.lockArchived(leagueIds, groupIds)`.
    - Then `new GameParentLock(parentsByGameId, readOnlyGameIds)`.
  - `public Set<Long> readOnlyGameIds(Collection<Game> games)`: display only. It reads the parent ids from the loaded games, calls `lookup.archived(...)`, and makes no call when no game has a parent.
  - `public record GameParent(Long leagueId, Long groupId) {}` (nested).
  - `public record GameParentLock(Map<Long, GameParent> parentsByGameId, Set<Long> readOnlyGameIds)` (nested; `Map.copyOf` / `Set.copyOf`):
    - `void requireCovers(Game game)` (DB-M2): throws `GameParentLockMismatchException` (`J:core/exception/`, `extends RuntimeException`, caught nowhere, so a top-level `INTERNAL_ERROR`) unless both hold:
      1. the pre-read holds `game.getId()`;
      2. its `leagueId` and `groupId` equal the loaded entity's.

      This is the A2b-1 `requireLockedFor` comparison, extended to groups. It fires only if a game was inserted, or its parent changed, between the pre-read and the load. Today neither happens: parent columns are written only at insert (F11). The transaction rolls back with nothing written. It is a dedicated type, not `IllegalStateException`, which `updateGame` maps to `InvalidDateRangeError` and "team is full" also uses (DS-M5).
    - `void requireWritable(Long gameId, GameWriteKind... kinds)`: throws `GameReadOnlyException(gameId)` when the game is read-only and the set holds any of `kinds`.
    - `void requireWritable(Map<Long, Set<GameWriteKind>> kindsByGameId)`: for batches. It throws for the **lowest** game id that is read-only and has a kind in the set (DS-M1).
  - `J:core/service/GameWriteKind.java` (new enum): `EDIT, DELETE, START, END, CANCEL, FINALIZE, UNFINALIZE, SCORES, STATS, ROSTER, INVITE`, each with a one-line Javadoc naming its mutations (D1's Kind column).
- **The pre-reads that give game ids without loading an entity:**
  - `TeamInstanceRepository.findGameIdById` / `findGameIdsByIdIn` (exist, `:47-52`).
  - **New** `IndividualParticipantRepository.findGameIdsByIdIn(Collection<Long>)` (JPQL `select distinct ip.game.id from IndividualParticipant ip where ip.id in :ids`).
  - A new `Game` that an internal caller inserted in the same transaction (X3, X4) is flushed before the pre-read. `Game` uses a sequence generator (`Game.java:45-46`), the flush mode is AUTO, and a JPQL query on `Game` auto-flushes it.
- **Why the gate reads the parent columns itself, and not the SPI:** `game.league_id` / `group_id` are core columns. The SPI is asked only about leagues and groups, so the league module never reads `game` for core.
- **Statistic** gets the gate through its constructor (`AbstractStatisticService` and its ten subclasses) via `core :: service`. Nothing else in statistic changes.
- **Rejected.**
  - A hook called after the game lock (the shape of `GameScoreEditHook`): it inverts the archive's parent → game order (R3).
  - Gating in the controllers: the lock must be inside the write's transaction.
  - One method per kind on the gate: eleven methods for one decision.
  - The SPI reading the game itself: the league module would read core's table.
  - **Extending `lockLeagueOfGame` to a two-column projection (A2b-1 Later 2's carried constraint, DS-M6):** it would leave the game → parent read in league. It is kept for the league-side writes only, and core does its own pre-read.
- **Cost if wrong:** four small core types, one exception and one implementing method pair.

**D3: Locks: the parent first, in share mode, before any other row (R3).**
- **The order, for every gated write:**
  1. The unlocked scalar pre-reads: the team-instance or participant → game id read where the input is not a game id, then the parent ids.
  2. The parent row(s), `for share`: leagues in ascending id order, then **[T9]** groups in ascending id order.
  3. The write's existing locks, unchanged.
  4. Its writes.
- **Every lock each gated shape takes, beside the two archives** (archives as merged at `6a258024`, F15). Series and game locks are `PESSIMISTIC_WRITE`, which renders `for no key update` (FNKU) on PostgreSQL (DB-M6.2).

| Shape | Entry points | Locks, in order |
|---|---|---|
| League archive | `archiveLeague` | league FNKU (versioned UPDATE) → invitation, invite_link rows → game FNKU, ascending id → season rows at commit |
| Group archive | `archiveGroup` | group FNKU (versioned UPDATE) → game_series FNKU, ascending id → invitation, invite_link rows → game FNKU, ascending id |
| A. one game, game lock | C2–C8, P5 | parent S → game FNKU → (C7: game_result PW in the unfinalize hook) → writes |
| B. several games, game locks | P7 | parents S (leagues ascending, then groups ascending) → games FNKU in ascending id → team metadata |
| C. team-instance lock | P9–P13 | parent S → team_instance FNKU (+ roster) → roster rows |
| D. no row lock | P1–P4, P6, P8, P14–P17, I1–I2, S1–S20 | parent(s) S → inserts, updates and deletes of child rows. Their FK checks take `FOR KEY SHARE` on `game` and on the row's other parents (`playground_user`, `team_instance`, `game_result` for audits); no archive locks any of them in a conflicting mode (DB-M6.3) |
| E. internal, league | X3 `createScheduledGame` | league S (its own gate) → game insert → team_instance inserts via P1, whose parent S is the same lock again (no wait) |
| F. [T9] materialize | G1 / X4 | Cerbos → **group S** → game_series FNKU → game insert → participants via P2 (group S again, no wait) |
| G. [T9] withdraw | G3 / X5 | Cerbos → **group S** → game_series FNKU → occurrence_rsvp FNKU → P14 / P12 / P2 (group S again) |
| H. [T9] create series | G2 | Cerbos → **group S** → game_series insert |
| I. [T9] departure | X7 | membership UPDATE → **group S** (lock only) → every ACTIVE game_series FNKU, ascending id → occurrence_rsvp FNKU → P14 / P12 / P2 (group S again) |

- **Why no pair is inverted.**
  - Every gated shape takes its parent row before any other row lock that an archive also takes, and only in share mode. Each archive takes exactly one parent row, first, in an exclusive mode. So in any pair, one side holds nothing the other needs when it starts waiting on the parent:
    - **Archive first.** The write waits on the parent's `for share` holding nothing the archive wants. Shapes A–D take no lock before it. Shapes E–H hold only that same parent row, which the archive cannot hold at the same time. Shape I holds its own `group_membership` row, which no archive touches.
    - **Write first.** The archive's UPDATE waits on the parent holding nothing: the parent row is its first lock.
  - **Several parents in one batch (shape B).** A batch on games of leagues L1 < L2 holds L1 S and waits on L2 S while L2's archive holds L2. That archive goes on to L2's games, which the batch does not hold (it locks games only after all parents), and to L2's invitations and seasons, which the batch never locks. The archive commits, then the batch reads L2 archived and refuses. An archive of L1 waits behind the batch on L1, holding nothing.
  - **What makes multi-parent batches safe is not the ascending order** (DB-M6.4). Three facts do: no writer takes two parent rows exclusively; an archive that is waiting on its UPDATE holds nothing; and PostgreSQL lets a new `FOR SHARE` pass a queued updater while only share lockers hold the row (A2a D4 interleaving 4). The order is kept because it would keep batches safe even if share lockers had to queue first-in, first-out. A game is never both a league's and a group's (`game_league_or_group_not_both`, F11), so "leagues, then groups" is a total order.
  - **Against other writers:** unchanged from today. The parent share lock adds no wait between two writers, and their game and team-instance order is as before. A2b-1's league-side writers take league S → game → game_result, the same order. Batch score edits still lock games in id order, so they get no new deadlock with each other (R3).
  - **`deleteSeason`** (league S → season → games via `SET NULL`) and **`updateLeague` / `updateGroup`** (parent row only) take the parent first too.
  - **[T9] Without the reorders in F, G and I,** a group path would hold one or more series rows and then take the group's share lock inside P2 / P12 / P14, while `archiveGroup` holds the group and waits for that series: a deadlock. That is why Task 9 lands the group half of the SPI and all three reorders in one commit (D9), and why the group half stays off until then.
- **A consequence for A2b-2's sweep (DB-M6.1).** While an archive holds its parent row, no gated writer can hold one of that parent's games, because it would hold the parent's share lock, which the archive's UPDATE excludes. A2b-1's league writers and core's internal steps are behind the same lock.
  - **For leagues, from Task 1 on:** the archive's ordered game lock no longer waits on any production writer. Its "k × 10 s" worst case (A2b-2 D3) now needs a raw holder, as in A2b-2's lock-timeout tests, which stay valid.
  - **For groups, only with Task 9 and its departure lock.** Until then `archiveGroup`'s game step still waits on core writers of group games, and A2b-2's bound stays live for groups.
- **What a gated write does behind an archive held longer than `lock_timeout` (10 s).**
  - Its `for share` fails with `PessimisticLockingFailureException` (SQLState `55P03`).
  - It gets a top-level `INTERNAL_ERROR` (no handler, O-A2b1-6). The field is absent from the response, not null: every gated mutation's result is non-null in the SDL. Nothing is changed, and a retry gets `GameReadOnlyError`.
  - An archive holds its row for its revokes, its id query, one UPDATE per cancelled game and its seasons. That is well under a second for hundreds of upcoming games (A2b-2 D3, estimated, not measured), so this case takes an archive of thousands of upcoming games.
  - Pinned once (Task 2), by its outcome: one top-level `INTERNAL_ERROR`, the field absent, nothing changed. The exception type and SQLState above are read from the code, not asserted by a test.
- **Cost for frequent writes (live score edits), and O-A2b1-1 decided.**
  - **Per gated write:** two extra statements, both primary-key reads: the parent pre-read and the `for share`. Writes addressed by a team-instance or participant id (P5–P17) take three, because the id → game read is new for some of them (DB-M6.5). Estimated at about 0.2–0.5 ms each on a local database. That is about 1–1.5 ms on a score-edit transaction that already makes Cerbos round trips and ownership reads (typically 5–20 ms). Not measured.
  - **On the league row:** each `for share` writes a lock-only `xmax` (one WAL record, the page dirtied), and two overlapping holders form a MultiXact. At human rates, say 10 live games each edited once a second, that is 10 share locks a second on one row. PostgreSQL handles thousands.
  - **Starving an archive or `updateLeague`:** new share lockers pass a queued UPDATE. With organic traffic the UPDATE fails only if share holders overlap without a gap for 10 s. At 10 edits a second, each holding about 15 ms, the row is free about 86 % of the time (e^−0.15), and busy periods last about 15 ms. A deliberate client is another matter (O-A2b3-1).
  - **Decision: the plain lock, for every gated write.** O-A2b1-1's two alternatives are rejected for core:
    - **(a) The role pre-filter** (skip the lock for a caller with no role on the game's league) cannot be used here. Core grants writes to people with no league role: anyone may join a PUBLIC game's team or field (P2, P9), a rostered player may leave it (P12), a participant may enter their own stats (S1–S20), and a game editor need not be a member. The fail-closed `IllegalStateException` would fire for all of them. Mirroring each action's Cerbos rule in a filter would couple the lock to policy rules in two modules.
    - **(b) The cached-attribute variant** (also counting captaincy) has the same flaw.
    - **And it would save nothing where the rate is high.** Score edits are manager-only (owner, editor, group or league admin), so the filter would take the lock for those callers anyway.
  - **The exposure that remains** is A2b-1's O-A2b1-1, now on core's endpoints too (O-A2b3-1).
- **No lock-free check is proposed.** Every gated write decides under the parent lock.
- **Rejected.**
  - Locking the parent after the game lock: it inverts the archive's order (R3).
  - Locking the parent in `FOR KEY SHARE`: it does not conflict with the archive's `FOR NO KEY UPDATE`, so it would not exclude it.
  - One combined `join … for share of` statement: new locking SQL, and it loads nothing the pre-read does not.
- **Cost if wrong:** a deadlock with an archive. Task 2's, Task 4's and Task 5's probe rows, and Task 9's group rows including the three-party rows, are the stop gates.

**D4: Answer order, and who learns what (R8).**
- **The order, as in A2b-1 D4:** not found → permission → **read-only** → state, then input checks after authorization, idempotent no-ops, and writes.
  - **"Not found"** is the method's existing read or existence check: `GameNotFoundError`, `TeamInstanceNotFoundError`, `ParticipantNotFoundError`, or the top-level `AccessDenied` that `getGameStrict` throws today.
  - **"Permission"** is its existing Cerbos check: a top-level `FORBIDDEN`, or `InsufficientGameRoleError` on `cancelGame`.
  - **Then** `parentLock.requireWritable(gameId, kind…)`.
  - **Then everything else:** FSM transitions (`InvalidGameStatusTransitionError`), date checks (`InvalidDateRangeError`), `validateUserExists` (`UserNotFoundError`), the stat-entry-mode check, `GameCompleteError` on invitations, "team is full", and the writes.
- **Input checks that run before authorization stay first** (A2b-1 O-A2b1-2):
  - the statistic module's "user is not in the game" and sport-type checks (`AbstractStatisticService.java:188-197, 324-326`);
  - `createTeamInstances`' "same game" check (`:337-341`);
  - `requireIndividualParticipationGame`'s participation-type check (`:223-232`).
- **The lock is taken first, the answer raised third.**
  - Each gated method's first statement takes the parent lock (D3), and the method holds on to the `GameParentLock`.
  - `requireCovers(game)` runs right after the entity load.
  - `requireWritable` runs right after the permission check.
- **Someone with no access to the game** gets the not-found or refusal answer they get today, before the read-only one. Every caller who passes a permission check can read the game: each grant needs a PUBLIC game, a role on it or on its parent, a roster place or an accepted invitation (F13).
- **Someone who can read the game but not its parent learns that the game is read-only.** Examples: a stranger who joined a PUBLIC game of an invite-only league, a rostered player who has left the league, an editor who is not a member.
  - They learn it from the error, and from the viewer flags (D6) that R6 requires to be false.
  - **The error names neither the parent's type nor its id** (D5), and `Game.league` / `Game.group` stay null for them. This follows `ChatRoomReadOnlyError`, which also names no league.
  - Recorded as O-A2b3-2 and PO-A2b3-12.
- **Batches** (P7, P8, P16, P17, I2, S1–S20) are refused whole when any game in them is read-only. That matches their all-or-nothing authorization (`assertBatchPermitted`).
  - The error names the **lowest** read-only game id in the batch, through `requireWritable(Map<Long, Set<GameWriteKind>>)` (DS-M1).
  - The statistic loop is split for this (Task 7): every request's Cerbos check first, then one `requireWritable` over all of them, then the entity builds.
- **Cost if wrong:** moving one call per method.

**D5: The error, and the unions that gain it (R5).**
- **SDL** (`G:errors.graphqls`, right after `ChatRoomReadOnlyError` `:106-109`, DS-I2):
  ```graphql
  """
  This Game is read-only because its League is archived. The error names the League nowhere: read Game.league,
  which is null for a viewer who cannot read it.
  """
  type GameReadOnlyError implements Error {
    message: String!
    gameId: ID!
  }
  ```
  - Task 9 widens the description to "its League or Group is archived … read Game.league or Game.group, which are null …".
  - **Not an `AuthorizationError`:** the caller is authorized; the game is frozen.
  - **Not in `archivedErrorDocs_areGeneric`'s list** (`SchemaConventionsTest.java:832-842`). That test pins how the descriptions of `LeagueArchivedError`, `GroupArchivedError` and `OrganizationArchivedError` end, and this is a read-only error, like `ChatRoomReadOnlyError`, which the test does not list either. The description's own form is pinned by Task 1's `gameReadOnlyError_namesOnlyTheGame` (DS-I3.2).
  - **The message** is user-readable, because today's app shows it as is (W-A2b-3): `"Game 12 is read-only: its league or group is archived"`.
- **Java:**
  - `J:common/exception/GameReadOnlyException.java` (`RuntimeException`, `getGameId()`, the message above).
  - `J:common/controller/dto/error/GameReadOnlyError.java` (`public record GameReadOnlyError(String message, Long gameId) {}`).
  - Both sit beside `GameNotFoundException` / `GameNotFoundError`. They live in `common` so that the statistic controllers can return the error without a new module edge: statistic may not use `core :: controller.dto.error`, and it already imports `common.controller.dto.error.GameNotFoundError`.
  - The union member resolves by class name, like every `common` error (`everyDefaultResolvedAbstractTypeResolvesEachMember`).
- **Every catch:** `catch (GameReadOnlyException e) { return new GameReadOnlyError(e.getMessage(), e.getGameId()); }`, placed after the not-found catch.
  - `GameController.handleLifecycleTransition` (`:364-372`) gains it once, for C4–C7.
  - `sendInvitations`' per-item `catch (Exception e)` (`GameInvitationServiceImpl.java:131-139`) would swallow it, so the gate is raised before that loop.
- **The 40 unions that gain `| GameReadOnlyError`:**
  - **Core 20:** `UpdateGameResult`, `DeleteGameResult`, `StartGameResult`, `EndGameResult`, `FinalizeGameResultsResult`, `UnfinalizeGameResultsResult`, `CancelGameResult`, `AddGameParticipantResult`, `AddGameParticipantsResult`, `UpdateGameParticipantResult`, `UpdateGameParticipantsResult`, `RemoveGameParticipantResult`, `RemoveGameParticipantsResult`, `AddUserToTeamInstanceResult`, `AddUsersToTeamInstanceResult`, `AddGuestToTeamInstanceResult`, `RemoveUserFromTeamInstanceResult`, `RemoveUsersFromTeamInstanceResult` (`G:game.graphqls:1165-1182`), `SendGameInvitationResult`, `SendGameInvitationsResult` (`:1432-1433`).
  - **Statistic 20:** `Save<Sport>StatsResult` and `Save<Sport>StatsBulkResult` for Basketball, FootballOffensive, FootballDefensive, FootballSpecialTeams, Pickleball, Tennis, BaseballBatting, BaseballPitching, BaseballFielding and Volleyball (`G:statistics.graphqls:118-1133`).
  - **Unions that stay without it** (pinned): `CreateGameResult`, the three editor unions, the three invitation-answer unions, every media union, and `ReportGameIssueResult`.
  - **[T9]** `CreateGameFromSeriesOccurrenceResult` (`G:group/game-series.graphqls:336-342`) and `WithdrawFromOccurrenceResult` (`G:group/rsvp.graphqls:219-225`) gain `| GroupArchivedError`. These group writes are league-module code and answer with the group's own error (A2b-1's convention). `CreateGameSeriesResult` already has `GroupArchivedError` (`:299-306`).
- **Can a new union member break the current client? No.** Every call site of the refused mutations selects `__typename` and `errorFragment` (`... on Error { message }`, `W:src/lib/graphql-fragments.ts:555`) and passes the result to `extractMutationResult` (`W:src/lib/graphql-result.ts:37-58`). That helper treats every non-success typename as an error carrying its `message`. Every component then shows `result.message || t(<fallback>)` (F26). The client calls none of G1–G3 (F26).
- **Doc sentences.**
  - **Where the mutation docs are (DS-I3.1).** The gated core and statistic mutations are declared in `G:schema.graphqls`: `updateGame` `:336`, `deleteGame` `:340`, `addGameParticipant…removeUsersFromTeamInstance` `:345-385`, `startGame…cancelGame` `:391-412`, the statistic saves from `:535`, and `sendGameInvitation(s)` `:678`.
  - **Every one of them already has a description.** Each gains, appended at its end, `Returns GameReadOnlyError once the Game's League is archived.` Task 9 changes "League" to "League or Group".
  - **`archiveLeague`'s doc** (`G:league/league.graphqls:475-477`) replaces "Writes through the core game mutations (…) are not yet refused." with: `Afterwards the core game mutations return GameReadOnlyError on its games: editing, deleting, starting, ending, cancelling, finalizing and reopening them, score and stat edits, roster changes and new game invitations. Adding and removing game media, answering a game invitation and managing a game's editors stay open.`
  - **[T9]** `archiveGroup`'s doc (`G:group/group.graphqls:412-422`) gains the same sentence for its games, plus `createGameSeries, createGameFromSeriesOccurrence and withdrawFromOccurrence return GroupArchivedError; leaving the Group and removing a member stay open.`
- **Rejected.**
  - `GameOwnerArchivedError` (the first draft): "game owner" is a person in this API (DS-I2).
  - A field naming the parent's type: it tells a viewer who cannot read the parent which kind it is, and the client has no need for it (it reads `Game.league` / `Game.group`).
  - `LeagueArchivedError` from core: core cannot build the league DTO, and a group game needs a different answer.
- **Cost if wrong:** one type and 40 union members.

**D6: What the viewer is told before trying: one place, one set (R6, A2b-1 Later 4).**
- **Today** every core `GameViewerCan` flag is computed in `GameCapabilityServiceImpl.capabilitiesFor` / `toCapabilities` (`:109-147, 298-339`) from Cerbos and the game's status. Nothing reads parent status (F16). The league flags are already all false on an archived league (A2b-1 D6, `GameResultServiceImpl.computeLeagueGameCapabilities`). `finalizeResults` and `unfinalizeResults` are computed today from the local `update` (`:308, 324-325`), so they would inherit EDIT (DS-I1).
- **Every refused kind, its flag, and what the app actually checks** (DS-I1; the app's side verified at `e186bde`, F26):

| Kind | Refused mutations | `GameViewerCan` flag (after Task 8) | What today's app gates on |
|---|---|---|---|
| EDIT | `updateGame` | `update` | the edit menu item (`game-detail-actions.tsx:43, 133`), **and the score editor** (`game-score-block.tsx:33-36`) |
| DELETE | `deleteGame` | `delete` | the delete menu item |
| START | `startGame` | `start` | the Start button |
| END | `endGame` | `end` | the End button |
| CANCEL | `cancelGame` | `cancel` | nothing (the app has no cancel control) |
| FINALIZE | `finalizeGameResults` | `finalizeResults`, now from the raw `can(UPDATE) && !terminal` | the Finalize menu item |
| UNFINALIZE | `unfinalizeGameResults` | `unfinalizeResults`, the same | the Unfinalize menu item |
| SCORES | `updateGameParticipant(s)` with scores | **none of its own** | `update` (EDIT), above. With SCORES allowed and EDIT refused, the editor stays hidden until a client change |
| STATS | the 20 statistic saves | `enterStats`, `enterOwnStats` | the stats tables and forms (`game-stats.tsx`) |
| ROSTER | joining, adding, removing, leaving | `join`, `addParticipants`, **`leave` (new)** | Join (`canJoin`), the manager controls (`canManageParticipants` = `addParticipants`); "Leave team" / "Leave game" today show to every player on the game (`team-card.tsx:70-76`, `individual-participant-list.tsx:92-100`), and W2 gates them on `leave` |
| INVITE | `sendGameInvitation(s)` | `invite` | the invite menu item |
| — (allowed) | editors, media | `manageEditors`, `addMedia`, `moderateMedia` unchanged | — |

- **The change, at that one place:**
  - After loading the games (`:116`) and after the anonymous early return, `Set<Long> readOnly = gameWriteGate.readOnlyGameIds(games)`. That is one unlocked query per parent type present.
  - **The flag → kind mapping** is one package-private `static final Map<String, GameWriteKind> FLAG_KINDS` (`"update" → EDIT`, …, `"leave" → ROSTER`). `toCapabilities` and the unit tests read it.
  - **`toCapabilities` is the pure mapping function** (R6, a ruling): package-private static, taking the checks, Cerbos's answers, `boolean readOnly` and a `Set<GameWriteKind> refused`. Each mapped flag is ANDed with `!(readOnly && refused.contains(FLAG_KINDS.get(name)))`.
    - `capabilitiesFor` always passes `REFUSED_WHEN_PARENT_ARCHIVED`.
    - The parameter lets one unit test show that each flag follows its own kind with a smaller set.
    - The private record `GameChecks` (`:97-107`) is **widened to package-private** so the test can build it (C11).
  - **One test goes through the production path**, `capabilitiesFor` with the mocked gate reporting the game read-only and no `refused` argument (C4): `capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag`. That is the test that fails when a kind leaves the production set.
  - `finalizeResults` / `unfinalizeResults` are computed from `can(gameResource, UPDATE) && !terminal`, never from the EDIT-gated local `update`. So FINALIZE, UNFINALIZE and EDIT flip independently.
  - The read is unlocked and for display only; the mutation decides under the lock.
- **The new `leave` flag** (named like `join`):
  - **True when** the viewer is on the game and Cerbos allows them to take themself off it:
    - for a team game, `team-instance:remove_user` with the viewer among `team_member_ids` (one more resource in the same Cerbos batch, `team-instance:game-<id>:self`);
    - for an individual game, `individual-participant:delete` with the viewer as `participant_user_id` (the `DELETE` action added to the existing individual resource).
  - **And** ROSTER is not refused on a read-only game.
  - It mirrors the server's rule exactly. So it is also false on an active league's FINALIZED game, where the server already refuses a self-leave and today's app still shows the button.
  - SDL doc: `team_instance:remove_user / individual_participant:delete for the viewer themself, when the viewer is on the game. False when the Game's League is archived.`
  - `GameCapabilities`, `GameViewerCanGraphQLDto` and `GameCapabilitiesToGameViewerCanGraphQLDto` gain the field; `GameCapabilities.none` sets it false.
- **SDL docs** (`G:game.graphqls:357-391`): each refused flag gains `False when the Game's League is archived.` (Task 9 widens it). The type's description gains `or because the Game's League is archived`.
- **[T9]** Group games follow once the SPI's `archived` answers for groups. No code change in core is needed then.
- **League admins' manager rights over archived leagues' games (A2b-1 Later 4): left at the source, overridden by the gate.**
  - `LeaguePrincipalAttributeContributor.loadAdminLeagueIds` (`:104-117`) feeds `game_league_admin`, which grants **read** of PRIVATE games as well as the manager actions (`P:game.yaml`, the read rule with `game_league_admin`).
  - Removing archived leagues there would hide an archived league's PRIVATE games from its own admins. That breaks "a member can read everything they could before" (the product principle), and it would strip media moderation, which stays allowed.
  - The attribute is also memoised per request for every game check (`GamePermissionPrincipals.java:59-62`).
  - The gate (D2) and the flags here cover every refused write.
  - **No Cerbos rule is needed:** no policy reads parent status (A2b-1 F13), and the decision is the service's.
- **Cost if wrong:** one condition per flag, all behind one set and one map.

**D7: Jobs and internal callers (R7, A2b-2 Later 4).**

| Job / caller | Can it still touch an archived parent's game after A2b-2? | Fate |
|---|---|---|
| `PreGameReminderJob`, league part (`LeagueGameReminderServiceImpl.findDueGameIds` / `remind`, F17) | It reminds SCHEDULED games starting within 2 h. The archive cancels every upcoming SCHEDULED game of the league (A2b-2). After A2b-3 nothing can make one SCHEDULED and upcoming again: `updateGame` and `startGame` are refused (C2, C4), `rescheduleGame` and `createScheduledGame` have been since A2b-1, and no status goes back to SCHEDULED (A2b-2 F26) | **Left alone.** A2b-2 Later 4 is closed with no filter. A reminder racing the archive's commit remains O-A2b2-1 |
| `PreGameReminderJob`, series part, and `GameSeriesUpcomingNotificationJob` (`OccurrenceNotificationServiceImpl.findDue`, F17) | (a) Unmaterialized dates of ACTIVE series: the group archive ends them. (b) Materialized SCHEDULED games in the window: the group archive cancels them (A2b-2 Task 7). **[T9]** A2b-3 stops new ones: no materialize and no new series in an archived group. Without Task 9 the Later 9 race (an ACTIVE series in an archived group) stays open | **Left alone** |
| `SeasonAutoTransitionJob` | Seasons, not games; A2b-1 skips archived leagues | n/a |
| `StandingRsvpMaterializationJob` | Writes `occurrence_rsvp` rows of ACTIVE series only; never a game | n/a |
| `OrphanLivestreamCleanupJob`; `GameNotificationListener` → `endLivestreamsByGame` | Media (livestream → video) | **Left alone** (media allowed) |
| `InvitationExpirySweepJob`, `StaleResourceCleanupJob` | Not game writes | n/a |
| `cancelForOwnerArchive` (X1) | The archives' own sweep | **Never gated** (R2); Task 10's grep pins it |
| `finalizeForConfirmedResult`, `unfinalizeForVoidedResult` (X2) | League confirm / void, behind A2b-1's league lock | Not gated: internal, already refused upstream |
| `createScheduledGame` → P1 (X3) | Holds the league's share lock (`:151`) when P1's gate re-locks it | Passes on an active league; a guard test pins scheduling |
| Materialize → P2, `createGuestParticipant`; withdraw → P14, P12, P2 (X4, X5) | Hold a series row (and RSVP rows) when they call core | **[T9]** take the group share lock before the series lock, and refuse an archived group |
| Departure → `dropRsvpsForDepartedMember` → P14, P12, P2 (X7, DB-C1) | Holds every ACTIVE series of the group, then calls core for each frozen YES/WAITLIST on a future SCHEDULED game | **[T9]** takes the group share lock first and **does not refuse**: leaving stays open (PM decision 2). On an archived group it then finds no ACTIVE series and returns, as today |

- **There is no auto-start or auto-end job,** and no job materializes games (F17). Only a member's `createGameFromSeriesOccurrence` does.
- **League departure** (`leaveLeague`, `removeLeagueMember`) reaches no gated core method (DB review, "Checked" 3; F8).
- **Cost if wrong:** a status or parent filter in one reminder query.

**D8: No V1, Cerbos, notification or log change.**
- The parent pre-read is by `game.id` (primary key). Team-instance and individual-participant game ids are read by primary key, and parent rows by primary key, so nothing needs an index.
- No policy reads status (D6).
- No refused path notifies.
- **Cost if wrong:** none found that would need one.

**D9 [T9]: Groups (PD-4), last and droppable.** Everything in D1–D8 holds with D9 absent, and group games then behave as today.
- **What lands together, in one commit:**
  1. **The SPI's group half.** `lockArchived` locks the groups in ascending id order after the leagues; `archived` reads them.
  2. **Materialize (G1) and withdraw (G3) take the group share lock between their Cerbos check and the series lock.**
     - `SeriesAccess` (`:39-60`) gains one private step, used only by these two: `ownerArchiveGate.requireNotArchived(OwnerType.GROUP, groupId)` after `permissionContext.isAllowed` and before `lock(seriesId)`.
     - It is exposed as `lockAsMemberOfActiveGroup` and `lockAsActiveMemberOfActiveGroup`.
     - The other series writers keep `lockAsMember` / `lockAsActiveMember` / `lockAsAdmin` unchanged. They call no gated core method, and their ENDED checks under the series lock already refuse an archived group's series.
  3. **Departure (X7, DB-C1).** The first statement of `OccurrenceRsvpServiceImpl.dropRsvpsForDepartedMember` (`:260`) becomes `ownerArchiveGate.lockArchived(OwnerType.GROUP, groupId);`, before `findByGroupIdAndStatusOrderByIdAsc` (`:261-262`). It locks and does **not** refuse. `OccurrenceRsvpServiceImpl` already sits in the league module beside `OwnerArchiveGate`.
  4. **`createGameSeries` (G2)** replaces its unlocked `requireActive(group)` (`:272`) with `ownerArchiveGate.requireNotArchived(OwnerType.GROUP, group.getId())`. The other `requireActive` callers (`:305, :425`) run under the series lock and are unchanged.
  5. **The unions and catches** for G1 and G3 (`GroupArchivedError`); the SDL and Javadoc widening from "League" to "League or Group" (Global Constraints); the `archiveGroup` doc.
- **Why 1 cannot ship without 2 and 3.** With the group half on and a path not reordered, that path holds a series row and then waits on the group's share lock inside P2 / P12 / P14, while `archiveGroup` holds the group and waits on that series row: a deadlock. With the reorders on and the group half off, nothing breaks, but core's group games stay ungated.
- **A different mechanism from the league half: yes, on the group side only** (O-A2b3-4). The core gate is the same. The league side never calls a gated core method while holding a child row, except X3, which already holds the league first. The group side does it in three places (X4, X5, X7), so it needs the reorders.
- **What the answers become.**
  - A materialize or withdraw on an archived group answers `GroupArchivedError`. Today a materialize answers `GameSeriesEndedError`, and a withdraw `GameNotScheduledError` or `OccurrenceAlreadyStartedError`.
  - A core write on a group game answers `GameReadOnlyError`.
  - Leaving or being removed from an archived group still succeeds.
- **What the PR ships without Task 9.** Tasks 1–8 and the ready gate:
  - every refusal and flag for **league** games;
  - nothing for **group** games, which can still be edited, started, scored and re-rostered on an archived group, exactly as today;
  - the #177 gap (A2b-2 Later 9) and A2b-1 Later 9 (withdraw) stay open, in Later 15.
- **Cost if wrong:** drop Task 9.

**D10: The races pinned, and A2b-2's rows that change meaning (R4).**
- **How the harness runs.** `waiterBehind` / `waiterBehindThenProbe` run the holder's step to completion inside a transaction they keep open, and only then start the waiter (`ArchiveRaceSupport.java:85-104`). So a two-party row proves *where* the waiter blocks and *what it holds* (the probe). It cannot produce a deadlock, because its holder never waits. A cycle needs a third party that makes the first transaction wait while it holds a lock (DB-I1). Task 9 adds that three-party shape for the two group reorders.
- **Rows, through the real services, at the wait site, in both orders:**

| Shape | Write in flight: the archive waits on `update league set` (`LEAGUE_UPDATE`) | Archive in flight: the write waits on the league's `for share` (`LEAGUE_SHARE_LOCK`); the probe proves it holds nothing |
|---|---|---|
| A. one game | `startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheLeague_thenLeavesItInProgress` (A2b-2's row, rewritten) | `archiveInFlight_startGame_waitsOnTheLeagueWithoutHoldingTheGame` |
| A + other rows (game_result) | `unfinalizeInFlight_archiveWaitsOnTheLeague_thenArchives_confirmationCleared` | `archiveInFlight_unfinalize_waitsOnTheLeagueWithoutHoldingTheGame_confirmationKept` |
| B. batch | `batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsOnTheLeague_thenCancelsBoth` (A2b-2's row, rewritten) | `archiveInFlight_batchScoreEdit_waitsOnTheLeagueHoldingNoGame`; `archiveInFlight_batchScoreEditAcrossTwoLeagues_waitsOnTheArchivedOne_holdingNoGame` (the archived league has the higher id, DB-M3) |
| C. team-instance lock | `joinTeamInFlight_archiveWaitsOnTheLeague_thenArchives` | `archiveInFlight_joinTeam_waitsOnTheLeagueWithoutHoldingTheTeamInstance` |
| D. no row lock | — (covered by C's left cell: the only lock is the share lock) | `archiveInFlight_saveStats_waitsOnTheLeague_thenGetsGameReadOnly_noStatsRow` |
| The sweep's own rows | `archive_lowerUpcomingGameHeldRaw_waitsOnIt_holdingNoHigherGame` (A2b-2 DB-I2's id-order pin, moved to a raw holder); `archive_upcomingGameStartedByARawHolder_waitsOnIt_thenSkipsIt` (A2b-2's "decides from the locked rows" pin, kept with a raw UPDATE holder, DB-M4) | — |
| lock_timeout | — | `archiveHeldPastLockTimeout_startGame_topLevelError_nothingChanged` (~10 s) |
| [T9] group, two-party | `materializeInFlight_archiveGroupWaitsOnTheGroup_thenCancelsTheNewGame` (rewritten), `createGameSeriesInFlight_archiveGroupWaitsOnTheGroup_thenEndsTheNewSeries`, `withdrawInFlight_archiveGroupWaitsOnTheGroup_thenArchives`, `leaveGroupInFlight_withAFrozenYes_archiveGroupWaitsOnTheGroup_thenCancelsTheGame`, `startGameInFlight_onAGroupGame_archiveGroupWaitsOnTheGroup` | `archiveGroupInFlight_materialize_waitsOnTheGroupWithoutHoldingTheSeries_thenGetsGroupArchived` (rewritten), `archiveGroupInFlight_createGameSeries_waitsThenGetsGroupArchived_noSeriesRow`, `archiveGroupInFlight_withdraw_waitsOnTheGroupWithoutHoldingTheSeries`, `archiveGroupInFlight_leaveGroup_waitsOnTheGroupWithoutHoldingTheSeries_thenLeaves`, `archiveGroupInFlight_startGame_waitsOnTheGroupWithoutHoldingTheGame` |
| [T9] group, three-party (DB-I1) | `groupHeldRaw_archiveQueuesFirst_thenMaterialize_waitsOnTheGroupHoldingNoSeries` and `groupHeldRaw_archiveQueuesFirst_thenLeaveGroup_waitsOnTheGroupHoldingNoSeries`. Steps: a raw `for no key update` on the group row; then submit the archive and await `GROUP_UPDATE`; then submit the writer and await `GROUP_SHARE_LOCK`; probe `assertSeriesRowFree`; release. With the reorder the archive wins the queue and commits; then the materialize answers `GroupArchivedError` and the leave succeeds. Without it, the writer holds the series while it waits: the probe fails, and without the probe the release gives `40P01` | |

  - **After the archive commits, the waiting write answers `GameReadOnlyError` and changes nothing.** The row asserts status, scores, confirmation, roster and statistic rows.
  - The archive-in-flight rows use games a day in the past, so the holding archive never locks them and the probe stays valid (A2b-2 Task 3b's rule).
- **A2b-2's rows that change meaning.**
  - **`startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheGame_thenLeavesItInProgress`** pinned that an **ungated** core write makes the archive wait on the game, and that the sweep then skips the started game. Now `startGame` takes the league's share lock first, so the archive waits on its own league UPDATE. Its id query then runs after the start commits and no longer selects the game.
    - The row is renamed `…_archiveWaitsOnTheLeague_…`, and its wait site becomes `LEAGUE_UPDATE`. Its outcome stays: IN_PROGRESS, `cancelled 0`.
    - "The sweep decides from the locked rows" moves to `archive_upcomingGameStartedByARawHolder_waitsOnIt_thenSkipsIt`. Its holder is `jdbc.update("update game set game_status = 'IN_PROGRESS' where id = ?", id)`. The archive's locked select waits on it, re-reads the row after the release, and skips it. A2b-2 Task 3b's mutation (b) (a stale entity loaded before core's lock) bites again (DB-M4).
  - **`batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsHoldingNoGame`** was A2b-2's one id-order row (DB-I2). The batch now waits on the league share lock, not on the lower game, so the row is replaced by two:
    1. the batch-in-flight row above;
    2. `archive_lowerUpcomingGameHeldRaw_waitsOnIt_holdingNoHigherGame`: a raw holder on the lower game; the archive waits at `GAMES_IN_ID_ORDER_LOCK`; the probe takes the higher game. It keeps DB-I2's mutation check (descending locks fail the probe).
  - **[T9]** The two materialize rows: their wait sites move from `SERIES_LOCK` to `GROUP_UPDATE` / `GROUP_SHARE_LOCK`, and the archive-in-flight answer becomes `GroupArchivedError` (F24).
- **Cost if wrong:** test rows only.

## Product-owner decisions

**Decided by the product owner on 2026-11-18, and nothing else is:**
- On a game of an archived league, changing its time or place, deleting it, starting it, ending it, cancelling it, and changing who is on it are refused.
- Adding photos and video is allowed.
- A member who leaves an archived league stays on its player list.
- Any league member may report a result.

Everything else in the table below is the controller's default, which the PR lists for the product owner to override. Every "refused" default has one switch point on the server: a kind in `GameWriteGate.REFUSED_WHEN_PARENT_ARCHIVED`.

| # | Decision | Status (source) | What each answer costs | Where |
|---|---|---|---|---|
| PO-A2b3-1 | On a game of an archived league, nobody can change its time or place, delete it, start it, end it, cancel it, or change who is on it | **Decided: refuse** (PO) | — | D1, T1, T3, T5 |
| PO-A2b3-2 | Adding photos and video to such a game still works | **Decided: allow** (PO) | — | D1; guards in T6 |
| PO-A2b3-3 | A member who left an archived league stays on its player list | **Decided: accept**; nothing to build (PO) | — | — |
| PO-A2b3-4 | Any league member may report a result, not only captains | **Decided: intended**; nothing to change (PO) | — | — |
| PO-A2b3-5 | **PD-1:** editing a game's score or a player's stats, marking its results final, and reopening them are refused too: they change the record. Reopening a confirmed game would clear its confirmation, which is a void in effect | **Default: refuse** (controller; PO may override) | **Allow scores:** remove `SCORES`. **The app's score editor stays hidden while `update` is false**, so allowing scores also needs a client change, or a score flag of its own (D6, O-A2b3-12). **Allow stats:** remove `STATS`. **Allow marking final:** remove `FINALIZE` (Q4). **Allow reopening:** remove `UNFINALIZE`. Each flip set is that kind's tests (T1, T4, T7), `refusedWhenParentArchived_holdsEveryKind`, and, for every kind with a flag, T8's production-path test `capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag` (SCORES has no flag, so it does not flip that test). The union members stay (harmless), and one doc sentence per mutation goes | D1, D2, D6 |
| PO-A2b3-6 | **PD-2, a consequence of PO-A2b3-1:** a game being played when its league is archived stays "in progress" for ever, because ending it is refused | **Decided: ending is refused** (PO). The consequence is stated, not chosen; Q1 asks whether to allow "end" | **Allow ending:** remove `END`. Its flip set: `refusedWhenParentArchived_holdsEveryKind`, `end_readOnly_throwsGameReadOnly_beforeTheDateCheck`, `endGame_archived_inProgressGame_…` and, from Task 8, `capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag` (its `end` assertion) | D1, T1, T8, Q1 |
| PO-A2b3-7 | **PD-3:** removing photos and video, editing a livestream's title and reporting an issue with the game stay allowed. There are no comments, reactions or game chat to freeze | **Default: allow** (controller; PO may override) | **Refuse removals:** a new `MEDIA` kind, gate calls in `GameMediaServiceImpl`, and the media unions gain the error | D1; guards in T6 |
| PO-A2b3-8 | **PD-4 [T9]:** the same rule for a game of an archived group; and nobody can create a game series in an archived group or open a game from one of its series. Leaving an archived group, and an admin removing a member, stay open | **Default: refuse**, as the last task (controller; PO may override). The open exits are an earlier decision (PM decision 2, PO-A2b1-7) | **Leave groups out:** drop Task 9; groups then stay exactly as today | D9, T9 |
| PO-A2b3-9 | **PD-5:** sending new invitations to such a game is refused (it brings someone in). Answering an invitation you already have, and an organizer withdrawing one, still work. **[T9]** Leaving a group game you signed up for is refused, because it changes who is on the game. Changing your RSVP for an archived group's future dates is already refused, because its series have ended | **Default: refuse sending and leaving; allow answering and withdrawing** (controller; PO may override) | **Allow sending:** remove `INVITE`. **Allow leaving a group game:** drop the withdraw step of Task 9 | D1, T6, T9 |
| PO-A2b3-10 | Editing a game's description, who can see it, or who may enter stats is refused too, with its time and place: the whole "edit game" action is refused | **Default: refuse the whole edit** (controller; PO may override); Q2 | **Allow some fields:** a per-field rule in `updateGame` and a new kind | D1, T3, Q2 |
| PO-A2b3-11 | Managing a game's co-organizers (adding or removing an editor, handing over ownership) stays allowed: on a frozen game an organizer can only add or remove media | **Default: allow** (controller; PO may override) | **Refuse:** a new kind and three gate calls | D1; guard in T6 |
| PO-A2b3-12 | **Accepted residual:** someone who can see a game but not its league (for example a player who joined a public game of an invite-only league) and tries to change it is told "this game is read-only: its league or group is archived". They are not told which league or group | **Default: accept** (follows `ChatRoomReadOnlyError`) | **Tell them nothing specific:** answer them as "not allowed" instead. The game page would still hide the button, so they would learn the same thing there | D4, O-A2b3-2 |

**Open questions for the product owner** (found while verifying or in review; each has a default the plan already follows):
- **Q1. A game being played when its league is archived.** You decided that ending such a game is refused. The consequence is that it stays "in progress" for ever and keeps showing as live. *Recommendation:* allow its organizers to end it, and nothing else. Ending only closes the game, and it changes nothing in the standings, because a game with no confirmed result never counts. Ending such games automatically at the moment of archive is rejected: the game may really still be under way. Until you decide, ending stays refused.
- **Q2. Editing an archived league's game beyond its time and place.** You decided that its time and place can't be changed. The same "edit game" action also changes its description, who can see it, and who may enter stats. *Recommendation:* refuse the whole edit, so the game is read-only like the rest of the league. If abusive text ever needs removing from an archived page, that belongs with the operator takedown (product decision 6).
- **Q3. Taking yourself off a game of an archived league.** You decided that changing who is on such a game is refused. That includes a player removing themself from a past game's team: today's app shows "Leave team" and "Leave game" to every player, and this PR hides them on an archived league's games. *Recommendation:* keep it refused, because history is not rewritten (product decision 2). A player who wants their name removed goes through the operator takedown.
- **Q4. Marking a finished game as final, on an archived league.** Like ending (Q1), finalizing only closes a finished game and moves no standings. Reopening is different: it clears a confirmed result. *Recommendation:* decide it together with Q1. If you allow ending, allow finalizing too, and keep reopening refused; each is one switch. Until you decide, both stay refused.

## Verified facts (backend `6a258024`, client `e186bde`)

| # | Claim | Evidence |
|---|---|---|
| F1 | **Core lifecycle writes lock the game, then authorize, then change status.** `startGame` / `endGame` / `finalizeGameResults` / `unfinalizeGameResults` lock (`findWithLockById`), call `assertCanPerform` (Cerbos with `managerEnricher`), then `next(...)`. `cancelGame` locks, read-checks, then checks `CANCEL`. `unfinalize` runs the `GameFinalizationHook`s before the transition. The internal `finalizeForConfirmedResult`, `unfinalizeForVoidedResult` and `cancelForOwnerArchive` have no controller | `J:core/service/impl/GameLifecycleServiceImpl.java:72-90, 92-116, 118-130, 132-140, 142-162, 164-172, 174-198, 200-219, 226-243`; `J:core/service/GameLifecycleService.java:18-58` |
| F2 | **`updateGame` and `deleteGame`.** Both lock first (`:404-406`, `:459`), then read-check (`getGameStrict` / `getGame`, top-level `AccessDenied` when unreadable), then authorize (`UPDATE` with the game scope; `DELETE` with ownership only). `updateGame` changes start/end dates, location, metadata, visibility, `statEntryMode` and description. `GameController.updateGame` maps every `IllegalStateException` to `InvalidDateRangeError` | `J:core/service/impl/GameServiceImpl.java:400-452, 454-475`; `J:core/controller/GameController.java:203-217` |
| F3 | **Participant and roster writes.** Only `updateTeamInstance(s)` lock games (scalar TI → game ids first, then `findWithLockById` / `findWithLockByIdInOrderByIdAsc`). The roster actions lock the team instance (`findWithLockAndRosterById`). Creates and deletes and the individual updates take no lock and load the game unlocked. "Team is full" is an `IllegalStateException` (`:806-808`) | `J:core/service/impl/GameParticipantServiceImpl.java:177-257, 305-487, 533-764, 792-912`; `J:core/repository/TeamInstanceRepository.java:47-59` |
| F4 | **Invitations.** `sendInvitation(s)` load the game unlocked, authorize `SEND_INVITATION`, then refuse COMPLETE/FINALIZED; `sendInvitations` catches every exception per item. `accept`/`decline` are the invitee's own; `cancel` is `CANCEL_INVITATION`. No lock anywhere | `J:core/service/impl/GameInvitationServiceImpl.java:85-147, 131-139, 202-262` |
| F5 | **Statistics.** All 20 save mutations go through `AbstractStatisticService.convertSaveRequestsToEntities`: read-filtered unlocked game load, sport check, "user is in game" check, then, per request of a `Set` (hash order), a Cerbos check followed at once by the entity create or update. The bulk inputs name one game. `deleteStatistics` / `deleteStats` have no caller. The controllers return `common` errors (`GameNotFoundError`) | `J:statistic/service/impl/AbstractStatisticService.java:154-226, 228-284, 300-329`; `J:statistic/controller/BasketballStatsController.java:4-5, 120-159`; `grep -rn "deleteStats(" src/main` → declarations only |
| F6 | **Media** takes no lock and never reads parent status. Its seven mutations are `addGameMediaLink`, `confirmGameMediaUpload`, `deleteGameMedia` and the four livestream ones. `GameMediaIntegrationTest` stubs `UrlResolutionService` | `J:core/service/impl/GameMediaServiceImpl.java:127-279`; `J:core/controller/GameMediaController.java:194-292`; `T:integration/GameMediaIntegrationTest.java:25-50` |
| F7 | **Editors and ownership:** owner only, no lock | `J:core/service/impl/GameMemberServiceImpl.java:48-136`; `P:game.yaml:83-91` |
| F8 | **Internal callers of core write methods** (outside core's controllers): `OccurrenceRsvpServiceImpl.withdraw`, reached from `withdrawFromOccurrence` **and from `dropRsvpsForDepartedMember`** (delete/create individual participants, `removeUserFromTeamInstance`, `createGuestParticipant`); `GameFromSeriesServiceImpl` (`createGame`, `createIndividualParticipant`, `createGuestParticipant`); `LeagueScheduleServiceImpl` (`createGame`, `createTeamInstance`); `GameResultServiceImpl` (`finalizeForConfirmedResult`, `unfinalizeForVoidedResult`); both archives (`cancelForOwnerArchive`). No controller calls `createGuestParticipant`. League departure calls none | `grep -rnE "(gameParticipantService\|gameLifecycleService\|gameService)\.(create\|update\|delete\|add\|remove\|start\|end\|finalize\|unfinalize\|cancel)" src/main`; `J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java:260-307, 420-485` (D1 X1–X7) |
| F9 | **Group paths hold series locks when they call core.** Materialize: `SeriesAccess.lockAsMember` (Cerbos, then the series lock) → `createGame` → `promoteYesRsvps` → `createIndividualParticipant` / `createGuestParticipant`. Withdraw: `lockAsActiveMember` → RSVP rows locked → core participant writes. **Departure:** `removeGroupMember` / `leaveGroup` save the membership, then `dropRsvpsForDepartedMember` locks every ACTIVE series in id order, then RSVP rows, then calls `withdraw` (DB-C1) | `J:league/casual/service/impl/GameFromSeriesServiceImpl.java:98-131, 169-182`; `OccurrenceRsvpServiceImpl.java:203-222, 260-307, 406-485`; `SeriesAccess.java:39-89`; `J:league/casual/service/impl/GroupMembershipServiceImpl.java:131-146, 150-165` |
| F10 | **The share-lock primitive and the gate.** `OwnerArchiveGate.lockArchived(OwnerType, id)` → `LeagueRepository.lockArchivedForShare` / `GroupRepository.lockArchivedForShare` (native `select status = 'ARCHIVED' … for share`, `MANDATORY`, missing row → false). `archivedIds` is the unlocked batch read. `lockLeagueOfGame` + `GameLeagueLock.requireLockedFor` (which compares the loaded game's league with the locked one) serve A2b-1's league game writes | `J:league/shared/security/OwnerArchiveGate.java:44-121`; `J:league/competition/repository/LeagueRepository.java:57-66`; `J:league/casual/repository/GroupRepository.java:27-36` |
| F11 | **Parent columns are written only at insert, and a game has at most one parent.** `setLeagueId` / `setGroupId` on `Game` are called only in `createGame`. `CreateGameInput` has neither field, so parents come from `createScheduledGame` and materialize only. `Game` uses a sequence generator and `@DynamicUpdate`. CHECK `game_league_or_group_not_both` | `J:core/service/impl/GameServiceImpl.java:374, 376`; `grep -rn "setLeagueId(\|setGroupId(" src/main/java/com/wilton/playground/core`; `J:core/domain/Game.java:36-37, 45-46, 80-84`; `V1:1721-1722` |
| F12 | **Core unions today carry only core errors;** the statistic unions carry `GameNotFoundError \| InvalidSportTypeError` | `G:game.graphqls:1164-1182, 1225-1227, 1432-1436`; `G:statistics.graphqls:118-119, 242-243, 355-356, 472-473, 584-585, 718-719, 831-832, 944-945, 1026-1027, 1132-1133` |
| F13 | **Who Cerbos lets write a game.** `game` update/start/end/cancel: owner, editor, `game_group_admin`, `game_league_admin`; delete/editors/transfer: owner; invitations: owner, editor. `team-instance` create/update/delete: owner, editor, admins; `add_user`: owner, editor, admins, **any user on a PUBLIC game not FINALIZED**, an accepted invitee on PROTECTED/PRIVATE; `remove_user`: owner, editor, admins, a team member on self while not FINALIZED. `individual-participant`: similar, with self-update/delete while not FINALIZED. PRIVATE game read includes `game_league_admin` and `game_group_member` | `P:game.yaml:8-99`; `P:team_instance.yaml:9-90`; `P:individual_participant.yaml`; `P:derived_roles_game.yaml` |
| F14 | **How core calls the league module today:** core-owned lookups implemented in league (`GameLeagueAccessLookup`, `GameGroupAccessLookup` by `LeaguePrincipalAttributeContributor`), and hook lists (`GameScoreEditHook` after the score write, `GameFinalizationHook` before unfinalize, both after the game lock). `ModularityTests.verifyModularity` checks the edges. "Game owner" is a person: `GameRole.OWNER`, `transferGameOwnership`, `game_owner`, `GameOwnershipResolver` | `J:core/service/{GameLeagueAccessLookup,GameGroupAccessLookup,GameScoreEditHook,GameFinalizationHook,GameOwnershipResolver}.java`; `J:league/security/LeaguePrincipalAttributeContributor.java:31-32, 86-117`; `J:core/security/GamePermissionPrincipals.java:40-62`; `G:game.graphqls:4-7`; `P:derived_roles_game.yaml:6-10`; `T:ModularityTests.java` |
| F15 | **The two archives' lock order.** League: authorize → `saveAndFlush` (league FNKU) → revokes → scalar ids → `cancelForOwnerArchive` (games in id order) → seasons. Group: authorize → `saveAndFlush` → series `findByGroupIdAndStatusOrderByIdAsc` (locked, id order) → revokes → scalar ids → `cancelForOwnerArchive` | `J:league/competition/service/impl/LeagueServiceImpl.java:242-277`; `J:league/casual/service/impl/GroupServiceImpl.java:198-234`; `J:core/repository/GameRepository.java:24-68` |
| F16 | **Viewer flags.** Every core flag is computed in `GameCapabilityServiceImpl` from one Cerbos batch and the game status; nothing reads parent status. `finalizeResults` / `unfinalizeResults` derive from the local `update`. `GameCapabilities` carries `leagueId` / `groupId`. `GameChecks` is a private record. **No test constructs `GameCapabilities` positionally** (C16): tests use `GameCapabilities.none(game)` and the service's results, so adding `leave` needs no test edit beyond `none` setting it false | `J:core/service/impl/GameCapabilityServiceImpl.java:97-107, 109-147, 149-264, 298-339`; `J:core/service/dto/GameCapabilities.java`; `G:game.graphqls:357-396`; `grep -rnE "new GameCapabilities\(" src/test` → none (the earlier grep matched `new LeagueGameCapabilities(`) |
| F17 | **Jobs.** Quartz runs `StaleResourceCleanupJob`, `OrphanLivestreamCleanupJob`, `SeasonAutoTransitionJob`, `InvitationExpirySweepJob`, `StandingRsvpMaterializationJob`, `GameSeriesUpcomingNotificationJob`, `PreGameReminderJob`. None starts, ends or creates a game. No `@Scheduled` exists | `J:configuration/QuartzConfiguration.java:24-121`; `find src/main -path "*job*"`; `grep -rn "@Scheduled" src/main` → none |
| F18 | **League admins' manager rights** come from `loadAdminLeagueIds`, which deliberately does not filter archived leagues, and feed `game_league_admin` (read of PRIVATE games plus manager actions) | `J:league/security/LeaguePrincipalAttributeContributor.java:99-117`; `P:game.yaml` read rule |
| F19 | **RSVPs on an archived group's series are already refused:** occurrence upsert/remove check ENDED under the series lock; standing RSVPs refuse ENDED. Withdraw checks SCHEDULED and a future start, not ENDED | `J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java:147-200, 357-381, 406-413`; `J:league/casual/service/impl/StandingRsvpServiceImpl.java:106-155` |
| F20 | **Group write unions:** `CreateGameSeriesResult` has `GroupArchivedError`; `CreateGameFromSeriesOccurrenceResult` and `WithdrawFromOccurrenceResult` do not | `G:group/game-series.graphqls:299-306, 336-342`; `G:group/rsvp.graphqls:219-225` |
| F21 | **`createGameSeries` checks the group unlocked** (`requireActive`, the A1 pattern); materialize never reads group status, only the series' (the #177 gap) | `J:league/casual/service/impl/GameSeriesServiceImpl.java:262-298, 467-471`; `J:league/casual/service/impl/GameFromSeriesServiceImpl.java:107-110` |
| F22 | **Schema conventions to extend.** `archivedErrorDocs_areGeneric` checks how the **whole** description of three archived errors ends; `invitationOwnerArchivedError_hasNoIdField` is the no-parent-id precedent; `everyResultUnionHasAnErrorMember`; `everyDefaultResolvedAbstractTypeResolvesEachMember` (class-name resolution). `ChatRoomReadOnlyError { message, chatRoomId }` has no description and is in no such list | `T:configuration/graphql/SchemaConventionsTest.java:481, 744-752, 832-842, 859-875`; `G:invite/invitation.graphqls:522-525`; `G:errors.graphqls:106-109` |
| F23 | **Race harness.** `waiterBehind` / `waiterBehindThenProbe` run the holder's step to completion, then start the waiter; `assertGameRowFree` / `typename` / `principal`; wait-site constants `LEAGUE_SHARE_LOCK`, `LEAGUE_UPDATE`, `GROUP_SHARE_LOCK`, `GROUP_UPDATE`, `GAMES_IN_ID_ORDER_LOCK`, `SERIES_LOCK`; `GameRowLockGate.holding(...)` for any held step; 5 s hold, 30 s max hold. A call that waits for `lock_timeout` needs both the tester's and the WebTestClient's `responseTimeout` raised; a top-level error removes a non-null field (`pathDoesNotExist`) | `T:integration/ArchiveRaceSupport.java:23-30, 85-104`; `T:integration/GameRowLockGate.java:31-58`; `T:integration/ArchiveCompetitionRaceIntegrationTest.java:664-700` |
| F24 | **A2b-2 race rows this plan changes:** `startGameInFlight_…_archiveWaitsOnTheGame_…` (wait site `GAMES_IN_ID_ORDER_LOCK`), `batchScoreEditInFlight_…_archiveWaitsHoldingNoGame` (the id-order pin), and the two materialize rows (wait site `SERIES_LOCK`, answer `GameSeriesEndedError`) [T9] | `T:integration/ArchiveCompetitionRaceIntegrationTest.java:313-354, 551-605` |
| F25 | **Fixtures.** `ArchivedCompetitionFreezeIntegrationTest.competition(visibility)` builds a league, a season, Home and Away with captains, a member, and a PUBLIC basketball game a day in the past, and returns the ids. `LeagueTestFixtures.scheduleGame(…, Instant)` exists | `T:integration/ArchivedCompetitionFreezeIntegrationTest.java:708-757`; `T:integration/LeagueTestFixtures.java` |
| F26 | **Client.**<br>**Calls:** `updateGame`, `deleteGame`, `startGame`, `endGame`, `finalize/unfinalizeGameResults`, `addGameParticipant`, `updateGameParticipant(s)`, `addUserToTeamInstance`, `removeUserFromTeamInstance`, `removeGameParticipant`, `sendGameInvitation(s)`, the 20 stats mutations, the editor mutations and media. It calls none of `cancelGame`, `addGameParticipants`, `addUsersToTeamInstance`, `addGuestToTeamInstance`, `removeUsersFromTeamInstance`, `removeGameParticipants`, `createGameFromSeriesOccurrence`, `withdrawFromOccurrence`, `createGameSeries`.<br>**Errors:** every call site selects `errorFragment` and uses `extractMutationResult`; every component shows `result.message` or a fallback.<br>**Controls:** gated on `viewerCan.*`, except "Leave team" (`team-card.tsx:70-76`: shown when the viewer is on the team) and "Leave game" (`individual-participant-list.tsx:92-100`: shown when the viewer is a participant). The score editor is gated on `viewerCan.update` (`game-score-block.tsx:33-36`).<br>**Schema:** last synced after A2b-2 (#118) | `grep` over `W:src`; `W:src/lib/graphql-result.ts:37-58`; `W:src/lib/graphql-fragments.ts:555, 580-602`; `W:src/lib/types/game.ts:277-299`; `W:src/components/game/{game-detail-actions.tsx:41-62,game-participants.tsx:101-119,team-card.tsx:70-76,individual-participant-list.tsx:85-100,game-score-block.tsx:33-36}`; `git -C W: log -1` → `e186bde` |
| F27 | **`GraphQLExceptionAdvice`** maps `AccessDenied`, `ResourceNotFound`, `IllegalArgument` and others, but no lock exception: a lock timeout is a top-level `INTERNAL_ERROR`. `lock_timeout` is 10 s (Hikari init SQL) | `J:configuration/api/exception/GraphQLExceptionAdvice.java:29-130`; `src/main/resources/application.yaml:12` |
| F28 | **Unit-test seams.** `GameCapabilityServiceImplTest`, `GameInvitationServiceImplTest`, `GameLifecycleServiceImplTest`, `GameParticipantServiceImplTest` (65 tests, 6 lines stub a pre-read today) and `GameServiceImplTest`, plus eight `*StatsServiceImplTest`, build their service with `new`. A mocked gate answers `null` for `lockParentsOf` (a record) and an empty set for `readOnlyGameIds` | `grep -rln "new Game…ServiceImpl(\|StatsServiceImpl(" src/test`; `grep -n "findGameIdById\|findGameIdsByIdIn" T:core/service/impl/GameParticipantServiceImplTest.java` |
| F29 | **Docs to correct or extend.** `archiveLeague` says core game writes "are not yet refused"; `archiveGroup` says nothing about its games. **Every gated mutation is declared, with a description, in `G:schema.graphqls`** (`:336, 340, 345-385, 391-412, 535…, 678`), not in `game.graphqls` / `statistics.graphqls` | `G:league/league.graphqls:471-479`; `G:group/group.graphqls:412-424`; `G:schema.graphqls` |
| F30 | **Batch input caps.** `UpdateTeamInstancesInputGraphQLDto` is `@Size(max = 20)`. The individual-update, individual-remove and team-instance-remove batch inputs have no cap (`RemoveTeamInstancesInputGraphQLDto` is `@NotEmpty` only). The statistic bulk inputs name one game | `J:core/controller/dto/{UpdateTeamInstancesInputGraphQLDto,UpdateIndividualParticipantsInputGraphQLDto,RemoveIndividualParticipantsInputGraphQLDto,RemoveTeamInstancesInputGraphQLDto}.java` |
| F31 | **Series locks are `PESSIMISTIC_WRITE`** (`findByIdForUpdate`, `findByGroupIdAndStatusOrderByIdAsc`), which renders `for no key update` on PostgreSQL, like the game lock | `J:league/casual/repository/GameSeriesRepository.java:24-36`; `J:core/repository/GameRepository.java:24-27` |
| F32 | **Two group tests whose answers Task 9 changes:** `ArchiveClosesTheBooksIntegrationTest.archiveGroup_afterwardsWithdrawIsRefusedAsNotScheduled` (expects `GameNotScheduledError`) and `GameSeriesIntegrationTest.archivingTheGroup_endsItsSeries_andFreezesSeriesWrites` (expects a materialize to answer `GameSeriesEndedError`) | `T:integration/ArchiveClosesTheBooksIntegrationTest.java:404-420`; `T:integration/GameSeriesIntegrationTest.java:523-545` |

Every fact above was read at `6a258024` / `e186bde`. The inventory's line numbers were used only to find code. Where the reviews cite code, D-sections say which of us was right ("Plan reviews" in the Self-review notes).

## Review Focus

For the **database reviewer** (locking):
1. **Parent before every other row, in every gated method (D3).** The unit `InOrder` tests pin `gameWriteGate.lockParentsOf` before `findWithLockById`, `findWithLockByIdInOrderByIdAsc`, `findWithLockAndRosterById` and every entity load. The probe rows (Tasks 2, 4, 5) pin that a waiter blocked on the parent holds no game or team-instance row. The ready gate greps the call count (23).
2. **Batches across parents (D3, shape B).** Leagues ascending, then groups ascending, all before any game. Pin: `archiveInFlight_batchScoreEditAcrossTwoLeagues_waitsOnTheArchivedOne_holdingNoGame`, with the archived league's id asserted higher (DB-M3). The safety argument rests on share-only parent locks, not on the order (DB-M6.4).
3. **Internal callers that already hold a lock (X3–X5, X7; O-A2b3-3).**
   - X3 holds the league share lock and re-locks it inside P1: a no-op, pinned by `createScheduledGame_activeLeague_stillCreatesBothTeamInstances` (Task 5).
   - X4, X5 and X7 are why the group half waits for Task 9.
   - F8 is the grep. Is there another caller of a gated method that holds a series, game or team-instance row first?
4. **The cost and the pre-filter decision (D3).** These are estimates, not measurements: about 1–1.5 ms per gated write, and about 10 share locks a second on a league row with 10 live games.
5. **The A2b-2 consequence (D3):** for leagues, no production writer holds an archiving league's game. For groups this holds only with Task 9.
6. **[T9] The group reorders (D9)** and the two three-party rows that prove them (DB-I1). The queue order the three-party rows expect (the archive, queued first, wins after the release) is recorded on first run.

For the **design reviewer** (SPI and GraphQL shape):

7. **The vocabulary (D2):** "parent" for a game's League or Group, "read-only" for its state, and no "owner" in a new name.
8. **`REFUSED_WHEN_PARENT_ARCHIVED` and `FLAG_KINDS` (D2, D6).** Does the kind → flag → app table hold, including SCORES having no flag of its own?
9. **`GameReadOnlyError { message, gameId }` (D5),** after `ChatRoomReadOnlyError`, in `common`, joining 40 unions.
10. **The new `GameViewerCan.leave` flag (D6)** and the client's W2.
11. **Defaults the product owner did not set** (PO-A2b3-5, -7…-11) and the four open questions.

**Rulings, so a task reviewer does not raise them again** (the controller's, 2026-11-18):
- **R3.** `ArchivedGameWriteFreezeIntegrationTest.competition` copies `ArchivedCompetitionFreezeIntegrationTest.competition`. Consolidating the fixtures stays in Later 19.
- **R4.** `refusedWhenParentArchived_holdsEveryKind`, which asserts that a constant equals `EnumSet.allOf`, is kept on purpose as the flip-set marker.
- **R6.** `toCapabilities` keeps its `refused` parameter as a pure mapping function. Production always passes the constant, and `capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag` covers the production path.
- **R5.** `GameParentLocks.writable` is test support, not production code.

## Open issues (plan defaults; the owning task's reviewer confirms or overrides)

- **None found that makes the plan unsound as scoped.** The parent check can be ordered before every game lock without redesigning core's write paths: each gated method gains one first statement (D3). The SPI points league → core, as the two existing lookups do, so it makes no module cycle (D2). Task 9 needed a third reorder (departure, DB-C1), now in its commit.
- **O-A2b3-0: nothing needs a V1 or Cerbos change** (D8). If a task finds otherwise, it stops and reports BLOCKED.
- **O-A2b3-1: the lock comes before authorization on core's game writes too** (O-A2b1-1, decided in D3 as the plain lock).
  - **Who can take it:** any signed-in caller who names game ids. Until their request fails authorization, they hold the share lock of every parent of every game in the request: one for most mutations, at most 20 for a team-instance batch (F30). The individual-update, individual-remove and team-instance-remove batches have no input cap, so they can name any number of games (DB-M5). As built, the same holds for the invitation batch and the stat-save batches: every gated method takes its parents' share locks as its first statement, before the permission check, and the stat-save inputs are not validated, so their size is unbounded too (found in Tasks 4 and 7).
  - **How long:** typically 5–15 ms, one Cerbos batch.
  - **What it blocks:** only an archive or an edit of those leagues (**[T9]** or groups). Nothing is changed, and with organic traffic a retry works.
  - **A deliberate client (DS-M7)** running concurrent loops on one game id can keep share holders overlapping, because new share lockers pass the queued UPDATE. That blocks the archive or the edit for as long as it runs, and no retry succeeds.
    - For leagues the capability is unchanged from A2b-1: its league-side game writes already lock before authorization.
    - **[T9] For groups it is new:** A2b-1's group gate runs after authorization, and group games are PRIVATE.
  - The product-facing effect is that an admin's archive or settings edit fails with a generic error while the client runs, and nothing is lost.
  - **Accept,** as A2b-1 did. Later 5 (a request-level rate limit before authorization) is the remedy if it is ever seen.
- **O-A2b3-2: an authorized caller who cannot read the parent learns that the game is read-only,** from the error and from the viewer flags (D4). They do not learn which league or group, or which of the two it is. Accept (PO-A2b3-12).
- **O-A2b3-3: internal callers of gated methods must take the parent lock first.** A gated method's gate call re-locks a parent already held, which is no wait. But a caller that holds a series, game or team-instance row and then calls a gated method takes the parent after that row, which can deadlock with an archive.
  - Today that is materialize, withdraw and a member's departure (X4, X5, X7), and only once the group half is on. Task 9 reorders all three.
  - The SPI's and `GameWriteGate`'s Javadoc say so; D1's X rows and F8's grep are the list.
  - Accept, with the Javadoc as the guard.
- **O-A2b3-4 [T9]: the group half needs reorders that the league half does not** (D9). It is the same SPI and core gate. But three group-side paths take the group share lock before any series lock, and the SPI's group half must land in the same commit.
- **O-A2b3-5: a game in progress at the moment of archive stays in progress for ever** (PO-A2b3-6, Q1). It keeps showing as live, accepts media (allowed), and nobody can end it. Ending is refused (PO); Q1 recommends allowing it.
- **O-A2b3-6: race losers and lock timeouts still get a top-level `INTERNAL_ERROR`** (O-A2b1-6, O-A2b2-5). A gated write behind an archive held longer than 10 s is one (D3; pinned in Task 2). So is a `GameParentLockMismatchException`, which cannot happen today (D2).
- **O-A2b3-7: the persistence-context residual** (O-A2b2-4) is unchanged. The gate reads scalars and loads no entity before the write's own locked load.
- **O-A2b3-8: where the brief and the code differ.**
  - **"Auto-start, auto-end jobs" and "the season job, series materialisation" (R7):** no job starts, ends or creates a game. Series materialisation is a member's `createGameFromSeriesOccurrence`, and the "materialization" job writes RSVP rows only (F17). D7 covers each job that exists.
  - **"Comments, reactions, anything else social" (PD-3):** there are none. Media, issue reports and invitations are the only social writes on a game (PO-A2b3-7).
  - **"RSVP, attendance" (PD-5):** there is no attendance feature. RSVPs exist only on group series occurrences and are already refused on an archived group's series (F19). Withdraw and departure are the RSVP paths that change a game's roster (G3, X7).
  - **R3's group archive order** is group → series → invitations and links → games, not group → series → games (F15).
  - **A2b-2's Task 7 shipped:** `archiveGroup` already cancels its upcoming games (F15), and D9 builds on it.
  - **"The callout style plan-A2a used" (R9):** plan-A2a has none (A2b-2 O-A2b2-7). This plan uses plan-A2b2's callout.
  - **The client is current through A2b-2** (`e186bde`, #118): W-A2b-1 and W-A2b-2 both ran, so W-A2b-3's sync carries only this PR.
  - **PR #178** touches none of this plan's files (Global Constraints).
- **O-A2b3-9: dead code noticed, not removed:** `AbstractStatisticService.deleteStatistics` and the ten `deleteStats` service methods have no caller (X6). They are not gated, since no entry point reaches them.
- **O-A2b3-10: `archiveLeague`'s "fails with a top-level error if a game stays locked" sentence** now needs a holder outside the application, for leagues (D3). It stays true and is left as is.
- **O-A2b3-11: inside the branch, the flags and the gate disagree between Tasks 1 and 8** (DS-M8).
  - Tasks 1 and 3–7 refuse writes while the matching flags stay true until Task 8, so an archived league's game offers buttons that every press refuses. The reverse never happens.
  - **Accepted, because the PR is squash-merged:** the intermediate commits never reach `main`, and nothing is deployed.
  - The PR must not be split or partly reverted before Task 8.
- **O-A2b3-12: SCORES has no viewer flag of its own** (D6). Today's app gates its score editor on `update` (EDIT). While both kinds are refused, the two agree. Allowing scores alone (PO-A2b3-5) would also need a client change, or a score flag. Accept until the product owner flips PD-1.

## File map

Counts are given without Task 9; **[T9]** marks what Task 9 alone adds.

- **Create (main, 7; T1):** `J:core/service/GameParentArchiveLookup.java`, `J:core/service/GameWriteGate.java` (with the nested `GameParent` and `GameParentLock`), `J:core/service/GameWriteKind.java`, `J:core/repository/GameParentRow.java`, `J:core/exception/GameParentLockMismatchException.java`, `J:common/exception/GameReadOnlyException.java`, `J:common/controller/dto/error/GameReadOnlyError.java`.
- **Modify (main Java, 35; [T9] 41):**
  - **core (13):**
    - `J:core/repository/GameRepository.java` (T1: `findParentsByIdIn`, and one Javadoc sentence on the lock order);
    - `J:core/repository/IndividualParticipantRepository.java` (T4: `findGameIdsByIdIn`);
    - `J:core/service/impl/GameLifecycleServiceImpl.java` (T1), `GameServiceImpl.java` (T3), `GameParticipantServiceImpl.java` (T4, T5), `GameInvitationServiceImpl.java` (T6), `GameCapabilityServiceImpl.java` (T8);
    - `J:core/service/dto/GameCapabilities.java`, `J:core/controller/dto/GameViewerCanGraphQLDto.java`, `J:core/controller/converter/GameCapabilitiesToGameViewerCanGraphQLDto.java` (T8: `leave`);
    - `J:core/controller/GameController.java` (T1, T3), `GameParticipantController.java` (T4, T5), `GameInvitationController.java` (T6).
  - **statistic (21; T7):** `J:statistic/service/impl/AbstractStatisticService.java`, its ten `*StatsServiceImpl.java` (constructor parameter only), and the ten `J:statistic/controller/*StatsController.java` (two catches each).
  - **league (1):** `J:league/shared/security/OwnerArchiveGate.java` (T1; **[T9]** the group half).
  - **[T9] league casual (6):** `J:league/casual/service/impl/{SeriesAccess,GameFromSeriesServiceImpl,OccurrenceRsvpServiceImpl,GameSeriesServiceImpl}.java` (`OccurrenceRsvpServiceImpl`: withdraw and `dropRsvpsForDepartedMember`), `J:league/casual/controller/{GameFromSeriesController,OccurrenceRsvpController}.java`.
- **Modify (SDL, 5; [T9] 8):**
  - `G:errors.graphqls` (T1; T9 widens the doc);
  - `G:game.graphqls` (the unions: T1, T3–T6; the `GameViewerCan` docs and `leave`: T8; T9 widens);
  - `G:statistics.graphqls` (the unions: T7);
  - **`G:schema.graphqls`** (the mutation docs: T1, T3–T7; T9 widens) (DS-I3.1);
  - `G:league/league.graphqls` (T8: the `archiveLeague` doc).
  - **[T9]** `G:group/game-series.graphqls`, `G:group/rsvp.graphqls`, `G:group/group.graphqls`.
- **Create (test, 3; T1):** `T:core/service/GameWriteGateTest.java`, `T:core/service/GameParentLocks.java` (test support: `writable(Collection<Long>)`, R5), `T:integration/ArchivedGameWriteFreezeIntegrationTest.java` (later tasks add to it).
- **Modify (test):**
  - `T:league/shared/security/OwnerArchiveGateTest` (T1; **[T9]**), `T:core/repository/GameRepositoryTest` (T1), and `T:core/repository/TeamInstanceRepositoryTest` or a new `IndividualParticipantRepositoryTest` (T4: whichever the implementer finds closer; the report names it).
  - `T:core/service/impl/{GameLifecycleServiceImplTest (T1), GameServiceImplTest (T3), GameParticipantServiceImplTest (T4, T5), GameInvitationServiceImplTest (T6), GameCapabilityServiceImplTest (T8)}`. Each gains the `setUp` stubs (Global Constraints).
  - `T:core/controller/{GameControllerGraphQlTest (T1, T3), GameParticipantControllerGraphQlTest (T4, T5), GameInvitationControllerGraphQlTest (T6)}`, `T:statistic/controller/BasketballStatsControllerGraphQlTest` (T7).
  - The eight `T:statistic/service/impl/*StatsServiceImplTest` (T7: constructor and `setUp` stub).
  - `T:configuration/graphql/SchemaConventionsTest` (T1, T3–T7; **[T9]**).
  - `T:integration/{ArchiveCompetitionRaceIntegrationTest,ArchiveRaceSupport}` (T1: the section header and the `startGame` row; T2, T4, T5, T7; **[T9]**), `T:integration/GameViewerCanIntegrationTest` (T8), `T:integration/GameMediaIntegrationTest` (T6: the media guards).
  - **[T9]** `T:league/casual/service/impl/{SeriesAccessTest,GameFromSeriesServiceImplTest,OccurrenceRsvpServiceImplTest,GameSeriesServiceImplTest}`, `T:league/casual/controller/*` for the two catches, `T:integration/ArchiveClosesTheBooksIntegrationTest` and `T:integration/GameSeriesIntegrationTest` (F32).

**Shared test fixtures (Task 1 creates them; later tasks reuse them):**
- **`ArchivedGameWriteFreezeIntegrationTest`** provisions `admin` (league creator), `homeCaptain`, `awayCaptain`, `member` and `stranger`.
  - Its helper `Competition competition(String visibility)` copies `ArchivedCompetitionFreezeIntegrationTest.competition` (F25): one season, teams Home and Away with captains, `member` with no role, and one PUBLIC basketball game, SCHEDULED, starting **a day in the past**, so A2b-2's sweep leaves it alone. **The copy is a ruling** (R3): consolidating the fixtures stays in Later 19, so a task reviewer does not raise it.
  - **`GroupGame groupGame()`** (C7), the group-game fixture that Task 1's and Task 8's group guards need and that Task 9 reuses. It follows `ArchiveClosesTheBooksIntegrationTest.groupGame()` (`:450-480`):
    1. `GroupTestFixtures` creates a group, as `admin`, with one weekly BASKETBALL series (TEAM participation).
    2. `member` joins and answers YES for the first occurrence, then materializes it, so `member` is the game's owner.
    3. A `JdbcTemplate` update moves the game's `start_date` a day into the past, so `archiveGroup`'s sweep leaves it SCHEDULED.

    It returns `(groupId, seriesId, occurrenceDate, gameId)`. `archiveGroup(groupId)` runs as `admin`. `GameViewerCanIntegrationTest` (Task 8) gets the same recipe as a private helper.
  - Variants: `inProgress(Competition)` (`startGame` before the archive); `complete(Competition)` (start, then end); `confirmed(Competition)` (the home captain reports and the away captain confirms, so FINALIZED with a confirmed result).
  - `archive(leagueId)` runs `archiveLeague` as `admin`.
  - `answer(caller, call, field)` returns `__typename`, plus `message` and `gameId` when the answer is a `GameReadOnlyError` (selected through `... on Error { message } ... on GameReadOnlyError { gameId }`).
  - The private helper `assertReadOnly(answer, gameId)` checks the type name, `gameId` and the message `"Game <id> is read-only: its league or group is archived"`.
  - SQL checks use `JdbcTemplate`.
- **`ArchiveRaceSupport`** gains (T2, T5, **[T9]**):
  - `assertTeamInstanceRowFree(tm, jdbc, teamInstanceId)` and **[T9]** `assertSeriesRowFree(tm, jdbc, seriesId)`. Each is `GameRowLockGate.holding(tm, jdbc, label, () -> jdbc.queryForObject("select id from <table> where id = ? for update", Long.class, id))`, held and released inside `assertThatCode(...).doesNotThrowAnyException()`, like `assertGameRowFree` (F23).
  - **[T9]** `GROUP_ROW_LOCK = "select id from casual_group where id = ? for no key update"`, the raw holder of the three-party rows.
  - A Javadoc line on the class (T2, League only, C5): `Every gated core game write takes its league's share lock first, so a core write behind an archive blocks on LEAGUE_SHARE_LOCK, and an archive behind a core write blocks on LEAGUE_UPDATE. A two-party row cannot deadlock, because its holder runs to completion first.`
  - **[T9]** widens it to `…its parent's share lock first, so a core write behind an archive blocks on LEAGUE_SHARE_LOCK or GROUP_SHARE_LOCK, and an archive behind a core write blocks on LEAGUE_UPDATE or GROUP_UPDATE. A two-party row cannot deadlock, because its holder runs to completion first; the cycle needs a third party (the group three-party rows).`
- **`ArchiveCompetitionRaceIntegrationTest`** gains `secondLeague()` (a second `competition()` under the same admin, created later, so with a higher league id). A second past game of a league is the existing `anotherGame(Competition)` (`:783-786`, "a second game between the same teams … also started a day ago"); no new helper is added for it (C8).

---

### Task 1: The core gate, and a game's lifecycle refuses an archived league (D2–D5; C4–C8)

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `jpa-patterns`, `springboot-test-driven-development`, `graphql-best-practice`. The races for this task's shapes are Task 2 (the A2b-2 3a/3b split).

**Files:**
- Create the seven main files of the File map with D2's and D5's shapes. Javadocs:
  - `GameParentArchiveLookup`: D2's text.
  - `GameWriteGate`: `Every gated core game write calls lockParentsOf first, before any game or team-instance row lock: an archive locks its league row first and its games after. An internal caller that already holds another row lock must take the league lock before it, or must not call a gated method.` (O-A2b3-3; League only, C5. Task 9 widens it to "parent (league or group)" and adds "or series".)
  - `GameParentLock.requireWritable`: `Call after the permission check (not found → permission → read-only → state).`
- `J:core/repository/GameRepository.java`:
  - Add `@Query("select g.id as id, g.leagueId as leagueId, g.groupId as groupId from Game g where g.id in :ids") List<GameParentRow> findParentsByIdIn(@Param("ids") Collection<Long> ids);`, with the Javadoc `Unlocked, scalar: each game's league_id and group_id, read without loading the entity so a caller can lock the league before the game. Both columns are written only at insert.` (C5; Task 9 widens "the league" to "its league or group".)
  - In `findWithLockById`'s Javadoc lock-order line (`:43-44`), `league (share, league-side writes)` becomes `league (share; league-side and core game writes)` (C5; Task 9 widens it).
- `J:league/shared/security/OwnerArchiveGate.java`:
  - `implements GameParentArchiveLookup`, with D2's two methods.
  - The class Javadoc's first sentence becomes `Refuses joins and competition writes on an archived League or Group, and (through GameParentArchiveLookup) core game writes on an archived League.` Joins and competition writes already cover groups today; only the core-game clause is League-only (C5). Task 9 widens it.
  - The group half's Javadoc states the behaviour, with no task or plan reference (C6): `A game of a group is never refused: groupIds are neither locked nor reported archived.`
- `J:core/service/impl/GameLifecycleServiceImpl.java`: the constructor gains `GameWriteGate gameWriteGate` (last). In `startGame`, `endGame`, `finalizeGameResults`, `unfinalizeGameResults` and `cancelGame`:
  1. `GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(id));` as the first statement.
  2. `parentLock.requireCovers(game);` right after `findWithLockById`.
  3. `parentLock.requireWritable(game.getId(), <kind>);` right after `assertCanPerform` (for `cancelGame`, after the `CANCEL` check). It comes before `next(...)`, the end-date check, the hooks and the save.
  - The kinds: START, END, FINALIZE, UNFINALIZE, CANCEL.
  - `finalizeForConfirmedResult`, `unfinalizeForVoidedResult` and `cancelForOwnerArchive` are untouched.
- `J:core/controller/GameController.java`: `handleLifecycleTransition` (`:364-372`) and `cancelGame` (`:348-362`) catch `GameReadOnlyException` (D5).
- SDL:
  - `G:errors.graphqls` gains the type right after `ChatRoomReadOnlyError` (D5).
  - `G:game.graphqls` adds `| GameReadOnlyError` to `StartGameResult`, `EndGameResult`, `FinalizeGameResultsResult`, `UnfinalizeGameResultsResult` and `CancelGameResult`.
  - `G:schema.graphqls:391-412`: **append** D5's sentence to the existing description of each of the five mutations. Every one already has a description (DS-I3.1).
- `T:integration/ArchiveCompetitionRaceIntegrationTest`:
  - The one A2b-2 row this task breaks is rewritten here (Step 3–4).
  - **The section header above it** (`:545-547`, "a core game write takes no league lock, so the archive waits on the game") becomes false in this task, so it is rewritten here (C17): `The sweep and core game writes: a gated core write takes the league's share lock first, so the archive waits on its own league update; a write that takes no league lock makes the archive wait on the game, and the archive decides from the locked row.` That stays true after Task 4 replaces the batch row and Task 2 adds the raw-holder rows under it.
- `T:core/service/GameParentLocks.java` (test support, R5).
- Tests: `GameWriteGateTest` (create), `OwnerArchiveGateTest`, `GameRepositoryTest`, `GameLifecycleServiceImplTest` (constructor and `setUp` stub), `GameControllerGraphQlTest`, `SchemaConventionsTest`, `ArchivedGameWriteFreezeIntegrationTest` (create, with its fixture).

**Interfaces:**
- Produces `GameParentArchiveLookup`, `GameWriteGate.lockParentsOf` / `readOnlyGameIds` / `REFUSED_WHEN_PARENT_ARCHIVED`, `GameParent`, `GameParentLock`, `GameWriteKind`, `GameParentLockMismatchException`, `GameReadOnlyException` / `GameReadOnlyError`, and `GameRepository.findParentsByIdIn`.
- Produces the test support `GameParentLocks.writable` (R5).
- Produces `SchemaConventionsTest.ArchivedFreeze.gameWriteUnions_carryGameReadOnlyError`, whose `List<String> unions` later tasks append to, the 20 statistic unions included, so the name stays true (C21). Also `openGameWriteUnions_stayWithoutGameReadOnlyError`.
- Produces the `ArchivedGameWriteFreezeIntegrationTest` fixture, with `groupGame()` (File map).

- [ ] **Step 1: Failing tests**
```java
// GameWriteGateTest (mocks: GameRepository, GameParentArchiveLookup)
@Test void lockParentsOf_emptyInput_noQueryNoLock() { /* verifyNoInteractions(gameRepository, lookup); empty lock */ }
@Test void lockParentsOf_readsParentColumnsOnly_neverLoadsAGame() {
  /* verify(gameRepository).findParentsByIdIn(..); never findById, findAllById, findWithLockById, findWithLockByIdInOrderByIdAsc */ }
@Test void lockParentsOf_locksTheParentsOfTheGames_andMarksTheReadOnlyOnes() {
  /* rows g1→L10, g2→L11, g3→G5, g4→none; lookup.lockArchived({10,11},{5}) → leagues {11}, groups {};
     lock.parentsByGameId has all four, readOnlyGameIds {g2}; InOrder findParentsByIdIn → lockArchived */ }
@Test void parentLock_requireCovers_gameNotPreRead_throwsMismatch() { }
@Test void parentLock_requireCovers_loadedLeagueDiffersFromThePreRead_throwsMismatch() { /* DB-M2: pre-read L10, entity L11 */ }
@Test void parentLock_requireWritable_readOnlyAndRefusedKind_throwsGameReadOnlyWithItsId_writablePasses() { }
@Test void parentLock_requireWritable_batch_namesTheLowestReadOnlyGame() { /* {g7: SCORES, g3: SCORES, g5: ROSTER}, g3 and g5 read-only → g3 */ }
@Test void refusedWhenParentArchived_holdsEveryKind() { /* EnumSet.allOf(GameWriteKind.class); in every default's flip set.
  A ruling (R4): a constant-equals test kept on purpose as the flip-set marker; a task reviewer does not raise it */ }
@Test void readOnlyGameIds_readsUnlocked_andSkipsTheLookupWhenNoGameHasAParent() { /* lookup.archived(..) once; never lockArchived */ }
// OwnerArchiveGateTest (existing class; GameParentArchiveLookup half)
@Test void gameParentLookup_lockArchived_locksEachLeagueInAscendingIdOrder_andReturnsTheArchivedOnes() {
  /* input {9, 3, 7}: InOrder lockArchivedForShare(3), (7), (9); 7 archived → leagueIds {7} */ }
@Test void gameParentLookup_lockArchived_locksNoGroup() { /* verify(groupRepository, never()).lockArchivedForShare(any()); groupIds {} */ }
@Test void gameParentLookup_archived_readsLeaguesWithoutALock() { /* findIdsByIdInAndStatus; never lockArchivedForShare */ }
// GameRepositoryTest @Nested ParentLookup (a guard once the finder is declared)
@Test void findParentsByIdIn_leagueSeriesAndParentlessGames_missingIdAbsent() { /* insertLeagueGame, insertSeriesGame, a plain game; 999_999L absent */ }
// GameLifecycleServiceImplTest (constructor gains the gate mock; setUp stub per Global Constraints)
// @Nested StartGame
@Test void start_locksTheParentBeforeTheGame() { /* InOrder gameWriteGate.lockParentsOf(List.of(ID)) → gameRepository.findWithLockById(ID) */ }
@Test void start_readOnly_permitted_throwsGameReadOnly_nothingSavedNothingPublished() { /* lock (ID read-only) */ }
@Test void start_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() { }
@Test void start_readOnly_inProgressGame_throwsGameReadOnly_notInvalidTransition() { }
@Test void start_lockedGameNotCoveredByThePreRead_throwsMismatch() { /* the lock covers nothing */ }
// @Nested EndGame / FinalizeGameResults / UnfinalizeGameResults / CancelGame: one read-only test and one InOrder test each
@Test void end_readOnly_throwsGameReadOnly_beforeTheDateCheck() { /* eventTime before startDate still answers read-only */ }
@Test void finalize_readOnly_completeGame_throwsGameReadOnly_noSave() { }
@Test void unfinalize_readOnly_hooksNeverRun() { /* verify(finalizationHook, never()).beforeUnfinalize(any(), any()) */ }
@Test void cancel_readOnly_afterReadAndCancelChecks_noEvent() { }
@Test void cancel_unreadable_readOnly_throwsGameNotFound_notReadOnly() { }
// The internal steps stay ungated (R2)
@Test void finalizeForConfirmedResult_unfinalizeForVoidedResult_cancelForOwnerArchive_neverCallTheGate() { /* verifyNoInteractions(gameWriteGate) */ }
// GameControllerGraphQlTest
@Test void startGame_readOnly_returnsGameReadOnlyError() { /* service throws new GameReadOnlyException(7L): __typename, gameId "7", message */ }
// + endGame_, finalizeGameResults_, unfinalizeGameResults_, cancelGame_readOnly_returnsGameReadOnlyError
// SchemaConventionsTest.ArchivedFreeze
@Test void gameWriteUnions_carryGameReadOnlyError() { /* List.of(StartGameResult, EndGameResult, FinalizeGameResultsResult, UnfinalizeGameResultsResult, CancelGameResult);
  Tasks 3–7 append, Task 7 the 20 statistic unions */ }
@Test void gameReadOnlyError_namesOnlyTheGame() {
  /* fields exactly message, gameId (the invitationOwnerArchivedError_hasNoIdField precedent); description starts "This Game is read-only" */ }
@Test void openGameWriteUnions_stayWithoutGameReadOnlyError() {
  /* CreateGameResult, AddGameEditorResult, RemoveGameEditorResult, TransferGameOwnershipResult, AcceptGameInvitationResult,
     DeclineGameInvitationResult, CancelGameInvitationResult, AddGameMediaLinkResult, DeleteGameMediaResult, StartLivestreamResult,
     EndLivestreamResult, UpdateLivestreamResult, LivestreamHeartbeatResult, ConfirmGameMediaUploadResult, ReportGameIssueResult */ }
// ArchivedGameWriteFreezeIntegrationTest (fixture: File map)
@Test void startGame_archived_admin_returnsGameReadOnlyError_gameStaysScheduled() { }
@Test void endGame_archived_inProgressGame_returnsGameReadOnlyError_gameStaysInProgress() { /* PO-A2b3-6 pinned (in its flip set) */ }
@Test void finalizeGameResults_archived_completeGame_returnsGameReadOnlyError() { }
@Test void unfinalizeGameResults_archived_confirmedGame_returnsGameReadOnlyError_confirmationKept() { /* game FINALIZED, confirmed_at set (PO-A2b1-2) */ }
@Test void cancelGame_archived_pastScheduledGame_returnsGameReadOnlyError_gameStaysScheduled() { }
@Test void startGame_member_sameAnswerForArchivedAndActiveLeague() { /* guard: a member has no game:start; the same top-level FORBIDDEN on both */ }
@Test void cancelGame_stranger_privateGame_sameAnswerForArchivedAndActiveLeague() { /* guard: GameNotFoundError on both (R8) */ }
@Test void startGame_activeLeague_admin_stillStarts() { /* guard */ }
@Test void startGame_groupGame_archivedGroup_stillStarts() { /* guard on groupGame(): the owner (member) starts it after archiveGroup → StartGameResponse */ }
```
- [ ] **Step 2: RED.** First create the stubs:
  - the types;
  - `lockParentsOf` returning `new GameParentLock(Map.of(), Set.of())` **without a query**;
  - `requireCovers` and `requireWritable` with empty bodies;
  - `readOnlyGameIds` returning `Set.of()`;
  - the SPI methods returning empty answers;
  - the finder declared;
  - the test support `GameParentLocks.writable`;
  - the constructor parameter, unused.
  - **Not in RED:** the SDL type `GameReadOnlyError` and the five union members. They are added in GREEN (C19). The test `gameReadOnlyError_namesOnlyTheGame` is written in Step 1 and fails in RED, because the type does not exist yet. If a schema-convention test fails in RED on the unused `GameReadOnlyError` record, add the bare SDL type in RED instead, and record `namesOnlyTheGame` as a guard.

  Then run `./gradlew test --tests "*.GameWriteGateTest" --tests "*.OwnerArchiveGateTest" --tests "*.GameRepositoryTest" --tests "*.GameLifecycleServiceImplTest" --tests "*.GameControllerGraphQlTest" --tests "*.SchemaConventionsTest" --tests "*.ArchivedGameWriteFreezeIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2b3/t1-red.log`. Expected:
  - **`GameWriteGateTest`:** the query, lock and marking tests fail, **`lockParentsOf_readsParentColumnsOnly_neverLoadsAGame` among them**: the stub never calls `findParentsByIdIn` (C1). The `requireCovers`, `requireWritable` and kind-set tests fail until their bodies exist.
  - **`OwnerArchiveGateTest`:** the lookup tests fail, because nothing is locked.
  - **`GameLifecycleServiceImplTest`:** the `InOrder` and read-only tests fail. The gate is never called, or the game is started.
  - **The controller tests** get a top-level error.
  - **`SchemaConventionsTest`:** the union test fails on five, and `gameReadOnlyError_namesOnlyTheGame` fails because the type is absent.
  - **The integration read-only tests** get the success type or a state error.
  - **Guards that pass:** `emptyInput`, `locksNoGroup`, `findParentsByIdIn_…`, the permission-denied and unreadable tests, `…neverCallTheGate`, `openGameWriteUnions_…`, and the member, stranger, active and group guards.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 command plus `--tests "*.CoreCancelGameIntegrationTest" --tests "*.GameLockConcurrencyIntegrationTest" --tests "*.GameResultUnfinalizeIntegrationTest" --tests "*.ConfirmFinalizesIntegrationTest" --tests "*.ArchiveCompetitionRaceIntegrationTest" --tests "*.ArchiveClosesTheBooksIntegrationTest" --tests "*.ModularityTests"`, then the full suite.
  - **Expected to break:** `ArchiveCompetitionRaceIntegrationTest.startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheGame_thenLeavesItInProgress`. Its wait site moves to the league (F24, D10). Rewrite it in this commit as D10 says:
    - rename it `startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheLeague_thenLeavesItInProgress`;
    - change its wait site from `GAMES_IN_ID_ORDER_LOCK` to `LEAGUE_UPDATE`;
    - give it the Javadoc `startGame takes the league's share lock first, so the archive's id query runs after the start commits and no longer selects the game.`;
    - keep the outcome assertions;
    - rewrite the section header above it, as listed in Files (C17).

    Record it in the report.
  - **Stop gate:** commit nothing and report BLOCKED with the log if any of these happens:
    - `ModularityTests` fails;
    - any other A2b-1 or A2b-2 race row changes its answer or deadlocks;
    - any other test outside this task's files breaks.
- [ ] **Step 5: Mutation checks** (revert each after it fails; record the failing test):
  - (a) Move `lockParentsOf` after `findWithLockById` in `startGame`: `start_locksTheParentBeforeTheGame` fails. (Task 2's probe row is the database-level pin.)
  - (b) Raise `requireWritable` before `assertCanPerform`: `start_readOnly_permissionDenied_…` fails.
  - (c) Raise it after `next(START)`: `start_readOnly_inProgressGame_…` fails (InvalidGameStatusTransition).
  - (d) Drop `END` from `REFUSED_WHEN_PARENT_ARCHIVED`: exactly `refusedWhenParentArchived_holdsEveryKind`, `end_readOnly_throwsGameReadOnly_beforeTheDateCheck` (the unit test reads the same static set, DS-I3.5) and `endGame_archived_inProgressGame_…` fail. Record it: this is PO-A2b3-6's flip set. From Task 8 on, `capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag` fails too, on its `end` assertion (C4).
  - (e) In `OwnerArchiveGate.lockArchived(Set, Set)`, iterate the leagues unsorted: the ascending-order test fails.
  - (f) Call the gate from `unfinalizeForVoidedResult`: `…neverCallTheGate` fails.
  - (g) Make `requireCovers` check only that the id is present: `…loadedLeagueDiffersFromThePreRead_…` fails.
- [ ] **Step 6: Commit** `feat(games): a game of an archived league can't be started, ended, cancelled, finalized or reopened`.

### Task 2: The single-game races, through the real services (D3, D10; R4)

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `postgres-patterns`, `springboot-test-driven-development`.

**Files:** tests only.
- `T:integration/ArchiveCompetitionRaceIntegrationTest`: new rows, including the two sweep rows with raw holders. A2b-2's `startGameInFlight_…` row was rewritten in Task 1.
- `T:integration/ArchiveRaceSupport`: the class Javadoc line, League only (File map; C5). Task 9 widens it.

**Interfaces:** consumes Task 1's gate.

**RED for a test-only task** (A2b-2 DS-M9). Each row's RED is shown by reverting Task 1's `lockParentsOf` call in the method under test. The revert is in the working tree only, never committed, never `git stash`. The report records both runs.

- [ ] **Step 1: Tests**
```java
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_startGame_waitsOnTheLeagueWithoutHoldingTheGame() {
  // past game. waiterBehindThenProbe(holder: leagueService.archiveLeague(leagueId, principal(admin)), waitSite: LEAGUE_SHARE_LOCK,
  //   waiter: admin startGame via GraphQL, probe: assertGameRowFree(…, gameId)) → "GameReadOnlyError"; game SCHEDULED
}
// startGameInFlight_onAnUpcomingGame_archiveWaitsOnTheLeague_thenLeavesItInProgress: rewritten in Task 1; its RED is Step 3's
@Test void archiveInFlight_unfinalize_waitsOnTheLeagueWithoutHoldingTheGame_confirmationKept() {
  // past game reported and confirmed beforehand (FINALIZED). waiterBehindThenProbe(holder: archiveLeague, LEAGUE_SHARE_LOCK,
  //   waiter: admin unfinalizeGameResults, probe: assertGameRowFree) → "GameReadOnlyError"; FINALIZED; confirmed_at set
}
@Test void unfinalizeInFlight_archiveWaitsOnTheLeague_thenArchives_confirmationCleared() {
  // waiterBehind(holder: gameLifecycleService.unfinalizeGameResults(gameId, principal(admin)), waitSite: LEAGUE_UPDATE,
  //   waiter: admin archiveLeague) → "ArchiveLeagueResponse"; COMPLETE; confirmed_at null; league ARCHIVED
}
@Test void archive_lowerUpcomingGameHeldRaw_waitsOnIt_holdingNoHigherGame() {
  // A2b-2 DB-I2's id-order pin, moved off the batch writer. Two upcoming games lo < hi.
  // new GameRowLockGate(tm, gameRepository, jdbc, lo).hold(); submit archive; awaitWaiterOn(GAMES_IN_ID_ORDER_LOCK);
  // assertGameRowFree(…, hi); release → "ArchiveLeagueResponse, cancelled 2"
}
@Test void archive_upcomingGameStartedByARawHolder_waitsOnIt_thenSkipsIt() {
  // DB-M4: A2b-2's "the sweep decides from the locked rows" race pin, kept without a production writer.
  // GameRowLockGate.holding(tm, jdbc, label, () -> jdbc.update("update game set game_status = 'IN_PROGRESS' where id = ?", gameId)).hold();
  // submit archive; awaitWaiterOn(GAMES_IN_ID_ORDER_LOCK); release → "ArchiveLeagueResponse, cancelled 0"; IN_PROGRESS
}
@Test void archiveHeldPastLockTimeout_startGame_topLevelError_nothingChanged() {
  // ~10 s. GameRowLockGate.holding(…, () -> leagueService.archiveLeague(leagueId, principal(admin))).hold();
  // A patient tester with both timeouts raised (DB-M1, F23): admin.tester().mutate()
  //   .webTestClient(client -> client.responseTimeout(Duration.ofSeconds(20))).responseTimeout(Duration.ofSeconds(20)).build();
  // on a pool thread: startGame on a past game; keep the holder until that call returns;
  // response.errors() is one INTERNAL_ERROR, and .path("startGame").pathDoesNotExist() (StartGameResult! is non-null);
  // game SCHEDULED; then release; league ARCHIVED
}
```
- [ ] **Step 2: Revisit the A2b-2 batch row.** `batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsHoldingNoGame` stays as it is until Task 4, which gates the batch and replaces it. It is green after Task 1.
- [ ] **Step 3: RED by reverting** (`t2-red.log`). Revert Task 1's gate call in `startGame` and in `unfinalizeGameResults`, run `./gradlew test --tests "*.ArchiveCompetitionRaceIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2b3/t2-red.log`, then restore. Expected:
  - **The two archive-in-flight rows** fail at `awaitWaiterOn(LEAGUE_SHARE_LOCK)`: the write never takes the league lock, it starts or unfinalizes, and the answer is a success type.
  - **The two write-in-flight rows** fail at `awaitWaiterOn(LEAGUE_UPDATE)`, for different reasons (C14):
    - **The `startGame` row** (an upcoming game): the archive waits on the game the holder locked, at `GAMES_IN_ID_ORDER_LOCK`.
    - **The `unfinalize` row** (a past FINALIZED game): the archive does not wait at all. Its sweep never selects that game, so it locks nothing the holder holds and commits at once.
  - **The lock-timeout row** fails: the start succeeds at once.
  - **The two raw-holder sweep rows** pass either way. They are guards of A2b-2's sweep, recorded.
- [ ] **Step 4: GREEN** on Task 1's code: `./gradlew test --tests "*.ArchiveCompetitionRaceIntegrationTest" --tests "*.ArchiveJoinRaceIntegrationTest" --tests "*.GameLockConcurrencyIntegrationTest" 2>&1 | tee .superpowers/sdd/plan-A2b3/t2.log`, then the full suite. **Stop gate:** commit nothing and report BLOCKED with the log if any of these happens:
  - any row deadlocks (`40P01`);
  - `awaitWaiterOn` times out on the branch;
  - a probe fails (the waiter holds the game);
  - any A2b-1 or A2b-2 row changes its answer.
- [ ] **Step 5: Mutation checks** (on Task 1's code, reverted after):
  - (a) Move `lockParentsOf` after `findWithLockById` in `startGame`. `archiveInFlight_startGame_…`'s probe fails: the waiter holds the game while it waits on the league. (With an upcoming game instead, the mutated start would just wait on the game the archive holds: a wait, not a deadlock, because the harness runs the archive to completion first, DB-I1.)
  - (b) In `cancelForOwnerArchive`, lock with `findWithLockById` per id in descending order (A2b-2 T3b (d)): `archive_lowerUpcomingGameHeldRaw_…`'s probe fails.
  - (c) In `cancelForOwnerArchive`, load the games with `findAllById` before the locked select (A2b-2 T3b (b)): `archive_upcomingGameStartedByARawHolder_…` fails (a stale SCHEDULED instance: the archive overwrites IN_PROGRESS or throws).
- [ ] **Step 6: Commit** `test(games): pin the archive's races with a game's lifecycle writes, both orders, and the lock timeout`.

### Task 3: An archived league's games can't be edited or deleted (C2, C3)

**Seat:** `design`. **Tier:** standard.

**Files:**
- `J:core/service/impl/GameServiceImpl.java`: the constructor gains `GameWriteGate gameWriteGate` (last).
  - **`updateGame` (`:400-452`):**
    1. `GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(request.getId()));` first.
    2. `parentLock.requireCovers(locked)` right after the locked load (`:404-406`, which binds the result), before `getGameStrict`'s read check and the permission check (D4, C9).
    3. `parentLock.requireWritable(game.getId(), GameWriteKind.EDIT)` right after the `UPDATE` check (`:409-418`), before the first `callIfNotOmitted…`. So the read-only answer beats `InvalidDateRangeError` and an empty input.
  - **`deleteGame` (`:454-475`):**
    1. The gate call first.
    2. The locked load (`:459`) binds its result. A missing game still returns `Optional.empty()` (`:459-461`); otherwise `parentLock.requireCovers(locked)` runs right after it, before `getGame`'s read check (D4, C9).
    3. Inside `ifPresent`: the `DELETE` check, then `requireWritable(…, GameWriteKind.DELETE)`, then `deleteById`.
  - The "Lock first" comments (`:403, :457-458`) start `Parent first, then the game:`.
- `J:core/controller/GameController.java`: `updateGame` (`:203-217`) and `deleteGame` (`:219-229`) catch `GameReadOnlyException`. The catch goes before `updateGame`'s `IllegalStateException` catch. That order is not needed for correctness, because the exception is not an `IllegalStateException`, but it keeps the catches readable.
- SDL:
  - `G:game.graphqls`: `UpdateGameResult` and `DeleteGameResult` gain the member.
  - `G:schema.graphqls:336, 340`: D5's sentence is appended to the two mutation descriptions.
- Tests: `GameServiceImplTest` (constructor, `setUp` stub), `GameControllerGraphQlTest`, `SchemaConventionsTest` (append the two), `ArchivedGameWriteFreezeIntegrationTest`.

**Interfaces:** consumes Task 1's gate and fixture.

- [ ] **Step 1: Failing tests**
```java
// GameServiceImplTest @Nested UpdateGame / DeleteGame
@Test void update_locksTheParentBeforeTheGame() { /* InOrder gameWriteGate.lockParentsOf(List.of(ID)) → gameRepository.findWithLockById(ID) */ }
@Test void update_readOnly_invalidDates_throwsGameReadOnly_notInvalidDateRange() { }
@Test void update_readOnly_emptyInput_throwsGameReadOnly_notNoOp() { }
@Test void update_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() { }
@Test void delete_readOnly_owner_throwsGameReadOnly_nothingDeleted() { /* deleteById never */ }
@Test void delete_missingGame_returnsEmpty() { /* guard: the pre-read finds nothing, the lock is empty, no read-only answer */ }
@Test void delete_readOnly_notTheOwner_throwsAccessDenied_notReadOnly() { }
// GameControllerGraphQlTest: updateGame_readOnly_…, deleteGame_readOnly_returnsGameReadOnlyError
// ArchivedGameWriteFreezeIntegrationTest
@Test void updateGame_archived_admin_newStartDate_returnsGameReadOnlyError_startUnchanged() { }
@Test void updateGame_archived_pastGameIntoTheFuture_isRefused_soNoUpcomingGameReappears() { /* closes O-A2b2-2: start_date and SCHEDULED unchanged */ }
@Test void updateGame_archived_descriptionOnly_returnsGameReadOnlyError() { /* PO-A2b3-10 / Q2's flip set */ }
@Test void deleteGame_archived_owner_returnsGameReadOnlyError_gameStays() { /* the scheduling admin is the owner */ }
@Test void updateGame_activeLeague_admin_stillUpdates() { /* guard */ }
```
- [ ] **Step 2: RED** (`t3-red.log`, the Step 1 classes; the constructor parameter added unused). Expected:
  - The `InOrder` and read-only tests fail.
  - The integration read-only tests get `UpdateGameResponse` / `DeleteGameResponse`.
  - The union test fails on two.
  - `delete_missingGame_…`, the permission tests and the active guard pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.GameLockConcurrencyIntegrationTest" --tests "*.GameIntegrationTest" --tests "*.CoreCancelGameIntegrationTest"`, then the full suite. (`GameIntegrationTest` is the existing class that exercises `updateGame` / `deleteGame`, C13.)
- [ ] **Step 5: Mutation checks:**
  - (a) Raise the read-only answer before the `UPDATE` check: `update_readOnly_permissionDenied_…` fails.
  - (b) Raise it after the date checks: `update_readOnly_invalidDates_…` fails.
  - (c) Drop `EDIT` from the set (Q2's flip): the three `updateGame_archived_…` tests and `refusedWhenParentArchived_holdsEveryKind` fail, and delete still refuses. Record it.
- [ ] **Step 6: Commit** `feat(games): an archived league's games can't be edited or deleted`.

### Task 4: Scores and team details can't be edited; the batch races (P5–P8; D3 shape B)

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `jpa-patterns`, `postgres-patterns`, `springboot-test-driven-development`.

**Files:**
- `J:core/repository/IndividualParticipantRepository.java`: `@Query("select distinct ip.game.id from IndividualParticipant ip where ip.id in :ids") Set<Long> findGameIdsByIdIn(@Param("ids") Collection<Long> ids);`, with the Javadoc `The distinct game ids of the given participants, read from the FK column without loading any Game.` (the `TeamInstanceRepository` precedent).
- `J:core/service/impl/GameParticipantServiceImpl.java`: the constructor gains `GameWriteGate gameWriteGate` (last).
  - **The kinds of an update request** come from a private `static Set<GameWriteKind> kindsOf(UpdateTeamInstanceRequest)`:
    - SCORES when `metadata` is given;
    - ROSTER when `name`, `description` or `userIds` is given;
    - SCORES when nothing is given: an empty edit is answered like a score edit, because the read-only answer beats a no-op.
    - Individual requests are always SCORES.
  - **`updateTeamInstance` (`:367-415`):**
    1. After `findGameIdById` (`:372-374`, unchanged; it takes no lock), `gameWriteGate.lockParentsOf(List.of(gameId))`.
    2. Then the game lock, then `requireCovers(game)`.
    3. After the `UPDATE` check (`:382-388`), `requireWritable(gameId, kindsOf(request).toArray(…))`, before `updateTeamInstanceFields`.
  - **`updateTeamInstances` (`:417-487`):**
    1. `lockParentsOf(gameIds)` between `findGameIdsByIdIn` (`:424`) and `findWithLockByIdInOrderByIdAsc` (`:426`).
    2. After the load, `requireCovers(ti.getGame())` for each loaded team instance.
    3. After `assertBatchPermitted`, and **before the write loop**, `requireWritable(kindsByGameId)`, built from every request. The batch is refused whole, and the error names the lowest read-only game.
  - **`updateIndividualParticipant` (`:533-570`) and `updateIndividualParticipants` (`:572-625`):**
    1. `lockParentsOf(individualParticipantRepository.findGameIdsByIdIn(ids))` first.
    2. Then the existing load, `requireCovers`, and the permission check.
    3. Then `requireWritable(…, SCORES)` (for the batch, the map form), before the stat-entry-mode check and any write.
  - **Comments:** the lock comments at `:370-371` and `:422-423` start `Lock the parents, then the game(s):`.
- `J:core/controller/GameParticipantController.java`: `updateGameParticipant` / `updateGameParticipants` catch `GameReadOnlyException`.
- SDL: `G:game.graphqls`: `UpdateGameParticipantResult` and `UpdateGameParticipantsResult` gain the member. `G:schema.graphqls`: the two mutation descriptions gain the sentence.
- Tests:
  - `GameParticipantServiceImplTest` (constructor; `setUp` stubs, including the pre-reads, Global Constraints);
  - the repository test (File map);
  - `GameParticipantControllerGraphQlTest`, `SchemaConventionsTest`, `ArchivedGameWriteFreezeIntegrationTest`;
  - `ArchiveCompetitionRaceIntegrationTest` (the batch rows; A2b-2's batch row replaced).

**Interfaces:** consumes Task 1. Produces `IndividualParticipantRepository.findGameIdsByIdIn` and `ArchiveCompetitionRaceIntegrationTest.secondLeague()`. The second past game uses the existing `anotherGame(Competition)` (C8).

- [ ] **Step 1: Failing tests**
```java
// GameParticipantServiceImplTest @Nested UpdateTeamInstance / UpdateTeamInstances / UpdateIndividual…
@Test void updateTeamInstance_locksTheParentBetweenTheScalarReadAndTheGameLock() {
  /* InOrder teamInstanceRepository.findGameIdById → gameWriteGate.lockParentsOf(List.of(GAME_ID)) → gameRepository.findWithLockById */ }
@Test void updateTeamInstance_readOnly_scoreEdit_throwsGameReadOnly_noMetadataWritten_noHook() {
  /* participantMetadataService never; gameScoreEditHook never; teamInstanceRepository.save never */ }
@Test void updateTeamInstance_readOnly_renameOnly_throwsGameReadOnly() { /* ROSTER */ }
@Test void updateTeamInstance_readOnly_managerOnlyModeNonManager_throwsGameReadOnly_notAccessDenied() { /* read-only before the stat-entry-mode check */ }
@Test void updateTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() { }
@Test void updateTeamInstances_locksParentsBeforeTheGamesInIdOrder() { /* InOrder findGameIdsByIdIn → lockParentsOf(gameIds) → findWithLockByIdInOrderByIdAsc */ }
@Test void updateTeamInstances_oneReadOnlyGame_refusesTheWholeBatch_nothingWritten() { /* two games, the second read-only: updateTeamMetadata never, saveAll never */ }
@Test void updateTeamInstances_namesTheLowestReadOnlyGame_acrossKinds() { /* a SCORES item on game 9 and a ROSTER item on game 4, both read-only → 4 */ }
@Test void updateIndividualParticipant_locksTheParentBeforeTheLoad_readOnly_throws() { }
@Test void updateIndividualParticipants_readOnly_refusesTheWholeBatch() { }
// repository test
@Test void individualParticipant_findGameIdsByIdIn_distinctGames_missingIdsIgnored() { /* a guard once declared */ }
// GameParticipantControllerGraphQlTest: updateGameParticipant_readOnly_…, updateGameParticipants_readOnly_returnsGameReadOnlyError
// ArchivedGameWriteFreezeIntegrationTest
@Test void updateGameParticipant_archived_admin_scoreEdit_returnsGameReadOnlyError_scoreUnchanged() { }
@Test void scoreEdit_archived_confirmedGame_isRefused_standingsDoNotMove() {
  /* the case LeagueGameResultIntegrationTest.ownerEditFlipsWinnerAfterConfirm pins on an active league: Season.standings before == after */ }
@Test void updateGameParticipants_archived_admin_returnsGameReadOnlyError_noScoreChanged() { }
@Test void renameTeamInstance_archived_admin_returnsGameReadOnlyError_nameUnchanged() { /* ROSTER */ }
@Test void scoreEdit_activeLeague_admin_stillEdits() { /* guard */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_batchScoreEdit_waitsOnTheLeagueHoldingNoGame() {
  // two past games of the league: competition()'s own and anotherGame(competition). waiterBehindThenProbe(holder: archiveLeague, waitSite: LEAGUE_SHARE_LOCK,
  //   waiter: admin updateGameParticipants over one team instance of each, probe: assertGameRowFree on both)
  //   → "GameReadOnlyError"; both scores unchanged
}
@Test void batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsOnTheLeague_thenCancelsBoth() {
  // A2b-2's DB-I2 row, replaced (F24, D10): waiterBehind(holder: gameParticipantService.updateTeamInstances(…, principal(admin)),
  //   waitSite: LEAGUE_UPDATE, waiter: archive) → "ArchiveLeagueResponse, cancelled 2"; both scores 2
}
@Test void archiveInFlight_batchScoreEditAcrossTwoLeagues_waitsOnTheArchivedOne_holdingNoGame() {
  // DB-M3: game a in league A = competition() (active), game b in league B = secondLeague() (being archived), same admin;
  //   assertThat(B.leagueId()).isGreaterThan(A.leagueId()) first, so the batch holds A's share lock while it waits on B.
  // waiterBehindThenProbe(holder: archiveLeague(B), waitSite: LEAGUE_SHARE_LOCK, waiter: admin updateGameParticipants over a and b,
  //   probe: assertGameRowFree(a), assertGameRowFree(b)) → "GameReadOnlyError" with gameId b; a's score unchanged too (the whole batch)
}
```
- [ ] **Step 2: RED** (`t4-red.log`; the Step 1 classes and `ArchiveCompetitionRaceIntegrationTest`, with the constructor parameter and the finder declared). Expected:
  - The `InOrder` and read-only unit tests fail. The existing participant tests stay green only with the pre-read stubs (DS-I3.4); a failure there means a stub is missing, not a behaviour change.
  - The integration read-only tests get the success type, and the union test fails on two.
  - `archiveInFlight_batchScoreEdit_…` and `…AcrossTwoLeagues_…` fail at `awaitWaiterOn(LEAGUE_SHARE_LOCK)`: the batch locks its games and edits them.
  - `batchScoreEditInFlight_…_thenCancelsBoth` fails at `awaitWaiterOn(LEAGUE_UPDATE)`. A2b-2's original row passes on this code.
  - The permission tests, the repository guard and the active guard pass.
- [ ] **Step 3–4: Implement; GREEN.** Delete A2b-2's `batchScoreEditInFlight_acrossTwoUpcomingGames_archiveWaitsHoldingNoGame`. It breaks here, because the batch now waits on the league, and Task 2's raw row and this task's replacement replace it (D10).
  - **Record the input caps** of `updateGameParticipants` (individuals) and `removeGameParticipants` in the report. F30 found none; confirm it.
  - Run the Step 2 command plus `--tests "*.GameLockConcurrencyIntegrationTest" --tests "*.ScoreEditAuditIntegrationTest" --tests "*.LeagueGameResultIntegrationTest" --tests "*.GameParticipant*IntegrationTest"`, then the full suite.
  - **Stop gate:** Task 2's. In addition, `GameLockConcurrencyIntegrationTest.batchScoreEdits_oppositeGameOrder_noDeadlock` must stay green: batch edits still lock games in id order (R3).
- [ ] **Step 5: Mutation checks:**
  - (a) Move `lockParentsOf` after `findWithLockByIdInOrderByIdAsc`: the `InOrder` test fails, and the two-league row's probe fails (the batch holds a).
  - (b) Check read-only inside the write loop, per item: `…refusesTheWholeBatch_nothingWritten` fails.
  - (c) Drop `SCORES` from the set (PD-1's flip): the score tests fail, and `renameTeamInstance_archived_…` still passes. Record it. Task 8's mapping test documents that no flag follows SCORES (O-A2b3-12).
  - (d) Check the kinds one at a time, throwing for the first kind's lowest game: `…namesTheLowestReadOnlyGame_acrossKinds` fails.
- [ ] **Step 6: Commit** `feat(games): an archived league's games' scores and team details can't be edited`.

### Task 5: Nobody can be added to or removed from an archived league's games (P1–P4, P9–P17)

**Seat:** `database-reviewer`. **Tier:** standard. **Skills:** `jpa-patterns`.

**Files:**
- `J:core/service/impl/GameParticipantServiceImpl.java`:
  - **Roster actions (P9, P10, P12, P13).** `lockTeamInstanceForRosterAction` (`:895-912`) takes the parent lock as its first statements: `teamInstanceRepository.findGameIdById(teamInstanceId)`, then `gameWriteGate.lockParentsOf(...)`. Then the existing team-instance lock (`findWithLockAndRosterById`), then **`requireCovers(teamInstance.getGame())` right after that load** (D4, C9), then the existing permission check, then `requireWritable(gameId, ROSTER)`.
    - This helper is the one gate call for its four callers.
    - `validateUserExists` / `validateUsersExist` and the writes stay after it.
    - `removeUsersFromTeamInstance`'s empty-input short cut (`:863-865`) stays before it: it takes no lock and authorizes nothing.
  - **`addGuestToTeamInstance` (P11):** `findGameIdById` and then the gate, before `findWithLockAndRosterById` (`:246-248`). `requireCovers(teamInstance.getGame())` right after that load, before `assertCanManageGuests` (D4, C9). `requireWritable(ROSTER)` after `assertCanManageGuests`, before `newGuest`.
  - **`createTeamInstance` / `createTeamInstances` (P1, P3)** and **`createIndividualParticipant` (P2, P4):**
    - The gate on the request's game id comes first; for `createTeamInstances`, after the input checks `:334-341`.
    - `requireCovers` right after the game load, before the `CREATE` check.
    - `requireWritable(ROSTER)` after the `CREATE` check, before the save.
    - In `createIndividualParticipant`, `requireIndividualParticipationGame` and the user-exists check keep their places (input checks before authorization, D4).
  - **`deleteIndividualParticipant(s)` / `deleteTeamInstance(s)` (P14–P17):**
    - The gate on `individualParticipantRepository.findGameIdsByIdIn` / `teamInstanceRepository.findGameIdsByIdIn` comes first.
    - A missing participant still returns empty.
    - `requireCovers` right after the load, before the `DELETE` check; `requireWritable(ROSTER)` (for the batches, the map form) after the `DELETE` check, before `endLivestreamByUserAndGame` and the delete.
  - `createGuestParticipant` is untouched (D1).
- `J:core/controller/GameParticipantController.java`: `addGameParticipant(s)`, `addUser(s)ToTeamInstance`, `addGuestToTeamInstance`, `removeUser(s)FromTeamInstance` and `removeGameParticipant(s)` catch `GameReadOnlyException`.
- SDL:
  - `G:game.graphqls`: `AddGameParticipantResult`, `AddGameParticipantsResult`, `RemoveGameParticipantResult`, `RemoveGameParticipantsResult`, `AddUserToTeamInstanceResult`, `AddUsersToTeamInstanceResult`, `AddGuestToTeamInstanceResult`, `RemoveUserFromTeamInstanceResult` and `RemoveUsersFromTeamInstanceResult` gain the member.
  - `G:schema.graphqls:345-385`: the nine mutation descriptions gain the sentence.
- `T:integration/ArchiveRaceSupport`: `assertTeamInstanceRowFree` (File map).
- Tests: `GameParticipantServiceImplTest` (the pre-read stubs), `GameParticipantControllerGraphQlTest`, `SchemaConventionsTest` (append the nine), `ArchivedGameWriteFreezeIntegrationTest`, `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:** consumes Tasks 1 and 4. Produces `assertTeamInstanceRowFree`.

- [ ] **Step 1: Failing tests**
```java
// GameParticipantServiceImplTest
@Test void rosterAction_locksTheParentBeforeTheTeamInstance() { /* InOrder findGameIdById → lockParentsOf → findWithLockAndRosterById */ }
@Test void addUserToTeamInstance_readOnly_throwsGameReadOnly_beforeTheUserCheck_noInsert() { /* an unknown user id still answers read-only */ }
@Test void addUserToTeamInstance_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() { }
@Test void removeUserFromTeamInstance_readOnly_throws_noLivestreamEnded() { }
@Test void removeUsersFromTeamInstance_emptyInput_takesNoLock() { /* guard: verifyNoInteractions(gameWriteGate) */ }
@Test void addGuestToTeamInstance_readOnly_throws_noGuestSaved() { }
@Test void createTeamInstance_readOnly_throws_nothingSaved() { }
@Test void createTeamInstances_mixedGames_inputCheckFirst_noGateCall() { /* guard: IllegalArgument before the gate */ }
@Test void createIndividualParticipant_readOnly_throws_nothingSaved() { }
@Test void deleteTeamInstance_readOnly_throws_nothingDeleted() { }
@Test void deleteIndividualParticipants_oneReadOnlyGame_refusesTheBatch() { }
@Test void createGuestParticipant_neverCallsTheGate() { /* R2: internal only */ }
// GameParticipantControllerGraphQlTest: one <mutation>_readOnly_returnsGameReadOnlyError per mutation above
// ArchivedGameWriteFreezeIntegrationTest (UNLISTED league, PUBLIC game: a stranger may join it, F13)
@Test void joinTeam_archived_stranger_publicGame_returnsGameReadOnlyError_rosterUnchanged_andTheLeagueStaysHidden() {
  /* answer GameReadOnlyError with gameId; the same caller's game { league { id } } is null (D4, O-A2b3-2) */ }
@Test void leaveTeam_archived_rosteredCaptain_returnsGameReadOnlyError_stillRostered() { /* Q3's case */ }
@Test void addGameParticipant_team_archived_admin_returnsGameReadOnlyError_noTeamInstanceRow() { }
@Test void removeGameParticipant_team_archived_admin_returnsGameReadOnlyError_teamInstanceStays() { }
@Test void joinTeam_privateGame_stranger_sameAnswerForArchivedAndActiveLeague() { /* guard: the same refusal on both (no add_user) */ }
@Test void createScheduledGame_activeLeague_stillCreatesBothTeamInstances() { /* guard (X3): P1's gate re-locks the league the schedule already holds */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_joinTeam_waitsOnTheLeagueWithoutHoldingTheTeamInstance() {
  // past PUBLIC game; a fresh user. waiterBehindThenProbe(holder: archiveLeague, waitSite: LEAGUE_SHARE_LOCK,
  //   waiter: user addUserToTeamInstance, probe: assertTeamInstanceRowFree(home team instance))
  //   → "GameReadOnlyError"; roster unchanged
}
@Test void joinTeamInFlight_archiveWaitsOnTheLeague_thenArchives() {
  // waiterBehind(holder: gameParticipantService.addUserToTeamInstance(homeTi, userId, principal(user)), waitSite: LEAGUE_UPDATE,
  //   waiter: archive) → "ArchiveLeagueResponse"; the user is on the roster
}
```
- [ ] **Step 2: RED** (`t5-red.log`). Expected:
  - The `InOrder` and read-only tests fail.
  - The integration read-only tests get success types, and the union test fails on nine.
  - Both race rows fail at `awaitWaiterOn`.
  - The guards pass: empty input, mixed games, `createGuestParticipant` and the schedule guard.
  - A failure in an existing participant test means a pre-read stub is missing (DS-I3.4).
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.ArchiveCompetitionRaceIntegrationTest" --tests "*.LeagueCompetitionIntegrationTest" --tests "*.LeagueScheduleReadFirstIntegrationTest" --tests "*.GameSeriesIntegrationTest" --tests "*.OccurrenceRsvpIntegrationTest" --tests "*.GameLockConcurrencyIntegrationTest"`, then the full suite.
  - **Stop gate:** Task 2's.
  - In addition, A2b-2's `scheduleInFlight_archiveWaitsBehindItsShareLock_thenCancelsTheNewGame` must stay green: its schedule now passes through P1's gate.
- [ ] **Step 5: Mutation checks:**
  - (a) Raise the read-only answer before the roster permission check: `joinTeam_privateGame_stranger_…` fails (it gets read-only instead of the refusal).
  - (b) Gate `createGuestParticipant`: `createGuestParticipant_neverCallsTheGate` fails.
  - (c) Move the gate after `findWithLockAndRosterById`: `archiveInFlight_joinTeam_…`'s probe fails.
  - (d) Drop `ROSTER` from the set: every roster test fails, `renameTeamInstance_archived_…` (Task 4) fails too, and the score tests still pass. Record it.
- [ ] **Step 6: Commit** `feat(games): nobody can be added to or removed from an archived league's games`.

### Task 6: No new invitations on an archived league's games; the allowed writes stay allowed (I1–I2; guards for I3–I5, E1–E3, M1–M7)

**Seat:** `design`. **Tier:** standard.

**Files:**
- `J:core/service/impl/GameInvitationServiceImpl.java`: the constructor gains the gate. In `sendInvitation` and `sendInvitations`:
  1. the gate on `gameId` first;
  2. `requireCovers` after the game load;
  3. `requireWritable(gameId, INVITE)` after the `SEND_INVITATION` check and before the `INVITATION_BLOCKED_STATUSES` check (`:100, :125`), so the read-only answer beats `GameCompleteError`. It also runs before `sendInvitations`' per-item loop and its `catch (Exception e)` (`:131-139`).
  - `acceptInvitation`, `declineInvitation` and `cancelInvitation` are untouched.
- `J:core/controller/GameInvitationController.java`: `sendGameInvitation(s)` catch it.
- SDL: `G:game.graphqls:1432-1433` (`SendGameInvitationResult`, `SendGameInvitationsResult`) gain the member; `G:schema.graphqls:678` and `sendGameInvitation`'s description gain the sentence.
- Tests: `GameInvitationServiceImplTest`, `GameInvitationControllerGraphQlTest`, `SchemaConventionsTest` (append the two), `ArchivedGameWriteFreezeIntegrationTest`, `GameMediaIntegrationTest` (it already stubs `UrlResolutionService`, F6).

**Interfaces:** consumes Task 1.

- [ ] **Step 1: Failing tests and guards**
```java
// GameInvitationServiceImplTest
@Test void send_locksTheParentBeforeTheGameLoad() { /* InOrder lockParentsOf → gameRepository.findById */ }
@Test void send_readOnly_finalizedGame_throwsGameReadOnly_notGameComplete() { }
@Test void send_readOnly_notAnOrganizer_throwsAccessDenied_notReadOnly() { }
@Test void sendMany_readOnly_noInvitationWritten_noNotification() { }
@Test void accept_decline_cancel_neverCallTheGate() { /* guard (PD-5) */ }
// GameInvitationControllerGraphQlTest: sendGameInvitation_readOnly_…, sendGameInvitations_readOnly_returnsGameReadOnlyError
// ArchivedGameWriteFreezeIntegrationTest
@Test void sendGameInvitations_archived_owner_returnsGameReadOnlyError_noInvitationRow() { }
@Test void acceptGameInvitation_archived_invitee_stillAccepts() { /* guard: invited before the archive */ }
@Test void cancelGameInvitation_archived_owner_stillCancels() { /* guard */ }
@Test void addGameEditor_archived_owner_stillAdds() { /* guard (DS-M9, PO-A2b3-11) */ }
@Test void startLivestream_archived_inProgressGame_participant_stillStarts() { /* guard: media allowed (PO); the game started before the archive */ }
// GameMediaIntegrationTest (a league game from LeagueTestFixtures, started before the archive: media needs IN_PROGRESS, COMPLETE or FINALIZED)
@Test void addGameMediaLink_archivedLeagueGame_participant_stillAdds() { /* guard: PO-A2b3-2, the product owner's decision */ }
@Test void deleteGameMedia_archivedLeagueGame_adder_stillDeletes() { /* guard: PO-A2b3-7 (DS-M9) */ }
```
- [ ] **Step 2: RED** (`t6-red.log`). Expected:
  - The `InOrder` and read-only tests fail.
  - The integration read-only test gets success types.
  - The union test fails on two.
  - Every guard passes, and must still pass at GREEN.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.GameInvitation*IntegrationTest" --tests "*.GameMedia*IntegrationTest" --tests "*.GameMemberServiceImplTest"`, then the full suite.
- [ ] **Step 5: Mutation checks:**
  - (a) Raise the read-only answer after the blocked-status check: `send_readOnly_finalizedGame_…` fails (GameComplete).
  - (b) Drop `INVITE` from the set: only the invitation refusal tests (and `holdsEveryKind`) fail. Record it.
  - (c) Add a gate call to `GameMediaServiceImpl.deleteGameMedia`: `deleteGameMedia_archivedLeagueGame_…` fails (a top-level error).
- [ ] **Step 6: Commit** `feat(games): an archived league's games take no new invitations; media, editors and invitation answers stay open`.

### Task 7: No stat edits on an archived league's games (S1–S20; the statistic module)

**Seat:** `design`. **Tier:** standard. **The reviewer reads `AbstractStatisticService` and the basketball sport closely, and diffs the other nine subclasses and controllers against basketball** (DS-M10). They are one constructor parameter and two catches each.

**Files:**
- `J:statistic/service/impl/AbstractStatisticService.java`: the constructor gains `GameWriteGate gameWriteGate` (last). In `convertSaveRequestsToEntities` (`:154-226`):
  1. `GameParentLock parentLock = gameWriteGate.lockParentsOf(gameIds);`, right after the in-memory loop that collects `gameIds` (`:161-169`), before `getGamesAndValidateType`.
  2. `requireCovers(game)` for each loaded game.
  3. The authorization loop (`:203-224`) is split in two (DS-M1):
     - first, every request's `canUserPerformActionStrict`;
     - then one `parentLock.requireWritable(<every request's game id → STATS>)`, which names the lowest read-only game;
     - then the entity creates and updates.

     Permission failures still answer before the read-only one, and no entity is touched before it.
  - The ten `*StatsServiceImpl` constructors gain the parameter and pass it to `super`.
- The ten `J:statistic/controller/*StatsController.java`: `save<Sport>Stats` and `save<Sport>StatsBulk` catch it (D5's catch, with the `common` types).
- SDL: the 20 `Save…Result` unions (`G:statistics.graphqls`, F12) gain the member; the 20 mutation descriptions in `G:schema.graphqls` (from `:535`) gain the sentence.
- Tests:
  - `BasketballStatsServiceImplTest` (the full set below); the other seven `*StatsServiceImplTest` gain only the constructor argument and the `setUp` stub;
  - `BasketballStatsControllerGraphQlTest`, `SchemaConventionsTest` (append the 20), `ArchivedGameWriteFreezeIntegrationTest`, `ArchiveCompetitionRaceIntegrationTest`.

**Interfaces:** consumes Task 1.

- [ ] **Step 1: Failing tests**
```java
// BasketballStatsServiceImplTest
@Test void save_locksTheParentsBeforeTheGamesAreRead() { /* InOrder lockParentsOf(Set.of(GAME_ID)) → gameService.getGames */ }
@Test void save_readOnly_permitted_throwsGameReadOnly_noEntityCreatedOrChanged() {
  /* requests as a LinkedHashSet: the writable game's request first, then the read-only game's (N2);
     updateStatisticEntity / createNewStatisticEntity never */ }
@Test void save_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() { }
@Test void save_readOnly_userNotInGame_inputCheckFirst() { /* IllegalArgument, as today (D4) */ }
@Test void saveBulk_twoGames_namesTheLowestReadOnlyGame() {
  /* the service API accepts several games; the controller sends one. Requests as a LinkedHashSet in a fixed order:
     read-only game 9's request first, then read-only game 3's (N2) → GameReadOnlyException(3) */ }
// BasketballStatsControllerGraphQlTest: saveBasketballStats_readOnly_…, saveBasketballStatsBulk_readOnly_returnsGameReadOnlyError
// ArchivedGameWriteFreezeIntegrationTest
@Test void saveBasketballStats_archived_admin_returnsGameReadOnlyError_noStatsRow() { }
@Test void saveBasketballStatsBulk_archived_admin_returnsGameReadOnlyError_noStatsRow() { }
@Test void saveBasketballStats_activeLeague_admin_stillSaves() { /* guard */ }
// ArchiveCompetitionRaceIntegrationTest
@Test void archiveInFlight_saveStats_waitsOnTheLeague_thenGetsGameReadOnly_noStatsRow() {
  // past game. waiterBehind(holder: archiveLeague, waitSite: LEAGUE_SHARE_LOCK, waiter: admin saveBasketballStats) → "GameReadOnlyError"
}
```
- [ ] **Step 2: RED** (`t7-red.log`). Expected:
  - The `InOrder` and read-only tests fail.
  - The integration read-only tests get success types.
  - The union test fails on 20.
  - The race row fails at `awaitWaiterOn`.
  - The guards pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*StatsIntegrationTest" --tests "*StatsServiceImplTest" --tests "*StatsControllerGraphQlTest"`, then the full suite.
- [ ] **Step 5: Mutation checks:**
  - (a) Raise the read-only answer before the per-request permission check: `save_readOnly_permissionDenied_…` fails.
  - (b) Keep the single loop, raising per request. Both tests fail deterministically, because their inputs are `LinkedHashSet`s in a fixed order (C15, N2):
    - `saveBulk_twoGames_namesTheLowestReadOnlyGame` names game 9, the first request met;
    - `…noEntityCreatedOrChanged` sees the writable game's entity built before the throw.
  - (c) Drop `STATS` from the set: only the statistic refusal tests (and `holdsEveryKind`) fail. Record it.
  - (d) Move the gate after `getGamesAndValidateType`: `save_locksTheParentsBeforeTheGamesAreRead` fails. There is no database pin: no lock is taken after it, so the order matters only for the pre-read's coverage.
- [ ] **Step 6: Commit** `feat(stats): an archived league's games take no stat edits`.

### Task 8: An archived league's games offer no buttons for refused actions, and a `leave` flag (D6; R6)

**Seat:** `design`. **Tier:** standard. **Skills:** `graphql-best-practice`, `cerbos-patterns`.

**Files:**
- `J:core/service/impl/GameCapabilityServiceImpl.java`: the constructor gains the gate.
  - **In `capabilitiesFor`**, after the anonymous early return (`:117-122`): `Set<Long> readOnly = gameWriteGate.readOnlyGameIds(games);`.
  - **`FLAG_KINDS`:** a package-private `static final Map<String, GameWriteKind>` holds D6's mapping (D6 and this task agree, C10).
  - **`toCapabilities` is the pure mapping function** (R6, a ruling; a task reviewer does not raise the parameter). It is package-private static: `toCapabilities(GameChecks checks, Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed, boolean readOnly, Set<GameWriteKind> refused)`.
    - `capabilitiesFor` passes `GameWriteGate.REFUSED_WHEN_PARENT_ARCHIVED`.
    - Each mapped flag is ANDed with `!(readOnly && refused.contains(FLAG_KINDS.get(name)))`.
  - **`GameChecks`** (`:97-107`) is widened from `private` to package-private, so the unit test can build its argument (C11).
  - **`finalizeResults` / `unfinalizeResults`** are computed from `can(gameResource, UPDATE) && !terminal`, and no longer from the EDIT-gated local `update` (`:308, 324-325`).
  - **`leave` (new).** `buildChecks` adds:
    - for a TEAM game, a resource `team-instance:game-<id>:self` (`teamInstanceContext` with `memberUserIds = List.of(viewerId)`) asking `REMOVE_USER`;
    - for an INDIVIDUAL game, `DELETE` on the existing individual resource.

    Then `leave = viewerParticipates && can(<that action>)`, ANDed through `FLAG_KINDS` with ROSTER, like every other mapped flag.
  - `manageEditors`, `addMedia`, `moderateMedia` and `readable` are unchanged.
- `J:core/service/dto/GameCapabilities.java` gains `boolean leave` (after `join`), and `none` sets it false. `J:core/controller/dto/GameViewerCanGraphQLDto.java` and `J:core/controller/converter/GameCapabilitiesToGameViewerCanGraphQLDto.java` gain it too.
- SDL:
  - `G:game.graphqls:357-391`: the `GameViewerCan` description, each refused flag's doc (D6), and the new `leave: Boolean!` after `join`, with D6's doc.
  - `G:league/league.graphqls:475-477`: the `archiveLeague` sentence (D5).
- Tests:
  - `GameCapabilityServiceImplTest` (constructor; Mockito's empty set keeps every existing test green). No test builds `GameCapabilities` positionally (F16, C16), so no other test changes for `leave`;
  - `GameViewerCanIntegrationTest`, with a private `groupGame()` helper on the recipe of Task 1's fixture (C7).

**Interfaces:** consumes `GameWriteGate.readOnlyGameIds` and `REFUSED_WHEN_PARENT_ARCHIVED`. Produces `GameViewerCan.leave`, which W2 consumes.

- [ ] **Step 1: Failing tests**
```java
// GameCapabilityServiceImplTest
@Test void capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag() {
  /* The production path (C4): capabilitiesFor with the mocked gate's readOnlyGameIds → {GAME_ID}, Cerbos allowing everything,
     no refused argument. update, delete, start, end, cancel, finalizeResults, unfinalizeResults, invite, enterStats,
     enterOwnStats, join, addParticipants and leave are false; manageEditors, addMedia, moderateMedia stay as allowed.
     This is the test that fails when a kind leaves REFUSED_WHEN_PARENT_ARCHIVED (mutation (d); PO-A2b3-5, -6) */ }
@Test void toCapabilities_eachMappedFlagFollowsItsOwnKind() {
  /* DS-I1, through the pure function: for each kind k, refused = {k} and the game read-only → exactly the flags
     FLAG_KINDS maps to k are false. Asserts FLAG_KINDS covers update, delete, start, end, cancel, finalizeResults (FINALIZE),
     unfinalizeResults (UNFINALIZE), invite, enterStats, enterOwnStats (STATS), join, addParticipants, leave (ROSTER),
     and that no flag maps to SCORES (O-A2b3-12) */ }
@Test void finalizeAndUnfinalize_doNotDependOnTheEditKind() {
  /* toCapabilities with the game read-only and refused = {EDIT} only: update false; on a COMPLETE game finalizeResults true,
     on a FINALIZED game unfinalizeResults true. With refused = {FINALIZE}: update true, finalizeResults false */ }
@Test void leave_teamGame_viewerOnATeam_trueWhenRemoveUserAllowed_falseWhenReadOnly() { }
@Test void leave_individualGame_viewerParticipant_trueWhenDeleteAllowed() { }
@Test void leave_viewerNotOnTheGame_false() { }
@Test void readOnly_stillOneCerbosBatch() { /* hasPermission called once */ }
@Test void anonymous_noReadOnlyLookup() { /* verifyNoInteractions(gameWriteGate) */ }
@Test void mixedBatch_onlyTheReadOnlyGameIsFrozen() { }
// GameViewerCanIntegrationTest
@Test void archivedLeague_owner_inProgressGame_refusedFlagsFalse_addMediaStillTrue() { }
@Test void archivedLeague_rosteredPlayer_leaveFalse_activeLeague_leaveTrue() { }
@Test void finalizedGame_activeLeague_rosteredPlayer_leaveFalse() { /* mirrors the server's remove_user rule (D6) */ }
@Test void archivedLeague_stranger_publicGame_joinFalse() { }
@Test void parity_archivedLeague_startFalse_andStartGameReturnsGameReadOnlyError() { }
@Test void activeLeague_flagsUnchanged() { /* guard */ }
@Test void archivedGroup_groupGame_flagsUnchanged() { /* guard on groupGame(): the owner's start, update and join flags as on an active group */ }
```
- [ ] **Step 2: RED** (`t8-red.log`). First add every declaration the tests need to compile (C18), with no behaviour:
  - the constructor parameter `GameWriteGate`, unused;
  - `boolean leave` on `GameCapabilities` (after `join`; `none` sets it false), `GameViewerCanGraphQLDto` and the converter, always false;
  - `leave: Boolean!` in `G:game.graphqls`, so the integration tests can select it;
  - `FLAG_KINDS`, package-private and complete (its content is data, not behaviour);
  - `GameChecks` widened to package-private;
  - the new `toCapabilities(checks, allowed, readOnly, refused)` signature, which ignores `readOnly` and `refused`.

  Expected:
  - The read-only flag tests see `true`.
  - `…activeLeague_leaveTrue` fails: `leave` is always false.
  - The finalize test fails: those flags follow `update` today.
  - The anonymous, active and group guards pass.
- [ ] **Step 3–4: Implement; GREEN.** Run the Step 2 tests plus `--tests "*.GameViewerCanSubscriptionIntegrationTest" --tests "*.LeagueGameViewerCanIntegrationTest" --tests "*.GameCapabilityServiceIntegrationTest" --tests "*.GameResultSchemaContributorTest" --tests "*.GameResultServiceImplTest" --tests "*.SchemaConventionsTest"`, then the full suite.
- [ ] **Step 5: Mutation checks:**
  - (a) Drop the AND on `join`: `archivedLeague_stranger_publicGame_joinFalse` fails.
  - (b) AND `addMedia` too: `…addMediaStillTrue` fails.
  - (c) Compute `finalizeResults` from the local `update` again: `finalizeAndUnfinalize_doNotDependOnTheEditKind` fails.
  - (d) Drop `END` from `REFUSED_WHEN_PARENT_ARCHIVED`: `capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag` fails on its `end` assertion, together with Task 1's flip set (PO-A2b3-6). `toCapabilities_eachMappedFlagFollowsItsOwnKind` does **not** fail: it passes its own sets (C4). Record it.
  - (e) Compute `leave` as `viewerParticipates` only: `finalizedGame_activeLeague_rosteredPlayer_leaveFalse` fails.
- [ ] **Step 6: Commit** `feat(games): an archived league's games offer no buttons for refused actions, and say whether the viewer may leave`.

### Task 9 [T9]: An archived group's games, series and occurrences (D9; PD-4) — last, droppable

> **Droppable.** Nothing in Tasks 1–8 or 10 depends on it. If it is dropped, run Task 10 with its "without Task 9" counts and ship the PR without it. That PR refuses every listed write and hides every listed button for **league** games only. Group games stay as today, and D9 moves to Later 15. **Its parts land in one commit:** the SPI's group half without the three reorders deadlocks against `archiveGroup` (D3, D9).

**Seat:** `database-reviewer`. **Tier:** most capable. **Skills:** `jpa-patterns`, `postgres-patterns`, `springboot-test-driven-development`, `graphql-best-practice`.

**Files:**
- `J:league/shared/security/OwnerArchiveGate.java`: the group half of D2. `lockArchived` locks the groups in ascending id order after the leagues, and `archived` reads them. Task 1's "A game of a group is never refused" Javadoc on the group half goes.
- `J:league/casual/service/impl/SeriesAccess.java`:
  - The constructor gains `OwnerArchiveGate`.
  - It gains `lockAsMemberOfActiveGroup` and `lockAsActiveMemberOfActiveGroup`. They are the same as `lockAsMember` / `lockAsActiveMember`, except that between the Cerbos check and `lock(seriesId)` they call `ownerArchiveGate.requireNotArchived(OwnerType.GROUP, groupId)`.
  - The class Javadoc gains: `The two "of active group" variants take the group's share lock before the series lock, for the paths that then call core game writes (which lock the game's parent too): group → series, the order archiveGroup takes.`
- `J:league/casual/service/impl/GameFromSeriesServiceImpl.java:107`: `lockAsMember` → `lockAsMemberOfActiveGroup`.
- `J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java`:
  - Withdraw (`:206-207`): `lockAsActiveMember` → `lockAsActiveMemberOfActiveGroup`.
  - **`dropRsvpsForDepartedMember` (`:260`, DB-C1):** its first statement becomes `ownerArchiveGate.lockArchived(OwnerType.GROUP, groupId);`, before `findByGroupIdAndStatusOrderByIdAsc`. The constructor gains `OwnerArchiveGate`. The comment says: `Lock only, never refuse: leaving and removing members stay open on an archived group (PM decision 2). Taken before the series locks, because withdraw below reaches core game writes that lock the group too.`
- `J:league/casual/service/impl/GameSeriesServiceImpl.java:272`: `requireActive(group)` → `ownerArchiveGate.requireNotArchived(OwnerType.GROUP, group.getId())`; the constructor gains the gate. `requireActive` stays for `:305, :425`.
- Controllers: `GameFromSeriesController` and `OccurrenceRsvpController` (withdraw) catch `GroupArchivedException` → `new GroupArchivedError(e.getMessage(), e.getGroupId())`.
- **SDL, Javadoc and comment widening (DS-M4, C5).** Every League-only line written in Tasks 1–8 is widened here. Each is listed:
  - `G:errors.graphqls`: `GameReadOnlyError`'s description becomes "its League or Group is archived … read Game.league or Game.group, which are null …" (D5);
  - `G:schema.graphqls`: the 40 appended sentences, "the Game's League" → "the Game's League or Group";
  - `G:game.graphqls`: the `GameViewerCan` description and each refused flag's "False when the Game's League is archived", `leave` included;
  - `J:core/service/GameParentArchiveLookup.java`: the interface's first sentence and `lockArchived`'s Javadoc, to D2's Task 9 text (groups locked; "a game of a group is never refused" removed; the invariant gains "or series row lock");
  - `J:core/service/GameWriteGate.java`: the class Javadoc, to "parent (league or group) row first, then its series (a group) and its games" and "before any game, team-instance or series row lock";
  - `J:core/repository/GameRepository.java:43-44`: the lock-order line, `league (share; …)` → `parent: league or group (share; league-side and core game writes)`; and `findParentsByIdIn`'s Javadoc, "lock the league before the game" → "lock its league or group before the game";
  - `J:league/shared/security/OwnerArchiveGate.java`: the class Javadoc's "core game writes on an archived League" → "… League or Group";
  - `T:integration/ArchiveRaceSupport.java`: the class Javadoc, to the File map's [T9] text.
- **SDL, group side:**
  - `CreateGameFromSeriesOccurrenceResult` and `WithdrawFromOccurrenceResult` gain `| GroupArchivedError`.
  - Their mutation docs, `createGameSeries`' doc, and `archiveGroup`'s doc gain D5's sentences.
- `T:integration/ArchiveRaceSupport`: `assertSeriesRowFree` and `GROUP_ROW_LOCK`.
- **Tests:**
  - unit: `OwnerArchiveGateTest`, `SeriesAccessTest`, `GameFromSeriesServiceImplTest`, `OccurrenceRsvpServiceImplTest`, `GameSeriesServiceImplTest`, the two controller tests, `SchemaConventionsTest`;
  - integration: `ArchivedGameWriteFreezeIntegrationTest` (a group section on Task 1's `groupGame()`), `GameViewerCanIntegrationTest` (its `groupGame()` helper from Task 8), `ArchiveCompetitionRaceIntegrationTest`;
  - **the two tests whose answers change** (F32): `ArchiveClosesTheBooksIntegrationTest` and `GameSeriesIntegrationTest`.

**Interfaces:** consumes Tasks 1–8. Produces `SeriesAccess.lockAsMemberOfActiveGroup` / `lockAsActiveMemberOfActiveGroup`.

- [ ] **Step 1: Failing tests**
```java
// OwnerArchiveGateTest: Task 1's gameParentLookup_lockArchived_locksNoGroup is replaced by
@Test void gameParentLookup_lockArchived_locksLeaguesThenGroups_eachInAscendingIdOrder() { /* InOrder league 3, league 7, group 2, group 5 */ }
@Test void gameParentLookup_archived_readsGroupsWithoutALock() { }
// SeriesAccessTest
@Test void lockAsMemberOfActiveGroup_authorizesThenLocksTheGroupThenTheSeries() { /* InOrder isAllowed → requireNotArchived(GROUP, gid) → findByIdForUpdate */ }
@Test void lockAsMemberOfActiveGroup_nonMember_notFound_noGroupLock() { }
@Test void lockAsMemberOfActiveGroup_archivedGroup_throwsGroupArchived_seriesNeverLocked() { }
// GameFromSeriesServiceImplTest / OccurrenceRsvpServiceImplTest / GameSeriesServiceImplTest
@Test void materialize_archivedGroup_throwsGroupArchived_noGameCreated() { }
@Test void withdraw_archivedGroup_throwsGroupArchived_noRsvpOrRosterChange() { }
@Test void dropRsvpsForDepartedMember_locksTheGroupBeforeTheSeries() { /* DB-C1: InOrder lockArchived(GROUP, gid) → findByGroupIdAndStatusOrderByIdAsc */ }
@Test void dropRsvpsForDepartedMember_archivedGroup_doesNotRefuse() { /* lockArchived → true; no exception; series query still runs (none ACTIVE) */ }
@Test void createGameSeries_decidesUnderTheGroupLock() { /* entity ACTIVE, gate throws → GroupArchived, save never; entity ARCHIVED, gate passes → saved */ }
// controller tests: createGameFromSeriesOccurrence_groupArchived_…, withdrawFromOccurrence_groupArchived_returnsGroupArchivedError
// SchemaConventionsTest.ArchivedFreeze
@Test void groupGameWriteUnions_carryGroupArchivedError() { /* CreateGameFromSeriesOccurrenceResult, WithdrawFromOccurrenceResult, CreateGameSeriesResult */ }
// ArchivedGameWriteFreezeIntegrationTest (group section)
// Task 1's guard startGame_groupGame_archivedGroup_stillStarts is replaced by:
@Test void startGame_groupGame_archivedGroup_returnsGameReadOnlyError() { /* groupGame(): a past materialized game */ }
@Test void joinTeam_groupGame_archivedGroup_returnsGameReadOnlyError() { }
@Test void createGameFromSeriesOccurrence_archivedGroup_returnsGroupArchivedError_noGame() { }
@Test void createGameSeries_archivedGroup_returnsGroupArchivedError_noSeriesRow() { /* guard of the answer; the lock is the race rows' */ }
@Test void leaveGroup_archivedGroup_stillSucceeds() { /* guard (DB-C1): LeaveGroupResponse; membership departed */ }
@Test void removeGroupMember_archivedGroup_stillSucceeds() { /* guard */ }
// GameViewerCanIntegrationTest: Task 8's guard archivedGroup_groupGame_flagsUnchanged is replaced by archivedGroup_groupGame_refusedFlagsFalse
// Expected to change (F32, DS-I3.3):
//   ArchiveClosesTheBooksIntegrationTest.archiveGroup_afterwardsWithdrawIsRefusedAsNotScheduled
//     → renamed archiveGroup_afterwardsWithdrawIsRefusedAsGroupArchived, expecting GroupArchivedError
//   GameSeriesIntegrationTest.archivingTheGroup_endsItsSeries_andFreezesSeriesWrites: materializeExpecting(member, seriesId, "GroupArchivedError")
// ArchiveCompetitionRaceIntegrationTest: two-party rows (A2b-2's two materialize rows rewritten, F24)
@Test void materializeInFlight_archiveGroupWaitsOnTheGroup_thenCancelsTheNewGame() {
  // was …WaitsOnTheSeries…: waitSite SERIES_LOCK → GROUP_UPDATE. An INDIVIDUAL series with one YES RSVP,
  // so the materialize goes through P2 (core's gate re-locks the group). → "ArchiveGroupResponse"; the new game CANCELLED
}
@Test void archiveGroupInFlight_materialize_waitsOnTheGroupWithoutHoldingTheSeries_thenGetsGroupArchived() {
  // was …_thenGetsSeriesEnded: waitSite SERIES_LOCK → GROUP_SHARE_LOCK; probe assertSeriesRowFree(seriesId) → "GroupArchivedError"; no game
}
@Test void createGameSeriesInFlight_archiveGroupWaitsOnTheGroup_thenEndsTheNewSeries() { /* holder createGameSeries; GROUP_UPDATE; the new series ENDED */ }
@Test void archiveGroupInFlight_createGameSeries_waitsThenGetsGroupArchived_noSeriesRow() { /* GROUP_SHARE_LOCK */ }
@Test void withdrawInFlight_archiveGroupWaitsOnTheGroup_thenArchives() { /* holder withdrawFromOccurrence on a future materialized game; GROUP_UPDATE; then the game CANCELLED */ }
@Test void archiveGroupInFlight_withdraw_waitsOnTheGroupWithoutHoldingTheSeries() { /* GROUP_SHARE_LOCK; probe assertSeriesRowFree → "GroupArchivedError" */ }
@Test void leaveGroupInFlight_withAFrozenYes_archiveGroupWaitsOnTheGroup_thenCancelsTheGame() {
  // DB-C1. holder groupMembershipService.leaveGroup for a member with a YES on a future materialized INDIVIDUAL game; waitSite GROUP_UPDATE
  // → "ArchiveGroupResponse"; the member is off the roster; the game CANCELLED
}
@Test void archiveGroupInFlight_leaveGroup_waitsOnTheGroupWithoutHoldingTheSeries_thenLeaves() {
  // DB-C1. holder archiveGroup; waiter the member's leaveGroup via GraphQL; waitSite GROUP_SHARE_LOCK; probe assertSeriesRowFree
  // → "LeaveGroupResponse"; membership departed
}
@Test void startGameInFlight_onAGroupGame_archiveGroupWaitsOnTheGroup() { /* past group game; GROUP_UPDATE; IN_PROGRESS */ }
@Test void archiveGroupInFlight_startGame_waitsOnTheGroupWithoutHoldingTheGame() { /* GROUP_SHARE_LOCK; probe assertGameRowFree → "GameReadOnlyError" */ }
// Three-party rows (DB-I1): the only rows that put the reordered path in the cycle the reorder prevents
@Test void groupHeldRaw_archiveQueuesFirst_thenMaterialize_waitsOnTheGroupHoldingNoSeries() {
  // INDIVIDUAL series with one YES RSVP. GameRowLockGate.holding(tm, jdbc, "group", () -> jdbc.queryForObject(GROUP_ROW_LOCK, Long.class, groupId)).hold();
  // submit archiveGroup; awaitWaiterOn(GROUP_UPDATE); submit the member's materialize; awaitWaitersOn(GROUP_SHARE_LOCK, 1);
  // assertSeriesRowFree(seriesId); release.
  // Expected: the archive, queued first, wins (the tuple-lock queue order), ends the series and commits; the materialize
  // answers "GroupArchivedError"; no game. The first run records the queue order (DB review question 1). This row
  // depends on that order: if the materializer won, it would commit and the archive would cancel its game (DB-M7).
}
@Test void groupHeldRaw_archiveQueuesFirst_thenLeaveGroup_waitsOnTheGroupHoldingNoSeries() {
  // the same shape for departure: a member with a YES on a future materialized INDIVIDUAL game; the waiter is leaveGroup.
  // Expected: the archive commits (the game CANCELLED); the leave succeeds; no 40P01.
  // This row passes in either queue order: the leave succeeds and the game ends CANCELLED either way (DB-M7).
}
```
- [ ] **Step 2: RED** (`t9-red.log`). First add every declaration the tests need to compile (C18), with no behaviour:
  - `OwnerArchiveGate` as a constructor parameter of `SeriesAccess`, `OccurrenceRsvpServiceImpl` and `GameSeriesServiceImpl`, unused. `GameFromSeriesServiceImplTest` builds a real `new SeriesAccess(…)` (`:109, :195`) and gains the argument;
  - `SeriesAccess.lockAsMemberOfActiveGroup` / `lockAsActiveMemberOfActiveGroup`, delegating to `lockAsMember` / `lockAsActiveMember` with no group lock;
  - `ArchiveRaceSupport.assertSeriesRowFree` and `GROUP_ROW_LOCK`;
  - `groupGame()` and the other test fixtures (Task 1's, reused).

  The union members and catches come in GREEN. Expected:
  - The new unit tests fail.
  - The group integration tests get success types or `GameSeriesEndedError`.
  - Every new two-party race row fails at `awaitWaiterOn`, and the two rewritten rows fail on their new wait sites.
  - The two departure two-party rows fail at `awaitWaiterOn`: the departure takes no group lock yet.
  - **Both three-party rows fail at `awaitWaitersOn(GROUP_SHARE_LOCK, 1)`, and the writer does not wait at all** (DB-M7). The archive is still queued on the raw group lock and has locked no series, and nothing takes the group's share lock. So the materialize or departure locks the free series and commits, and the wait times out.
  - The union test fails on two.
  - The leave and remove guards pass.
- [ ] **Step 3–4: Implement; GREEN.** Change the two F32 tests as listed. Run the Step 2 tests plus `--tests "*.GameSeriesIntegrationTest" --tests "*.OccurrenceRsvpIntegrationTest" --tests "*.GroupMembership*" --tests "*.ArchiveRevokesInvitesIntegrationTest" --tests "*.ArchiveClosesTheBooksIntegrationTest" --tests "*.LeagueScheduledJobsIntegrationTest" --tests "*.ArchiveJoinRaceIntegrationTest"`, then the full suite.
  - **Stop gate:** Task 2's, for the group rows.
  - Any `40P01` anywhere stops the task.
  - Any group test outside F32 that changes its answer stops the task.
- [ ] **Step 5: Mutation checks** (DB-I1: each states what fails under the harness, which runs a two-party holder to completion first):
  - (a) **The materialize order.** Keep the group half on, and switch materialize back to `lockAsMember` (series first):
    - `materializeInFlight_…` **still passes**: its holder finishes before the archive starts.
    - `archiveGroupInFlight_materialize_…` fails: its waiter blocks at the series select, so `awaitWaiterOn(GROUP_SHARE_LOCK)` times out; given time, its answer would be `GameSeriesEndedError`.
    - `groupHeldRaw_…_thenMaterialize_…`'s probe fails: the materializer holds the series while it waits on the group inside P2. With the probe skipped, the release gives `40P01`. Record which you see.
  - (b) **The departure order.** Drop the new `lockArchived` from `dropRsvpsForDepartedMember`:
    - `archiveGroupInFlight_leaveGroup_…` fails at `awaitWaiterOn(GROUP_SHARE_LOCK)`, because the departure blocks at the series select.
    - `groupHeldRaw_…_thenLeaveGroup_…`'s probe fails, and with the probe skipped the release gives `40P01`.
  - (c) Make the departure lock refuse (use `requireNotArchived`): `leaveGroup_archivedGroup_stillSucceeds` fails.
  - (d) Keep `createGameSeries`' unlocked `requireActive`: `archiveGroupInFlight_createGameSeries_…` fails at `awaitWaiterOn`.
  - (e) Turn the group half off: `archiveGroupInFlight_startGame_…` fails at `awaitWaiterOn`.
- [ ] **Step 6: Commit** `feat(groups): an archived group's games can't be changed, and nobody can open a game or a series in it`.

### Task 10: A2b-3 ready gate (tier: cheap)

- [ ] **Step 1:** `./gradlew clean assemble -x test` → BUILD SUCCESSFUL.
- [ ] **Step 2:** `./gradlew spotlessApply && git diff --exit-code` → exit 0.
- [ ] **Step 3:** `./gradlew test 2>&1 | tee .superpowers/sdd/plan-A2b3/all.log` → all pass, including `ModularityTests` and `SchemaConventionsTest`. Record the totals.
- [ ] **Step 4: Scope checks** (`…` = `git diff main -- src/main`):
  - **Untouched paths.** `git diff main --stat -- cerbos/policies src/main/resources/db src/main/java/com/wilton/playground/notification build.gradle.kts $(git ls-files 'src/main/java/**/package-info.java')` → empty.
  - **#178's files untouched.** `git diff main --stat -- '**/GameEventPublisherImpl.java' '**/NotificationEventPublisherImpl.java' '**/ChatEventPublisherImpl.java'` → empty.
  - **Which variant.** State whether Task 9 shipped. The counts below are **without Task 9**, with the [T9] figure after each.
  - **Files.** `git diff main --name-status -- src/main`:
    - `A`: the File map's 7.
    - `M`: 35 Java + 5 SDL ([T9]: 41 + 8).
    - No `R` or `D`.
    - Without Task 9:
      - `git diff main --stat -- src/main/java/com/wilton/playground/league/casual src/main/resources/graphql/group` → empty;
      - `grep -rn "League or Group" src/main/resources/graphql/{schema,game,errors}.graphqls` finds none of this PR's sentences (DS-M4);
      - **the Java side too** (C5): `git diff main...HEAD -- src/main/java | grep -nE '^\+.*(League or Group|league or group|Task [0-9]|GROUP_SHARE_LOCK|GROUP_UPDATE|series row|three-party)'` → exactly two hits: `GameReadOnlyException`'s generic message "its league or group is archived" (Global Constraints), and the class Javadoc of the league module's `OwnerArchiveGate`, whose own subject is a League or Group. Any other hit in a Javadoc or a comment is a leftover to fix. Then the same grep over `src/test/java`: every hit must be either an assertion of that exact generic message or a fixture Javadoc describing a game's parent; a hit in a test name, or any `Task [0-9]`, is a leftover to fix.
  - **Vocabulary.** `git diff main -- src/main | grep -nE "^\+.*(GameOwner(Archive|Archived|Lock|Row)|lockOwnersOf|OWNER_ARCHIVED)"` → none (DS-I2). The pattern does not match the existing `GameOwnership` / `GameOwnershipResolver` (N4).
  - **Banned constructs.** `… | grep -nE "^\+.*(@Lock|FOR UPDATE|for update|for share|FOR SHARE|isolation\s*=|@Modifying|REQUIRES_NEW|nativeQuery = true|createNativeQuery|jdbcTemplate\.update)"` → none. Javadoc says "share lock", never the SQL.
  - **Queries.** `… | grep -cE "^\+.*@Query"` → 2.
  - **Logging.** `… | grep -nE "^\+.*log\.(trace|debug|info|warn|error)"` → none.
  - **Gate calls.** `grep -rn "gameWriteGate.lockParentsOf(" src/main | wc -l` → **23**: `GameLifecycleServiceImpl` 5, `GameServiceImpl` 2, `GameParticipantServiceImpl` 13 (one in `lockTeamInstanceForRosterAction` for its four callers), `GameInvitationServiceImpl` 2, `AbstractStatisticService` 1. They cover D1's 26 methods. The report lists the `requireWritable(` calls in each.
  - **Never gated (R2).**
    - `grep -n "gameWriteGate" src/main/java/com/wilton/playground/core/service/impl/GameLifecycleServiceImpl.java` shows no call inside `finalizeForConfirmedResult`, `unfinalizeForVoidedResult` or `cancelForOwnerArchive`.
    - `grep -rn "gameWriteGate\|GameWriteGate" src/main/java/com/wilton/playground/core/service/impl/{GameMediaServiceImpl,GameMemberServiceImpl}.java src/main/java/com/wilton/playground/league` → none. (`OwnerArchiveGate` implements the SPI, not the gate.)
  - **One switch point.** `grep -rn "REFUSED_WHEN_PARENT_ARCHIVED" src/main` → the declaration and its readers in `GameWriteGate` and `GameCapabilityServiceImpl` only.
  - **The error.**
    - `grep -rn "new GameReadOnlyError(" src/main | wc -l`: the report lists them, with 2 lifecycle (`handleLifecycleTransition`, `cancelGame`), 2 (`updateGame`, `deleteGame`), the participant catches, 2 invitation and 20 statistic.
    - `grep -c "| GameReadOnlyError" src/main/resources/graphql/game.graphqls` → 20; the same in `statistics.graphqls` → 20.
    - `grep -c "Returns GameReadOnlyError" src/main/resources/graphql/schema.graphqls` → 40 (DS-I3.1).
    - **[T9]** `grep -rn "new GroupArchivedError(" src/main | wc -l` rises by 2.
  - **[T9] The departure lock does not refuse.** `grep -n "lockArchived(OwnerType.GROUP" src/main/java/com/wilton/playground/league/casual/service/impl/OccurrenceRsvpServiceImpl.java` → one, in `dropRsvpsForDepartedMember`.
- [ ] **Step 5: Phase 4 greps** (`springboot-verification`): no new `System\.out\.print`, `password\s*=\s*"`, `sk-`, `api_key`.
- [ ] **Step 6: Phase 5 diff review.**
  - Every gated method follows D3/D4: pre-reads → parent lock → its own locks → `requireCovers` → not found → permission → read-only → state → writes.
  - No gated method takes a row lock before the parent lock.
  - The internal steps (X1, X2, `createGuestParticipant`) are ungated.
  - The docs match D5 and D6 and say "League" only without Task 9.
- [ ] **Step 7: PR description.**
  - The VERIFICATION REPORT and **"No DB change"**.
  - The client-visible table (W-A2b-3).
  - D1–D8, one line each; D9 only if Task 9 shipped.
  - The product owner's decisions (PO-A2b3-1…4) apart from the controller's defaults (PO-A2b3-5…12, marked "PO may override"), and Q1–Q4.
  - Without Task 9: "An archived group's games are unchanged in this PR; they can still be edited, started, scored and re-rostered."
  - **Accepted residuals:** O-A2b3-1, -2, -3, -5, -6, -7, -11, -12 and PO-A2b3-12.
  - **Flagged, not fixed:** the Later items and O-A2b3-9.
  - No `.claudedoc` links. Mark ready only when the report says READY.

---

## W-A2b-3: Client PR

**Goal:** Commit the A2b-3 schema, and hide "Leave team" and "Leave game" when leaving is refused. **One PR, two commits:** W1 (schema sync) and W2 (the two buttons). Each was checked against the client (F26):
- **Which refused mutations the app calls:** `updateGame`, `deleteGame`, `startGame`, `endGame`, `finalizeGameResults`, `unfinalizeGameResults`, `addGameParticipant`, `updateGameParticipant(s)`, `addUserToTeamInstance`, `removeUserFromTeamInstance`, `removeGameParticipant`, `sendGameInvitation(s)` and the 20 statistic saves. It does not call `cancelGame`, the other batch mutations, or any group mutation of Task 9.
- **What it does with an error member it does not know.** Every one of those call sites selects `... on Error { message }` and passes the result through `extractMutationResult`. That helper returns `{ success: false, errorType: __typename, message }` for any non-success typename, and the components then toast `result.message || t(<fallback>)`. So `GameReadOnlyError` shows its server sentence, "Game 12 is read-only: its league or group is archived". **Nothing shows nothing, and nothing breaks.**
- **Whether it hides the controls.** Mostly yes: `game-detail-actions.tsx`, the score editor, the stats tables, the join button and the manager controls all gate on `viewerCan.*`, and Task 8 turns those flags off (D6's table).
  - **Two buttons are not gated:** "Leave team" (`team-card.tsx:70-76`) is shown whenever the viewer is on the team, and "Leave game" (`individual-participant-list.tsx:92-100`) whenever the viewer is a participant. On an archived league's game, pressing either shows the server's sentence, and that happens on every visit, not only in a race (DS-I1). The same happens today on an active league's FINALIZED game, where the server already refuses a self-leave.
  - **W2 gates both on the new `viewerCan.leave`.** After W2, a user sees `GameReadOnlyError` only in a race: a page loaded before the archive committed.
- **Localized copy for `GameReadOnlyError`**, instead of the server's English sentence, goes to Later 1 with the league screens. Under the client's `CLAUDE.md` it belongs in `messages/en.json`, with a mapping on `errorType`.

**Merge order (not lockstep):** A2b-3 READY and merged → pull `../playground-backend` to `main` → W-A2b-3. The client is current through A2b-2 (`e186bde`, #118), so the sync carries only this PR.

| Backend change | Breaks the unmodified client? | Evidence | Action |
|---|---|---|---|
| Refused core game writes on a read-only game → `GameReadOnlyError` | No: an `Error` member, shown with its message | `W:src/lib/graphql-result.ts:37-58`; `W:src/lib/graphql-fragments.ts:555`; F26 | W1 |
| 40 union members, the new type, docs | No: additive; the client selects members through `Error` | `W:__tests__/helpers/schema-contract.ts` validates documents against the committed schema | W1 |
| `GameViewerCan` flags false on a read-only game | No: the client hides the matching controls, which is the intent | `W:src/components/game/game-detail-actions.tsx:41-62` | none |
| `GameViewerCan.leave` (new field) | No: additive and not selected until W2 | F26 | W2 |
| **[T9]** `GroupArchivedError` on materialize and withdraw | No: never called | F26 | W1 |

### Task W1: Sync the schema (tier: cheap)

- [ ] **Step 1:** `git -C ../playground-backend status --porcelain -- src/main/resources/graphql` is empty, and `HEAD` equals `origin/main` after the merge.
- [ ] **Step 2:** `npm run schema:sync`.
- [ ] **Step 3: Verify.**
  - **Check through the schema, not by grep** (C2). `schema:sync` runs prettier, which writes long unions across several lines with no blank line between unions, so a line grep cannot isolate one union. The client already depends on `graphql` (`W:__tests__/helpers/schema-contract.ts`), so run:
    ```bash
    node -e '
    const { buildSchema, isUnionType } = require("graphql");
    const s = buildSchema(require("fs").readFileSync("schema.graphqls", "utf8"));
    const has = (u, m) => s.getType(u).getTypes().some((t) => t.name === m);
    const unions = Object.values(s.getTypeMap()).filter(isUnionType);
    console.log("GameReadOnlyError unions:", unions.filter((u) => has(u.name, "GameReadOnlyError")).length);
    console.log(unions.filter((u) => has(u.name, "GameReadOnlyError")).map((u) => u.name).sort().join(" "));
    console.log("CreateGameResult open:", !has("CreateGameResult", "GameReadOnlyError"));
    console.log("leave:", String(s.getType("GameViewerCan").getFields().leave?.type));
    console.log("group unions with GroupArchivedError:",
      ["CreateGameFromSeriesOccurrenceResult", "WithdrawFromOccurrenceResult"].filter((u) => has(u, "GroupArchivedError")).length);
    ' 2>&1 | tee /tmp/wa2b3-schema-check.txt
    ```
  - **Expected, without Task 9:** `GameReadOnlyError unions: 40`, and the names are exactly D5's 20 core and 20 statistic unions. `CreateGameResult open: true`. `leave: Boolean!`. `group unions with GroupArchivedError: 0`.
  - **Expected, with Task 9:** the same, except `group unions with GroupArchivedError: 2`. Task 9 adds no `GameReadOnlyError` member, so the count stays 40.
  - `grep -c "^type GameReadOnlyError implements Error" schema.graphqls` = 1.
  - `git diff --stat` shows only `schema.graphqls`.
- [ ] **Step 4: Commit** `chore(schema): sync schema.graphqls with backend after A2b-3`. Commit before Step 5, because the contract tests read `HEAD:schema.graphqls`.
- [ ] **Step 5:** `npm test 2>&1 | tee /tmp/wa2b3-unit.txt` and `npx tsc --noEmit 2>&1 | tee /tmp/wa2b3-tsc.txt` → pass.

### Task W2: "Leave team" and "Leave game" follow `viewerCan.leave` (tier: standard)

**Skills (client `CLAUDE.md`):** invoke `/vercel-react-best-practices` and `/web-design-guidelines` before writing the change. Use Vitest with `@testing-library/react` and `fireEvent`, and no new packages.

**Files:**
- `W:src/lib/graphql-fragments.ts:580-602`: `gameViewerCanFragment` gains `leave: true`.
- `W:src/lib/types/game.ts:277-299`: `GameViewerCan` gains `leave: boolean`.
- `W:src/components/game/game-participants.tsx:101-119`: pass `canLeave={game.viewerCan.leave}` to `TeamCard` and to `IndividualParticipantList`, beside `canJoin`.
- `W:src/components/game/team-card.tsx`: the prop `canLeave: boolean`, and `showLeaveButton = isUserOnTeam && canLeave` (`:76`). The manager's remove controls (`canManageParticipants`) are unchanged.
- `W:src/components/game/individual-participant-list.tsx`: the prop `canLeave: boolean`, and the "Leave game" button renders only when `currentUserParticipant && canLeave` (`:92-100`).
- Fixtures: `W:__tests__/helpers/game-viewer-can.ts` and `W:tests/fixtures/mock-data/games.ts` gain `leave` in their flag lists, **`false` like every other flag**. Both factories stay all-false with overrides, and a test that needs the button passes `leave: true` (C20, N1). `W:__tests__/lib/graphql-fragments.test.ts`'s flag list gains `leave`.
- **The existing test that pins the old behaviour** (C3): `W:__tests__/components/game/individual-participant-list.test.tsx:113`, `it("still shows Leave for the current participant regardless of flags", …)`. W2 makes `canLeave` a required prop, so this test would fail `tsc`, and without the prop the button would not render. It becomes `it("shows Leave for the current participant when canLeave is true, regardless of the other flags", …)`, rendering with `canLeave: true` and every other flag false. Its assertions stay. No other Vitest or Playwright test asserts a Leave button (grep over `W:__tests__` and `W:tests`).
- No copy change: no new text.

- [ ] **Step 1: Failing tests**
  - `W:__tests__/components/game/game-participants.test.tsx` (or the file that renders `TeamCard`):
    - `hides "Leave team" when viewerCan.leave is false, for a viewer on the team`;
    - `shows "Leave team" when viewerCan.leave is true`.
  - `W:__tests__/components/game/individual-participant-list.test.tsx`:
    - `hides "Leave game" when canLeave is false`;
    - the rewritten `:113` test above, which covers "shown when true".
  - `W:__tests__/lib/graphql-fragments.test.ts`: `leave` is selected, and the document validates against `HEAD:schema.graphqls`.
- [ ] **Step 2: RED** (`/tmp/wa2b3-w2-red.txt`). First add the required `canLeave` prop, the type field and the call sites, with the components still ignoring the prop, so everything compiles. Expected: the hide tests fail, because the buttons render, and the fragment test fails on the missing `leave`. The rewritten `:113` test passes (a guard).
- [ ] **Step 3: Implement; GREEN.** `npm test 2>&1 | tee /tmp/wa2b3-w2.txt`, `npx tsc --noEmit`, `npm run lint`.
- [ ] **Step 4: Commit** `feat(game): hide Leave team and Leave game when the viewer may not leave`.

### Task W3: W-A2b-3 ready gate (tier: cheap)

- [ ] `npm run lint` and `npm run build` pass. `npx playwright test 2>&1 | tee /tmp/wa2b3-pw.txt` (bare, three browsers) passes. `git diff main --stat` shows `schema.graphqls` plus W2's files.
- [ ] **PR description.**
  - The schema is generated from backend `main` after A2b-3.
  - The client-visible changes, with: "a refused write in a race shows the server's sentence; 'Leave team' and 'Leave game' are now hidden when leaving is refused, which includes an active league's finalized games".
  - No `.claudedoc` links. End with the Claude Code line.

---

## Later

Each with its reason for not being here:
1. **Client copy for `GameReadOnlyError`**, and an "Archived" mark on an archived league's game page. Until then a refused write in a race shows the server's English sentence. *Reason:* the controls are hidden (D6, W2); the copy belongs with the league screens, as A2b-2 Later 2's notification copy does.
2. **The exits questions (A2c):** who may leave an archived league or group (the last admin included), promote and demote on an archived league (still not refused), and whether an organization can be archived while its leagues are active. *Reason:* PM decisions 2 and 3, their own slice (R10).
3. **Unarchive.** *Reason:* not planned (PM decision 7; R10).
4. **A "group archived" notification** (A2b-2 Q1, Later 12). *Reason:* copy and one handler; its own small PR (R10).
5. **A request-level rate limit before authorization on game writes**, if O-A2b3-1 is ever observed (a deliberate client blocking an archive), and a cap on the uncapped participant batches (F30). *Reason:* no evidence of a need.
6. **Top-level errors for race losers and lock timeouts** (O-A2b3-6, O-A2b2-5, O-A2b1-6). *Reason:* one `GraphQLExceptionAdvice` decision for every archive path.
7. **The `deleteSeason` defects** (`SeasonHasReferencedGamesError` never produced; the FK `SET NULL` wipes a season's standings). *Reason:* refused on archived leagues since A2b-1; the defect is on active ones (R10).
8. **The `endGame` timing flake.** *Reason:* unrelated to archive (R10).
9. **PR #178's "found along the way" items.** *Reason:* that PR's follow-ups (R10).
10. **Ending (and finalizing) an archived league's in-progress or finished game** (Q1, Q4). *Reason:* waits for the product owner; each is one kind out of the set plus its flip set (PO-A2b3-5, -6).
11. **A per-field rule in `updateGame`** if Q2 is answered "allow some fields". *Reason:* waits for the product owner.
12. **The dead `deleteStatistics` / `deleteStats` code** (O-A2b3-9). *Reason:* unrelated clean-up.
13. **`@Column(updatable = false)` on `Game.leagueId` and `Game.groupId`** (A2b-1 Later 6, extended). `requireCovers` fails closed if a parent ever changes (DB-M2), and this would make the rule declarative. *Reason:* behaviour-neutral hardening in core.
14. **League-side game writes answering `GameReadOnlyError` too**, for one answer on every game write. *Reason:* `LeagueArchivedError` already serves those callers, who can read the league; switching would change nine unions for no client need (D2).
15. **If Task 9 does not ship:** D9, that is, an archived group's games, `createGameSeries` and materialize under the group lock, withdraw and departure. Also A2b-2 Later 9 (the `createGameSeries` vs `archiveGroup` race) and A2b-1 Later 9 (withdraw). *Reason:* droppable by design.
16. **Splitting `ArchiveCompetitionRaceIntegrationTest`** (about 1,600 lines after this plan) by parent kind or by writer module, with A2b-2 Later 19's shared helpers. *Reason:* a tidy-up of its own.
17. **The operator takedown** (PM decision 6), which also covers abusive text in an archived game's description (Q2) and a player's name on an archived game's roster (Q3). *Reason:* a launch requirement, not this slice.
18. **A score flag of its own** (`GameViewerCan.editScores`), if PD-1 is flipped to allow scores while edits stay refused (O-A2b3-12). *Reason:* not needed while SCORES and EDIT are both refused.
19. Carried from plan-A2b2 Later: bounding a very large sweep (13), `hibernate.jdbc.batch_size` (15), the O-A2b2-4 check (16), shared integration-test helpers (19).

## Self-review notes

- **Spec coverage.**
  - **The product owner's calls of 2026-11-18:** time and place, delete, start, end, cancel and rosters are refused (D1 C2–C8, P1–P17; T1, T3, T5). Adding photos and video is allowed (D1 M1–M7; guards in T6). The departed member and "any member may report" need nothing (PO-A2b3-3, -4). The Goal and the Product-owner section present only these as decided.
  - **The PD defaults:**
    - **PD-1** → SCORES, STATS, FINALIZE and UNFINALIZE (T1, T4, T7).
    - **PD-2** → stated as the consequence of the PO's "end refused", with Q1 (T1).
    - **PD-3** → every social write listed with its default (PO-A2b3-7; guards in T6).
    - **PD-4** → Task 9, last and droppable, with the #177 gap (G1, G2) and departure (X7).
    - **PD-5** → invitations, withdraw and RSVPs listed (PO-A2b3-9).
  - **The brief's rulings:**
    - R1 → D1's table.
    - R2 → D2. Entry points only: the Global Constraints, D1 X1–X7, and the T1 and T10 greps.
    - R3 → D3: the lock table beside both archives, the no-inversion argument, multi-parent batches, lock_timeout, the cost, and O-A2b1-1 decided.
    - R4 → D10, and Tasks 2, 4, 5, 7 and 9; A2b-2's changed rows explained.
    - R5 → D5.
    - R6 → D6 and T8, with A2b-1 Later 4 decided.
    - R7 → D7, with A2b-2 Later 4 decided.
    - R8 → D4.
    - R9 → D8.
    - R10 → Later 2–4 and 7–9.
- **Interfaces between tasks.**
  - T1 produces the SPI, `GameWriteGate`, `GameParent`, `GameParentLock`, `GameWriteKind`, the two exceptions, the error, `findParentsByIdIn`, the test support `GameParentLocks`, the union list `gameWriteUnions_carryGameReadOnlyError` in `SchemaConventionsTest`, and the freeze fixture with `groupGame()`.
  - T2 consumes T1 (tests only).
  - T3–T7 consume T1, and each appends to the union list.
  - T4 produces `IndividualParticipantRepository.findGameIdsByIdIn`, which T5's deletes use, plus `secondLeague` (the second past game is the existing `anotherGame`).
  - T5 produces `assertTeamInstanceRowFree`.
  - T8 consumes `readOnlyGameIds` and the set, and produces `GameViewerCan.leave`, which W2 consumes.
  - T9 consumes everything, and adds the group half, `SeriesAccess`'s two methods, the departure lock, `assertSeriesRowFree` and `GROUP_ROW_LOCK`.
- **Order.** T1 → T2 → T3 → T4 → T5 → T6 → T7 → T8 → (T9) → T10; then W1 → W2 → W3. T3, T6 and T7 could move earlier, after T1. T5 must follow T4 (the individual pre-read). T8 could move right after T1 to shrink O-A2b3-11's window; it stays at T8 because the PR is squash-merged. No task's test depends on a later task.
- **Commit greenness.**
  - T1 adds a constructor parameter to `GameLifecycleServiceImpl` and stubs it in its unit test, and rewrites the one A2b-2 race row it breaks (the `startGame` row).
  - T4 deletes and replaces the A2b-2 batch row it breaks.
  - T3–T8 each stub the gate and the pre-reads in the unit tests of the services they touch (F28, DS-I3.4).
  - T8 adds `leave` to `GameCapabilities` (`none` sets it false); no test builds the record positionally (F16), so no test edit follows.
  - T1 rewrites the race test's section header that its own gate makes false (C17).
  - T9 rewrites the two materialize rows and the two F32 tests it changes, and flips the two group guards of T1 and T8.
  - **Inside the branch, Tasks 1 and 3–7 refuse writes whose flags stay true until Task 8 (O-A2b3-11).** That is accepted because the PR is squash-merged; it must not be split before Task 8.
  - Every task runs the full suite before its commit.
- **Counts** (without Task 9; [T9] in brackets).
  - Main: 7 created; 35 [41] Java + 5 [8] SDL modified. Test: 3 created (`GameWriteGateTest`, `GameParentLocks`, `ArchivedGameWriteFreezeIntegrationTest`).
  - 2 new `@Query` (JPQL, scalar), 0 new lock statements, 0 log statements.
  - 23 gate call sites covering 26 methods; 40 unions gain `GameReadOnlyError`; 40 mutation descriptions in `schema.graphqls` gain its sentence; 1 new viewer flag; [T9] 2 unions gain `GroupArchivedError`.
- **Facts.** Every `path:line` above was read at backend `6a258024` and client `e186bde` (F1–F32), including every review citation this revision relies on. Not measured: the cost estimates in D3 (about 1–1.5 ms per gated write; about 10 share locks a second per busy league), marked as estimates. The three-party rows' queue order is to be recorded on first run.
- **Plan reviews (2026-11-18).** Both reviews were read in full, and every finding was accepted under the controller's rulings. Each claim about the code that this revision relies on was re-read at `6a258024` / `e186bde`, and **no review finding was found wrong on the facts**:
  - DB-C1 matched `OccurrenceRsvpServiceImpl.java:260-307` and `GroupMembershipServiceImpl.java:131-165`.
  - DB-I1 matched `ArchiveRaceSupport.java:94-101`.
  - DB-M1 matched `ArchiveCompetitionRaceIntegrationTest.java:669-698` and `StartGameResult!`.
  - DB-M5 matched `@Size(max = 20)` and found no other cap (F30).
  - DS-I1 matched `game-score-block.tsx:33-36`, `team-card.tsx:70-76`, `individual-participant-list.tsx:92-100` and `GameCapabilityServiceImpl.java:308, 324-325`.
  - DS-I3 matched every gated mutation in `schema.graphqls`: all 40 have a description. It also matched `SchemaConventionsTest.java:832-842`, F32, and the six pre-read stubs in `GameParticipantServiceImplTest`.

  Where my first draft and a review differed, the review was right, and the draft is corrected:

  | Finding | What changed |
  |---|---|
  | **DB-C1** (Critical) | Departure (X7) takes the group lock first, without refusing, in Task 9's commit. It is added to D1, D3 (shape I), D7, D9, F8, F9 and O-A2b3-3/-4, with an `InOrder` test, two-party rows in both orders, a three-party row, and leave/remove guards |
  | **DB-I1** | D10 explains the harness (holder first, so no two-party deadlock). Task 2 (a) and Task 9 (a)/(b) are restated as what actually fails. Two three-party rows are added (materialize, departure) |
  | **DB-M1** | The lock-timeout row raises both client timeouts and asserts `pathDoesNotExist` (Task 2) |
  | **DB-M2** | `requireCovers(Game)` compares the parent ids (D2; Task 1 test and mutation (g)) |
  | **DB-M3** | The two-league row gives the archived league the higher id and asserts it (Task 4) |
  | **DB-M4** | `archive_upcomingGameStartedByARawHolder_waitsOnIt_thenSkipsIt` keeps A2b-2's pin (Task 2, mutation (c)) |
  | **DB-M5** | O-A2b3-1 states the per-request parent count (20 for team-instance batches; individual and removal batches uncapped, F30); Task 4 records the caps |
  | **DB-M6** | D3: FNKU for series; shape D's FK parents; the real reason batches are safe; three statements for id-addressed writes; the A2b-2 consequence holds for groups only with Task 9 |
  | **DS-I1** | D6's kind → flag → app table; `finalizeResults` / `unfinalizeResults` from the raw permission, with a test; the new `leave` flag (T8) and client task W2. The Goal, the client section, PO-A2b3-5 and O-A2b3-12 are corrected about scores |
  | **DS-I2** | `GameReadOnlyError` after `ChatRoomReadOnlyError`; the Java vocabulary is "parent" and "read-only", with no "owner"; a T10 grep enforces it |
  | **DS-I3** | The mutation docs are in `schema.graphqls` (File map, Tasks 1 and 3–7, the T10 counts); the error is out of `archivedErrorDocs_areGeneric`'s list; the two F32 tests are in Task 9; the pre-read stubs are in the Global Constraints; Task 1 (d) is corrected |
  | **DS-M1** | Batches name the lowest read-only game (`requireWritable(Map)`); the statistic loop is split (Task 7) |
  | **DS-M2** | FINALIZE and UNFINALIZE are separate kinds; Q4 added |
  | **DS-M3** | The Goal and the Product-owner section separate decided from default |
  | **DS-M4** | The docs, Javadoc and comments say "League" until Task 9 widens them, line by line; the guards have neutral names (after the pre-flight scan, below) |
  | **DS-M5** | `GameParentLockMismatchException`, not `IllegalStateException` |
  | **DS-M6** | Row L2 lists the nine league writes; D2 records the departure from A2b-1 Later 2 |
  | **DS-M7** | O-A2b3-1 covers a deliberate client, and the new exposure for groups |
  | **DS-M8** | O-A2b3-11 and "Commit greenness" state the in-branch window, accepted because the PR is squash-merged |
  | **DS-M9** | Guards for adding and removing media, adding an editor, and invitation answers (T6) |
  | **DS-M10** | Task 6 is split into Task 6 (invitations and the allowed-write guards) and Task 7 (statistics); later tasks are renumbered (flags T8, groups T9, gate T10), and the client gains W2 |
  | **The reviews' product questions** | Q3 (leaving a game) and Q4 (finalizing a finished game) added. The product owner's defaults are unchanged: "end" stays refused |

- **Re-reviews and pre-flight scan (2026-11-18).** Both re-reviews and `.superpowers/sdd/plan-A2b3/preflight-scan.md` were folded in under the controller's rulings. No design changed.

  | Item | What changed |
  |---|---|
  | **C1** | `lockParentsOf_readsParentColumnsOnly_neverLoadsAGame` moved from Task 1's RED guards to its failing tests |
  | **C2** | W1 checks the unions through `buildSchema`: 40 `GameReadOnlyError` unions in both variants; the group pair has 0 or 2 |
  | **C3, C20, N1** | W2 rewrites `individual-participant-list.test.tsx:113`; both fixture factories stay all-false |
  | **C4, C10, C11, R6** | `FLAG_KINDS` and `GameChecks` are package-private; the production-path test `capabilitiesFor_readOnlyGame_turnsOffEveryMappedFlag` is the one named by Task 8 (d), Task 1 (d) and PO-A2b3-5/-6 |
  | **C5, C6, R1, scan §5** | Tasks 1–8 write League-only Javadoc, the SPI invariant without "series", and neutral guard names. Task 9 lists each line it widens. Task 10 greps Java as well as SDL |
  | **C7** | `groupGame()` is in Task 1's fixture section |
  | **C8, R2** | `pastGame` dropped for the existing `anotherGame` |
  | **C9** | `requireCovers` right after the load, before the permission check, in Tasks 3 and 5 (the other tasks already had it there) |
  | **R5** | `GameParentLock.writable` moved to the test support `GameParentLocks` |
  | **R3, R4** | Recorded as rulings under Review Focus |
  | **C12** | The lock-text constraint is scoped to `src/main` |
  | **C13** | Task 3 runs `GameIntegrationTest` |
  | **C14** | Task 2's RED reason for the unfinalize row is corrected |
  | **C15, N2** | Task 7's tests use ordered `LinkedHashSet`s |
  | **C16, N3** | F16 corrected; the no-op test edits removed |
  | **C17, R7** | Task 1 rewrites the race test's section header |
  | **C18** | Task 8's and Task 9's RED steps list every declaration needed to compile |
  | **C19** | Task 1 says the SDL type is added in GREEN and the test fails in RED |
  | **C21, R9** | The union test is named `gameWriteUnions_carryGameReadOnlyError` |
  | **N4** | Task 10's vocabulary grep does not match `GameOwnership` |
  | **DB-M7** | Task 9's RED reason is corrected, and only the departure three-party row is said to pass in either order |
