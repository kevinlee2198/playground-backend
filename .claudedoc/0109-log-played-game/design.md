# 0109 Log a Game You Played — Backend Design

**Status:** Revision 3, after `design-adversarial-review.md` (1 Critical, 11 Major, 16 Minor; re-review N1–N6) and `design-db-review.md` (6 Important, 8 Minor, 3 pre-existing notes; re-review DB-N1–DB-N7), with the coordinator's rulings 1–13 and the re-review fixes applied. Feature-level design; each PR in §10 gets its own task plan. The reviews are answered in §15; nothing here depends on reading them.
**Input:** `W:.claudedoc/0109-log-played-game/requirements.md` (2026-11-29). O1–O5 are fixed. D1–D19, the three open questions (requirements §20) and the rulings are built as their recommended answers; where overturning one would change this design materially, a line marked **If overturned** says what changes. §11 lists the sentences the requirements must change to match.
**Baseline:** backend `main` @ `3ca93075`, client `main` @ `61a882d`. Locate code by name if a range has moved.
**Path prefixes:** `J:` = `src/main/java/com/wilton/playground/`, `G:` = `src/main/resources/graphql/`, `P:` = `cerbos/policies/`, `V1:` = `src/main/resources/db/migration/V1__initial_schema.sql`, `W:` = client repo root `/home/kevinlee/workspace/playground/playground-web-client/`.
**Marking:** every statement about today's behaviour cites `file:line`. *(inferred)* marks one not read directly in code.

---

## 1. Summary

**Representation.** A logged game is an ordinary standalone `game` row created directly in `COMPLETE`, with `origin = 'LOGGED'` and a *recording* (`result_recorded_at`, `result_recorded_by_id`, `record_request_id`); a planned game whose result is recorded later gets the same recording through one new FSM edge, `SCHEDULED → COMPLETE` (`RECORD_RESULT`). Being recorded closes joining, refuses finalizing (so self-removal and own-stats editing, which stop only at `FINALIZED`, stay open), fixes stats entry at `SELF_REPORT`, and turns on the tagging protections; `origin = 'LOGGED'` alone keeps a game out of Discover. A date-only game stores its day in `start_day` with `start_date` at the start of that day in the logger's zone; a game saved with "Skip, no score" has `score_recorded = false`.

**Changed in revision 2:** `score_recorded` (no-score state), `individual_participant.vacated_at` (a singles player who removes themselves leaves the side and score behind as "Former player"), `guest_participant.source` (RSVP +1 guests are kept out of suggestions), a `WITHDRAWN` invitation status, explicit DB CHECKs for the recorded-game invariants, and the PR order: no PR lets anyone put an account holder on a logged game before the self-removal record, the re-add refusal, stats deletion, the "added you" notification and the history-privacy filter are all on `main`. One product decision (unguessable links, §3 D-L13) gates the first logging PR.

**Pull requests (§10):** B0 roster security and direct-add blocking → B1 lists privacy and blocking, with the feed rewrite → B2a-1 logging for the logger and guests (gated on the link decision) → B2a-2 account holders on logged games with every protection (the smallest complete "I played yesterday") → B2b guest reuse and the "added you" note → B2c editing → B3 "Did this game happen?" → B4 feed placement. Build steps 1 and 3 are client-only.

---

## 2. What today's code does that this design relies on

| # | Fact | Evidence |
|---|---|---|
| F1 | FSM: `SCHEDULED` → `IN_PROGRESS` (START), `FINALIZED` (CONFIRM_RESULT), `CANCELLED`, `FORFEITED`; `IN_PROGRESS` → `COMPLETE` (FINISH); `COMPLETE` → `FINALIZED`; `FINALIZED` → `COMPLETE`; `CANCELLED`/`FORFEITED` terminal. FORFEIT and CONFIRM_RESULT are reached only from league code | `J:common/shared/GameStatus.java:5-62`; `J:league/competition/service/impl/LeagueScheduleServiceImpl.java:272`; `J:core/service/impl/GameLifecycleServiceImpl.java:160-171` |
| F2 | `createGame` stores `start_date` as given, defaults `SCHEDULED`, `stat_entry_mode = OPEN`, writes an OWNER `game_member`; the creator is not a participant | `J:core/service/impl/GameServiceImpl.java:361-404`; `J:core/domain/Game.java:51-79` |
| F3 | `startGame` defaults to now, overwrites `start_date`, and its event notifies every roster account (`GAME_STARTED`) | `J:core/controller/GameController.java:312-314`; `GameLifecycleServiceImpl.java:78-99`; `J:core/listener/GameNotificationListener.java:60-118`; `J:notification/service/impl/CoreEventNotificationListener.java:41-55` |
| F4 | `endGame` refuses an end before the start. `updateGame` applies `startDate`, `visibility`, `statEntryMode` and `description` unconditionally; `UpdateGameInput` has no `endDate`, although the service would apply one | `GameLifecycleServiceImpl.java:101-128`; `GameServiceImpl.java:406-461`; `G:game.graphqls:1053-1074` |
| F5 | `cancelGame` (owner, editor, group/league admin; `SCHEDULED` only) publishes `GameCancelledEvent`; only league games notify on it; invitations are untouched | `GameLifecycleServiceImpl.java:192-245`; `P:game.yaml:64-72`; `J:league/listener/LeagueNotificationFanoutListener.java:192-205` |
| F6 | Non-PRIVATE games are readable by any user **and anonymous**; PRIVATE by owner, editor, participant, pending/accepted invitee, group member/admin, league admin. `game(id)` works signed out; the client's signed-out page redirects PRIVATE games home | `P:game.yaml:16-48`; `GameController.java:122-129`; `W:src/app/[locale]/game/[id]/page.tsx:131-145` |
| F7 | Self-join: any user may `add_user` / individual `create` on a PUBLIC game not FINALIZED; accepted invitees on PROTECTED/PRIVATE. **The rules do not bind the added account to the caller**: team-instance attributes carry no target, and the individual rule ignores `participant_user_id` although the service passes it | `P:team_instance.yaml:45-69`; `P:individual_participant.yaml:34-57`; `J:common/security/ResourceAttributeEnrichers.java:196, 236`; `J:core/service/impl/GameParticipantServiceImpl.java:186-211, 883-903, 1025-1046` |
| F8 | Self-remove: team members may `remove_user` (the rule checks the caller is on the team, **not that the removed account is the caller**); participants may individual `delete`; both stop at FINALIZED | `P:team_instance.yaml:78-89`; `P:individual_participant.yaml:87-97`; `GameParticipantServiceImpl.java:936-966` |
| F9 | Direct add by owner/editor (team `create` with `userIds`, `add_user`, roster replacement, individual `create`) has **no block check and no notification** | `GameParticipantServiceImpl.java:186-211, 323-387, 582-591, 883-932`; block checked only for invitations, `J:core/service/impl/GameInvitationServiceImpl.java:177, 320-323` |
| F10 | **System paths call the same service methods to add people who are not the caller:** the league scheduler (`createTeamInstance` with the league team's users), group materialization (`createIndividualParticipant` per YES RSVP, run by any member), waitlist promotion (as the system user); RSVP withdrawal calls the remove paths | `LeagueScheduleServiceImpl.java:378-386`; `J:league/casual/service/impl/GameFromSeriesServiceImpl.java:103-110, 168-182`; `J:league/casual/service/impl/OccurrenceRsvpServiceImpl.java:430-495` |
| F11 | Core's exported packages are `core.service`, `core.domain`, `core.repository` (named interfaces); `core.service.impl` is not reachable from other modules, and `ModularityTests` verifies it | `J:core/service/package-info.java`, `J:core/domain/package-info.java`, `J:core/repository/package-info.java`; `J:statistic/package-info.java`; `src/test/java/com/wilton/playground/ModularityTests.java` |
| F12 | Invitations: refused in `COMPLETE`/`FINALIZED` only (not `CANCELLED`/`FORFEITED`); send reads the game unlocked; accept checks `PENDING` on an unlocked read and writes the full row (no `@Version`); `viewerInvitation` returns `PENDING`/`ACCEPTED` only | `GameInvitationServiceImpl.java:55-56, 92-140, 183-224, 291-309`; `GameCapabilityServiceImpl.java:404-407`; `V1:147-162` |
| F13 | Guests: `guest_participant(display_name, added_by_user_id)`, attached via `team_instance_guests` or `individual_participant.guest_participant_id` (XOR with `user_id`). `addGuestToTeamInstance` creates a new row per call; the 4-argument `createGuestParticipant` (no mutation, no parent lock) is used only by RSVP materialization and promotion, which copy RSVP "+1" names of **up to 100 characters** owned by the RSVPing member. No limit on guest names otherwise | `V1:69-80, 387-397, 399-429`; `GameParticipantServiceImpl.java:213-273, 311-319`; `GameFromSeriesServiceImpl.java:178-182`; `OccurrenceRsvpServiceImpl.java:69, 473-476, 527-541` |
| F14 | Scores: team score columns are `INTEGER NOT NULL` and every side gets a metadata row at creation, so "no score" is stored as 0–0 (set-based sports: `sets_won`/`games_won` 0 and no set rows). Individual metadata and its set-score rows cascade from `individual_participant` | `V1:735-760, 770-780, 823-845, 888-910, 955-966`; `J:core/service/impl/ParticipantMetadataServiceImpl.java:82-128` |
| F15 | Score writes: team scores go through `team-instance:update` (owner/editor/group/league admin) in every mode; singles through `individual-participant:update`, which a participant may do on their own row while not FINALIZED. The service refuses non-managers only in `MANAGER_ONLY`, and counts only owner and editors as managers | `P:team_instance.yaml:16-36`; `P:individual_participant.yaml:67-77`; `GameParticipantServiceImpl.java:416-418, 617-619, 1048-1058` |
| F16 | Stats: owner/editor/admins always; participants in `OPEN` (anyone) and `SELF_REPORT` (themselves) while not FINALIZED; delete owner-only. The save takes only the parent share lock, reads games and participation unlocked, and requires the target to be on the game | `P:basketball_stats.yaml:16-61`; `J:statistic/service/impl/AbstractStatisticService.java:160-242`; `J:core/repository/GameRepository.java:29-33` |
| F17 | Media: create by owner/editor/participant; delete by creator, owner, editor; allowed in `IN_PROGRESS`/`COMPLETE`/`FINALIZED`; a blocked creator's media is hidden. Matches M9 | `P:game_media.yaml:10-61`; `J:core/service/GameMediaService.java:22-23` |
| F18 | `viewerCan`: one batched Cerbos call; `join` false on FINALIZED; `finalizeResults` on COMPLETE for `update`; `invite` false in COMPLETE/FINALIZED/terminal; `leave` from the self-remove checks; score follows `update`; anonymous gets all-false | `GameCapabilityServiceImpl.java:71-74, 139-186, 360-427` |
| F19 | `games` (Discover, My Games, profile lists) is one native query. The viewer id is set only for `myGames`/`organizedByMe`/`invitedToMe`, and those clauses are skipped when it is null. Clause 10 hides every game whose OWNER is in the viewer's block set, which is bidirectional | `GameServiceImpl.java:273-325`; `J:core/service/impl/GameQueryBuilder.java:30-122`; `J:user/service/BlockedUserContextImpl.java:45-67` |
| F20 | Discover sends `gameStatus` from the URL (Completed = `COMPLETE`) with a 7-day lookback (30 for COMPLETE), and no person filter | `W:src/app/[locale]/games/page.tsx:87-136` |
| F21 | The following feed is a hand-written native query: no Cerbos, **no block filter**, participation tested through `LEFT JOIN … ON ti.game_id = g.id` (a correlated SubPlan per game row), `SELECT DISTINCT`, keyset `(start_date DESC, id DESC)` OR-expanded, cursor rebuilt from the reloaded `Game` | `J:core/service/impl/FollowingActivityFeedServiceImpl.java:37-101, 131-169`; `J:common/repository/keyset/KeysetConditionBuilder.java:210-286` |
| F22 | `show_game_history` and `show_statistics` are stored, read nowhere. `isProfileVisibleTo` exists but `games(userId)` does not apply it; the client hides private profiles itself and fetches the list **without auth** | `V1:328-346`; `J:user/service/UserPreferencesService.java:68-69, 75-91`; `GameQueryBuilder.java:67-75`; `W:src/app/[locale]/user/[username]/page.tsx:123-124, 193-210` |
| F23 | People search excludes the caller and blocked accounts | `J:user/service/impl/PlaygroundUserServiceImpl.java:141-169` |
| F24 | Notifications: any template (`TEXT`, no CHECK), delivered by an after-commit Modulith listener; the league/group template set already exists | `V1:432-448`; `J:notification/service/impl/NotificationEventListener.java:31-42`; `J:notification/domain/NotificationTemplate.java:3-34` |
| F25 | League games have a report/confirm flow; group games have none | `G:league/game-result.graphqls:83-125`; `J:league/competition/service/impl/GameResultServiceImpl.java:422-423, 515-531` |
| F26 | Lock order documented on `findWithLockById`: parent (share) → game_series → game → game_result → team_instance; statistic and individual-participant writers are listed exceptions. RSVP paths lock series → rsvp rows, then call the roster writers; `deleteGame` locks the game and its FK actions update `occurrence_rsvp` | `GameRepository.java:24-44`; `OccurrenceRsvpServiceImpl.java:160-220, 430-495`; `GameServiceImpl.java:463-488`; `V1:1553, 1559` |
| F27 | Singles are INDIVIDUAL; doubles TEAM with `maxTeamSize = 2`; other sports TEAM. Only `addUser(s)ToTeamInstance` enforces the cap *(inferred from the paths)* | `J:core/domain/sport/TennisFormat.java:6-7`, `PickleballFormat.java:6-7`; `GameParticipantServiceImpl.java:544-560, 582-591, 888-898` |
| F28 | Conventions: `_` at every relation step in derived names (enforced by a test); schema changes edit V1 with a dev DB reset; every entity extends `AbstractAuditingEntity` | `CLAUDE.md:62, 69, 99`; `src/test/java/com/wilton/playground/RepositoryQueryNamingConventionsTest.java` |

---

## 3. Decisions

### D-L1. A logged game is `COMPLETE` + `origin = 'LOGGED'` + a recording

| Concern | How it is met |
|---|---|
| Final, never Upcoming/Live/Awaiting (S1, S2), no "game started" (S3) | Inserted in `COMPLETE` in one transaction; START never runs. |
| Recorded after the fact, by whom, when (O5, D17) | `result_recorded_at`, `result_recorded_by_id` → `Game.recording`. Not `created_by`: on a planned game that is the planner. |
| Closed to joining (S5) | Self-join rules gain `game_recorded == false` (§7). Invitations are already refused in `COMPLETE` (F12). |
| Self-removal and own stats stay open (§17.4, T5, ST1, ST4) | Both stop only at `FINALIZED` (F8, F16). A recorded game **is never finalized**: `finalizeGameResults` refuses it, `viewerCan.finalizeResults` is false, and a CHECK pins recorded games to `COMPLETE`. |
| Not in Discover (O1, S7) | D-L4. |
| A planned game recorded later (E9, D14) | Same columns, `origin` stays `PLANNED`, FSM edge `SCHEDULED → COMPLETE` on `RECORD_RESULT`; link, visibility and Discover behaviour kept. |
| Existing mutations stay safe from the first PR that creates recorded games (ruling 1, adversary M10) | §6 "Recorded-game guards" refuses, with typed errors, every existing write that would break these rules, until the proper edit support lands (B2c). |

**Rejected:** a new status (every status switch, league rules and Discover's Completed filter change, for what is a flag); landing in `FINALIZED` (closes self-removal and own stats, F8, F16); `COMPLETE` with no flag (joining stays open, F7); a `listed` boolean (D14 makes listing a fact of how the game began, which `origin` states).
**If D14 is overturned** (recorded planned games leave Discover too): the exclusion keys on `result_recorded_at IS NOT NULL` and `origin` can go.
**If the owner later wants "lock results" on logged games:** allow finalize and add `|| game_recorded` to the two self-remove rules and the participant stats rules; drop the status CHECK.

### D-L2. Dates: `start_day` for date-only games, `start_date` stays the sort key

- **Input.** `GameStartInput { date: Date!, at: DateTime, timeZone: String! }` (§5), `timeZone` the logger's IANA zone. In that zone the server checks `date ≤ today` (`DATE_IN_FUTURE`), `date ≥ today − 2 years` (`DATE_TOO_OLD`, D8), `at` on `date` (`TIME_NOT_ON_DATE`), `at ≤ now + 60 s` (`TIME_IN_FUTURE`; the minute absorbs clock skew), zone valid (`INVALID_TIME_ZONE`).
- **Storage.** With `at`: `start_date = at`, `start_day = NULL`. Without: `start_day = date`, `start_date = date.atStartOfDay(zone)` (DST-safe). A CHECK binds the two (`start_date` within UTC−12…UTC+14 of the day's start). The zone is not stored; every edit sends it again.
- **Read.** `Game.startDay` non-null ⇔ time unknown; the client shows that date as-is in every zone and never the time of `startDate` (L3, A3, A6). A timed game shows `startDate` in the viewer's zone. `endDate` stays null.
- **Ordering, known limit.** Every list keeps `start_date`. A date-only game sorts at the start of its day *in the logger's zone*: a Tokyo logger's "Nov 22" (Nov 21 15:00Z) sorts below a Los Angeles "Nov 21, 6 pm" (Nov 22 02:00Z) in a descending list. A2 holds to within a day; §11 amends A2 accordingly.
- **Rejected:** noon (a game logged at 9 am "today" would be future); a `GameStart` union replacing `startDate` (every client query and server comparison changes for a display distinction).
- **If D8 is overturned:** one constant.

### D-L3. Visibility: reuse PUBLIC and PRIVATE; listing is separate

- "Anyone with the link" = `PUBLIC`, "Only people in this game" = `PRIVATE`. A `LOGGED` game accepts only those two (`VISIBILITY_NOT_ALLOWED`; also a DB CHECK). Why not a new `UNLISTED` value: S7 keeps a logged game out of Discover *even for its own players*, whom the Cerbos plan would show PRIVATE games (F19), so `origin` is read anyway, and D14 keeps a recorded PUBLIC planned game listed.
- **Signed-out viewers (§17.14):** they can open PUBLIC (and PROTECTED) games by id today (F6); PRIVATE redirects home. They do not see logged games in profile lists (D-L4).
- **Recorded planned games:** visibility unchanged; all three values remain editable.
- **What "the link" means is the D-L13 product decision**: ids are sequential.
- **If D10 is overturned** to offer PROTECTED: drop the check and loosen the CHECK.

### D-L4. `games` excludes logged games unless a person clause is applied for a signed-in viewer (ruling 9)

`GameQueryBuilder.build` computes one boolean next to the clauses it appends: `personScoped = viewerId != null && (clause 4 organizedByMe || clause 5 userId || clause 6 invitedToMe || clause 7 myGames was appended)`. Unless `personScoped`, it appends `g.origin = 'PLANNED'`. It is never derived from a request flag: `myGames: false`, `myGames: true` without a viewer, or any anonymous call (including `userId`) gets the exclusion. `GameServiceImpl.getGames` therefore sets the viewer id whenever a principal exists (today only for three flags, `GameServiceImpl.java:283-288`). No index: the predicate is unselective, on top of the existing plan.

### D-L5. Stats and score on a recorded game (D11, ST1–ST4, §17.12)

- `stat_entry_mode = SELF_REPORT` on logging and recording; `updateGame` refuses changing it on a recorded game (`STAT_ENTRY_MODE_FIXED`); a CHECK pins it. Today's stats rules then give ST1, ST2, ST4 (F16); clearing one's own stats is a save with empty values, since delete is owner-only *(inferred: the save inputs take nullable fields)*.
- **§17.12's premise is half wrong** (F15): team scores are already manager-only; singles players can change their own side's score in OPEN and SELF_REPORT. ST3 needs one rule: on a **recorded** game, `validateStatEntryModeForScoreUpdate` refuses score writes by anyone who is not owner, editor, group admin or league admin (the last two from the principal attributes `GamePermissionPrincipals` already carries, matching `P:team_instance.yaml:27-36`). `viewerCan` needs no new flag: the score editor follows `update` (F18).
- **If Q2 is answered "every Self-report game":** the same rule drops its `isRecorded()` condition (one line); it then also changes planned and live singles games in SELF_REPORT.
- **If open question 2 is overturned** (friends-only stats): the owner/editor allow in all ten stats policies needs `!game_recorded || target is self`; a ten-policy change.

### D-L6. Guests: one reusable row per person per logger

- **Model.** `guest_participant` is already an identity attached by id (F13). Reuse attaches an existing row. `added_by_user_id` is the **owner of the guest list entry**. A new `source` column says how the row was made: `ORGANIZER` (logging, the guest mutations) or `RSVP` (materialization and promotion). **It is passed explicitly by every caller, never inferred from which overload ran** (DB-N2, adversary N3): the method becomes `createGuestParticipant(gameId, name, ownerId, GuestSource source, principal)` (the 3-argument overload, which delegates to it today, `GameParticipantServiceImpl.java:213-218`, is removed); the two RSVP callers (`GameFromSeriesServiceImpl.java:181`, `OccurrenceRsvpServiceImpl.java:475`) pass `RSVP`, and every other caller (`newGuest` for teams, logging, B2c's `addGuestParticipant`) passes `ORGANIZER`. `GuestParticipant.source` is initialised to `ORGANIZER` in the field, because Hibernate writes every mapped column and the DB default would never apply. Only `ORGANIZER` guests are suggested or reusable, and only by their owner (`GUEST_NOT_FOUND` otherwise, so ids reveal nothing). RSVP +1s, created fresh per occurrence, never reach `me.guests`.
- **Limits (ruling 3).** Storage CHECK 1–100 characters, which RSVP names satisfy; the guest inputs this feature adds validate 1–50 after trimming (`@Size`). The existing `addGuestToTeamInstance(displayName)` gets `@Size(max = 100)` in B2a-1 so the new CHECK never surfaces as an untyped error; B2c replaces it with `GuestInput` (50).
- **Inputs.** `GamePlayerInput @oneOf { userId, guestId, newGuestName }` (B2a-1 without `guestId`; B2b adds it); existing-game guest edits take `GuestInput @oneOf { guestId, name }` on teams and, newly, in singles (D6, P4), plus `removeGuestFromTeamInstance`, which deletes only the attachment (B2c).
- **One person, one side (P13) covers guests.** The same `guestId` twice in a log or record input is `DUPLICATE_PLAYER`; an edit that attaches a guest already on another side of the game is refused under the game lock (singles are already guarded by `individual_participant_game_guest_uq`, `V1:423-425`).
- **Suggestions (P6, B2b).** `CurrentUser.guests(search, first ≤ 50 default 10, after)`: `source = 'ORGANIZER' AND starts_with(lower(display_name), lower(:search))`, keyset `(lower(display_name), id) > (:name, :id)`, `gameCount` from one grouped query over the page's ids (§4). The index on `added_by_user_id` is replaced by `(added_by_user_id, source, lower(display_name), id)` (DB-N3): `source` is an equality key, so the scan never reads through an owner's RSVP rows, and `added_by_user_id` stays the leading column for the FK.
- **Claimability (O3).** Requires a stable id reused across games, explicit per-game attachment rows, an owner and a source: all present. A later claim swaps chosen attachments for the account (team: delete the guest attachment, insert the member; singles: set `user_id`, clear `guest_participant_id`) with no guessing. No row is ever merged by name. **Constraint on future account deletion:** `added_by_user_id ON DELETE CASCADE` (`V1:77-78`) would remove a deleted logger's guests from every game, and `tennis_set_score`/`pickleball_game_score` reference individual metadata without `ON DELETE` (`V1:860, 924`), so such a delete would fail. No deletion path exists today; the deletion and claim work must change the guest FK to keep guests (for example `SET NULL` plus an orphan owner).
- **Existing rows.** V1 edit with a dev DB reset, so no data migration; if rows were kept they map 1:1 (owned by `added_by_user_id`, `source` by how they were made, game count 1).
- P8, P10 already hold: stats need a user (`V1:170-208`); guests are not in `playground_user` (F23).
- **If D6 is overturned:** drop the singles branch.

### D-L7. Tagging, notifications and removal (§7, P11–P14, T1–T9, C3)

**Where admission lives (ruling 2).** A new `@Service` in `J:core/service/impl/`, `UserRosterCommands`, is the only entry point for **user-initiated** roster adds. `core.service.impl` is outside core's named interfaces (F11), so the league and group code, which calls `GameParticipantService` directly (F10), cannot reach it; `ModularityTests` fails the build if it tries. Its callers are `GameParticipantController`'s add mutations (`addGameParticipant(s)`, `updateGameParticipant(s)` with `userIds`, `addUser(s)ToTeamInstance`, `addGuestToTeamInstance`, `addGuestParticipant`) and `GameRecordingServiceImpl`. It runs in one transaction and delegates the write to the existing `GameParticipantServiceImpl` methods. **Authorization comes first (adversary N1):** no block, self-removal or lock is looked at until the caller is known to be allowed to make this add, so an unauthorized caller gets exactly today's answer (top-level FORBIDDEN for these legacy mutations, `G:errors.graphqls:7`; not-found for a game or team they cannot read) whatever the block or removal state, learns nothing about other people, and takes no game lock. The step order:

1. **Parents.** The scalar parent read (`GameRepository.findParentsByIdIn`, `J:core/repository/GameRepository.java:68-69`) decides "standalone"; `lockParentsOf` takes the parent share lock (none for a standalone game).
2. **Authorize, unlocked.** The read check, then the action's Cerbos check with the B0 target binding (`team-instance:add_user` / `create`, `individual-participant:create`, or `game:update` for guests), built from a non-managed scalar row (`GameAuthRow(id, status, visibility, leagueId, groupId)` plus the ownership and invitee resolvers), so no `Game` entity is loaded before step 3. Refused → today's error; nothing below runs.
3. **Lock**, standalone games only (DB-I3): `findWithLockById`, the first load of the `Game` in the transaction (so the locked instance is current). Group and league games are never recorded, and locking them would invert the RSVP paths' series → rsvp → game order (F26).
4. **Block, every game (B0):** accounts added by someone else are refused when they and the caller block each other in either direction → `PlayerNotAddableError { userIds }`, message without a reason. One `blockedAmong(accounts, {caller})` query. **The game's owner is not checked** (B0 whole-branch review): `transferGameOwnership` needs no consent and leaves the old owner as an editor, so checking the owner would let anyone hand a game to a victim and read the victim's block relationships from the refusals. The owner returns to this check only after ownership transfer and editorship need the target's consent (R12).
5. **One person, one side; side count; recorded games:** accounts (`TeamInstanceRepository.findUserIdsInGame`, `J:core/repository/TeamInstanceRepository.java:37-44`, plus individual rows) and guest ids already on another side → `InvalidInputError{DUPLICATE_PLAYER}`; a new individual participant on a recorded singles game that already has two rows, vacated ones included → `InvalidInputError{SIDE_SIZE}` (DB-N4, see "What self-removal leaves behind"). One query per batch, under the step-3 lock.
6. **Self-removed, recorded games:** a `game_self_removal` row → `PlayerLeftGameError { userIds }`. Only an authorized adder (owner, editor) can reach this answer, and P14 already shows them those people. A manager re-adding *themselves* is allowed and deletes their row. One query per batch, under the lock.
7. **Write.** The delegated `GameParticipantServiceImpl` method runs its own authorization again on the locked state (status may have changed since step 2) and writes.
8. **Tag and notify, recorded games:** one `game_tag` row per account added by someone else, and one `ADDED_TO_GAME` notification per account, published once per transaction after commit (S4, E10, C3). The caller and self-adds get neither.

`logGame` and `recordGameResult` follow the same order: `game:create` (logging, on a game the caller is creating) or the read and `game:update` checks (recording) come before any block, side or self-removal check.

Notifications are limited to recorded games because the requirements cover only those; extending them to every direct add is one condition. Direct add on *planned* games stays as the server has it (the client does not offer it), which is open question 1's "no" without new enforcement (R6).

**Removal (T3–T6, C3), recorded games.** Inside `GameParticipantServiceImpl`, every path that takes an account off a game (self or manager; team member removal, roster replacement, deleting a team or an individual participant) checks `game.isRecorded()`. Group and league games are never recorded, so the RSVP withdraw paths (F10) never reach the branch. **Lock before load (DB-N5):** each removal path decides "standalone" from the scalar parent read that `lockParentsOf` already does, takes `findWithLockById` **before** loading any team instance or participant (today `lockTeamInstanceForRosterAction` locks the team row first and `deleteIndividualParticipant(s)` load the game unlocked, `GameParticipantServiceImpl.java:699-741, 985-995`), and only then reads `isRecorded()` from the locked game. The order on standalone games is therefore parent → game → team_instance / participant, as in `updateTeamInstance` (`:392-402`); league and group games keep today's order. On a recorded game, in the same transaction and under that lock:
- the core hook `GameParticipantRemovalHook.onAccountsRemoved(gameId, userIds)`, implemented in the statistic module (which depends on core, `AbstractStatisticService.java:20-29`; the interface in core avoids a cycle, as `GameFinalizationHook` does), deletes those accounts' rows for that game with one `@Modifying` JPQL delete per stats table of the sport;
- the `game_tag` row is deleted;
- a **self**-removal inserts `game_self_removal`;
- nobody is notified (T6); media stays (D13, F17).
- *Why in-transaction:* stats left behind cannot be edited by anyone (saving requires participation, F16).

**What self-removal leaves behind, by format (ruling 10).** The rule in all three: **the side and its score stay; only the person leaves.**
- **Singles:** the `individual_participant` row *is* the side, and its score cascades from it (F14). So a self-removal on a recorded singles game does not delete the row: it sets `user_id = NULL` and `vacated_at = now()`. The identity CHECK becomes a three-way rule (user, guest, or vacated; §4), the metadata and set scores stay, the unique indexes are partial on non-null ids and are unaffected, and `IndividualParticipant.participant` becomes nullable, null meaning "Former player". The organizer may delete a vacated side (which removes its score, as deleting any side does).
- **A recorded singles game never gets a third side (DB-N4, adversary N4).** Rule: an add of an individual participant (account or guest) to a recorded singles game that already has two rows, vacated ones included, is refused (`SIDE_SIZE`, step 5); a vacated row is never refilled. To put someone on that side, the organizer deletes the "Former player" side and adds the person, re-entering the score. *Why refuse rather than fill:* the vacated row keeps no trace of who left it (`user_id` is cleared, and `game_self_removal` records the game and the user, not the side), so filling it would attach the former player's score to whoever is put there, and nothing can check that it is the same person. Refusing never moves a score to someone it does not belong to; the cost is that the organizer types the score again. This applies from B2a-2 (a manager re-adding themselves) and in B2c (`addGuestParticipant`, individual adds).
- **Doubles and team games:** the account leaves the team roster; the team, its name, score and other players stay. A team left with no players stays as a named side (§5.1 allows that).
- A manager removing someone from a singles side deletes the side as today: that is the organizer's correction, not the player's withdrawal.
- **If overturned** (the owner prefers losing the side): drop `vacated_at`; T3's dialog must then warn in singles.

**Stats save versus removal (ruling 6).** `AbstractStatisticService.convertSaveRequestsToEntities` locks the batch's games `FOR SHARE` in id order (`GameRepository.findWithShareLockByIdInOrderByIdAsc`, `PESSIMISTIC_READ`) right after `lockParentsOf` and before `getGamesAndValidateType` loads any game. A save and a removal then serialize on the game row, and the save's participation check sees the removal. Share locks do not conflict with each other, so concurrent stats saves still run together. Applied to every game: no path holds a lock a stats save waits on while waiting on the stats save, including `deleteGame` and the RSVP paths (they take the game lock or only `FOR KEY SHARE`).

**Lock order**, stated on `GameRepository.findWithLockById` next to today's (`GameRepository.java:41-42`), extended:
- core game writes: parent (share) → game_series → **game** → game_result → team_instance → team members/guests → individual_participant → stats rows → game_tag / game_self_removal → game_invitation;
- statistic writers: parent (share) → **game (`FOR SHARE`, id order)** → stats rows. They leave the exceptions list;
- invitation send: parent (share) → game → game_invitation (B3);
- roster writers and singles score writers on **standalone** games take the game lock before loading any team or participant; on league and group games they keep today's behaviour (still listed as an exception).

**The "added you" note (§7.2, T2, B2b).** `Game.viewerTag { addedBy, addedAt, dismissed }`, null unless the viewer was tagged; `dismissGameTag(gameId)`. Server-side, so it holds across devices. The `game_tag` rows are written from B2a-2; only the read and dismiss wait for B2b.

**P14.** `Game.selfRemovedUsers: [User!]!`, non-empty only for the owner and editors, lets the add-players combobox label those people. No one else learns of a removal.

### D-L8. Planned games past their time (D7, D16, E6, E7, A4, G3)

- **Computed, not stored:** awaiting result = `SCHEDULED` and `start_date ≤ now − 3 h`. The controller computes `awaitingCutoff = now − 3 h` **once per request** and passes the same instant to the filter and the field resolver (DB-M2). A stored status flipped by a job would add a Quartz schedule, a lag window and an FSM state for a function of two columns and the clock; E13 holds for free.
- **SQL**, column bare so `game_status_start_date_idx` (`V1:121`) range-scans: filter `true` → `g.game_status = 'SCHEDULED' AND g.start_date <= :awaitingCutoff`; `false` → `(g.game_status <> 'SCHEDULED' OR g.start_date > :awaitingCutoff)`.
- **Exposed** as `Game.awaitingResult: Boolean!` (label for everyone, E7, league and group games too) and `GameFilterInput.awaitingResult: Boolean`. Discover's Upcoming sends `gameStatus: SCHEDULED, awaitingResult: false` (A4). Pages fetched across the 3-hour line see a cutoff a little later than the first page; for Upcoming (ascending) the games that cross sit before the cursor, so nothing repeats or is skipped.
- **The banner (E6)** shows when `awaitingResult && viewerCan.recordResult`; `recordResult` = `game:update` ∧ `SCHEDULED` ∧ standalone ∧ not read-only. It does not require the 3 hours (a game may be recorded from the late-Start dialog); the past-only date is the server's guard.
- **League and group games** get the label, no banner, no Record the Result (league games have report/confirm, F25; group games are PRIVATE, RSVP-rostered, no result flow; their admins can cancel). Q3.
- **Start/End confirmations (G1, G2, G5) and the late-Start redirect (G3) are client-only.** G3 reads `awaitingResult`; G4 is today's `startGame`.

### D-L9. Feed placement (D18, A1, §10.2), B4

- Order by `feed_at = COALESCE(g.result_recorded_at, g.start_date)`, then `g.id`, both DESC: a recorded game (logged, or planned-then-recorded, which E9 makes a logged game) by when it was recorded; everything else by `start_date`.
- The keyset is a **row comparison**, `(COALESCE(g.result_recorded_at, g.start_date), g.id) < (:feedAt, :id)`, so it can be an index condition (today's builder OR-expands, F21): one hand-written condition for this query, or a row-comparison mode in `KeysetConditionBuilder` for same-direction non-null columns, declared non-nullable so no `IS NULL` branch is added.
- The cursor comes from the projection: `FeedGameResult` gains `feedAt`, the cursor is extracted from it, and `FEED_KEYSET_GAME` is removed. A `recordGameResult` committing between the feed's two queries then cannot misplace the cursor (DB-M6).
- Expression index in §4; the B4 PR attaches the EXPLAIN plans listed in §10 and drops the index if (a) or (b) does not use it.
- Profiles and `games` keep `start_date` (A2).
- **If open question 3 / D18 is overturned:** B4 is dropped.

### D-L10. Lists privacy and blocking: their own PR, a hard dependency of account-holder logging

All in **B1**, which every PR that can put an account holder on a logged game depends on (ruling 1).

- **(a) `games(userId = X)`, viewer ≠ X:** empty unless X's profile is visible to the viewer (`isProfileVisibleTo`, `UserPreferencesService.java:75-91`) and X's `show_game_history` is true. Applies with any other filter. Java-side guard before the query; anonymous viewers are checked the same way. **Null-safe (adversary N5):** `isProfileVisibleTo(Long, …)` goes through `getByUserId`, which throws when a user has no preferences row (`UserPreferencesService.java:39-44`); the guard instead reads the row optionally and treats a missing one as a public profile with history shown, matching the feed's `COALESCE(show_game_history, TRUE)` and `UserPreferencesController.java:91`. `User.gameHistoryVisible` uses the same read.
- **(b) Feed rewrite (DB-I1)**, game-driven, `DISTINCT` dropped:
  ```sql
  SELECT g.id, g.start_date AS startDate
  FROM game g
  WHERE ( EXISTS (SELECT 1 FROM team_instance ti
                  JOIN team_instance_members tim ON tim.team_instance_id = ti.id
                  WHERE ti.game_id = g.id
                    AND tim.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL <followed_visible>))
       OR EXISTS (SELECT 1 FROM individual_participant ip
                  WHERE ip.game_id = g.id
                    AND ip.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL <followed_visible>)) )
    AND ( <the PRIVATE check, unchanged, FollowingActivityFeedServiceImpl.java:56-76> )
    AND NOT EXISTS (SELECT 1 FROM game_member gm
                    WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds))
  -- <followed_visible> = SELECT f.following_id FROM follow f
  --     LEFT JOIN user_preferences up ON up.user_id = f.following_id
  --     WHERE f.follower_id = :userId AND COALESCE(up.show_game_history, TRUE)
  -- The block clause is omitted when the set is empty. B2a-1 adds, with the column:
  --   AND (g.result_recorded_by_id IS NULL OR g.result_recorded_by_id NOT IN (:blockedUserIds))
  ```
  The blocked set is the viewer's bidirectional `BlockedUserContext` (`FeedController` gains the context value). So the feed never shows a game owned **or recorded** by someone the viewer blocked or who blocked the viewer (ruling 8), whether or not the viewer is on it. The `show_game_history` join is Q1; **if Q1 is answered no**, `<followed_visible>` drops the join. If Q1 is yes, the cards' "people you follow on this game" query (`FollowingActivityFeedServiceImpl.java:103-119`) gets the same join.
- **(c) Blocking in the viewer's own lists (ruling 7), all games.** `GameQueryBuilder` clause 10 (`:117-122`) changes from `NOT EXISTS (owner in blocked)` to:
  ```sql
  AND ( NOT EXISTS (SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.role = 'OWNER'
                    AND gm.user_id IN (:blockedUserIds))
     OR EXISTS (SELECT 1 FROM team_instance_members tim JOIN team_instance ti ON ti.id = tim.team_instance_id
                WHERE ti.game_id = g.id AND tim.user_id = :viewerId)
     OR EXISTS (SELECT 1 FROM individual_participant ip WHERE ip.game_id = g.id AND ip.user_id = :viewerId) )
  ```
  A game the viewer plays in is returned by every `games` list whatever the block state between viewer and owner (T9). **Behaviour change to existing blocking**, for every game including planned PUBLIC ones the viewer joined: Q6.
- **`User.gameHistoryVisible: Boolean!`** (viewer-relative) lets the profile say why the list is empty.
- **Not covered:** game pages and their rosters (the setting hides a *list* of a person's games, not their name on a game someone can open; D-L13 is the question of who can open it). Stats-by-user queries are governed by the separate "Show statistics" setting, which is equally unapplied (F22): a pre-existing gap, flagged in §12 R9, not changed here.
- **Order:** W1a (the profile list fetched with auth) merges *before* B1; otherwise, between them, a user with the setting off sees their own history empty, because the server sees an anonymous viewer.

### D-L11. All-or-nothing saves; idempotency (§14, L8)

- `logGame` and `recordGameResult` are each **one transaction**. Any refusal returns a typed error and **nothing is saved**, so §14's "Saved, but {names} couldn't be added" and "Saved, but the score didn't save" cannot occur (§11 amends them). Notifications go out after commit through the event publication registry (F24).
- **Order in `logGame`:** authorize `game:create` → **replay lookup** by `(principal, requestId)`, returning the saved game → validate → rate limit → `saveAndFlush` the `game` row (so a concurrent duplicate waits or fails on `game_record_request_uidx` before any side is built) → the rest. A retry of a lost response therefore never fails where the original succeeded (rate limit, a block made since). The client keeps one `requestId` for the life of the form.
- **Concurrent first calls:** the loser's unique violation is caught only when `ConstraintViolationException.getConstraintName()` is `game_record_request_uidx`; the controller re-reads by `(principal, requestId)` in a new read transaction and returns that game; any other violation, or an empty re-read, is rethrown.
- **`recordGameResult`:** replay if the locked game's recording has that `requestId`; a unique violation means the client reused one id for another game → `InvalidInputError{REQUEST_ID_REUSED}`. Never answers with another game.
- **Abuse bound:** 2 sides, ≤ 50 people per side, ≤ 20 logged games per user per rolling hour (`RateLimitedError`, counted from `game` like `J:core/service/impl/LinkSubmissionRateLimiterImpl.java:28-40`). The count is unlocked, so concurrent calls can exceed it by a few; acceptable for an engineering default.

### D-L12. "No score recorded" (L4, §14; ruling 4)

`game.score_recorded BOOLEAN NOT NULL DEFAULT TRUE`. Exactly (adversary M3 remainder, DB-N1, adversary N6):
- **Set false only by `logGame` (B2a-1) and `recordGameResult` (B3)**, when their input carries no score. Both apply the same rule: a score for both sides or for neither (`SCORE_INCOMPLETE` otherwise). With scores, both leave it true. A CHECK allows false only on recorded games.
- **Set true only by a score update** (B2a-1): `updateTeamInstance(s)` / `updateIndividualParticipant(s)` with `metadata`, i.e. `updateTeamMetadata` / `updateIndividualMetadata`. **Never by creating a side**: `createTeamMetadata` / `createIndividualMetadata` (`GameParticipantServiceImpl.java:247, 343, 381`) do not touch it, so building the sides of an unscored log, or adding a side later, leaves it false. It never returns to false.
- **The write happens only when the flag is currently false**, which by the CHECK means a recorded, hence standalone, game. League and group games, and every standalone game already true, never get a `game` row write from a score change.
- **Under the game lock, taken first.** The team score paths already lock the game before anything else (`GameParticipantServiceImpl.java:397-400, 450-453`). The singles score paths (`updateIndividualParticipant(s)`, which today load the game unlocked, `:597-603, 642-646`) take, for a standalone game decided from the scalar parent read, `findWithLockById` before loading any participant (B2a-1). The flag is then set on the locked, current entity (`@DynamicUpdate` sends that column only), and the order stays game → metadata on every path, so the singles score path cannot deadlock against a manager deleting or editing the same side. `Game.scoreRecorded: Boolean!`; when false the client shows "No score recorded" and, to those with `viewerCan.update`, "Add Score", for every sport including set-based ones (whose rows stay 0 with no sets, F14). **Existing and live games report true** and show their stored score as today (0–0 until changed).
*Rejected:* nullable score columns: six sports × team/individual metadata plus set tables, and every score reader, for one bit.

### D-L13. What "Anyone with the link" means: a product decision that gates B2a-1 (ruling 11)

Game ids come from a sequence, so a link is guessable. This is not decided here; the owner chooses before B2a-1 is planned. B0 and B1 do not depend on it.

- **Option A: keep sequential ids** ("not listed", not private).
  - *What a stranger can enumerate, signed out, by walking `game(id)`*, for every PUBLIC game (logged or planned): sport, status, date or day, location, caption, "Recorded by", every account on it (username and display name), every guest's display name, the score, per-player stats (stats read is open to anonymous, `P:basketball_stats.yaml:9-14`) and media items (`P:game_media.yaml:22-26`).
  - *Whose game-history setting this defeats:* every account on a PUBLIC logged game, including people tagged without consent who turned "Show game history" off or made their profile private: a scraper rebuilds their list. (The same is already true today for PUBLIC planned games people joined themselves.)
  - *Also:* stats reads are open to anonymous callers and accept `userIds` (`P:basketball_stats.yaml:9-14`; `G:statistics.graphqls:3-6`), so anyone can also rebuild a hidden-history person's games from their stats rows, without walking game ids.
  - *Cost:* none in code. The copy must change to "Anyone can view · Not listed in Discover" (§11), and D19 is honoured in lists only, not against scraping by id or by stats.
- **Option B: a logged PUBLIC game is open to someone who is not on it only through three paths.** (Members, meaning the owner, editors and players, read it as today through the derived-role rule, which has no visibility condition, `P:game.yaml:37-48`. PRIVATE logged games are unchanged.)
  1. **The following feed**, for a follower shown the game because a followed player is on it and that player's history is visible to them (D-L10 (b), and Q1).
  2. **A player's profile list**, `games(userId: X)` by a signed-in viewer, when X's list is visible to that viewer (D-L10 (a)). Anonymous callers never get logged games in lists (D-L4).
  3. **`game(id, token)` with a valid token.**

  Every other read of a logged PUBLIC game by a non-member is refused as not found: `game(id)` without a token or with a wrong one (the same answer as a PRIVATE game or a missing id), stats and media reads by game or user id, and nested `Game` fields reached through anything else.
  - *Data model:* `game.share_token TEXT`, 128 bits from `SecureRandom`, base64url without padding (22 characters), generated in `logGame` before the `saveAndFlush`; CHECK `origin = 'PLANNED' OR share_token IS NOT NULL`; format CHECK `share_token ~ '^[A-Za-z0-9_-]{22}$'`; a partial unique index `WHERE share_token IS NOT NULL` as collision insurance. Recorded *planned* games get no token (they stay listed). `Game` is `@DynamicUpdate` (`J:core/domain/Game.java:37`), so a stale save cannot write an old token back; rotation is one `UPDATE … SET share_token` under the game lock (no rotation UI in v1).
  - *Read authorization:* `P:game.yaml`'s user and anonymous read rules gain `&& (request.resource.attr.game_origin != "LOGGED" || request.resource.attr.link_access == true)`. `link_access` is a resource attribute only the server sets, and only in the three paths: path 3 sets it after a constant-time compare of the token; paths 1 and 2 set it for the rows their own SQL selected.
  - *The two-step `games` query (adversary N2):* the second step, `getGames(Set<Long> ids, …)` under the Cerbos read plan (`GameController.java:157-162`), would drop the logged rows the first step found. For a person-scoped call that passed D-L10 (a), the controller passes a flag that maps `link_access` to SQL `TRUE` in that plan; every other plan maps it to `FALSE` and maps `game_origin` to `g.origin`. Stats and media reads join the game plan through `GameVisibilityAttributeMaps` with `FALSE`, so a logged game's rows drop out of stats-by-user lists for non-members.
  - *The feed:* it runs no Cerbos plan (raw SQL, then `findAllById`, `FollowingActivityFeedServiceImpl.java:135-150`); its SQL already decides (participation, PRIVATE check, blocks, history), so nothing in it changes.
  - *How the token reaches a viewer, and no one else:* the resolvers that authorized a game by their own rule (`followingActivityFeed`, person-scoped `games`, `game(id, token)`) mark the `GameGraphQLDto`s they return as link-authorized. `Game.shareToken` resolves to the token for members and for marked DTOs, and to null otherwise; a mark does not travel to any other fetch. `viewerCan` stays all-false for a non-member (correct on a recorded game). The client game page opened with a token passes it to the stats queries it makes, which gain an optional `shareTokens` input matched per game.
  - *Client:* the game route accepts the token (`/game/[id]?t=…`), "Copy Link" builds it, every list and feed link to a logged game carries it, and the stats queries forward it.
  - *What B protects against:* finding logged games by trying ids, signed in or not; rebuilding anyone's logged games from stats rows; anonymous discovery of logged games anywhere.
  - *What B does not protect against:* the token is per game, not per viewer, so anyone shown the game through a co-player's visible profile list or a feed can open it and re-share the link. A player whose history is hidden is still visible, on every game they share, to anyone who can see a co-player's list. Because user ids are sequential, a signed-in user can walk `games(userId: 1..N)` and collect the tokens of every logged game of every player whose list is visible to them. A hidden-history player is fully protected only on games where every account co-player hides their list too.
  - *Size:* backend M–L (one policy condition, the `link_access` attribute in three single reads and two plan mappings, the token column and CHECKs, `game(id, token)`, the DTO mark and the `shareToken` resolver, `shareTokens` on the ten stats queries, tests across about six read paths); client M. It lands inside B2a-1.
  - *Cost:* one more condition on every read path of a game, and a shared link works like an invitation to view.
- **Recommendation: B, with the limits above stated to the owner.** It is the only option under which "Anyone with the link" is close to true: nobody finds a logged game by guessing, and stats stop leaking hidden histories. It does not make a tagged person's games private from people who can see a co-player's list; only the history settings of everyone on the game do that. Cost of B: one M–L addition to B2a-1. Cost of A: renamed copy, and hidden histories can be rebuilt by anyone from ids or stats.

---

## 4. Data model (V1 edits; dev DB reset)

The repository rule is V1 edits (F28). Each PR adds only its part (noted per block).

```sql
-- game: new columns inside CREATE TABLE game (V1:102-119)  [B2a-1]
    origin                TEXT        NOT NULL DEFAULT 'PLANNED',
    start_day             DATE,
    result_recorded_at    TIMESTAMPTZ,
    result_recorded_by_id BIGINT,
    record_request_id     UUID,
    score_recorded        BOOLEAN     NOT NULL DEFAULT TRUE,
    CONSTRAINT game_origin_chk CHECK (origin IN ('PLANNED', 'LOGGED')),
    -- recorded_by may later be nulled by user deletion; the other two never are.
    CONSTRAINT game_recording_atomic CHECK (
        (result_recorded_at IS NULL AND record_request_id IS NULL AND result_recorded_by_id IS NULL)
     OR (result_recorded_at IS NOT NULL AND record_request_id IS NOT NULL)),
    CONSTRAINT game_logged_is_recorded   CHECK (origin = 'PLANNED' OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_start_day_recorded   CHECK (start_day IS NULL OR result_recorded_at IS NOT NULL),
    CONSTRAINT game_recorded_is_complete CHECK (result_recorded_at IS NULL OR game_status = 'COMPLETE'),
    CONSTRAINT game_recorded_self_report CHECK (result_recorded_at IS NULL OR stat_entry_mode = 'SELF_REPORT'),
    CONSTRAINT game_unscored_is_recorded CHECK (score_recorded OR result_recorded_at IS NOT NULL),
    -- start_date is the start of start_day in some zone between UTC-12 and UTC+14
    CONSTRAINT game_start_day_matches_date CHECK (start_day IS NULL OR start_date BETWEEN
          (start_day::timestamp AT TIME ZONE 'UTC') - interval '14 hours'
      AND (start_day::timestamp AT TIME ZONE 'UTC') + interval '12 hours'),
    CONSTRAINT fk_game_result_recorded_by FOREIGN KEY (result_recorded_by_id)
        REFERENCES playground_user (id) ON DELETE SET NULL

-- after the ALTERs that add league_id / group_id / source_series_id (V1:1713-1722)  [B2a-1]
ALTER TABLE game ADD CONSTRAINT game_logged_shape CHECK (origin = 'PLANNED' OR (
    visibility IN ('PUBLIC', 'PRIVATE') AND league_id IS NULL AND group_id IS NULL AND source_series_id IS NULL));

-- Replay lookup and rate-limit count by recorder; the FK index for SET NULL
-- (a strict "=" implies the predicate). Planned games stay out of the index.  [B2a-1]
CREATE UNIQUE INDEX game_record_request_uidx ON game (result_recorded_by_id, record_request_id)
    WHERE result_recorded_by_id IS NOT NULL;

-- Option B of D-L13 only  [B2a-1]
--  share_token TEXT,
--  CONSTRAINT game_logged_has_token CHECK (origin = 'PLANNED' OR share_token IS NOT NULL),
--  CONSTRAINT game_share_token_format CHECK (share_token IS NULL OR share_token ~ '^[A-Za-z0-9_-]{22}$')
--  CREATE UNIQUE INDEX game_share_token_uidx ON game (share_token) WHERE share_token IS NOT NULL;

-- guest_participant (V1:69-80)  [B2a-1; the index swap in B2b]
    source TEXT NOT NULL DEFAULT 'ORGANIZER',
    CONSTRAINT guest_participant_source_chk CHECK (source IN ('ORGANIZER', 'RSVP')),
    CONSTRAINT guest_participant_display_name_len CHECK (char_length(display_name) BETWEEN 1 AND 100)
-- replaces guest_participant_added_by_idx: serves the FK, the suggestion order and its keyset
CREATE INDEX guest_participant_owner_name_idx ON guest_participant (added_by_user_id, source, lower(display_name), id);

-- individual_participant (V1:399-417): a singles side left by its player  [B2a-2]
    vacated_at TIMESTAMPTZ,
-- replaces individual_participant_user_xor_guest
    CONSTRAINT individual_participant_identity CHECK (
        (user_id IS NOT NULL AND guest_participant_id IS NULL AND vacated_at IS NULL)
     OR (user_id IS NULL AND guest_participant_id IS NOT NULL AND vacated_at IS NULL)
     OR (user_id IS NULL AND guest_participant_id IS NULL AND vacated_at IS NOT NULL))

-- Who tagged whom on a recorded game; deleted when the account leaves.  [B2a-2]
CREATE TABLE game_tag (
    game_id            BIGINT NOT NULL REFERENCES game (id) ON DELETE CASCADE,
    user_id            BIGINT NOT NULL REFERENCES playground_user (id) ON DELETE CASCADE,
    tagged_by_id       BIGINT REFERENCES playground_user (id) ON DELETE SET NULL,
    dismissed_at       TIMESTAMPTZ,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    PRIMARY KEY (game_id, user_id),
    CONSTRAINT game_tag_not_self CHECK (tagged_by_id IS NULL OR tagged_by_id <> user_id)
);
CREATE INDEX game_tag_user_idx ON game_tag (user_id);
CREATE INDEX game_tag_tagged_by_idx ON game_tag (tagged_by_id) WHERE tagged_by_id IS NOT NULL;

-- Accounts that took themselves off a recorded game; others may not add them back.  [B2a-2]
CREATE TABLE game_self_removal (
    game_id            BIGINT NOT NULL REFERENCES game (id) ON DELETE CASCADE,
    user_id            BIGINT NOT NULL REFERENCES playground_user (id) ON DELETE CASCADE,
    created_by         BIGINT,
    last_modified_by   BIGINT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,
    PRIMARY KEY (game_id, user_id)
);
CREATE INDEX game_self_removal_user_idx ON game_self_removal (user_id);

-- Following feed order  [B4]
CREATE INDEX game_feed_order_idx ON game ((COALESCE(result_recorded_at, start_date)) DESC, id DESC);
```

`game_invitation.status` gains the value `WITHDRAWN` (B3); the column is `TEXT` with no CHECK (`V1:152`), so no DDL. `accepted` stays a conditional update (§6), so no version column.

| Query | Served by |
|---|---|
| Replay `WHERE result_recorded_by_id = :me AND record_request_id = :id`; rate limit `… AND origin = 'LOGGED' AND result_recorded_at > :hourAgo` | `game_record_request_uidx` |
| Discover exclusion `g.origin = 'PLANNED'` | none (unselective filter on the existing plan) |
| `awaitingResult` (D-L8) | `game_status_start_date_idx` (`V1:121`) |
| Feed participation probes (B1) | `team_instance_game_name_id_idx` (`V1:372`), `team_instance_members` PK (`V1:379`), `individual_participant_game_id_idx` (`V1:419`), `follow_follower_following_ux` (`V1:293`), `user_preferences_user_uq` (`V1:344`) |
| Feed order and row-comparison keyset (B4) | `game_feed_order_idx` |
| Block exclusions (feed, clause 10) | `game_member_game_user_uq` (`V1:137`); participant probes as above |
| Guest suggestions and keyset `WHERE added_by_user_id = :me AND source = 'ORGANIZER' AND (lower(display_name), id) > (:name, :id)` | `guest_participant_owner_name_idx` (equality on the first two columns, order and keyset on the rest); `starts_with` is a filter within those rows |
| Guest `gameCount`, one grouped query per page: `SELECT guest_id, count(DISTINCT game_id) FROM (SELECT tig.guest_participant_id AS guest_id, ti.game_id FROM team_instance_guests tig JOIN team_instance ti ON ti.id = tig.team_instance_id WHERE tig.guest_participant_id IN (:ids) UNION ALL SELECT ip.guest_participant_id, ip.game_id FROM individual_participant ip WHERE ip.guest_participant_id IN (:ids)) x GROUP BY guest_id` | `team_instance_guests_guest_id_idx` (`V1:397`), `individual_participant_guest_id_idx` (`V1:428-429`) |
| Admission: block (one query per batch), duplicates and self-removal (one per batch, `… WHERE game_id = :g AND user_id IN (:ids)`) | `user_block_*` (`V1:325-326`); `TeamInstanceRepository.findUserIdsInGame`; `game_self_removal` PK |
| Stats delete on removal, one `@Modifying` JPQL delete per table | each stats table's `(user_id, game_id)` unique constraint, e.g. `V1:205` |
| Pending-invitation count and withdrawal `WHERE game_id = ? AND status = 'PENDING'` | `game_invitation_game_status_idx` (`V1:165`) |

**JPA.** `Game` gains `origin` initialised to `GameOrigin.PLANNED` in the field (Hibernate inserts every column, so the DB default never applies to entity inserts, as with `statEntryMode`, `Game.java:76-79`), `startDay`, `resultRecordedAt`, `resultRecordedById` (plain `Long`), `recordRequestId` (`UUID`), `scoreRecorded = true`, and a derived `isRecorded()`. `IndividualParticipant` gains `vacatedAt`; `GuestParticipant` gains `source`, initialised to `ORGANIZER`. `GameTag` and `GameSelfRemoval` extend `AbstractAuditingEntity` with an `@EmbeddedId (gameId, userId)` of plain fields; derived names are `findById_GameIdAndId_UserId`-style (F28). They are the codebase's first `@EmbeddedId` entities, and with an assigned id Spring Data's `save` would `merge` (a SELECT, then a silent UPDATE on a repeated key). Both implement `Persistable` with an `isNew` flag set on construction (DB-N7), so inserts are plain inserts and a repeated key fails on the primary key; a `game_tag` repeat therefore never overwrites `tagged_by_id`.

---

## 5. GraphQL schema

New mutations return payload unions; authorization failures use `InsufficientGameRoleError` (`G:errors.graphqls:5-13, 148-151`). Length and shape rules are `@Size` on DTOs (top-level BAD_REQUEST); rules needing the server's state or clock are `InvalidInputError` with a `field` path such as `sides[1].players[0]` and a `code`.

```graphql
# ---------- shared inputs (B2a-1) ----------
"""When a game was played. Read in timeZone."""
input GameStartInput {
  """The calendar day it was played, in timeZone. Today back to 2 years ago."""
  date: Date!
  """The exact start, when known. Must fall on date in timeZone and be in the past. Omit for a date-only game."""
  at: DateTime
  """IANA time zone of the person entering the date, e.g. "America/Chicago"."""
  timeZone: String!
}

"""One person on a side. Exactly one field."""
input GamePlayerInput @oneOf {
  """An account. May be the caller."""
  userId: ID
  """One of the caller's guests (CurrentUser.guests). Added in B2b."""
  guestId: ID
  """A new guest owned by the caller. 1 to 50 characters after trimming."""
  newGuestName: String
}

"""Sport and format of a logged game: the same options as createGame's metadata."""
input LogGameSportInput @oneOf {
  baseball: CreateBaseballGameMetadataInput
  basketball: CreateBasketballGameMetadataInput
  football: CreateFootballGameMetadataInput
  tennis: CreateTennisGameMetadataInput
  pickleball: CreatePickleballGameMetadataInput
  volleyball: CreateVolleyballGameMetadataInput
}

input LogGameSideInput {
  """Team formats: optional name, 1 to 50 characters; a side needs a name or at least one player. Omit for singles."""
  name: String
  """Singles: exactly 1. Doubles: 1 or 2 (guests count). Team sports: 0 to 50; guests do not count toward a team-size limit."""
  players: [GamePlayerInput!]!
  """Final score for this side. Give it for both sides or neither ("Skip, no score"). Validated with the sport's usual rules."""
  score: ParticipantMetadataInput
}

input LogGameInput {
  """Client-generated UUID, kept for the life of the form. A retry with the same value returns the game the first call saved."""
  requestId: ID!
  sport: LogGameSportInput!
  start: GameStartInput!
  """Exactly 2."""
  sides: [LogGameSideInput!]!
  """Caption, at most 1000 characters."""
  description: String
  location: LocationInput
  """PUBLIC (anyone with the link) or PRIVATE (only people in this game). PROTECTED returns InvalidInputError VISIBILITY_NOT_ALLOWED."""
  visibility: GameVisibility!
}

type LogGameResponse { game: Game! }

"""These accounts cannot be added. Deliberately gives no reason."""
type PlayerNotAddableError implements Error {
  message: String!
  userIds: [ID!]!
}

"""These accounts removed themselves from this game and cannot be added back."""
type PlayerLeftGameError implements Error {   # B2a-2
  message: String!
  userIds: [ID!]!
}

# ---------- Game additions ----------
enum GameOrigin {
  """Created with createGame (planned; possibly later started or recorded)."""
  PLANNED
  """Created with logGame. Returned by games only when the filter names a person for a signed-in viewer."""
  LOGGED
}

"""That a game's result was entered after the fact, and by whom."""
type GameRecording {
  """Null if that account was deleted."""
  recordedBy: User
  recordedAt: DateTime!
}

extend type Game {
  origin: GameOrigin!                                   # B2a-1
  """
  The calendar day the game was played, when it was recorded without a time; null when the time is known.
  When non-null, display this date as-is in every time zone and never the time part of startDate,
  which then holds the start of this day in the recorder's time zone, for ordering only.
  """
  startDay: Date                                        # B2a-1
  """Null unless the result was recorded after the fact (logGame or recordGameResult)."""
  recording: GameRecording                              # B2a-1
  """False only on a recorded game saved without a score and not scored since. Show "No score recorded" then."""
  scoreRecorded: Boolean!                               # B2a-1
  """Accounts that removed themselves from this recorded game. Empty unless the viewer is the owner or an editor."""
  selfRemovedUsers: [User!]!                            # B2a-2
  """The viewer was added to this recorded game by someone else. Null otherwise."""
  viewerTag: GameTag                                    # B2b
  """SCHEDULED and its start is 3 hours or more in the past."""
  awaitingResult: Boolean!                              # B3
  """Pending invitations. Null unless the viewer may send invitations."""
  pendingInvitationCount: Int                           # B3
  # Option B of D-L13: shareToken: String  (logged games; for building the link)
}
# game(id: ID!): Game  gains, under option B:  token: String

type GameTag {
  """Null if that account was deleted."""
  addedBy: User
  addedAt: DateTime!
  dismissed: Boolean!
}

# IndividualParticipant.participant becomes nullable (B2a-2):
#   """The player, or null for a former player who removed themselves from this recorded singles game (show "Former player")."""
#   participant: IndividualParticipantWho

extend type GameViewerCan {
  """game:update AND SCHEDULED AND the game has no League or Group. Show "Did this game happen?" when also awaitingResult."""
  recordResult: Boolean!                                # B3
}
# On a recorded game: join, invite, finalizeResults, start, end, cancel are false; leave, enterOwnStats (participants),
# enterStats / update / addParticipants (owner, editors), addMedia, moderateMedia are as today.

# ---------- guests (B2b) ----------
type OwnedGuestEdge implements Edge {
  cursor: String!
  node: GuestParticipant!
  """Games this guest is on."""
  gameCount: Int!
}
type OwnedGuestConnection implements Connection {
  edges: [OwnedGuestEdge!]!
  pageInfo: PageInfo!
}
extend type CurrentUser {
  """Guests you added to games, for reuse; RSVP +1s are not included. search matches the start of the name, ignoring case. first: at most 50, default 10."""
  guests(search: String, first: Int, after: String): OwnedGuestConnection!
}
# GuestParticipant.addedBy is documented as the guest's owner.

# ---------- tag note (B2b) ----------
input DismissGameTagInput { gameId: ID! }
type DismissGameTagResponse { game: Game! }

# ---------- edits (B2c) ----------
"""Reuse one of your guests or add a new one. Exactly one field."""
input GuestInput @oneOf { guestId: ID  name: String }
# AddGuestToTeamInstanceInput: displayName: String! (max 100 from B2a-1) is replaced by guest: GuestInput!
input AddGuestParticipantInput { gameId: ID!  guest: GuestInput! }                 # singles
type AddGuestParticipantResponse { participant: IndividualParticipant! }
input RemoveGuestFromTeamInstanceInput { teamInstanceId: ID!  guestId: ID! }      # removes the attachment only
type RemoveGuestFromTeamInstanceResponse { teamInstance: TeamInstance! }
# UpdateGameInput gains:
#   """Mutually exclusive with startDate. On a recorded game the only way to change the start; elsewhere `at` is required."""
#   start: GameStartInput

# ---------- record (B3) ----------
input RecordGameSideInput {
  """Team games: the existing side this entry keeps. Omit to create a side. Existing sides not listed are removed."""
  teamInstanceId: ID
  name: String
  """The side's final roster. Accounts and guests not listed are removed; new ones are added (and told)."""
  players: [GamePlayerInput!]!
  score: ParticipantMetadataInput
}
input RecordGameResultInput {
  gameId: ID!
  requestId: ID!
  start: GameStartInput!
  """Exactly 2, the final state."""
  sides: [RecordGameSideInput!]!
  """Omit to leave unchanged; null clears."""
  description: String
  """Omit to leave unchanged."""
  location: LocationInput
}
type RecordGameResultResponse {
  game: Game!
  withdrawnInvitationCount: Int!
}
# GameInvitationStatus gains:
#   """Withdrawn because the game's result was recorded or the game was cancelled. Returned by Game.viewerInvitation while you can still open the game."""
#   WITHDRAWN

# ---------- filters ----------
# GameFilterInput gains (B3):
#   """false: exclude SCHEDULED games 3 hours or more past their start. true: only those. Omit for both."""
#   awaitingResult: Boolean
# GameFilterInput doc gains (B2a-1): "Games with origin LOGGED are returned only to a signed-in viewer, and only when
#   userId, myGames, organizedByMe or invitedToMe is applied."

# ---------- privacy (B1) ----------
# User gains:
#   """Whether you may see this user's game list (their profile visibility and Show game history). Always true for yourself."""
#   gameHistoryVisible: Boolean!

# ---------- notifications (user.graphqls) ----------
"""Someone added you to a game that has already been played."""
type AddedToGameNotification implements Notification & Node {          # B2a-2
  id: ID!  isRead: Boolean!  createdDate: DateTime!
  """Null if deleted or no longer visible to you."""
  game: Game
  addedBy: User
}
"""Someone recorded the result of a planned game you are on."""
type GameResultRecordedNotification implements Notification & Node {   # B3
  id: ID!  isRead: Boolean!  createdDate: DateTime!
  game: Game
  recordedBy: User
}

# ---------- mutations and result unions ----------
extend type Mutation {
  """Record a game that already happened, in one step. All or nothing: on any error nothing is saved."""
  logGame(input: LogGameInput!): LogGameResult!                                          # B2a-1
  """
  Turn a SCHEDULED standalone game into a recorded one: COMPLETE, joining closed, pending invitations withdrawn,
  visibility kept. Accounts on it before and still on it after are told the result was recorded; newly added
  accounts are told they were added; removed accounts are told nothing. "It didn't happen" is cancelGame.
  """
  recordGameResult(input: RecordGameResultInput!): RecordGameResultResult!               # B3
  dismissGameTag(input: DismissGameTagInput!): DismissGameTagResult!                     # B2b
  addGuestParticipant(input: AddGuestParticipantInput!): AddGuestParticipantResult!      # B2c
  removeGuestFromTeamInstance(input: RemoveGuestFromTeamInstanceInput!): RemoveGuestFromTeamInstanceResult!  # B2c
}

union LogGameResult = LogGameResponse | InvalidInputError | InvalidSportConfigError | UserNotFoundError
  | PlayerNotAddableError | RateLimitedError
union RecordGameResultResult = RecordGameResultResponse | GameNotFoundError | InsufficientGameRoleError
  | InvalidGameStatusTransitionError | InvalidInputError | UserNotFoundError | TeamInstanceNotFoundError
  | PlayerNotAddableError | PlayerLeftGameError
union DismissGameTagResult = DismissGameTagResponse | GameNotFoundError
union AddGuestParticipantResult = AddGuestParticipantResponse | GameNotFoundError | InvalidInputError
  | InvalidParticipantTypeError | GameReadOnlyError
union RemoveGuestFromTeamInstanceResult = RemoveGuestFromTeamInstanceResponse | TeamInstanceNotFoundError
  | InvalidInputError | GameReadOnlyError
# B0 adds PlayerNotAddableError to AddGameParticipant(s)Result, UpdateGameParticipant(s)Result,
# AddUser(s)ToTeamInstanceResult; B2a-2 adds PlayerLeftGameError and InvalidInputError (DUPLICATE_PLAYER) to the same
# unions and to AddGuestToTeamInstanceResult. B2a-1 adds InvalidInputError to UpdateGameResult and
# FinalizeGameResultsResult keeps InvalidGameStatusTransitionError for a recorded game.
```

**`InvalidInputError` codes:** `INVALID_TIME_ZONE`, `DATE_IN_FUTURE`, `DATE_TOO_OLD`, `TIME_IN_FUTURE`, `TIME_NOT_ON_DATE`, `TIME_REQUIRED`, `START_FIELDS_EXCLUSIVE`, `START_NOT_EDITABLE` (B2a-1 to B2c only), `SIDE_SIZE`, `SIDE_EMPTY`, `DUPLICATE_PLAYER`, `GUEST_NOT_FOUND`, `INVALID_SCORE` (wrapping `ParticipantMetadataServiceImpl.java:263-478`), `SCORE_INCOMPLETE`, `VISIBILITY_NOT_ALLOWED`, `STAT_ENTRY_MODE_FIXED`, `DESCRIPTION_TOO_LONG`, `NOT_STANDALONE`, `REQUEST_ID_REUSED`. Shape rules (new guest and team names ≤ 50, the existing guest name ≤ 100, caption ≤ 1000 on the new inputs, `requestId` a UUID, 2 sides, ≤ 50 players) are BAD_REQUEST; the client enforces the same limits next to each field (X5, X13).

**Copy mapping:** `DATE_IN_FUTURE` → "Pick a date that has already happened."; `DATE_TOO_OLD` → "Pick a date within the last 2 years."; `TIME_IN_FUTURE` → "Pick a time that has already passed."; `PlayerNotAddableError` → "You can't add {name} to this game." per id; `DUPLICATE_PLAYER` → "{name} is already in this game."; `PlayerLeftGameError` → "{name} removed themselves from this game." per id; `SIDE_EMPTY` → "Add a player to each side." / "Give each side a name or add a player."

---

## 6. Module placement, services, transactions, events

| Module | New or changed |
|---|---|
| **core** | `GameRecordingService` (+Impl): `logGame`, `recordGameResult`, sharing a package-private `applySides(game, sides, actor)` that builds sides, attaches guests and writes scores through `UserRosterCommands`. `UserRosterCommands` (D-L7, `core.service.impl`). `GameStart` value + validator. `GameTag`, `GameSelfRemoval` entities and repositories. `GameParticipantRemovalHook`. `GameRepository.findWithShareLockByIdInOrderByIdAsc`. Changes: `GameLifecycleServiceImpl` (RECORD_RESULT; `applyCancel` withdraws PENDING invitations as WITHDRAWN; finalize refuses recorded); `GameParticipantServiceImpl` (removal branch on recorded games, singles vacate, standalone game lock, recorded score rule, target binding, `score_recorded`); `GameServiceImpl` (recorded-game guards, viewer id always set, privacy guard); `GameQueryBuilder` (`personScoped`, clause 10, `awaitingResult`); `FollowingActivityFeedServiceImpl` (rewrite, blocks, order, cursor); `GameCapabilityServiceImpl` (`recordResult`, `finalizeResults`, target and `game_recorded` attributes); `GameInvitationServiceImpl` (send locks the game, refuses CANCELLED/FORFEITED, conditional accept, `viewerInvitation` returns WITHDRAWN). Controllers: `GameRecordingController` (new), `GameController`, `GameParticipantController` (add mutations routed through `UserRosterCommands`), `FeedController` (block context). |
| **statistic** | `StatisticParticipantRemovalHook implements GameParticipantRemovalHook`; per-table `@Modifying` deletes; the `FOR SHARE` game lock in `AbstractStatisticService` (statistic may use `core :: repository`, `J:statistic/package-info.java`). |
| **user** | `FollowService.blockedAmong(Collection<Long> users, Collection<Long> others)`; `User.gameHistoryVisible`; the preference read for the privacy guard (core already depends on `user :: service`, `J:core/package-info.java`). |
| **league** | The two RSVP calls to `createGuestParticipant` (`GameFromSeriesServiceImpl.java:181`, `OccurrenceRsvpServiceImpl.java:475`) pass `GuestSource.RSVP` (two one-line changes, B2a-1). Nothing else. |
| **notification** | Two templates, two `CoreEventNotificationListener` handlers, two converter cases (`J:notification/controller/converter/NotificationToNotificationGraphQLDto.java`), two batch mappings. |

**Events** (in `J:core/service/dto/event/`, published inside the transaction, delivered after commit like `GameInvitationNotificationEvent`, `GameInvitationServiceImpl.java:210-213`): `AddedToGameNotificationEvent(gameId, actorId, recipientIds)`, `GameResultRecordedNotificationEvent(gameId, actorId, recipientIds)`. No game subscription event is published by logging or recording.

**`logGame`.** Authorize `game:create` → replay lookup → validate input and start → rate limit → insert `game` (`COMPLETE`, `LOGGED`, `SELF_REPORT`, recording, `score_recorded`) with `saveAndFlush` → OWNER member → metadata → `applySides` (admission, guests, scores, tags) → commit → `ADDED_TO_GAME`. No row locks: the game is new and has no parent.

**`recordGameResult`.** Parent lock (none for standalone) → `findWithLockById` → read check (`GameNotFoundError`) → `game:update` (`InsufficientGameRoleError`) → `NOT_STANDALONE` → replay if the recording has this `requestId` → FSM `RECORD_RESULT` (`InvalidGameStatusTransitionError`) → start, description, location → `SELF_REPORT` → `applySides` as a diff against the current rosters (removed accounts take the removal branch; nobody is told) → `UPDATE game_invitation SET status = 'WITHDRAWN' WHERE game_id = ? AND status = 'PENDING'` (count returned) → commit → `GAME_RESULT_RECORDED` to accounts **on the game before and still on it after**, minus the actor; `ADDED_TO_GAME` to the newly added.

**Invitations (B3, DB-I4).** `sendInvitation(s)` take `findWithLockById` right after `lockParentsOf` instead of `findById`, so a send cannot interleave with a withdrawal (parent → game → invitation, the order record and cancel use). `acceptInvitation` becomes a conditional `@Modifying(clearAutomatically = true)` update `… set status = ACCEPTED, acceptedDate = :now, lastModifiedDate = :now, lastModifiedBy = :actor where id = :id and status = PENDING`; a JPQL bulk update bypasses the auditing listener and the persistence context, so the statement sets the audit columns itself, and the invitation is re-read before it is returned (the instance `findPendingInvitationForInvitee` loaded is stale). Zero rows → `InvalidInvitationStatusException` with the re-read status. `viewerInvitation` returns `PENDING`, `ACCEPTED` and `WITHDRAWN`; since it is a `Game` field it is only ever resolved on a game the viewer can open (ruling 5). Sends are refused on `CANCELLED` and `FORFEITED` too.

**"It didn't happen" (E11, D15)** is `cancelGame`; `applyCancel` withdraws pending invitations (`WITHDRAWN`) for every cancelled game, including the archive path. Casual cancels already notify nobody (F5).

**Recorded-game guards on existing mutations** (B2a-1, ruling 1 and adversary M10):

| Existing mutation | On a recorded game |
|---|---|
| `updateGame` `startDate` | `START_NOT_EDITABLE` until B2c adds `start` |
| `updateGame` `visibility = PROTECTED` on a LOGGED game | `VISIBILITY_NOT_ALLOWED` |
| `updateGame` `statEntryMode` (any change) | `STAT_ENTRY_MODE_FIXED` |
| `updateGame` `description` > 1000 | `DESCRIPTION_TOO_LONG` |
| `finalizeGameResults` | `InvalidGameStatusTransitionError` (`viewerCan.finalizeResults` false) |
| `updateGameParticipant(s)` score by a non-manager | refused (D-L5) |
| `addGuestToTeamInstance` | `@Size(max = 100)`; guests marked `ORGANIZER` |
| every user-initiated add | through `UserRosterCommands` (B2a-1: block; B2a-2: duplicate, self-removed, tag and notify) |
| self-joins (`addUserToTeamInstance` self, `addGameParticipant` self) | refused by Cerbos (`game_recorded`) |
| `startGame`, `endGame`, `cancelGame`, `send*Invitation` | already refused by the FSM or `COMPLETE` |

Until B2a-2, `logGame` refuses any `userId` other than the caller (`InvalidInputError` code `ACCOUNTS_NOT_SUPPORTED`), and so do the user-initiated add paths on recorded games: no account holder can reach a logged game before its protections exist (ruling 1).

**Logging.** `log.info("Game {} logged", id)`, `"Game {} result recorded"`, counts only; never guest names, captions, request ids, share tokens, URLs or header values.

---

## 7. Authorization

### 7.1 Who may do what

| Action | Who | Mechanism | Change |
|---|---|---|---|
| `logGame` | any signed-in user | `game:create` (`P:game.yaml:9-14`) | none |
| `recordGameResult` | owner, editor; standalone only | `game:update` + `NOT_STANDALONE`, FSM | service |
| It didn't happen | owner, editor | `cancelGame` (`P:game.yaml:64-72`) | invitations withdrawn |
| Read a logged game | PUBLIC: anyone, signed out too (option B: non-members need the token). PRIVATE: owner, editor, participants | `P:game.yaml:16-48` | none (option A) or one condition (option B) |
| Join a recorded game | nobody | self-join rules gain `game_recorded == false` | **Cerbos** (B2a-1) |
| Self-join any game | only oneself | self-join rules gain the target check | **Cerbos** (B0) |
| Add another account, user-initiated (any game) | owner, editor, admins as today, not across a block with the caller | `UserRosterCommands` | service (B0) |
| Add another account, system paths (league scheduler, group materialization, RSVP promotion) | as today, no block check | they call `GameParticipantService` directly | none |
| Add a self-removed account back (recorded) | nobody but themselves if a manager | `UserRosterCommands` | service (B2a-2) |
| Remove oneself | the account, in every state of a recorded game | existing self rules (never FINALIZED) | team rule gains the target check (B0) |
| Remove someone else | owner, editor, admins | unchanged | none |
| Change the score on a recorded game | owner, editor, group/league admin | `validateStatEntryModeForScoreUpdate` | service |
| Own stats | participant, until FINALIZED (never, on recorded games) | stats policies | none |
| Anyone's stats | owner, editor, admins | stats policies | none |
| Finalize a recorded game | nobody | service + `viewerCan` + CHECK | service |
| Change `statEntryMode` on a recorded game | nobody | service + CHECK | service |
| Add/remove media | as today, matches M9 (F17) | `P:game_media.yaml` | none |
| Attach a guest | the guest's owner (`ORGANIZER` guests), on a game they may `update` | `game:update` + owner/source check | service |
| List guests | the owner | `me` | new field |
| Dismiss the tag note | the tagged account | row for `(game, principal)` | new |
| See `selfRemovedUsers`, `pendingInvitationCount` | owner, editors | from the game's capabilities | new fields |
| See a user's game list | the user; others if profile visible and history shown | B1 guard | service |

### 7.2 Cerbos diffs

`P:team_instance.yaml` (attributes `target_user_id` and `game_recorded` added to `teamInstanceContext`, `J:common/security/ResourceAttributeEnrichers.java:236`; the capability service passes the viewer as target for `join` and `leave`, `GameCapabilityServiceImpl.java:227-266`; batch adds and removes check each target):
```yaml
    # Any user can self-join PUBLIC games when not finalized and not recorded
    - actions: [add_user]
      effect: EFFECT_ALLOW
      roles: [user]
      condition:
        match:
          all:
            of:
              - expr: request.resource.attr.game_status != "FINALIZED"
              - expr: request.resource.attr.game_visibility == "PUBLIC"
              - expr: request.resource.attr.target_user_id == request.principal.id     # B0
              - expr: request.resource.attr.game_recorded == false                      # B2a-1
    # Accepted invitees (:58-69): the same two expressions added
    # Team members can self-remove when not finalized (:78-89)
              - expr: request.principal.id in request.resource.attr.team_member_ids
              - expr: request.resource.attr.target_user_id == request.principal.id     # B0
```
`P:individual_participant.yaml` `create` self-join rules (`:34-57`) gain `participant_user_id == request.principal.id` (B0) and `game_recorded == false` (B2a-1); `individualParticipantContext` (`ResourceAttributeEnrichers.java:196`) gains `game_recorded`. A missing attribute fails closed. B0's regression tests cover the system callers (F10), which act as owner, admin or system, never through the self rules. Option B adds the read condition in D-L13 to `P:game.yaml`. No other policy changes.

---

## 8. Client-visible fields, by requirement

| Requirement | Server gives |
|---|---|
| S1, S8, D17, §10.1 | `gameStatus = COMPLETE`, `recording`, `startDay`, `origin` |
| L4, §14 "no score" | `scoreRecorded`, `viewerCan.update` |
| S5 | `viewerCan.join = false`, `viewerCan.invite = false` |
| T2, T3, T4 | `viewerTag`, `viewerCan.leave`; singles former player = `participant: null` |
| C1–C3, P14 | `viewerCan.update`, `addParticipants`; `selfRemovedUsers` |
| E6, E7, A4, G3 | `awaitingResult`, `viewerCan.recordResult`, filter `awaitingResult` |
| E9 | `pendingInvitationCount` before saving, `withdrawnInvitationCount` after; an invitee who can still open the game gets `viewerInvitation.status = WITHDRAWN` (with `recording` set: "This game has already been played."); one who cannot gets the standard not-available page |
| ST1–ST5 | `viewerCan.enterStats`, `enterOwnStats`, `update` (score) |
| M9 | `viewerCan.addMedia`, `moderateMedia` (unchanged) |
| T7 | `User.gameHistoryVisible` |

---

## 9. Testing outline (each PR plan expands it)

- **B0:** a user cannot add another account to a PUBLIC game (team and singles, single and batch); a team member cannot remove a teammate; self-join and leave still work; a blocked account is refused on every user-initiated add made by someone else, with all refused ids listed (an account adding itself is never block-checked, so a self-join across a block still works); **an unauthorized caller who targets a blocked pair gets the same FORBIDDEN as one who targets an unblocked pair** (and, from B2a-2, the same for a self-removed account), and takes no game lock; **with a block in place, the league schedule creation, group materialization and waitlist promotion still succeed** (one test each).
- **B1:** `games(userId)` empty for a hidden or private profile, own list unaffected; feed omits a followed account with history off (if Q1 yes); feed omits games owned by a blocked or blocking account, viewer on it or not; clause 10: a game the viewer plays in, owned by someone the viewer blocked or who blocked the viewer, still appears in My Games and the viewer's profile list; `games(userId)` and `gameHistoryVisible` for a user with no preferences row list normally; the EXPLAIN (d) plans attached.
- **B2a-1:** log team and singles games with the logger, new guests, score and no score (`scoreRecorded` false, set-based sports included, and still false after the sides are built); a score update flips it true on a recorded game and never writes `game` on a league or group game; a one-sided score is `SCORE_INCOMPLETE`; logged and team guests are stored `ORGANIZER`, RSVP +1s `RSVP`; date-only and timed starts across zones (UTC+14, UTC−12, a DST-gap day); replay with the same `requestId` returns the same game, including on the 20th game of the hour; a concurrent duplicate returns the first game; another constraint violation is not swallowed; **Discover exclusion: anonymous `games(myGames: true)`, anonymous `games(userId: X)`, authenticated `myGames: false` and authenticated unfiltered queries never return a logged game; authenticated `userId`, `myGames`, `organizedByMe` do**; no `GAME_STARTED`; finalize refused; every recorded-game guard in §6 returns its typed error; a 51–100 character RSVP +1 still materializes; a non-caller `userId` is refused with `ACCOUNTS_NOT_SUPPORTED`; the new CHECKs reject hand-built bad rows.
- **B2a-2:** tagged accounts are notified exactly once, the logger never; a tagged player can leave in COMPLETE, own stats can be saved, cannot join (other user), cannot be re-added (`PlayerLeftGameError`, all ids), a manager can re-add themselves; stats rows gone after self and manager removal; **a stats save racing a removal ends with no stats for the removed player** (two-transaction test); singles self-removal leaves the side and score with `participant: null`, doubles/team removal keeps the side; a manager re-adding themselves to a singles game with a vacated side gets `SIDE_SIZE`; a repeated `game_tag` insert fails on the key instead of updating; removal paths on standalone games lock the game before the team or participant row; the same guest id on both sides refused; singles score refused for a non-manager on a recorded game; group/league roster paths take no game lock (lock-order regression around `deleteGame` and RSVP withdraw).
- **B2b:** suggestions exclude RSVP guests, count games, page by name; reuse by another owner's id is `GUEST_NOT_FOUND`; note shown, dismissed, gone after removal.
- **B2c:** `start` on recorded games, past-only; guest add/remove on teams and singles under the game lock; removing a guest keeps the guest row; `addGuestParticipant` on a singles game with two rows (one vacated) is `SIDE_SIZE`, and its guests are `ORGANIZER`.
- **B3:** `awaitingResult` at 2h59 and 3h01 with one cutoff for field and filter; record a planned game (status, intersection notifications, removed accounts not told, invitations WITHDRAWN, visibility kept, still in Discover under COMPLETE); record with "Skip, no score" gives `scoreRecorded` false, a one-sided score `SCORE_INCOMPLETE`; an accepted invitation carries the accept time in `lastModifiedDate`; a withdrawn invitee on a PUBLIC game sees WITHDRAWN, on a PRIVATE game gets not-found; a send racing a record or cancel never leaves a PENDING row; an accept racing a withdrawal fails; sends refused on CANCELLED/FORFEITED.
- **B4:** a game logged today for last week tops the feed; cursors stable when a game is recorded between pages; the EXPLAIN plans (a)–(c).
- **Option B of D-L13 (in B2a-1, if chosen):** a non-member gets not-found from `game(id)` without or with a wrong token, the game with a valid one, the game and its token from a visible profile list and from the feed, no token from any other path, no logged-game stats rows from stats-by-user; anonymous gets no logged game in any list.

---

## 10. Pull requests

Each is independently mergeable and leaves `main` working. Client PRs follow their backend PR after it is merged and pulled. Sizes: S < 400, M 400–1000, L 1000–2000 changed lines including tests.

| PR | Contains | Depends on | Size | Client follow-up |
|---|---|---|---|---|
| **B0** Roster writes: self-join binds to the caller; user-initiated adds refuse blocked accounts | Cerbos target checks (§7.2) and their attributes; `UserRosterCommands` with steps 2, 4 and 7 (authorize first on the scalar `GameAuthRow`, block against the caller, write; the standalone lock moved to B2a-2), add mutations routed through it; `blockedAmong`; `PlayerNotAddableError { userIds }` in the participant unions; size limits on the add inputs; system-path regression tests | — | S–M | **W0:** schema sync; trim the add-team form's name (no existing flow can receive the new error; the per-name copy lands with W2a) |
| **B1** Lists privacy and blocking | `games(userId)` guard; `User.gameHistoryVisible`; feed rewrite (game-driven, no DISTINCT) with `show_game_history` (Q1) and the owner-block exclusion; clause 10 participant exception; `FeedController` block context; null-safe preferences read; EXPLAIN (d) attached, using a viewer with a non-empty block set and a few hundred follows, showing the participation test as a semi-join or hashed SubPlan, not a per-row subquery over users (DB-N6) | — (W1a merged first) | M | **W1a, before B1:** profile list fetched with auth. **W1b, after:** sync; "game history hidden" empty state |
| **B2a-1** Log a game you played: the logger and guests | V1 `game` columns, CHECKs, `game_record_request_uidx`, guest `source` (explicit parameter, the two RSVP callers pass `RSVP`) and length CHECK; `GameOrigin`, `GameStartInput`, `logGame` (caller and new guests only; `ACCOUNTS_NOT_SUPPORTED` otherwise), `score_recorded` (false from `logGame`, true on a score update only, singles score paths lock standalone games first, D-L12), Discover exclusion (`personScoped`), `game_recorded` in self-join rules, finalize refused, recorded score rule, every recorded-game guard in §6, `UpdateGameResult` gains `InvalidInputError`, feed block clause on `result_recorded_by_id`, rate limit and replay; **option B of D-L13 if chosen** | B0, B1; **the D-L13 decision** | L (+M–L with option B) | none required (W2a waits for B2a-2) |
| **B2a-2** Account holders on logged games, with every protection | V1 `game_tag`, `game_self_removal`, `individual_participant.vacated_at` + identity CHECK; `UserRosterCommands` steps 5, 6 and 8 (duplicates incl. guests, the singles third-side refusal, self-removal refusal, tags, `ADDED_TO_GAME`), after authorization; removal branch with the game locked before any team or participant load (DB-N5), statistic hook, `FOR SHARE` stats lock and lock-order note; `GameTag`/`GameSelfRemoval` as `Persistable` inserts; singles vacate (`participant` nullable); `selfRemovedUsers`; `PlayerLeftGameError`; `AddedToGameNotification`; `logGame` accepts other accounts | B2a-1 | L | **W2a:** create-page choice (E1–E5); log flow (§4–§6) with "Skip, no score"; "Played … · Recorded by"; "No score recorded" / Add Score; date-only rendering at every site that reads `startDate` (`game-card.tsx`, `game-detail-hero.tsx`, `game/[id]/page.tsx` including its metadata, `game-detail-actions.tsx`, `update-game-form.tsx`, the feed in `page.tsx` and `feed/actions.ts`, `user/[username]/page.tsx`, `games/page.tsx`); singles guests and "Former player" (`individual-participant-list.tsx:45-51` filters guests out today); notification rendering; Remove Me confirm (T3) and toast; organizer removal confirm when stats exist (C3); P14 label in search |
| **B2b** Guest reuse and the "added you" note | `me.guests` (query, index swap to `(added_by_user_id, source, lower(display_name), id)`), `guestId` in `GamePlayerInput`; `viewerTag`, `dismissGameTag` | B2a-2 | M | **W2b:** guest suggestions ("Guest · {n} games", P9 hint), the note with Remove Me and dismiss |
| **B2c** Edit a logged game | `UpdateGameInput.start` (lifting `START_NOT_EDITABLE`); `GuestInput` on `addGuestToTeamInstance`, `addGuestParticipant` (singles), `removeGuestFromTeamInstance`, all under the standalone game lock with the duplicate rule and the singles third-side refusal | B2a-2 (B2b for `guestId`) | M | **W2c:** edit form for logged games (C1–C4, C2 copy) |
| **B3** Did this game happen? | `awaitingResult` field and filter (one cutoff); `recordGameResult` (both-or-neither score rule; no score sets `score_recorded` false); `viewerCan.recordResult`; `GAME_RESULT_RECORDED`; `pendingInvitationCount`; `WITHDRAWN`; withdrawal on record and cancel; send locks the game; conditional accept (audit columns in the statement, re-read); sends refused on CANCELLED/FORFEITED | B2a-2, B2b | M–L | **W3:** banner, "Awaiting result" label, Record the Result flow prefilled from the game, It Didn't Happen dialog (`cancelGame`), Discover Upcoming sends `awaitingResult: false`, late-Start dialog (G3), withdrawn-invitation message |
| **B4** Feed places recorded games by when they were recorded | ordering, row-comparison keyset, projection cursor, `game_feed_order_idx`; EXPLAIN (`ANALYZE, BUFFERS`, ≥ 10k games, ≥ 1k users, a realistic follow graph): (a) first page, dense viewer, `Limit` over the index scan with buffers proportional to the page; (b) with a cursor, the row comparison as `Index Cond`; (c) sparse viewer, plan and time (seq scan + sort acceptable). If (b) shows the row comparison as `Filter` with the `(expr DESC, id DESC)` index, rebuild it ascending, `((COALESCE(result_recorded_at, start_date)), id)`, which a backward scan serves, and re-run (DB-N6); drop the index only if (a) or (b) still does not use it | B1, B2a-1 | S–M | **W4:** §10.1 date wording; no query change |

**Client-only steps:** build step 1 (Start/End confirmations G1, G2, G5) any time; build step 3 (media panel) needs no backend: limits are enforced at `requestUpload` by purpose (`G:resource.graphqls:94`), `RateLimitedError` exists (`:225`), M9 matches today (F17).

**Build steps as they land:** step 2 is usable after B2a-2 + W2a and complete after B2b/B2c + W2b/W2c; step 4 after B3 + W3; step 5 after B4 + W4. B3 and B4 are independent of each other.

**Smallest end-to-end "I played yesterday" with every protection: B2a-2 + W2a**, on B0, B1 (+ W1a/W1b) and B2a-1. Dev logs the game with friends (notified, not blockable, never re-addable after leaving, stats deleted when they leave, history setting honoured, out of Discover, closed to joining) and guests; guest reuse and the dismissible note follow in B2b.

---

## 11. Requirements amendments

Each item: the sentence as it stands → what it becomes.

1. **§14, row "Game saved, but some people couldn't be added"** → delete the row. Add: "**Someone can't be added** | Nothing is saved. The flow stays open with the message next to each person concerned, and the entries are kept."
2. **§14, row "Score didn't save but the game did"** → delete the row (the game and its score save together or not at all).
3. **§4, Caption row, "with the same length limit"** → "up to 1,000 characters."
4. **X13, "Guest and team names have a stated maximum length"** → "Guest names and team names can be up to 50 characters."
5. **§4, Final score row, Notes** → add: "A score is entered for both sides or skipped for both."
6. **E9, "invitees who open them see 'This game has already been played.'"** → "Invitees whose invitation was withdrawn because the result was recorded see 'This game has already been played.' when they can still open the game; if they can no longer open it, they see the standard 'not available' page."
7. **T4, "After removal: they are off the side"** → "After removal: in a singles game their side and its score stay and show as 'Former player'; in doubles and team games they leave the side, and the side keeps its name and score." **§16 Game page** gains the string "Former player". **C1** gains: "In a singles game, a 'Former player' side can't be given to someone else: to put a player there, remove that side and add them, then enter the score again."
8. **T5, "Removal works however long ago the game was saved, including after results have been finalized"** → "Removal works however long ago the game was saved. A logged game's results are never finalized, so removal is always available."
9. **S6, "anyone with the link can view it, signed in or not, and it appears on its players' profiles subject to their privacy settings"** → "anyone with the link can view it, signed in or not. It appears in its players' profile Game History to signed-in viewers, subject to the players' privacy settings; signed-out visitors don't see logged games in profile lists." **If D-L13 option A is chosen**, the option "Anyone with the link" becomes "Anyone can view" with the explanation "It won't appear in Discover, and no one else can join. Anyone who finds it can see it." (§16 likewise).
10. **T9, "If a tagged player later blocks the logger, they stay on the game unless they remove themselves."** → add: "The game stays in their own game lists. Nobody sees, in their Activity Feed, a game owned or recorded by someone they have blocked or who has blocked them."
11. **P12, "Someone who has blocked the logger, or whom the logger has blocked, can't be added."** → add: "This applies whenever a person adds someone directly, on any game. League schedules and group sign-ups that fill rosters automatically are not affected."
12. **§3.2, "Who sees it: the game's owner and editors."** → "Who sees it: the owner and editors of a game that is not part of a league or group. League and group games show 'Awaiting result' but no banner." **G3** gains: "Only for games that are not part of a league or group."
13. **A2, "The same game appears in profiles' Game History among games of last week."** → add: "A game logged with only a date sorts at the start of that day in the logger's time zone, so next to games from neighbouring time zones it can appear a few hours out of order."
14. **C1, "the visibility (the two log-mode options)"** → "the visibility (the two log-mode options for games created by logging; a planned game whose result was recorded keeps today's three options)."
15. **P6**, add: "Guests brought to group games as RSVP '+1's are not offered."
16. **§14, "Team side with no name and no players"** stays; **§4 order 3** gains: "Team sides may be renamed or left unnamed if they have players."
17. **§17 item 7** → "Blocking is not checked when an organizer adds someone directly. This release adds the check for every game (P12)." **§17 item 12** → "Team scores are already limited to organizers and editors in every stats setting; under 'Self-report' a singles player can still change their own side's score. On logged games only the logger, editors and league or group admins can change the score." **§17 item 14** → "Signed-out visitors can open Public and Protected games by link today; Private games send them to the home page."
18. **D19 and §17.6**, if Q1 is answered yes, add: "With 'Show game history' off, a person's games also stop reaching their followers' Activity Feeds through them."

---

## 12. Risks and open technical questions

- **R1 (found, security).** Self-join and self-remove do not bind the target (F7, F8): today any signed-in user can put any account on a PUBLIC game, and any team member can remove a teammate. B0 goes first.
- **R2. The feed index may not be used** even after the rewrite; B4 ships it only on EXPLAIN evidence (§10).
- **R3. Accepted residual.** A self-join committing just before `recordGameResult` locks the game stays on the recorded game without a notification (they joined themselves). The send and accept races are closed (§6).
- **R4. Tag spam.** Bounded by blocking, the per-side cap and the hourly limit; no report flow in this release.
- **R5. Roster replacement and team creation bypass `maxTeamSize`** *(inferred, F27)*. Logging validates side sizes itself; the existing paths are unchanged.
- **R6. Open question 1 built as "no" without enforcement.** Organizers can already add accounts to planned games server-side (F9); the client never offers it. After B0 such adds are block-checked. Enforcing "no" would be a guard on SCHEDULED standalone games in `UserRosterCommands` (system paths cannot reach it). **If answered yes:** client UI, plus tagging and notifications on SCHEDULED games (one condition).
- **R7. Editors and guests.** Guests belong to whoever adds them; an editor cannot reuse the logger's guests.
- **R8. People who left a planned game before it was recorded** have no self-removal row, so the recorder may add them back.
- **R9 (pre-existing). Stats-by-user queries** list a person's games regardless of "Show statistics" or a private profile (F22); the setting is unapplied today. Out of scope; option B of D-L13 removes logged games from those lists for non-members.
- **R10. Date-only ordering** across zones is approximate (D-L2); the client copy must not promise strict day order.
- **R11. The `games` keyset** uses `start_date` in the chosen direction and `id` always ascending (`GameServiceImpl.java:341-356`), so a descending list is not one index scan; pre-existing, unchanged.
- **R12 (pre-existing). Organizers added without a check.** `addGameEditor` and `transferGameOwnership` (`J:core/service/impl/GameMemberServiceImpl.java:49-130`) make an account an editor or owner of any game, a logged one included, with no block check and no notification. The account is not on a side, so the game is not on their profile, but it is in their My Games (`GameQueryBuilder.java:93-95`). Not in this feature's scope. *Recommendation:* in a later change, make editorship and ownership transfer need the target's acceptance, and run the block check (caller versus the new member) there. Until then the roster block check cannot include the game's owner (D-L7 step 4): a transfer hands anyone a manager seat on a game "owned" by a victim.

### Product questions for the owner

1. **Hidden game history and the Activity Feed.** When "Show game history" is off, should that person's games also stop reaching their followers' feeds through them? *Recommended: yes.* Cost of no: the profile list is hidden but each game still shows up in followers' feeds because that person played.
2. **Self-report and the score.** Should "Self-report" keep the score with organizers on every game, or only on logged games? *Recommended: every game* (it is what §17.12 assumes the setting means). Built for logged games only until answered. Cost of "logged only": singles players in planned Self-report games keep changing their own side's score.
3. **Group games.** Should group admins get "Did this game happen?" and Record the Result in this release? *Recommended: no.* Cost of yes: a result flow for RSVP-rostered, series-made games, which have none today (about a B3-sized PR).
4. **What "Anyone with the link" means (gates B2a-1).** Option A, sequential ids ("not listed"): anyone, signed out too, can walk ids or stats rows and read every public logged game's players, guests, stats and media, which defeats "Show game history" for tagged people. Option B, a token: outsiders reach a logged game only through the feed, a player's visible profile list, or the link. B stops guessing and stats scraping; it does not stop someone shown the game from re-sharing the link, and a player with hidden history stays visible to anyone who can see a co-player's list (D-L13). *Recommended: B.* Cost of B: an M–L addition to B2a-1 and a token in every link. Cost of A: the option must be renamed "Anyone can view", and hidden histories can be rebuilt by anyone.
5. **A singles player who removes themselves.** Keep the side and score as "Former player" (built), or remove the side and its score? *Recommended: keep.* Cost of removing: the logger's record loses the result, and the Remove Me dialog must warn about it in singles.
6. **Blocking and your own lists.** Games you play in stay in your own lists (My Games, your profile) even after you block, or are blocked by, their owner. This changes today's blocking for every game. *Recommended: yes* (T9). Cost of no: a tagged player who blocks the logger can only reach the game through the old notification.

---

## 13. Traceability

| Requirement | Where |
|---|---|
| O1, S6, S7, D10, §17.1, §17.14 | D-L3, D-L4, D-L13 |
| O2, P11, S4, T1, E10, C3 | D-L7 |
| O3, D12, P4–P10, §17.5 | D-L6 |
| O5, D17, S8, §17.9 | D-L1 |
| D7, D16, E6, E7, E12, E13, A4, G3, §17.10 | D-L8 |
| D8, D9, L2, L3, A3, A6, A2 | D-L2 |
| D11, ST1–ST6, §17.12 | D-L5 |
| D13, P13, P14, T3–T6, T9 | D-L7, D-L10 (c) |
| D14, E8–E11, D15 | D-L1, §6 |
| D18, A1, §17.8 | D-L9 |
| D19, T7, §17.6 | D-L10 |
| L4, §14 no score | D-L12 |
| L8, §14 | D-L11 |
| P12, §17.7 | D-L7, R1 |
| §17.2, §17.3, S3 | D-L1, §5 |
| §17.4, T5 | D-L1 |
| §17.11 | client (description exists; the flow sends it) |
| §17.13, M9 | F17 |
| G1, G2, G4, G5, §9, M1–M11 | client-only |

---

## 14. What changed from revision 1

Representation unchanged in kind (COMPLETE + `origin` + recording + `start_day`). Added: `score_recorded`, `individual_participant.vacated_at`, `guest_participant.source`, invitation status `WITHDRAWN`, seven CHECKs, audit columns on the two new tables, a partial `game_record_request_uidx`, the guest index swap. Moved: admission out of the shared service into `UserRosterCommands`; the game lock to standalone games; the feed rewrite and blocking into B1. New: the stats-save `FOR SHARE` lock, invitation send lock and conditional accept, recorded-game guards on existing mutations from the first logging PR, the D-L13 link decision. PRs re-cut: B2a split into B2a-1 (no other account holders) and B2a-2 (account holders with every protection); B1 a hard dependency.

**Revision 3** (re-reviews): `UserRosterCommands` authorizes before any lock or check; `score_recorded` rules made exact and lock-safe; `source` passed explicitly and in the suggestion index; a recorded singles game refuses a third side; removal paths lock the game before loading rows; `Persistable` for the two embedded-id entities; null-safe privacy read; conditional accept keeps the audit columns; option B of D-L13 rewritten with its real mechanism and limits (now M–L); R12 recorded. PR sequence unchanged in order and dependencies.

---

## 15. Review response

Every finding was checked against the code. One was rejected in part (DB-I5's preferred mechanism, overridden by ruling 3); one Minor is recorded as out of scope with its reason (A-m10). Everything else is in the design text above.

### Adversarial review

| Id | Verdict | Where now |
|---|---|---|
| C1 consent-free tagging before protections | Accepted (verified: owner `add_user` `P:team_instance.yaml:38-43`; leave works on COMPLETE; no stats deletion in `GameParticipantServiceImpl.java:936-946`) | §6 "Until B2a-2…"; §10 re-cut, B1 hard dependency; D-L10 |
| M1 block check breaks system paths | Accepted (verified F10) | D-L7 "Where admission lives"; §7.1; §9 B0 |
| M2 guest CHECK vs RSVP 100 | Accepted (verified `OccurrenceRsvpServiceImpl.java:69`) | D-L6 limits and `source`; §4 |
| M3 no-score is 0–0 | Accepted (verified F14) | D-L12; §4; §8 |
| M4 withdrawn invitee cannot see the message | Accepted (verified F12, `P:game.yaml:37-48`) | `WITHDRAWN`, §6 Invitations, §8, §11.6 |
| M5 stats save races removal | Accepted (verified F16) | D-L7 "Stats save versus removal", lock order |
| M6 blocked owner hides your own game | Accepted (verified F19) | D-L10 (c); Q6 |
| M7 blocked user's games in the feed | Accepted (verified F21) | D-L10 (b); B1, B2a-1 |
| M8 Discover bypass by flag | Accepted (verified `GameServiceImpl.java:283-292`, `GameQueryBuilder.java:31-35`) | D-L4; §9 B2a-1 |
| M9 singles self-removal deletes the side | Accepted (verified cascade `V1:779, 844, 909`) | D-L7 by format; §4 `vacated_at`; Q5; §11.7 |
| M10 `updateGame` unsafe on recorded games | Accepted (verified F4) | §6 guards table |
| M11 link enumerable | Accepted | D-L13; Q4 |
| m1 record notification recipients | Accepted | §6 `recordGameResult`; §5 doc |
| m2 send races record | Accepted (verified `GameInvitationServiceImpl.java:92-140`) | §6 Invitations |
| m3 accept overwrite | Accepted | §6 Invitations; R3 narrowed |
| m4 replay after validation | Accepted | D-L11 order; `requestId` doc |
| m5 catch too broad | Accepted | D-L11 |
| m6 one id per error | Accepted | §5 `userIds` |
| m7 P13 for guests | Accepted (verified `V1:387-396`) | D-L6; D-L7 step 2 |
| m8 narrower "manager"; ships before Q2 | Accepted (verified `GameParticipantServiceImpl.java:1048-1058`) | D-L5 (admins included, recorded games only until Q2) |
| m9 `viewerFollowingUsers` ignores history | Accepted | D-L10 (b), conditional on Q1 |
| m10 stats-by-user lists | Not changed: governed by "Show statistics", unapplied today (F22) and outside D19's "Game History"; recorded as pre-existing | D-L10 "Not covered"; R9 |
| m11 B1 before W1 empties own history | Accepted | D-L10 "Order"; W1a before B1 |
| m12 team name stricter than §14 | Accepted | §5 `LogGameSideInput.name`, `SIDE_EMPTY`; §11.16 |
| m13 account deletion cascades guests | Accepted | D-L6 constraint on future deletion |
| m14 cross-zone order, cutoff drift | Accepted | D-L2, D-L8, R10, §11.13 |
| m15 citations; §12 ref; audit columns; render sites | Accepted (individual_participant lines verified `:34-57, 59-77, 87-97`) | F7, F8, F15, §7.2; D-L3; §4 audit columns; §10 W2a |
| m16 recorded ⇒ COMPLETE CHECK | Accepted | §4 `game_recorded_is_complete` |

### Database review

| Id | Verdict | Where now |
|---|---|---|
| DB-I1 feed shape and index | Accepted (verified F21) | D-L10 (b) rewrite in B1; D-L9 row-comparison keyset; §10 EXPLAIN (a)–(d) |
| DB-I2 stats race | Accepted | D-L7 `FOR SHARE` lock; lock order |
| DB-I3 universal game lock deadlocks RSVP | Accepted (verified F26) | D-L7 step 3, standalone only |
| DB-I4 send / accept races | Accepted | §6 Invitations (lock on send, conditional accept) |
| DB-I5 guest CHECK and RSVP guests | Accepted in substance; its preferred fixes (lower RSVP to 50; tell RSVP guests apart by an EXISTS over standalone attachments) not taken: ruling 3 fixes storage at 100, and an explicit `source` column was chosen because a logger's guest whose only game was deleted, or a future claim, must still be told apart without joining games | D-L6; §4 |
| DB-I6 guest on both sides | Accepted | D-L6, D-L7 step 2 under the lock; B2c under the lock |
| DB-M1 idempotency details | Accepted | D-L11 (all five points) |
| DB-M2 `awaitingResult` SQL and one cutoff | Accepted | D-L8 |
| DB-M3 invariant CHECKs, JPA default | Accepted | §4; §4 JPA |
| DB-M4 partial uidx | Accepted (my earlier reason was wrong: a strict `=` implies the predicate) | §4 |
| DB-M5 suggestions query | Accepted | D-L6; §4 table and index |
| DB-M6 cursor from projection | Accepted | D-L9 |
| DB-M7 batched admission, deletes | Accepted | D-L7 steps 4–6; removal hook `@Modifying` deletes |
| DB-M8 guest removal path | Accepted | §5 `removeGuestFromTeamInstance`; B2c |
| Pre-existing: account deletion and guests / set-score FKs | Noted | D-L6 constraint |
| Pre-existing: `games` keyset `id` always ascending | Noted | R11 |
| Pre-existing: date-only order across zones | Noted | D-L2, R10, §11.13 |

### Re-review (2026-11-29)

All verified against the code; none rejected.

| Id | Verdict | Where now |
|---|---|---|
| A-N1 admission before authorization leaks blocks and self-removals, locks any game | Accepted (verified: Cerbos runs inside the delegated methods, `GameParticipantServiceImpl.java:197-206, 330-339, 984-1006`) | D-L7 step order 1–8 (authorize on a scalar row first, lock, then checks); §9 B0 test; §10 B0 |
| A-N2 option B has no feed mechanism, drops rows in the second `games` step, overstates protection | Accepted (verified: feed runs no plan, `FollowingActivityFeedServiceImpl.java:135-150`; second step under the plan, `GameController.java:157-162`) | D-L13 option B rewritten (three paths, `link_access`, DTO mark, `shareTokens` on stats, honest limits, size M–L); Q4; §9 |
| A-N3 organizer singles guests stored as RSVP | Accepted (verified `GameParticipantServiceImpl.java:213-218`) | D-L6 explicit `source`; §6 league row |
| A-N4 third side in singles | Accepted | D-L7 "never gets a third side" (refuse); step 5; §11.7 |
| A-N5 privacy guard throws without a preferences row | Accepted (verified `UserPreferencesService.java:39-44`) | D-L10 (a) null-safe |
| A-N6 `score_recorded` written without the game lock | Accepted (verified `GameParticipantServiceImpl.java:597-603`) | D-L12 |
| A-M3 remainder: `recordGameResult` with no score | Accepted | D-L12; §10 B3; §9 B3 |
| A-m10 addition: anonymous stats rebuild hidden histories under A | Accepted | D-L13 option A; Q4 |
| A §4 note: `addGameEditor` / `transferGameOwnership` | Noted, pre-existing, out of scope | R12 |
| DB-N1 score flag lock order and triggers | Accepted | D-L12 (the three rules, the singles standalone lock, PR per part) |
| DB-N2 `source` inferred from the overload; entity default | Accepted | D-L6; §4 JPA |
| DB-N3 `source` in the suggestion index | Accepted | D-L6; §4 index and table |
| DB-N4 vacated side, third side | Accepted (refuse; no refill column) | D-L7; step 5 |
| DB-N5 removal paths lock before load | Accepted (verified `GameParticipantServiceImpl.java:699-741, 985-995`) | D-L7 removal paragraph; lock-order list |
| DB-N6 EXPLAIN refinements | Accepted | §10 B1 and B4 rows |
| DB-N7 `@EmbeddedId` save merges | Accepted | §4 JPA (`Persistable`); §9 B2a-2 |
| DB note: conditional accept bypasses auditing, stale instance | Accepted | §6 Invitations |
| DB note: option B token generation, format, partial unique | Accepted | D-L13; §4 option B comment |
| First review m15: `individual_participant.yaml` lines | Already corrected in revision 2 (create self `:34-57`, update self `:67-77`, delete self `:87-97`); F15 now cites the self-update rule exactly | F7, F8, F15, §7.2 |
