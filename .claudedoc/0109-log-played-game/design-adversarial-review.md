# 0109 Log a Game You Played — Adversarial Review of design.md

**Reviewed:** `.claudedoc/0109-log-played-game/design.md` (all 652 lines) against `W:.claudedoc/0109-log-played-game/requirements.md`, backend `main` and client `main` as checked out on 2026-11-29.
**Method:** I read every source file the design cites for a fact it builds on, plus the callers it did not cite (group materializer, RSVP service, league scheduler, invitation service, stats save path, metadata entities, client games and profile pages). Line numbers are from the working tree. Design references are `§section` plus `design.md:line`.

**Count:** 1 Critical, 11 Major, 16 Minor.

---

## Critical

### C1. The "smallest end-to-end" B2a + W2a ships tagging without consent before the protections exist

**Design:** §10 table and "Smallest end-to-end" (`design.md:585-586, 595`); D-L7 step list (`:112-118`); D-L10 "Logging does not depend on it in code" (`:152`).

**Scenario.** B0 → B2a → W2a merge. Dev logs a game and tags Priya. Priya gets ADDED_TO_GAME and taps Leave (`removeUserFromTeamInstance`; it works on COMPLETE because the self-remove rule only stops at FINALIZED, `cerbos/policies/team_instance.yaml:79-89`). Then:
1. **She can be put back without being told.** Dev re-adds her with `addUserToTeamInstance`. The owner `add_user` rule allows it (`team_instance.yaml:38-43`), and B0's block step passes. There is no `game_self_removal` row (B2b) and no tag or notification for adds made while editing (admission steps 2–4 are B2b, `design.md:586`). The existing client already offers owners an add-participants action on COMPLETE games: `viewerCan.addParticipants` is `team-instance:create && !terminal` (`GameCapabilityServiceImpl.java:421-423`).
2. **Her stats stay after she leaves.** T4 says "their stats in that game are gone". Without the B2b removal hook, the leave path deletes nothing from the stats tables (`GameParticipantServiceImpl.java:936-946`). The stats stay visible and she can no longer edit them, because saving requires being on the game (`AbstractStatisticService.java:197-206`).
3. **The history setting may not be applied yet.** B1 is only "merge before B2a". Nothing enforces that order, so the profile list may still ignore it (F19).

This is the consent-free tagging the requirements protect against with D13, P14 and T4, live on `main`. It is a privacy bug.

**Fix.** Make W2a depend on B1, B2a and B2b, not B2a alone. Say in §10 that step 2 becomes reachable only after B2b, and in D-L10 that B1 is a hard dependency of W2a. Alternatively, fold B2b's admission steps 2–4, `game_self_removal` and the removal hook into B2a. They only apply to recorded games, which B2a is the first to create. Also see M10, which covers the edit guards B2a is missing.

---

## Major

### M1. B0's block check breaks league scheduling, group materialization and RSVP promotion

**Design:** D-L7 step 1, "Blocking (P12), every game (B0)… runs inside each add path… createTeamInstance(s) with userIds… createIndividualParticipant" (`design.md:112-113`).

**Scenario.** Three existing internal flows call these service methods to add people who are not the caller:
- `LeagueScheduleServiceImpl.java:378-386`: the league scheduler calls `createTeamInstance` with every real user on the league team.
- `GameFromSeriesServiceImpl.java:168-175`: any group member who triggers materialization (`:103`, "Every group member may materialize") calls `createIndividualParticipant` for every YES RSVP.
- `OccurrenceRsvpServiceImpl.java:462-471`: waitlist promotion does the same as the system user. The game's owner there is the materializer.

Suppose one league player has blocked the scheduling admin, or one RSVP'd member has blocked whoever materialized the occurrence, or (through "the account and the game's owner") the owner. Then the step throws `PlayerNotAddableError` and the whole transaction rolls back. The league schedule cannot be created, the occurrence cannot be materialized, and the promotion fails. R6 (`:619`) remembers to exempt the materializers, but only for the hypothetical planned-game guard, not for B0.

**Fix.** Run the block step only in the user-facing direct-add paths: the GraphQL participant mutations and `logGame`/`recordGameResult`. Do not put it in the shared service methods. Alternatively, skip it when the game has a league or group, or when the principal is the system user. Add a regression test for each of the three flows with a block in place.

### M2. A 50-character guest CHECK breaks RSVP "+1" names, which allow 100

**Design:** §4 `guest_participant_display_name_len CHECK (char_length(display_name) BETWEEN 1 AND 50)` (`design.md:193-194`).

**Evidence.** `UpsertOccurrenceRsvpInput.guestName` is documented as "1-100 characters" (`src/main/resources/graphql/group/rsvp.graphqls:100-104`, stored as `TEXT`, `V1:1552`). Materialization and promotion copy that name into `guest_participant` through `createGuestParticipant` (`GameFromSeriesServiceImpl.java:178-182`, `OccurrenceRsvpServiceImpl.java:473-476`). A member whose +1 name is 51–100 characters makes every materialization of that occurrence fail with a CHECK violation. That is an untyped 500, and every other member's game goes with it.

**Fix.** Pick one limit for both and change the other side in the same V1 edit: lower the RSVP limit to 50, or set the CHECK to 100 and keep 50 only as `@Size` on the new log and guest inputs. Also note in D-L6 that RSVP +1 guests now land in the RSVP'ing member's `me.guests` list (their `added_by_user_id`), so the "owner of the guest list entry" redefinition reaches the group flows.

### M3. "Skip, no score" saves 0–0, so L4 and §14 "No score recorded" cannot be shown

**Design:** §8 mapping (`design.md:552-564`) has no row for L4 or §14's "Logged game with no score". §5 `LogGameSideInput.score` says "Omit for 'no score'" (`:281`).

**Evidence.** Team and individual score columns are `INTEGER NOT NULL` (`V1:761, 773, 799`), and the entities default to `0` (`BasketballTeamMetadata.java:34`, `FootballTeamMetadata.java:33`, `BaseballTeamMetadata.java:33`, `BasketballIndividualMetadata.java:34`). `createTeamMetadata` and `createIndividualMetadata` always insert a row (`ParticipantMetadataServiceImpl.java:82-128`).

**Scenario.** Dev skips the score on a basketball log. The page then shows "Final 0–0", which is indistinguishable from a real 0–0, and no "Add Score". The criteria L4 and §14 can be neither met nor tested.

**Fix.** Add a server-side fact. Either make the score nullable for set-less sports, or add `game.score_recorded BOOLEAN NOT NULL DEFAULT TRUE`: false when every side omits `score`, and true on the first score write. Expose it as `Game.scoreRecorded: Boolean!` and add it to §8.

### M4. E9's "This game has already been played" cannot be shown, and on PRIVATE games the invitee is locked out

**Design:** §8 E9 row (`design.md:561`) and §11.7 (`:607`): the client infers the message from `recording != null`.

**Scenario.** Sam records a PRIVATE planned game while Lee's invitation is PENDING. Recording sets it to CANCELLED (`:489`).
1. Lee read the PRIVATE game only as `game_pending_invitee` (`cerbos/policies/game.yaml:37-48`). After withdrawal, `game(id)` refuses him (`GameServiceImpl.java:192-201`), and the client redirects or 404s. He never sees the message.
2. On PUBLIC or PROTECTED games, `viewerInvitation` returns PENDING/ACCEPTED only (`GameInvitationServiceImpl.java:291-309`). The client therefore cannot tell "you were invited and it was withdrawn" from any other viewer of a recorded game. The criterion is untestable.

**Fix.** Add a distinct status `WITHDRAWN`, written by recording and by the cancel path. Return it from `viewerInvitation` and also accept it from the invitation notification's `invitation` field. Then decide explicitly, and flag for the owner, whether a WITHDRAWN invitee keeps read access to a PRIVATE game long enough to see the message. If not, the message has to come from the notification, not the game page.

### M5. The removal hook races a concurrent stats save and leaves stats nobody can edit

**Design:** D-L7 "Removal… in the same transaction… a failed async delete would leave stats that no one can edit" (`design.md:124-125`), and "Locking" (`:131`), which covers roster paths only.

**Evidence.** The stats save path takes only the parent share lock, reads games unlocked through `gameService.getGames`, and checks participation with an unlocked read (`AbstractStatisticService.java:176-206`). It never locks the game row.

**Scenario (READ COMMITTED).** T1: Priya's stats save reads her roster row and passes `areUsersInGame`. T2: Priya's Leave locks the game, deletes her roster row and stats rows, and commits. T1 then inserts her stats row and commits. Her stats are now on the game page, she is no longer on the game, only the owner can delete stats (`basketball_stats.yaml:56-61`), and nobody can save them. The same happens when the owner saves stats for Priya at the moment she leaves. This is the exact state the design says it avoids.

**Fix.** In `convertSaveRequestsToEntities`, take a `FOR SHARE` lock on the game rows (ascending id, after the parent lock) before the participation check. Order: parent → game → stats, which matches the order documented on `GameRepository.findWithLockById` (`GameRepository.java:43-44`). Add a concurrency test.

### M6. A tagged player who blocks the logger can no longer find the game in their own lists

**Design:** D-L10 "A viewer always sees their own games" (`design.md:149`). Requirement T9.

**Evidence.** `games` excludes every game whose OWNER is in the viewer's block set (`GameQueryBuilder.java:117-122`). That set is bidirectional (`BlockedUserContextImpl.java:45-67`).

**Scenario.** Priya is tagged by Dev, then blocks Dev. Dev's game disappears from Priya's My Games and, once W1 fetches with auth, from her own profile list. It still appears on her profile to everyone else, and she still appears on it. T9 says she "stay[s] on the game unless they remove themselves", but she can only reach it through the old notification. The same happens if Dev blocks Priya.

**Fix.** In `GameQueryBuilder`, skip the owner-block exclusion for games the viewer is on (team member or individual participant). Simplest: add `OR <viewer is participant>` to clause 10 when a viewer id is present. State this in D-L10 and test it.

### M7. Consent-free tagging lets a blocked user push games into the blocker's Activity Feed

**Design:** D-L9 and D-L10(b) change the feed's order and privacy (`design.md:142-153`) but add no block filter.

**Evidence.** `FEED_QUERY` has no block filtering at all (`FollowingActivityFeedServiceImpl.java:38-77`).

**Scenario.** Viv has blocked Dev. Dev logs a PUBLIC game and tags Fay, whom Viv follows (Fay did not consent). The game appears in Viv's feed, at the top once B4 places it by recording time, with "Recorded by @dev". Before this feature, Dev could not put Fay on a game without her acting, apart from the R1 hole that B0 closes.

**Fix.** Add the same owner-block exclusion as `GameQueryBuilder` clause 10 to `FEED_QUERY`, using the viewer's `BlockedUserContext`, in B1 (or B2a).

### M8. Discover exclusion can be bypassed with a flag the server then ignores

**Design:** D-L4 "adds `g.origin = 'PLANNED'` unless the filter has userId, myGames, organizedByMe or invitedToMe" (`design.md:92`).

**Evidence.** For anonymous callers the viewer id is never set, and the `myGames`/`organizedByMe`/`invitedToMe` clauses are skipped when it is null (`GameServiceImpl.java:283-292`, `GameQueryBuilder.java:31-35, 62, 78, 84`). `games` is callable signed out (`GameController.java:131-156`).

**Scenario.** If "has" is coded as `getMyGames() != null`, or as TRUE without checking that a viewer exists:
- An anonymous `games(input: {myGames: true})` returns every PUBLIC logged game, sorted and paginated, with no person clause applied.
- An authenticated `myGames: false` does the same.

This is Discover listing logged games, which S7 forbids.

**Fix.** Decide the bypass from the clauses actually added: `userId != null`, or a viewer id is present and the flag is TRUE. Better still, compute one boolean `personScoped` in `GameQueryBuilder` next to the clauses. Test anonymous `myGames: true` and authenticated `myGames: false`.

### M9. Self-removal from a singles logged game deletes the opponent's side and its score

**Design:** D-L7 "Removal…" (`design.md:124`) treats removal as "off the side". §5.1 singles: "Exactly one person".

**Evidence.** In singles the `individual_participant` row is the side. Its score lives in `*_individual_metadata`, which cascades on delete (`V1:779, 844, 909`). `deleteIndividualParticipant` deletes the row (`GameParticipantServiceImpl.java:722-723`).

**Scenario.** Sam logs tennis singles against Lee, 6–4 6–3. Lee taps Remove Me. The game now has one side and one score: "Final" with no opponent. Lee cannot be re-added (D13), and the result is lost. Neither the requirements nor the design acknowledges this.

**Fix.** Pick one and flag it to the owner:
- (a) On a recorded INDIVIDUAL game, self-removal converts the row to a guest row owned by the logger, named generically (for example "Removed player"). This keeps the metadata, the score and the side. Only the stats are deleted.
- (b) Accept losing the side, but have T3's dialog say so for singles.

(a) is a few lines in the removal hook and keeps the logger's record intact.

### M10. B2a leaves logged games editable through the existing `updateGame` with none of the recorded-game rules

**Design:** The guards are scheduled for B2c (`design.md:587`): past-only start, `VISIBILITY_NOT_ALLOWED`, `STAT_ENTRY_MODE_FIXED`. D-L5 relies on SELF_REPORT being fixed (`:96`).

**Evidence.** `updateGame` applies `startDate`, `visibility` and `statEntryMode` unconditionally (`GameServiceImpl.java:429-458`). `viewerCan.update` is true for the owner on COMPLETE games (`GameCapabilityServiceImpl.java:376, 390`).

**Scenario between B2a and B2c.**
- Dev calls `updateGame(startDate: …)` on a date-only logged game. `start_date` moves, but `start_day` keeps the old date. The client shows `startDay`, so the date shown and the sort order now disagree. The date can also be set in the future.
- `statEntryMode: OPEN` lets every tagged player write every other tagged player's stats (`basketball_stats.yaml:27-39`), which breaks D11.
- `visibility: PROTECTED` breaks D10.

**Fix.** Move the three refusals, plus refusing `startDate` on recorded games, into B2a. They are a few lines in `updateGame` plus `InvalidInputError` in `UpdateGameResult`. B2c then only adds the new `start` input and the guest edits.

### M11. The "Anyone with the link" promise and show_game_history are both defeated by anonymous id enumeration, and this was decided on the owner's behalf

**Design:** D-L3 "'Link' is not a secret… Noted in §12, not a blocker" (`design.md:87`); §11.6 (`:606`); D-L10 "Not covered: game pages and their rosters" (`:150`). §12 has no such entry; the only mention is §11.6.

**Scenario.** Game ids are sequential and `game(id)` works signed out for every non-PRIVATE game (`GameController.java:122-129`, `game.yaml:26-33`). A script walks ids and reads every PUBLIC logged game's roster. That rebuilds the game history of every tagged person, including people who turned "Show game history" off (T7, D19) and people who never consented to being on the game (O2). The UI copy "Anyone with the link" reads as a capability link, as in Google Docs. The requirements' O1 does not say the link may be guessable.

**Fix.** Raise it as a fourth owner question in §12, with the trade-off stated. If the owner wants the link to mean a link: add an unguessable `share_token` to logged games, route `/game/[id]` for signed-out and non-member viewers through it, and refuse `game(id)` for PUBLIC LOGGED games when a non-member gives no token. Otherwise change the option copy to "Anyone can view (not listed)", so tagged people are not misled. Either way, fix the §12 reference.

---

## Minor

1. **`recordGameResult` notification recipients are ambiguous** (`design.md:489`). "Accounts on the game before and after" read as a union notifies accounts the recorder just removed, which contradicts "nobody is told" in the same sentence. It may also notify them about a PRIVATE game they can no longer open. **Fix:** state it as the intersection: on the game before and still on it after.
2. **`sendGameInvitation(s)` races `recordGameResult`.** Send reads the game unlocked (`GameInvitationServiceImpl.java:93-97, 121-125`). An invitation inserted after the withdrawal UPDATE and committed later stays PENDING on a recorded game, and its "invited you" notification goes out. **Fix:** lock the game row in both send methods (parent → game). This belongs in B3 next to the CANCELLED/FORFEITED refusal.
3. **R3's accept-overwrites-CANCELLED residual is cheap to close** (`design.md:616`). Make `acceptInvitation` a conditional update (`WHERE status = 'PENDING'`, zero rows → `InvalidInvitationStatusException`) or lock the game. Otherwise a withdrawn invitee on a PRIVATE recorded game gains permanent read access as `game_accepted_invitee`.
4. **`logGame` checks idempotency after validation, the rate limit and admission** (`design.md:487`). The retry of a call whose response was lost can fail where the original succeeded. Example: the 20th game in an hour, retried, hits `RateLimitedError`. Another: a tagged person blocked the logger in between. The client then keeps the entries and may resubmit with a new id, producing a duplicate game. **Fix:** do the replay lookup right after `game:create`. Also state that the client keeps one `requestId` for the life of the form.
5. **The controller-level `DataIntegrityViolationException` catch is too broad** (`design.md:158`). Unique and CHECK violations from guests, team-guest PKs or the individual unique indexes would be re-read as "a concurrent first call won" and find nothing. **Fix:** match only the `game_record_request_uidx` constraint name and rethrow everything else.
6. **`PlayerNotAddableError { userId }` reports one person.** With three blocked accounts the logger finds out one save at a time. **Fix:** `userIds: [ID!]!` (and the same for `PlayerLeftGameError`).
7. **P13 is not applied to guests.** `team_instance_guests` allows the same `guest_participant_id` on both teams (`V1:387-396`). The PK only stops repeats within one team, and that would surface as a constraint violation, not `DUPLICATE_PLAYER`. **Fix:** check repeated `guestId`s across sides in `applySides` and in the B2c guest adds.
8. **The SELF_REPORT score rule uses a narrower "manager" than Cerbos.** `validateStatEntryModeForScoreUpdate` counts only owner and editors (`GameParticipantServiceImpl.java:1048-1058`). Extending it to SELF_REPORT also refuses group and league admins, whom `team_instance.yaml:27-36` lets update team scores, on any SELF_REPORT group or league game. It also ships in B2a before Q2 is answered. **Fix:** include group and league admins (`gamePermissionPrincipals` already carries them), and either gate the rule on Q2 or condition it on `isRecorded()` until the answer comes.
9. **`viewerFollowingUsers` ignores show_game_history.** The design's feed guard (b) is in the feed query, but each card's "people you follow on this game" comes from `VIEWER_FOLLOWING_USERS_QUERY` (`FollowingActivityFeedServiceImpl.java:103-119`, used on every `Game`, `GameController.java:273-297`). It still names a followed person whose setting is off. **Fix:** apply the same `show_game_history` join there if Q1 is answered yes.
10. **Stats queries by user still list a person's games.** `basketballStats(input: {userIds: [X]})` and the other nine return X's rows, with game ids, across all readable games, whatever X's profile visibility or history setting. D19 says the setting must be honoured "for all games". **Fix:** either guard stats-by-user with the B1 check (and `show_statistics`), or state in D-L10 that stats are out of scope.
11. **B1 before W1 empties people's own history.** The profile list is fetched without auth (`W:src/app/[locale]/user/[username]/page.tsx:123-124`). Between B1 and W1, a user with the setting off sees their own Game History empty, because the server sees an anonymous viewer. **Fix:** ship W1's auth fetch together with B1, or note the window.
12. **`TEAM_NAME_REQUIRED` is stricter than the requirements.** §14 says "Give each side a name **or** add a player", so a side with players and no name is valid. The design requires a name for every team format, including doubles, where §5.1 asks for none. **Fix:** require a name only when the side has no players, or have the client always send "Team 1"/"Team 2" and say so.
13. **Account deletion would cascade guests out of other players' games** (latent: no deletion path exists today). `guest_participant.added_by_user_id ON DELETE CASCADE` (`V1:77-78`) together with `team_instance_guests` and `individual_participant` cascades (`V1:395, 416`) means that if the logger is ever deleted, every guest they named disappears from every game, and a singles game loses a side. That conflicts with O3 claimability. **Fix:** note it in D-L6 as a constraint on the future deletion and claim work.
14. **Date-only and timed games misorder across zones.** A date-only game sorts at the logger's midnight. For a Tokyo logger, "Nov 22" sorts as Nov 21 15:00Z, below a Los Angeles viewer's Nov 21 18:00 game (Nov 22 02:00Z) in a DESC list. A2 is only approximately met. Also, `awaitingResult` is computed with `now()` in SQL for the filter and the server clock for the field, and Upcoming's keyset pages drift across the 3-hour boundary. Acceptable, but state both as known in D-L2 and D-L8.
15. **Citations and conventions.**
    - `P:individual_participant.yaml:128-152, 154-172, 181-192` (F7, F8, F12, §7.2) point past the end of a 104-line file. The rules are at `:33-57, 66-77, 86-97`.
    - "Noted in §12" (D-L3) has no §12 entry.
    - `GameTag` and `GameSelfRemoval` would be JPA entities without `AbstractAuditingEntity` audit columns, which backend `CLAUDE.md` requires of all entities. Add the columns or note the exception.
    - The client has more `startDate` render sites than W2a lists (OG metadata, invitation cards, chat or notification previews). Enumerate them in W2a, or old renderings will show the logger's midnight as a time in other zones, which L3 forbids.
16. **Hardening backstop.** Add `CHECK (result_recorded_at IS NULL OR game_status = 'COMPLETE')`. Today nothing moves a recorded game out of COMPLETE (FORFEIT and CONFIRM_RESULT are league-only, `LeagueScheduleServiceImpl.java:274`, `GameLifecycleServiceImpl.java:162-171`), but a future path could, and the constraint makes "recorded ⇒ closed" a database fact.

---

## Checked and found sound

- **Facts the design relies on.** Verified against code: F1–F6, F8–F15, F18, F19 and F21–F23, plus F7 and F16 (detail below). The R1 hole in F7 and F8 is real:
  - The team self-join `add_user` rule carries no target (`team_instance.yaml:45-56`).
  - The individual self-join ignores `participant_user_id`, although the service does pass it (`GameParticipantServiceImpl.java:205`).
  - Any team member may `remove_user` a teammate (`team_instance.yaml:79-89`).

  F12's correction of §17.12 is right: team scores are manager-only in every mode, and singles participants can change their own score in OPEN and SELF_REPORT. Only the individual-participant policy line numbers are wrong (Minor 15).
- **B0's Cerbos changes.** They close the target hole for team and individual, single and batch, provided batch adds and removes check each target. The leave and join capability checks pass the viewer as target. A missing attribute fails closed in Cerbos.
- **FSM and listeners.** Start, end, cancel and unfinalize cannot move a recorded COMPLETE game. FORFEIT and CONFIRM_RESULT are reached only from league code. `GameEndedEvent` only ends livestreams (`GameNotificationListener.java:120-124`), and livestreams need IN_PROGRESS (`GameMediaServiceImpl.java:397`). Standings and Elo, reminders (`LeagueGameReminderServiceImpl`, `OccurrenceNotificationServiceImpl`) and iCal (`IcalFeedServiceImpl.java:156, 191`) are league or group only. Media accepts COMPLETE (`GameMediaService.java:22-23`). Nothing assumes IN_PROGRESS was visited on a standalone game.
- **Format changes.** `updateGameMetadata` never changes format (`GameMetadataServiceImpl.java:190-267`), so a singles/doubles flip cannot orphan participants on a logged game.
- **Read paths.** Read access for PUBLIC/PRIVATE/anonymous viewers, `gameEvents` subscriptions, and notification `game` fields all go through the Cerbos read plan (`GameServiceImpl.getGames(Set…)`), so a PRIVATE logged game does not leak through them. Invite links are league and group only.
- **Lock order.** `recordGameResult` racing start, cancel, delete, join or leave, and two editors recording the same game, all serialize on the game row. Parent → game → team matches the order documented at `GameRepository.java:43-44`. Adding the game lock to `lockTeamInstanceForRosterAction` does not invert any existing path I found, including RSVP withdraw and the league team refresh.
- **Media rules** match M9 (`game_media.yaml:28-61`).
- **Indexes and naming.** The idempotency index semantics (NULLs distinct, leading column serving the FK SET NULL and the rate-limit count) are right. `findById_GameIdAndId_UserId` and `deleteByGame_IdAndUser_IdIn` follow the `_` naming rule.
- **Deletes and client compatibility.**
  - Game delete cascades `game_tag` and `game_self_removal`.
  - Changing `AddGuestToTeamInstanceInput` does not break the client, which never calls `addGuestToTeamInstance`.
  - The B0 union additions are additive.

---

## Re-review of the revision (2026-11-29)

**Scope:** design.md revision 2 (§1–§15) against the same code. Design references are `design.md:line` in the revision. I did not re-open findings that are fixed.

**Result:** C1 is fixed. Of the 11 Majors, 10 are fixed and 1 is partly fixed (M3). All 16 Minors are fixed or reasonably declined. The revision introduces 2 new Major and 4 new Minor findings (N1–N6).

### 1. Critical and Major findings: status

| Id | Status | What I checked |
|---|---|---|
| **C1** | **Fixed** | See §4 below: no merge point puts an account holder on a logged game without all five protections. |
| **M1** | **Fixed** | `league/package-info.java:3-25` and `statistic/package-info.java:2-16` allow only core's named interfaces. `core.service` is a `@NamedInterface` (`core/service/package-info.java:1-2`), and `core.service.impl` is not, so a `UserRosterCommands` placed there cannot be called by league code without breaking `ModularityTests`. The league scheduler (`LeagueScheduleServiceImpl.java:386`), materialization (`GameFromSeriesServiceImpl.java:175`) and promotion (`OccurrenceRsvpServiceImpl.java:471`) call `GameParticipantService` directly and act as admin, owner or system, so the B0 self-rule target checks do not touch them. |
| **M2** | **Fixed** | RSVP names are stripped and then limited to `String.length() ≤ 100` (`OccurrenceRsvpServiceImpl.java:69, 527-536`). UTF-16 length is never smaller than the code-point count, so the 1–100 `char_length` CHECK always holds. The existing `addGuestToTeamInstance` gets `@Size(max = 100)`. N3 covers a trap in the new `source` column. |
| **M3** | **Partly fixed** | Logging is fixed (D-L12, `design.md:216-219`). Remaining: `recordGameResult` has no rule. `RecordGameSideInput.score` is optional (`:519`), and E8 opens the §4 flow, which offers "Skip, no score". D-L12 only says `recordGameResult` *with* scores sets the flag true. A planned game recorded with the score skipped keeps the default `score_recorded = true` (`:251`), so it shows "Final 0–0" again. **Fix:** in `recordGameResult`, apply the logging rule: scores for both sides or neither (`SCORE_INCOMPLETE`); neither sets `score_recorded = false` (the CHECK allows it on recorded games). Add a B3 test. |
| **M4** | **Fixed** | `WITHDRAWN` grants no read access (the Cerbos invitee roles map PENDING and ACCEPTED only, `GameVisibilityAttributeMaps.java:85-88`, `GameInviteeResolver.java:25-27`), so the PRIVATE case falls through to the amended E9 (§11.6). The conditional accept closes the race, because Postgres re-checks `status = 'PENDING'` after the withdrawal commits. My Games subquery D (`GameQueryBuilder.java:97-99`) and `invitedToMe` exclude WITHDRAWN correctly. |
| **M5** | **Fixed** | The `FOR SHARE` lock is taken before `getGamesAndValidateType`. No stats save writes the game row (`statistic/**` has no game or metadata writes, only events), so there is no share-to-update upgrade. `deleteStatistics`, `deleteGame` and batch roster writers take their locks in id order and never wait on a stats save while holding a lock it needs. |
| **M6** | **Fixed** | The clause 10 participant exception uses `ip.user_id` and `tim.user_id`, which is safe with vacated rows. The behaviour change is surfaced to the owner as Q6. |
| **M7** | **Fixed** | The owner-block exclusion is in B1, and the recorder clause arrives with the column in B2a-1. |
| **M8** | **Fixed** | `personScoped` is built from the clauses actually appended, and requires a viewer (`design.md:93`). Anonymous calls, including `userId`, always get the exclusion. The §9 tests cover all four bypasses. |
| **M9** | **Fixed** | Readers that assume an account or a guest are null-safe for a vacated row:<br>- `findUserIdsByGameId` filters `userId IS NOT NULL` (`IndividualParticipantRepository.java:27-32`), so `List.copyOf` in `GameServiceImpl.java:207-208` and `GameCapabilityServiceImpl.java:193` cannot NPE.<br>- `findUserIdsInGame` uses `IN`.<br>- The `participant` batch mapping skips rows with neither id (`GameParticipantController.java:519-529`); the schema makes the field nullable.<br>- `GAME_STARTED` filters nulls (`GameNotificationListener.java:95-98`).<br>- The enricher omits `participant_user_id`, so the self rules fail closed and the owner rule still deletes the side.<br>- `deleteIndividualParticipant` already guards `userId != null` (`GameParticipantServiceImpl.java:725`).<br>- The feed and viewer-following SQL join on `ip.user_id`.<br>- RSVP paths never see recorded games.<br><br>Cascades: the metadata and set scores reference the participant row, which survives. Game delete is unchanged (JPA cascade). User delete no longer applies to a vacated row. The three-way CHECK and the partial unique indexes are consistent. N4 covers a B2c follow-on. |
| **M10** | **Fixed** | §6's guard table (`design.md:624-639`) lands in B2a-1. I walked every existing mutation:<br>- `updateGame`: start date, visibility, stat entry mode and description are guarded.<br>- `finalizeGameResults` is refused.<br>- Score writes are covered.<br>- Self-joins are closed by `game_recorded`.<br>- `startGame`, `endGame` and `cancelGame` are refused by the FSM; invitations are refused in COMPLETE.<br>- Roster replacement and every add route through `UserRosterCommands`.<br>- `unfinalize` and league `FORFEIT` cannot reach a recorded game, and `game_logged_shape` keeps league and group off logged games.<br><br>The CHECKs back these rules in the database. |
| **M11** | **Fixed as a gated owner decision** (D-L13, Q4) | The two options are not described accurately; see N2. |

### 2. Minor findings: status

All 16 are fixed in the text, except m10:
- m1: intersection, `design.md:573-574, 618`.
- m2 and m3: `:620`.
- m4 and m5: `:211-212`.
- m6: `userIds` on both errors.
- m7: `:107, 120`.
- m8: admins included, recorded games only.
- m9: conditional on Q1.
- m11: W1a merges before B1.
- m12: `SIDE_EMPTY`.
- m13: D-L6.
- m14: D-L2, D-L8, R10.
- m15: the individual-participant lines are now correct (`:34-57, 59-77, 87-97`); audit columns added; W2a lists the render sites.
- m16: `game_recorded_is_complete`.

**m10 is reasonably declined.** D19 and T7 are about the Game History list, "Show statistics" is its own setting that is just as unapplied, and R9 records the gap. One addition: under option A, anonymous stats reads (`basketball_stats.yaml:9-14`) let anyone rebuild a hidden-history person's logged games from stats rows too. Add that to Q4's "cost of A".

I also checked the new CHECKs:
- `game_start_day_matches_date` is correct for current offsets UTC−12 to UTC+14 within the 2-year window, including a DST-gap midnight.
- `game_recorded_is_complete` and `game_recorded_self_report` hold, because `recordGameResult` changes status, stat entry mode and the recording in one `@DynamicUpdate` UPDATE.
- `game_logged_shape` and `individual_participant_identity` are consistent with every writer.

### 3. New findings

**N1 (Major). `UserRosterCommands` checks blocks and self-removal before authorization, so any signed-in user can probe other people's blocks.**
- **Design:** D-L7 "Where admission lives", steps 0–4 (`design.md:116-122`), then "delegates the write to the existing `GameParticipantServiceImpl` methods". Those methods are where Cerbos runs (`GameParticipantServiceImpl.java:197-206, 330-339, 984-1006`).
- **Scenario:** Mallory owns nothing. She calls `addUserToTeamInstance(teamOnDevsPublicGame, priyaId)`.
  - Step 1 runs first. If Priya and Dev (the owner) block each other, Mallory gets `PlayerNotAddableError`. Otherwise the call reaches Cerbos and is refused by the B0 target check (FORBIDDEN).
  - The two answers differ, so Mallory learns a block relationship between two other people for any pair (owner, account). She can pick any PUBLIC game's team id.
  - From B2a-2, step 3 does the same for self-removals on any recorded game: `PlayerLeftGameError` tells her that X took themselves off Y's game. D13 says nobody is told that.
  - Step 0 also lets her take `FOR NO KEY UPDATE` on any standalone game.
- **Smallest fix:** authorize before step 0. Run the action's Cerbos check, including the target binding, first in `UserRosterCommands`, or run steps 1–4 from a callback that `GameParticipantServiceImpl` calls after `canUserPerformActionStrict` and before the write. An unauthorized caller must get the existing authorization error whatever the block or removal state. Add a B0 test where an unauthorized caller targets a blocked pair and gets FORBIDDEN.

**N2 (Major). Option B in D-L13 cannot work as written for the feed, and it overstates what it protects.**
- **Design:** D-L13 option B (`design.md:229-236`), Q4 (`:796`).
- **The feed.** It says `link_access` "maps to … TRUE only in person-scoped games lists and the feed". But the feed runs no Cerbos plan at all. It is raw SQL followed by `gameRepository.findAllById` (`FollowingActivityFeedServiceImpl.java:135-150`). `Game.shareToken` is "returned to anyone who can read the game", and per-field readability means a Cerbos READ check without `link_access` (as `viewerCan` does, `GameCapabilityServiceImpl.java:203-223, 367-370`). So a follower who is not on the game gets the card but no token, and cannot open it, which breaks S9. The alternative, exposing the token on every delivered `Game`, leaks it through any path. The second query step of `games` (`GameController.java:159-162`, the JPA plan) has the same gap: it must also see `link_access = TRUE` for person-scoped lists, or it drops the logged rows (`:171-173`).
- **The overstated protection.** Person-scoped lists are open to any signed-in user, and user ids are sequential. Walking `games(userId: 1..N)` returns every logged game of every player whose profile and history are visible, *with its token*. A player whose history is hidden is still exposed on every game they share with such a player. B stops anonymous id-walking and fully protects only games whose account players all hide their lists. The recommendation's "D19 cannot be honoured against [A]" implies B honours it, which it does only partially.
- **Smallest fix:** in D-L13, define token delivery explicitly. The resolvers that authorized a game by their own rule (`game(id, token)`, person-scoped `games`, the feed) mark the DTOs they return as link-authorized, and `shareToken` and the second-step read honour that mark. Then restate B's protection as above, so the owner decides on the real trade-off.
- **Independence:** B0 and B1 truly do not depend on the choice. B0 changes no read path. B1's feed rewrite runs no Cerbos, so option B only adds token delivery on its DTOs, in B2a-1.

**N3 (Minor). Organizer singles guests could end up stored as RSVP.**
The 3-argument `createGuestParticipant` delegates to the 4-argument one (`GameParticipantServiceImpl.java:213-218`), which D-L6 says sets `source = 'RSVP'` (`design.md:104, 611`). B2c's singles `addGuestParticipant` would naturally reuse the existing singles method. Its guests would then be stored as RSVP and never suggested or reused (P6). **Fix:** pass `source` explicitly: the 3-argument path stays ORGANIZER, and only the league callers pass RSVP.

**N4 (Minor). B2c can give a singles game a third side.**
After a vacate, `addGuestParticipant` inserts a new `individual_participant` row, and nothing caps singles at two (`GameParticipantServiceImpl.java:186-251`). The result is three sides, with the old score sitting on the vacated one. **Fix:** in B2c, refuse a singles add when two rows exist (`SIDE_SIZE`), so the organizer deletes the vacated side first, or define filling the vacated row.

**N5 (Minor). B1's `games(userId)` guard throws for a user with no preferences row.**
`isProfileVisibleTo(Long, …)` calls `getByUserId`, which throws when no preferences row exists (`UserPreferencesService.java:39-44, 75-78`). The design itself treats a missing row as PUBLIC (`UserPreferencesController.java:91`). `games(userId: X)` would then fail instead of listing. **Fix:** a null-safe read that defaults to PUBLIC with history shown, matching the feed's `COALESCE`.

**N6 (Minor). Setting `score_recorded` could write game rows without the game lock.**
"Any participant metadata write sets it true" (`design.md:218`). `updateIndividualParticipant` loads the game unlocked (`GameParticipantServiceImpl.java:597-603`), so an unconditional write updates `game` rows, league games included, without the lock that `GameRepository.java:29-30` requires of game writers. **Fix:** write only when `!scoreRecorded`, which only happens on recorded standalone games, after taking the standalone game lock.

### 4. C1 against the re-cut sequence

At every merge point, with the client change that follows it, `main` never lets anyone put an account holder on a logged game without the self-removal record, the re-add refusal, stats deletion, the "added you" notification and the history filter:
- **B0 + W0, W1a, B1 + W1b:** no recorded games exist.
- **B2a-1 (no client follow-up):**
  - `logGame` refuses any `userId` other than the caller.
  - Every user-initiated add on a recorded game is routed through `UserRosterCommands` (since B0) and refuses accounts other than the caller (`design.md:639`).
  - Self-joins are closed by `game_recorded`, and invitations are refused in COMPLETE.
  - System paths never touch standalone games, and `game_logged_shape` keeps logged games standalone.
  - The block filters from B1 are already live.
- **B2a-2 → W2a:** the five protections land in the same PR, before any client exposes logging.
- **B2b, B2c, B3:** every new add path goes through `UserRosterCommands`, including `recordGameResult`.

The one way in that is outside these criteria: `addGameEditor` and `transferGameOwnership` can make an account an organizer of a logged game with no block check or notice. This is pre-existing for every game. The account is not on a side, so it does not appear on profiles, but it does appear in that person's My Games.

### 5. Verdict

**Ready to plan PR by PR once N1 is folded into the B0 plan** (it changes where the block check sits, so it must be settled before B0 is planned). Two other items have earlier deadlines:
- **N2:** correct D-L13 before the owner is asked Q4. Q4 gates B2a-1.
- **M3's remainder:** fix in the B3 plan.

N3–N6 can be handled in the plans of B2c, B1 and B2a-2.
