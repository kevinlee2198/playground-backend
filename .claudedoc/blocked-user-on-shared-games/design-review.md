# Blocked users on shared games: adversarial review of design.md

Reviewed `design.md` (577 lines) against backend `main` `7fa12d13` (worktree `playground-backend-blocked`), client `main` `c4cdb32`, client `feat/0109-w2a-log-a-game` and backend `feat/0109-b2b2-guest-reuse-logging`. Libraries read from the Gradle cache: spring-graphql 2.1.0, graphql-java 26.1, spring-data-commons 4.2.0 and spring-data-jpa 4.2.0 (the versions `spring-boot-dependencies-4.2.0.pom` pins, lines 63 and 197). There are no source jars, so these were read as bytecode with `javap`. The client's own graphql-js (16.12.0) and json-to-graphql-query were run with `node` against the committed `schema.graphqls`. No Gradle, no npm.

Grades: **Blocker**: must change before planning. **Major**: wrong under realistic use, or a claim the plan depends on is false. **Minor**: worth fixing while planning.

Summary: 1 Blocker, 4 Major, 3 Minor.

---

## Findings

### 1. A hidden team member cannot be removed by an organizer they blocked, and anyone can use this to hold a seat (Blocker)

**Hits:** D2 ("what identifies the entry… nothing needs to"), D10, D11, Q2 and its default, F1 (deferred).

**Evidence**
- A self-join checks no block. `UserRosterCommands.addedBySomeoneElse` (`UserRosterCommands.java:493-499`) removes the caller from the set that `refuseMissingOrBlocked` (`:479-491`) checks. `DirectAddAdmissionIntegrationTest.accountThatBlockedTheOwner_selfJoinsThePublicGame_succeeds` (`:351`) pins this.
- After B1, a member who blocked the owner reaches the owner as a `HiddenUser` with no id (D2). The client offers no remove control on it (D13).
- `removeUserFromTeamInstance(s)` take an account id the owner never receives (D11).
- B2 makes every replace by the owner keep the member (D10).
- The hidden member counts toward `maxTeamSize` (D10 "Consequences"; `admitToRecordedTeams` `:453-462`; `addUserToTeamInstance`'s capped insert, `GameParticipantServiceImpl.java:978-984`).
- W2a's design promises the logger "remove anyone (always confirmed, §8.4)" (client-w2a `.claudedoc/0109-log-played-game/design.md:1331`). That stops being true for hidden members.

**Scenario.** X self-joins team Away on O's PUBLIC planned game, then blocks O. Blocking after joining is always possible, so F1's "refuse self-join" would not prevent this. On O's game page X is "Hidden player": no link, no remove control, no id.
- If O replaces the roster, B2 keeps X.
- If O has no editor, nobody can remove X. The only route left is to delete the whole team (`removeGameParticipant` with `teamInstance`), and X self-joins again.
- With a few accounts the same person can fill every open seat of any public game. That makes the game impossible to join, and its owner cannot fix it.
- The design ends up with exactly "someone on a game that nobody can remove".

**Smallest fix**
1. Change Q2's default to **yes** and give organizers a handle in B1, not later. Either of these is enough:
   - (a) §5's opaque per-(viewer, team) `HiddenUser.id`, plus a `hiddenUserIds` arm on `RemoveUsersFromTeamInstanceInput`. About 150 lines, already designed.
   - (b) Cheaper: a mutation `removeHiddenMembersFromTeamInstance(teamInstanceId)`, for organizers only, that removes every member hidden from the caller on that team. No token and no secret. It is enough while a team rarely has more than one hidden member.
2. Ask the owner Q2 again, with this scenario in front of them.
3. Move F1 into the owner questions as a companion to Q1, not a follow-up. Note that it does not close this hole on its own.

### 2. C1 misses a fourth `roster` selection, and nothing would catch it, so after B1 "Add team" fails for every user (Major)

**Hits:** D13 ("The three response selections in `participant-actions.ts`"), D14 ("Neither repository's `main` is broken at any point"), E12, C2 ("If one shows up, C1 missed a selection").

**Evidence**
- `src/app/[locale]/game/participant-actions.ts` selects `roster` four times, at `:50`, `:161`, `:206` and `:248`.
  - `:50` is `addTeamParticipant` (`addGameParticipant` → `participant { … on TeamInstance { roster { id displayName } } }`). D13 lists only `updateTeamParticipant`, `joinTeam` and `leaveTeam`.
- `__tests__/[locale]/game/participant-actions.test.ts` does not use `__tests__/helpers/schema-contract.ts`. Only the eight test files listed by `grep -rln schema-contract __tests__` do.
  - So C2's sync turns up nothing in this file, and the safety net the design relies on does not cover it.

**Scenario.** C1 merges with three of the four selections changed, then B1 merges. Every `addTeamParticipant` call now fails validation ("Cannot query field 'id' on type 'RosterMember'"). The request is rejected before it runs, for every user, blocked or not, and the add-team form reports failure. The contract tests stay green.

**Smallest fix**
- Name all four selections in D13.
- In C1, add `validateOperation` tests for the four `participant-actions.ts` selections, so C2's check covers them.
- Make "`grep -rn 'roster' src`: every hit uses `__on`" a C1 exit check.

### 3. D2's privacy argument does not hold where it matters; on singles games, C1 shows the hidden person's name next to "Hidden player" (Major)

**Hits:** D2 (whole rationale), D7, D13 (`game-stats.tsx` bullet), D17 last row, F2–F5.

**Evidence**
- **Stat rows on the same page.** `src/app/[locale]/game/[id]/page.tsx:176-185` and `:278-284` query `basketballStats`/`tennisStats`/… with `user: userRefFragment`, which is the full id, username and name. E11 confirms the backend returns them in a block.
  - For a game without teams, `groupByTeam` puts **all** rows into the fallback group (`src/components/game/game-stats.tsx:84-101`, `stats: allStats`).
  - `tennis-stats-table.tsx:263` renders `user.displayName`.
  - So on a tennis or pickleball singles game with stats, C1 shows "Hidden player" in the participant list and the person's real name in the stats table just below. D13's "Their rows then match no team group and are not shown" is true only for team games. Even there, the rows (id and name) are in the RSC payload sent to the browser.
  - The `gameEvents` subscription carries `BasketballStatsSavedEvent.basketballStats.user` the same way (`use-game-subscription.ts`).
- **Anonymous view.** D7 and the interceptor (`AuthenticationGraphQlInterceptor.java:80-87`: no context for anonymous HTTP) mean that a blocked person who signs out sees every PUBLIC game, Discover included, with full ids. F2 and F4 do not change that.
- **Other fields on the same game.** `Game.members` (`GameMember.user`, which includes the owner) and `GameResult.reportedBy`/`confirmedBy` return full users.
- **Guest reuse (B2b-2, in flight).** A guest can be reused only by its adder, and its `id` is stable across games (backend-b2b `game.graphqls` diff on `GuestParticipant` and `GamePlayerInput.guestId`). A blocked viewer sees `addedBy: null` but can link the blocker's logged games through the guest id. That is the "linking across games" D2 says a hidden slot prevents.

**Why it matters.** D2's cost is real: finding 1, B2 and keys by index. Its benefit (no linking, no id for the blocked viewer) is mostly not delivered until F2–F5 land, and the anonymous view is never closed. The design presents D2 as closing the leak ("That closes the profile-picture and follower-count leak too"), and the singles stats table contradicts that within the same PR series.

**Smallest fix**
- In C1, pass the stats table only rows whose `user.id` belongs to a visible participant, in both the team groups and the fallback group. This stops the on-screen contradiction.
- In B1, or in a B1b that lands before C2, leave out `*Stats` rows of a hidden user when they are read through `gameIds` (F3, narrowed to "on a shared game").
- In D2, replace "closes the leak" with an honest residual list: the anonymous view, `Game.members`, guest ids and the F2–F5 items. Then reweigh D2 against finding 1. If the owner keeps D2, option (a) in finding 1 gives the organizer a handle without giving the blocked viewer a cross-game key.

### 4. B2's "keep hidden members" rule has holes: explicit `userIds: null`, unlocked league and group rosters, and no caller (Major)

**Hits:** D10, D14 step 4, D15.

**Evidence**
- **Explicit `userIds: null`.** `UserRosterCommands.updateTeamInstance` sends a present-but-null `userIds` straight to `gameParticipantService.updateTeamInstance` (`UserRosterCommands.java:206-208`). That calls `callIfNotOmitted(request.getUserIds(), …, Set.of())` (`GameParticipantServiceImpl.java:601-606`), which **clears the roster**.
  - In the batch, `updateTeamInstances` runs `lockedTeamAdds` only when some request has a *present* list (`:235`).
  - D10 places the rule "before admission", which these paths skip. An explicit null still removes hidden members, with no admission and no error.
- **"After the locked roster is read" holds only for standalone games.** For league and group games, `lockedGame` returns `locked == null` (`:354-357`), and `lockedTeamAdds` uses `team.rosterUserIds()` read before any lock (`:265`).
  - League and group games are where P12 puts people in a block on one roster on purpose (E14), so most hidden members will be there.
  - Two admins: A has no block and removes X by omission. B is in a block with X, read the roster before A committed, and replaces. B's `kept = {X}` puts X back.
- **No caller.** The client never sends `userIds` on an update (E8, verified: `updateTeamParticipant` has no caller). W2a adds players with `addUsersToTeamInstance` (client-w2a design `:1169`) and never replaces. D14 itself calls the crash B2 prevents "latent".
- **Semantics.** `userIds` stops meaning "the roster after the update" and starts meaning "the roster after the update, as far as this caller can see". That rule depends on the caller and is documented in one sentence on an input. It also makes finding 1 permanent.

**Smallest fix**
- Take B2 out of this series. Decide it together with Q2 (finding 1), when the first replace-style caller is designed.
- If it stays, D10 must:
  - apply the rule to explicit null and to the batch null case;
  - compute `kept` from a roster read under the same lock as the write, or state that league and group rosters are last-write-wins and accept a resurrected member.
- Simpler alternative: refuse a replace that would drop a member hidden from the caller (`InvalidInputError HIDDEN_MEMBER`, no id), and let removal go through finding 1's handle.

### 5. The owner questions skip the decisions the design actually depends on (Major)

**Hits:** §4 Q1–Q3, D2, D5.

**Evidence and scenario**
- **D2 reverses a pinned earlier decision without asking.** `GameHistoryPrivacyIntegrationTest.acrossABlock_readThroughARoster_sameAsWithoutTheBlock` (`:97-122`, added in #190) asserts that a blocked person's `User` is readable through a roster. Whether a hidden entry carries a handle decides finding 1, B2 and keys. Q1 asks "slot or nothing", which is not this decision.
- **Q3 assumes the blocker "loses nothing because they have `blockedUsers`".** Consider a league admin who blocked two players. P12 puts them on league teams, and `LeaguePlayer.user`/`LeagueTeam` show them in full (SHOWN). The admin's own game pages show two indistinguishable "Hidden player" entries, so the admin cannot tell which blocked player is on which side, or check a lineup.
- **F1 is the attack vector** (investigation §4) and is listed as a follow-up, although finding 1 depends on it.

**Smallest fix.** Ask three questions in place of or alongside Q2/Q3:
- (i) "May an organizer remove a player hidden from them?" Default yes (finding 1).
- (ii) "Should a person you blocked appear to *you* by name on games you organize?" Default: yes, for organizers only. It reveals nothing to the blocked side, and it is what Q3's option was trying to reach.
- (iii) F1, asked together with Q1.

Keep Q1 as is.

### 6. D8's guard checks the schema, not behaviour; "SHOWN" is the easy way out, and one entry contradicts itself (Minor)

**Hits:** D8, D17.

**Evidence**
- Test 1 passes for any new `User` field classified `SHOWN`, which is ~65 of the 82 entries.
- Tests 2–5 check types only. A future `PLAYER_SLOT` or `NULL_WHEN_HIDDEN` field whose resolver forgets `HiddenUsers` passes every test. After B1 that is a leak, not a crash, because the id-only builder is gone.
- Test 6 ("contains 'in a block'") is satisfied by the text alone.
- `UserEdge.node` is classified `NOT_REACHABLE_IN_A_BLOCK`, but the same bullet says `blockedUsers` returns it on purpose. By the design's own rule that entry is `SHOWN`.
- A field typed by an interface that `User` implements is not detected: `Edge.node: Node!` (`schema.graphqls:27-30`). It is abstract today, but a future `interface Person`/`Actor` would slip through.
- `extend type` fields and interface fields *are* covered, because the test reads `graphQlSource.schema()` (merged) through `GraphQLFieldsContainer`, as `ReadGatedFields` does (`SchemaConventionsTest.java:156-180`).
- The count today is **82**, not 84. graphql-js over the concatenated SDL finds 82 fields.

**Smallest fix**
- Reclassify `UserEdge.node` as `SHOWN`.
- Extend test 1 to fields whose unwrapped type is an interface `User` implements.
- Pair each non-`SHOWN` entry with the behavioural test that pins it (D18 already has one per field), for example by making the map's value a record `(BlockTreatment, String pinningTest)`. A reviewer can then see that a new entry came with a test.
- Accept that `SHOWN` is a backlog, not a guard, and say so in the failure message.

### 7. Overlap with work in flight: where the conflicts are and the cheapest order (Minor)

**Hits:** D12, D14 "Coordination".

**Backend `feat/0109-b2b2-guest-reuse-logging`** (2 commits plus uncommitted `GameRecordingServiceImpl`):
- It edits the `GuestParticipant` description in `game.graphqls` (`:228-230`, adding the "Only that account can reuse it…" line). D3 rewrites the same description and the `addedBy` line, so there is a **textual conflict** on the same three lines.
- It edits `GameRecordingControllerGraphQlTest` (`:117-120`, `:326-395`). B1 rewrites `recording_recordedBy_blockedUser_isRedactedToId` (`:419-442`). Separate hunks; git merges them.
- `AbstractGameRecordingIntegrationTest.LogPlayer` gains a field. The investigation test uses only the `named`/`me`/`guest` helpers, so it compiles either way.
- B2b-3 (`GameTag.addedBy`, not built) must call `HiddenUsers.shown` (D12).
- **Order:** B2b-2 → B1 → B2b-3. B1 rebases over one description conflict, and B2b-3 is written against `HiddenUsers` instead of growing its own filter.

**Client `feat/0109-w2a-log-a-game`** (W2a-1, 5 commits):
- `graphql-fragments.ts`: W2a adds `gameRecordingFields` at `:170`; C1 edits `:271`/`:311`. Separate hunks.
- `types/game.ts`: W2a edits `GameNode`/`GameDetail` (`~:201-260`); C1 edits `:158`/`:168` and adds types. Separate hunks unless C1 puts the new types next to `GameDetail`.
- `use-game-subscription.ts`: W2a edits `:53`; C1 edits `:89`. Separate hunks.
- W2a **moves `gameQueryFields` out of `page.tsx` into `load-game.ts`**. C1 should not touch `page.tsx` for the roster, because it goes through `participantDetailNodeFragment`. D14 says C1 touches "the game page". If C1's stats filter (finding 3) goes in `page.tsx`, it conflicts with the move.
- `__tests__/lib/graphql-fragments.test.ts`: W2a adds 54 lines, and C1 adds contract cases. That is a likely textual conflict in the tests.
- A later W2a PR selects `selfRemovedUsers: userRefFragment` (w2a design `:1236`). It must land **after** B1, or the owner's page 404s through R3.
- **Order:** W2a-1 → C1 → B1 → C2, with W2a's `selfRemovedUsers` PR after B1. W2a-1 is further along, and C1 is small and mechanical to rebase.

### 8. Factual slips the plan would copy (Minor)

**Hits:** D10, D17, D18 and §7.8.
- There is no `refreshTeamInstance`. The mutation is `refreshTeamInstanceFromTeam` (`league/schedule.graphqls:45`).
- D18's list of mechanical `roster { … }` edits omits `LeagueScheduleBlockIntegrationTest`, which selects `roster` (`:39` path `…node.roster[*].id`). It appears only under "change meaning".
- `GameParticipantControllerGraphQlTest` has **no** `roster {` documents (grep), so §7.8's unknown is zero.
- The `roster {` documents to edit are in nine integration files: `GameParticipantIntegrationTest` (2), `RosterTargetBindingIntegrationTest`, `RosterRemovalNonReaderIntegrationTest`, `ProfileNameVisibilityIntegrationTest`, `OccurrenceRsvpIntegrationTest`, `LeagueScheduleBlockIntegrationTest`, `LeaguePersonaJourneyIntegrationTest`, `GameSeriesIntegrationTest` and `GameRecordingIntegrationTest`, plus the investigation test (3).
- E5: the block set is loaded at its **first use**, not "when it subscribed" (`BlockedUserContextImpl.java:27-38`). A subscription that does not touch a user until its first event takes the set as of that event, and keeps it from then on. F6 stands.
- E6: `PlaygroundUser` does not override `hashCode`, so the `HashSet` order depends on the identity hash. It is random **per load**, not just arbitrary. That supports D4: "hidden last" adds no signal beyond the type.

**Smallest fix.** Correct the names and lists in D17, D18 and §7.8.

---

## §7 items: verdicts

| # | Item | Verdict | Settled by |
|---|---|---|---|
| 1 | `@BatchMapping` returning `Map<TeamInstanceGraphQLDto, List<Object>>` for `[RosterMember!]!` | **Settled: works.** A `Map` return registers a mapped batch loader. The value's generic type (`nested(1)`) feeds only `BatchMappingDataFetcher.getReturnType()`, which is used by schema inspection reports. At runtime `DataLoader.load(source)` hands the value to graphql-java unchanged, and graphql-java resolves each list element's union type separately. | spring-graphql 2.1.0 `AnnotatedControllerConfigurer.registerBatchLoader` (bytecode offsets 245–300: `Map.isAssignableFrom` → `registerMappedBatchLoader` → `ResolvableType.forMethodParameter(returnType.nested(1))` → `new BatchMappingDataFetcher`); `AnnotatedControllerConfigurer$BatchMappingDataFetcher.get` (only `DataLoader.load`) |
| 2 | `ClassNameTypeResolver` on a record in `user.controller.dto`; `TypeResolution`'s scan covers it | **Settled: works.** The resolver takes the object's class, applies the project's extractor (strips `GraphQLDto`), looks up `schema.getType(name)`, and walks interfaces and superclasses. It has no package or record restriction. The scan root is the whole `com.wilton.playground` tree. No existing class is named `HiddenUser`/`HiddenUsers`. | `ClassNameTypeResolver.getType`/`getTypeForClass` (bytecode); `ResultUnionTypeResolverConfiguration.java:14-18`; `SchemaConventionsTest.java:1061-1088` (scan of `"com.wilton.playground"` at `:1066`) |
| 3 | `PropertyDataFetcher` resolving `hidden` from `hidden()` without a record component | **Settled: works.** After the lambda getter attempt, the lookup tries `getPropertyViaRecordMethod` → `findRecordMethod` → `findPubliclyAccessibleMethod(…, "hidden")` → `Class.getMethod`. Any public zero-argument method named after the field qualifies; record components are not consulted. Keep the record and the method `public`. (Making `hidden` a component, `record HiddenUserGraphQLDto(boolean hidden)`, would also work.) | graphql-java 26.1 `graphql.schema.PropertyFetchingImpl.getPropertyValue` (calls at offsets 158, 238, 264…), `findRecordMethod`, `findPubliclyAccessibleMethod` (bytecode) |
| 4 | `roster { ... on User { … } }` valid on today's `[User!]!` | **Settled: valid in both engines.** graphql-js 16.12.0 (the client's): `validate()` against the client's committed `schema.graphqls` returns no errors for `roster { __typename ... on User { id displayName } }`, and json-to-graphql-query emits exactly that from D13's `__on` object. `... on HiddenUser` against the old schema errors, as D18 expects. graphql-java: `TraversalContext` pushes `unwrapAll(fieldType)` as the parent, and `OperationValidator.typesDoNotOverlap` returns "overlap" at once when both types are the same object (`if_acmpne` at offset 2). The spec agrees (5.5.2.3, an object-scope spread on the same type). | `node` script under the scratchpad (`scripts/validate.cjs`); graphql-java 26.1 `OperationValidator.validatePossibleFragmentSpreads_inline`, `typesDoNotOverlap`; `TraversalContext` |
| 5 | `Scrollable.ofSize(0)` / `Limit.of(0)` when every id is hidden | **Moot; keep the guard.** `Limit.of(0)` does not assert. `ScrollDelegate.scroll` skips the `+1` look-ahead when `maxResults <= 0` (offsets 7–37), so the outcome then depends on Hibernate's `setMaxResults(0)` and an empty `IN` list. Do not rely on it. The guard D6 already asks for removes the question, and the controller test "every adder hidden → `getUsers` not called" pins it. No running test is needed beyond that. | spring-data-commons 4.2.0 `Limit.of`; spring-data-jpa 4.2.0 `ScrollDelegate.scroll` (bytecode) |
| 6 | `FollowService.blockedAmong` covers both directions | **Settled: yes.** | `FollowServiceImpl.java:337-352` checks both blocker→blocked orientations; `UserBlockRepository.java:27-31` (`findPairsBetween`) queries both |
| 7 | League refresh and group materialization do not go through `UserRosterCommands.updateTeamInstance(s)` | **Settled: they do not.** `GameParticipantController` is the only caller of `UserRosterCommands` (`:180-393`). The refresh is `LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam` (`:307`), and RSVP materialization uses `gameParticipantService` (`OccurrenceRsvpServiceImpl.java:453`). | grep of callers |
| 8 | `GameParticipantControllerGraphQlTest` documents selecting `roster` directly | **Settled: none.** The edits are in nine integration test files (finding 8). | grep `roster\s*{` over `src/test` |

None of the eight needs a running test to decide. Items 1–4 are still worth confirming with the first B1 controller test, because that test exists anyway.

---

## Checked and found sound

- **The 12 failing tests pass under B1.**
  - Roster tests (both directions, My Games, Discover, the feed, the owner's own game, self-join, the join response): a `HiddenUserGraphQLDto` has no `username`/`displayName` to null, so no `NullValueInNonNullableField` reaches `game` or `data`.
  - Singles: union member, so it passes.
  - `addedBy`: nullable null, so it passes.
  - `selfRemovedUsers`: left out, so it passes.
  - `recordedBy`: nullable null and not loaded, so it passes.
  - D18's table maps all 16 tests correctly.
- **E1.** `BlockedUserRedaction.redactIfBlocked` is used only at the five sites (`GameParticipantController.java:614, 648, 696, 801`; `GameRecordingController.java:129`). Deleting it leaves no producer of id-only users. `getUsers` applies no block filter (`PlaygroundUserServiceImpl.java:138-140`), so no other `User!` field goes null through a block.
- **D17's path coverage.** Every path reaches `TeamInstance.roster`, `IndividualParticipant.participant`, `GuestParticipant.addedBy`, `Game.selfRemovedUsers` and `GameRecording.recordedBy` through the same `@BatchMapping`s, including mutation responses, `gameEvents` (`TeamRosterUpdatedEvent.teamInstance`), notifications and invitations. No other path to these fields can still crash. Other `User` fields in a block (stats, members, invitation and league actors) return full users: a leak, not a null. WebSocket operations get a context even when anonymous (`AuthenticationGraphQlInterceptor.java:74-76`), with no blocks.
- **D1's split.** Attribution fields → null, and the self-removed list → left out. This is sound and small:
  - the client selects neither `addedBy` nor `selfRemovedUsers` today;
  - W2a-1 already treats a null `recordedBy` as "no recorder line";
  - "left out" costs the owner nothing, because a blocked add is refused anyway (`refuseMissingOrBlocked`).
  - The second shape is worth keeping: a union on attribution fields would add client branches for no reader benefit.
- **D3 schema.** It follows the graphql-best-practice skill. A union fits two types with no shared fields. `HiddenUser` is not an entity, so not implementing `Node` is correct. Descriptions state the block rule in both directions. `addedBy` becoming nullable breaks no client selection (none selects it).
- **D4.** Given finding 8's identity-hash ordering, putting hidden entries last reveals nothing the type does not already reveal.
- **D5.** The same entry in both directions avoids a per-entry "they blocked you" signal. Finding 5 (ii) is about the organizer case, not about the direction flag.
- **D6/D7.** A null context counts as empty, which matches `BlockedUserContext.orEmpty`. E5's claim that anonymous HTTP gets no context is correct.
- **D14 steps 1 and 3.** C1's selections are valid against the old schema (verified) and the new one (a union with a `User` member). `schema-contract.ts` builds from `git show HEAD:schema.graphqls`, so in C2 the contract tests check the new SDL once the sync is committed, which CI does.
- **E7, E8, E9, E10, E11, E13, E14** as stated: the replace semantics, no caller of `updateTeamParticipant`, `games(userId)` ignoring blocks apart from the visibility check (`GameServiceImpl.java:340-353`), `batchMapUser` without block handling, and W2a-1's `recordedBy` selection only on the game page (`load-game.ts:18`; the list selections add only `startDay`, `scoreRecorded` and `shareToken`).

## Verdict

**Fit to plan after fixes.**
- The read side can be planned once findings 2 and 3 are fixed: `HiddenUser` on player slots, null and left-out for attributions, one helper, `BlockedUserRedaction` deleted, and C1 → B1 → C2.
- The write side needs rethinking with the owner before anything is planned: Q2's default, D11 and B2 (findings 1, 4 and 5). The smallest coherent change is to pull a removal handle into B1, and to take B2 out of the series until a replace-style caller exists.

---

# Re-check after revision

A scoped re-check of the revised `design.md` (731 lines: §9 "Changes after review", D10/D11 replaced, D19–D21, §8, §4 now Q1–Q6). It covers the same code as the first review. Numbers 9–13 continue the first review's numbering.

## Status of findings 1–8

| # | Status | Closed by | What still goes wrong |
|---|---|---|---|
| 1 Blocker: seat holding | **Partly closed** | D19, Q2 | Removal now works for every organizer on every kind of game (verified below). **But the person can join again at once.** X self-joins O's PUBLIC game, then blocks O. O removes X by handle. X self-joins again: no block check on self-join (E15), and Q4's refusal is "not built in this series". So until F1 lands, the seat is held by a loop, not by a fact. F1 should land with B1a or straight after it, before C2. As written, Q4's own default opens a new hole (finding 9). |
| 2 Major: fourth `roster` selection | **Closed** | D13 table (`participant-actions.ts:50`), C1 contract tests for all four selections, E8, E12 | — |
| 3 Major: privacy claim | **Closed** | D20, D21, C1's stats filter (D13), D2 rewritten, §8 | The residuals are now documented, not hidden. |
| 4 Major: B2 | **Closed** | D10 replaced, F7 | — |
| 5 Major: owner questions | **Closed** | §4 Q1–Q6 | Q4's default has a new problem (finding 9). |
| 6 Minor: guard | **Partly closed** | D8 as revised | Test 8 gives false assurance (finding 11). |
| 7 Minor: order | **Closed** | D14 | C1's ten stats lines in `page.tsx` are not a real conflict: W2a-1 changes only the imports and the moved game query in that file, not the stats region, and C1 lands after it. The one consequence is that C1 must drop the `userRefFragment` import from `page.tsx` if no use is left. |
| 8 Minor: slips | **Closed** | §9 row 8 | One new slip, in D20 (finding 12). |

## New findings

### 9. Q4's default lets anyone shut a chosen person out of any public game (Major)

**Hits:** §4 Q4, F1.

**Evidence.** Q4's default refuses a self-join "when the joiner is in a block with the owner, an editor **or anyone on the roster**". A block can be made at any time, by either party (E9, E15).

**Scenario.** G self-joins every public game in a neighbourhood that target T might join, then blocks T. Under Q4, T's self-join of each of those games is refused ("You can't join this game", with no reason). This turns the fix for one griefing case into another one: blocking becomes a tool to keep a person off games they do not even know G is on. Popular players can be shut out the same way by whoever joins first.

**Smallest fix.**
- Scope the refusal to the game's **organizers**: the owner and editors. That is the case finding 1 needs.
- A block with an ordinary roster member keeps today's behaviour: allowed, shown as `HiddenUser`.
- Rewrite Q4's "otherwise" column to state this trade-off.
- Build the organizer-scoped refusal in B1a, or as the next backend PR before C2 (about 40 lines), so that removal by handle is final.

### 10. Controller test slices will not start once the resolvers need `HiddenUsers` (Minor)

**Hits:** D6, D15, D18.

**Evidence.**
- `AbstractGraphQlTest` imports only `GraphQLConfig`, `ResultUnionTypeResolverConfiguration`, `TestGraphQlConfiguration` and `GraphQLExceptionAdvice` (`AbstractGraphQlTest.java:31-36`).
- Six `@GraphQlTest` classes load a controller that will inject `HiddenUsers`: `GameParticipantControllerGraphQlTest`, `GameRecordingControllerGraphQlTest`, `GameMemberControllerGraphQlTest`, `GameInvitationControllerGraphQlTest`, and the stats tests.
- The HMAC key is set only in `application-local.yaml:39-40` (for iCal) and in `AbstractIntegrationTest.java:76`.
- A `@MockitoBean HiddenUsers` would return `null` from `onGame`, which would hollow out exactly the hidden-entry controller tests D18 lists.

**Smallest fix.** Have `AbstractGraphQlTest` import the real `HiddenUsers` with `HiddenUserProperties` and a test key, through `@EnableConfigurationProperties` and a `@TestPropertySource`. Then add the key next to the iCal key in `application-local.yaml` and in `AbstractIntegrationTest`'s `@DynamicPropertySource`. A missing key failing startup is acceptable where nothing is deployed, and the iCal key already behaves the same way.

### 11. Guard test 8 passes today for the fields it was meant to catch (Minor)

**Hits:** D8 tests 7 and 8.

**Evidence.**
- All ten stats `user` mappings already declare `BlockedUserContext` (for example `BasketballStatsController.java:72` onward), and `AbstractStatisticController.batchMapUser` (`:54-87`) never reads it.
- Today's stat-row leak would therefore pass test 8. Test 8 can be satisfied by adding a parameter that is never read.
- The scan also has to handle `@BatchMapping` methods without `typeName`/`field`, the interface mapping (`UserController.java:130`, `typeName = "HasUser"`), and the subclasses of `AbstractStatisticController`. That is real upkeep for no signal.
- Test 7 (the pinning test exists) is cheap and worth keeping. It fails on a renamed test, which is the useful kind of nuisance.

**Smallest fix.** Drop test 8, and say in D8 that the pinning tests are the only behavioural guard.

### 12. Small inaccuracies the B1b and C1 plans would copy (Minor)

**Hits:** D20, D13.
- **Invitation mappings.** D20 says the invitation `@BatchMapping`s "take `BlockedUserContext`". `inviter` and `invitee` take only `PlaygroundPrincipal` (`GameInvitationController.java:240-256`); only `game` (`:258-262`) takes the context. B1b must add the parameter.
- **Transfer to a hidden editor.** `manage-editors-dialog.tsx` builds transfer and remove from `member.user.id` (`:125`, `:141`, `:152`). D13 adds a remove control for a hidden editor in C2 but does not say that a hidden editor gets **no transfer-ownership control**. There is no handle-based transfer, and a transfer into a block should not be offered.
- **The live reducer's stats keys.** `game-live-reducer.ts:51-63` keys stats rows by `user.id`. In C1 a hidden row has no `id`, so all hidden rows share the key `undefined` and overwrite one another in state. The stats filter hides them, so nothing shows, but C1's reducer types and code should skip non-`User` rows explicitly. In C2 the handle is a string and account ids are numbers, so the keys never collide.

**Smallest fix.** Correct D20 and add the two client lines to D13.

### 13. C2 is feature work, and half of it could ship one step earlier (Minor)

**Hits:** D13 C2, D14, D15.

**Evidence.** C2 (~620 lines) holds:
- the SDL sync (~120 lines);
- `... on HiddenUser { id }` selections;
- two actions and their remove controls;
- hidden stat rows;
- tests (~300 lines).

None of it belongs in C1, because `... on HiddenUser { id }` fails validation until B1a (§7 item 4). But the team-member remove control needs only B1a. As planned, the window with no client control spans B1a, B1b and the sync.

**Smallest fix.** Split it in two:
- **C2a**, after B1a: sync, team-member handle selection, team remove control. A sync alone is mechanical.
- **C2b**, after B1b: sync, editor remove control, hidden stat rows.

Each is still valid against the backend `main` of its moment. Name them "hidden-player controls", not "schema sync".

## The new parts, checked

**The handle (D6, D19).**
- **Encoding.** `"hidden-user|" + viewerId + "|" + gameId + "|" + userId` joins three decimal `Long`s (digits and an optional `-`, never `|`) with exactly three separators after a fixed prefix. So no two triples give the same bytes. Sixteen bytes, base64url with no padding, gives 22 characters. The comparison is constant-time. Sound.
- **Shared and cached responses.**
  - No server-side cache: no `@Cacheable`, `@EnableCaching` or `CacheManager` under `src/main/java`.
  - DataLoaders are per request.
  - Subscription events carry ids only and are resolved per subscriber's own operation, with that operation's principal (`AuthenticationGraphQlInterceptor.java:92-97` puts the principal and the block context in each operation).
  - The client never passes `force-cache` (`graphql-request.ts`; no `unstable_cache` or `"use cache"`), and the game page is per session.
  - Optimistic and live updates replace participant edges with the subscriber's own payload (`game-live-reducer.ts:42-44`).
  - No path shares one viewer's handles with another.
- **Two organizers, or an account switch in one tab.**
  - Two organizers hold different handles for the same person. They can talk about "the hidden player on Away", but not compare handles. That is harmless.
  - A page rendered for viewer A and used after signing in as B sends A's handle under B. The permission check runs for B. If B may remove, the lookup computes B's handles, finds no match, and answers `HiddenUserNotFoundError`, and the client reloads. This fails safe.
- **Key rotation or a missing key.** Rotation turns open-page handles into `HiddenUserNotFoundError` (stated). A missing key fails startup, like the iCal key. That is fine locally, provided finding 10 is done.
- **Equality across fields on one game.** One person carries the same handle on the roster, singles side, stat lines, editor list and invitee entry of one game.
  - That tells a viewer that, for example, the hidden `OWNER` in `Game.members` (no read gate, E18) is the hidden player on Away.
  - It matters only with two or more hidden people on one game. With one, elimination already says it.
  - The step from there to a name runs through `SHOWN` fields such as `AddedToGameNotification.addedBy`, which §8 lists under F5.
  - Acceptable as stated. Worth one line in §8: "a named organizer elsewhere (notification, league screen) plus the shared handle identifies their slot and stat lines".
- **Linking across games.**
  - Team instance, individual participant, invitation and stat row ids are all per game.
  - `TeamInstance` exposes no league team id (no `sourceTeamId` field on the type).
  - League rosters (`LeaguePlayer.user`) are `SHOWN` and listed in §8, and guest ids are F8.
  - No new linking path.

**Removal by handle.**
- **Authorization before comparison.**
  - `removeUserFromTeamInstance` runs `authorizeRosterActionUnlocked` and then `lockTeamInstanceForRosterAction`, both with the target list (`GameParticipantServiceImpl.java:1026-1028`, `:1091-1121`, `:1159-1182`).
  - With an empty list, `RosterResources.teamInstancePerTarget` builds one check with a null target (`RosterResources.java:45-60`). `team_instance.yaml`'s self rule needs `has(target_user_id) && target_user_id == principal.id` (`:78-89`), so only `game_owner`/`game_editor` (`:71-76`) and group or league admins (`:28-34`) pass.
  - The handle is never computed before that. A caller without permission gets the same answer, and the same queries, for any handle.
- **Oracle for a permitted caller.** Removing by account id and watching a slot disappear tells them nothing they could not already learn without removing anyone: `addUserToTeamInstance(A)` is a silent no-op if A is already on the team (`addedBySomeoneElse` drops roster members, `UserRosterCommands.java:493-499`) and `PlayerNotAddableError` if A is not and is in a block with them. That oracle predates this design. Handles add none.
- **Locking.** `findWithLockAndRosterById` locks the team row, and the parent and standalone game locks are taken first, for **every** kind of game, league and group included. So the comparison is against the locked roster everywhere. Finding 4's unlocked read does not apply here.
- **The removed person's state.**
  - `recordLeaves(before, principal)` with the organizer as actor reaches `RecordedGamePlayers.left` (`RecordedGamePlayers.java:67-78`). That runs the removal hooks (stats removed on a recorded game) and deletes tags. It writes a self-removal record only when the actor is the removed person, so the person stays re-addable.
  - Their livestream ends.
  - No notification is sent, the same as removal by id.
- **Seat holding by kind of game.**
  - A game whose only manager is the owner: closed, the owner passes `game_owner`.
  - A league game: the league admin passes.
  - A group game: the group admin passes.
  - The re-join loop is finding 1's remaining gap.

**The wider read scope (D20, D21).**
- **Coherence.**
  - Stat rows: a hidden row carries the same handle as its roster entry. C2 groups it with the entry and shows "Hidden player" with numbers. That is coherent.
  - Winner: `GameResult.winnerTeamInstance` is a team, and its roster goes through the same union.
  - Invitations: a null `inviter` shows "You're invited"; a hidden `invitee` appears only in the organizer's list.
  - No new non-null field can resolve to null. `GameUser!` positions always get a `User` or a `HiddenUserGraphQLDto`, and the two fields made nullable (`inviter`, and the already nullable `reportedBy`/`confirmedBy`) are the ones set to null.
  - `GameMember` leaving `HasUser` is safe for the client: no client selection names `HasUser` (grep).
- **C1's stats filter.**
  - Before B1a and B1b, a hidden person's row still has a `User` with an id that matches no participant listed as a `User`, so the filter drops it.
  - After B1b, the row is a `HiddenUser` and is dropped as well.
  - Before any backend change, nobody is hidden and every row of a listed participant stays. Only rows of former singles players disappear, which the design intends.
  - Correct at every step. The rows remain in the server-rendered payload until B1b, as D13 says.

**The split and order.** At each step client `main` validates against backend `main`:
- C1's selections are `__typename` plus `... on User` on fields that are `User` or `User!` before B1a and B1b, and unions after them. Both are valid (§7 item 4).
- `inviter`'s selection is unchanged when it becomes nullable.
- The `... on HiddenUser { id }` selections come only in C2.

Nothing in C2 belongs in C1 (finding 13 covers only the split). B2b-2 → B1a → B1b → B2b-3 holds: B2b-3 needs only B1a's `HiddenUsers.shown`.

**Owner questions.**
- Q1, Q2, Q3 and Q6 are defensible, and their consequences are stated correctly.
- **Q5's claim is right.** If an organizer saw by name everyone they blocked, every entry still hidden from them would be someone who blocked them, since mutual blocks would show by name. The blocked side's view would not change.
- **Q4's default is the exception** (finding 9).

## Verdict

**Fit to plan after named small fixes:**
- scope Q4 to organizers, and land that refusal with B1a or before C2 (findings 9 and 1);
- add `HiddenUsers` and the key to `AbstractGraphQlTest` (finding 10);
- drop test 8 (finding 11);
- correct D20 and add the two client lines (finding 12);
- optionally split C2 into C2a and C2b (finding 13).

None of these changes the design's shape.
