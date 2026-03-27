# Follow Request Approval — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When a PRIVATE user receives a follow, create a pending `FollowRequest` instead of an instant follow. The target must approve or decline. Cancellation, blocking cleanup, and bulk-approve on PRIVATE→PUBLIC switch are included.

**Architecture:** New `follow_request` table + JPA entity. New `FollowRequestService` handles create/approve/decline/cancel/bulk-approve. `FollowServiceImpl.followUser()` returns a sealed `FollowUserResult` and routes to request or instant follow based on `profileVisibility`. New `FollowRequestController` for GraphQL mutations, query, and batch mappings. Two new notification templates. Security: TOCTOU re-checks, notification spam prevention, authorization oracle prevention.

**Tech Stack:** Java 25, Spring Boot 4, Spring GraphQL, JPA/Hibernate, PostgreSQL, JUnit 5/Mockito/Testcontainers

**Spec:** `.claudedoc/feature-0081-follow-request-approval/follow-request-approval-design.md`

**Skills:** @java-best-practice @springboot-patterns @graphql-best-practice @springboot-test-driven-development @jpa-patterns @postgres-patterns

---

## File Structure

### New Files

| File | Purpose |
|------|---------|
| `src/main/java/com/wilton/playground/user/domain/FollowRequest.java` | JPA entity for `follow_request` table |
| `src/main/java/com/wilton/playground/user/domain/FollowRequestDirection.java` | Enum for INCOMING/OUTGOING query direction |
| `src/main/java/com/wilton/playground/user/repository/FollowRequestRepository.java` | Spring Data JPA repository |
| `src/main/java/com/wilton/playground/user/service/FollowRequestService.java` | Business logic: create, approve, decline, cancel, bulkApprove |
| `src/main/java/com/wilton/playground/user/controller/FollowRequestController.java` | GraphQL mutations, query, batch mappings |
| `src/main/java/com/wilton/playground/user/controller/dto/FollowRequestGraphQLDto.java` | GraphQL DTO |
| `src/main/java/com/wilton/playground/user/controller/converter/FollowRequestToFollowRequestGraphQLDto.java` | Entity → DTO converter |
| `src/main/java/com/wilton/playground/user/controller/dto/ApproveFollowRequestInputGraphQLDto.java` | Input DTO |
| `src/main/java/com/wilton/playground/user/controller/dto/DeclineFollowRequestInputGraphQLDto.java` | Input DTO |
| `src/main/java/com/wilton/playground/user/controller/dto/CancelFollowRequestInputGraphQLDto.java` | Input DTO |
| `src/main/java/com/wilton/playground/user/controller/dto/FollowRequestSentResponseGraphQLDto.java` | Response DTO |
| `src/main/java/com/wilton/playground/user/controller/dto/ApproveFollowRequestResponseGraphQLDto.java` | Response DTO |
| `src/main/java/com/wilton/playground/user/controller/dto/DeclineFollowRequestResponseGraphQLDto.java` | Response DTO |
| `src/main/java/com/wilton/playground/user/controller/dto/CancelFollowRequestResponseGraphQLDto.java` | Response DTO |
| `src/main/java/com/wilton/playground/common/controller/dto/error/FollowRequestNotFoundError.java` | Error DTO |
| `src/main/java/com/wilton/playground/common/controller/dto/error/FollowRequestAlreadyExistsError.java` | Error DTO |
| `src/main/java/com/wilton/playground/common/controller/dto/error/NotFollowRequestTargetError.java` | Error DTO |
| `src/main/java/com/wilton/playground/common/controller/dto/error/NotFollowRequestRequesterError.java` | Error DTO |
| `src/main/java/com/wilton/playground/notification/controller/dto/FollowRequestReceivedNotificationGraphQLDto.java` | Notification DTO |
| `src/main/java/com/wilton/playground/notification/controller/dto/FollowRequestApprovedNotificationGraphQLDto.java` | Notification DTO |
| `src/main/resources/graphql/follow-request.graphqls` | GraphQL schema |
| `src/test/java/com/wilton/playground/user/service/FollowRequestServiceTest.java` | Unit tests |
| `src/test/java/com/wilton/playground/user/controller/FollowRequestControllerGraphQlTest.java` | Controller tests |
| `src/test/java/com/wilton/playground/integration/FollowRequestIntegrationTest.java` | Integration tests |

### Modified Files

| File | Change |
|------|--------|
| `src/main/resources/db/migration/V1__initial_schema.sql` | Add `follow_request` sequence + table |
| `src/main/java/com/wilton/playground/user/repository/FollowRepository.java` | Add `insertIgnoreDuplicate` native query for bulk-approve race safety |
| `src/main/java/com/wilton/playground/notification/repository/NotificationRepository.java` | Add `deleteUnreadFollowRequestReceivedNotifications` native query for cancel spam prevention |
| `src/main/java/com/wilton/playground/common/notification/NotificationTemplate.java` | Add `FOLLOW_REQUEST_RECEIVED`, `FOLLOW_REQUEST_APPROVED` |
| `src/main/java/com/wilton/playground/notification/controller/converter/NotificationToNotificationGraphQLDto.java` | Add switch cases for new templates |
| `src/main/java/com/wilton/playground/user/service/FollowService.java` | Add sealed `FollowUserResult`, change `followUser` return type |
| `src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java` | Route to `FollowRequestService` for PRIVATE targets, delete requests on block |
| `src/main/java/com/wilton/playground/user/service/UserPreferencesService.java` | Detect PRIVATE→PUBLIC transition, trigger bulk-approve |
| `src/main/java/com/wilton/playground/user/controller/FollowController.java` | Handle sealed `FollowUserResult` in `followUser` mutation |
| `src/main/java/com/wilton/playground/notification/controller/NotificationController.java` | Add batch mappings for new notification types |
| `src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java` | Register 3 new result unions |
| `src/main/java/com/wilton/playground/configuration/WebConfiguration.java` | Register `FollowRequestToFollowRequestGraphQLDto` converter |
| `src/main/resources/graphql/user.graphqls` | Add `viewerSentFollowRequest`, `viewerReceivedFollowRequest`, update `FollowUserResult` union, add notification types |
| `src/main/resources/graphql/schema.graphqls` | Add `followRequests` query, add 3 follow request mutations |
| `src/test/java/com/wilton/playground/user/service/impl/FollowServiceImplTest.java` | Update for sealed return type, add PRIVATE routing tests |
| `src/test/java/com/wilton/playground/user/controller/FollowControllerGraphQlTest.java` | Update for sealed return type, add new union member tests |

---

## Task 1: Data Layer — Migration + Entity + Repository + DTO + Converter

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`
- Create: `src/main/java/com/wilton/playground/user/domain/FollowRequest.java`
- Create: `src/main/java/com/wilton/playground/user/domain/FollowRequestDirection.java`
- Create: `src/main/java/com/wilton/playground/user/repository/FollowRequestRepository.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/FollowRequestGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/converter/FollowRequestToFollowRequestGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`
- Modify: `src/main/java/com/wilton/playground/user/repository/FollowRepository.java`
- Modify: `src/main/java/com/wilton/playground/notification/repository/NotificationRepository.java`

- [ ] **Step 1: Add sequence to V1 migration**

In `src/main/resources/db/migration/V1__initial_schema.sql`, add the sequence in the sequences block (after the `follow_seq` line, near line 17):

```sql
CREATE SEQUENCE follow_request_seq START WITH 1 INCREMENT BY 50 CACHE 50;
```

- [ ] **Step 2: Add table to V1 migration**

In `V1__initial_schema.sql`, add the table after the `follow` table's indexes (after `CREATE INDEX follow_following_id_idx ...`, before the `user_block` table):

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

- [ ] **Step 3: Create FollowRequest entity**

Create `src/main/java/com/wilton/playground/user/domain/FollowRequest.java`:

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

- [ ] **Step 4: Create FollowRequestDirection enum**

Create `src/main/java/com/wilton/playground/user/domain/FollowRequestDirection.java`:

```java
package com.wilton.playground.user.domain;

public enum FollowRequestDirection {
    INCOMING,
    OUTGOING
}
```

- [ ] **Step 5: Create FollowRequestRepository**

Create `src/main/java/com/wilton/playground/user/repository/FollowRequestRepository.java`:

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

- [ ] **Step 6: Add insertIgnoreDuplicate to FollowRepository**

In `src/main/java/com/wilton/playground/user/repository/FollowRepository.java`, add this method. This is needed for bulk-approve race safety — derived queries cannot express `ON CONFLICT DO NOTHING`, justifying the `@Query` annotation:

```java
import org.springframework.data.jpa.repository.Modifying;

// Add at the end of the interface:

/**
 * Insert a follow row, ignoring duplicates. Used by bulk-approve for concurrent-approve safety.
 * Returns 1 if inserted, 0 if the (follower_id, following_id) pair already exists.
 * Derived queries cannot express ON CONFLICT, justifying the native @Query.
 */
@Modifying
@Query(
        value =
                "INSERT INTO follow (id, follower_id, following_id, created_date, last_modified_date) "
                        + "VALUES (nextval('follow_seq'), :followerId, :followingId, now(), now()) "
                        + "ON CONFLICT (follower_id, following_id) DO NOTHING",
        nativeQuery = true)
int insertIgnoreDuplicate(@Param("followerId") String followerId, @Param("followingId") String followingId);
```

- [ ] **Step 7: Add notification spam prevention query to NotificationRepository**

In `src/main/java/com/wilton/playground/notification/repository/NotificationRepository.java`, add this method. Cancel follow request deletes unread notifications for the requester→target pair. This requires native SQL because the `requesterId` is stored in the JSON `token_map` column:

```java
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// Add at the end of the interface:

/**
 * Delete unread FOLLOW_REQUEST_RECEIVED notifications for a specific requester→target pair.
 * Used for spam prevention when cancelling a follow request (prevents cancel+re-request loop
 * from flooding the target's notification inbox). Native query needed to access JSON token_map field.
 */
@Modifying
@Query(
        value =
                "DELETE FROM notification WHERE template = 'FOLLOW_REQUEST_RECEIVED' "
                        + "AND user_id = :targetId AND is_read = false "
                        + "AND token_map->>'requesterId' = :requesterId",
        nativeQuery = true)
void deleteUnreadFollowRequestReceivedNotifications(
        @Param("targetId") String targetId, @Param("requesterId") String requesterId);
```

- [ ] **Step 8: Create FollowRequestGraphQLDto**

Create `src/main/java/com/wilton/playground/user/controller/dto/FollowRequestGraphQLDto.java`:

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

- [ ] **Step 9: Create converter**

Create `src/main/java/com/wilton/playground/user/controller/converter/FollowRequestToFollowRequestGraphQLDto.java`:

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

- [ ] **Step 10: Register converter in WebConfiguration**

In `src/main/java/com/wilton/playground/configuration/WebConfiguration.java`, in the `addFormatters` method, add in alphabetical order (after `FollowToFollowGraphQLDto`):

```java
registry.addConverter(new FollowRequestToFollowRequestGraphQLDto());
```

Add the import:
```java
import com.wilton.playground.user.controller.converter.FollowRequestToFollowRequestGraphQLDto;
```

- [ ] **Step 11: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`

- [ ] **Step 12: Commit**

```
git add -A && git commit -m "feat(follow-request): add data layer — migration, entity, repository, DTO, converter (#81)"
```

---

## Task 2: GraphQL Schema + Notification Wiring

**Files:**
- Create: `src/main/resources/graphql/follow-request.graphqls`
- Modify: `src/main/resources/graphql/user.graphqls`
- Modify: `src/main/resources/graphql/schema.graphqls`
- Modify: `src/main/java/com/wilton/playground/common/notification/NotificationTemplate.java`
- Create: `src/main/java/com/wilton/playground/notification/controller/dto/FollowRequestReceivedNotificationGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/notification/controller/dto/FollowRequestApprovedNotificationGraphQLDto.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/converter/NotificationToNotificationGraphQLDto.java`

**Why these are one task:** Adding enum values to `NotificationTemplate` breaks the exhaustive switch in `NotificationToNotificationGraphQLDto`. Both must be updated atomically.

- [ ] **Step 1: Create follow-request.graphqls**

Create `src/main/resources/graphql/follow-request.graphqls`:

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
```

- [ ] **Step 2: Update user.graphqls**

In `src/main/resources/graphql/user.graphqls`:

**2a.** Add two fields to the `User` type, after `userFollowsViewer`:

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

**2b.** Update the `FollowUserResult` union to include the two new types:

```graphql
union FollowUserResult = FollowUserResponse | FollowRequestSentResponse | FollowRequestAlreadyExistsError | UserNotFoundError | SelfActionError | UserBlockedError
```

**2c.** Add notification types at the end of the file (after `GameInvitationReceivedNotification`, before `NotificationEdge`):

```graphql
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

- [ ] **Step 3: Update schema.graphqls**

In `src/main/resources/graphql/schema.graphqls`:

**3a.** Add to the `Query` type (after `notifications`):

```graphql
  """
  Get follow requests for the current user.
  INCOMING: requests others have sent to you. OUTGOING: requests you have sent.
  Ordered by createdDate DESC. Use first/after.
  """
  followRequests(direction: FollowRequestDirection!, first: Int, after: String, last: Int, before: String): FollowRequestConnection!
```

**3b.** Add to the `Mutation` type (after `unblockUser`):

```graphql
  """
  Approve a follow request. Only the target can approve.
  """
  approveFollowRequest(input: ApproveFollowRequestInput!): ApproveFollowRequestResult!
  """
  Decline a follow request. Only the target can decline. Silent — no notification sent.
  """
  declineFollowRequest(input: DeclineFollowRequestInput!): DeclineFollowRequestResult!
  """
  Cancel an outgoing follow request. Only the requester can cancel.
  """
  cancelFollowRequest(input: CancelFollowRequestInput!): CancelFollowRequestResult!
```

- [ ] **Step 4: Add notification templates**

In `src/main/java/com/wilton/playground/common/notification/NotificationTemplate.java`, add the two new values:

```java
public enum NotificationTemplate {
    GAME_STARTED,
    NEW_FOLLOWER,
    GAME_INVITATION_RECEIVED,
    FOLLOW_REQUEST_RECEIVED,
    FOLLOW_REQUEST_APPROVED;
}
```

- [ ] **Step 5: Create FollowRequestReceivedNotificationGraphQLDto**

Create `src/main/java/com/wilton/playground/notification/controller/dto/FollowRequestReceivedNotificationGraphQLDto.java`:

```java
package com.wilton.playground.notification.controller.dto;

public class FollowRequestReceivedNotificationGraphQLDto extends NotificationGraphQLDto {
    private String requesterId;
    private Long requestId;

    public String getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(String requesterId) {
        this.requesterId = requesterId;
    }

    public Long getRequestId() {
        return requestId;
    }

    public void setRequestId(Long requestId) {
        this.requestId = requestId;
    }
}
```

- [ ] **Step 6: Create FollowRequestApprovedNotificationGraphQLDto**

Create `src/main/java/com/wilton/playground/notification/controller/dto/FollowRequestApprovedNotificationGraphQLDto.java`:

```java
package com.wilton.playground.notification.controller.dto;

public class FollowRequestApprovedNotificationGraphQLDto extends NotificationGraphQLDto {
    private String approverId;

    public String getApproverId() {
        return approverId;
    }

    public void setApproverId(String approverId) {
        this.approverId = approverId;
    }
}
```

- [ ] **Step 7: Update NotificationToNotificationGraphQLDto exhaustive switch**

In `src/main/java/com/wilton/playground/notification/controller/converter/NotificationToNotificationGraphQLDto.java`, add two new cases to the switch in the `convert` method (after the `GAME_INVITATION_RECEIVED` case):

```java
            case FOLLOW_REQUEST_RECEIVED -> {
                FollowRequestReceivedNotificationGraphQLDto dto =
                        new FollowRequestReceivedNotificationGraphQLDto();
                setCommonFields(dto, source);
                Object requesterId = source.getTokenMap().get("requesterId");
                dto.setRequesterId(requesterId != null ? requesterId.toString() : null);
                Object requestId = source.getTokenMap().get("requestId");
                dto.setRequestId(requestId != null ? ((Number) requestId).longValue() : null);
                yield dto;
            }
            case FOLLOW_REQUEST_APPROVED -> {
                FollowRequestApprovedNotificationGraphQLDto dto =
                        new FollowRequestApprovedNotificationGraphQLDto();
                setCommonFields(dto, source);
                Object approverId = source.getTokenMap().get("approverId");
                dto.setApproverId(approverId != null ? approverId.toString() : null);
                yield dto;
            }
```

Add the imports:
```java
import com.wilton.playground.notification.controller.dto.FollowRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestApprovedNotificationGraphQLDto;
```

- [ ] **Step 8: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`

- [ ] **Step 9: Commit**

```
git add -A && git commit -m "feat(follow-request): add GraphQL schema and notification wiring (#81)"
```

---

## Task 3: FollowRequestService + Unit Tests (TDD)

**Files:**
- Create: `src/main/java/com/wilton/playground/user/service/FollowRequestService.java`
- Create: `src/test/java/com/wilton/playground/user/service/FollowRequestServiceTest.java`

This is the core business logic. Follow TDD strictly.

### Service Design Decisions

**Sealed result for `create()`** (fixes plan issue #6 — no null returns):
```java
public sealed interface CreateFollowRequestResult {
    record RequestCreated(FollowRequest followRequest) implements CreateFollowRequestResult {}
    record InstantFollowCreated(Follow follow) implements CreateFollowRequestResult {}
}
```

**`create()` receives pre-loaded users** — caller (`FollowServiceImpl.followUser()`) already loaded users, did self-check, block-check, existing-follow-check, and existing-request-check. The `create()` method only handles the TOCTOU re-read of `profileVisibility` and the actual creation.

**`approve()` returns the created `Follow`** — caller maps it to `ApproveFollowRequestResponse`.

**`bulkApprove()` uses `FollowRepository.insertIgnoreDuplicate()`** (fixes plan issue #4 — no `DataIntegrityViolationException` inside `@Transactional`).

**`cancel()` uses `NotificationRepository.deleteUnreadFollowRequestReceivedNotifications()`** (fixes plan issue #7 — spam prevention query).

**All methods have `@Transactional`** (fixes plan issue #5).

- [ ] **Step 1: Write failing tests — Create nested class**

Create `src/test/java/com/wilton/playground/user/service/FollowRequestServiceTest.java`:

```java
package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.UserBlockRepository;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class FollowRequestServiceTest {

    private FollowRequestService followRequestService;

    @Mock
    private FollowRequestRepository followRequestRepository;

    @Mock
    private FollowRepository followRepository;

    @Mock
    private UserPreferencesService userPreferencesService;

    @Mock
    private UserBlockRepository userBlockRepository;

    @Mock
    private NotificationPublisher notificationPublisher;

    @Mock
    private NotificationRepository notificationRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        followRequestService = new FollowRequestService(
                followRequestRepository,
                followRepository,
                userPreferencesService,
                userBlockRepository,
                notificationPublisher,
                notificationRepository);
    }

    // -------------------------------------------------------------------------
    // create
    // -------------------------------------------------------------------------

    @Nested
    class Create {

        @Test
        void privateTarget_createsRequestAndPublishesNotification() {
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            UserPreferences prefs = createPrefs(ProfileVisibility.PRIVATE);
            FollowRequest savedRequest = createFollowRequest(1L, requester, target);

            when(userPreferencesService.getByUserId("user-b")).thenReturn(prefs);
            when(followRequestRepository.save(any(FollowRequest.class))).thenReturn(savedRequest);

            FollowRequestService.CreateFollowRequestResult result =
                    followRequestService.create(requester, target);

            assertThat(result).isInstanceOf(FollowRequestService.CreateFollowRequestResult.RequestCreated.class);
            FollowRequestService.CreateFollowRequestResult.RequestCreated requestCreated =
                    (FollowRequestService.CreateFollowRequestResult.RequestCreated) result;
            assertThat(requestCreated.followRequest()).isSameAs(savedRequest);

            ArgumentCaptor<CreateNotificationRequest> captor =
                    ArgumentCaptor.forClass(CreateNotificationRequest.class);
            verify(notificationPublisher).publish(captor.capture());
            assertThat(captor.getValue().getTemplate()).isEqualTo(NotificationTemplate.FOLLOW_REQUEST_RECEIVED);
            assertThat(captor.getValue().getRecipientId()).isEqualTo("user-b");
            assertThat(captor.getValue().getTokenMap()).containsEntry("requesterId", "user-a");
        }

        @Test
        void toctouVisibilityChange_createsInstantFollow() {
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            UserPreferences prefs = createPrefs(ProfileVisibility.PUBLIC);
            Follow savedFollow = createFollow(requester, target);

            when(userPreferencesService.getByUserId("user-b")).thenReturn(prefs);
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);

            FollowRequestService.CreateFollowRequestResult result =
                    followRequestService.create(requester, target);

            assertThat(result)
                    .isInstanceOf(FollowRequestService.CreateFollowRequestResult.InstantFollowCreated.class);
            FollowRequestService.CreateFollowRequestResult.InstantFollowCreated instantFollow =
                    (FollowRequestService.CreateFollowRequestResult.InstantFollowCreated) result;
            assertThat(instantFollow.follow()).isSameAs(savedFollow);

            verify(followRequestRepository, never()).save(any(FollowRequest.class));
            ArgumentCaptor<CreateNotificationRequest> captor =
                    ArgumentCaptor.forClass(CreateNotificationRequest.class);
            verify(notificationPublisher).publish(captor.capture());
            assertThat(captor.getValue().getTemplate()).isEqualTo(NotificationTemplate.NEW_FOLLOWER);
        }
    }

    // -------------------------------------------------------------------------
    // approve
    // -------------------------------------------------------------------------

    @Nested
    class Approve {

        @Test
        void validApproval_deletesRequestCreatesFollowPublishesNotifications() {
            PlaygroundPrincipal principal = createPrincipal("user-b");
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            FollowRequest request = createFollowRequest(1L, requester, target);
            Follow savedFollow = createFollow(requester, target);

            when(followRequestRepository.findById(1L)).thenReturn(Optional.of(request));
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false);

            Follow result = followRequestService.approve(1L, principal);

            assertThat(result).isSameAs(savedFollow);
            verify(followRequestRepository).delete(request);
            verify(followRepository).save(any(Follow.class));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<CreateNotificationRequest>> captor =
                    ArgumentCaptor.forClass(List.class);
            verify(notificationPublisher).publish(captor.capture());
            List<CreateNotificationRequest> notifications = captor.getValue();
            assertThat(notifications).hasSize(2);
            assertThat(notifications.get(0).getTemplate())
                    .isEqualTo(NotificationTemplate.FOLLOW_REQUEST_APPROVED);
            assertThat(notifications.get(0).getRecipientId()).isEqualTo("user-a");
            assertThat(notifications.get(1).getTemplate()).isEqualTo(NotificationTemplate.NEW_FOLLOWER);
            assertThat(notifications.get(1).getRecipientId()).isEqualTo("user-b");
        }

        @Test
        void notFound_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal("user-b");
            when(followRequestRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> followRequestService.approve(99L, principal))
                    .isInstanceOf(com.wilton.playground.common.exception.ResourceNotFoundException.class);
        }

        @Test
        void notTarget_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal("user-c");
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            FollowRequest request = createFollowRequest(1L, requester, target);

            when(followRequestRepository.findById(1L)).thenReturn(Optional.of(request));

            assertThatThrownBy(() -> followRequestService.approve(1L, principal))
                    .isInstanceOf(com.wilton.playground.common.exception.ResourceNotFoundException.class);
        }

        @Test
        void toctouBlockCheck_deletesFollowAndThrows() {
            PlaygroundPrincipal principal = createPrincipal("user-b");
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            FollowRequest request = createFollowRequest(1L, requester, target);
            Follow savedFollow = createFollow(requester, target);

            when(followRequestRepository.findById(1L)).thenReturn(Optional.of(request));
            when(followRepository.save(any(Follow.class))).thenReturn(savedFollow);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(true);

            assertThatThrownBy(() -> followRequestService.approve(1L, principal))
                    .isInstanceOf(AccessDeniedException.class);

            verify(followRepository).delete(savedFollow);
        }
    }

    // -------------------------------------------------------------------------
    // decline
    // -------------------------------------------------------------------------

    @Nested
    class Decline {

        @Test
        void validDecline_deletesRequest() {
            PlaygroundPrincipal principal = createPrincipal("user-b");
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            FollowRequest request = createFollowRequest(1L, requester, target);

            when(followRequestRepository.findById(1L)).thenReturn(Optional.of(request));

            followRequestService.decline(1L, principal);

            verify(followRequestRepository).delete(request);
        }

        @Test
        void notFound_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal("user-b");
            when(followRequestRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> followRequestService.decline(99L, principal))
                    .isInstanceOf(com.wilton.playground.common.exception.ResourceNotFoundException.class);
        }

        @Test
        void notTarget_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal("user-c");
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            FollowRequest request = createFollowRequest(1L, requester, target);

            when(followRequestRepository.findById(1L)).thenReturn(Optional.of(request));

            assertThatThrownBy(() -> followRequestService.decline(1L, principal))
                    .isInstanceOf(com.wilton.playground.common.exception.ResourceNotFoundException.class);
        }
    }

    // -------------------------------------------------------------------------
    // cancel
    // -------------------------------------------------------------------------

    @Nested
    class Cancel {

        @Test
        void validCancel_deletesRequestAndCleansUpNotifications() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            FollowRequest request = createFollowRequest(1L, requester, target);

            when(followRequestRepository.findById(1L)).thenReturn(Optional.of(request));

            followRequestService.cancel(1L, principal);

            verify(followRequestRepository).delete(request);
            verify(notificationRepository)
                    .deleteUnreadFollowRequestReceivedNotifications("user-b", "user-a");
        }

        @Test
        void notFound_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            when(followRequestRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> followRequestService.cancel(99L, principal))
                    .isInstanceOf(com.wilton.playground.common.exception.ResourceNotFoundException.class);
        }

        @Test
        void notRequester_throwsResourceNotFound() {
            PlaygroundPrincipal principal = createPrincipal("user-c");
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            FollowRequest request = createFollowRequest(1L, requester, target);

            when(followRequestRepository.findById(1L)).thenReturn(Optional.of(request));

            assertThatThrownBy(() -> followRequestService.cancel(1L, principal))
                    .isInstanceOf(com.wilton.playground.common.exception.ResourceNotFoundException.class);
        }
    }

    // -------------------------------------------------------------------------
    // bulkApprove
    // -------------------------------------------------------------------------

    @Nested
    class BulkApprove {

        @Test
        void noPendingRequests_doesNothing() {
            when(followRequestRepository.findByTargetId("user-b")).thenReturn(List.of());

            followRequestService.bulkApprove("user-b");

            verify(followRepository, never()).insertIgnoreDuplicate(any(), any());
        }

        @Test
        void pendingRequests_approvesAllAndPublishesNotifications() {
            PlaygroundUser requester1 = createUser("user-a");
            PlaygroundUser requester2 = createUser("user-c");
            PlaygroundUser target = createUser("user-b");
            FollowRequest req1 = createFollowRequest(1L, requester1, target);
            FollowRequest req2 = createFollowRequest(2L, requester2, target);

            when(followRequestRepository.findByTargetId("user-b")).thenReturn(List.of(req1, req2));
            when(followRepository.insertIgnoreDuplicate("user-a", "user-b")).thenReturn(1);
            when(followRepository.insertIgnoreDuplicate("user-c", "user-b")).thenReturn(1);

            followRequestService.bulkApprove("user-b");

            verify(followRepository).insertIgnoreDuplicate("user-a", "user-b");
            verify(followRepository).insertIgnoreDuplicate("user-c", "user-b");
            verify(followRequestRepository).deleteAll(List.of(req1, req2));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<CreateNotificationRequest>> captor =
                    ArgumentCaptor.forClass(List.class);
            verify(notificationPublisher).publish(captor.capture());
            assertThat(captor.getValue()).hasSize(4);
        }

        @Test
        void concurrentApprove_skipsAlreadyInsertedFollow() {
            PlaygroundUser requester = createUser("user-a");
            PlaygroundUser target = createUser("user-b");
            FollowRequest req = createFollowRequest(1L, requester, target);

            when(followRequestRepository.findByTargetId("user-b")).thenReturn(List.of(req));
            when(followRepository.insertIgnoreDuplicate("user-a", "user-b")).thenReturn(0);

            followRequestService.bulkApprove("user-b");

            verify(followRequestRepository).deleteAll(List.of(req));
            verify(notificationPublisher, never()).publish(any(List.class));
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
    }

    private PlaygroundUser createUser(String userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        return user;
    }

    private FollowRequest createFollowRequest(Long id, PlaygroundUser requester, PlaygroundUser target) {
        FollowRequest request = new FollowRequest();
        request.setId(id);
        request.setRequester(requester);
        request.setTarget(target);
        return request;
    }

    private Follow createFollow(PlaygroundUser follower, PlaygroundUser following) {
        Follow follow = new Follow();
        follow.setFollower(follower);
        follow.setFollowing(following);
        return follow;
    }

    private UserPreferences createPrefs(ProfileVisibility visibility) {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(visibility);
        return prefs;
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "com.wilton.playground.user.service.FollowRequestServiceTest"`

Expected: Compilation failure — `FollowRequestService` does not exist yet.

- [ ] **Step 3: Implement FollowRequestService**

Create `src/main/java/com/wilton/playground/user/service/FollowRequestService.java`:

```java
package com.wilton.playground.user.service;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.notification.repository.NotificationRepository;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRepository;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.repository.UserBlockRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FollowRequestService {

    private static final Logger log = LoggerFactory.getLogger(FollowRequestService.class);

    private final FollowRequestRepository followRequestRepository;
    private final FollowRepository followRepository;
    private final UserPreferencesService userPreferencesService;
    private final UserBlockRepository userBlockRepository;
    private final NotificationPublisher notificationPublisher;
    private final NotificationRepository notificationRepository;

    public sealed interface CreateFollowRequestResult {
        record RequestCreated(FollowRequest followRequest) implements CreateFollowRequestResult {}
        record InstantFollowCreated(Follow follow) implements CreateFollowRequestResult {}
    }

    @Autowired
    public FollowRequestService(
            FollowRequestRepository followRequestRepository,
            FollowRepository followRepository,
            UserPreferencesService userPreferencesService,
            UserBlockRepository userBlockRepository,
            NotificationPublisher notificationPublisher,
            NotificationRepository notificationRepository) {
        this.followRequestRepository = followRequestRepository;
        this.followRepository = followRepository;
        this.userPreferencesService = userPreferencesService;
        this.userBlockRepository = userBlockRepository;
        this.notificationPublisher = notificationPublisher;
        this.notificationRepository = notificationRepository;
    }

    /**
     * Create a follow request. The caller (FollowServiceImpl.followUser) already validated:
     * self-check, block-check, existing-follow-check, existing-request-check.
     * This method handles the TOCTOU re-read of profileVisibility and the actual creation.
     */
    @Transactional
    public CreateFollowRequestResult create(PlaygroundUser requesterUser, PlaygroundUser targetUser) {
        // TOCTOU: re-read profileVisibility inside this transaction
        UserPreferences prefs = userPreferencesService.getByUserId(targetUser.getId());
        if (prefs.getProfileVisibility() == ProfileVisibility.PUBLIC) {
            // Target switched to PUBLIC — create instant follow instead
            Follow follow = new Follow();
            follow.setFollower(requesterUser);
            follow.setFollowing(targetUser);
            Follow saved = followRepository.save(follow);

            notificationPublisher.publish(CreateNotificationRequest.builder()
                    .template(NotificationTemplate.NEW_FOLLOWER)
                    .recipientId(targetUser.getId())
                    .tokenMap(Map.of("followerId", requesterUser.getId()))
                    .build());

            log.debug(
                    "TOCTOU: target {} switched to PUBLIC, created instant follow for {}",
                    targetUser.getId(),
                    requesterUser.getId());
            return new CreateFollowRequestResult.InstantFollowCreated(saved);
        }

        // Still PRIVATE — create follow request
        FollowRequest request = new FollowRequest();
        request.setRequester(requesterUser);
        request.setTarget(targetUser);
        FollowRequest saved = followRequestRepository.save(request);

        notificationPublisher.publish(CreateNotificationRequest.builder()
                .template(NotificationTemplate.FOLLOW_REQUEST_RECEIVED)
                .recipientId(targetUser.getId())
                .tokenMap(Map.of("requesterId", requesterUser.getId(), "requestId", saved.getId()))
                .build());

        log.debug("User {} sent follow request to {}", requesterUser.getId(), targetUser.getId());
        return new CreateFollowRequestResult.RequestCreated(saved);
    }

    /**
     * Approve a follow request. Only the target can approve.
     * Oracle prevention: returns the same error for "not found" and "not target".
     */
    @Transactional
    public Follow approve(Long requestId, com.wilton.playground.user.PlaygroundPrincipal principal) {
        FollowRequest request = followRequestRepository
                .findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("FollowRequest", "id", requestId));

        // Oracle prevention: same error for "not found" and "not target"
        if (!request.getTarget().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("FollowRequest", "id", requestId);
        }

        followRequestRepository.delete(request);

        Follow follow = new Follow();
        follow.setFollower(request.getRequester());
        follow.setFollowing(request.getTarget());
        Follow saved = followRepository.save(follow);

        // TOCTOU block re-check: a concurrent blockUser may have created a block
        boolean blocked = userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                request.getRequester().getId(), principal.id(), principal.id(), request.getRequester().getId());
        if (blocked) {
            followRepository.delete(saved);
            throw new AccessDeniedException("Cannot approve: one of the users has blocked the other");
        }

        notificationPublisher.publish(List.of(
                CreateNotificationRequest.builder()
                        .template(NotificationTemplate.FOLLOW_REQUEST_APPROVED)
                        .recipientId(request.getRequester().getId())
                        .tokenMap(Map.of("approverId", principal.id()))
                        .build(),
                CreateNotificationRequest.builder()
                        .template(NotificationTemplate.NEW_FOLLOWER)
                        .recipientId(principal.id())
                        .tokenMap(Map.of("followerId", request.getRequester().getId()))
                        .build()));

        log.debug(
                "User {} approved follow request {} from {}",
                principal.id(),
                requestId,
                request.getRequester().getId());
        return saved;
    }

    /**
     * Decline a follow request. Only the target can decline. Silent — no notification.
     * Oracle prevention: same error for "not found" and "not target".
     */
    @Transactional
    public void decline(Long requestId, com.wilton.playground.user.PlaygroundPrincipal principal) {
        FollowRequest request = followRequestRepository
                .findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("FollowRequest", "id", requestId));

        if (!request.getTarget().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("FollowRequest", "id", requestId);
        }

        followRequestRepository.delete(request);
        log.debug("User {} declined follow request {}", principal.id(), requestId);
    }

    /**
     * Cancel an outgoing follow request. Only the requester can cancel.
     * Deletes unread FOLLOW_REQUEST_RECEIVED notifications for this pair (spam prevention).
     * Oracle prevention: same error for "not found" and "not requester".
     */
    @Transactional
    public void cancel(Long requestId, com.wilton.playground.user.PlaygroundPrincipal principal) {
        FollowRequest request = followRequestRepository
                .findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("FollowRequest", "id", requestId));

        if (!request.getRequester().getId().equals(principal.id())) {
            throw new ResourceNotFoundException("FollowRequest", "id", requestId);
        }

        followRequestRepository.delete(request);

        // Spam prevention: delete unread notification for this requester→target pair
        notificationRepository.deleteUnreadFollowRequestReceivedNotifications(
                request.getTarget().getId(), principal.id());

        log.debug("User {} cancelled follow request {}", principal.id(), requestId);
    }

    /**
     * Bulk-approve all pending follow requests for the given target.
     * Called when the target switches from PRIVATE to PUBLIC.
     * Uses INSERT ... ON CONFLICT DO NOTHING for concurrent-approve race safety.
     */
    @Transactional
    public void bulkApprove(String targetUserId) {
        List<FollowRequest> requests = followRequestRepository.findByTargetId(targetUserId);
        if (requests.isEmpty()) {
            return;
        }

        List<CreateNotificationRequest> notifications = new ArrayList<>();

        for (FollowRequest request : requests) {
            int inserted = followRepository.insertIgnoreDuplicate(
                    request.getRequester().getId(), targetUserId);

            if (inserted > 0) {
                notifications.add(CreateNotificationRequest.builder()
                        .template(NotificationTemplate.FOLLOW_REQUEST_APPROVED)
                        .recipientId(request.getRequester().getId())
                        .tokenMap(Map.of("approverId", targetUserId))
                        .build());
                notifications.add(CreateNotificationRequest.builder()
                        .template(NotificationTemplate.NEW_FOLLOWER)
                        .recipientId(targetUserId)
                        .tokenMap(Map.of("followerId", request.getRequester().getId()))
                        .build());
            }
        }

        followRequestRepository.deleteAll(requests);

        if (!notifications.isEmpty()) {
            notificationPublisher.publish(notifications);
        }

        log.debug("Bulk-approved {} follow requests for user {}", requests.size(), targetUserId);
    }
}
```

- [ ] **Step 4: Run tests**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.user.service.FollowRequestServiceTest"`

Expected: All tests pass.

- [ ] **Step 5: Commit**

```
git add -A && git commit -m "feat(follow-request): add FollowRequestService with TDD (#81)"
```

---

## Task 4: Modify FollowService Interface + FollowServiceImpl + UserPreferencesService + FollowController

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/service/FollowService.java`
- Modify: `src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java`
- Modify: `src/main/java/com/wilton/playground/user/service/UserPreferencesService.java`
- Modify: `src/main/java/com/wilton/playground/user/controller/FollowController.java`
- Modify: `src/test/java/com/wilton/playground/user/service/impl/FollowServiceImplTest.java`

**Why these are one task:** Changing `followUser()` return type from `Follow` to sealed `FollowUserResult` breaks the interface, implementation, controller, and tests simultaneously. All must be updated atomically to compile.

- [ ] **Step 1: Update FollowService interface**

In `src/main/java/com/wilton/playground/user/service/FollowService.java`:

**1a.** Add imports:
```java
import com.wilton.playground.user.domain.FollowRequest;
```

**1b.** Add the sealed interface inside `FollowService` (before the methods):

```java
    /** Result of followUser — either an instant follow or a pending request. */
    sealed interface FollowUserResult {
        record InstantFollow(Follow follow) implements FollowUserResult {}
        record RequestSent(FollowRequest followRequest) implements FollowUserResult {}
        record RequestAlreadyExists(FollowRequest followRequest) implements FollowUserResult {}
    }
```

**1c.** Change the `followUser` method signature:

```java
    /** Follow a user. Routes to instant follow (PUBLIC) or request (PRIVATE). */
    FollowUserResult followUser(String targetUserId, PlaygroundPrincipal principal);
```

- [ ] **Step 2: Update FollowServiceImpl**

In `src/main/java/com/wilton/playground/user/service/impl/FollowServiceImpl.java`:

**2a.** Add new dependencies to constructor. The constructor becomes:

```java
    private final FollowRepository followRepository;
    private final FollowRequestRepository followRequestRepository;
    private final UserBlockRepository userBlockRepository;
    private final PlaygroundUserService playgroundUserService;
    private final NotificationPublisher notificationPublisher;
    private final UserPreferencesService userPreferencesService;
    private final FollowRequestService followRequestService;

    @Autowired
    public FollowServiceImpl(
            FollowRepository followRepository,
            FollowRequestRepository followRequestRepository,
            UserBlockRepository userBlockRepository,
            PlaygroundUserService playgroundUserService,
            NotificationPublisher notificationPublisher,
            UserPreferencesService userPreferencesService,
            FollowRequestService followRequestService) {
        this.followRepository = followRepository;
        this.followRequestRepository = followRequestRepository;
        this.userBlockRepository = userBlockRepository;
        this.playgroundUserService = playgroundUserService;
        this.notificationPublisher = notificationPublisher;
        this.userPreferencesService = userPreferencesService;
        this.followRequestService = followRequestService;
    }
```

Add imports:
```java
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.UserPreferencesService;
```

**2b.** Replace the `followUser` method:

```java
    @Override
    @Transactional
    public FollowUserResult followUser(String targetUserId, PlaygroundPrincipal principal) {
        if (principal.id().equals(targetUserId)) {
            throw new SelfActionException("Cannot follow yourself");
        }

        PlaygroundUser principalUser = playgroundUserService.getUserStrict(principal.id(), principal);
        PlaygroundUser targetUser = playgroundUserService.getUserStrict(targetUserId, principal);

        boolean blocked = userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                principal.id(), targetUserId, targetUserId, principal.id());
        if (blocked) {
            throw new AccessDeniedException("Cannot follow: one of the users has blocked the other");
        }

        Optional<Follow> existing = followRepository.findByFollowerIdAndFollowingId(principal.id(), targetUserId);
        if (existing.isPresent()) {
            return new FollowUserResult.InstantFollow(existing.get());
        }

        // Check if target is PRIVATE — route to follow request
        UserPreferences targetPrefs = userPreferencesService.getByUserId(targetUserId);
        if (targetPrefs.getProfileVisibility() == ProfileVisibility.PRIVATE) {
            Optional<FollowRequest> existingRequest =
                    followRequestRepository.findByRequesterIdAndTargetId(principal.id(), targetUserId);
            if (existingRequest.isPresent()) {
                return new FollowUserResult.RequestAlreadyExists(existingRequest.get());
            }

            FollowRequestService.CreateFollowRequestResult createResult =
                    followRequestService.create(principalUser, targetUser);
            return switch (createResult) {
                case FollowRequestService.CreateFollowRequestResult.RequestCreated(var request) ->
                        new FollowUserResult.RequestSent(request);
                case FollowRequestService.CreateFollowRequestResult.InstantFollowCreated(var follow) ->
                        new FollowUserResult.InstantFollow(follow);
            };
        }

        // PUBLIC target — instant follow
        Follow follow = new Follow();
        follow.setFollower(principalUser);
        follow.setFollowing(targetUser);
        Follow saved = followRepository.save(follow);

        // TOCTOU re-check
        boolean blockedAfterSave = userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                principal.id(), targetUserId, targetUserId, principal.id());
        if (blockedAfterSave) {
            followRepository.delete(saved);
            throw new AccessDeniedException("Cannot follow: one of the users has blocked the other");
        }

        notificationPublisher.publish(CreateNotificationRequest.builder()
                .template(NotificationTemplate.NEW_FOLLOWER)
                .recipientId(targetUserId)
                .tokenMap(Map.of("followerId", principal.id()))
                .build());

        log.debug("User {} followed user {}", principal.id(), targetUserId);
        return new FollowUserResult.InstantFollow(saved);
    }
```

**2c.** In the `blockUser` method, add follow request cleanup after the existing `followRepository.deleteBy...` call:

```java
        followRequestRepository.deleteByRequesterIdAndTargetIdOrRequesterIdAndTargetId(
                principal.id(), targetUserId, targetUserId, principal.id());
```

- [ ] **Step 3: Update UserPreferencesService**

In `src/main/java/com/wilton/playground/user/service/UserPreferencesService.java`:

**3a.** Add `FollowRequestService` dependency. Update the constructor:

```java
    private final UserPreferencesRepository userPreferencesRepository;
    private final FollowRepository followRepository;
    private final FollowRequestService followRequestService;

    @Autowired
    public UserPreferencesService(
            UserPreferencesRepository userPreferencesRepository,
            FollowRepository followRepository,
            FollowRequestService followRequestService) {
        this.userPreferencesRepository = userPreferencesRepository;
        this.followRepository = followRepository;
        this.followRequestService = followRequestService;
    }
```

Add import:
```java
import com.wilton.playground.user.domain.ProfileVisibility;
```

**3b.** In the `updatePreferences` method, detect PRIVATE→PUBLIC transition and trigger bulk-approve. Replace the existing `callIfNotOmittedRejectNull` call for `profileVisibility` with:

```java
        // Detect PRIVATE → PUBLIC transition before applying the update
        ProfileVisibility oldVisibility = preferences.getProfileVisibility();
        callIfNotOmittedRejectNull(
                request.getProfileVisibility(), preferences::setProfileVisibility, "profileVisibility");
        ProfileVisibility newVisibility = preferences.getProfileVisibility();

        if (oldVisibility == ProfileVisibility.PRIVATE && newVisibility == ProfileVisibility.PUBLIC) {
            followRequestService.bulkApprove(userId);
        }
```

- [ ] **Step 4: Update FollowController**

In `src/main/java/com/wilton/playground/user/controller/FollowController.java`, update the `followUser` mutation to handle the sealed result type.

Add imports:
```java
import com.wilton.playground.common.controller.dto.error.FollowRequestAlreadyExistsError;
import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowRequestSentResponseGraphQLDto;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.service.FollowService.FollowUserResult;
```

Replace the `followUser` method:

```java
    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object followUser(
            @Argument FollowUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            FollowUserResult result = followService.followUser(input.userId(), principal);
            return switch (result) {
                case FollowUserResult.InstantFollow(Follow follow) -> {
                    UserGraphQLDto userDto = conversionService.convert(follow.getFollowing(), UserGraphQLDto.class);
                    yield new FollowUserResponseGraphQLDto(userDto);
                }
                case FollowUserResult.RequestSent(FollowRequest request) -> {
                    FollowRequestGraphQLDto dto =
                            conversionService.convert(request, FollowRequestGraphQLDto.class);
                    yield new FollowRequestSentResponseGraphQLDto(dto);
                }
                case FollowUserResult.RequestAlreadyExists(FollowRequest request) ->
                        new FollowRequestAlreadyExistsError(
                                "Follow request already pending", request.getId());
            };
        } catch (SelfActionException e) {
            return new SelfActionError(e.getMessage());
        } catch (ResourceNotFoundException e) {
            return new UserNotFoundError(e.getMessage(), input.userId());
        } catch (AccessDeniedException e) {
            return new UserBlockedError(e.getMessage());
        }
    }
```

- [ ] **Step 5: Update FollowServiceImplTest**

In `src/test/java/com/wilton/playground/user/service/impl/FollowServiceImplTest.java`:

**5a.** Add new mock fields and update setUp:

```java
    @Mock
    private FollowRequestRepository followRequestRepository;

    @Mock
    private UserPreferencesService userPreferencesService;

    @Mock
    private FollowRequestService followRequestService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        followService = new FollowServiceImpl(
                followRepository,
                followRequestRepository,
                userBlockRepository,
                playgroundUserService,
                notificationPublisher,
                userPreferencesService,
                followRequestService);
    }
```

Add imports:
```java
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.FollowService.FollowUserResult;
import com.wilton.playground.user.service.UserPreferencesService;
```

**5b.** Update all existing `FollowUser` tests to handle the sealed return type. Every existing test that calls `followService.followUser(...)` now returns `FollowUserResult` instead of `Follow`. Tests that expected a `Follow` need to unwrap the `InstantFollow` variant. Tests that expected idempotent return also need unwrapping. Tests must also stub `userPreferencesService.getByUserId()` for the PUBLIC path.

Add this helper method at the bottom of the test class:
```java
    private UserPreferences createPublicPrefs() {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(ProfileVisibility.PUBLIC);
        return prefs;
    }

    private UserPreferences createPrivatePrefs() {
        UserPreferences prefs = new UserPreferences();
        prefs.setProfileVisibility(ProfileVisibility.PRIVATE);
        return prefs;
    }

    private FollowRequest createFollowRequest(Long id, PlaygroundUser requester, PlaygroundUser target) {
        FollowRequest request = new FollowRequest();
        request.setId(id);
        request.setRequester(requester);
        request.setTarget(target);
        return request;
    }
```

Update the `alreadyFollowing_returnsExisting` test to unwrap `InstantFollow`:
```java
            FollowUserResult result = followService.followUser("user-b", principal);

            assertThat(result).isInstanceOf(FollowUserResult.InstantFollow.class);
            assertThat(((FollowUserResult.InstantFollow) result).follow()).isSameAs(existingFollow);
```

Update `successfulFollow_createsAndPublishesNotification` to stub PUBLIC prefs and unwrap:
```java
            when(userPreferencesService.getByUserId("user-b")).thenReturn(createPublicPrefs());
            // ... existing stubs ...

            FollowUserResult result = followService.followUser("user-b", principal);

            assertThat(result).isInstanceOf(FollowUserResult.InstantFollow.class);
            assertThat(((FollowUserResult.InstantFollow) result).follow()).isSameAs(savedFollow);
```

Update `blockAppearsAfterSave_deletesFollowAndThrows` to stub PUBLIC prefs:
```java
            when(userPreferencesService.getByUserId("user-b")).thenReturn(createPublicPrefs());
```

**5c.** Add new tests to the `FollowUser` nested class:

```java
        @Test
        void privateTarget_createsFollowRequest() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser principalUser = createUser("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            FollowRequest savedRequest = createFollowRequest(1L, principalUser, targetUser);

            when(playgroundUserService.getUserStrict(eq("user-a"), any())).thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq("user-b"), any())).thenReturn(targetUser);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(userPreferencesService.getByUserId("user-b")).thenReturn(createPrivatePrefs());
            when(followRequestRepository.findByRequesterIdAndTargetId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(followRequestService.create(principalUser, targetUser))
                    .thenReturn(new FollowRequestService.CreateFollowRequestResult.RequestCreated(savedRequest));

            FollowUserResult result = followService.followUser("user-b", principal);

            assertThat(result).isInstanceOf(FollowUserResult.RequestSent.class);
            assertThat(((FollowUserResult.RequestSent) result).followRequest()).isSameAs(savedRequest);
        }

        @Test
        void privateTarget_alreadyRequested_returnsAlreadyExists() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser principalUser = createUser("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            FollowRequest existingRequest = createFollowRequest(1L, principalUser, targetUser);

            when(playgroundUserService.getUserStrict(eq("user-a"), any())).thenReturn(principalUser);
            when(playgroundUserService.getUserStrict(eq("user-b"), any())).thenReturn(targetUser);
            when(userBlockRepository.existsByBlockerIdAndBlockedIdOrBlockerIdAndBlockedId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(false);
            when(followRepository.findByFollowerIdAndFollowingId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(userPreferencesService.getByUserId("user-b")).thenReturn(createPrivatePrefs());
            when(followRequestRepository.findByRequesterIdAndTargetId("user-a", "user-b"))
                    .thenReturn(Optional.of(existingRequest));

            FollowUserResult result = followService.followUser("user-b", principal);

            assertThat(result).isInstanceOf(FollowUserResult.RequestAlreadyExists.class);
            assertThat(((FollowUserResult.RequestAlreadyExists) result).followRequest()).isSameAs(existingRequest);
        }
```

**5d.** Add a test to the `BlockUser` nested class:

```java
        @Test
        void blockUser_deletesPendingRequests() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser targetUser = createUser("user-b");
            PlaygroundUser principalUser = createUser("user-a");
            UserBlock savedBlock = createUserBlock("user-a", "user-b");

            when(playgroundUserService.getUserStrict(eq("user-b"), any())).thenReturn(targetUser);
            when(playgroundUserService.getUserStrict(eq("user-a"), any())).thenReturn(principalUser);
            when(userBlockRepository.findByBlockerIdAndBlockedId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(userBlockRepository.save(any(UserBlock.class))).thenReturn(savedBlock);

            followService.blockUser("user-b", principal);

            verify(followRequestRepository)
                    .deleteByRequesterIdAndTargetIdOrRequesterIdAndTargetId(
                            "user-a", "user-b", "user-b", "user-a");
        }
```

- [ ] **Step 6: Run tests**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.user.service.impl.FollowServiceImplTest"`

- [ ] **Step 7: Commit**

```
git add -A && git commit -m "feat(follow-request): integrate with FollowService, UserPreferencesService, FollowController (#81)"
```

---

## Task 5: FollowRequestController + Error DTOs + Union Registration + Notification Batch Mappings

**Files:**
- Create: `src/main/java/com/wilton/playground/user/controller/FollowRequestController.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/ApproveFollowRequestInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/DeclineFollowRequestInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/CancelFollowRequestInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/FollowRequestSentResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/ApproveFollowRequestResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/DeclineFollowRequestResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/CancelFollowRequestResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/common/controller/dto/error/FollowRequestNotFoundError.java`
- Create: `src/main/java/com/wilton/playground/common/controller/dto/error/FollowRequestAlreadyExistsError.java`
- Create: `src/main/java/com/wilton/playground/common/controller/dto/error/NotFollowRequestTargetError.java`
- Create: `src/main/java/com/wilton/playground/common/controller/dto/error/NotFollowRequestRequesterError.java`
- Modify: `src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java`
- Modify: `src/main/java/com/wilton/playground/notification/controller/NotificationController.java`

- [ ] **Step 1: Create input DTO records**

```java
// src/main/java/com/wilton/playground/user/controller/dto/ApproveFollowRequestInputGraphQLDto.java
package com.wilton.playground.user.controller.dto;
public record ApproveFollowRequestInputGraphQLDto(Long requestId) {}

// src/main/java/com/wilton/playground/user/controller/dto/DeclineFollowRequestInputGraphQLDto.java
package com.wilton.playground.user.controller.dto;
public record DeclineFollowRequestInputGraphQLDto(Long requestId) {}

// src/main/java/com/wilton/playground/user/controller/dto/CancelFollowRequestInputGraphQLDto.java
package com.wilton.playground.user.controller.dto;
public record CancelFollowRequestInputGraphQLDto(Long requestId) {}
```

- [ ] **Step 2: Create response DTO records**

```java
// src/main/java/com/wilton/playground/user/controller/dto/FollowRequestSentResponseGraphQLDto.java
package com.wilton.playground.user.controller.dto;
public record FollowRequestSentResponseGraphQLDto(FollowRequestGraphQLDto followRequest) {}

// src/main/java/com/wilton/playground/user/controller/dto/ApproveFollowRequestResponseGraphQLDto.java
package com.wilton.playground.user.controller.dto;
public record ApproveFollowRequestResponseGraphQLDto(FollowGraphQLDto follow) {}

// src/main/java/com/wilton/playground/user/controller/dto/DeclineFollowRequestResponseGraphQLDto.java
package com.wilton.playground.user.controller.dto;
public record DeclineFollowRequestResponseGraphQLDto(Long id) {}

// src/main/java/com/wilton/playground/user/controller/dto/CancelFollowRequestResponseGraphQLDto.java
package com.wilton.playground.user.controller.dto;
public record CancelFollowRequestResponseGraphQLDto(Long id) {}
```

- [ ] **Step 3: Create error DTO records**

```java
// src/main/java/com/wilton/playground/common/controller/dto/error/FollowRequestNotFoundError.java
package com.wilton.playground.common.controller.dto.error;
public record FollowRequestNotFoundError(String message, Long requestId) {}

// src/main/java/com/wilton/playground/common/controller/dto/error/FollowRequestAlreadyExistsError.java
package com.wilton.playground.common.controller.dto.error;
public record FollowRequestAlreadyExistsError(String message, Long requestId) {}

// src/main/java/com/wilton/playground/common/controller/dto/error/NotFollowRequestTargetError.java
package com.wilton.playground.common.controller.dto.error;
public record NotFollowRequestTargetError(String message, Long requestId) {}

// src/main/java/com/wilton/playground/common/controller/dto/error/NotFollowRequestRequesterError.java
package com.wilton.playground.common.controller.dto.error;
public record NotFollowRequestRequesterError(String message, Long requestId) {}
```

- [ ] **Step 4: Register new unions in ResultUnionTypeResolverConfiguration**

In `src/main/java/com/wilton/playground/configuration/graphql/ResultUnionTypeResolverConfiguration.java`, add after the existing `// Follow unions` block (after `UnblockUserResult`):

```java
            // Follow request unions
            wiringBuilder.type("ApproveFollowRequestResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeclineFollowRequestResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CancelFollowRequestResult", b -> b.typeResolver(resolver));
```

- [ ] **Step 5: Create FollowRequestController**

Create `src/main/java/com/wilton/playground/user/controller/FollowRequestController.java`:

```java
package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.FollowRequestNotFoundError;
import com.wilton.playground.common.controller.dto.error.NotFollowRequestRequesterError;
import com.wilton.playground.common.controller.dto.error.NotFollowRequestTargetError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.ApproveFollowRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.ApproveFollowRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.CancelFollowRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.CancelFollowRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.DeclineFollowRequestInputGraphQLDto;
import com.wilton.playground.user.controller.dto.DeclineFollowRequestResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Follow;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.FollowRequestDirection;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.service.FollowRequestService;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FollowRequestController {

    private static final Sort FOLLOW_REQUEST_DEFAULT_SORT =
            Sort.by("createdDate").descending().and(Sort.by("id").descending());

    private final FollowRequestService followRequestService;
    private final FollowRequestRepository followRequestRepository;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;
    private final UserPreferencesService userPreferencesService;

    @Autowired
    public FollowRequestController(
            FollowRequestService followRequestService,
            FollowRequestRepository followRequestRepository,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService,
            UserPreferencesService userPreferencesService) {
        this.followRequestService = followRequestService;
        this.followRequestRepository = followRequestRepository;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
        this.userPreferencesService = userPreferencesService;
    }

    // =========================================================================
    // Query
    // =========================================================================

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<FollowRequestGraphQLDto> followRequests(
            @Argument FollowRequestDirection direction,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<FollowRequest> window = switch (direction) {
            case INCOMING -> followRequestRepository.findByTargetId(
                    principal.id(), position, limit, FOLLOW_REQUEST_DEFAULT_SORT);
            case OUTGOING -> followRequestRepository.findByRequesterId(
                    principal.id(), position, limit, FOLLOW_REQUEST_DEFAULT_SORT);
        };

        return window.map(req -> conversionService.convert(req, FollowRequestGraphQLDto.class));
    }

    // =========================================================================
    // Mutations
    // =========================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object approveFollowRequest(
            @Argument ApproveFollowRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Follow follow = followRequestService.approve(input.requestId(), principal);
            FollowGraphQLDto followDto = conversionService.convert(follow, FollowGraphQLDto.class);
            return new ApproveFollowRequestResponseGraphQLDto(followDto);
        } catch (ResourceNotFoundException e) {
            return new FollowRequestNotFoundError(e.getMessage(), input.requestId());
        } catch (AccessDeniedException e) {
            return new NotFollowRequestTargetError(e.getMessage(), input.requestId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object declineFollowRequest(
            @Argument DeclineFollowRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            followRequestService.decline(input.requestId(), principal);
            return new DeclineFollowRequestResponseGraphQLDto(input.requestId());
        } catch (ResourceNotFoundException e) {
            return new FollowRequestNotFoundError(e.getMessage(), input.requestId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object cancelFollowRequest(
            @Argument CancelFollowRequestInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            followRequestService.cancel(input.requestId(), principal);
            return new CancelFollowRequestResponseGraphQLDto(input.requestId());
        } catch (ResourceNotFoundException e) {
            return new FollowRequestNotFoundError(e.getMessage(), input.requestId());
        }
    }

    // =========================================================================
    // Batch Mappings — FollowRequest fields
    // =========================================================================

    @BatchMapping(typeName = "FollowRequest", field = "requester")
    public Map<FollowRequestGraphQLDto, UserGraphQLDto> requester(
            List<FollowRequestGraphQLDto> requests,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForRequests(
                requests, FollowRequestGraphQLDto::getRequesterId, principal);
    }

    @BatchMapping(typeName = "FollowRequest", field = "target")
    public Map<FollowRequestGraphQLDto, UserGraphQLDto> target(
            List<FollowRequestGraphQLDto> requests,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForRequests(
                requests, FollowRequestGraphQLDto::getTargetId, principal);
    }

    private Map<FollowRequestGraphQLDto, UserGraphQLDto> resolveUsersForRequests(
            List<FollowRequestGraphQLDto> requests,
            java.util.function.Function<FollowRequestGraphQLDto, String> idExtractor,
            PlaygroundPrincipal principal) {
        Set<String> userIds = requests.stream()
                .map(idExtractor)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, UserGraphQLDto> userCache = new HashMap<>();
        if (!userIds.isEmpty()) {
            Scrollable scrollable = Scrollable.ofSize(userIds.size());
            Window<PlaygroundUser> users = playgroundUserService.getUsers(userIds, scrollable, principal);
            for (PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<FollowRequestGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        for (FollowRequestGraphQLDto request : requests) {
            response.put(request, userCache.get(idExtractor.apply(request)));
        }
        return response;
    }

    // =========================================================================
    // Batch Mappings — User fields
    // =========================================================================

    @BatchMapping(typeName = "User", field = "viewerSentFollowRequest")
    public Map<UserGraphQLDto, FollowRequestGraphQLDto> viewerSentFollowRequest(
            List<UserGraphQLDto> users,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        if (principal == null) {
            Map<UserGraphQLDto, FollowRequestGraphQLDto> result = new HashMap<>();
            users.forEach(u -> result.put(u, null));
            return result;
        }

        Set<String> targetIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        List<FollowRequest> requests =
                followRequestRepository.findByRequesterIdAndTargetIdIn(principal.id(), targetIds);

        Map<String, FollowRequestGraphQLDto> requestByTargetId = new HashMap<>();
        for (FollowRequest req : requests) {
            requestByTargetId.put(
                    req.getTarget().getId(),
                    conversionService.convert(req, FollowRequestGraphQLDto.class));
        }

        Map<UserGraphQLDto, FollowRequestGraphQLDto> result = new HashMap<>();
        for (UserGraphQLDto user : users) {
            result.put(user, requestByTargetId.get(user.getId()));
        }
        return result;
    }

    @BatchMapping(typeName = "User", field = "viewerReceivedFollowRequest")
    public Map<UserGraphQLDto, FollowRequestGraphQLDto> viewerReceivedFollowRequest(
            List<UserGraphQLDto> users,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        if (principal == null) {
            Map<UserGraphQLDto, FollowRequestGraphQLDto> result = new HashMap<>();
            users.forEach(u -> result.put(u, null));
            return result;
        }

        Set<String> requesterIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());
        List<FollowRequest> requests =
                followRequestRepository.findByTargetIdAndRequesterIdIn(principal.id(), requesterIds);

        Map<String, FollowRequestGraphQLDto> requestByRequesterId = new HashMap<>();
        for (FollowRequest req : requests) {
            requestByRequesterId.put(
                    req.getRequester().getId(),
                    conversionService.convert(req, FollowRequestGraphQLDto.class));
        }

        Map<UserGraphQLDto, FollowRequestGraphQLDto> result = new HashMap<>();
        for (UserGraphQLDto user : users) {
            result.put(user, requestByRequesterId.get(user.getId()));
        }
        return result;
    }
}
```

- [ ] **Step 6: Add notification batch mappings to NotificationController**

In `src/main/java/com/wilton/playground/notification/controller/NotificationController.java`:

**6a.** Add dependencies. Inject `FollowRequestRepository` and add import:

```java
import com.wilton.playground.notification.controller.dto.FollowRequestApprovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.repository.FollowRequestRepository;
```

Add `FollowRequestRepository` to the constructor:

```java
    private final FollowRequestRepository followRequestRepository;

    @Autowired
    public NotificationController(
            NotificationService notificationService,
            PlaygroundUserService playgroundUserService,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            GameInvitationService gameInvitationService,
            ConversionService conversionService,
            FollowRequestRepository followRequestRepository) {
        // ... existing assignments ...
        this.followRequestRepository = followRequestRepository;
    }
```

**6b.** Add batch mappings at the end of the class:

```java
    @BatchMapping(typeName = "FollowRequestReceivedNotification", field = "requester")
    public Map<FollowRequestReceivedNotificationGraphQLDto, UserGraphQLDto> followRequestRequester(
            List<FollowRequestReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> requesterIds = notifications.stream()
                .map(FollowRequestReceivedNotificationGraphQLDto::getRequesterId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, UserGraphQLDto> userCache = new HashMap<>();
        if (!requesterIds.isEmpty()) {
            var scrollable = com.wilton.playground.common.domain.Scrollable.ofSize(requesterIds.size());
            Window<com.wilton.playground.user.domain.PlaygroundUser> users =
                    playgroundUserService.getUsers(requesterIds, scrollable, principal);
            for (com.wilton.playground.user.domain.PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<FollowRequestReceivedNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        for (FollowRequestReceivedNotificationGraphQLDto notification : notifications) {
            response.put(notification, userCache.get(notification.getRequesterId()));
        }
        return response;
    }

    @BatchMapping(typeName = "FollowRequestReceivedNotification", field = "followRequest")
    public Map<FollowRequestReceivedNotificationGraphQLDto, FollowRequestGraphQLDto> followRequestOnNotification(
            List<FollowRequestReceivedNotificationGraphQLDto> notifications) {
        Set<Long> requestIds = notifications.stream()
                .map(FollowRequestReceivedNotificationGraphQLDto::getRequestId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, FollowRequestGraphQLDto> requestCache = new HashMap<>();
        if (!requestIds.isEmpty()) {
            List<FollowRequest> requests = followRequestRepository.findAllById(requestIds);
            for (FollowRequest req : requests) {
                requestCache.put(req.getId(), conversionService.convert(req, FollowRequestGraphQLDto.class));
            }
        }

        Map<FollowRequestReceivedNotificationGraphQLDto, FollowRequestGraphQLDto> response = new HashMap<>();
        for (FollowRequestReceivedNotificationGraphQLDto notification : notifications) {
            response.put(notification, requestCache.get(notification.getRequestId()));
        }
        return response;
    }

    @BatchMapping(typeName = "FollowRequestApprovedNotification", field = "approver")
    public Map<FollowRequestApprovedNotificationGraphQLDto, UserGraphQLDto> followRequestApprover(
            List<FollowRequestApprovedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> approverIds = notifications.stream()
                .map(FollowRequestApprovedNotificationGraphQLDto::getApproverId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, UserGraphQLDto> userCache = new HashMap<>();
        if (!approverIds.isEmpty()) {
            var scrollable = com.wilton.playground.common.domain.Scrollable.ofSize(approverIds.size());
            Window<com.wilton.playground.user.domain.PlaygroundUser> users =
                    playgroundUserService.getUsers(approverIds, scrollable, principal);
            for (com.wilton.playground.user.domain.PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<FollowRequestApprovedNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        for (FollowRequestApprovedNotificationGraphQLDto notification : notifications) {
            response.put(notification, userCache.get(notification.getApproverId()));
        }
        return response;
    }
```

- [ ] **Step 7: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`

- [ ] **Step 8: Commit**

```
git add -A && git commit -m "feat(follow-request): add controller layer, DTOs, unions, notification batch mappings (#81)"
```

---

## Task 6: Controller Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/user/controller/FollowRequestControllerGraphQlTest.java`
- Modify: `src/test/java/com/wilton/playground/user/controller/FollowControllerGraphQlTest.java`

- [ ] **Step 1: Create FollowRequestControllerGraphQlTest**

Create `src/test/java/com/wilton/playground/user/controller/FollowRequestControllerGraphQlTest.java`. Follow the existing `FollowControllerGraphQlTest` pattern — extend `AbstractGraphQlTest`, use `@GraphQlTest`, mock services with `@MockitoBean`.

The `@GraphQlTest` annotation must include all controllers whose types appear in the schema for the tested operations. Since `FollowRequestController` resolves `FollowRequest` fields and `User` fields (via batch mappings), and `UserController` may be needed for `User` type resolution, include both:

```java
@GraphQlTest({FollowRequestController.class, FollowController.class, UserController.class, NotificationController.class})
```

**Test cases to include:**

- `approveFollowRequest_success` — returns `ApproveFollowRequestResponse` with `follow`
- `approveFollowRequest_notFound` — returns `FollowRequestNotFoundError`
- `declineFollowRequest_success` — returns `DeclineFollowRequestResponse` with `id`
- `declineFollowRequest_notFound` — returns `FollowRequestNotFoundError`
- `cancelFollowRequest_success` — returns `CancelFollowRequestResponse` with `id`
- `cancelFollowRequest_notFound` — returns `FollowRequestNotFoundError`

Mock `FollowRequestService` for the mutation methods. Use the same `setAuthentication()` + `stubNoBlockedUsers()` pattern from `FollowControllerGraphQlTest`.

- [ ] **Step 2: Update FollowControllerGraphQlTest**

In `src/test/java/com/wilton/playground/user/controller/FollowControllerGraphQlTest.java`:

**2a.** Add `@MockitoBean` for `FollowRequestRepository` and `FollowRequestService` (needed because `FollowController` and `FollowRequestController` now share dependencies):

```java
    @MockitoBean
    private FollowRequestRepository followRequestRepository;

    @MockitoBean
    private FollowRequestService followRequestService;
```

**2b.** Update `@GraphQlTest` annotation to include `FollowRequestController`:

```java
@GraphQlTest({FollowController.class, FollowRequestController.class, UserController.class})
```

**2c.** Update existing `FollowUser` tests that called `followService.followUser()` — this now returns `FollowUserResult` instead of `Follow`. Update the mock stubs:

```java
// Change:
when(followService.followUser(eq("user-2"), eq(principal))).thenReturn(follow);
// To:
when(followService.followUser(eq("user-2"), eq(principal)))
    .thenReturn(new FollowService.FollowUserResult.InstantFollow(follow));
```

**2d.** Add new tests for `FollowRequestSentResponse` and `FollowRequestAlreadyExistsError`:

```java
        @Test
        void privateTarget_returnsFollowRequestSentResponse() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);
            stubNoBlockedUsers(principal.id());

            PlaygroundUser requester = buildUser("user-1", "viewer");
            PlaygroundUser target = buildUser("user-2", "targetuser");
            FollowRequest followRequest = new FollowRequest();
            followRequest.setId(1L);
            followRequest.setRequester(requester);
            followRequest.setTarget(target);
            FollowRequestGraphQLDto requestDto = new FollowRequestGraphQLDto();
            requestDto.setId(1L);
            requestDto.setRequesterId("user-1");
            requestDto.setTargetId("user-2");

            when(followService.followUser(eq("user-2"), eq(principal)))
                    .thenReturn(new FollowService.FollowUserResult.RequestSent(followRequest));
            when(conversionService.convert(followRequest, FollowRequestGraphQLDto.class)).thenReturn(requestDto);

            graphQlTester
                    .document("""
                            mutation {
                              followUser(input: { userId: "user-2" }) {
                                __typename
                                ... on FollowRequestSentResponse {
                                  followRequest {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followUser.__typename")
                    .entity(String.class)
                    .isEqualTo("FollowRequestSentResponse")
                    .path("followUser.followRequest.id")
                    .entity(String.class)
                    .isEqualTo("1");
        }
```

- [ ] **Step 3: Run controller tests**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.user.controller.*"`

- [ ] **Step 4: Commit**

```
git add -A && git commit -m "test(follow-request): add controller tests (#81)"
```

---

## Task 7: Integration Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/FollowRequestIntegrationTest.java`

- [ ] **Step 1: Create integration test class**

Create `src/test/java/com/wilton/playground/integration/FollowRequestIntegrationTest.java`. Extend `AbstractIntegrationTest`. All data created via GraphQL mutations. Use `authenticatedTester()` for auth.

**Helper methods needed:**

```java
private void setProfilePrivate(HttpGraphQlTester tester) {
    tester.document("""
        mutation {
          updateUserPreferences(input: { profileVisibility: PRIVATE }) {
            ... on UpdateUserPreferencesResponse { userPreferences { profileVisibility } }
          }
        }
        """)
        .execute()
        .path("updateUserPreferences.userPreferences.profileVisibility")
        .entity(String.class)
        .isEqualTo("PRIVATE");
}

private void setProfilePublic(HttpGraphQlTester tester) {
    tester.document("""
        mutation {
          updateUserPreferences(input: { profileVisibility: PUBLIC }) {
            ... on UpdateUserPreferencesResponse { userPreferences { profileVisibility } }
          }
        }
        """)
        .execute()
        .path("updateUserPreferences.userPreferences.profileVisibility")
        .entity(String.class)
        .isEqualTo("PUBLIC");
}
```

**Test cases:**

- `followPrivateUser_createsRequest` — follow PRIVATE user → `FollowRequestSentResponse`, verify `viewerSentFollowRequest` populated
- `approveFollowRequest_createsFollow` — approve → follow exists, verify `viewerFollowsUser` true
- `declineFollowRequest_deletesRequest` — decline → request gone, can re-request
- `cancelFollowRequest_deletesRequest` — cancel → request gone
- `blockUserWithPendingRequest_deletesRequest` — block → request deleted
- `privateToPublic_bulkApprovesRequests` — set PRIVATE, receive requests, switch to PUBLIC → all auto-approved
- `followRequestsQuery_incoming` — query INCOMING returns pending requests
- `followRequestsQuery_outgoing` — query OUTGOING returns sent requests

- [ ] **Step 2: Run integration tests**

Run: `./gradlew test --tests "com.wilton.playground.integration.FollowRequestIntegrationTest"`

- [ ] **Step 3: Commit**

```
git add -A && git commit -m "test(follow-request): add integration tests (#81)"
```

---

## Task 8: Full Test Suite + Docs

- [ ] **Step 1: Run full test suite**

Run: `./gradlew spotlessApply && ./gradlew test`

Fix any failures.

- [ ] **Step 2: Update authorization.md**

Update `docs/authorization.md`:
- Document the follow request approval flow for PRIVATE profiles
- Document that `followUser` now routes to request or instant follow based on `profileVisibility`
- Document the consent-based masking decision for `FollowRequest.requester`/`target` and notification fields
- Document the approve/decline/cancel authorization model (target-only for approve/decline, requester-only for cancel)
- Document oracle prevention (same error for "not found" and "not authorized")

- [ ] **Step 3: Commit**

```
git add -A && git commit -m "docs: update authorization.md for follow request approval (#81)"
```

---

## Adversarial Review Issues Resolution Map

| # | Issue | Fix Location |
|---|-------|-------------|
| 1 | `NotificationToNotificationGraphQLDto` exhaustive switch | Task 2, Step 7 |
| 2 | `FollowService.followUser()` return type change breaks callers | Task 4 (all changes atomic) |
| 3 | `ResultUnionTypeResolverConfiguration` — 3 new unions | Task 5, Step 4 |
| 4 | `bulkApprove` can't catch `DataIntegrityViolationException` | Task 1 Step 6 (`insertIgnoreDuplicate`), Task 3 Step 3 (uses it) |
| 5 | `@Transactional` missing on service methods | Task 3, Step 3 (all methods annotated) |
| 6 | `create()` returning null | Task 3, Step 3 (sealed `CreateFollowRequestResult`) |
| 7 | `cancel()` spam prevention query | Task 1 Step 7 (repo query), Task 3 Step 3 (uses it) |
| 8 | Task ordering — repo injection before use | Task 4 handles all together |
| 9 | Batch mappings need actual code | Task 5, Steps 5-6 (complete implementations) |
| 10 | `@GraphQlTest` annotation | Task 6, Step 1 (fully specified) |
| 11 | `bulkApprove` notification strategy | Task 3, Step 3 (batch `notificationPublisher.publish(List<>)`) |
| 12 | Batch mapping ownership contradiction | Task 5 (FollowRequest fields in FollowRequestController, notification fields in NotificationController) |
