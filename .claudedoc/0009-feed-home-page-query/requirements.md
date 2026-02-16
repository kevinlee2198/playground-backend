# Friends Activity Feed

## Overview

A Strava-like home feed where the authenticated user sees games that they and their accepted friends are participating in, ordered chronologically. This is a read-only query — no new mutations or subscriptions are needed.

## Prerequisite: Make player.user_id NOT NULL

The feed query joins through `player.user_id` to connect friends to games. Currently `player.user_id` is nullable in both the database and JPA entity. Since every player must have a user, this column should be made NOT NULL.

### Tasks

1. **V1 migration** — Update V1 to set `player.user_id` to `NOT NULL`.
2. **JPA entity** — Update `Player.java` to add `@NotNull` on the `playgroundUser` field and `nullable = false` on the `@JoinColumn`.

## Prerequisite: Add individual_participant to V1 migration

The `individual_participant` table exists as a JPA entity (`IndividualParticipant.java`) but is missing from the V1 Flyway migration. Add the table, its sequence, and indexes to V1.

## GraphQL API

### New Query: `friendsActivityFeed`

Add to the `Query` type:

```graphql
friendsActivityFeed(
  first: Int
  after: String
  last: Int
  before: String
): GameConnection!
```

Returns the existing `GameConnection` type. All existing Game field resolvers (participants, metadata, livestreams, media, location) work automatically.

### New Field: `Game.viewerFriendPlayers`

Add a viewer-contextual field to the `Game` type:

```graphql
type Game implements Node {
  # ... existing fields ...
  """
  The current user's friends who are players in this game.
  Returns an empty wrapper if the viewer is unauthenticated or has no friends in the game.
  Nodes are server-capped at 10 players; totalCount reflects the true number
  so the UI can render "Sarah, Kevin, and 3 others played basketball".
  """
  viewerFriendPlayers: ViewerFriendPlayers!
}

type ViewerFriendPlayers {
  """First up to 10 friend players in this game."""
  nodes: [Player!]!
  """Total number of the viewer's friends who are players in this game."""
  totalCount: Int!
}
```

The `viewer` prefix follows the established convention (GitHub, Relay) for fields on shared types whose value depends on the authenticated user. This is a wrapper type with `nodes` + `totalCount` rather than a full Relay connection because:
- The feed card only needs a handful of names plus a count for "and N others" display.
- A wrapper type allows a single `@BatchMapping` query across all games on the page. A connection would require per-game `@SchemaMapping` resolution (N+1 queries).
- `totalCount` is cheap here — it's scoped to one game's friend-players within the same batch query, not a full-table scan.
- The full participant list is available via `Game.participants` if the client needs all players.

The frontend uses this to render feed cards (e.g., "Sarah and Kevin played basketball") and can cross-reference it against the full `participants` list to highlight friends on a game detail page.

## Functional Requirements

1. **Friends and self** — The feed shows games where the current user OR any of their ACCEPTED friends is a participant. Join path: `friendship → player → (team_player → team_instance | individual_participant) → game`.
2. **Deduplication** — A game appears only once even if the current user and multiple friends are in it.
3. **All statuses** — Games in SCHEDULED, IN_PROGRESS, and COMPLETE status are all included.
4. **Sort order** — `start_date DESC, game.id DESC` (most recent first, with game ID as tiebreaker for stable pagination).
5. **Pagination** — Cursor-based keyset pagination using the existing `KeysetConfig`, `KeysetQueryBuilder`, and `KeysetWindows` framework. No `totalCount`.
6. **Friend players** — Each `Game` exposes `viewerFriendPlayers: ViewerFriendPlayers!` (a wrapper with `nodes: [Player!]!` and `totalCount: Int!`) so the UI can show which friends are in the game and render "and N others" text. Nodes are server-capped at 10 per game; `totalCount` reflects the true number. Resolved via a single `@BatchMapping` query across all games on the page.

## Data Access

### SQL Query (conceptual)

```sql
SELECT DISTINCT g.id, g.start_date
FROM game g
WHERE EXISTS (
  SELECT 1
  FROM player p
  LEFT JOIN team_player tp ON tp.player_id = p.id
  LEFT JOIN team_instance ti ON ti.id = tp.team_id AND ti.game_id = g.id
  LEFT JOIN individual_participant ip ON ip.player_id = p.id AND ip.game_id = g.id
  WHERE (ti.id IS NOT NULL OR ip.id IS NOT NULL)
    AND (
      p.user_id = :currentUserId
      OR EXISTS (
        SELECT 1 FROM friendship f
        WHERE f.friendship_status = 'ACCEPTED'
          AND (
            (f.requester_id = :currentUserId AND f.addressee_id = p.user_id)
            OR (f.addressee_id = :currentUserId AND f.requester_id = p.user_id)
          )
      )
    )
)
ORDER BY g.start_date DESC, g.id DESC
```

### viewerFriendPlayers Resolution

Resolved via `@BatchMapping` on the `Game` type. For all games on a feed page, a single batched query finds all friend-players:

```sql
SELECT DISTINCT p.id AS player_id, COALESCE(ti.game_id, ip.game_id) AS game_id
FROM friendship f
JOIN player p ON p.user_id = CASE
    WHEN f.requester_id = :userId THEN f.addressee_id
    ELSE f.requester_id
END
LEFT JOIN team_player tp ON tp.player_id = p.id
LEFT JOIN team_instance ti ON ti.id = tp.team_id
LEFT JOIN individual_participant ip ON ip.player_id = p.id
WHERE f.friendship_status = 'ACCEPTED'
  AND (f.requester_id = :userId OR f.addressee_id = :userId)
  AND COALESCE(ti.game_id, ip.game_id) IN (:gameIds)
```

The service method signature is `findViewerFriendPlayersForGames(List<Long> gameIds, PlaygroundPrincipal principal)` returning `Map<Long, ViewerFriendPlayersResult>` where `ViewerFriendPlayersResult` contains a list of up to 10 `Player` entities and the true `totalCount`. The batch query uses `COUNT(*) OVER (PARTITION BY game_id)` as a window function to compute the total count alongside the rows, avoiding a separate query. Player entities are batch-loaded by collected player IDs.

### Database Index

No new index needed for `player(user_id)` — the existing `user_uq` UNIQUE constraint already creates an implicit B-tree index in PostgreSQL.

## Authorization

- The user must be authenticated.
- No new Cerbos policy needed. The feed is inherently scoped to the current user's social graph, and the existing `game:read` policy already allows authenticated users to read games.

## Architecture

This feature lives in the **core** module since it primarily deals with games and players. The native SQL query joins across module boundaries (reads from the `friendship` table) for performance — this is acceptable for a read-only query.

### Components

| Layer | Class | Notes |
|-------|-------|-------|
| Controller | `FeedController` | GraphQL query resolver for `friendsActivityFeed` |
| Service | `FriendsActivityFeedService` / `Impl` | Orchestrates the feed query |
| DTO | `FeedGameResult` | Lightweight projection (game id + start_date) for keyset pagination |
| BatchMapping | `GameController` | Add `viewerFriendPlayers` `@BatchMapping` (single query for all games on page) |

## Out of Scope

- Filtering the feed by sport type, game status, or date range (can be added later).
- Real-time subscription for new feed items.
- Feed items for non-game activity (e.g., friend added a new friend).
