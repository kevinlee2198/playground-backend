# Authorization Reference

This document describes every authorization rule enforced by the backend. Use it to implement permission-aware UI in the frontend (hiding/disabling buttons, showing appropriate errors) and as a reference for the full authorization model.

**Authentication provider:** Keycloak (OAuth2 / OIDC with JWT Bearer tokens)
**Authorization engine:** Cerbos (Attribute-Based Access Control)

---

## Table of Contents

- [Roles and Identity](#roles-and-identity)
- [User Profile](#user-profile)
- [Game](#game)
- [Game Participants](#game-participants)
  - [Sides](#sides)
  - [Athletes](#athletes)
- [Game Results and Statistics](#game-results-and-statistics)
  - [Scores](#scores)
  - [Sport-Specific Statistics](#sport-specific-statistics)
  - [Results Finalization](#results-finalization)
  - [League Game Results](#league-game-results)
- [Game Media](#game-media)
  - [Media Operations](#media-operations)
- [Chat](#chat)
  - [Chat Room Management](#chat-room-management)
  - [Chat Messages](#chat-messages)
  - [Direct Messages vs Group Chats](#direct-messages-vs-group-chats)
- [User Preferences](#user-preferences)
  - [Profile Visibility](#profile-visibility)
- [Follows](#follows)
  - [Follow Requests (Private Profiles)](#follow-requests-private-profiles)
- [Blocking](#blocking)
  - [What Happens When You Block](#what-happens-when-you-block)
  - [Blocking Behavior by Query](#blocking-behavior-by-query)
  - [Structural vs Social Content](#structural-vs-social-content)
  - [Field-Level Anonymization](#field-level-anonymization)
  - [Blocking Summary Table](#blocking-summary-table)
- [Resources (File Uploads)](#resources-file-uploads)
- [Reports](#reports)
- [Game Invitations](#game-invitations)
- [Invitations to a League, a Group or an Organization](#invitations-to-a-league-a-group-or-an-organization)
- [Names without an Account](#names-without-an-account)
- [Subscriptions](#subscriptions)
  - [Game Events](#game-events)
  - [Chat Events](#chat-events)
- [Notifications](#notifications)
- [Error Behavior](#error-behavior)
- [Quick Reference Matrix](#quick-reference-matrix)

---

## Roles and Identity

### What the Viewer May Do

Some types have a field `can(action)`. It says whether the viewer may do that right now: a hint for showing a button. It protects nothing; the check when the action runs does. Each of them has an enum of its own that lists what can be asked about it, such as `GameAction` for a `Game`, and the schema refuses any other question. The same word means the same action everywhere.

### Principal Roles

| Role        | Description                                           |
| ----------- | ----------------------------------------------------- |
| `anonymous` | Not signed in, or signed in [without an account](#opening-an-account). Limited read-only access. |
| `user`      | Any authenticated user.                               |
| `system`    | Internal system operations. Not available to clients. |
| `staff`     | Who runs the app. They decide [reports](#reports).    |

`staff` is the only role read from the sign-in token, and only as a role of this app's own Keycloak client, which the setting `playground.security.client-id` names. Every signed-in person with an account is a `user`, whatever the token says.

### Opening an Account

Signing in makes no account. Somebody who is signed in and has none is `anonymous` everywhere, over HTTP and over a socket, and every mutation but `openAccount` answers them `UNAUTHORIZED`. Two operations know them, both over HTTP:

- `myAccount` says where they stand: `NEEDS_BIRTH_DATE`, `ACTIVE` or `SIGN_IN_ENDED`. It is `null` for a visitor.
- `openAccount` takes their birth date and answers the new state. A visitor gets `UNAUTHORIZED`.

Somebody has to be 18 to have an account, counted in UTC. Who is younger gets `SIGN_IN_ENDED`, and that sign-in can no longer open an account, whatever date it sends later. Their birth date is not kept. A date in the future or more than 120 years ago is an `InputError` and can be corrected. For somebody who has an account, `openAccount` changes nothing.

A socket keeps the person it was opened as. The client opens a new one after `openAccount`.

### Derived Roles (Contextual)

Derived roles are computed per-request based on the relationship between the authenticated user and the resource.

| Derived Role            | Condition                                                                                              |
| ----------------------- | ------------------------------------------------------------------------------------------------------ |
| `game_owner`            | The user has a `GameMember` record with role `OWNER` for the game (`game_owner_id == principal.id`)    |
| `game_editor`           | The user has a `GameMember` record with role `EDITOR` for the game (`principal.id in game_editor_ids`) |
| `game_organizer`        | The game's owner or an editor, where that lets them run it: the game belongs to nothing, or to a group they are a member of. Never in a league ([Who runs a game](#who-runs-a-game)) |
| `game_participant`      | The user plays in the game (`principal.id in game_participant_ids`)                                    |
| `game_group_player`     | The user plays in the game and is a member of the group it belongs to                                  |
| `game_place_holder`     | The user has a place in the game, whatever they answered; whoever was invited has one (`principal.id in game_place_user_ids`) |
| `game_side_captain`     | The user captains the league team this side was made from (`side_league_team_id in principal.captainOfLeagueTeamIds`) |
| `game_side_player`      | The user is on the league team this side was made from (`side_league_team_id in principal.playsForLeagueTeamIds`) |
| `game_league_scorekeeper` | The user is a scorekeeper of the game's league (`game_league_id in principal.leagueScorekeeperIds`) |
| `chat_room_owner`       | The user has the OWNER role in the chat room                                                           |
| `chat_room_admin`       | The user has the ADMIN role in the chat room                                                           |
| `chat_room_member`      | The user has any role (OWNER, ADMIN, or MEMBER) in the chat room                                       |
| `message_author`        | The user sent the specific chat message                                                                |
| `game_media_creator`    | The user created the specific game media item (`game_media_creator_id == principal.id`)                |
| `resource_owner`\*      | The resource's `owner` field matches the principal (used for file/resource ownership)                  |

\* Not a Cerbos derived role — enforced as an inline condition in the relevant policy.

---

## User Profile

Any authenticated user can update their own profile fields. There is no way to update another user's profile.

| Operation           | Who Can Do It          | GraphQL                               |
| ------------------- | ---------------------- | ------------------------------------- |
| Read (direct query) | Any user or anonymous  | `user(input)`                         |
| Read (own)          | Any authenticated user | `me { ... }`                          |
| Update (own)        | Any authenticated user | `updateUser`, `updateAthleticProfile` |

Both use partial update semantics — only fields included in the input are changed. `updateUser` supports `biography` (nullable) and `displayName` (non-nullable). `updateAthleticProfile` supports `height` and `weight` (nullable) and `athleticProfileVisibility` (non-nullable). `null` for a non-nullable field is refused with `RefusedError`, and then nothing is changed. Authorization is enforced via `@PreAuthorize("isAuthenticated()")` and `principal.id()` scoping.

For profile visibility behavior, see [Profile Visibility](#profile-visibility). For blocking behavior on user reads, see [Blocking Behavior by Query](#blocking-behavior-by-query).

### Frontend Fields for a User

| Field                 | Type       | Description                                                                                                                                       |
| --------------------- | ---------- | ------------------------------------------------------------------------------------------------------------------------------------------------- |
| `User.can(action)`    | `Boolean!` | Whether the viewer may do this now. `false` for anonymous users. The mutation checks again.                                                       |
| `User.profileVisible` | `Boolean!` | Whether the viewer may see the full profile, by the rule under [Profile Visibility](#profile-visibility). Blocks are not considered.              |

**The actions** (`UserAction`). Show a button when its action is `true`.

| Action | Who, and when | Mutation |
| --- | --- | --- |
| `UPDATE` | The user themselves | `updateUser`, `updateAthleticProfile` |
| `SEND_MESSAGE` | Somebody else; the two follow each other | `createDirectMessage` when the two have no DM yet, `sendChatMessage` in the one they have |

A DM that exists still opens when `SEND_MESSAGE` is `false`.

---

## Game

### Who runs a game

What a game belongs to decides who runs it:

| The game belongs to | Who runs it |
| --- | --- |
| Nothing | Its owner and its editors |
| A group | The group's admins; its owner and its editors while they are members of the group |
| A season of a league | The league's admins, those of its organization included. Its owner and its editors have no say in it, except that whoever added a played game may delete it while its result never counted |

In this document "admin" is an admin of the game's league or group, and "owner" and "editor" are an owner and an editor who run the game by this table. Only for reading a game and its whole place does being its owner or editor count wherever the game belongs. A captain looks after their own team's side of a league game, see [Athletes](#athletes).

**A member of the group who plays in its game** does not run it, but keeps the evening going when nobody who runs it is there: they start and end the game, make its teams and place the people who play already (`MANAGE_SIDES`), and enter the score ([Scores](#scores)). They add nobody, take nobody off, remove no team, and do not move, cancel or delete the game. Once the game is finalized they no longer change the teams. Somebody of the group who does not play, and somebody who plays without being in the group, has none of these rights, except that whoever plays enters the score.

A **scorekeeper** of the league does not run its games. In each of them they start and end it, enter anyone's statistics ([Sport-Specific Statistics](#sport-specific-statistics)), enter its score while it is played, and send and confirm its result ([League Game Results](#league-game-results)). They change, move, cancel, delete, forfeit and reopen nothing, and invite nobody. A scorekeeper on the roster of one of the teams, or in the line-up of the game, is a player of that team when it comes to the result.

Every check about a game sends `game_belongs_to` (`NOTHING`, `GROUP` or `SEASON`), and the derived role `game_organizer` reads it. A check that leaves it out lets the owner and the editors do nothing.

### Operations

| Operation               | Who Can Do It               | GraphQL                  |
| ----------------------- | --------------------------- | ------------------------ |
| Create                  | Any authenticated user      | `createGame`, `logGame`  |
| Create in a group       | Any member of the group; with another tier than `PRIVATE` only its admins (3) | `createGame` and `logGame` with `groupId` |
| Read (PUBLIC/PROTECTED) | Any user or anonymous       | `game(id)`, `games(...)` |
| Read (LINK)             | Whoever has its link, and involved people | `game(id, token)` |
| Read (PRIVATE)          | Involved people only        | `game(id)`, `games(...)` |
| Update                  | Game owner, editor or admin | `updateGame`             |
| Choose who sees it      | Game owner or editor; in a group or a league only an admin (2) | `updateGame` with `visibility` |
| Move into a group       | Game owner who is a member of the group (3) | `updateGame` with `groupId` |
| Take out of its group   | The group's admins, while the game has an owner | `updateGame` with `groupId: null` |
| Save the score          | Game owner, editor or admin | `saveGameScore`          |
| Start, end              | Game owner, editor or admin, a member of its group who plays in it, a scorekeeper of its league | `startGame`, `endGame` |
| Cancel                  | Game owner, editor or admin | `cancelGame`             |
| Delete                  | Game owner or admin, and whoever added a played league game while its result never counted; nobody while the game is planned or cancelled and a weekly series made it | `deleteGame` |
| Add editor              | Game owner, an admin of its group (1) | `addGameEditor` |
| Remove editor           | Game owner, an admin of its group (1) | `removeGameEditor` |
| Transfer ownership      | Game owner, an admin of its group (1) | `transferGameOwnership` |

(1) Nobody in a league's game.

(2) Nobody while the league is `UNLISTED`: its games are private then.

(3) A group the person is not in, one they left, an archived one and one that does not exist are refused alike, so the answer tells nothing about a group.

When each operation is possible is in the table of actions below.

### Frontend Fields for Game Management

| Field                      | Type                   | Description                                                                                                                                              |
| -------------------------- | ---------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Game.can(action)`         | `Boolean!`             | Whether the current viewer may do this now. `false` for anonymous users, except `ANSWER`: they get what somebody who signs in and has no place would get. The mutation checks again. |
| `GameSide.can(action)`     | `Boolean!`             | The same for one side. Ask it on the page of one game, not in a list.                                                                                    |
| `GameAthlete.can(action)`  | `Boolean!`             | The same for one person's place in the game. Asking it for a whole line-up is answered together. |
| `Game.members(...)`        | `GameMemberConnection` | Paginated list of management members (owner + editors). Use for the editor management screen. Each `GameMember` has `user: User!` and `role: GameRole!`. Empty in a game added with `addPlayedLeagueGame`, where `GameRecording.recordedBy` is null too: who sent its score is not for everybody ([League Game Results](#league-game-results)). |

**The actions** (`GameAction`, `GameSideAction` for a side, and `GameAthleteAction` for an athlete). Show a button when its action is `true`. "Owner", "editor" and "admin" are the people of [Who runs a game](#who-runs-a-game).

| Action | Who, and when | Mutation |
| --- | --- | --- |
| `UPDATE` | Owner, editor or admin; the game is not cancelled or forfeited | `updateGame` |
| `SET_VISIBILITY` | Owner or editor of a game that belongs to nothing; an admin; the game is not cancelled or forfeited, and its league is not `UNLISTED` | `updateGame` with `visibility`, together with `UPDATE` |
| `CHANGE_GROUP` | The owner of a game that belongs to nothing, to move it into a group; an admin of the game's group, to take it out, while the game has an owner. The game is not cancelled or forfeited and was not made by a weekly series. `false` in a league. Moving in also needs `Group.can(ADD_GAME)`, see [Games of a group](#games-of-a-group) | `updateGame` with `groupId`, together with `UPDATE` |
| `DELETE` | Owner or admin, and whoever added a league's game with `addPlayedLeagueGame` while its result never counted: once it was confirmed, set or forfeited, only an admin, also after it was reopened. Any status, but not a game made by a weekly series while it is planned or cancelled, nor a league's game once its result is final or it was forfeited. A planned game of a series is cancelled instead. If a started one is deleted, its date gets a new game without the answers when the series next makes its games, every night or when the series is changed, if the series' start on that date is still ahead then | `deleteGame` |
| `START` | Owner, editor or admin, a member of its group who plays in it, or a scorekeeper of its league; the game is `SCHEDULED` | `startGame` |
| `END` | Whoever may `START`; the game is `IN_PROGRESS` | `endGame` |
| `CANCEL` | Whoever may `UPDATE`, by the same policy action; the game is `SCHEDULED`. Cancelling it again is a success that changes nothing and tells nobody | `cancelGame` |
| `RESUME` | Whoever may `UPDATE`, by the same policy action; the game is `CANCELLED` and its start is ahead | `resumeGame` |
| `FINALIZE_RESULTS` | Owner, editor or admin; the game is `COMPLETE`, was not logged after it was played and its result is not confirmed yet. `false` in a league | `finalizeGameResults` |
| `UNFINALIZE_RESULTS` | Owner, editor or admin; the game's result is confirmed. `false` in a league | `unfinalizeGameResults` |
| `ENTER_RESULT` | Owner, editor or admin, in a group also whoever plays in the game, in a league also a scorekeeper; the game has begun and is not cancelled or forfeited, and a league's game is `IN_PROGRESS`. Whoever only plays in it no longer once it is finalized. See [Scores](#scores) | `saveGameScore` |
| `RECORD_WITHOUT_SCORE` | As `ENTER_RESULT`. `false` in a league | `recordGameWithoutScore` |
| `REPORT_RESULT` | In a league only: whoever is on the roster of either team, an admin or a scorekeeper; the game has begun and is not cancelled or forfeited. Once the result is confirmed, only an admin. For this and the next six see [League Game Results](#league-game-results) | `reportGameResult` |
| `SETTLE_RESULT` | An admin, or a scorekeeper who has nothing to do with the game, until the result is confirmed; as `REPORT_RESULT`. Says whether a score the viewer sends counts at once | `reportGameResult` |
| `CONFIRM_RESULT` | The captain of the team that did not send the score, an admin, or a scorekeeper who has nothing to do with the game; a score waits | `confirmGameResult` |
| `DISPUTE_RESULT` | Whoever is on the roster of the team that did not send the score; a score waits | `disputeGameResult` |
| `WITHDRAW_RESULT` | Whoever sent the score, and the captain of the team it was sent for; a score waits | `withdrawGameResult` |
| `REOPEN_RESULT` | An admin of the league; a score waits or is confirmed, or the game was forfeited | `reopenGameResult` |
| `FORFEIT` | An admin of the league; no result is confirmed, and the game is not cancelled or forfeited. Also before the start | `forfeitGame` |
| `REPORT_CANNOT_PLAY` | The captain of either team, an admin only when they are one; the game is still ahead and not cancelled. `false` in a game of no league. See [Reporting an Issue with a Game](#reporting-an-issue-with-a-game) | `reportGameIssue` with `TEAM_CANNOT_PLAY` |
| `MANAGE_EDITORS` | Owner, or an admin of the game's group; any status. `false` in a league | `addGameEditor`, `removeGameEditor`, `transferGameOwnership` |
| `INVITE` | Owner, editor or admin of its group; not a league game; the game is `SCHEDULED` or `IN_PROGRESS` | `sendGameInvitations`, `withdrawGameInvitations` |
| `ADD_PARTICIPANTS` | Owner, editor or admin; the game is not cancelled or forfeited. Stays `true` when the game is full | `addAthlete` and `removeAthletes`, for other people and guests; `addSide` with somebody who does not play yet; `removeSide` |
| `MANAGE_SIDES` | Owner, editor or admin, and a member of its group who plays in it, for the latter until the game is finalized; the game is not cancelled or forfeited. `false` on a singles game. Stays `true` when a team is full | `moveAthlete`, for anybody who plays, themselves and guests included |
| `ADD_TEAM` | As `MANAGE_SIDES`, and the game has room for another team | `addSide` |
| `ENTER_STATS` | Whoever may save statistics for anyone in the game, see [Sport-Specific Statistics](#sport-specific-statistics) | The `save…Stats` mutations |
| `ENTER_OWN_STATS` | The viewer plays on a side and may save their own statistics, see the same section | The `save…Stats` mutations, own row |
| `ENTER_STATS` on `GameAthlete` | The athlete plays on a side, and the viewer may save this athlete's statistics, see the same section | The `save…Stats` mutations, this athlete's row |
| `ADD_MEDIA` | Owner, editor, admin or participant; the game is `IN_PROGRESS` or `COMPLETE` and not forfeited | `resolveUrl`, `addGameMediaLink`, `requestUpload`, `confirmGameMediaUpload` |
| `MODERATE_MEDIA` | Owner, editor or admin, for media that other people added | `deleteGameMedia`, which checks each item |
| `JOIN` on `Game` | A singles game that has begun; before that, `ANSWER`. Whoever may add themselves, see [Game Participants](#game-participants); a side is free and the viewer does not play yet. `false` on a team game | `addAthlete`, for oneself |
| `JOIN` on `GameSide` | The game has begun; before that, `ANSWER`. Whoever may add themselves to this team, by the same section; the team has room and the viewer is not on it. `false` on a singles game | `addAthlete` with the `sideId`, for oneself; `moveAthlete` when the viewer is on another team of the game |
| `ANSWER` on `Game` | Whoever may answer, see [Answers](#answers); the game is still ahead and the viewer has not said that they are in. Stays `true` when no place is free | `answerGame` |
| `ANSWER` on `GameSide` | Whoever may answer, by the same section; also the team has room, a place is free and the viewer is not on it. `false` on a singles game and in a league | `answerGame` with the `sideId` |
| `BRING_GUEST` | The viewer plays and has brought fewer than two guests; the game is still ahead, a place is free and nobody waits. `false` in a league. Whoever has `ADD_PARTICIPANTS` adds guests without it | `addAthlete` with a guest |
| `ADD_PARTICIPANTS` on `GameSide` | Owner, editor or admin, and in a league game the captain of this side's team; the game is still ahead, or in a league it has begun and is not finalized or forfeited. Stays `true` when the side is full | `addAthlete` for somebody of the side who has not answered, and in a league for a member of the league or a guest by name; `removeAthletes` for the people of the side |
| `LEAVE` | The viewer plays, and the game has begun or was cancelled; before the start the viewer answers `OUT`. The game is not finalized, unless the viewer is owner, editor or admin. In a league game, for everybody, only once it is cancelled | `removeAthletes`, for oneself |

Every rule is also refused when the game's league or group is archived, except `MANAGE_EDITORS`, `ADD_MEDIA` and `MODERATE_MEDIA`, and except `DELETE` of a cancelled game. A team's room counts everybody on it, guests included. How many sides a game has room for is decided in `ParticipationRule`. The rules are in `GameRules`.

**To add an action:**

1. Add the value to the enum `GameAction`, or `GameSideAction` or `GameAthleteAction` for an action on a side or an athlete, in Java and in `game.graphqls`. If another kind of thing already has a word for it, use that word.
2. Add its row to `GameRules.GAME_RULES`, `SIDE_RULES` or `ATHLETE_RULES`: the policy it asks, the kind of write, and when it is possible. If an archive does not refuse the action, use a kind of write outside `GameWriteGate.REFUSED_WHEN_PARENT_ARCHIVED`.
3. In the mutation, take the locks, load the game, then call `gameActions.require` before anything is decided or written.
4. In `GameRulesTest`, add an action on a game to `POSSIBLE_WHEN` and `thePolicyOfEveryAction`, and to `ALSO_WHEN_ARCHIVED` if an archive does not refuse it; an action on a side gets tests of its own there. Add its rows to `GameActionsMatchTheChecksIntegrationTest`: one allowed, one refused by the policy, one by the game's state if a state refuses it, and one in an archived league or group.
5. Add its row to the table above.

Nothing connects an action to its mutation: when step 3 is forgotten, only the action's rows in `GameActionsMatchTheChecksIntegrationTest` fail.

### Games of a Group

`Group.can(action: ADD_GAME)` is `true` for every member of a group that is not archived. It is asked with `GroupAction`, by the policy action `add_game` of a group, and `createGame`, `logGame` and `updateGame` check it again when they get a `groupId`, while they hold the group, so that nobody adds a game to a group that is just being archived or that they are just leaving.

Whoever plans or adds a game in a group owns it, and runs it as long as they are a member ([Who runs a game](#who-runs-a-game)). They are not in the game until they answer it.

**Moving a game in or out** changes who runs it and who sees it: invitations, the owner, the editors and the places of whoever is in or waits stay. While the game is in the group, its members may read and answer it, its admins run it, and only the admins choose who sees it. An editor cannot move a game in, because its owner could lose their say in it. Once it is taken out, the owner and the editors run it again. A member who had said `OUT` loses their place, because the game does not expect them any more, unless somebody had invited them to it in person; whoever is in or waits keeps it. Members who have no place in it and no invitation see it only if its tier lets them. A game of one group goes into another only after it was taken out. Nobody is notified of a move.

A write to a game that is moving at the same moment is refused, and works when it is sent again.

### Visibility-Based Access

| Tier          | View                     | Self-Join                                         | Discovery                         |
| ------------- | ------------------------ | ------------------------------------------------- | --------------------------------- |
| **PUBLIC**    | Anyone (incl. anonymous) | Any authenticated user                            | Appears in all feeds and searches |
| **PROTECTED** | Anyone (incl. anonymous) | Owner, editors, admins and whoever has a place    | Appears in all feeds and searches |
| **LINK**      | Whoever has the link, signed in or not, and involved people | Any authenticated user who has the link; without it as for PRIVATE | In no list, feed or search for uninvolved users; a logged game as below |
| **PRIVATE**   | Involved people only     | Owner, editors, admins and whoever has a place    | Invisible to uninvolved users     |

The tier that counts is the game's **audience** (`Game.audience`, `GameAudience`): the visibility chosen for the game, but `PRIVATE` for every game of an `UNLISTED` league. A closed league therefore closes its games everywhere, and they are as they were when it is `PUBLIC` again. The API shows the audience as `Game.visibility`, and the policy gets it as `game_visibility`. Whatever decides who sees a game asks the audience, never the stored visibility.

Which tiers can be chosen depends on what the game is:

| Game | Tiers |
| --- | --- |
| Planned, of no league and no group | `PUBLIC`, `PROTECTED`, `LINK`, `PRIVATE` |
| Planned in a group | `PUBLIC`, `LINK`, `PRIVATE` |
| Of a league | `PUBLIC`, `PRIVATE` |
| Logged after it was played, in a group too | `LINK`, `PRIVATE` |

A new game in a group is `PRIVATE`, which there means the group and the people involved, unless one of its admins chooses another tier.

**The link of a game:** A `LINK` game has a token, `Game.shareToken`, and no other game has one. It is made in the save that chooses `LINK` and removed in the save that chooses another tier, so choosing `LINK` again makes a new link and the old one stays dead. Whoever may read the game sees the token and can pass it on. The token goes with every call that needs it: `game(id, token)`, `gameEvents(gameId, token)`, `answerGame`, `addAthlete`, `moveAthlete`, `report` (`shareToken`) and the statistics queries (`shareTokens`). A person who is involved needs none, except to put or move themselves onto a team or a singles side, where only a place in the game, or running it, stands in for it. Every check compares it again with the token the game has at that moment. A wrong token, an old one and none are answered alike, and like a game that does not exist. `Game.can` tells whoever is shown the game what they may do with its link.

**A planned game opened by its link while signed out** shows no names: the persons on its sides and in its answers come without a name or an account, `Game.members` and `Game.media` are empty, and of its place only the city, the state and the country are shown. Signing in shows them.

The column "Self-Join" holds from the start of the game on; before that a person answers the game, see [Answers](#answers). In a league game only the league's admins can put themselves on a side, in every tier, see [Joining a game yourself](#athletes).

"Involved" means the user is the owner, an editor, somebody with a place in the game (also one who was invited, waits or can't come), or a member of the game's league or group with any role, admins of the league's organization included. Being in the league lets a person read its games, but does not let them answer one or see who has answered. A stand-in, who has a place in a league's game but is not in the league, reads the game; when the league is `UNLISTED`, `Game.belongsTo` still says `SEASON`, but the season, the league and the league's team on each side (`GameSide.leagueTeam`) are null for them.

**Hidden games in lists:** PRIVATE games are excluded from all game queries (`game(id)`, `games(...)`, `followingActivityFeed`, `Season.games`) and from a league's calendar feed when the viewer is not involved. `games(...)` without a filter for a person (`userId`, `myGames`, `organizedByMe`, `notAnsweredByMe`, `expectsMe`, `resultWaitsForMe`) or a venue is the list for everybody: it holds no PRIVATE and no LINK game at all, not even for the people involved, who find it among their own games, in the feed and on the page of its league or group. A calendar feed read without a valid token is read as an anonymous user; the URL of a PUBLIC league's feed carries no token, so it never answers with a PRIVATE game. `Group.games` and a group's calendar feed are for the group's members only, who are involved in all of its games; somebody else gets nothing there, even a participant who can open the game itself. A planned LINK game is kept out of all of these like a PRIVATE one, so no list hands its link to somebody who is not involved. A logged LINK game stands in `followingActivityFeed` and in the list of a player's games, with its link, for the signed-in people who are shown that player's games. For someone who may not read the game, `game(id)` answers `NOT_FOUND` and the `gameEvents` subscription is refused with `FORBIDDEN`, each the same as for a game that does not exist.

**One exception, by decision:** `Season.tables` counts every regular game of the season, PRIVATE ones included, but no play-off and no friendly, for everyone who may read the season, because a division, or a season without divisions, has one table. From the totals a viewer can work out that a PRIVATE regular game took place, between which teams and its score, or that it was forfeited, but not its date or place.

**The place after a game:** While a game is planned or played, everyone who may read it sees where. From when it is over, and at the latest a day after its planned end or its real start, whichever is later, only the people involved (the policy action `read_whole_place`) see the whole of a place that belongs to the game alone. Of the people with a place in the game, only those who play count here, not one who was only invited, waits or can't come, and of a league only its admins, not every member. Everybody else gets the city, the state and the country, no court, and does not find the game with `nearLocation`. A venue is a public place, so a game there keeps showing the venue and the court, and stays findable, for everyone who may read it. This holds for `Game.place`, live events and calendar feeds alike, because all of them ask `GamePlaces`. From the same moment only the people involved can add themselves to the game, see [Joining a game yourself](#athletes).

**Searching for a place:** `placeSearch` is open to visitors. It offers a venue by its name only if it has a game that the viewer may read without its link and that no block hides from them, so a venue with nothing but hidden games does not come up. Unlike on the venue's page, a game logged after it was played counts here for the people involved in it. Places used before come only from games the viewer owns, not from games they only played in or edit, and a visitor gets none. Whatever the map finds is shown to everybody; a place of the map that has a venue already is shown as that venue. The search never shows which games are there.

**A venue's page:** `venue(id)` is open to visitors, because a venue is a public place of the map: its name, address and point say nothing about who plays there. Its games are `games(...)` with the filter `venueId`, so a PRIVATE or LINK game is listed there only for the people involved. `Venue.sports` counts exactly the games of that list. A venue with nothing but hidden games therefore looks like one without games, and a game logged after it was played counts for nobody, not even for the people in it; they find it among their own games.

**Visibility changes:** When a game's visibility changes, everybody with a place, invited or in, retains access. No place is removed. Leaving `LINK` ends the link at once, also for a page that is open: its subscription ends at the next event. A game that moves into a group goes from `PROTECTED` to `PRIVATE`, because its members need no invitation; every other tier stays, also when the game is taken out, and a `LINK` game keeps its link. Visibility controls discovery and future access, not retroactive removal.

### Filtering Games by Management Role

The `organizedByMe: Boolean` filter on `games(...)` returns only games where the current viewer is an OWNER or EDITOR. Use this for the "My Games" or "Games I Manage" screen. For anonymous users, the filter is silently ignored (returns all games). It goes by the role alone, so it also returns a league's game that they own but do not run.

```graphql
games(filter: { organizedByMe: true }) { ... }
```

### Editor Management Mutations

| Mutation                       | Who Can Call | Success Response                               | Error Response |
| ------------------------------ | ------------ | ---------------------------------------------- | -------------- |
| `addGameEditor(input)`         | The owner, and the admins of the game's group | `AddGameEditorResponse { gameMember }`         | `RefusedError` |
| `removeGameEditor(input)`      | The owner, and the admins of the game's group | `RemoveGameEditorResponse { id }`              | `RefusedError` |
| `transferGameOwnership(input)` | The owner, and the admins of the game's group | `TransferGameOwnershipResponse { gameMember }` | `RefusedError` |

In a league's game nobody may: its admins run it, and an editor would have no say in it.

**Transfer behavior:** The current owner, if there is one, becomes an EDITOR, and the target user becomes the new OWNER. If the target was already an EDITOR, they are promoted. If they had no role, a new OWNER membership is created.

**Service-layer restrictions** (not expressible in Cerbos policy alone):

- **Adding someone who has a role:** If the user is already OWNER or EDITOR, `addGameEditor` succeeds and returns their membership unchanged.
- **New member must exist and not be blocked:** `addGameEditor` and `transferGameOwnership` refuse someone without a role who does not exist or is in a block with the caller, in either direction. The answer is the same for all of them.
- **Cannot remove the owner:** `removeGameEditor` refuses to remove the OWNER. Use `transferGameOwnership` first.

### Game Properties Relevant to Authorization

| Field           | Type                                                                               | Description                                                                                                                                                                                                                                                                                                 |
| --------------- | ---------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `visibility`    | `PUBLIC` / `PROTECTED` / `LINK` / `PRIVATE`                                        | Controls who can discover, view, and join the game. `PUBLIC`: anyone can view and self-join. `PROTECTED`: anyone can view, only the owner, editors, admins and whoever has a place can join. `LINK`: whoever has the link can view and self-join. `PRIVATE`: only involved people can view, and the same people as for `PROTECTED` can join. In a league's game the league fills the sides, whatever the visibility, and an `UNLISTED` league makes it `PRIVATE`. Defaults to `PUBLIC`. |
| `gameStatus`    | `SCHEDULED` / `IN_PROGRESS` / `COMPLETE` / `CANCELLED` | The game's lifecycle state. How a `COMPLETE` game ended is its result: confirmed or not, or a forfeit, see [Results Finalization](#results-finalization) and [League Game Results](#league-game-results). A forfeited game is `COMPLETE` too, also when nobody played it. A `CANCELLED` game can be `SCHEDULED` again until its start (`resumeGame`).                                                                              |
| `statEntryMode` | `OPEN` / `SELF_REPORT` / `MANAGER_ONLY`                                            | Controls which athletes can enter statistics while the game is not finalized. Defaults to `OPEN`. In a league it is the league's choice, see below.                                                                                                                                                                                                     |

**Stat entry modes:**

- **`OPEN`**: Any game participant can enter or edit statistics for anyone. Suitable for casual, trust-based games.
- **`SELF_REPORT`**: Participants can only enter their own statistics; the captain of a league team also those of its players who have no account. Suitable for individual sports or accountability-focused games.
- **`MANAGER_ONLY`**: Participants cannot enter statistics. The owner, editors, admins and the league's scorekeepers can. Suitable for organized games with a dedicated scorekeeper.

**In a league the league chooses, for all of its games together.** `League.statEntryMode` is `SELF_REPORT` in a new league, and its admins change it with `updateLeague`. A change counts at once in every game of the league, published and played ones included. `Game.statEntryMode` of a league's game reads the league's choice, and `updateGame` with a `statEntryMode` answers `InputError` there. A group's game keeps a choice of its own, like a game that belongs to nothing.

The `visibility` and `statEntryMode` properties are orthogonal — visibility controls who can be in the game, while `statEntryMode` controls what participants can do once they're in.

The game owner is the user whose `GameMember` record has role `OWNER`. A game may have none: nobody has the owner's rights then, and `game_owner_id` is left out of the permission check. Ownership can be transferred via `transferGameOwnership` — the previous owner becomes an EDITOR and the target user becomes the new OWNER. Game management roles (`OWNER`, `EDITOR`) are independent from game participation: a user can be an editor without playing in the game, and vice versa.

---

## Game Participants

A game has sides, `Game.sides`, and each side has athletes, `GameSide.athletes`. In a team game a side is a team; in a singles game it is one athlete. One policy file, `cerbos/policies/game_side.yaml`, holds the rules for both. `create` is the right to add anybody to the game and `delete` removes a whole side; only the owner, editors and admins have them. Making a team and moving people between teams asks `manage_sides` in `cerbos/policies/game.yaml` instead, which a member of the group who plays has too. `add_user` and `remove_user` put a person on a side and take one off. The person concerned is the target: whoever is the target themselves joins or leaves, and to leave they must also be on the side. A guest has no account and so no target. The owner, editors and admins add and remove any guest; whoever plays may bring guests of their own (`bring_guest` in `cerbos/policies/game.yaml`), see [Guests](#guests). The captain of a league team has `add_user` and `remove_user` on the side made from that team, and only there. When somebody left a singles game that was logged after it was played, their empty side stays, and removing it is `delete`.

### Sides

| Operation | Who Can Do It               | Condition                                                              | GraphQL      |
| --------- | --------------------------- | ---------------------------------------------------------------------- | ------------ |
| Read      | Whoever may read the game   |                                                                        | `Game.sides` |
| Add       | Game owner, editor or admin; a member of the game's group who plays in it, with nobody on it but people who play already | A team game, not cancelled or forfeited, with room for another team; for the member also not finalized | `addSide`    |
| Remove    | Game owner, editor or admin | The game was not forfeited; in a league also no score waits and no result is confirmed | `removeSide` |

Nobody can add or remove a side, or add, move or remove an athlete, when the game's league or group is archived. Who may save the score is described under [Scores](#scores).

### Athletes

`addAthlete` and `removeAthletes` change who plays, and `moveAthlete` changes the team somebody plays on. In a team game `addAthlete` takes the `sideId` of the team; in a singles game it takes none, and the athlete gets a side of their own, unless `Game.places` is another number than 2. With the `sideId` of an empty singles side, which somebody left in a game that was logged after it was played, an organizer puts a person in that place, and the side keeps its score. When `Game.places` is not another number than 2, somebody who is in a singles game and on no side gets one when an organizer adds them after the start, while there is room for a side.

| Operation                       | Who Can Do It               | Condition                                                              | GraphQL          |
| ------------------------------- | --------------------------- | ---------------------------------------------------------------------- | ---------------- |
| Add somebody else, or a guest   | Game owner, editor or admin | Game is not cancelled or forfeited; there is room                      | `addAthlete`     |
| Add a member of the game's league or group, also a typed name | Game owner, editor or admin | As above; the person is in the list of that league or group | `addAthlete` with the `memberId` |
| Add a member of the league, or a guest by name, to one game | The captain of the side's league team, on that side | The game is still ahead, or has begun and is not finalized or forfeited | `addAthlete` |
| Add oneself                     | Any authenticated user      | The game has begun; its visibility is `PUBLIC`, or `LINK` and they have the link; not a league game; there is room | `addAthlete` |
| Add oneself                     | Whoever has a place, also one who was invited or can't come | The game has begun; its visibility is `PROTECTED`, `LINK` or `PRIVATE`; not a league game; there is room | `addAthlete` |
| Bring a guest                   | Whoever plays in the game   | Not a league game; it is still ahead; at most two each; a place is free and nobody waits | `addAthlete` |
| Put in somebody of a side who has not answered | The captain of the side's league team, or an organizer | The game is still ahead | `addAthlete` |
| Move anybody, themselves and guests included | Game owner, editor or admin, a member of the game's group who plays in it | A team game, not cancelled or forfeited, for the member also not finalized; also into a full team | `moveAthlete`    |
| Move oneself                    | Any other athlete           | A team game, and they may add themselves to the other team             | `moveAthlete`    |
| Remove anybody, guests included | Game owner, editor or admin | Any status                                                             | `removeAthletes` |
| Remove oneself                  | The athlete themselves      | Game is not finalized; a league game has not begun, or is cancelled    | `removeAthletes` |
| Remove a guest                  | Whoever brought them        | As for removing oneself                                                | `removeAthletes` |
| Remove somebody of a side, themselves included | The captain of the side's league team | The game is still ahead, or has begun and is not finalized or forfeited | `removeAthletes` |

A league game has begun when its start time has passed, or when it was started, finalized or forfeited before that. A cancelled game never counts as begun. The athletes of a game that has begun cannot leave, so that nobody takes their statistics out of the season with them. A score that was sent and then objected to changes nothing about that. When an organizer moves the start of a game that is still `SCHEDULED` to a later time, it has not begun any more, and its athletes can leave again. The owner, editors and admins can still take anybody off, themselves included; for themselves not in a forfeited game, where another of them has to do it. So can a captain on their own side, until the game is finalized or forfeited.

**Putting off a game that was played** is refused for every game: once it is over (`COMPLETE`), or with a result, a score or a number of anybody, it cannot get a later start that is still ahead. A game that nobody started and whose score is gone again, after an objection or because an admin reopened it, is upcoming again and can be put off. When a league game that should have started is put off, its line-up catches up with its teams: who left a team since the old start is out, who left the league since then is out also where they were given a place for one game only, and who joined is in, unless they have a place already. The same happens with a game that was forfeited before its start, when an admin reopens it while the start is still ahead; there it counts from the forfeit.

**The line-up of a league game follows its teams.** Whoever joins a team, however they come, gets a place in each of its games that is open to the team's roster, and whoever leaves the team loses it. A game is open until it starts, also while it is cancelled, as long as it has no result, no score and no number of anybody; a row whose numbers were all cleared does not count. Whoever has a place in such a game already, on either side, keeps it. Somebody who leaves one team and still plays for the other side's team changes to that side. Whoever leaves the league loses all their places in its open games, also those they were given for one game only. Nobody but the person who joined or left is touched, so what an organizer or a captain changed for one game stays. No right is asked for in the game: who may change a team is described under [League Teams](#league-teams). A side made from a league team has the name and the color that the team has now.

`removeAthletes` removes everybody it is given or nobody. A place that is not in the game already counts as removed for somebody who may remove others, and the answer does not say whether it is gone or in another game. Statistics belong to the place: when it goes, they go with it, however it goes, in every game, and somebody who is added again starts without any. Whoever keeps their place with the answer `OUT` ([Answers](#answers)) keeps what was saved for it.

`moveAthlete` keeps the athlete's place and what is saved for it. Whoever has `MANAGE_SIDES` may move somebody, themselves included, into a full team, so that two partners can change places in two steps. Nobody counts as having left or been added: a move in a game that was logged after it was played leaves no note, sends no notice and does not touch the link to a profile. An athlete who is on the team already counts as moved. A place or a team of another game is refused like one that does not exist.

**Joining a game yourself** is possible from its start on. Until then a person who is not in the game answers it ([Answers](#answers)), also an owner, editor or admin; `addAthlete` and `addSide` refuse them for themselves. Only in a league game may the admins add themselves before the start too, because without a place they cannot answer it. From the start on it follows the rule of `GameAction.JOIN` in singles and of `GameSideAction.JOIN` for a team: besides the visibility, the game is not finalized, cancelled or forfeited and was not logged after it was played, the team or the singles game has room, and no block stands between you and one of its organizers, unless you are a member of the game's group. From the moment a place of the game's own closes to everyone else ([The place after a game](#visibility-based-access)), and at the same moment for a game at a venue, only the people involved can still add themselves; the organizers can add anybody else. Being on that team already counts as success. Whoever is on another team of the game changes teams with `moveAthlete`; `addAthlete` refuses them. A refusal never says which of these it was. The owner, editors and admins of the game's league or group add themselves as they add anyone else, whatever blocks there are. A league game's sides are filled by the league: nobody but its admins can put themselves on one, whatever the game's visibility.

### Guests

A guest whom a player brought (`game_athlete.brought_by_athlete_id`) takes a place like everybody else and never waits: without a free place the guest is refused. Until the game starts, the guest goes with that player: when the player's place ends or they can no longer come, for whatever reason, the places of their guests are deleted too. A cancelled game never started. Once the game has started, the guests stay when the player leaves or is taken off: they keep their place, side, score and statistics, and from then on nobody brought them, so only an organizer can take them off. A guest whom an organizer added was brought by nobody: they belong to the game, there is no limit to them, they stay when that organizer drops out, and any organizer can take them off. An organizer who plays adds guests in this second way.

`GameAthlete.broughtByViewer` tells a player which guests are theirs. Nobody is told who brought somebody else's guest.

### Answers

Until a game starts, a person answers it with `answerGame`: `IN` or `OUT`. A place in a game (`GameAthlete`) keeps the answer, and may be on no side yet. Whoever has not said `OUT` and does not wait plays. `OUT` from somebody who has no place and whom the game does not expect (no member of its group, and no league game) succeeds and leaves no place, so it gives no right to read the game.

| Operation | Who Can Do It | GraphQL |
| --- | --- | --- |
| Answer a game without a league | Anybody signed in when it is `PUBLIC`, or `LINK` and they have the link; otherwise the owner, editors, members and admins of its group, and whoever has a place in it, invited people included | `answerGame` |
| Answer a league game | Whoever has a place in it | `answerGame` |
| See how many are in and how many wait | Whoever may read the game | `Game.answers`, `GameSide.answers` |
| See who waits, who can't come, who was invited and who else has not answered, with their numbers | Owner and editors where they run the game, members and admins of its group, admins of its league | `Game.answers` |
| See who of one side can't come and has not answered, with their numbers | The people of the row above; in a league game also the captain and the players of that side's team | `GameSide.answers`, `GameSide.cannot` |
| See what an athlete answered | Whoever may read the game; in a league game only the people of the two rows above. One's own answer always | `GameAthlete.answer` |

`null` says that a list or a number is not for the viewer. The people of a league team get nothing about the other team or the whole game but how many are in. `AnswerReaders` decides this for the lists and for each athlete.

**Places.** `Game.places` limits how many can be in; a league game has no such number. Whoever says `IN` while no place is free, or while others wait, waits. When a place comes free or there are more places, the first in line is in. On the last day before the start nobody moves up: a free place goes to whoever says `IN` first. Fewer places put nobody out. The game's row lock decides who gets the last place.

**The maker** of a game without a league or a group is `IN` from the moment it is made and takes one of its places, as if they had answered. In a game whose start has already passed they get no place. In a game of a group or a league the maker is asked like everybody else.

**Another day.** When a game that is still ahead moves to another day at its place, nobody has answered any more, those who said `OUT` and those who waited included. Whoever moved it stays in if they were in, and so do guests whom an organizer added; guests whom players brought lose their place. In a league game everybody keeps their side. At another time of the same day everybody keeps their answer.

**Organizers** put somebody else in with `addAthlete`, past those who wait, while a place is free. They cannot put in somebody who said `OUT`; only that person can. Whoever takes themselves off a game that is still ahead keeps a place with `OUT`. When an organizer takes an account off, it keeps one only if the game expects it: a member of the game's group, or anybody in a league game. Everybody else loses the place, also one with `OUT`, and with it the right to read a `PRIVATE` game, unless a role gives it to them; the organizers can add or invite them again. Once the game has started, `answerGame` is refused, places no longer count and the organizers correct who played.

**Captains** do the same for the side made from their league team: they put in a player who has not answered and take one off, who then has the answer `OUT`. They also add somebody to one game, a member of the league or a typed name. That person is not put on the team, and a newly typed name is not put in the league. A captain takes nobody from the other side, also nobody who said `OUT` there. From the start on they correct who played on their side, until the game is finalized or forfeited.

**A block** with one of the game's organizers stops `IN` as it stops joining, but not for a member of the game's group, nor for somebody a league put on a side. Nobody is stopped from saying `OUT`.

**Statistics** can be entered for somebody who plays and is on a side, not for one who has no side yet, waits or can't come. Reads give the rows of those who play, to everybody alike: a row of somebody who said `OUT` would tell in a league game what only the organizers may know. What was saved for them stays with their place and is shown again once they are in. The `athlete` of a row tells their answer by the rule above, like the one on a side.

---

## Game Results and Statistics

### Scores

`saveGameScore` saves the score of both sides, once the game has begun and while it is not cancelled or forfeited and its league or group is not archived. Who may do that is in `cerbos/policies/game_result.yaml`. `statEntryMode` is about statistics only.

| The game belongs to | Who enters the score |
| --- | --- |
| Nothing | Its owner and its editors |
| A group | Those who run it, and everybody who plays in it |
| A season of a league | The league's admins and scorekeepers, only while the game is `IN_PROGRESS`. After that the score is its result, see [League Game Results](#league-game-results) |

In a game of no league the same people may say who won without a score, or that nobody counted (`recordGameWithoutScore`). The score that was entered goes, and a score entered later replaces what was said. Once the game is finalized, only those who run it enter either, and its players can again after it is unfinalized ([Results Finalization](#results-finalization)).

### Sport-Specific Statistics

Every statistics category has its own query and save mutation. Who may read and enter statistics is the same in every category: one policy, `cerbos/policies/athlete_stats.yaml`, decides it for all of them, from the person's role, the `gameStatus`, the game's result and the `statEntryMode`, which in a league is the league's.

| Operation | Who Can Do It         | Condition                           |
| --------- | --------------------- | ----------------------------------- |
| Read      | Any user or anonymous |                                     |

Who may create or update statistics, and when:

| Who                                               | `SCHEDULED` | `IN_PROGRESS` | `COMPLETE` | `COMPLETE`, result confirmed | `CANCELLED` | `COMPLETE` by a forfeit |
| ------------------------------------------------- | ----------- | ------------- | ---------- | ----------- | ----------- | ----------- |
| Game owner or editor, group admin, league admin or scorekeeper | No | Yes         | Yes        | Yes         | No          | No          |
| Game participant, `OPEN`                          | No          | Yes           | Yes        | No          | No          | No          |
| Game participant, `SELF_REPORT`, own row only     | No          | Yes           | Yes        | No          | No          | No          |
| Captain of a league team, not in `MANAGER_ONLY`, only for athletes of that team's side who have no account | No | Yes | Yes | No | No | No |
| Anyone else                                       | No          | No            | No         | No          | No          | No          |

A game whose score was entered or sent is `COMPLETE`, also when nobody pressed start. When the score of a league game that nobody started is taken away again, the game is `SCHEDULED` and closes for entry; the statistics already saved stay. The conditions on the status and the result are the two variables at the top of that policy. `GameAthlete.can` with `ENTER_STATS` says whether the viewer may enter for that one athlete, for whatever reason; `Game.can` whether they may for everybody (`ENTER_STATS`) and for themselves (`ENTER_OWN_STATS`). All three answer from the same policy, and a save asks it for every athlete it names: one refusal refuses the whole save. The captain's right does not depend on playing in the game, and ends when the athlete gets an account. Nobody can enter statistics when the game's league or group is archived.

A row belongs to a place in the game (`GameAthlete`), and a save names the place, so statistics can be entered for a guest too. A participant's own row is the row of a place their account holds. Blocks change nothing about who may enter for whom. A place that is not in the game, or whose person waits, can't come or is on no side, refuses the whole save, and the answer does not say which place it was or why.

The query and the save mutation of a category are named after it: `basketballStats(...)` and `saveBasketballStats`, `baseballPitchingStats(...)` and `saveBaseballPitchingStats`.

All statistics queries support filtering by `gameIds` and/or `userIds`, with cursor-based pagination. Statistics queries also enforce **game visibility** — statistics for PRIVATE and LINK games are excluded for uninvolved viewers, using the same Cerbos-based filtering as game queries. `shareTokens` lets in the LINK games whose links the viewer has.

### Results Finalization

A game is finalized once its result is confirmed. That is a fact of the result, not a status: the game is `COMPLETE` before and after. A league's game is finalized by its confirmed result and by nothing else ([League Game Results](#league-game-results)).

| Operation  | Who Can Do It, in a game of no league | What it does                     | GraphQL                 |
| ---------- | ------------------------------------- | -------------------------------- | ----------------------- |
| Finalize   | Game owner, editor or group admin     | Confirms the result              | `finalizeGameResults`   |
| Unfinalize | Game owner, editor or group admin     | Takes the confirmation away again | `unfinalizeGameResults` |

Attempting to finalize a game that is not `COMPLETE` or is finalized already, or to unfinalize a game that is not finalized, is refused.

When results are finalized, the game is closed to its athletes:

- **Score**: In a game of no league only the game owner, editors and admins can change it, or say who won without one ([Scores](#scores))
- **Statistics**: Only the game owner, editors, admins and the league's scorekeepers can change them, under the rules above
- **Sides and athletes**: Only the game owner, editors and admins can add or remove them. Nobody else can join, and an athlete cannot leave. An athlete of a league game cannot leave from the moment it begins ([Athletes](#athletes))
- **Reads**: Participants and viewers can still read all data
- **Reversible**: The game owner, an editor or a group admin can unfinalize at any time with `unfinalizeGameResults` to make corrections; in a league an admin sends the right score or reopens the result

### League Schedule

Only an admin of the league or of its organization plans its games. The rules are in `cerbos/policies/season.yaml`; a division has none of its own and asks for the same right on its season. Every row is refused once the league is archived. `Season.can` and `Division.can` answer from the right and from the state in this table for publishing and taking back; for cancelling and moving several games a page asks `League.can(action: UPDATE)`, which the same people have.

| Operation | When | GraphQL |
| --------- | ---- | ------- |
| Publish a schedule for a division | At least two active teams stand in it, and none of its teams have a coming game against each other | `publishSchedule` |
| Publish a schedule for the whole season | It has at least two active teams, none of them in a division, and no coming game | `publishSchedule` |
| Take back a division's coming games | Two of its teams have a coming game against each other | `takeBackSchedule` |
| Take back the season's coming games | It has one, and no division has one between two of its own teams | `takeBackSchedule` |
| Cancel several games of the season | None was started or is over. Cancelled ones stay as they are | `cancelGames` |
| Move the games of one evening to another day | None was started, is over, or has a score or a number. Cancelled ones are on again | `moveGames` |

**A game that was played without being planned** is added with its result by `addPlayedLeagueGame`. An admin may add one to any season, also when they play in it, and its result counts at once. A captain of one of the two teams may while the season is `ACTIVE`, by the policy action `add_played_game` of `cerbos/policies/league_team.yaml`; the score then waits as under [League Game Results](#league-game-results), but never counts by itself. Nobody else may, a scorekeeper included, and only an admin adds a forfeit. A captain who saved 20 games in the last hour, with `logGame` or here, has to wait; what an admin settles by adding it is not counted. When the result counts, whoever is on the two teams then is put into the game, on each side that is still empty.

### League Teams

"Admin" is an admin of the league or of its organization. The rules are in `cerbos/policies/league_team.yaml`, `league_team_player.yaml` and `membership.yaml`.

| Operation | Who Can Do It | GraphQL |
| --------- | ------------- | ------- |
| Create a team, change or delete it, copy the teams of another season | An admin | `createLeagueTeam`, `updateLeagueTeam`, `deleteLeagueTeam`, `copyTeams` |
| Split the season into divisions, or add another one | An admin; the page asks `Season.can(ADD_DIVISIONS)` | `createDivision` |
| Put a team into another division of the season, or into none | An admin, while the team has no coming game that is not cancelled | `updateLeagueTeam` |
| Put somebody on a team | The team's captain, or an admin | `addTeamPlayer` |
| Take somebody off a team | The team's captain, an admin, and everybody for themselves | `removeTeamPlayer` |
| Move somebody to another team of the season | An admin | `moveTeamPlayer` |
| Change the number on a player's shirt | The team's captain, or an admin | `changeTeamPlayerNumber` |
| Name the captain | The team's captain, or an admin | `setLeagueTeamCaptain` |
| End a captaincy, so that the team has no captain | The captain for themselves, or an admin | `endLeagueTeamCaptaincy` |
| Share the team's link, see it, or end it | The team's captain, or an admin | `shareInviteLink`, `LeagueTeam.inviteLink`, `revokeInviteLink` |
| Join by the team's link, also as its captain while it has none | Any authenticated user who has the link and is on no other team of the season | `joinByLink` |
| Change the name of a member without an account | The captain of a team they are on, or an admin | `renameMember` |

Who may take such a name ("That's me") and give it back is under [Names without an Account](#names-without-an-account).

- A team cannot be deleted while a score of one of its games waits.
- A captain is a player of the team with an account. Whoever leaves the team, or the league, is no longer its captain. A captain who ends the captaincy stays on the team.
- A captain adds nobody who is on another team of the season. An admin may.
- The number on a shirt is shown to everybody who is shown the name. Members of the league get it also beside a person whose name they are not shown. The same holds in a game (`GameAthlete.number`).
- A team's link puts people in the league and on the team. It ends as soon as the captain is captain no longer; the first captain of a team keeps it going. Whoever somebody else took off the team cannot use it until they were put back on it. The other rules for links are under [Invitations to a League, a Group or an Organization](#invitations-to-a-league-a-group-or-an-organization).
- Everything in this table but the last row, and ending a link, is refused once the season is over, or the team or the league is archived. An admin still renames a division of a season that is over, and deletes one without an active team.

---

### League Game Results

One team sends the score of a league game that has begun, and the other team confirms it, or leaves it unanswered for seven days. Until then it does not count in the table. "Admin" is an admin of the league or of its organization. The rules are in `cerbos/policies/game_result.yaml`.

| Operation | Who Can Do It                                                 | GraphQL             |
| --------- | ------------------------------------------------------------- | ------------------- |
| Send a score | Whoever is on the roster of either team, an admin or a scorekeeper | `reportGameResult` |
| Send one that counts at once | An admin, or a scorekeeper who has nothing to do with the game | `reportGameResult` |
| Confirm   | The captain of the team that did not send it, an admin, or a scorekeeper who has nothing to do with the game | `confirmGameResult` |
| Object    | Whoever is on the roster of the team that did not send it     | `disputeGameResult` |
| Take back | Whoever sent it, and the captain of their team                | `withdrawGameResult` |
| Reopen    | An admin                                                      | `reopenGameResult`  |
| Forfeit   | An admin                                                      | `forfeitGame`       |

A scorekeeper "has nothing to do with the game" when they are on the roster of neither team, have no place in the line-up and did not send the score that waits. Any other scorekeeper has the rights of a player or captain here. A stand-in, who has a place in this one game only, neither sends nor confirms. When each of these is possible is in the table of actions under [Game](#game); `Game.can` answers from the same rules.

**For which team a score was sent** is settled when it is sent: the team of the game whose captain the sender is, otherwise the team whose roster they are on, otherwise the one they stand in for, and for somebody of both teams the first one. Changing teams or captains afterwards does not change it.

- An admin settles every result, also when they play for one of the teams: what they send counts at once, and they confirm what anybody sent, themselves included.
- Nobody else confirms what they sent or what their own team sent. A captain who also plays for the other team may therefore not confirm that team's score.
- Another score from the other team is an objection too: it takes the place of the one that waited, and waits itself. The same score from the captain of the other team confirms it.
- After an objection, and in a game added after it was played, the admins are told about a score that waits as well.
- **A score nobody answers** is confirmed by the app, and both teams are told, as after any confirmation, but nobody is named. Seven days count from when the waiting score was sent, so another score of the same team starts them again. `WaitingScore.countsAt` says when; the app looks once an hour. In an archived league no score counts by itself. Nor does any in a game that was added with `addPlayedLeagueGame`, as the other team may not know of it, or in one whose result was objected to once, not even after the score was taken back or the result reopened: otherwise an objection could be cleared away and waited out.
- Once a result is confirmed, only an admin changes it: they send the right score, or reopen the result.
- **Already so is a success.** Sending or confirming the score that counts already, reopening a game without a result or a score, and the same forfeit again change nothing and tell nobody, for whoever may do it. So does taking back when nothing waits any more, for whoever may send a score. Taking back and reopening are refused while the game is being played, when it is cancelled, and when it ended with a score that nobody sent. `Game.can` says `false` for all of these. Another score or another forfeit than the one that counts is refused.
- A forfeit is told to everybody in the line-up and to both captains. When it is reopened while the game is still ahead, the same people are told; any other reopening is told to the captains only.
- One person sends or objects at most ten times a day in one game.

**Who reads what of a result.** Whoever sees a game sees its score, `Game.result` and `Game.winnerSide`, also while the score waits. The rest is for some only, and null for everybody else:

| What | Who Reads It | GraphQL |
| ---- | ------------ | ------- |
| That a score waits, who sent it, when it counts by itself, and whether the teams disagree | Whoever is on the roster of either team, the league's admins and scorekeepers. Not a stand-in | `GameResult.waiting` |
| The history: who did what to the result, and when, in every kind of game | Owner, editors and whoever plays in the game, the members and admins of its league or group | `Game.changes` |
| A note in the history | Whoever wrote it, the captains of both teams, and the admins. Nobody reads the note of somebody they are in a block with, except the reason of a reopening | `GameChange.note` |

In the history somebody in a block with the viewer has no name and no account. The reason of a reopening explains an official act and tells the captains what to do next, so a block with the admin does not hide it, neither in the history nor in `GameResultReopenedNotification`; the admin has no name and no account in both. An admin who has no place in the game is named like anybody else.

### Reporting an Issue with a Game

`reportGameIssue` sends a message about a game and changes nothing in it. Nobody gets their own.

| Kind | Who Can Send It | Who Is Told |
| ---- | --------------- | ----------- |
| `TEAM_CANNOT_PLAY` | Whoever `Game.can(REPORT_CANNOT_PLAY)` is `true` for | The admins of the league and of its organization, and the captain of the other team |
| Every other kind | Whoever can read the game | The game's owner and editors, and the admins of its league or group, without those of an organization |

- A person sends at most three in 24 hours, of all kinds together. A refused one does not count.
- The same `requestId` again is a success and tells nobody a second time, even when the game has begun or is cancelled by then, or the limit is reached.
- `GameIssueReportedNotification.team` names the team that cannot play, also across a block. The reporter and their `note` are not shown across one, whatever the kind.

---

## Game Media

Game media items (images, videos, link previews) are attached to games. The `Game.media` connection returns all media for a game. Each concrete type (`ImageMedia`, `VideoMedia`, `LinkMedia`) implements the `GameMedia` interface.

### Media Operations

| Operation             | Who Can Do It                                         | GraphQL            |
| --------------------- | ----------------------------------------------------- | ------------------ |
| Read                  | Any user or anonymous (blocked users' media excluded) | via `game.media`   |
| Resolve URL (preview) | Game owner, editor, admin or participant              | `resolveUrl`       |
| Add link              | Game owner, editor, admin or participant              | `addGameMediaLink` |
| Delete                | Media creator, game owner, editor or admin            | `deleteGameMedia`  |

For image/video **uploads**, the two-phase upload flow in [Resources](#resources-file-uploads) applies. The `gameMedia` upload context restricts `requestUpload` to game owners, editors, admins and participants. A `GameMedia` record is created when `confirmGameMediaUpload` is called for the uploaded resource.

**Blocking on reads:** The `Game.media` resolver uses Cerbos PlanResources to filter out media uploaded by blocked users. Anonymous users see all media, except in a planned game opened by its link, where they see none. `addGameMediaLink` follows the same rule: a link that is already in the game is a success, and `gameMedia` is null when the caller and the person who added it are in a block.

---

## Chat

### Chat Room Roles

| Role     | Power Level                                                                   |
| -------- | ----------------------------------------------------------------------------- |
| `OWNER`  | Full control. One per group chat.                                             |
| `ADMIN`  | Can manage members and messages, but cannot manage other admins or the owner. |
| `MEMBER` | Can read and send messages, leave the room.                                   |

### Chat Room Management

| Operation                 | Who Can Do It             | Applies To  | GraphQL                                        |
| ------------------------- | ------------------------- | ----------- | ---------------------------------------------- |
| Create DM                 | Any authenticated user    | DMs         | `createDirectMessage`                          |
| Create group              | Any authenticated user    | Groups      | `createGroupChat`                              |
| Read room                 | Any room member           | Both        | `chatRoom(id)`, `chatRooms`                    |
| Rename                    | Owner or Admin            | Groups only | `renameChatRoom`                               |
| Add members               | Owner or Admin            | Groups only | `addChatRoomMembers`                           |
| Remove member (kick)      | Owner or Admin            | Groups only | `removeChatRoomMember`                         |
| Leave                     | Any member (except Owner) | Groups only | `leaveChatRoom`                                |
| Delete room               | Owner only                | Groups only | (not yet exposed)                              |
| Promote (MEMBER -> ADMIN) | Owner only                | Groups only | `updateChatRoomMemberRole`                     |
| Demote (ADMIN -> MEMBER)  | Owner only                | Groups only | `updateChatRoomMemberRole`                     |
| Transfer ownership        | Owner only                | Groups only | `updateChatRoomMemberRole` (set `role: OWNER`) |

**Service-layer restrictions** (not expressible in Cerbos policy alone):

Every refusal of a chat mutation, by the policy or by one of these rules, is the same `RefusedError`. One table, `ChatRules`, says when it is possible to send, add, remove, change a role, leave or delete somebody else's message; the policies say who may do it.

**Who may message whom** is one rule, checked in one place: `UserActions.mayMessage`. The mutations below, `ChatRoom.can(SEND_MESSAGE)` of a DM and `User.can(SEND_MESSAGE)` all ask it. Two lists of people offer by the same rule without asking it, and have to change with it: the query `mutualFollows` and the people picker of the app's chat.

- **Mutual follow required for DM creation**: `createDirectMessage` requires the two users to be mutual follows. A block is answered the same way, since blocking destroys the follow relationship. An existing DM is returned regardless of follows and blocks. Nobody can open a DM with themselves.
- **Mutual follow required for sending messages in DMs**: `sendChatMessage` in a DirectMessageChatRoom is refused once the two are no longer mutual follows.
- **Mutual follow required for creating a group**: `createGroupChat` requires mutual follow between the creator and everyone chosen, and creates nothing if one of them is not. A block is answered the same way. A group needs at least one person besides its creator.
- **Mutual follow required for adding group members**: `addChatRoomMembers` requires mutual follow between the adder and everyone chosen, and adds all of them or nobody, without saying who was the reason. A block is answered the same way. Someone already in the room is returned regardless of current follow status.
- **Sent again**: `createGroupChat` and `sendChatMessage` with a `requestId` this person used before return the chat or the message of the first time, as long as the person is a member of the chat. Follows and a closed room are not looked at again.
- **Replies**: `replyToId` must be a message that a person sent in the same chat. Anything else is refused in the same way as a message that does not exist.
- **League and group rooms**: their members come from the league or group membership, so no follow is required.
- **Admin cannot remove another Admin**: Admins can only remove MEMBERs, not an Admin or the Owner.
- **Owner must transfer before leaving**: The Owner cannot leave the group, be removed or be given another role. They must first transfer ownership to another member.
- **Same role again**: `updateChatRoomMemberRole` by the Owner with the role the other person has already succeeds and changes nothing.
- **Two people at once**: adding, removing, changing a role and leaving wait for each other, room by room, and go by the roles as they are then. Whoever no longer has the role they asked with is refused, except for leaving, which only the Owner cannot do. A change to somebody who has just left is refused too.
- **Only for groups made in the chat**: `updateChatRoomMemberRole`, `renameChatRoom`, `leaveChatRoom`, `addChatRoomMembers`, `removeChatRoomMember` are refused in a DM and in the room of a league or group.
- **Closed rooms**: `sendChatMessage` is refused in a read-only room.
- **Files for a chat**: `requestUpload` is refused wherever `sendChatMessage` would be.
- **Messages**: only a text message can be edited, not once it is deleted, and only by its author while they may send in the room. Deleting a deleted message succeeds; deleting one that does not exist, or a "joined" or "left" line, is refused.

### Chat Messages

| Operation     | Who Can Do It                                           | GraphQL                     |
| ------------- | ------------------------------------------------------- | --------------------------- |
| Read          | Any room member                                         | via `chatRoom.chatMessages` |
| Send          | Any room member                                         | `sendChatMessage`           |
| Update (edit) | Message author only                                     | `updateChatMessage`         |
| Delete        | Message author; Owner or Admin too, except in a DM      | `deleteChatMessage`         |
| Mark as read  | Any room member, for themselves                         | `readChatRoom`              |

`readChatRoom` asks no policy: membership is the gate, inside the statement that marks the room. Somebody who is not a member, a room that does not exist and a message of another room get the same `RefusedError`. Marking again, or up to an older message, changes nothing and sends no event.

`ChatRoom.isRead` and `unreadChatRoomCount` count messages of somebody in a block, because those messages are shown.

`replyTo` and the message of a chat event are read by a query that repeats the policy's `read` rule, membership of the message's room. `replyTo` is null for somebody who is not in that room.

### Direct Messages vs Group Chats

| Feature        | Direct Message                                                         | Group Chat                                                             |
| -------------- | ---------------------------------------------------------------------- | ---------------------------------------------------------------------- |
| Creation       | `createDirectMessage` (idempotent, requires mutual follow)             | `createGroupChat` (requires mutual follow with everyone chosen)        |
| Members        | Exactly 2, immutable                                                   | 2+, mutable                                                           |
| Roles          | Whoever started it is OWNER, which allows nothing more                 | OWNER, ADMIN, MEMBER hierarchy                                        |
| Name           | No name (derived from participants)                                    | Has a `name` field                                                    |
| Leave          | Not allowed                                                            | Allowed (except Owner)                                                |
| Kick/Add       | Not allowed                                                            | Owner or Admin (requires mutual follow between adder and target)      |
| Role changes   | Not allowed                                                            | Owner only                                                            |
| Blocking       | No new DM and no new messages; an existing DM still opens              | Blocking does not affect existing group chat membership               |
| Mutual follows | Required for creation and sending messages                             | Required for creation and adding new members                          |
| Messaging      | Requires mutual follow — `can(action: SEND_MESSAGE)` reflects current status | No mutual follow check for sending messages                         |

### Frontend Fields for Chat

| Field                              | Type       | Description                                                                                                                                                                                                  |
| ---------------------------------- | ---------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `ChatRoom.can(action)`             | `Boolean!` | Whether the viewer may do this in the chat now. The mutation checks again. |
| `ChatRoomMember.can(action)`       | `Boolean!` | The same for one member of the chat. |

**The actions** (`ChatAction` for the chat, `ChatMemberAction` for a member). Show a button when its action is `true`.

| Action | Asked of | Who, and when | Mutation |
| --- | --- | --- | --- |
| `SEND_MESSAGE` | the chat | Any member; the chat is not read-only, and in a DM the two follow each other | `sendChatMessage`, `requestUpload` |
| `MODERATE_MESSAGES` | the chat | Owner or admin, for messages that other people sent. Always `false` in a DM | `deleteChatMessage` |
| `ADD_MEMBER` | the chat | Owner or admin of a group made in the chat; each person chosen must follow them and be followed back | `addChatRoomMembers` |
| `LEAVE` | the chat | Any member of a group made in the chat, except its owner | `leaveChatRoom` |
| `REMOVE` | a member | The owner for everybody else, an admin for a `MEMBER`; only in a group made in the chat | `removeChatRoomMember` |
| `CHANGE_ROLE` | a member | The owner, for everybody else; only in a group made in the chat | `updateChatRoomMemberRole` |

The viewer's own message is not covered by `MODERATE_MESSAGES`: its sender may always delete it.

---

## User Preferences

User preferences are **auto-created** when a user is first provisioned — there is no `createUserPreferences` mutation. Every user always has exactly one preferences record.

| Operation    | Who Can Do It          | GraphQL                      |
| ------------ | ---------------------- | ---------------------------- |
| Read (own)   | Any authenticated user | `me { preferences { ... } }` |
| Update (own) | Any authenticated user | `updateUserPreferences`      |

Preferences are strictly self-owned — a user can only read and update their own preferences. There is no way to query another user's preferences. Authorization is enforced via `@PreAuthorize("isAuthenticated()")` and `principal.id()` scoping in the controller.

`updateUserPreferences` uses partial update semantics — only fields included in the input are changed. Omitted fields retain their current values. Sending `null` for any field is refused with `RefusedError`, and then no setting is changed.

### Profile Visibility

The `profileVisibility` preference controls who can see a user's profile when queried by other users.

| Value              | Behavior                                                                                                                                 |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `PUBLIC` (default) | Anyone can see the profile, including anonymous users                                                                                    |
| `PRIVATE`          | Only the user themselves and their followers can see a full profile; everyone else receives a partial User with restricted fields nulled |

#### Masking Logic

For a PRIVATE profile, the viewer's access is determined as follows:

1. If the viewer is the target user → full profile
2. If the viewer is a follower of the target → full profile
3. Otherwise (anonymous or authenticated non-follower) → partial User with restricted fields set to `null`

Restricted fields that are nulled for non-followers: `firstName`, `lastName`, `biography`, `age`, `height`, `weight`, `followers`, `following`. Every other field of `User` remains visible, `profileVisible` and `can` among them.

`age`, `height` and `weight` have a setting of their own as well, `athleticProfileVisibility`, on a PUBLIC profile too: `PUBLIC` shows them to everyone who may see the full profile, `FOLLOWERS_ONLY` to followers, and `PRIVATE` (the default) only to the user themselves. So they can be `null` although `profileVisible` is `true`.

**Interaction with blocking:** The blocked-user check runs before the visibility check. When either of two users has blocked the other, `user(input)` answers each of them as if there were no such user (`NOT_FOUND`), regardless of visibility settings.

#### Where Masking Applies

Wherever a `User` is returned: the check is on the fields of the type, not on the query that leads to it. There are no exceptions. Someone who invites you to a game, asks to follow you or follows you is masked too, as long as their profile is PRIVATE and you do not follow them.

#### Games and Statistics

Profile visibility does **not** filter game or statistics data. Games and box scores are always returned regardless of participant visibility settings. The frontend controls profile-page UX (e.g., showing a "private profile" overlay) using the `profileVisible` field on the User.

**Frontend guidance:**

- When `user(input)` returns a partial User (`profileVisible` is `false`), the profile is private — show a "private profile" state
- When `user(input)` answers `NOT_FOUND`, show the "not found" page. There is no such user, or a block stands between the two; the answer does not say which
- The `me { preferences { profileVisibility } }` query tells the current user their own visibility setting for the settings UI

---

## Follows

The follow model is unidirectional. Following someone is a one-way action. When two users each follow the other, they are considered **mutual follows** (implicit, not a separate relationship state).

For **PUBLIC** profiles, follows are instant. For **PRIVATE** profiles, `followUser` creates a pending follow request that the target must approve or decline.

| Operation            | Who Can Do It                          | GraphQL                                                                                                                   |
| -------------------- | -------------------------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| Follow a user        | Any authenticated user                 | `followUser` → `FollowUserResponse` (PUBLIC) or `FollowRequestSentResponse` (PRIVATE)                                      |
| Unfollow a user      | The follower                           | `unfollowUser`                                                                                                            |
| Remove a follower    | The followed user                      | `removeFollower`                                                                                                          |
| Query followers      | Any authenticated user                 | `User.followers(...)`                                                                                                     |
| Query following      | Any authenticated user                 | `User.following(...)`                                                                                                     |
| Query mutual follows | Any authenticated user                 | `mutualFollows(...)`                                                                                                      |
| Query blocked users  | Any authenticated user (own list only) | `blockedUsers(...)`                                                                                                       |

### Follow Rules

- `followUser` routes based on target's `profileVisibility`: PUBLIC → instant follow, PRIVATE → pending request.
- `followUser` is refused with `RefusedError` when either user has blocked the other, and answers the same when there is no such user.
- **Already so is a success.** Following someone you follow returns the follow, and asking twice returns the request already sent, without a second notification. Unfollowing someone you do not follow, removing someone who does not follow you, blocking twice and unblocking someone you have not blocked succeed and change nothing.
- Doing any of the five to yourself (`followUser`, `unfollowUser`, `removeFollower`, `blockUser`, `unblockUser`) is refused with `RefusedError`.
- `unfollowUser` returns `UnfollowUserResponse` with the `userId` that was sent and a `wasMutualFollow` flag indicating whether the relationship was mutual before unfollowing. The flag is `false` when nobody was unfollowed: the answer is the same for a stranger, for someone with whom there is a block and for a user who does not exist.
- `mutualFollows` is used for the DM recipient selector (creating a DM requires mutual follow).
- Blocked users are automatically excluded from `followers`, `following`, and `mutualFollows` results.

### Frontend Fields for Follow State

The User type includes viewer-relative fields for rendering follow buttons and determining access. All return `null` for unauthenticated viewers.

| Field                        | Type              | Description                                                                                                                                    |
| ---------------------------- | ----------------- | ---------------------------------------------------------------------------------------------------------------------------------------------- |
| `viewerFollowsUser`         | `Boolean?`        | Whether the authenticated viewer follows this user. Use to render follow/unfollow button state. Whether the full profile is visible is `profileVisible`. |
| `userFollowsViewer`         | `Boolean?`        | Whether this user follows the viewer. Use to display "Follows you" badges. Combined with `viewerFollowsUser`, determines mutual follow status. Whether the two may chat is `can(action: SEND_MESSAGE)`. |
| `viewerSentFollowRequest`   | `FollowRequest?`  | The viewer's pending outgoing follow request to this user, if any. Use to render "Requested" button state for private profiles.                |
| `viewerReceivedFollowRequest`| `FollowRequest?` | A pending incoming follow request from this user to the viewer, if any. Available for inline approve/decline UX on profile pages.              |

**Frontend button visibility logic:**

| UI Element              | Show When                                                                 |
| ----------------------- | ------------------------------------------------------------------------- |
| Follow button           | `viewerFollowsUser == false` AND `viewerSentFollowRequest == null`       |
| Unfollow button         | `viewerFollowsUser == true`                                              |
| Requested (cancel) button| `viewerSentFollowRequest != null`                                       |
| "Follows you" badge     | `userFollowsViewer == true`                                              |
| Mutual follow indicator | `viewerFollowsUser == true` AND `userFollowsViewer == true`              |

### Follow Requests (Private Profiles)

When the target has `profileVisibility = PRIVATE`, `followUser` creates a `FollowRequest` instead of an instant follow. The target must approve or decline.

| Operation               | Who Can Do It          | GraphQL                               |
| ----------------------- | ---------------------- | ------------------------------------- |
| Approve a request       | The target (recipient) | `approveFollowRequest`                |
| Decline a request       | The target (recipient) | `declineFollowRequest`                |
| Cancel a request        | The requester (sender) | `cancelFollowRequest`                 |
| Query incoming requests | The target             | `followRequests(direction: INCOMING)` |
| Query outgoing requests | The requester          | `followRequests(direction: OUTGOING)` |

**Authorization rules:**

- `approveFollowRequest` and `declineFollowRequest` are restricted to the **target** of the request.
- `cancelFollowRequest` is restricted to the **requester** of the request.
- **One refusal:** All three mutations answer `RefusedError` when there is no such request, when it is gone (answered, cancelled or removed by a block) and when it is not the caller's to answer. The caller cannot distinguish these cases.

**Lifecycle:**

- Approve: deletes the request, creates a follow, sends `FollowRequestApprovedNotification` to requester and `NewFollowerNotification` to target.
- Decline: silently deletes the request (no notification).
- Cancel: deletes the request and removes the `FollowRequestReceivedNotification` for this pair, read or not (spam prevention).
- Block: `blockUser` deletes any pending requests in both directions.
- PRIVATE → PUBLIC: `updateUserPreferences` auto-approves all pending requests for the user.

**Two people at once:**

- Every follow, unfollow, removal, block, unblock and answer to a request takes one lock per pair of users first, so that two of them for the same pair run one after the other. `followUser` looks for a block only once it has the lock.
- `followUser` reads the target's `profileVisibility` under a lock that a change of the setting waits for, so no request is left on an account that has just become public.
- Approving, declining and cancelling delete the request and count the deleted rows. When another answer or a block was first, none is deleted and the answer is `RefusedError`.
- Approving many requests at once (`approveNextChunk`) uses `INSERT ... ON CONFLICT DO NOTHING`, so a single approval of the same request at the same moment is safe.

---

## Blocking

Any authenticated user can block any other user regardless of current relationship status. Blocking is **bidirectional** in its effects — if A blocks B, the visibility effects apply to both A and B equally.

| Operation | Who Can Do It                         | GraphQL       |
| --------- | ------------------------------------- | ------------- |
| Block     | Any authenticated user                | `blockUser`   |
| Unblock   | Only the user who initiated the block | `unblockUser` |

### What Happens When You Block

1. **Existing follow relationships** in both directions are deleted (A stops following B and B stops following A)
2. **Pending follow requests** in both directions are deleted
3. **DM creation** with the blocked user is refused as for any two people who do not follow each other (bidirectional). An existing DM still opens and takes no new messages
4. **Follow attempts** between blocked users are refused with `RefusedError` (bidirectional)
5. **Invitations** to/from blocked users are not sent, to a game or to a league, a group or an organization (bidirectional — the person is in `notInvited`, without a reason). One that was sent before the block stays open
6. **Content visibility** changes immediately (see below)

### Blocking Behavior by Query

This section documents the **exact behavior** for every query and nested field when a blocking relationship exists between the viewer and another user. The behavior varies significantly depending on context.

#### User Queries

**`user(id)` / `user(username)`** — Direct user query

- **Behavior:** Answers **`NOT_FOUND`**, the same as for a user who does not exist — the user profile is completely hidden
- This is a social content query (direct profile lookup), so the blocked user is invisible
- Anonymous (unauthenticated) users see the full user — blocking only applies to authenticated viewers
- **Note:** Profile visibility (`PRIVATE`) is also checked after the blocking check. For non-blocked PRIVATE profiles, returns a partial User — see [Profile Visibility](#profile-visibility)

**`searchUsers(query)`** — User search

- **Behavior:** **Blocked users are completely excluded** from search results (database-level filter). Neither the blocker nor the blocked user will see the other in search results.
- **Note:** PRIVATE profiles of non-blocked users do appear in search results but with restricted fields nulled — see [Profile Visibility](#profile-visibility). A search matches their `firstName` and `lastName` only for a follower, so that it does not reveal the hidden name; everyone finds them by `username` and `displayName`.

#### Game Queries

**`game(id)`** — Single game query

- **Behavior:** **No blocking check.** Games are always visible regardless of blocking.

**`games(filter, sort, ...)`** — Game list query

- **Behavior:** **Games of a blocked owner are left out**, whoever blocked whom, except games the viewer plays in, waits for or has said they can't come to, and games of a group the viewer is a member of. An invitation alone is no exception. With `resultWaitsForMe` a block leaves out nothing, because the game still needs its next step from the viewer. Games that only have blocked users as players still appear.
- The `userId` filter returns no games unless that user's game list is visible to the viewer (`User.gameHistoryVisible`).

**`placeSearch(input)`** — Places by name or address

- **Behavior:** **Games of a blocked owner do not count for a venue**, as in `games(...)`. It is not offered by its name when every game there has a blocked owner, whoever blocked whom, unless one of them is an exception named there. The map may still find the place itself.

**`Venue.sports`** — What is played at a venue

- **Behavior:** **Counts only games that `games(...)` shows the viewer.** A sport is not listed when every game of it there has a blocked owner, whoever blocked whom, unless one of them is an exception named there. `venue(id)` itself is always visible.

**`followingActivityFeed`** — Activity feed

- **Behavior:** **Games of a blocked owner are left out**, and so are games whose result a blocked user entered after they were played, except games the viewer plays in and games of a group the viewer is a member of. `game(id)` still opens the ones left out for whoever may read them. Games that only have blocked users as players still appear.

**`Season.games`, `Group.games` and the calendar feeds** — The games of one season, league or group

- **Behavior:** **No blocking check.** No game is left out because of a block, just as `game(id)` still opens it.

#### Nested Game Fields

**`Game.sides` -> `GameSide.athletes`** — The athletes on the sides of a game

- **Behavior:** **Anonymized** — an athlete in a block with the viewer stays in the list, but without a name and without an account, and is listed last on their side.
- See [Field-Level Anonymization](#field-level-anonymization) for the fields.

**`Game.media`** — All game media (images, videos, links)

- **Behavior:** **Hidden** — media created by blocked users is excluded from results
- Uses Cerbos PlanResources to filter at the query level
- Anonymous users see all media (no blocking context)

#### Statistics Queries

**The statistics query of every category**

- **Behavior:** **Anonymized** — the row of every athlete who plays is there for everyone who may see the game, in the same order. The row's `athlete` is the place in the game, and the person of someone in a block with the viewer has no name and no account, see [Field-Level Anonymization](#field-level-anonymization)
- The same holds for `Game.stats`, the answer of a save and the live event
- A `userIds` filter that names someone in a block with the viewer finds nothing for them, the same as for an account without statistics, so it cannot be used to find out whose row it is
- Cursors hold the row, its place and the value the list is sorted by, never an account

#### Chat Queries

**`chatRoom(id)`** — Single chat room

- **Behavior:** **No blocking check.** Returns the room if the viewer is a member.

**`chatRooms`** — Chat room list

- **Behavior:** **No blocking check.** Returns all rooms where the viewer is a member, including rooms with blocked users.

**`chatRoom.chatMessages`** — Messages in a chat room

- **Behavior:** **No blocking check.** All messages are returned, including from blocked users.

#### Chat Mutations

**`createDirectMessage(userId)`** — Open the DM with someone, or create it

- **Behavior:** **Mutual follow required** for a new DM. Returns `RefusedError` if the two are not mutual follows. A blocked user is answered the same way, without saying why.
- An existing DM is returned to either person, also across a block.

**`createGroupChat(userIds)`** — Create a group chat

- **Behavior:** **Mutual follow required.** Returns `RefusedError` and creates nothing if someone in the `userIds` list and the creator are not mutual follows. A blocked user is answered the same way, without saying who or why.

**`addChatRoomMembers(chatRoomId, userIds)`** — Add people to an existing group

- **Behavior:** **Mutual follow required.** Returns `RefusedError` and adds nobody if the adder and someone new in the `userIds` list are not mutual follows. A blocked user is answered the same way, without saying who or why.

#### Follow Queries & Mutations

**`User.followers(...)`** — A user's followers

- **Behavior:** Blocked users are **excluded** from results (database-level filter).

**`User.following(...)`** — The users someone follows

- **Behavior:** Blocked users are **excluded** from results (database-level filter).

**`mutualFollows(...)`** — Query mutual follows (for DM recipient selector)

- **Behavior:** Blocked users are **excluded** from results. Requires authentication.

**`blockedUsers(...)`** — Query your blocked users list

- **Behavior:** Returns only blocks initiated by the current user.

**`followUser(userId)`** — Follow a user

- **Behavior:** **Refused** if either user has blocked the other. Returns `RefusedError`, the same as for a user who does not exist.

**`unfollowUser(userId)`** — Unfollow a user

- **Behavior:** Returns `UnfollowUserResponse`. A block has already ended the follows between the two, so nobody is unfollowed and `wasMutualFollow` is `false`, the same as for a user who does not exist.

**`removeFollower(userId)`** — Remove a user from your followers

- **Behavior:** Removes the follow relationship where the specified user follows you. Returns `RemoveFollowerResponse` with `userId`, also when they do not follow you, when either user has blocked the other and when the user does not exist.

**`blockUser(userId)`** — Block a user

- **Behavior:** Returns `RefusedError` if you try to block yourself or the target does not exist. Otherwise returns `BlockUserResponse` with `userId`, also when you blocked them already or they blocked you. Existing follow relationships and follow requests in both directions are removed.

**`unblockUser(userId)`** — Unblock a user

- **Behavior:** Removes only a block you initiated. Returns `UnblockUserResponse` with `userId`, and changes nothing when you have not blocked them, whether or not they blocked you or exist. The follows from before the block do not come back.

#### Notification & Subscription Queries

**`notifications`** — User notifications

- **Behavior:** **Unaffected** — all notifications are returned. `followUser` and `sendGameInvitations` leave out or refuse blocked users, so they create no notification in a block. People in a block can still share a game or a league. A notice about a game, a team, a league, a group or an organization then says what happened and not who did it: a `Person` has no name and no account, and a `User` is null. The note of an objection to a score or of an issue with a game is null too. An invitation to a game, a new follower, a follow request and an approved one still show the person when the block came after the notice.

**`chatEvents` subscription** — Chat event stream

- **Behavior:** **No blocking check.** Events from blocked users in shared chat rooms are still delivered.

### Structural vs Social Content

Blocking distinguishes between two layers of content:

| Layer          | Examples                                                                           | Blocking Behavior                                                   |
| -------------- | ---------------------------------------------------------------------------------- | ------------------------------------------------------------------- |
| **Structural** | Athletes on the sides of a game, scores, statistics (box scores)                   | **Anonymized** — present, but without a name and an account         |
| **Social**     | User profiles, game media, search results                                          | **Hidden** — filtered from results entirely                         |

Structural data preserves game integrity — a side keeps all its athletes and a box score all its rows, even if some have blocked each other. Social data is personal content that blocked users should not see at all.

### Field-Level Anonymization

An athlete in a block with the viewer, whoever blocked whom, is returned without the two fields that say who they are.

```graphql
# What the viewer sees for this GameAthlete
{
  id: "123"           # Preserved — their place in this game
  person {
    name: null        # Anonymized — show "Athlete"
    user: null        # Anonymized — no link to the profile
  }
}
```

The `id` belongs to this place in this one game and is not an account id. Whoever may remove others from the game removes this athlete by it, like any other. Nothing in the answer says that a block is the reason. A guest has a name and no account, and everyone who may see the game sees that name.

`PersonDisplay` decides this for every place that shows an athlete of a game.

### Blocking Summary Table

| Query / Context                 | Behavior                                                                                                                                                                                                           |
| ------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `user(id)` / `user(username)`   | **Hidden** — `NOT_FOUND` for blocked users, the same as for a missing one. **Partial** — returns partial User with restricted fields nulled for PRIVATE profiles when viewer is not a follower (see [Profile Visibility](#profile-visibility)) |
| `searchUsers`                   | **Hidden** — blocked users excluded from results. **Partial** — PRIVATE profile users appear with restricted fields nulled (see [Profile Visibility](#profile-visibility))                                         |
| `game(id)`                      | **Unaffected** — always returns the game                                                                                                                                                                           |
| `games(...)`                    | **Hidden** — games of a blocked owner left out, unless the viewer plays in them, waits for them, has said they can't come or is a member of their group                                                            |
| `placeSearch(input)`            | **Hidden** — a venue is not offered by its name when all its games have a blocked owner, with the exceptions of `games(...)`                                                                                        |
| `Venue.sports`                  | **Hidden** — a sport is not listed when all its games at the venue have a blocked owner, with the exceptions of `games(...)`                                                                                        |
| `followingActivityFeed`         | **Hidden** — games left out when their owner, or whoever entered the result afterwards, is blocked, unless the viewer plays in them or is a member of their group                                                   |
| `GameSide.athletes`             | **Anonymized** — a blocked athlete stays in the list, last, without a name and an account                                                                                                                          |
| `Game.media`                    | **Hidden** — blocked users' media excluded                                                                                                                                                                         |
| Statistics queries (all sports) | **Anonymized** — every row stays, a blocked athlete's without a name and an account; a `userIds` filter finds nothing for them                                                                                     |
| `chatRoom(id)`                  | **Unaffected** — returned if viewer is a member                                                                                                                                                                    |
| `chatRooms`                     | **Unaffected** — all member rooms returned                                                                                                                                                                         |
| `chatRoom.chatMessages`         | **Unaffected** — all messages returned                                                                                                                                                                             |
| `createDirectMessage`           | **Mutual follow required** for a new one — returns `RefusedError`; blocked users are answered the same way. An existing one opens                                                                                     |
| `sendChatMessage` (in DMs)      | **Mutual follow required** — returns `RefusedError` if mutual follow is broken                                                                                                                                     |
| `createGroupChat`               | **Mutual follow required** — returns `RefusedError`; blocked users are answered the same way                                                                                                                       |
| `addChatRoomMembers`            | **Mutual follow required** with everyone chosen — returns `RefusedError` and adds nobody; blocked users are answered the same way                                                                                  |
| `followers(...)`                | **Filtered** — blocked users excluded from results                                                                                                                                                                 |
| `following(...)`                | **Filtered** — blocked users excluded from results                                                                                                                                                                 |
| `sendGameInvitations`           | **Filtered** — someone blocked in either direction gets no new invitation and is in `notInvited`, without a reason                                                                                                 |
| `notifications`                 | **Unaffected** — all are returned; in a block they do not name who acted, except an invitation to a game and the notices about following                                                                           |
| `followUser`                    | **Refused** — returns `RefusedError`, the same as for a missing user                                                                                                                                               |
| `unfollowUser`                  | **Unaffected** — succeeds, the same as for a missing user                                                                                                                                                          |
| `removeFollower`                | **Unaffected** — succeeds, the same as for a missing user                                                                                                                                                          |
| `blockUser`                     | **Unaffected** — succeeds, whoever blocked first                                                                                                                                                                   |
| `unblockUser`                   | **Unaffected** — succeeds, and removes only your own block                                                                                                                                                         |

---

## Resources (File Uploads)

### Upload Flow

1. **Phase 1**: Client calls `requestUpload` with file metadata and context -> receives `uploadUrl` and `resourceId`
2. **Client uploads** file bytes directly to the presigned S3 URL
3. **Phase 2**: Client confirms with the `resourceId` to mark it permanent: `confirmUpload` for profile pictures, `confirmGameMediaUpload` for game media
  - **Exception**: Chat media is confirmed automatically when `sendChatMessage` is called — skip the confirm call
  - Each confirm path accepts only its own purpose, and only from the user who requested the upload; anyone else gets `RefusedError`
  - Before the file can be opened by anybody, the server removes from a photo what is not needed to show it: where, when and with what it was taken. A photo that cannot be cleaned is deleted and answered with `InputError`. A video is kept as it was sent

A video can also be sent in parts (`requestUpload` with `inParts`), so that a lost connection loses one part and the upload can go on for days. `signVideoUpload` signs each part and the completion, `videoUpload` says which parts arrived, and the confirm is the same. Only `deleteResource` and the clean-up after 7 days throw parts away; no signed address can.

### Upload Contexts

| Context              | Description                          | Who Can Upload                     |
| -------------------- | ------------------------------------ | ---------------------------------- |
| `userProfilePicture` | Profile picture for the current user | The user themselves                |
| `gameMedia`          | Photos/videos attached to a game     | Game owner, editor, admin or participant |
| `chatMedia`          | Photo/video sent in a chat message   | Whoever may send a message there   |

### Resource Authorization

| Operation               | Who Can Do It          | GraphQL                |
| ----------------------- | ---------------------- | ---------------------- |
| Create (request upload) | Per target: see Upload Contexts; the owning module decides | `requestUpload`        |
| Read                    | Any user or anonymous  | via parent type fields |
| Confirm                 | Uploader only; others get not-found | `confirmUpload` (profile pictures), `confirmGameMediaUpload` |
| Go on with an upload in parts | Uploader only, and only while they may still upload to the target; others get `RefusedError`, or null when reading, the same as for an upload that never existed | `signVideoUpload`, `videoUpload` |
| Remove an unfinished upload in parts | Uploader only, even when they may no longer upload to the target | `deleteResource` |
| Delete                  | Resource owner only; profile pictures only, game and chat media go through their own delete | `deleteResource`       |

**Blocking on reads:** The `Game.media` resolver uses Cerbos PlanResources to filter out resources uploaded by blocked users. `User.profilePicture` and `MediaChatMessage.resource` batch mappings are unaffected by blocking.

**Deleted files:** When a file is deleted or replaced, or its game or message is deleted, its row goes at once and the file soon after. A file that somebody [reported](#reports) stays in storage. No field leads to it any more, and nothing tells its owner.

---

## Reports

Any signed-in user may report what they can see with `report`. What it says and shows is copied at that moment, so changing or deleting it later does not change the report. The copy holds only what the caller is shown: no biography of a private profile they do not follow, and no [place after a game](#visibility-based-access) they are not in.

| Subject         | Who Can Report It                                                                                  | Never             |
| --------------- | -------------------------------------------------------------------------------------------------- | ----------------- |
| `userId`        | Everybody who is not in a block with the person                                                    | Oneself           |
| `gameId`        | Everybody who may read the game; a game opened by its link needs `shareToken`                      |                   |
| `gameMediaId`   | Everybody who may read the game, as above, and is not in a block with the person who added the item | One's own item    |
| `chatMessageId` | Everybody in the chat, also across a block                                                         | One's own message |

- Something that is gone, that the caller may not see, or that they may not report is the same `RefusedError`. So are a deleted message and a "joined" or "left" line.
- An account may make 20 reports a day; then the answer is `RateLimitedError`. Refused reports do not count.
- The same `requestId` again is a success and makes no second report, even when the thing is gone by then or the limit is reached.
- Nobody but the staff learns of a report.

### Deciding Reports

Only `staff` read and decide reports: `report_case:decide` covers both, and `CurrentUser.decidesReports` says whether the caller may.

| Operation                    | GraphQL              |
| ---------------------------- | -------------------- |
| See what waits, urgent first | `waitingReportCases` |
| See everything of one case   | `reportCase`         |
| See what was decided         | `reportDecisions`    |
| Decide                       | `decideReport`       |

- For any other user the queries answer as for a case that does not exist, and `decideReport` is refused like one on such a case. A visitor gets `UNAUTHORIZED` for all of them.
- Staff see who reported, who is responsible and who wrote a message, also across a block and with a private profile. This holds for these answers only: elsewhere staff see what any other user sees.
- `ReportedFile.url` opens the reported picture or video for a short time, also after its owner deleted it.
- A decision covers the waiting reports up to `lastReportNumber`, the newest one the page showed. A report that came later keeps waiting.
- Everybody whose report is covered gets one `ReportDecidedNotification`. It says whether something was done, and neither about whom nor by whom.

---

## Game Invitations

An invitation is a place in the game without an answer, which keeps who asked (`GameAthlete.invitedBy`). It lets the person read and answer the game, whatever its visibility, for as long as they have the place. There is nothing to accept or decline: they answer the game ([Answers](#answers)), and after `OUT` they can still open it and change their mind. A league game takes no invitations, because the league fills its sides.

| Operation | Who Can Do It | GraphQL |
| --- | --- | --- |
| Invite | Game owner, editor or an admin of its group | `sendGameInvitations` |
| Take an invitation back | The same people | `withdrawGameInvitations` |
| See who was invited and has not answered | Owner, editors, members and admins of its group | `Game.answers.asked` |
| See who invited you | The invited person only | `invitedBy` of `Game.viewerAthlete` |

- **The game must still be open.** A game that is `COMPLETE` or `CANCELLED`, whose group is archived, or that belongs to a league refuses both calls with `RefusedError`.
- **Several people at once.** `sendGameInvitations` invites everyone it can. `notInvited` holds the ids of the others; why is never said. They do not exist, are in a block with the sender, have answered or play already, or are the owner, an editor or the sender. Whoever has a place without an answer already is a success, and nobody is notified twice.
- **Taking back** deletes the place, and with it the right to read a `PRIVATE` game. It takes everybody it is given or nobody: it is refused if one of them plays or waits, and for the `OUT` of a member of the game's group. A place that is not in the game already counts as taken back. The person is not notified.
- **Who hears of the answer.** The inviter is told when the person can't come, while they may still read the game. They are not told of a yes.

| Filter                  | Description                                                                                         |
| ----------------------- | --------------------------------------------------------------------------------------------------- |
| `notAnsweredByMe: true` | Games still ahead that wait for the viewer's answer: they were invited, or are in the game's group  |
| `myGames: true`         | Games the viewer runs or has a place in, without those where they said `OUT`, and the games of their groups they have not answered, for as long as `expectsMe` has them |
| `expectsMe: true`       | The viewer's next games: they play, wait for a place, or are asked; never one they only run. A game leaves a day after its start, a cancelled one at the end of its day |
| `resultWaitsForMe: true` | Games of the last 14 days, also those added in that time after they were played, whose next step is the viewer's: to send a league game's score, to confirm it as the other captain, to settle it as the league's admin after an objection, where no captain may confirm it or in a game that a captain added with `addPlayedLeagueGame`, to send it as the league's admin where nobody on either roster has an account, or to end a game they run. It is narrower than what `can` allows: a scorekeeper, and an admin while a player can still send or a captain can still confirm, get no line. `Game.viewerScoreStep` says which step it is, by the same rule and also for an older game |

---

## Invitations to a League, a Group or an Organization

Nobody with an account becomes a member without their own yes. They accept an invitation, or they join by a link.

| Operation                       | Who Can Do It                                | GraphQL                                 |
| ------------------------------- | -------------------------------------------- | --------------------------------------- |
| Invite people                   | Its administrators, while it is not archived | `inviteMembers`                         |
| Take an invitation back         | Its administrators                           | `revokeInvitation`                      |
| Accept or decline an invitation | The invitee only                             | `acceptInvitation`, `declineInvitation` |
| See the open invitations        | Its administrators                           | `openInvitations`                       |
| See one's own open invitations  | The invitee                                  | `myInvitations`                         |
| Share the link, or end it       | Administrators of a league or a group        | `shareInviteLink`, `revokeInviteLink`   |
| See where a link leads          | Anyone who has the link (incl. anonymous)    | `inviteLink(token)`                     |
| Join by a link                  | Any authenticated user who has the link      | `joinByLink`                            |

An administrator of an organization is one of each of its leagues too. An organization has no link, and whoever accepts an invitation to it is one of its administrators. Everybody else joins as a member. Who may share the link of a team is under [League Teams](#league-teams).

- **Not invited** — someone who does not exist, is in a block with the sender, or declined and was not a member since gets no invitation and is in `notInvited`, without a reason. Whoever is a member already or has an open invitation is a success, and nobody is notified twice.
- **A link** works for 30 days after it was last shared, for everybody but those who were removed and not let back in since. For them it is answered like a wrong, an ended or an expired one: `inviteLink` is null and `joinByLink` is refused. Before they join, a person sees only the name, the kind and the sport, and whether the names of members are public. The link of a team also shows the team's name, whether it still needs a captain, and which other team of the season the viewer is on.
- **Archiving** takes back every open invitation and ends the link.

---

## Names without an Account

A league or a group has members who were only typed in by name. Whoever it is takes the name over once they have an account. "Admin" is an admin of the group, or of the league or its organization. The rules are in `cerbos/policies/membership.yaml`.

| Operation | Who Can Do It | GraphQL |
| --------- | ------------- | ------- |
| Take a name ("That's me") | Every member with an account | `claimMember` |
| Give a name back that an account took | That account, an admin, and in a league the captain of a team the name was on | `releaseMember` |
| See the name that was typed, also after it was taken | Whoever sees the members, except in a block with the account that took it | `Member.typedName` |
| See which names a member took | Whoever may give them back | `Member.takenNames` |

- Nobody has to agree first. The captain of the name's team is told (`NameTakenNotification`), or the admins when it is on no team or its team has no captain, and can give the name back.
- Taking a name is refused when somebody else has it, or when the name and the account are both in a game that was played. The person is told this like any other refusal.
- The games played under the name are the account's from then on, and the name's again once it is given back. A private game that was taken out of the group and still has the name in it is among them: the account sees it as long as it has the name.
- Giving a name back does not undo what the account did meanwhile. It stays on the teams and in the coming games it came into by the name, until somebody takes it off. A game it took itself off stays without the name, and the name's numbers in it are gone. On a team of a season that is over, the name is back in its place, also after the account has left the league or was taken out of it, unless the account still has a place of its own on that team.
- Both are refused once the league or the group is archived. A season that is over does not stop them.

---

## Subscriptions

### Game Events

| Operation | Who Can Do It                    | GraphQL              |
| --------- | -------------------------------- | -------------------- |
| Subscribe | Anyone who can **read** the game | `gameEvents(gameId, token)` |

The `gameEvents` subscription performs a Cerbos READ check on the game at subscription time and again before every event about the game. This means:

- **PUBLIC and PROTECTED games:** Any user (including anonymous) can subscribe
- **LINK games:** Whoever sends the game's token can subscribe, too. It is compared again before every event, so the subscription ends when the link does
- **PRIVATE games, and LINK games without the token:** Only managers, people with a place in the game and members of its league or group can subscribe. Everybody else is refused with `FORBIDDEN`, as for a game that does not exist

Someone who may subscribe gets a `GameSubscriptionStartedEvent` with the game first; someone who may not gets the refusal and no event. The game is read for each subscriber before every event about it, with their roles of that moment. Someone who may no longer see it is ended with `FORBIDDEN`. Blocks do not decide today who may see a game, but the people in an event are shown by the subscriber's blocks of that moment. No check of whether someone may see a game is asked with their blocks, whether it is one game, a list, the activity feed, the games of a season or a league, or a live event: the game policy has no rule that reads them. All of these checks get their principal from `GamePermissionPrincipals`, so blocks added there would reach all of them. `Group.games` and a group's calendar feed ask only whether the viewer may see the group; the answer is the same, because the game policy lets every member of a group read all of its games. `followingActivityFeed` asks the game policy inside its query, as a reader who has the link of every logged game. That it also leaves games out because of a block is a rule of its query, not of the policy; `games(...)` shares the part about the owner. A `GameStatsChangedEvent` asks no permission, except of a subscriber who sent a token, for whom the game is read again: whoever may see the game may see its statistics, every row of them, with the persons shown as on the sides of the game. Losing a role in a group, a league or an organization changes no game, but the game is read again at once for that person alone: their subscription ends if they may no longer see it, and otherwise they are sent the game as it is for them now. The same happens for every subscriber of a league's games, signed in or not, when the visibility of the league changes.

### Chat Events

| Operation | Who Can Do It          | GraphQL      |
| --------- | ---------------------- | ------------ |
| Subscribe | Any authenticated user | `chatEvents` |

A subscriber first gets a `ChatEventsStartedEvent`, then the events of every chat room they are a member of when the event is sent. Nothing is kept for somebody who is not connected: what happened before the first event is not sent again. Someone who is removed or leaves also gets the `ChatRoomMemberRemovedEvent` that takes them out of the room. `ChatRoomReadEvent` goes only to the person who read the room, on all their devices.

The room, the message and the number of unread chats are read for each subscriber when the event reaches them. Membership of that moment allows both, inside the statement that reads them and without a policy check: for somebody who is no longer in the room, `chatRoom` and `chatMessage` are null and the subscription goes on. Events from blocked users in shared chat rooms are still delivered (no blocking filter on the subscription).

---

## Notifications

| Operation    | Who Can Do It                               | GraphQL                           |
| ------------ | ------------------------------------------- | --------------------------------- |
| Query        | Authenticated user (own notifications only) | `notifications(...)`              |
| Mark as read | Authenticated user (own notifications only) | `readNotifications`               |
| Subscribe    | Authenticated user (own events only)        | `notificationEvents` subscription |

Every event of `notificationEvents`, the first included, has the number of unread notifications. It counts what `notifications(...)` lists, so a block does not change it.

`readNotifications` marks everything of the caller up to the date it is given. One that arrived later stays unread. Marking again changes nothing and sends no event.

### Notification Types

| Type                                 | Trigger                                              |
| ------------------------------------ | ---------------------------------------------------- |
| `NewFollowerNotification`            | Someone started following you                        |
| `GameStartedNotification`            | A game you're participating in starts                |
| `GameInvitationReceivedNotification` | Someone invites you to a game                        |
| `FollowRequestReceivedNotification`  | Someone sends you a follow request (private profile) |
| `FollowRequestApprovedNotification`  | Someone approves your follow request                 |
| `ReportDecidedNotification`          | The staff decided something you reported             |
| `NameTakenNotification`              | Somebody took a name of your team, or of the league or group you run |

---

## Error Behavior

The backend uses two error channels:

1. **Result unions (domain errors):** Every mutation returns a union type (e.g., `CreateDirectMessageResult = CreateDirectMessageResponse | RefusedError`). Domain errors like "not found", "invalid state", or "blocked" are returned as typed error objects in the response `data`, not in the GraphQL `errors` array. Clients should use `... on Error { message }` as a catch-all or match specific error types.

2. **GraphQL errors array (infrastructure errors):** Authentication failures (`UNAUTHORIZED`) and authorization failures (`FORBIDDEN`) from Spring Security's `@PreAuthorize` checks are returned in the standard GraphQL `errors` array, with one exception: a mutation answers `RefusedError` in the result union when a signed-in caller may not do it. A caller who is not signed in still gets `UNAUTHORIZED` in the `errors` array. These indicate the user lacks the role or permission to call the mutation at all.

The frontend should:

1. **Proactively hide/disable** UI elements the user cannot interact with (using the rules in this document)
2. **Handle result union errors** by checking the `__typename` of mutation responses
3. **Handle GraphQL errors** for infrastructure-level auth failures (e.g., race conditions where permissions changed between page load and action)

Common error scenarios:

- Attempting to modify a game you don't run -> `RefusedError` via result union
- Attempting to delete a game as an editor -> `RefusedError` via result union
- Attempting to delete a league's game that is finalized or forfeited -> `RefusedError` via result union
- Attempting to change the statistics of a finalized game as a participant -> `RefusedError` via result union
- Attempting to finalize a game that is not `COMPLETE`, or is finalized already -> `RefusedError` via result union
- Attempting to unfinalize a game that is not finalized -> `RefusedError` via result union
- Attempting to invite a user to a completed game -> `RefusedError` via result union
- Attempting to invite an already-invited user -> success, and nobody is notified again
- Attempting to invite an already-participating or blocked user -> success with the user's id in `notInvited`
- Attempting to take back the invitation of somebody who is in or waits -> `RefusedError` via result union
- Attempting to create a DM with a blocked user -> `RefusedError` via result union
- Attempting to follow a blocked user -> `RefusedError` via result union
- Attempting to remove a chat admin as another admin -> `RefusedError` via result union
- Chat owner attempting to leave without transferring ownership -> `RefusedError` via result union
- Attempting to block yourself -> `RefusedError` via result union

---

## Quick Reference Matrix

### Game Operations

An admin of the game's league or group may do what an editor may do here, and may also delete the game; an admin of its group also has the two rows about editors and ownership. In a group's game a participant who is a member of the group has "Start/End game" too, and makes the teams. A scorekeeper of the league has "Start/End game" here and "Save statistics" below. The columns "Owner" and "Editor" hold where they run the game ([Who runs a game](#who-runs-a-game)): in a league's game only their rows for viewing hold, and "Delete game" for whoever added it while its result never counted. The two self-join rows hold from the start of the game on, the two answer rows before it. In a league game the two self-join rows hold only for the admins, and the two answer rows only for participants. The invitation rows do not hold for a league's admins.

| Action                                  | Anonymous | Authenticated | Owner | Editor | Participant | Invited, or can't come |
| --------------------------------------- | --------- | ------------- | ----- | ------ | ----------- | ---------------------- |
| View game (PUBLIC/PROTECTED)            | Yes       | Yes           | Yes   | Yes    | Yes         | Yes                    |
| View game (LINK, with the link)         | Yes       | Yes           | Yes   | Yes    | Yes         | Yes                    |
| View game (LINK without it, PRIVATE)    |           |               | Yes   | Yes    | Yes         | Yes                    |
| View game (finalized)                   | Yes       | Yes           | Yes   | Yes    | Yes         | Yes                    |
| Create game                             |           | Yes           |       |        |             |                        |
| Update game                             |           |               | Yes   | Yes    |             |                        |
| Choose who sees it (outside a group)    |           |               | Yes   | Yes    |             |                        |
| Move into a group they are in           |           |               | Yes   |        |             |                        |
| Start/End game                          |           |               | Yes   | Yes    |             |                        |
| Delete game                             |           |               | Yes   |        |             |                        |
| Add/Remove editor                       |           |               | Yes   |        |             |                        |
| Transfer ownership                      |           |               | Yes   |        |             |                        |
| Add other people                        |           |               | Yes   | Yes    |             |                        |
| Self-join (PUBLIC, or LINK with the link) |         | Yes           | Yes   | Yes    |             | Yes                    |
| Self-join (PROTECTED, LINK without it, PRIVATE) |   |               | Yes   | Yes    |             | Yes                    |
| Answer (PUBLIC, or LINK with the link)  |           | Yes           | Yes   | Yes    | Yes         | Yes                    |
| Answer (PROTECTED, LINK without it, PRIVATE) |      |               | Yes   | Yes    | Yes         | Yes                    |
| Bring a guest (not in a league game)    |           |               | Yes   | Yes    | Yes         |                        |
| Self-remove from game                   |           |               |       |        | Yes         |                        |
| Finalize results (requires COMPLETE)    |           |               | Yes   | Yes    |             |                        |
| Unfinalize results (once finalized)     |           |               | Yes   | Yes    |             |                        |
| Invite, or take an invitation back      |           |               | Yes   | Yes    |             |                        |

### Game Media Operations

| Action               | Anonymous | Authenticated | Owner | Editor | Participant | Media Creator |
| -------------------- | --------- | ------------- | ----- | ------ | ----------- | ------------- |
| View media           | Yes       | Yes           | Yes   | Yes    | Yes         | Yes           |
| Resolve URL          |           |               | Yes   | Yes    | Yes         |               |
| Add link             |           |               | Yes   | Yes    | Yes         |               |
| Upload media         |           |               | Yes   | Yes    | Yes         |               |
| Delete media         |           |               | Yes   | Yes    |             | Yes (own)     |

### Statistics and Scores Operations (All Sports)

| Action                  | Owner or Editor | Participant (OPEN) | Participant (SELF_REPORT) | Participant (MANAGER_ONLY) | Participant (finalized) |
| ----------------------- | --------------- | ------------------ | ------------------------- | -------------------------- | ----------------------- |
| Save the score          | Yes             | No                 | No                        | No                         | No                      |
| Save statistics         | Yes             | Yes                | Own only                  | No                         | No                      |
| Add/remove others       | Yes             | No                 | No                        | No                         | No                      |

In a group everybody who plays in the game may save its score too, until it is finalized ([Scores](#scores)). Saving statistics also depends on the game's status, and in a league its scorekeepers and the teams' captains save some too: see [Sport-Specific Statistics](#sport-specific-statistics).

### Chat Operations

| Action                  | Owner               | Admin              | Member | Non-member |
| ----------------------- | ------------------- | ------------------ | ------ | ---------- |
| Read messages           | Yes                 | Yes                | Yes    |            |
| Send message            | Yes                 | Yes                | Yes    |            |
| Edit own message        | Yes                 | Yes                | Yes    |            |
| Delete own message      | Yes                 | Yes                | Yes    |            |
| Delete others' messages | Yes, except in a DM | Yes                |        |            |
| Rename group            | Yes                 | Yes                |        |            |
| Add member              | Yes                 | Yes                |        |            |
| Remove member           | Yes                 | Yes (members only) |        |            |
| Promote/Demote          | Yes                 |                    |        |            |
| Transfer ownership      | Yes                 |                    |        |            |
| Leave                   | Must transfer first | Yes                | Yes    |            |
