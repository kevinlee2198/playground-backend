# Adversarial review: plan-B2a-1 (log a game you played; B2a-1a and B2a-1b)

Reviewed: `.claudedoc/0109-log-played-game/plan-B2a-1.md` (all 1,175 lines). I checked it against:
- design D-L1–D-L13, §5, §6, §7, §9 and §10;
- `design-adversarial-review.md` and `plan-B1-adversarial-review.md`, without reopening what they settled;
- the requirements (`W:.claudedoc/0109-log-played-game/requirements.md`, §4–§8, §12, §14, §20 Q7);
- the backend worktree `playground-backend-b2a1` (Java under `src/main/java/com/wilton/playground`, SDL, V1 and Cerbos policies);
- the client's game page and subscription hook.

Line references are to the worktree as it is now.

**Verdict: ready with changes.** The split holds:
- No intermediate `main` lets a stranger open a logged game by guessing its id.
- No intermediate `main` lets anyone put another account holder on a logged game as a player without that person acting.

The 1b read rule covers every read path I could find, and no grant leaks from one fetch to another. There are no Critical findings.

One High finding must be fixed before Task 5. `viewerCan.join` stays true on a recorded game for an owner or editor who is not on a side. The Join it offers can create a third singles side, and the test that claims to cover this cannot fail.

Five Medium findings are:
- an authorization gap on replay;
- a time-zone input that turns into an untyped error and a log line;
- an inert size limit;
- a test conflict between Tasks 3 and 4;
- an unstated consequence of Q2.

The Low findings are corrections and test gaps.

---

## High

### H1. `viewerCan.join` is true on a recorded game for a manager who is not on a side, and the add it offers breaks the logged game's shape (Task 5, D11, D10, Review Focus 4)

**Claim attacked.**
- D11: "`GameCapabilityServiceImpl` gets it through `GameAuthScope.of(game)`, so `viewerCan.join` follows."
- Task 5 test `viewerCanJoin_isFalse_forTheOwnerAndForAStranger`.
- D10: "A manager adding themselves stays allowed."

**Scenario.**
1. Dev logs tennis singles and chooses "I didn't play" (two guests). This is Review Focus 4 and requirement P2.
2. Dev opens the game. `viewerCan.join` is **true**.
3. Dev calls `addGameParticipant(individual: { gameId, userId: Dev })`:
   - `UserRosterCommands.addIndividualParticipant` removes the caller from `addedBySomeoneElse`, so D10 has nothing to refuse;
   - Cerbos allows `create` for `game_owner`;
   - the game now has **three** `individual_participant` rows.
4. The same happens on a guests-only basketball log: Join is true, and `createTeamInstance` with `userIds: [Dev]` adds a third side.
5. If Dev is already on side 1, Dev can create a second team that also contains Dev. Dev is then on both sides, which breaks requirement P13.
6. An editor who is not on a side gets the same Join.

**Evidence.**
- `GameCapabilityServiceImpl.toCapabilities`:
  - `joinAllowed` (`:326-328`) comes from `team-instance:add_user` or `individual-participant:create`;
  - `join` (`:364-368`) only adds `!terminal && status != FINALIZED && !viewerParticipates`;
  - `TERMINAL_STATUSES` is `CANCELLED, FORFEITED` (`:59`), so COMPLETE passes.
- `P:team_instance.yaml:36-41` and `P:individual_participant.yaml:16-21` allow `add_user` / `create` to `game_owner` and `game_editor` **unconditionally**. D11 changes only the four `user`-role self rules.
- The design says otherwise:
  - §5: "On a recorded game: join, invite, finalizeResults, start, end, cancel are false";
  - requirement S5: "No Join button appears to anyone";
  - D-L7 step 5 refuses a third singles side and DUPLICATE_PLAYER, but only from B2a-2.
- The Task 5 fixture is "logger alone on team 1", so `viewerParticipates` makes `join` false before and after the change. The stranger is on a PRIVATE game in 1a, so `GameCapabilities.none` returns false either way. The test passes before Task 5 and cannot catch a missing rule.

**Change to the plan.**
- D12 (or D11): `toCapabilities`' `join` gains `&& !game.isRecorded()`, the same change D12 makes for `finalizeResults`. Then managers add themselves only through the "edit sides" path (C1).
- Task 5: replace the test with `viewerCanJoin_isFalse_forAnOwnerAndAnEditorNotOnASide`, on the Review Focus 4 singles log and on a guests-only basketball log. The required mutation is to drop the new conjunct.
- D10, choose one:
  - (a) on a recorded game, refuse a self-add that would give a singles game a third row (`SIDE_SIZE`), or that would put the caller on a second side (`DUPLICATE_PLAYER`; the B0 unions already carry `PlayerNotAddableError`, so use that if a new member is unwanted);
  - (b) list "a manager can still add themselves as a third singles side or to a second side, until B2a-2" under "Not in this pull request".

  (a) is about S on top of D10, because the auth row is already loaded.

---

## Medium

### M1. Replay and the concurrent-duplicate re-read return a game the caller can no longer read (D5 step 2, D8)

**Scenario.**
1. Dev logs a PRIVATE game with request id R and "I didn't play", so Dev is the owner but not a player.
2. Dev transfers ownership to Fay. No consent is needed, and the old owner becomes an editor.
3. Fay removes Dev as an editor. `game(id)` now answers FORBIDDEN for Dev.
4. Dev calls `logGame` again with R and any payload. Step 2 finds the row for (Dev, R) and returns `LogGameResponse { game }` with no read check.
5. Every nested field trusts the parent DTO (R18): participants, guests, score, caption, location, media, members.
6. Dev can repeat this indefinitely and sees Fay's later edits.

D8's `findLoggedGame` re-read in the controller has the same gap.

**Evidence.**
- Plan D5 step 2: "present → return it, nothing else runs".
- Plan D8: `findLoggedGame(Long recorderId, UUID requestId)`.
- `GameMemberServiceImpl.java:120` makes the old owner an EDITOR; `:133` makes the new owner OWNER. `remove_editor` is owner-only (`P:game.yaml:84-91`).

**Change to the plan.**
- After the replay lookup in step 2, and after `findLoggedGame` in the D8 catch, run the two-argument `isReadable(game, principal)`. If it is false, throw `AccessDeniedException`. That is top-level FORBIDDEN and tells Dev nothing he does not know, since he holds R. The alternative is `InvalidInputError{REQUEST_ID_REUSED}`, as the design already uses for `recordGameResult`.
- Task 4 adds `replay_afterTheRecorderLostReadAccess_isRefused` (integration) and a unit test that the re-read path checks readability.

### M2. Fixed-offset time zones pass `ZoneId.of`, break the date-only CHECK, and surface as an untyped error that logs the failing row (D4, D3 `game_start_day_matches_date`, Task 2)

**Scenario.** A client sends `start: { date: <tomorrow in UTC>, timeZone: "+18:00" }`. It could equally send `"UTC-13"`, `"-18:00"` or `"GMT+15"`. `ZoneId.of` accepts any offset up to ±18:00 in these forms, so `INVALID_TIME_ZONE` never fires.

Every D4 rule passes against that zone's "today". `startDate` becomes local midnight, which is 18 hours before UTC midnight and outside the CHECK's 14-hour bound. Then:
1. `saveAndFlush` throws a `DataIntegrityViolationException` that is not on `game_record_request_uidx`.
2. D7 rethrows it.
3. `GraphQLExceptionAdvice.handleDataIntegrityViolationException` (`:73-86`) answers "Bad request" and logs at ERROR with the exception attached.

pgjdbc's server message carries "Failing row contains (…)": the caption, the `record_request_id` and, in 1b, the `share_token`. That breaks the plan's own rule, "Never log … a request id … a caption".

The same zones also let a date that has not started in any real zone pass `DATE_IN_FUTURE`. The CHECK catches that case, but as a 400 with no field.

**Change to the plan.**
- In D4, the first rule refuses anything that is not a region id, using `ZoneId.getAvailableZoneIds().contains(timeZone)`, with `INVALID_TIME_ZONE`. Alternatively it refuses when the zone's offset on `date` is outside −12:00…+14:00.
- Task 2 adds `fixedOffsetPlus18_isInvalidTimeZone` and `utcMinus13_isInvalidTimeZone`.
- D3's statement that the window covers every zone then holds by construction.

### M3. The `shareTokens` size limit is inert: no statistics query validates its input, and nine of the ten sports have no test (D24, Task 13)

**Evidence.**
- `BasketballStatsController.basketballStats` takes `@Argument BasketballStatsFilterInputGraphQLDto input` with no `@Valid` (`:66-67`).
- A grep for `@Valid` in `J:statistic/controller` finds nothing.
- DC10 found this same trap for `addGuestToTeamInstance`, but D24 does not repeat the fix.
- The only limit test is basketball's `twentyOneTokens_isBadRequest`; the other nine sports get only a `byGameId_withToken` test.

**Scenario.** The implementer adds `@Valid` to basketball to turn that one test green. `footballOffensiveStats(input: { gameIds: [1], shareTokens: [10,000 strings] })` is still accepted and becomes a 10,000-bind `IN` on `game_share_token_uidx`. Each string is also of unbounded length, since D26 sets no length rule.

**Change to the plan.**
- D24 and Task 13: "add `@Valid` to the `input` argument of all ten `*Stats` query mappings".
- Bound each element: `Set<@Size(max = 22) String>` or `@Pattern` on the element.
- Add one parameterized controller test over the ten queries with 21 tokens, and one with a 23-character token.

### M4. Task 3's "before any repository call" test contradicts the replay lookup Task 4 inserts (Tasks 3 and 4, conflict table)

**Evidence.**
- Task 3 has `otherUserId_isAccountsNotSupported_beforeAnyRepositoryCall` with `verifyNoInteractions(gameRepository, playgroundUserRepository)`.
- Task 4 inserts D5 step 2, `gameRepository.findByResultRecordedByIdAndRecordRequestId`, **before** step 3.
- The conflict table says "T4 inserts steps 2 and 4 of D5 without reordering T3's". Task 4's file list includes `GameRecordingServiceImplTest` but does not name this change.

**Scenario.** Task 4's GREEN run fails on a Task 3 test. The implementer must either weaken a finished test without guidance or move the replay lookup, which would break D8 and Review Focus 3.

**Change to the plan.** Pin the property that matters, which is that no *account* lookup and no *block* lookup run before `ACCOUNTS_NOT_SUPPORTED`. Write it in Task 3 as:
- `verifyNoInteractions(playgroundUserRepository, followService)`;
- `verify(gameRepository, never()).saveAndFlush(any())`.

Say in Task 4 that the replay lookup is the one allowed `gameRepository` call before step 3.

### M5. Q2 / D23 has an unstated consequence: a shared link can never be withdrawn

**Scenario.**
1. Dev logs a PUBLIC game.
2. Sam follows Dev, gets the token through the feed (D22 marks feed DTOs) and posts the link publicly.
3. Dev switches the game to "Only people in this game" to stop it. That works only while it stays PRIVATE.
4. A week later Dev switches it back to "Anyone with the link" to share it with a friend. Sam's posted link works again.

The same holds for:
- an editor the owner removed;
- from B2a-2, a tagged player who removed themselves.

D23 handed both the token as members, and they keep a working link for good. `share_token` is `updatable = false` and nothing rotates it, so the owner's only remedy is to delete the game.

**Evidence.**
- D2 (`updatable = false`).
- "Not in this pull request: Token rotation".
- Q2's text says "a link viewer already holds the token in their address" but not that changing visibility revokes nothing.

**Change to the plan.** Either:
- state it in Q2, in the 1b PR's "limits of option B" and in the docs of `Game.shareToken` and `LogGameInput.visibility` ("switching back to Anyone with the link re-enables every link already shared"); or
- rotate the token in `updateGame` when a LOGGED game goes PUBLIC → PRIVATE. The game row is already locked there, and this is exactly the explicit `UPDATE` the plan describes for later. It is about S.

Ask the owner which.

---

## Low

### L1. The plan's "never log" rule is broken by framework logging the greps cannot see (Global constraints, D8, Tasks 9 and 15)

- On the D8 concurrent-duplicate path, Hibernate's `SqlExceptionHelper` logs the unique violation with PostgreSQL's DETAIL: "Key (result_recorded_by_id, record_request_id)=(12, 8f2…) already exists". `application-prod.yaml` keeps root at INFO.
- Any other constraint failure in `logGame` (M2, L2) goes to `GraphQLExceptionAdvice` (`:76-79`), which logs the exception and its "Failing row contains (…)".

**Change to the plan.** Either:
- correct the rule to "no application log line names …" and accept framework logging; or
- set `logServerErrorDetail=false` on the JDBC URL. That is a global choice for the owner.

*Unverified:* the exact level Hibernate 7 uses here.

### L2. Names made only of Unicode spaces pass the shape rule and fail the guest CHECK (D5 shape rules, D6)

- `@Pattern(regexp = "(?s).*\\S.*")` uses Java's ASCII `\S`, so `"　"` (ideographic space) passes.
- D6 then stores `displayName.strip()`, which is empty. `guest_participant_display_name_len` fails, and the caller gets the untyped "Bad request" plus an ERROR log.
- A side `name` of `"　"` has no CHECK, so it is stored as an invisible team name.

**Change to the plan.** Use `(?U)(?s).*\S.*` on both patterns. Alternatively, check `strip().isEmpty()` in step 3 and answer `InvalidInputError` (`sides[i].players[j].newGuestName`, `sides[i].name`). Add one test each.

### L3. Refused requests bypass the hourly limit (D5 step 8, D9)

The format rules run after `saveAndFlush`. A refusal there rolls back, so the rate limit never counts it. A client can loop a request that always fails at step 8, for example a singles side with a name, at any rate. Each attempt inserts a game, an owner row and metadata, then rolls back and spends a sequence value.

Participation type and cap come from the format enum (R15), so step 8 can run in step 3 without the metadata row. **Change:** move it, or state the residual.

### L4. Task 10 misses tests that insert LOGGED rows by hand

`game_share_token_iff_logged` makes every hand-built LOGGED row without a token fail.

- **Concurrency test.** The holder row in `GameRecordingConcurrencyIntegrationTest` (Task 4) is not in Task 10's files.
- **Schema tests.** `GameRecordingSchemaTest`'s logged-row cases would hit the token CHECK before the constraint they name and assert the wrong one. Examples are `startDay_14hBeforeAnd12hAfter_bothAccepted`, `duplicateRecorderAndRequestId_violates_game_record_request_uidx` and `loggedWithGroup_violates_game_logged_shape`.

The full suite would catch both, but only at Task 10's full run.

**Change:**
- list both classes in Task 10;
- give the schema helper a valid token for LOGGED rows.

### L5. Weak or vacuous tests

- **Task 2:** `at_onAnotherDayInTheZone_isTimeNotOnDate` carries a comment that describes an *accepted* case ("23:30 in Chicago … accepted for that local date"). Split it into a refused test and an accepted test.
- **Task 12:** in `member_seesTheToken_strangerReadingViaDiscoverCannot`, Discover never returns the game (Task 12's own exclusion), so the stranger half asserts on a node that is not there. Make the stranger read through `games(userId)` with history *hidden* (empty), or drop that half.
- **Task 12 integration list:** it lacks design §9's anonymous `games(myGames: true)` case, which only the unit test covers. Add it to `discover_neverListsLoggedGames_…`.
- **Task 13:** no test shows that a stranger who passes the token of a **PRIVATE** logged game gets no stats rows. Only the Cerbos `visibility` conjunct protects that case. Add `stranger_privateLoggedGameToken_noRows`.

### L6. A logged doubles side can exceed its cap through `addGuestToTeamInstance` (D5 step 8, D16)

`logGame` counts guests toward the doubles cap. The legacy `addGuestToTeamInstance` stays open on recorded games, and Task 5 asserts that it succeeds. It has no cap, so a logged doubles side can hold two people plus any number of guests. **Change:** note it for B2c, or refuse it on recorded doubles games now.

### L7. Hardening: base the link and person scope on "not anonymous", not on "viewer id set" (D22)

`isLinkScoped()` and `personScoped` both key on `viewerUserId != null`. Today `@AuthenticationPrincipal` is null for an anonymous caller over HTTP and, I infer, over WebSocket, because `AuthenticationGraphQlInterceptor` sets no SecurityContext on the anonymous WebSocket branch (`:74-77`).

`GameController.game` already substitutes `SecurityUtil.getAnonymousUser()` (id −1) for null. If anyone copies that line into `games`, `viewerUserId` becomes −1. Then an anonymous `games(userId)` is link-scoped and returns logged games with their tokens.

**Change:** set the viewer id only for a non-anonymous principal. Add one unit test with the anonymous principal object.

---

## Read paths (attack 2), checked one by one

| Path | What a non-member without the token gets | Named test |
|---|---|---|
| `game(id)`, `game(id, wrong)` | FORBIDDEN, same as a PRIVATE game (DC1) | Task 11 |
| `games` Discover, any filter | never listed (1b) | Task 12 |
| `games(userId)` signed in / anonymous | listed with token only if X's history is visible / never | Task 12 |
| Following feed | only through a followed player with history shown | Task 12 |
| Fields of `Game` | trust the parent DTO: no parent, no data. `participants`, `media` and `members` run no game check (`GameParticipantServiceImpl:841-863`, `GameMediaServiceImpl:301-330`, `GameMemberController:55-63`) | Task 11 |
| `viewerCan` | `none` (READ false) | Task 11 |
| Stats by `gameIds` / `userIds` | no logged rows | Task 13 |
| `XStats.game` | only for granted rows | Task 13 |
| `GameInvitation.game`, `GameStartedNotification.game`, `GameInvitationReceivedNotification.game`, league notifications | unreachable for logged games (no invitations, no start, no league) | — |
| `GameEvent.game`, `gameEvents` | the subscription is refused | Task 11 |
| `requestUpload(gameMedia)`, `resolveUrl`, `addGameMediaLink`, `cancelGame`, `reportGameIssue` | the two-argument `isReadable` gives "not found", as for PRIVATE | Task 14 |
| Mutation payloads with `game: Game!` | only after authorization; members only | — |
| **Replay of `logGame`** | **the game, with no check** | **none (M1)** |
| Search, `node`, iCal, season/group lists | no such path, or league/group only | — |

No `Query.node` exists. `searchUsers` returns users only. The user iCal feed is league/group only (`IcalFeedServiceImpl:155, 190`). Chat has no game reference.

## The rulings and the two questions (attack 8)

**Rulings that differ from the design or the requirements without saying so:**
- **D11.** It claims `viewerCan.join` follows. It does not for managers (H1), and design §5 says join is false on recorded games.
- **D10.** "A manager adding themselves stays allowed" keeps open a third singles side and a second side for the logger (H1), against P13 and D-L7 step 5. The design defers both refusals to B2a-2 but also never makes "the logger did not play" a B2a-1 state.

The other deviations are stated and sound: DC1, DC2, DC6, DC7, DC9, DC11, D1's move of the Discover exclusion, and D3's equivalence CHECK. The client maps NOT_FOUND and FORBIDDEN to the same page (`W:src/app/[locale]/game/[id]/page.tsx:129-148`), so DC1 changes nothing a user sees.

**Q1 (no live updates for link viewers).**
- Recommended answer: sound.
- Feed and list viewers fall in the same class, because they open the page with the token.
- Today's client subscribes unconditionally (`W:src/components/game/live/game-detail-client.tsx:153-155`, `enabled: true`). The client follow-up's rule is needed, or each such page view logs a refused subscription. No link viewer exists until the client builds `?t=` links, so there is nothing to change in the backend.

**Q2 (token to everyone who can open the game).**
- The consequence the plan does not state is M5: links cannot be withdrawn, even by switching visibility.
- Smaller: members are also handed the token of a **PRIVATE** logged game, where it opens nothing for anyone else. The client follow-up should hide Copy Link while the game is PRIVATE, or it hands out dead links.
- For hidden-history players, Q2's recommended answer changes nothing compared with design D-L13. They are fully protected only where every account co-player hides their list.

---

## What I tried to break and could not

1. **1a: a stranger reads a logged game.**
   - `game_logged_shape` pins PRIVATE.
   - Only `createGame`, `updateGame` and `logGame` ever set `visibility`. I grepped `setVisibility(`: the league and group code sets it only on its own games at creation.
   - `origin` is `updatable = false`, and no API writes it.
   - Stats reads join the game read plan (`AbstractStatisticService:119-142`).
   - The feed's PRIVATE check needs membership or an invitation (`FollowingActivityFeedServiceImpl:54-62`).
   - Invitations are refused in COMPLETE after authorization (`GameInvitationServiceImpl:100-111`).

2. **1a and 1b: another account holder is put on a logged game as a player.**
   - `logGame` refuses before any lookup.
   - All six `UserRosterCommands` add paths use `addedBySomeoneElse`, which already subtracts the existing roster. So a roster replacement that keeps an editor's own seat passes, and moving someone across teams is refused.
   - Self-join closes through `game_recorded`, and `has()` fails closed for a missing attribute.
   - The Cerbos enrichers are compile-forced: `teamInstanceContext` and `individualParticipantContext` have callers only in `RosterResources`.
   - The system paths (league scheduler, materialization, promotion) only reach games with a series, league or group, and `game_logged_shape` forbids those on logged games.
   - Ownership transfer and editors give a manager seat without consent (pre-existing R12, listed). The person then puts only themselves on a side.

3. **Grant leakage and forgery.**
   - `GameGraphQLDto` has no `equals`/`hashCode`, so every `@BatchMapping` DataLoader keys by identity. A marked DTO and an unmarked DTO of the same game in one request never share a `shareToken` result. Keep it that way; a value-based `equals` would leak the mark.
   - `GameGraphQLDtoFactory` builds fresh DTOs per fetch.
   - `Game` has no nested `Game` field.
   - `linkAuthorized` is not a schema field.
   - `viewerUserId` is not on `GameFilterInput`.
   - `shareTokens` are resolved server-side, and the JPA grant is per game id under the PRIVATE conjunct.
   - The batch grant in `batchMapGame` only ever holds ids for which the requester supplied a valid token.

4. **Oracles.**
   - A logged game without a token and a PRIVATE game give identical answers on `game`, `cancelGame`, `requestUpload`, `resolveUrl`, the stats save (the read plan runs before the sport check, `AbstractStatisticService:311-337`), `sendGameInvitation` and the roster mutations.
   - `MessageDigest.isEqual` is constant-time in the presented length, and the length is public.
   - A non-ASCII presented character becomes `?`, which is never in the stored alphabet.
   - On stats, a wrong token and a right token for a game with no stats both give no rows.
   - The fixed FORBIDDEN text (`GraphQLExceptionAdvice:39-48`) never includes the input.
   - Cerbos receives only the `link_access` boolean, so no token reaches decision logs.

5. **Replay and the limit.**
   - Keys are per recorder, so the same id from two users creates two games and reveals nothing.
   - The limit counts only the caller's committed LOGGED rows, so it cannot be used to probe or to lock out someone else.
   - Replay runs before the limit (Review Focus 3).
   - A rolled-back winner lets the waiting loser insert.

6. **Fail-closed read rule.** In check mode both callers (`isReadable`, `buildChecks`) get the new attributes through a changed signature. CEL's `error || true` is true, so a caller that sets `link_access` but omits `game_origin` would allow. That only happens after a matching token, so it is safe.

7. **D14 lock order.** The order is parent → game → individual metadata, as on the team score paths, which already lock before Cerbos (`GameParticipantServiceImpl:391-405`). Locking before authorization on the singles path matches that existing pattern.

8. **Recorded-game guards after authorization.**
   - finalize: `assertCanPerform` comes first (`GameLifecycleServiceImpl:138`);
   - cancel: read, then cancel, then the FSM (`:198-212`);
   - start and end: `:86`, `:109`;
   - invitations: `:100-111`;
   - score: Cerbos `update` comes before `validateStatEntryModeForScoreUpdate` (`GameParticipantServiceImpl:399-411, 593-604`).

## Not verified

- Hibernate 7's log level and content for unique and CHECK violations (L1).
- Whether `@AuthenticationPrincipal` is null for an anonymous WebSocket operation (L7). I inferred it from the interceptor.
- How Cerbos 0.50 emits `link_access == true` in a plan. The plan already has a fallback in Task 11 Step 4.
- Whether the D8 re-read runs on a cleared persistence context when open-in-view binds the EntityManager to the request. `JpaTransactionManager` clears a pre-bound EntityManager on rollback. Task 4's concurrency test exercises this path for real.
