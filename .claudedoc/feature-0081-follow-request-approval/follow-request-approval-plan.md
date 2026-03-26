# Follow Request Approval — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When a PRIVATE user receives a follow, create a pending `FollowRequest` instead of an instant follow. The target must approve or decline. Cancellation by requester, blocking cleanup, and bulk-approve on PRIVATE→PUBLIC switch are included.

**Architecture:** New `follow_request` table + JPA entity. New `FollowRequestService` handles create/approve/decline/cancel/bulk-approve. `FollowServiceImpl.followUser()` routes to request or instant follow based on `profileVisibility`. New `FollowRequestController` for GraphQL mutations, query, and batch mappings. Two new notification templates. Security: TOCTOU re-checks, notification spam prevention, authorization oracle prevention.

**Tech Stack:** Java 25, Spring Boot 4, Spring GraphQL, JPA/Hibernate, PostgreSQL, JUnit 5/Mockito/Testcontainers

**Spec:** `.claudedoc/feature-0081-follow-request-approval/follow-request-approval-design.md`

**Skills:** @java-best-practice @springboot-patterns @graphql-best-practice @springboot-test-driven-development @jpa-patterns @postgres-patterns

---

## Task 1: Database Migration + Entity

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`
- Create: `src/main/java/com/wilton/playground/user/domain/FollowRequest.java`

- [ ] **Step 1: Add sequence and table to V1 migration**

In `V1__initial_schema.sql`, add the sequence in the sequences block (near line 17 where other sequences are):

```sql
CREATE SEQUENCE follow_request_seq START WITH 1 INCREMENT BY 50 CACHE 50;
```

Add the table after the `follow` table (after line 288):

```sql
CREATE TABLE follow_request
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('follow_request_seq'),
    requester_id       TEXT NOT NULL,
    target_id          TEXT NOT NULL,
    created_date       TIMESTAMPTZ NOT NULL,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT fk_follow_request_requester FOREIGN KEY (requester_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_follow_request_target FOREIGN KEY (target_id) REFERENCES playground_user (id) ON DELETE CASCADE,
    CONSTRAINT chk_no_self_request CHECK (requester_id <> target_id)
);

CREATE UNIQUE INDEX follow_request_requester_target_ux ON follow_request (requester_id, target_id);
CREATE INDEX follow_request_target_id_idx ON follow_request (target_id);
```

- [ ] **Step 2: Create FollowRequest entity**

Model after `Follow.java`. Entity in `src/main/java/com/wilton/playground/user/domain/FollowRequest.java`:

```java
package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

@Entity
@Table(name = "follow_request")
public class FollowRequest extends AbstractTimestampEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "follow_request_seq_gen")
    @SequenceGenerator(name = "follow_request_seq_gen", sequenceName = "follow_request_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "requester_id", nullable = false)
    private PlaygroundUser requester;

    @NotNull
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "target_id", nullable = false)
    private PlaygroundUser target;

    @Override
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public PlaygroundUser getRequester() {
        return requester;
    }

    public void setRequester(PlaygroundUser requester) {
        this.requester = requester;
    }

    public PlaygroundUser getTarget() {
        return target;
    }

    public void setTarget(PlaygroundUser target) {
        this.target = target;
    }
}
```

- [ ] **Step 3: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`

---

## Task 2: Repository + DTO + Converter

**Files:**
- Create: `src/main/java/com/wilton/playground/user/repository/FollowRequestRepository.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/FollowRequestGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/converter/FollowRequestToFollowRequestGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`

- [ ] **Step 1: Create FollowRequestRepository**

```java
package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.FollowRequest;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FollowRequestRepository extends JpaRepository<FollowRequest, Long> {

    Optional<FollowRequest> findByRequesterIdAndTargetId(String requesterId, String targetId);

    boolean existsByRequesterIdAndTargetId(String requesterId, String targetId);

    Window<FollowRequest> findByTargetId(String targetId, ScrollPosition position, Limit limit, Sort sort);

    Window<FollowRequest> findByRequesterId(String requesterId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByRequesterIdAndTargetIdOrRequesterIdAndTargetId(
            String requesterId1, String targetId1, String requesterId2, String targetId2);

    List<FollowRequest> findByTargetId(String targetId);

    List<FollowRequest> findByRequesterIdAndTargetIdIn(String requesterId, Collection<String> targetIds);

    List<FollowRequest> findByTargetIdAndRequesterIdIn(String targetId, Collection<String> requesterIds);
}
```

- [ ] **Step 2: Create FollowRequestGraphQLDto**

Model after `FollowGraphQLDto.java`:

```java
package com.wilton.playground.user.controller.dto;

import java.time.Instant;

public class FollowRequestGraphQLDto {

    private Long id;
    private String requesterId;
    private String targetId;
    private Instant createdDate;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(String requesterId) {
        this.requesterId = requesterId;
    }

    public String getTargetId() {
        return targetId;
    }

    public void setTargetId(String targetId) {
        this.targetId = targetId;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }

    public void setCreatedDate(Instant createdDate) {
        this.createdDate = createdDate;
    }
}
```

- [ ] **Step 3: Create converter**

```java
package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.domain.FollowRequest;
import org.springframework.core.convert.converter.Converter;

public class FollowRequestToFollowRequestGraphQLDto implements Converter<FollowRequest, FollowRequestGraphQLDto> {

    @Override
    public FollowRequestGraphQLDto convert(FollowRequest source) {
        FollowRequestGraphQLDto dto = new FollowRequestGraphQLDto();
        dto.setId(source.getId());
        dto.setRequesterId(source.getRequester().getId());
        dto.setTargetId(source.getTarget().getId());
        dto.setCreatedDate(source.getCreatedDate());
        return dto;
    }
}
```

- [ ] **Step 4: Register converter in WebConfiguration**

In `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`, in the `addFormatters` method, add in alphabetical order (after `FollowToFollowGraphQLDto`):

```java
registry.addConverter(new FollowRequestToFollowRequestGraphQLDto());
```

Add the import: `import com.wilton.playground.user.controller.converter.FollowRequestToFollowRequestGraphQLDto;`

- [ ] **Step 5: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`

---

## Task 3: GraphQL Schema

**Files:**
- Create: `src/main/resources/graphql/follow-request.graphqls`
- Modify: `src/main/resources/graphql/user.graphqls`
- Modify: `src/main/resources/graphql/schema.graphqls`

- [ ] **Step 1: Create follow-request.graphqls**

```graphql
type FollowRequest implements Node {
    id: ID!
    """The user who sent the follow request."""
    requester: User!
    """The user who received the follow request."""
    target: User!
    createdDate: DateTime!
}

type FollowRequestEdge implements Edge {
    cursor: String!
    node: FollowRequest!
}

type FollowRequestConnection implements Connection {
    edges: [FollowRequestEdge!]!
    pageInfo: PageInfo!
}

enum FollowRequestDirection {
    INCOMING
    OUTGOING
}

# ============================================================================
# Mutations
# ============================================================================

input ApproveFollowRequestInput {
    requestId: ID!
}

type ApproveFollowRequestResponse {
    follow: Follow!
}

input DeclineFollowRequestInput {
    requestId: ID!
}

type DeclineFollowRequestResponse implements DeleteResponse {
    id: ID!
}

input CancelFollowRequestInput {
    requestId: ID!
}

type CancelFollowRequestResponse implements DeleteResponse {
    id: ID!
}

# ============================================================================
# Response Types
# ============================================================================

type FollowRequestSentResponse {
    """Returned when the target has a private profile and a follow request was created."""
    followRequest: FollowRequest!
}

# ============================================================================
# Error Types
# ============================================================================

type FollowRequestNotFoundError implements Error {
    message: String!
    requestId: ID!
}

type FollowRequestAlreadyExistsError implements Error {
    message: String!
    requestId: ID!
}

type NotFollowRequestTargetError implements Error {
    message: String!
    requestId: ID!
}

type NotFollowRequestRequesterError implements Error {
    message: String!
    requestId: ID!
}

# ============================================================================
# Result Unions
# ============================================================================

union ApproveFollowRequestResult = ApproveFollowRequestResponse | FollowRequestNotFoundError | NotFollowRequestTargetError
union DeclineFollowRequestResult = DeclineFollowRequestResponse | FollowRequestNotFoundError | NotFollowRequestTargetError
union CancelFollowRequestResult = CancelFollowRequestResponse | FollowRequestNotFoundError | NotFollowRequestRequesterError

# ============================================================================
# Notification Types
# ============================================================================

type FollowRequestReceivedNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    """The user who sent you a follow request."""
    requester: User!
    """The follow request. Null if the request was already approved, declined, or cancelled."""
    followRequest: FollowRequest
}

type FollowRequestApprovedNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    """The user who approved your follow request."""
    approver: User!
}
```

- [ ] **Step 2: Update user.graphqls**

Add to `User` type (after `userFollowsViewer`):

```graphql
"""
The viewer's outgoing follow request to this user, if any.
Null when no outgoing request exists or the viewer is unauthenticated.
"""
viewerSentFollowRequest: FollowRequest
"""
This user's incoming follow request to the viewer, if any.
Null when no incoming request exists or the viewer is unauthenticated.
"""
viewerReceivedFollowRequest: FollowRequest
```

Update the `FollowUserResult` union to include the two new types:

```graphql
union FollowUserResult = FollowUserResponse | FollowRequestSentResponse | FollowRequestAlreadyExistsError | UserNotFoundError | SelfActionError | UserBlockedError
```

- [ ] **Step 3: Update schema.graphqls**

Add to the `Query` extension:

```graphql
"""
Get follow requests for the current user.
INCOMING: requests others have sent to you. OUTGOING: requests you have sent.
Ordered by createdDate DESC. Use first/after.
"""
followRequests(direction: FollowRequestDirection!, first: Int, after: String, last: Int, before: String): FollowRequestConnection!
```

Add to the `Mutation` extension:

```graphql
approveFollowRequest(input: ApproveFollowRequestInput!): ApproveFollowRequestResult!
declineFollowRequest(input: DeclineFollowRequestInput!): DeclineFollowRequestResult!
cancelFollowRequest(input: CancelFollowRequestInput!): CancelFollowRequestResult!
```

- [ ] **Step 4: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`

---

## Task 4: FollowRequestService + Tests (TDD)

**Files:**
- Create: `src/main/java/com/wilton/playground/user/service/FollowRequestService.java`
- Create: `src/test/java/com/wilton/playground/user/service/FollowRequestServiceTest.java`

This is the core business logic. Follow TDD strictly.

- [ ] **Step 1: Write failing tests**

Create `FollowRequestServiceTest.java` with the following test structure. Use the project test patterns: `MockitoAnnotations.openMocks(this)`, manual constructor injection, `@Nested` classes, AssertJ assertions. Mock: `FollowRequestRepository`, `FollowRepository`, `PlaygroundUserService`, `UserPreferencesService`, `UserBlockRepository`, `NotificationPublisher`.

Test cases to write (as nested classes):

**`@Nested class Create`:**
- `publicTarget_throwsIllegalArgument` — target has PUBLIC visibility → exception
- `selfRequest_throwsSelfActionException` — requester == target → SelfActionException
- `blockedUser_throwsAccessDenied` — either user blocked → AccessDeniedException
- `alreadyFollowing_throwsIllegalState` — follow already exists → IllegalStateException
- `duplicateRequest_throwsIllegalState` — request already exists → IllegalStateException
- `privateTarget_createsRequest` — valid case → saves and returns FollowRequest, publishes FOLLOW_REQUEST_RECEIVED notification
- `toctouVisibilityChange_fallsBackToInstantFollow` — target is PUBLIC when re-read inside transaction → creates Follow instead

**`@Nested class Approve`:**
- `notFound_throwsResourceNotFound` — request doesn't exist → ResourceNotFoundException
- `notTarget_throwsResourceNotFound` — caller is not the target → ResourceNotFoundException (oracle prevention: same error)
- `validApproval_deletesRequestCreatesFollow` — deletes request, inserts follow, publishes FOLLOW_REQUEST_APPROVED + NEW_FOLLOWER notifications
- `toctouBlockCheck_deletesFollowOnConcurrentBlock` — after inserting follow, block exists → deletes the follow, throws AccessDeniedException

**`@Nested class Decline`:**
- `notFound_throwsResourceNotFound`
- `notTarget_throwsResourceNotFound`
- `validDecline_deletesRequest`

**`@Nested class Cancel`:**
- `notFound_throwsResourceNotFound`
- `notRequester_throwsResourceNotFound`
- `validCancel_deletesRequest`

**`@Nested class BulkApprove`:**
- `noPendingRequests_doesNothing`
- `pendingRequests_approvesAll` — creates follows for all, deletes all requests, publishes notifications

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.user.service.FollowRequestServiceTest"`

- [ ] **Step 3: Implement FollowRequestService**

Create `src/main/java/com/wilton/playground/user/service/FollowRequestService.java`:

```java
@Service
public class FollowRequestService {

    private final FollowRequestRepository followRequestRepository;
    private final FollowRepository followRepository;
    private final PlaygroundUserService playgroundUserService;
    private final UserPreferencesService userPreferencesService;
    private final UserBlockRepository userBlockRepository;
    private final NotificationPublisher notificationPublisher;

    @Autowired
    public FollowRequestService(
            FollowRequestRepository followRequestRepository,
            FollowRepository followRepository,
            PlaygroundUserService playgroundUserService,
            UserPreferencesService userPreferencesService,
            UserBlockRepository userBlockRepository,
            NotificationPublisher notificationPublisher) {
        // assign fields
    }
```

**`create(String targetUserId, PlaygroundPrincipal principal)` method:**
1. Self-check → throw `SelfActionException`
2. Load both users strict
3. Block check both directions → throw `AccessDeniedException`
4. Check already following → throw `IllegalStateException`
5. Check duplicate request → throw `IllegalStateException`
6. **TOCTOU: Re-read target's `profileVisibility` inside this transaction.** If now PUBLIC, create instant follow (save Follow + publish NEW_FOLLOWER notification) and return null (caller interprets null as "instant follow happened").
7. If still PRIVATE: save FollowRequest, publish FOLLOW_REQUEST_RECEIVED notification, return saved request.

**`approve(Long requestId, PlaygroundPrincipal principal)` method:**
1. Find request by ID → throw `ResourceNotFoundException` if not found
2. Check `request.target.id == principal.id()` → throw `ResourceNotFoundException` if not (oracle prevention)
3. Delete the request
4. Create and save Follow
5. **TOCTOU block re-check:** If block exists after save, delete the follow and throw `AccessDeniedException`
6. Publish FOLLOW_REQUEST_APPROVED notification to requester
7. Publish NEW_FOLLOWER notification to target (approver)
8. Return the saved Follow

**`decline(Long requestId, PlaygroundPrincipal principal)` method:**
1. Find request → ResourceNotFoundException if not found
2. Check target == principal → ResourceNotFoundException if not
3. Delete request

**`cancel(Long requestId, PlaygroundPrincipal principal)` method:**
1. Find request → ResourceNotFoundException if not found
2. Check requester == principal → ResourceNotFoundException if not
3. Delete request
4. Delete unread FOLLOW_REQUEST_RECEIVED notifications for this requester→target pair (spam prevention)

**`bulkApprove(String targetUserId)` method:**
1. Find all requests where target = targetUserId
2. For each: delete request, create Follow
3. Use try/catch on `DataIntegrityViolationException` per-row for concurrent approve race safety
4. Publish notifications asynchronously (note in code comment: for scale, use Spring Events)

- [ ] **Step 4: Run tests**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.user.service.FollowRequestServiceTest"`

---

## Task 5: Modify FollowServiceImpl + Update UserPreferencesService

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/user/service/FollowService.java`
- Modify: `src/main/java/com/wilton/playground/user/service/UserPreferencesService.java`
- Modify: `src/test/java/com/wilton/playground/user/service/impl/FollowServiceImplTest.java`

- [ ] **Step 1: Update FollowService interface**

Add method to return a discriminated result from `followUser`:

```java
/**
 * Result of followUser — either an instant follow or a pending request.
 */
sealed interface FollowUserResult {
    record InstantFollow(Follow follow) implements FollowUserResult {}
    record RequestSent(FollowRequest followRequest) implements FollowUserResult {}
    record RequestAlreadyExists(FollowRequest followRequest) implements FollowUserResult {}
}

FollowUserResult followUser(String targetUserId, PlaygroundPrincipal principal);
```

- [ ] **Step 2: Update FollowServiceImpl.followUser()**

Inject `FollowRequestService` and `UserPreferencesService` into `FollowServiceImpl` constructor. Modify `followUser()`:

After the existing block check and before the idempotent return, add:

```java
// Check if target is PRIVATE — route to follow request
UserPreferences targetPrefs = userPreferencesService.getByUserId(targetUserId);
if (targetPrefs.getProfileVisibility() == ProfileVisibility.PRIVATE) {
    // Check for existing pending request
    Optional<FollowRequest> existingRequest = followRequestRepository.findByRequesterIdAndTargetId(principal.id(), targetUserId);
    if (existingRequest.isPresent()) {
        return new FollowUserResult.RequestAlreadyExists(existingRequest.get());
    }
    FollowRequest request = followRequestService.create(targetUserId, principal);
    if (request == null) {
        // TOCTOU: target switched to PUBLIC during create — instant follow happened
        Follow follow = followRepository.findByFollowerIdAndFollowingId(principal.id(), targetUserId)
                .orElseThrow(() -> new IllegalStateException("Expected follow after TOCTOU fallback"));
        return new FollowUserResult.InstantFollow(follow);
    }
    return new FollowUserResult.RequestSent(request);
}
```

Keep the existing instant follow logic for PUBLIC profiles. Update return type to `FollowUserResult.InstantFollow(savedFollow)`.

- [ ] **Step 3: Update FollowServiceImpl.blockUser()**

After the existing `followRepository.deleteByFollowerIdAndFollowing...` call, add:

```java
followRequestRepository.deleteByRequesterIdAndTargetIdOrRequesterIdAndTargetId(
        principal.id(), targetUserId, targetUserId, principal.id());
```

Inject `FollowRequestRepository` into the constructor.

- [ ] **Step 4: Update UserPreferencesService.updatePreferences()**

After the `profileVisibility` is set (after the `callIfNotOmittedRejectNull` line for profileVisibility), add:

```java
// Bulk-approve pending follow requests when switching from PRIVATE to PUBLIC
if (request.getProfileVisibility() != null
        && !request.getProfileVisibility().isOmitted()
        && request.getProfileVisibility().value() == ProfileVisibility.PUBLIC
        && preferences.getProfileVisibility() == ProfileVisibility.PRIVATE) {
    // Note: check BEFORE the set, since callIfNotOmittedRejectNull already set the value
    // We need to detect the transition, so read the old value before the set call
}
```

Actually, the transition detection needs to happen **before** the `callIfNotOmittedRejectNull` call for profileVisibility. Refactor:

```java
// Detect PRIVATE → PUBLIC transition before applying the update
ProfileVisibility oldVisibility = preferences.getProfileVisibility();
callIfNotOmittedRejectNull(request.getProfileVisibility(), preferences::setProfileVisibility, "profileVisibility");
ProfileVisibility newVisibility = preferences.getProfileVisibility();

if (oldVisibility == ProfileVisibility.PRIVATE && newVisibility == ProfileVisibility.PUBLIC) {
    followRequestService.bulkApprove(userId);
}
```

Inject `FollowRequestService` into `UserPreferencesService` constructor.

- [ ] **Step 5: Write/update tests for FollowServiceImpl**

Add tests to `FollowServiceImplTest.java`:

**`@Nested class FollowUser` (update existing):**
- `privateTarget_createsFollowRequest` — mock `userPreferencesService.getByUserId()` to return PRIVATE prefs → verify `followRequestService.create()` called, returns `RequestSent`
- `privateTarget_alreadyRequested_returnsAlreadyExists` — mock existing request → returns `RequestAlreadyExists`
- `publicTarget_instantFollow` — existing behavior, returns `InstantFollow`

**`@Nested class BlockUser` (update existing):**
- `blockUser_deletesPendingRequests` — verify `followRequestRepository.deleteByRequesterIdAndTargetId...` called

- [ ] **Step 6: Run tests**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.user.service.impl.FollowServiceImplTest"`

---

## Task 6: FollowRequestController + Input DTOs + Error DTOs

**Files:**
- Create: `src/main/java/com/wilton/playground/user/controller/FollowRequestController.java`
- Create: Input DTO records for approve/decline/cancel
- Create: Error DTO records
- Create: Response DTO records
- Modify: `src/main/java/com/wilton/playground/user/controller/FollowController.java` (update followUser mutation)

- [ ] **Step 1: Create input/response/error DTO records**

Follow the existing pattern (simple records in `user/controller/dto/`):

```java
// Input DTOs
public record ApproveFollowRequestInputGraphQLDto(Long requestId) {}
public record DeclineFollowRequestInputGraphQLDto(Long requestId) {}
public record CancelFollowRequestInputGraphQLDto(Long requestId) {}

// Response DTOs
public record FollowRequestSentResponseGraphQLDto(FollowRequestGraphQLDto followRequest) {}
public record ApproveFollowRequestResponseGraphQLDto(FollowGraphQLDto follow) {}
public record DeclineFollowRequestResponseGraphQLDto(Long id) {}
public record CancelFollowRequestResponseGraphQLDto(Long id) {}
```

Error DTOs in `common/controller/dto/error/`:

```java
public record FollowRequestNotFoundError(String message, Long requestId) {}
public record FollowRequestAlreadyExistsError(String message, Long requestId) {}
public record NotFollowRequestTargetError(String message, Long requestId) {}
public record NotFollowRequestRequesterError(String message, Long requestId) {}
```

- [ ] **Step 2: Create FollowRequestController**

Create `src/main/java/com/wilton/playground/user/controller/FollowRequestController.java`:

Mutations: `approveFollowRequest`, `declineFollowRequest`, `cancelFollowRequest` — follow the pattern from `GameInvitationController` (try/catch mapping exceptions to error DTOs). Use `ResourceNotFoundException` → `FollowRequestNotFoundError`.

Query: `followRequests(direction, scrollSubrange)` — delegates to repository with pagination.

Batch mappings:
- `@BatchMapping(typeName = "FollowRequest", field = "requester")` — resolve requester User
- `@BatchMapping(typeName = "FollowRequest", field = "target")` — resolve target User
- `@BatchMapping(typeName = "User", field = "viewerSentFollowRequest")` — for each User, check if viewer has a pending outgoing request
- `@BatchMapping(typeName = "User", field = "viewerReceivedFollowRequest")` — for each User, check if this user has sent a request to the viewer
- `@BatchMapping(typeName = "FollowRequestReceivedNotification", field = "followRequest")` — resolve the nullable follow request on notification

- [ ] **Step 3: Update FollowController.followUser()**

The `followUser` mutation now returns `FollowService.FollowUserResult` (sealed interface). Update the try block:

```java
try {
    FollowService.FollowUserResult result = followService.followUser(input.userId(), principal);
    return switch (result) {
        case FollowService.FollowUserResult.InstantFollow(Follow follow) -> {
            UserGraphQLDto userDto = conversionService.convert(follow.getFollowing(), UserGraphQLDto.class);
            yield new FollowUserResponseGraphQLDto(userDto);
        }
        case FollowService.FollowUserResult.RequestSent(FollowRequest request) -> {
            FollowRequestGraphQLDto dto = conversionService.convert(request, FollowRequestGraphQLDto.class);
            yield new FollowRequestSentResponseGraphQLDto(dto);
        }
        case FollowService.FollowUserResult.RequestAlreadyExists(FollowRequest request) ->
            new FollowRequestAlreadyExistsError("Follow request already pending", request.getId());
    };
} catch ...
```

- [ ] **Step 4: Add notification templates**

In `NotificationTemplate.java`, add:

```java
FOLLOW_REQUEST_RECEIVED,
FOLLOW_REQUEST_APPROVED,
```

- [ ] **Step 5: Add notification batch mappings**

In `NotificationController.java`, add batch mappings for:
- `FollowRequestReceivedNotification.requester` — resolve User from `requesterId` token
- `FollowRequestReceivedNotification.followRequest` — resolve nullable FollowRequest from `requestId` token
- `FollowRequestApprovedNotification.approver` — resolve User from `approverId` token

Follow the existing `NewFollowerNotification.follower` pattern.

- [ ] **Step 6: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`

---

## Task 7: Controller Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/user/controller/FollowRequestControllerGraphQlTest.java`
- Modify: `src/test/java/com/wilton/playground/user/controller/FollowControllerGraphQlTest.java`

- [ ] **Step 1: Create FollowRequestControllerGraphQlTest**

Test the approve, decline, cancel mutations and the followRequests query. Mock `FollowRequestService`. Follow `AbstractGraphQlTest` patterns.

- [ ] **Step 2: Update FollowControllerGraphQlTest**

Add test for `followUser` returning `FollowRequestSentResponse` when target is PRIVATE. Add test for `FollowRequestAlreadyExistsError`.

- [ ] **Step 3: Run controller tests**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.*"`

---

## Task 8: Integration Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/FollowRequestIntegrationTest.java`

- [ ] **Step 1: Create integration test class**

Extend `AbstractIntegrationTest`. Test the full flow:

- `followPrivateUser_createsRequest` — follow PRIVATE user → verify `FollowRequestSentResponse`, verify `viewerSentFollowRequest` populated
- `approveFollowRequest_createsFollow` — approve → verify follow exists, requester sees full profile
- `declineFollowRequest_deletesRequest` — decline → verify request gone, requester can re-request
- `cancelFollowRequest_deletesRequest` — cancel → verify request gone
- `blockUserWithPendingRequest_deletesRequest` — block → verify request deleted
- `privateToPublic_bulkApprovesRequests` — set PRIVATE, receive requests, switch to PUBLIC → verify all auto-approved
- `followRequestsQuery_incoming` — query incoming requests
- `followRequestsQuery_outgoing` — query outgoing requests
- `followRequestNotifications_delivered` — verify both notification types

- [ ] **Step 2: Run integration tests**

Run: `./gradlew test --tests "com.wilton.playground.integration.FollowRequestIntegrationTest"`

---

## Task 9: Full Test Suite + Docs

- [ ] **Step 1: Run full test suite**

Run: `./gradlew spotlessApply && ./gradlew test`

- [ ] **Step 2: Update authorization.md**

Update `docs/authorization.md`:
- Document the follow request approval flow for PRIVATE profiles
- Document that `followUser` now routes to request or instant follow based on `profileVisibility`
- Document the consent-based masking decision for `FollowRequest.requester`/`target` and notification fields
- Document the approve/decline/cancel authorization model (target-only for approve/decline, requester-only for cancel)
