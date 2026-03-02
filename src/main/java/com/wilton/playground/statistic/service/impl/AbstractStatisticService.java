package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.buildPermissionActionsOnResource;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.common.security.SecurityUtil.convertPlaygroundUserToPermissionPrincipal;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.AbstractConnectionService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.service.dto.AbstractStatisticSaveRequest;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.user.PlaygroundPrincipal;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;

public abstract class AbstractStatisticService<T extends AbstractStatistic, S extends AbstractStatisticSaveRequest>
        extends AbstractConnectionService<T, AbstractStatisticService.StatisticFetchQuery> {
    protected final SportType sportType;
    protected final GameService gameService;
    protected final PlayerRepository playerRepository;
    protected final GameParticipantService gameParticipantService;
    protected final GameParticipantUserIdResolver gameParticipantUserIdResolver;

    protected AbstractStatisticService(
            String resourceName,
            SportType sportType,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlayerRepository playerRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver) {
        super(resourceName, permissionService);
        this.sportType = sportType;
        this.gameService = gameService;
        this.playerRepository = playerRepository;
        this.gameParticipantService = gameParticipantService;
        this.gameParticipantUserIdResolver = gameParticipantUserIdResolver;
    }

    protected Window<T> getStatistics(StatisticFetchQuery fetchQuery, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(fetchQuery.getGameIds()) && CollectionUtils.isEmpty(fetchQuery.getPlayerIds())) {
            return Window.from(Collections.emptyList(), item -> ScrollPosition.offset());
        }

        return super.getEntityWithPermissionCheck(fetchQuery, principal);
    }

    protected List<T> convertSaveRequestsToEntities(Set<S> saveRequests, PlaygroundPrincipal principal) {
        // 1. Pre-fetch Data
        Set<Long> gameIds = new HashSet<>();
        Map<Long, Player> playerProxyMap = new HashMap<>();
        Set<StatisticEntityId> idsToFind = new HashSet<>();
        Map<Long, Set<Long>> gameIdToPlayerIds = new HashMap<>();

        for (S saveRequest : saveRequests) {
            gameIds.add(saveRequest.getGameId());
            playerProxyMap.put(saveRequest.getPlayerId(), playerRepository.getReferenceById(saveRequest.getPlayerId()));
            idsToFind.add(new StatisticEntityId(saveRequest.getPlayerId(), saveRequest.getGameId()));
            gameIdToPlayerIds
                    .computeIfAbsent(saveRequest.getGameId(), gameId -> new HashSet<>())
                    .add(saveRequest.getPlayerId());
        }
        Map<Long, Game> gameMap = getGamesAndValidateType(gameIds, sportType);

        Map<StatisticEntityId, T> existingEntities = findAllByGameAndPlayerIdPairs(idsToFind).stream()
                .collect(Collectors.toMap(
                        entity -> new StatisticEntityId(
                                entity.getPlayer().getId(), entity.getGame().getId()),
                        Function.identity()));

        // Resolve participant user IDs per game (one query per unique game, cached in map)
        Map<Long, Set<String>> gameIdToParticipantUserIds = new HashMap<>();
        for (Long gameId : gameIds) {
            gameIdToParticipantUserIds.put(gameId, gameParticipantUserIdResolver.resolveParticipantUserIds(gameId));
        }

        // Resolve player -> user ID mapping for target_player_user_id
        Set<Long> allPlayerIds = saveRequests.stream().map(S::getPlayerId).collect(Collectors.toSet());
        Map<Long, String> playerIdToUserId = playerRepository.findWithUserByIdIn(allPlayerIds).stream()
                .filter(p -> p.getPlaygroundUser() != null)
                .collect(Collectors.toMap(
                        Player::getId, p -> p.getPlaygroundUser().getId()));

        // 2. Validate that all players are actually in the games
        for (Map.Entry<Long, Set<Long>> entry : gameIdToPlayerIds.entrySet()) {
            Map<Long, Boolean> arePlayersInGame =
                    gameParticipantService.arePlayersInGame(entry.getValue(), entry.getKey());
            for (Map.Entry<Long, Boolean> isPlayerPresent : arePlayersInGame.entrySet()) {
                if (!isPlayerPresent.getValue()) {
                    throw new IllegalArgumentException(
                            "Player " + isPlayerPresent.getKey() + " is not in Game " + entry.getKey());
                }
            }
        }

        // 3. Validate & Prepare Saves — perform individual Cerbos checks with full enricher
        List<T> toSave = new ArrayList<>();

        for (S req : saveRequests) {
            StatisticEntityId id = new StatisticEntityId(req.getPlayerId(), req.getGameId());
            T existingEntity = existingEntities.get(id);
            boolean isUpdate = existingEntity != null;
            PlaygroundResourceAction requiredAction =
                    isUpdate ? PlaygroundResourceAction.UPDATE : PlaygroundResourceAction.CREATE;

            Game game = gameMap.get(req.getGameId());
            Set<String> participantUserIds = gameIdToParticipantUserIds.get(req.getGameId());
            String targetPlayerUserId = playerIdToUserId.get(req.getPlayerId());

            ResourceAttributeEnricher enricher = statisticEnricher(game, participantUserIds, targetPlayerUserId);

            canUserPerformActionStrict(
                    permissionService, principal, resourceName, existingEntity, requiredAction, enricher);

            T entity = isUpdate
                    ? updateStatisticEntity(existingEntity, req)
                    : createNewStatisticEntity(
                            req, gameMap.get(req.getGameId()), playerProxyMap.get(req.getPlayerId()));
            toSave.add(entity);
        }
        return toSave;
    }

    protected List<T> deleteStatistics(Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) {
            return List.of();
        }

        Limit batchLimit = Limit.of(100);
        Sort stableSort = Sort.by("game.id", "player.id");
        StatisticFetchQuery fetchQuery = new StatisticFetchQuery(
                gameIds, playerIds, new Scrollable(ScrollPosition.keyset(), batchLimit, stableSort));

        PermissionPrincipal permissionPrincipal = convertPlaygroundUserToPermissionPrincipal(principal);

        List<T> deletedEntities = new ArrayList<>();

        while (true) {
            // We use .keyset() (start) repeatedly because we are deleting the items we just found.
            Window<T> window = fetchFromDb(fetchQuery);

            if (window.isEmpty()) {
                break;
            }

            Map<String, Boolean> canDeleteMap =
                    checkBatchPermissions(window.getContent(), permissionPrincipal, PlaygroundResourceAction.DELETE);

            List<Long> idsToDelete = new ArrayList<>();
            for (T item : window) {
                if (!canDeleteMap.getOrDefault(item.getId().toString(), false)) {
                    throw new AccessDeniedException(String.format(
                            "User cannot delete box score [Player: %d, Game: %d]",
                            item.getPlayer().getId(), item.getGame().getId()));
                }
                idsToDelete.add(item.getId());
                deletedEntities.add(item);
            }

            deleteEntities(idsToDelete);
        }

        return deletedEntities;
    }

    /**
     * Builds a ResourceAttributeEnricher with all attributes needed for statistic authorization.
     * All conditions — finalization guard, self-report mode, target player check — are evaluated
     * by Cerbos using these attributes.
     */
    private ResourceAttributeEnricher statisticEnricher(
            Game game, Set<String> participantUserIds, String targetPlayerUserId) {
        return () -> {
            Map<String, PermissionAttribute> attrs = new HashMap<>();
            attrs.put("game_organizer_id", PermissionAttribute.stringValue(game.getCreatedBy()));
            attrs.put(
                    "game_participant_ids",
                    PermissionAttribute.listValue(participantUserIds.stream()
                            .map(PermissionAttribute::stringValue)
                            .toList()));
            attrs.put("results_finalized", PermissionAttribute.boolValue(game.isResultsFinalized()));
            attrs.put(
                    "stat_entry_mode",
                    PermissionAttribute.stringValue(game.getStatEntryMode().name()));
            if (targetPlayerUserId != null) {
                attrs.put("target_player_user_id", PermissionAttribute.stringValue(targetPlayerUserId));
            }
            return attrs;
        };
    }

    /**
     * Overrides the base buildPermissionCheck to inject game-level authorization attributes
     * required by the basketball-box-score Cerbos policy (game_organizer_id, game_participant_ids).
     * The game context is populated using the entity's game relationship.
     */
    @Override
    protected PermissionActionsOnResource buildPermissionCheck(T entity, PlaygroundResourceAction action) {
        Game game = entity.getGame();
        Set<String> participantUserIds = gameParticipantUserIdResolver.resolveParticipantUserIds(game.getId());
        Player player = entity.getPlayer();
        String targetPlayerUserId = (player != null && player.getPlaygroundUser() != null)
                ? player.getPlaygroundUser().getId()
                : null;
        ResourceAttributeEnricher enricher = statisticEnricher(game, participantUserIds, targetPlayerUserId);
        return buildPermissionActionsOnResource(resourceName, entity, action, enricher);
    }

    private Map<Long, Game> getGamesAndValidateType(Set<Long> gameIds, SportType sportType) {
        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<Long, Game> gameMap = new HashMap<>();

        boolean hasNext;
        do {
            Window<Game> window = gameService.getGames(gameIds, new Scrollable(position, limit, sort));
            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
            window.stream().forEach(game -> gameMap.put(game.getId(), game));
        } while (hasNext);

        // Validate all requested IDs exist and are valid types
        for (Long id : gameIds) {
            Game game = gameMap.get(id);
            if (game == null) {
                throw new ResourceNotFoundException("game", "id", id);
            }
            if (sportType != game.getSportType()) {
                throw new IllegalArgumentException("Game " + id + " is not a " + sportType + " game");
            }
        }
        return gameMap;
    }

    protected Specification<T> gameAndPlayerPairSpec(Set<StatisticEntityId> pairs) {
        return (root, query, cb) -> {
            if (CollectionUtils.isEmpty(pairs)) {
                return cb.conjunction();
            }

            Predicate[] predicates = pairs.stream()
                    .map(pair -> cb.and(
                            cb.equal(root.get("game").get("id"), pair.gameId()),
                            cb.equal(root.get("player").get("id"), pair.playerId())))
                    .toArray(Predicate[]::new);

            return cb.or(predicates);
        };
    }

    protected abstract T createNewStatisticEntity(S req, Game game, Player player);

    protected abstract T updateStatisticEntity(T entity, S req);
    // Abstract Methods
    protected abstract List<T> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind);

    protected abstract void deleteEntities(List<Long> ids);

    protected static class StatisticFetchQuery extends AbstractConnectionService.FetchQuery {
        private final Set<Long> gameIds;
        private final Set<Long> playerIds;

        protected StatisticFetchQuery(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
            super(scrollable);
            this.gameIds = gameIds;
            this.playerIds = playerIds;
        }

        public Set<Long> getGameIds() {
            return gameIds;
        }

        public Set<Long> getPlayerIds() {
            return playerIds;
        }
    }
}
