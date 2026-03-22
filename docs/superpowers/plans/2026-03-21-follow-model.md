# Follow Model Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the bilateral friendship model with a unidirectional follow model (Instagram/Strava style) across database, domain, service, GraphQL, notifications, feed, chat, and tests.

**Architecture:** Two new tables (`follow` and `user_block`) replace the single `friendship` table. `FollowService` replaces `FriendshipService` with simpler unidirectional logic. Follow is instant (no approval), mutual follow is implicit (both follow each other), and DM messaging is gated behind mutual follows. All friendship-related code is deleted.

**Tech Stack:** Java 25, Spring Boot 4, Spring Data JPA, Spring GraphQL, PostgreSQL 18, JUnit 5 + Mockito, Testcontainers, AssertJ

---

## Reference Documents

- **Requirements:** `.claudedoc/0073-follow-model/requirements.md`
- **Design:** `.claudedoc/0073-follow-model/design.md`
- **Adversarial Review:** `.claudedoc/0073-follow-model/review.md`

These three documents contain the complete specification. Read them in full before starting any task.

---

## File Map

### Files to Create

| # | File | Purpose |
|---|------|---------|
| 1 | `src/main/java/com/wilton/playground/user/domain/Follow.java` | Follow JPA entity |
| 2 | `src/main/java/com/wilton/playground/user/domain/UserBlock.java` | UserBlock JPA entity |
| 3 | `src/main/java/com/wilton/playground/user/repository/FollowRepository.java` | Follow data access with batch count `@Query` methods |
| 4 | `src/main/java/com/wilton/playground/user/repository/UserBlockRepository.java` | UserBlock data access |
| 5 | `src/main/java/com/wilton/playground/user/service/FollowService.java` | Follow service interface |
| 6 | `src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java` | Follow service implementation |
| 7 | `src/main/java/com/wilton/playground/user/service/dto/UnfollowResult.java` | Result record for unfollow |
| 8 | `src/main/java/com/wilton/playground/user/controller/FollowController.java` | GraphQL resolvers for follow queries, mutations, batch mappings |
| 9 | `src/main/java/com/wilton/playground/user/controller/dto/FollowGraphQLDto.java` | Follow GraphQL DTO |
| 10 | `src/main/java/com/wilton/playground/user/controller/dto/FollowUserInputGraphQLDto.java` | Input DTO |
| 11 | `src/main/java/com/wilton/playground/user/controller/dto/FollowUserResponseGraphQLDto.java` | Response DTO wrapping UserGraphQLDto |
| 12 | `src/main/java/com/wilton/playground/user/controller/dto/UnfollowUserInputGraphQLDto.java` | Input DTO |
| 13 | `src/main/java/com/wilton/playground/user/controller/dto/UnfollowUserResponseGraphQLDto.java` | Response DTO wrapping UserGraphQLDto + wasMutualFollow |
| 14 | `src/main/java/com/wilton/playground/user/controller/dto/RemoveFollowerInputGraphQLDto.java` | Input DTO |
| 15 | `src/main/java/com/wilton/playground/user/controller/dto/RemoveFollowerResponseGraphQLDto.java` | Response DTO |
| 16 | `src/main/java/com/wilton/playground/user/controller/converter/FollowToFollowGraphQLDto.java` | Entity-to-DTO converter |
| 17 | `src/main/java/com/wilton/playground/user/exception/MutualFollowRequiredException.java` | Exception for DM gate |
| 18 | `src/main/java/com/wilton/playground/notification/controller/dto/NewFollowerNotificationGraphQLDto.java` | Notification DTO |
| 19 | `src/main/java/com/wilton/playground/common/controller/dto/error/MutualFollowRequiredError.java` | Error DTO for union |
| 21 | `src/main/java/com/wilton/playground/core/service/FollowingActivityFeedService.java` | Renamed feed service interface |
| 22 | `src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java` | Renamed feed service impl with updated SQL |
| 23 | `src/main/java/com/wilton/playground/core/service/dto/ViewerFollowingPlayersResult.java` | Renamed result DTO |
| 24 | `src/main/java/com/wilton/playground/core/controller/dto/ViewerFollowingPlayersGraphQLDto.java` | Renamed GraphQL DTO |
| 25 | `src/test/java/com/wilton/playground/user/service/impl/FollowServiceImplTest.java` | Service unit tests |
| 26 | `src/test/java/com/wilton/playground/user/controller/FollowControllerGraphQlTest.java` | Controller GraphQL tests |
| 27 | `src/test/java/com/wilton/playground/integration/FollowIntegrationTest.java` | Integration tests |
| 28a | `src/test/java/com/wilton/playground/user/repository/FollowRepositoryTest.java` | Repository data JPA tests |

### Files to Modify

| # | File | Change |
|---|------|--------|
| 28 | `src/main/resources/db/migration/V1__initial_schema.sql` | Drop `friendship` DDL, add `follow` + `user_block` DDL |
| 29 | `src/main/resources/graphql/user.graphqls` | Replace friendship types/enums with follow types, add `NewFollowerNotification`, update `User` type fields |
| 30 | `src/main/resources/graphql/schema.graphqls` | Replace friendship queries/mutations with follow queries/mutations |
| 31 | `src/main/resources/graphql/game.graphqls` | Rename `viewerFriendPlayers` to `viewerFollowingPlayers`, rename `ViewerFriendPlayers` to `ViewerFollowingPlayers` |
| 32 | `src/main/resources/graphql/chat.graphqls` | Add `canMessage: Boolean!` to `DirectMessageChatRoom`, update result unions with `MutualFollowRequiredError` |
| 33 | `src/main/resources/graphql/errors.graphqls` | Remove friendship errors, add `MutualFollowRequiredError` and `AlreadyBlockedError` |
| 34 | `src/main/java/com/wilton/playground/common/notification/NotificationTemplate.java` | Replace `FRIEND_REQUEST_RECEIVED`/`FRIEND_REQUEST_ACCEPTED` with `NEW_FOLLOWER` |
| 35 | `src/main/java/com/wilton/playground/user/service/BlockedUserContext.java` | Use `UserBlockRepository` instead of `FriendshipRepository` |
| 36 | `src/main/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImpl.java` | Use `FollowService`, reorder `createDirectMessage`, add mutual follow gate |
| 37 | `src/main/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImpl.java` | Add DM mutual follow gate throwing `MutualFollowRequiredException` |
| 38 | `src/main/java/com/wilton/playground/notification/controller/ChatRoomController.java` | Catch `MutualFollowRequiredException` in `createDirectMessage` and `addChatRoomMember` |
| 39 | `src/main/java/com/wilton/playground/notification/controller/ChatMessageController.java` | Catch `MutualFollowRequiredException` in `sendChatMessage` |
| 40 | `src/main/java/com/wilton/playground/notification/controller/dto/DirectMessageChatRoomGraphQLDto.java` | Add `memberUserIds` field |
| 41 | `src/main/java/com/wilton/playground/notification/controller/converter/DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto.java` | Populate `memberUserIds` from entity members |
| 42 | `src/main/java/com/wilton/playground/notification/repository/ChatRoomMemberRepository.java` | Add `findByChatRoomIdIn` method |
| 43 | `src/main/java/com/wilton/playground/notification/controller/NotificationController.java` | Replace friend request batch mappings with `follower` batch mapping |
| 44 | `src/main/java/com/wilton/playground/notification/controller/converter/NotificationToNotificationGraphQLDto.java` | Replace friendship notification cases with `NEW_FOLLOWER` |
| 45 | `src/main/java/com/wilton/playground/core/controller/FeedController.java` | Rename to use `FollowingActivityFeedService`, rename query to `followingActivityFeed` |
| 46 | `src/main/java/com/wilton/playground/core/controller/GameController.java` | Rename `viewerFriendPlayers` batch mapping to `viewerFollowingPlayers` |
| 47 | `src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java` | Remove friendship unions, add follow unions, update chat/block unions |
| 48 | `src/main/java/com/wilton/playground/user/controller/dto/BlockUserResponseGraphQLDto.java` | Change from wrapping `FriendshipGraphQLDto` to wrapping `userId` |
| 49 | `src/main/java/com/wilton/playground/user/controller/dto/UnblockUserResponseGraphQLDto.java` | Change from wrapping `FriendshipGraphQLDto` to wrapping `userId` |
| 50a | `src/test/java/com/wilton/playground/user/service/BlockedUserContextTest.java` | Update to use `UserBlockRepository` instead of `FriendshipRepository` |
| 50b | `src/test/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImplTest.java` | Update for mutual follow gate, replace `FriendshipService` with `FollowService` |
| 50c | `src/test/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImplTest.java` | Add test for `MutualFollowRequiredException` on DM send |
| 50d | `src/test/java/com/wilton/playground/integration/FeedIntegrationTest.java` | Update to use `followUser` mutations instead of `sendFriendRequest`/`acceptFriendRequest` |

### Files to Delete

| # | File |
|---|------|
| 50 | `src/main/java/com/wilton/playground/user/domain/Friendship.java` |
| 51 | `src/main/java/com/wilton/playground/user/domain/FriendshipStatus.java` |
| 52 | `src/main/java/com/wilton/playground/user/repository/FriendshipRepository.java` |
| 53 | `src/main/java/com/wilton/playground/user/service/FriendshipService.java` |
| 54 | `src/main/java/com/wilton/playground/user/service/impl/FriendshipServiceImpl.java` |
| 55 | `src/main/java/com/wilton/playground/user/service/impl/FriendshipSpecificationBuilder.java` |
| 56 | `src/main/java/com/wilton/playground/user/controller/FriendController.java` |
| 57 | `src/main/java/com/wilton/playground/user/controller/dto/FriendshipGraphQLDto.java` |
| 58 | `src/main/java/com/wilton/playground/user/controller/dto/FriendshipFilterInput.java` |
| 59 | `src/main/java/com/wilton/playground/user/controller/dto/FriendshipDirection.java` |
| 60 | `src/main/java/com/wilton/playground/user/controller/dto/SendFriendRequestInputGraphQLDto.java` |
| 61 | `src/main/java/com/wilton/playground/user/controller/dto/SendFriendRequestResponseGraphQLDto.java` |
| 62 | `src/main/java/com/wilton/playground/user/controller/dto/AcceptFriendRequestInputGraphQLDto.java` |
| 63 | `src/main/java/com/wilton/playground/user/controller/dto/AcceptFriendRequestResponseGraphQLDto.java` |
| 64 | `src/main/java/com/wilton/playground/user/controller/dto/DeclineFriendRequestInputGraphQLDto.java` |
| 65 | `src/main/java/com/wilton/playground/user/controller/dto/DeclineFriendRequestResponseGraphQLDto.java` |
| 66 | `src/main/java/com/wilton/playground/user/controller/dto/UnfriendRequestInputGraphQLDto.java` |
| 67 | `src/main/java/com/wilton/playground/user/controller/dto/UnfriendResponseGraphQLDto.java` |
| 68 | `src/main/java/com/wilton/playground/user/controller/dto/CancelFriendRequestInputGraphQLDto.java` |
| 69 | `src/main/java/com/wilton/playground/user/controller/dto/CancelFriendRequestResponseGraphQLDto.java` |
| 70 | `src/main/java/com/wilton/playground/user/controller/converter/FriendshipToFriendshipGraphQLDto.java` |
| 71 | `src/main/java/com/wilton/playground/user/exception/FriendshipAlreadyExistsException.java` |
| 72 | `src/main/java/com/wilton/playground/user/exception/InvalidFriendshipStateException.java` |
| 73 | `src/main/java/com/wilton/playground/common/controller/dto/error/FriendshipAlreadyExistsError.java` |
| 74 | `src/main/java/com/wilton/playground/common/controller/dto/error/FriendRequestNotFoundError.java` |
| 75 | `src/main/java/com/wilton/playground/common/controller/dto/error/InvalidFriendshipStateError.java` |
| 76 | `src/main/java/com/wilton/playground/common/controller/dto/error/UserBlockedYouError.java` |
| 77 | `src/main/java/com/wilton/playground/notification/controller/dto/FriendRequestReceivedNotificationGraphQLDto.java` |
| 78 | `src/main/java/com/wilton/playground/notification/controller/dto/FriendRequestAcceptedNotificationGraphQLDto.java` |
| 79 | `src/main/java/com/wilton/playground/core/service/FriendsActivityFeedService.java` |
| 80 | `src/main/java/com/wilton/playground/core/service/impl/FriendsActivityFeedServiceImpl.java` |
| 81 | `src/main/java/com/wilton/playground/core/service/dto/ViewerFriendPlayersResult.java` |
| 82 | `src/main/java/com/wilton/playground/core/controller/dto/ViewerFriendPlayersGraphQLDto.java` |
| 83 | `src/test/java/com/wilton/playground/integration/FriendshipIntegrationTest.java` |
| 84 | `src/test/java/com/wilton/playground/user/service/impl/FriendshipServiceImplTest.java` |
| 85 | `src/test/java/com/wilton/playground/user/repository/FriendshipRepositoryTest.java` |
| 86 | `src/test/java/com/wilton/playground/user/service/impl/FriendshipSpecificationBuilderTest.java` |
| 87 | `src/test/java/com/wilton/playground/user/controller/FriendControllerGraphQlTest.java` |

---

## Key Patterns (for implementers)

Read the design document sections referenced in each task. Additionally:

- **Constructor injection**: All Spring beans use `@Autowired` on the constructor
- **Converters**: Implement `org.springframework.core.convert.converter.Converter<S, T>`, annotated `@Component`
- **Error handling**: Mutations return `Object`, catch domain exceptions, return error record DTOs. Record class name minus "GraphQLDto" suffix must match the GraphQL type name exactly (e.g., `MutualFollowRequiredError` Java record -> `MutualFollowRequiredError` GraphQL type)
- **Batch mappings**: Use `HashMap` (not `Collectors.toMap`) when values can be null. Extract IDs into a `Set`, make batch service call, build result map
- **Nullable fields**: Store nullable types as fields, return `Optional.ofNullable()` from getters
- **Input DTOs**: Records with `@NotEmpty` on `String` fields, `@NotNull` on others
- **Imports**: Never use `*` imports
- **Base entity**: `Follow` and `UserBlock` extend `AbstractTimestampEntity<Long>` (not `AbstractAuditingEntity`) since these have no `createdBy`/`lastModifiedBy` semantics
- **Tests**: Unit tests use `MockitoAnnotations.openMocks(this)` + manual constructor injection. GraphQL tests extend `AbstractGraphQlTest`. Integration tests extend `AbstractIntegrationTest`
- **@Skill `springboot-verification`**: Run after each task to verify build + format + tests pass

---

## Tasks

### Task 1: Database Schema — Replace `friendship` with `follow` + `user_block`

**Reference:** Design doc sections 2.1–2.4

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`

- [ ] **Step 1: Read the current V1 migration**

Read `src/main/resources/db/migration/V1__initial_schema.sql` and locate the `friendship` table DDL, its sequence, and all indexes.

- [ ] **Step 2: Replace `friendship` DDL with `follow` and `user_block` DDL**

Remove from V1:
- `CREATE SEQUENCE friendship_seq ...`
- `CREATE TABLE friendship ...`
- All friendship indexes (`friendship_requester_status_idx`, `friendship_addressee_status_idx`, `friendship_status_idx`, `friendship_requester_addressee_ux`)

Add to V1 (in the same position where friendship was):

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

CREATE UNIQUE INDEX follow_follower_following_ux ON follow (follower_id, following_id);
CREATE INDEX follow_following_id_idx ON follow (following_id);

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

CREATE UNIQUE INDEX user_block_blocker_blocked_ux ON user_block (blocker_id, blocked_id);
CREATE INDEX user_block_blocked_id_idx ON user_block (blocked_id);
```

- [ ] **Step 3: Commit**

```
feat(user): replace friendship table with follow + user_block tables
```

---

### Task 2: Domain Entities — `Follow` and `UserBlock`

**Reference:** Design doc section 3

**Files:**
- Create: `src/main/java/com/wilton/playground/user/domain/Follow.java`
- Create: `src/main/java/com/wilton/playground/user/domain/UserBlock.java`

- [ ] **Step 1: Read existing entity for patterns**

Read `src/main/java/com/wilton/playground/user/domain/Friendship.java` to understand the entity pattern (annotations, sequences, relationships, base class). Also read `src/main/java/com/wilton/playground/common/domain/AbstractTimestampEntity.java`.

- [ ] **Step 2: Create `Follow` entity**

```java
@Entity
@Table(name = "follow")
public class Follow extends AbstractTimestampEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "follow_seq_gen")
    @SequenceGenerator(name = "follow_seq_gen", sequenceName = "follow_seq", allocationSize = 50)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "follower_id", nullable = false)
    private PlaygroundUser follower;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "following_id", nullable = false)
    private PlaygroundUser following;

    // getId(), getters, setters
}
```

Match the annotation style from `Friendship.java` exactly (same imports, same `@Entity`, `@Table`, `@SequenceGenerator` pattern).

- [ ] **Step 3: Create `UserBlock` entity**

Same pattern as `Follow`:
- Table: `user_block`
- Sequence: `user_block_seq`
- Fields: `blocker` (PlaygroundUser), `blocked` (PlaygroundUser)

- [ ] **Step 4: Commit**

```
feat(user): add Follow and UserBlock JPA entities
```

---

### Task 3: Repositories — `FollowRepository` and `UserBlockRepository`

**Reference:** Design doc sections 4.1–4.3

**Files:**
- Create: `src/main/java/com/wilton/playground/user/repository/FollowRepository.java`
- Create: `src/main/java/com/wilton/playground/user/repository/UserBlockRepository.java`
- Modify: `src/main/java/com/wilton/playground/notification/repository/ChatRoomMemberRepository.java`

- [ ] **Step 1: Read existing repository for patterns**

Read `src/main/java/com/wilton/playground/user/repository/FriendshipRepository.java` and `src/main/java/com/wilton/playground/notification/repository/ChatRoomMemberRepository.java`.

- [ ] **Step 2: Create `FollowRepository`**

```java
public interface FollowRepository extends JpaRepository<Follow, Long> {
    Optional<Follow> findByFollowerIdAndFollowingId(String followerId, String followingId);
    boolean existsByFollowerIdAndFollowingId(String followerId, String followingId);
    Window<Follow> findByFollowingId(String followingId, ScrollPosition position, Limit limit, Sort sort);
    Window<Follow> findByFollowerId(String followerId, ScrollPosition position, Limit limit, Sort sort);
    long countByFollowingId(String followingId);
    long countByFollowerId(String followerId);

    @Query("SELECT f.following.id, COUNT(f) FROM Follow f WHERE f.following.id IN :userIds GROUP BY f.following.id")
    List<Object[]> countFollowersByFollowingIdIn(@Param("userIds") Set<String> userIds);

    @Query("SELECT f.follower.id, COUNT(f) FROM Follow f WHERE f.follower.id IN :userIds GROUP BY f.follower.id")
    List<Object[]> countFollowingByFollowerIdIn(@Param("userIds") Set<String> userIds);

    void deleteByFollowerIdAndFollowingId(String followerId, String followingId);
    void deleteByFollowerIdAndFollowingIdOrFollowerIdAndFollowingId(
            String followerId1, String followingId1, String followerId2, String followingId2);
    List<Follow> findByFollowerIdAndFollowingIdIn(String followerId, Set<String> followingIds);
    List<Follow> findByFollowingIdAndFollowerIdIn(String followingId, Set<String> followerIds);
}
```

- [ ] **Step 3: Create `UserBlockRepository`**

```java
public interface UserBlockRepository extends JpaRepository<UserBlock, Long> {
    Optional<UserBlock> findByBlockerIdAndBlockedId(String blockerId, String blockedId);
    boolean existsByBlockerIdAndBlockedId(String blockerId, String blockedId);
    boolean existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
            String blockerId1, String blockedId1, String blockerId2, String blockedId2);
    Window<UserBlock> findByBlockerId(String blockerId, ScrollPosition position, Limit limit, Sort sort);
    Window<UserBlock> findByBlockerIdOrBlockedId(
            String blockerId, String blockedId, ScrollPosition position, Limit limit, Sort sort);
    void deleteByBlockerIdAndBlockedId(String blockerId, String blockedId);
}
```

- [ ] **Step 4: Add `findByChatRoomIdIn` to `ChatRoomMemberRepository`**

Add this method to the existing interface:
```java
List<ChatRoomMember> findByChatRoomIdIn(Set<Long> chatRoomIds);
```

- [ ] **Step 5: Commit**

```
feat(user): add FollowRepository and UserBlockRepository
```

---

### Task 4: Service Interface, DTOs, and Exception

**Reference:** Design doc sections 5.1, 5.1.1, and section 14

**Files:**
- Create: `src/main/java/com/wilton/playground/user/service/FollowService.java`
- Create: `src/main/java/com/wilton/playground/user/service/dto/UnfollowResult.java`
- Create: `src/main/java/com/wilton/playground/user/exception/MutualFollowRequiredException.java`

- [ ] **Step 1: Create `UnfollowResult` record**

```java
package com.wilton.playground.user.service.dto;

import com.wilton.playground.user.domain.Follow;

public record UnfollowResult(Follow deletedFollow, boolean wasMutualFollow) {}
```

- [ ] **Step 2: Create `MutualFollowRequiredException`**

```java
package com.wilton.playground.user.exception;

public class MutualFollowRequiredException extends RuntimeException {
    public MutualFollowRequiredException(String message) {
        super(message);
    }
}
```

Look at `SelfActionException.java` in the same package for the exact pattern.

- [ ] **Step 3: Create `FollowService` interface**

Use the design doc section 5.1 as a starting point for all method signatures:
- `followUser`, `unfollowUser`, `removeFollower`
- `getFollowers`, `getFollowing`, `getMutualFollows`, `getBlockedUsers`
- `countFollowers`, `countFollowing`, `batchCountFollowers`, `batchCountFollowing`
- `isFollowing`, `filterFollowing`, `filterFollowers`, `areMutualFollows`
- `blockUser`, `unblockUser`, `isEitherUserBlocked`

**Important override for review issue #8:** The design doc's Section 5.1 interface declares `PlaygroundPrincipal principal` as the third parameter on `getFollowers` and `getFollowing`, but the controller code (Section 7.10) passes `BlockedUserContext`. Use `BlockedUserContext` as the third parameter instead of `PlaygroundPrincipal`:
```java
Window<Follow> getFollowers(String userId, Scrollable scrollable, BlockedUserContext blockedUserContext);
Window<Follow> getFollowing(String userId, Scrollable scrollable, BlockedUserContext blockedUserContext);
```
This allows the service to filter out blocked users from the results (the controller obtains `BlockedUserContext` from `@ContextValue`).

- [ ] **Step 4: Commit**

```
feat(user): add FollowService interface and supporting types
```

---

### Task 5: `FollowServiceImpl` — Follow/Unfollow/RemoveFollower

**Reference:** Design doc sections 5.2 (followUser, unfollowUser, removeFollower)

**Files:**
- Create: `src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java`
- Create: `src/test/java/com/wilton/playground/user/service/impl/FollowServiceImplTest.java`

- [ ] **Step 1: Write failing tests for `followUser`**

Test cases (each in its own `@Test` method inside a `@Nested class FollowUser`):
1. Self-follow throws `SelfActionException`
2. Target user not found throws `ResourceNotFoundException`
3. Either user blocked throws `AccessDeniedException`
4. Already following returns existing follow (idempotent)
5. Successful follow creates and saves follow, publishes `NEW_FOLLOWER` notification
6. TOCTOU: If block appears between check and save, follow is deleted and `AccessDeniedException` is thrown

Use `MockitoAnnotations.openMocks(this)` + manual constructor injection.

- [ ] **Step 2: Implement `followUser`**

Follow the design doc section 5.2 `followUser` steps 1-7 exactly, including the TOCTOU re-check after save (step 6).

- [ ] **Step 3: Run tests to verify they pass**

Run: `./gradlew test --tests "com.wilton.playground.user.service.impl.FollowServiceImplTest"`

- [ ] **Step 4: Write failing tests for `unfollowUser`**

Test cases (`@Nested class UnfollowUser`):
1. Self-unfollow throws `SelfActionException`
2. Target user not found throws `ResourceNotFoundException`
3. Not following returns `Optional.empty()`
4. Following but not mutual — returns result with `wasMutualFollow=false`
5. Mutual follow — returns result with `wasMutualFollow=true`

- [ ] **Step 5: Implement `unfollowUser`**

Follow design doc steps 1-8.

- [ ] **Step 6: Write failing tests for `removeFollower`**

Test cases (`@Nested class RemoveFollower`):
1. Self-remove throws `SelfActionException`
2. Not a follower returns `Optional.empty()`
3. Successful removal deletes follow

- [ ] **Step 7: Implement `removeFollower`**

- [ ] **Step 8: Run all tests**

Run: `./gradlew test --tests "com.wilton.playground.user.service.impl.FollowServiceImplTest"`

- [ ] **Step 9: Commit**

```
feat(user): implement follow/unfollow/removeFollower in FollowServiceImpl
```

---

### Task 6: `FollowServiceImpl` — Block/Unblock + Query Methods

**Reference:** Design doc sections 5.2 (blockUser, unblockUser, getFollowers, getFollowing, getBlockedUsers, getMutualFollows, batch methods)

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java`
- Modify: `src/test/java/com/wilton/playground/user/service/impl/FollowServiceImplTest.java`

- [ ] **Step 1: Write failing tests for `blockUser`**

Test cases (`@Nested class BlockUser`):
1. Self-block throws `SelfActionException`
2. Successful block deletes follows in both directions, creates `UserBlock`
3. Already blocked returns existing block (idempotent)
4. Mutual blocking is allowed (other user already blocked principal)

- [ ] **Step 2: Implement `blockUser`**

Follow design doc steps. No step 2 check (mutual blocking allowed per review issue #4).

- [ ] **Step 3: Write failing tests for `unblockUser`**

Test cases (`@Nested class UnblockUser`):
1. Block not found throws `ResourceNotFoundException`
2. Successful unblock deletes block

- [ ] **Step 4: Implement `unblockUser`**

- [ ] **Step 5: Write tests for query + batch methods**

Test `isFollowing`, `areMutualFollows`, `filterFollowing`, `filterFollowers`, `batchCountFollowers`, `batchCountFollowing`, `isEitherUserBlocked`. Test `getFollowers`/`getFollowing` with `BlockedUserContext` filtering.

- [ ] **Step 6: Implement all remaining service methods**

- `isFollowing` — delegates to `existsByFollowerIdAndFollowingId`
- `areMutualFollows` — calls `isFollowing` both directions
- `filterFollowing` — queries `findByFollowerIdAndFollowingIdIn`, extracts following IDs
- `filterFollowers` — queries `findByFollowingIdAndFollowerIdIn`, extracts follower IDs
- `batchCountFollowers/batchCountFollowing` — queries repository, converts `List<Object[]>` to `Map<String, Long>`
- `getFollowers/getFollowing` — delegates to repository, filters out blocked user IDs from `BlockedUserContext`
- `getMutualFollows` — get users the principal follows, filter for those who follow back (or use a custom approach)
- `getBlockedUsers` — delegates to `UserBlockRepository.findByBlockerId`
- `isEitherUserBlocked` — delegates to `UserBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId`
- `countFollowers/countFollowing` — delegates to repository count methods

- [ ] **Step 7: Run all tests**

- [ ] **Step 8: Commit**

```
feat(user): implement block/unblock and query methods in FollowServiceImpl
```

---

### Task 7: `BlockedUserContext` — Switch to `UserBlockRepository`

**Reference:** Design doc section 5.3

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/BlockedUserContext.java`

- [ ] **Step 1: Read current `BlockedUserContext`**

Read `src/main/java/com/wilton/playground/user/service/BlockedUserContext.java` to understand the lazy-loading pattern.

- [ ] **Step 2: Update to use `UserBlockRepository`**

Replace the `FriendshipRepository` dependency with `UserBlockRepository`. Update the constructor and `loadBlockedUserIds()` method:
- Query `UserBlockRepository.findByBlockerIdOrBlockedId(principalId, principalId, position, limit, sort)`
- Extract the "other" user ID from each `UserBlock` row (if `blocker.id == principalId`, take `blocked.id`, and vice versa)
- Paginate through all results the same way as before

- [ ] **Step 3: Commit**

```
refactor(user): update BlockedUserContext to use UserBlockRepository
```

---

### Task 8: GraphQL Schema Changes

**Reference:** Design doc sections 6.1–6.9

**Files:**
- Modify: `src/main/resources/graphql/user.graphqls`
- Modify: `src/main/resources/graphql/schema.graphqls`
- Modify: `src/main/resources/graphql/game.graphqls`
- Modify: `src/main/resources/graphql/chat.graphqls`
- Modify: `src/main/resources/graphql/errors.graphqls`

- [ ] **Step 1: Read all five `.graphqls` files**

- [ ] **Step 2: Update `user.graphqls`**

**Remove** all of:
- `FriendshipStatus` enum, `FriendshipDirection` enum
- `Friendship` type, `FriendshipEdge`, `FriendshipConnection`
- `FriendshipFilterInput` input
- All friendship input types (`SendFriendRequestInput`, `AcceptFriendRequestInput`, `DeclineFriendRequestInput`, `UnfriendRequestInput`, `CancelFriendRequestInput`)
- All friendship response types
- All friendship result unions
- `FriendRequestReceivedNotification`, `FriendRequestAcceptedNotification`
- `friendship: Friendship` field from `User` type

**Add:**
- New fields on `User` type: `viewerFollowsUser: Boolean`, `userFollowsViewer: Boolean`, `followerCount: Int!`, `followingCount: Int!`
- `Follow` type (implements Node): `id`, `follower: User!`, `following: User!`, `createdDate: DateTime!`
- `FollowEdge`, `FollowConnection`
- `NewFollowerNotification` type (implements Notification & Node): `id`, `isRead`, `createdDate`, `follower: User!`
- All follow input types: `FollowUserInput`, `UnfollowUserInput`, `RemoveFollowerInput`
- All follow response types: `FollowUserResponse`, `UnfollowUserResponse`, `RemoveFollowerResponse`
- Updated block response types: `BlockUserResponse { userId: ID! }`, `UnblockUserResponse { userId: ID! }`
- All follow result unions (from design doc section 6.6)

- [ ] **Step 3: Update `schema.graphqls`**

In `Query`:
- Remove `friendships(...)` and `friendsActivityFeed(...)`
- Add `followers(userId: ID!, first, after, last, before): FollowConnection!`
- Add `following(userId: ID!, first, after, last, before): FollowConnection!`
- Add `mutualFollows(first, after, last, before): UserConnection!`
- Add `blockedUsers(first, after, last, before): UserConnection!`
- Add `followingActivityFeed(first, after, last, before): GameConnection!`

In `Mutation`:
- Remove `sendFriendRequest`, `acceptFriendRequest`, `declineFriendRequest`, `unfriend`, `cancelFriendRequest`
- Add `followUser(input: FollowUserInput!): FollowUserResult!`
- Add `unfollowUser(input: UnfollowUserInput!): UnfollowUserResult!`
- Add `removeFollower(input: RemoveFollowerInput!): RemoveFollowerResult!`
- Keep `blockUser` and `unblockUser` but update input/result types

- [ ] **Step 4: Update `game.graphqls`**

- Rename `viewerFriendPlayers: ViewerFriendPlayers!` to `viewerFollowingPlayers: ViewerFollowingPlayers!`
- Rename `type ViewerFriendPlayers` to `type ViewerFollowingPlayers` and update field docs

- [ ] **Step 5: Update `chat.graphqls`**

- Add `canMessage: Boolean!` field to `DirectMessageChatRoom` type (between `lastModifiedDate` and `members`)
- Update `CreateDirectMessageResult` union: add `MutualFollowRequiredError`
- Update `SendChatMessageResult` union: add `MutualFollowRequiredError`
- Update `AddChatRoomMemberResult` union: add `MutualFollowRequiredError`

- [ ] **Step 6: Update `errors.graphqls`**

Remove:
- `FriendshipAlreadyExistsError`, `FriendRequestNotFoundError`, `InvalidFriendshipStateError`, `UserBlockedYouError`

Add:
- `type MutualFollowRequiredError implements Error { message: String! }`

Keep: `BlockNotFoundError`, `UserBlockedError`, `SelfActionError`, `UserNotFoundError`

- [ ] **Step 7: Commit**

```
feat(graphql): replace friendship schema with follow model schema
```

---

### Task 9: GraphQL DTOs, Error DTOs, and Converters

**Reference:** Design doc sections 10.1–10.4

**Files:**
- Create: `src/main/java/com/wilton/playground/user/controller/dto/FollowGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/FollowUserInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/FollowUserResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/UnfollowUserInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/UnfollowUserResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/RemoveFollowerInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/RemoveFollowerResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/converter/FollowToFollowGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/common/controller/dto/error/MutualFollowRequiredError.java`
- Create: `src/main/java/com/wilton/playground/notification/controller/dto/NewFollowerNotificationGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/dto/BlockUserResponseGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/dto/UnblockUserResponseGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/dto/DirectMessageChatRoomGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/converter/DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto.java`

- [ ] **Step 1: Read existing DTOs for patterns**

Read a few existing input/response DTOs (e.g., `SendFriendRequestInputGraphQLDto.java`, `SendFriendRequestResponseGraphQLDto.java`) and error records (e.g., `SelfActionError.java`).

- [ ] **Step 2: Create follow input DTOs**

All are records with `@NotEmpty String userId`:
- `FollowUserInputGraphQLDto(String userId)`
- `UnfollowUserInputGraphQLDto(String userId)`
- `RemoveFollowerInputGraphQLDto(String userId)`

- [ ] **Step 3: Create follow response DTOs**

- `FollowUserResponseGraphQLDto(UserGraphQLDto user)` — record
- `UnfollowUserResponseGraphQLDto(UserGraphQLDto user, boolean wasMutualFollow)` — record
- `RemoveFollowerResponseGraphQLDto(String userId)` — record

- [ ] **Step 4: Create `FollowGraphQLDto`**

A class (not record) with fields: `Long id`, `String followerId`, `String followingId`, `Instant createdDate`. Getters and setters.

- [ ] **Step 5: Create `FollowToFollowGraphQLDto` converter**

`@Component` implementing `Converter<Follow, FollowGraphQLDto>`. Maps `follow.getFollower().getId()` to `followerId`, etc.

- [ ] **Step 6: Create error DTO**

- `MutualFollowRequiredError(String message)` — record

- [ ] **Step 7: Create `NewFollowerNotificationGraphQLDto`**

Extends `NotificationGraphQLDto`. Field: `String followerId` with getter/setter. Follow the pattern of `FriendRequestReceivedNotificationGraphQLDto`.

- [ ] **Step 8: Update `BlockUserResponseGraphQLDto` and `UnblockUserResponseGraphQLDto`**

Change from wrapping `FriendshipGraphQLDto` to `String userId`:
```java
public record BlockUserResponseGraphQLDto(String userId) {}
public record UnblockUserResponseGraphQLDto(String userId) {}
```

- [ ] **Step 9: Enrich `DirectMessageChatRoomGraphQLDto` with `memberUserIds`**

Add `Set<String> memberUserIds` field with getter/setter.

- [ ] **Step 10: Update `DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto` converter**

Populate `memberUserIds` from `source.getMembers()`:
```java
destination.setMemberUserIds(source.getMembers().stream()
        .map(m -> m.getUser().getId())
        .collect(Collectors.toSet()));
```

- [ ] **Step 11: Commit**

```
feat(user): add follow DTOs, error types, and converters
```

---

### Task 10: `FollowController` — Queries and Mutations

**Reference:** Design doc sections 7.1, 7.8–7.10

**Files:**
- Create: `src/main/java/com/wilton/playground/user/controller/FollowController.java`

- [ ] **Step 1: Read existing controller for patterns**

Read `src/main/java/com/wilton/playground/user/controller/FriendController.java` for the exact annotation and exception-catching pattern.

- [ ] **Step 2: Create `FollowController` with queries**

`@RestController` with `FollowService`, `PlaygroundUserService`, `ConversionService` constructor dependencies.

Queries:
- `followers(userId, subrange, blockedUserContext)` — public, no `@PreAuthorize`
- `following(userId, subrange, blockedUserContext)` — public, no `@PreAuthorize`
- `mutualFollows(subrange, principal)` — `@PreAuthorize("isAuthenticated()")`
- `blockedUsers(subrange, principal)` — `@PreAuthorize("isAuthenticated()")`

Follow the exact pattern from design doc section 7.9–7.10. Sort for followers/following: `Sort.by("createdDate").descending().and(Sort.by("id").descending())`. Pass `BlockedUserContext.orEmpty(blockedUserContext)` to service.

- [ ] **Step 3: Add mutations**

- `followUser(input, principal)` — catches `SelfActionException` -> `SelfActionError`, `ResourceNotFoundException` -> `UserNotFoundError`, `AccessDeniedException` -> `UserBlockedError`
- `unfollowUser(input, principal)` — catches `SelfActionException` -> `SelfActionError`, `ResourceNotFoundException` -> `UserNotFoundError`. If `result.isEmpty()`, return success with `wasMutualFollow=false`
- `removeFollower(input, principal)` — catches `SelfActionException` -> `SelfActionError`
- `blockUser(input, principal)` — catches `SelfActionException` -> `SelfActionError`
- `unblockUser(input, principal)` — catches `ResourceNotFoundException` -> `BlockNotFoundError`

All mutations use `@PreAuthorize("isAuthenticated()")`.

- [ ] **Step 4: Commit**

```
feat(user): add FollowController with queries and mutations
```

---

### Task 11: `FollowController` — Batch Mappings

**Reference:** Design doc sections 7.2, 7.2.1, 7.7

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/FollowController.java`

- [ ] **Step 1: Add `viewerFollowsUser` batch mapping**

```java
@BatchMapping(typeName = "User", field = "viewerFollowsUser")
```
Uses `filterFollowing`. Returns `HashMap<UserGraphQLDto, Boolean>` (null for unauthenticated).

- [ ] **Step 2: Add `userFollowsViewer` batch mapping**

Same pattern using `filterFollowers`.

- [ ] **Step 3: Add `followerCount` batch mapping**

```java
@BatchMapping(typeName = "User", field = "followerCount")
```
Uses `batchCountFollowers`. Returns `HashMap<UserGraphQLDto, Integer>`.

- [ ] **Step 4: Add `followingCount` batch mapping**

Same pattern using `batchCountFollowing`.

- [ ] **Step 5: Add `canMessage` batch mapping on `DirectMessageChatRoom`**

```java
@BatchMapping(typeName = "DirectMessageChatRoom", field = "canMessage")
```

Follow design doc section 7.7 exactly:
1. Extract other member's user ID from each room's `memberUserIds`
2. Batch check mutual follows with `filterFollowing` + `filterFollowers` (2 queries total)
3. Build result map: `canMessage = viewerFollows.contains(otherUserId) && followViewer.contains(otherUserId)`

Fallback: If `room.getMemberUserIds()` is null/empty, use `ChatRoomMemberRepository.findByChatRoomIdIn()` to batch-load members.

- [ ] **Step 6: Commit**

```
feat(user): add batch mappings for follow state, counts, and canMessage
```

---

### Task 12: Notification Changes

**Reference:** Design doc sections 8.1–8.4

**Files:**
- Modify: `src/main/java/com/wilton/playground/common/notification/NotificationTemplate.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/converter/NotificationToNotificationGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/NotificationController.java`

- [ ] **Step 1: Read all three files**

- [ ] **Step 2: Update `NotificationTemplate` enum**

Replace `FRIEND_REQUEST_RECEIVED` and `FRIEND_REQUEST_ACCEPTED` with `NEW_FOLLOWER`:
```java
GAME_STARTED,
NEW_FOLLOWER,
GAME_INVITATION_RECEIVED;
```

- [ ] **Step 3: Update `NotificationToNotificationGraphQLDto` converter**

Replace the `FRIEND_REQUEST_RECEIVED` and `FRIEND_REQUEST_ACCEPTED` cases with:
```java
case NEW_FOLLOWER -> {
    NewFollowerNotificationGraphQLDto dto = new NewFollowerNotificationGraphQLDto();
    setCommonFields(dto, source);
    Object followerId = source.getTokenMap().get("followerId");
    dto.setFollowerId(followerId != null ? followerId.toString() : null);
    yield dto;
}
```

- [ ] **Step 4: Update `NotificationController` batch mappings**

Remove the `sender` batch mapping for `FriendRequestReceivedNotification` and the `accepter` batch mapping for `FriendRequestAcceptedNotification`.

Add a `follower` batch mapping for `NewFollowerNotification`:
```java
@BatchMapping(typeName = "NewFollowerNotification", field = "follower")
```
Same pattern as the old `sender` mapping: extract `followerId` from each DTO, batch-load users, map back.

- [ ] **Step 5: Commit**

```
feat(notification): replace friend request notifications with NewFollower
```

---

### Task 13: Feed Service Rename + SQL Update

**Reference:** Design doc sections 5.4, 11.1–11.2

**Files:**
- Create: `src/main/java/com/wilton/playground/core/service/FollowingActivityFeedService.java`
- Create: `src/main/java/com/wilton/playground/core/service/impl/FollowingActivityFeedServiceImpl.java`
- Create: `src/main/java/com/wilton/playground/core/service/dto/ViewerFollowingPlayersResult.java`
- Create: `src/main/java/com/wilton/playground/core/controller/dto/ViewerFollowingPlayersGraphQLDto.java`

- [ ] **Step 1: Read existing feed files**

Read `FriendsActivityFeedService.java`, `FriendsActivityFeedServiceImpl.java`, `ViewerFriendPlayersResult.java`, `ViewerFriendPlayersGraphQLDto.java`.

- [ ] **Step 2: Create renamed copies with updated SQL**

Copy each file to its renamed counterpart. In the implementation:

**FEED_QUERY change:** Replace the friendship subquery:
```sql
-- Old:
OR EXISTS (
    SELECT 1 FROM friendship f
    WHERE f.friendship_status = 'ACCEPTED'
        AND (
            (f.requester_id = :userId AND f.addressee_id = p.user_id)
            OR (f.addressee_id = :userId AND f.requester_id = p.user_id)
        )
)

-- New:
OR EXISTS (
    SELECT 1 FROM follow f
    WHERE f.follower_id = :userId AND f.following_id = p.user_id
)
```

**VIEWER_FRIEND_PLAYERS_QUERY change:** Replace the friendship join:
```sql
-- Old:
FROM friendship f
JOIN player p ON p.user_id = CASE
    WHEN f.requester_id = :userId THEN f.addressee_id
    ELSE f.requester_id
END
...
WHERE f.friendship_status = 'ACCEPTED'
    AND (f.requester_id = :userId OR f.addressee_id = :userId)

-- New:
FROM follow f
JOIN player p ON p.user_id = f.following_id
...
WHERE f.follower_id = :userId
```

Rename methods: `getFriendsActivityFeed` -> `getFollowingActivityFeed`, `findViewerFriendPlayersForGames` -> `findViewerFollowingPlayersForGames`.

- [ ] **Step 3: Commit**

```
feat(core): rename feed service to following-based and update SQL
```

---

### Task 14: Feed and Game Controller Updates

**Reference:** Design doc sections 7.3, 7.4

**Files:**
- Modify: `src/main/java/com/wilton/playground/core/controller/FeedController.java`
- Modify: `src/main/java/com/wilton/playground/core/controller/GameController.java`

- [ ] **Step 1: Read both controllers**

- [ ] **Step 2: Update `FeedController`**

- Change injected dependency from `FriendsActivityFeedService` to `FollowingActivityFeedService`
- Rename `friendsActivityFeed` method to `followingActivityFeed`
- Update the `@QueryMapping` — Spring GraphQL maps the method name to the query name

- [ ] **Step 3: Update `GameController`**

- Change injected dependency from `FriendsActivityFeedService` to `FollowingActivityFeedService`
- Rename batch mapping from `viewerFriendPlayers` to `viewerFollowingPlayers`
- Update the batch mapping `typeName` and `field` to match the new schema
- Use `ViewerFollowingPlayersGraphQLDto` and `ViewerFollowingPlayersResult` instead of the old types

- [ ] **Step 4: Commit**

```
feat(core): update feed and game controllers for follow model
```

---

### Task 15: Chat Service Changes — DM Gate

**Reference:** Design doc sections 5.5

**Files:**
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImpl.java`

- [ ] **Step 1: Read both service files**

- [ ] **Step 2: Update `ChatRoomServiceImpl`**

Replace `FriendshipService` dependency with `FollowService`.

**`createDirectMessage`:** Reorder per design doc section 5.5:
1. Block check: `followService.isEitherUserBlocked(...)` — throw `AccessDeniedException`
2. Check existing DM first (idempotent): if found, return immediately **regardless of follow state**
3. Mutual follow check: `followService.areMutualFollows(...)` — throw `MutualFollowRequiredException`
4. Create new DM

**`createGroupChat`:** Replace `friendshipService.isEitherUserBlocked` with `followService.isEitherUserBlocked`. Add mutual follow check between principal and each added member.

**`addChatRoomMember`:** Add mutual follow check between principal (adder) and new member.

Update `validateCanCreateDirectMessage` to use `followService.isEitherUserBlocked`.

- [ ] **Step 3: Update `ChatMessageServiceImpl`**

Add DM mutual-follow gate **before** the Cerbos check in `sendChatMessage`:
```java
if (chatRoom instanceof DirectMessageChatRoom) {
    String otherUserId = extractOtherDmMemberId(chatRoom, principal.id());
    if (!followService.areMutualFollows(principal.id(), otherUserId)) {
        throw new MutualFollowRequiredException("You can no longer send messages to this person");
    }
}
```

Replace `friendshipService` dependency with `followService` if `ChatMessageServiceImpl` uses it.

- [ ] **Step 4: Commit**

```
feat(notification): add mutual follow DM gate in chat services
```

---

### Task 16: Chat Controller Changes — Catch `MutualFollowRequiredException`

**Reference:** Design doc sections 7.11, 7.12

**Files:**
- Modify: `src/main/java/com/wilton/playground/notification/controller/ChatRoomController.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/ChatMessageController.java`

- [ ] **Step 1: Read both controllers**

- [ ] **Step 2: Update `ChatRoomController`**

In `createDirectMessage`: Add catch for `MutualFollowRequiredException`:
```java
} catch (MutualFollowRequiredException e) {
    return new MutualFollowRequiredError(e.getMessage());
}
```

In `addChatRoomMember`: Add the same catch block.

- [ ] **Step 3: Update `ChatMessageController`**

In `sendChatMessage`: Add catch for `MutualFollowRequiredException`:
```java
} catch (MutualFollowRequiredException e) {
    return new MutualFollowRequiredError(e.getMessage());
}
```

- [ ] **Step 4: Commit**

```
feat(notification): handle MutualFollowRequiredException in chat controllers
```

---

### Task 17: `ResultUnionTypeResolverConfiguration` Updates

**Reference:** Design doc section 7.6

**Files:**
- Modify: `src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java`

- [ ] **Step 1: Read the configuration file**

- [ ] **Step 2: Remove friendship union registrations**

Remove: `SendFriendRequestResult`, `AcceptFriendRequestResult`, `DeclineFriendRequestResult`, `UnfriendResult`, `CancelFriendRequestResult`

- [ ] **Step 3: Add follow union registrations**

Add: `FollowUserResult`, `UnfollowUserResult`, `RemoveFollowerResult`

- [ ] **Step 4: Update existing union registrations**

- `BlockUserResult` — was `BlockUserResponse | SelfActionError | UserBlockedYouError`, now `BlockUserResponse | SelfActionError`
- `UnblockUserResult` — was `UnblockUserResponse | BlockNotFoundError | UserBlockedYouError`, now `UnblockUserResponse | BlockNotFoundError`
- `CreateDirectMessageResult` — add `MutualFollowRequiredError`
- `SendChatMessageResult` — add `MutualFollowRequiredError`
- `AddChatRoomMemberResult` — add `MutualFollowRequiredError`

- [ ] **Step 5: Commit**

```
feat(config): update union type resolver for follow model
```

---

### Task 18: Delete All Friendship Code

**Files:**
- Delete all files listed in the "Files to Delete" section of the file map above (files 50–86)

- [ ] **Step 1: Delete friendship domain files**

Delete: `Friendship.java`, `FriendshipStatus.java`

- [ ] **Step 2: Delete friendship repository**

Delete: `FriendshipRepository.java`

- [ ] **Step 3: Delete friendship service files**

Delete: `FriendshipService.java`, `FriendshipServiceImpl.java`, `FriendshipSpecificationBuilder.java`

- [ ] **Step 4: Delete friendship controller and DTOs**

Delete: `FriendController.java`, `FriendshipGraphQLDto.java`, `FriendshipFilterInput.java`, `FriendshipDirection.java`, and all `SendFriendRequest*`, `AcceptFriendRequest*`, `DeclineFriendRequest*`, `Unfriend*`, `CancelFriendRequest*` DTOs

- [ ] **Step 5: Delete friendship converter and exceptions**

Delete: `FriendshipToFriendshipGraphQLDto.java`, `FriendshipAlreadyExistsException.java`, `InvalidFriendshipStateException.java`

- [ ] **Step 6: Delete friendship error DTOs**

Delete: `FriendshipAlreadyExistsError.java`, `FriendRequestNotFoundError.java`, `InvalidFriendshipStateError.java`, `UserBlockedYouError.java`

- [ ] **Step 7: Delete friendship notification DTOs**

Delete: `FriendRequestReceivedNotificationGraphQLDto.java`, `FriendRequestAcceptedNotificationGraphQLDto.java`

- [ ] **Step 8: Delete old feed files**

Delete: `FriendsActivityFeedService.java`, `FriendsActivityFeedServiceImpl.java`, `ViewerFriendPlayersResult.java`, `ViewerFriendPlayersGraphQLDto.java`

- [ ] **Step 9: Delete old test files**

Delete: `FriendshipIntegrationTest.java`, `FriendshipServiceImplTest.java`, `FriendshipRepositoryTest.java`, `FriendshipSpecificationBuilderTest.java`, `FriendControllerGraphQlTest.java`

- [ ] **Step 10: Commit**

```
refactor: delete all friendship model code
```

---

### Task 19: Build Verification + Fix Compilation

**Reference:** @Skill `springboot-verification`

- [ ] **Step 1: Run `spotlessApply`**

```bash
./gradlew spotlessApply
```

- [ ] **Step 2: Run build**

```bash
./gradlew build
```

- [ ] **Step 3: Fix any compilation errors**

After deleting the friendship code and adding the follow code, there may be remaining references. Search for:
- Any imports of deleted classes
- Any remaining references to `FriendshipService`, `Friendship`, `FriendController`, etc.
- Missing imports in modified files

Fix all issues.

- [ ] **Step 4: Run tests**

```bash
./gradlew test
```

Fix any test failures. Existing tests that reference friendship data setup (e.g., `ChatRoomIntegrationTest`, `ChatMessageIntegrationTest`, `FeedIntegrationTest`) may need updating to use follow-based setup instead.

- [ ] **Step 5: Commit**

```
fix: resolve compilation errors from friendship-to-follow migration
```

---

### Task 20: Controller GraphQL Tests — `FollowControllerGraphQlTest`

**Reference:** Test patterns from `AbstractGraphQlTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/user/controller/FollowControllerGraphQlTest.java`

- [ ] **Step 1: Read `AbstractGraphQlTest` and an existing controller test**

Find and read `AbstractGraphQlTest.java` and any existing `*GraphQlTest.java` (e.g., the game controller test) to understand the pattern.

- [ ] **Step 2: Write tests for `followUser` mutation**

Test cases:
1. Successful follow returns `FollowUserResponse` with `user`
2. Self-follow returns `SelfActionError`
3. User not found returns `UserNotFoundError`
4. Blocked user returns `UserBlockedError`

- [ ] **Step 3: Write tests for `unfollowUser` mutation**

Test cases:
1. Successful unfollow with `wasMutualFollow=true`
2. Successful unfollow with `wasMutualFollow=false`
3. Not following returns success (idempotent) with `wasMutualFollow=false`
4. Self-unfollow returns `SelfActionError`

- [ ] **Step 4: Write tests for `removeFollower` mutation**

Test cases:
1. Successful removal
2. Self-remove returns `SelfActionError`

- [ ] **Step 5: Write tests for `blockUser` and `unblockUser` mutations**

Test cases:
1. Successful block returns `BlockUserResponse` with `userId`
2. Self-block returns `SelfActionError`
3. Successful unblock returns `UnblockUserResponse` with `userId`
4. Block not found returns `BlockNotFoundError`

- [ ] **Step 6: Write tests for queries**

Test `followers`, `following` queries return correct `FollowConnection` shape.

- [ ] **Step 7: Write tests for batch mappings**

Test `viewerFollowsUser`, `userFollowsViewer`, `followerCount`, `followingCount` batch mappings on User type.

- [ ] **Step 8: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.user.controller.FollowControllerGraphQlTest"
```

- [ ] **Step 9: Commit**

```
test(user): add FollowControllerGraphQlTest
```

---

### Task 21: Repository Data JPA Tests — `FollowRepositoryTest`

**Reference:** Test patterns from `AbstractDataJpaTest`, existing `FriendshipRepositoryTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/user/repository/FollowRepositoryTest.java`

- [ ] **Step 1: Read `AbstractDataJpaTest` and `FriendshipRepositoryTest`**

Understand the `@DataJpaTest` pattern, test entity creation, and assertion style.

- [ ] **Step 2: Write tests for derived query methods**

Test cases (`@Nested class DerivedQueries`):
1. `findByFollowerIdAndFollowingId` — returns follow when exists, empty when not
2. `existsByFollowerIdAndFollowingId` — returns true/false correctly
3. `findByFollowingId` (window) — returns paginated followers with correct ordering
4. `findByFollowerId` (window) — returns paginated following with correct ordering

- [ ] **Step 3: Write tests for batch count `@Query` methods**

Test cases (`@Nested class BatchCounts`):
1. `countFollowersByFollowingIdIn` — returns correct counts grouped by user ID
2. `countFollowingByFollowerIdIn` — returns correct counts grouped by user ID
3. Both return empty results for users with zero follows

- [ ] **Step 4: Write tests for batch lookup methods**

Test cases (`@Nested class BatchLookup`):
1. `findByFollowerIdAndFollowingIdIn` — returns correct follows for viewer-follows-users check
2. `findByFollowingIdAndFollowerIdIn` — returns correct follows for users-follow-viewer check

- [ ] **Step 5: Run tests**

```bash
./gradlew test --tests "com.wilton.playground.user.repository.FollowRepositoryTest"
```

- [ ] **Step 6: Commit**

```
test(user): add FollowRepositoryTest
```

---

### Task 22: Integration Tests — `FollowIntegrationTest`

**Reference:** Test patterns from `AbstractIntegrationTest`, existing `FriendshipIntegrationTest`

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/FollowIntegrationTest.java`

- [ ] **Step 1: Read `AbstractIntegrationTest` and `FriendshipIntegrationTest`**

Understand the pattern: `authenticatedTester(userId, username)`, table truncation, data setup via GraphQL mutations.

- [ ] **Step 2: Write follow lifecycle tests**

`@Nested class FollowLifecycle`:
1. Follow a user → query `followers`/`following` → verify counts → unfollow → verify counts
2. Follow is idempotent (follow twice returns same result)
3. Unfollow when not following returns success
4. Remove follower
5. Self-follow returns `SelfActionError`

- [ ] **Step 3: Write block lifecycle tests**

`@Nested class Blocking`:
1. Block removes follows in both directions
2. Cannot follow blocked user
3. Blocked user doesn't appear in follower/following lists
4. Mutual blocking is allowed
5. Unblock does not restore follows

- [ ] **Step 4: Write mutual follow + DM gate tests**

`@Nested class DirectMessageGate`:
1. Cannot create DM without mutual follow
2. Can create DM with mutual follow
3. Existing DM accessible after mutual follow breaks
4. Cannot send message in DM after mutual follow breaks
5. Messages resume after mutual follow restored

- [ ] **Step 5: Write feed tests**

Test `followingActivityFeed` returns games from followed users.

- [ ] **Step 6: Write batch mapping integration tests**

Test `viewerFollowsUser`, `userFollowsViewer`, `followerCount`, `followingCount` return correct values via the `user` query.

- [ ] **Step 7: Run all integration tests**

```bash
./gradlew test --tests "com.wilton.playground.integration.FollowIntegrationTest"
```

- [ ] **Step 8: Commit**

```
test(integration): add FollowIntegrationTest
```

---

### Task 23: Update Existing Tests

**Files:**
- Modify: `src/test/java/com/wilton/playground/integration/ChatRoomIntegrationTest.java`
- Modify: `src/test/java/com/wilton/playground/integration/ChatMessageIntegrationTest.java`
- Modify: `src/test/java/com/wilton/playground/user/service/BlockedUserContextTest.java`
- Modify: `src/test/java/com/wilton/playground/notification/service/impl/ChatRoomServiceImplTest.java`
- Modify: `src/test/java/com/wilton/playground/notification/service/impl/ChatMessageServiceImplTest.java`
- Modify: `src/test/java/com/wilton/playground/integration/FeedIntegrationTest.java`
- Modify any other tests that use friendship setup

- [ ] **Step 1: Search for remaining friendship references in tests**

```bash
grep -r "sendFriendRequest\|acceptFriendRequest\|friendshipService\|FriendshipService\|friendship" src/test/ --include="*.java" -l
```

- [ ] **Step 2: Update `BlockedUserContextTest`**

Replace `FriendshipRepository` mock with `UserBlockRepository` mock. Update the test setup to create `UserBlock` entities instead of `Friendship` entities with `BLOCKED` status. Verify `getBlockedUserIds()` returns the correct set of user IDs from both block directions.

- [ ] **Step 3: Update `ChatRoomServiceImplTest`**

Replace `FriendshipService` mock with `FollowService` mock. Update tests:
- `createDirectMessage` tests: mock `followService.isEitherUserBlocked()` and `followService.areMutualFollows()`
- Add test: `createDirectMessage` returns existing DM even when mutual follow is broken (review issue #7)
- Add test: `createDirectMessage` throws `MutualFollowRequiredException` for new DM without mutual follow
- `createGroupChat` tests: update block checks and add mutual follow requirement for members
- `addChatRoomMember` tests: add mutual follow requirement

- [ ] **Step 4: Update `ChatMessageServiceImplTest`**

Replace any `FriendshipService` mock with `FollowService` mock. Add new test:
- `sendChatMessage` in DM throws `MutualFollowRequiredException` when mutual follow is broken
- `sendChatMessage` in group chat succeeds regardless of follow state

- [ ] **Step 5: Update chat integration tests**

Replace friendship setup (`sendFriendRequest` + `acceptFriendRequest`) with follow setup (`followUser` from both sides for mutual follow).

- [ ] **Step 6: Add DM gate integration test cases**

Add tests for:
1. `sendChatMessage` returns `MutualFollowRequiredError` when mutual follow is broken
2. `createDirectMessage` returns `MutualFollowRequiredError` for non-mutual-follow users

- [ ] **Step 7: Update `FeedIntegrationTest`**

Replace friendship setup with follow setup: use `followUser` mutation instead of `sendFriendRequest` + `acceptFriendRequest`. Update query name from `friendsActivityFeed` to `followingActivityFeed`. Update field references from `viewerFriendPlayers` to `viewerFollowingPlayers`.

- [ ] **Step 8: Run full test suite**

```bash
./gradlew test
```

- [ ] **Step 9: Commit**

```
test: update existing tests for follow model
```

---

### Task 24: Final Verification

**Reference:** @Skill `springboot-verification`

- [ ] **Step 1: Format code**

```bash
./gradlew spotlessApply
```

- [ ] **Step 2: Full build**

```bash
./gradlew build
```

- [ ] **Step 3: Full test suite**

```bash
./gradlew test
```

- [ ] **Step 4: Review diff**

```bash
git diff main --stat
```

Verify:
- No remaining references to `friendship`, `FriendshipService`, `FriendController`, etc. in non-test code
- No deleted files accidentally still imported
- All GraphQL schema types have corresponding Java DTOs and vice versa

- [ ] **Step 5: Commit any final fixes**

```
chore: final cleanup for follow model migration
```
