package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.GameCommunityAccessLookup;
import com.wilton.playground.core.service.dto.FeedGameResult;
import com.wilton.playground.core.service.dto.ViewerFollowingUsersResult;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class FollowingActivityFeedServiceImpl implements FollowingActivityFeedService {

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final GameAccessSql gameAccessSql;
    private final GameCommunityAccessLookup communityAccessLookup;

    private static final String FOLLOWED_WITH_HISTORY_SHOWN = """
            SELECT f.following_id FROM follow f
            LEFT JOIN user_preferences up ON up.user_id = f.following_id
            WHERE f.follower_id = :userId AND COALESCE(up.show_game_history, TRUE)""";

    private static final String FEED_QUERY = """
            SELECT g.id, %2$s AS playedAt
            FROM game g
            WHERE g.id IN (SELECT gp.game_id FROM game_athlete gp
                           JOIN person p ON p.id = gp.person_id
                           WHERE gp.plays AND p.user_id IN (SELECT CAST(:userId AS bigint) UNION ALL %1$s))
            """.formatted(FOLLOWED_WITH_HISTORY_SHOWN, GameQueryBuilder.PLAYED_AT);

    private static final String VIEWER_PLAYS_OR_NOT_ACROSS_A_BLOCK = """
            AND (
              g.id IN (SELECT gp.game_id FROM game_athlete gp
                       JOIN person p ON p.id = gp.person_id
                       WHERE gp.plays AND p.user_id = :userId)
              %s
              OR (%s
                  AND (g.result_recorded_by_id IS NULL OR g.result_recorded_by_id NOT IN (:blockedUserIds)))
            )
            """;

    private static final KeysetConfig<FeedGameResult> FEED_KEYSET = KeysetConfig.builder(FeedGameResult.class)
            .column("played_at", Instant.class)
            .sqlColumn(GameQueryBuilder.PLAYED_AT)
            .extractor(FeedGameResult::playedAt)
            .descending()
            .done()
            .column("id", Long.class)
            .sqlColumn("g.id")
            .extractor(FeedGameResult::id)
            .descending()
            .done()
            .build();

    private static final String VIEWER_FOLLOWING_USERS_QUERY = """
            SELECT user_id, game_id
            FROM (
                SELECT p.user_id, gp.game_id,
                       ROW_NUMBER() OVER (PARTITION BY gp.game_id ORDER BY p.user_id) AS rn
                FROM game_athlete gp
                JOIN person p ON p.id = gp.person_id
                WHERE gp.plays AND gp.game_id IN (:gameIds)
                  AND p.user_id IN (%s)
            ) sub
            WHERE rn <= 10
            ORDER BY game_id, rn
            """.formatted(FOLLOWED_WITH_HISTORY_SHOWN);

    @Autowired
    FollowingActivityFeedServiceImpl(
            EntityManager entityManager,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            GameAccessSql gameAccessSql,
            GameCommunityAccessLookup communityAccessLookup) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.gameAccessSql = gameAccessSql;
        this.communityAccessLookup = communityAccessLookup;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getFollowingActivityFeed(
            Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> blockedUserIds =
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds();
        SqlFragment readable =
                gameAccessSql.readableWithTheLinksOfLoggedGamesBy(principal).condition();
        Map<String, Object> parameters = new HashMap<>(readable.parameters());
        parameters.put("userId", principal.id());
        String acrossBlocks = "";
        if (!blockedUserIds.isEmpty()) {
            Set<Long> groupIds = communityAccessLookup.load(principal).memberGroupIds();
            String inAGroupOfTheViewer = "";
            if (!groupIds.isEmpty()) {
                inAGroupOfTheViewer = "OR g.group_id IN (:viewerGroupIds)";
                parameters.put("viewerGroupIds", groupIds);
            }
            SqlFragment ownerNotInABlock = GameQueryBuilder.ownerNotInABlock("", Set.of(), blockedUserIds);
            acrossBlocks = VIEWER_PLAYS_OR_NOT_ACROSS_A_BLOCK.formatted(inAGroupOfTheViewer, ownerNotInABlock.sql());
            parameters.putAll(ownerNotInABlock.parameters());
        }
        String sql = FEED_QUERY + "AND " + readable.sql() + "\n" + acrossBlocks;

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

        List<Long> gameIds = feedWindow.stream().map(FeedGameResult::id).toList();
        Map<Long, Game> gameMap = gameRepository.findAllById(gameIds).stream()
                .collect(Collectors.toMap(Game::getId, Function.identity()));

        List<FeedGameResult> found = feedWindow.stream()
                .filter(result -> gameMap.containsKey(result.id()))
                .toList();

        return Window.from(
                found.stream().map(result -> gameMap.get(result.id())).toList(),
                index -> ScrollPosition.forward(FEED_KEYSET.extractCursor(found.get(index))),
                feedWindow.hasNext());
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<Long, ViewerFollowingUsersResult> findViewerFollowingUsersForGames(
            List<Long> gameIds, PlaygroundPrincipal principal) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }

        List<Object[]> rows = entityManager
                .createNativeQuery(VIEWER_FOLLOWING_USERS_QUERY)
                .setParameter("userId", principal.id())
                .setParameter("gameIds", gameIds)
                .getResultList();

        Set<Long> userIds =
                rows.stream().map(row -> ((Number) row[0]).longValue()).collect(Collectors.toSet());

        Map<Long, PlaygroundUser> userMap = playgroundUserRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(PlaygroundUser::getId, Function.identity()));

        Map<Long, List<PlaygroundUser>> usersByGame = new LinkedHashMap<>();
        for (Object[] row : rows) {
            Long userId = ((Number) row[0]).longValue();
            Long gameId = ((Number) row[1]).longValue();
            PlaygroundUser user = userMap.get(userId);
            if (user != null) {
                usersByGame.computeIfAbsent(gameId, k -> new ArrayList<>()).add(user);
            }
        }

        Map<Long, ViewerFollowingUsersResult> result = new LinkedHashMap<>();
        for (Map.Entry<Long, List<PlaygroundUser>> entry : usersByGame.entrySet()) {
            result.put(entry.getKey(), new ViewerFollowingUsersResult(entry.getValue()));
        }
        return result;
    }
}
