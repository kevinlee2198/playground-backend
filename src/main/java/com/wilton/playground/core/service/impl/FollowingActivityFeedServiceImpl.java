package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.dto.FeedGameResult;
import com.wilton.playground.core.service.dto.ViewerFollowingUsersResult;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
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
public class FollowingActivityFeedServiceImpl implements FollowingActivityFeedService {

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;

    private static final String FOLLOWED_WITH_HISTORY_SHOWN = """
            SELECT f.following_id FROM follow f
            LEFT JOIN user_preferences up ON up.user_id = f.following_id
            WHERE f.follower_id = :userId AND COALESCE(up.show_game_history, TRUE)""";

    private static final String FEED_QUERY = """
            SELECT g.id, g.start_date AS startDate
            FROM game g
            WHERE (
              g.id IN (SELECT ti.game_id FROM team_instance ti
                       JOIN team_instance_members tim ON tim.team_instance_id = ti.id
                       WHERE tim.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL %1$s))
              OR g.id IN (SELECT ip.game_id FROM individual_participant ip
                          WHERE ip.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL %1$s))
            )
            AND (
              g.visibility != 'PRIVATE'
              OR g.id IN (SELECT gm.game_id FROM game_member gm WHERE gm.user_id = :userId)
              OR g.id IN (SELECT ti2.game_id FROM team_instance ti2
                          JOIN team_instance_members tim2 ON tim2.team_instance_id = ti2.id WHERE tim2.user_id = :userId)
              OR g.id IN (SELECT ip2.game_id FROM individual_participant ip2 WHERE ip2.user_id = :userId)
              OR g.id IN (SELECT gi.game_id FROM game_invitation gi
                          WHERE gi.invitee_id = :userId AND gi.status IN ('PENDING', 'ACCEPTED'))
            )
            """.formatted(FOLLOWED_WITH_HISTORY_SHOWN);

    private static final String OWNER_NOT_IN_A_BLOCK = """
            AND NOT EXISTS (SELECT 1 FROM game_member gm
                            WHERE gm.game_id = g.id AND gm.role = 'OWNER' AND gm.user_id IN (:blockedUserIds))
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

    private static final String VIEWER_FOLLOWING_USERS_QUERY = """
            SELECT user_id, game_id
            FROM (
                SELECT u.id AS user_id,
                       COALESCE(ti.game_id, ip.game_id) AS game_id,
                       ROW_NUMBER() OVER (PARTITION BY COALESCE(ti.game_id, ip.game_id) ORDER BY u.id) AS rn
                FROM follow f
                JOIN playground_user u ON u.id = f.following_id
                LEFT JOIN team_instance_members tim ON tim.user_id = u.id
                LEFT JOIN team_instance ti ON ti.id = tim.team_instance_id
                LEFT JOIN individual_participant ip ON ip.user_id = u.id
                WHERE f.follower_id = :userId
                  AND COALESCE(ti.game_id, ip.game_id) IN (:gameIds)
                GROUP BY u.id, COALESCE(ti.game_id, ip.game_id), ti.game_id, ip.game_id
            ) sub
            WHERE rn <= 10
            """;

    @Autowired
    public FollowingActivityFeedServiceImpl(
            EntityManager entityManager,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getFollowingActivityFeed(
            Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> blockedUserIds =
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds();
        String sql = blockedUserIds.isEmpty() ? FEED_QUERY : FEED_QUERY + OWNER_NOT_IN_A_BLOCK;
        Map<String, Object> parameters = blockedUserIds.isEmpty()
                ? Map.of("userId", principal.id())
                : Map.of("userId", principal.id(), "blockedUserIds", blockedUserIds);

        // 1. Run keyset-paginated native query for lightweight projections
        Window<FeedGameResult> feedWindow = KeysetWindows.execute(
                scrollable,
                FEED_KEYSET,
                (condition, fetchLimit) -> KeysetQueryBuilder.create(entityManager)
                        .sql(sql)
                        .keysetCondition(condition)
                        .orderBy(FEED_KEYSET)
                        .limit(fetchLimit)
                        .parameters(parameters)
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
    public Map<Long, ViewerFollowingUsersResult> findViewerFollowingUsersForGames(
            List<Long> gameIds, PlaygroundPrincipal principal) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }

        // 1. Run batch query to get (user_id, game_id) rows
        List<Object[]> rows = entityManager
                .createNativeQuery(VIEWER_FOLLOWING_USERS_QUERY)
                .setParameter("userId", principal.id())
                .setParameter("gameIds", gameIds)
                .getResultList();

        // 2. Collect all user IDs and batch-load PlaygroundUser entities
        Set<Long> userIds =
                rows.stream().map(row -> ((Number) row[0]).longValue()).collect(Collectors.toSet());

        Map<Long, PlaygroundUser> userMap = playgroundUserRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(PlaygroundUser::getId, Function.identity()));

        // 3. Group by game ID
        Map<Long, List<PlaygroundUser>> usersByGame = new LinkedHashMap<>();
        for (Object[] row : rows) {
            Long userId = ((Number) row[0]).longValue();
            Long gameId = ((Number) row[1]).longValue();
            PlaygroundUser user = userMap.get(userId);
            if (user != null) {
                usersByGame.computeIfAbsent(gameId, k -> new ArrayList<>()).add(user);
            }
        }

        // 4. Build result map
        Map<Long, ViewerFollowingUsersResult> result = new LinkedHashMap<>();
        for (Map.Entry<Long, List<PlaygroundUser>> entry : usersByGame.entrySet()) {
            result.put(entry.getKey(), new ViewerFollowingUsersResult(entry.getValue()));
        }
        return result;
    }
}
