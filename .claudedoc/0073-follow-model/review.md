# Adversarial Review: Follow Model (Backend)

**Reviewer**: Adversarial Reviewer Agent
**Design document**: `.claudedoc/0077-follow-model/design.md`
**Requirements**: `.claudedoc/0077-follow-model/requirements.md`

---

## Critical Issues

### 1. `canMessage` batch mapping cannot resolve DM member IDs from DTO (CRITICAL, Confidence: 95%)

**Problem:** Section 7.7 proposes a `@BatchMapping(typeName = "DirectMessageChatRoom", field = "canMessage")` that calls `getOtherDmMemberId(room, principal.id())` on a `ChatRoomGraphQLDto`. However, `ChatRoomGraphQLDto` (and its subclass `DirectMessageChatRoomGraphQLDto`) contains only `id`, `createdDate`, and `lastModifiedDate`. There is no member data on the DTO. Members are resolved via a separate `@SchemaMapping(typeName = "ChatRoom", field = "members")` and are not available to the batch mapping.

**Files inspected:**
- `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/ChatRoomGraphQLDto.java` (lines 5-33: only `id`, `createdDate`, `lastModifiedDate`)
- `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/dto/DirectMessageChatRoomGraphQLDto.java` (empty subclass)
- `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/controller/ChatRoomController.java` (lines 113-133: members resolved by `@SchemaMapping`, not stored on DTO)

**Impact:** The `canMessage` field will fail at runtime. The batch mapping has no way to determine the other DM participant. This blocks a core requirement (FR-3.3).

**Fix:** The batch mapping needs to load members from the database using the chat room IDs. Options:
1. Query `ChatRoomMemberRepository.findByChatRoomIdIn(roomIds, ...)` to batch-load all members for all DM rooms, then extract the other user ID per room. This keeps the batch mapping efficient.
2. Alternatively, enrich `DirectMessageChatRoomGraphQLDto` with member user IDs during the conversion step (the converter has access to the `DirectMessageChatRoom` entity which has `getMembers()`). This is simpler but couples DTO construction to member loading. Given that `DirectMessageChatRoom.getMembers()` is eagerly fetchable from the entity's `@OneToMany` (it's already loaded in the domain), option 2 is cleaner.

---

### 2. Race condition: `followUser` TOCTOU between block-check and follow-insert (CRITICAL, Confidence: 85%)

**Problem:** In `followUser()` (Section 5.2), steps 2-4 are:
1. Check block: `isEitherUserBlocked` (read)
2. Check existing follow (read)
3. Create and save follow (write)

Between step 2 and step 4, a concurrent `blockUser()` call from the target user could:
- Delete any existing follows (which there aren't yet)
- Create a `UserBlock` row

The `followUser()` call then proceeds to create a follow to a user who has just blocked the principal. The unique index on `follow` won't prevent this because the block and follow are in separate tables.

**Impact:** A blocked user could end up with a follow relationship to the user who blocked them, violating a core safety invariant. They would also receive a spurious "New Follower" notification.

**Fix:** Add a database-level check or recheck inside the same transaction after the follow is saved:
1. **Best approach**: After saving the follow row, re-check `isEitherUserBlocked(principal.id(), targetUserId)` within the same `@Transactional` boundary. If a block now exists, delete the follow and throw `AccessDeniedException`. Since both operations are in the same serializable-consistency transaction, at least one of the concurrent transactions will see the other's write (depending on isolation level).
2. **Stronger approach**: Use `SELECT ... FOR UPDATE` or advisory locks on the user pair to serialize follow/block operations between the same two users. This is heavier but guarantees correctness regardless of isolation level.
3. **Pragmatic approach**: Accept the tiny race window. In practice, the user who blocked will not see the follower (blocked users are filtered everywhere), and the follow row is inert. Document this as a known tradeoff. This is acceptable if the window is truly tiny and the blocked user's experience is unaffected.

---

### 3. `followerCount` / `followingCount` batch mappings will issue N+1 COUNT queries (CRITICAL, Confidence: 90%)

**Problem:** Section 7.1 lists `followerCount` and `followingCount` as batch mappings on the `User` type. The repository only provides `countByFollowingId(String)` and `countByFollowerId(String)` -- single-user count methods. A batch mapping receives a list of `UserGraphQLDto` objects, but to get counts, it must call these single-user count methods in a loop, resulting in N+1 queries.

The design claims "The batch mapping approach means we can batch multiple user count queries efficiently" (Section 15.2) but does not define any batch count repository method.

**Impact:** On a page that displays multiple users (search results, follower lists), each user triggers two separate `COUNT(*)` queries. A page showing 20 users fires 40 additional queries. This is a significant performance regression, especially for the activity feed which loads multiple game cards, each with `viewerFollowingPlayers` (which are `Player` objects linked to `User` objects).

**Fix:** Add batch count repository methods:
```java
// In FollowRepository:
@Query("SELECT f.followingId, COUNT(f) FROM Follow f WHERE f.followingId IN :userIds GROUP BY f.followingId")
List<Object[]> countFollowersByFollowingIdIn(@Param("userIds") Set<String> userIds);

@Query("SELECT f.followerId, COUNT(f) FROM Follow f WHERE f.followerId IN :userIds GROUP BY f.followerId")
List<Object[]> countFollowingByFollowerIdIn(@Param("userIds") Set<String> userIds);
```
These require `@Query` annotations (the logic cannot be expressed via derived method names), which is acceptable per CLAUDE.md: "Only use `@Query` when the derived query cannot express the logic (e.g., native SQL, complex joins, aggregations)." Aggregations qualify.

The batch mapping then becomes a single query per type, returning a `Map<String, Long>` that maps user IDs to counts.

---

## High Issues

### 4. `blockUser` design step 2 is redundant and prevents a valid UX flow (HIGH, Confidence: 80%)

**Problem:** Section 5.2 `blockUser()` step 2 says: "Check if target has already blocked the principal -- if so, throw `AccessDeniedException`". This prevents A from blocking B when B has already blocked A.

With the new separate `user_block` table, mutual blocking is now structurally possible (each direction gets its own row). The design explicitly notes this as a benefit in Section 2.4: "What if both users try to block each other? Only one row can exist. Separating follow and block removes these problems entirely."

But then the service logic reintroduces the same restriction. If B blocks A, and then A independently wants to block B (e.g., A knows B blocked them because B disappeared from their view), A cannot do so. While A cannot see B's profile (so they can't reach the block button in the normal flow), there could be other surfaces where block is accessible (e.g., a chat room member list, a game participant list, or a future API consumer).

**Impact:** Inconsistency between the stated table-design benefit ("each is independent") and the service-layer restriction that reimplements the old single-row limitation. Not a bug today, but a design contradiction that will confuse future maintainers.

**Fix:** Either:
1. Allow mutual blocking (remove step 2 from `blockUser`). The `isEitherUserBlocked` check is already bidirectional, so all downstream filtering works correctly whether the block is one-way or two-way.
2. Keep the restriction but remove the claim in Section 2.4 that the new table structure fixes the mutual-block problem. Document why mutual blocking is intentionally prevented.

---

### 5. `unfollowUser` returns `UnfollowUserResponse` (success type) even when not following (HIGH, Confidence: 90%)

**Problem:** Section 7.8 shows the `unfollowUser` controller:
```java
Optional<UnfollowResult> result = followService.unfollowUser(input.userId(), principal);
if (result.isEmpty()) {
    // Not following -- still return success with current state
    PlaygroundUser targetUser = playgroundUserService.getUserStrict(input.userId(), principal);
    UserGraphQLDto userDto = conversionService.convert(targetUser, UserGraphQLDto.class);
    return new UnfollowUserResponseGraphQLDto(userDto, false);
}
```

When the user is not following the target, this returns a success response. Meanwhile, the GraphQL schema defines `NotFollowingError` (Section 6.6) but the `UnfollowUserResult` union does NOT include it:
```graphql
union UnfollowUserResult = UnfollowUserResponse | SelfActionError
```

The `NotFollowingError` type is defined but never referenced in any union.

**Impact:** The `NotFollowingError` type is dead code. More importantly, the "success on not-following" behavior is potentially confusing: the frontend might show an undo toast for `wasMutualFollow: false` thinking an unfollow actually happened, when nothing changed. This is a minor UX inconsistency but a clear design smell -- a defined error type should be used or removed.

**Fix:** Either:
1. Add `NotFollowingError` to the `UnfollowUserResult` union and return it when `result.isEmpty()`. This gives the frontend explicit signal that nothing happened.
2. Remove `NotFollowingError` from the schema entirely and keep the idempotent success behavior (which is a valid design choice -- unfollow is idempotent like follow). But document this choice explicitly.

---

### 6. `sendChatMessage` DM gate: design says to throw `AccessDeniedException` but schema uses `MutualFollowRequiredError` (HIGH, Confidence: 92%)

**Problem:** Section 5.5 says: "For direct message rooms, add a check in `ChatMessageServiceImpl.sendChatMessage`: before sending, verify mutual follow between the two DM participants. If not mutual follows, throw `AccessDeniedException` with message 'You can no longer send messages to this person'."

But Section 6.6 updates the `SendChatMessageResult` union to include `MutualFollowRequiredError`. The `ChatMessageController` would need to catch a `MutualFollowRequiredException` (not `AccessDeniedException`) and map it to `MutualFollowRequiredError`. If the service throws `AccessDeniedException`, the Spring Security framework will intercept it and return a generic FORBIDDEN error instead of the typed union error.

**Files inspected:**
- `/home/kevinlee/workspace/playground/playground-backend/src/main/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImpl.java` (line 193-226: `sendChatMessage` currently uses Cerbos and throws `AccessDeniedException` for auth failures, which Spring handles as FORBIDDEN)

**Impact:** The frontend will receive a generic FORBIDDEN error instead of the typed `MutualFollowRequiredError`, making it impossible to show the correct UI message ("You can no longer send messages to this person" vs. a generic permission error).

**Fix:** The service should throw `MutualFollowRequiredException` (not `AccessDeniedException`). The controller should catch `MutualFollowRequiredException` and return `MutualFollowRequiredError`. This is consistent with how `DirectMessageNotAllowedException` is handled in the chat module.

---

### 7. `createDirectMessage` idempotency breaks with new mutual-follow gate (HIGH, Confidence: 85%)

**Problem:** The current `createDirectMessage` is idempotent -- if a DM already exists between the two users, it returns the existing one (line 184 of `ChatRoomServiceImpl.java`). The design (Section 5.5) adds a mutual-follow check to `createDirectMessage`.

The idempotency check happens AFTER the mutual-follow validation:
1. Check block (existing)
2. **New: Check mutual follow** (throws if not mutual follows)
3. Check existing DM (return if found)

This means if User A and User B are mutual follows, create a DM, then A unfollows B, A can no longer call `createDirectMessage` to get the existing DM room. The frontend uses `createDirectMessage` as an "open or create DM" mutation. With the new gate, the frontend cannot retrieve an existing DM room after the mutual follow breaks.

**Impact:** The frontend loses the ability to navigate to an existing DM conversation when the mutual follow is broken. Per FR-3.3, the DM room should remain visible and history should be readable, but the mutation to navigate to it will throw an error.

**Fix:** The mutual-follow check should only apply to *new* DM creation, not to returning an existing DM. Restructure the logic:
1. Check for existing DM first. If found, return it (regardless of follow state).
2. Only check mutual follow for new DM creation.

---

## Medium Issues

### 8. `followers` and `following` queries do not filter out blocked users (MEDIUM, Confidence: 80%)

**Problem:** Section 15.6 states that `followers` and `following` queries are public and "Blocked users are filtered server-side using `BlockedUserContext`." However, Section 5.1 `getFollowers` and `getFollowing` do not mention any block filtering -- they delegate directly to `FollowRepository` window queries.

The `BlockedUserContext` is typically injected as a `@ContextValue` in the GraphQL context and used by controllers. But the design does not show how `BlockedUserContext` filtering is applied to the follower/following lists.

**Impact:** A blocked user could appear in a user's follower or following list. This is a privacy violation -- if User A blocks User B, User B should not appear in A's follower list, and A should not appear in B's follower list (from B's perspective, A's profile should be invisible).

**Fix:** Add `BlockedUserContext` filtering in the service or controller layer. Either:
1. Accept `BlockedUserContext` as a parameter in `getFollowers`/`getFollowing` and filter the results.
2. Add block-aware repository methods that exclude users in the block list.

Note: The `follow` table contains `follower_id` and `following_id` which are user IDs. After fetching the window, filter out any `Follow` rows where the "other" user ID is in `blockedUserContext.getBlockedUserIds()`.

---

### 9. `canMessage` loop in batch mapping is N+1 for mutual follow checks (MEDIUM, Confidence: 88%)

**Problem:** Section 7.7 shows the `canMessage` batch mapping iterating over DM rooms and calling `followService.areMutualFollows(principal.id(), otherUserId)` per room. The `areMutualFollows` method calls `isFollowing` twice (one per direction), making it 2N queries for N DM rooms.

The design acknowledges this ("This could be optimized with a batch mutual-follow check") but dismisses it ("the typical use case is a single DM room detail view"). However, the `chatRooms` query returns ALL chat rooms for the user. If a user has 50 DM rooms and the frontend queries `chatRooms { ... on DirectMessageChatRoom { canMessage } }`, this fires 100 follow-check queries.

**Impact:** Performance degradation on the chat room list page, which is a high-traffic page.

**Fix:** Implement a batch mutual-follow check. Given that the viewer is always one side of the check:
```java
Set<String> otherUserIds = /* extract from all DM rooms */;
Set<String> viewerFollows = followService.filterFollowing(principal.id(), otherUserIds);
Set<String> followViewer = followService.filterFollowers(principal.id(), otherUserIds);
// canMessage = viewerFollows.contains(otherUserId) && followViewer.contains(otherUserId)
```
This reduces 2N queries to 2 queries regardless of N.

---

### 10. `MutualFollowRequiredException` package placement is in the wrong module (MEDIUM, Confidence: 85%)

**Problem:** Section 14 (Files to Create) places `MutualFollowRequiredException` in `notification/exception/`. This exception is about a follow-model business rule, which belongs to the `user` module. The `notification` module should not own exceptions about follow relationships.

Furthermore, `FollowService` (in the `user` module) may need to throw this exception, but it would create a circular dependency if the exception lived in `notification`.

**Impact:** Incorrect module boundary. Violates Spring Modulith's module separation. The `user` module would need to depend on `notification` to throw this exception, but `notification` already depends on `user`.

**Fix:** Place `MutualFollowRequiredException` in `user/exception/` alongside `SelfActionException`. The chat services in the `notification` module can catch and re-throw it, or the exception can flow through naturally since the `user.service` package is a `@NamedInterface` (visible to other modules).

---

### 11. `removeFollower` and `unfollowUser` do not validate self-action (MEDIUM, Confidence: 75%)

**Problem:** `followUser` validates self-follow (step 1: throw `SelfActionException`), but `removeFollower` (Section 5.2) does not check if the caller is trying to remove themselves as a follower. Similarly, `unfollowUser` catches `SelfActionException` from the service according to the controller code (Section 7.8), but the service implementation (Section 5.2) does not mention a self-check.

The `UnfollowUserResult` union includes `SelfActionError`, implying the service should throw `SelfActionException`, but the implementation steps don't include this validation.

**Impact:** A user could call `unfollowUser(userId: <ownId>)` and either get an unhelpful error or a misleading success response instead of a clear `SelfActionError`.

**Fix:** Add self-action validation as step 1 in both `unfollowUser` and `removeFollower`:
```java
if (targetUserId.equals(principal.id())) {
    throw new SelfActionException("Cannot unfollow yourself");
}
```

---

### 12. `UnfollowUserResult` union does not include `UserNotFoundError` (MEDIUM, Confidence: 80%)

**Problem:** Section 7.8 shows `unfollowUser` calling `playgroundUserService.getUserStrict(input.userId(), principal)` when the user is not being followed. `getUserStrict` throws `ResourceNotFoundException` if the user does not exist. But the controller does not catch `ResourceNotFoundException`, and the union does not include `UserNotFoundError`:
```graphql
union UnfollowUserResult = UnfollowUserResponse | SelfActionError
```

**Impact:** If a client calls `unfollowUser` with a non-existent user ID, a `ResourceNotFoundException` will propagate as an unhandled exception, resulting in a generic server error rather than a typed `UserNotFoundError`.

**Fix:** Either:
1. Add `UserNotFoundError` to the `UnfollowUserResult` union and handle `ResourceNotFoundException` in the controller.
2. Remove the `getUserStrict` call for the not-following case and return a success response without loading the user (since the unfollow is a no-op anyway, the "current state" approach is questionable).

---

## Summary

| # | Issue | Severity | Confidence | Impact |
|---|-------|----------|------------|--------|
| 1 | `canMessage` batch mapping cannot access DM member IDs from DTO | Critical | 95% | Runtime crash on `canMessage` field resolution |
| 2 | TOCTOU race between block-check and follow-insert in `followUser` | Critical | 85% | Blocked user can create follow relationship |
| 3 | `followerCount`/`followingCount` batch mappings fire N+1 COUNT queries | Critical | 90% | 40+ extra queries on pages with multiple users |
| 4 | `blockUser` step 2 prevents mutual blocking, contradicting table design rationale | High | 80% | Design inconsistency; limits future flexibility |
| 5 | `NotFollowingError` defined but unused; unfollow returns success on no-op | High | 90% | Dead schema type; ambiguous client behavior |
| 6 | `sendChatMessage` DM gate throws wrong exception type for union resolution | High | 92% | Frontend receives generic FORBIDDEN instead of typed error |
| 7 | `createDirectMessage` mutual-follow gate blocks access to existing DMs | High | 85% | Users cannot navigate to existing DM after follow break |
| 8 | `followers`/`following` queries do not filter blocked users | Medium | 80% | Blocked users visible in follower lists |
| 9 | `canMessage` batch mapping is N+1 for mutual follow checks | Medium | 88% | Performance degradation on chat room list |
| 10 | `MutualFollowRequiredException` in wrong module (`notification` vs `user`) | Medium | 85% | Modulith boundary violation |
| 11 | `removeFollower`/`unfollowUser` missing self-action validation | Medium | 75% | Misleading error on self-action |
| 12 | `UnfollowUserResult` union missing `UserNotFoundError` | Medium | 80% | Unhandled exception on non-existent user |

---

## Recommended Fixes

### For Critical Issue 1 (`canMessage` member access)

Enrich `DirectMessageChatRoomGraphQLDto` during conversion to include member user IDs:

```java
// In DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto converter:
public DirectMessageChatRoomGraphQLDto convert(DirectMessageChatRoom source) {
    DirectMessageChatRoomGraphQLDto dto = new DirectMessageChatRoomGraphQLDto();
    dto.setId(source.getId());
    dto.setCreatedDate(source.getCreatedDate());
    dto.setLastModifiedDate(source.getLastModifiedDate());
    // Store member user IDs for canMessage resolution
    dto.setMemberUserIds(source.getMembers().stream()
            .map(m -> m.getUser().getId())
            .collect(Collectors.toSet()));
    return dto;
}
```

Then the batch mapping can extract the other user ID from the DTO's `memberUserIds`.

### For Critical Issue 3 (N+1 counts)

Add batch count methods to `FollowRepository` using `@Query` annotations (justified by CLAUDE.md for aggregation queries), then use them in the batch mappings to resolve all counts in two queries (one for follower counts, one for following counts).

### For High Issue 6 (wrong exception type)

In `ChatMessageServiceImpl.sendChatMessage`, add the mutual-follow check **before** the Cerbos permission check:
```java
if (chatRoom instanceof DirectMessageChatRoom) {
    String otherUserId = /* extract from members */;
    if (!followService.areMutualFollows(principal.id(), otherUserId)) {
        throw new MutualFollowRequiredException("You can no longer send messages to this person");
    }
}
```

In `ChatMessageController`, catch `MutualFollowRequiredException` and return `MutualFollowRequiredError`.

### For High Issue 7 (existing DM access blocked)

Reorder the logic in `createDirectMessage`:
```java
// 1. Check for existing DM first (regardless of follow state)
Optional<DirectMessageChatRoom> existingDm = findDirectMessageBetweenUsers(principal.id(), otherUserId);
if (existingDm.isPresent()) {
    return existingDm.get();
}

// 2. Only validate mutual follow for new DM creation
if (friendshipService.isEitherUserBlocked(principal.id(), otherUserId)) {
    throw new AccessDeniedException("...");
}
if (!followService.areMutualFollows(principal.id(), otherUserId)) {
    throw new MutualFollowRequiredException("...");
}

// 3. Create new DM
```
