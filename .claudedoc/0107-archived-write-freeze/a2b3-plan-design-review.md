# A2b-3 plan review — design seat (module seam / API shape / authorization and exposure / viewer flags / tests as design / scope)

**Plan:** `plan-A2b3.md` (1,064 lines) · **Backend:** `main` @ `6a258024` · **Client:** `main` @ `e186bde` · **Reviewer seat:** `design` (+ `graphql-best-practice`, `cerbos-patterns`, `springboot-patterns` as criteria) · **Mode:** read-only, no test runs. Lock order, SQL and race mechanics belong to the database reviewer. Where a locking choice has a design consequence, it is noted here.

Prefixes as in the plan: `J:` = `src/main/java/com/wilton/playground/`, `T:` = `src/test/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `W:` = client repo root.

## Summary

The plan is sound and can go to implementation after three plan edits. Its spine holds:
- **The seam.** A core-owned SPI implemented by `OwnerArchiveGate`, a core gate that every core entry point calls first, and one `EnumSet` of refused kinds. It adds no Modulith edge and no cycle. Statistic reaches the gate through `core :: service`, which it already may use.
- **The answer order is A2b-1's:** not found → permission → archived → state. Nobody who cannot read a game learns anything new from the error.
- **The inventory is complete** for core writes. I re-derived every `@MutationMapping`, every cross-module caller of a core write service, every listener and every Quartz job, and found no core game write missing or given a wrong fate. Two league-side writes are missing from row L2, but both are already refused (DS-M6).
- **League admins keep their rights at the source.** Every core action that Cerbos grants `game_league_admin` passes through the gate, except media moderation, which stays allowed.
- **The unmodified client keeps working.** Every call site of a refused mutation selects `errorFragment` and goes through `extractMutationResult`, and every component shows `result.message`.

Three things must change before Task 1:
- **DS-I1. The viewer flags do not cover every refused kind,** and the app gates two refused actions on other things:
  - Score editing is gated on `update` (the EDIT kind). SCORES has no flag.
  - "Leave team" and "Leave game" are shown to every rostered player, with no flag at all.
  - So the claims "flipping a kind flips its flag" and "a user sees the error only in a race" are false.
- **DS-I2. "Game owner" already means a user in this API** (`GameRole.OWNER`, `transferGameOwnership`, `game_owner`, `GameOwnershipResolver`). `GameOwnerArchivedError` and the `GameOwner…` Java types say something else in the same files.
- **DS-I3. Five steps fail as written:**
  - The mutation docs are in `schema.graphqls`, not where the plan edits them.
  - `archivedErrorDocs_areGeneric` checks how the whole description ends, so the plan's two-sentence doc fails it.
  - Task 8 breaks two tests it does not list.
  - The existing participant unit tests need the new pre-reads stubbed.
  - Task 9's file count is off by one.

No Critical findings. 3 Important, 10 Minor.

Spot-checks run (read-only, at `6a258024` / `e186bde`):
- **Module declarations.**
  - `core` allows only `common`, `user ::` and `resource ::` interfaces (`J:core/package-info.java`). `league` allows `core :: service` and `core :: repository` (`J:league/package-info.java`). `statistic` allows `core :: service` and `core :: repository` but **not** `core :: controller.dto.error` (`J:statistic/package-info.java`). `common` is `Type.OPEN` (`J:common/package-info.java`).
  - `core/service` is an unnamed `@NamedInterface` (`J:core/service/package-info.java:1`).
  - No `@ApplicationModuleTest` slice exists that would start `core` without the league bean.
- **Every mutation.** 34 in `core` and `statistic` controllers, and every league, group, notification, user and resource mutation, read by name. No game chat, comments or reactions exist: `game.graphqls` has no `chatRoom`, and `notification/domain` has no game reference.
- **Every cross-module caller of a core write service**: `grep "gameParticipantService\.|gameLifecycleService\.|gameService\." league notification user resource statistic`. Only `LeagueScheduleServiceImpl` (`:187, :386`), `GameFromSeriesServiceImpl` (`:121, :173, :178`), `OccurrenceRsvpServiceImpl.withdraw` (`:431-482`), `GameResultServiceImpl` (internal finalize and unfinalize) and the two archives call one.
- **Listeners**: `core/listener/GameNotificationListener` only (livestreams), plus the user and notification listeners, none of which writes a game.
- **Cerbos**: `game_league_admin` / `game_group_admin` appear only in `game`, `team_instance`, `individual_participant` and the ten `*_stats` policies (`grep -rln P:`). Every action they grant there is a gated kind.
- **Client**:
  - Error-fragment and extract counts match the mutation count in every `W:src/app/[locale]/game/*actions.ts`.
  - There is no `switch` or `===` on the `__typename` of a refused mutation. The only typename checks are on media, chat, follow and upload results.
  - There is no codegen. The contract tests build from `HEAD:schema.graphqls` (`W:__tests__/helpers/schema-contract.ts:7-12`).

---

## Critical

None.

---

## Important

### DS-I1 — The flags do not cover every refused kind, so "one set drives both" can drift and the app still offers two refused actions
- **Plan:**
  - Goal: "The game page stops offering the buttons for refused actions" (line 10).
  - D2: "removing a kind lets that write through and turns its viewer flag back on" (line 138).
  - D6's flag table (lines 239-250). It has no row for SCORES and no row for leaving.
  - PO-A2b3-5's flip set: "its flag row in T7" (line 323).
  - W-A2b-3: "A user sees the error only in a race" (line 973).
- **Evidence:**
  - **Score editing is gated on `update`.** `W:src/components/game/game-score-block.tsx:33-36`: `canEdit = game.viewerCan.update && (IN_PROGRESS || COMPLETE)`. The server authorizes score edits as `team-instance:update` (`J:core/service/impl/GameParticipantServiceImpl.java:381-388`), and the plan gives them the SCORES kind. D6 maps `update` to EDIT and gives SCORES no flag. So with SCORES removed from the set (PD-1 "allow scores"), the score editor stays hidden. With EDIT removed (Q2), it is shown, and every save answers the error.
  - **Leaving has no flag.** `W:src/components/game/team-card.tsx:70-76, 147`: `showLeaveButton = isUserOnTeam`, with no flag and no status check. `W:src/components/game/individual-participant-list.tsx:92-100` does the same for "Leave game". These buttons call `removeUserFromTeamInstance` / `removeGameParticipant`, which D1 refuses as ROSTER (P12, P14).
    - On every game of an archived league, each rostered player is offered "Leave". Pressing it shows "Game 12 can no longer be changed: its league or group is archived". That is not a race, and not "hidden".
  - **`finalizeResults` / `unfinalizeResults` are computed from the local `update`** (`J:core/service/impl/GameCapabilityServiceImpl.java:308, 324-325`).
    - If the implementer ANDs EDIT into that local, as the natural edit is, both flags inherit EDIT instead of FINALIZE.
    - Flipping FINALIZE alone would then leave them false while the gate lets finalize through.
    - No test catches it: Task 7's only flip check is END (Step 5 (c)).
- **Why it matters:**
  - The brief (R6) asks that every refused action has a flag, and that flags and gate cannot drift.
  - The product owner is told that the buttons go away and that every default is one switch, and neither holds for scores or leaving.
- **Change (smallest):**
  1. **D6: add a "kind → flags, and what the app gates on" table.** SCORES → none; the app gates on `update`. ROSTER (leave) → none; the app shows it to every rostered player. EDIT → `update`, which the app also uses for scores.
  2. **Correct the claims.**
     - Goal line 10: "…stops offering the buttons for refused actions, except 'Leave', which today's app shows to every player, and pressing it shows the server's sentence."
     - W-A2b-3 line 973: the same.
     - PO-A2b3-5: "Allow scores: remove SCORES **and** EDIT's hold on the app's score editor (a client change) …".
  3. **Task 7: compute `finalizeResults` / `unfinalizeResults` from the raw `can(UPDATE) && !terminal`** ANDed with FINALIZE, never from the EDIT-gated `update`. Add a unit test that builds the flags with the frozen set and asserts each flag against its own kind.
     - Simplest form: make the flag → kind mapping a `private static final Map<String, GameWriteKind>` that both `toCapabilities` and the test read.
  4. **Optional, if the product owner wants Leave hidden:** add `GameViewerCan.leave: Boolean!` (ROSTER; the viewer is on the game; not FINALIZED, CANCELLED or FORFEITED, mirroring the self `remove_user` rule), and a W-A2b-3 task that gates both Leave buttons on it. Otherwise list it in Later 1.

### DS-I2 — "Game owner" already means a user; `GameOwnerArchivedError` and the `GameOwner…` types collide with it
- **Plan:** D2 and D5. The new names are `GameOwnerArchivedError`, `GameOwnerArchivedException`, `GameOwnerArchiveLookup`, `GameOwnerLock`, `GameOwnerRow`, `lockOwnersOf` and `REFUSED_WHEN_OWNER_ARCHIVED`.
- **Evidence:**
  - In the core API the game's owner is a person:
    - `enum GameRole { OWNER EDITOR }` (`G:game.graphqls:4-7`) and `viewerGameRole` (`:323`).
    - `transferGameOwnership` ("The current owner becomes an editor", `:1213-1214`).
    - The `GameViewerCan` docs "owner, editor, group/league admin" (`:375-389`).
    - Cerbos `game_owner` (`P:derived_roles_game.yaml:6-10`).
    - `GameOwnershipResolver.GameOwnership(ownerId, editorIds)` (`J:core/service/GameOwnershipResolver.java:14, 22`), in the same package as the new SPI.
  - The plan's own gated methods would hold `gameOwnershipResolver.resolve(game.getId()).ownerId()` (a user) beside `ownerLock.requireNotArchived(...)` (a league or group). Examples: `cancelGame` (`GameLifecycleServiceImpl.java:174-198`), `managerEnricher` (`:236-242`) and every participant method.
  - "Owner" means League | Group only in the league and invite schemas (`interface Owner`, `InvitationOwnerArchivedError`). There, "invitation owner" has no other meaning.
  - A precedent with the right shape already exists: `ChatRoomReadOnlyError { message, chatRoomId }` (`G:errors.graphqls:106-109`). It is a core-side resource frozen when its league is archived (`J:league/listener/LeagueChatRoomSyncListener.java:106, 116`). It names no owner and is raised after the membership check (`J:notification/service/impl/ChatMessageServiceImpl.java:211-222`).
- **Why it matters:**
  - A client developer reading `GameOwnerArchivedError` on `transferGameOwnership`'s sibling mutations will read "the game's owner account is archived".
  - This is the typename Later 1 will key the client copy on, so it is cheap to fix now and not later (`graphql-best-practice`: "No breaking-change anxiety… always aim for the most correct design").
- **Change:** rename the GraphQL type to **`GameReadOnlyError { message: String!, gameId: ID! }`**, following `ChatRoomReadOnlyError`.
  - Doc: `"""This Game is read-only because its League or Group is archived. The error names neither: read Game.league or Game.group, which are null for a viewer who cannot read them."""`.
  - It then leaves `archivedErrorDocs_areGeneric`'s list, which also removes one DS-I3 item. Keep the field and union decisions of D5 as they are.
  - Rename the Java types away from "owner" in core, in the same pass. For example `GameReadOnlyException`; `GameParentArchiveLookup` (or `LeagueOrGroupArchiveLookup`); `GameFreezeLock`; `lockLeagueOrGroupOf`; `REFUSED_WHEN_FROZEN`. Any names will do as long as none of them says "owner".
  - If the plan keeps "owner", add one sentence to the type doc: "Owner here means the League or Group (the `Owner` interface), not the game's OWNER role."

### DS-I3 — Five steps an implementer cannot carry out as written (each trips a stop gate)
1. **The mutation docs live in `G:schema.graphqls`, not `game.graphqls` / `statistics.graphqls`.**
   - Every gated core and stats mutation is declared there: `updateGame` `:336`, `deleteGame` `:340`, `addGameParticipant…removeUsersFromTeamInstance` `:345-385`, `startGame…cancelGame` `:395-412`, `saveBasketballStats(Bulk)` `:535, :542`, `sendGameInvitations` `:678`.
   - Task 1 says "`startGame`, `endGame`, `finalizeGameResults` and `unfinalizeGameResults` get a description where they have none". All four already have one (`:391-410`).
   - The File map's "Modify (SDL, 4)", Task 9 Step 4's "4 SDL" and its `grep -c … game.graphqls statistics.graphqls` → "20 + docs" are therefore wrong: it is 5 SDL files ([T8] 8).
   - **Change:** add `G:schema.graphqls` to the File map, Tasks 1 and 3–6 and the Task 9 counts. Replace "get a description where they have none" with "append the sentence to the existing description". Make Task 9's doc grep run over `schema.graphqls`.
2. **`archivedErrorDocs_areGeneric` asserts `endsWith("is archived and cannot accept the requested mutation.")` on the whole description** (`T:configuration/graphql/SchemaConventionsTest.java:836-841`). D5's doc has a second sentence after that one. "The first sentence ends with A2b-1's convention" (line 221) does not satisfy the test.
   - **Change:** moot under DS-I2's rename (drop the type from that list). Otherwise put the "names neither" sentence first.
3. **Task 8 breaks two tests it does not list.** Under Task 8, materialize and withdraw take the group lock and answer `GroupArchivedError` before the series and status checks:
   - `T:integration/ArchiveClosesTheBooksIntegrationTest.java:404-420` (`archiveGroup_afterwardsWithdrawIsRefusedAsNotScheduled`, which expects `GameNotScheduledError`);
   - `T:integration/GameSeriesIntegrationTest.java:523-545` (`archivingTheGroup_endsItsSeries_andFreezesSeriesWrites`, which calls `materializeExpecting(member, seriesId, "GameSeriesEndedError")` at `:541`).
   - Task 8's stop gate ("Task 2's": any A2b-1/A2b-2 row that changes its answer) would then report BLOCKED.
   - **Change:** list both in Task 8 Step 3–4 as expected to change. Rename the first to `…_afterwardsWithdrawIsRefusedAsGroupArchived`, and flip the second's materialize answer to `GroupArchivedError`.
4. **The existing participant unit tests do not stub the new pre-reads.**
   - Tasks 4–5 add `teamInstanceRepository.findGameIdById` to `lockTeamInstanceForRosterAction` and `addGuestToTeamInstance`, and `findGameIdsByIdIn` / `individualParticipantRepository.findGameIdsByIdIn` to the updates and deletes.
   - The Global Constraints' `setUp` stub builds the lock from whatever those pre-reads return. Unstubbed, they return `Optional.empty()` / an empty set.
   - So `requireCovers` throws `IllegalStateException` in every existing `AddGuestToTeamInstance`, `AddUserToTeamInstance`, `RemoveUserFromTeamInstance`, `UpdateIndividual…` and `Delete…` nested class of `T:core/service/impl/GameParticipantServiceImplTest.java` (65 tests; only 6 lines stub a pre-read today).
   - **Change:** add to the Global Constraints: "…and stubs each pre-read the method under test now calls (`findGameIdById`, `findGameIdsByIdIn`, `IndividualParticipantRepository.findGameIdsByIdIn`) to return the fixture's game id." Name that in Tasks 4–5 Step 2's expected RED.
5. **Task 1 Step 5 (d) "and nothing else" is wrong.** Dropping END also fails the unit test `end_archivedOwner_throwsGameOwnerArchived_beforeTheDateCheck`, because `GameOwnerLock.requireNotArchived` reads the same static set. **Change:** list it in (d) and in PO-A2b3-6's flip set.

---

## Minor

### DS-M1 — "The error names the lowest archived game id" holds for one batch shape only
- **Evidence:**
  - The statistic batch is a `Set<S>` iterated in hash order (`J:statistic/service/impl/AbstractStatisticService.java:154-224`). The plan raises per request inside that loop (Task 6), so it names the first archived request met, not the lowest.
  - In `updateTeamInstances`, Task 4 calls `requireNotArchived` once per kind, so it names the lowest id *of the first kind checked*.
- **Change:** D4 line 205: "names one archived game of the batch". Alternatively, call `ownerLock.requireNotArchived(allGameIds, STATS)` once before the loop. Its order relative to the per-request Cerbos check then changes, which needs a D4 sentence: "after all per-request checks pass" would require a second loop.

### DS-M2 — FINALIZE lumps a closing action with a reopening one
- **Plan:** `GameWriteKind.FINALIZE` covers both C6 and C7 (D1, D2).
- **Evidence:** Q1 recommends allowing "end" because "ending only closes the game; it changes nothing in the standings". Finalizing a COMPLETE game is the same kind of act: no `GameFinalizationHook` runs on finalize (`J:core/service/GameFinalizationHook.java`), and standings count only confirmed results. Unfinalize is a void in effect (PO-A2b1-2).
- **Change:** split into `FINALIZE` and `UNFINALIZE` (one enum constant; the flags map one to one). Both stay in the set. Q1 can then say "allow end and finalize, nothing else" if the product owner agrees, without replanning.

### DS-M3 — The Goal states controller defaults as decided
- **Plan:** Goal bullets 1–2 (lines 8-9). "Edit its score or players' stats, or mark its results final or reopen them", "details", "sending new invitations… refused", "photos and video can still be… removed", and "answer an invitation… withdraw one" all read as settled. The product owner decided only time and place, delete, start, end, cancel, rosters, and *adding* media.
- **Change:** mark them "(default; the product owner may change it)", or move them under one "Defaults we chose" sentence, as the Product-owner table already does.

### DS-M4 — Tasks 1–7 write "League or Group" into docs that are false if Task 8 is dropped
- **Evidence:**
  - D5's per-mutation sentence ("…once the Game's League or Group is archived") lands in Tasks 1 and 3–6.
  - D6's flag docs ("False when the Game's League or Group is archived") land in Task 7.
  - The group half stays off until Task 8 (D2, D9). Without Task 8, all of these are false for group games.
  - Separately, Task 1's `startGame_groupGame_archivedGroup_stillStarts` and Task 7's `archivedGroup_groupGame_flagsUnchanged` then become permanent pins of an open gap.
- **Change:**
  - Write "League" in Tasks 1–7, and have Task 8 widen it to "League or Group" in the same commit as the group half.
  - Or add a Task 9 "without Task 8" step that rewrites those sentences.
  - Rename the two guards `…_untilGroupGamesAreGated`, so a dropped Task 8 leaves a self-explaining test.

### DS-M5 — `requireCovers`' `IllegalStateException` is misreported by two controllers
- **Evidence:**
  - `GameController.updateGame` maps every `IllegalStateException` to `InvalidDateRangeError` (`J:core/controller/GameController.java:214-215`).
  - `addUserToTeamInstance`'s "team is full" is also an `IllegalStateException` (`GameParticipantServiceImpl.java:806-808`), so the two failures share a type.
- **Change:** throw a dedicated unchecked type from `requireCovers` (for example `GameLockInvariantException extends RuntimeException`, caught nowhere, so it surfaces as a top-level `INTERNAL_ERROR`), or state the misreport in D2's `requireCovers` bullet. It is rare: a game inserted between the pre-read and the load.

### DS-M6 — Inventory row L2 is incomplete, and the plan departs from A2b-1 Later 2's carried constraint without saying so
- **Evidence:**
  - Two more league writes target a game and are already refused under the league lock: `refreshTeamInstanceFromTeam` (`J:league/competition/service/impl/LeagueScheduleServiceImpl.java:310-351`; `RefreshTeamInstanceResult` is in `competitionWriteUnions_carryLeagueArchivedError`) and `createScheduledGames` (`:202-222`). L2 names "the seven… (report…forfeit, reschedule)".
  - A2b-1 Later 2 carried: "`findLeagueIdById` becomes a two-column owner projection, and the gate gains the group branch" (`plan-A2b1.md:733`). The plan instead adds a second pre-read in core (`findOwnersByIdIn`) and keeps `lockLeagueOfGame` as is (D2 line 136). The reasons are good (the league module should not read `game` for core), but the change is silent.
- **Change:**
  - L2: "the nine A2b-1 league game writes (five result writes, reschedule, forfeit, `refreshTeamInstanceFromTeam`, `createScheduledGame(s)`)".
  - D2 "Rejected": "Extending `lockLeagueOfGame` to a two-column projection (A2b-1 Later 2): it would leave the game → owner read in league; kept for the league-side writes only."

### DS-M7 — O-A2b3-1 is argued for organic traffic only; Task 8 opens a new holder set for groups
- **Plan:** O-A2b3-1 (line 393) and D3 (lines 185-190): "a retry works"; "Not a practical risk".
- **Evidence:**
  - Game ids are sequential (`J:core/domain/Game.java:45-46`). Before authorization the gate pre-reads and share-locks the owner for any signed-in caller.
  - A deliberate client running a few concurrent loops on one game id can keep share holders overlapping. New share lockers pass a queued UPDATE (A2a D4 interleaving 4), so `archiveLeague` / `updateLeague` fail every retry while the client runs.
  - For leagues this capability already exists through A2b-1's league-side game writes (O-A2b1-1), so A2b-3 widens the surface but not the capability.
  - For groups it is new. A2b-1's group gate runs after authorization (`OwnerArchiveGate.requireNotArchived` Javadoc, `J:league/shared/security/OwnerArchiveGate.java:67-73`). After Task 8, any signed-in caller can hold a group's row through a core write on any group game, and group games are PRIVATE.
  - The timing oracle (a wait only while an archive or edit holds the owner row) is negligible.
- **Change:** O-A2b3-1 should add:
  - "A deliberate client can block archive or edit for as long as it runs (no retry succeeds); for leagues this is unchanged from A2b-1; [T8] it is new for groups."
  - Later 5's remedy (a request-level rate limit before authorization).
  - The product-facing line in PO-A2b3-12's neighbourhood. The only thing affected is an admin's archive or settings edit, and nothing is lost.

### DS-M8 — The PR's commits pass through a state where flags say "yes" and the gate says "no"
- **Evidence:** Tasks 1–6 gate the writes. Task 7 turns the flags off. Between those commits, an archived league's game offers buttons that every press refuses. The reverse never happens.
- **Why it matters:** only if the PR is split or reverted part-way. It ships whole, and nothing is deployed.
- **Change:** one line in the Self-review "Commit greenness": "Tasks 1–6 leave the flags true over a refusing gate until Task 7; the PR must not be split before Task 7." Optionally move Task 7 to right after Task 1 (its tests do not depend on Tasks 2–6), so each later task's gate lands with its flag already false.

### DS-M9 — The allowed fates have one behaviour guard between them
- **Evidence:**
  - Media is guarded once (`startLivestream_archived_…`, Task 6), invitations twice (accept, cancel).
  - Editors (E1–E3, PO-A2b3-11), media deletion (PD-3) and `reportGameIssue` (L1) are pinned only by union membership (`openGameWriteUnions_…`). Those pins would not catch a gate call added to `GameMemberServiceImpl` or `GameMediaServiceImpl`: an uncaught exception there becomes a top-level error, and union membership does not change.
  - Task 9's grep (line 948) catches a gate call, but not a hand-rolled status check.
- **Change:** add `addGameEditor_archived_owner_stillAdds` and `deleteGameMedia_archived_adder_stillDeletes` to Task 6's integration guards. `ArchivedCompetitionFreezeIntegrationTest` already pins `reportGameIssue`.

### DS-M10 — Task 6 is two modules' worth of review
- **Evidence:**
  - Core invitations: service, controller, two unions, five tests.
  - The `statistic` module: the abstract class, ten subclasses, ten controllers, eight unit tests, twenty unions and twenty docs.
  - One race row.
- **Change (optional):** T6a, invitations. T6b, statistics: its RED is Step 2's, and its reviewer checks the twenty catches and docs mechanically. If kept whole, say in Task 6's header that the reviewer reads the abstract class and one sport closely and diffs the other nine against it.

---

## Checked and found sound

**Module seam (Review Focus 7)**
- **No cycle, no illegal edge.** Core gains only core types. It still allows only `common`, `user` and `resource` (`J:core/package-info.java`). `league → core :: service` already exists, and `OwnerArchiveGate` implementing a `core.service` interface is the `GameLeagueAccessLookup` / `GameGroupAccessLookup` precedent (`J:league/security/LeaguePrincipalAttributeContributor.java:32`; `J:core/security/GamePermissionPrincipals.java:41-45`). `statistic → core :: service` already exists, and `GameWriteGate`, its nested `GameOwnerLock` and `GameWriteKind` all sit in that package.
- **No bean cycle.** `OwnerArchiveGate` depends only on three repositories (`J:league/shared/security/OwnerArchiveGate.java:27-38`).
- **`common` is the right home for the error, not a dumping ground.** `statistic` may not use `core :: controller.dto.error` (`J:statistic/package-info.java`). `common` already holds the shared game errors on the same footing: `GameNotFoundException` / `GameNotFoundError`, `TeamInstanceNotFoundException` and `InvalidGameStatusTransitionException`. The alternative would mean editing a `package-info.java` to add an edge.
- **One way for a core write to ask.** `GameWriteGate.lockOwnersOf` → `GameOwnerLock`. The SPI is public in `core :: service` (it must be, for league to implement it), so a core class *could* call `lockArchived` directly. The Javadoc and Task 9's grep (`REFUSED_WHEN_OWNER_ARCHIVED` readers) are proportionate guards.
- **A concrete `@Component` in `core/service`** has precedent: `GameOwnershipResolver`, `GameInviteeResolver` and `GameParticipantUserIdResolver`.
- **The two-set SPI signature** is simpler than an owner-ref record, and fits `archivedIds(OwnerType, ids)`. Keep it.

**API shape (Review Focus 9)**
- **All 40 named unions exist and are unions** (`G:game.graphqls:1165-1182, 1432-1433`; `G:statistics.graphqls:118-1133`). No refused mutation returns a bare type. The two [T8] unions exist (`G:group/game-series.graphqls:336-342`; `G:group/rsvp.graphqls:219-225`).
  - The open unions in `openGameWriteUnions_…` all exist (`G:game-media.graphqls:257-382`; `G:league/game-issue.graphqls:28`).
- **Resolution by class name works** for a `common` record (`everyDefaultResolvedAbstractTypeResolvesEachMember`, `SchemaConventionsTest.java:859-874`). None of the 40 unions is in `EXPLICITLY_RESOLVED` (`:100-112`).
- **The fields are right.**
  - `gameId: ID!` is right for inputs that are not a game id (team instance, participant). Every caller who reaches the archived answer passed a check that implies reading the game.
  - For batches, one id is enough: the client reads only `message`.
  - Not an `AuthorizationError`: correct.
  - One error for league and group, naming neither, matches `ChatRoomReadOnlyError` and is the right call: `Game.league` / `Game.group` / `Game.result` are already filtered per viewer (`J:league/competition/controller/GameContextLeagueContributor.java:27, 45-90`; `G:group/game-context.graphqls:1-15`). Subject to DS-I2's rename.
- **Catch placement.** `GameOwnerArchivedException extends RuntimeException`, and is never a subclass of the `IllegalArgumentException` / `IllegalStateException` that controllers catch broadly (`GameController.java:212-215`; `GameParticipantController.java:179, 228`). `sendInvitations`' per-item `catch (Exception e)` (`J:core/service/impl/GameInvitationServiceImpl.java:131-139`) would swallow it, and the plan correctly raises it before the loop.

**Authorization and exposure (O-A2b3-1, O-A2b3-2; Review Focus 9, 11)**
- **Answer order matches A2b-1** for every gated method I read: lifecycle (`GameLifecycleServiceImpl.java:72-198`), `updateGame` / `deleteGame` (`GameServiceImpl.java:400-475`), participant creates, updates, deletes and roster actions (`GameParticipantServiceImpl.java:177-912`), invitations (`GameInvitationServiceImpl.java:85-147`) and stats (`AbstractStatisticService.java:154-224`). The archived answer lands after an existing not-found or Cerbos check in each.
- **No new probe for strangers.**
  - A caller who cannot read the game gets the answer they get today: `FORBIDDEN` on the lifecycle and participant paths, which have no read check; `GameNotFoundError` on `cancelGame` and stats; `Optional.empty` on `deleteGame`.
  - Existence was already distinguishable (FORBIDDEN vs not found) and is unchanged.
  - The viewer flags are computed only past `READ` (`GameCapabilityServiceImpl.java:302-306`).
- **Who newly learns "frozen".** Only a reader who holds some write grant on the game: a stranger who may join a PUBLIC game, a rostered player, an editor who is not a member. They learn neither which owner nor which type. PO-A2b3-12 states it in plain terms.
- **League admins' rights left at the source (Review Focus 10): correct.**
  - Every action `game_league_admin` or `game_group_admin` holds is a gated kind: `game` update, start, end and cancel (`P:game.yaml:52-75`), team-instance and individual-participant writes, stats create and update, and guests via `game:update` (`GameParticipantServiceImpl.java:268-280`).
  - The only exception is media moderation, which is allowed.
  - Removing archived leagues from `loadAdminLeagueIds` would also drop PRIVATE-game read (`P:game.yaml:35-47`).
  - No path acts on those rights around the gate. The league side's internal calls are `finalizeForConfirmedResult` / `unfinalizeForVoidedResult` (behind A2b-1's lock) and `ParticipantMetadataService.updateTeamAggregateScore` (`GameResultServiceImpl.java:216`, behind the same lock).

**Inventory (R1)**
- **C1–C8, P1–P17, I1–I5, E1–E3, M1–M7, S1–S20** match the controllers one to one. There are 34 core and statistic `@MutationMapping`s, plus `createGame`.
- **X3–X5 are the only internal callers of gated methods**, and materialize and withdraw are the only ones that hold a series row first. `upsertOccurrenceRsvp`, `removeOccurrenceRsvp`, the standing RSVPs and every series writer call no core write. `promoteUpToCap` reaches core only from withdraw (`OccurrenceRsvpServiceImpl.java:441`).
- **`createGame` has no owner input** (`CreateGameInput` has no league, group or series field). `createGuestParticipant` has no controller caller.
- **The fates match the product owner's calls and PD-1…PD-5.** Accepting an invitation changes no roster: joining stays refused (P2, P9), and the client's accept does not chain a join (`W:src/components/game/invitation-action-card.tsx:34-39`).
- **Jobs (D7).** No job starts, ends or creates a game. `PreGameReminderJob`'s league part needs no filter once `updateGame` and `startGame` are refused.

**Client (R5, W-A2b-3)**
- **"The unmodified client keeps working" is true.** `extractMutationResult` treats any non-success typename as an error with its `message` (`W:src/lib/graphql-result.ts:37-58`). Every refused call site selects `errorFragment` (`W:src/lib/graphql-fragments.ts:555`). Every component shows `result.message || <fallback>`:
  - `game-detail-actions.tsx:61`
  - `update-game-form.tsx:302`
  - `delete-game-dialog.tsx:41`
  - `team-card.tsx:91, 107, 122`
  - `individual-participant-list.tsx:69, 83`
  - `invite-users-dialog.tsx:138`
  - `basketball-stats-table.tsx:139`
  - `scoreboard/basketball-score-form.tsx:104-107`
- **The client calls none of** `cancelGame`, `addGameParticipants`, `addUsersToTeamInstance`, `addGuestToTeamInstance`, `removeUsersFromTeamInstance`, `removeGameParticipants` or the group mutations of Task 8.
- **One client PR, schema sync only**, is right once DS-I1's claims are corrected. A `leave` flag would add one small client task.

**Product defaults (Review Focus 11)**
- **Refusing sending, allowing answering and withdrawing** invitations fits PD-5's "who is in the game". **Editors allowed** is harmless: an editor can do only media on a frozen game. **The whole `updateGame` refused** is right, and Q2 asks it well. **Q1** is a good question with a sound recommendation; DS-M2 makes its answer cheaper.

**Task design**
- **Every task has a RED that fails on behaviour.** The "constructor parameter, unused" rule makes compilation separate from behaviour.
- **Task 2's test-only RED by reverting** follows A2b-2 DS-M9.
- **The mutation checks bite as claimed**, apart from DS-I3 item 5.
- **Task 8 is droppable in code.** Nothing in Tasks 1–7 calls a group method. The SPI's group half is a no-op until Task 8, and the Task 9 "without Task 8" diff check is empty. Only docs and two guard names (DS-M4) assume it.
- **#178's three files are untouched**, as the plan says.

**Could not verify:** whether PostgreSQL lets new `FOR SHARE` lockers pass a queued `FOR NO KEY UPDATE` without bound (DS-M7 rests on A2a D4 interleaving 4). That one is the database reviewer's.

---

## Answers to the plan's design Review Focus

7. **SPI shape and home.** Two sets: yes. `GameWriteGate` as a concrete core `@Component` used by statistic: yes. Rename away from "owner" (DS-I2).
8. **One set as the switch.** Yes for the gate. For the flags only with DS-I1's mapping table, and FINALIZE split in two (DS-M2). Mapping `updateGameParticipant` to two kinds by its fields is right.
9. **The error.** One type, `{ message, gameId }`, in `common`, not an `AuthorizationError`: yes. Naming no owner type is right, unlike `InvitationOwnerArchivedError`, whose recipients act on the owner itself. Rename it `GameReadOnlyError` (DS-I2).
10. **League admins' rights at the source.** Correct. Every grant is gated except media moderation, which is allowed.
11. **Fates the product owner did not name.** All defensible. Label them as defaults in the Goal (DS-M3).

---

## Questions for the product owner (missed by the plan)

1. **"Leave" on an archived league's game.** Today's app shows "Leave team" / "Leave game" to every player on the game, and on such a game pressing it shows "this game can no longer be changed". *Recommendation:* accept for now (the same happens today on a finalized game). Hide it when the league screens get their copy (Later 1) or with a small `leave` flag (DS-I1, item 4).
2. **Marking a finished game final, on an archived league.** Like ending (Q1), it only closes the game and moves no standings. *Recommendation:* decide it together with Q1. After DS-M2 it is one kind removed from the set.

---

## Re-review of the revised plan (2026-11-18)

**Plan:** `plan-A2b3.md`, 1,562 lines, revised to both reviews. **Code:** backend `6a258024`, client `e186bde`. Read-only, as before.

**Verdict: sound as written.** Every Important finding is resolved against the code. One Minor is partly resolved, and the revision adds five new Minors. None blocks a task, and each can be folded in while it is implemented.

### The original findings

| Finding | Status | Evidence |
|---|---|---|
| **DS-I1** flags vs gate vs app | **Resolved** | See the notes below this table. |
| **DS-I2** "owner" collision | **Resolved** | See the notes below this table. |
| **DS-I3** five steps that failed | **Resolved** | See the notes below this table. |
| **DS-M1** batch error id | **Resolved** | `requireWritable(Map<Long, Set<GameWriteKind>>)` names the lowest read-only game (D2:195). It is used by `updateTeamInstances` (with an across-kinds test, Task 4 mutation (d)), the individual batches and the deletes. The statistic loop is split: permission for all, then one `requireWritable`, then the builds (Task 7). The mutation check that proves the split depends on hash order (new **N2**). |
| **DS-M2** FINALIZE / UNFINALIZE | **Resolved** | Two kinds (D2:174-177). Each has its own flag through `FLAG_KINDS`. Q4 asks the product owner. |
| **DS-M3** Goal states defaults as decided | **Resolved** | Plan lines 8-11 and 452-458: "Decided by the product owner… and nothing else is" lists exactly the four calls (time or place, delete, start, end, cancel and roster refused; adding photos and video allowed; leavers stay listed; any member reports). Everything else is labelled "Default (controller; PO may override)". PO-A2b3-6 records "end refused" as the product owner's decision, with the in-progress consequence stated, not chosen. Q1–Q4 are in user terms, each with a recommendation. |
| **DS-M4** "League or Group" before Task 9 | **Partly** | The Global Constraints (:68), D5 and D6 now write "League" until Task 9, the guards are renamed `…_untilGroupGamesAreGated`, and Task 10 greps the SDL. Two Javadocs written in Task 1 still say it, against the plan's own constraint (see the notes below this table). |
| **DS-M5** `IllegalStateException` misreport | **Resolved** | `GameParentLockMismatchException` (`J:core/exception/`, uncaught), which also compares parent ids (DB-M2). `core.exception` already holds `InsufficientGameRoleException`, and nothing outside core needs it. |
| **DS-M6** L2 rows; A2b-1 Later 2 | **Resolved** | L2 names the nine league writes (:118). D2 "Rejected" records the departure from A2b-1 Later 2 (:208). |
| **DS-M7** deliberate client; groups | **Resolved** | O-A2b3-1 (:545-553): a deliberate client defeats every retry. The capability is unchanged for leagues and new for groups with [T9], and Later 5 is the remedy. |
| **DS-M8** in-branch flag window | **Resolved** | O-A2b3-11 and "Commit greenness". Squash-merge holds: `main`'s log shows one commit per PR (#173–#177). |
| **DS-M9** guards for allowed writes | **Resolved** | Task 6 adds `addGameEditor_…_stillAdds`, `addGameMediaLink_…_stillAdds`, `deleteGameMedia_…_stillDeletes` and the invitation-answer guards. Mutation (c) proves the media guard bites. |
| **DS-M10** split Task 6 | **Resolved** | Task 6 covers invitations and the allowed-write guards. Task 7 covers statistics, with "read basketball closely, diff the other nine" in its header. |

**DS-I1, in detail.**
- **D6's table matches what the app checks**, line for line:
  - EDIT → `update`, which also gates the score editor (`W:src/components/game/game-score-block.tsx:33-36`).
  - CANCEL → no client control.
  - STATS → `game-stats.tsx`.
  - ROSTER → `join` / `addParticipants`, and the two Leave buttons (`team-card.tsx:70-76, 147-160`; `individual-participant-list.tsx:92-100`).
  - SCORES → no flag of its own. This is stated in D2, D6, O-A2b3-12, PO-A2b3-5 and Later 18.
- **`finalizeResults` / `unfinalizeResults` now come from the raw `can(UPDATE) && !terminal`** (Task 8 :1164). `finalizeAndUnfinalize_doNotDependOnTheEditKind` and mutation (c) prove it. `toCapabilities` takes the refused set as a parameter, so the test can show each flag following its own kind without editing the constant. That is the right seam.
- **The `leave` flag.**
  - `leave: Boolean!` sits after `join` and follows the `GameViewerCan` style. Every flag is non-null and documented with its Cerbos action. The name matches `join`, and the existing `ChatRoomViewerCan.leave` (`W:src/components/chat/member-list-panel.tsx:260`).
  - No `SchemaConventionsTest` rule covers `GameViewerCan` fields.
  - Its computation mirrors the server:
    - for team games, `team_instance.yaml:79-89` (self `remove_user`, `game_status != FINALIZED`, `principal.id in team_member_ids`), using `teamInstanceContext`'s existing `memberUserIds` argument;
    - for individual games, `individual_participant.yaml:86-97`, on the existing individual resource, which already carries the viewer as `participant_user_id`. Both are ANDed with `viewerParticipates`.
  - The test `finalizedGame_activeLeague_rosteredPlayer_leaveFalse` needs a rostered player who is not an organizer: Cerbos grants owners and editors `remove_user` / `delete` unconditionally, so for them `leave` stays true, as the server does.
- **The client task.**
  - W2 gates "Leave team" (the header button at `team-card.tsx:147-160`; the stats-warning dialog at `:234-260` opens only from that button) and "Leave game" (`individual-participant-list.tsx:92-100`).
  - These are the only render sites: grep for `participants.leaveTeam` / `leaveGame` in `W:src`. The two components render only from `game-participants.tsx:95, 113`.
  - Every `viewerCan` selection goes through `gameViewerCanFragment`, including the subscription (`W:src/hooks/use-game-subscription.ts:54`). Adding `leave` there covers live updates too.
  - The tests are the right kind under `W:CLAUDE.md`: Vitest with `@testing-library/react`, in `__tests__/`, no new package. One existing test must change (new **N1**).

**DS-I2, in detail.**
- **The vocabulary is consistent.** A grep of every token containing "owner" in the plan leaves only:
  - the game's person owner (`GameRole.OWNER`, `transferGameOwnership`, `game_owner`, `GameOwnershipResolver`, and test names like `…_archived_owner_…` meaning that person);
  - the product owner;
  - the existing league-module names `OwnerArchiveGate`, `OwnerType` and `cancelForOwnerArchive`, kept by D2:142 with a reason;
  - the rejected `GameOwnerArchivedError` and Task 10's guard grep.
- No League or Group is called "owner" in a new name or doc.
- **`GameReadOnlyError { message, gameId }` fits beside `ChatRoomReadOnlyError { message, chatRoomId }`** (`G:errors.graphqls:106-109`): same suffix, same "names no league" stance, same id field. It is the one with a description, which is fine.

**DS-I3, in detail.**
1. **The mutation docs are in `G:schema.graphqls`** in the File map (5 SDL; [T9] 8), in Tasks 1 and 3–7 with line ranges that match (`:336, 340, 345-385, 391-412, 535…, 678`), and in Task 10's `grep -c "Returns GameReadOnlyError" schema.graphqls` → 40. "Append to the existing description" replaces "add one where none".
2. **The error is out of `archivedErrorDocs_areGeneric`'s list** (D5:304). It is pinned instead by `gameReadOnlyError_namesOnlyTheGame`, a "starts with" check that survives Task 9's widening.
3. **The two F32 tests are in Task 9**, with their new names and answers.
4. **The pre-read stubs are in the Global Constraints** (:50), and Tasks 4–5's RED says what a missing stub looks like. `GameParentLock.writable(...)` is a clean stub factory. Its "no parent" default matches `requireCovers` for ownerless fixtures, and league fixtures stub their own lock.
5. **Task 1 (d)** now lists exactly three failing tests, and PO-A2b3-6's flip set matches it.

**DS-M4, the two leftover Javadocs.**
- Task 1 sets `OwnerArchiveGate`'s class Javadoc to "…(through GameParentArchiveLookup) core game writes on an archived League or Group" (:643).
- Task 1 sets the `findWithLockById` lock-order line to "parent: league or group (share; league-side and core game writes)" (:640).
- Without Task 9, both say core refuses group game writes. **Change:** write "League" in both and let Task 9 widen them, as it widens the SDL, the SPI and the `GameWriteGate` Javadoc (:1240-1244).

### New findings

No new Critical or Important findings.

#### N1 (Minor) — W2 must rewrite an existing test that pins the old Leave behaviour, and its fixture-default wording does not fit the helpers
- **Evidence:**
  - `W:__tests__/components/game/individual-participant-list.test.tsx:113-125` is `it("still shows Leave for the current participant regardless of flags", …)`. W2 makes `canLeave` a required prop, so this test fails `tsc`, and if left unpassed it renders without the button.
  - W2's file list does not name the test.
  - Both fixture helpers (`W:__tests__/helpers/game-viewer-can.ts:4-29`; `W:tests/fixtures/mock-data/games.ts:3-33`, via `GAME_VIEWER_CAN_FLAGS`) default **every** flag to `false` and take overrides. So "default `true` where the fixture's viewer is on the game" (:1438) has no place to live in them.
  - No Vitest or Playwright test outside that file asserts a Leave button (grep over `W:__tests__` and `W:tests`).
- **Change:**
  - W2 Step 1: "Rewrite `still shows Leave … regardless of flags` as `shows Leave for the current participant when canLeave is true, regardless of the other flags`."
  - Fixtures: "add `leave` to both helpers' flag lists, defaulting to `false` like every other flag; tests that need the button pass `leave: true`."

#### N2 (Minor) — Task 7 mutation (b) depends on hash order
- **Evidence:** `convertSaveRequestsToEntities` takes a `Set<S>` (`J:statistic/service/impl/AbstractStatisticService.java:154-224`). Under the mutation (one loop, raising per request), `saveBulk_twoGames_namesTheLowestReadOnlyGame` fails only when the higher game's request is iterated first. The plan's "or `…noEntityCreatedOrChanged` fails" has the same dependency.
- **Change:** build the test's request set as a `LinkedHashSet` in a fixed order.
  - **Names-lowest:** the read-only game 9's request first, then the read-only game 3's. The mutation then names 9 and fails.
  - **No-entity:** the writable game's request first, then the read-only one. The mutation then calls `createNewStatisticEntity` for the writable game before throwing, and the `never()` assertion fails.

#### N3 (Minor) — F16's "tests build `GameCapabilities` positionally" is a grep false positive
- **Evidence:**
  - `grep -rnE "new GameCapabilities\(" src/test` → 0 hits. The four files F16 lists matched `new LeagueGameCapabilities(` (for example `T:league/competition/controller/GameResultSchemaContributorTest.java:516`).
  - Only `GameCapabilityServiceImplTest` (13 references, through `GameCapabilities.none(game)` and service results) and `GameCapabilityServiceIntegrationTest` (1) use the core record at all.
- **Why it matters:** the File map and Task 8 send the implementer to edit `GameResultServiceImplTest` and `GameResultSchemaContributorTest` for nothing, and "Commit greenness" claims an edit that does not exist.
- **Change:** F16: "no test constructs `GameCapabilities` positionally; `none(game)` gains `leave = false`." Drop the three league and integration tests from the File map's list and from Task 8's Tests bullet.

#### N4 (Minor) — Task 10's vocabulary grep can match `GameOwnership`
- **Evidence:** `grep -nE "^\+.*(GameOwner|lockOwnersOf|OWNER_ARCHIVED)"` (:1361) matches any added line naming `GameOwnershipResolver` or `GameOwnership`. Several constructors this PR edits declare or pass those (`GameLifecycleServiceImpl`, `AbstractStatisticService` and its ten subclasses, `GameCapabilityServiceImpl`). A reformat by `spotlessApply` that touches such a line gives a false failure.
- **Change:** use `GameOwner(Archive|Archived|Lock|Row)|lockOwnersOf|OWNER_ARCHIVED`.

#### N5 (Minor) — DS-M4's two leftover Javadocs
These are the two Task 1 Javadocs listed under DS-M4 above, counted once here so the new-finding count is complete.

### Checked in the revision and found sound
- **The Task 6 / Task 7 split.**
  - Each is one reviewable checkpoint with its own RED, GREEN and commit.
  - Task 6's guards pass before and after, as guards should, and mutation (c) proves the media guard bites.
  - Task 7's header tells the reviewer how to read the twenty catches.
- **The statistic loop split.**
  - Permission failures still answer before the read-only one.
  - No entity is built before it.
  - The outcome for a denied later request is unchanged (a rollback before, nothing built now).
- **Commit greenness.**
  - Task 8 changes the `GameCapabilities` record and its converter in one commit.
  - Task 9 lists every test whose answer it changes.
  - Every task still ends with the full suite.
- **Task 9 is still droppable in code.** With N5 applied, the docs are droppable too.
- **Module seam, unchanged.**
  - `GameParentArchiveLookup`, `GameWriteGate`, `GameParent`, `GameParentLock` and `GameWriteKind` are in `core :: service`. `GameParentRow` is in `core :: repository`. `GameParentLockMismatchException` is in `core/exception`, which only core uses.
  - `GameReadOnlyException` / `GameReadOnlyError` are in `common`.
  - No `package-info.java` changes, and there is no cycle.
