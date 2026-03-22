# Game Invitations & Privacy -- Requirements and Design

## 1. Feature Overview

Game organizers and editors can invite specific users to join their games. This works alongside the existing self-join flow for public games, providing a way to proactively pull specific people into any game regardless of its visibility setting.

Alongside invitations, the game visibility model is expanded from two tiers (PUBLIC/PRIVATE) to three (PUBLIC/PROTECTED/PRIVATE), enabling fine-grained control over who can see and join games. The current PRIVATE behavior -- viewable by anyone but join-restricted -- maps to the new PROTECTED tier. The new PRIVATE tier makes games invisible to non-involved users entirely.

### Why

This is a friends app for organizing pickup games. The current model only supports "open to everyone" or "invite-only joining." Users need the ability to organize games that are truly invisible to outsiders (e.g., a private basketball run with a fixed crew), and they need a mechanism to actively invite specific people rather than relying on them to discover the game on their own.

---

## 2. Privacy Model

Three-tier visibility replacing the current two-tier system.

| Tier | View | Self-Join | Invitation Required to Join | Discovery |
|------|------|-----------|----------------------------|-----------|
| **PUBLIC** | Anyone (incl. anonymous) | Yes | No | Appears in all feeds and searches |
| **PROTECTED** | Anyone (incl. anonymous) | No | Yes (or manager adds directly) | Appears in all feeds and searches |
| **PRIVATE** | Managers, participants, and invitees only | No | Yes (or manager adds directly) | Invisible to uninvolved users |

### Migration from Current Model

The current `PRIVATE` behavior is "anyone can view, only managers can add participants." This maps to `PROTECTED`. All existing games with `visibility = PRIVATE` will be migrated to `PROTECTED` in the V1 Flyway migration. The `PRIVATE` enum value is then repurposed for the new invisible tier.

### Default

Games default to `PUBLIC` when no visibility is specified at creation, matching current behavior.

### Visibility Change

When a game's visibility is changed after creation:

- **PUBLIC/PROTECTED -> PRIVATE:** Existing participants and invitees retain access. The game disappears from feeds and search results for non-involved users. No participants or invitees are removed.
- **PRIVATE -> PUBLIC/PROTECTED:** The game becomes visible to everyone. Existing invitations remain valid but are no longer required for viewing (since the game is now discoverable). No invitations are cancelled or modified.
- **Existing participants are NEVER removed by a visibility change.** Visibility controls discovery and future access, not retroactive removal.

---

## 3. Game Invitation Lifecycle

### Core Concepts

- Invitations are sent to **users** (not players) by game owners and editors.
- Invitations target **the game itself**, not a specific team. For team sports, the invitee picks a team after accepting.
- A follow relationship is **not required** to invite someone. Any non-blocked user can be invited.
- **No expiry mechanism** -- invitations persist until acted upon or the game is deleted/completed.
- **Self-invitation is silently skipped.** If a manager includes themselves in a bulk invite, they are filtered out (they already have full access). No error is returned.
- **Manager invitation is silently skipped.** If the invitee is already a manager (owner or editor) of the game, the invitation is silently skipped in bulk invites (they already have full access). No error is returned.
- **Participant check is comprehensive.** `AlreadyParticipantError` checks ALL participation types: team player AND individual participant. If the invitee is already participating in any capacity, the error is returned (single invite) or included in the per-item result (bulk invite).

### Statuses

| Status | Description | Terminal? |
|--------|-------------|-----------|
| `PENDING` | Invitation sent, awaiting invitee response | No |
| `ACCEPTED` | Invitee accepted the invitation | Yes |
| `CANCELLED` | Manager revoked the invitation before it was acted on | Yes |

There is no `DECLINED` status. When an invitee declines, the invitation row is **deleted** rather than transitioned to a terminal state. This is intentional: in a friends app, a visible "Declined" label creates social awkwardness. Silent removal avoids that entirely.

There is no `EXPIRED` status. When a game reaches `COMPLETE`, pending invitations are not transitioned -- they remain as `PENDING` historical records. When a game is deleted, invitations are cascade-deleted with the game.

### State Transitions

```
  Manager sends invite
          |
          v
      +--------+
      |PENDING |
      +---+----+
          |
    +-----+------+----------+
    |             |          |
    v             v          v
ACCEPTED     (deleted)   CANCELLED
(invitee)    (invitee    (manager)
             declines)
```

- `PENDING` -> `ACCEPTED`: Invitee accepts
- `PENDING` -> deleted: Invitee declines (row removed from database)
- `PENDING` -> `CANCELLED`: Any current manager (owner or editor) cancels
- `PENDING` -> cascade deleted: Game is deleted via `deleteGame`
- No other transitions are valid -- `ACCEPTED` and `CANCELLED` are terminal

### Accept Behavior

Accepting an invitation does **not** auto-join the invitee as a participant. The accept and join steps are intentionally decoupled because:

1. **View access vs. participation are separate concerns.** An invitation to a PRIVATE game grants view access. The invitee may want to see the game details (who's playing, when, where) before committing to participate.
2. **Team sport complexity.** For team sports, the invitee must choose which team to join. Auto-joining would require either a default team (confusing) or a follow-up prompt (same UX as the current design, but with an invisible intermediate state).

After accepting, the invitee uses the normal self-join flow (join a team or add as individual participant) to become a participant. The invitation's `ACCEPTED` status grants them permission to do so on PROTECTED and PRIVATE games.

### Game Status Check

Invitations cannot be sent to games in `COMPLETE` status. The mutation returns `InvalidGameStatusError` (reusing the existing error type). This applies to both single and bulk send mutations.

### Blocked User Checks

An invitation cannot be sent if:
- The sender has blocked the invitee
- The invitee has blocked the sender

This is bidirectional, matching the blocking model used throughout the app (see `docs/authorization.md`).

### Re-Inviting After Decline

Since declining deletes the invitation row, no `PENDING` or `DECLINED` record exists to block a new invitation. A manager can simply send a new invitation. This is by design -- it allows re-inviting without requiring any special "re-invite" logic. The old row is gone; the new invitation is a fresh record.

### Re-Inviting After Cancellation or Post-Acceptance Departure

A user can be re-invited after:
- A previous invitation was cancelled (old row in `CANCELLED` state does not block new `PENDING` row)
- The user left the game after accepting (they are no longer a participant, and the old `ACCEPTED` invitation does not block a new `PENDING` row)

**Constraint:** Only one `PENDING` invitation per user per game at any time.

### Bulk Invite

Managers can invite multiple users in a single request. The operation uses **partial-failure semantics**: valid invitations succeed, and per-invitee results are returned with individual success/error status. This matches the existing bulk participant patterns (`addGameParticipants`, `addPlayersToTeamInstance`).

---

## 4. Authorization Matrix

### 4.1 Game Operations by Visibility

**Create game:** Any authenticated user can create a game regardless of visibility. Visibility is set during creation.

#### PUBLIC Games

| Action | Anonymous | Authenticated | Manager (Owner/Editor) | Participant | Invitee (ACCEPTED) |
|--------|-----------|---------------|----------------------|-------------|-------------------|
| Create game | -- | Yes | -- | -- | -- |
| View game | Yes | Yes | Yes | Yes | Yes |
| View in list/feed | Yes | Yes | Yes | Yes | Yes |
| Self-join | -- | Yes | Yes | Yes | Yes |
| Update game | -- | -- | Yes | -- | -- |
| Start/End game | -- | -- | Yes | -- | -- |
| Delete game | -- | -- | Owner only | -- | -- |

#### PROTECTED Games

| Action | Anonymous | Authenticated | Manager (Owner/Editor) | Participant | Invitee (ACCEPTED) | Invitee (PENDING) |
|--------|-----------|---------------|----------------------|-------------|-------------------|------------------|
| Create game | -- | Yes | -- | -- | -- | -- |
| View game | Yes | Yes | Yes | Yes | Yes | Yes |
| View in list/feed | Yes | Yes | Yes | Yes | Yes | Yes |
| Self-join | -- | -- | Yes | Yes | **Yes** | -- |
| Update game | -- | -- | Yes | -- | -- | -- |
| Start/End game | -- | -- | Yes | -- | -- | -- |
| Delete game | -- | -- | Owner only | -- | -- | -- |

#### PRIVATE Games

| Action | Anonymous | Authenticated (uninvolved) | Manager (Owner/Editor) | Participant | Invitee (ACCEPTED) | Invitee (PENDING) |
|--------|-----------|---------------------------|----------------------|-------------|-------------------|------------------|
| Create game | -- | Yes | -- | -- | -- | -- |
| View game | -- | -- | Yes | Yes | Yes | Yes |
| View in list/feed | -- | -- | Yes | Yes | Yes | Yes |
| Self-join | -- | -- | Yes | Yes | **Yes** | -- |
| Update game | -- | -- | Yes | -- | -- | -- |
| Start/End game | -- | -- | Yes | -- | -- | -- |
| Delete game | -- | -- | Owner only | -- | -- | -- |

"Uninvolved" = not a manager, participant, or invitee. PRIVATE games are completely invisible to uninvolved users.

### 4.2 Invitation Operations

| Action | Owner | Editor | Participant | Invitee (self) | Other User |
|--------|-------|--------|-------------|---------------|------------|
| Send invitation | Yes | Yes | -- | -- | -- |
| Cancel invitation | Yes | Yes | -- | -- | -- |
| Accept invitation | -- | -- | -- | Yes | -- |
| Decline invitation | -- | -- | -- | Yes | -- |
| View game's invitations | Yes | Yes | -- | -- | -- |
| View own invitation status | -- | -- | -- | Yes (via `viewerInvitation`) | -- |

Notes:
- Any current manager can cancel any pending invitation, not just the original sender. The `invitedBy` field is for display/audit, not authorization gating.
- Managers cannot accept/decline on behalf of invitees.

### 4.3 Visibility-Dependent Access for Related Resources

| Resource | PUBLIC | PROTECTED | PRIVATE (uninvolved) | PRIVATE (involved) |
|----------|--------|-----------|---------------------|-------------------|
| Game details | Visible | Visible | **Hidden** (returns null) | Visible |
| Participants | Visible | Visible | Hidden | Visible |
| Statistics/Box scores | Visible | Visible | Hidden | Visible |
| Livestreams | Visible | Visible | Hidden | Visible |
| Game media | Visible | Visible | Hidden | Visible |
| Game events subscription | Available | Available | **Rejected** | Available |

"Involved" = manager, participant, or invitee (any status).

### 4.4 Authorization Changes Required

The current authorization model needs these changes:

1. **Game READ must become conditional.** Currently, game `read` is `EFFECT_ALLOW` for all `user` and `anonymous` roles (unconditionally). With PRIVATE games, read must check whether the viewer is involved (manager, participant, or invitee). This requires either:
   - A new Cerbos condition on the `read` action that checks visibility and involvement, OR
   - Application-level filtering that runs before returning game data

2. **New invitee derived roles.** Add to `derived_roles_game.yaml`:
   ```yaml
   - name: game_pending_invitee
     parentRoles: ["user"]
     condition:
       match:
         expr: request.principal.id in request.resource.attr.game_pending_invitee_ids

   - name: game_accepted_invitee
     parentRoles: ["user"]
     condition:
       match:
         expr: request.principal.id in request.resource.attr.game_accepted_invitee_ids
   ```
   Two derived roles are needed because they grant different access levels:
   - `game_pending_invitee`: grants READ access to PRIVATE games (invitee can view the game before accepting)
   - `game_accepted_invitee`: grants self-join permission on PROTECTED and PRIVATE games (invitee has committed to joining)

   Two resource attributes support these roles: `game_pending_invitee_ids` and `game_accepted_invitee_ids`.

3. **Self-join authorization for invitees.** Update `team_instance.yaml` and `individual_participant.yaml` Cerbos policies:
   - Allow `create` / `add_player` when the user is a `game_accepted_invitee` (has an ACCEPTED invitation) on PROTECTED and PRIVATE games
   - This enables the "accept then self-join" flow described in section 3

4. **`getGames` (batch by IDs) needs auth.** The `GameService.getGames(Set<Long> ids)` method currently has no authorization -- it returns all requested games. This must be updated to filter out PRIVATE games the viewer is not involved in.

5. **`followingActivityFeed` needs PRIVATE filtering.** Currently returns games where the viewer or users the viewer follows participate, with no visibility check. Must exclude PRIVATE games where the viewer specifically is not involved (even if a followed user is a participant).

6. **`gameEvents` subscription needs a PRIVATE check.** Currently anyone can subscribe to any game. PRIVATE games should reject subscriptions from uninvolved users.

7. **OWNER vs EDITOR split remains as-is.** The current distinction (only OWNER can delete, manage editors, transfer ownership) is correct and does not change.

8. **New `game_invitation` Cerbos resource policy.** Add `game_invitation.yaml` following the pattern of every other resource in the codebase:

   | Action | Allowed Roles | Conditions |
   |--------|--------------|------------|
   | `read` | `game_manager`, `invitation_invitee` | Manager can read any invitation for their game; invitee can read their own invitation |
   | `send` | `game_owner`, `game_editor` | Only managers can send invitations |
   | `cancel` | `game_owner`, `game_editor` | Only managers can cancel pending invitations |
   | `accept` | `invitation_invitee` | Only the invitee can accept, and only when status is PENDING |
   | `decline` | `invitation_invitee` | Only the invitee can decline, and only when status is PENDING |

   The `invitation_invitee` derived role checks `request.principal.id == request.resource.attr.invitee_id`. The PENDING status condition for `accept`/`decline` is enforced via a Cerbos condition: `request.resource.attr.status == "PENDING"`.

9. **`authorization.md` needs updating.** The existing `docs/authorization.md` document must be updated to reflect the new visibility tiers, invitee derived roles, and `game_invitation` resource policy. (Changes to that document are out of scope for this design doc.)

---

## 5. Search & Filtering Design

### Existing Filters (unchanged)

| Filter | Description |
|--------|-------------|
| `playerId` | Games where a specific player is a participant |
| `organizedByMe` | Games where the viewer is OWNER or EDITOR |
| `sportType` | Filter by sport |
| `gameStatus` | Filter by SCHEDULED/IN_PROGRESS/COMPLETE |
| `startAfter` / `startBefore` | Date range (inclusive) |

### New Filter: `invitedToMe`

When `invitedToMe: true`, returns only games where the current viewer has a **PENDING** invitation. This surfaces games the user has been invited to but hasn't responded to yet.

- Requires authentication. Silently returns no results for anonymous users.
- Only PENDING invitations qualify. ACCEPTED and CANCELLED invitations do not appear (ACCEPTED invitees are expected to have already joined; CANCELLED is a manager action).
- Declined invitations never appear because the row is deleted.

### New Filter: `myGames`

A unified filter that returns any game where the viewer has any active relationship:
- Is a **participant** (player on a team or individual participant)
- Is a **manager** (OWNER or EDITOR)
- Has a **PENDING or ACCEPTED** invitation

This powers a "My Games" tab in the frontend that gives users a single view of all games relevant to them.

- Does NOT include games where the invitation was declined (since declined = deleted, there is no row to match).
- Does NOT include games where the invitation was cancelled (CANCELLED is a terminal state with no ongoing relationship).
- Requires authentication.

### PRIVATE Game Filtering

PRIVATE games must be filtered from **all** game queries when the viewer is not involved:

| Query | PRIVATE Game Behavior |
|-------|----------------------|
| `game(id)` | Returns `null` if viewer is not involved |
| `games(filter)` | Excluded from results if viewer is not involved |
| `followingActivityFeed` | Excluded even if a followed user is a participant, unless the viewer is also involved |

"Involved" means: manager, participant, or invitee (PENDING or ACCEPTED).

### Indexing

Performance-critical invitation queries require database indexes:
- `(invitee_id, status)` -- powers `invitedToMe`, `myGames`, and `viewerInvitation` lookups
- `(game_id, status)` -- powers the `Game.invitations` connection and invitation existence checks during send

---

## 6. Notification Design

### New Notification Type: `GAME_INVITATION_RECEIVED`

Sent when an invitation is created. The notification deep-links the invitee to the game detail page, where the invitation action card is displayed.

**Content:**
- Inviter identity (who sent it)
- Game reference (sport type, date, location available via the game object)
- Invitation reference (for status checking)

**What does NOT generate a notification:**
- Decline -- silent removal, no notification to the manager
- Cancel -- the invitation disappears from the invitee's pending list; no notification
- Accept -- no notification to the manager (they can see the updated invitation list)

**Blocking interaction:** If the invitee blocks the inviter after receiving the notification but before acting on it, the notification is filtered out (consistent with the existing pattern where notifications from blocked users are hidden).

---

## 7. GraphQL Schema Design

### 7.1 Updated Enum

```graphql
"""Controls who can discover, view, and join a game."""
enum GameVisibility {
  PUBLIC
  PROTECTED
  PRIVATE
}
```

### 7.2 New Types

```graphql
enum GameInvitationStatus {
  PENDING
  ACCEPTED
  CANCELLED
}

type GameInvitation implements Node {
  id: ID!
  game: Game!
  invitee: User!
  invitedBy: User!
  status: GameInvitationStatus!
  createdDate: DateTime!
  """When the invitee accepted. Null if pending or cancelled."""
  acceptedDate: DateTime
}

type GameInvitationEdge implements Edge {
  cursor: String!
  node: GameInvitation!
}

type GameInvitationConnection implements Connection {
  edges: [GameInvitationEdge!]!
  pageInfo: PageInfo!
}
```

### 7.3 Game Type Additions

```graphql
type Game implements Node & HasLocation {
  # ... existing fields ...

  """
  The current viewer's invitation for this game, if any.
  Returns the most relevant invitation: PENDING if one exists, otherwise ACCEPTED.
  CANCELLED invitations are never returned.
  Priority: PENDING > ACCEPTED, then by createdDate DESC within the same status.
  Null if the viewer has no qualifying invitation or is unauthenticated.
  Follows the viewerGameRole pattern.
  """
  viewerInvitation: GameInvitation

  """
  Invitations for this game. Only accessible to managers (owner/editor).
  Ordered by createdDate DESC (most recent first).
  """
  invitations(
    status: GameInvitationStatus
    first: Int
    after: String
    last: Int
    before: String
  ): GameInvitationConnection!
}
```

### 7.4 Updated Filter Input

```graphql
input GameFilterInput {
  startAfter: DateTime
  startBefore: DateTime
  sportType: SportType
  playerId: ID
  gameStatus: GameStatus
  organizedByMe: Boolean
  """
  When true, returns only games where the current viewer has a PENDING invitation.
  When false or omitted, no invitation filtering is applied (same as null).
  Consistent with the organizedByMe filter behavior.
  Requires authentication.
  """
  invitedToMe: Boolean
  """
  When true, returns games where the current viewer is a participant, manager,
  or has a PENDING/ACCEPTED invitation. A unified "all my games" filter.
  Requires authentication.
  """
  myGames: Boolean
}
```

### 7.5 Mutations

**Error pattern note:** Single mutations use union types (e.g., `SendGameInvitationResult`) where each error is a distinct type in the union. Bulk mutations use per-item result objects (e.g., `SendGameInvitationItemResult`) with an `error: Error` field, since individual items can fail independently. Game-level errors (e.g., `GameNotFoundError`, `InvalidGameStatusError`) are still in the outer union for bulk mutations since they apply to the entire operation.

```graphql
# --- Send (single) ---

input SendGameInvitationInput {
  gameId: ID!
  userId: ID!
}

type SendGameInvitationResponse {
  invitation: GameInvitation!
}

union SendGameInvitationResult =
    SendGameInvitationResponse
  | GameNotFoundError
  | UserNotFoundError
  | AlreadyInvitedError
  | AlreadyParticipantError
  | UserBlockedError
  | InvalidGameStatusError

# --- Send (bulk) ---

input SendGameInvitationsInput {
  gameId: ID!
  userIds: [ID!]!
}

type SendGameInvitationItemResult {
  userId: ID!
  invitation: GameInvitation
  error: Error
}

type SendGameInvitationsResponse {
  results: [SendGameInvitationItemResult!]!
}

union SendGameInvitationsResult =
    SendGameInvitationsResponse
  | GameNotFoundError
  | InvalidGameStatusError

# --- Accept ---

input AcceptGameInvitationInput {
  invitationId: ID!
}

type AcceptGameInvitationResponse {
  invitation: GameInvitation!
}

union AcceptGameInvitationResult =
    AcceptGameInvitationResponse
  | InvitationNotFoundError
  | InvalidInvitationStatusError

# --- Decline ---

input DeclineGameInvitationInput {
  invitationId: ID!
}

type DeclineGameInvitationResponse {
  """The ID of the deleted invitation."""
  id: ID!
}

union DeclineGameInvitationResult =
    DeclineGameInvitationResponse
  | InvitationNotFoundError
  | InvalidInvitationStatusError

# --- Cancel ---

input CancelGameInvitationInput {
  invitationId: ID!
}

type CancelGameInvitationResponse {
  invitation: GameInvitation!
}

union CancelGameInvitationResult =
    CancelGameInvitationResponse
  | InvitationNotFoundError
  | InvalidInvitationStatusError
```

### 7.6 New Error Types

```graphql
type AlreadyInvitedError implements Error {
  message: String!
  userId: ID!
  gameId: ID!
}

type InvitationNotFoundError implements Error {
  message: String!
  invitationId: ID!
}

type InvalidInvitationStatusError implements Error {
  message: String!
  currentStatus: GameInvitationStatus!
}

type AlreadyParticipantError implements Error {
  message: String!
  userId: ID!
  gameId: ID!
}

"""Reuse the existing UserBlockedError type (no new type needed)."""
```

### 7.7 Notification Type

```graphql
type GameInvitationReceivedNotification implements Notification & Node {
  id: ID!
  isRead: Boolean!
  createdDate: DateTime!
  """The user who sent the invitation."""
  inviter: User!
  """The game the invitation is for."""
  game: Game!
  """The invitation itself."""
  invitation: GameInvitation!
}
```

### 7.8 Mutation Registration

```graphql
type Mutation {
  # ... existing mutations ...

  """Send a game invitation to a user. Only managers (owner/editor) can send."""
  sendGameInvitation(input: SendGameInvitationInput!): SendGameInvitationResult!

  """Send game invitations to multiple users. Partial-failure semantics."""
  sendGameInvitations(input: SendGameInvitationsInput!): SendGameInvitationsResult!

  """Accept a game invitation. Only the invitee can accept."""
  acceptGameInvitation(input: AcceptGameInvitationInput!): AcceptGameInvitationResult!

  """Decline a game invitation. Deletes the invitation. Only the invitee can decline."""
  declineGameInvitation(input: DeclineGameInvitationInput!): DeclineGameInvitationResult!

  """Cancel a pending game invitation. Any manager of the game can cancel."""
  cancelGameInvitation(input: CancelGameInvitationInput!): CancelGameInvitationResult!
}
```

---

## 8. UX Design Decisions

### 8.1 Decline = Silent Removal

**Decision:** Declining an invitation deletes the row entirely. No `DECLINED` status, no notification to the manager.

**Rationale:** This is a friends app. Showing "Kevin declined your invitation" is socially uncomfortable and could discourage people from declining (leading to ignored pending invitations instead). Silent removal mirrors how casual social interactions work -- if you invite someone to play and they can't make it, the invitation just goes away.

**Consequence:** The manager's invitation list shows only PENDING and ACCEPTED invitations. If a user was invited and declined, they simply don't appear. The manager can re-invite them later without knowing they previously declined (which is fine -- circumstances change).

### 8.2 Accept Does Not Auto-Join

**Decision:** Accepting an invitation marks it ACCEPTED but does not add the invitee as a game participant.

**Rationale:** Two reasons:

1. **View access vs. participation.** For PRIVATE games, an invitation grants view access. An invitee should be able to see who's playing and when the game is before committing to join. Coupling "accept" with "join" would force participation before the invitee has full context.

2. **Team selection.** For team sports, the invitee must choose a team. The existing self-join flow (clicking "Join Team" on a team card) handles this well. Inventing a parallel team-assignment flow for invitations would duplicate logic unnecessarily.

**UX flow after accept:**
- Individual sports: Invitee sees the self-join button and clicks it to add themselves
- Team sports: Invitee sees team cards with "Join Team" buttons and picks one
- The invitation action card on the game detail page transitions from "Accept/Decline" to "Choose a team to join" guidance

### 8.3 No Invitation Expiry

**Decision:** Invitations do not expire on a timer. They persist in PENDING state until the invitee acts, a manager cancels, or the game is deleted.

**Rationale:** Expiry adds complexity (scheduled jobs, edge cases around expiry timing) without clear benefit. Games for this app are casual -- if a game has passed and the invitation was never acted on, it naturally becomes irrelevant. The invitee can decline stale invitations to clean up.

When a game is deleted via `deleteGame`, invitations are cascade-deleted. When a game transitions to COMPLETE, pending invitations remain as-is (the invitee can still decline to remove them).

### 8.4 Manager Can Re-Invite After Decline

**Decision:** Since declining deletes the row, a manager can immediately send a new invitation to the same user.

**Rationale:** Circumstances change. Someone might decline a Tuesday game but be available for a Thursday game at the same venue. The manager shouldn't need to know or care about past declines.

**Safeguard:** Rate limiting prevents spam. If a manager repeatedly invites someone who keeps declining, the rate limit will throttle them.

### 8.5 Invitation List Visible to Managers Only

**Decision:** The `Game.invitations` connection is only populated for users with `viewerGameRole != null` (OWNER or EDITOR). Other users get an empty connection.

**Rationale:** The invitation list contains other users' names and response statuses. Participants don't need this information and shouldn't see who was invited (to avoid social dynamics like "why wasn't I invited?" when viewing another player's invitation).

**Note on soft auth:** Returning an empty connection (rather than a FORBIDDEN error) for non-managers is an intentional divergence from the FORBIDDEN pattern used by top-level queries. Because `invitations` is a nested field on the `Game` type, returning an error would break the entire game response for non-managers. An empty connection is the correct UX: the field silently yields no data, and the frontend simply hides the invitations section when the connection is empty.

### 8.6 Viewer Invitation via Field, Not Separate Query

**Decision:** The current viewer's invitation is exposed as `Game.viewerInvitation`, a nullable field on the `Game` type.

**Rationale:** This follows the established `viewerGameRole` pattern. It avoids an extra round trip on the game detail page and makes the data available wherever a `Game` is fetched (including list views, where an "Invited" badge can be shown on game cards).

**Implementation note:** Must use `@BatchMapping` to avoid N+1 queries when `viewerInvitation` is resolved across a list of games (same pattern as `viewerGameRole`).

### 8.7 Frontend Tab Structure

**Decision:** The games page tabs expand from "All Games / My Games" to support sub-filtering:
- **All Games**: All visible games (PUBLIC + PROTECTED + PRIVATE where involved)
- **My Games**: Unified view powered by the `myGames` filter, showing games where the viewer is a participant, manager, or invitee
  - Sub-filters: Playing, Managing, Invited

**Rationale:** A unified "My Games" tab answers the most common question: "What games am I involved in?" The sub-filters let users drill down when needed.

### 8.8 Invite Dialog Pattern

**Decision:** The invitation dialog follows the `ManageEditorsDialog` pattern: search users, select, send.

**Rationale:** Users are already familiar with this interaction from the editor management flow. Reusing the pattern reduces cognitive load and development effort.

**Bulk flow:** Search -> add to a staging list (shown as chips) -> repeat -> click "Send Invitations" to bulk-send all at once. Per-user results (success/error) are shown inline after sending.

---

## 9. Open Questions (Resolved)

### Q: Should declining create a DECLINED status or delete the row?

**Resolution: Delete the row.** A DECLINED status provides no functional benefit (the manager can't act on it) and creates social awkwardness. Deleting the row is cleaner -- it removes the invitation from all views and naturally enables re-inviting. See section 8.1.

### Q: Should accepting auto-join the invitee as a participant?

**Resolution: No.** Accept and join are decoupled. Accepting grants permission to join (and, for PRIVATE games, view access). The invitee then uses the normal self-join flow. See section 8.2.

### Q: Should invitations expire on a timer or when the game completes?

**Resolution: No expiry.** Invitations persist until acted upon. Cascade-deleted when the game is deleted. Remain PENDING when the game reaches COMPLETE (naturally stale). See section 8.3.

### Q: Should there be a DECLINED or EXPIRED status?

**Resolution: No.** Only three statuses: PENDING, ACCEPTED, CANCELLED. Decline = delete. No expiry mechanism. This minimizes state management complexity while covering all functional needs.

### Q: Should `viewerInvitation` be a field on Game or a separate query?

**Resolution: Field on Game.** Follows the `viewerGameRole` pattern, avoids extra round trips, and makes invitation status available in list views. See section 8.6.

### Q: Should PRIVATE games appear in `followingActivityFeed`?

**Resolution: Yes, but only if the viewer is involved.** If the viewer is a manager, participant, or invitee of a PRIVATE game, it appears in their feed. If only a followed user is involved but the viewer is not, the game is excluded. The feed should never reveal PRIVATE games to uninvolved users.

### Q: What happens to existing games with `visibility = PRIVATE`?

**Resolution: Migrate to PROTECTED.** The current PRIVATE behavior (viewable by anyone, join-restricted) maps exactly to the new PROTECTED tier. A Flyway migration updates all existing rows. See section 2.

### Q: Should the `getGames(Set<Long> ids)` internal method have authorization?

**Resolution: Yes.** This method currently has no auth checks. With PRIVATE games, it must filter out games the viewer is not involved in. This is an application-level filter, not a Cerbos check (since the method operates on a batch of IDs).

### Q: Should rate limiting be enforced?

**Resolution: Deferred to v2.** Rate limiting (20/game/hour, 50/sender/day) is noted in the original requirements as a "suggested starting point." For v1, the block mechanism provides adequate spam protection -- if someone is sending unwanted invitations, the recipient can block them. Rate limiting can be added when real usage patterns emerge.

### Q: Should there be a `myGameInvitations` top-level query?

**Resolution: Not for v1.** Invitees discover their invitations via notifications (which deep-link to the game detail page) or via the `invitedToMe` / `myGames` filters on the `games` query. A dedicated query can be added if discovery proves insufficient.

### Q: Should the game detail page subscribe to invitation status changes in real-time?

**Resolution: Not for v1.** The existing `gameEvents` subscription does not include invitation events. Invitations are typically one-shot actions (organizer sends, invitee responds). The notification subscription covers the invitee being notified. A simple page refresh is sufficient for the manager to see updated invitation statuses.
