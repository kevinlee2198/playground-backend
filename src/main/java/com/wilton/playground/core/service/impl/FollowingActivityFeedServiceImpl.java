package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.SqlQueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import com.wilton.playground.core.service.dto.FeedGameResult;
import com.wilton.playground.core.service.dto.ViewerFollowingUsersResult;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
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
class FollowingActivityFeedServiceImpl implements FollowingActivityFeedService {

    private final EntityManager entityManager;
    private final GameRepository gameRepository;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final GamePermissionPrincipals gamePermissionPrincipals;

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
            """.formatted(FOLLOWED_WITH_HISTORY_SHOWN);

    private static final String VIEWER_PLAYS_OR_NOT_ACROSS_A_BLOCK =
            """
            AND (
              g.id IN (SELECT ti.game_id FROM team_instance ti
                       JOIN team_instance_members tim ON tim.team_instance_id = ti.id
                       WHERE tim.user_id = :userId)
              OR g.id IN (SELECT ip.game_id FROM individual_participant ip WHERE ip.user_id = :userId)
              OR (%s
                  AND (g.result_recorded_by_id IS NULL OR g.result_recorded_by_id NOT IN (:blockedUserIds)))
            )
            """.formatted(GameQueryBuilder.OWNER_NOT_IN_A_BLOCK);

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
                SELECT p.user_id, p.game_id,
                       ROW_NUMBER() OVER (PARTITION BY p.game_id ORDER BY p.user_id) AS rn
                FROM (
                    SELECT tim.user_id, ti.game_id
                    FROM team_instance ti
                    JOIN team_instance_members tim ON tim.team_instance_id = ti.id
                    WHERE ti.game_id IN (:gameIds)
                    UNION
                    SELECT ip.user_id, ip.game_id
                    FROM individual_participant ip
                    WHERE ip.game_id IN (:gameIds) AND ip.user_id IS NOT NULL
                ) p
                WHERE p.user_id IN (%s)
            ) sub
            WHERE rn <= 10
            ORDER BY game_id, rn
            """.formatted(FOLLOWED_WITH_HISTORY_SHOWN);

    @Autowired
    FollowingActivityFeedServiceImpl(
            EntityManager entityManager,
            GameRepository gameRepository,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        this.entityManager = entityManager;
        this.gameRepository = gameRepository;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> getFollowingActivityFeed(
            Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> blockedUserIds =
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds();
        SqlFragment readable = readableBy(principal);
        String sql = FEED_QUERY + "AND " + readable.sql() + "\n"
                + (blockedUserIds.isEmpty() ? "" : VIEWER_PLAYS_OR_NOT_ACROSS_A_BLOCK);
        Map<String, Object> parameters = new HashMap<>(readable.parameters());
        parameters.put("userId", principal.id());
        if (!blockedUserIds.isEmpty()) {
            parameters.put("blockedUserIds", blockedUserIds);
        }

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

        List<Game> orderedGames = feedWindow.stream()
                .map(result -> gameMap.get(result.id()))
                .filter(Objects::nonNull)
                .toList();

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

    private SqlFragment readableBy(PlaygroundPrincipal principal) {
        PlanResourcesResult plan =
                permissionService.planResources(gamePermissionPrincipals.build(principal), GAME_RESOURCE_NAME, "read");
        return switch (SqlQueryPlanAdapter.toSql(plan, GameServiceImpl.GAME_SQL_ATTR_MAP_LINKED)) {
            case SqlQueryPlanResult.AlwaysDenied _ -> new SqlFragment("FALSE", Map.of());
            case SqlQueryPlanResult.AlwaysAllowed _ -> new SqlFragment("TRUE", Map.of());
            case SqlQueryPlanResult.Conditional c -> new SqlFragment(c.sql(), c.parameters());
        };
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
