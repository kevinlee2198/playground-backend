# Friends Activity Feed — Design

## Overview

A Strava-like feed where the logged-in user sees games that they and their friends participate in, ordered by game start date descending with cursor-based pagination. Returns the existing `GameConnection` type, and adds `viewerFriendPlayers: ViewerFriendPlayers!` to the `Game` type — a wrapper with `nodes: [Player!]!` (capped at 10) and `totalCount: Int!` so the UI can show which friends are in each game and render "and N others" text.

---

## 1. Module Placement

**Owner: `core` module.**

The feed returns `GameConnection`, which is a core domain concept. The feed service lives in `core` and uses a native SQL query that joins through the `friendship` table directly for performance. This avoids fetching all friend IDs upfront (which doesn't scale for users with many friends).

This follows the existing pattern where `core` already depends on `user` (e.g., `GameController` accepts `PlaygroundPrincipal`).

---

## 2. GraphQL Schema Changes

### 2a. New Query

Add to `schema.graphqls`:

```graphql
type Query {
  # ... existing queries ...

  """
  Activity feed showing games that the current user and their friends participate in.
  Ordered by game start date descending (most recent first).
  User must be authenticated.
  """
  friendsActivityFeed(
    first: Int
    after: String
    last: Int
    before: String
  ): GameConnection!
}
```

No new types needed. Reuses `GameConnection` / `GameEdge` / `Game`.

### 2b. New Field on Game

Add to `game.graphqls`:

```graphql
type Game implements Node & HasLocation {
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

The `viewer` prefix follows the established convention (GitHub, Relay) for fields on shared types whose value depends on the authenticated user. This is a wrapper type with `nodes` + `totalCount` rather than a plain list or a full Relay connection because:
- The feed card needs a handful of names plus a count for "and N others" display. A plain list with silent truncation would leave the client unable to render this.
- A full connection would require per-game `@SchemaMapping` resolution (N+1 queries). A wrapper type allows a single `@BatchMapping` query across all games on the page.
- `totalCount` is cheap here — computed via `COUNT(*) OVER (PARTITION BY game_id)` in the same batch query, not a separate full-table scan.
- The cap of 10 nodes is a reasonable upper bound for UI display. If needed, the full participant list is available via `Game.participants`.

Returns `[Player!]!` for nodes (not `[User!]!` or `[GameParticipant!]!`) because:
- `Player` is the game participation entity — consistent with `TeamInstance.players` and `IndividualParticipant.player`
- The client can cross-reference Player IDs against the `participants` list to highlight friends
- `GameParticipant` would force the client to unwrap `TeamInstance` vs `IndividualParticipant` inline fragments just to get a name, and for `TeamInstance` you wouldn't even know which player on the team is the friend

---

## 3. SQL Query

### 3a. Feed Query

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
        SELECT 1 FROM friendship f
        WHERE f.friendship_status = 'ACCEPTED'
          AND (
            (f.requester_id = :userId AND f.addressee_id = p.user_id)
            OR (f.addressee_id = :userId AND f.requester_id = p.user_id)
          )
      )
    )
)
```

**Why EXISTS instead of JOIN?**
- `DISTINCT` on a JOIN approach deduplicates after the join, which can produce many intermediate rows when a game has multiple friends.
- `EXISTS` short-circuits as soon as one matching participant is found — better performance for the common case.
- The keyset framework appends `AND (start_date, id) < (:keyset_start_date, :keyset_id)`, `ORDER BY`, and `LIMIT` automatically.

### 3b. viewerFriendPlayers Batch Query

For resolving `Game.viewerFriendPlayers` on a page of games, a single batched query finds all friend-players across all games. A `COUNT(*) OVER` window function computes the true total per game alongside the rows, and `ROW_NUMBER()` enables capping the returned nodes at 10 per game without a separate query:

```sql
SELECT player_id, game_id, total_count
FROM (
    SELECT p.id AS player_id,
           COALESCE(ti.game_id, ip.game_id) AS game_id,
           COUNT(*) OVER (PARTITION BY COALESCE(ti.game_id, ip.game_id)) AS total_count,
           ROW_NUMBER() OVER (PARTITION BY COALESCE(ti.game_id, ip.game_id) ORDER BY p.id) AS rn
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
    GROUP BY p.id, COALESCE(ti.game_id, ip.game_id), ti.game_id, ip.game_id
) sub
WHERE rn <= 10
```

The `GROUP BY` deduplicates players who appear in the same game via both team and individual paths. `COUNT(*)` runs before the `ROW_NUMBER()` filter, so `total_count` reflects the true number of friend-players per game even though only 10 rows are returned. The result is grouped by `game_id` to build a `Map<Long, ViewerFriendPlayersResult>` containing the capped player list and the true total count. Player entities are batch-loaded by the collected player IDs. This is a single query for the entire feed page — no N+1.

---

## 4. New Files

### 4a. DTOs

**File:** `src/main/java/com/wilton/playground/core/service/dto/FeedGameResult.java`

```java
package com.wilton.playground.core.service.dto;

import java.time.Instant;

/**
 * Lightweight projection from the friends activity feed native query.
 * Contains only the fields needed for keyset pagination cursor.
 */
public record FeedGameResult(Long id, Instant startDate) {}
```

**File:** `src/main/java/com/wilton/playground/core/service/dto/ViewerFriendPlayersResult.java`

```java
package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.Player;
import java.util.List;

/**
 * Wrapper holding the capped list of friend players for a game
 * and the true total count (for "and N others" display).
 */
public record ViewerFriendPlayersResult(List<Player> players, int totalCount) {}
```

### 4b. Service — FriendsActivityFeedService

**File:** `src/main/java/com/wilton/playground/core/service/FriendsActivityFeedService.java`

```java
public interface FriendsActivityFeedService {
    Window<Game> getFriendsActivityFeed(Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * For a batch of game IDs, find which of the current user's accepted friends
     * are participants. Returns a map of game ID → ViewerFriendPlayersResult
     * containing up to 10 Player entities and the true total count.
     * Games with no friend participants are absent from the map.
     */
    Map<Long, ViewerFriendPlayersResult> findViewerFriendPlayersForGames(List<Long> gameIds, PlaygroundPrincipal principal);
}
```

**File:** `src/main/java/com/wilton/playground/core/service/impl/FriendsActivityFeedServiceImpl.java`

Follows the same pattern as `PlaygroundUserServiceImpl.searchUsers()`:

```java
@Service
public class FriendsActivityFeedServiceImpl implements FriendsActivityFeedService {

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;

    private static final String FEED_QUERY = """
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
                    SELECT 1 FROM friendship f
                    WHERE f.friendship_status = 'ACCEPTED'
                      AND (
                        (f.requester_id = :userId AND f.addressee_id = p.user_id)
                        OR (f.addressee_id = :userId AND f.requester_id = p.user_id)
                      )
                  )
                )
            )
            """;

    private static final KeysetConfig<FeedGameResult> FEED_KEYSET =
            KeysetConfig.builder(FeedGameResult.class)
                    .column("start_date", Instant.class)
                        .sqlColumn("startDate")
                        .extractor(FeedGameResult::startDate)
                        .descending()
                        .done()
                    .column("id", Long.class)
                        .extractor(FeedGameResult::id)
                        .descending()
                        .done()
                    .build();

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getFriendsActivityFeed(Scrollable scrollable, PlaygroundPrincipal principal) {
        // 1. Run keyset-paginated native query for lightweight projections
        Window<FeedGameResult> feedWindow = KeysetWindows.execute(
                scrollable, FEED_KEYSET, (condition, fetchLimit) ->
                        KeysetQueryBuilder.create(entityManager)
                                .sql(FEED_QUERY)
                                .keysetCondition(condition)
                                .orderBy(FEED_KEYSET)
                                .limit(fetchLimit)
                                .parameter("userId", principal.id())
                                .resultClass(FeedGameResult.class)
                                .execute());

        // 2. Batch-load full Game entities
        List<Long> gameIds = feedWindow.stream().map(FeedGameResult::id).toList();
        Map<Long, Game> gameMap = gameRepository.findAllById(gameIds).stream()
                .collect(Collectors.toMap(Game::getId, Function.identity()));

        // 3. Map back preserving cursor order — filter out games deleted between queries
        List<Game> orderedGames = feedWindow.stream()
                .map(result -> gameMap.get(result.id()))
                .filter(Objects::nonNull)
                .toList();

        return KeysetWindows.buildWindow(orderedGames, scrollable, FEED_KEYSET_GAME);
    }

    private static final String VIEWER_FRIEND_PLAYERS_QUERY = """
            SELECT player_id, game_id, total_count
            FROM (
                SELECT p.id AS player_id,
                       COALESCE(ti.game_id, ip.game_id) AS game_id,
                       COUNT(*) OVER (PARTITION BY COALESCE(ti.game_id, ip.game_id)) AS total_count,
                       ROW_NUMBER() OVER (PARTITION BY COALESCE(ti.game_id, ip.game_id) ORDER BY p.id) AS rn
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
                GROUP BY p.id, COALESCE(ti.game_id, ip.game_id), ti.game_id, ip.game_id
            ) sub
            WHERE rn <= 10
            """;

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ViewerFriendPlayersResult> findViewerFriendPlayersForGames(
            List<Long> gameIds, PlaygroundPrincipal principal) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }

        // 1. Run batch query to get (player_id, game_id, total_count) rows
        List<Object[]> rows = entityManager.createNativeQuery(VIEWER_FRIEND_PLAYERS_QUERY)
                .setParameter("userId", principal.id())
                .setParameter("gameIds", gameIds)
                .getResultList();

        // 2. Collect all player IDs and batch-load Player entities
        Set<Long> playerIds = rows.stream()
                .map(row -> ((Number) row[0]).longValue())
                .collect(Collectors.toSet());

        Map<Long, Player> playerMap = playerRepository.findAllById(playerIds).stream()
                .collect(Collectors.toMap(Player::getId, Function.identity()));

        // 3. Group by game ID, tracking total count from the window function
        Map<Long, List<Player>> playersByGame = new LinkedHashMap<>();
        Map<Long, Integer> totalCountByGame = new HashMap<>();
        for (Object[] row : rows) {
            Long playerId = ((Number) row[0]).longValue();
            Long gameId = ((Number) row[1]).longValue();
            int totalCount = ((Number) row[2]).intValue();
            totalCountByGame.put(gameId, totalCount);
            Player player = playerMap.get(playerId);
            if (player != null) {
                playersByGame.computeIfAbsent(gameId, k -> new ArrayList<>()).add(player);
            }
        }

        // 4. Build result map
        Map<Long, ViewerFriendPlayersResult> result = new LinkedHashMap<>();
        for (Map.Entry<Long, List<Player>> entry : playersByGame.entrySet()) {
            Long gameId = entry.getKey();
            result.put(gameId, new ViewerFriendPlayersResult(
                    entry.getValue(),
                    totalCountByGame.getOrDefault(gameId, 0)));
        }
        return result;
    }
}
```

Note: The `getFriendsActivityFeed` method filters out nulls from the batch load to handle the rare case where a game is deleted between the feed query and the entity load. This requires a separate `KeysetConfig<Game>` (`FEED_KEYSET_GAME`) with extractors that read from `Game` instead of `FeedGameResult`, to rebuild the `Window` with correct cursors after filtering.

### 4c. Controller — FeedController

**File:** `src/main/java/com/wilton/playground/core/controller/FeedController.java`

```java
@Controller
public class FeedController {

    private final FriendsActivityFeedService feedService;
    private final ConversionService conversionService;

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<GameGraphQLDto> friendsActivityFeed(
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {

        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        return feedService.getFriendsActivityFeed(
                new Scrollable(position, limit, Sort.unsorted()),
                principal)
                .map(game -> conversionService.convert(game, GameGraphQLDto.class));
    }
}
```

### 4d. Game.viewerFriendPlayers BatchMapping

Add to the existing `GameController`:

```java
@BatchMapping(typeName = "Game", field = "viewerFriendPlayers")
public Map<GameGraphQLDto, ViewerFriendPlayersGraphQLDto> viewerFriendPlayers(
        List<GameGraphQLDto> games,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {
    if (principal == null) {
        ViewerFriendPlayersGraphQLDto empty = new ViewerFriendPlayersGraphQLDto(List.of(), 0);
        return games.stream().collect(Collectors.toMap(Function.identity(), g -> empty));
    }

    List<Long> gameIds = games.stream().map(GameGraphQLDto::id).toList();

    // Single batch query: find all friend-players across all games on this page
    Map<Long, ViewerFriendPlayersResult> friendPlayersByGame =
            feedService.findViewerFriendPlayersForGames(gameIds, principal);

    ViewerFriendPlayersGraphQLDto empty = new ViewerFriendPlayersGraphQLDto(List.of(), 0);
    return games.stream().collect(Collectors.toMap(
            Function.identity(),
            game -> {
                ViewerFriendPlayersResult result = friendPlayersByGame.get(game.id());
                if (result == null) {
                    return empty;
                }
                List<PlayerGraphQLDto> nodes = result.players().stream()
                        .map(p -> conversionService.convert(p, PlayerGraphQLDto.class))
                        .toList();
                return new ViewerFriendPlayersGraphQLDto(nodes, result.totalCount());
            }));
}
```

**File:** `src/main/java/com/wilton/playground/core/controller/dto/ViewerFriendPlayersGraphQLDto.java`

```java
package com.wilton.playground.core.controller.dto;

import java.util.List;

public record ViewerFriendPlayersGraphQLDto(List<PlayerGraphQLDto> nodes, int totalCount) {}
```

This is a `@BatchMapping` — Spring GraphQL collects all `Game` objects on the page and calls this method once. The service executes a single SQL query across all game IDs (section 3b), returning up to 10 friend player nodes per game plus the true total count. No N+1.

---

## 5. Database Migration (V1 updates)

### 5a. Make player.user_id NOT NULL

```sql
-- Change in CREATE TABLE player:
user_id TEXT NOT NULL,
```

### 5b. Add individual_participant table

The `IndividualParticipant` JPA entity exists but the table is missing from V1. Add:

```sql
CREATE SEQUENCE individual_participant_seq START WITH 1 INCREMENT BY 50 CACHE 50;

CREATE TABLE individual_participant
(
    id                 BIGINT PRIMARY KEY DEFAULT nextval('individual_participant_seq'),
    game_id            BIGINT NOT NULL,
    player_id          BIGINT NOT NULL,
    created_by         TEXT,
    last_modified_by   TEXT,
    created_date       TIMESTAMPTZ,
    last_modified_date TIMESTAMPTZ,

    CONSTRAINT player_game_ux UNIQUE (game_id, player_id),
    CONSTRAINT fk_individual_participant_game FOREIGN KEY (game_id) REFERENCES game (id) ON DELETE CASCADE,
    CONSTRAINT fk_individual_participant_player FOREIGN KEY (player_id) REFERENCES player (id) ON DELETE CASCADE
);

CREATE INDEX individual_participant_game_id_idx ON individual_participant (game_id);
CREATE INDEX individual_participant_player_id_idx ON individual_participant (player_id);
```

### 5c. Add player.user_id index

Note: The `user_uq` UNIQUE constraint already creates an implicit index in PostgreSQL. An explicit index on `player(user_id)` is redundant and should be skipped.

---

## 6. Keyset Pagination Config

```
Column 1: start_date (Instant) — descending (NOT NULL column, null handling irrelevant)
Column 2: id (Long) — descending (PK, NOT NULL, guarantees unique tiebreaker)
```

Cursor encodes `{start_date: <timestamp>, id: <game_id>}`. The keyset condition generates:

```sql
(start_date < :keyset_start_date)
OR (start_date = :keyset_start_date AND id < :keyset_id)
```

The `DISTINCT` in the query is compatible because `(id, start_date)` are projected directly from the `game` table.

---

## 7. JPA Entity Changes

### Player.java

```java
@NotNull
@OneToOne
@JoinColumn(name = "user_id", nullable = false)
private PlaygroundUser playgroundUser;
```

---

## 8. Cerbos Policy

No new Cerbos policy is needed:

1. **Authentication:** `@PreAuthorize("isAuthenticated()")` on the controller.
2. **Data scoping:** The SQL query is scoped to the current user and their friends.
3. **Game visibility:** The existing `game:read` policy allows any authenticated user to read games.

---

## 9. Summary of Changes

| Action | File | Description |
|--------|------|-------------|
| Modify | `src/main/resources/db/migration/V1__initial_schema.sql` | Make player.user_id NOT NULL, add individual_participant table |
| Modify | `src/main/resources/graphql/schema.graphqls` | Add `friendsActivityFeed` query |
| Modify | `src/main/resources/graphql/game.graphqls` | Add `viewerFriendPlayers: ViewerFriendPlayers!` to Game, add `ViewerFriendPlayers` type |
| Create | `src/main/java/com/wilton/playground/core/service/dto/FeedGameResult.java` | Native query result record |
| Create | `src/main/java/com/wilton/playground/core/service/dto/ViewerFriendPlayersResult.java` | Wrapper record (players + totalCount) |
| Create | `src/main/java/com/wilton/playground/core/controller/dto/ViewerFriendPlayersGraphQLDto.java` | GraphQL DTO for ViewerFriendPlayers |
| Create | `src/main/java/com/wilton/playground/core/service/FriendsActivityFeedService.java` | Service interface |
| Create | `src/main/java/com/wilton/playground/core/service/impl/FriendsActivityFeedServiceImpl.java` | Service implementation |
| Create | `src/main/java/com/wilton/playground/core/controller/FeedController.java` | GraphQL query resolver |
| Modify | `src/main/java/com/wilton/playground/core/domain/Player.java` | Make playgroundUser NOT NULL |
| Modify | `src/main/java/com/wilton/playground/core/controller/GameController.java` | Add `viewerFriendPlayers` `@BatchMapping` |
