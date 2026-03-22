# Follow Model -- Backend Design

**Status**: Revised (post-adversarial review)
**Replaces**: Friendship model (`user.domain.Friendship`, `FriendshipService`, `FriendController`)
**Requirements**: `.claudedoc/0080-follow-model/requirements.md`

---

## Review Items Addressed

This revision addresses all issues from the adversarial review:

| # | Issue | Resolution |
|---|-------|------------|
| 1 | CRITICAL: `canMessage` batch mapping cannot access DM member IDs from DTO | Enriched `DirectMessageChatRoomGraphQLDto` with `memberUserIds` set during conversion; batch mapping uses `ChatRoomMemberRepository.findByChatRoomIdIn` for batch loading and `filterFollowing`/`filterFollowers` for batch mutual-follow check |
| 2 | CRITICAL: TOCTOU race in `followUser` between block-check and follow-insert | Added re-check of `isEitherUserBlocked` after saving the follow row within the same `@Transactional` boundary; if block found, delete follow and throw |
| 3 | CRITICAL: N+1 counts for `followerCount`/`followingCount` batch mappings | Added `@Query` batch count methods `countFollowersByFollowingIdIn` and `countFollowingByFollowerIdIn` to `FollowRepository` |
| 4 | HIGH: `blockUser` prevents mutual blocking, contradicting table design rationale | Removed step 2 (the check that prevents blocking when target has already blocked the principal); mutual blocking is now allowed |
| 5 | HIGH: Dead `NotFollowingError` type | Removed `NotFollowingError` from schema entirely; unfollow is idempotent and returns success with current state |
| 6 | HIGH: `sendChatMessage` throws `AccessDeniedException` instead of `MutualFollowRequiredError` | Service now throws `MutualFollowRequiredException`; controller catches it and returns `MutualFollowRequiredError` |
| 7 | HIGH: `createDirectMessage` gate blocks existing DMs | Reordered logic: check for existing DM first (return if found regardless of follow state), only check mutual follow for new DM creation |
| 8 | MEDIUM: `followers`/`following` queries don't filter blocked users | Added `BlockedUserContext` parameter to `getFollowers`/`getFollowing` and post-query filtering |
| 9 | MEDIUM: `canMessage` N+1 for mutual follow checks | Batch mapping now uses `filterFollowing`/`filterFollowers` (2 queries total) instead of per-room `areMutualFollows` |
| 10 | MEDIUM: `MutualFollowRequiredException` in wrong module | Moved from `notification/exception/` to `user/exception/` |
| 11 | MEDIUM: Missing self-action validation in `unfollowUser`/`removeFollower` | Added self-action check as step 1 in both methods |
| 12 | MEDIUM: `UnfollowUserResult` missing `UserNotFoundError` | Added `UserNotFoundError` to union and handled `ResourceNotFoundException` in controller |

---

## 1. Overview

This design replaces the bilateral friendship model with a unidirectional follow model. The core change is:

- **Old**: One `friendship` table with `PENDING | ACCEPTED | DECLINED | BLOCKED` status. Bidirectional relationship modeled as a single row.
- **New**: Two separate tables -- `follow` (unidirectional, no approval) and `user_block` (unidirectional). Each direction is its own row.

Since the app has not shipped, we replace the existing V1 migration directly. No backwards-compatible migration is needed.

---

## 2. Database Schema

### 2.1 Drop: `friendship` table

Remove the entire `friendship` table, its sequence, and all indexes from V1.

### 2.2 New: `follow` table

```sql
CREATE SEQUENCE follow_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE follow
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('follow_seq'),
    follower_id        TEXT NOT NULL,
    following_id       TEXT NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_follow_follower FOREIGN KEY (follower_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_follow_following FOREIGN KEY (following_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT chk_no_self_follow CHECK (follower_id <> following_id)
);

-- Unique constraint: a user can only follow another user once
CREATE UNIQUE INDEX follow_follower_following_ux ON follow (follower_id, following_id);
-- Index for "who follows me" (followers list)
CREATE INDEX follow_following_id_idx ON follow (following_id);
-- Index for "who do I follow" (following list) -- the unique index above covers this
```

Column semantics:
- `follower_id` -- the user performing the follow action ("I follow you")
- `following_id` -- the user being followed ("you are followed by me")
- One row per direction. Mutual follow = two rows where A follows B and B follows A.

### 2.3 New: `user_block` table

Block was previously a `BLOCKED` status on the `friendship` row. We separate it into its own table for cleaner semantics.

```sql
CREATE SEQUENCE user_block_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE user_block
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('user_block_seq'),
    blocker_id         TEXT NOT NULL,
    blocked_id         TEXT NOT NULL,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_user_block_blocker FOREIGN KEY (blocker_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_block_blocked FOREIGN KEY (blocked_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT chk_no_self_block CHECK (blocker_id <> blocked_id)
);

-- A user can only block another user once (per direction)
CREATE UNIQUE INDEX user_block_blocker_blocked_ux ON user_block (blocker_id, blocked_id);
-- For "has this user blocked me" lookups
CREATE INDEX user_block_blocked_id_idx ON user_block (blocked_id);
```

### 2.4 Why separate tables instead of reusing `friendship`

The friendship table conflated two orthogonal concepts -- social relationships and safety/blocking -- into a single row with a status enum. This caused edge cases: what happens when you block someone who had a PENDING request? You overwrite the row. Separating follow and block removes these problems entirely. Each is independent and simpler. The `user_block` table uses a per-direction unique index (`blocker_id, blocked_id`), so mutual blocking is structurally supported -- each user's block is an independent row.

---

## 3. Domain Model (JPA Entities)

### 3.1 `Follow` entity

**Package**: `com.wilton.playground.user.domain`

```
Follow extends AbstractTimestampEntity<Long>
  - id: Long (PK, sequence: follow_seq)
  - follower: PlaygroundUser (ManyToOne, EAGER)
  - following: PlaygroundUser (ManyToOne, EAGER)
```

### 3.2 `UserBlock` entity

**Package**: `com.wilton.playground.user.domain`

```
UserBlock extends AbstractTimestampEntity<Long>
  - id: Long (PK, sequence: user_block_seq)
  - blocker: PlaygroundUser (ManyToOne, EAGER)
  - blocked: PlaygroundUser (ManyToOne, EAGER)
```

### 3.3 Delete: `Friendship` entity, `FriendshipStatus` enum

Remove entirely. All code referencing these is updated.

---

## 4. Repository Layer

### 4.1 `FollowRepository`

**Package**: `com.wilton.playground.user.repository`

```java
public interface FollowRepository extends JpaRepository<Follow, Long> {

    Optional<Follow> findByFollowerIdAndFollowingId(String followerId, String followingId);

    boolean existsByFollowerIdAndFollowingId(String followerId, String followingId);

    // Followers of a user (paginated)
    Window<Follow> findByFollowingId(
            String followingId, ScrollPosition position, Limit limit, Sort sort);

    // Users that a user follows (paginated)
    Window<Follow> findByFollowerId(
            String followerId, ScrollPosition position, Limit limit, Sort sort);

    // Count followers
    long countByFollowingId(String followingId);

    // Count following
    long countByFollowerId(String followerId);

    // Batch count followers for multiple users (Review Issue #3)
    // Uses @Query because aggregation with GROUP BY cannot be expressed via derived method names
    @Query("SELECT f.following.id, COUNT(f) FROM Follow f WHERE f.following.id IN :userIds GROUP BY f.following.id")
    List<Object[]> countFollowersByFollowingIdIn(@Param("userIds") Set<String> userIds);

    // Batch count following for multiple users (Review Issue #3)
    @Query("SELECT f.follower.id, COUNT(f) FROM Follow f WHERE f.follower.id IN :userIds GROUP BY f.follower.id")
    List<Object[]> countFollowingByFollowerIdIn(@Param("userIds") Set<String> userIds);

    // Delete follow
    void deleteByFollowerIdAndFollowingId(String followerId, String followingId);

    // Delete all follows involving a user pair (for block cleanup)
    void deleteByFollowerIdAndFollowingIdOrFollowerIdAndFollowingId(
            String followerId1, String followingId1,
            String followerId2, String followingId2);

    // Batch check: does the viewer follow these users?
    List<Follow> findByFollowerIdAndFollowingIdIn(String followerId, Set<String> followingIds);

    // Batch check: do these users follow the viewer?
    List<Follow> findByFollowingIdAndFollowerIdIn(String followingId, Set<String> followerIds);
}
```

### 4.2 `UserBlockRepository`

**Package**: `com.wilton.playground.user.repository`

```java
public interface UserBlockRepository extends JpaRepository<UserBlock, Long> {

    Optional<UserBlock> findByBlockerIdAndBlockedId(String blockerId, String blockedId);

    boolean existsByBlockerIdAndBlockedId(String blockerId, String blockedId);

    // Check if either user has blocked the other
    boolean existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
            String blockerId1, String blockedId1,
            String blockerId2, String blockedId2);

    // For blockedUsers query: users the caller has blocked (paginated)
    Window<UserBlock> findByBlockerId(
            String blockerId, ScrollPosition position, Limit limit, Sort sort);

    // For BlockedUserContext: all blocks involving a user (both directions)
    Window<UserBlock> findByBlockerIdOrBlockedId(
            String blockerId, String blockedId,
            ScrollPosition position, Limit limit, Sort sort);

    void deleteByBlockerIdAndBlockedId(String blockerId, String blockedId);
}
```

### 4.3 `ChatRoomMemberRepository` additions

Add a batch-loading method to support the `canMessage` batch mapping (Review Issue #1):

```java
// Add to existing ChatRoomMemberRepository:
List<ChatRoomMember> findByChatRoomIdIn(Set<Long> chatRoomIds);
```

This loads all members for a set of chat room IDs in a single query. The `canMessage` batch mapping uses this to extract the other DM participant's user ID for each room.

### 4.4 Delete: `FriendshipRepository`

Remove entirely.

---

## 5. Service Layer

### 5.1 `FollowService` (replaces `FriendshipService`)

**Package**: `com.wilton.playground.user.service`
**Implementation**: `com.wilton.playground.user.service.impl.FollowServiceImpl`

```java
public interface FollowService {

    /** Follow a user. Idempotent -- returns existing follow if already following. */
    Follow followUser(String targetUserId, PlaygroundPrincipal principal);

    /**
     * Unfollow a user. Returns an UnfollowResult containing the deleted follow
     * and whether this broke a mutual follow, or empty if not following.
     */
    Optional<UnfollowResult> unfollowUser(String targetUserId, PlaygroundPrincipal principal);

    /** Remove a follower (the caller is the one being followed). */
    Optional<Follow> removeFollower(String followerUserId, PlaygroundPrincipal principal);

    /** Get followers of a user (paginated). */
    Window<Follow> getFollowers(String userId, Scrollable scrollable, PlaygroundPrincipal principal);

    /** Get users that a user follows (paginated). */
    Window<Follow> getFollowing(String userId, Scrollable scrollable, PlaygroundPrincipal principal);

    /** Get mutual follows for the principal (paginated). For chat selector. */
    Window<PlaygroundUser> getMutualFollows(Scrollable scrollable, PlaygroundPrincipal principal);

    /** Get users the principal has blocked (paginated). For blocked users settings page. */
    Window<UserBlock> getBlockedUsers(Scrollable scrollable, PlaygroundPrincipal principal);

    /** Count followers of a user. */
    long countFollowers(String userId);

    /** Count users that a user follows. */
    long countFollowing(String userId);

    /** Batch count followers for multiple users. Returns map of userId -> count. (Review Issue #3) */
    Map<String, Long> batchCountFollowers(Set<String> userIds);

    /** Batch count following for multiple users. Returns map of userId -> count. (Review Issue #3) */
    Map<String, Long> batchCountFollowing(Set<String> userIds);

    /** Check if follower follows following. */
    boolean isFollowing(String followerId, String followingId);

    /** Batch check: does viewer follow these users? Returns set of user IDs the viewer follows. */
    Set<String> filterFollowing(String viewerId, Set<String> userIds);

    /** Batch check: do these users follow the viewer? Returns set of user IDs that follow the viewer. */
    Set<String> filterFollowers(String viewerId, Set<String> userIds);

    /** Check if two users mutually follow each other. */
    boolean areMutualFollows(String userId1, String userId2);

    /** Block a user. Removes any follows in both directions. */
    UserBlock blockUser(String targetUserId, PlaygroundPrincipal principal);

    /** Unblock a user. */
    void unblockUser(String targetUserId, PlaygroundPrincipal principal);

    /** Check if either user has blocked the other. */
    boolean isEitherUserBlocked(String userId1, String userId2);
}
```

### 5.1.1 `UnfollowResult` record

**Package**: `com.wilton.playground.user.service.dto`

```java
public record UnfollowResult(Follow deletedFollow, boolean wasMutualFollow) {}
```

This is used internally by the service to convey the mutual follow state to the controller. The controller uses `wasMutualFollow` to populate the GraphQL response field.

### 5.2 Service implementation details

#### `followUser(targetUserId, principal)`

1. Validate not self-follow (throw `SelfActionException`)
2. Validate target user exists (throw `ResourceNotFoundException` if not found)
3. Check block: if either user has blocked the other, throw `AccessDeniedException`
4. Check if already following -- if so, return existing follow (idempotent)
5. Create `Follow(follower=principal, following=target)`, save
6. **Re-check block within the same transaction** (Review Issue #2): call `isEitherUserBlocked(principal.id(), targetUserId)` again after the save. If a concurrent `blockUser` created a block row between steps 3 and 5, this re-check detects it. If a block now exists, delete the just-saved follow and throw `AccessDeniedException`. Both operations are within the same `@Transactional` boundary, so under PostgreSQL's default READ COMMITTED isolation, the re-check will see any block rows committed before the re-check executes.
7. Publish notification: `NEW_FOLLOWER` template with `followerId` token to the target user

**Note on the TOCTOU race (Review Issue #2):** The re-check approach is pragmatic. In the narrow window where a concurrent `blockUser` commits between step 3 and step 6, the re-check catches it. The only remaining gap is if `blockUser` commits between step 6's re-check and the transaction commit, which is extremely unlikely and results in an inert follow row (the blocked user is filtered from all views via `BlockedUserContext`). A stronger approach using advisory locks or `SERIALIZABLE` isolation is not warranted given the tiny risk and the fact that the blocked user's experience is unaffected.

#### `unfollowUser(targetUserId, principal)`

1. **Validate not self-unfollow** (throw `SelfActionException`) (Review Issue #11)
2. Validate target user exists (throw `ResourceNotFoundException` if not found)
3. Find the follow row `(follower=principal, following=target)`
4. If not found, return `Optional.empty()`
5. Check if mutual follow exists (target follows principal) -- capture this as `wasMutualFollow`
6. Delete the follow row
7. Return `Optional.of(new UnfollowResult(deletedFollow, wasMutualFollow))`
8. No notification sent

#### `removeFollower(followerUserId, principal)`

1. **Validate not self-action** (throw `SelfActionException`) (Review Issue #11)
2. Find the follow row `(follower=followerUser, following=principal)`
3. If not found, return `Optional.empty()`
4. Delete the follow row
5. No notification sent

#### `blockUser(targetUserId, principal)`

1. Validate not self-block (throw `SelfActionException`)
2. ~~Check if target has already blocked the principal -- if so, throw `AccessDeniedException`~~ **Removed (Review Issue #4):** Mutual blocking is allowed. Each direction is an independent `user_block` row. The unique index `(blocker_id, blocked_id)` prevents duplicate blocks in the same direction, but A blocking B and B blocking A are two distinct rows. The `isEitherUserBlocked` check used downstream is bidirectional and works correctly regardless of whether the block is one-way or two-way.
3. Delete any follows between the two users (both directions)
4. Create `UserBlock(blocker=principal, blocked=target)` -- if already exists (duplicate), return existing (idempotent)
5. Return the block entity

#### `unblockUser(targetUserId, principal)`

1. Find `UserBlock(blocker=principal, blocked=target)` -- if not found, throw `ResourceNotFoundException`
2. Check that the principal is the blocker (not the blocked) -- already guaranteed by the query
3. ~~Check if the target blocked the principal -- if so, throw `AccessDeniedException`~~ **Removed:** Since we now allow mutual blocking (Review Issue #4), a user can unblock even if the other user has also blocked them. Unblocking only removes the caller's block row; it does not affect the other user's block.
4. Delete the block row

#### `getFollowers(userId, scrollable, principal)`

1. Query `FollowRepository.findByFollowingId(userId, ...)` to get paginated followers
2. **Filter blocked users** (Review Issue #8): Accept `BlockedUserContext` as a parameter. After fetching the window, filter out any `Follow` rows where the follower's user ID is in `blockedUserContext.getBlockedUserIds()`. This ensures blocked users do not appear in follower lists.

Note: post-query filtering on a small page (e.g., 20 items) is acceptable. In the worst case, a page has fewer items than requested, but this is rare since blocking is infrequent. The alternative -- block-aware repository queries with `NOT IN` -- would complicate the derived query method and is not justified given the rarity of blocked users in a follower page.

#### `getFollowing(userId, scrollable, principal)`

1. Query `FollowRepository.findByFollowerId(userId, ...)` to get paginated following list
2. **Filter blocked users** (Review Issue #8): Same approach as `getFollowers`. Filter out any `Follow` rows where the following's user ID is in `blockedUserContext.getBlockedUserIds()`.

#### `getBlockedUsers(scrollable, principal)`

1. Query `UserBlockRepository.findByBlockerId(principal.id(), ...)` -- only returns blocks initiated by the caller
2. Returns paginated `Window<UserBlock>`
3. The controller maps this to a `UserConnection` by extracting the blocked user from each `UserBlock`

#### `batchCountFollowers(userIds)` (Review Issue #3)

1. Call `followRepository.countFollowersByFollowingIdIn(userIds)`
2. Convert the `List<Object[]>` result to a `Map<String, Long>` (userId -> count)
3. For user IDs not present in the result (zero followers), default to 0

#### `batchCountFollowing(userIds)` (Review Issue #3)

1. Call `followRepository.countFollowingByFollowerIdIn(userIds)`
2. Convert the `List<Object[]>` result to a `Map<String, Long>` (userId -> count)
3. For user IDs not present in the result (following nobody), default to 0

### 5.3 `BlockedUserContext` changes

Update `BlockedUserContext` to use `UserBlockRepository` instead of `FriendshipRepository`. The logic changes from filtering `BLOCKED` status friendships to querying `user_block` rows.

```java
// New: uses UserBlockRepository
private Set<String> loadBlockedUserIds() {
    // Paginate through user_block rows where blocker_id = principalId OR blocked_id = principalId
    // Collect the "other" user ID from each row
}
```

### 5.4 `FriendsActivityFeedService` -> `FollowingActivityFeedService`

Rename the interface and implementation. The native SQL queries change:

**Feed query**: Replace `friendship` join with `follow` join:

```sql
-- Old: f.friendship_status = 'ACCEPTED' AND (f.requester_id = :userId AND f.addressee_id = p.user_id) OR (...)
-- New: EXISTS (SELECT 1 FROM follow f WHERE f.follower_id = :userId AND f.following_id = p.user_id)
```

**Viewer following players query**: Replace friendship join with follow join:

```sql
-- Old: FROM friendship f WHERE f.friendship_status = 'ACCEPTED' AND (f.requester_id = :userId OR f.addressee_id = :userId)
-- New: FROM follow f WHERE f.follower_id = :userId
```

This is simpler than the friendship version because follow is unidirectional -- no need to check both directions.

### 5.5 Chat DM gate changes

In `ChatRoomServiceImpl`:

#### `createDirectMessage` (Review Issue #7)

Reorder logic so that existing DM retrieval happens before the mutual-follow gate:

1. Check block: `isEitherUserBlocked` -- if blocked, throw `AccessDeniedException`
2. **Check for existing DM first** (idempotent): `findDirectMessageBetweenUsers(principal.id(), otherUserId)`. If found, return it immediately **regardless of current follow state**. This ensures that after a mutual follow is broken, the frontend can still navigate to the existing DM room (per FR-3.3: "The DM room remains visible" and "The conversation history is still readable").
3. **Only for new DM creation**: Check `areMutualFollows`. If not mutual follows, throw `MutualFollowRequiredException`.
4. Create new DM room.

```java
@Transactional
public DirectMessageChatRoom createDirectMessage(
        CreateDirectMessageRequest request, PlaygroundPrincipal principal) {
    String otherUserId = request.getUserId();

    // Block check always applies (blocked users cannot access each other's DMs)
    if (followService.isEitherUserBlocked(principal.id(), otherUserId)) {
        throw new AccessDeniedException("Cannot create direct message: one of the users has blocked the other");
    }

    // Idempotent: return existing DM regardless of follow state
    Optional<DirectMessageChatRoom> existingDm = findDirectMessageBetweenUsers(principal.id(), otherUserId);
    if (existingDm.isPresent()) {
        return existingDm.get();
    }

    // Mutual follow required only for new DM creation
    if (!followService.areMutualFollows(principal.id(), otherUserId)) {
        throw new MutualFollowRequiredException("Both users must follow each other to start a conversation");
    }

    DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
    DirectMessageChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);
    createChatRoomMember(savedChatRoom, ChatRoomRole.OWNER, principal.id());
    createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, otherUserId);
    return savedChatRoom;
}
```

#### `createGroupChat`

- **Old**: Filter out blocked users from `filterUsersFromCreateChatRoomRequest`
- **New**: Filter out blocked users AND require mutual follow between principal and each added member

#### `sendChatMessage` (DM gate enforcement) (Review Issue #6)

For **direct message** rooms, add a check in `ChatMessageServiceImpl.sendChatMessage`: before sending, verify mutual follow between the two DM participants. If not mutual follows, throw `MutualFollowRequiredException` (NOT `AccessDeniedException`).

The `MutualFollowRequiredException` must be thrown **before** the Cerbos permission check so that it is not intercepted by Spring Security's `AccessDeniedException` handling. The controller catches `MutualFollowRequiredException` and returns the typed `MutualFollowRequiredError` union member.

```java
// In ChatMessageServiceImpl.sendChatMessage:
ChatRoom chatRoom = chatRoomRepository.findById(request.getChatRoomId())
        .orElseThrow(() -> new ResourceNotFoundException("chat-room", "id", request.getChatRoomId()));

// DM mutual-follow gate (before Cerbos check)
if (chatRoom instanceof DirectMessageChatRoom) {
    String otherUserId = extractOtherDmMemberId(chatRoom, principal.id());
    if (!followService.areMutualFollows(principal.id(), otherUserId)) {
        throw new MutualFollowRequiredException("You can no longer send messages to this person");
    }
}

// Existing Cerbos check follows...
canUserPerformActionStrict(...);
```

For **group chat** rooms, no change -- messages are always allowed regardless of follow status (per FR-3.4).

#### `addChatRoomMember` (group chat)

Add mutual follow check between the principal (adder) and the new member. The adder must mutually follow the member being added.

---

## 6. GraphQL Schema Changes

### 6.1 User type changes

```graphql
type User implements Node {
    id: ID!
    username: String!
    firstName: String!
    lastName: String!
    displayName: String!
    biography: String
    player: Player!
    """
    Whether the authenticated viewer follows this user.
    Null when unauthenticated.
    """
    viewerFollowsUser: Boolean
    """
    Whether this user follows the authenticated viewer.
    Null when unauthenticated.
    """
    userFollowsViewer: Boolean
    """
    Number of users who follow this user.
    """
    followerCount: Int!
    """
    Number of users this user follows.
    """
    followingCount: Int!
    """
    The user's profile picture. Null if no profile picture has been set.
    """
    profilePicture: Resource
}
```

Remove the `friendship: Friendship` field.

### 6.2 New types

```graphql
"""
A follow relationship. The follower follows the following user.
"""
type Follow implements Node {
    id: ID!
    """The user who is performing the follow action."""
    follower: User!
    """The user being followed."""
    following: User!
    createdDate: DateTime!
}

type FollowEdge implements Edge {
    cursor: String!
    node: Follow!
}

type FollowConnection implements Connection {
    edges: [FollowEdge!]!
    pageInfo: PageInfo!
}
```

### 6.3 New notification type

```graphql
type NewFollowerNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    """The user who started following you."""
    follower: User!
}
```

Remove `FriendRequestReceivedNotification` and `FriendRequestAcceptedNotification`.

### 6.4 New queries

```graphql
type Query {
    # ... existing queries unchanged ...

    # REMOVE: friendships query
    # REMOVE: friendsActivityFeed query

    """
    Get followers of a user (paginated).
    Ordered by follow date DESC (most recent followers first).
    """
    followers(
        userId: ID!
        first: Int
        after: String
        last: Int
        before: String
    ): FollowConnection!

    """
    Get users that a user follows (paginated).
    Ordered by follow date DESC (most recently followed first).
    """
    following(
        userId: ID!
        first: Int
        after: String
        last: Int
        before: String
    ): FollowConnection!

    """
    Get mutual follows for the current user (paginated).
    Users where both parties follow each other.
    For the chat "new conversation" selector.
    User must be authenticated.
    """
    mutualFollows(
        first: Int
        after: String
        last: Int
        before: String
    ): UserConnection!

    """
    Get users the current user has blocked (paginated).
    Only returns users that the caller has blocked (not users who have blocked the caller).
    User must be authenticated.
    """
    blockedUsers(
        first: Int
        after: String
        last: Int
        before: String
    ): UserConnection!

    """
    Activity feed showing games from people the current user follows.
    Ordered by start date DESC (most recent first).
    User must be authenticated.
    """
    followingActivityFeed(
        first: Int
        after: String
        last: Int
        before: String
    ): GameConnection!
}
```

### 6.5 New mutations

```graphql
type Mutation {
    # ... existing mutations unchanged ...

    # REMOVE: sendFriendRequest, acceptFriendRequest, declineFriendRequest, unfriend, cancelFriendRequest

    """
    Follow a user. Idempotent.
    """
    followUser(input: FollowUserInput!): FollowUserResult!

    """
    Unfollow a user.
    """
    unfollowUser(input: UnfollowUserInput!): UnfollowUserResult!

    """
    Remove a user from your followers list without blocking them.
    """
    removeFollower(input: RemoveFollowerInput!): RemoveFollowerResult!

    # blockUser and unblockUser remain, but return types change
    """
    Block a user. Removes any existing follow relationships in both directions.
    """
    blockUser(input: BlockUserInput!): BlockUserResult!

    """
    Unblock a user you previously blocked.
    """
    unblockUser(input: UnblockUserInput!): UnblockUserResult!
}
```

### 6.6 New inputs, responses, and result unions

```graphql
input FollowUserInput {
    userId: ID!
}

type FollowUserResponse {
    """The followed user with updated counts and follow state."""
    user: User!
}

input UnfollowUserInput {
    userId: ID!
}

type UnfollowUserResponse {
    """The unfollowed user with updated counts and follow state."""
    user: User!
    """Whether the unfollow broke a mutual follow (the other user still follows the caller)."""
    wasMutualFollow: Boolean!
}

input RemoveFollowerInput {
    userId: ID!
}

type RemoveFollowerResponse {
    """The ID of the removed follower."""
    userId: ID!
}

# Block types change since we no longer return Friendship
type BlockUserResponse {
    """The ID of the blocked user."""
    userId: ID!
}

type UnblockUserResponse {
    """The ID of the unblocked user."""
    userId: ID!
}

# New error types
type AlreadyBlockedError implements Error {
    message: String!
}

type MutualFollowRequiredError implements Error {
    message: String!
}

# Result unions
union FollowUserResult = FollowUserResponse | UserNotFoundError | SelfActionError | UserBlockedError
union UnfollowUserResult = UnfollowUserResponse | SelfActionError | UserNotFoundError
union RemoveFollowerResult = RemoveFollowerResponse | SelfActionError
union BlockUserResult = BlockUserResponse | SelfActionError
union UnblockUserResult = UnblockUserResponse | BlockNotFoundError

# Chat result union updates (add MutualFollowRequiredError)
union CreateDirectMessageResult = CreateDirectMessageResponse | UserBlockedError | MutualFollowRequiredError
# SendChatMessageResult also gains MutualFollowRequiredError for DM gate enforcement
union SendChatMessageResult = SendChatMessageResponse | ChatRoomNotFoundError | MutualFollowRequiredError
# AddChatRoomMemberResult gains MutualFollowRequiredError for group chat member addition
union AddChatRoomMemberResult = AddChatRoomMemberResponse | ChatRoomNotFoundError | DirectMessageNotAllowedError | MutualFollowRequiredError
```

**Changes from original design (Review Issues #4, #5, #12):**

- **Removed `NotFollowingError`** (Review Issue #5): This type was defined but never included in any union. Unfollow is idempotent -- calling unfollow when not following returns a success response with the target user's current state and `wasMutualFollow: false`. This is a valid design choice (similar to how HTTP DELETE is idempotent) and avoids forcing the client to handle a special error case for a no-op.
- **Added `UserNotFoundError` to `UnfollowUserResult`** (Review Issue #12): The controller calls `playgroundUserService.getUserStrict()` which throws `ResourceNotFoundException` if the user does not exist. The union now includes `UserNotFoundError` so this is surfaced as a typed error.
- **Removed `UserBlockedYouError` from `BlockUserResult` and `UnblockUserResult`** (Review Issue #4): Since mutual blocking is now allowed, blocking a user who has blocked you is permitted. `unblockUser` only removes the caller's own block row, so it succeeds regardless of the other user's block state.

### 6.7 `DirectMessageChatRoom` type changes

Add `canMessage` field to `DirectMessageChatRoom`:

```graphql
type DirectMessageChatRoom implements ChatRoom & Node {
    id: ID!
    createdDate: DateTime!
    lastModifiedDate: DateTime!
    """
    Whether the authenticated viewer can send messages in this DM.
    False when the mutual follow relationship is broken.
    Always true if the viewer is a member (authenticated by definition).
    """
    canMessage: Boolean!
    members(
        first: Int
        after: String
        last: Int
        before: String
    ): ChatRoomMemberConnection!
    """
    Messages ordered by createdDate ASC.
    Use `last` to fetch the most recent messages; `before` to load older messages.
    """
    chatMessages(
        first: Int
        after: String
        last: Int
        before: String
    ): ChatMessageConnection!
}
```

This field is resolved by a batch mapping on `DirectMessageChatRoom` that checks mutual follow between the two DM participants. See section 7.7.

### 6.8 Remove friendship-related schema

Remove from `user.graphqls`:
- `FriendshipStatus` enum
- `FriendshipDirection` enum
- `Friendship` type
- `FriendshipEdge`, `FriendshipConnection` types
- `FriendshipFilterInput` input
- `SendFriendRequestInput`, `SendFriendRequestResponse`
- `AcceptFriendRequestInput`, `AcceptFriendRequestResponse`
- `DeclineFriendRequestInput`, `DeclineFriendRequestResponse`
- `UnfriendRequestInput`, `UnfriendResponse`
- `CancelFriendRequestInput`, `CancelFriendRequestResponse`
- All friendship result unions (`SendFriendRequestResult`, `AcceptFriendRequestResult`, etc.)
- `FriendRequestReceivedNotification` type
- `FriendRequestAcceptedNotification` type

Remove from `errors.graphqls`:
- `FriendshipAlreadyExistsError`
- `FriendRequestNotFoundError`
- `InvalidFriendshipStateError`

### 6.9 Game type changes

```graphql
type Game implements Node & HasLocation {
    # ... all existing fields ...

    # RENAME: viewerFriendPlayers -> viewerFollowingPlayers
    """
    People the current viewer follows who are players in this game.
    Returns an empty wrapper if the viewer is unauthenticated or follows nobody in the game.
    Nodes are server-capped at 10 players; totalCount reflects the true number.
    """
    viewerFollowingPlayers: ViewerFollowingPlayers!
}

type ViewerFollowingPlayers {
    """First up to 10 following players in this game."""
    nodes: [Player!]!
    """Total number of the viewer's followed users who are players in this game."""
    totalCount: Int!
}
```

Remove `ViewerFriendPlayers` type.

---

## 7. Controller Layer (GraphQL Resolvers)

### 7.1 `FollowController` (replaces `FriendController`)

**Package**: `com.wilton.playground.user.controller`

**Queries**:
- `followers(userId, scrollSubrange)` -> delegates to `FollowService.getFollowers`
- `following(userId, scrollSubrange)` -> delegates to `FollowService.getFollowing`
- `mutualFollows(scrollSubrange)` -> delegates to `FollowService.getMutualFollows`
- `blockedUsers(scrollSubrange)` -> delegates to `FollowService.getBlockedUsers`

**Mutations**:
- `followUser(input)` -> delegates to `FollowService.followUser`, returns `FollowUserResponseGraphQLDto` wrapping a `UserGraphQLDto` for the target user
- `unfollowUser(input)` -> delegates to `FollowService.unfollowUser`, returns `UnfollowUserResponseGraphQLDto` wrapping a `UserGraphQLDto` + `wasMutualFollow`
- `removeFollower(input)` -> delegates to `FollowService.removeFollower`
- `blockUser(input)` -> delegates to `FollowService.blockUser`
- `unblockUser(input)` -> delegates to `FollowService.unblockUser`

**Batch mappings** (on `User` type):
- `viewerFollowsUser` -- batch mapping that checks if the authenticated viewer follows each User
- `userFollowsViewer` -- batch mapping that checks if each User follows the authenticated viewer
- `followerCount` -- batch mapping that counts followers for each User (uses batch count methods)
- `followingCount` -- batch mapping that counts following for each User (uses batch count methods)

These replace the old `@BatchMapping(typeName = "User", field = "friendship")`.

### 7.2 Batch mapping implementation for `viewerFollowsUser` / `userFollowsViewer`

```java
@BatchMapping(typeName = "User", field = "viewerFollowsUser")
public Map<UserGraphQLDto, Boolean> viewerFollowsUser(
        List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
    if (principal == null) {
        // Unauthenticated: return null for all (schema allows nullable)
        // Use HashMap since values can be null
        Map<UserGraphQLDto, Boolean> result = new HashMap<>();
        users.forEach(u -> result.put(u, null));
        return result;
    }
    Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
    Set<String> followedIds = followService.filterFollowing(principal.id(), userIds);
    Map<UserGraphQLDto, Boolean> result = new HashMap<>();
    users.forEach(u -> result.put(u, followedIds.contains(u.getId())));
    return result;
}
```

Similar pattern for `userFollowsViewer` using `filterFollowers`.

### 7.2.1 Batch mapping implementation for `followerCount` / `followingCount` (Review Issue #3)

```java
@BatchMapping(typeName = "User", field = "followerCount")
public Map<UserGraphQLDto, Integer> followerCount(List<UserGraphQLDto> users) {
    Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
    Map<String, Long> counts = followService.batchCountFollowers(userIds);
    Map<UserGraphQLDto, Integer> result = new HashMap<>();
    users.forEach(u -> result.put(u, counts.getOrDefault(u.getId(), 0L).intValue()));
    return result;
}

@BatchMapping(typeName = "User", field = "followingCount")
public Map<UserGraphQLDto, Integer> followingCount(List<UserGraphQLDto> users) {
    Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
    Map<String, Long> counts = followService.batchCountFollowing(userIds);
    Map<UserGraphQLDto, Integer> result = new HashMap<>();
    users.forEach(u -> result.put(u, counts.getOrDefault(u.getId(), 0L).intValue()));
    return result;
}
```

This resolves the N+1 issue: for a page showing 20 users, only 2 COUNT queries are fired (one for follower counts, one for following counts) instead of 40 individual COUNT queries.

### 7.3 `FeedController` changes

- Rename `friendsActivityFeed` to `followingActivityFeed`
- Use `FollowingActivityFeedService` instead of `FriendsActivityFeedService`

### 7.4 `GameController` changes

- Rename `viewerFriendPlayers` batch mapping to `viewerFollowingPlayers`
- Use `FollowingActivityFeedService.findViewerFollowingPlayersForGames` (renamed from `findViewerFriendPlayersForGames`)

### 7.5 `NotificationController` changes

- Remove `sender` batch mapping for `FriendRequestReceivedNotification`
- Remove `accepter` batch mapping for `FriendRequestAcceptedNotification`
- Add `follower` batch mapping for `NewFollowerNotification` (same pattern as old `sender`)

### 7.6 `ResultUnionTypeResolverConfiguration` changes

Remove friendship union registrations:
- `SendFriendRequestResult`, `AcceptFriendRequestResult`, `DeclineFriendRequestResult`, `UnfriendResult`, `CancelFriendRequestResult`

Add follow union registrations:
- `FollowUserResult`, `UnfollowUserResult`, `RemoveFollowerResult`

Update existing:
- `BlockUserResult` (simplified: `BlockUserResponse | SelfActionError`)
- `UnblockUserResult` (simplified: `UnblockUserResponse | BlockNotFoundError`)
- `CreateDirectMessageResult` (add `MutualFollowRequiredError` to union)
- `SendChatMessageResult` (add `MutualFollowRequiredError` to union)
- `AddChatRoomMemberResult` (add `MutualFollowRequiredError` to union)

### 7.7 `canMessage` batch mapping on `DirectMessageChatRoom` (Review Issues #1, #9)

The `DirectMessageChatRoomGraphQLDto` is enriched with member user IDs during conversion (see Section 10.4). The batch mapping uses batch-loading of members and batch mutual-follow checks to avoid N+1 queries.

```java
@BatchMapping(typeName = "DirectMessageChatRoom", field = "canMessage")
public Map<DirectMessageChatRoomGraphQLDto, Boolean> canMessage(
        List<DirectMessageChatRoomGraphQLDto> chatRooms,
        @ContextValue PlaygroundPrincipal principal) {

    // Extract the other member's user ID from each DM room's memberUserIds
    Map<DirectMessageChatRoomGraphQLDto, String> roomToOtherUser = new HashMap<>();
    Set<String> otherUserIds = new HashSet<>();
    for (DirectMessageChatRoomGraphQLDto room : chatRooms) {
        String otherUserId = room.getMemberUserIds().stream()
                .filter(id -> !id.equals(principal.id()))
                .findFirst()
                .orElse(null);
        roomToOtherUser.put(room, otherUserId);
        if (otherUserId != null) {
            otherUserIds.add(otherUserId);
        }
    }

    // Batch check mutual follows: 2 queries total instead of 2N
    Set<String> viewerFollows = followService.filterFollowing(principal.id(), otherUserIds);
    Set<String> followViewer = followService.filterFollowers(principal.id(), otherUserIds);

    Map<DirectMessageChatRoomGraphQLDto, Boolean> result = new HashMap<>();
    for (DirectMessageChatRoomGraphQLDto room : chatRooms) {
        String otherUserId = roomToOtherUser.get(room);
        boolean canMessage = otherUserId != null
                && viewerFollows.contains(otherUserId)
                && followViewer.contains(otherUserId);
        result.put(room, canMessage);
    }
    return result;
}
```

This resolves both Review Issue #1 (member data access) and Review Issue #9 (N+1 mutual follow checks). For N DM rooms, only 2 queries are fired (one `filterFollowing`, one `filterFollowers`) regardless of N.

### 7.8 `followUser` mutation -- returning user with updated fields

The `followUser` mutation returns `FollowUserResponse` which contains `user: User!`. The controller converts the target `PlaygroundUser` to a `UserGraphQLDto`. Because `viewerFollowsUser`, `userFollowsViewer`, `followerCount`, and `followingCount` are batch-mapped fields on the `User` type, they are automatically resolved by the GraphQL engine when the frontend requests them. No special handling is needed in the controller -- the batch mappings take care of it.

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public Object followUser(
        @Argument FollowUserInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    try {
        Follow follow = followService.followUser(input.userId(), principal);
        UserGraphQLDto userDto = conversionService.convert(
                follow.getFollowing(), UserGraphQLDto.class);
        return new FollowUserResponseGraphQLDto(userDto);
    } catch (SelfActionException e) {
        return new SelfActionError(e.getMessage());
    } catch (ResourceNotFoundException e) {
        return new UserNotFoundError(e.getMessage(), input.userId());
    } catch (AccessDeniedException e) {
        return new UserBlockedError(e.getMessage());
    }
}
```

Similarly for `unfollowUser` (Review Issues #11, #12):

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public Object unfollowUser(
        @Argument UnfollowUserInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    try {
        Optional<UnfollowResult> result = followService.unfollowUser(input.userId(), principal);
        if (result.isEmpty()) {
            // Not following -- return success with current state (idempotent)
            PlaygroundUser targetUser = playgroundUserService.getUserStrict(input.userId(), principal);
            UserGraphQLDto userDto = conversionService.convert(targetUser, UserGraphQLDto.class);
            return new UnfollowUserResponseGraphQLDto(userDto, false);
        }
        UnfollowResult unfollowResult = result.get();
        UserGraphQLDto userDto = conversionService.convert(
                unfollowResult.deletedFollow().getFollowing(), UserGraphQLDto.class);
        return new UnfollowUserResponseGraphQLDto(userDto, unfollowResult.wasMutualFollow());
    } catch (SelfActionException e) {
        return new SelfActionError(e.getMessage());
    } catch (ResourceNotFoundException e) {
        return new UserNotFoundError(e.getMessage(), input.userId());
    }
}
```

**Changes from original:**
- `SelfActionException` is now thrown by the service (Review Issue #11 -- self-action validation added in service layer)
- `ResourceNotFoundException` is now caught and mapped to `UserNotFoundError` (Review Issue #12 -- the `getUserStrict` call in the not-following path can throw this, and the new step 2 in `unfollowUser` validates user existence)

### 7.9 `blockedUsers` query implementation

```java
@PreAuthorize("isAuthenticated()")
@QueryMapping
public Window<UserGraphQLDto> blockedUsers(
        ScrollSubrange subrange,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
    Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
    Sort sort = Sort.by("id");

    return followService
            .getBlockedUsers(new Scrollable(position, limit, sort), principal)
            .map(block -> conversionService.convert(block.getBlocked(), UserGraphQLDto.class));
}
```

### 7.10 `followers` / `following` query implementation (Review Issue #8)

```java
@QueryMapping
public Window<FollowGraphQLDto> followers(
        @Argument String userId,
        ScrollSubrange subrange,
        @ContextValue(required = false) BlockedUserContext blockedUserContext) {
    ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
    Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
    Sort sort = Sort.by("createdDate").descending().and(Sort.by("id").descending());

    // BlockedUserContext is passed to the service for filtering
    Window<Follow> follows = followService.getFollowers(
            userId, new Scrollable(position, limit, sort),
            BlockedUserContext.orEmpty(blockedUserContext));
    return follows.map(follow -> conversionService.convert(follow, FollowGraphQLDto.class));
}
```

Similar for `following`. Note that `followers` and `following` are public queries (no `@PreAuthorize`), but `BlockedUserContext` is injected from the GraphQL context when available.

### 7.11 `sendChatMessage` controller update (Review Issue #6)

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public Object sendChatMessage(
        @Argument SendChatMessageInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    try {
        ChatMessage chatMessage = chatMessageService.sendChatMessage(
                conversionService.convert(input, SendChatMessageRequest.class), principal);
        return new SendChatMessageResponseGraphQLDto(
                conversionService.convert(chatMessage, ChatMessageGraphQLDto.class));
    } catch (ResourceNotFoundException e) {
        return new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
    } catch (MutualFollowRequiredException e) {
        return new MutualFollowRequiredError(e.getMessage());
    }
}
```

### 7.12 `createDirectMessage` controller update (Review Issues #6, #7)

```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public Object createDirectMessage(
        @Argument CreateDirectMessageInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    try {
        ChatRoom chatRoom = chatRoomService.createDirectMessage(
                conversionService.convert(input, CreateDirectMessageRequest.class), principal);
        return new CreateDirectMessageResponseGraphQLDto(
                conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
    } catch (AccessDeniedException e) {
        return new UserBlockedError(e.getMessage());
    } catch (MutualFollowRequiredException e) {
        return new MutualFollowRequiredError(e.getMessage());
    }
}
```

---

## 8. Notification Changes

### 8.1 `NotificationTemplate` enum

```java
public enum NotificationTemplate {
    GAME_STARTED,
    NEW_FOLLOWER,           // replaces FRIEND_REQUEST_RECEIVED
    GAME_INVITATION_RECEIVED;
    // FRIEND_REQUEST_ACCEPTED is removed entirely
}
```

### 8.2 `NotificationToNotificationGraphQLDto` converter

Update the switch:

```java
case NEW_FOLLOWER -> {
    NewFollowerNotificationGraphQLDto dto = new NewFollowerNotificationGraphQLDto();
    setCommonFields(dto, source);
    Object followerId = source.getTokenMap().get("followerId");
    dto.setFollowerId(followerId != null ? followerId.toString() : null);
    yield dto;
}
```

Remove the `FRIEND_REQUEST_RECEIVED` and `FRIEND_REQUEST_ACCEPTED` cases.

### 8.3 New DTO: `NewFollowerNotificationGraphQLDto`

```java
public class NewFollowerNotificationGraphQLDto extends NotificationGraphQLDto {
    private String followerId;
    // getter/setter
}
```

### 8.4 Notification trigger in `FollowServiceImpl.followUser()`

```java
notificationPublisher.publish(CreateNotificationRequest.builder()
        .template(NotificationTemplate.NEW_FOLLOWER)
        .recipientId(targetUserId)
        .tokenMap(Map.of("followerId", principal.id()))
        .build());
```

---

## 9. Cerbos Policy Changes

### 9.1 No new Cerbos resources needed

Follow/unfollow/block operations do not need Cerbos policy checks. They are simple authenticated operations with business logic enforced at the service layer (self-checks, block checks). This is consistent with the existing friendship mutations which also did not use Cerbos.

### 9.2 Chat message `send` action

Currently the chat message `send` action is allowed for any `chat_room_member`. The mutual-follow gate for DMs is enforced at the service layer, not in Cerbos. This is the right approach because:

- Cerbos does not have access to the follow graph
- The rule is "mutual follow required for DMs but not group chats" -- this is business logic, not ABAC
- Service-layer enforcement is simpler and more testable

No changes to existing Cerbos policies are needed.

---

## 10. DTOs and Converters

### 10.1 New GraphQL DTOs

**Controller DTOs (user module)**:
- `FollowUserInputGraphQLDto` -- record with `userId`
- `FollowUserResponseGraphQLDto` -- wraps `UserGraphQLDto` (the followed user)
- `UnfollowUserInputGraphQLDto` -- record with `userId`
- `UnfollowUserResponseGraphQLDto` -- wraps `UserGraphQLDto` (the unfollowed user) + `wasMutualFollow: boolean`
- `RemoveFollowerInputGraphQLDto` -- record with `userId`
- `RemoveFollowerResponseGraphQLDto` -- `userId`
- `FollowGraphQLDto` -- `id`, `followerId`, `followingId`, `createdDate` (implements `HasUser` pattern for follower/following user resolution)

**Updated block DTOs**:
- `BlockUserResponseGraphQLDto` -- now just `userId` (no longer wraps `FriendshipGraphQLDto`)
- `UnblockUserResponseGraphQLDto` -- now just `userId`

### 10.2 New converters

- `FollowToFollowGraphQLDto` -- converts `Follow` entity to `FollowGraphQLDto`

### 10.3 Delete

Remove all friendship-related DTOs:
- `FriendshipGraphQLDto`, `FriendshipFilterInput`, `FriendshipDirection`
- `SendFriendRequestInputGraphQLDto`, `SendFriendRequestResponseGraphQLDto`
- `AcceptFriendRequestInputGraphQLDto`, `AcceptFriendRequestResponseGraphQLDto`
- `DeclineFriendRequestInputGraphQLDto`, `DeclineFriendRequestResponseGraphQLDto`
- `UnfriendRequestInputGraphQLDto`, `UnfriendResponseGraphQLDto`
- `CancelFriendRequestInputGraphQLDto`, `CancelFriendRequestResponseGraphQLDto`
- `FriendRequestReceivedNotificationGraphQLDto`, `FriendRequestAcceptedNotificationGraphQLDto`

Remove friendship-related converters:
- `FriendshipToFriendshipGraphQLDto`

Remove friendship-related error DTOs:
- `FriendshipAlreadyExistsError`, `FriendRequestNotFoundError`, `InvalidFriendshipStateError`

Remove friendship-related exceptions:
- `FriendshipAlreadyExistsException`, `InvalidFriendshipStateException`
- `FriendshipSpecificationBuilder`

### 10.4 `DirectMessageChatRoomGraphQLDto` enrichment (Review Issue #1)

Enrich `DirectMessageChatRoomGraphQLDto` with member user IDs so the `canMessage` batch mapping can access them without a separate query:

```java
// DirectMessageChatRoomGraphQLDto gains a new field:
public class DirectMessageChatRoomGraphQLDto extends ChatRoomGraphQLDto {
    private Set<String> memberUserIds;

    public Set<String> getMemberUserIds() {
        return memberUserIds;
    }

    public void setMemberUserIds(Set<String> memberUserIds) {
        this.memberUserIds = memberUserIds;
    }
}
```

The `DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto` converter is updated to populate this field:

```java
public class DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto
        implements Converter<DirectMessageChatRoom, DirectMessageChatRoomGraphQLDto> {
    @Override
    public DirectMessageChatRoomGraphQLDto convert(DirectMessageChatRoom source) {
        DirectMessageChatRoomGraphQLDto destination = new DirectMessageChatRoomGraphQLDto();
        destination.setId(source.getId());
        destination.setCreatedDate(source.getCreatedDate());
        destination.setLastModifiedDate(source.getLastModifiedDate());
        // Store member user IDs for canMessage batch mapping resolution
        destination.setMemberUserIds(source.getMembers().stream()
                .map(m -> m.getUser().getId())
                .collect(Collectors.toSet()));
        return destination;
    }
}
```

**Note:** The `ChatRoom` entity has `@OneToMany(mappedBy = "chatRoom", cascade = CascadeType.ALL, orphanRemoval = true)` for members. When the `ChatRoom` entity is loaded via `chatRoomRepository.findById()` or similar, the members collection is lazily loaded. Since the converter accesses `source.getMembers()`, the members will be loaded at that point. For DMs, which have exactly 2 members, this is a trivial lazy load. If the `ChatRoom` is already detached from the persistence context (e.g., loaded in a different transaction), the converter must be called within a transactional context where the entity is managed. The existing usage patterns already satisfy this -- chat rooms are converted within `@Transactional` service calls or within the GraphQL data fetcher thread where the entity is still managed.

**Fallback for detached entities**: If the members collection is not available on the DTO (e.g., the entity was loaded in a context where members were not fetched), the `canMessage` batch mapping can fall back to `ChatRoomMemberRepository.findByChatRoomIdIn(roomIds)` to batch-load members. This is the safety net for edge cases. The batch mapping should check `room.getMemberUserIds()` first; if null or empty, load from the repository.

---

## 11. Feed Query Changes

### 11.1 Following Activity Feed SQL

The feed query in `FollowingActivityFeedServiceImpl` changes to:

```sql
SELECT DISTINCT g.id, g.start_date AS startDate
FROM game g
WHERE EXISTS (
  SELECT 1
  FROM player p
  LEFT JOIN team_player tp ON tp.player_id = p.id
  LEFT JOIN team_instance ti ON ti.id = tp.team_id AND ti.game_id = g.id
  LEFT JOIN individual_participant ip ON ip.player_id = p.id AND ip.game_id = g.id
  WHERE (ti.id IS NOT NULL OR ip.id IS NOT NULL)
    AND (
      p.user_id = :userId
      OR EXISTS (
        SELECT 1 FROM follow f
        WHERE f.follower_id = :userId AND f.following_id = p.user_id
      )
    )
)
AND (
  g.visibility != 'PRIVATE'
  OR EXISTS (
    SELECT 1 FROM game_member gm WHERE gm.game_id = g.id AND gm.user_id = :userId
  )
  OR EXISTS (
    SELECT 1 FROM team_instance ti2
    JOIN team_player tp2 ON tp2.team_id = ti2.id
    JOIN player p2 ON p2.id = tp2.player_id
    WHERE ti2.game_id = g.id AND p2.user_id = :userId
  )
  OR EXISTS (
    SELECT 1 FROM individual_participant ip2
    JOIN player p3 ON p3.id = ip2.player_id
    WHERE ip2.game_id = g.id AND p3.user_id = :userId
  )
  OR EXISTS (
    SELECT 1 FROM game_invitation gi
    WHERE gi.game_id = g.id AND gi.invitee_id = :userId
      AND gi.status IN ('PENDING', 'ACCEPTED')
  )
)
```

Key change: replaced the bidirectional friendship subquery with the simpler unidirectional follow subquery.

### 11.2 Viewer Following Players SQL

```sql
SELECT player_id, game_id, total_count
FROM (
    SELECT p.id AS player_id,
           COALESCE(ti.game_id, ip.game_id) AS game_id,
           COUNT(*) OVER (PARTITION BY COALESCE(ti.game_id, ip.game_id)) AS total_count,
           ROW_NUMBER() OVER (PARTITION BY COALESCE(ti.game_id, ip.game_id) ORDER BY p.id) AS rn
    FROM follow f
    JOIN player p ON p.user_id = f.following_id
    LEFT JOIN team_player tp ON tp.player_id = p.id
    LEFT JOIN team_instance ti ON ti.id = tp.team_id
    LEFT JOIN individual_participant ip ON ip.player_id = p.id
    WHERE f.follower_id = :userId
      AND COALESCE(ti.game_id, ip.game_id) IN (:gameIds)
    GROUP BY p.id, COALESCE(ti.game_id, ip.game_id), ti.game_id, ip.game_id
) sub
WHERE rn <= 10
```

Key change: simpler -- only `follow` table, only one direction to check.

---

## 12. Test Changes

### 12.1 Integration tests

- `FriendshipIntegrationTest` -> delete and replace with `FollowIntegrationTest`
- `ChatRoomIntegrationTest` -> update to use follow/mutual-follow setup instead of friendship setup
- `ChatMessageIntegrationTest` -> add test for DM message gate with mutual follow
- `FeedIntegrationTest` -> update to use follow setup instead of friendship

### 12.2 Unit tests

- `FriendshipServiceImplTest` -> delete and replace with `FollowServiceImplTest`
- `FriendshipSpecificationBuilderTest` -> delete (no longer needed)
- `FriendshipRepositoryTest` -> delete and replace with `FollowRepositoryTest`
- `FriendControllerGraphQlTest` -> delete and replace with `FollowControllerGraphQlTest`
- `BlockedUserContextTest` -> update to use `UserBlockRepository`
- `ChatRoomServiceImplTest` -> update for mutual follow gate
- `ChatMessageServiceImplTest` -> add test for `MutualFollowRequiredException` on DM send

---

## 13. Migration Strategy

Since CLAUDE.md states "Nothing is using this DB right now so always add changes to the V1 flyway":

1. Remove the `friendship` table DDL from `V1__initial_schema.sql`
2. Add `follow` and `user_block` table DDL to `V1__initial_schema.sql`
3. No migration script needed -- just update V1 in place

---

## 14. Files to Create/Modify/Delete

### Create
| File | Purpose |
|------|---------|
| `user/domain/Follow.java` | Follow entity |
| `user/domain/UserBlock.java` | UserBlock entity |
| `user/repository/FollowRepository.java` | Follow data access (includes batch count methods) |
| `user/repository/UserBlockRepository.java` | UserBlock data access |
| `user/service/FollowService.java` | Follow service interface (includes batchCountFollowers/batchCountFollowing) |
| `user/service/impl/FollowServiceImpl.java` | Follow service implementation |
| `user/service/dto/UnfollowResult.java` | Result record for unfollow with wasMutualFollow |
| `user/controller/FollowController.java` | GraphQL resolvers for follow |
| `user/controller/dto/FollowGraphQLDto.java` | Follow GraphQL DTO |
| `user/controller/dto/FollowUserInputGraphQLDto.java` | Input DTO |
| `user/controller/dto/FollowUserResponseGraphQLDto.java` | Response DTO (wraps UserGraphQLDto) |
| `user/controller/dto/UnfollowUserInputGraphQLDto.java` | Input DTO |
| `user/controller/dto/UnfollowUserResponseGraphQLDto.java` | Response DTO (wraps UserGraphQLDto + wasMutualFollow) |
| `user/controller/dto/RemoveFollowerInputGraphQLDto.java` | Input DTO |
| `user/controller/dto/RemoveFollowerResponseGraphQLDto.java` | Response DTO |
| `user/controller/converter/FollowToFollowGraphQLDto.java` | Converter |
| `user/exception/MutualFollowRequiredException.java` | New exception (in user module, not notification) |
| `notification/controller/dto/NewFollowerNotificationGraphQLDto.java` | Notification DTO |
| `core/service/FollowingActivityFeedService.java` | Renamed interface |
| `core/service/impl/FollowingActivityFeedServiceImpl.java` | Renamed implementation |
| `core/service/dto/ViewerFollowingPlayersResult.java` | Renamed result DTO |
| `core/controller/dto/ViewerFollowingPlayersGraphQLDto.java` | Renamed GraphQL DTO |
| `common/controller/dto/error/MutualFollowRequiredError.java` | New error DTO |

### Modify
| File | Change |
|------|--------|
| `resources/graphql/user.graphqls` | Replace friendship types with follow types; add `NewFollowerNotification` |
| `resources/graphql/schema.graphqls` | Replace queries/mutations; add `blockedUsers` query |
| `resources/graphql/game.graphqls` | Rename viewerFriendPlayers to viewerFollowingPlayers |
| `resources/graphql/chat.graphqls` | Add `canMessage: Boolean!` to `DirectMessageChatRoom`; update result unions |
| `resources/graphql/errors.graphqls` | Remove friendship errors, add follow errors; remove `NotFollowingError` |
| `resources/db/migration/V1__initial_schema.sql` | Replace friendship DDL |
| `common/notification/NotificationTemplate.java` | Replace templates |
| `user/service/BlockedUserContext.java` | Use UserBlockRepository |
| `notification/service/impl/ChatRoomServiceImpl.java` | Reorder createDirectMessage logic (existing DM check before mutual follow gate); add mutual follow gate for new DMs |
| `notification/service/impl/ChatMessageServiceImpl.java` | Add DM mutual follow gate on send (throw MutualFollowRequiredException, not AccessDeniedException) |
| `notification/controller/ChatRoomController.java` | Catch MutualFollowRequiredException in createDirectMessage and addChatRoomMember |
| `notification/controller/ChatMessageController.java` | Catch MutualFollowRequiredException in sendChatMessage |
| `notification/controller/NotificationController.java` | Update batch mappings |
| `notification/controller/converter/NotificationToNotificationGraphQLDto.java` | Update converter |
| `notification/controller/dto/DirectMessageChatRoomGraphQLDto.java` | Add memberUserIds field |
| `notification/controller/converter/DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto.java` | Populate memberUserIds from entity members |
| `notification/repository/ChatRoomMemberRepository.java` | Add findByChatRoomIdIn for batch member loading |
| `core/controller/FeedController.java` | Rename to use following feed |
| `core/controller/GameController.java` | Rename viewerFriendPlayers |
| `configuration/graphql/ResultUnionTypeResolverConfiguration.java` | Update unions (remove UserBlockedYouError from block unions, add UserNotFoundError to UnfollowUserResult) |

### Delete
| File | Reason |
|------|--------|
| `user/domain/Friendship.java` | Replaced by Follow + UserBlock |
| `user/domain/FriendshipStatus.java` | No longer needed |
| `user/repository/FriendshipRepository.java` | Replaced |
| `user/service/FriendshipService.java` | Replaced by FollowService |
| `user/service/impl/FriendshipServiceImpl.java` | Replaced |
| `user/service/impl/FriendshipSpecificationBuilder.java` | No longer needed |
| `user/controller/FriendController.java` | Replaced by FollowController |
| `user/controller/dto/FriendshipGraphQLDto.java` | Replaced |
| `user/controller/dto/FriendshipFilterInput.java` | Replaced |
| `user/controller/dto/FriendshipDirection.java` | Replaced |
| `user/controller/dto/SendFriendRequestInputGraphQLDto.java` | Replaced |
| `user/controller/dto/SendFriendRequestResponseGraphQLDto.java` | Replaced |
| `user/controller/dto/AcceptFriendRequestInputGraphQLDto.java` | Removed |
| `user/controller/dto/AcceptFriendRequestResponseGraphQLDto.java` | Removed |
| `user/controller/dto/DeclineFriendRequestInputGraphQLDto.java` | Removed |
| `user/controller/dto/DeclineFriendRequestResponseGraphQLDto.java` | Removed |
| `user/controller/dto/UnfriendRequestInputGraphQLDto.java` | Replaced |
| `user/controller/dto/UnfriendResponseGraphQLDto.java` | Replaced |
| `user/controller/dto/CancelFriendRequestInputGraphQLDto.java` | Removed |
| `user/controller/dto/CancelFriendRequestResponseGraphQLDto.java` | Removed |
| `user/controller/converter/FriendshipToFriendshipGraphQLDto.java` | Replaced |
| `user/exception/FriendshipAlreadyExistsException.java` | No longer needed |
| `user/exception/InvalidFriendshipStateException.java` | No longer needed |
| `common/controller/dto/error/FriendshipAlreadyExistsError.java` | Removed |
| `common/controller/dto/error/FriendRequestNotFoundError.java` | Removed |
| `common/controller/dto/error/InvalidFriendshipStateError.java` | Removed |
| `common/controller/dto/error/UserBlockedYouError.java` | Removed (mutual blocking allowed, no longer needed) |
| `notification/controller/dto/FriendRequestReceivedNotificationGraphQLDto.java` | Replaced |
| `notification/controller/dto/FriendRequestAcceptedNotificationGraphQLDto.java` | Removed |
| `core/service/FriendsActivityFeedService.java` | Renamed |
| `core/service/impl/FriendsActivityFeedServiceImpl.java` | Renamed |
| `core/service/dto/ViewerFriendPlayersResult.java` | Renamed |
| `core/controller/dto/ViewerFriendPlayersGraphQLDto.java` | Renamed |

---

## 15. Design Decisions and Trade-offs

### 15.1 Two tables vs. one table with type column

**Chosen**: Two separate tables (`follow` and `user_block`).
**Alternative**: Single `user_relationship` table with `type ENUM ('FOLLOW', 'BLOCK')`.

The two-table approach is cleaner because:
- Follow and block have different cardinality constraints (both users can follow each other = 2 rows; each user can independently block the other = 1 row per direction per table)
- Different query patterns (feeds query follow; auth checks query blocks)
- Simpler indexes and constraints per table
- No risk of accidentally leaking block information through follow queries

### 15.2 Counts on `User` type vs. separate query

**Chosen**: `followerCount` and `followingCount` as fields on `User` type.
**Alternative**: Separate top-level queries.

Fields on `User` are the standard pattern (Instagram, GitHub). They are cheap `COUNT(*)` queries with indexed columns. The batch count methods (`countFollowersByFollowingIdIn`, `countFollowingByFollowerIdIn`) ensure that when multiple users are loaded (e.g., search results, follower lists), only 2 queries are fired instead of 2N.

Note: we do NOT use `totalCount` on the FollowConnection (per CLAUDE.md convention). The counts are on the User type because they are profile-level data, not pagination metadata.

### 15.3 `mutualFollows` query for chat selector

**Chosen**: Dedicated `mutualFollows` query returning `UserConnection`.
**Alternative**: Client-side filtering of followers/following lists.

A dedicated query is better because:
- The client needs this for the chat selector and cannot easily compute it from two paginated lists
- Server can efficiently join `follow f1 JOIN follow f2 ON f1.follower_id = f2.following_id AND f1.following_id = f2.follower_id`
- Returns `UserConnection` (not `FollowConnection`) because the client does not need the follow metadata, just the users

### 15.4 DM gate: service layer vs. Cerbos

**Chosen**: Service layer enforcement.
**Alternative**: Cerbos policy with follow attributes.

Service layer is better because:
- The rule is conditional on room type (DMs only, not group chats)
- Cerbos would need the follow graph as resource attributes, which is expensive to compute per request
- The existing pattern for DM validation (block check) is already in the service layer
- Easier to test with unit tests

### 15.5 `wasMutualFollow` in unfollow response

**Chosen**: Include `wasMutualFollow: Boolean!` in `UnfollowUserResponse`.
**Alternative**: Client makes a separate query to check before unfollowing.

Including it in the response is better because:
- The service layer already knows this at unfollow time
- The client needs it to show the undo toast (only shown when mutual follow is broken)
- Saves an extra round trip
- No race condition between the check and the action

### 15.6 `followers` and `following` queries are public (not auth-required)

Both queries accept a `userId` parameter and return follow connections. They do not require authentication. This matches the Instagram model where follower/following lists are publicly visible. Blocked users are filtered server-side using `BlockedUserContext` (Review Issue #8).

### 15.7 `FollowUserResponse` returns `user` instead of `follow`

**Chosen**: `FollowUserResponse { user: User! }` -- returns the target user object.
**Alternative**: `FollowUserResponse { follow: Follow! }` -- returns the follow relationship entity.

Returning the `user` is better because:
- The frontend needs the target user's updated `followerCount`, `followingCount`, `viewerFollowsUser`, and `userFollowsViewer` after a follow/unfollow action to update the UI without a refetch
- These fields are batch-mapped on the `User` type, so the GraphQL engine resolves them automatically when the frontend requests them in the mutation selection
- The `Follow` entity does not carry counts or follow-state booleans -- the frontend would need a separate query to get those
- The same pattern is used for `UnfollowUserResponse`

### 15.8 `canMessage` as a server-side field on `DirectMessageChatRoom`

**Chosen**: Server-side `canMessage: Boolean!` field on `DirectMessageChatRoom`.
**Alternative**: Frontend derives it by checking mutual follow between the viewer and the other DM member.

Server-side is better because:
- Encapsulates the business rule in one place (if the rule changes, only the backend needs updating)
- Avoids the frontend needing to cross-reference follow data with chat room membership data
- Future-proofs against other messaging gates (e.g., premium features, rate limits)
- The backend already knows who the DM participants are and can check `areMutualFollows` efficiently

### 15.9 `blockedUsers` query returns only blocks initiated by the caller

The `blockedUsers` query only returns users that the authenticated caller has blocked, not users who have blocked the caller. This is intentional:
- Users should not know who has blocked them (privacy)
- The settings page "Blocked Users" list shows users you have chosen to block, with unblock actions
- `BlockedUserContext` (used internally for content filtering) still loads bidirectional blocks

### 15.10 Idempotent unfollow without `NotFollowingError` (Review Issue #5)

**Chosen**: Unfollow returns success with current state when not following.
**Alternative**: Return a `NotFollowingError` typed error.

Idempotent success is the correct pattern because:
- HTTP DELETE and similar "remove" operations are conventionally idempotent
- The frontend receives the target user's current `viewerFollowsUser: false` and `followerCount` regardless, which is all it needs to update the UI
- Eliminates a class of race conditions where the UI state is stale (e.g., user already unfollowed via another tab)
- Reduces client-side error handling complexity
- The `wasMutualFollow: false` value correctly signals that no mutual follow was broken

### 15.11 Mutual blocking allowed (Review Issue #4)

**Chosen**: Allow mutual blocking (A blocks B and B blocks A independently).
**Alternative**: Prevent blocking when the other user has already blocked you.

Allowing mutual blocking is correct because:
- The `user_block` table's per-direction unique index (`blocker_id, blocked_id`) structurally supports it
- `isEitherUserBlocked` is bidirectional and correctly filters all interactions regardless of one-way or two-way blocks
- Preventing mutual blocking introduces an asymmetry where the first blocker gains a permanent advantage
- Users may independently want to block each other (e.g., via a game participant list where the block button is accessible even after the other user blocked them)

### 15.12 `MutualFollowRequiredException` placement (Review Issue #10)

**Chosen**: `user/exception/MutualFollowRequiredException.java` in the user module.
**Alternative**: `notification/exception/MutualFollowRequiredException.java` in the notification module.

The user module is correct because:
- The exception represents a follow-model business rule, which is owned by the user module
- `FollowService` (user module) is the authority on mutual follow state
- The notification module already depends on the user module (not vice versa), so placing the exception in the user module avoids circular dependencies
- The user module's `user.service` package is a `@NamedInterface`, so notification module services can import and throw this exception
- Consistent with `SelfActionException` which is also in `user/exception/`

---

## 16. Frontend Integration Answers

This section documents answers to the 8 open questions from the frontend design (Section 12).

### Q1: `wasMutualFollow` on unfollow response

**Answer**: Yes. `UnfollowUserResponse` includes `wasMutualFollow: Boolean!`. The service layer checks `isFollowing(targetUserId, principal.id())` before deleting the follow row and passes this information up via the `UnfollowResult` record. This is already in the schema (section 6.6).

### Q2: `blockedUsers` query name and response shape

**Answer**: The query is named `blockedUsers` and returns `UserConnection!` (paginated). It only returns users the caller has blocked (not users who blocked the caller). The shape matches the frontend's design exactly:

```graphql
blockedUsers(first: Int, after: String, last: Int, before: String): UserConnection!
```

Each edge node is a `User` with `id`, `username`, `displayName`, and any other User fields the frontend requests. See section 6.4 for the schema and section 7.9 for the implementation.

### Q3: `canMessage` on `DirectMessageChatRoom`

**Answer**: Yes. `DirectMessageChatRoom` gains a `canMessage: Boolean!` field. It is resolved by a batch mapping (section 7.7) that checks mutual follow between the two DM participants using batch `filterFollowing`/`filterFollowers` calls (2 queries total regardless of how many DM rooms are loaded). The frontend should use this field rather than deriving it from follow state, for the reasons in section 15.8.

### Q4: Search results with `viewerFollowsUser` / `userFollowsViewer`

**Answer**: Yes, these fields are available on search results without any additional backend work. The `searchUsers` query already returns `UserConnection` whose nodes are `User` objects. Since `viewerFollowsUser` and `userFollowsViewer` are batch-mapped fields on the `User` type (section 7.2), they are automatically resolved whenever the frontend includes them in the query selection. They return `null` when unauthenticated (the batch mapping checks for `principal == null`).

### Q5: Block mutation response shape

**Answer**: `blockUser` returns `BlockUserResponse { userId: ID! }` on success. It no longer returns a `Friendship` object. The result union is:

```graphql
union BlockUserResult = BlockUserResponse | SelfActionError
```

`unblockUser` returns `UnblockUserResponse { userId: ID! }`. The result union is:

```graphql
union UnblockUserResult = UnblockUserResponse | BlockNotFoundError
```

Note: `UserBlockedYouError` has been removed from both unions since mutual blocking is now allowed (Review Issue #4).

### Q6: Follow/unfollow returning updated user fields

**Answer**: Yes. Both `FollowUserResponse` and `UnfollowUserResponse` return `user: User!` -- the target user object. Because `followerCount`, `followingCount`, `viewerFollowsUser`, and `userFollowsViewer` are batch-mapped fields on the `User` type, they are automatically resolved by the GraphQL engine when the frontend requests them in the mutation selection set. No special handling is needed. See section 7.8 for the controller implementation and section 15.7 for the design rationale.

The frontend mutation selection should look like:

```graphql
followUser(input: $input) {
  ... on FollowUserResponse {
    user {
      id
      viewerFollowsUser
      userFollowsViewer
      followerCount
      followingCount
    }
  }
  ... on Error { message }
}
```

### Q7: Notification type name

**Answer**: The exact GraphQL type name is `NewFollowerNotification`. The field name for the user who followed is `follower: User!`. This is defined in section 6.3:

```graphql
type NewFollowerNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    follower: User!
}
```

The `__typename` value will be `"NewFollowerNotification"`. The notification is published with template `NEW_FOLLOWER` and a `followerId` token in the token map. The `follower` field is resolved via a batch mapping on `NotificationController` (section 7.5).

### Q8: Feed query rename

**Answer**: Confirmed. The feed query is renamed from `friendsActivityFeed` to `followingActivityFeed`. The game field is renamed from `viewerFriendPlayers` to `viewerFollowingPlayers`. The types are renamed from `ViewerFriendPlayers` to `ViewerFollowingPlayers`. See sections 6.4 and 6.9.
