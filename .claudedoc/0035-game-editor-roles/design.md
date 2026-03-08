# Game Roles Design

## Problem

Game ownership is currently determined by the `createdBy` audit field on `AbstractAuditingEntity`. This has several problems:

1. **Not transferable** — `createdBy` is set once by Spring Data's `@CreatedBy` and never changes. The game organizer cannot hand off the game to someone else.
2. **Single person** — only one user can have management authority over a game. In real-world scenarios (e.g., high school sports), multiple people need edit access: coaches, stat keepers, league admins.
3. **Leaks infrastructure** — the `createdBy` audit field is an infrastructure concern, not a domain concept. It was exposed in `GameFilterInput#createdBy` and used directly in Cerbos authorization.

## Design

### Role Model: OWNER + EDITOR

Two management roles, independent from game participation:

| Role | Description |
|---|---|
| `OWNER` | Full control over the game. Exactly one per game. Transferable. |
| `EDITOR` | Can manage game details, participants, stats, and lifecycle. Cannot delete the game or manage other editors. |

These roles are **independent from being a participant**. A user can be an EDITOR without being a player in the game, or a player without being an EDITOR. The existing participant model (TeamInstance, IndividualParticipant, Player) is unchanged.

### Data Model

**New enum: `GameRole`**

```java
public enum GameRole {
    OWNER,
    EDITOR
}
```

**New entity: `GameMember`**

| Column | Type | Description |
|---|---|---|
| `id` | BIGINT (PK) | Sequence-generated primary key |
| `game_id` | BIGINT (FK to `game`) | The game this membership belongs to |
| `user_id` | TEXT (FK to `playground_user`) | The user who has this role |
| `role` | TEXT | `OWNER` or `EDITOR` |
| `created_by` | TEXT | Audit field |
| `created_date` | TIMESTAMPTZ | Audit field |
| `last_modified_by` | TEXT | Audit field |
| `last_modified_date` | TIMESTAMPTZ | Audit field |

Constraints:
- Unique: `(game_id, user_id)` — one role per user per game
- Foreign keys to `game` and `playground_user`

Mirrors the existing `chat_room_member` pattern.

**JPA relationships:**
- `Game` has `Set<GameMember>` (OneToMany)
- `GameMember` has `Game` (ManyToOne) and `PlaygroundUser` (ManyToOne)
- `Game` extends `AbstractAuditingEntity` — `createdBy` remains as an audit field but is no longer used for authorization

**On game creation:** The creating user automatically gets a `GameMember` with role `OWNER`.

**What changes on Game:**
- Remove the `created_by_idx` index (no longer the source of truth for ownership)

**What does NOT change:**
- TeamInstance, IndividualParticipant, Player — the participant model is untouched
- `game_participant` Cerbos derived role still resolves from players in the game

### GraphQL Schema

**New types:**

```graphql
enum GameRole {
  OWNER
  EDITOR
}

type GameMember implements Node {
  id: ID!
  user: User!
  role: GameRole!
}

type GameMemberConnection {
  edges: [GameMemberEdge!]!
  pageInfo: PageInfo!
}

type GameMemberEdge {
  node: GameMember!
  cursor: String!
}
```

**New fields on `Game`:**

```graphql
type Game implements Node & HasLocation {
  # ... existing fields ...

  """
  The current viewer's management role in this game, if any. Null if the viewer
  has no management role (or is unauthenticated). Independent from being a
  participant.
  """
  viewerGameRole: GameRole

  """
  Management members of this game (owner + editors). For the editor management
  screen.
  """
  members(first: Int, after: String, last: Int, before: String): GameMemberConnection!
}
```

- `viewerGameRole` — cheap field resolved per-request, drives frontend button visibility
- `members` connection — paginated list for the editor management screen

**New mutations:**

```graphql
addGameEditor(input: AddGameEditorInput!): AddGameEditorResult!
removeGameEditor(input: RemoveGameEditorInput!): RemoveGameEditorResult!
transferGameOwnership(input: TransferGameOwnershipInput!): TransferGameOwnershipResult!
```

**Replaced filter:**

`GameFilterInput#createdBy` is removed and replaced with:

```graphql
input GameFilterInput {
  # ... existing filters ...

  """
  When true, only returns games where the current viewer is an OWNER or EDITOR.
  """
  organizedByMe: Boolean
}
```

This covers the primary frontend use case: "show me games I can manage." It doesn't distinguish between OWNER and EDITOR — the viewer just wants to find games where they have actions available. The `viewerGameRole` field on the Game type already tells the frontend *what* they can do once they're looking at a specific game.

### Cerbos Authorization

**Derived roles** — replaces `game_organizer`:

```yaml
- name: game_owner
  parentRoles: ["user"]
  condition:
    match:
      expr: request.resource.attr.game_owner_id == request.principal.id

- name: game_editor
  parentRoles: ["user"]
  condition:
    match:
      expr: request.principal.id in request.resource.attr.game_editor_ids
```

**Resource attribute enrichment:**

`ResourceAttributeEnrichers` gets a `gameMemberList()` helper (mirroring `chatRoomMemberList()`) that classifies `List<GameMember>` into:
- `game_owner_id` (string) — the single owner's user ID
- `game_editor_ids` (list of strings) — all editor user IDs

Replaces the current `gameOrganizer(String)` method that reads from `createdBy`.

**Permission matrix:**

| Action | game_owner | game_editor | game_participant | user | anonymous |
|---|---|---|---|---|---|
| create | | | | Yes | |
| read | Yes | Yes | Yes | Yes | Yes |
| update | Yes | Yes | | | |
| start / end | Yes | Yes | | | |
| delete | Yes | | | | |
| add_editor / remove_editor | Yes | | | | |
| transfer_ownership | Yes | | | | |
| finalize / unfinalize | Yes | Yes | | | |

**Sub-resource cascading:**

Every policy that currently uses `game_organizer` (livestream, team_instance, individual_participant, basketball_box_score) changes to use `game_owner` and `game_editor`. The enrichers pass both `game_owner_id` and `game_editor_ids` to sub-resource authorization checks.

**Stat entry interactions** — structure unchanged, but "organizer can always edit" becomes "owner or editor can always edit":

| Who | Condition | Can edit stats? |
|---|---|---|
| Owner or Editor | Always | Yes |
| Any participant | `resultsFinalized == false` AND `statEntryMode == OPEN` | Yes |
| Participant (own stats) | `resultsFinalized == false` AND `statEntryMode == SELF_REPORT` | Own only |
| Any participant | `resultsFinalized == true` | No |

### Mutation Authorization

| Mutation | Who can call | Error behavior |
|---|---|---|
| `addGameEditor` | Owner only | `FORBIDDEN` if not owner |
| `removeGameEditor` | Owner only | `FORBIDDEN` if not owner |
| `transferGameOwnership` | Owner only | `FORBIDDEN` if not owner. Target user becomes OWNER, previous owner becomes EDITOR. |

### What This Does NOT Cover

- **VIEWER role** — games are already readable by anyone (even anonymous). No need for a view-only management role. YAGNI.
- **Editor self-management queries** — no "list games where I'm an editor" filter yet. Can be added later if needed.
- **Participant role changes** — the participant model (teams, individual players) is unchanged. `statEntryMode` still governs what participants can do.
