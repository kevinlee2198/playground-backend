# PR 5 Implementation Plan: Friendship & Blocking

## Overview

This PR adds `cancelFriendRequest`, `blockUser`, and `unblockUser` mutations, adds explicit
principal validation on existing friendship mutations, and updates the DM creation flow to check
block status rather than friendship status.

This PR depends on PR 1 (Foundation) but is independent of PRs 2-4.

---

## 1. Schema Changes

**File:** `src/main/resources/graphql/user.graphqls`

### 1a. New input/response types to add

```graphql
input CancelFriendRequestInput {
    """The user to whom the pending friend request was sent."""
    addresseeId: ID!
}

type CancelFriendRequestResponse {
    friendship: Friendship!
}

input BlockUserInput {
    userId: ID!
}

type BlockUserResponse {
    friendship: Friendship!
}

input UnblockUserInput {
    userId: ID!
}

type UnblockUserResponse {
    """
    The friendship relationship after unblocking, or null if there was no
    relationship to restore (e.g., there was no prior friendship).
    """
    friendship: Friendship
}
```

### 1b. New mutations to add to `schema.graphqls`

Add to the `Mutation` type in `src/main/resources/graphql/schema.graphqls`:

```graphql
"""
Cancel a pending friend request you sent.
Only the requester can cancel; only works on PENDING requests.
"""
cancelFriendRequest(input: CancelFriendRequestInput!): CancelFriendRequestResponse!

"""
Block a user.
Any logged-in user can block anyone. Works regardless of current
friendship status (friends, pending, no relationship).
The blocked record is stored with the caller as requester.
"""
blockUser(input: BlockUserInput!): BlockUserResponse!

"""
Unblock a user you previously blocked.
Only the person who initiated the block can unblock.
The other person is not notified.
"""
unblockUser(input: UnblockUserInput!): UnblockUserResponse!
```

Place these mutations after `unfriend` in the existing mutation list.

---

## 2. FriendshipService Interface Changes

**File:** `src/main/java/com/wilton/playground/user/service/FriendshipService.java`

### 2a. Add new method signatures

```java
/**
 * Cancel a pending friend request sent by the principal to the addressee.
 * Validates that the principal is the requester and the request is PENDING.
 * @param addresseeId the user to whom the pending request was sent
 * @param principal the current logged-in user (must be the requester)
 * @return the updated friendship relationship
 * @throws ResourceNotFoundException if no pending request exists from principal to addresseeId
 * @throws org.springframework.security.access.AccessDeniedException if principal is not the requester
 */
Friendship cancelFriendRequest(String addresseeId, PlaygroundPrincipal principal);

/**
 * Unblock a user that the principal has previously blocked.
 * Validates that the principal was the one who initiated the block.
 * @param blockedUserId the user to unblock
 * @param principal the current logged-in user (must be the blocker)
 * @return the friendship relationship after unblocking, or empty if the record was deleted
 * @throws ResourceNotFoundException if no BLOCKED record exists with principal as requester
 * @throws org.springframework.security.access.AccessDeniedException if principal is not the blocker
 */
Optional<Friendship> unblockUser(String blockedUserId, PlaygroundPrincipal principal);
```

### 2b. Rename `blockFriend` to `blockUser`

The existing `blockFriend` method name is inconsistent with the proposal scope. Rename it:

```java
// Before
Friendship blockFriend(String addresseeId, PlaygroundPrincipal principal);

// After
Friendship blockUser(String userId, PlaygroundPrincipal principal);
```

---

## 3. FriendshipServiceImpl Changes

**File:** `src/main/java/com/wilton/playground/user/service/impl/FriendshipServiceImpl.java`

### 3a. Add `cancelFriendRequest` implementation

This method must:

1. Look up the friendship where `requester_id = principal.id()` and `addressee_id = addresseeId`.
2. If not found, throw `ResourceNotFoundException("friend_request", "addressee", addresseeId)`.
3. If found but status is not PENDING, throw `AccessDeniedException` with a descriptive message
   (e.g., "Cannot cancel a friend request that is not PENDING").
4. Delete the friendship record entirely (consistent with `unfriend` - removes the row).
5. Return the friendship object (captured before deletion).

Signature:
```java
@Override
@Transactional
public Friendship cancelFriendRequest(String addresseeId, PlaygroundPrincipal principal)
```

Note on deletion vs. status update: Cancelling a pending request removes the record, because
leaving a DECLINED or CANCELLED status record would interfere with future friend requests (which
reuse the same row for DECLINED status). The unique index `friendship_requester_addressee_ux`
covers unordered pairs, so deleting and re-inserting works correctly.

### 3b. Add `unblockUser` implementation

This method must:

1. Look up the friendship where `requester_id = principal.id()` and `addressee_id = blockedUserId`
   and `friendship_status = BLOCKED`.
2. If not found, also check if a BLOCKED record exists with `requester_id = blockedUserId` and
   `addressee_id = principal.id()`. If that exists, throw `AccessDeniedException` with message
   "You cannot unblock a user who blocked you".
3. If no BLOCKED record exists in either direction, throw
   `ResourceNotFoundException("blocked_user", "userId", blockedUserId)`.
4. When the principal's outgoing BLOCKED record is found, delete the friendship row entirely.
   This fully removes the block; subsequent `sendFriendRequest` will create a new record.
5. Return `Optional.of(friendship)` with the deleted friendship captured before deletion.

Rationale for deleting the row: After unblocking there is no residual relationship. The user can
start fresh (send a friend request, etc.). This is consistent with the `unfriend` approach.

Signature:
```java
@Override
@Transactional
public Optional<Friendship> unblockUser(String blockedUserId, PlaygroundPrincipal principal)
```

### 3c. Rename `blockFriend` to `blockUser`

Update all references to `blockFriend` inside `FriendshipServiceImpl`:
- The `@Override` method declaration
- The private helper call `blockFriendshipAddressedToPrincipal` (keep the helper name or rename
  to `transferBlockToPrincipalPerspective` for clarity - either is acceptable)

### 3d. Add explicit principal validation to existing methods

#### `acceptFriendRequest`

After finding the friendship, validate that `principal.id()` is the addressee before processing.
The existing query already scopes by `addressee_id = principal.id()`, but add an explicit guard
as defensive programming:

```java
if (!existingFriendship.getAddressee().getId().equals(principal.id())) {
    throw new AccessDeniedException(
        "Only the addressee of a friend request can accept it");
}
```

Place this check immediately after the `friendshipOptional.isEmpty()` guard, before the switch.

#### `declineFriendRequest`

Same as accept - add the explicit guard:

```java
if (!existingFriendship.getAddressee().getId().equals(principal.id())) {
    throw new AccessDeniedException(
        "Only the addressee of a friend request can decline it");
}
```

#### `unfriend`

The current implementation uses a bidirectional query
(`findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId`) which correctly allows either
party to unfriend. No additional principal validation is needed because the query itself is
already scoped to rows where the principal is either requester or addressee.

However, add a guard that if `addresseeId.equals(principal.id())`, throw
`IllegalArgumentException("Cannot unfriend yourself")` to prevent a no-op self-unfriend.

#### `cancelFriendRequest` (new - covered above in 3a)

The lookup query `findByRequesterIdAndAddresseeId(principal.id(), addresseeId)` already ensures
the principal is the requester. The explicit validation is implicit in the query key structure.

---

## 4. FriendshipRepository Changes

**File:** `src/main/java/com/wilton/playground/user/repository/FriendshipRepository.java`

Add the following derived query method to support the `unblockUser` implementation:

```java
Optional<Friendship> findByRequesterIdAndAddresseeIdAndFriendshipStatus(
        String requesterId, String addresseeId, FriendshipStatus friendshipStatus);
```

This method is needed to find a BLOCKED record in a specific direction (principal as requester).

Also used to distinguish "you blocked them" vs "they blocked you" in `unblockUser`.

---

## 5. Controller DTO Changes

**File location:** `src/main/java/com/wilton/playground/user/controller/dto/`

All DTOs are records following the existing pattern.

### 5a. New input DTOs

**`CancelFriendRequestInputGraphQLDto.java`**
```java
package com.wilton.playground.user.controller.dto;

import jakarta.validation.constraints.NotEmpty;

public record CancelFriendRequestInputGraphQLDto(@NotEmpty String addresseeId) {}
```

**`BlockUserInputGraphQLDto.java`**
```java
package com.wilton.playground.user.controller.dto;

import jakarta.validation.constraints.NotEmpty;

public record BlockUserInputGraphQLDto(@NotEmpty String userId) {}
```

**`UnblockUserInputGraphQLDto.java`**
```java
package com.wilton.playground.user.controller.dto;

import jakarta.validation.constraints.NotEmpty;

public record UnblockUserInputGraphQLDto(@NotEmpty String userId) {}
```

### 5b. New response DTOs

**`CancelFriendRequestResponseGraphQLDto.java`**
```java
package com.wilton.playground.user.controller.dto;

public class CancelFriendRequestResponseGraphQLDto {
    private FriendshipGraphQLDto friendship;

    public FriendshipGraphQLDto getFriendship() {
        return friendship;
    }

    public void setFriendship(FriendshipGraphQLDto friendship) {
        this.friendship = friendship;
    }
}
```

**`BlockUserResponseGraphQLDto.java`**
```java
package com.wilton.playground.user.controller.dto;

public class BlockUserResponseGraphQLDto {
    private FriendshipGraphQLDto friendship;

    public FriendshipGraphQLDto getFriendship() {
        return friendship;
    }

    public void setFriendship(FriendshipGraphQLDto friendship) {
        this.friendship = friendship;
    }
}
```

**`UnblockUserResponseGraphQLDto.java`**
```java
package com.wilton.playground.user.controller.dto;

public class UnblockUserResponseGraphQLDto {
    private FriendshipGraphQLDto friendship;

    public FriendshipGraphQLDto getFriendship() {
        return friendship;
    }

    public void setFriendship(FriendshipGraphQLDto friendship) {
        this.friendship = friendship;
    }
}
```

Note: `UnblockUserResponseGraphQLDto.friendship` is nullable (no `@NotNull`), matching the
GraphQL schema where `friendship: Friendship` (nullable) because the row is deleted on unblock.
However the returned value will always be populated (the record captured before deletion). The
nullable field is kept for schema consistency with `UnfriendResponse`.

---

## 6. FriendController Changes

**File:** `src/main/java/com/wilton/playground/user/controller/FriendController.java`

### 6a. New imports to add

```java
import com.wilton.playground.user.controller.dto.CancelFriendRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.CancelFriendRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.BlockUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.BlockUserResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UnblockUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UnblockUserResponseGraphQLDto;
```

### 6b. New mutation resolver methods

Add after the `unfriend` method:

**`cancelFriendRequest`**
```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public CancelFriendRequestResponseGraphQLDto cancelFriendRequest(
        @Argument CancelFriendRequestInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    Friendship friendship = friendshipService.cancelFriendRequest(input.addresseeId(), principal);
    CancelFriendRequestResponseGraphQLDto response = new CancelFriendRequestResponseGraphQLDto();
    response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class));
    return response;
}
```

**`blockUser`**
```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public BlockUserResponseGraphQLDto blockUser(
        @Argument BlockUserInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    Friendship friendship = friendshipService.blockUser(input.userId(), principal);
    BlockUserResponseGraphQLDto response = new BlockUserResponseGraphQLDto();
    response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class));
    return response;
}
```

**`unblockUser`**
```java
@PreAuthorize("isAuthenticated()")
@MutationMapping
public UnblockUserResponseGraphQLDto unblockUser(
        @Argument UnblockUserInputGraphQLDto input,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    Optional<Friendship> deletedFriendship = friendshipService.unblockUser(input.userId(), principal);
    UnblockUserResponseGraphQLDto response = new UnblockUserResponseGraphQLDto();
    deletedFriendship.ifPresent(friendship ->
            response.setFriendship(conversionService.convert(friendship, FriendshipGraphQLDto.class)));
    return response;
}
```

### 6c. Update reference from `blockFriend` to `blockUser`

If any prior controller code called `blockFriend`, update to `blockUser`. Currently `blockFriend`
is only declared in the service interface and not yet wired into any controller mutation, so this
is a net-new wiring.

---

## 7. DM Creation Changes

**File:** `src/main/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImpl.java`

### 7a. Current behavior (to be changed)

`filterUsersFromCreateChatRoomRequest` currently:
- Loads all friendship records between the principal and the candidate members
- Excludes any user whose friendship status is `BLOCKED`
- Allows users with no friendship record at all

This means: users with no friendship relationship are allowed (correct, DMs no longer require
friendship), but the BLOCKED check is present.

### 7b. Problem with current implementation for DMs

The current logic (`friendship.getFriendshipStatus() != FriendshipStatus.BLOCKED`) already
correctly prevents DMs when either party has blocked the other. However, the `blockFriend`
implementation stores the block with the **blocker as requester**. This means:

- If principal blocks User B: record has `requester = principal`, `addressee = B`, `status = BLOCKED`
- If User B blocks principal: record has `requester = B`, `addressee = principal`, `status = BLOCKED`

The bidirectional query in `getFriendships(Set<String>...)` using
`findByRequesterIdAndAddresseeIdInOrAddresseeIdAndRequesterIdIn` covers both directions, so the
current logic already catches both "I blocked them" and "they blocked me" cases.

### 7c. Required change: remove the friendship requirement for DMs

Currently `createDirectMessage` calls `filterUsersFromCreateChatRoomRequest`, which fetches
friendship records and filters based on them. The comment at line 180 says "maybe move this to
a cerbos call". The filtering logic correctly allows no-relationship users but blocks BLOCKED ones.

The DM-specific validation should be extracted into a dedicated private method
`validateCanCreateDirectMessage(String otherUserId, PlaygroundPrincipal principal)` that:

1. Queries for a friendship record between the two users (either direction).
2. If a BLOCKED record exists in either direction, throw `AccessDeniedException` with message
   "Cannot create direct message: one of the users has blocked the other".
3. If no BLOCKED record exists (including the case of no relationship at all), proceed.

This replaces the call to `filterUsersFromCreateChatRoomRequest` inside `createDirectMessage`
with a targeted block check, making the intent explicit. The group chat creation path
(`createGroupChat`) continues to use `filterUsersFromCreateChatRoomRequest`.

**New method signature in `ChatRoomServiceImpl`:**
```java
private void validateCanCreateDirectMessage(String otherUserId, PlaygroundPrincipal principal)
```

**Logic:**
```
// Use the existing bidirectional query
Optional<Friendship> friendship = friendshipRepository
    .findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
        principal.id(), otherUserId, otherUserId, principal.id());

friendship.ifPresent(f -> {
    if (f.getFriendshipStatus() == FriendshipStatus.BLOCKED) {
        throw new AccessDeniedException(
            "Cannot create direct message: one of the users has blocked the other");
    }
});
```

**Update `createDirectMessage` to use this:**
```java
@Override
@Transactional
public DirectMessageChatRoom createDirectMessage(
        CreateDirectMessageRequest request, PlaygroundPrincipal principal) {
    canUserPerformActionStrict(
            permissionService, principal, CHAT_ROOM_RESOURCE_NAME, null, PlaygroundResourceAction.CREATE);

    String otherUserId = request.getUserId();

    // Check that neither user has blocked the other
    validateCanCreateDirectMessage(otherUserId, principal);

    // Idempotent: return existing DM if one exists
    Optional<DirectMessageChatRoom> existingDm = findDirectMessageBetweenUsers(principal.id(), otherUserId);
    if (existingDm.isPresent()) {
        return existingDm.get();
    }

    DirectMessageChatRoom chatRoom = new DirectMessageChatRoom();
    DirectMessageChatRoom savedChatRoom = chatRoomRepository.save(chatRoom);

    createChatRoomMember(savedChatRoom, ChatRoomRole.OWNER, principal.id());
    createChatRoomMember(savedChatRoom, ChatRoomRole.MEMBER, otherUserId);
    return savedChatRoom;
}
```

Note: `ChatRoomServiceImpl` already has access to `friendshipService` (injected via constructor).
The `validateCanCreateDirectMessage` method should use `friendshipRepository` directly for a
targeted query rather than going through `FriendshipService.getFriendships(Set)` which does
pagination. Add `friendshipRepository` from the `user` module. However, since `ChatRoomServiceImpl`
is in the `notification` module and `FriendshipRepository` is in the `user` module, the cross-module
access must go through the `FriendshipService` interface.

The cleanest option is to add a new method to `FriendshipService`:

```java
/**
 * Check whether either user has blocked the other.
 * @param userId1 first user
 * @param userId2 second user
 * @return true if a BLOCKED record exists in either direction
 */
boolean isEitherUserBlocked(String userId1, String userId2);
```

Implement in `FriendshipServiceImpl`:
```java
@Override
@Transactional(readOnly = true)
public boolean isEitherUserBlocked(String userId1, String userId2) {
    return friendshipRepository
        .findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
            userId1, userId2, userId2, userId1)
        .map(f -> f.getFriendshipStatus() == FriendshipStatus.BLOCKED)
        .orElse(false);
}
```

Then `validateCanCreateDirectMessage` in `ChatRoomServiceImpl` calls `friendshipService.isEitherUserBlocked(...)`.

---

## 8. Block Semantics: Understanding the Unique Index Constraint

The database has:
```sql
CREATE UNIQUE INDEX friendship_requester_addressee_ux ON friendship
    (LEAST(requester_id, addressee_id), GREATEST(requester_id, addressee_id));
```

This means there can be at most one row per unordered pair of users. This is the existing
design. The `blockFriend` (soon `blockUser`) implementation correctly handles this:

- If a row already exists with `requester = principal` → update status to BLOCKED in-place
- If a row exists with `requester = otherUser` → flip requester/addressee and update
  (`blockFriendshipAddressedToPrincipal`), which calls `createAndSaveFriendship` reusing the
  same entity but swapping requester/addressee. This effectively mutates the row.
- If no row exists → create a new row

The `unblockUser` implementation must handle the case where the BLOCKED record has
`requester = principal.id()` (which is the invariant: the blocker is always the requester
after `blockUser` runs).

After `blockUser`, the convention is:
- `requester` = the user who initiated the block
- `addressee` = the user who was blocked
- `status` = BLOCKED

This convention must be maintained because `unblockUser` relies on it.

---

## 9. Error Handling Summary

| Scenario | Exception type | Message |
|---|---|---|
| `cancelFriendRequest`: no pending request found | `ResourceNotFoundException` | `friend_request not found with addressee : '<id>'` |
| `cancelFriendRequest`: request exists but not PENDING | `AccessDeniedException` | `"Cannot cancel a friend request that is not PENDING"` |
| `acceptFriendRequest`: caller is not the addressee | `AccessDeniedException` | `"Only the addressee of a friend request can accept it"` |
| `declineFriendRequest`: caller is not the addressee | `AccessDeniedException` | `"Only the addressee of a friend request can decline it"` |
| `unblockUser`: no block record found (neither direction) | `ResourceNotFoundException` | `blocked_user not found with userId : '<id>'` |
| `unblockUser`: caller is the one who was blocked (not the blocker) | `AccessDeniedException` | `"You cannot unblock a user who blocked you"` |
| `createDirectMessage`: either user has blocked the other | `AccessDeniedException` | `"Cannot create direct message: one of the users has blocked the other"` |

`AccessDeniedException` is already handled in `GraphQLExceptionAdvice` and maps to GraphQL
`FORBIDDEN`. `ResourceNotFoundException` maps to `NOT_FOUND`.

---

## 10. File-by-File Change Summary

| File | Change type | Description |
|---|---|---|
| `src/main/resources/graphql/user.graphqls` | Add | `CancelFriendRequestInput`, `CancelFriendRequestResponse`, `BlockUserInput`, `BlockUserResponse`, `UnblockUserInput`, `UnblockUserResponse` |
| `src/main/resources/graphql/schema.graphqls` | Add | `cancelFriendRequest`, `blockUser`, `unblockUser` mutations |
| `src/main/java/.../user/service/FriendshipService.java` | Modify | Add `cancelFriendRequest`, `unblockUser`; rename `blockFriend` to `blockUser`; add `isEitherUserBlocked` |
| `src/main/java/.../user/service/impl/FriendshipServiceImpl.java` | Modify | Implement new methods; add principal validation to `acceptFriendRequest` and `declineFriendRequest`; rename `blockFriend` to `blockUser` |
| `src/main/java/.../user/repository/FriendshipRepository.java` | Modify | Add `findByRequesterIdAndAddresseeIdAndFriendshipStatus` |
| `src/main/java/.../user/controller/FriendController.java` | Modify | Add `cancelFriendRequest`, `blockUser`, `unblockUser` resolver methods |
| `src/main/java/.../user/controller/dto/CancelFriendRequestInputGraphQLDto.java` | New | Record DTO |
| `src/main/java/.../user/controller/dto/CancelFriendRequestResponseGraphQLDto.java` | New | Response DTO |
| `src/main/java/.../user/controller/dto/BlockUserInputGraphQLDto.java` | New | Record DTO |
| `src/main/java/.../user/controller/dto/BlockUserResponseGraphQLDto.java` | New | Response DTO |
| `src/main/java/.../user/controller/dto/UnblockUserInputGraphQLDto.java` | New | Record DTO |
| `src/main/java/.../user/controller/dto/UnblockUserResponseGraphQLDto.java` | New | Response DTO |
| `src/main/java/.../notification/service/impl/ChatRoomServiceImpl.java` | Modify | Replace friendship check in `createDirectMessage` with targeted block check via `friendshipService.isEitherUserBlocked` |

No database migrations are required. The existing `friendship` table and `friendship_status` column
already support `BLOCKED` status and the schema is already correct. No new columns, tables, or
sequences are needed.

---

## 11. Testing Approach

Tests should be written in `src/test/java/com/wilton/playground/`.

### 11a. Unit tests for FriendshipServiceImpl

**File:** `src/test/java/com/wilton/playground/user/service/impl/FriendshipServiceImplTest.java`

Use Mockito to mock `FriendshipRepository`, `PlaygroundUserService`, and `NotificationService`.

Test cases for `cancelFriendRequest`:
- Cancels a PENDING request successfully, deletes the row
- Throws `ResourceNotFoundException` when no pending request from principal exists
- Throws `AccessDeniedException` when the request exists but is not in PENDING status (e.g., ACCEPTED)

Test cases for `unblockUser`:
- Unblocks a user the principal has blocked (record with `requester = principal`)
- Throws `ResourceNotFoundException` when no block record exists in either direction
- Throws `AccessDeniedException` when the BLOCKED record has `requester = otherUser`
  (i.e., the other user blocked the principal)

Test cases for principal validation additions:
- `acceptFriendRequest`: throws `AccessDeniedException` when principal is not the addressee
  (defensive test; the query filter makes this unreachable in practice without mocking)
- `declineFriendRequest`: throws `AccessDeniedException` when principal is not the addressee

Test cases for `isEitherUserBlocked`:
- Returns `true` when block record exists with user1 as requester
- Returns `true` when block record exists with user2 as requester
- Returns `false` when no record exists
- Returns `false` when a record exists with ACCEPTED status

### 11b. Unit tests for ChatRoomServiceImpl DM block check

**File:** `src/test/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImplTest.java`

Test cases for `createDirectMessage`:
- Creates DM successfully when no block relationship exists
- Creates DM successfully when an ACCEPTED friendship exists
- Throws `AccessDeniedException` when principal has blocked the other user
- Throws `AccessDeniedException` when the other user has blocked the principal
- Returns existing DM idempotently when DM already exists (and no block)

### 11c. Integration test (optional, lower priority)

**File:** `src/test/java/com/wilton/playground/PlaygroundApplicationTests.java` or a dedicated
`FriendshipIntegrationTest.java` using `@SpringBootTest`.

Integration tests would exercise the full stack through the GraphQL endpoint using
`@AutoConfigureHttpGraphQlTester` or `WebTestClient`, covering the new mutations end-to-end
with a real database (Testcontainers or the local Postgres in the `local` profile).

Given the project currently has very few integration tests (only `PlaygroundApplicationTests` which
is a smoke test), integration tests for this PR are optional. Prioritize the unit tests in 11a and
11b.
