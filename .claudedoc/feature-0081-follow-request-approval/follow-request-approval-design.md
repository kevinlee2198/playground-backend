# Follow Request Approval for Private Profiles — Design Spec

**Goal:** When a user's profile is PRIVATE, follows require approval. The target user must approve or decline incoming follow requests before the requester becomes a follower.

**Scope:** Backend changes on the existing `feature/0079-account-settings` branch. Frontend changes tracked separately.

---

## Design Summary

- **PUBLIC profiles:** Follow is instant (no change from current behavior)
- **PRIVATE profiles:** `followUser` creates a pending `FollowRequest`. The target must approve or decline.
- Backend enforces the approval gate. Frontend shows "Requested" state based on `viewerSentFollowRequest` field.

---

## Data Model

### New `follow_request` table (separate from `follow`)

The `follow` table is unchanged — every row remains an accepted follow relationship. Follow requests are a different entity with a different lifecycle (ephemeral, transient) and belong in their own table.

```sql
CREATE SEQUENCE follow_request_seq START WITH 1 INCREMENT BY 50 CACHE 50;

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

**Why separate table (not a status column on `follow`):**
- A follow request and a follow relationship are different entities with different invariants and lifecycles
- The `follow` table's indexes stay clean — no `AND status = 'ACCEPTED'` filter on every query
- Approval is "fulfill the request and create a follow" — not "mutate a row's identity"
- No risk of degrading the hot `follow` table with PENDING rows

### Lifecycle

```
followUser (PRIVATE target)
    → INSERT follow_request

approveFollowRequest
    → DELETE follow_request + INSERT follow + send notifications

declineFollowRequest
    → DELETE follow_request (silent)

cancelFollowRequest
    → DELETE follow_request

blockUser (with pending request)
    → DELETE follow_request (extend existing block cleanup)

PRIVATE → PUBLIC switch
    → Bulk: DELETE all follow_requests where target = user, INSERT follows for each
```

---

## Behavior Rules

| Scenario | Behavior |
|----------|----------|
| Follow a PUBLIC user | Instant follow — same as today |
| Follow a PRIVATE user | Creates `follow_request` |
| Follow a PRIVATE user (request already pending) | Returns `FollowRequestAlreadyExistsError` |
| Target approves request | DELETE request, INSERT follow, notify requester (`FollowRequestApprovedNotification`) and target (`NewFollowerNotification`) |
| Target declines request | DELETE request silently |
| Requester cancels request | DELETE request + delete unread `FollowRequestReceivedNotification` for this pair (prevents notification spam via cancel+re-request loop) |
| PRIVATE → PUBLIC switch | Auto-approve all pending requests for this user |
| Block user with pending request | DELETE the request (both directions) |
| Re-request after decline | Allowed immediately — no cooldown. Block if harassed. |
| Unfollow a user / remove follower | Unchanged — operates on `follow` table only |

---

## GraphQL Schema

### New Types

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
```

### User Type Additions

```graphql
# Add to User type:
"""
The viewer's outgoing follow request to this user, if any.
Non-null when the viewer has sent a pending request to this user.
Null when no outgoing request exists or the viewer is unauthenticated.
"""
viewerSentFollowRequest: FollowRequest

"""
This user's incoming follow request to the viewer, if any.
Non-null when this user has sent a pending request to the viewer.
Null when no incoming request exists or the viewer is unauthenticated.
"""
viewerReceivedFollowRequest: FollowRequest
```

Two directional fields instead of one — no need for the client to compare IDs to determine direction. Each has a single-direction batch query, avoiding the dual-lookup problem. Follows the `viewerInvitation: GameInvitation` pattern on `Game`.

### Modified Mutation: `followUser`

```graphql
type FollowRequestSentResponse {
    """Returned when the target has a private profile and the request was created."""
    followRequest: FollowRequest!
}

union FollowUserResult =
    FollowUserResponse
  | FollowRequestSentResponse
  | FollowRequestAlreadyExistsError
  | UserNotFoundError
  | SelfActionError
  | UserBlockedError
```

Single mutation, outcome varies by target's `profileVisibility`. The caller doesn't need to know ahead of time whether the target is private.

### New Mutations

```graphql
# --- Approve (target action) ---
input ApproveFollowRequestInput { requestId: ID! }
type ApproveFollowRequestResponse { follow: Follow! }
union ApproveFollowRequestResult =
    ApproveFollowRequestResponse
  | FollowRequestNotFoundError
  | NotFollowRequestTargetError

# --- Decline (target action — silent rejection) ---
input DeclineFollowRequestInput { requestId: ID! }
type DeclineFollowRequestResponse implements DeleteResponse { id: ID! }
union DeclineFollowRequestResult =
    DeclineFollowRequestResponse
  | FollowRequestNotFoundError
  | NotFollowRequestTargetError

# --- Cancel (requester action — withdraw outgoing request) ---
input CancelFollowRequestInput { requestId: ID! }
type CancelFollowRequestResponse implements DeleteResponse { id: ID! }
union CancelFollowRequestResult =
    CancelFollowRequestResponse
  | FollowRequestNotFoundError
  | NotFollowRequestRequesterError
```

### New Query

```graphql
"""
Get follow requests for the current user.
INCOMING: requests others have sent to you, ordered by createdDate DESC. Use first/after.
OUTGOING: requests you have sent to others, ordered by createdDate DESC. Use first/after.
User must be authenticated.
"""
followRequests(
    direction: FollowRequestDirection!
    first: Int
    after: String
    last: Int
    before: String
): FollowRequestConnection!
```

### New Error Types

```graphql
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
```

### New Notification Types

```graphql
type FollowRequestReceivedNotification implements Notification & Node {
    id: ID!
    isRead: Boolean!
    createdDate: DateTime!
    """The user who sent you a follow request."""
    requester: User!
    """The follow request. Null if the request was already approved, declined, or cancelled after the notification was created."""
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

---

## Backend Architecture

### New Files

| File | Purpose |
|------|---------|
| `FollowRequest` entity | JPA entity for `follow_request` table |
| `FollowRequestRepository` | Spring Data JPA repository |
| `FollowRequestService` | Business logic: create, approve, decline, cancel, bulk-approve |
| `FollowRequestController` | GraphQL mutations, query, batch mappings for `requester`/`target`/`viewerSentFollowRequest`/`viewerReceivedFollowRequest` |
| `FollowRequestGraphQLDto` | GraphQL DTO |
| Converters | Entity ↔ DTO converters |

### Modified Files

| File | Change |
|------|--------|
| `FollowServiceImpl.followUser()` | Check target's `profileVisibility`. If PRIVATE, delegate to `FollowRequestService.create()` instead of creating a follow. |
| `FollowServiceImpl.blockUser()` | Extend cleanup to also delete `follow_request` rows in both directions. |
| `UserPreferencesService.updateUserPreferences()` | When `profileVisibility` changes from PRIVATE → PUBLIC, trigger bulk-approve of pending requests. |
| `V1__initial_schema.sql` | Add `follow_request` table, sequence, indexes. |
| `follow-request.graphqls` (new) | GraphQL schema for follow request types, mutations, query, errors. |
| `user.graphqls` | Add `viewerSentFollowRequest` and `viewerReceivedFollowRequest` to `User` type. Update `FollowUserResult` union. |
| `NotificationTemplate` | Add `FOLLOW_REQUEST_RECEIVED` and `FOLLOW_REQUEST_APPROVED` templates. |
| `NotificationController` | Add batch mappings for `requester` on `FollowRequestReceivedNotification` and `approver` on `FollowRequestApprovedNotification`. |

### Security Considerations

**TOCTOU on `followUser`:** The `followUser` mutation checks `profileVisibility` to route to instant follow vs request. If visibility changes between check and create, a stale request could be created for a now-PUBLIC user. Fix: `FollowRequestService.create()` must re-read `profileVisibility` inside the transaction and fall back to creating an instant follow if the target is now PUBLIC. The outer check is an optimistic fast path, not the authoritative gate.

**TOCTOU on `approveFollowRequest`:** After inserting the follow, re-check for a block (same pattern as existing `followUser` TOCTOU protection). If a concurrent `blockUser` created a block between the request fetch and follow insert, delete the follow and return an error.

**Race condition: concurrent approve + bulk-approve (PRIVATE → PUBLIC):** The unique index on `follow(follower_id, following_id)` prevents duplicate follow rows. Bulk-approve must use `INSERT ... ON CONFLICT DO NOTHING` (or catch `DataIntegrityViolationException`) to survive a concurrent single-approve without a 500 error.

**Authorization error oracle prevention:** `approveFollowRequest`, `declineFollowRequest`, and `cancelFollowRequest` must return `FollowRequestNotFoundError` for both "request doesn't exist" and "request exists but you're not the target/requester." Never return a distinct error that lets a caller distinguish "this ID exists but I'm not authorized" from "this ID doesn't exist."

**Notification spam prevention:** On `cancelFollowRequest`, delete any unread `FollowRequestReceivedNotification` for this requester→target pair. This prevents the cancel + re-request loop from flooding the target's notification inbox.

**Bulk-approve notification burst:** When PRIVATE → PUBLIC auto-approves many requests, notifications should be published asynchronously (via Spring Events / Quartz) rather than inline in the preferences update transaction.

### Consent-Based Masking Decision

`FollowRequest.requester` and `FollowRequest.target` resolve `User` objects. These are **consent-based** (the requester chose to send a request, the target is viewing their own inbox) — no partial-User masking needed on these paths.

`FollowRequestReceivedNotification.requester` and `FollowRequestApprovedNotification.approver` are also consent-based — same as existing notification patterns.

---

## Frontend Impact

### Follow Button States

| State | Display | Action on click |
|-------|---------|----------------|
| Not following, no request | "Follow" (default) | `followUser` → instant follow or request |
| Request pending (outgoing) | "Requested" (outline) | Cancel request |
| Request pending (outgoing, hover) | "Cancel Request" (destructive) | `cancelFollowRequest` |
| Following | "Following" (outline) | — |
| Following (hover) | "Unfollow" (destructive) | `unfollowUser` |

Frontend detects state from `viewerFollowsUser` (boolean), `viewerSentFollowRequest` (outgoing request or null), and `viewerReceivedFollowRequest` (incoming request or null). The `id` from the request object is needed for cancel/approve/decline mutations.

### Notification UI

- `FollowRequestReceivedNotification`: Show requester avatar + "wants to follow you" with inline Accept/Decline buttons.
- `FollowRequestApprovedNotification`: Show approver avatar + "accepted your follow request" — links to profile.

### Profile Page

- Own profile: pending request count badge on followers count, or "Requests" tab in follow list dialog.
- Other profile: Follow button reflects Requested state.

---

## Testing Strategy

### Unit Tests
- `FollowRequestService.create()` — PUBLIC target → exception (should use followUser directly), PRIVATE target → creates request, duplicate → error
- `FollowRequestService.approve()` — deletes request, creates follow, publishes notifications
- `FollowRequestService.decline()` — deletes request, no notification
- `FollowRequestService.cancel()` — deletes request (requester only)
- `FollowServiceImpl.followUser()` — PUBLIC → instant follow, PRIVATE → delegates to request service
- `FollowServiceImpl.blockUser()` — also deletes pending requests

### Integration Tests
- Follow PRIVATE user → verify request created, `viewerFollowRequest` populated
- Approve request → verify follow exists, requester sees full profile
- Decline request → verify request deleted, requester can re-request
- Cancel request → verify request deleted
- Block user with pending request → verify request deleted
- PRIVATE → PUBLIC → verify all pending requests auto-approved
- `followRequests(direction: INCOMING)` → returns pending requests
- `followRequests(direction: OUTGOING)` → returns sent requests
- Notification delivered on request received and approved

---

## What Is NOT In Scope

- Re-request cooldown or rate limiting (block feature handles harassment)
- DECLINED status tracking (requests are silently deleted)
- Request history / audit log
- Frontend implementation (tracked separately)
- Bulk decline of incoming requests
