# Blocked users on shared games: design

Worktree `playground-backend-blocked`, branch `fix/blocked-user-redaction-nulls-game`, at `main` `7fa12d13`. Client read at `playground-web-client` `main` `c4cdb32` and at `playground-web-client-w2a` (`feat/0109-w2a-log-a-game`, `9883798`).

Evidence: `.superpowers/sdd/blocked/investigation.md` (R1–R5, options A/B/C) and the uncommitted `src/test/java/com/wilton/playground/integration/BlockedUserRedactionIntegrationTest.java` (16 tests, 12 fail). Revised after the adversarial review in `design-review.md`; see §9.

## 0. Summary

- **Recommendation.** Do not use one shape for every field. Sort the fields by what they mean:
  - **A person's place on a game** shows a new `HiddenUser` in the person's place. That covers a team's `roster` entry, a singles side's `participant`, a stat row's `user`, a game editor (`GameMember.user`) and an invitation's `invitee`. They share one union, `GameUser = User | HiddenUser`; singles keep `IndividualParticipantWho`, which gains `HiddenUser`.
  - **An attribution** ("who did this") is null for someone in a block: `GuestParticipant.addedBy`, `GameRecording.recordedBy`, `GameInvitation.inviter`, `GameResult.reportedBy`/`confirmedBy`, and later `GameTag.addedBy`.
  - The owner's "cannot be added back" list (`selfRemovedUsers`) **leaves them out**.
- **A handle, not an account id.** `HiddenUser.id` is an opaque handle: a keyed hash of (viewer, game, account) under a server key. It is good only on that game and only for that viewer, cannot be turned back into the account id, and differs from game to game. An organizer removes a hidden team member or editor by handle with two new mutations, authorized exactly like removal by account id (D19).
- **One place.** Every resolver involved routes through one bean, `HiddenUsers`. `BlockedUserRedaction` is deleted. A `SchemaConventionsTest` classification makes every field that can return a `User` declare how it treats a block, names the test that pins it, and checks that its resolver receives the block context (D8).
- **Rejoining.** A self-join is refused when the joiner is in a block with someone who may remove others from that game's roster: the owner, an editor, or an admin of its league or group (D22). A block with an ordinary player never refuses a join. With removal by handle this closes the loop "join, block the owner, get removed, rejoin".
- **Pull requests**, in order (sizes and contents in D15):
  1. **C1** (client, after W2a-1): selections valid on both the old and the new schema for every changed field, rendering of the hidden entry, and a stats filter.
  2. **B1a** (backend, after B2b-2): `HiddenUser` and its handle, the five crashing fields, removal of a hidden team member by handle, the self-join refusal, the guard. This is the crash fix.
  3. **C2a** (client, after B1a): hidden-player controls for teams: sync, the handle on roster and singles entries, the remove control on a hidden team member.
  4. **B1b** (backend): the same treatment for stat rows, game editors, invitations and the game result, and removal of a hidden editor by handle.
  5. **C2b** (client, after B1b): hidden-player controls for editors and stats: sync, the handle on the remaining fields, the remove control on a hidden editor, hidden stat rows.

  The replace-style roster update (old B2) leaves this series (D10, F7). Neither repository's `main` is broken at any point.
- **What this does not achieve** is listed in §8: the signed-out view of public games, guest ids that repeat across games, lookups by account id, and fields elsewhere in the app.

## 1. Facts this design rests on

| # | Fact | Where |
|---|---|---|
| E1 | The five call sites build an id-only `UserGraphQLDto` through `BlockedUserRedaction.redactIfBlocked`. | `core/controller/BlockedUserRedaction.java:10-17`; `GameParticipantController.java:612-615` (participant), `:647-648` (selfRemovedUsers), `:695-696` (guestAddedBy), `:799-803` (roster); `GameRecordingController.java:124-127` (recordedBy) |
| E2 | Every `User` field resolver is keyed by the DTO's id, so all of them run on the id-only user. That covers `profilePicture` (`ResourceController.java:157`), `followerCount`/`followingCount`/`viewerFollowsUser`/`userFollowsViewer`/`followers`/`following` (`FollowController.java:83-261`), `profileVisibility`/`gameHistoryVisible` (`UserPreferencesController.java:122-127`) and the follow-request fields. **The redaction today hands a blocked person's profile picture, follower counts and game-history flag to the viewer**, as long as the viewer leaves out `username`/`displayName`. `GameHistoryPrivacyIntegrationTest.acrossABlock_readThroughARoster_sameAsWithoutTheBlock` (`:96-121`, added in #190) pins the `gameHistoryVisible` part. | files named |
| E3 | Unions and interfaces without an explicit resolver are resolved by `ClassNameTypeResolver` with the `GraphQLDto` suffix stripped. `IndividualParticipantWho = User \| GuestParticipant` is resolved this way (no entry in `GraphQLConfig`). `SchemaConventionsTest.TypeResolution.everyDefaultResolvedAbstractTypeResolvesEachMember` (`:982-998`) requires a `<Name>GraphQLDto` or `<Name>` class for every member. `HasUser` has no explicit resolver either. | `configuration/graphql/ResultUnionTypeResolverConfiguration.java:14-18`; `GraphQLConfig.java:102-359` |
| E4 | `participant` already returns `Map<IndividualParticipantGraphQLDto, Object>` for a union. | `GameParticipantController.java:558-617` |
| E5 | `BlockedUserContext` is in the GraphQL context for every signed-in HTTP request and every WebSocket operation. It holds both directions. Its set is loaded **at its first use** and then cached for the life of the operation, so a `gameEvents` subscription keeps the set as of the first event that needed it. Anonymous HTTP requests have no context; anonymous WebSocket operations get an empty one. | `AuthenticationGraphQlInterceptor.java:74-100`; `BlockedUserContextImpl.java:27-38` |
| E6 | `TeamInstance.roster` is a `HashSet<PlaygroundUser>`, and `PlaygroundUser` does not override `hashCode`, so the roster order is the identity-hash order: **random on each load**. | `core/domain/TeamInstance.java:55` |
| E7 | `UpdateTeamInstanceInput.userIds` **replaces** the roster (`replacesRoster = true`). Members omitted from it are removed. A present-but-null `userIds` clears the roster. | `UserRosterCommands.java:196-214`, `:246-276`, `:431-434`; `GameParticipantServiceImpl.java:601-606` |
| E8 | The client never sends `userIds` on an update (`updateTeamParticipant` has no caller). It removes with `removeUserFromTeamInstance` (`leaveTeam`, also used for the organizer's remove). It selects `roster { id displayName }` in four responses: `addTeamParticipant`, `updateTeamParticipant`, `joinTeam`, `leaveTeam`. | client `src/app/[locale]/game/participant-actions.ts:50`, `:161`, `:206`, `:248`; `src/components/game/team-card.tsx:98-110` |
| E9 | `blockedUsers` returns the people **you** blocked as full `User`s with ids and names. Following, DMs and invitations answer `UserBlockedError`, and `user(input)` is null in a block. So in this product the existence of a block is not secret from either party. | `schema.graphqls:124-133`; `errors.graphqls:139`; `chat.graphqls:414`; `UserController.user` |
| E10 | `games(input: { userId })` does not consider blocks. Only the profile-visibility and Show game history checks apply, plus the owner-in-a-block filter. **Someone who knows a blocker's account id can list that blocker's games today.** | `GameServiceImpl.java:340-353`; `User.gameHistoryVisible` doc, `user.graphqls:14-20` |
| E11 | Stat rows (`*Stats.user: User!`, 10 types) are resolved by `AbstractStatisticController.batchMapUser` without any block handling. The stats read policy is always-allowed. Each stats DTO carries `getUserId()` and `getGameId()`. The game page's stats queries select `user: userRefFragment` (full id, username and name), and for a game without teams `groupByTeam` puts every row in one fallback group, so a singles stats table shows every row. | `statistic/controller/AbstractStatisticController.java:54-87`; `AbstractStatisticService.java:104-117`; client `src/components/game/game-stats.tsx:84-101`, `tennis-stats-table.tsx:263` |
| E12 | The client validates some of its operations against the committed `schema.graphqls` (`validate()` from `graphql`), in the test files that use `__tests__/helpers/schema-contract.ts`. `__tests__/[locale]/game/participant-actions.test.ts` is **not** one of them. | client `__tests__/helpers/schema-contract.ts`; `grep -rln schema-contract __tests__` |
| E13 | The client's W2a-1 branch selects `recording { recordedAt recordedBy: userRefFragment }` in `src/app/[locale]/game/[id]/load-game.ts:18`, to which it moved the game query, and hides the "Recorded by" line when `recordedBy` is null. **The ten stats queries stay in `page.tsx`** on that branch (`:141` onward). Its plan (DC1) defers `selfRemovedUsers` "until the backend drops blocked users from the list instead of redacting them"; a later W2a PR selects it. | client-w2a `load-game.ts`, `page.tsx`; `.claudedoc/0109-log-played-game/plan-W2a-1.md:99`, `:134`, `:189`; w2a `design.md:1236` |
| E14 | League scheduling and group sign-ups put people who are in a block onto one roster on purpose (P12 exemption). | `LeagueScheduleBlockIntegrationTest`, `OccurrenceRsvpIntegrationTest.BlocksDoNotStopSystemAdds` |
| E15 | A self-join checks no block: `addedBySomeoneElse` removes the caller from the set `refuseMissingOrBlocked` checks. Blocking after joining is always possible. A self-join the policy refuses answers a FORBIDDEN error with the fixed message `"User cannot ADD_USER on team-instance"` (`GameParticipantServiceImpl.actionDenied`, `:1262-1268`), the same for every reason the policy has (not PUBLIC, FINALIZED, recorded, not an accepted invitee). | `UserRosterCommands.java:479-499`; `DirectAddAdmissionIntegrationTest.accountThatBlockedTheOwner_selfJoinsThePublicGame_succeeds` (`:351`); `RecordedGameGuardsIntegrationTest.stranger_selfJoin_isForbidden` (`:163`) |
| E20 | The controller test slices import only `GraphQLConfig`, `ResultUnionTypeResolverConfiguration`, `TestGraphQlConfiguration` and `GraphQLExceptionAdvice`. Integration tests set the iCal key in `@DynamicPropertySource`. | `src/test/java/com/wilton/playground/common/graphql/AbstractGraphQlTest.java:31-36`; `AbstractIntegrationTest.java:76` |
| E16 | A roster row is identified by the pair (team instance, account): `team_instance_members` has the composite primary key `(team_instance_id, user_id)` plus `added_at`, and no row id. `setRoster(newSet)` rewrites the rows (`GameParticipantServiceImpl.java:573`, `:603`; `LeagueScheduleServiceImpl.java:335`). | `V1__initial_schema.sql`; `TeamInstanceRepository.java:75-108` |
| E17 | Removing someone else from a team (`remove_user`) is allowed for `game_owner`, `game_editor`, `game_group_admin` and `game_league_admin`. A plain user may remove only themselves (`target_user_id == principal.id`, and they are on the team). With no target, `RosterResources.teamInstancePerTarget` builds one check with `target_user_id = null`, which only the organizer rules pass. | `cerbos/policies/team_instance.yaml`; `RosterResources.java:45-60` |
| E18 | Blocking deletes follows and follow requests only. It leaves game editors (`game_members`) and game invitations alone, and `GameMemberServiceImpl.addEditor` checks no block. So an editor, an invitee or an inviter can be in a block with someone who reads the same game. `Game.members` has no read gate. | `FollowServiceImpl.java:298-325`; `GameMemberServiceImpl.java:49-100`; `GameMemberController.java:55-63` |
| E19 | The codebase already derives an opaque value with HMAC-SHA256 under a configured key: `IcalFeedTokenCodec`, with `IcalProperties` (`playground.ical.feed-hmac-keys`, at least 32 bytes, validated at startup). | `league/ical/service/IcalFeedTokenCodec.java`; `league/ical/config/IcalProperties.java` |

## 2. Options compared

The schema question is how a response shows a person the viewer is in a block with, in the places on a game that show a person.

| Option | Shape | For | Against |
|---|---|---|---|
| **A. Leave out / null** everywhere | `roster` drops them. `participant`/`recordedBy` are null. `addedBy` becomes nullable and null. `selfRemovedUsers` drops them. | No breaking change. Smallest diff. Already the codebase's pattern for search, followers and `GameTag.addedBy` (plan-B2b DC3). | **Wrong for a person's place.** A singles side whose `participant` is null reads as "Former player" (`participant-utils.ts:32`), which says the person left. A team shows fewer players than it has, so team size, the max-team-size check and stats grouping disagree with what the viewer sees. **An organizer cannot see, so cannot remove, a member who blocked them** (E15), which lets anyone hold a seat on a public game. |
| **B. Placeholder `User`** | `redactIfBlocked` returns a full `User` with fixed values, and every non-null computed `User` field short-circuits. | No client break. | It lies in the type: `username` would have to be a fake value the client could link to. All ~17 `User` field resolvers (E2) must learn the placeholder, now and for every field added later, or they leak. That is the current bug's failure mode made permanent. |
| **C. `HiddenUser` + unions on all five** (investigator) | `roster: [RosterMember!]!`, a `HiddenUser` member on `IndividualParticipantWho`, and unions on `selfRemovedUsers`, `recordedBy` and `addedBy` too. | No `User` resolver can run for a hidden person. The type system makes every consumer handle the case. | Unions on attribution fields add types and client branches. They also show "the recorder is someone in a block with you" where null would say nothing, and null already exists for deleted accounts. A hidden entry in `selfRemovedUsers` is useless to the owner, who cannot add that person back anyway (blocked adds are refused, P12). Keeping the real id is examined in D2. |
| **Interface** `interface Person { id: ID! }` implemented by `User` and `HiddenUser` | `roster: [Person!]!` | Clients may select `id` without a fragment. | `User.id` is an account id and `HiddenUser.id` a per-game handle (D19): a shared `id` field would claim they are the same kind of value. Beyond `id` the types share nothing, and the skill's rule ("prefer interfaces when types share fields; unions when they don't") points to a union. Still breaking, because `displayName`/`username` selected directly become invalid. |
| **Nullable element** `roster: [User]!` | null where hidden | Tiny change. | A null in a list means "error or hidden" with no way to tell them apart, and it carries no handle for removal. A future `NullValueInNonNullableField` inside an entry would silently become "hidden". |
| **Single shared wrapper** `roster: [RosterSlot!]!` with `type RosterSlot { user: User }` | null `user` when hidden | A membership is a real thing (`team_instance_members` has `added_at`). A wrapper gives future slot fields a home. | Wraps every roster read for one case. Does not fit `participant`, stat rows, `recordedBy` or `addedBy`. A null `user` still conflates hidden and deleted. Breaking for the client like C. |
| **A + count** `roster: [User!]!` plus `hiddenRosterCount: Int!` | visible list plus a number | Non-breaking. No union in client code. | `roster.length` stops being the team size, and nothing forces a consumer to add the count. No handle, so no removal. Does not help singles. |
| **Show everyone in full** (just delete the redaction) | `User` as for anyone else | Smallest crash fix; keeps the pinned #190 behaviour (Q6). | Hands the blocked viewer the blocker's id, name, picture and counts on every shared game, which a block exists to stop. Kept as the "otherwise" of Q6. |
| **Recommended: `HiddenUser` with a per-game handle for a person's place, null for attributions, left out of the self-removed list** | see D1, D3, D19 | A seat stays visible, typed and removable by an organizer. "Who did this" disappears, as `GameTag.addedBy` already does. The handle cannot be linked across games. The breaking changes break nothing on `main` if the client goes first (D14). | Two rules instead of one, a server key, and two removal mutations. The rule lives in one bean (D6), with a convention test (D8). |

## 3. Decisions

### D1. Treatments, chosen by what the field means

- **A person's place on a game → `HiddenUser`.**
  - Fields: `TeamInstance.roster`, `IndividualParticipant.participant` (B1a); the ten `*Stats.user`, `GameMember.user`, `GameInvitation.invitee` (B1b; D20, D21).
  - The place exists. Team size, sides, scores, stat lines, the editor list and the pending invitation all count it.
  - T9 keeps the person on the game, so the game must still read as a game.
- **Attribution → null.** Fields: `GameRecording.recordedBy`, `GuestParticipant.addedBy` (B1a); `GameInvitation.inviter`, `GameResult.reportedBy`, `GameResult.confirmedBy` (B1b); `GameTag.addedBy` when it lands (D12).
  - The game reads correctly without the name.
  - Null already means "account gone" on `recordedBy`. Hidden and deleted look alike, which tells a blocked viewer nothing.
  - This is the existing precedent: `GameResultDisputedNotification.note` is withheld, and plan-B2b DC3 nulls `GameTag.addedBy`.
- **Self-removed list → left out.** Field: `Game.selfRemovedUsers`.
  - The list exists so the owner or editor knows whom they cannot add back.
  - A person in a block with them cannot be added by them anyway (`UserRosterCommands.refuseMissingOrBlocked`, P12), so the entry would be noise.
  - Matches what client W2a-1 DC1 asked for (E13).
- **Who is hidden.** Someone the viewer is in a block with, in either direction. That is `BlockedUserContext.isBlocked`, unchanged. Q5 asks whether an organizer should see by name the people they themselves blocked; the default is no.
- **Anonymous viewers.** They see everyone (D7, §8).

### D2. `HiddenUser` carries no account id and no data about the person, only a per-game handle

- **What an account id would give the viewer.**
  - **The blocker** (the viewer blocked X): nothing new. They hold X's id and name in `blockedUsers` (E9).
  - **The blocked person** (X blocked the viewer): the id is a stable key for X across the whole API. With it the viewer can:
    - match the slot to an id seen before the block, in an old cache, a notification, a chat or a stat row;
    - link hidden slots across unrelated games, such as public games in Discover, and so follow where X plays. Following X's activity is what X blocked them to stop;
    - pass the id to `games(input: { userId })` and `*Stats(input: { userIds })`, which ignore blocks (E10, F4), and to every id-keyed `User` field (E2).

  `user(input)` being null does not help, because none of those paths go through it.
- **What the handle gives instead (D19).** Enough to remove the person from that game, and to match the same person's entries on that one game (roster, stat rows, editor, invitation). It differs on every other game and for every other viewer, so it links nothing across games and cannot be fed to any lookup by account id.
- **What the slot itself tells a blocked viewer.** "Someone on this game is in a block with me." If the viewer remembers the roster from before, elimination also tells them who.
  - That is inherent in any visible seat, and A leaks it too: a name disappears from a roster the viewer saw before.
  - The product already tells a blocked person they are blocked when they try to follow, DM or invite (E9). So the slot reveals no secret the product keeps.
- **What this protects, honestly.** On a game both people can read, signed in, the blocked viewer gets no account id, name, picture, counts or follow state for the blocker, on any field of that game after B1b. It does **not** protect what §8 lists: the signed-out view of public games, guest ids that repeat across a blocker's games, lookups by account id the viewer already holds, and fields elsewhere in the app. Earlier wording said this "closes the leak"; it closes it on shared games only.
- **Asymmetry.** Adding an identifier later is additive (a new field). Removing one after the client depends on it is breaking. So start without the account id.
- **Why no field about the person at all.** `HiddenUser` has no `User` fields, so none of the id-keyed `User` resolvers (E2) can run for a hidden person. That closes the profile-picture and follower-count part of the leak on shared games.
- **The one field is `id`.** It replaces the earlier `hidden: Boolean!` placeholder. The client keys entries by `${__typename}:${id}`; "is this me" compares `User` entries only, because you are never hidden from yourself.

### D3. Schema (SDL diff)

**B1a.** `src/main/resources/graphql/user.graphqls`, after `type User`:

```graphql
+"""
+Someone you are in a block with (you blocked them, or they blocked you), shown in their place on a game: on a team's
+roster, as a singles side, on a stat line, as an editor, or as an invitee. Says nothing about who they are and carries
+no account id. Show "Hidden player"; it links nowhere.
+"""
+type HiddenUser {
+  """
+  A handle for this person on this game, for you only. Not an account id: it differs on every other game and for
+  every other viewer, and cannot be turned into an account id. The same on every field of this game, so a stat line
+  can be matched to its roster entry. Pass it to removeHiddenUserFromTeamInstance or removeHiddenGameEditor.
+  """
+  id: ID!
+}
+
+"""A person on a game: an account, or a HiddenUser in its place. Use __typename to tell them apart."""
+union GameUser = User | HiddenUser
```

`src/main/resources/graphql/game.graphqls`:

```graphql
 """That a game's result was entered after it was played, and by whom."""
 type GameRecording {
-  """Null if that account was deleted."""
+  """Null if that account was deleted, or if you and that account are in a block (either of you blocked the other)."""
   recordedBy: User
   recordedAt: DateTime!
 }
```

```graphql
 type GuestParticipant implements Node {
   id: ID!
   displayName: String!
-  addedBy: User!
+  """
+  The account that added the guest. Null if you and that account are in a block (either of you blocked the other).
+  Never null on your own guests (CurrentUser.guests).
+  """
+  addedBy: User
 }
```

The type description loses "addedBy is the account that added the guest." B2b-2 edits the same description (`:228-230`); B1a rebases over it (D14).

```graphql
 type TeamInstance implements Node & GameParticipant {
   id: ID!
   name: String
   description: String
-  roster: [User!]!
+  """
+  The accounts on this team. Someone you are in a block with (either of you blocked the other) is a HiddenUser, listed
+  after everyone you can see. Guests are in guests.
+  """
+  roster: [GameUser!]!
   guests: [GuestParticipant!]!
   metadata: ParticipantMetadata
 }
```

```graphql
 type IndividualParticipant implements Node & GameParticipant {
   id: ID!
   """
-  The participant — either a registered user or a named guest. Null for a former player: someone who removed themselves
-  from this recorded singles game; their side and its score stay (show "Former player").
+  The participant: a registered user, a named guest, or a HiddenUser in place of someone you are in a block with
+  (either of you blocked the other). Null for a former player: someone who removed themselves from this recorded
+  singles game; their side and its score stay (show "Former player").
   Use __typename to distinguish; IDs are not globally unique across User and GuestParticipant.
   """
   participant: IndividualParticipantWho
   metadata: ParticipantMetadata
 }

 """
-The participant — either a registered user or a named guest.
+The participant: a registered user, a named guest, or a HiddenUser.
 Use __typename to distinguish; IDs are not globally unique across User and GuestParticipant.
 """
-union IndividualParticipantWho = User | GuestParticipant
+union IndividualParticipantWho = User | GuestParticipant | HiddenUser
```

```graphql
-  """Accounts that removed themselves from this recorded game, who cannot be added back. Empty unless the viewer is the owner or an editor."""
+  """
+  Accounts that removed themselves from this recorded game, who cannot be added back. Empty unless the viewer is the
+  owner or an editor. Leaves out accounts you are in a block with (either of you blocked the other).
+  """
   selfRemovedUsers: [User!]!
```

Removal by handle (D19), next to `removeUserFromTeamInstance` in `game.graphqls` and `schema.graphqls`:

```graphql
+"""Remove a team member shown to you as a HiddenUser."""
+input RemoveHiddenUserFromTeamInstanceInput {
+  teamInstanceId: ID!
+  """HiddenUser.id as this team's game showed it to you."""
+  hiddenUserId: ID!
+}
+
+type RemoveHiddenUserFromTeamInstanceResponse {
+  teamInstance: TeamInstance!
+}
+
+"""
+No one on this team matches that HiddenUser.id for you: they already left, or the handle is from another game,
+another viewer, or malformed.
+"""
+type HiddenUserNotFoundError implements Error {
+  message: String!
+}
+
+union RemoveHiddenUserFromTeamInstanceResult =
+    RemoveHiddenUserFromTeamInstanceResponse | TeamInstanceNotFoundError | HiddenUserNotFoundError | GameReadOnlyError

 type Mutation {
+  """
+  Remove a team member shown to you as a HiddenUser. Who may: the same as removing someone else by account id (the
+  game's owner or an editor, or an admin of its league or group).
+  """
+  removeHiddenUserFromTeamInstance(input: RemoveHiddenUserFromTeamInstanceInput!): RemoveHiddenUserFromTeamInstanceResult!
 }
```

**B1b.** `statistics.graphqls`, for each of the ten stats types:

```graphql
-  user: User!
+  """The player. A HiddenUser if you and they are in a block (either of you blocked the other)."""
+  user: GameUser!
```

`game.graphqls`:

```graphql
-type GameMember implements HasUser & Node {
+type GameMember implements Node {
   id: ID!
-  user: User!
+  """The owner or editor. A HiddenUser if you and they are in a block (either of you blocked the other)."""
+  user: GameUser!
   role: GameRole!
 }
```

```graphql
 type GameInvitation implements Node {
   id: ID!
   game: Game!
-  """The user who sent the invitation."""
-  inviter: User!
-  """The user being invited."""
-  invitee: User!
+  """The user who sent the invitation. Null if you and they are in a block (either of you blocked the other)."""
+  inviter: User
+  """The user being invited. A HiddenUser if you and they are in a block (either of you blocked the other)."""
+  invitee: GameUser!
```

```graphql
+"""Remove an editor shown to you as a HiddenUser. Owner only, as removeGameEditor."""
+input RemoveHiddenGameEditorInput {
+  gameId: ID!
+  """HiddenUser.id as this game showed it to you."""
+  hiddenUserId: ID!
+}
+
+union RemoveHiddenGameEditorResult = RemoveGameEditorResponse | GameNotFoundError | HiddenUserNotFoundError
+
 type Mutation {
+  removeHiddenGameEditor(input: RemoveHiddenGameEditorInput!): RemoveHiddenGameEditorResult!
 }
```

`league/game-result.graphqls`: `reportedBy` and `confirmedBy` keep `User` (already nullable) and gain "Null if … or if you and that account are in a block (either of you blocked the other)."

**Breaking for selections:** `roster` (B1a); `*Stats.user`, `GameMember.user`, `GameInvitation.invitee` (B1b): fields selected directly on them become invalid. C1 changes every such selection first (D13). Non-breaking for selections: the new `IndividualParticipantWho` member; `addedBy`, `inviter` going nullable (the client handles a null `inviter`, D13); `GameMember` leaving `HasUser` (no client selection names `HasUser`).

### D4. Hidden entries come last in `roster`

`roster` lists visible `User`s in today's order, then one `HiddenUser` per hidden member. Today's order is random on each load (E6), so "last" adds no signal beyond the type. Placing hidden entries among visible ones would let any future stable order (by name, by id) place the hidden person relative to people the viewer knows.

### D5. The same entry in both directions

`HiddenUser` does not say who blocked whom. Saying so would tell a blocked viewer "this person blocked you" for each entry, even when the viewer has also blocked someone on the game. Owner question **Q3**; Q5 asks the narrower organizer case.

### D6. One place: `HiddenUsers`, `HiddenUserGraphQLDto`; `BlockedUserRedaction` is deleted

Both classes go in `com.wilton.playground.user.controller.dto`. That package is already a Modulith `@NamedInterface` that `core` and `statistic` import `UserGraphQLDto` from, so no new module edge is needed. The key property class goes in `com.wilton.playground.user.config`.

```java
public record HiddenUserGraphQLDto(String id) {}

@Validated
@ConfigurationProperties(prefix = "playground.hidden-user")
public record HiddenUserProperties(@NotBlank String handleHmacKey) {}

@Component
public class HiddenUsers {
    public static boolean hides(Long userId, @Nullable BlockedUserContext context)
    public static Set<Long> shown(Collection<Long> userIds, @Nullable BlockedUserContext context)
    public Object onGame(UserGraphQLDto user, Long gameId, @Nullable PlaygroundPrincipal viewer, @Nullable BlockedUserContext context)
    public List<Object> playersOnGame(List<UserGraphQLDto> users, Long gameId, @Nullable PlaygroundPrincipal viewer, @Nullable BlockedUserContext context)
    public Optional<Long> accountFor(String hiddenUserId, Long gameId, Collection<Long> candidates, PlaygroundPrincipal viewer)
}
```

- **`hides`.** `BlockedUserContext.orEmpty(context).isBlocked(userId)`. This is the only place the rule "in a block means hidden" is written.
- **`shown`.** The ids `hides` keeps. The attribution and left-out resolvers use it before loading users.
- **`onGame`.** The user, or `new HiddenUserGraphQLDto(handle(viewer, gameId, user.id()))`.
- **`playersOnGame`.** The users `hides` keeps, in order, then one hidden entry for each user it drops (D4).
- **`accountFor`.** The one candidate whose handle equals `hiddenUserId` (constant-time compare), or empty. Used by both removal mutations (D19).
- **`handle`** (private). Base64url, no padding, of the first 16 bytes of HMAC-SHA256 under `handleHmacKey` of `"hidden-user|" + viewerId + "|" + gameId + "|" + userId`. 22 characters. Modelled on `IcalFeedTokenCodec.mac` (E19). A `GeneralSecurityException` becomes `IllegalStateException("HMAC computation failed")`, with no data.
- **Key.** `playground.hidden-user.handle-hmac-key`, at least 32 bytes, validated at startup as `IcalProperties` does; set next to `playground.ical.feed-hmac-keys` in `application-local.yaml` (`:38-40`) and in `AbstractIntegrationTest`'s `@DynamicPropertySource` (`:76`). A missing key fails startup, as the iCal key does; nothing is deployed. Not versioned: a handle lives only as long as a page. Rotating the key makes handles on open pages answer `HiddenUserNotFoundError`, and the client reloads.
- **Controller test slices (E20).** `src/test/java/com/wilton/playground/common/graphql/AbstractGraphQlTest.java` imports the real `HiddenUsers`, enables `HiddenUserProperties` (`@EnableConfigurationProperties`) and sets a test key (`@TestPropertySource(properties = "playground.hidden-user.handle-hmac-key=graphql-slice-test-hidden-user-key-0123456789")`). So the six `@GraphQlTest` classes that load a controller using it (`GameParticipantControllerGraphQlTest`, `GameRecordingControllerGraphQlTest`, `GameMemberControllerGraphQlTest`, `GameInvitationControllerGraphQlTest`, and the stats controller tests) start, and assert the real hidden shape. Never `@MockitoBean HiddenUsers`: a mock returns null from `onGame` and hollows out exactly the tests that matter.
- **Game id.** `TeamInstanceGraphQLDto` and `IndividualParticipantGraphQLDto` gain `Long gameId`, filled by their converters from `getGame().getId()` (a Hibernate proxy answers the id without loading). Stats DTOs already carry `getGameId()`, `GameMemberGraphQLDto` gets `gameId` from `Game.members`' source, and `GameInvitationGraphQLDto` already has `gameId`.

Resolvers (B1a):

| Resolver | Change |
|---|---|
| `GameParticipantController.roster` | Returns `Map<TeamInstanceGraphQLDto, List<Object>>`. Converts as today, then `hiddenUsers.playersOnGame(userDtos, team.gameId(), principal, ctx)`. Drops the `if (blockedUserContext != null)` branch. |
| `GameParticipantController.participant` | Converts as today. Each `UserGraphQLDto` value goes through `hiddenUsers.onGame`. The `replaceAll` block is removed. |
| `GameParticipantController.selfRemovedUsers` | Loads only `HiddenUsers.shown(userIds, ctx)`. If that set is empty, skips `getUsers` (keep the guard; review §7 item 5). The existing `.filter(Objects::nonNull)` already drops ids with no loaded user. |
| `GameParticipantController.guestAddedBy` | Loads only `shown(...)`, with the same empty guard. A guest whose adder is hidden maps to null (the map is already a `HashMap`). |
| `GameRecordingController.recordedBy` | Loads only `shown(...)`. The existing `isEmpty` guard covers the rest. |

Resolvers (B1b) are in D20 and D21.

- **No id-only `User` exists afterwards.** The only producer of `UserGraphQLDto` in `core` is `ConversionService` (`PlaygroundUserToUserGraphQLDto`), which fills every field.
- **No `GraphQLConfig` change.** `HiddenUserGraphQLDto` resolves to `HiddenUser` through `ClassNameTypeResolver` (E3), in both `GameUser` and `IndividualParticipantWho`.

### D7. Anonymous viewers and missing context hide no one

`HiddenUsers` treats a null context as empty, as `BlockedUserContext.orEmpty` does. An anonymous viewer is in no block, so no handle is ever computed without a viewer. This matches today, where anonymous HTTP requests never redact. What that leaves open is in §8.

### D8. Guard: classify every field that can return a `User`

`SchemaConventionsTest` gets a nested class, `BlockedUsers`, modelled on `ReadGatedFields.everyLeagueGroupOrOwnerTypedFieldIsClassified` (`:156-180`):

```java
enum BlockTreatment { GAME_USER, NULL_WHEN_HIDDEN, LEFT_OUT_WHEN_HIDDEN, NOT_REACHABLE_IN_A_BLOCK, SHOWN }
record UserFieldRule(BlockTreatment treatment, @Nullable String pinningTest) {}
static final Map<String, UserFieldRule> USER_FIELDS = Map.ofEntries(...);
```

`GAME_USER` replaces the earlier `PLAYER_SLOT`, because the treatment now covers stat lines, editors and invitees too. `pinningTest` is `"ClassSimpleName#method"` (nested classes as `Outer.Inner#method`).

Tests:

1. **`everyFieldThatCanReturnAUserIsClassified`.**
   - Collects every field of every object type and interface (`GraphQLFieldsContainer`, from the merged `graphQlSource.schema()`, so `extend type` fields are included) whose unwrapped type is `User`, a union with `User` as a member, **or an interface `User` implements** (today `Node`, so `Edge.node: Node!` and `Query.node`, if present).
   - Asserts the set equals `USER_FIELDS.keySet()`.
   - Failure message: "A field that can return a User was added or removed. Classify it in USER_FIELDS. SHOWN is a backlog entry, not a decision that it is safe: route the resolver through HiddenUsers unless the person cannot be in a block with the viewer there."
2. **`gameUserFieldsAreUnionsWithHiddenUser`.** Every `GAME_USER` field unwraps to a union containing both `User` and `HiddenUser`.
3. **`nullWhenHiddenFieldsAreNullable`.** Every `NULL_WHEN_HIDDEN` field's own type is nullable `User`.
4. **`leftOutFieldsAreLists`.** Every `LEFT_OUT_WHEN_HIDDEN` field is a list.
5. **`hiddenUserIsOnlyInGameUserUnions`.** `HiddenUser` is a member of exactly `GameUser` and `IndividualParticipantWho`.
6. **`hiddenFieldsDocumentTheBlock`.** The description of every `GAME_USER`, `NULL_WHEN_HIDDEN` and `LEFT_OUT_WHEN_HIDDEN` field contains "in a block".
7. **`everyHidingRuleNamesAnExistingTest`.** Every entry that is not `SHOWN` has a `pinningTest`, and that class and method exist (reflection over `com.wilton.playground`). A reviewer then sees that a new entry came with a behavioural test, and a renamed pinning test fails the guard.

**Dropped: a test that each hiding resolver takes the block context.** A resolver can take `BlockedUserContext` and ignore it: the ten stats `user` mappings declare it today and `AbstractStatisticController.batchMapUser` (`:54-87`) never reads it, so the stat-row leak would pass such a test. It would also need upkeep (mappings without `typeName`/`field`, the `HasUser` interface mapping, `AbstractStatisticController` subclasses) for no signal.

**What the guard can and cannot prove.** Tests 1–6 check the schema. Test 7 checks that a behavioural test exists, not what it asserts. **The pinning tests are the only behavioural guard**: nothing generic proves that a resolver applies `HiddenUsers`. A full resolver-level harness (driving each classified field with a block in place and asserting the shape) would need a fixture per field across ten sports, editors and invitations; that is not cheap, and the pinning tests already do it field by field. So: no generic harness.

**Classification after B1b** (`7fa12d13` has **82** fields typed `User` or a union containing it; the interface rule adds `Edge.node` and any `Query.node`). Count again when writing the map. The implementer must confirm each `NOT_REACHABLE_IN_A_BLOCK` entry against the code; any that cannot be confirmed becomes `SHOWN`.

- `GAME_USER` (14): `TeamInstance.roster`, `IndividualParticipant.participant` (B1a); the ten `*Stats.user`, `GameMember.user`, `GameInvitation.invitee` (B1b).
- `NULL_WHEN_HIDDEN` (5): `GameRecording.recordedBy`, `GuestParticipant.addedBy` (B1a); `GameInvitation.inviter`, `GameResult.reportedBy`, `GameResult.confirmedBy` (B1b). `GameTag.addedBy` joins with B2b-3.
- `LEFT_OUT_WHEN_HIDDEN` (1): `Game.selfRemovedUsers`.
- `NOT_REACHABLE_IN_A_BLOCK`:
  - `Query.user` (null in a block);
  - `Follow.follower` and `Follow.following` (`filterBlockedFromWindow`);
  - `ViewerFollowingUsers.nodes` (`blockUser` deletes the follows);
  - `FollowRequest.requester` and `FollowRequest.target` (follow requests are deleted);
  - `FollowUserResponse.user` and `UnfollowUserResponse.user` (follow refused in a block);
  - `GameMedia.addedBy` and its four implementers (media by a blocked user is hidden by Cerbos, `game_media.yaml`).
- `SHOWN`: the rest, the backlog for F5:
  - `UserEdge.node` (`blockedUsers` lists the people you blocked on purpose, E9), and `Edge.node`/`Query.node` (abstract; concrete edges are classified on their own);
  - `HasUser.user` and chat (6, including `ChatRoomMember.user`);
  - group (4), RSVP (3), invitation (7), league (8), organization (3), and the notification actor fields (17).

In B1a the B1b fields are `SHOWN`; B1b moves them.

**Rejected:** a source-scan test for `new UserGraphQLDto()`. It is brittle, and 24 tests construct the DTO legitimately. Deleting `BlockedUserRedaction` removes the only builder of id-only users.

### D9. Spring GraphQL specifics (settled, §7)

- **Type resolution.** Through the default `ClassNameTypeResolver` (E3). The `TypeResolution` convention test then demands `HiddenUserGraphQLDto` exists, which it will.
- **Batch mapping.** `@BatchMapping` returning `Map<K, List<Object>>` for `[GameUser!]!` and `Map<K, Object>` for `GameUser!` works (§7 item 1).
- **The `id` field.** A record component, read by `PropertyDataFetcher` as `GuestParticipantGraphQLDto.displayName()` is.
- **`GameMember` leaving `HasUser` (B1b).** `UserController`'s `@BatchMapping(typeName = "HasUser", field = "user")` stops applying to `GameMember`, so `GameMemberController` gains its own `@BatchMapping(typeName = "GameMember", field = "user")`, and `GameMemberGraphQLDto` stops implementing `HasUserGraphQLDto`. Check at startup that the schema inspection report lists no unmapped `GameMember.user` and that the `HasUser` mapping still covers chat and league memberships.
- **What the two existing unit tests become.**
  - `GameParticipantControllerGraphQlTest.selfRemovedUsers_blockedUser_isRedacted` (`:1506-1530`) becomes `selfRemovedUsers_blockedUser_isLeftOut`. Ids `containsExactly("7")`. `playgroundUserService.getUsers` is stubbed and verified with `Set.of(7L)` only. It also selects `username displayName` to prove no error.
  - `GameRecordingControllerGraphQlTest.recording_recordedBy_blockedUser_isRedactedToId` (`:419-442`) becomes `recording_recordedBy_blockedUser_isNull`. `recordedAt` is present, `recordedBy` `valueIsNull()`, and there are no errors. `verifyNoInteractions(playgroundUserService)`, because the only id is hidden.

### D10. *Replaced.* ~~A replace-style roster update keeps members hidden from the caller (B2)~~

Taken out of this series after review finding 4. No client sends `userIds` on an update (E8), the rule had holes (explicit null, the batch null case, unlocked league and group rosters), and removal by handle (D19) makes it unnecessary for the seat-holding case. The hole that remains is described in F7, to be decided when the first replace-style caller is designed.

### D11. *Replaced by D19.* ~~No way to remove a hidden team member through the hidden entry~~

### D12. `GameTag.addedBy` (plan-B2b, not built) follows the attribution rule

It is an attribution, so it stays nullable `User` and is null in a block, exactly as plan-B2b DC3 already says. It should not become `HiddenUser`. Changes to `.claudedoc/0109-log-played-game/plan-B2b.md`:

- **D11 step 2.** Becomes `HiddenUsers.shown(ids, blockedUserContext)` instead of its own `isBlocked` filter. Step 3 loads those.
- **D11 "Departure".** No longer a departure. It follows this design's D1. Reword it to say so.
- **DC3, F13 and Q3.**
  - DC3's reason "the id-only redaction would make the client's `displayName` selection error" is obsolete. Its reason is now D1.
  - F13's description of the redaction becomes history: id-only redaction is gone after B1a.
  - plan-B2b Q3 is answered by this design's Q1. If Q1 is answered "nothing", it is unchanged. If the owner ever wants a name there, both change together.
- **The guard.** B2b-3 lands after B1a (D14) and adds `GameTag.addedBy → NULL_WHEN_HIDDEN` with its pinning test to `USER_FIELDS`; D8 test 1 forces it.
- **Conflict.** B2b-2 edits the `GuestParticipant` description (`game.graphqls:228-230`) that D3 rewrites: one textual conflict, which B1a resolves by landing after B2b-2. B2b-2's edits to `GameRecordingControllerGraphQlTest` (`:117-120`, `:326-395`) are separate hunks from D9's.

### D13. Client change (C1, C2a, C2b)

Every selection of a changed field, from `grep` on client `main` `c4cdb32` and on `playground-web-client-w2a`. C1's exit check: each hit below uses `__on`, and `grep -rn "roster\|user: userRefFragment\|user: { id: true, displayName: true }\|invitee\|inviter" src` shows no other selection of these fields.

| Field (changes in) | File and line (client `main`) | C1 change |
|---|---|---|
| `TeamInstance.roster` (B1a) | `src/lib/graphql-fragments.ts:271` (`participantNodeFragment`), `:311` (`participantDetailNodeFragment`) | `roster: gameUserFragment` |
| | `src/hooks/use-game-subscription.ts:89` | same |
| | `src/app/[locale]/game/participant-actions.ts:50` (`addTeamParticipant`), `:161` (`updateTeamParticipant`), `:206` (`joinTeam`), `:248` (`leaveTeam`) | `roster: { __typename: true, __on: [{ __typeName: "User", id: true, displayName: true }] }` |
| `IndividualParticipant.participant` (B1a) | `graphql-fragments.ts:284`, `:324`; `use-game-subscription.ts:73`, `:77` (via the fragments); `participant-actions.ts:98` (`addIndividualParticipant`) | none: already `__typename` with `... on User` and `... on GuestParticipant` |
| `GuestParticipant.addedBy` (B1a) | not selected | none |
| `GameRecording.recordedBy` (B1a) | w2a `src/app/[locale]/game/[id]/load-game.ts:18` | none: null already hides the line |
| `Game.selfRemovedUsers` (B1a) | not selected; a later W2a PR adds it (w2a `design.md:1236`) | none; that PR lands after B1a (D14) |
| `*Stats.user` (B1b) | game page stats queries: `src/app/[locale]/game/[id]/page.tsx:182` (basketball), `:222` (pickleball), `:254` (volleyball), `:284` (tennis), `:319`/`:346`/`:370` (football offensive, defensive, special teams), `:410`/`:435`/`:460` (baseball batting, pitching, fielding); on w2a the same ten in `page.tsx` from `:146` | `user: gameUserFragment` |
| | `use-game-subscription.ts:98` (`BasketballStatsSavedEvent.basketballStats`) | same |
| | save responses: `basketball-stats-actions.ts:47`; `baseball-stats-actions.ts:54`, `:193`, `:322`; `volleyball-stats-actions.ts:44`; `tennis-stats-actions.ts:49`; `pickleball-stats-actions.ts:47`; `football-stats-actions.ts:57`, `:198`, `:337` (all under `src/app/[locale]/game/`) | `user: { __typename: true, __on: [{ __typeName: "User", id: true, displayName: true }] }` |
| `GameMember.user` (B1b) | `src/app/[locale]/game/actions.ts:44` (`gameMemberSelection`, used by `addGameEditor` `:599` and `transferGameOwnership` `:664`), `:566` (`loadGameMembers`) | `user: { __typename: true, __on: [{ __typeName: "User", id … username }] }` |
| `GameInvitation.invitee` (B1b) | `graphql-fragments.ts:398` (`gameInvitationFragment`, used by `invitation-actions.ts:215`) | `invitee: { __typename: true, __on: [{ __typeName: "User", ...notificationUserRefFragment }] }` |
| `GameInvitation.inviter` (B1b, nullable) | `graphql-fragments.ts:397`, `:407` (`viewerInvitationFragment`, used by the game page, `feed/actions.ts`, `games/page.tsx`) | selection unchanged; types and `invitation-action-card.tsx:64` handle null |
| `GameResult.reportedBy`/`confirmedBy` (B1b) | not selected | none |

Not changed (other types, follow-ups): `graphql-fragments.ts:63` (`GameMedia.addedBy`, not reachable), `:371`/`:375` (notification `addedBy`/`inviter`, F5).

**Fragment** (`src/lib/graphql-fragments.ts`):

```ts
export const gameUserFragment = {
  __typename: true,
  __on: [{ __typeName: "User", ...userRefFragment }],
};
```

**The game page file.** W2a-1 moved the game query to `load-game.ts`; the roster reaches it through `participantDetailNodeFragment`, so C1 does not touch the game query. The ten stats queries are still in `page.tsx` on W2a (E13), so C1 changes `user: userRefFragment` to `user: gameUserFragment` on those ten lines and nothing else in that file. C1 lands after W2a-1 (D14), so the edit is made on top of the move; W2a-1 does not touch the stats region. If no use of `userRefFragment` is left in `page.tsx`, C1 drops its import there. The stats filter below goes in `game-stats.tsx`, not `page.tsx`.

**Types** (`src/lib/types/game.ts` and `src/lib/types/stats/*`):

- `export interface HiddenUser { __typename: "HiddenUser" }` in C1; C2a adds `id: string`.
- `export type GameUser = UserRef | HiddenUser`; `TeamInstanceNode.roster`, `TeamInstanceDetail.roster: GameUser[]`; each `*StatsNode.user: GameUser`; `GameMember.user: GameUser`; `GameInvitation.invitee: GameUser`, `inviter: UserRef | null`.
- `IndividualParticipantWho = UserRef | GuestParticipant | HiddenUser`.
- `export function isUserRef(member: GameUser | IndividualParticipantWho | null): member is UserRef`.
- Also `src/lib/types/game-event.ts` and the live reducer types.

**Rendering a hidden entry (C1).**

- A row or card with a neutral placeholder avatar (Lucide `UserRound`, `aria-hidden`) and "Hidden player" (`messages/en.json` `game.participants.hiddenPlayer`) in muted Typography. No `Link`, never marked "You". Counted in the team size.
- **Remove controls.** Ruling: a hidden entry gets a remove control wherever a normal entry has one. In C1 that is possible only where the existing control does not need the account id: a hidden **singles side** keeps its remove control, which uses `IndividualParticipant.id` (`removeGameParticipant`). Hidden **team members** get their remove control in C2a and hidden **editors** theirs in C2b, because the handle cannot be selected before the field becomes a union (`... on HiddenUser { id }` is invalid on today's schema, §7 item 4).

**Components (C1).**

- `src/components/game/team-card.tsx`: `isUserOnTeam` (`:72`) uses `isUserRef(u) && u.id === currentUserId`. The roster map (`:204`) renders `RosterRow` for `User` and `HiddenRosterRow` for `HiddenUser` (key by index in C1, `HiddenUser:${id}` in C2a). The header count (`:143`) stays `team.roster.length`.
- `src/components/game/individual-participant-list.tsx`: the `listedParticipants` filter (`:45-49`) keeps `HiddenUser` sides. The card (`:130-150`) renders the hidden placeholder instead of "Former player", with no avatar link; the remove control stays.
- `src/components/game/score/participant-utils.ts`: `deriveTeamName` names visible members only and adds hidden ones to the `+N` count (`[Ann, hidden]` → "Ann +1"; only hidden → the fallback); `getParticipantName` returns "Hidden player" for a `HiddenUser`.
- `src/components/game/game-stats.tsx`:
  - `userIds`/`users` (`:78-79`) from `isUserRef` entries only; no stats entry for a hidden player (F9).
  - **Stats filter.** Every group, the team groups and the fallback group (`:84-101`), gets only rows whose `user` is a `User` whose id belongs to a participant the page lists as a `User` (a roster `User` or a singles `User` side). So a singles stats table never shows a name next to "Hidden player": between B1a and B1b the row still carries the name and is dropped by this filter; after B1b it arrives as `HiddenUser` and is dropped too. A side effect is intended: rows of a former player, whose side shows "Former player", are dropped as well, so the table and the participant list agree.
  - The rows are still in the server-rendered payload until B1b. B1b closes that.
- `src/components/game/game-participants.tsx:50` and `src/components/game/live/game-detail-client.tsx:185`: guard with `isUserRef`.
- `src/components/game/manage-editors-dialog.tsx`: renders a hidden editor as "Hidden player" (no link). Transfer and remove are built from `member.user.id` today (`:125`, `:141`, `:152`), so a hidden editor gets **no transfer-ownership control, ever**: there is no transfer by handle, and a transfer into a block should not be offered. The remove control comes in C2b. `memberUserIds` (`:152`) takes `User` entries only.
- `src/components/game/live/game-live-reducer.ts` (`:51-63`): keys incoming and existing stats rows by `user.id`. In C1 a hidden row has no `id`, so all hidden rows would share the key `undefined` and overwrite one another. The reducer skips rows whose `user` is not a `User`, in both the incoming and the existing lists, and its types say so. In C2b the reducer keys by `${user.__typename}:${user.id}`, so a handle (a 22-character string) never collides with an account id.
- `src/components/game/invitation-action-card.tsx:64`: with a null `inviter`, "You're invited" without a name (`messages/en.json`).
- The organizer's invitation list (`invitation-actions.ts:215` consumer): a hidden invitee is "Hidden player".

**Tests (C1).**

- Contract tests (`validateOperation` from `__tests__/helpers/schema-contract.ts`) for the four `participant-actions.ts` roster selections, `addIndividualParticipant`, the ten stats queries, the ten save-response selections, `gameMemberSelection`, `loadGameMembers`, `gameInvitationFragment` and `viewerInvitationFragment`. They validate against today's schema in C1 and against the new one after each sync, which is what makes C2a's and C2b's checks cover them.
- Unit (Vitest): `team-card`, `individual-participant-list`, `participant-utils`, `game-stats` (the filter, both group kinds), `manage-editors-dialog` (no transfer control on a hidden editor), `invitation-action-card`, `game-live-reducer` (hidden rows skipped, visible rows unaffected).
- Playwright: a game page whose MSW roster, singles side and stats include `{ __typename: "HiddenUser" }`. It shows "Hidden player", has no link named "Hidden player", shows the singles remove control, and the stats table does not show the hidden person's row.
- Load `/vercel-react-best-practices` and `/web-design-guidelines` first (client CLAUDE.md).

**C2a, hidden-player controls for teams** (after B1a merges):

- `npm run schema:sync`; the contract tests rerun against B1a's SDL.
- `HiddenUser.id: string`. A new `gameUserWithHandleFragment` (`__on: [User…, { __typeName: "HiddenUser", id: true }]`) replaces `gameUserFragment` at the **roster** positions only (`graphql-fragments.ts:271`, `:311`; `use-game-subscription.ts:89`; the four `participant-actions.ts` responses), and `{ __typeName: "HiddenUser", id: true }` joins the `participant` selections. The stats, member and invitee selections keep `gameUserFragment`: those fields are still `User` until B1b, where `... on HiddenUser` is invalid.
- `removeHiddenUserFromTeamInstance({ teamInstanceId, hiddenUserId })` server action, and a remove control on `HiddenRosterRow` wherever `RosterRow` has one, with the same confirm dialog. `HiddenUserNotFoundError` shows "That player is no longer on this team" and reloads.
- Roster keys become `HiddenUser:${id}`.
- Tests: the action (each union member), `team-card` with the control, the contract tests for the changed selections; Playwright for removing a hidden team member.

**C2b, hidden-player controls for editors and stats** (after B1b merges):

- `npm run schema:sync`; the contract tests rerun against B1b's SDL.
- `gameUserWithHandleFragment` at the stats positions (`page.tsx` ten queries, `use-game-subscription.ts:98`, the ten save responses), `gameMemberSelection`, `loadGameMembers` and `gameInvitationFragment.invitee`; `gameUserFragment` is then unused and deleted.
- `removeHiddenGameEditor({ gameId, hiddenUserId })` server action and a remove control on a hidden editor in `manage-editors-dialog.tsx`, with the same confirm; still no transfer control. `HiddenUserNotFoundError` shows "That person is no longer an editor" and reloads.
- Hidden stat rows: the stats filter keeps a `HiddenUser` row whose `id` matches a hidden roster entry or singles side on the page, groups it with that team or side, and shows "Hidden player", read-only. The live reducer keys rows by `${__typename}:${id}` and stops skipping hidden rows.
- Tests: the action, `manage-editors-dialog`, `game-stats` with hidden rows, `game-live-reducer`, contract tests; Playwright for a hidden stat row on a singles game.

### D14. Sequencing

**Backend:** B2b-2 → **B1a** → **B1b** → B2b-3 (B2b-3 needs only B1a; it may land before or after B1b).
**Client:** W2a-1 → **C1** → [B1a] → **C2a** → [B1b] → **C2b**. The W2a PR that selects `selfRemovedUsers` lands after B1a.

1. **W2a-1** first: it is further along, and C1 is small and mechanical to rebase (review finding 7). Expected overlaps: `graphql-fragments.ts` and `types/game.ts` in separate hunks; `__tests__/lib/graphql-fragments.test.ts`, where both add cases, is a likely textual conflict.
2. **C1.**
   - `... on User { … }` inside a field of type `User` is valid (§7 item 4), and `__typename` is valid anywhere, so every C1 selection validates against today's schema and against B1a's and B1b's.
   - C1 works against the current backend: the hidden branches are dead code until B1a.
3. **B2b-2** before B1a: B1a rebases over one description conflict (D12).
4. **B1a.** Client `main` already sends valid selections and renders `HiddenUser`. From here the crash is gone, an organizer can remove a hidden team member through the API, and the removed person cannot rejoin by self-join while in a block with an organizer (D22).
5. **C2a.** Syncs B1a's SDL and adds the team remove control. Valid against backend `main` of its moment: its `... on HiddenUser` selections are only on fields B1a made unions.
6. **B1b.** Client `main` already selects the stats, member and invitation fields through `__on`.
7. **C2b.** Syncs B1b's SDL, adds the editor remove control and hidden stat rows.

Between B1a and C2a a hidden team member shows without a remove control, and between B1b and C2b a hidden editor does. Today the same organizer's game page fails to load (R3), so neither window is worse than `main` today; keep them short.

### D15. Size and split

| PR | Production | Tests | Total |
|---|---|---|---|
| **C1** client: tolerant selections, hidden rendering, stats filter | ~365: `gameUserFragment`, ~30 selections (D13 table), types, ten components including the live reducer, i18n | ~680: contract ~250, unit ~290, Playwright ~120, fixtures ~20 | **~1,050** |
| **B1a** backend: `HiddenUser`, handle, five fields, team removal by handle, self-join refusal, guard | ~460: SDL ~90; `HiddenUserGraphQLDto`, `HiddenUsers`, `HiddenUserProperties`, config ~140; participant DTO `gameId` ~15; five resolvers ~70; `removeHiddenUserFromTeamInstance` (controller, service, error DTO) ~100; self-join refusal ~60 (D22); `BlockedUserRedaction` −18 | ~1,990: investigation tests ~150 changed; new integration ~650; removal by handle ~300; self-join ~250; controller ~200 (with the slice setup, D6); `HiddenUsersTest` ~120; `SchemaConventionsTest.BlockedUsers` ~200; changed-meaning tests ~80; mechanical `... on User` edits in nine files ~40 | **~2,450** |
| **C2a** client: hidden-player controls for teams | ~160: SDL sync ~75, `gameUserWithHandleFragment` at roster and participant positions ~25, `removeHiddenUserFromTeamInstance` action ~35, control on `HiddenRosterRow` ~25 | ~170: action ~60, `team-card` ~50, contract ~20, Playwright ~40 | **~330** |
| **B1b** backend: stats, editors, invitations, result, editor removal by handle | ~300: SDL ~60; `AbstractStatisticController.batchMapUser` and ten `user` mappings ~60; `GameMember.user` mapping ~40; `removeHiddenGameEditor` ~70; invitations (adding the block context) ~40; game result ~30 | ~1,050: stats ~300; editors and removal ~250; invitations ~150; game result ~100; controller tests ~200; convention map ~50 | **~1,350** |
| **C2b** client: hidden-player controls for editors and stats | ~190: SDL sync ~50, handle at stats, member and invitee positions ~30, `removeHiddenGameEditor` action ~35, editor control ~25, hidden stat rows and reducer keys ~50 | ~200: action ~60, `manage-editors-dialog` ~40, `game-stats` ~40, reducer ~20, Playwright ~40 | **~390** |

- **B1 is two PRs.** One PR would be about 3,800 lines, most of them tests, over two different concerns.
- **The cut.** B1a is everything needed to fix the crash and to keep a seat removable for good: the five crashing fields, the hidden shape with its handle, team removal by handle, the self-join refusal that stops the removed person rejoining (D22), and the guard. B1b applies the same helper to the other fields on the same game, which today leak (full user) but do not crash, and adds editor removal. B1b depends on B1a's `HiddenUsers` and `GameUser`; B1a depends on nothing in B1b. Each leaves `main` consistent: after B1a the B1b fields are `SHOWN` in the guard, which is today's behaviour.
- **Not split further.** Removal by handle and the self-join refusal stay in B1a: shipping the hidden shape without a way to remove would create the seat-holding hole on `main`, and removal without the refusal leaves it open as a loop. The guard belongs with the change it guards.
- **C2 is two PRs**, each a feature ("hidden-player controls"), not a schema sync: C2a needs only B1a, so the team remove control does not wait for B1b.

### D16. What does not change

- **Database.** No migration; nothing in `V1__initial_schema.sql`. The handle needs no stored value (D19).
- **Cerbos.** No policy change. Both removal mutations use the existing rules (E17, `removeEditor`'s `REMOVE_EDITOR`).
- **Events.** No new events, and no change to `GameEventPublisher` payloads. The events carry ids only, and the hidden shape is applied when the subscription's selection is resolved.
- **Logging.** No log lines. No exception message or error extension carries an id, a handle or a name: `HiddenUserNotFoundError.message` is fixed text, and the handle is never logged.
- **Repositories.** No new derived queries.
- **Configuration.** One new property, `playground.hidden-user.handle-hmac-key`.

### D17. Every other path to these fields

`@BatchMapping`/`@SchemaMapping` are registered per type and field, so every path that reaches a changed field goes through the same resolver, with the operation's `BlockedUserContext` (E5).

| Path (root → … → affected type) | Covered |
|---|---|
| `game`, `games`, `followingActivityFeed`, `Group.games`, `Season.games`, `GameSeriesOccurrence.materializedGame` | B1a; B1b for stats, members, invitations, result |
| Mutation responses reaching a `Game`: `createGame`, `updateGame`, `startGame`, `endGame`, `finalizeGameResults`, `unfinalizeGameResults`, `cancelGame`, `logGame`, `createScheduledGame(s)`, `rescheduleGame`, `forfeitGame`, `confirmGameResult`, `disputeGameResult`, `voidGameResult`, `createGameFromSeriesOccurrence` | same |
| Mutation responses reaching a participant directly: `addGameParticipant(s)`, `updateGameParticipant(s)`, `add/removeUser(s)To/FromTeamInstance`, `addGuestToTeamInstance`, `refreshTeamInstanceFromTeam`, `removeHiddenUserFromTeamInstance` | B1a |
| Stats queries (`*Stats(input: { gameIds })` and `{ userIds }`) and save responses | B1b. Rows found by `userIds` for someone in a block come back as `HiddenUser`; that the rows are found at all is F4. |
| `addGameEditor`, `transferGameOwnership` responses (`GameMember`) | B1b; the subject is never hidden from the owner who just named them, unless a block exists, in which case `HiddenUser` |
| `Game.invitations`, `viewerInvitation`, and the top-level invitation lists | B1b |
| Subscription `gameEvents`: `GameEvent.game`, `GameScoreUpdatedEvent.participant`, `GameParticipantAddedEvent.participant`, `TeamRosterUpdatedEvent.teamInstance`, `BasketballStatsSavedEvent.basketballStats[]` (`.user` in B1b, `.game`) | Yes. **Caveat:** the block set is loaded at first use and then kept (E5), so a block made during a live subscription takes effect on resubscribe (F6). |
| Subscription `notificationEvents` and query `notifications`: `Notification.game` on 16 notification types | Yes, through `game` |
| `GameResult.winnerTeamInstance`, `*Stats.game` (10 types) | Yes |
| `CurrentUser.guests` → `GuestParticipant.addedBy` | Yes; never hidden (always the viewer) |
| **Not on a game:** `AddedToGameNotification.addedBy`, `GameInvitationReceivedNotification.inviter`, `GameResult*Notification` actors, league and group actor fields, chat | **Not covered.** Full user in a block: a leak, not a crash. `SHOWN` in D8; F5. |

`Game.media` (`GameMedia.addedBy`) is not reachable in a block (Cerbos hides media added by a blocked user), and `Game.viewerFollowingUsers` is not either (blocking deletes the follows). No other field on `Game` or its participant types returns a `User` (D8 classification).

### D18. Tests

**The 16 investigation tests (B1a).** Rename the class to `BlockedUsersOnSharedGamesIntegrationTest`, since `BlockedUserRedaction` is deleted. The selection constant changes to `roster { __typename ... on User { %1$s } ... on HiddenUser { id } }`.

- **Failing first.**
  - The constant is valid against today's schema with `... on HiddenUser` left out. Write the failing-first commit without that part and add it after the SDL change.
  - Every red test must fail with `NullValueInNonNullableField`, **not** a validation error. That also proves the client's tolerant selection (D14).

| Test | As is, or changed |
|---|---|
| `viewerBlocksSinglesOpponent_…` | **As is**: fails first. Add: participant `__typename == "HiddenUser"` with an `id` (not null). |
| `viewerBlocksOwner_teamGuestAddedByOwner_…` | **As is**: fails first. Add: `addedBy` null. |
| `leaverBlocksOwner_ownerReadsSelfRemovedUsers_…` | **As is**: fails first. Add: list empty. |
| `viewerBlocksRecorder_viewerReadsRecordedBy_noError` | **As is**: fails first. |
| `viewerBlocksRecorder_recordedByIsNullable_…` | **As is**: guard, stays green. |
| `viewerBlocksRosterMember_viewerReadsGame_…`, `rosterMemberBlocksViewer_viewerReadsGame_…`, `…_myGames_…`, `…_followingActivityFeed_…`, `…_discover_…`, `rosterMemberBlocksOwner_ownerReadsOwnGame_…`, `accountInABlockWithTheViewer_selfJoins…_viewersGameStaysReadable` | **Selection changes** (the constant). Still failing first. Add: the team holds one `HiddenUser`, last, whose `id` is not the account id. |
| `selfJoin_ontoATeamWithSomeoneInABlockWithTheJoiner_joinResponseCarriesTheTeam` | **Selection changes** (`roster { __typename ... on User { id displayName } }`). Still failing first. Add: the viewer appears as `HiddenUser` in the joiner's response. |
| `viewerBlocksRosterMember_bystanderWithNoBlock_…`, `noBlock_viewerReadsGame…` | **Selection changes**. Guards stay green. Add: everyone is `User`. |
| `viewerBlocksRosterMember_rosterSelectingOnlyIds_…` | **Rewritten** as `…_hiddenEntryCarriesNoAccountId`. It selects `... on User { id } ... on HiddenUser { id }` and asserts the hidden entry has `__typename` `HiddenUser` and an `id` that differs from the account id. It fails first, because today it is a `User` with the account id. |

**New B1a integration tests** (same class unless noted):

- **The other direction for each field.** Singles: the opponent blocks the viewer. Guest `addedBy`: the owner blocks the viewer. `selfRemovedUsers`: the owner blocks the leaver, and a second leaver with no block is still listed. `recordedBy`: the recorder blocks the viewer.
- **Anonymous.** An anonymous reader of a PUBLIC planned game whose roster holds two people in a block with each other sees both as `User`. Same for a PUBLIC singles game.
- **Order.** A team of [visible A, hidden X, visible B] comes back as `User, User, HiddenUser`.
- **No `User` data for a hidden person.** The JSON for a hidden entry has only `__typename` and `id`.
- **The handle.** For one viewer and game, X's `id` is the same in the roster on two reads and in two queries. It differs for X on a second game, and for a second viewer in a block with X on the same game. It is not X's account id or any encoding of it (assert it does not contain the decimal id and is 22 base64url characters).
- **Seat holding (review finding 1).** X self-joins team Away on O's PUBLIC planned game, then blocks O. O reads the game: X is a `HiddenUser`. O calls `removeHiddenUserFromTeamInstance` with that id: X is gone, a `TeamRosterUpdatedEvent` is published, the response's roster has no hidden entry, and X's livestream on the game (if any) ended.
- **Removal by handle, by who calls** (`RemoveHiddenUserFromTeamInstanceIntegrationTest`):
  1. the owner, in a block with the member (either direction) → removed;
  2. an editor in a block with the member → removed;
  3. a league admin on a league game, in a block with a P12-rostered member → removed; a group admin on a group game → removed;
  4. self: not applicable (you are never hidden from yourself); a member passing a handle they hold for someone else is refused as a stranger is;
  5. a stranger, or a member who is not an organizer, with a valid handle taken from an organizer's response → refused exactly as `removeUserFromTeamInstance` refuses them for someone else, before any handle lookup, and the member stays;
  6. a handle for someone who already left → `HiddenUserNotFoundError`, nothing changes;
  7. a handle from another game, and from another viewer on the same game → `HiddenUserNotFoundError`, same message;
  8. a malformed handle (empty, not base64url, wrong length, a decimal account id) → `HiddenUserNotFoundError`, same message;
  9. a missing team → `TeamInstanceNotFoundError`; an archived league or group → `GameReadOnlyError`;
  10. on a LOGGED game → removed, recorded as a leave like removal by id;
  11. the errors carry only the fixed message: assert the response contains no account id, handle or name.
- **Self-join refusal (D22)** (`SelfJoinAcrossABlockIntegrationTest`):
  1. **The loop is closed.** X self-joins O's PUBLIC planned game, blocks O, O removes X by handle; X's self-join again → refused, nothing written. The same where O blocked X.
  2. A joiner in a block with an **editor** (either direction) → refused.
  3. Where a league or group game admits self-joins: a joiner in a block with an **admin** of that league or group → refused. If no league or group game admits a self-join (D22's check), this case is a test that the self-join is refused for its existing reason, and the admin part of the rule is kept for when one does.
  4. **The shut-out is not possible.** G self-joins a PUBLIC game and then blocks T, a plain player; T's self-join → succeeds, and T sees G as `HiddenUser`. The same where T blocked G.
  5. A block with a plain roster member never refuses, both directions, on a team game and on a singles game (`addGameParticipant` with the joiner as the individual).
  6. The refusal is the policy refusal: the same FORBIDDEN error and message as `RecordedGameGuardsIntegrationTest.stranger_selfJoin_isForbidden`, compared field by field, with no id or name in it.
  7. An accepted invitee of a PROTECTED game in a block with the owner → refused the same way.
  8. Adds by an organizer are unchanged: `DirectAddAdmissionIntegrationTest`'s organizer-add tests stay green, and system adds (league scheduling, RSVP materialization) still put people in a block on one roster (P12).
  9. A block with an organizer made **after** the join keeps the player on the game (T9), hidden from that organizer.
- **Mutation responses that return a roster.** `addUserToTeamInstance` (exists), `addUsersToTeamInstance`, `removeUserFromTeamInstance` (the viewer leaves a team that keeps a hidden member), `removeUsersFromTeamInstance`, `addGuestToTeamInstance`, `updateGameParticipant` (rename only), `updateGameParticipants` (score only), and `refreshTeamInstanceFromTeam` as the league admin with a rostered blocker. `addGameParticipant(s)` cannot carry a hidden entry in its own payload, because a blocked add is refused; no test.
- **Subscription.** In `WebSocketSubscriptionIntegrationTest`, the viewer subscribes to `gameEvents` on a game. An account in a block with the viewer self-joins. The `TeamRosterUpdatedEvent` arrives with `teamInstance.roster` holding a `HiddenUser` and no errors. A second subscriber with no block sees `User`.
- **Notification path.** One `notifications` read reaching `AddedToGameNotification.game.participants…roster` with a hidden member.

**New B1b integration tests:**

- **Stat rows.** On a shared singles game and a shared team game with saved stats, a viewer in a block with a player reads `*Stats(input: { gameIds })`: that row's `user` is a `HiddenUser` whose `id` equals the roster or singles entry's `id` for the same viewer. One sport per resolver family is enough for the integration test (basketball, tennis, one football and one baseball type); the controller tests cover the other six. The `BasketballStatsSavedEvent` subscription carries the hidden row. A save response for a row whose player is hidden from the saver (an unblocked editor saves, a blocked co-player reads) carries `HiddenUser`.
- **Editors.** `Game.members` read by the owner, with an editor in a block with the owner (both directions) → `HiddenUser`; by an editor in a block with the owner → the owner's `GameMember.user` is `HiddenUser`, role `OWNER`. `removeHiddenGameEditor`: owner → removed; editor (not owner) → refused as `removeGameEditor` refuses; handle for the owner's own entry is impossible (never hidden from themselves); unknown, foreign, malformed handle → `HiddenUserNotFoundError`; an attempt that matches the `OWNER` member (an editor passing the owner's handle) → refused before lookup, as editors cannot remove.
- **Invitations.** The owner's `Game.invitations` with an invitee in a block with the owner → `invitee` is `HiddenUser`; an editor's invitation, read by the invitee who later blocked the editor → `viewerInvitation.inviter` is null.
- **Game result.** A league game result reported by a player in a block with the viewer → `reportedBy` null; `confirmedBy` likewise.

**Existing tests that change meaning** (B1a; D2 withdraws "a blocked person's `User` is readable through a game"; Q6):

- `GameParticipantControllerGraphQlTest.selfRemovedUsers_blockedUser_isRedacted` and `GameRecordingControllerGraphQlTest.recording_recordedBy_blockedUser_isRedactedToId`: as D9.
- `LeagueScheduleBlockIntegrationTest.scheduleGame_succeeds_whenARosteredPlayerBlockedTheScheduler`: assert the player's id through the **player's** read, and add the scheduler's read showing one `HiddenUser`.
- `OccurrenceRsvpIntegrationTest.BlocksDoNotStopSystemAdds` (both tests): read `participantLabels` as maya or dave themselves, or as a third member, not as the admin they blocked. Teach the helper a `"hidden"` label.
- `DirectAddAdmissionIntegrationTest.accountThatBlockedTheOwner_selfJoinsThePublicGame_succeeds` (`:351`) becomes `accountThatBlockedTheOwner_selfJoinsThePublicGame_isRefused` (D22). The investigation's two self-join tests (`accountInABlockWithTheViewer_selfJoins…`, `selfJoin_ontoATeamWithSomeoneInABlockWithTheJoiner_…`) stay as designed: the block there is with a plain roster member, not with the owner.
- `GameHistoryPrivacyIntegrationTest.acrossABlock_readThroughARoster_sameAsWithoutTheBlock` becomes `acrossABlock_readThroughARoster_isAHiddenUser`: after the block, the participant is a `HiddenUser` with no `gameHistoryVisible`. The `setShowGameHistory(owner, false)` half moves to a viewer with no block.

**Mechanical `roster { … }` → `roster { ... on User { … } }` edits** (B1a), in nine integration files: `GameParticipantIntegrationTest` (two documents, `:173`, `:212`), `RosterTargetBindingIntegrationTest`, `RosterRemovalNonReaderIntegrationTest`, `ProfileNameVisibilityIntegrationTest` (`:211`), `OccurrenceRsvpIntegrationTest` (`:554`), `LeagueScheduleBlockIntegrationTest` (`:39` path `…node.roster[*].id`), `LeaguePersonaJourneyIntegrationTest`, `GameSeriesIntegrationTest` (`:300`) and `GameRecordingIntegrationTest` (`:125`); plus the investigation test (three documents). `GameParticipantControllerGraphQlTest` has no `roster {` document. B1b does the same for `user {` under stats, `members`, and `invitee`: find them with `grep -rn "invitee\s*{\|members.*user\s*{\|Stats.*user\s*{" src/test` and by running the suite once after the SDL change.

**Controller and unit tests.**

- All controller slices run with the real `HiddenUsers` and a test key from `AbstractGraphQlTest` (D6).
- `GameParticipantControllerGraphQlTest` (B1a): roster with a blocked member → `HiddenUser` last with the expected handle, `getRosterInTeamInstances` unchanged; participant blocked → `HiddenUser`; `guestAddedBy` blocked → null, and `getUsers` not called when every adder is hidden; no context → nobody hidden; `removeHiddenUserFromTeamInstance` maps each outcome to its union member.
- Stats controller tests (B1b): each of the ten `user` mappings returns `HiddenUser` for a blocked user, and `User` with no context.
- `GameMemberControllerGraphQlTest`, `GameInvitationControllerGraphQlTest` (B1b): as the integration tests, at the mapping level.
- `HiddenUsersTest` (`src/test/java/com/wilton/playground/user/controller/dto/`): `hides` in both directions and with a null context; `shown`; `playersOnGame` order and count; `onGame`; the handle is stable for (viewer, game, account) and differs when any one changes; `accountFor` finds the right candidate, and returns empty for a handle from another game, another viewer, a malformed or empty string, and a candidate list without the person.
- `HiddenUserPropertiesTest`: a key shorter than 32 bytes or missing fails startup.
- `SchemaConventionsTest.BlockedUsers`: D8. `gameWriteUnions_carryGameReadOnlyError` gains `RemoveHiddenUserFromTeamInstanceResult`. `everyMutationMappingCarriesPreAuthorize` covers both new mutations (`@PreAuthorize("isAuthenticated()")`).

### D19. Removal by handle (replaces D11)

- **What it is made of.** Today a roster row is identified by the pair (team instance, account) (E16), and the account id is exactly what must not be handed out. The handle is a keyed hash of the account in its place: HMAC-SHA256 under a server key of (viewer, game, account), truncated to 16 bytes and base64url-encoded (D6). Scoping by game rather than team lets the same handle mark the person on the roster, the singles side, the stat lines, the editor list and the invitation of that one game, so the client can match them. Scoping by viewer means a handle copied from someone else's response matches nothing.
- **Why not a stored row id.** A surrogate key on `team_instance_members` would need a V1 change, would change whenever `setRoster` rewrites the rows (league refresh, E16), would be per team only (stat rows could not carry it), and would be the same for every viewer.
- **Properties.** Not the account id; not derivable from it without the key; different for the same person on two games and for two viewers; stable across row rewrites and reloads; nothing stored.
- **Where it appears.** `HiddenUser.id: ID!` (D3), on every `GameUser` and `IndividualParticipantWho` position of a game.
- **Which mutations take it.**
  - `removeHiddenUserFromTeamInstance(input: { teamInstanceId, hiddenUserId })` (B1a), in `GameParticipantController`, calling a new `GameParticipantService.removeHiddenUserFromTeamInstance(teamInstanceId, hiddenUserId, principal)`.
  - `removeHiddenGameEditor(input: { gameId, hiddenUserId })` (B1b), in `GameMemberController`, calling `GameMemberService.removeHiddenEditor`.
  - A hidden singles side stays removable by its `IndividualParticipant.id` (`removeGameParticipant`), as today.
- **How it is authorized: the same rule as removing someone else by account id.**
  - Team: `authorizeRosterActionUnlocked(teamInstanceId, REMOVE_USER, List.of(), principal)` and then `lockTeamInstanceForRosterAction(…, List.of())`. With no target, the check carries `target_user_id = null`, which only the organizer rules pass (E17): owner, editor, league admin, group admin. That is exactly who may remove someone else by account id. The self rule never applies, because you are never hidden from yourself.
  - Editor: `removeEditor`'s `REMOVE_EDITOR` check on the game, before the lookup.
  - The check runs **before** the handle is looked at, so a caller who may not remove learns nothing about any handle.
- **Lookup and removal.** Under the lock, `hiddenUsers.accountFor(hiddenUserId, gameId, rosterUserIds, principal)` compares against every current member (not only those hidden now, so an unblock between read and click does not fail the removal). On a match, the same steps as `removeUserFromTeamInstance`: native delete, `recordLeaves`, `endLivestreamByUserAndGame`, `TeamRosterUpdatedEvent`, return the team. For editors: the same steps as `removeEditor`, refusing an `OWNER` match as `removeEditor` does.
- **An invalid or foreign handle.** Missing, malformed, from another game, from another viewer, or for someone no longer there: all answer `HiddenUserNotFoundError` with one fixed message and no fields beyond it. No exception message, log line or error extension contains the handle, an account id or a name. A missing team or game answers as today (`TeamInstanceNotFoundError`, `GameNotFoundError`); an archived league or group answers `GameReadOnlyError` for the team mutation, from the lock.

### D20. Other fields on the same game (B1b)

- `GameMember.user` → `GameUser!` through a new `GameMemberController` `@BatchMapping(typeName = "GameMember", field = "user")` that loads the users and applies `hiddenUsers.onGame` with the member's `gameId`. `GameMember` leaves `HasUser` (D9). Reachable in a block: blocking does not remove editors, and `addEditor` checks no block (E18).
- `GameInvitation.invitee` → `GameUser!`; `GameInvitation.inviter` → nullable, null in a block. Today the `inviter` and `invitee` `@BatchMapping`s in `GameInvitationController` (`:240-256`) take only `PlaygroundPrincipal`; only `game` (`:258-262`) takes the block context. B1b adds a `@ContextValue(required = false) BlockedUserContext` parameter to both. `invitee` returns `Map<GameInvitationGraphQLDto, Object>` through `hiddenUsers.onGame` with the invitation's `gameId`; `inviter` loads only `HiddenUsers.shown(...)` and maps a hidden inviter to null. Reachable: blocking does not cancel invitations (E18); `Game.invitations` is organizer-only, and `viewerInvitation` shows the viewer as invitee, so the inviter is the reachable one there.
- `GameResult.reportedBy`/`confirmedBy` → null in a block, through `HiddenUsers.shown`.
- Not reachable in a block, so unchanged: `Game.media` → `GameMedia.addedBy` (Cerbos hides media added by a blocked user, `game_media.yaml`), `Game.viewerFollowingUsers` (blocking deletes the follows).

### D21. Stat rows (B1b)

- `AbstractStatisticController.batchMapUser` returns `Map<T, Object>`: it loads only users it needs, then maps each row through `hiddenUsers.onGame(user, dto.getGameId(), principal, ctx)`. The ten `user` mappings change only their return type; they already receive `BlockedUserContext`.
- The same handle as the roster for the same viewer and game, so C2b can place a hidden row with its team or side.
- Rows found by `userIds` (`*Stats(input: { userIds })`) are treated the same; that they are found at all is F4.

### D22. A self-join is refused across a block with the game's organizers (B1a)

- **The rule.** When the caller adds **themselves** to a game (a self-join onto a team, or a singles side for themselves; that is, the caller is among the newcomers of their own request), the add is refused if the caller is in a block, either direction, with any of the game's **organizers**: the people who may remove someone else from its roster (E17). That is the owner and the editors, plus, on a league game, the league's admins and, on a group game, the group's admins.
- **Not** with anyone else. A block with an ordinary player on the game never refuses a join, in either direction; that player is a `HiddenUser` to the joiner and the joiner to them. Scoping to everyone on the roster would let anyone shut a chosen person out of any public game by joining it first and blocking them (review finding 9).
- **Why organizers, and why admins too.** The refusal exists to close the loop "join, block the owner, get removed by handle, rejoin". The people that loop targets are exactly those who can remove (D19); naming the same set keeps the two rules one rule. A griefer cannot make themselves an organizer, so this set cannot be used to shut someone out. Scheduled league games are PUBLIC by default (`CreateScheduledGameRequest.java:19`) and `team_instance.yaml`'s self rule does not look at the parent, so league games can be self-joined, and their roster is managed by league admins rather than (only) the scheduling owner. The same holds for group games where the game is PUBLIC.
- **Where.** In `UserRosterCommands`, next to `refuseMissingOrBlocked`, for every request whose newcomers include `principal.id()`: `followService.blockedAmong(Set.of(principal.id()), organizerIds(game))` non-empty → refuse. `organizerIds` is the owner and editor ids from `GameOwnership` (already resolved for the policy check) plus the parent's admin ids. **One point to check when planning:** `core` has no source of a league's or group's admin ids today (`GamePermissionPrincipals` carries the *principal's* admin ids, `:33-67`, not the parent's admins). Add a narrow port in `core` (for example `GameParentAdmins.adminIds(GameAuthScope)`) implemented by the league module, which already depends on `core`; do not import league code from `core`.
- **The answer.** The same `AccessDeniedException(rosterActionDenied(ADD_USER))` the policy throws (E15): a FORBIDDEN error with the fixed message `"User cannot ADD_USER on team-instance"`. Nothing from data: no id, no name, no hint of a block. Organizer adds and system adds (P12) are unchanged.
- **What the joiner can infer.** The response is identical to every other policy refusal of a self-join (not PUBLIC, FINALIZED, recorded, not an accepted invitee). But on a PUBLIC planned game the joiner can read, those other reasons are visibly absent, so the joiner can infer "I am in a block with one of this game's organizers". They cannot tell which organizer, or the direction, except through their own blocks, which they know. After B1b the same game's `members` shows a hidden owner or editor anyway, and the product already tells a person they are blocked when they try to follow or message (E9), so this adds no secret. It cannot be made indistinguishable from capacity (`SIDE_SIZE`) or duplicate refusals, which are different errors today and are not touched.
- **After the join.** A block made after joining keeps the player on the game (T9), shown as `HiddenUser` to that organizer, who removes them by handle; the refusal then stops the rejoin.

## 4. Owner questions

In order of how much the answer changes the build.

| # | Question | Default | What changes otherwise |
|---|---|---|---|
| **Q1** (a) | What should a viewer see for a person they are in a block with on a shared game: a "Hidden player" in the person's place, or nothing? | **A "Hidden player"** for a person's place (roster entries, singles sides, stat lines, editors, invitees). Nothing for "who did this" fields and for the owner's can't-add-back list. | **"Nothing":** `roster`, stats, members and invitations drop the person; no `GameUser` and no client break, so C1 shrinks to the singles case. A singles side still cannot show nothing (the side has a score): keep `HiddenUser` on `IndividualParticipantWho` alone. **An organizer then cannot see a member who blocked them**, so removal needs a different handle, for example `removeHiddenMembersFromTeamInstance(teamInstanceId)` removing every member hidden from the caller. B1a shrinks by ~500 lines; the seat-holding problem gets worse, because the seat is invisible as well as unremovable from the page. |
| **Q4** (b) | May someone who is in a block with a game's organizers (its owner, an editor, or an admin of its league or group) join that game themselves? A block with an ordinary player on the game never stops anyone joining. | **No.** The self-join is refused with the same generic answer as any other refused join (D22). A block made **after** the join keeps the player on the game (T9), shown as `HiddenUser`; an organizer removes them by handle (Q2), and the refusal stops them rejoining. **Built in B1a** (~60 production lines, ~250 test lines): with removal by handle it closes the loop "join, block the owner, get removed, rejoin". Reverses `DirectAddAdmissionIntegrationTest.accountThatBlockedTheOwner_selfJoinsThePublicGame_succeeds`. | **Yes, allow** (today): drop D22 from B1a. The seat-holding loop stays open: an organizer can remove the person, who can rejoin at once and repeat. **Refuse across a block with anyone on the game** (the earlier default): rejected, because anyone could then shut a chosen person out of any public game by joining it first and blocking them (review finding 9). **Owner and editors only, not admins:** the same loop stays open on league and group games, where admins manage the roster. |
| **Q2** (c) | May an organizer remove a hidden member? | **Yes**, through `removeHiddenUserFromTeamInstance` and `removeHiddenGameEditor`, authorized as removal by account id. The client shows a remove control on a hidden entry wherever a normal entry has one (D19). | **No:** drop both mutations (~170 production lines, ~350 test lines) and the C2a and C2b controls. Any account can then hold a seat on any public game: self-join, block the owner, and nobody who sees the game can remove them (review finding 1). Not recommended. |
| **Q5** (d) | Should an organizer see by name, on their own games, the people they themselves blocked? | **No**: the same "Hidden player". A league admin who blocked two players still checks lineups on league screens, which show people in full, and can remove either by handle. | **Yes:** `HiddenUsers` needs the block's direction (`BlockedUserContext` today answers both directions as one; it would load the pairs with their orientation) and, per game, whether the viewer is an organizer (owner, editor, league or group admin). About +150 backend lines. What it reveals: to the organizer, every entry still hidden on their game is someone who **blocked them**, per entry. To the blocked person, nothing. |
| **Q3** (e) | Should the hidden entry look the same in both directions, for every viewer? | **Yes.** | **No:** add `HiddenUser.blockedByYou: Boolean!`; the client shows "Blocked player" when true. About 20 lines each side. Every entry then tells a blocked viewer "this one blocked you" (the false case), even where the viewer also blocked someone on the game. |
| **Q6** (f) | B1a reverses the behaviour #190 pinned in `GameHistoryPrivacyIntegrationTest.acrossABlock_readThroughARoster_sameAsWithoutTheBlock`: that a blocked person's `User` (with `gameHistoryVisible`) is readable through a roster. Accept? | **Accept.** The test becomes `acrossABlock_readThroughARoster_isAHiddenUser`: after the block the entry is a `HiddenUser` with no `User` fields; the "Show game history off" half moves to a viewer with no block. | **Keep #190's behaviour:** the crash fix becomes "show everyone in full" (delete `BlockedUserRedaction`, return the loaded user), with no `HiddenUser`, no handle, no removal mutations and no client change. B1a shrinks to ~300 lines; the blocked viewer keeps the blocker's id, name, picture and counts on every shared game. |

## 5. If the owner answers otherwise

The last column of §4 gives each answer's consequence. Two combinations need more:

- **Q1 = "nothing" with Q2 = yes.** The per-viewer handle has nowhere to live (no entry is shown). Use the team-level mutation in Q1's row: it removes every member hidden from the caller on that team, organizer-only, with no secret. It cannot target one of two hidden members; the client offers it as "Remove hidden players (N)" if the response carries a count, which would then be a new field `TeamInstance.hiddenRosterCount: Int!` (the A + count option).
- **Q6 = keep #190's behaviour.** Q1, Q2, Q3 and Q5 become moot, and §8's list grows to every shared game. Q4 still stands.

## 6. Out of scope: separate follow-ups

| # | Follow-up | Owner question | Suggested default |
|---|---|---|---|
| F1 | Refuse a self-join in a block. **Moved to Q4 and built in B1a (D22)**, scoped to the game's organizers. Nothing left here. | Q4 | |
| F2 | `games` (Discover and other lists) and `followingActivityFeed` filter on owner and recorder, not roster members. | Should Discover and the feed leave out games with someone you are in a block with on the roster, except games you play in (T9)? | Yes. |
| F3 | *Moved into B1b* (D21). | | |
| F4 | `games(input: { userId })` and `*Stats(input: { userIds })` ignore blocks (E10). After B1b the stat rows come back as `HiddenUser`, but that they exist, with their games, is still visible. | Should looking up a user's games or stats return nothing when you are in a block with them, as `user(input)` returns null? | Yes, both. |
| F5 | The `SHOWN` fields in D8 (notifications, chat, league, group, organization). | Area by area: should each hide a person you are in a block with? | Decide per area. The D8 map is the checklist. |
| F6 | A `gameEvents` or `notificationEvents` subscription keeps the block set from its first use (E5). | None (engineering). | Reload the set on each event, or expire it after a short time. |
| F7 | **The replace-style hole** (old B2). `UpdateTeamInstanceInput.userIds` replaces the roster (E7). A caller who rebuilds the roster from what it sees cannot name a hidden member by account id, so a replace drops them. Also: an explicit `userIds: null` clears the whole roster, hidden members included, with no admission and no error (`UserRosterCommands.java:206-208` → `GameParticipantServiceImpl.java:601-606`); in the batch `updateTeamInstances`, `lockedTeamAdds` runs only when some request has a present list (`:235`), so a batch of nulls does the same; and for league and group games `lockedGame` returns no lock (`:354-357`) and `lockedTeamAdds` reads `team.rosterUserIds()` before any lock (`:265`), so two admins replacing at once are last-write-wins. No client sends `userIds` today (E8). | When the first replace-style caller is designed: should a replace that would drop a member hidden from the caller be refused, or should it accept handles? | Refuse it (`InvalidInputError` with a fixed code, no id), make explicit null a `BAD_REQUEST`, and remove hidden members through D19's mutation. Read the roster under the same lock for league and group games. |
| F8 | **Guest ids repeat across games** (B2b-2 guest reuse). A guest can be reused by its adder, and its `GuestParticipant.id` is the same on every game. A blocked viewer sees `addedBy: null` but can link the blocker's games through the guest id. | Should a guest whose adder is hidden from the viewer carry a per-game handle instead of its id? | Accept for now: it links only games the viewer can already read, and reveals no name. Revisit with F2. |
| F9 | Entering stats for a hidden player: the stats save inputs take an account id, and C1 offers no entry for a hidden player. Their existing rows show (C2b), read-only. | Should an organizer be able to enter stats for a hidden player? | No for now; an organizer with no block, or the player themselves, can. If yes, the save inputs take a `hiddenUserId` arm resolved like D19. |
| F10 | **`endLivestream` returns the starter's account across a block** (found by the B1a-1 Task 4 review). The game's owner and editors may end a livestream someone else started; the response's `gameMedia.addedBy` resolves with no block check, so an owner blocked by the person who started it gets that person's account back, while `game.media` leaves the item out and the roster shows the same person as hidden. `GameMedia.addedBy` and `VideoMedia.addedBy` are `SHOWN` in the D8 map for this reason. | None (engineering). | Null `addedBy` across a block on that response, as `GuestParticipant.addedBy` does. |

F2, F4 and F8 matter most for D2's privacy value. B1a's crash fix and removal stand on their own.

## 7. Settled by the review

All checked by the reviewer against the library bytecode or by running the client's graphql-js; none needs a running test, though items 1–4 are confirmed again by the first B1a controller test.

1. **`@BatchMapping` returning `Map<K, List<Object>>`** for `[GameUser!]!` works. spring-graphql 2.1.0 `AnnotatedControllerConfigurer.registerBatchLoader` → `registerMappedBatchLoader`; the value's generic type feeds only the schema inspection report; graphql-java resolves each element's union type separately.
2. **`ClassNameTypeResolver` on a record in `user.controller.dto`** works: no package or record restriction. `SchemaConventionsTest.TypeResolution`'s scan covers the whole `com.wilton.playground` tree (`:1066`). No existing class is named `HiddenUser`/`HiddenUsers`.
3. **graphql-java 26.1 `PropertyFetchingImpl`** finds any public zero-argument method named after the field (`findRecordMethod` → `findPubliclyAccessibleMethod`). `HiddenUserGraphQLDto.id()` is a record component, which works either way.
4. **`roster { ... on User { … } }` on today's `[User!]!`** is valid in graphql-js 16.12.0 (run against the client's committed schema) and in graphql-java (`OperationValidator.typesDoNotOverlap` returns at once for the same type). `... on HiddenUser` against the old schema errors, as D18 expects.
5. **`Limit.of(0)` / `Scrollable.ofSize(0)`** is moot: keep the empty-set guard; the controller test "every adder hidden → `getUsers` not called" pins it.
6. **`FollowService.blockedAmong`** checks both directions (`FollowServiceImpl.java:337-352`, `UserBlockRepository.java:27-31`). No longer used by this design (D10 replaced), kept for F7.
7. **League refresh and RSVP materialization** do not use `UserRosterCommands` (`LeagueScheduleServiceImpl.refreshTeamInstanceFromTeam` `:307`; `OccurrenceRsvpServiceImpl.java:453`). Kept for F7.
8. **`GameParticipantControllerGraphQlTest`** has no `roster {` documents; the edits are the nine integration files in D18.

Still to check during B1b, not settled by the review: D9's `HasUser` mapping change for `GameMember` (startup inspection report).

## 8. What hiding does not achieve

| Gap | Why | Decision |
|---|---|---|
| **The signed-out view of public games.** A blocked person who signs out sees every PUBLIC game, Discover included, with full users, ids and stats (D7; anonymous HTTP has no block context). | A block is between two accounts. A PUBLIC game is public; hiding a person from signed-out readers would hide them from everyone. | **Accepted.** |
| **Guest ids that repeat across games** (B2b-2). | The guest's `id` is stable; `addedBy` is null but the guest links the blocker's games. | **Follow-up F8**, default accept for now. |
| **Lookups by an account id the viewer already holds:** `games(input: { userId })`, `*Stats(input: { userIds })`. | They ignore blocks today (E10). A blocked viewer who noted the id before the block can still list the blocker's games and stat rows (rows show `HiddenUser` after B1b, but their games show). | **Follow-up F4.** |
| **Discover and the feed** show games with a blocker on the roster. | They filter on owner and recorder only. A hidden entry on a game the viewer is not on can still show where a sole blocker plays. | **Follow-up F2.** |
| **Fields elsewhere in the app:** notifications (`AddedToGameNotification.addedBy`, result actors), league and group rosters and actors, chat. | Not on a game; `SHOWN` in D8. | **Follow-up F5.** |
| **Elimination.** A viewer who saw the roster before the block can tell who the hidden entry is. | Inherent in any visible place; option A leaks the same by the name disappearing. | **Accepted.** |
| **A subscription opened before a block** keeps showing the person until it resubscribes. | E5. | **Follow-up F6.** |
| **One handle across every field of a game.** A hidden person carries the same handle on the roster, singles side, stat lines, editor list and invitee entry of one game. So a named organizer seen elsewhere (a notification, a league screen) plus the shared handle can identify their slot and stat lines on that game. | The shared handle is what lets the client group a hidden stat row with its team, and it matters only with two or more hidden people on one game; with one, elimination already says it. The naming step runs through `SHOWN` fields. | **Accepted**; the naming side is F5. |
| **A refused self-join tells the joiner something.** On a PUBLIC planned game they can read, a refusal (D22) means they are in a block with one of its organizers. | The answer is the generic policy refusal, but the other reasons are visibly absent. It does not say which organizer or which direction, and the editor list shows a hidden organizer anyway after B1b. | **Accepted.** |
| **A block with an ordinary player does not stop a join.** Someone you blocked can join a public game you are on, and you then share it (each a `HiddenUser` to the other). | Refusing it would let anyone shut a chosen person out of public games by joining first and blocking them (D22). | **Accepted.** |

## 9. Changes after review

### First round

| Finding | Change |
|---|---|
| 1 Blocker: seat holding | D11 replaced by D19: a per-(viewer, game) handle on `HiddenUser.id` and two removal mutations, authorized as removal by account id, in B1a (team) and B1b (editor). Q2 rewritten, default yes. F1 moved to Q4. |
| 2 Major: fourth `roster` selection | D13 rebuilt as a per-field, per-file selection list, including `participant-actions.ts:50`. C1 adds contract tests for all four `participant-actions.ts` roster selections and the other changed selections. E8, E12 corrected. |
| 3 Major: privacy claim | Stat rows, `GameMember.user`, invitations and the game result brought into B1b and C1 (D20, D21; F3 removed). C1 filters stats rows. D2 rewritten without "closes the leak". New §8. |
| 4 Major: B2 | B2 out of the series (D10 replaced). F7 describes the hole, including explicit null, the batch null case and unlocked league and group rosters. |
| 5 Major: owner questions | §4 rewritten as Q1–Q6 with defaults and consequences; §5 reduced to the combinations. |
| 6 Minor: guard | Count 82; `UserEdge.node` → `SHOWN`; interface-typed fields detected; map value `UserFieldRule(treatment, pinningTest)`; tests 7 and 8 added; "what it cannot prove" stated; a generic resolver harness rejected as not cheap. |
| 7 Minor: order | D14: B2b-2 → B1a → B1b → B2b-3; W2a-1 → C1 → B1 → C2; the W2a `selfRemovedUsers` PR after B1a. C1 does not touch the game query. It does edit the ten stats selections in `page.tsx`, because W2a left them there. |
| 8 Minor: slips | `refreshTeamInstanceFromTeam`; `LeagueScheduleBlockIntegrationTest` in the mechanical list; no controller-test roster documents; the nine files listed; E5 (first use) and E6 (identity hash, random per load) corrected. |

### Second round (re-check)

| Finding | Change |
|---|---|
| 1 (open part): rejoin loop | Closed by D22, built in B1a: a self-join is refused across a block with the game's organizers, so a member removed by handle cannot rejoin. D15's cut and D18's self-join tests updated. |
| 9 Major: shut-out through Q4 | Q4's default scoped to organizers (owner, editors, league or group admins), not anyone on the roster; a block with an ordinary player never refuses. New D22 with the rule, where it runs, the answer (the generic policy refusal), what the joiner can infer, and league and group games. Q4, F1, D15, D18 (loop closed, shut-out impossible, plain-member block allowed) and §8 updated. Open planning point: a port for a parent's admin ids. |
| 10 Minor: controller slices | D6: `AbstractGraphQlTest` imports the real `HiddenUsers` with `HiddenUserProperties` and a test key; the key also goes into `application-local.yaml` and `AbstractIntegrationTest`'s `@DynamicPropertySource`. E20 added. |
| 11 Minor: guard test 8 | Dropped, with the reason (the stats mappings take the block context and ignore it). D8 now says the pinning tests are the only behavioural guard. |
| 12 Minor: slips | D20: the invitation `inviter`/`invitee` mappings do not take the block context today; B1b adds it. D13: no transfer-ownership control on a hidden editor; the live reducer skips hidden stats rows in C1 (all would share the key `undefined`) and keys by `${__typename}:${id}` in C2b. C1 drops the unused `userRefFragment` import from `page.tsx`. |
| 13 Minor: C2 | Split into C2a (after B1a: sync, the handle at roster and participant positions, team remove control) and C2b (after B1b: sync, the handle at the other positions, editor remove control, hidden stat rows). D13, D14, D15 updated: client W2a-1 → C1 → [B1a] → C2a → [B1b] → C2b. |
| Caveat: one handle per game | §8 row added. |
