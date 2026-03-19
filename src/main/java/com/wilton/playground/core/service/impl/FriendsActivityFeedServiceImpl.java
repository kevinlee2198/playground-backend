package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.FriendsActivityFeedService;
import com.wilton.playground.core.service.dto.FeedGameResult;
import com.wilton.playground.core.service.dto.ViewerFriendPlayersResult;
import com.wilton.playground.user.PlaygroundPrincipal;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
            AND (
              g.visibility != 'PRIVATE'
              OR EXISTS (
                SELECT 1 FROM game_member gm
                WHERE gm.game_id = g.id AND gm.user_id = :userId
              )
              OR EXISTS (
                SELECT 1 FROM team_instance ti2
                JOIN team_player tp2 ON tp2.team_id = ti2.id
                JOIN player p2 ON p2.id = tp2.player_id
                WHERE ti2.game_id = g.id AND p2.user_id = :userId
              )
              OR EXISTS (
                SELECT 1 FROM individual_participant ip2
                JOIN player p3 ON p3.id = ip2.player_id
                WHERE ip2.game_id = g.id AND p3.user_id = :userId
              )
              OR EXISTS (
                SELECT 1 FROM game_invitation gi
                WHERE gi.game_id = g.id AND gi.invitee_id = :userId
                  AND gi.status IN ('PENDING', 'ACCEPTED')
              )
            )
            """;

    private static final KeysetConfig<FeedGameResult> FEED_KEYSET = KeysetConfig.builder(FeedGameResult.class)
            .column("start_date", Instant.class)
            .sqlColumn("g.start_date")
            .extractor(FeedGameResult::startDate)
            .descending()
            .done()
            .column("id", Long.class)
            .sqlColumn("g.id")
            .extractor(FeedGameResult::id)
            .descending()
            .done()
            .build();

    private static final KeysetConfig<Game> FEED_KEYSET_GAME = KeysetConfig.builder(Game.class)
            .column("start_date", Instant.class)
            .extractor(Game::getStartDate)
            .descending()
            .done()
            .column("id", Long.class)
            .extractor(Game::getId)
            .descending()
            .done()
            .build();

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

    @Autowired
    public FriendsActivityFeedServiceImpl(
            EntityManager entityManager, GameRepository gameRepository, PlayerRepository playerRepository) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.playerRepository = playerRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getFriendsActivityFeed(Scrollable scrollable, PlaygroundPrincipal principal) {
        // 1. Run keyset-paginated native query for lightweight projections
        Window<FeedGameResult> feedWindow = KeysetWindows.execute(
                scrollable,
                FEED_KEYSET,
                (condition, fetchLimit) -> KeysetQueryBuilder.create(entityManager)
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

        // Preserve hasNext from the original keyset window (buildWindow would recompute it
        // against the already-trimmed list, always yielding false)
        boolean hasNext = feedWindow.hasNext();
        return Window.from(
                orderedGames,
                index -> {
                    Game game = orderedGames.get(index);
                    Map<String, Object> cursor = FEED_KEYSET_GAME.extractCursor(game);
                    return ScrollPosition.forward(cursor);
                },
                hasNext);
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<Long, ViewerFriendPlayersResult> findViewerFriendPlayersForGames(
            List<Long> gameIds, PlaygroundPrincipal principal) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }

        // 1. Run batch query to get (player_id, game_id, total_count) rows
        List<Object[]> rows = entityManager
                .createNativeQuery(VIEWER_FRIEND_PLAYERS_QUERY)
                .setParameter("userId", principal.id())
                .setParameter("gameIds", gameIds)
                .getResultList();

        // 2. Collect all player IDs and batch-load Player entities
        Set<Long> playerIds =
                rows.stream().map(row -> ((Number) row[0]).longValue()).collect(Collectors.toSet());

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
            result.put(
                    gameId, new ViewerFriendPlayersResult(entry.getValue(), totalCountByGame.getOrDefault(gameId, 0)));
        }
        return result;
    }
}
