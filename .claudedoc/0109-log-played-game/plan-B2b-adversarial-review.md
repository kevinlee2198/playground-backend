# Adversarial review: plan-B2b (guest reuse and the "added you" note)

Reviewed: `plan-B2b.md` against `design.md` (§3 D-L6, D-L7 "The 'added you' note", §4, §5, §9, §10), the requirements (P4, P6, P9, P13, P14, T2, T3, T9), `plan-B2a-2.md` (Global Constraints, D15, D16, D22, "Not in this pull request") and the code in this worktree (`main` at `391a076b`).

Verdict: no blocker. Most decisions rest on correct readings of the code (see "Checked and sound"). Four findings need a plan change before Task 1:
- one owner question is asked about a sequence the merged code forbids;
- one cost bound is false;
- one pinned test fails against a correct implementation;
- one fixture lets a required mutation pass.

---

## Critical

None.

---

## Major

### 1. "Leaves and is added back" cannot happen. Q2, DC8 and two tests are built on it, and the alternative's cost points at the wrong table

**Attacks:** Review Focus 5; DC8; D11 ("Added again"); Q2; Task 5 `friendLeavesAndIsReAdded_noteBackNotDismissed_oneNotificationTotal`; Task 6 `dismissed_thenLeaveAndReAdded_noteShowsAgain`; "Behaviour changes" B2b-2, bullet 2.

**Evidence.**
- A person who removed themselves cannot be added back by anyone else. Admission refuses them:
  - `UserRosterCommands.java:469-476`: `refused.addAll(recordedGamePlayers.selfRemoved(gameId, others))` → `PlayerLeftGameException`;
  - requirement P14; design D-L7 step 6.
- The only exception is a manager re-adding *themselves* (`others.remove(principal.id())`, `:471`). In that case `RecordedGamePlayers.added` drops the actor, so no tag is written (`RecordedGamePlayers.java:91-96`).
- So "the friend leaves (Remove Me), then is added back" always ends in `PlayerLeftGameError`. The only path to a second tag is an organizer removing the friend and then adding them again. That is what B2a-2's own test does (`ownerRemovesTheFriend_thenAddsThemBack_tagAgain_noSecondNotification`, plan-B2a-2 K9).

**What goes wrong.**
- An implementer who writes the two tests as named (the friend leaves, the logger re-adds) gets `PlayerLeftGameError` and cannot reach GREEN without guessing.
- Q2 asks the owner about the wrong case. The real case is one where the friend did nothing. An organizer moves a friend between sides in two calls, which B2a-2 accepted as a leave plus a join (plan-B2a-2 review #11). Or an organizer removes the friend by mistake and puts them back. Either way, a note the friend dismissed comes back saying "Dev added you to this game".
- That works against T2 ("until they dismiss it or remove themselves"). The owner may answer differently once the question is framed this way.
- The "cost of the alternative" is wrong. A dismissal can survive a re-add without "a new column on `game_self_removal` or a new table":
  - `game_add_notice` already has one row per (game, account) for every tagged person, and the row is kept after removal (plan-B2a-2 D22; `RecordedGamePlayers.java:100-107`);
  - a `note_dismissed_at` column there, set by `dismissGameTag` and read by `viewerTag`, is about 60 lines with tests;
  - `game_self_removal` only ever holds self-removals, so it is the wrong table.

**Smallest fix.**
- Rename the scenario and both tests to "removed by an organizer and added back". Build the removal through an organizer mutation, as the B2a-2 test does.
- Rewrite Q2 with the organizer-removal and two-call-move case, and the `game_add_notice.note_dismissed_at` alternative priced at about 60 lines.
- Change DC8's "Keeping a dismissal across that needs a new record" to match.

### 2. The `me.guests` scan has no real bound: the stated bound ("guest creation is capped by logGame's 20 per hour") is false

**Attacks:** D13 (the `me.guests` row and "Worst case"); R8; "Privacy and abuse" → "Abuse bounds" ("New guests are capped by `logGame`'s 20 per hour"); DC2.

**Evidence.**
- `addGuestToTeamInstance` creates an `ORGANIZER` guest owned by the caller on any game the caller can update, with no rate limit (`GameParticipantServiceImpl.java:265-287`, owner = `principal.id()` at `:280-281`).
  - No limiter exists anywhere in core except `logGame`, media and links (grep of `RateLimitExceededException(` and `RateLimiter` in `src/main/java`).
  - plan-B2a-2 already records "`addGuestToTeamInstance` has no cap on logged games" (`plan-B2a-2.md:1647`).
- Deleting the game orphans every guest on it, and nothing deletes guests (F3; `GameServiceImpl.deleteGame`, `:556-577`, cascades only the attachments).
- `logGame` alone allows 20 calls an hour × up to 100 new guests (2 sides × `@Size(max = 50)`, `LogGameSideInputGraphQLDto.java:11`), so 2,000 guests an hour.
- D3 makes both `starts_with` and `game_count > 0` Filters. The scan therefore reads every owner row from the cursor until it finds `first + 1` rows that match the prefix and have games. Every orphan, and every guest whose name sorts before the prefix, is read along the way: a heap fetch each, plus two probes for each prefix match.

**What goes wrong.**
1. A script creates a planned game and a team, calls `addGuestToTeamInstance` 200,000 times, then deletes the game.
2. Each `me { guests(search: "zz") { … } }` (or with no search) now walks 200,000 index entries and heap rows to return nothing.
3. `me.guests` has no rate limit and the client calls it debounced on every keystroke. So the account can push repeatable, concurrent full scans onto the shared database.
4. DC2 makes it worse: orphans cannot be removed by any API, so the cost is permanent.

**Smallest fix.**
- Correct D13, R8 and "Abuse bounds": the cost per page is the number of the owner's `ORGANIZER` rows from the cursor to the `first + 1`-th match, and that count is not bounded today.
- Add an owner question (Q5) with these options:
  - (a) Accept it for B2b and cap guest creation in B2c. B2c already moves `addGuestToTeamInstance` into admission (plan-B2a-2 "Not in this pull request"), so the cap could be one shared per-owner hourly cap on new guests, counted with `logGame`'s new guests.
  - (b) Bound the statement now with an inner `LIMIT :scanCap` over the index range. The cost: a page can come back short with `hasNext = true`, and the cursor must carry the last *scanned* key.
- State which option was chosen in DC2 and in the PR description.

### 3. Two pinned schema and plan assertions fail against a correct implementation

**Attacks:** Task 1 `ownedGuests_plan_usesTheOwnerNameIndex_noSort` ("no `Sort` line") and `ownerNameIndex_replacesTheOwnerIndex` (`lower((display_name)::text)`); D3 "Plan expectation".

**Evidence.**
- The `LATERAL` subquery's `count(DISTINCT x.game_id)` is an aggregate with DISTINCT.
  - Since PostgreSQL 16, `enable_presorted_aggregate` is on by default, and the planner feeds such aggregates presorted input.
  - EXPLAIN then shows `Aggregate → Sort (Sort Key: x.game_id) → Append …` inside the nested loop.
  - So "no `Sort` line" anywhere in the plan fails on PostgreSQL 18 even when the page is served in index order.
- `display_name` is `TEXT` (`V1:58`). `pg_get_indexdef` prints `lower(display_name)`; the `::text` cast appears only for `varchar` columns. So the expected text `lower((display_name)::text)` never matches.

**What goes wrong.** A correct Task 1 cannot reach GREEN. The tempting "fixes" are wrong:
- dropping `DISTINCT` breaks `findOwnedGuests_countsTeamAndSinglesGames_eachGameOnce` and double-counts a guest on two teams;
- reading the Sort as "the row comparison is only a Filter" triggers D3's stop rule for nothing.

**Smallest fix.**
- Pin only the outer order:
  - assert no `Sort Key:` line that mentions `lower(`;
  - assert the plan's first data node under `Limit` is the `Nested Loop` over `Index Scan using guest_participant_owner_name_idx`;
  - or `SET LOCAL enable_presorted_aggregate = off` alongside the two `enable_*` settings, with a sentence saying why.
- Change the expected index definition to `(added_by_user_id, source, lower(display_name), id)`.

### 4. DC2's `game_count > 0` filter hides the other filters, so the source-filter mutation can pass

**Attacks:** Task 1 fixtures ("use `JdbcTemplate` for the RSVP-source guest"); `findOwnedGuests_rsvpGuestExcluded`; `findOwnedGuests_onlyTheOwnersOrganizerGuests_…` (owner B's "Al"); the required mutation "Drop `g.source = 'ORGANIZER'`"; design §9 B2b "suggestions exclude RSVP guests".

**Evidence.**
- `OWNED_GUESTS` drops every guest with no game (D3: `AND c.game_count > 0`).
- The plan tells the implementer to hand-build the RSVP guest with `JdbcTemplate`, and nothing says to attach it to a game. A hand-built row with no attachment is excluded by the count, whatever the `source` clause says.
- The same holds for owner B's guest in the owner test, and for every row in the search and limit tests.

**What goes wrong.**
- The reviewer drops `g.source = 'ORGANIZER'`, and `findOwnedGuests_rsvpGuestExcluded` still passes. Design §9's first B2b protection then has no test that fails without it.
- The other way round: an implementer who forgets to attach the main fixtures gets empty results and may "fix" the query.
- At integration level, no `me.guests` test covers an RSVP guest at all.

**Smallest fix.**
- Add a Task 1 fixture rule: every guest is attached to at least one game (a team row or a singles row) unless the test is about having no games. That includes the RSVP guest, attached with an `individual_participant` row.
- Add `// fixture: on a game` to `findOwnedGuests_rsvpGuestExcluded` and to the owner test.
- Optionally add an integration guard: an RSVP +1 on a group occurrence that the same user RSVPed is not listed by `me.guests`.

---

## Minor

### 5. Several "guards" cannot pass before their task, so real protections get no `catches:` and no mutation

**Attacks:** TDD constraint ("a test that passes before the change is a guard … its passing run is recorded").

**Evidence.** These need schema or code that their own task adds:
- Task 2: `guests_addedWithAddGuestToTeamInstanceOnAPlannedGame_listed` and `guests_addedByIsTheOwner` (`me.guests` does not exist yet).
- Task 3:
  - `logGame_reusedGuestsInDoubles_countTowardTheSideSize` and `logGame_reusedGuest_nobodyNotified` (`guestId` is an unknown input field before Task 3);
  - `stripNames_keepsTheGuestId` (the three-argument `GamePlayerRequest` does not compile).
- Task 5: `friendLeaves_noteGone` and `movedBetweenTeamsInOneBatch_noteKept` (`viewerTag` does not exist).
- `logGame_guestIdAndNewGuestNameTogether_oneOfRefused` does pass before Task 3, but for the wrong reason: the unknown field `guestId` is a validation error. It proves nothing about `@oneOf`.
- `guests_signedOut_topLevelError_noServiceCall` cannot catch a missing `@PreAuthorize` on `guests`, because `me` refuses first (`UserController.java:69-74`).

**Scenario.** The doubles cap on reused guests and "reused guests are never tagged" are real protections. Labelled as guards, they get no `catches:` and are never mutation-checked.

**Fix.**
- Relabel them as RED tests with `catches:` lines. For example, "reused guest not counted in `requireFormat`" for the doubles test, and "guest id passed to `recordedGamePlayers.added`" for the notification test.
- Make the `@oneOf` guard assert the oneOf-specific message.
- Note that the signed-out case is enforced by `me`.

### 6. An offset cursor (and possibly an undecodable one) reaches the service as something D4 does not handle

**Attacks:** D4 "Cursor checks"; D7 row "Invalid cursor".

**Evidence.**
- Spring GraphQL's `ScrollPositionCursorStrategy` decodes both `K_`-prefixed (keyset) and `O_`-prefixed (offset) cursors. A client can send `after` = base64 of `O_5`, and the resolver hands the controller an `OffsetScrollPosition`.
- D4 speaks only of "keys" and "backward". A cast to `KeysetScrollPosition` throws `ClassCastException`, which becomes INTERNAL_ERROR.
- Whether Spring's own decode failure is an `IllegalArgumentException`, which maps to BAD_REQUEST (`GraphQLExceptionAdvice.java:88-97`), or an `IllegalStateException`, which maps to an internal error, is unverified. D7 already hedges on this.

**Fix.**
- D4: "anything that is not a `KeysetScrollPosition`, or a backward one → `IllegalArgumentException("Invalid cursor.")`".
- Add `offsetCursor_invalidCursor` to `GuestServiceImplTest`.
- In `GuestControllerGraphQlTest`, send a non-base64 `after` and pin the classification the client will see.

### 7. Test mechanics that are not specified

**Attacks:** Task 6 `dismissRacingRemoval_noDeadlock_dismissSucceeds_noTagLeft` and `dismiss_setsDismissedAtAndAudit_thenZeroRowsOnTheSecondCall`.

**Evidence and fix.**
- **The race test** must commit only after the dismiss is actually blocked. Otherwise it passes without a race.
  - The existing helper is `GameRowLockGate.awaitWaiterOn(sqlFragment)` (`GameRowLockGate.java:158`). The B2a-2 review's finding 2 was exactly a wrong fragment.
  - Name the fragment: the Hibernate bulk update renders `update game_tag`. Say that the test waits on it with the gate before committing.
- **The repository test.** A `@Modifying` update without `clearAutomatically` leaves any loaded `GameTag` stale in a `@DataJpaTest`. Read `dismissed_at`, `last_modified_by` and `last_modified_date` back with `JdbcTemplate`, or clear the entity manager first.

### 8. SDL text on shared types promises a rule B3 cannot keep

**Attacks:** "GraphQL schema diff" B2b-1 (`GamePlayerInput.guestId` description; the `GuestParticipant` description).

**Evidence.**
- `GamePlayerInput` is also B3's `RecordGameSideInput.players`, "the side's final roster" (design §5).
- On a planned game, guests added by an editor are owned by that editor (`GameParticipantServiceImpl.java:280-281`). An owner recording the result must name those guests to keep them.
- With the plan's wording, "Any id that is not one of your guests returns `InvalidInputError GUEST_NOT_FOUND`", B3 either breaks the documented contract or cannot keep them.
- The new `GuestParticipant` description ("addedBy … the only one who can reuse it") is also untrue for RSVP +1s: nobody can reuse those.

**Fix.**
- Say "In `logGame`, any id that is not one of your guests …".
- Say "… the only one who can reuse it; +1s from group sign-ups cannot be reused".
- Add a line to "Not in this pull request": B3 must accept a `guestId` already on the game being recorded.

### 9. Two privacy claims overstate what holds

**Attacks:** "Privacy and abuse" ("Guest ids are public … reveals nothing new"); "Found, not fixed" (`gameCount` "is a count only").

**Evidence and scenario.**
- **`gameCount` and DC2 together reveal whether a game the caller can no longer open still exists.**
  1. Editor E adds guest Kim to owner O's game (E owns Kim).
  2. O removes E as an editor and makes the game PRIVATE.
  3. E's `me.guests` still counts the game. When O deletes it, or removes Kim, the count drops; if it was Kim's only game, Kim disappears.
  4. That is an existence signal about a game E cannot read, which is one of the brief's enumeration items.
- **Reuse links games together.** Before B2b, each logged game had its own guest row. After reuse, any viewer of two games sees the same guest id on both, so the claim "reveals nothing new" is not accurate.

**Fix.** Reword both passages to state the actual exposure, and mark it accepted (design O3 wants reuse). If it is not accepted, the option is to count only games the owner can still read, which costs a read check per game and is out of scope for B2b.

### 10. D9 and D8 signatures are incomplete

**Attacks:** D9 code block; D13 "one … query per request".

**Evidence and fix.**
- `addedBy(List<GameTagGraphQLDto> tags)` has no `@ContextValue(required = false) PlaygroundPrincipal` and no `BlockedUserContext` parameter, although steps 2 and 3 use both. The batch mappings it copies take them (`GameRecordingController.java:113-117`).
- D9 does not say what a null context means. It can only be null for anonymous callers, who never reach a tag, but the unit test needs a rule. Write it as "null context → no block filter".
- A `@BatchMapping` runs once per dispatch level, not once per request. Say "one per batch dispatch". It still never runs once per row.

### 11. The `dismissGameTag` description is untrue for a link viewer

**Attacks:** `schema.graphqls` doc ("GameNotFoundError when the game does not exist or you cannot see it"); D10 step 2.

**Evidence.** `gameService.isReadable(game, principal)` passes `linkAccess = false` (`GameServiceImpl.java:225-227`). A signed-in viewer who opened a PUBLIC logged game through its link can see it, but `dismissGameTag` answers `GameNotFoundError`. This is harmless (they have no note), but the doc is false.

**Fix.** "… or you can open it only through its link."

### 12. Citation nits

- **F6's count is right, but its file list is not.** There are 8 `GamePlayerRequest` constructor calls:
  - two in main code (the converter `:90`, `stripNames` `:256`);
  - three in `GameRecordingControllerGraphQlTest` (`:120`, `:121`, `:329`);
  - three in `GameRecordingServiceImplTest` (`:708`, `:916`, `:920`).

  F6 names `AbstractGameRecordingIntegrationTest` among them, but that file has none. It builds GraphQL text through `LogPlayer` (`:27`), which Task 3 changes separately.
- **Global Constraints** say range errors are BAD_REQUEST "as user search does today". User search validates neither `first` nor its query (`UserController.java:115-128`). Drop the comparison.

---

## Checked and sound

**Findings F1–F5, F7, F8 and F10–F16 match the code.**
- `guest_participant` DDL and index (`V1:56-70`).
- The `team_instance_guests` PK is per team; `individual_participant_game_guest_uq` covers singles (`V1:404-448`).
- Guests are created only at `GameParticipantServiceImpl` `:239` / `:281` and `GameRecordingServiceImpl.saveGuest` (`:396-402`), and nothing deletes them.
- `GuestParticipant` has no `equals`/`hashCode`, and `TeamInstance.guests` is a plain `@ManyToMany` `Set` (`:57-62`).
- The `logGame` order is exactly as F5 states (`GameRecordingServiceImpl.java:147-193`).
- The controller's error mapping (`GameRecordingController.java:69-98`).
- `game_tag` DDL. `RecordedGamePlayers.left` deletes tags (`:67-78`); `added` tags every joined account except the actor and notifies only first-timers (`:91-110`).
- `KeysetWindows` TRACE-logs cursor values (`:56-60`, `:125`).
- `GameController.edgeDistance` (`:202-209`).
- The `cancelGame` read check (`GameLifecycleServiceImpl.java:198-205`).
- `selfRemovedUsers` is gated on recording, with no query for anonymous viewers, and redacts to id-only users (`GameParticipantController.java:619-663`; `BlockedUserRedaction.java:10-17`).
- The `GuestParticipantGraphQLDto` record and its converter registration (`WebConfiguration.java:219`).
- `GraphQLExceptionAdvice` maps `IllegalArgumentException` and `ConstraintViolationException` to BAD_REQUEST.

**Nothing B2b adds already exists under another name.** There is no existing `GuestService`, `GameTagService`, `OwnedGuest*` or `DismissGameTag*` class, and no `GameTag`, `OwnedGuest`, `viewerTag` or `guests(` in the SDL.

**No existing input takes a guest id, and there is no `node(id)` query.** So D6's owner- and source-scoped lookup is the only way to reuse a guest.

**`logGame` check order (D6).**
- Duplicates are checked before any read, and account 7 and guest 7 are kept in separate sets.
- The guest lookup runs after the rate limit and before the account checks.
- A refused call never counts toward the limit, because the limit counts saved logged games (`:206-213`).
- A replay is answered as before.
- Missing, foreign and RSVP ids fail the same single query, with the same field, code and fixed message.
- The timing difference between a foreign and a missing id is one heap fetch, which is not measurable over the network.
- Mixing `guestId` with `userId` or `newGuestName` on one player is refused by `@oneOf` (`game.graphqls:1047`).
- The same guest on both sides, or twice on one side, gets `DUPLICATE_PLAYER` before any write. Without that check, singles would reach the unique index and answer 500, and teams would save or silently drop the duplicate.
- A `guestId` plus a `newGuestName` with the same name makes two distinct guests. That is acceptable: the server cannot tell the people apart, and the client follow-up already avoids offering a guest twice.

**Races.**
- Two `logGame` calls reusing one guest insert into different teams or games. The FK takes `FOR KEY SHARE` on the guest row, so the calls do not conflict.
- Reusing a guest while its last game is deleted: the delete removes only attachments, so it is safe.
- A dismiss takes only its own `game_tag` row lock. Removal paths take the game lock and then delete tags, so there is no cycle.
- Under READ COMMITTED, a dismiss that waits on a tag row being deleted re-checks it, updates 0 rows and succeeds.
- A dismiss that runs before the tag exists updates nothing, and the new tag is undismissed, which is acceptable.
- Data fetchers run in their own transactions (`applicationTaskExecutor`, plan-B2a-2 `:1656`), so the response's `viewerTag` reads committed state.

**Batching.**
- `viewerTag` costs one `game_tag` query, served by the `(game_id, user_id)` PK, only for recorded games and never for anonymous viewers.
- `addedBy` costs one `getUsers` call. The block set covers both directions (`BlockedUserContextImpl.java:51-58`).
- `me.guests` is one statement, and the guest list in `logGame` is bounded at 100 ids.

**Keyset SQL.**
- In a btree, a row comparison on index columns 3–4, after equality on columns 1–2, can be an Index Cond.
- The query expression `lower(display_name)` matches the index expression.
- Selecting `sortName` from the database avoids differences between Java and database lowercasing.
- `starts_with` treats `%` and `_` literally.

**Departures from the design.**
- DC1, DC5, DC6, DC7 and DC10 are sound.
- DC3's reasoning is correct: an id-only redaction would make the client's `displayName` selection fail.
- DC9 is correctly a guard.
- DC2 is sound as product logic, subject to finding 2.

**The PR split.**
- B2b-1 and B2b-2 share no code, and each leaves `main` working.
- `SchemaConventionsTest` will accept `DismissGameTagResult`: it has an Error member and resolves through `DismissGameTagResponseGraphQLDto`.
- Both new derived names pass `RepositoryQueryNamingConventionsTest`. `addedByUserId` and `source` are plain properties, and `Id_UserId` / `Id_GameId` step into the `@EmbeddedId`.

**Errors and enumeration.**
- `dismissGameTag` answers a missing game and an unreadable one alike. Its timing differs, as `cancelGame`'s does, and that reveals nothing new: game ids are sequential, and `game(id)` already tells a missing game from a forbidden one (listed in "Found, not fixed").
- `viewerTag` and `addedBy` are visible only to the tagged person. No other player, organizer, link viewer or anonymous caller learns who added whom.

---

## Re-check of the revision

Scope: plan-B2b.md Revision 2 (three PRs, "Review response" table), judged by the plan text each row points to and re-verified against the code. Only new material was attacked.

### Status of the original findings

| # | Status | Where it is closed (plan text read, not the row) |
|---|---|---|
| 1 | Closed | Review Focus 5, D9, the D10 viewer table, D13, Q2; Task 6 `organizerRemovesAndReAdds_neverDismissed_…` and `managerTaggedThenRemovesAndReAddsThemselves_noNote`; Task 7 `organizerRemovesAndReAdds_dismissed_staysDismissed` and the third mutation. The impossible "friend leaves and is re-added" tests are gone. |
| 2 | Closed by ruling | D6 states the true worst case and accepts it; DC1 moves the count above the `LIMIT` so only the existence probe runs per scanned row; R8 and "Not in this pull request" carry the B2c guest-creation cap. |
| 3 | Closed | Task 1 `ownedGuests_genericPlan_walksTheOwnerNameIndex`: `EXPLAIN (GENERIC_PLAN, COSTS OFF)` from the constants, no `Sort Key:` containing `lower(` or `sort_name`, the aggregate's `game_id` Sort explicitly allowed, `ROW(lower(display_name), id) >` in the Index Cond. `ownerNameIndex_replacesTheOwnerIndex` expects no cast. Both expectations hold for a `TEXT` column (`V1:58`). |
| 4 | Closed | Task 1 "Fixture rule" (every guest on a game, one passing guest per exclusion test), the RSVP guest on a singles game, a separate `guestOnNoGame_excluded` test, and six required mutations, one per filter. |
| 5 | Closed | Global Constraints (a test that cannot compile or resolve before its task is RED); Tasks 2, 4 and 6 relabelled with `catches:`; the `@oneOf` test asserts the oneOf message; Task 4 mutations 3 and 4; the signed-out case is noted as enforced by `me`. |
| 6 | Closed | D4 (anything but an initial or forward `{name, id}` keyset is "Invalid cursor."); `offsetPosition_invalidCursor_noQuery`, `guests_offsetCursor_badRequest`, `guests_afterNotBase64_classificationPinned`; the second Task 2 mutation. |
| 7 | Closed | Task 7 races use `GameRowLockGate.holding`, the deletion race waits on `awaitWaiterOn("update game_add_notice")`, Step 3 confirms the rendered SQL, and repository read-back is by `JdbcTemplate`. |
| 8 | Closed | SDL B2b-2 `guestId` says "In logGame"; the `GuestParticipant` description excludes group +1s; "Not in this pull request" has the B3 line. |
| 9 | Closed | "Privacy and abuse" states the `gameCount` existence signal and the reuse linkage, each accepted; B2c revisits `gameCount`. |
| 10 | Closed | D11 has the full signature and "null context → no filter"; D15 says one query per batch dispatch. |
| 11 | Closed | SDL `dismissGameTag`, D8 and D12 step 2 name link-only access; test `dismissOnAPublicGameOpenedOnlyByLink_gameNotFound`. |
| 12 | Closed | F6 file list and F16 corrected. |

### The new dismissal design: what holds

- **Every tag has a notice, and no path deletes a notice while a tag remains.** This is true of the code.
  - The only writers of `game_tag` and `game_add_notice` are `RecordedGamePlayers.java:97-107`. They are reached from `GameRecordingServiceImpl.java:187` and `UserRosterCommands.java:326`, and `added` writes the tag and any missing notice in the same call.
  - The only code delete is `gameTagRepository.deleteForGameAndUsers` (`RecordedGamePlayers.java:74`), and it deletes tags only.
  - Both tables cascade on game and on user (`V1:462-463`, `:492-493`), so a cascade removes the tag together with its notice.
  - `GameAddNotice` is only ever persisted new (`Persistable`, `isNew`). Nothing merges a loaded notice, so adding the `noteDismissedAt` field cannot overwrite a dismissal by dirty checking.
- **The once-per-game notification rule is unchanged.** `findUserIdsInGame` reads only `user_id`, and notices are never deleted. The new nullable column is written as NULL at insert.
- **`viewerTag` is still one query per batch dispatch.** It is one statement over `game_tag_user_game_idx`, with a `game_add_notice_pkey` probe per tag inside the same statement. Only recorded games are passed (`GameGraphQLDto.getRecording()` exists, `:188`), and anonymous viewers cost no query.
- **The viewer table for callers who are on the game is right:** the tagged person, the adder (`game_tag_not_self`), other players, link viewers, signed-out viewers, a self-removed person, and a manager re-adding themselves.
- **The deletion race is right.** The dismiss holds no lock before its update, the cascade locks the notice row, and the waiting update re-checks and writes 0 rows. There is no cycle.
- **The PR re-cut is sound.**
  - B2b-1 consumes nothing from later PRs.
  - B2b-2 uses `GuestParticipantRepositoryTest` and `GuestReuseIntegrationTest`, which B2b-1 creates.
  - B2b-3 depends only on B2a-2 code.
  - Each PR leaves `main` building and passing on its own. The index swap ships with its only reader.

### New findings

#### N1. A removed non-manager cannot pass `dismissGameTag`'s read check, so D9's "stale page" claim, part of D14, and two Task 7 tests are false (MAJOR)

**Attacks:** D9 last bullet ("A stale page that dismisses after an organizer's removal still holds for a later re-add"); D14 "Racing a re-add" ("If the dismiss runs while the re-add is uncommitted, it updates the existing notice row") and "Racing the very first add" ("updates 0 rows and succeeds"); Task 7 `dismissAfterBeingRemoved_thenReAdded_staysDismissed` and `dismissRacingReAdd_doesNotWait_reAddedNoteShowsDismissed`; the "Review response" Db 6 row.

**Evidence.**
- D12 step 2 refuses with `GameNotFoundException` unless `gameService.isReadable(game, principal)` holds, and that check passes `linkAccess = false` (`GameServiceImpl.java:225-227`).
- Tags exist only on recorded games. `resultRecordedAt` is set only by `logGame` (`GameRecordingServiceImpl.java:336`, the only `setResultRecordedAt` call), so every tagged game today is a LOGGED game.
- For a game that is not PLANNED, the policy lets a plain user read only with `link_access == true` (`cerbos/policies/game.yaml:15-25`). Otherwise read needs a derived role: owner, editor, participant, invitee, group or league (`:39-50`; `derived_roles_game.yaml`). Logged games are standalone (D12), so the group and league roles never apply.
- A friend an organizer removed is no longer in `game_participant_ids`. Unless they are an editor, they cannot read the game here, and the dismiss answers `GameNotFoundError` without writing anything.
- The same applies to a dismiss that runs while a re-add or a first add is uncommitted: the caller is not yet a participant in the committed state.

**Scenario.**
1. `dismissAfterBeingRemoved_thenReAdded_staysDismissed`: owner adds F; owner removes F; F dismisses from a stale page and gets `GameNotFoundError`; owner adds F back. `viewerTag.dismissed` is false, so the test fails against the plan's own D12.
2. `dismissRacingReAdd_doesNotWait_reAddedNoteShowsDismissed`: F has been removed, and the gate holds the uncommitted re-add. F's dismiss returns `GameNotFoundError` immediately, and after the commit `dismissed` is false. The test fails.

The implementer is then stuck between the tests and `dismiss_unreadableGame_sameGameNotFound_noUpdate`. The tempting fix is to skip `isReadable` when the caller has a notice row, which would be a silent product change.

The production behaviour is acceptable. The client refreshes on `GameNotFoundError` (Client follow-up), and the person saw no note while they were off the game. What is wrong is the plan text and the two tests.

**Smallest fix.**
- **D9 last bullet.** Replace it with: "A dismissal needs no current tag, but it needs read access. A removed manager (who keeps read access as an editor) can still dismiss, and it holds for a later re-add. A removed non-manager gets `GameNotFoundError` and nothing is written."
- **D14.**
  - "Racing a re-add" holds only for a caller who keeps read access.
  - For "Racing the very first add", say the caller gets `GameNotFoundError`, which is unreachable from a real page.
- **Task 7 tests.**
  - In both tests, promote F to editor before the removal, using the existing `promote` helper. `managerTaggedThenRemovesAndReAddsThemselves_noNote` already relies on editor status surviving a roster removal.
  - Add `dismissAfterBeingRemoved_notAManager_gameNotFound_reAddShowsTheNote`, which pins the refusal.
- **Review response.** Correct the Db 6 row to match.

#### N2. B2b-1's SDL describes `guestId` and `logGame` reuse that do not exist until B2b-2 (MINOR)

**Attacks:** "GraphQL schema diff" B2b-1, the `GuestParticipant` description ("Only that account can reuse it in logGame") and `CurrentUser.guests` ("to reuse in logGame with GamePlayerInput.guestId").

**Evidence.** `GamePlayerInput.guestId` is added only in B2b-2 (Task 4). The client follow-up itself says nothing can use `me.guests` until then, but the client syncs the schema after B2b-1, and the docs then name a field that is not in it. Also, "Behaviour changes" lists "A guest whose only game was deleted is no longer offered" under B2b-2, although that filter ships in B2b-1.

**Smallest fix.**
- In B2b-1, describe `guests` as "Your guests, sorted by name …" without the `logGame` sentence.
- Move the two reuse sentences into B2b-2's SDL diff as description edits.
- Move the deleted-game bullet to B2b-1's behaviour changes.

#### N3. The native-query fallback for `findViewerTags` is not specified well enough to build (MINOR)

**Attacks:** "Could not be determined", the last bullet ("If not, use a native query with the same shape").

**Evidence.**
- `ViewerTagRow` is a record with `Instant` components.
- No repository in this codebase maps a native `timestamptz` into a record or into an `Instant` projection getter. The one `Instant` projection, `GameAuthRow.getResultRecordedAt`, comes from JPQL (`GameRepository.java:86-88`).
- F17 covers native alias case only, not value types. Hibernate's default Java type for a native `timestamptz` column is not guaranteed to be `Instant`, so "the same shape" may fail at constructor or proxy resolution.
- The fallback is unlikely to be needed: Hibernate 6+ supports ad hoc entity joins in constructor expressions.

**Smallest fix.** Name a JPQL fallback instead of a native one: `left join GameAddNotice n on n.id = t.id` (both use `GameUserId`), or a scalar subquery `(select n.noteDismissedAt from GameAddNotice n where n.id = t.id)` in the constructor. If native stays, specify an interface projection with `Instant` getters and a `GameTagRepositoryTest` assertion on the value types.

### Contradictions between sections

- **D9 and D14 against D12 step 2, and the Db 6 row:** this is N1.
- **SDL B2b-1 against the PR order and the client follow-up:** this is N2.
- **No other contradiction found.** These agree with each other: D13, the D10 table, the SDL `GameTag.dismissed` text ("also if you are removed and added back", true for anyone who dismissed while on the game), the Behaviour changes for B2b-3, Q2 and the Task 6 and 7 mutations.

### Verdict

Not ready to build as written. N1 is a text and test fix of about ten lines to D9, D14, two Task 7 tests and one Review response row. Once that is made, B2b is ready to build. N2 and N3 can be fixed at the same time or during the tasks.
