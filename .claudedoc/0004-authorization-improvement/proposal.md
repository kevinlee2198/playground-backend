# Authorization Rules -- Product Requirements

## Overview

Playground is a sports app that lets users organize pickup games with friends, track scores and stats, livestream games, and chat. This document defines who can do what across every feature of the app. The goal is to make permissions feel intuitive -- the way a user would naturally expect things to work -- while preventing abuse and accidental data corruption.

The guiding analogy: **creating a game is like creating a Facebook Event.** The organizer sets it up, manages who plays, and runs the show. Other people participate, but they do not get to rearrange the furniture.

---

## 1. Player Profiles

A player profile is like a Strava athlete profile. It contains your name, bio, height, weight, and age. Every user can have at most one player profile.

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| View a player profile | Anyone, even if not logged in | Profiles are public, like Strava athletes |
| Create a player profile | Any logged-in user, for themselves only | You create your own profile; you cannot create one for someone else |
| Edit a player profile | The profile owner only | Only you can change your own bio, height, weight, etc. |
| Delete a player profile | The profile owner only | Only you can remove your own profile |

### Scenarios

- **Charlie tries to edit someone else's player profile.** He opens Bob's profile and tries to change Bob's height. The app rejects the request. Only Bob can edit Bob's profile.
- **Diana has not signed up yet but browses the app.** She can see player profiles without logging in.
- **Eve tries to create a second player profile.** The app tells her she already has one. One profile per user.

### Edge cases

- If a player profile is deleted, what happens to the user's history of games they played in? Their participation records should remain (showing a deleted or anonymous player), but they cannot be added to new games without a profile.
- A user who has never created a player profile can still use the app (chat, view games, etc.) -- they just cannot be added as a participant in a game.

---

## 2. Games

Creating a game is like creating a Facebook Event or scheduling a pickup game in a group chat. The person who creates the game is the **organizer**. Games default to **public** -- any logged-in user with a player profile can join. The organizer can optionally make a game **private** (invite-only), in which case only the organizer can add players. Games are discovered via shared links (like a Google Doc with "anyone with the link" access), not a public browse feature.

**Important distinction:** The organizer is not necessarily a participant. A user can organize a game without playing in it (e.g., a coach, a scorekeeper, a friend who set it up). Being the organizer and being a participant are independent concepts. A user does not need a player profile to create a game -- they only need one to play in it.

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| View a game | Anyone, even if not logged in | Both public and private games are viewable by anyone with the link. "Private" controls who can join, not who can see. Think: a pickup game at a public park -- anyone can watch, but you can't play unless invited. |
| Create a game | Any logged-in user (player profile not required) | Anyone can organize a pickup game, even if they are not playing themselves |
| Edit game details (date, location, sport settings, visibility) | The game organizer only | Only the person who set up the game should change when/where it is |
| Delete/cancel a game | The game organizer only | Only the organizer can cancel the whole event |
| Start a game (move to "in progress") | The game organizer only | The organizer decides when the game officially begins |
| End a game (move to "complete") | The game organizer only | The organizer decides when the game is over |
| Finalize game results (lock scores and stats) | The game organizer only | Prevents further edits to scores and statistics. See Section 5. |

### Scenarios

- **Alice creates a public basketball game.** She picks 5v5 basketball, sets the date and location, and creates two teams. She is the organizer. Anyone with a player profile can join.
- **Bob sees the game and joins Team Red on his own.** This is allowed because the game is public.
- **Alice creates a private basketball game.** Only Alice can add players. Bob cannot join on his own.
- **Bob (a participant) tries to change the game's start time.** The app rejects this. Only Alice, the organizer, can change game details.
- **Charlie (not involved in the game at all) tries to delete Alice's game.** The app rejects this.
- **Alice starts the game.** The game status moves from "scheduled" to "in progress." Only she can do this.

### Edge cases

- What happens if the organizer's account is deleted? The game becomes orphaned. For now, there is no co-organizer or ownership transfer. This is a known gap.
- Can a game be edited after it is completed? The organizer should still be able to edit details like location or metadata for record-keeping purposes, but the status cannot be changed back.
- The game's visibility setting (public/private) is itself editable only by the organizer.
- If the organizer switches a game from public to private, existing participants are grandfathered in. They stay on their teams. However, if they leave, they cannot rejoin on their own (only the organizer can re-add them since the game is now private).
- A user can be in multiple games simultaneously. The constraint "one team per game" applies within a single game, not across games.

---

## 3. Game Participation (Teams and Individual Players)

This is the most nuanced area. In team sports (5v5 basketball, football, doubles tennis), the organizer creates teams and assigns players. In individual formats (singles tennis, 3v3 basketball), players are added directly.

Roster changes (adding/removing players) are allowed at any game status -- SCHEDULED, IN_PROGRESS, or COMPLETE. This supports latecomers joining mid-game and retroactive corrections (e.g., the organizer forgot to add someone).

### 3a. Managing teams (creating teams, naming them, disbanding them)

| Action | Who can do it | Why |
|---|---|---|
| Create a team in a game | The game organizer only | The organizer structures the game -- how many teams, what they are called |
| Rename a team / edit team details | The game organizer only | Same reasoning: the organizer manages the game's structure |
| Delete/disband a team | The game organizer only | Only the organizer can remove an entire team from the game |

### 3b. Managing team rosters (adding/removing players from teams)

| Action | Who can do it | Why |
|---|---|---|
| Add a player to a team (public game) | The game organizer, OR the player themselves (joining) | In a public game, anyone with a player profile can join a team |
| Add a player to a team (private game) | The game organizer only | In a private game, the organizer controls the roster |
| Remove a player from a team | The game organizer, OR the player themselves (leaving) | The organizer can bench someone; a player can also choose to leave |

### 3c. Managing individual participants

| Action | Who can do it | Why |
|---|---|---|
| Add an individual player to a game (public) | The game organizer, OR the player themselves (joining) | In a public game, anyone with a player profile can join |
| Add an individual player to a game (private) | The game organizer only | In a private game, the organizer controls the roster |
| Remove an individual player from a game | The game organizer, OR the player themselves (leaving) | Same as team roster: organizer can remove; player can leave |

### Scenarios

- **Alice (organizer) creates a public basketball game with two teams: "Red" and "Blue."**
- **Bob sees the game and joins Team Red on his own.** This is allowed because the game is public. He picks the team he wants to play on.
- **Charlie also joins Team Red.** Public games let players choose their own team.
- **Alice (organizer) creates a private basketball game.** She manually adds Bob, Charlie, Diana, Eve, and Frank to Team Red, and Grace, Henry, Ivy, Jack, and Kate to Team Blue.
- **Bob wants to leave a game he was added to.** He removes himself from Team Red. This is allowed -- a player can always leave.
- **Henry tries to add himself to the private game.** The app rejects this. Only the organizer can add players to a private game.
- **Henry tries to remove Bob from Team Red.** The app rejects this. Only the organizer or Bob himself can remove Bob.
- **Alice (organizer) moves Frank from Team Red to Team Blue.** She removes Frank from Red and adds him to Blue. This is allowed because she is the organizer.

### Edge cases

- Can a player be on multiple teams in the same game? No -- a player should only be on one team per game.
- What if the organizer removes themselves from the game? They are still the organizer (they created the game), they just are not playing. Being the organizer is not the same as being a participant.
- Bulk operations (adding/removing multiple players at once) should succeed entirely or fail entirely. If the organizer tries to add 5 players and one of them is invalid, none of them should be added.
- Can a player be added to a game if they do not have a player profile? No -- they need a player profile first.

### Updating participant scores/metadata

"Participant scores" are the simple top-level results attached to a team or individual -- for example, "Team Red: 52, Team Blue: 48." These are different from detailed statistics/box scores (Section 5), which track per-player breakdowns like points, rebounds, and assists. Think of participant scores as the scoreboard and statistics as the box score in the newspaper.

The same authorization rules apply to both, but they are updated through different operations.

| Action | Who can do it | Why |
|---|---|---|
| Update a team's score | The game organizer, OR any participant in that game | In pickup basketball, anyone playing usually updates the score on the board |
| Update an individual's score | The game organizer, OR any participant in that game | Same reasoning |

The game must be in "in progress" or "complete" status to update scores. If the organizer has finalized game results, only the organizer can make further changes (see Section 5).

---

## 4. Livestreams

Livestreaming a game is like going live on Twitch or YouTube from a game. Multiple people can stream the same game from different angles (one person on each baseline, for example).

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| View livestreams for a game | Anyone, even if not logged in | Livestreams are public, like Twitch |
| Start a livestream on a game | Any participant in the game, OR the game organizer | Participants and the organizer can stream the game. This covers both "player streaming their own game" and "organizer/coach filming from the sideline." Random strangers cannot attach streams to games they have nothing to do with. |
| Update a livestream (title, description) | The person who started it | Only the streamer can edit their own stream details |
| End a specific livestream | The person who started it, OR the game organizer | You can end your own stream. The organizer can end any stream in their game (e.g., to shut down something inappropriate). Since multiple people can stream the same game, ending a stream targets a specific livestream, not all streams on the game. |

### Scenarios

- **Frank is playing in Alice's basketball game and wants to stream it.** He starts a livestream linked to his YouTube account. This is allowed because he is a participant.
- **Alice (organizer, not playing) wants to film the game from the sideline.** She starts a livestream. This is allowed because she is the organizer, even though she is not a participant.
- **Grace is not in the game and not the organizer. She wants to stream it.** The app rejects this. She is neither a participant nor the organizer.
- **Alice (organizer) notices Frank's stream has a bad title.** She cannot edit his stream, but she can end it if needed.

### Edge cases

- A user can only have one active livestream per game. If they try to start a second one while the first is still live, the app should reject it.
- What happens to livestreams when a game ends? They should be automatically ended, or at least their status should reflect that the game is over.
- If a participant is removed from the game while their livestream is active, the livestream should be ended.

---

## 5. Statistics (Box Scores)

Statistics are detailed per-player breakdowns entered manually during or after a game -- like an ESPN box score. For basketball, this means points, rebounds, assists, steals, blocks, etc. per player. This is different from the simple team/individual scores in Section 3 (the "scoreboard"). Think of it this way: the scoreboard says "Team Red 52, Team Blue 48." The box score says "Bob: 18 points, 7 rebounds, 3 assists."

The stat-entry mode and result finalization are **game-level settings** configured by the organizer alongside other game details (date, location, sport type). All sport-specific statistics (basketball box scores, tennis match stats, etc.) follow the same authorization rules.

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| View statistics for a game | Anyone, even if not logged in | Stats are public, like ESPN box scores |
| Enter or update statistics (open mode, default) | The game organizer, OR any participant in the game | In a pickup game, one person usually keeps score for everyone. It would be impractical to require each player to enter only their own stats. |
| Enter or update statistics (self-report mode) | The game organizer, OR the individual player for their own stats only | The organizer can enable "self-report only" mode, where each player can only enter their own stats. The organizer can still enter stats for anyone. |
| Enter or update statistics (after finalization) | The game organizer only | Once the organizer finalizes game results, only they can make further changes. This prevents a disgruntled player from changing the score weeks later. |
| Delete statistics | The game organizer only | Deleting stats is a destructive action. Only the organizer should be able to wipe the record. Deletion targets specific player box scores, not all stats at once. |

**Stat-entry modes** (game-level setting, organizer-configurable):
- **Open mode (default):** Any participant can enter stats for any player in the game. This matches how pickup games work in real life -- one person usually keeps the scorebook.
- **Self-report mode:** Each player can only enter their own stats. The organizer can still enter stats for anyone. Useful for more formal games where individual accuracy matters.

**Result finalization** (game-level action, organizer only):
The organizer can "finalize" game results. After finalization, only the organizer can modify scores (Section 3) and statistics. This is a soft lock -- the organizer can still make corrections, but participants can no longer edit. Finalization can be reversed by the organizer.

### Scenarios

- **After the basketball game, Bob (a participant) enters the box score for everyone.** He inputs points, rebounds, and assists for all 10 players. This is allowed because the game uses open mode (default).
- **Alice (organizer) enables self-report mode for her tennis match.** Each player can only enter their own serve stats. Alice can still update anyone's stats as the organizer.
- **Charlie (not in the game) tries to enter stats.** The app rejects this.
- **Alice (organizer) notices Bob entered incorrect stats.** She can update them because she is the organizer.
- **Bob tries to delete all the stats.** The app rejects this. Only the organizer can delete stats.
- **Alice finalizes the game results.** Bob tries to update the box score the next day but the app rejects it. Only Alice can make changes now. Alice can still correct a typo herself.
- **Alice un-finalizes the results** because she realizes everyone needs to double-check their stats. Participants can edit again.

### Edge cases

- Stats can only be entered when the game is "in progress" or "complete." You cannot enter stats for a scheduled game that has not started.
- If a player is removed from the game, their existing stats should remain as a historical record.
- The stat-entry mode (open vs self-report) and finalization status can only be changed by the organizer.

---

## 6. Chat

Chat works like Discord or Slack. There are two types of conversations: Direct Messages (1-on-1) and Group Chats.

### 6a. Direct Messages

A direct message is a private 1-on-1 conversation between two users.

| Action | Who can do it | Why |
|---|---|---|
| Start a DM with someone | Any logged-in user (if not blocked by the other person) | Like texting someone. You can message anyone unless they have blocked you. Friendship is not required -- this helps people coordinate pickup games with people they haven't friended yet. |
| Read messages | Either participant in the DM | Only the two people in the conversation can see it |
| Send a message | Either participant in the DM | Both people can send messages |
| Edit your own message | The person who sent it | Like iMessage or Discord -- you can fix a typo in your own message |
| Delete your own message | The person who sent it | You can unsend your own message |

DMs cannot have members added or removed. They are always exactly two people. Both participants have the MEMBER role internally -- role management operations (promote, demote, transfer) are not applicable to DMs.

### 6b. Group Chats

Group chats have a role hierarchy: **Owner > Admin > Member**.

**Chat room actions:**

| Action | Who can do it | Why |
|---|---|---|
| Create a group chat | Any logged-in user | Anyone can start a group conversation |
| View the chat room and its messages | Any member of the chat room | Non-members cannot see the conversation |
| Rename the group chat | Owner or Admin | Admins and above can manage room settings |
| Delete the group chat | Owner only | Only the creator/owner can delete the entire room |

**Member management:**

| Action | Who can do it | Why |
|---|---|---|
| Add a member | Owner or Admin | Admins can invite new people |
| Remove a member (kick) | Owner or Admin (but Admins can only kick Members, not other Admins or the Owner) | Prevents admin wars. Only the Owner can remove Admins. |
| Leave the chat | Any member, except the Owner (see ownership transfer) | Anyone can leave voluntarily. The Owner must transfer ownership first. |
| Promote a member to Admin | Owner only | Only the owner controls who has admin power |
| Demote an Admin to Member | Owner only | Only the owner controls the role hierarchy |
| Transfer ownership | Owner only | The Owner can hand off ownership to any other member. The previous Owner becomes a Member. This must happen before the Owner can leave. |

**Message actions in group chat:**

| Action | Who can do it | Why |
|---|---|---|
| Send a message | Any member | All members can participate |
| Edit a message | The person who sent it only | Only the author can change their words |
| Delete a message | The person who sent it, OR an Owner/Admin | Authors can delete their own messages; Owners/Admins can moderate (delete inappropriate content) |

### Scenarios

- **Alice creates a group chat called "Saturday Hoops" with Bob, Charlie, and Diana.** Alice is the Owner. Bob, Charlie, and Diana are Members.
- **Alice promotes Bob to Admin.** Now Bob can add/remove members and delete inappropriate messages.
- **Charlie sends an offensive message.** Bob (Admin) deletes it. This is allowed because Admins can moderate.
- **Diana decides to leave the group.** She removes herself. This is always allowed.
- **Bob (Admin) tries to remove Alice (Owner) from the group.** The app rejects this. Admins cannot remove the Owner.
- **Charlie (Member) tries to add his friend Eve to the chat.** The app rejects this. Only Owners and Admins can add members.
- **Alice (Owner) tries to edit Bob's message.** The app rejects this. Even Owners cannot edit someone else's words -- only delete them.

### Edge cases

- **Owner leaving:** The Owner cannot leave a group chat without first transferring ownership to another member (or deleting the chat entirely). This prevents orphaned chats with no one who has full control.
- **Admin-on-Admin:** Admins cannot remove other Admins. Only the Owner can remove Admins. This prevents admin wars. However, Admins **can** delete other Admins' messages -- message moderation works at the Admin+ level regardless of the target's role.
- **Blocked users in shared group chats:** If User A blocks User B, both can still see each other's messages in shared group chats. B can still reply to A's messages. Blocking affects DMs and friend requests, not group chat interactions. However, if A leaves the group and B (as admin) tries to re-add A, the block does not prevent this -- blocking controls who can initiate contact, and being added to a group chat by an admin is not "initiating contact."
- **Messages when a member leaves or is removed:** Their messages remain in the chat history. A system message ("Alice left the group" or "Alice was removed") is posted automatically.
- **DMs with deleted accounts:** If a user's account is deleted, the DM conversation persists for the other user. The deleted user's messages remain visible but their profile shows as deleted/unavailable.

---

## 7. Friendships

Friendships work like most social apps. You send a request, the other person accepts or declines.

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| Send a friend request | Any logged-in user | You can send a request to anyone (unless blocked) |
| Accept a friend request | The person who received it | Only you can accept a request sent to you |
| Decline a friend request | The person who received it | Only you can decline a request sent to you |
| Cancel a friend request you sent | The person who sent it | You can take back a pending request before it is answered |
| Unfriend someone | Either person in the friendship | Either party can end the friendship |
| Block someone | Any logged-in user | You can block anyone to prevent contact |
| Unblock someone | The person who blocked them | You can reverse a block you initiated. The other person is not notified. |

### Scenarios

- **Alice sends Bob a friend request.** Bob sees the request and can accept or decline.
- **Charlie tries to accept a friend request sent to Bob.** The app rejects this. Only Bob can accept requests sent to Bob.
- **Alice tries to friend herself.** The app rejects this. You cannot friend yourself.
- **Alice and Bob are already friends. Alice sends another friend request.** The app rejects this. They are already friends.
- **Eve blocks Frank. Frank tries to send Eve a friend request.** The app rejects this. Blocked users cannot send requests.

### Edge cases

- If User A sends a request to User B, and User B simultaneously sends a request to User A, the system should treat this as a mutual match and automatically accept the friendship.
- What is the behavior after someone declines a friend request? Can the sender send another request? **Yes** -- declining is not permanent. The sender can try again later.
- Blocking should be one-way: if A blocks B, then A should not see content from B and B cannot contact A, but B does not necessarily know they are blocked (requests just silently fail or the user appears unavailable).

---

## 8. Notifications

Notifications are personal alerts about things that happened. Examples: "Bob accepted your friend request," "Your basketball game just started."

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| View your notifications | The recipient only | Notifications are private to each user |
| Mark notifications as read | The recipient only | Only you manage your own notification state |
| Receive real-time notifications | The recipient only | Live updates go only to the intended user |

### Notes

Notifications are inherently scoped to a single user. There is no cross-user access concern. The system generates them, and only the recipient can see or interact with them.

---

## 9. File Uploads and Media

Users can upload images and files. These are attached to specific things: a profile picture, a game's photo gallery, or a chat message.

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| Upload a profile picture | The user, for their own profile | You upload your own profile picture |
| Upload media to a game | Any participant in the game, OR the game organizer | Players and the organizer can share photos/videos from the game. The organizer can upload even if they are not a participant (e.g., filming from the sideline). |
| Upload media to a chat room | Any member of the chat room | Chat members can share files |
| View/download a resource | Anyone who can see the parent entity | If you can see the game, you can see its photos. If you are in the chat, you can see shared files. |
| Delete a resource | The person who uploaded it, OR the owner/admin of the entity it is attached to | You can delete your own uploads; the game organizer can clean up their game's gallery; the chat Owner or Admin can remove shared files |

### Scenarios

- **Alice uploads a photo to the basketball game she organized.** Any viewer of the game can see it.
- **Bob (a participant) uploads a video of a highlight.** Anyone can see it since the game is public.
- **Charlie (not in the game) tries to upload a photo to Alice's game.** The app rejects this. Only participants can add media to a game.
- **Alice (organizer) wants to remove an inappropriate photo Bob uploaded.** She can delete it because she is the game organizer.
- **Diana uploads a photo to a group chat.** All chat members can see it.
- **Diana deletes her own photo from the chat.** This is allowed.

### Edge cases

- When a resource is deleted, what happens to the message or entity it was attached to? For chat messages, the message should show a "media deleted" placeholder. For game galleries, the resource simply disappears from the list.
- File size and type limits should be enforced (e.g., max 50MB, images and videos only for game media).

---

## 10. Activity Feed

The activity feed shows games that the current user and their friends are participating in. It is like a Strava feed showing your friends' activities.

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| View your activity feed | Any logged-in user | The feed is personalized -- you see your own games and your friends' games |

### Notes

The feed only shows games that involve the user or their accepted friends. There is no "public feed" of all games on the platform (for now). This means the feed is inherently scoped by the user's friend graph.

---

## 11. User Profiles

User profiles contain basic identity information: username, first name, last name, display name, and profile picture.

### Actions and permissions

| Action | Who can do it | Why |
|---|---|---|
| View a user's public profile | Anyone, even if not logged in | Profiles are public (username, display name, profile picture) |
| View your own private profile (includes email) | The logged-in user only | Email is private information |
| Search for users | Any logged-in user | You need to find people to friend or invite to games |

### Edge cases

- Blocked users: If A blocks B, should B still be able to view A's public profile? **Yes** -- blocking prevents contact, not visibility. Profiles are public.
- A user's public profile does not expose their email. Only the `me` query returns email, and that is always scoped to the authenticated user.

---

## Summary of Role Hierarchy

This table summarizes who has authority over what, ordered from most to least power. Note that the organizer role is independent of the participant role -- a user can be an organizer without being a participant, and vice versa. The organizer has all participant permissions and more.

| Context | Roles (highest to lowest) | What each role can do |
|---|---|---|
| **Game** | Organizer (creator) > Participant > Viewer | Organizer manages everything (structure, roster, lifecycle, finalization); participants can update scores/stats (unless finalized), start livestreams, upload media, and leave; viewers can see all public data |
| **Group Chat** | Owner > Admin > Member | Owner has full control including deletion, role management, and ownership transfer; Admins can add/remove Members (not other Admins), rename chat, and moderate messages; Members can send messages and leave |
| **DM Chat** | Both participants are equal (MEMBER role) | Both can read, send, edit their own, delete their own. No role management. |
| **Player Profile** | Owner > Everyone else | Owner has full control; everyone else can only view |
| **Resources** | Uploader + Entity owner/admin > Viewers | Uploader and parent entity owner/admin can delete; viewers can download |

---

## Cross-Cutting Concerns

### Authentication requirements

- All mutations require the user to be logged in.
- Most queries require the user to be logged in, with the following exceptions: viewing games, player profiles, livestreams, and statistics are available to anonymous users.
- Real-time subscriptions (chat events, notifications) always require authentication.

### Blocked users

Blocking affects the following interactions:
- A blocked user cannot send you a friend request
- A blocked user cannot start a DM with you
- A blocked user can still see your public profile, games you are in, and group chats you share (blocking is about preventing contact, not hiding your existence)
- In shared group chats, both users can still see each other's messages and reply to them
- Blocking can be reversed by the person who initiated the block (unblock)

### Error behavior for unauthorized actions

When a user attempts an action they are not authorized for, the app should return a clear, specific error. It should not silently succeed, silently skip, or pretend the resource does not exist. For example:
- "You do not have permission to edit this game. Only the game organizer can edit game details."
- "You do not have permission to remove this player. Only the game organizer or the player themselves can do this."

For batch operations (e.g., adding multiple players at once), if any single item fails authorization, the entire batch should fail. No partial successes on mutations.

### Self-service principle

Users should always be able to:
- Leave a game they are in (remove themselves)
- Leave a group chat they are in (remove themselves)
- Edit or delete their own messages
- Edit or delete their own player profile
- Delete their own file uploads

The system should never trap a user in a game or chat they want to leave.

---

## Resolved Decisions

These questions were raised during design and have been decided:

1. **Open games vs. invite-only games.** Games default to **public** -- any logged-in user with a player profile can join whatever team they want. The organizer can optionally make a game **private** (invite-only), restricting roster management to the organizer only.

2. **Co-organizer role for games.** **Not for now.** One organizer per game. Can revisit later if needed.

3. **Spectator streaming.** **Participants + organizer** can start livestreams. The organizer can stream even if they are not a participant (e.g., coaching or filming from the sideline). Random users with no involvement cannot attach streams.

4. **Ownership transfer.** **Chat rooms only.** The Owner can transfer ownership to any member before leaving. Game ownership transfer is deferred -- orphaned games are a known gap.

5. **Admin-to-Admin interactions in chat.** **Admins cannot remove other Admins** (Slack-style). Only the Owner can manage Admins. This prevents admin wars.

6. **Statistics self-reporting granularity.** **Organizer-configurable.** Two modes: "open" (default, any participant can enter stats for anyone) and "self-report only" (each player can only enter their own stats; organizer can still enter for anyone).

7. **DMs and friendship.** **Friendship is not required to start a DM.** Any logged-in user can message anyone (unless blocked). This helps with coordinating pickup games with people you haven't friended yet.

8. **Game media uploads.** **Participants + organizer** can upload. The organizer can upload even if not playing.

9. **Game discovery.** Games are shared via link only (like a Google Doc with "anyone with the link" access). There is no public browse/explore feature. The activity feed shows only games involving the user or their friends.

10. **Private game visibility.** "Private" means invite-only roster, not hidden. Both public and private games are viewable by anyone with the link -- including their stats, livestreams, and media. "Private" only controls who can join.

11. **Roster changes and game status.** Roster changes are allowed at any game status (SCHEDULED, IN_PROGRESS, COMPLETE). This supports latecomers and retroactive corrections.

12. **Public-to-private switch.** Existing participants are grandfathered in. They stay but cannot rejoin if they leave.

13. **Score locking.** The organizer can "finalize" game results, which prevents participants from editing scores and stats. The organizer can still make corrections. Finalization is reversible.

14. **Game bans.** Deferred. If a griefer keeps rejoining a public game, the organizer can switch to private as a workaround.
