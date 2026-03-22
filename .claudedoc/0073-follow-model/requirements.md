# Follow Model Requirements

**Status**: Draft
**Replaces**: Facebook-style mutual friendship model
**Reference model**: Instagram / Strava follow system

## Context

The current app uses a mutual friendship model (send request, accept/decline, become friends). This doesn't fit the planned hub/influencer use case where organizers host large public games. An organizer with 10,000 people interested in their games doesn't want 10,000 friend requests -- they want followers who can see their games, and a small circle of people they follow back for DMs and closer social features.

## Core Concept

Replace the bilateral friendship model with a unidirectional **follow** model:

- **Follow** is a one-way action. No approval required. You follow someone; they get a notification.
- **Mutual follow** is when both users follow each other. This is implicit (the app detects it), not an explicit state the user creates.
- **Block** remains unchanged. Blocking a user prevents them from following you, seeing your profile, or interacting with you.

---

## FR-1: Follow / Unfollow

### FR-1.1: Follow action

When viewing another user's profile, an authenticated user sees a **"Follow"** button if they are not currently following that person.

- Tapping "Follow" immediately creates the follow relationship. No confirmation needed.
- The button changes to **"Following"** (filled/primary style) to reflect the new state.
- The target user receives a notification (see FR-5).

### FR-1.2: Unfollow action

When viewing a profile the user already follows, the button shows **"Following"**.

- On hover (desktop), the button text changes to **"Unfollow"** with a destructive/red style to signal the action.
- Tapping "Unfollow" removes the follow relationship.
- If the unfollow breaks a mutual follow (i.e., the other user follows back), show an undo toast: **"Unfollowed {name}. You can no longer message each other. Undo"**. The toast persists for 5 seconds. Tapping "Undo" re-follows immediately.
- If the unfollow does not break a mutual follow (one-way follow), unfollow silently with no toast.
- The button reverts to **"Follow"**.
- No notification is sent to the unfollowed user.

### FR-1.3: Profile of someone who follows you

If the profile owner follows the current user (but the current user does not follow back), the profile should show a subtle **"Follows you"** badge near the follow button. This helps the user understand the relationship is one-way and encourages a follow-back.

### FR-1.4: Remove follower

A user can remove someone from their followers list without blocking them. This is accessible from the **Followers list** (FR-2.2) via a three-dot menu or swipe action on each entry.

- Removing a follower silently deletes the follow relationship. No notification is sent.
- The removed user can re-follow unless blocked.
- This is a softer alternative to blocking for unwanted followers.

---

## FR-2: Profile — Follower & Following Counts

### FR-2.1: Counts display

Every user profile displays two counts:

- **Followers** — number of users who follow this person
- **Following** — number of users this person follows

These appear near the top of the profile (alongside existing stats like display name, bio, profile picture).

### FR-2.2: Tappable lists

Tapping **Followers** opens a list of users who follow this person. Tapping **Following** opens a list of users this person follows.

- Each list entry shows: avatar, display name, and a Follow/Following button so the viewer can follow/unfollow directly from the list.
- Lists should support scrolling with pagination (load more on scroll).
- The viewer's own follow state is reflected on each entry (e.g., if you already follow someone in the list, the button says "Following").
- Blocked users are never returned in either list (enforced server-side).

### FR-2.3: Own profile

On the user's own profile, both counts are visible and tappable. The follower list lets you see who follows you. The following list lets you manage who you follow.

---

## FR-3: Direct Messaging Gate

### FR-3.1: Mutual follow required

Direct messaging is gated behind **mutual follows**. Both users must follow each other to start or continue a DM conversation.

- If the viewer follows the profile owner but the profile owner does not follow back, the message button is disabled with a tooltip: **"This person needs to follow you before you can message them"**.
- If neither follows the other, the message button is disabled with a tooltip: **"Follow each other to send messages"**.
- When mutual follow exists, the message button is fully enabled.

### FR-3.2: Chat creation dialog

The "new conversation" dialog in chat currently shows a list of friends. This changes to show **mutual follows** — users where both parties follow each other.

- The list should also include a **user search** field that searches all users (not just mutual follows). If the viewer selects a user they don't mutually follow, show an inline message explaining why they can't message that person yet.
- Group chat creation still requires all selected members to be mutual follows of the creator.

### FR-3.3: Existing conversations when mutual follow is lost

When one user unfollows the other (breaking a mutual follow), existing DM conversations are handled as follows:

- The DM room **remains visible** in the chat room list for both users.
- The conversation history is **still readable** (scroll through old messages).
- The message input is **disabled**, replaced by a banner: **"You can no longer send messages to this person"**.
- If mutual follow is re-established (both re-follow), messaging resumes with full history intact.

### FR-3.4: Group chat membership and follow changes

Follow relationship changes do not affect existing group chat membership:

- If User A and User B are in a group chat and one unfollows the other, both remain in the group and can still send messages to the group.
- Adding a new member to an existing group requires the adder to have a mutual follow with the new member.

---

## FR-4: Activity Feed

### FR-4.1: Following feed

The authenticated home page feed shows games from **people the viewer follows** (replacing "friends' games").

- The query changes from `friendsActivityFeed` to a following-based feed.
- The feed does **not** include the viewer's own games (same behavior as today).
- Game cards show avatars of **people you follow** who are in the game (replacing "friend avatars").
- Summary text uses the same pattern: "Alice played", "Alice and Bob played", "Alice, Bob, and 3 others played".

### FR-4.2: Empty state

When the user follows nobody, the empty state messaging updates:

- Title: **"See what people are playing"**
- Description: **"Follow people to see their games here."**
- CTA buttons: **"Find people"** (links to search) and **"Create a game"**

---

## FR-5: Notifications

### FR-5.1: New follower notification

When someone follows a user, the followed user receives a notification:

- Title: **"New Follower"**
- Body: **"{displayName} started following you"**
- Links to the follower's profile.

### FR-5.2: Follow-back notification (mutual follow achieved)

When a user follows someone back (creating a mutual follow), the original follower receives a notification:

- Title: **"New Follower"**
- Body: **"{displayName} started following you"**

This is the same new-follower notification -- no special "mutual follow achieved" notification. The user will naturally realize they can now DM when they see the person followed them back.

### FR-5.3: Removed notification types

The following notification types from the friendship model are removed entirely:

- `FriendRequestReceivedNotification` -- replaced by `NewFollowerNotification`
- `FriendRequestAcceptedNotification` -- removed with no replacement (follows are instant, no acceptance)

---

## FR-6: Blocking

### FR-6.1: Block behavior (unchanged)

Blocking works the same as today:

- Blocking removes any existing follow relationships in both directions.
- A blocked user cannot follow the blocker, see their profile, or interact with them.
- The blocker's profile returns 404 for the blocked user.
- Unblocking does not restore previous follow relationships.

### FR-6.2: Block from profile

The existing block flow (three-dot menu, confirmation dialog) remains unchanged.

### FR-6.3: Blocked users settings

The `/settings/blocked` page continues to list blocked users with unblock buttons.

---

## FR-7: Terminology & Copy Changes

All UI copy referencing "friends" updates to the follow model vocabulary:

| Old copy | New copy |
|---|---|
| "Add Friend" | "Follow" |
| "Friend Request Pending" | _(removed -- follows are instant)_ |
| "Accept Friend Request" | _(removed -- no approval needed)_ |
| "Friends" (button) | "Following" |
| "Friend Request" (notification title) | "New Follower" |
| "{name} sent you a friend request" | "{name} started following you" |
| "Friend Request Accepted" (notification) | _(removed)_ |
| "{name} accepted your friend request" | _(removed)_ |
| "You must be friends to send messages" | "This person needs to follow you before you can message them" |
| "Find friends" | "Find people" |
| "Your friends' games will appear here" | "See what people are playing" |
| "No friends" (chat selector empty) | "No mutual follows yet" |
| "Search friends..." (chat selector) | "Search people..." |
| "{count} friends selected" | "{count} people selected" |

---

## FR-8: Search & Discovery

### FR-8.1: User search

The existing user search (`/search`) should indicate follow state on results:

- Each search result shows a Follow/Following button.
- If the result user follows the searcher, show "Follows you" badge. This badge appears regardless of whether the searcher follows them back (i.e., it shows in both one-way and mutual follow states).

### FR-8.2: Discover feed

The public discover feed (unauthenticated home page, `/games?tab=discover`) is unaffected. It does not depend on follow relationships.

---

## FR-9: Game Invitations

### FR-9.1: Invitations are not gated by follows

Game invitations remain open. Any authenticated user can invite any other user to a game, regardless of follow status. This is important for the hub/organizer use case -- an organizer should be able to invite participants to games without requiring a follow relationship.

---

## FR-10: Expected API Shape

This section captures the expected GraphQL schema changes so frontend and backend teams can align. Exact naming is open for discussion.

### FR-10.1: Profile query

The `user` query currently returns a `friendship` field (single object with `status`, `requester`, `addressee`). Replace with two boolean fields:

- `viewerFollowsUser: Boolean` — whether the authenticated viewer follows this user
- `userFollowsViewer: Boolean` — whether this user follows the authenticated viewer

Both are `null` when unauthenticated.

### FR-10.2: Follower & following counts

The `user` query should include:

- `followerCount: Int` — number of users who follow this user
- `followingCount: Int` — number of users this user follows

### FR-10.3: Mutations

| Old mutation | New mutation |
|---|---|
| `sendFriendRequest(input: { userId })` | `followUser(input: { userId })` |
| `acceptFriendRequest(input: { requesterId })` | _(removed)_ |
| `blockUser(input: { userId })` | `blockUser(input: { userId })` _(unchanged)_ |
| `unblockUser(input: { userId })` | `unblockUser(input: { userId })` _(unchanged)_ |
| _(none)_ | `unfollowUser(input: { userId })` |
| _(none)_ | `removeFollower(input: { userId })` |

### FR-10.4: Queries

| Old query | New query |
|---|---|
| `friendships(input: { status: ACCEPTED })` | `mutualFollows(first, after)` — for chat selector |
| `friendsActivityFeed(first, after)` | `followingActivityFeed(first, after)` — for home feed |
| _(none)_ | `followers(userId, first, after)` — for follower list |
| _(none)_ | `following(userId, first, after)` — for following list |

### FR-10.5: Feed fields

| Old field | New field |
|---|---|
| `viewerFriendPlayers` | `viewerFollowingPlayers` |

---

## Out of Scope

- Hub/organizer pages (future feature, will build on follow model)
- Follow suggestions / "people you may know" algorithm
- Private/public account toggle (all accounts are public by default)
- Muting (follow but suppress from feed)
- Close friends lists / audience controls
